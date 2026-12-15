package io.github.messosfear.littlegit.lfs

/**
 * Matches git's `.gitattributes` patterns closely enough for LFS tracking:
 * `*.bin`, `docs/` recursive, `large/`, `!keep.bin` (negation handled by the caller).
 */
object GlobMatcher {

    fun matches(pattern: String, path: String): Boolean {
        var glob = pattern.trim()
        if (glob.isEmpty()) return false
        if (glob.startsWith("/")) glob = glob.substring(1)

        val directoryOnly = glob.endsWith("/")
        if (directoryOnly) glob = glob.removeSuffix("/")

        val hasSlash = glob.contains('/')
        val target = if (hasSlash) path else path.substringAfterLast('/')

        if (regexFor(glob).matches(target)) return true
        return directoryOnly && regexFor("$glob/**").matches(path)
    }

    private fun regexFor(glob: String): Regex {
        val builder = StringBuilder("^")
        var index = 0
        while (index < glob.length) {
            when (val char = glob[index]) {
                '*' -> {
                    val isDoubleStar = index + 1 < glob.length && glob[index + 1] == '*'
                    if (isDoubleStar) {
                        val followedBySlash = index + 2 < glob.length && glob[index + 2] == '/'
                        if (followedBySlash) {
                            builder.append("(?:.*/)?")
                            index += 3
                            continue
                        }
                        builder.append(".*")
                        index += 2
                        continue
                    }
                    builder.append("[^/]*")
                }
                '?' -> builder.append("[^/]")
                '[', ']', '.', '(', ')', '+', '|', '^', '$', '@', '%', '{', '}', '\\' ->
                    builder.append('\\').append(char)
                else -> builder.append(char)
            }
            index++
        }
        builder.append('$')
        return Regex(builder.toString())
    }
}
