package io.github.messosfear.littlegit

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.messosfear.littlegit.data.ThemeMode
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.ui.repo.RepoDetailScreen
import io.github.messosfear.littlegit.ui.theme.LittleGitTheme
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.PersonIdent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class FilesTabDeviceTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun seedRepo(): File {
        val dir = File(context.cacheDir, "ui-files-${System.nanoTime()}")
        dir.mkdirs()
        val ident = PersonIdent("Tester", "tester@example.com")
        Git.init().setDirectory(dir).setInitialBranch("main").call().use { git ->
            File(dir, "README.md").writeText("# hello\n")
            git.add().addFilepattern(".").call()
            git.commit().setMessage("initial").setAuthor(ident).setCommitter(ident).call()
        }
        return dir
    }

    private fun showRepo(repo: File) {
        val container = AppContainer(context)
        rule.setContent {
            LittleGitTheme(mode = ThemeMode.SYSTEM) {
                RepoDetailScreen(
                    repoPath = repo.absolutePath,
                    onBack = {},
                    onOpenFile = { _, _ -> },
                    container = container,
                )
            }
        }
        rule.onNodeWithText(context.getString(R.string.tab_files)).performClick()
        rule.waitUntil(TIMEOUT) {
            rule.onAllNodesWithText("README.md").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForFile(file: File, present: Boolean = true) {
        rule.waitUntil(TIMEOUT) { file.exists() == present }
    }

    @Test
    fun longPressMenuCreatesRenamesAndDeletes() {
        val repo = seedRepo()
        showRepo(repo)

        rule.onNodeWithText("README.md").performTouchInput { longClick() }
        rule.onNodeWithText(context.getString(R.string.files_new_file)).performClick()
        rule.onNode(hasSetTextAction()).performTextInput("notes.txt")
        rule.onNodeWithText(context.getString(R.string.files_create_action)).performClick()

        val created = File(repo, "notes.txt")
        waitForFile(created)
        assertTrue(created.isFile)

        rule.waitUntil(TIMEOUT) {
            rule.onAllNodesWithText("notes.txt").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("notes.txt").performTouchInput { longClick() }
        rule.onNodeWithText(context.getString(R.string.files_rename)).performClick()
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput("todo.txt")
        rule.onNodeWithText(context.getString(R.string.files_rename)).performClick()

        val renamed = File(repo, "todo.txt")
        waitForFile(renamed)
        assertFalse(created.exists())

        rule.waitUntil(TIMEOUT) {
            rule.onAllNodesWithText("todo.txt").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("todo.txt").performTouchInput { longClick() }
        rule.onNodeWithText(context.getString(R.string.files_delete)).performClick()
        rule.onNodeWithText(context.getString(R.string.files_delete)).performClick()

        waitForFile(renamed, present = false)
        assertFalse(renamed.exists())
    }

    @Test
    fun upButtonLeavesTheRepositoryForItsParentFolder() {
        val repo = seedRepo()
        showRepo(repo)

        rule.onNodeWithText(context.getString(R.string.files_up)).performClick()

        rule.waitUntil(TIMEOUT) {
            rule.onAllNodesWithText(repo.name).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(context.getString(R.string.files_back_to_project)).performClick()

        rule.waitUntil(TIMEOUT) {
            rule.onAllNodesWithText("README.md").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
