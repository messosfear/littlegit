package io.github.messosfear.littlegit.lfs

import org.eclipse.jgit.attributes.FilterCommand
import org.eclipse.jgit.attributes.FilterCommandRegistry
import org.eclipse.jgit.lib.Repository
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream

/**
 * JGit has no LFS support, so `filter=lfs` attributes are served by this
 * command. Direction is inferred from the content: a pointer file is smudged
 * (content restored), anything else is cleaned (stored as an object and
 * replaced by a pointer).
 */
class LfsFilterCommand(
    private val source: InputStream,
    private val sink: OutputStream,
    private val session: LfsSession?,
) : FilterCommand(source, sink) {

    override fun run(): Int {
        val buffer = ByteArray(LfsPointer.MAX_POINTER_SIZE)
        var filled = 0
        while (filled < buffer.size) {
            val read = source.read(buffer, filled, buffer.size - filled)
            if (read < 0) break
            filled += read
        }

        if (filled == 0) return -1

        val head = buffer.copyOf(filled)
        val pointer = LfsPointer.parse(head)
        if (pointer != null) {
            smudge(pointer, head)
        } else {
            clean(head)
        }
        sink.flush()
        return -1
    }

    private fun smudge(pointer: LfsPointer, pointerBytes: ByteArray) {
        val active = session
        if (active == null) {
            sink.write(pointerBytes)
            return
        }
        if (!active.store.has(pointer.oid)) {
            runCatching {
                active.client.download(
                    active.endpoint,
                    listOf(pointer),
                    active.auth,
                    active.ref,
                    active.store,
                )
            }
        }
        if (active.store.has(pointer.oid)) {
            active.store.open(pointer.oid).use { it.copyTo(sink) }
        } else {
            sink.write(pointerBytes)
        }
    }

    private fun clean(head: ByteArray) {
        val active = session
        if (active == null) {
            sink.write(head)
            source.copyTo(sink)
            return
        }
        val combined = SequenceInputStream(ByteArrayInputStream(head), source)
        val (oid, size) = active.store.storeFrom(combined)
        sink.write(LfsPointer(oid, size).encode().toByteArray(Charsets.US_ASCII))
    }
}

object LfsRuntime {

    @Volatile
    private var provider: ((Repository) -> LfsSession?)? = null

    fun setSessionProvider(factory: (Repository) -> LfsSession?) {
        provider = factory
    }

    fun sessionFor(repo: Repository): LfsSession? = runCatching { provider?.invoke(repo) }.getOrNull()

    /** Registers the JGit filter once for the whole process. */
    fun install() {
        if (FilterCommandRegistry.isRegistered(LfsSupport.FILTER_NAME)) return
        FilterCommandRegistry.register(LfsSupport.FILTER_NAME) { repo, input, output ->
            LfsFilterCommand(input, output, sessionFor(repo))
        }
    }
}
