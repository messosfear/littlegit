package io.github.messosfear.littlegit.git

import io.github.messosfear.littlegit.data.SettingsSource
import io.github.messosfear.littlegit.lfs.LfsClient
import io.github.messosfear.littlegit.lfs.LfsSession
import io.github.messosfear.littlegit.lfs.LfsSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeCommand
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.api.errors.GitAPIException
import org.eclipse.jgit.api.errors.NoHeadException
import org.eclipse.jgit.errors.RepositoryNotFoundException
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.lib.ProgressMonitor
import org.eclipse.jgit.lib.Ref
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.lib.BranchTrackingStatus
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.PushResult
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException

data class FileEntry(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val size: Long,
    val status: ChangeKind?,
)

data class FileContent(
    val text: String?,
    val size: Long,
    val binary: Boolean,
)

class GitOps(
    private val settings: SettingsSource,
    private val auth: AuthResolver,
    private val lfsClient: LfsClient = LfsClient(),
) {

    // ---------------------------------------------------------------- clone

    suspend fun clone(
        url: String,
        targetDir: File,
        branch: String? = null,
        shallow: Boolean = false,
        downloadLfs: Boolean = true,
        onProgress: (GitProgress) -> Unit = {},
    ): RepoInfo = withContext(Dispatchers.IO) {
        if (!RemoteUrl.looksValid(url)) throw GitFailure("Enter a valid Git URL")
        if (targetDir.exists() && targetDir.list()?.isNotEmpty() == true) {
            throw GitFailure("Folder ${targetDir.name} is not empty")
        }
        targetDir.parentFile?.mkdirs()

        val command = Git.cloneRepository()
            .setURI(url.trim())
            .setDirectory(targetDir)
            .setProgressMonitor(CallbackProgressMonitor(onProgress))
            .setTransportConfigCallback(auth.transportConfig(url))
        auth.credentialsFor(url)?.let { command.setCredentialsProvider(it) }
        if (branch.isNullOrBlank()) {
            command.setCloneAllBranches(true)
        } else {
            command.setBranch(branch)
            command.setCloneAllBranches(false)
        }
        if (shallow) command.setDepth(1)

        val git = try {
            command.call()
        } catch (e: Throwable) {
            throw translate(e)
        }

        git.use { g ->
            applyIdentity(g.repository)
            LfsSupport.ensureConfigured(g.repository)
            if (downloadLfs && settings.cached.lfsEnabled) {
                runCatching { pullLargeFiles(g.repository, onProgress) }
            }
            info(g)
        }
    }

    suspend fun listRemoteBranches(url: String): List<String> = withContext(Dispatchers.IO) {
        val command = Git.lsRemoteRepository()
            .setRemote(url.trim())
            .setHeads(true)
            .setTags(false)
            .setTransportConfigCallback(auth.transportConfig(url))
        auth.credentialsFor(url)?.let { command.setCredentialsProvider(it) }
        try {
            command.call()
                .mapNotNull { it.name }
                .filter { it.startsWith("refs/heads/") }
                .map { it.removePrefix("refs/heads/") }
                .sorted()
        } catch (e: Throwable) {
            throw translate(e)
        }
    }

    // ----------------------------------------------------------- inspection

    suspend fun repoInfo(path: String): RepoInfo = withContext(Dispatchers.IO) {
        open(path).use { info(it) }
    }

    suspend fun status(path: String): RepoStatus = withContext(Dispatchers.IO) {
        open(path).use { git -> statusOf(git) }
    }

    suspend fun log(path: String, limit: Int = 50): List<CommitEntry> = withContext(Dispatchers.IO) {
        open(path).use { git ->
            try {
                git.log().setMaxCount(limit).call().map { commit ->
                    CommitEntry(
                        id = commit.name,
                        shortId = commit.name.take(7),
                        summary = commit.shortMessage,
                        message = commit.fullMessage,
                        author = commit.authorIdent.name,
                        timestamp = commit.commitTime.toLong() * 1000L,
                    )
                }
            } catch (e: NoHeadException) {
                emptyList()
            } catch (e: Throwable) {
                throw translate(e)
            }
        }
    }

    suspend fun branches(path: String): List<BranchEntry> = withContext(Dispatchers.IO) {
        open(path).use { git ->
            val current = git.repository.branch
            git.branchList().setListMode(org.eclipse.jgit.api.ListBranchCommand.ListMode.ALL).call()
                .mapNotNull { ref -> toBranchEntry(ref, current) }
                .sortedWith(compareBy({ it.isRemote }, { it.name.lowercase() }))
        }
    }

    suspend fun listFiles(path: String, relativeDir: String): List<FileEntry> = withContext(Dispatchers.IO) {
        open(path).use { git ->
            val workTree = git.repository.workTree
            val dir = File(workTree, relativeDir)
            if (!dir.isDirectory) throw GitFailure("Folder not found")
            val statuses = runCatching { statusOf(git).files }.getOrDefault(emptyList())
                .groupBy { it.path }
                .mapValues { (_, files) -> files.first().kind }
            dir.listFiles()
                ?.filter { it.name != ".git" }
                ?.map { file ->
                    val relative = if (relativeDir.isEmpty()) file.name else "$relativeDir/${file.name}"
                    FileEntry(
                        name = file.name,
                        relativePath = relative,
                        isDirectory = file.isDirectory,
                        size = if (file.isFile) file.length() else 0L,
                        status = statuses[relative],
                    )
                }
                ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                ?: emptyList()
        }
    }

    suspend fun readFile(path: String, relativePath: String): FileContent = withContext(Dispatchers.IO) {
        val workTree = open(path).use { it.repository.workTree }
        val file = File(workTree, relativePath)
        if (!file.isFile) throw GitFailure("File not found")
        val size = file.length()
        if (size > MAX_EDITABLE_BYTES) {
            return@withContext FileContent(null, size, binary = false)
        }
        val bytes = file.readBytes()
        val probe = bytes.copyOfRange(0, minOf(bytes.size, 8192))
        if (probe.any { it == 0.toByte() }) {
            return@withContext FileContent(null, size, binary = true)
        }
        FileContent(String(bytes, Charsets.UTF_8), size, binary = false)
    }

    suspend fun writeFile(path: String, relativePath: String, content: String) = withContext(Dispatchers.IO) {
        val workTree = open(path).use { it.repository.workTree }
        val file = File(workTree, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(content)
        Unit
    }

    suspend fun createFile(path: String, relativePath: String) = withContext(Dispatchers.IO) {
        val workTree = open(path).use { it.repository.workTree }
        val file = resolveInWorkTree(workTree, relativePath)
        if (file.exists()) throw GitFailure("${file.name} already exists")
        file.parentFile?.mkdirs()
        if (!file.createNewFile()) throw GitFailure("Could not create ${file.name}")
        Unit
    }

    suspend fun createDirectory(path: String, relativePath: String) = withContext(Dispatchers.IO) {
        val workTree = open(path).use { it.repository.workTree }
        val dir = resolveInWorkTree(workTree, relativePath)
        if (dir.exists()) throw GitFailure("${dir.name} already exists")
        if (!dir.mkdirs()) throw GitFailure("Could not create ${dir.name}")
        Unit
    }

    suspend fun rename(path: String, from: String, to: String) = withContext(Dispatchers.IO) {
        val workTree = open(path).use { it.repository.workTree }
        val source = resolveInWorkTree(workTree, from)
        val target = resolveInWorkTree(workTree, to)
        if (!source.exists()) throw GitFailure("${source.name} no longer exists")
        if (target.exists()) throw GitFailure("${target.name} already exists")
        target.parentFile?.mkdirs()
        if (!source.renameTo(target)) throw GitFailure("Could not rename ${source.name}")
        Unit
    }

    suspend fun delete(path: String, relativePaths: Collection<String>) = withContext(Dispatchers.IO) {
        val workTree = open(path).use { it.repository.workTree }
        relativePaths.forEach { relative ->
            val file = resolveInWorkTree(workTree, relative)
            if (file.exists() && !file.deleteRecursively()) throw GitFailure("Could not delete ${file.name}")
        }
        Unit
    }

    suspend fun importFile(
        path: String,
        relativeDir: String,
        fileName: String,
        source: InputStream,
    ) = withContext(Dispatchers.IO) {
        val workTree = open(path).use { it.repository.workTree }
        val relative = if (relativeDir.isEmpty()) fileName else "$relativeDir/$fileName"
        val target = resolveInWorkTree(workTree, relative)
        if (target.exists()) throw GitFailure("$fileName already exists")
        target.parentFile?.mkdirs()
        source.use { input -> target.outputStream().use { input.copyTo(it) } }
        Unit
    }

    /**
     * Resolves a work tree relative path and refuses anything that would leave
     * the work tree or touch the repository metadata.
     */
    private fun resolveInWorkTree(workTree: File, relativePath: String): File {
        if (relativePath.startsWith("/") || relativePath.startsWith("\\")) {
            throw GitFailure("Path is outside the repository")
        }
        val root = workTree.canonicalFile
        val target = File(root, relativePath).canonicalFile
        val rootPrefix = root.path + File.separator
        if (!target.path.startsWith(rootPrefix)) throw GitFailure("Path is outside the repository")
        if (target.path.startsWith(File(root, Constants.DOT_GIT).path + File.separator)) {
            throw GitFailure("Repository metadata cannot be changed here")
        }
        return target
    }

    suspend fun deleteLocalCopy(path: String) = withContext(Dispatchers.IO) {
        val dir = File(path)
        if (dir.exists() && !dir.deleteRecursively()) throw GitFailure("Could not delete $path")
        Unit
    }

    // --------------------------------------------------------------- staging

    suspend fun stage(path: String, files: Collection<String>): List<String> = withContext(Dispatchers.IO) {
        if (files.isEmpty()) return@withContext emptyList()
        val current = settings.current()
        open(path).use { git ->
            val workTree = git.repository.workTree
            if (current.lfsEnabled) LfsSupport.ensureConfigured(git.repository)
            val tracked = if (current.lfsEnabled) {
                LfsSupport.autoTrackLargeFiles(
                    git.repository,
                    files,
                    current.lfsThresholdMb.toLong() * 1024L * 1024L,
                )
            } else {
                emptyList()
            }
            if (tracked.isNotEmpty()) {
                git.add().addFilepattern(".gitattributes").call()
            }
            files.forEach { relative ->
                val file = File(workTree, relative)
                if (file.exists()) {
                    git.add().addFilepattern(relative).call()
                } else {
                    git.rm().addFilepattern(relative).call()
                }
            }
            tracked
        }
    }

    suspend fun stageAll(path: String): List<String> = withContext(Dispatchers.IO) {
        val files = status(path).files.map { it.path }.distinct()
        stage(path, files)
    }

    suspend fun unstage(path: String, files: Collection<String>) = withContext(Dispatchers.IO) {
        open(path).use { git ->
            files.forEach { git.reset().addPath(it).call() }
        }
    }

    suspend fun unstageAll(path: String) = withContext(Dispatchers.IO) {
        open(path).use { git ->
            git.reset().setMode(ResetCommand.ResetType.MIXED).call()
        }
    }

    suspend fun discard(path: String, files: Collection<String>) = withContext(Dispatchers.IO) {
        open(path).use { git ->
            val workTree = git.repository.workTree
            val status = statusOf(git)
            files.forEach { relative ->
                val entry = status.files.firstOrNull { it.path == relative }
                if (entry?.kind == ChangeKind.UNTRACKED) {
                    File(workTree, relative).delete()
                } else {
                    git.checkout().addPath(relative).call()
                }
            }
        }
    }

    // --------------------------------------------------------------- commit

    suspend fun commit(path: String, message: String): CommitEntry = withContext(Dispatchers.IO) {
        val current = settings.current()
        if (!current.identityConfigured) {
            throw GitFailure("Set your name and email in Settings first.")
        }
        if (message.isBlank()) throw GitFailure("Commit message cannot be empty")

        open(path).use { git ->
            val status = statusOf(git)
            if (status.hasConflicts) {
                throw GitFailure("Resolve the conflicts before committing")
            }
            if (status.stagedCount == 0) throw GitFailure("Stage at least one file first")

            val identity = PersonIdent(current.gitName, current.gitEmail)
            try {
                val commit = git.commit()
                    .setMessage(message.trim())
                    .setAuthor(identity)
                    .setCommitter(identity)
                    .call()
                CommitEntry(
                    id = commit.name,
                    shortId = commit.name.take(7),
                    summary = commit.shortMessage,
                    message = commit.fullMessage,
                    author = commit.authorIdent.name,
                    timestamp = commit.commitTime.toLong() * 1000L,
                )
            } catch (e: Throwable) {
                throw translate(e)
            }
        }
    }

    // ----------------------------------------------------------- networking

    suspend fun pull(
        path: String,
        strategy: PullStrategy,
        onProgress: (GitProgress) -> Unit = {},
    ): PullOutcome = withContext(Dispatchers.IO) {
        val current = settings.current()
        open(path).use { git ->
            val repo = git.repository
            val branch = repo.branch ?: throw GitFailure("Detached HEAD: switch to a branch first")
            val remoteUrl = repo.config.getString("remote", "origin", "url")
                ?: throw GitFailure("This repository has no origin remote")
            val before = repo.exactRef("refs/heads/$branch")?.objectId

            val command = git.pull()
                .setRemote("origin")
                .setRemoteBranchName(branch)
                .setProgressMonitor(CallbackProgressMonitor(onProgress))
                .setTransportConfigCallback(auth.transportConfig(remoteUrl))
            auth.credentialsFor(remoteUrl)?.let { command.setCredentialsProvider(it) }
            when (strategy) {
                PullStrategy.MERGE -> Unit
                PullStrategy.REBASE -> command.setRebase(true)
                PullStrategy.FAST_FORWARD_ONLY ->
                    command.setFastForward(MergeCommand.FastForwardMode.FF)
            }

            try {
                command.call()
            } catch (e: Throwable) {
                throw translate(e)
            }

            if (current.lfsEnabled) {
                runCatching { pullLargeFiles(repo, onProgress) }
            }

            val after = repo.exactRef("refs/heads/$branch")?.objectId
            val conflicts = git.status().call().conflicting.toList()
            PullOutcome(
                upToDate = before != null && before == after,
                conflicts = conflicts,
                headId = after?.name,
            )
        }
    }

    suspend fun fetch(path: String, onProgress: (GitProgress) -> Unit = {}) = withContext(Dispatchers.IO) {
        open(path).use { git ->
            val remoteUrl = git.repository.config.getString("remote", "origin", "url")
                ?: throw GitFailure("This repository has no origin remote")
            val command = git.fetch()
                .setRemote("origin")
                .setRemoveDeletedRefs(true)
                .setProgressMonitor(CallbackProgressMonitor(onProgress))
                .setTransportConfigCallback(auth.transportConfig(remoteUrl))
            auth.credentialsFor(remoteUrl)?.let { command.setCredentialsProvider(it) }
            try {
                command.call()
            } catch (e: Throwable) {
                throw translate(e)
            }
        }
        Unit
    }

    suspend fun push(
        path: String,
        onProgress: (GitProgress) -> Unit = {},
    ): PushOutcome = withContext(Dispatchers.IO) {
        val current = settings.current()
        open(path).use { git ->
            val repo = git.repository
            val branch = repo.branch ?: throw GitFailure("Detached HEAD: switch to a branch first")
            val remoteUrl = repo.config.getString("remote", "origin", "url")
                ?: throw GitFailure("This repository has no origin remote")

            if (current.lfsEnabled) {
                val uploaded = runCatching { uploadLargeFiles(repo, onProgress) }.getOrElse { error ->
                    throw GitFailure("Large file upload failed: ${error.message}", error)
                }
                if (uploaded > 0) onProgress(GitProgress("Uploaded $uploaded large file(s)", 1, 1))
            }

            val command = git.push()
                .setRemote("origin")
                .setRefSpecs(RefSpec("refs/heads/$branch:refs/heads/$branch"))
                .setProgressMonitor(CallbackProgressMonitor(onProgress))
                .setTransportConfigCallback(auth.transportConfig(remoteUrl))
            auth.credentialsFor(remoteUrl)?.let { command.setCredentialsProvider(it) }

            val results: Iterable<PushResult> = try {
                command.call()
            } catch (e: Throwable) {
                throw translate(e)
            }

            val rejected = mutableListOf<String>()
            var upToDate = true
            results.forEach { result ->
                result.remoteUpdates.forEach { update ->
                    when (update.status) {
                        RemoteRefUpdate.Status.OK -> upToDate = false
                        RemoteRefUpdate.Status.UP_TO_DATE -> Unit
                        else -> rejected += "${update.remoteName}: ${update.status}" +
                            (update.message?.let { " ($it)" } ?: "")
                    }
                }
            }
            if (rejected.isNotEmpty()) {
                throw GitFailure(rejected.joinToString("\n"))
            }

            rememberUpstream(repo, branch)
            PushOutcome(upToDate = upToDate, headId = repo.exactRef("refs/heads/$branch")?.objectId?.name)
        }
    }

    // ------------------------------------------------------------- branches

    suspend fun checkout(path: String, branch: String, remote: Boolean) = withContext(Dispatchers.IO) {
        val current = settings.current()
        open(path).use { git ->
            val repo = git.repository
            val localName = if (remote) branch.substringAfter('/') else branch
            val existsLocally = repo.exactRef("refs/heads/$localName") != null
            try {
                if (existsLocally) {
                    git.checkout().setName(localName).call()
                } else {
                    git.checkout()
                        .setName(localName)
                        .setCreateBranch(true)
                        .setStartPoint("origin/$localName")
                        .setUpstreamMode(org.eclipse.jgit.api.CreateBranchCommand.SetupUpstreamMode.TRACK)
                        .call()
                }
            } catch (e: Throwable) {
                throw translate(e)
            }
            if (current.lfsEnabled) {
                runCatching { pullLargeFiles(repo) }
            }
        }
        Unit
    }

    suspend fun createBranch(path: String, name: String, startPoint: String? = null) = withContext(Dispatchers.IO) {
        if (name.isBlank()) throw GitFailure("Branch name cannot be empty")
        val current = settings.current()
        open(path).use { git ->
            val repo = git.repository
            val command = git.checkout().setName(name).setCreateBranch(true)
            if (startPoint != null) command.setStartPoint(startPoint)
            try {
                command.call()
            } catch (e: Throwable) {
                throw translate(e)
            }
            if (current.lfsEnabled) {
                runCatching { pullLargeFiles(repo) }
            }
        }
        Unit
    }

    // ------------------------------------------------------------------ LFS

    suspend fun downloadLargeFiles(path: String, onProgress: (GitProgress) -> Unit = {}): Int =
        withContext(Dispatchers.IO) {
            open(path).use { git -> pullLargeFiles(git.repository, onProgress) }
        }

    suspend fun pendingLargeFileCount(path: String): Int = withContext(Dispatchers.IO) {
        open(path).use { LfsSupport.pendingObjectCount(it.repository) }
    }

    suspend fun ensureConfigured(path: String) = withContext(Dispatchers.IO) {
        open(path).use { git ->
            applyIdentity(git.repository)
            LfsSupport.ensureConfigured(git.repository)
        }
        Unit
    }

    private fun pullLargeFiles(repo: Repository, onProgress: (GitProgress) -> Unit = {}): Int {
        val remoteUrl = repo.config.getString("remote", "origin", "url") ?: return 0
        val session = LfsSession.forRepository(repo, auth.lfsAuth(remoteUrl), lfsClient) ?: return 0
        return LfsSupport.pullPointers(repo, session) { completed, total ->
            onProgress(GitProgress("Downloading large files", completed, total))
        }
    }

    private fun uploadLargeFiles(repo: Repository, onProgress: (GitProgress) -> Unit): Int {
        val remoteUrl = repo.config.getString("remote", "origin", "url") ?: return 0
        val session = LfsSession.forRepository(repo, auth.lfsAuth(remoteUrl), lfsClient) ?: return 0
        return LfsSupport.uploadPending(repo, session) { completed, total ->
            onProgress(GitProgress("Uploading large files", completed, total))
        }
    }

    // -------------------------------------------------------------- helpers

    private fun open(path: String): Git = try {
        Git.open(File(path))
    } catch (e: RepositoryNotFoundException) {
        throw GitFailure("Not a Git repository: $path", e)
    }

    private fun info(git: Git): RepoInfo {
        val repo = git.repository
        val branch = repo.branch
        val headId = (branch?.let { repo.exactRef("refs/heads/$it") } ?: repo.exactRef(Constants.HEAD))
            ?.objectId
        var summary: String? = null
        if (headId != null) {
            summary = runCatching {
                RevWalk(repo).use { walk -> walk.parseCommit(headId).shortMessage }
            }.getOrNull()
        }
        val tracking = branch?.let { runCatching { BranchTrackingStatus.of(repo, it) }.getOrNull() }
        return RepoInfo(
            path = repo.workTree.absolutePath,
            name = repo.workTree.name,
            branch = branch,
            remoteUrl = repo.config.getString("remote", "origin", "url"),
            headId = headId?.name,
            headSummary = summary,
            ahead = tracking?.aheadCount ?: 0,
            behind = tracking?.behindCount ?: 0,
            hasRemote = repo.config.getSubsections("remote").contains("origin"),
        )
    }

    private fun statusOf(git: Git): RepoStatus {
        val repo = git.repository
        val branch = repo.branch
        val status = git.status().call()
        val files = mutableListOf<ChangedFile>()
        status.added.forEach { files += ChangedFile(it, ChangeKind.ADDED, staged = true) }
        status.changed.forEach { files += ChangedFile(it, ChangeKind.MODIFIED, staged = true) }
        status.removed.forEach { files += ChangedFile(it, ChangeKind.DELETED, staged = true) }
        status.modified.forEach { files += ChangedFile(it, ChangeKind.MODIFIED, staged = false) }
        status.missing.forEach { files += ChangedFile(it, ChangeKind.DELETED, staged = false) }
        status.untracked.forEach { files += ChangedFile(it, ChangeKind.UNTRACKED, staged = false) }
        status.conflicting.forEach { files += ChangedFile(it, ChangeKind.CONFLICT, staged = false) }
        val tracking = branch?.let { runCatching { BranchTrackingStatus.of(repo, it) }.getOrNull() }
        return RepoStatus(
            branch = branch,
            ahead = tracking?.aheadCount ?: 0,
            behind = tracking?.behindCount ?: 0,
            files = files.distinct().sortedBy { it.path.lowercase() },
        )
    }

    private fun toBranchEntry(ref: Ref, current: String?): BranchEntry? {
        val name = ref.name ?: return null
        return when {
            name.startsWith("refs/heads/") -> {
                val short = name.removePrefix("refs/heads/")
                BranchEntry(short, isRemote = false, isCurrent = short == current)
            }
            name.startsWith("refs/remotes/") -> {
                val short = name.removePrefix("refs/remotes/")
                if (short.endsWith("/HEAD")) null else BranchEntry(short, isRemote = true, isCurrent = false)
            }
            else -> null
        }
    }

    private fun applyIdentity(repo: Repository) {
        val current = settings.cached
        if (!current.identityConfigured) return
        val config = repo.config
        var changed = false
        if (config.getString("user", null, "name") != current.gitName) {
            config.setString("user", null, "name", current.gitName)
            changed = true
        }
        if (config.getString("user", null, "email") != current.gitEmail) {
            config.setString("user", null, "email", current.gitEmail)
            changed = true
        }
        if (changed) config.save()
    }

    private fun rememberUpstream(repo: Repository, branch: String) {
        val config = repo.config
        if (config.getString("branch", branch, "remote") == null) {
            config.setString("branch", branch, "remote", "origin")
            config.setString("branch", branch, "merge", "refs/heads/$branch")
            config.save()
        }
    }

    private fun translate(error: Throwable): GitFailure {
        if (error is GitFailure) return error
        val message = error.message ?: error.toString()
        val lower = message.lowercase()
        return when {
            error is UnknownHostException ||
                error is SocketTimeoutException ||
                lower.contains("unknown host") ||
                lower.contains("unable to resolve host") ||
                lower.contains("connection refused") ||
                lower.contains("connection reset") ||
                lower.contains("timed out") ->
                GitFailure("Network error. Check your connection and try again.", error)
            lower.contains("not authorized") ||
                lower.contains("authentication is required") ||
                lower.contains("authentication not supported") ||
                lower.contains("auth fail") ||
                lower.contains("401") ||
                lower.contains("403") ||
                lower.contains("invalid credentials") ->
                GitFailure("Authentication failed. Check your access token in Settings.", error)
            error is GitAPIException -> GitFailure(message, error)
            error is IOException -> GitFailure(message, error)
            else -> GitFailure(message, error)
        }
    }

    private class CallbackProgressMonitor(
        private val onProgress: (GitProgress) -> Unit,
    ) : ProgressMonitor {
        private var task: String = ""
        private var total: Int = 0

        override fun start(totalTasks: Int) = Unit

        override fun beginTask(title: String?, totalWork: Int) {
            task = title?.trim().orEmpty()
            total = totalWork
            onProgress(GitProgress(task, 0, total))
        }

        override fun update(completed: Int) {
            onProgress(GitProgress(task, completed, total))
        }

        override fun endTask() {
            onProgress(GitProgress(task, total, total))
        }

        override fun isCancelled(): Boolean = false

        override fun showDuration(enabled: Boolean) = Unit
    }

    private companion object {
        const val MAX_EDITABLE_BYTES = 8L * 1024L * 1024L
    }
}
