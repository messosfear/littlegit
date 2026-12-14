package io.github.messosfear.littlegit.lfs

data class LfsObject(val oid: String, val size: Long)

data class LfsAuth(val username: String, val token: String)

data class LfsAction(
    val href: String,
    val headers: Map<String, String>,
)

data class LfsBatchObject(
    val oid: String,
    val size: Long,
    val actions: Map<String, LfsAction>,
    val error: String?,
)

data class LfsBatch(
    val transfer: String,
    val objects: List<LfsBatchObject>,
)

class LfsException(message: String, cause: Throwable? = null) : Exception(message, cause)
