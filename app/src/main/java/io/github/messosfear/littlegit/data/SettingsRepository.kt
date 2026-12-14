package io.github.messosfear.littlegit.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.messosfear.littlegit.git.PullStrategy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val gitName: String = "",
    val gitEmail: String = "",
    val repoRoot: String? = null,
    val lfsEnabled: Boolean = true,
    val lfsThresholdMb: Int = 5,
    val sshUsername: String = "git",
    val pullStrategy: PullStrategy = PullStrategy.MERGE,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val editorFontSizeSp: Float = 13f,
    val editorWordWrap: Boolean = true,
    val repoPaths: Set<String> = emptySet(),
) {
    val identityConfigured: Boolean
        get() = gitName.isNotBlank() && gitEmail.isNotBlank()
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "littlegit_settings")

class SettingsRepository(context: Context) : SettingsSource {

    private val dataStore = context.settingsDataStore
    private val cipher = SecretCipher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settings: Flow<AppSettings> = dataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
            AppSettings(
                gitName = prefs[KEY_NAME].orEmpty(),
                gitEmail = prefs[KEY_EMAIL].orEmpty(),
                repoRoot = prefs[KEY_REPO_ROOT]?.takeIf { it.isNotBlank() },
                lfsEnabled = prefs[KEY_LFS_ENABLED] ?: true,
                lfsThresholdMb = prefs[KEY_LFS_THRESHOLD] ?: 5,
                sshUsername = prefs[KEY_SSH_USERNAME] ?: "git",
                pullStrategy = prefs[KEY_PULL_STRATEGY]?.let { runCatching { PullStrategy.valueOf(it) }.getOrNull() }
                    ?: PullStrategy.MERGE,
                themeMode = prefs[KEY_THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                    ?: ThemeMode.SYSTEM,
                editorFontSizeSp = prefs[KEY_EDITOR_FONT_SIZE] ?: 13f,
                editorWordWrap = prefs[KEY_EDITOR_WRAP] ?: true,
                repoPaths = prefs[KEY_REPOS] ?: emptySet(),
            )
        }

    /** Snapshot of decrypted tokens for code paths that cannot suspend (JGit filters). */
    val tokens = MutableStateFlow<List<TokenEntry>>(emptyList())

    /** Last emitted settings, for code paths that cannot suspend. */
    @Volatile
    override var cached: AppSettings = AppSettings()
        private set

    init {
        scope.launch {
            settings.collect { cached = it }
        }
        scope.launch {
            dataStore.data.collect { prefs ->
                tokens.value = decodeTokens(prefs[KEY_TOKENS])
            }
        }
    }

    override suspend fun current(): AppSettings = settings.first()

    suspend fun setIdentity(name: String, email: String) = edit {
        it[KEY_NAME] = name.trim()
        it[KEY_EMAIL] = email.trim()
    }

    suspend fun setRepoRoot(path: String?) = edit {
        if (path.isNullOrBlank()) it.remove(KEY_REPO_ROOT) else it[KEY_REPO_ROOT] = path
    }

    suspend fun setLfsEnabled(enabled: Boolean) = edit { it[KEY_LFS_ENABLED] = enabled }

    suspend fun setLfsThresholdMb(mb: Int) = edit { it[KEY_LFS_THRESHOLD] = mb.coerceIn(1, 2048) }

    suspend fun setSshUsername(username: String) = edit { it[KEY_SSH_USERNAME] = username.trim() }

    suspend fun setPullStrategy(strategy: PullStrategy) = edit { it[KEY_PULL_STRATEGY] = strategy.name }

    suspend fun setThemeMode(mode: ThemeMode) = edit { it[KEY_THEME] = mode.name }

    suspend fun setEditorFontSize(sp: Float) = edit { it[KEY_EDITOR_FONT_SIZE] = sp.coerceIn(9f, 28f) }

    suspend fun setEditorWordWrap(enabled: Boolean) = edit { it[KEY_EDITOR_WRAP] = enabled }

    suspend fun addRepoPath(path: String) = edit { it[KEY_REPOS] = (it[KEY_REPOS] ?: emptySet()) + path }

    suspend fun removeRepoPath(path: String) = edit { it[KEY_REPOS] = (it[KEY_REPOS] ?: emptySet()) - path }

    suspend fun saveToken(entry: TokenEntry) = edit { prefs ->
        val existing = decodeTokens(prefs[KEY_TOKENS])
            .filterNot { it.host.equals(entry.host, ignoreCase = true) }
        prefs[KEY_TOKENS] = encodeTokens(existing + entry)
    }

    suspend fun deleteToken(host: String) = edit { prefs ->
        val existing = decodeTokens(prefs[KEY_TOKENS])
            .filterNot { it.host.equals(host, ignoreCase = true) }
        if (existing.isEmpty()) prefs.remove(KEY_TOKENS) else prefs[KEY_TOKENS] = encodeTokens(existing)
    }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        dataStore.edit { block(it) }
    }

    private fun encodeTokens(entries: List<TokenEntry>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("host", entry.host)
                    .put("username", entry.username)
                    .put("token", cipher.encrypt(entry.token))
            )
        }
        return array.toString()
    }

    private fun decodeTokens(raw: String?): List<TokenEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val host = obj.optString("host").takeIf { it.isNotBlank() } ?: continue
                    val encrypted = obj.optString("token")
                    val token = runCatching { cipher.decrypt(encrypted) }.getOrNull() ?: continue
                    add(TokenEntry(host, obj.optString("username"), token))
                }
            }
        }.getOrDefault(emptyList())
    }

    private companion object {
        val KEY_NAME = stringPreferencesKey("git_name")
        val KEY_EMAIL = stringPreferencesKey("git_email")
        val KEY_REPO_ROOT = stringPreferencesKey("repo_root")
        val KEY_LFS_ENABLED = booleanPreferencesKey("lfs_enabled")
        val KEY_LFS_THRESHOLD = intPreferencesKey("lfs_threshold_mb")
        val KEY_SSH_USERNAME = stringPreferencesKey("ssh_username")
        val KEY_PULL_STRATEGY = stringPreferencesKey("pull_strategy")
        val KEY_THEME = stringPreferencesKey("theme_mode")
        val KEY_EDITOR_FONT_SIZE = floatPreferencesKey("editor_font_size")
        val KEY_EDITOR_WRAP = booleanPreferencesKey("editor_word_wrap")
        val KEY_REPOS = stringSetPreferencesKey("repos")
        val KEY_TOKENS = stringPreferencesKey("tokens")
    }
}
