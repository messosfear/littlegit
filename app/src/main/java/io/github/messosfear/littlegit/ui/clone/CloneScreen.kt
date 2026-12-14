package io.github.messosfear.littlegit.ui.clone

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.messosfear.littlegit.R
import io.github.messosfear.littlegit.data.StorageAccess
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.ui.LocalAppContainer
import io.github.messosfear.littlegit.ui.components.ProgressPanel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloneScreen(
    onBack: () -> Unit,
    onCloned: (String) -> Unit,
    container: AppContainer = LocalAppContainer.current,
) {
    val viewModel: CloneViewModel = androidx.lifecycle.viewmodel.compose.viewModel {
        CloneViewModel(container)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var branchMenuOpen by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val directory = StorageAccess.resolveTreeUri(context, uri)
            if (directory == null) {
                viewModel.setError(context.getString(R.string.clone_folder_unresolvable))
            } else {
                viewModel.setRoot(directory)
            }
        }
    }

    LaunchedEffect(state.clonedPath) {
        state.clonedPath?.let(onCloned)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.clone_repository)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = state.url,
                onValueChange = viewModel::setUrl,
                label = { Text(stringResource(R.string.clone_url_label)) },
                placeholder = { Text(stringResource(R.string.clone_url_hint)) },
                singleLine = true,
                isError = state.url.isNotBlank() && !io.github.messosfear.littlegit.git.RemoteUrl.looksValid(state.url),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { branchMenuOpen = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = state.branch ?: stringResource(R.string.clone_branch_default),
                            modifier = Modifier.weight(1f),
                        )
                        Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = branchMenuOpen,
                        onDismissRequest = { branchMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.clone_branch_default)) },
                            onClick = {
                                viewModel.setBranch(null)
                                branchMenuOpen = false
                            },
                        )
                        state.branches.forEach { branch ->
                            DropdownMenuItem(
                                text = { Text(branch) },
                                onClick = {
                                    viewModel.setBranch(branch)
                                    branchMenuOpen = false
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (state.loadingBranches) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    TextButton(
                        onClick = viewModel::loadBranches,
                        enabled = state.url.isNotBlank() && !state.busy,
                    ) { Text(stringResource(R.string.clone_load_branches)) }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        text = stringResource(R.string.clone_destination_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = state.destination?.absolutePath ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { folderPicker.launch(null) }) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.clone_choose_folder))
                        }
                        TextButton(onClick = viewModel::useAppFolder) {
                            Text(stringResource(R.string.clone_use_app_folder))
                        }
                    }
                }
            }

            SwitchRow(
                title = stringResource(R.string.clone_shallow),
                subtitle = stringResource(R.string.clone_shallow_summary),
                checked = state.shallow,
                onCheckedChange = viewModel::setShallow,
            )
            SwitchRow(
                title = stringResource(R.string.clone_lfs),
                subtitle = stringResource(R.string.clone_lfs_summary),
                checked = state.downloadLfs,
                onCheckedChange = viewModel::setDownloadLfs,
            )

            if (state.busy) {
                ProgressPanel(
                    label = stringResource(R.string.clone_in_progress),
                    progress = state.progress,
                )
            }

            state.error?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!StorageAccess.hasAllFilesAccess()) {
                    TextButton(
                        onClick = {
                            runCatching {
                                StorageAccess.allFilesAccessIntent(context)?.let(context::startActivity)
                            }
                        },
                    ) { Text(stringResource(R.string.clone_folder_grant)) }
                }
            }

            Button(
                onClick = viewModel::clone,
                enabled = state.canClone,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.clone_in_progress))
                } else {
                    Text(stringResource(R.string.clone_start))
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
