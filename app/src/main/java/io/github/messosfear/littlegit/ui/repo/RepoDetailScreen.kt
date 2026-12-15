package io.github.messosfear.littlegit.ui.repo

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.messosfear.littlegit.R
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.git.BranchEntry
import io.github.messosfear.littlegit.git.ChangedFile
import io.github.messosfear.littlegit.git.CommitEntry
import io.github.messosfear.littlegit.git.FileEntry
import io.github.messosfear.littlegit.ui.LocalAppContainer
import io.github.messosfear.littlegit.ui.components.ConfirmDialog
import io.github.messosfear.littlegit.ui.components.EmptyState
import io.github.messosfear.littlegit.ui.components.ProgressPanel
import io.github.messosfear.littlegit.ui.components.StatusLetter
import io.github.messosfear.littlegit.ui.components.TextInputDialog
import io.github.messosfear.littlegit.util.formatBytes
import io.github.messosfear.littlegit.util.formatRelativeTime
import io.github.messosfear.littlegit.util.shortenPath

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoDetailScreen(
    repoPath: String,
    onBack: () -> Unit,
    onOpenFile: (String, String) -> Unit,
    container: AppContainer = LocalAppContainer.current,
) {
    val viewModel: RepoViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = repoPath) {
        RepoViewModel(container, repoPath)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    var branchSheetOpen by remember { mutableStateOf(false) }
    var commitDialogOpen by remember { mutableStateOf(false) }
    var newBranchDialogOpen by remember { mutableStateOf(false) }
    var discardTarget by remember { mutableStateOf<ChangedFile?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }
    LaunchedEffect(state.error) {
        state.error?.let { error ->
            snackbarHostState.showSnackbar(error)
            viewModel.clearError()
        }
    }
    LaunchedEffect(state.finished) {
        if (state.finished) onBack()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.info?.name ?: stringResource(R.string.repository),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::refresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.repo_actions),
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.fetch)) },
                                onClick = {
                                    menuOpen = false
                                    viewModel.fetch()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.repo_lfs_pull)) },
                                leadingIcon = { Icon(Icons.Filled.CloudDownload, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    viewModel.downloadLargeFiles()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.repo_remove)) },
                                onClick = {
                                    menuOpen = false
                                    confirmRemove = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.repo_delete_local)) },
                                leadingIcon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.loading -> Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            state.info == null -> Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyState(
                    title = stringResource(R.string.files_no_repo),
                    body = state.error ?: repoPath,
                    actionLabel = stringResource(R.string.repo_remove),
                    onAction = viewModel::removeFromList,
                )
            }

            else -> Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                RepoHeader(
                    state = state,
                    onPull = viewModel::pull,
                    onPush = viewModel::push,
                    onBranchClick = { branchSheetOpen = true },
                )

                state.busyLabel?.let { label ->
                    ProgressPanel(
                        label = label,
                        progress = state.progress,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                TabRow(selectedTabIndex = tab) {
                    Tab(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        text = { Text(stringResource(R.string.tab_changes)) },
                    )
                    Tab(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        text = { Text(stringResource(R.string.tab_files)) },
                    )
                    Tab(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        text = { Text(stringResource(R.string.tab_history)) },
                    )
                }

                Box(Modifier.weight(1f)) {
                    when (tab) {
                        0 -> ChangesTab(
                            state = state,
                            onStage = { viewModel.stage(listOf(it)) },
                            onUnstage = { viewModel.unstage(listOf(it)) },
                            onStageAll = viewModel::stageAll,
                            onUnstageAll = viewModel::unstageAll,
                            onCommitClick = { commitDialogOpen = true },
                            onOpen = { file -> onOpenFile(repoPath, file.path) },
                            onDiscard = { discardTarget = it },
                        )

                        1 -> FilesTab(
                            state = state,
                            onOpenDir = viewModel::openDir,
                            onOpenOutsideDir = viewModel::openOutsideDir,
                            onOpenFile = { onOpenFile(repoPath, it) },
                            onGoUp = viewModel::goUp,
                            onEnterProject = viewModel::enterProject,
                            onCreateFile = viewModel::createFile,
                            onCreateFolder = viewModel::createDirectory,
                            onImportFile = viewModel::importFile,
                            onRename = viewModel::rename,
                            onDelete = viewModel::delete,
                        )

                        else -> HistoryTab(commits = state.commits)
                    }
                }
            }
        }
    }

    if (commitDialogOpen) {
        var message by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { commitDialogOpen = false },
            title = { Text(stringResource(R.string.commit)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.commit_staged_count, state.stagedCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it },
                        label = { Text(stringResource(R.string.commit_message_label)) },
                        placeholder = { Text(stringResource(R.string.commit_message_hint)) },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = message.isNotBlank(),
                    onClick = {
                        commitDialogOpen = false
                        viewModel.commit(message)
                    },
                ) { Text(stringResource(R.string.commit)) }
            },
            dismissButton = {
                TextButton(onClick = { commitDialogOpen = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (branchSheetOpen) {
        ModalBottomSheet(onDismissRequest = { branchSheetOpen = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(
                    text = stringResource(R.string.branch_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    item {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.branch_create_hint)) },
                            leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                            modifier = Modifier.clickable {
                                branchSheetOpen = false
                                newBranchDialogOpen = true
                            },
                        )
                    }
                    items(state.branches, key = { "${it.isRemote}:${it.name}" }) { branch ->
                        BranchRow(branch = branch) {
                            branchSheetOpen = false
                            viewModel.checkout(branch)
                        }
                    }
                }
            }
        }
    }

    if (newBranchDialogOpen) {
        TextInputDialog(
            title = stringResource(R.string.branch_create_hint),
            label = stringResource(R.string.branch_title),
            confirmLabel = stringResource(R.string.add),
            onConfirm = { name ->
                newBranchDialogOpen = false
                viewModel.createBranch(name)
            },
            onDismiss = { newBranchDialogOpen = false },
        )
    }

    discardTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.discard_changes),
            text = stringResource(R.string.discard_confirm, target.path),
            confirmLabel = stringResource(R.string.editor_discard),
            onConfirm = {
                viewModel.discard(listOf(target.path))
                discardTarget = null
            },
            onDismiss = { discardTarget = null },
        )
    }

    if (confirmRemove) {
        ConfirmDialog(
            title = stringResource(R.string.repo_remove),
            text = stringResource(R.string.repo_remove_confirm, state.info?.name ?: repoPath),
            confirmLabel = stringResource(R.string.remove),
            onConfirm = {
                confirmRemove = false
                viewModel.removeFromList()
            },
            onDismiss = { confirmRemove = false },
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.repo_delete_local),
            text = stringResource(R.string.repo_delete_local_confirm, repoPath),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                confirmDelete = false
                viewModel.deleteLocalCopy()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun RepoHeader(
    state: RepoViewModel.UiState,
    onPull: () -> Unit,
    onPush: () -> Unit,
    onBranchClick: () -> Unit,
) {
    val info = state.info ?: return
    Card(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssistChip(
                    onClick = onBranchClick,
                    label = { Text(info.displayBranch) },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.CallSplit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
                Spacer(Modifier.weight(1f))
                state.status?.let { status ->
                    if (status.ahead > 0 || status.behind > 0) {
                        Text(
                            text = "↑${status.ahead} ↓${status.behind}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            info.remoteUrl?.let { url ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = shortenPath(info.path),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.lfsPending > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.repo_lfs_pending, state.lfsPending),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPull,
                    enabled = !state.busy && info.hasRemote,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Filled.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.pull))
                }
                Button(
                    onClick = onPush,
                    enabled = !state.busy && info.hasRemote,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Filled.CloudUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.push))
                }
            }
        }
    }
}

@Composable
private fun ChangesTab(
    state: RepoViewModel.UiState,
    onStage: (String) -> Unit,
    onUnstage: (String) -> Unit,
    onStageAll: () -> Unit,
    onUnstageAll: () -> Unit,
    onCommitClick: () -> Unit,
    onOpen: (ChangedFile) -> Unit,
    onDiscard: (ChangedFile) -> Unit,
) {
    val files = state.status?.files.orEmpty()
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onStageAll, enabled = !state.busy && files.isNotEmpty()) {
                Text(stringResource(R.string.stage_all))
            }
            TextButton(onClick = onUnstageAll, enabled = !state.busy && state.stagedCount > 0) {
                Text(stringResource(R.string.unstage_all))
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onCommitClick,
                enabled = !state.busy && state.stagedCount > 0,
            ) {
                Text(stringResource(R.string.commit_staged_count, state.stagedCount))
            }
        }
        if (files.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.no_changes),
                body = stringResource(R.string.changes_summary, 0, 0),
            )
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(files, key = { "${it.path}:${it.staged}" }) { file ->
                    ChangeRow(
                        file = file,
                        enabled = !state.busy,
                        onToggleStage = { staged -> if (staged) onStage(file.path) else onUnstage(file.path) },
                        onOpen = { onOpen(file) },
                        onDiscard = { onDiscard(file) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun ChangeRow(
    file: ChangedFile,
    enabled: Boolean,
    onToggleStage: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onDiscard: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onOpen() }
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusLetter(file.kind)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = file.path,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(
                    if (file.staged) R.string.staged_label else R.string.unstaged_label
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDiscard, enabled = enabled) {
            Icon(
                Icons.Filled.Undo,
                contentDescription = stringResource(R.string.discard_changes),
                modifier = Modifier.size(20.dp),
            )
        }
        Checkbox(
            checked = file.staged,
            onCheckedChange = onToggleStage,
            enabled = enabled,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilesTab(
    state: RepoViewModel.UiState,
    onOpenDir: (String) -> Unit,
    onOpenOutsideDir: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onGoUp: () -> Unit,
    onEnterProject: () -> Unit,
    onCreateFile: (String, String) -> Unit,
    onCreateFolder: (String, String) -> Unit,
    onImportFile: (String, Uri) -> Unit,
    onRename: (FileEntry, String) -> Unit,
    onDelete: (FileEntry) -> Unit,
) {
    var target by remember { mutableStateOf<FileEntry?>(null) }
    var sheetForCurrentDir by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf<FilesPrompt?>(null) }
    var importDir by remember { mutableStateOf("") }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onImportFile(importDir, it) }
    }

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!state.browsingOutside && state.currentDir.isNotEmpty()) {
                TextButton(onClick = { onOpenDir(state.currentDir.substringBeforeLast('/', "")) }) {
                    Icon(
                        Icons.Filled.ArrowUpward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.files_parent))
                }
            }
            TextButton(onClick = onGoUp) {
                Text(stringResource(R.string.files_up), fontFamily = FontFamily.Monospace)
            }
            if (!state.browsingOutside) {
                IconButton(onClick = { sheetForCurrentDir = true }) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = stringResource(R.string.files_new_file),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Text(
                text = state.outsideDir ?: "/" + state.currentDir,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (state.browsingOutside) {
                Spacer(Modifier.width(4.dp))
                AssistChip(
                    onClick = onEnterProject,
                    label = { Text(stringResource(R.string.files_back_to_project)) },
                )
            }
        }
        if (state.files.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.files_empty),
                body = state.outsideDir ?: state.currentDir,
            )
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.files, key = { it.relativePath }) { entry ->
                    FileRow(
                        entry = entry,
                        onClick = {
                            when {
                                state.browsingOutside ->
                                    if (entry.isDirectory) onOpenOutsideDir(entry.relativePath) else target = entry
                                entry.isDirectory -> onOpenDir(entry.relativePath)
                                else -> onOpenFile(entry.relativePath)
                            }
                        },
                        onLongClick = { target = entry },
                    )
                }
            }
        }
    }

    val pressed = target
    if (pressed != null || sheetForCurrentDir) {
        val dir = when {
            pressed == null -> state.currentDir
            pressed.isDirectory -> pressed.relativePath
            else -> state.currentDir
        }
        ModalBottomSheet(
            onDismissRequest = {
                target = null
                sheetForCurrentDir = false
            },
        ) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(
                    text = pressed?.name ?: stringResource(R.string.files_actions_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                if (state.browsingOutside) {
                    Text(
                        text = stringResource(R.string.files_outside_folder),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                } else {
                    FilesSheetItem(Icons.Filled.NoteAdd, stringResource(R.string.files_new_file)) {
                        target = null
                        sheetForCurrentDir = false
                        prompt = FilesPrompt.NewFile(dir)
                    }
                    FilesSheetItem(Icons.Filled.CreateNewFolder, stringResource(R.string.files_new_folder)) {
                        target = null
                        sheetForCurrentDir = false
                        prompt = FilesPrompt.NewFolder(dir)
                    }
                    FilesSheetItem(Icons.Filled.UploadFile, stringResource(R.string.files_import)) {
                        target = null
                        sheetForCurrentDir = false
                        importDir = dir
                        importer.launch(arrayOf("*/*"))
                    }
                    if (pressed != null) {
                        FilesSheetItem(Icons.Filled.DriveFileRenameOutline, stringResource(R.string.files_rename_menu)) {
                            target = null
                            sheetForCurrentDir = false
                            prompt = FilesPrompt.Rename(pressed)
                        }
                        FilesSheetItem(Icons.Filled.DeleteOutline, stringResource(R.string.files_delete_menu)) {
                            target = null
                            sheetForCurrentDir = false
                            prompt = FilesPrompt.Delete(pressed)
                        }
                    }
                }
            }
        }
    }

    when (val current = prompt) {
        is FilesPrompt.NewFile -> TextInputDialog(
            title = stringResource(R.string.files_new_file_title),
            label = stringResource(R.string.files_name_label),
            confirmLabel = stringResource(R.string.files_create_action),
            onConfirm = { name ->
                prompt = null
                onCreateFile(current.dir, name)
            },
            onDismiss = { prompt = null },
        )

        is FilesPrompt.NewFolder -> TextInputDialog(
            title = stringResource(R.string.files_new_folder_title),
            label = stringResource(R.string.files_name_label),
            confirmLabel = stringResource(R.string.files_create_action),
            onConfirm = { name ->
                prompt = null
                onCreateFolder(current.dir, name)
            },
            onDismiss = { prompt = null },
        )

        is FilesPrompt.Rename -> TextInputDialog(
            title = stringResource(R.string.files_rename_title, current.entry.name),
            label = stringResource(R.string.files_name_label),
            initialValue = current.entry.name,
            confirmLabel = stringResource(R.string.files_rename),
            onConfirm = { name ->
                prompt = null
                if (name != current.entry.name) onRename(current.entry, name)
            },
            onDismiss = { prompt = null },
        )

        is FilesPrompt.Delete -> ConfirmDialog(
            title = stringResource(R.string.files_delete_title, current.entry.name),
            text = stringResource(R.string.files_delete_body),
            confirmLabel = stringResource(R.string.files_delete),
            onConfirm = {
                prompt = null
                onDelete(current.entry)
            },
            onDismiss = { prompt = null },
        )

        null -> Unit
    }
}

private sealed interface FilesPrompt {
    data class NewFile(val dir: String) : FilesPrompt
    data class NewFolder(val dir: String) : FilesPrompt
    data class Rename(val entry: FileEntry) : FilesPrompt
    data class Delete(val entry: FileEntry) : FilesPrompt
}

@Composable
private fun FilesSheetItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(entry: FileEntry, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.Description,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = entry.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!entry.isDirectory) {
            Text(
                text = formatBytes(entry.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        entry.status?.let { kind ->
            Spacer(Modifier.width(8.dp))
            StatusLetter(kind)
        }
    }
    HorizontalDivider()
}

@Composable
private fun HistoryTab(commits: List<CommitEntry>) {
    if (commits.isEmpty()) {
        EmptyState(title = stringResource(R.string.history_empty), body = "")
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            items(commits, key = { it.id }) { commit ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        text = commit.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${commit.shortId} · ${commit.author} · ${formatRelativeTime(commit.timestamp)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun BranchRow(branch: BranchEntry, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(branch.name) },
        supportingContent = {
            Text(
                stringResource(if (branch.isRemote) R.string.branch_remote else R.string.branch_current)
            )
        },
        leadingContent = { Icon(Icons.Filled.CallSplit, contentDescription = null) },
        trailingContent = {
            if (branch.isCurrent) Icon(Icons.Filled.Check, contentDescription = null)
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
