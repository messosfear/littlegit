package io.github.messosfear.littlegit.lfs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobMatcherTest {

    @Test
    fun `matches extension patterns anywhere`() {
        assertTrue(GlobMatcher.matches("*.bin", "model.bin"))
        assertTrue(GlobMatcher.matches("*.bin", "assets/deep/model.bin"))
        assertFalse(GlobMatcher.matches("*.bin", "model.txt"))
    }

    @Test
    fun `matches anchored directory patterns`() {
        assertTrue(GlobMatcher.matches("assets/**", "assets/a/b/c.png"))
        assertTrue(GlobMatcher.matches("assets/**", "assets/c.png"))
        assertFalse(GlobMatcher.matches("assets/**", "other/c.png"))
    }

    @Test
    fun `matches directory patterns recursively`() {
        assertTrue(GlobMatcher.matches("assets/", "assets/c.png"))
        assertTrue(GlobMatcher.matches("assets/", "assets/nested/c.png"))
        assertFalse(GlobMatcher.matches("assets/", "assetsx/c.png"))
    }

    @Test
    fun `matches exact paths`() {
        assertTrue(GlobMatcher.matches("docs/readme.md", "docs/readme.md"))
        assertFalse(GlobMatcher.matches("docs/readme.md", "other/docs/readme.md"))
    }

    @Test
    fun `supports question mark wildcards`() {
        assertTrue(GlobMatcher.matches("file?.txt", "file1.txt"))
        assertFalse(GlobMatcher.matches("file?.txt", "file10.txt"))
    }
}
