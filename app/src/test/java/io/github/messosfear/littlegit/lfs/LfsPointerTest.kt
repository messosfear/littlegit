package io.github.messosfear.littlegit.lfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class LfsPointerTest {

    private val oid = "a".repeat(64)

    @Test
    fun `formats and parses pointers`() {
        val pointer = LfsPointer(oid, 1234)
        val encoded = pointer.encode()
        assertEquals(
            "version https://git-lfs.github.com/spec/v1\noid sha256:$oid\nsize 1234\n",
            encoded,
        )
        assertEquals(pointer, LfsPointer.parse(encoded.toByteArray()))
        assertEquals(pointer, LfsPointer.parse(encoded))
    }

    @Test
    fun `ignores regular content`() {
        assertNull(LfsPointer.parse("hello world"))
        assertNull(LfsPointer.parse("version https://git-lfs.github.com/spec/v1\noid sha256:zzz\nsize 1\n"))
        assertNull(LfsPointer.parse("version https://git-lfs.github.com/spec/v1\noid sha256:$oid\nsize nope\n"))
    }

    @Test
    fun `rejects oversized content`() {
        val big = "version https://git-lfs.github.com/spec/v1\noid sha256:$oid\nsize 1\n".padEnd(2048, 'x')
        assertNull(LfsPointer.parse(big))
    }

    @Test
    fun `accepts byte arrays`() {
        assertNotNull(LfsPointer.parse(LfsPointer(oid, 9).encode().toByteArray()))
    }
}
