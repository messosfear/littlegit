package io.github.messosfear.littlegit.editor

import io.github.dingyi222666.regex.GlobalRegexLib
import io.github.rosemoe.sora.langs.monarch.registry.MonarchGrammarRegistry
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
}
