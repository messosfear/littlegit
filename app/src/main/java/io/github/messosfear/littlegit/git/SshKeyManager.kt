package io.github.messosfear.littlegit.git

import android.content.Context
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.Session
import org.eclipse.jgit.transport.SshSessionFactory
import org.eclipse.jgit.transport.ssh.jsch.JschConfigSessionFactory
import org.eclipse.jgit.transport.ssh.jsch.OpenSshConfig
import org.eclipse.jgit.util.FS
import java.io.File

/**
 * Generates and stores a single RSA key pair in app-private storage and exposes
 * a JSch based session factory for `git@host:` remotes.
 */
class SshKeyManager(context: Context) {

    private val keyDir = File(context.filesDir, "ssh").apply { mkdirs() }
    private val privateKeyFile = File(keyDir, "id_rsa")
    private val publicKeyFile = File(keyDir, "id_rsa.pub")

    @Volatile
    private var cachedFactory: SshSessionFactory? = null

    fun hasKey(): Boolean = privateKeyFile.exists() && privateKeyFile.length() > 0

    fun publicKeyText(): String? =
        if (publicKeyFile.exists()) publicKeyFile.readText().trim() else null

    fun ensureKey(): Boolean {
        if (hasKey()) return false
        generate()
        return true
    }

    @Synchronized
    fun generate() {
        keyDir.mkdirs()
        val jsch = JSch()
        val keyPair = KeyPair.genKeyPair(jsch, KeyPair.RSA, 3072)
        try {
            privateKeyFile.delete()
            publicKeyFile.delete()
            keyPair.writePrivateKey(privateKeyFile.absolutePath)
            keyPair.writePublicKey(publicKeyFile.absolutePath, "littlegit@android")
        } finally {
            keyPair.dispose()
            jsch.removeAllIdentity()
        }
        cachedFactory = null
    }

    fun deleteKey() {
        privateKeyFile.delete()
        publicKeyFile.delete()
        cachedFactory = null
    }

    fun sessionFactory(): SshSessionFactory? {
        if (!hasKey()) return null
        return cachedFactory ?: AppJschSessionFactory(privateKeyFile).also { cachedFactory = it }
    }

    private class AppJschSessionFactory(private val keyFile: File) : JschConfigSessionFactory() {

        override fun createDefaultJSch(fs: FS): JSch {
            val jsch = super.createDefaultJSch(fs)
            jsch.addIdentity(keyFile.absolutePath)
            return jsch
        }

        override fun configure(hc: OpenSshConfig.Host, session: Session) {
            session.setConfig("StrictHostKeyChecking", "no")
            session.setConfig("PreferredAuthentications", "publickey")
            session.setConfig("ServerAliveInterval", "30")
        }
    }
}
