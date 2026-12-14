package io.github.messosfear.littlegit.ui.clone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.messosfear.littlegit.R
import io.github.messosfear.littlegit.data.StorageAccess
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.git.GitProgress
import io.github.messosfear.littlegit.git.RemoteUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class CloneViewModel(private val container: AppContainer) : ViewModel() {

    data class UiState(
        val url: String = "",
        val branch: String? = null,
        val branches: List<String> = emptyList(),
        val loadingBranches: Boolean = false,
        val rootDir: File? = null,
        val shallow: Boolean = false,
        val downloadLfs: Boolean = true,
        val busy: Boolean = false,
        val progress: GitProgress? = null,
        val error: String? = null,
        val clonedPath: String? = null,
    ) {
        val repositoryName: String
            get() = RemoteUrl.repoNameFromUrl(url) ?: "repository"

        val destination: File?
            get() = rootDir?.let { File(it, repositoryName) }

        val canClone: Boolean
            get() = !busy && RemoteUrl.looksValid(url) && rootDir != null
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            container.settings.settings.collect { settings ->
                val root = settings.repoRoot?.let(::File) ?: StorageAccess.defaultRepoRoot(container.appContext)
                _state.update { if (it.rootDir == null) it.copy(rootDir = root) else it }
            }
        }
    }

    fun setUrl(url: String) {
        _state.update { it.copy(url = url, error = null) }
    }

    fun setBranch(branch: String?) {
        _state.update { it.copy(branch = branch) }
    }

    fun setShallow(shallow: Boolean) {
        _state.update { it.copy(shallow = shallow) }
    }

    fun setDownloadLfs(download: Boolean) {
        _state.update { it.copy(downloadLfs = download) }
    }

    fun setRoot(dir: File) {
        if (!StorageAccess.isWritable(dir)) {
            _state.update { it.copy(error = container.appContext.getString(R.string.clone_error_not_writable, dir.absolutePath)) }
            return
        }
        _state.update { it.copy(rootDir = dir, error = null) }
    }

    fun useAppFolder() {
        _state.update { it.copy(rootDir = StorageAccess.defaultRepoRoot(container.appContext), error = null) }
    }

    fun setError(message: String?) {
        _state.update { it.copy(error = message) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun loadBranches() {
        val url = _state.value.url
        if (!RemoteUrl.looksValid(url)) {
            _state.update { it.copy(error = container.appContext.getString(R.string.clone_error_invalid_url)) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loadingBranches = true, error = null) }
            runCatching { container.gitOps.listRemoteBranches(url) }
                .onSuccess { branches ->
                    _state.update { it.copy(branches = branches, loadingBranches = false) }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(loadingBranches = false, error = error.message ?: container.appContext.getString(R.string.clone_error_branches))
                    }
                }
        }
    }

    fun clone() {
        val snapshot = _state.value
        if (!snapshot.canClone) return
        val root = snapshot.rootDir ?: return
        val target = uniqueTarget(root, snapshot.repositoryName)
        val branch = snapshot.branch?.takeIf { it.isNotBlank() }

        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null, progress = null) }
            runCatching {
                container.gitOps.clone(
                    url = snapshot.url.trim(),
                    targetDir = target,
                    branch = branch,
                    shallow = snapshot.shallow,
                    downloadLfs = snapshot.downloadLfs,
                ) { progress ->
                    _state.update { it.copy(progress = progress) }
                }
            }.onSuccess { info ->
                container.settings.addRepoPath(info.path)
                _state.update { it.copy(busy = false, progress = null, clonedPath = info.path) }
            }.onFailure { error ->
                _state.update {
                    it.copy(busy = false, progress = null, error = error.message ?: container.appContext.getString(R.string.clone_error_failed))
                }
            }
        }
    }

    private fun uniqueTarget(root: File, baseName: String): File {
        var candidate = File(root, baseName)
        var index = 2
        while (candidate.exists() && candidate.list()?.isNotEmpty() == true) {
            candidate = File(root, "$baseName-$index")
            index++
        }
        return candidate
    }
}
