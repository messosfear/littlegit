package io.github.messosfear.littlegit.lfs

import org.eclipse.jgit.api.Git
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LfsSupportTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `tracks patterns in gitattributes`() {
        val dir = temp.newFolder("repo")
        Git.init().setDirectory(dir).setInitialBranch("main").call().use { git ->
            assertTrue(LfsSupport.track(git.repository, listOf("*.bin")))
            val attributes = File(dir, ".gitattributes").readText()
            assertTrue(attributes.contains("*.bin filter=lfs diff=lfs merge=lfs -text"))

            assertTrue(LfsSupport.isTracked(git.repository, "model.bin"))
            assertTrue(LfsSupport.isTracked(git.repository, "deep/nested/model.bin"))
            assertFalse(LfsSupport.isTracked(git.repository, "readme.md"))
            assertEquals(listOf("*.bin"), LfsSupport.trackedPatterns(git.repository))

            // Tracking the same pattern twice must not duplicate the line.
            assertFalse(LfsSupport.track(git.repository, listOf("*.bin")))
            assertEquals(1, File(dir, ".gitattributes").readLines().count { it.isNotBlank() })
        }
    }

    @Test
    fun `auto tracks large files only`() {
        val dir = temp.newFolder("repo")
        Git.init().setDirectory(dir).setInitialBranch("main").call().use { git ->
            File(dir, "big.bin").writeBytes(ByteArray(4096))
            File(dir, "small.bin").writeBytes(ByteArray(4))
            File(dir, "notes.txt").writeText("hello")

            val added = LfsSupport.autoTrackLargeFiles(
                git.repository,
                listOf("big.bin", "small.bin", "notes.txt"),
                thresholdBytes = 1024,
            )
            assertEquals(listOf("*.bin"), added)
            assertTrue(LfsSupport.isTracked(git.repository, "big.bin"))
            assertTrue(LfsSupport.isTracked(git.repository, "small.bin"))
            assertFalse(LfsSupport.isTracked(git.repository, "notes.txt"))
        }
    }

    @Test
    fun `restores pointer files from the object store`() {
        val dir = temp.newFolder("repo")
        Git.init().setDirectory(dir).setInitialBranch("main").call().use { git ->
            val store = LfsObjectStore(File(dir, ".git"))
            val content = ByteArray(3000) { (it % 251).toByte() }
            val oid = store.store(content)

            File(dir, "model.bin").writeText(LfsPointer(oid, content.size.toLong()).encode())
            File(dir, "plain.txt").writeText("not a pointer")

            val session = LfsSession(store, "http://127.0.0.1:1/never", null, LfsClient(), null)
            val replaced = LfsSupport.pullPointers(git.repository, session)

            assertEquals(1, replaced)
            assertArrayEquals(content, File(dir, "model.bin").readBytes())
            assertEquals("not a pointer", File(dir, "plain.txt").readText())
        }
    }

    @Test
    fun `counts pending objects`() {
        val dir = temp.newFolder("repo")
        Git.init().setDirectory(dir).setInitialBranch("main").call().use { git ->
            val store = LfsObjectStore(File(dir, ".git"))
            assertEquals(0, LfsSupport.pendingObjectCount(git.repository))
            store.store(ByteArray(10) { 1 })
            assertEquals(1, LfsSupport.pendingObjectCount(git.repository))
        }
    }
}
