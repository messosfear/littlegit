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
