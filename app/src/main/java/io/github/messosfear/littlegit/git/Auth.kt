package io.github.messosfear.littlegit.git

import io.github.messosfear.littlegit.data.TokenEntry
import io.github.messosfear.littlegit.lfs.LfsAuth
import org.eclipse.jgit.api.TransportConfigCallback
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.SshTransport
import org.eclipse.jgit.transport.Transport
import org.eclipse.jgit.transport.TransportHttp
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider

/**
 * Resolves credentials for a remote URL from the token store. Tokens are stored
 * per host, so a self hosted GitLab instance can use a different token than
 * github.com.
 */
class AuthResolver(
    private val tokens: () -> List<TokenEntry>,
    private val sshSessionFactory: () -> org.eclipse.jgit.transport.SshSessionFactory?,
) {

    fun tokenFor(url: String): TokenEntry? {
        val host = RemoteUrl.host(url)?.lowercase() ?: return null
        val all = tokens()
        return all.firstOrNull { it.host.equals(host, ignoreCase = true) }
            ?: all.firstOrNull { host.endsWith(".${it.host.lowercase()}") }
    }

    fun credentialsFor(url: String): CredentialsProvider? {
        val entry = tokenFor(url) ?: return null
        val username = entry.username.ifBlank { RemoteUrl.defaultUsername(RemoteUrl.host(url)) }
        return UsernamePasswordCredentialsProvider(username, entry.token)
    }

    fun lfsAuth(url: String): LfsAuth? {
        val entry = tokenFor(url) ?: return null
        val username = entry.username.ifBlank { RemoteUrl.defaultUsername(RemoteUrl.host(url)) }
        return LfsAuth(username, entry.token)
    }

    fun transportConfig(url: String): TransportConfigCallback = TransportConfigCallback { transport ->
        configure(transport, url)
    }

    private fun configure(transport: Transport, url: String) {
        when (transport) {
            is SshTransport -> {
                val factory = sshSessionFactory()
                    ?: throw GitFailure("No SSH key found. Generate one in Settings.")
                transport.sshSessionFactory = factory
            }
            is TransportHttp -> transport.setTimeout(90)
        }
    }
}
