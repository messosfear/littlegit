package io.github.messosfear.littlegit.editor

import io.github.dingyi222666.regex.Regex
import io.github.dingyi222666.regex.RegexLib
import io.github.dingyi222666.regex.RegexOption
import io.github.dingyi222666.regex.RegexScanner
import io.github.dingyi222666.regex.standard.StandardRegexLib

/**
 * Monarch grammars are written for JavaScript, where an unescaped `[` inside a
 * character class is a literal (the CSS grammars use `[^[0-9a-fA-F]`). Java's
 * pattern compiler rejects that form and aborts grammar loading, so brackets
 * inside classes are escaped first. Escaping does not change what the pattern
 * matches.
 */
class MonarchRegexLib(
    private val delegate: RegexLib = StandardRegexLib(),
) : RegexLib {

    override fun createRegexScanner(patterns: Array<CharSequence>): RegexScanner =
        delegate.createRegexScanner(patterns.map { escapeLiteralBrackets(it.toString()) }.toTypedArray())

    override fun compile(str: CharSequence, regexOption: Set<RegexOption>?): Regex =
        runCatching { delegate.compile(escapeLiteralBrackets(str.toString()), regexOption) }
            .getOrElse { delegate.compile(str, regexOption) }
}

internal fun escapeLiteralBrackets(pattern: String): String {
    val out = StringBuilder(pattern.length + 8)
    var inClass = false
    var escaped = false
    for (c in pattern) {
        if (escaped) {
            out.append(c)
            escaped = false
            continue
        }
        when (c) {
            '\\' -> {
                out.append(c)
                escaped = true
            }
            '[' -> if (inClass) out.append("\\[") else {
                inClass = true
                out.append(c)
            }
            ']' -> {
                inClass = false
                out.append(c)
            }
            else -> out.append(c)
        }
    }
    return out.toString()
}
