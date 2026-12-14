package io.github.messosfear.littlegit.data

/**
 * Read access to settings for code that must also run on a plain JVM (tests)
 * and inside JGit callbacks that cannot suspend.
 */
interface SettingsSource {
    suspend fun current(): AppSettings
    val cached: AppSettings
}
