package io.github.messosfear.littlegit.git

import io.github.messosfear.littlegit.data.AppSettings
import io.github.messosfear.littlegit.data.SettingsSource
import kotlinx.coroutines.test.runTest
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.URIish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitOpsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var settings: FakeSettings
    private lateinit var ops: GitOps

    private class FakeSettings(
        override var cached: AppSettings = AppSettings(
            gitName = "Tester",
            gitEmail = "tester@example.com",
            lfsEnabled = false,
        ),
    ) : SettingsSource {
        override suspend fun current(): AppSettings = cached
    }

    @Before
    fun setUp() {
        settings = FakeSettings()
        ops = GitOps(settings, AuthResolver({ emptyList() }) { null })
    }

    private fun identity() = PersonIdent("Tester", "tester@example.com")

    private fun urlOf(repo: File) = "file://${repo.absolutePath}"

    private fun seedRemote(): File {
        val bare = temp.newFolder("origin.git")
        Git.init().setDirectory(bare).setBare(true).setInitialBranch("main").call().close()
        val work = temp.newFolder("seed")
        Git.init().setDirectory(work).setInitialBranch("main").call().use { git ->
            File(work, "README.md").writeText("# hello\n")
            git.add().addFilepattern("README.md").call()
            git.commit().setMessage("initial").setAuthor(identity()).setCommitter(identity()).call()
            git.remoteAdd().setName("origin").setUri(URIish(urlOf(bare))).call()
            git.push().setRemote("origin").setRefSpecs(RefSpec("refs/heads/main:refs/heads/main")).call()
        }
        return bare
    }

    @Test
    fun `clones commits and pushes`() = runTest {
        val remote = seedRemote()
        val target = File(temp.root, "clone1")

        val info = ops.clone(urlOf(remote), target)
        assertEquals("main", info.branch)
        assertTrue(info.hasRemote)
        assertNotNull(info.headId)
        assertEquals("initial", info.headSummary)
        assertEquals("# hello\n", File(target, "README.md").readText())

        File(target, "a.txt").writeText("hello\n")
        val status = ops.status(target.absolutePath)
        assertEquals(1, status.files.count { it.kind == ChangeKind.UNTRACKED })
        assertEquals(0, status.stagedCount)

        ops.stage(target.absolutePath, listOf("a.txt"))
        val staged = ops.status(target.absolutePath)
        assertEquals(1, staged.stagedCount)
        assertTrue(staged.files.any { it.path == "a.txt" && it.kind == ChangeKind.ADDED && it.staged })

        val commit = ops.commit(target.absolutePath, "add a")
        assertEquals("add a", commit.summary)
        assertTrue(ops.status(target.absolutePath).isClean)

        val push = ops.push(target.absolutePath)
        assertFalse(push.upToDate)

        val verify = File(temp.root, "verify")
        Git.cloneRepository().setURI(urlOf(remote)).setDirectory(verify).call().use { git ->
            assertEquals("add a", git.log().setMaxCount(1).call().first().shortMessage)
            assertTrue(File(verify, "a.txt").isFile)
        }
    }

    @Test
    fun `clones a specific branch`() = runTest {
        val remote = seedRemote()
        val first = File(temp.root, "first")
        ops.clone(urlOf(remote), first)

        ops.createBranch(first.absolutePath, "feature")
        File(first, "feature.txt").writeText("feature\n")
        ops.stage(first.absolutePath, listOf("feature.txt"))
        ops.commit(first.absolutePath, "feature work")
        ops.push(first.absolutePath)

        val second = File(temp.root, "second")
        val info = ops.clone(urlOf(remote), second, branch = "feature")
        assertEquals("feature", info.branch)
        assertTrue(File(second, "feature.txt").isFile)
        assertFalse(File(second, "feature.txt").readText().isEmpty())
    }

    @Test
    fun `pulls changes from another clone`() = runTest {
        val remote = seedRemote()
        val a = File(temp.root, "a")
        val b = File(temp.root, "b")
        ops.clone(urlOf(remote), a)
        ops.clone(urlOf(remote), b)

        File(b, "b.txt").writeText("from b\n")
        ops.stage(b.absolutePath, listOf("b.txt"))
        ops.commit(b.absolutePath, "b change")
        ops.push(b.absolutePath)

        val outcome = ops.pull(a.absolutePath, PullStrategy.MERGE)
        assertFalse(outcome.upToDate)
        assertTrue(outcome.conflicts.isEmpty())
        assertEquals("from b\n", File(a, "b.txt").readText())
    }

    @Test
    fun `reports up to date pull`() = runTest {
        val remote = seedRemote()
        val a = File(temp.root, "a")
        ops.clone(urlOf(remote), a)
        val outcome = ops.pull(a.absolutePath, PullStrategy.MERGE)
        assertTrue(outcome.upToDate)
    }

    @Test
    fun `unstages and discards changes`() = runTest {
        val remote = seedRemote()
        val a = File(temp.root, "a")
        ops.clone(urlOf(remote), a)

        File(a, "temp.txt").writeText("x\n")
        ops.stage(a.absolutePath, listOf("temp.txt"))
        assertEquals(1, ops.status(a.absolutePath).stagedCount)

        ops.unstage(a.absolutePath, listOf("temp.txt"))
        val unstaged = ops.status(a.absolutePath)
        assertEquals(0, unstaged.stagedCount)
        assertTrue(unstaged.files.any { it.path == "temp.txt" && it.kind == ChangeKind.UNTRACKED })

        ops.discard(a.absolutePath, listOf("temp.txt"))
        assertFalse(File(a, "temp.txt").exists())
        assertTrue(ops.status(a.absolutePath).isClean)
    }

    @Test
    fun `refuses commit without identity`() = runTest {
        val remote = seedRemote()
        val a = File(temp.root, "a")
        ops.clone(urlOf(remote), a)
        File(a, "x.txt").writeText("x\n")
        ops.stage(a.absolutePath, listOf("x.txt"))

        settings.cached = AppSettings(gitName = "", gitEmail = "", lfsEnabled = false)
        try {
            ops.commit(a.absolutePath, "should fail")
            fail("Expected GitFailure")
        } catch (expected: GitFailure) {
            assertTrue(expected.message!!.contains("Settings"))
        }
    }

    @Test
    fun `refuses commit with nothing staged`() = runTest {
        val remote = seedRemote()
        val a = File(temp.root, "a")
        ops.clone(urlOf(remote), a)
        try {
            ops.commit(a.absolutePath, "empty")
            fail("Expected GitFailure")
        } catch (expected: GitFailure) {
            assertTrue(expected.message!!.contains("Stage"))
        }
    }

    @Test
    fun `lists branches`() = runTest {
        val remote = seedRemote()
        val a = File(temp.root, "a")
        ops.clone(urlOf(remote), a)
        val branches = ops.branches(a.absolutePath)
        assertTrue(branches.any { it.name == "main" && it.isCurrent && !it.isRemote })
        assertTrue(branches.any { it.name == "origin/main" && it.isRemote })
    }

    @Test
    fun `browses files and detects binary content`() = runTest {
        val remote = seedRemote()
        val a = File(temp.root, "a")
        ops.clone(urlOf(remote), a)

        File(a, "sub").mkdirs()
        File(a, "sub/note.txt").writeText("text\n")
        File(a, "sub/image.bin").writeBytes(byteArrayOf(0, 1, 2, 3, 0, 5))

        val root = ops.listFiles(a.absolutePath, "")
        assertTrue(root.any { it.name == "sub" && it.isDirectory })
        assertTrue(root.none { it.name == ".git" })

        val sub = ops.listFiles(a.absolutePath, "sub")
        assertEquals(listOf("image.bin", "note.txt"), sub.map { it.name })

        val text = ops.readFile(a.absolutePath, "sub/note.txt")
        assertEquals("text\n", text.text)
        assertFalse(text.binary)

        val binary = ops.readFile(a.absolutePath, "sub/image.bin")
        assertNull(binary.text)
        assertTrue(binary.binary)

        ops.writeFile(a.absolutePath, "sub/note.txt", "changed\n")
        assertEquals("changed\n", File(a, "sub/note.txt").readText())
    }

    @Test
    fun `refuses to clone into a non empty folder`() = runTest {
        val remote = seedRemote()
        val target = temp.newFolder("busy")
        File(target, "existing.txt").writeText("x")
        try {
            ops.clone(urlOf(remote), target)
            fail("Expected GitFailure")
        } catch (expected: GitFailure) {
            assertTrue(expected.message!!.contains("not empty"))
        }
    }

    @Test
    fun `keeps history after multiple commits`() = runTest {
        val remote = seedRemote()
        val a = File(temp.root, "a")
        ops.clone(urlOf(remote), a)

        repeat(3) { index ->
            File(a, "file$index.txt").writeText("$index\n")
            ops.stage(a.absolutePath, listOf("file$index.txt"))
            ops.commit(a.absolutePath, "commit $index")
        }
        val log = ops.log(a.absolutePath, 10)
        assertEquals(4, log.size)
        assertEquals("commit 2", log.first().summary)
    }

    @Test
    fun `creates files and folders in the work tree`() = runTest {
        val remote = seedRemote()
        val work = File(temp.root, "files")
        ops.clone(urlOf(remote), work)
        val path = work.absolutePath

        ops.createFile(path, "notes.txt")
        assertTrue(File(work, "notes.txt").isFile)
        assertEquals(0L, File(work, "notes.txt").length())

        ops.createDirectory(path, "src/main")
        assertTrue(File(work, "src/main").isDirectory)

        ops.createFile(path, "src/main/Main.kt")
        assertTrue(File(work, "src/main/Main.kt").isFile)

        val status = ops.status(path)
        assertTrue(status.files.any { it.path == "notes.txt" && it.kind == ChangeKind.UNTRACKED })

        val failure = runCatching { ops.createFile(path, "notes.txt") }.exceptionOrNull()
        assertTrue(failure is GitFailure)
    }

    @Test
    fun `renames files and folders`() = runTest {
        val remote = seedRemote()
        val work = File(temp.root, "rename")
        ops.clone(urlOf(remote), work)
        val path = work.absolutePath

        ops.createDirectory(path, "docs")
        ops.createFile(path, "docs/a.md")
        File(work, "docs/a.md").writeText("# a\n")

        ops.rename(path, "docs/a.md", "docs/b.md")
        assertFalse(File(work, "docs/a.md").exists())
        assertEquals("# a\n", File(work, "docs/b.md").readText())

        ops.rename(path, "docs", "papers")
        assertTrue(File(work, "papers/b.md").isFile)
        assertFalse(File(work, "docs").exists())

        val failure = runCatching { ops.rename(path, "papers/b.md", "README.md") }.exceptionOrNull()
        assertTrue(failure is GitFailure)
    }

    @Test
    fun `deletes files and folders`() = runTest {
        val remote = seedRemote()
        val work = File(temp.root, "delete")
        ops.clone(urlOf(remote), work)
        val path = work.absolutePath

        ops.createDirectory(path, "tmp/inner")
        ops.createFile(path, "tmp/inner/file.txt")
        ops.createFile(path, "loose.txt")

        ops.delete(path, listOf("loose.txt"))
        assertFalse(File(work, "loose.txt").exists())

        ops.delete(path, listOf("tmp"))
        assertFalse(File(work, "tmp").exists())
        assertTrue(File(work, "README.md").isFile)

        ops.delete(path, listOf("README.md"))
        val status = ops.status(path)
        assertTrue(status.files.any { it.path == "README.md" && it.kind == ChangeKind.DELETED })
    }

    @Test
    fun `imports a file into the work tree`() = runTest {
        val remote = seedRemote()
        val work = File(temp.root, "import")
        ops.clone(urlOf(remote), work)
        val path = work.absolutePath

        ops.importFile(path, "", "logo.bin", "binary-data".byteInputStream())
        assertEquals("binary-data", File(work, "logo.bin").readText())

        ops.importFile(path, "assets", "logo.bin", "nested".byteInputStream())
        assertEquals("nested", File(work, "assets/logo.bin").readText())

        val failure = runCatching {
            ops.importFile(path, "assets", "logo.bin", "again".byteInputStream())
        }.exceptionOrNull()
        assertTrue(failure is GitFailure)
    }

    @Test
    fun `refuses paths outside the work tree and the git folder`() = runTest {
        val remote = seedRemote()
        val work = File(temp.root, "guard")
        ops.clone(urlOf(remote), work)
        val path = work.absolutePath

        val escape = runCatching { ops.createFile(path, "../outside.txt") }.exceptionOrNull()
        assertTrue(escape is GitFailure)

        val absolute = runCatching { ops.delete(path, listOf("/etc/hosts")) }.exceptionOrNull()
        assertTrue(absolute is GitFailure)

        val metadata = runCatching { ops.createFile(path, ".git/hooks/pre-commit") }.exceptionOrNull()
        assertTrue(metadata is GitFailure)

        assertFalse(File(temp.root, "outside.txt").exists())
        assertTrue(File(work, ".git").isDirectory)
    }
}
