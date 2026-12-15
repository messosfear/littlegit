package io.github.messosfear.littlegit.lfs

import io.github.messosfear.littlegit.git.RemoteUrl
import org.eclipse.jgit.lib.Repository
import java.io.File

/**
 * Git LFS behaviour that is not part of JGit: `.gitattributes` tracking,
 * materialising pointers after clone/pull and uploading objects before push.
 */
object LfsSupport {

    const val FILTER_NAME = "lfs"
    private const val ATTRIBUTE_LINE_SUFFIX = "filter=lfs diff=lfs merge=lfs -text"

    fun ensureConfigured(repo: Repository) {
        val config = repo.config
        var changed = false
        fun set(key: String, value: String) {
            if (config.getString("filter", FILTER_NAME, key) != value) {
                config.setString("filter", FILTER_NAME, key, value)
                changed = true
            }
        }
        set("clean", FILTER_NAME)
        set("smudge", FILTER_NAME)
        set("required", "false")
        if (changed) config.save()
    }

    fun lfsUrl(repo: Repository): String? {
        val fromFile = repo.workTree?.let { workTree ->
            val configFile = File(workTree, ".lfsconfig")
            if (configFile.isFile) readIniValue(configFile, "lfs", "url") else null
        }
        if (!fromFile.isNullOrBlank()) return fromFile

        val configured = repo.config.getString("lfs", null, "url")
        if (!configured.isNullOrBlank()) return configured

        val remoteUrl = repo.config.getString("remote", "origin", "url") ?: return null
        return RemoteUrl.lfsEndpoint(remoteUrl)
    }

    fun attributesFile(repo: Repository): File? = repo.workTree?.let { File(it, ".gitattributes") }

    fun attributeLines(repo: Repository): List<String> {
        val file = attributesFile(repo) ?: return emptyList()
        if (!file.isFile) return emptyList()
        return runCatching { file.readLines() }.getOrDefault(emptyList())
    }

    fun trackedPatterns(repo: Repository): List<String> =
        attributeLines(repo).mapNotNull { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@mapNotNull null
            val parts = trimmed.split(Regex("\\s+"))
            if (parts.size < 2) return@mapNotNull null
            if (parts.drop(1).any { it == "filter=lfs" }) parts.first() else null
        }

    fun track(repo: Repository, patterns: Collection<String>): Boolean {
        if (patterns.isEmpty()) return false
        val file = attributesFile(repo) ?: return false
        val lines = if (file.isFile) file.readLines().toMutableList() else mutableListOf()
        var changed = false
        patterns.forEach { pattern ->
            val alreadyTracked = lines.any { line ->
                val parts = line.trim().split(Regex("\\s+"))
                parts.firstOrNull() == pattern && parts.drop(1).any { it == "filter=lfs" }
            }
            if (!alreadyTracked) {
                lines.add("$pattern $ATTRIBUTE_LINE_SUFFIX")
                changed = true
            }
        }
        if (changed) {
            file.writeText(lines.joinToString("\n", postfix = "\n"))
        }
        return changed
    }

    fun isTracked(repo: Repository, path: String): Boolean {
        var tracked = false
        attributeLines(repo).forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val parts = trimmed.split(Regex("\\s+"))
            if (parts.size < 2) return@forEach
            if (!GlobMatcher.matches(parts.first(), path)) return@forEach
            val attributes = parts.drop(1)
            when {
                attributes.any { it == "filter=lfs" } -> tracked = true
                attributes.any { it == "-filter" || it == "!filter" } -> tracked = false
            }
        }
        return tracked
    }

    /**
     * Adds `.gitattributes` entries for files above [thresholdBytes] that are
     * not tracked yet. Returns the patterns that were added.
     */
    fun autoTrackLargeFiles(repo: Repository, paths: Collection<String>, thresholdBytes: Long): List<String> {
        val workTree = repo.workTree ?: return emptyList()
        val existing = trackedPatterns(repo).toMutableSet()
        val added = mutableListOf<String>()
        paths.forEach { path ->
            val file = File(workTree, path)
            if (!file.isFile || file.length() <= thresholdBytes) return@forEach
            if (isTracked(repo, path)) return@forEach
            val name = file.name
            val pattern = if (name.contains('.')) "*.${name.substringAfterLast('.')}" else path
            if (existing.add(pattern)) added.add(pattern)
        }
        if (added.isNotEmpty()) track(repo, added)
        return added
    }

    fun pendingObjectCount(repo: Repository): Int {
        val gitDir = repo.directory ?: return 0
        return LfsObjectStore(gitDir).list().size
    }

    /** Replaces pointer files in the working tree with their real content. */
    fun pullPointers(
        repo: Repository,
        session: LfsSession,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): Int {
        val workTree = repo.workTree ?: return 0
        val pointers = mutableListOf<Pair<File, LfsPointer>>()

        workTree.walkTopDown()
            .onEnter { dir -> dir.name != ".git" }
            .forEach { file ->
                if (!file.isFile) return@forEach
                if (file.length() <= 0 || file.length() > LfsPointer.MAX_POINTER_SIZE) return@forEach
                val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@forEach
                LfsPointer.parse(bytes)?.let { pointers.add(file to it) }
            }

        if (pointers.isEmpty()) return 0

        val missing = pointers.map { it.second }.filter { !session.store.has(it.oid) }
        if (missing.isNotEmpty()) {
            session.client.download(
                session.endpoint,
                missing,
                session.auth,
                session.ref,
                session.store,
                onProgress,
            )
        }

        var replaced = 0
        pointers.forEach { (file, pointer) ->
            if (!session.store.has(pointer.oid)) return@forEach
            runCatching {
                val temp = File(file.parentFile, ".${file.name}.lfs-tmp")
                session.store.open(pointer.oid).use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
                if (!temp.renameTo(file)) {
                    temp.copyTo(file, overwrite = true)
                    temp.delete()
                }
                replaced++
            }
        }
        return replaced
    }

    fun uploadPending(
        repo: Repository,
        session: LfsSession,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): Int {
        val objects = session.store.list()
        if (objects.isEmpty()) return 0
        return session.client.upload(
            session.endpoint,
            objects,
            session.auth,
            session.ref,
            session.store,
            onProgress,
        )
    }

    private fun readIniValue(file: File, section: String, key: String): String? {
        var currentSection = ""
        for (raw in file.readLines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                currentSection = line.substring(1, line.length - 1).trim()
                continue
            }
            val separator = line.indexOf('=')
            if (separator <= 0) continue
            val name = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()
            if (currentSection.equals(section, ignoreCase = true) && name.equals(key, ignoreCase = true)) {
                return value
            }
        }
        return null
    }
}
