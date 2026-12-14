package io.github.messosfear.littlegit.ui.repo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.messosfear.littlegit.R
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.git.BranchEntry
import io.github.messosfear.littlegit.git.CommitEntry
import io.github.messosfear.littlegit.git.FileEntry
import io.github.messosfear.littlegit.git.GitProgress
import io.github.messosfear.littlegit.git.PullStrategy
import io.github.messosfear.littlegit.git.RepoInfo
import io.github.messosfear.littlegit.git.RepoStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RepoViewModel(
    private val container: AppContainer,
    val repoPath: String,
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val info: RepoInfo? = null,
        val status: RepoStatus? = null,
        val branches: List<BranchEntry> = emptyList(),
        val commits: List<CommitEntry> = emptyList(),
        val files: List<FileEntry> = emptyList(),
        val currentDir: String = "",
        val busyLabel: String? = null,
        val progress: GitProgress? = null,
        val message: String? = null,
        val error: String? = null,
        val lfsPending: Int = 0,
        val lfsEnabled: Boolean = true,
        val pullStrategy: PullStrategy = PullStrategy.MERGE,
        val finished: Boolean = false,
    ) {
        val busy: Boolean get() = busyLabel != null
        val stagedCount: Int get() = status?.stagedCount ?: 0
    }

    private data class Snapshot(
        val info: RepoInfo,
        val status: RepoStatus,
        val branches: List<BranchEntry>,
        val commits: List<CommitEntry>,
        val files: List<FileEntry>,
        val pendingLfs: Int,
    )

    private fun str(id: Int, vararg args: Any): String =
        container.appContext.getString(id, *args)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        refresh()
        viewModelScope.launch {
            container.settings.settings.collect { settings ->
                _state.update {
                    it.copy(lfsEnabled = settings.lfsEnabled, pullStrategy = settings.pullStrategy)
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            if (_state.value.info == null) _state.update { it.copy(loading = true) }
            applySnapshot()
        }
    }

    private suspend fun applySnapshot() {
        runCatching { snapshot(_state.value.currentDir) }
            .onSuccess { snap ->
                _state.update {
                    it.copy(
                        loading = false,
                        info = snap.info,
                        status = snap.status,
                        branches = snap.branches,
                        commits = snap.commits,
                        files = snap.files,
                        lfsPending = snap.pendingLfs,
                        error = null,
                    )
                }
            }
            .onFailure { error ->
                _state.update { it.copy(loading = false, error = error.message ?: str(R.string.repo_open_failed)) }
            }
    }

    private suspend fun snapshot(dir: String): Snapshot {
        val info = container.gitOps.repoInfo(repoPath)
        val status = container.gitOps.status(repoPath)
        val branches = container.gitOps.branches(repoPath)
        val commits = container.gitOps.log(repoPath, 60)
        val files = runCatching { container.gitOps.listFiles(repoPath, dir) }.getOrDefault(emptyList())
        val pending = if (container.settings.cached.lfsEnabled) {
            runCatching { container.gitOps.pendingLargeFileCount(repoPath) }.getOrDefault(0)
        } else {
            0
        }
        return Snapshot(info, status, branches, commits, files, pending)
    }

    fun openDir(dir: String) {
        _state.update { it.copy(currentDir = dir) }
        viewModelScope.launch {
            runCatching { container.gitOps.listFiles(repoPath, dir) }
                .onSuccess { files -> _state.update { it.copy(files = files) } }
                .onFailure { error -> _state.update { it.copy(error = error.message) } }
        }
    }

    fun stage(paths: Collection<String>) = runOperation(str(R.string.repo_busy_staging)) {
        val tracked = container.gitOps.stage(repoPath, paths)
        if (tracked.isEmpty()) null else str(R.string.repo_tracking_large, tracked.joinToString(", "))
    }

    fun unstage(paths: Collection<String>) = runOperation(str(R.string.repo_busy_unstaging)) {
        container.gitOps.unstage(repoPath, paths)
        null
    }

    fun stageAll() = runOperation(str(R.string.repo_busy_staging)) {
        val tracked = container.gitOps.stageAll(repoPath)
        if (tracked.isEmpty()) null else str(R.string.repo_tracking_large, tracked.joinToString(", "))
    }

    fun unstageAll() = runOperation(str(R.string.repo_busy_unstaging)) {
        container.gitOps.unstageAll(repoPath)
        null
    }

    fun discard(paths: Collection<String>) = runOperation(str(R.string.repo_busy_discarding)) {
        container.gitOps.discard(repoPath, paths)
        null
    }

    fun commit(message: String) = runOperation(str(R.string.repo_busy_committing)) {
        val commit = container.gitOps.commit(repoPath, message)
        str(R.string.repo_committed, commit.shortId)
    }

    fun pull() = runOperation(str(R.string.repo_busy_pulling)) { progress ->
        val outcome = container.gitOps.pull(repoPath, _state.value.pullStrategy, progress)
        when {
            outcome.conflicts.isNotEmpty() -> str(R.string.repo_conflicts, outcome.conflicts.size)
            outcome.upToDate -> str(R.string.repo_up_to_date)
            else -> str(R.string.repo_pulled, outcome.headId?.take(7).orEmpty()).trim()
        }
    }

    fun push() = runOperation(str(R.string.repo_busy_pushing)) { progress ->
        val outcome = container.gitOps.push(repoPath, progress)
        if (outcome.upToDate) str(R.string.repo_everything_up_to_date) else str(R.string.repo_pushed, outcome.headId?.take(7).orEmpty()).trim()
    }

    fun fetch() = runOperation(str(R.string.repo_busy_fetching)) { progress ->
        container.gitOps.fetch(repoPath, progress)
        null
    }

    fun downloadLargeFiles() = runOperation(str(R.string.repo_busy_lfs)) { progress ->
        val count = container.gitOps.downloadLargeFiles(repoPath, progress)
        str(R.string.repo_lfs_downloaded, count)
    }

    fun checkout(branch: BranchEntry) = runOperation(str(R.string.repo_busy_switch_branch)) {
        container.gitOps.checkout(repoPath, branch.name, branch.isRemote)
        str(R.string.repo_branch_switched, branch.name)
    }

    fun createBranch(name: String) = runOperation(str(R.string.repo_busy_create_branch)) {
        container.gitOps.createBranch(repoPath, name)
        str(R.string.repo_branch_created, name)
    }

    fun removeFromList() {
        viewModelScope.launch {
            container.settings.removeRepoPath(repoPath)
            _state.update { it.copy(finished = true) }
        }
    }

    fun deleteLocalCopy() {
        viewModelScope.launch {
            runCatching { container.gitOps.deleteLocalCopy(repoPath) }
            container.settings.removeRepoPath(repoPath)
            _state.update { it.copy(finished = true) }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun runOperation(label: String, block: suspend ((GitProgress) -> Unit) -> String?) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busyLabel = label, progress = null, error = null) }
            try {
                val message = block { progress -> _state.update { it.copy(progress = progress) } }
                _state.update { it.copy(busyLabel = null, progress = null, message = message) }
                applySnapshot()
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        busyLabel = null,
                        progress = null,
                        error = error.message ?: str(R.string.repo_operation_failed),
                    )
                }
            }
        }
    }
}
