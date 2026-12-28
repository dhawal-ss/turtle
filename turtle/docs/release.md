# Releasing Turtle

Turtle ships under its own identity, from its own repository, with its own signing key. This page is
the procedure. Owner decisions behind it: 23 Nov 2026 (roadmap step 5b).

## What defines a release

| What | Where | Notes |
| --- | --- | --- |
| Version (`0.1.5`), Android `versionCode` (`6`), Android app id (`app.turtleplayer`) | `turtle/branding.properties` | The single source. The app id is permanent once shipped |
| Release repository (`dhawal-ss/turtle`) | `turtle/bridge/.../TurtleRelease.kt` | Both in-app updaters read it (HOOKS.md #64, #65) |
| Release notes | `turtle/docs/changelog.md` | One `## <version>` section per release |
| Build and draft release | `.github/workflows/turtle-release.yml` | Builds when `main` gets a version that has no tag yet; a `v*.*.*` tag turns that build into a draft |
| Pinned Android signing certificate | `turtle/release/signing-cert.sha256` | Create it before the first release (below) |

How the values reach the apps:

- **Android app id and versionCode**: `turtle/release/identity.android.gradle`, applied by one line at
  the end of `androidApp/build.gradle.kts` (HOOKS.md #63). Debug builds are `app.turtleplayer.debug`,
  benchmark builds `app.turtleplayer.benchmark`.
- **Version name** (Android `versionName`, `BuildConfig.APP_VERSION` on both platforms, the Windows
  package version): the release workflow passes `-PappVersion=<version>`. A local build without that
  flag still reports upstream's `appVersion` from `gradle.properties` (14.1.0 today). The updaters
  compare that number with Turtle's release tags, so a local build never sees a `0.x` release as an
  update. Test the updater with `-PappVersion=0.0.1`.

## One-time setup (maintainer)

1. **Nothing to do about upstream's workflows: they are not in the repository.** `nightly.yml`
   publishes a release tagged `nightly` to whatever repository it runs in, and both updaters treat
   `nightly` specially, so none of upstream's workflows may run here. They are deleted and listed in
   `turtle/upstream-removed.txt`, and `turtle/scripts/prune-upstream.sh` removes them again after
   an upstream merge, new ones included (`turtle/FORK.md`).
2. **Make the signing key, pin it and set its secrets** in one go, on your own computer (never a CI
   runner), from the repository root in Git Bash or any bash, with `gh` signed in:
   ```
   bash turtle/scripts/setup-release-signing.sh
   ```
   It asks for a password (twice), makes `~/turtle-release-keys/turtle-release.jks` (RSA 4096, 100
   years, alias `turtle`; pass another path as the first argument), writes the certificate's SHA-256
   to `turtle/release/signing-cert.sha256` and sets `TURTLE_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`,
   `KEY_PASSWORD` and `KEY_ALIAS`. The password goes to keytool and gh through the environment and
   stdin, never a command line or a file. Run again with the same file, it reuses the key. Then
   commit the pin and keep two copies of the key and password (below). Steps 3 and 4 say what it
   does, for doing it by hand.
3. **Repository secrets** (Settings, Secrets and variables, Actions):
   - `TURTLE_KEYSTORE_BASE64`: `base64 -w0 turtle-release.jks`
   - `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`
   - Optional: `LASTFM_API_KEY`, `LASTFM_SECRET`, `LYPRIO_BASE_URL`, `LYPRIO_HMAC_KEY`. Without them
     Last.fm scrobbling and Lyprio lyrics build with empty keys and do not work. Upstream's keys
     belong to Metrolist; ask before reusing them.
   - `TURTLE_SYNC_TOKEN`: a fine-grained personal access token on `dhawal-ss/turtle` with
     Contents, Pull requests and Workflows set to read and write (or a GitHub App token with the same
     permissions). Only `turtle-upstream-sync.yml` uses it: the default token cannot push upstream's
     workflow files to `upstream-mirror`, and a PR it opens runs no checks. Until it is set, the sync
     does nothing and says so in a warning on the run, and releases fail the upstream freshness
     check (below).
4. **Pin the certificate before the first tag.** From the offline key, run
   `keytool -list -v -keystore turtle-release.jks -alias turtle` and copy the value of the `SHA256:`
   line (colons, spaces and case don't matter: the workflow strips them) into
   `turtle/release/signing-cert.sha256`, then commit it. The workflow refuses to build without the
   pin, and fails when the APK's certificate differs from it. To check a built APK by hand:
   `apksigner verify --print-certs androidApp-release.apk` (the `SHA-256 digest` line).

### Signing custody

- Keep two offline copies of `turtle-release.jks` and its passwords (for example an encrypted USB
  drive and a password manager). Lose the key and no installed copy can ever update again.
- The repository never holds the key, its passwords or the base64 text. The workflow decodes the key
  into the runner's temporary folder and deletes it after the build.
- To change keys, use APK Signature Scheme v3 rotation (`apksigner rotate`), which the Android updater
  accepts. Do not simply sign with a new key: installs would refuse the update.
- Windows builds are not Authenticode-signed (upstream's are not either); users check `SHA256SUMS`
  and GitHub's asset digests. Buying a code-signing certificate is a separate owner decision.

## Cutting a release

1. Merge upstream first: unless every `upstream-mirror` commit is merged, the workflow refuses a
   release whose newest upstream commit is more than seven days old (`turtle/FORK.md`). It also
   refuses a release when there is no `upstream-mirror` branch (`TURTLE_SYNC_TOKEN` not set, or the
   sync never ran). For an urgent fix, set the repository variable
   `TURTLE_ALLOW_STALE_UPSTREAM=true`, and clear it afterwards.
2. In one commit on `main`:
   - raise `version` in `turtle/branding.properties` (semantic versioning);
   - raise `androidVersionCode` by 1 (it must grow with every release, rollbacks included);
   - add a `## <version>` section at the top of `turtle/docs/changelog.md`, including the upstream
     Metrolist version the release is built on.
3. If you like, run the checks here first (step 4 runs them on GitHub anyway): `./gradlew -p turtle/engines check`,
   `./gradlew :turtle-bridge:desktopTest :turtle-ui:desktopTest` (the bridge tests include
   `TurtleReleaseTest`, which checks the changelog section, the identity values and the privacy
   policy link) and `bash turtle/scripts/check-release-endpoints.sh`. Turtle verify runs the same on
   every push to `main`.
4. Push `main`. `turtle-release.yml` sees a version without a tag and builds every app at once, next to
   the tests, and packs them with `SHA256SUMS`. The iPhone app takes about 40 minutes and is left out
   of the pack. Each app is attached to the run as soon as it is built, so you can start trying one
   while the rest finish. A newer push to `main` starts the build over, so push the last change first.
   Raise the version early: every push until the tag then builds on what the push before it compiled.
5. Tag that commit and push the tag: `git tag v<version> && git push origin v<version>`. The tag builds
   nothing. It takes the finished files from step 4 and makes the draft, which takes a few minutes. If
   step 4 is still running it waits, and if there is no finished build of the commit it builds the apps
   itself. The files are kept for 14 days. The tag's last job adds the iPhone app when it is built, also
   after you publish. Until then its download button finds no file, so don't raise the version again
   before it has joined.
6. Step 4 checks, and the tag checks again, that the tag is `v<version>` (tag only), that
   `androidVersionCode` is higher than in every earlier Turtle tag (upstream's own `v*` tags, which have no `branding.properties`, are
   ignored), that the changelog has the section, that `TurtleRelease.REPOSITORY` is this
   repository, that the signing certificate is pinned, that the upstream merge is fresh, and that the
   updaters point at Turtle. Step 4 then runs the engine, bridge and Shell tests,
   builds the signed APK (checking its app id, version and certificate) and the Windows zip, plus
   the macOS DMG, the Linux AppImage and the iOS IPA, writes `SHA256SUMS`, and the tag
   creates a **draft** release. The draft needs only the APK and the zip: if one of the others fails to build,
   the draft is made without it and the run says which file is missing.
7. Download the draft's assets, install them (Android over the previous release; Windows over the
   previous folder), and check the on-device list below. Then publish the draft on GitHub.
8. After the very first release, delete the "0.1.0 isn't out yet" note under Download in
   `README.md` and the same note (`id="prerelease"`) in `turtle/site/index.html`, then
   publish the site again (see [The website](#the-website)).

The files a release carries. The README's download buttons link straight to these names
(`releases/latest/download/<name>`), so they have no version in them and must not change:

| File | For | Built by job |
| --- | --- | --- |
| `androidApp-release.apk` | Android and Android TV | `android` |
| `Turtle-windows-x64-setup.exe` | Windows, the installer | `windows` |
| `Turtle-windows-x64.zip` | Windows, a folder to unzip anywhere. Also what every Windows copy updates from, installed ones too | `windows` |
| `Turtle-macos-arm64.dmg` | macOS on Apple silicon, unsigned. Intel Macs had one up to 0.1.3 | `macos` |
| `Turtle-linux-x64.AppImage` | Linux | `linux` |
| `Turtle-ios.ipa` | iPhone and iPad, unsigned | `ios` |
| `SHA256SUMS` | Checking a download | `publish` |

A button whose file is missing from the newest release gives a 404, so attach any file that failed
to build before publishing, or say in the release notes that it's missing.

macOS packaging refuses a version that starts with 0. While Turtle is at 0.x the macOS jobs pass
`--init-script turtle/scripts/mac-package-version.init.gradle`, which gives the bundle
`1.<minor>.<patch>` and leaves the version the app shows and compares alone. `turtle-builds.yml`
builds the same way; test build run 47631553257 (6 Dec 2026) built both DMGs (arm64 and x64) this way.

Drafts are invisible to the updaters (GitHub's unauthenticated releases API leaves them out), so
nothing reaches users before step 6.

## Continuous checks

`.github/workflows/turtle-verify.yml` ("Turtle verify") runs on every push to `main`, on every PR
(the daily upstream sync PR included) and by hand:

- **hook-ledger**: the hook guard's self-test (`turtle/scripts/test-check-hooks.sh`), then
  `turtle/scripts/check-hooks.sh` against the push's previous commit or the PR's base. Upstream
  merge commits and upstream's own commits are skipped by content (no `turtle/` tree), not by branch
  name.
- **release-endpoints**: `turtle/scripts/check-release-endpoints.sh`.
- **engines**: `./gradlew -p turtle/engines check` (engine tests and golden sets).
- **desktop**: `./gradlew :turtle-bridge:desktopTest :turtle-ui:desktopTest :desktopApp:compileKotlinJvm`,
  with the test reports and Shell's screenshots kept as an artifact.
- **android**: `./gradlew :androidApp:compileDebugKotlin`.

### Desktop FFmpeg

Since the 5 Dec 2026 upstream merge, upstream's desktop build stops in CI unless its
`.github/actions/desktop-ffmpeg` action has run first: the action restores a trimmed FFmpeg for
the job's platform from GitHub's cache, or builds it when the cache has none, and tells Gradle
where the jar is (`METROLIST_FFMPEG_JAR`). Every Turtle job that runs a desktop Gradle task has
that step before "Prepare CI Gradle": the desktop job here, the Windows, macOS and Linux jobs of
`turtle-builds.yml`, and the bridge, Windows, macOS and Linux jobs of `turtle-release.yml`. A new desktop job
needs it too. The first run on a platform builds FFmpeg and takes longer; those jobs have 120
minutes for it. A cache saved by a tag can only be read by that tag, which is why the release apps are
built on `main`. GitHub drops a cache nobody has used for seven days, so the first build after a quiet
week makes it again. A build on your own computer is not affected: there Gradle takes FFmpeg from
Maven as before.

The daily `turtle-upstream-sync.yml` keeps one rolling `sync/upstream` branch and PR (see
`turtle/FORK.md`). It needs `TURTLE_SYNC_TOKEN` (one-time setup, step 3) and fails, listing the
conflicted files, when upstream does not merge cleanly.

## Rolling back means rolling forward

Android cannot install an older `versionCode` over a newer one without uninstalling, which deletes
the user's data, and upstream's database refuses to open after a downgrade. So a bad release is
replaced, never reverted in place:

1. **Fix forward as soon as possible.** Revert the bad change on `main` (keep any database migration
   it added: Room refuses downgrades, and Turtle's own `SqlitePlayEventStore` migrations only add
   tables and indexes), raise `version` to the next patch and `androidVersionCode` by 1, and release.
   This is the only path that reaches every install.
2. **Meanwhile, hide the bad release.** Marking it a pre-release is **not** enough: Android's normal
   check skips pre-releases, but the desktop updater and both platforms' crash recovery still offer
   them. Turn it back into a draft instead:
   `gh api -X PATCH repos/dhawal-ss/turtle/releases/<release id> -F draft=true`
   (find the id with `gh api repos/dhawal-ss/turtle/releases --jq '.[] | [.id, .tag_name] | @tsv'`).
   Try this once in a drill before it is needed.
3. Note the bad version in `turtle/docs/changelog.md` under the fix's section.

## Data and identity notes

### Android: existing test installs move to a new app id

`app.turtleplayer` (and `app.turtleplayer.debug`) is a new app on the phone. It installs beside the
older test builds (`com.metrolist.music.debug`, `com.metrolist.music.debug.t2`) and beside Metrolist,
and starts empty.

- **Upstream data** (library, playlists, upstream history, settings, sign-in): make a backup in the
  old app (Settings, Backup and restore) and restore it in the new one. On its next start Turtle
  imports the restored plays through `MetrolistHistoryImport`. Only restored plays older than
  Turtle's own first recorded play are imported. Plays the old app made after that are dropped, so
  restore the backup before playing anything in Turtle, and stop using the old app once you have
  made the backup. After Clear listening history nothing is imported again, and a song removed from
  Your listening stays out of later imports.
- **Turtle-only data** (`turtle.db`: Turtle's play history, feedback, Not interested, artist links,
  kept shelves) is **not** in that backup. Builds that have Settings, Turtle data can back it up to a
  file and restore it in the new app. From an older test build without it,
  the only way across is a developer copy with adb between two debuggable builds. With the new
  debug build installed and the backup restored, but before opening the new app again:
  ```
  adb shell am force-stop com.metrolist.music.debug.t2
  adb shell am force-stop app.turtleplayer.debug
  for f in turtle.db turtle.db-wal turtle.db-shm; do
    adb exec-out run-as com.metrolist.music.debug.t2 sh -c "cat databases/$f 2>/dev/null" > "$f"
  done
  adb shell run-as app.turtleplayer.debug sh -c 'mkdir -p databases && rm -f databases/turtle.db databases/turtle.db-wal databases/turtle.db-shm'
  for f in turtle.db turtle.db-wal turtle.db-shm; do
    [ -s "$f" ] && adb exec-in run-as app.turtleplayer.debug sh -c "cat > databases/$f" < "$f"
  done
  ```
  Keep the copies off the repository and delete them afterwards: they hold listening history. A
  release build (`app.turtleplayer`) is not debuggable, so `run-as` cannot write into it.
- Shortcuts and links (`metrolist://`, `metrolist.cc`, YouTube links, Discord sign-in) still use
  upstream's schemes and action names. With Metrolist also installed, Android may ask which app to
  open, or open Metrolist. Turtle cannot verify `metrolist.cc` or YouTube's domains, so those links
  never open it by default.

### Windows: its own data folder

Turtle keeps everything under `%LOCALAPPDATA%\TurtlePlayer` (`data`, `config`, `state`, `cache`, the
`WebView2` sign-in profile and the startup `cds` cache), instead of Metrolist's `%USERPROFILE%\.local`,
`.config`, `.cache` folders and `%LOCALAPPDATA%\Metrolist`. On macOS and Linux the folder is
`~/.turtleplayer`; set XDG variables and both apps share them again.

On its first start, `DesktopDataMigration` copies the old trees into it before anything opens a
database: the library database, downloads, fonts, playlist covers, `turtle.db`, settings, the
encrypted sign-in secrets and the download catalog. It copies each tree to a staging folder and then
renames it into place, never deletes or changes the source, and does nothing once the destination
exists. It skips lock files, SQLite `-shm` index files (rebuilt on open), the song and image caches (they refill as you listen), and the WebView2
profile (the account itself is in the copied secrets). It resets the copied update cache so Metrolist's
releases are never offered as a Turtle update. Each copy is logged in
`%LOCALAPPDATA%\TurtlePlayer\state\turtleplayer\data-migration.log`.

- Close Metrolist and any older Turtle build before the first start of this version, so the database
  is copied while nothing writes to it. If one is still running, every copied database is opened and
  checked (`PRAGMA quick_check`) before the copy is used; a torn copy is taken again, up to three
  times, and then reported as FAILED instead of being used.
- If a copy failed (see the log), Turtle starts that part empty and does not retry by itself, because
  the part now exists. Close Turtle, delete the tree the log lists under `TurtlePlayer`, and start
  Turtle again to retry. The Metrolist original is never changed.
- Turtle and Metrolist can now run at the same time; they no longer share the single-instance lock,
  library, history, settings or update cache. Device Connect and casting listen on local ports, so
  use those in one app at a time (not checked on a device).
- Still shared with Metrolist: the `metrolist://` and `metrolist-auth://` link handlers (whichever app
  started last owns them) and the installer registry key that upstream's manager uses. Turtle's installer
  doesn't use that key, so upstream's updater can't install; Turtle's own does (see [Updates](#updates)).
- The window's taskbar identity is `Turtle.Desktop` (HOOKS.md #66), so Turtle and Metrolist group
  separately and media controls name Turtle.
- Playlist covers referenced from the library database keep pointing at Metrolist's folder; they still
  show while that folder exists.
- Linux, not part of the pilot: with no `XDG_DATA_HOME`, the Discord sign-in `.desktop` file is
  written under `~/.turtleplayer/data/applications`, where desktop environments do not look.

### Updates

Every platform reads `releases/latest` from Turtle's repository (drafts and pre-releases are left
out), at start and then at most once an hour, and offers each version once.

| Platform | What happens | Code |
| --- | --- | --- |
| Android, Android TV | Upstream's updater installs `androidApp-release.apk` in the app after checking GitHub's SHA-256 and Turtle's signing certificate. Turtle turns its automatic install on once per install, so after Android's one-time "install unknown apps" permission an update installs by itself when nothing is playing (Android 12+). Settings, Updates turns it off and the choice is kept | HOOKS.md #64, `PlatformUpdates.android.kt` |
| Windows (installed or unzipped), macOS (DMG), Linux (AppImage) | Turtle's own updater downloads this platform's file, refuses it unless its size and SHA-256 match GitHub's `digest`, unpacks it beside the install and swaps it in after Turtle quits ("Restart now" does it straight away). A failed swap puts the old copy back. Portable data (`.metrolist`, `portable.txt`) is kept | `TurtleSelfUpdate.kt`, `PlatformUpdates.desktop.kt` |
| iPhone, iPad, and a desktop copy that can't update itself | A notice, once per version, with "Open releases" and "Not now" | `TurtleUpdateCheck.kt`, `ShellUpdateNotice.kt` |

- A desktop copy updates itself only when it runs from a released package Turtle can write to: the
  Windows folder, installed or unzipped (it has `install-manifest.json` and `app/`), an AppImage, or a `.app`
  bundle. A development run, a read-only folder, Windows or Linux on ARM, or a release without
  GitHub's digest gets the notice instead.
- Turtle's desktop notice replaces upstream's "update available" snackbar: on first start it copies
  the person's update-notice choice into its own setting and turns upstream's off.
- Work files live in `.turtle-update` inside the Windows folder, or `.turtle-update-<name>` beside
  the AppImage or app bundle. `update.log` there says what the last swap did.
- **The asset names are a contract.** Installed copies look for files ending
  `-windows-x64.zip`, `-macos-arm64.dmg`, `-macos-x64.dmg` and `-linux-x64.AppImage`, and the
  zip must keep `Turtle.exe` at its top level. Renaming any of them strands every installed
  copy on its old version, falling back to the notice.
- Tested: download checks, zip unpacking (including a zip that tries to write outside its folder),
  and the Windows swap and rollback with real PowerShell, on Windows. The AppImage swap has a test
  that runs only on Linux, and the macOS path (`hdiutil`, `ditto`) has not been run on a Mac.
- Until 0.1.6, "Restart now" ended the program from inside the click, which could leave Turtle running
  without a window, so the swap found its files in use. It now closes the way the window does
  (`TurtleUiSlots.desktopQuit`) and is stopped after 15 seconds if that gets stuck. Tested on Windows on
  27 Dec 2026 with whole packages: with an exit made to hang on purpose, 0.1.5 never ended, and the
  fixed build ended after 15 seconds and updated.

### The Windows installer

`turtle/windows/Turtle.iss` (Inno Setup 6), built from the shipped zip by
`turtle/scripts/make-windows-setup.ps1`, so both carry the same files.

- It installs for one person without admin rights, in `%LOCALAPPDATA%\Programs\Turtle` unless they pick
  another folder. Turtle can write there, so it updates itself from the zip like any other copy.
- An installed Turtle uses the same data folder as an unzipped one, `%LOCALAPPDATA%\TurtlePlayer`, and
  uninstalling leaves it alone.
- Setup closes an open Turtle, a hidden one too, and drops an update that was waiting. It refuses a
  folder that holds something else, because an update or an uninstall removes `app` and `runtime` whole.
- `AppId` must never change. `TurtleWindowsInstall.kt` finds the "Installed apps" entry by it and
  corrects the version there after Turtle has updated itself.
- Not signed. Windows may warn about an unknown publisher until Turtle has a certificate.
- `turtle/scripts/try-windows-setup.ps1` installs, opens, updates and removes it on GitHub's Windows
  machine for every release, before the files are kept.

### Crash reporting (Sentry)

Off in every Turtle build (owner decision, 6 Dec 2026). Upstream reports to **Metrolist's** Sentry
project with its own DSN, so behavior patch #86 makes `isCrashReportingAvailable()` return false.
Every upstream path asks it first: Sentry never starts (and `Sentry.close()` runs for anyone who
opted in on an earlier build), playback errors are not reported, and the first-run consent page and
the Privacy switch are not shown, on Android, desktop and iOS. The Windows migration also drops
`sentryEnabled` and `desktopPendingOnboardingSentryConsent` from the copied settings. Shell's
description for the switch (`shell_set_crash_reports_body`) stays for when it comes back. To give
Turtle its own Sentry project later: make the project, put its DSN in place of upstream's (two upstream
lines) and remove patch #86. What Turtle sends where is in
[Turtle's privacy policy](privacy.md).

### The website

Turtle's pages are at `https://dhawal.org/turtle/` (what Turtle is, screenshots, downloads) and
`https://dhawal.org/turtle/privacy/` (the privacy policy). The app opens the second one from
Settings › Privacy and from first run (`TurtleLinks.PRIVACY_POLICY`, HOOKS.md #80 and #81), so that
address must keep working.

The pages are plain HTML in `turtle/site/`, with no build step and no scripts. To publish them:

```
bash turtle/scripts/build-site.sh <a folder>
```

That gathers the pages, the app's fonts, the screenshots from `turtle/docs/images` and the icon
into one folder. Copy it into the dhawal.org site's repository as `public/turtle/` and deploy that
site as usual. Change the policy in both `turtle/docs/privacy.md` and
`turtle/site/privacy/index.html`: they are the same text, and `TurtleReleaseTest` checks that both
still name the update check's address and the crash-report receiver.

### iOS: sideloaded IPA only

- iOS ships only as an unsigned IPA that the listener installs with SideStore, AltStore, iloader or
  any sideloading tool they like. The App Store is not a goal: a YouTube client with downloads falls
  under App Review guideline 5.2.3.
- With a free Apple ID, the app must be re-signed every 7 days, at most 3 sideloaded apps can be
  active on a device, and iOS 16 or later needs Developer Mode turned on. A paid developer account
  signs for a year.
- No CarPlay: it needs a CarPlay audio entitlement granted by Apple, which re-signed sideloads cannot
  carry.
- No in-app updates, only a notice. `LatestRelease.kt` still points at Metrolist's releases (allowed
  by `check-release-endpoints.sh`), so Turtle's iOS start (`TurtleIos.kt`) keeps upstream's iOS
  update notice switched off. Turtle's own (`TurtleUpdateCheck`, `ShellUpdateNotice`) reads Turtle's
  latest release at start, at most once an hour, and offers it once per version, only when it is
  newer and carries an `.ipa`; "Open releases" opens Turtle's releases page and nothing else. Tested
  on the desktop, not run on a device, and silent until a release carries an IPA.
- The app is upstream's Xcode project with Turtle's framework: `turtle/scripts/build-ios.sh` copies
  `iosApp/` into `build/` and, in the copy, points it at the framework `:turtle-ui` builds and sets
  the name (Turtle), the id (`app.turtleplayer`) and the version from `branding.properties`. No
  hook line is spent on it. Since the 5 Dec 2026 upstream merge the app carries upstream's Now
  Playing widget, a second bundle inside it; the script gives it Turtle's id
  (`app.turtleplayer.widget`), name, version and an app group of Turtle's own
  (`group.app.turtleplayer`), and checks them in the built app. A sideloading tool has to sign
  the widget too and register that group, or the widget stays empty; this is untried. Upstream's
  iOS code also needs the iOS 26 SDK now, and the Intel Mac's default Xcode is older, so the app
  jobs run `turtle/scripts/select-xcode.sh` first, which picks the newest released Xcode on the
  runner and stops if none is new enough. The engines, the bridge and Shell compile for iOS on GitHub's Mac
  (`turtle-ios.yml`), and the engines pass their tests on the simulator. On 5 Dec 2026 the same
  workflow built the unsigned `Turtle.ipa` for the first time (34 MB), on GitHub's 14 GB Intel
  Mac. Upstream's whole-program release link does not fit there, so the job turns on the Kotlin
  plugin's per-library release caches (`kotlin.internal.native.enableReleaseBinaryCache`, set on
  the runner only); see the comments in `turtle-ios.yml`. A build on a Mac with 24 GB or more can
  leave that off. The workflow's third job starts a debug build on an iPhone and an iPad
  simulator on every push: Turtle stays running and shows its first screen there (5 Dec 2026,
  read from the screenshots as text in the job's log). Nothing past that screen has been driven,
  and no real iPhone or iPad has run Turtle yet.
- A tagged release builds the IPA too (`turtle-release.yml`, job `ios`, added 5 Dec 2026 and not
  yet run by a release): `Turtle-ios.ipa`, unsigned, with its line in `SHA256SUMS`. The
  draft does not wait on it: if that job fails, the draft is made from the Android and Windows
  apps with a warning, and the IPA can be attached after re-running the job. Still to do: a
  Turtle-branded AltStore/SideStore source in place of the Metrolist one that
  `scripts/generate_altstore_source.py` writes.

### Test builds for every platform

`.github/workflows/turtle-builds.yml` builds Turtle for trying on a device, without a tag or any
secret: Actions > Turtle builds > Run workflow. Each job attaches its app to the run for 14 days.

| Platform | What the run gives | To install |
| --- | --- | --- |
| Android phones and tablets | `Turtle-android.apk`, the benchmark build, signed with the runner's debug key | Sideload it. It will not install over a copy signed with another key; uninstall that first |
| Android TV | The same APK: it has a TV launcher entry and banner | `adb install`, or a file manager on the TV. The Shell has a lean TV layout of its own (a rail of Playing, Home, Search, Library, Explore and Settings; three actions per page; a Now Playing that rests into a picture). What it leaves out and what was tested are in the 4 Dec 2026 readiness notes. Settings, Recommendations, TV layout forces it on any Android device |
| Windows | `Turtle-windows-x64-setup.exe` and `Turtle-windows-x64.zip` | Install the first, or unzip the second and run it. Both carry a ready-made Java start-up cache (`app/turtle.aot`), made by opening the app once while packaging (`turtle/scripts/name-windows-launcher.ps1`). If that fails the workflow warns and the zip ships without it, which only makes Turtle open about a second slower |
| macOS | `Turtle-macos-arm64.dmg` (Apple Silicon), unsigned | Open the DMG, drag the app out and open it. macOS blocks it the first time; System Settings, Privacy & Security, Open Anyway lets it through (since macOS 15 a right-click and Open no longer does) |
| Linux | `Turtle-linux-x64.AppImage` | `chmod +x`, then run |
| iOS | Nothing yet | The unsigned IPA builds on GitHub's Mac and a debug build starts on iPhone and iPad simulators (5 Dec); no device has run it; see [iOS: sideloaded IPA only](#ios-sideloaded-ipa-only) |

Every app says Turtle, inside and out (the scripts in the table below rename what the build names
after upstream). A signed release still goes through `turtle-release.yml`. Since
5 Dec 2026 it builds the macOS and Linux apps too, so that every platform has a download; neither
has been run on a real machine yet, which the README says. The desktop test builds here use
Turtle's own version, as a release does.

## Deliberately not done (yet)

| Item | Why |
| --- | --- |
| Rename the desktop package itself (`packageName = "Metrolist"`) | About 20 upstream lines across packaging, and the hook budget has no room. The workflows rename what people see instead, after packaging: `turtle/scripts/name-windows-launcher.ps1` gives Windows `Turtle.exe`, and `turtle/scripts/name-mac-app.sh` with `mac-package-version.init.gradle` gives the Mac `Turtle.app`, "Turtle" in the menu bar and Dock, the launcher `Contents/MacOS/Turtle` and the id `app.turtleplayer.desktop` (the script edits the bundle's `Info.plist` and signs the bundle again, ad hoc as the build did). `turtle/scripts/name-linux-app.sh` does the same for the AppImage: launcher, menu entry, icon and window. `turtle/scripts/build-ios.sh` renames a copy of upstream's Xcode project, and stops if a name or a permission question still says Metrolist. Still upstream's name, on purpose: the folders and keys people's data is stored under, because renaming them would lose the data, and code names nobody sees |
| Turtle's own link schemes and Discord app | Needs new upstream lines in the Android manifest, desktop registration and Discord configuration, plus a Discord application |
| Windows ARM64 and the GraalVM native x64 build | Upstream builds these with Blacksmith and extra toolchains; the JVM x64 zip covers the pilot |
| iOS builds and updates | Sideloaded IPA only, not built yet; see [iOS: sideloaded IPA only](#ios-sideloaded-ipa-only) |
