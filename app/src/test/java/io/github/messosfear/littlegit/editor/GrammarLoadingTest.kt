package io.github.messosfear.littlegit.editor

import io.github.dingyi222666.regex.GlobalRegexLib
import io.github.rosemoe.sora.langs.monarch.registry.MonarchGrammarRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarLoadingTest {

    @Test
    fun everyGrammarCompilesWithRe2() {
        GlobalRegexLib.defaultRegexLib = MonarchRegexLib()

        val failures = EditorLanguageSupport.grammarDefinitions().mapNotNull { definition ->
            runCatching { MonarchGrammarRegistry.INSTANCE.loadGrammar(definition) }
                .exceptionOrNull()
                ?.let { "${definition.scopeName}: ${it.message}" }
        }

        assertTrue("Grammars failed to compile: $failures", failures.isEmpty())
    }

    @Test
    fun escapesLiteralBracketsAndBraces() {
        assertEquals("[^\\[0-9a-fA-F]", escapeLiterals("[^[0-9a-fA-F]"))
        assertEquals("^(?:\\})", escapeLiterals("^(?:})"))
        assertEquals("^(?:\\{\\})", escapeLiterals("^(?:{})"))
        assertEquals("a{2,3}b{4}c", escapeLiterals("a{2,3}b{4}c"))
        assertEquals("[{}-]", escapeLiterals("[{}-]"))
        assertEquals("\\{", escapeLiterals("\\{"))
    }
}
