package io.github.messosfear.littlegit.editor

import io.github.dingyi222666.regex.Regex
import io.github.dingyi222666.regex.RegexLib
import io.github.dingyi222666.regex.RegexOption
import io.github.dingyi222666.regex.RegexScanner
import io.github.dingyi222666.regex.standard.StandardRegexLib

/**
 * Monarch grammars are written for JavaScript, whose regex syntax is looser
 * than the one Android ships: `[^[0-9a-fA-F]` and a bare `}` are literals
 * there but syntax errors here, and one failing rule aborts the whole grammar.
 * Literal brackets and braces are escaped before compiling; quantifiers such
 * as `{2,3}` are kept intact.
 */
class MonarchRegexLib(
    private val delegate: RegexLib = StandardRegexLib(),
) : RegexLib {

    override fun createRegexScanner(patterns: Array<CharSequence>): RegexScanner =
        delegate.createRegexScanner(patterns.map { escapeLiterals(it.toString()) }.toTypedArray())

    override fun compile(str: CharSequence, regexOption: Set<RegexOption>?): Regex =
        runCatching { delegate.compile(escapeLiterals(str.toString()), regexOption) }
            .getOrElse { delegate.compile(str, regexOption) }
}

internal fun escapeLiterals(pattern: String): String {
    val out = StringBuilder(pattern.length + 8)
    var inClass = false
    var index = 0
    while (index < pattern.length) {
        val c = pattern[index]
        when {
            c == '\\' -> {
                out.append(c)
                if (index + 1 < pattern.length) out.append(pattern[index + 1])
                index += 2
                continue
            }
            c == '[' -> {
                if (inClass) {
                    out.append("\\[")
                } else {
                    inClass = true
                    out.append(c)
                }
            }
            c == ']' -> {
                inClass = false
                out.append(c)
            }
            inClass -> out.append(c)
            c == '{' -> {
                val end = quantifierEnd(pattern, index)
                if (end > index) {
                    out.append(pattern, index, end + 1)
                    index = end + 1
                    continue
                }
                out.append("\\{")
            }
            c == '}' -> out.append("\\}")
            else -> out.append(c)
        }
        index++
    }
    return out.toString()
}

/** Returns the index of the `}` closing a `{n}`, `{n,}` or `{n,m}` quantifier, or -1. */
private fun quantifierEnd(pattern: String, start: Int): Int {
    var index = start + 1
    val digitsStart = index
    while (index < pattern.length && pattern[index].isDigit()) index++
    if (index == digitsStart) return -1
    if (index < pattern.length && pattern[index] == ',') {
        index++
        while (index < pattern.length && pattern[index].isDigit()) index++
    }
    return if (index < pattern.length && pattern[index] == '}') index else -1
}
