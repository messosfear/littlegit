package io.github.messosfear.littlegit.lfs

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LfsClientTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var client: LfsClient
    private lateinit var store: LfsObjectStore

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = LfsClient(OkHttpClient())
        store = LfsObjectStore(temp.newFolder("git"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `uploads objects and verifies them`() = runBlocking {
        val content = "payload".repeat(100).toByteArray()
        val oid = store.store(content)
        val endpoint = server.url("/info/lfs").toString()

        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/vnd.git-lfs+json")
                .setBody(
                    """
                    {"transfer":"basic","objects":[{"oid":"$oid","size":${content.size},
                    "actions":{
                      "upload":{"href":"${server.url("/upload")}","header":{"X-Test":"yes"}},
                      "verify":{"href":"${server.url("/verify")}"}}}]}
                    """.trimIndent()
                )
        )
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(MockResponse().setResponseCode(200))

        val uploaded = client.upload(
            endpoint,
            listOf(LfsObject(oid, content.size.toLong())),
            LfsAuth("user", "secret"),
            "refs/heads/main",
            store,
        )
        assertEquals(1, uploaded)

        val batch = server.takeRequest()
        assertEquals("POST", batch.method)
        assertEquals("/info/lfs", batch.path)
        assertTrue(batch.getHeader("Authorization")!!.startsWith("Basic "))
        assertTrue(batch.body.readUtf8().contains("\"operation\":\"upload\""))

        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("yes", put.getHeader("X-Test"))
        assertArrayEquals(content, put.body.readByteArray())

        val verify = server.takeRequest()
        assertEquals("POST", verify.method)
        assertTrue(verify.body.readUtf8().contains(oid))
    }

    @Test
    fun `downloads objects into the store`() = runBlocking {
        val content = "downloaded".repeat(50).toByteArray()
        val oid = LfsObjectStore.sha256Hex(content)
        val endpoint = server.url("/info/lfs").toString()

        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/vnd.git-lfs+json")
                .setBody(
                    """
                    {"transfer":"basic","objects":[{"oid":"$oid","size":${content.size},
                    "actions":{"download":{"href":"${server.url("/object/$oid")}"}}}]}
                    """.trimIndent()
                )
        )
        server.enqueue(MockResponse().setBody(okio.Buffer().write(content)))

        val downloaded = client.download(
            endpoint,
            listOf(LfsPointer(oid, content.size.toLong())),
            LfsAuth("user", "secret"),
            "refs/heads/main",
            store,
        )
        assertEquals(1, downloaded)
        assertTrue(store.has(oid))
        assertArrayEquals(content, store.open(oid).use { it.readBytes() })

        val batch = server.takeRequest()
        assertTrue(batch.body.readUtf8().contains("\"operation\":\"download\""))
        val get = server.takeRequest()
        assertEquals("GET", get.method)
        assertEquals("/object/$oid", get.path)
    }

    @Test
    fun `skips objects that already exist locally`() = runBlocking {
        val content = "already".toByteArray()
        val oid = store.store(content)
        val downloaded = client.download(
            server.url("/info/lfs").toString(),
            listOf(LfsPointer(oid, content.size.toLong())),
            null,
            null,
            store,
        )
        assertEquals(0, downloaded)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `reports server errors with the response message`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"message":"Invalid token"}""")
        )
        try {
            client.batch(
                server.url("/info/lfs").toString(),
                "upload",
                listOf(LfsObject("a".repeat(64), 1)),
                null,
                null,
            )
            throw AssertionError("Expected LfsException")
        } catch (expected: LfsException) {
            assertTrue(expected.message!!.contains("Invalid token"))
        }
    }

    @Test
    fun `rejects checksum mismatches`() = runBlocking {
        val content = "actual".toByteArray()
        val wrongOid = "c".repeat(64)
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/vnd.git-lfs+json")
                .setBody(
                    """{"objects":[{"oid":"$wrongOid","size":${content.size},
                    "actions":{"download":{"href":"${server.url("/object")}"}}}]}"""
                )
        )
        server.enqueue(MockResponse().setBody(okio.Buffer().write(content)))
        try {
            client.download(
                server.url("/info/lfs").toString(),
                listOf(LfsPointer(wrongOid, content.size.toLong())),
                null,
                null,
                store,
            )
            throw AssertionError("Expected LfsException")
        } catch (expected: LfsException) {
            assertTrue(expected.message!!.contains("checksum"))
        }
        assertTrue(!File(store.fileFor(wrongOid).absolutePath).exists())
    }
}
