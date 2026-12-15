package io.github.messosfear.littlegit.ui.repos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.messosfear.littlegit.di.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ReposViewModel(private val container: AppContainer) : ViewModel() {

    data class RepoSummary(
        val path: String,
        val name: String,
        val branch: String,
        val remoteUrl: String?,
        val ahead: Int,
        val behind: Int,
        val missing: Boolean,
    )

    data class UiState(
        val loading: Boolean = true,
        val repos: List<RepoSummary> = emptyList(),
    )

    private val refreshTrigger = MutableStateFlow(0)

    val state: StateFlow<UiState> = combine(container.settings.settings, refreshTrigger) { settings, _ ->
        settings.repoPaths
    }
        .mapLatest { paths ->
            withContext(Dispatchers.IO) {
                UiState(
                    loading = false,
                    repos = paths.sorted().map { summaryOf(it) },
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private suspend fun summaryOf(path: String): RepoSummary {
        val dir = File(path)
        val fallback = RepoSummary(path, dir.name, "", null, 0, 0, missing = !File(dir, ".git").exists())
        return runCatching {
            val info = container.gitOps.repoInfo(path)
            RepoSummary(
                path = info.path,
                name = info.name,
                branch = info.displayBranch,
                remoteUrl = info.remoteUrl,
                ahead = info.ahead,
                behind = info.behind,
                missing = false,
            )
        }.getOrElse { fallback }
    }

    fun refresh() {
        refreshTrigger.value += 1
    }

    fun remove(path: String) {
        viewModelScope.launch { container.settings.removeRepoPath(path) }
    }

    fun deleteLocalCopy(path: String) {
        viewModelScope.launch {
            runCatching { container.gitOps.deleteLocalCopy(path) }
            container.settings.removeRepoPath(path)
        }
    }
}
