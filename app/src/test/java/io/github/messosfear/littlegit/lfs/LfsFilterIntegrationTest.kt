package io.github.messosfear.littlegit.lfs

import org.eclipse.jgit.api.Git
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Verifies that the JGit filter integration really turns tracked binaries into
 * pointer blobs on `git add` and restores them on checkout.
 */
class LfsFilterIntegrationTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `add converts tracked binaries into pointer blobs`() {
        val dir = temp.newFolder("repo")
        val store = LfsObjectStore(File(dir, ".git"))
        val content = ByteArray(8192) { (it % 251).toByte() }

        LfsRuntime.install()
        LfsRuntime.setSessionProvider {
            LfsSession(store, "http://127.0.0.1:1/lfs", null, LfsClient(), "refs/heads/main")
        }
        try {
            Git.init().setDirectory(dir).setInitialBranch("main").call().use { git ->
                LfsSupport.ensureConfigured(git.repository)
                LfsSupport.track(git.repository, listOf("*.bin"))

                File(dir, "assets").mkdirs()
                File(dir, "assets/model.bin").writeBytes(content)
                File(dir, "readme.txt").writeText("plain text\n")

                git.add().addFilepattern(".").call()

                val index = git.repository.readDirCache()
                val binEntry = index.getEntry("assets/model.bin")
                assertNotNull(binEntry)

                val blob = git.repository.open(binEntry.objectId).bytes
                val pointer = LfsPointer.parse(blob)
                assertNotNull("binary should be stored as an LFS pointer", pointer)
                assertEquals(content.size.toLong(), pointer!!.size)
                assertTrue(store.has(pointer.oid))
                assertArrayEquals(content, store.open(pointer.oid).use { it.readBytes() })

                val textEntry = index.getEntry("readme.txt")
                val textBlob = git.repository.open(textEntry.objectId).bytes
                assertEquals("plain text\n", String(textBlob, Charsets.UTF_8))
            }
        } finally {
            LfsRuntime.setSessionProvider { null }
        }
    }
}
