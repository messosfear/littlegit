package io.github.messosfear.littlegit.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.messosfear.littlegit.BuildConfig
import io.github.messosfear.littlegit.R
import io.github.messosfear.littlegit.data.StorageAccess
import io.github.messosfear.littlegit.data.ThemeMode
import io.github.messosfear.littlegit.data.TokenEntry
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.git.PullStrategy
import io.github.messosfear.littlegit.ui.LocalAppContainer
import io.github.messosfear.littlegit.ui.components.ConfirmDialog
import io.github.messosfear.littlegit.ui.components.SectionCard
import io.github.messosfear.littlegit.util.shortenPath
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    container: AppContainer = LocalAppContainer.current,
) {
    val viewModel: SettingsViewModel = androidx.lifecycle.viewmodel.compose.viewModel {
        SettingsViewModel(container)
    }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tokens by viewModel.tokens.collectAsStateWithLifecycle()
    val sshKey by viewModel.sshKey.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var sshUsername by rememberSaveable { mutableStateOf("") }
    var identityLoaded by rememberSaveable { mutableStateOf(false) }

    var tokenDialogOpen by remember { mutableStateOf(false) }
    var tokenToDelete by remember { mutableStateOf<TokenEntry?>(null) }
    var confirmRegenerate by remember { mutableStateOf(false) }

    LaunchedEffect(settings.gitName, settings.gitEmail, settings.sshUsername) {
        if (!identityLoaded && (settings.gitName.isNotEmpty() || settings.gitEmail.isNotEmpty())) {
            name = settings.gitName
            email = settings.gitEmail
            sshUsername = settings.sshUsername
            identityLoaded = true
        } else if (!identityLoaded && settings.gitName.isEmpty() && settings.gitEmail.isEmpty()) {
            sshUsername = settings.sshUsername
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            StorageAccess.resolveTreeUri(context, uri)?.let { viewModel.setRepoRoot(it.absolutePath) }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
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
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SectionCard(
                title = stringResource(R.string.settings_identity),
                subtitle = stringResource(R.string.settings_identity_summary),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.settings_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(stringResource(R.string.settings_email)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { viewModel.setIdentity(name, email) },
                    enabled = name.isNotBlank() && email.isNotBlank(),
                ) { Text(stringResource(R.string.save)) }
            }

            SectionCard(
                title = stringResource(R.string.settings_auth),
                subtitle = stringResource(R.string.settings_auth_summary),
            ) {
                if (tokens.isEmpty()) {
                    Text(
                        text = stringResource(R.string.settings_token_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    tokens.forEach { token ->
                        TokenRow(token = token, onDelete = { tokenToDelete = token })
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { tokenDialogOpen = true }) {
                    Text(stringResource(R.string.settings_add_token))
                }
            }

            SectionCard(
                title = stringResource(R.string.settings_storage),
                subtitle = stringResource(R.string.settings_storage_summary),
            ) {
                Text(
                    text = settings.repoRoot ?: StorageAccess.defaultRepoRoot(context).absolutePath,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { folderPicker.launch(null) }) {
                        Icon(
                            Icons.Filled.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.clone_choose_folder))
                    }
                    TextButton(onClick = { viewModel.setRepoRoot(null) }) {
                        Text(stringResource(R.string.clone_use_app_folder))
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (StorageAccess.hasAllFilesAccess()) {
                                stringResource(R.string.settings_storage_all_files_granted)
                            } else {
                                stringResource(R.string.settings_storage_all_files)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(R.string.settings_storage_all_files_needed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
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
            }

            SectionCard(
                title = stringResource(R.string.settings_lfs),
                subtitle = stringResource(R.string.settings_lfs_enabled_summary),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_lfs_enabled),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.lfsEnabled,
                        onCheckedChange = viewModel::setLfsEnabled,
                    )
                }
                Spacer(Modifier.height(8.dp))
                var threshold by remember(settings.lfsThresholdMb) {
                    mutableFloatStateOf(settings.lfsThresholdMb.toFloat())
                }
                Text(
                    text = stringResource(R.string.settings_lfs_threshold, threshold.roundToInt()),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = threshold,
                    onValueChange = { threshold = it },
                    onValueChangeFinished = { viewModel.setLfsThreshold(threshold.roundToInt()) },
                    valueRange = 1f..100f,
                    enabled = settings.lfsEnabled,
                )
                Text(
                    text = stringResource(R.string.settings_lfs_threshold_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard(title = stringResource(R.string.settings_ssh), subtitle = stringResource(R.string.settings_ssh_summary)) {
                OutlinedTextField(
                    value = sshUsername,
                    onValueChange = {
                        sshUsername = it
                        viewModel.setSshUsername(it)
                    },
                    label = { Text(stringResource(R.string.settings_ssh_username)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                if (sshKey == null) {
                    Text(
                        text = stringResource(R.string.settings_ssh_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { viewModel.generateSshKey() }) {
                        Text(stringResource(R.string.settings_ssh_generate))
                    }
                } else {
                    Text(
                        text = stringResource(R.string.settings_ssh_public),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        text = stringResource(R.string.settings_ssh_public_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            SelectionContainer {
                                Text(
                                    text = sshKey.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                )
                            }
                            TextButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(sshKey.orEmpty()))
                                },
                            ) {
                                Icon(
                                    Icons.Filled.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.copy))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { confirmRegenerate = true }) {
                        Text(stringResource(R.string.settings_ssh_regenerate))
                    }
                }
            }

            SectionCard(title = stringResource(R.string.settings_editor)) {
                var fontSize by remember(settings.editorFontSizeSp) {
                    mutableFloatStateOf(settings.editorFontSizeSp)
                }
                Text(
                    text = "${stringResource(R.string.settings_editor_font_size)}: ${fontSize.roundToInt()} sp",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = fontSize,
                    onValueChange = { fontSize = it },
                    onValueChangeFinished = { viewModel.setEditorFontSize(fontSize) },
                    valueRange = 9f..28f,
                    steps = 18,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_editor_wrap),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.editorWordWrap,
                        onCheckedChange = viewModel::setEditorWordWrap,
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    text = stringResource(R.string.settings_pull_strategy),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.pullStrategy == PullStrategy.MERGE,
                        onClick = { viewModel.setPullStrategy(PullStrategy.MERGE) },
                        label = { Text(stringResource(R.string.settings_pull_merge)) },
                    )
                    FilterChip(
                        selected = settings.pullStrategy == PullStrategy.REBASE,
                        onClick = { viewModel.setPullStrategy(PullStrategy.REBASE) },
                        label = { Text(stringResource(R.string.settings_pull_rebase)) },
                    )
                    FilterChip(
                        selected = settings.pullStrategy == PullStrategy.FAST_FORWARD_ONLY,
                        onClick = { viewModel.setPullStrategy(PullStrategy.FAST_FORWARD_ONLY) },
                        label = { Text(stringResource(R.string.settings_pull_ff)) },
                    )
                }
            }

            SectionCard(title = stringResource(R.string.settings_theme)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { viewModel.setTheme(mode) },
                            label = {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
                                        ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
                                        ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
                                    }
                                )
                            },
                        )
                    }
                }
            }

            SectionCard(title = stringResource(R.string.settings_about)) {
                Text(
                    text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = stringResource(R.string.settings_license),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (tokenDialogOpen) {
        TokenDialog(
            onDismiss = { tokenDialogOpen = false },
            onSave = { host, username, token ->
                tokenDialogOpen = false
                viewModel.saveToken(host, username, token)
            },
        )
    }

    tokenToDelete?.let { token ->
        ConfirmDialog(
            title = stringResource(R.string.delete),
            text = stringResource(R.string.settings_token_delete_confirm, token.host),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                viewModel.deleteToken(token.host)
                tokenToDelete = null
            },
            onDismiss = { tokenToDelete = null },
        )
    }

    if (confirmRegenerate) {
        ConfirmDialog(
            title = stringResource(R.string.settings_ssh_regenerate),
            text = stringResource(R.string.settings_ssh_regenerate_confirm),
            confirmLabel = stringResource(R.string.settings_ssh_generate),
            onConfirm = {
                confirmRegenerate = false
                viewModel.generateSshKey()
            },
            onDismiss = { confirmRegenerate = false },
        )
    }
}

@Composable
private fun TokenRow(token: TokenEntry, onDelete: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(token.host, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = token.username.ifBlank { "default" } + " · " + "•".repeat(8),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = stringResource(R.string.delete),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun TokenDialog(
    onDismiss: () -> Unit,
    onSave: (host: String, username: String, token: String) -> Unit,
) {
    var host by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_add_token)) },
        text = {
            Column {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text(stringResource(R.string.settings_token_host)) },
                    placeholder = { Text(stringResource(R.string.settings_token_host_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(R.string.settings_token_username)) },
                    placeholder = { Text(stringResource(R.string.settings_token_username_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text(stringResource(R.string.settings_token_value)) },
                    placeholder = { Text(stringResource(R.string.settings_token_value_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = host.isNotBlank() && token.isNotBlank(),
                onClick = { onSave(host, username, token) },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
