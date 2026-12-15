package io.github.messosfear.littlegit.editor

import android.content.Context
import android.util.Log
import io.github.dingyi222666.monarch.language.Language as MonarchGrammarLanguage
import io.github.dingyi222666.monarch.languages.BatLanguage
import io.github.dingyi222666.monarch.languages.ClojureLanguage
import io.github.dingyi222666.monarch.languages.CppLanguage
import io.github.dingyi222666.monarch.languages.CsharpLanguage
import io.github.dingyi222666.monarch.languages.CssLanguage
import io.github.dingyi222666.monarch.languages.DartLanguage
import io.github.dingyi222666.monarch.languages.DockerfileLanguage
import io.github.dingyi222666.monarch.languages.GoLanguage
import io.github.dingyi222666.monarch.languages.GraphqlLanguage
import io.github.dingyi222666.monarch.languages.HtmlLanguage
import io.github.dingyi222666.monarch.languages.JavaLanguage
import io.github.dingyi222666.monarch.languages.JavascriptLanguage
import io.github.dingyi222666.monarch.languages.JuliaLanguage
import io.github.dingyi222666.monarch.languages.KotlinLanguage
import io.github.dingyi222666.monarch.languages.LessLanguage
import io.github.dingyi222666.monarch.languages.LuaLanguage
import io.github.dingyi222666.monarch.languages.MarkdownLanguage
import io.github.dingyi222666.monarch.languages.PascalLanguage
import io.github.dingyi222666.monarch.languages.PerlLanguage
import io.github.dingyi222666.monarch.languages.PhpLanguage
import io.github.dingyi222666.monarch.languages.PowershellLanguage
import io.github.dingyi222666.monarch.languages.ProtobufLanguage
import io.github.dingyi222666.monarch.languages.PythonLanguage
import io.github.dingyi222666.monarch.languages.RLanguage
import io.github.dingyi222666.monarch.languages.RubyLanguage
import io.github.dingyi222666.monarch.languages.RustLanguage
import io.github.dingyi222666.monarch.languages.ScalaLanguage
import io.github.dingyi222666.monarch.languages.ScssLanguage
import io.github.dingyi222666.monarch.languages.ShellLanguage
import io.github.dingyi222666.monarch.languages.SqlLanguage
import io.github.dingyi222666.monarch.languages.SwiftLanguage
import io.github.dingyi222666.monarch.languages.TclLanguage
import io.github.dingyi222666.monarch.languages.TypescriptLanguage
import io.github.dingyi222666.monarch.languages.VbLanguage
import io.github.dingyi222666.monarch.languages.XmlLanguage
import io.github.dingyi222666.monarch.languages.YamlLanguage
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.langs.monarch.MonarchColorScheme
import io.github.rosemoe.sora.langs.monarch.MonarchLanguage
import io.github.rosemoe.sora.langs.monarch.registry.MonarchGrammarRegistry
import io.github.rosemoe.sora.langs.monarch.registry.ThemeRegistry
import io.github.rosemoe.sora.langs.monarch.registry.dsl.monarchLanguages
import io.github.rosemoe.sora.langs.monarch.registry.model.GrammarDefinition
import io.github.rosemoe.sora.langs.monarch.registry.model.ThemeModel
import io.github.rosemoe.sora.langs.monarch.registry.model.ThemeSource
import io.github.dingyi222666.regex.GlobalRegexLib
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import io.github.rosemoe.sora.widget.schemes.SchemeDarcula

/**
 * Wires the Sora editor to the monarch grammar pack and two bundled TextMate
 * themes (Quiet Light and Darcula).
 */
object EditorLanguageSupport {

    private const val TAG = "EditorLanguageSupport"

    private val lock = Any()

    private val grammarsReady = CountDownLatch(1)

    private val loader = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "grammar-loader").apply { isDaemon = true }
    }

    @Volatile
    private var initialized = false

    private val extensionToLanguage = mapOf(
        "kt" to "kotlin", "kts" to "kotlin",
        "java" to "java",
        "py" to "python", "pyw" to "python",
        "js" to "javascript", "mjs" to "javascript", "cjs" to "javascript", "jsx" to "javascript",
        "ts" to "typescript", "tsx" to "typescript",
        "c" to "cpp", "h" to "cpp", "cpp" to "cpp", "cc" to "cpp", "cxx" to "cpp", "hpp" to "cpp",
        "cs" to "csharp",
        "go" to "go",
        "rs" to "rust",
        "rb" to "ruby",
        "php" to "php",
        "swift" to "swift",
        "dart" to "dart",
        "lua" to "lua",
        "pl" to "perl", "pm" to "perl",
        "r" to "r",
        "scala" to "scala", "sc" to "scala",
        "clj" to "clojure", "cljs" to "clojure",
        "jl" to "julia",
        "css" to "css",
        "scss" to "scss",
        "less" to "less",
        "html" to "html", "htm" to "html",
        "xml" to "xml", "svg" to "xml", "plist" to "xml",
        "md" to "markdown", "markdown" to "markdown",
        "sh" to "shell", "bash" to "shell", "zsh" to "shell",
        "yml" to "yaml", "yaml" to "yaml",
        "sql" to "sql",
        "gradle" to "kotlin",
        "tcl" to "tcl",
        "vb" to "vb",
        "pas" to "pascal",
        "proto" to "protobuf",
        "graphql" to "graphql", "gql" to "graphql",
        "bat" to "bat", "cmd" to "bat",
        "ps1" to "powershell",
        "dockerfile" to "dockerfile",
        "gitignore" to "shell",
        "properties" to "shell",
        "toml" to "shell",
        "ini" to "shell",
        "conf" to "shell",
    )

    private val fileNameToLanguage = mapOf(
        "dockerfile" to "dockerfile",
        "makefile" to "shell",
        "cmakelists.txt" to "shell",
        ".gitignore" to "shell",
        ".gitattributes" to "shell",
        ".lfsconfig" to "shell",
    )

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            loadThemes(context.applicationContext)
            initialized = true
            loader.execute {
                installRegexEngine()
                registerGrammars()
                grammarsReady.countDown()
            }
        }
    }

    private fun awaitGrammars() {
        runCatching { grammarsReady.await(5, TimeUnit.SECONDS) }
    }

    private fun installRegexEngine() {
        runCatching { GlobalRegexLib.defaultRegexLib = MonarchRegexLib() }
            .onFailure { Log.w(TAG, "Falling back to the default regex engine", it) }
    }

    private fun loadThemes(context: Context) {
        listOf("quietlight" to false, "darcula" to true).forEach { (name, dark) ->
            runCatching {
                val json = context.assets.open("editor/$name.json")
                    .bufferedReader()
                    .use { it.readText() }
                val model = ThemeModel(ThemeSource("", name, json))
                model.isDark = dark
                ThemeRegistry.loadTheme(model, false)
            }.onFailure { Log.w(TAG, "Theme $name not loaded: ${it.message}") }
        }
    }

    private fun registerGrammars() {
        val definitions = grammarDefinitions()

        var loaded = 0
        definitions.forEach { definition ->
            runCatching { MonarchGrammarRegistry.INSTANCE.loadGrammar(definition) }
                .onSuccess { loaded++ }
                .onFailure { Log.w(TAG, "Grammar ${definition.scopeName} skipped: ${it.message}") }
        }
        Log.i(TAG, "Loaded $loaded of ${definitions.size} grammars")
    }

    internal fun grammarDefinitions(): List<GrammarDefinition<MonarchGrammarLanguage>> = monarchLanguages {
        language("java") { monarchLanguage = JavaLanguage; defaultScopeName() }
        language("kotlin") { monarchLanguage = KotlinLanguage; defaultScopeName() }
        language("python") { monarchLanguage = PythonLanguage; defaultScopeName() }
        language("javascript") { monarchLanguage = JavascriptLanguage; defaultScopeName() }
        language("typescript") { monarchLanguage = TypescriptLanguage; defaultScopeName() }
        language("html") { monarchLanguage = HtmlLanguage; defaultScopeName() }
        language("css") { monarchLanguage = CssLanguage; defaultScopeName() }
        language("scss") { monarchLanguage = ScssLanguage; defaultScopeName() }
        language("less") { monarchLanguage = LessLanguage; defaultScopeName() }
        language("markdown") { monarchLanguage = MarkdownLanguage; defaultScopeName() }
        language("shell") { monarchLanguage = ShellLanguage; defaultScopeName() }
        language("yaml") { monarchLanguage = YamlLanguage; defaultScopeName() }
        language("xml") { monarchLanguage = XmlLanguage; defaultScopeName() }
        language("sql") { monarchLanguage = SqlLanguage; defaultScopeName() }
        language("cpp") { monarchLanguage = CppLanguage; defaultScopeName() }
        language("csharp") { monarchLanguage = CsharpLanguage; defaultScopeName() }
        language("go") { monarchLanguage = GoLanguage; defaultScopeName() }
        language("rust") { monarchLanguage = RustLanguage; defaultScopeName() }
        language("ruby") { monarchLanguage = RubyLanguage; defaultScopeName() }
        language("php") { monarchLanguage = PhpLanguage; defaultScopeName() }
        language("swift") { monarchLanguage = SwiftLanguage; defaultScopeName() }
        language("dart") { monarchLanguage = DartLanguage; defaultScopeName() }
        language("lua") { monarchLanguage = LuaLanguage; defaultScopeName() }
        language("perl") { monarchLanguage = PerlLanguage; defaultScopeName() }
        language("r") { monarchLanguage = RLanguage; defaultScopeName() }
        language("scala") { monarchLanguage = ScalaLanguage; defaultScopeName() }
        language("clojure") { monarchLanguage = ClojureLanguage; defaultScopeName() }
        language("julia") { monarchLanguage = JuliaLanguage; defaultScopeName() }
        language("tcl") { monarchLanguage = TclLanguage; defaultScopeName() }
        language("vb") { monarchLanguage = VbLanguage; defaultScopeName() }
        language("pascal") { monarchLanguage = PascalLanguage; defaultScopeName() }
        language("protobuf") { monarchLanguage = ProtobufLanguage; defaultScopeName() }
        language("graphql") { monarchLanguage = GraphqlLanguage; defaultScopeName() }
        language("bat") { monarchLanguage = BatLanguage; defaultScopeName() }
        language("powershell") { monarchLanguage = PowershellLanguage; defaultScopeName() }
        language("dockerfile") { monarchLanguage = DockerfileLanguage; defaultScopeName() }
    }.build()

    fun languageIdFor(fileName: String): String? {
        val lower = fileName.lowercase()
        fileNameToLanguage[lower]?.let { return it }
        val extension = lower.substringAfterLast('.', "")
        return extensionToLanguage[extension]
    }

    fun languageFor(fileName: String): Language? {
        val id = languageIdFor(fileName) ?: return null
        awaitGrammars()
        // Grammars are registered under their scope name, not the short id.
        return runCatching {
            MonarchLanguage.create("source.$id", false).apply {
                tabSize = 4
                useTab = false
            }
        }.onFailure { Log.w(TAG, "Language source.$id unavailable: ${it.message}") }
            .getOrNull()
    }

    fun colorScheme(dark: Boolean): EditorColorScheme {
        val themeName = if (dark) "darcula" else "quietlight"
        return runCatching {
            ThemeRegistry.setTheme(themeName)
            MonarchColorScheme(ThemeRegistry.currentTheme)
        }.getOrElse {
            if (dark) SchemeDarcula() else io.github.rosemoe.sora.widget.schemes.SchemeVS2019()
        }
    }
}
