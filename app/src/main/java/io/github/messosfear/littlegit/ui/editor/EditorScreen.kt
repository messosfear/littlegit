package io.github.messosfear.littlegit.ui.editor

import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.WrapText
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.messosfear.littlegit.R
import io.github.messosfear.littlegit.data.AppSettings
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.editor.EditorLanguageSupport
import io.github.messosfear.littlegit.ui.LocalAppContainer
import io.github.messosfear.littlegit.ui.components.ConfirmDialog
import io.github.messosfear.littlegit.ui.components.EmptyState
import io.github.messosfear.littlegit.ui.theme.isDarkTheme
import io.github.messosfear.littlegit.util.formatBytes
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    repoPath: String,
    filePath: String,
    onBack: () -> Unit,
    container: AppContainer = LocalAppContainer.current,
) {
    val viewModel: EditorViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "$repoPath:$filePath") {
        EditorViewModel(container, repoPath, filePath)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val dark = isDarkTheme(settings.themeMode)

    val editorHolder = remember { arrayOfNulls<CodeEditor>(1) }
    var appliedVersion by remember { mutableIntStateOf(-1) }
    var cursorLine by remember { mutableIntStateOf(1) }
    var cursorColumn by remember { mutableIntStateOf(1) }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    BackHandler(enabled = state.dirty) { confirmDiscard = true }

    val editorLanguage = remember(state.fileName) {
        EditorLanguageSupport.languageFor(state.fileName)
    }
    val applyingText = remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.fileName.ifEmpty { stringResource(R.string.editor_title) },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.dirty) {
                            Text(
                                text = stringResource(R.string.editor_modified),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = { if (state.dirty) confirmDiscard = true else onBack() },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { editorHolder[0]?.text?.toString()?.let(viewModel::save) },
                        enabled = state.dirty && !state.busy,
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = stringResource(R.string.editor_save))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_undo)) },
                                leadingIcon = { Icon(Icons.Filled.Undo, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    editorHolder[0]?.undo()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_redo)) },
                                leadingIcon = { Icon(Icons.Filled.Redo, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    editorHolder[0]?.redo()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_stage)) },
                                leadingIcon = { Icon(Icons.Filled.Check, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    viewModel.stage()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_revert)) },
                                leadingIcon = { Icon(Icons.Filled.Undo, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    viewModel.revert()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_word_wrap)) },
                                leadingIcon = { Icon(Icons.Filled.WrapText, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    viewModel.setWordWrap(!settings.editorWordWrap)
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.editor_position, cursorLine, cursorColumn),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                        )
                        Text(
                            text = "${editorLanguage?.let { EditorLanguageSupport.languageIdFor(state.fileName) } ?: "text"} · UTF-8 · ${formatBytes(state.size)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))

                state.binary -> EmptyState(
                    title = stringResource(R.string.editor_binary),
                    body = formatBytes(state.size),
                    modifier = Modifier.align(Alignment.Center),
                )

                state.tooLarge -> EmptyState(
                    title = stringResource(R.string.editor_too_large, formatBytes(state.size)),
                    body = "",
                    modifier = Modifier.align(Alignment.Center),
                )

                state.content != null -> AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        CodeEditor(ctx).apply {
                            setTypefaceText(Typeface.MONOSPACE)
                            setTextSizePx(settings.editorFontSizeSp * ctx.resources.displayMetrics.scaledDensity)
                            setWordwrap(settings.editorWordWrap)
                            setTabWidth(4)
                            setHighlightCurrentLine(true)
                            setColorScheme(EditorLanguageSupport.colorScheme(dark))
                            editorLanguage?.let { setEditorLanguage(it) }
                            subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
                                if (!applyingText.value) viewModel.onEdited()
                            }
                            subscribeEvent(SelectionChangeEvent::class.java) { _, source ->
                                val editor = source as? CodeEditor ?: return@subscribeEvent
                                cursorLine = editor.cursor.leftLine + 1
                                cursorColumn = editor.cursor.leftColumn + 1
                            }
                            editorHolder[0] = this
                        }
                    },
                    update = { editor ->
                        val content = state.content
                        if (content != null && appliedVersion != state.version) {
                            applyingText.value = true
                            editor.setText(content)
                            applyingText.value = false
                            appliedVersion = state.version
                        }
                        editor.setWordwrap(settings.editorWordWrap)
                        editor.setTextSizePx(
                            settings.editorFontSizeSp * editor.resources.displayMetrics.scaledDensity
                        )
                    },
                )

                else -> EmptyState(
                    title = stringResource(R.string.files_no_repo),
                    body = filePath,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }

    if (confirmDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.editor_unsaved_title),
            text = stringResource(R.string.editor_unsaved_body),
            confirmLabel = stringResource(R.string.editor_discard),
            onConfirm = {
                confirmDiscard = false
                onBack()
            },
            onDismiss = { confirmDiscard = false },
        )
    }

}
