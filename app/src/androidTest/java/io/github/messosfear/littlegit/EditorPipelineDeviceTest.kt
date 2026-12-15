package io.github.messosfear.littlegit

import android.view.ContextThemeWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.messosfear.littlegit.editor.EditorLanguageSupport
import io.github.rosemoe.sora.langs.monarch.MonarchColorScheme
import io.github.rosemoe.sora.widget.CodeEditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorPipelineDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun loadsThemesAndGrammarsForTheEditor() {
        val context = instrumentation.targetContext
        EditorLanguageSupport.initialize(context)

        assertTrue(
            "Monarch theme should parse; falling back means syntax colours are lost",
            EditorLanguageSupport.colorScheme(dark = true) is MonarchColorScheme,
        )
        assertNotNull("kotlin grammar", EditorLanguageSupport.languageFor("Main.kt"))
        assertNotNull("css grammar", EditorLanguageSupport.languageFor("style.css"))
        assertNotNull("python grammar", EditorLanguageSupport.languageFor("app.py"))
    }

    @Test
    fun opensKotlinAndCssDocuments() {
        val context = instrumentation.targetContext
        EditorLanguageSupport.initialize(context)
        val scheme = EditorLanguageSupport.colorScheme(dark = false)

        instrumentation.runOnMainSync {
            val themed = ContextThemeWrapper(context, android.R.style.Theme_Material_Light)
            val editor = CodeEditor(themed)
            editor.setColorScheme(scheme)
            editor.setEditorLanguage(EditorLanguageSupport.languageFor("Main.kt"))
            editor.setText("fun main() {\n    println(\"hi\")\n}\n")
            assertEquals(4, editor.lineCount)

            editor.setEditorLanguage(EditorLanguageSupport.languageFor("style.css"))
            editor.setText(".a { color: #fff; }\n")
            assertEquals(2, editor.lineCount)
        }
    }
}
