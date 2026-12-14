package io.github.messosfear.littlegit.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteUrlTest {

    @Test
    fun `parses https remotes`() {
        assertEquals("github.com", RemoteUrl.host("https://github.com/user/repo.git"))
        assertEquals("gitlab.example.com", RemoteUrl.host("https://gitlab.example.com/group/project"))
        assertTrue(RemoteUrl.isHttp("https://github.com/user/repo.git"))
        assertFalse(RemoteUrl.isSsh("https://github.com/user/repo.git"))
    }

    @Test
    fun `parses scp like remotes`() {
        assertEquals("git.launchpad.net", RemoteUrl.host("git@git.launchpad.net:owner/repo"))
        assertTrue(RemoteUrl.isSsh("git@git.launchpad.net:owner/repo"))
        assertEquals("gitlab.com", RemoteUrl.host("git@gitlab.com:group/project.git"))
    }

    @Test
    fun `derives lfs endpoints`() {
        assertEquals(
            "https://github.com/user/repo.git/info/lfs",
            RemoteUrl.lfsEndpoint("https://github.com/user/repo.git"),
        )
        assertEquals(
            "https://gitlab.com/group/project.git/info/lfs",
            RemoteUrl.lfsEndpoint("git@gitlab.com:group/project.git"),
        )
        assertEquals(
            "https://git.launchpad.net/owner/repo.git/info/lfs",
            RemoteUrl.lfsEndpoint("git@git.launchpad.net:owner/repo"),
        )
    }

    @Test
    fun `picks provider specific token usernames`() {
        assertEquals("x-access-token", RemoteUrl.defaultUsername("github.com"))
        assertEquals("oauth2", RemoteUrl.defaultUsername("gitlab.com"))
        assertEquals("x-token-auth", RemoteUrl.defaultUsername("bitbucket.org"))
        assertEquals("git", RemoteUrl.defaultUsername("git.launchpad.net"))
    }

    @Test
    fun `derives repository names`() {
        assertEquals("repo", RemoteUrl.repoNameFromUrl("https://github.com/user/repo.git"))
        assertEquals("repo", RemoteUrl.repoNameFromUrl("git@github.com:user/repo.git"))
    }

    @Test
    fun `rejects nonsense urls`() {
        assertFalse(RemoteUrl.looksValid(""))
        assertFalse(RemoteUrl.looksValid("not a url"))
    }
}
