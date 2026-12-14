package io.github.messosfear.littlegit.lfs

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Minimal Git LFS client implementing the batch API with the basic transfer
 * adapter. Works with GitHub, GitLab, Bitbucket, Gitea and any spec compliant
 * LFS server.
 */
class LfsClient(private val http: OkHttpClient = defaultHttpClient()) {

    fun upload(
        endpoint: String,
        objects: List<LfsObject>,
        auth: LfsAuth?,
        ref: String?,
        store: LfsObjectStore,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): Int {
        if (objects.isEmpty()) return 0
        val batch = batch(endpoint, "upload", objects, auth, ref)
        var uploaded = 0
        batch.objects.forEachIndexed { index, item ->
            item.error?.let { throw LfsException("LFS upload failed for ${item.oid}: $it") }
            val upload = item.actions["upload"]
            if (upload != null) {
                val file = store.fileFor(item.oid)
                if (!file.isFile) throw LfsException("Missing local LFS object ${item.oid}")
                val request = Request.Builder()
                    .url(upload.href)
                    .headers(okhttp3.Headers.Builder().apply { upload.headers.forEach { (k, v) -> add(k, v) } }.build())
                    .put(file.asRequestBody(OCTET_STREAM))
                    .build()
                execute(request) { response ->
                    if (!response.isSuccessful) {
                        throw LfsException("LFS upload failed (${response.code}) for ${item.oid}")
                    }
                }
                item.actions["verify"]?.let { verify ->
                    val payload = JSONObject().put("oid", item.oid).put("size", item.size).toString()
                    val verifyRequest = Request.Builder()
                        .url(verify.href)
                        .headers(
                            okhttp3.Headers.Builder()
                                .apply { verify.headers.forEach { (k, v) -> add(k, v) } }
                                .build()
                        )
                        .post(payload.toRequestBody(LFS_JSON))
                        .build()
                    execute(verifyRequest) { response ->
                        if (!response.isSuccessful) {
                            throw LfsException("LFS verify failed (${response.code}) for ${item.oid}")
                        }
                    }
                }
                uploaded++
            }
            onProgress(index + 1, objects.size)
        }
        return uploaded
    }

    fun download(
        endpoint: String,
        pointers: List<LfsPointer>,
        auth: LfsAuth?,
        ref: String?,
        store: LfsObjectStore,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): Int {
        val missing = pointers.filter { !store.has(it.oid) }
        if (missing.isEmpty()) return 0
        val batch = batch(
            endpoint,
            "download",
            missing.map { LfsObject(it.oid, it.size) },
            auth,
            ref,
        )
        var downloaded = 0
        batch.objects.forEachIndexed { index, item ->
            item.error?.let { throw LfsException("LFS download failed for ${item.oid}: $it") }
            val action = item.actions["download"]
                ?: throw LfsException("LFS server returned no download action for ${item.oid}")
            val request = Request.Builder()
                .url(action.href)
                .headers(okhttp3.Headers.Builder().apply { action.headers.forEach { (k, v) -> add(k, v) } }.build())
                .get()
                .build()
            execute(request) { response ->
                if (!response.isSuccessful) {
                    throw LfsException("LFS download failed (${response.code}) for ${item.oid}")
                }
                val body = response.body ?: throw LfsException("Empty LFS response for ${item.oid}")
                body.byteStream().use { stream -> store.storeVerified(stream, item.oid) }
            }
            downloaded++
            onProgress(index + 1, missing.size)
        }
        return downloaded
    }

    fun batch(
        endpoint: String,
        operation: String,
        objects: List<LfsObject>,
        auth: LfsAuth?,
        ref: String?,
    ): LfsBatch {
        val objectArray = JSONArray()
        objects.forEach { obj ->
            objectArray.put(JSONObject().put("oid", obj.oid).put("size", obj.size))
        }
        val payload = JSONObject()
            .put("operation", operation)
            .put("transfers", JSONArray().put("basic"))
            .put("hash_algo", "sha256")
            .put("objects", objectArray)
        ref?.let { payload.put("ref", JSONObject().put("name", it)) }

        val builder = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/vnd.git-lfs+json")
            .header("User-Agent", "littlegit")
            .post(payload.toString().toRequestBody(LFS_JSON))
        authHeader(auth)?.let { builder.header("Authorization", it) }

        return execute(builder.build()) { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw LfsException(errorMessage(response.code, text))
            }
            parseBatch(text)
        }
    }

    private fun parseBatch(text: String): LfsBatch {
        val root = runCatching { JSONObject(text) }
            .getOrElse { throw LfsException("Invalid LFS batch response") }
        val transfer = root.optString("transfer", "basic")
        val array = root.optJSONArray("objects") ?: JSONArray()
        val objects = buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val oid = obj.optString("oid")
                val size = obj.optLong("size")
                val errorObject = obj.optJSONObject("error")
                val error = errorObject?.let {
                    listOfNotNull(it.optString("code").takeIf { c -> c.isNotBlank() }, it.optString("message").takeIf { m -> m.isNotBlank() })
                        .joinToString(": ")
                }
                val actions = mutableMapOf<String, LfsAction>()
                obj.optJSONObject("actions")?.let { actionsObject ->
                    actionsObject.keys().forEach { key ->
                        val actionObject = actionsObject.optJSONObject(key) ?: return@forEach
                        val href = actionObject.optString("href")
                        if (href.isBlank()) return@forEach
                        val headers = mutableMapOf<String, String>()
                        actionObject.optJSONObject("header")?.let { headerObject ->
                            headerObject.keys().forEach { name ->
                                headers[name] = headerObject.optString(name)
                            }
                        }
                        actions[key] = LfsAction(href, headers)
                    }
                }
                add(LfsBatchObject(oid, size, actions, error))
            }
        }
        return LfsBatch(transfer, objects)
    }

    private fun errorMessage(code: Int, body: String): String {
        val message = runCatching { JSONObject(body).optString("message") }.getOrNull()
        val suffix = if (message.isNullOrBlank()) "" else ": $message"
        return when (code) {
            401, 403 -> "LFS authentication failed ($code)$suffix"
            else -> "LFS request failed ($code)$suffix"
        }
    }

    private fun <T> execute(request: Request, handler: (Response) -> T): T {
        return try {
            http.newCall(request).execute().use(handler)
        } catch (e: IOException) {
            throw LfsException("LFS network error: ${e.message}", e)
        }
    }

    companion object {
        private val LFS_JSON = "application/vnd.git-lfs+json".toMediaType()
        private val OCTET_STREAM = "application/octet-stream".toMediaType()

        fun authHeader(auth: LfsAuth?): String? {
            if (auth == null) return null
            val raw = "${auth.username}:${auth.token}"
            val encoded = java.util.Base64.getEncoder().encodeToString(raw.toByteArray(Charsets.UTF_8))
            return "Basic $encoded"
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }
}
