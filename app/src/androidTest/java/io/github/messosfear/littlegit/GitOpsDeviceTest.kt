package io.github.messosfear.littlegit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.messosfear.littlegit.data.AppSettings
import io.github.messosfear.littlegit.data.SettingsSource
import io.github.messosfear.littlegit.git.AuthResolver
import io.github.messosfear.littlegit.git.ChangeKind
import io.github.messosfear.littlegit.git.GitOps
import io.github.messosfear.littlegit.git.PullStrategy
import kotlinx.coroutines.runBlocking
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.URIish
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class GitOpsDeviceTest {

    private val identity = PersonIdent("Tester", "tester@example.com")
    private lateinit var root: File
    private lateinit var ops: GitOps

    private class FakeSettings : SettingsSource {
        override var cached = AppSettings(
            gitName = "Tester",
            gitEmail = "tester@example.com",
            lfsEnabled = false,
        )

        override suspend fun current(): AppSettings = cached
    }

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        root = File(context.cacheDir, "gitops-${System.nanoTime()}").apply { mkdirs() }
        ops = GitOps(FakeSettings(), AuthResolver({ emptyList() }) { null })
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun urlOf(repo: File) = "file://${repo.absolutePath}"

    private fun seedRemote(): File {
        val bare = File(root, "origin.git")
        Git.init().setDirectory(bare).setBare(true).setInitialBranch("main").call().close()
        val work = File(root, "seed")
        Git.init().setDirectory(work).setInitialBranch("main").call().use { git ->
            File(work, "README.md").writeText("# hello\n")
            git.add().addFilepattern("README.md").call()
            git.commit().setMessage("initial").setAuthor(identity).setCommitter(identity).call()
            git.remoteAdd().setName("origin").setUri(URIish(urlOf(bare))).call()
            git.push().setRemote("origin")
                .setRefSpecs(RefSpec("refs/heads/main:refs/heads/main")).call()
        }
        return bare
    }

    @Test
    fun clonesCommitsAndPushes() = runBlocking {
        val remote = seedRemote()
        val target = File(root, "clone")

        val info = ops.clone(urlOf(remote), target)
        assertEquals("main", info.branch)
        assertEquals("initial", info.headSummary)
        assertEquals("# hello\n", File(target, "README.md").readText())

        File(target, "a.txt").writeText("hello\n")
        assertEquals(1, ops.status(target.absolutePath).files.count { it.kind == ChangeKind.UNTRACKED })

        ops.stage(target.absolutePath, listOf("a.txt"))
        assertEquals("add a", ops.commit(target.absolutePath, "add a").summary)
        assertTrue(ops.status(target.absolutePath).isClean)
        assertFalse(ops.push(target.absolutePath).upToDate)

        val verify = File(root, "verify")
        Git.cloneRepository().setURI(urlOf(remote)).setDirectory(verify).call().use { git ->
            assertEquals("add a", git.log().setMaxCount(1).call().first().shortMessage)
            assertTrue(File(verify, "a.txt").isFile)
        }
    }

    @Test
    fun clonesSpecificBranchAndPulls() = runBlocking {
        val remote = seedRemote()
        val first = File(root, "first")
        ops.clone(urlOf(remote), first)
        ops.createBranch(first.absolutePath, "feature")
        File(first, "feature.txt").writeText("feature\n")
        ops.stage(first.absolutePath, listOf("feature.txt"))
        ops.commit(first.absolutePath, "feature work")
        ops.push(first.absolutePath)

        val second = File(root, "second")
        val info = ops.clone(urlOf(remote), second, branch = "feature")
        assertEquals("feature", info.branch)
        assertEquals("feature\n", File(second, "feature.txt").readText())

        File(first, "later.txt").writeText("later\n")
        ops.stage(first.absolutePath, listOf("later.txt"))
        ops.commit(first.absolutePath, "later work")
        ops.push(first.absolutePath)

        assertFalse(ops.pull(second.absolutePath, PullStrategy.MERGE).upToDate)
        assertEquals("later\n", File(second, "later.txt").readText())
    }
}
