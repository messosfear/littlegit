package io.github.messosfear.littlegit.lfs

/**
 * The pointer file format from https://github.com/git-lfs/git-lfs/blob/main/docs/spec.md
 */
data class LfsPointer(val oid: String, val size: Long) {

    fun encode(): String = buildString {
        append("version ").append(VERSION).append('\n')
        append("oid sha256:").append(oid).append('\n')
        append("size ").append(size).append('\n')
    }

    companion object {
        const val VERSION = "https://git-lfs.github.com/spec/v1"
        const val MAX_POINTER_SIZE = 1024

        private val oidPattern = Regex("^[0-9a-f]{64}$")

        fun parse(bytes: ByteArray): LfsPointer? {
            if (bytes.isEmpty() || bytes.size > MAX_POINTER_SIZE) return null
            return parse(String(bytes, Charsets.US_ASCII))
        }

        fun parse(text: String): LfsPointer? {
            if (text.length > MAX_POINTER_SIZE) return null
            val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            if (lines.size < 3) return null
            if (lines[0] != "version $VERSION") return null
            if (!lines[1].startsWith("oid sha256:")) return null
            val oid = lines[1].removePrefix("oid sha256:")
            if (!oidPattern.matches(oid)) return null
            if (!lines[2].startsWith("size ")) return null
            val size = lines[2].removePrefix("size ").toLongOrNull() ?: return null
            if (size < 0) return null
            return LfsPointer(oid, size)
        }
    }
}
