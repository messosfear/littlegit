package io.github.messosfear.littlegit.git

import org.eclipse.jgit.transport.URIish

/**
 * Helpers for the URL shapes git hosts actually use, including the scp-like
 * `git@host:owner/repo.git` form that [URIish] keeps as a path.
 */
object RemoteUrl {

    private val scpLike = Regex("^([^/@:]+)@([^:/]+):(.*)$")

    fun host(url: String): String? {
        scpLike.find(url.trim())?.let { return it.groupValues[2] }
        return runCatching { URIish(url.trim()).host }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun isSsh(url: String): Boolean {
        val trimmed = url.trim()
        if (scpLike.matches(trimmed)) return true
        val scheme = runCatching { URIish(trimmed).scheme }.getOrNull()
        return scheme.equals("ssh", ignoreCase = true) ||
            scheme.equals("git+ssh", ignoreCase = true) ||
            scheme.equals("ssh+git", ignoreCase = true)
    }

    fun isHttp(url: String): Boolean {
        val scheme = runCatching { URIish(url.trim()).scheme }.getOrNull()
        return scheme.equals("https", ignoreCase = true) || scheme.equals("http", ignoreCase = true)
    }

    fun looksValid(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        if (scpLike.matches(trimmed)) return true
        val uri = runCatching { URIish(trimmed) }.getOrNull() ?: return false
        if (uri.scheme.equals("file", ignoreCase = true)) return !uri.path.isNullOrBlank()
        return uri.host != null && uri.path != null && uri.path != "/"
    }

    /** `https://host/path` for any remote, used to derive the LFS endpoint. */
    fun httpsOrigin(url: String): String? {
        val trimmed = url.trim().removeSuffix("/")
        scpLike.find(trimmed)?.let { match ->
            return "https://${match.groupValues[2]}/${match.groupValues[3].trimStart('/')}"
        }
        val uri = runCatching { URIish(trimmed) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        val path = (uri.path ?: "").trimStart('/')
        if (path.isEmpty()) return null
        val port = if (uri.port > 0 && uri.port != 443 && uri.port != 22) ":${uri.port}" else ""
        return "https://$host$port/$path"
    }

    fun lfsEndpoint(url: String): String? {
        val origin = httpsOrigin(url)?.removeSuffix(".git") ?: return null
        return "$origin.git/info/lfs"
    }

    /** Host-specific default basic-auth usernames used by token authentication. */
    fun defaultUsername(host: String?): String {
        val h = host?.lowercase() ?: return "git"
        return when {
            h == "github.com" || h.endsWith(".github.com") -> "x-access-token"
            h.contains("gitlab") -> "oauth2"
            h == "bitbucket.org" -> "x-token-auth"
            h == "codeberg.org" || h.contains("gitea") -> "git"
            h.contains("launchpad") -> "git"
            h == "dev.azure.com" || h.contains("visualstudio.com") -> "git"
            else -> "git"
        }
    }

    fun repoNameFromUrl(url: String): String? {
        val trimmed = url.trim().removeSuffix("/")
        val path = scpLike.find(trimmed)?.groupValues?.get(3)
            ?: runCatching { URIish(trimmed).path }.getOrNull()
            ?: return null
        return path.trim('/').substringAfterLast('/').removeSuffix(".git").takeIf { it.isNotBlank() }
    }
}
