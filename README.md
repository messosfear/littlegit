# LittleGit

A small, dependency-light Git client for Android. It clones repositories, keeps
them in sync, edits files with a proper code editor, and stores large binaries
through Git LFS — all from a phone.

LittleGit is built on [JGit](https://www.eclipse.org/jgit/) for the Git object
model and transport, and on [Sora Editor](https://github.com/Rosemoe/sora-editor)
with the Monarch grammar pack for editing.

## Features

- Clone a repository, optionally choosing a specific branch and a shallow clone.
- Clone into any folder you pick, or into the app's own storage.
- Pull (merge, rebase, or fast-forward only) and push.
- Stage, unstage, discard changes, commit with a message, and browse history.
- File browser and a code editor with syntax highlighting for ~35 languages.
- File management in the browser: create files and folders, import a file with
  the system picker, rename, delete, and step above the project folder with `..`.
- Git LFS: attribute tracking, clean/smudge filters, upload on push, download on
  clone, pull and branch switch, plus a manual "download large files" action.
- HTTPS tokens and SSH keys stored encrypted with Android Keystore.
- Works with GitHub, GitLab, Bitbucket, Launchpad, Codeberg, Gitea, Forgejo and
  any other server speaking the Git smart HTTP protocol.
- Light, dark and system themes.

## Requirements

- Android 8.0 (API 26) or newer.
- JDK 17 and Android SDK 35 to build.

## Build

```bash
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

Run the unit tests with:

```bash
./gradlew :app:testDebugUnitTest
```

The tests exercise the real JGit stack against temporary repositories: clone,
branch, stage, commit, push, pull, the LFS clean filter, pointer handling and
the LFS batch API (against a mock HTTP server). No mocks are used for Git.

### Debug signing

Debug builds are signed with the key committed at `keystore/littlegit-debug.jks`
(alias `littlegit-debug`, store and key password `littlegit`, certificate
SHA-256 `ee8f97020221d8fff5eb8971abb3d6c7d48837d3c0ad14a280f611dba9417a3d`).
Because every machine and CI use that key, a debug APK downloaded from a
workflow installs over a debug APK built locally, keeping app data. The key is
public on purpose and is only for debug builds; release builds read
`keystore.properties` as before.

The key is stored twice: `keystore/littlegit-debug.jks` and a base64 copy next
to it. If a checkout loses the binary — CRLF conversion, a partial clone, an
archive tool that skips binaries — Gradle restores it from the base64 file, so
the signature never changes. `.gitattributes` marks the binary as binary for the
same reason.

If the keystore is missing and cannot be restored, the build still succeeds but
prints a warning and falls back to the machine's default debug key, which breaks
installing over other builds. Restore the shared key with:

```bash
git checkout -- keystore/littlegit-debug.jks
```

If a device already has a debug build signed with a different key, uninstall it
once before installing the new APK:

```bash
adb uninstall io.github.messosfear.littlegit.debug
```

Do not regenerate the keystore: the `android-debug.yml` workflow fails when the
APK signature no longer matches the committed key.

A GitHub Actions workflow (`.github/workflows/android-debug.yml`) runs the tests,
builds the debug APK on every push and pull request, and uploads it as the
`littlegit-debug-apk` artifact.

`.github/workflows/emulator-smoke.yml` boots an API 34 emulator, runs the
instrumented tests (Git operations, the editor pipeline and the files tab), then
launches the app and fails if it crashes on start.

## Using the app

1. Open **Settings** and set your Git name and email. Commits use these values.
2. Add a token under **Settings → Authentication** (see below), or generate an
   SSH key under **Settings → SSH** and add the public key to your Git host.
3. Tap **Clone repository**, paste the URL, optionally pick a branch, choose the
   destination folder, and clone.
4. Open the repository to see changes, files and history.

### Tokens

Tokens are stored per host and encrypted with a key held in the Android
Keystore. Create them in your provider's settings:

| Provider | Where to create | Username to enter |
| --- | --- | --- |
| GitHub | Settings → Developer settings → Personal access tokens | `x-access-token` (or your username) |
| GitLab | Preferences → Access tokens (`read_repository`, `write_repository`) | `oauth2` (or your username) |
| Bitbucket Cloud | Personal settings → App passwords | your username |
| Launchpad | `https://launchpad.net/people/+me/+git-credentials` | your Launchpad username |
| Gitea / Forgejo / Codeberg | Settings → Applications → Access tokens | your username |

The username field is optional; LittleGit falls back to the provider default for
the host. SSH remotes (`git@host:owner/repo.git`) use the SSH key instead.

### Storage

Android 11 and newer restrict writes outside the app sandbox. LittleGit offers
two options:

- **App folder** — `Android/data/io.github.messosfear.littlegit/files/repos`,
  no permissions required.
- **Any folder** — chosen with the system folder picker. LittleGit asks for
  "all files access" because JGit needs real filesystem paths; without it, only
  folders the system grants write access to can be used.

### Large files (Git LFS)

LFS support is on by default and can be tuned or disabled in settings.

- When you stage a file that matches an LFS pattern, or that is larger than the
  configured threshold, LittleGit adds the pattern to `.gitattributes` and stages
  it. The file content is stored in `.git/lfs/objects` and a pointer is committed.
- On push, pending objects are uploaded to the LFS batch API of the remote.
- On clone, pull and branch switch, pointer files are replaced with their real
  content, downloading from the server when needed.

If a server does not support LFS, pointer files stay as text and nothing breaks.

## Architecture

```
app/src/main/java/io/github/messosfear/littlegit/
├── data/        settings (DataStore), tokens, Android Keystore, storage helpers
├── git/         JGit wrapper: clone/pull/push/commit/branches, auth, SSH keys
├── lfs/         LFS pointer format, object store, batch client, JGit filters
├── editor/      Sora editor language and theme wiring
├── ui/          Compose screens (repos, clone, repo detail, editor, settings)
└── di/          AppContainer with the shared singletons
```

Everything that touches a repository runs on `Dispatchers.IO`; the UI observes
`StateFlow` state and shows progress from JGit's `ProgressMonitor`.

## Known limitations

- Merge conflicts are detected and reported, but there is no conflict editor.
- Submodules are not supported.
- No commit graph view, blame, or interactive rebase.
- LFS transfer uses the basic transfer adapter only (no `tus`/`ssh` adapters).

## License

GPL-3.0. See [LICENSE](LICENSE).
