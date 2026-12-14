package io.github.messosfear.littlegit.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.messosfear.littlegit.R
import io.github.messosfear.littlegit.data.AppSettings
import io.github.messosfear.littlegit.data.ThemeMode
import io.github.messosfear.littlegit.data.TokenEntry
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.git.PullStrategy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val settings: StateFlow<AppSettings> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val tokens: StateFlow<List<TokenEntry>> = container.settings.tokens

    private val _sshKey = MutableStateFlow(container.sshKeys.publicKeyText())
    val sshKey: StateFlow<String?> = _sshKey.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun setIdentity(name: String, email: String) {
        viewModelScope.launch {
            container.settings.setIdentity(name, email)
            _message.value = container.appContext.getString(R.string.settings_identity_saved)
        }
    }

    fun setRepoRoot(path: String?) {
        viewModelScope.launch { container.settings.setRepoRoot(path) }
    }

    fun setLfsEnabled(enabled: Boolean) {
        viewModelScope.launch { container.settings.setLfsEnabled(enabled) }
    }

    fun setLfsThreshold(mb: Int) {
        viewModelScope.launch { container.settings.setLfsThresholdMb(mb) }
    }

    fun setPullStrategy(strategy: PullStrategy) {
        viewModelScope.launch { container.settings.setPullStrategy(strategy) }
    }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { container.settings.setThemeMode(mode) }
    }

    fun setEditorFontSize(sp: Float) {
        viewModelScope.launch { container.settings.setEditorFontSize(sp) }
    }

    fun setEditorWordWrap(enabled: Boolean) {
        viewModelScope.launch { container.settings.setEditorWordWrap(enabled) }
    }

    fun setSshUsername(username: String) {
        viewModelScope.launch { container.settings.setSshUsername(username) }
    }

    fun saveToken(host: String, username: String, token: String) {
        viewModelScope.launch {
            val entry = TokenEntry(host.trim().lowercase(), username.trim(), token.trim())
            container.settings.saveToken(entry)
            _message.value = container.appContext.getString(R.string.settings_token_saved, entry.host)
        }
    }

    fun deleteToken(host: String) {
        viewModelScope.launch {
            container.settings.deleteToken(host)
            _message.value = container.appContext.getString(R.string.settings_token_removed)
        }
    }

    fun generateSshKey() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.sshKeys.generate() }
            _sshKey.value = container.sshKeys.publicKeyText()
            _message.value = container.appContext.getString(R.string.settings_ssh_generated)
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}
