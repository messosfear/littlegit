package io.github.messosfear.littlegit.lfs

import org.eclipse.jgit.lib.Repository

/**
 * Everything the LFS filter and push/pull paths need for one repository.
 */
class LfsSession(
    val store: LfsObjectStore,
    val endpoint: String,
    val auth: LfsAuth?,
    val client: LfsClient,
    val ref: String?,
) {
    companion object {
        fun forRepository(
            repo: Repository,
            auth: LfsAuth?,
            client: LfsClient = LfsClient(),
        ): LfsSession? {
            val gitDir = repo.directory ?: return null
            val endpoint = LfsSupport.lfsUrl(repo) ?: return null
            val branch = repo.branch?.let { "refs/heads/$it" }
            return LfsSession(LfsObjectStore(gitDir), endpoint, auth, client, branch)
        }
    }
}
