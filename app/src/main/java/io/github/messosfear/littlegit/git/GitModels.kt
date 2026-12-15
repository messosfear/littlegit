package io.github.messosfear.littlegit.git

import java.io.File

data class RepoInfo(
    val path: String,
    val name: String,
    val branch: String?,
    val remoteUrl: String?,
    val headId: String?,
    val headSummary: String?,
    val ahead: Int,
    val behind: Int,
    val hasRemote: Boolean,
) {
    val displayBranch: String
        get() = branch ?: "detached"
}

enum class ChangeKind { ADDED, MODIFIED, DELETED, UNTRACKED, CONFLICT }

data class ChangedFile(
    val path: String,
    val kind: ChangeKind,
    val staged: Boolean,
) {
    val letter: String
        get() = when (kind) {
            ChangeKind.ADDED -> "A"
            ChangeKind.MODIFIED -> "M"
            ChangeKind.DELETED -> "D"
            ChangeKind.UNTRACKED -> "U"
            ChangeKind.CONFLICT -> "!"
        }
}

data class RepoStatus(
    val branch: String?,
    val ahead: Int,
    val behind: Int,
    val files: List<ChangedFile>,
) {
    val stagedCount: Int get() = files.count { it.staged }
    val unstagedCount: Int get() = files.count { !it.staged }
    val hasConflicts: Boolean get() = files.any { it.kind == ChangeKind.CONFLICT }
    val isClean: Boolean get() = files.isEmpty()
    val hasChanges: Boolean get() = files.isNotEmpty()
}

data class CommitEntry(
    val id: String,
    val shortId: String,
    val summary: String,
    val message: String,
    val author: String,
    val timestamp: Long,
)

data class BranchEntry(
    val name: String,
    val isRemote: Boolean,
    val isCurrent: Boolean,
)

data class PullOutcome(
    val upToDate: Boolean,
    val conflicts: List<String>,
    val headId: String?,
)

data class PushOutcome(
    val upToDate: Boolean,
    val headId: String?,
)

data class GitProgress(
    val task: String,
    val completed: Int,
    val total: Int,
) {
    val fraction: Float?
        get() = if (total > 0) (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
}

enum class PullStrategy { MERGE, REBASE, FAST_FORWARD_ONLY }

class GitFailure(message: String, cause: Throwable? = null) : Exception(message, cause)

fun File.child(relativePath: String): File = if (relativePath.isEmpty()) this else File(this, relativePath)
