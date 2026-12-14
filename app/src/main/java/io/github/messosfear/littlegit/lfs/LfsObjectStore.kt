package io.github.messosfear.littlegit.lfs

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Local LFS cache at `.git/lfs/objects/aa/bb/<oid>`.
 */
class LfsObjectStore(gitDir: File) {

    private val root = File(gitDir, "lfs/objects")
    private val tempDir = File(gitDir, "lfs/tmp")

    fun fileFor(oid: String): File {
        require(oid.length >= 4) { "Invalid LFS oid" }
        return File(root, "${oid.substring(0, 2)}/${oid.substring(2, 4)}/$oid")
    }

    fun has(oid: String): Boolean = fileFor(oid).let { it.isFile && it.length() > 0 }

    fun sizeOf(oid: String): Long? = fileFor(oid).takeIf { it.isFile }?.length()

    fun open(oid: String): InputStream = fileFor(oid).inputStream()

    fun store(bytes: ByteArray): String {
        val oid = sha256Hex(bytes)
        val target = fileFor(oid)
        if (!target.isFile) {
            target.parentFile?.mkdirs()
            val temp = tempFile()
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }
        return oid
    }

    /** Streams [input] into the cache and returns the oid with the byte count. */
    fun storeFrom(input: InputStream): Pair<String, Long> {
        tempDir.mkdirs()
        val temp = File.createTempFile("object", ".tmp", tempDir)
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        try {
            temp.outputStream().use { out ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                    size += read
                }
            }
            val oid = digest.digest().toHexString()
            moveInto(oid, temp)
            return oid to size
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    fun storeVerified(input: InputStream, expectedOid: String): Long {
        tempDir.mkdirs()
        val temp = File.createTempFile("download", ".tmp", tempDir)
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        try {
            temp.outputStream().use { out ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                    size += read
                }
            }
            val actual = digest.digest().toHexString()
            if (!actual.equals(expectedOid, ignoreCase = true)) {
                throw LfsException("LFS object checksum mismatch: expected $expectedOid, got $actual")
            }
            moveInto(expectedOid, temp)
            return size
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    fun list(): List<LfsObject> {
        if (!root.isDirectory) return emptyList()
        return buildList {
            root.listFiles()?.forEach { level1 ->
                level1.listFiles()?.forEach { level2 ->
                    level2.listFiles()?.forEach { file ->
                        if (file.isFile && file.name.length == 64) {
                            add(LfsObject(file.name, file.length()))
                        }
                    }
                }
            }
        }
    }

    private fun moveInto(oid: String, temp: File) {
        val target = fileFor(oid)
        if (target.isFile) {
            temp.delete()
            return
        }
        target.parentFile?.mkdirs()
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    private fun tempFile(): File {
        tempDir.mkdirs()
        return File.createTempFile("object", ".tmp", tempDir)
    }

    companion object {
        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    }
}

internal fun ByteArray.toHexString(): String {
    val hex = "0123456789abcdef"
    val out = StringBuilder(size * 2)
    for (byte in this) {
        val value = byte.toInt() and 0xff
        out.append(hex[value ushr 4]).append(hex[value and 0x0f])
    }
    return out.toString()
}
