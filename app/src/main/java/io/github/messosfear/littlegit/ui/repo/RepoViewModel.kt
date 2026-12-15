package io.github.messosfear.littlegit.ui.repo

import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.messosfear.littlegit.R
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.git.BranchEntry
import io.github.messosfear.littlegit.git.CommitEntry
import io.github.messosfear.littlegit.git.FileEntry
import io.github.messosfear.littlegit.git.GitFailure
import io.github.messosfear.littlegit.git.GitProgress
import io.github.messosfear.littlegit.git.PullStrategy
import io.github.messosfear.littlegit.git.RepoInfo
import io.github.messosfear.littlegit.git.RepoStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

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
        val outsideDir: String? = null,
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
        val browsingOutside: Boolean get() = outsideDir != null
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
        runCatching { snapshot(_state.value.currentDir, _state.value.outsideDir) }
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

    private suspend fun snapshot(dir: String, outsideDir: String?): Snapshot {
        val info = container.gitOps.repoInfo(repoPath)
        val status = container.gitOps.status(repoPath)
        val branches = container.gitOps.branches(repoPath)
        val commits = container.gitOps.log(repoPath, 60)
        val files = if (outsideDir != null) {
            listOutside(outsideDir)
        } else {
            runCatching { container.gitOps.listFiles(repoPath, dir) }.getOrDefault(emptyList())
        }
        val pending = if (container.settings.cached.lfsEnabled) {
            runCatching { container.gitOps.pendingLargeFileCount(repoPath) }.getOrDefault(0)
        } else {
            0
        }
        return Snapshot(info, status, branches, commits, files, pending)
    }

    fun openDir(dir: String) {
        _state.update { it.copy(currentDir = dir, outsideDir = null) }
        refreshFiles()
    }

    /**
     * Parent of the current directory, walking past the repository root into
     * the folder that holds the project, like `/..` in a file manager.
     */
    fun goUp() {
        val outside = _state.value.outsideDir
        if (outside != null) {
            val parent = File(outside).parentFile ?: return
            if (parent.absolutePath == outside) return
            _state.update { it.copy(outsideDir = parent.absolutePath) }
            refreshFiles()
            return
        }
        val dir = _state.value.currentDir
        if (dir.isNotEmpty()) {
            openDir(dir.substringBeforeLast('/', ""))
            return
        }
        val parent = File(repoPath).parentFile ?: return
        _state.update { it.copy(outsideDir = parent.absolutePath) }
        refreshFiles()
    }

    fun openOutsideDir(dir: String) {
        _state.update { it.copy(outsideDir = dir) }
        refreshFiles()
    }

    fun enterProject() {
        _state.update { it.copy(currentDir = "", outsideDir = null) }
        refreshFiles()
    }

    private fun refreshFiles() {
        viewModelScope.launch {
            val current = _state.value
            val files = current.outsideDir?.let { listOutside(it) }
                ?: runCatching { container.gitOps.listFiles(repoPath, current.currentDir) }.getOrDefault(emptyList())
            _state.update { it.copy(files = files) }
        }
    }

    private fun listOutside(dir: String): List<FileEntry> =
        File(dir).listFiles()
            ?.filter { it.name != ".git" }
            ?.map {
                FileEntry(
                    name = it.name,
                    relativePath = it.absolutePath,
                    isDirectory = it.isDirectory,
                    size = if (it.isFile) it.length() else 0L,
                    status = null,
                )
            }
            ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            .orEmpty()

    private fun childPath(dir: String, name: String): String =
        if (dir.isEmpty()) name else "$dir/$name"

    fun createFile(dir: String, name: String) = runOperation(str(R.string.repo_busy_creating)) {
        container.gitOps.createFile(repoPath, childPath(dir, name))
        str(R.string.files_created, name)
    }

    fun createDirectory(dir: String, name: String) = runOperation(str(R.string.repo_busy_creating)) {
        container.gitOps.createDirectory(repoPath, childPath(dir, name))
        str(R.string.files_created, name)
    }

    fun rename(entry: FileEntry, newName: String) = runOperation(str(R.string.repo_busy_renaming)) {
        val parent = entry.relativePath.substringBeforeLast('/', "")
        container.gitOps.rename(repoPath, entry.relativePath, childPath(parent, newName))
        str(R.string.files_renamed, entry.name, newName)
    }

    fun delete(entry: FileEntry) = runOperation(str(R.string.repo_busy_deleting)) {
        container.gitOps.delete(repoPath, listOf(entry.relativePath))
        str(R.string.files_deleted, entry.name)
    }

    fun importFile(dir: String, uri: Uri) {
        val name = displayName(uri)
        if (name == null) {
            _state.update { it.copy(error = str(R.string.files_import_failed)) }
            return
        }
        runOperation(str(R.string.repo_busy_importing)) {
            val stream = container.appContext.contentResolver.openInputStream(uri)
                ?: throw GitFailure(str(R.string.files_import_failed))
            container.gitOps.importFile(repoPath, dir, name, stream)
            str(R.string.files_imported, name)
        }
    }

    private fun displayName(uri: Uri): String? {
        val resolver = container.appContext.contentResolver
        val queried = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        return queried ?: uri.lastPathSegment?.substringAfterLast('/')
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
