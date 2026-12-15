package io.github.messosfear.littlegit.di

import android.content.Context
import io.github.messosfear.littlegit.data.SettingsRepository
import io.github.messosfear.littlegit.git.AuthResolver
import io.github.messosfear.littlegit.git.GitOps
import io.github.messosfear.littlegit.git.SshKeyManager
import io.github.messosfear.littlegit.lfs.LfsClient
import io.github.messosfear.littlegit.lfs.LfsRuntime
import io.github.messosfear.littlegit.lfs.LfsSession

class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    val settings = SettingsRepository(context)
    val sshKeys = SshKeyManager(context)
    val lfsClient = LfsClient()

    val auth = AuthResolver(
        tokens = { settings.tokens.value },
        sshSessionFactory = { sshKeys.sessionFactory() },
    )

    val gitOps = GitOps(settings, auth, lfsClient)

    init {
        LfsRuntime.install()
        LfsRuntime.setSessionProvider { repository ->
            if (!settings.cached.lfsEnabled) return@setSessionProvider null
            val remoteUrl = repository.config.getString("remote", "origin", "url")
                ?: return@setSessionProvider null
            LfsSession.forRepository(repository, auth.lfsAuth(remoteUrl), lfsClient)
        }
    }
}
