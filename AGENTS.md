# AGENTS.md

LittleGit is an Android Git client built with Kotlin, Jetpack Compose, JGit and
Sora Editor.

## Build and test

```bash
export ANDROID_HOME=/opt/android-sdk      # this workspace ships the SDK here
./gradlew :app:assembleDebug              # debug APK
./gradlew :app:testDebugUnitTest          # JVM unit tests (real JGit repos)
./gradlew :app:lintDebug                  # Android lint
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Layout

- `data/` — DataStore settings, encrypted tokens, storage helpers.
- `git/` — `GitOps` is the only entry point for repository work; it owns the
  JGit lifecycle (`open(path).use { }`) and maps errors to `GitFailure`.
- `lfs/` — pointer format, object store, batch API client, JGit filter command.
  `LfsRuntime` registers the filter once per process; `LfsRuntime.setSessionProvider`
  is set in `AppContainer`.
- `ui/` — Compose screens with one ViewModel each; screens receive state through
  `StateFlow` and never touch JGit directly.
- `di/AppContainer.kt` — application-scoped singletons, exposed to Compose through
  `LocalAppContainer`.

## Conventions

- Long operations run on `Dispatchers.IO` inside `GitOps`; ViewModels call them
  from `viewModelScope`.
- All user-visible text goes through `res/values/strings.xml`.
- Tests use real temporary repositories (`TemporaryFolder`), never mocks. The
  LFS HTTP client is tested with OkHttp `MockWebServer`.
- Keep `GitOps` free of Android UI concerns so it stays unit-testable.

## Editor language support

- Grammars come from `monarch-language-pack` and are registered under their
  scope name (`source.<id>`), so `MonarchLanguage.create` must be called with
  `"source.$id"`, never the short id.
- Android's regex engine rejects JavaScript-style patterns used by the CSS,
  SCSS, Less, C#, Scala, Protobuf, Tcl and Dockerfile grammars (literal `[`
  inside a class, bare `{`/`}`). `MonarchRegexLib` escapes those before
  compiling; `GrammarLoadingTest` compiles every registered grammar on the JVM
  as a regression check.
- Grammar compilation runs on a background thread started from
  `EditorLanguageSupport.initialize`; `languageFor` waits for it briefly.

## Debug signing

- `keystore/littlegit-debug.jks` (alias `littlegit-debug`, password `littlegit`)
  is committed and used by the `debug` signing config, so local and CI debug
  APKs are interchangeable. `android-debug.yml` checks the APK's SHA-256
  certificate digest; regenerating the key breaks that check and forces every
  device to uninstall once.
- `keystore/littlegit-debug.jks.base64` is the same key in text form. Gradle
  restores the binary from it when the checkout lost the file, and prints a
  warning plus a fallback to the default debug key when both are gone.

## Files tab

- `GitOps` file operations (`createFile`, `createDirectory`, `rename`, `delete`,
  `importFile`) all go through `resolveInWorkTree`, which rejects absolute paths,
  `..` escapes and anything inside `.git`.
- The files tab tracks a repository relative `currentDir` plus an optional
  `outsideDir` (absolute). `..` walks past the repository root into the parent
  folder; outside browsing is read-only and a `Project` chip returns.
- Menu items that open a dialog carry an ellipsis (`Rename…`, `Delete…`) so the
  instrumented UI test can tell them apart from the dialog buttons.

## Emulator checks

`.github/workflows/emulator-smoke.yml` boots an API 34 emulator, runs the
instrumented tests (`GitOpsDeviceTest`, `EditorPipelineDeviceTest`), then
launches the app and fails if the process dies or logcat shows a fatal
exception. Artefacts: `emulator-diagnostics` (logcat, screenshot, test output).
Local verification of Android-only behaviour needs this workflow; the JVM unit
tests cannot catch regex or theme parsing differences.
