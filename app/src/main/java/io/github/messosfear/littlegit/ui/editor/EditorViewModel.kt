package io.github.messosfear.littlegit.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.messosfear.littlegit.R
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.editor.EditorLanguageSupport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class EditorViewModel(
    private val container: AppContainer,
    private val repoPath: String,
    private val filePath: String,
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val fileName: String = "",
        val content: String? = null,
        val binary: Boolean = false,
        val tooLarge: Boolean = false,
        val size: Long = 0,
        val dirty: Boolean = false,
        val busy: Boolean = false,
        val message: String? = null,
        val error: String? = null,
        val version: Int = 0,
    )

    private val _state = MutableStateFlow(UiState(fileName = filePath.substringAfterLast('/')))
    val state: StateFlow<UiState> = _state.asStateFlow()

    val languageId: String? = EditorLanguageSupport.languageIdFor(filePath.substringAfterLast('/'))

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching { container.gitOps.readFile(repoPath, filePath) }
                .onSuccess { content ->
                    _state.update {
                        it.copy(
                            loading = false,
                            fileName = filePath.substringAfterLast('/'),
                            content = content.text,
                            binary = content.binary,
                            tooLarge = content.text == null && !content.binary,
                            size = content.size,
                            dirty = false,
                            version = it.version + 1,
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { it.copy(loading = false, error = error.message) }
                }
        }
    }

    fun onEdited() {
        if (!_state.value.dirty) _state.update { it.copy(dirty = true) }
    }

    fun save(text: String) {
        if (_state.value.content == null) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            runCatching { container.gitOps.writeFile(repoPath, filePath, text) }
                .onSuccess {
                    _state.update { current ->
                        current.copy(
                            busy = false,
                            dirty = false,
                            content = text,
                            size = text.toByteArray().size.toLong(),
                            message = container.appContext.getString(R.string.editor_saved, current.fileName),
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { it.copy(busy = false, error = error.message) }
                }
        }
    }

    fun stage() {
        viewModelScope.launch {
            runCatching { container.gitOps.stage(repoPath, listOf(filePath)) }
                .onSuccess { _state.update { it.copy(message = container.appContext.getString(R.string.editor_staged, it.fileName)) } }
                .onFailure { error -> _state.update { it.copy(error = error.message) } }
        }
    }

    fun revert() {
        viewModelScope.launch {
            runCatching { container.gitOps.discard(repoPath, listOf(filePath)) }
                .onSuccess { load() }
                .onFailure { error -> _state.update { it.copy(error = error.message) } }
        }
    }

    fun setWordWrap(enabled: Boolean) {
        viewModelScope.launch { container.settings.setEditorWordWrap(enabled) }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }
}
