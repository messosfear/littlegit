package io.github.messosfear.littlegit.lfs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class LfsFilterTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun session(): Pair<LfsSession, LfsObjectStore> {
        val store = LfsObjectStore(temp.newFolder("git"))
        val session = LfsSession(store, "http://127.0.0.1:1/lfs", null, LfsClient(), "refs/heads/main")
        return session to store
    }

    @Test
    fun `clean stores the object and writes a pointer`() {
        val (session, store) = session()
        val content = "large content ".repeat(500).toByteArray()
        val output = ByteArrayOutputStream()

        LfsFilterCommand(ByteArrayInputStream(content), output, session).run()

        val pointer = LfsPointer.parse(output.toByteArray())
        assertNotNull(pointer)
        assertEquals(content.size.toLong(), pointer!!.size)
        assertTrue(store.has(pointer.oid))
        assertArrayEquals(content, store.open(pointer.oid).use { it.readBytes() })
    }

    @Test
    fun `smudge restores the object from the store`() {
        val (session, store) = session()
        val content = "restore me ".repeat(300).toByteArray()
        val oid = store.store(content)
        val pointerBytes = LfsPointer(oid, content.size.toLong()).encode().toByteArray()

        val output = ByteArrayOutputStream()
        LfsFilterCommand(ByteArrayInputStream(pointerBytes), output, session).run()

        assertArrayEquals(content, output.toByteArray())
    }

    @Test
    fun `passes content through without a session`() {
        val content = "no lfs here\n".toByteArray()
        val output = ByteArrayOutputStream()
        LfsFilterCommand(ByteArrayInputStream(content), output, null).run()
        assertArrayEquals(content, output.toByteArray())
    }

    @Test
    fun `leaves pointer untouched when the object cannot be fetched`() {
        val (session, _) = session()
        val pointerBytes = LfsPointer("b".repeat(64), 42).encode().toByteArray()
        val output = ByteArrayOutputStream()
        LfsFilterCommand(ByteArrayInputStream(pointerBytes), output, session).run()
        assertArrayEquals(pointerBytes, output.toByteArray())
    }

    @Test
    fun `handles empty input`() {
        val output = ByteArrayOutputStream()
        LfsFilterCommand(ByteArrayInputStream(ByteArray(0)), output, null).run()
        assertEquals(0, output.size())
    }

    @Test
    fun `small text files are cleaned too`() {
        val (session, store) = session()
        val content = "tiny".toByteArray()
        val output = ByteArrayOutputStream()
        LfsFilterCommand(ByteArrayInputStream(content), output, session).run()
        val pointer = LfsPointer.parse(output.toByteArray())
        assertNotNull(pointer)
        assertEquals(4L, pointer!!.size)
        assertTrue(store.has(pointer.oid))
    }
}
