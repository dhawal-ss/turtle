# Release engineering and distribution on every platform

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

At HEAD 463a5b79b, Turtle can be released on two of its six target platforms, Android and Windows. It has never actually been released: no Turtle tag exists. Android listeners get a signed APK from GitHub with a well-verified in-app updater. Windows listeners get an unsigned portable zip and must download and unzip every update by hand.

iOS and iPadOS cannot ship at all. No Turtle module has an iOS target, and the iOS host is upstream Metrolist pointed at Metrolist's releases. No Turtle IPA exists, so the mislabelling is a risk for later, not something a listener meets today.

macOS has no Turtle release job. Upstream's macOS job needs Blacksmith runners. jpackage (not Compose) would refuse the 0.x DMG version, and the DMG is neither signed nor notarized, as upstream's own DMGs are not. The bundle identity (Metrolist.app, com.metrolist.desktop, metrolist:// schemes) would replace an installed Metrolist.app. Library and settings stay separate under ~/.turtleplayer.

Linux has no release job either, but this is a deliberate pilot deferral rather than a technical barrier: upstream's AppImage task runs on a standard Ubuntu runner. A Linux build would still carry Metrolist's package name and MPRIS name, and with XDG variables set it would share Metrolist's folders. Every distribution recipe in the tree (Flatpak, AUR, Homebrew, Nix, winget) still packages Metrolist.

The most serious new listener-facing problem is consent. First-run onboarding, rebranded "Help improve Turtle", still offers crash reports to Metrolist's Sentry and promises a Settings switch that Shell hides. The page is opt-in and off by default, and payloads are scrubbed, so this is a misleading consent that cannot be withdrawn, not data sent without consent. It is rated high, not critical. A 0-hook stopgap exists.

The other new problem is speed. Hook #67 moved the desktop state folder but not the launcher's -XX:ErrorFile, so every packaged desktop launch starts the JVM twice. A 3-line fix restores a single start.

Every blocker and major from the 26 Nov audit is still open. Most fixes here cost few or no upstream lines; the hook budget has 86 of 90 used. Mac, Linux and Windows identity work should go through a Turtle-owned gradle overlay applied by one hook line, like identity.android.gradle, rather than inline edits. Renaming the macOS .app costs more than one line, because DMG layout and verify scripts hardcode Metrolist.app.

Realistic channels for a YouTube client: GitHub, Obtainium and IzzyOnDroid on Android; AltStore/SideStore on iOS; winget and a signed installer on Windows; a Homebrew tap with a notarized DMG on macOS; AppImage, AUR and Flathub (offline sources, verifiable app id) on Linux. Play, the App Store, the Mac App Store and the Microsoft Store are not realistic.

## Findings

### release-distribution-02 · critical · iOS and iPadOS cannot ship Turtle: no Turtle code compiles for iOS, and the iOS host is upstream Metrolist pointed at Metrolist's releases

- **Platforms:** ios, ipados
- **State:** MISSING
- **Reach:** Anyone who wants Turtle on an iPhone or iPad (originally "every-listener"). No Turtle IPA is published, so the Metrolist update prompt and wrong bundle id reach nobody yet.
- **Verification:** corrected (severity kept).
  - Code verifier (confirmed): every cited line holds; the iOS framework is built from `:shared` alone, so every TurtleUiSlots slot stays null and iOS gets upstream UI.
  - Reach verifier (corrected): the harm of pointing at Metrolist's releases is latent, and the porting work is smaller than proposed because the engines and SqlitePlayEventStore are already commonMain.

**Claim (corrected).** No Turtle module declares an iOS target. The engines are JVM only, and `:turtle-bridge` and `:turtle-ui` are android plus jvm("desktop") only. Only androidApp and desktopApp depend on `:turtle-ui`. So Shell, Home, Search, radio and Infinity ranking, and the play-event store never reach iOS. turtle-release.yml has no iOS job, and build-ios.yml runs only by hand. If someone built an IPA from this tree, hook #44 would rebrand upstream's UI as "Turtle", while the bundle id stays com.metrolist.MetrolistApp, PRODUCT_NAME stays Metrolist, and the update notice polls MetrolistGroup's releases. The endpoint guard allow-lists that URL and does not scan iosApp/ or *.swift. Original claim said "none of Turtle's code" links into iOS; the slot hooks inside shared do, but they are empty.

**Evidence**
- turtle/engines/build.gradle.kts:16-20
- turtle/ui/build.gradle.kts:17,27
- turtle/bridge/build.gradle.kts:17,27
- androidApp/build.gradle.kts:439; desktopApp/build.gradle.kts:290
- shared/build.gradle.kts:292-298, 490-496
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:28-36
- iosApp/Configuration/Config.xcconfig:6-7
- shared/src/commonMain/kotlin/com/metrolist/shared/update/LatestRelease.kt:8
- shared/src/iosMain/kotlin/com/metrolist/shared/update/IosUpdateNotice.kt:50-51
- turtle/scripts/check-release-endpoints.sh:10-11
- .github/workflows/build-ios.yml:3-4
- turtle/docs/release.md:191
- .github/README.md:6
- turtle/engines/core/src/commonMain/kotlin/app/turtleplayer/core/TextNormalizer.kt:7
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:3-6,33-37

**User impact.** iPhone and iPad listeners cannot get Turtle in any form. A build from this tree would be mislabelled and send them to Metrolist's releases.

**Fix.** Add iosArm64 and iosSimulatorArm64 to the engines, bridge and ui modules. Write iosMain actuals for the bridge's androidMain/desktopMain pieces (CrashResume, DriveLog, TurtleDatabase) and supply a native SQLiteDriver such as BundledSQLiteDriver; no SQLDelight or cinterop rewrite is needed. Export `:turtle-ui` and `:turtle-bridge` from the shared iOS framework and install Shell from the iOS entry point. Rebrand the host (app.turtleplayer.ios). Point LATEST_RELEASE_URL at TurtleRelease and add iosApp/ and *.swift to the guard. Add an unsigned-IPA job and an AltStore/SideStore source JSON, likely on a GitHub macOS runner rather than Blacksmith. App Store review will not accept a YouTube Music client.
- **Effort:** XL
- **Hook lines:** about 5

### release-distribution-03 · critical · macOS cannot ship: no release job, a 0.x version DMG packaging refuses, no signing or notarization, and an identity that overwrites Metrolist.app

- **Platforms:** macos
- **State:** MISSING
- **Reach:** Every macOS listener who wants Turtle (originally "every-listener").
- **Verification:** corrected (severity kept).
  - Code verifier: Compose's MacVersionChecker accepts a MAJOR of 0; jpackage's CFBundleVersion.of is what rejects 0.1.0.
  - Reach verifier: library and settings are not shared (they live under ~/.turtleplayer), and renaming the .app costs more than 2 hook lines.

**Claim (corrected).** turtle-release.yml builds only the APK and the Windows x64 zip, and publish needs only prepare, android and windows. Upstream's macOS job pins arm64 to a Blacksmith runner, and release.md tells the maintainer to disable the upstream workflows. release.md's "Deliberately not done" table does not list macOS. Four further problems:
- (a) The release passes -PappVersion=0.1.0 straight through as packageVersion and dmgPackageVersion. jpackage rejects a zero first component, so the DMG task fails. Without -PappVersion a Mac build packages as Metrolist 14.0.1.
- (b) No Developer ID signing, hardened-runtime entitlements or notarization exist. Upstream ships unsigned too (docs/install/macos.md:15). Every listener must use Privacy & Security > Open Anyway.
- (c) packageName "Metrolist", bundleID com.metrolist.desktop and dockName "Metrolist" produce a Metrolist.app that replaces an installed Metrolist and takes its metrolist:// and metrolist-auth:// handlers and its CDS cache folder. Library, settings and history stay separate under ~/.turtleplayer. Shared TCC grants are uncertain for ad-hoc-signed builds.
- (d) minimumSystemVersion 15.0 is an upstream constraint (Bytedeco FFmpeg dylibs built for macOS 15), not a Turtle defect.

**Evidence**
- .github/workflows/turtle-release.yml:1-3,182,276,337
- .github/workflows/reusable-desktop-macos.yml:63-68, 111-190
- desktopApp/build.gradle.kts:739, 754-763, 813-815, 820, 830-834, 841, 842, 851
- turtle/branding.properties:13; gradle.properties:41
- openjdk jdk25u CFBundleVersion.java (message.version-string-first-number-not-zero)
- docs/install/macos.md:15
- shared/src/desktopMain/kotlin/com/metrolist/shared/turtle/TurtleDesktopPaths.kt:15,24,42
- desktopApp/packaging-integrity.gradle.kts:136; .github/scripts/verify_macos_arch.py:33
- packaging/homebrew/metrolist.rb.in:8-9,18
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/DesktopMenuBar.kt:729; Main.kt:1379-1380
- turtle/docs/release.md:183-192

**User impact.** Mac listeners cannot install Turtle. Fixing only the version would still give an app Gatekeeper blocks on first launch, that replaces Metrolist.app, and that has no Homebrew or other trusted channel.

**Fix.** Add a macos job on GitHub's macos-15 and macos-15-intel runners: packageReleaseDmg, codesign with a Developer ID certificate in an environment-protected secret, hardened runtime with JVM entitlements (allow-jit, allow-unsigned-executable-memory, disable-library-validation), notarytool and staple. Map 0.x to a DMG version with MAJOR of at least 1, or start at 1.0.0. Override bundleID (app.turtleplayer.desktop), dockName and plist strings from a Turtle overlay applied by one line. The CDS path at build.gradle.kts:851 needs its own hook line. Renaming the .app needs more hooks or a workflow post-processing step. Then publish a Turtle Homebrew tap cask. Apple Developer ID enrolment is an owner prerequisite.
- **Effort:** L
- **Hook lines:** 3 or more (originally 2)

### release-distribution-01 · high · Crash-report consent goes to Metrolist's Sentry, the consent screen says 'Help improve Turtle', and Shell hides the only switch that withdraws it

- **Platforms:** android, windows, desktop
- **State:** UPSTREAM-HIDDEN
- **Reach:** Any listener on the Android release APK or desktop build who taps Yes on first run (off by default), plus desktop listeners migrated from Metrolist who had opted in there. iOS is unaffected.
- **Verification:** corrected (critical to high).
  - Code verifier: every fact holds, but it is opt-in, default off, scrubbed, and the receiver is the upstream whose code this is, so it is a consent defect, not data sent without consent.
  - Reach verifier: the withdrawal path is truly unreachable (Privacy page and search both use the reshaped registry); the migration runs on every desktop OS, though only Windows ships.

**Claim (corrected).** On Android release and desktop, first run shows upstream's opt-in crash-report page, off by default and rebranded by hook #44 as "Help improve Turtle". It never names the receiver and promises "You can change this anytime in Settings". A Yes sends sanitized crash, ANR and playback-error events (including YouTube video ids) and playback-stats counters to Metrolist's Sentry project through upstream's hard-coded DSN. Shell's HIDE_PRIVACY removes the only off switch, so in-app withdrawal is impossible. Desktop migrators keep an earlier Metrolist opt-in without being asked again. Already documented as an open owner decision. Originally rated critical.

**Evidence**
- shared/src/commonMain/composeResources/values/strings.xml:3321, 3323, 1244
- turtle/HOOKS.md:68, 136
- shared/src/commonMain/kotlin/com/metrolist/shared/utils/CrashReporting.kt:5
- androidApp/src/main/kotlin/com/metrolist/android/onboarding/OnboardingScreen.kt:91
- androidApp/src/main/kotlin/com/metrolist/android/MainActivity.kt:329-333
- androidApp/src/main/kotlin/com/metrolist/android/App.kt:240, 336-341
- androidApp/src/release/kotlin/com/metrolist/android/utils/SentryManager.kt:49-56, 102-127
- androidApp/src/release/kotlin/com/metrolist/android/playback/PlaybackErrorReporter.kt:49
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/SentryManager.kt:129
- androidApp/build.gradle.kts:235-236
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/DesktopOnboarding.kt:114,179,192
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/PrivacySettingsRegistration.kt:143-152
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:216-217, 587-599
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettings.kt:117-119
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:903-912
- turtle/bridge/src/desktopTest/kotlin/app/turtleplayer/bridge/DesktopDataMigrationTest.kt:86
- turtle/docs/plans/2026-11-29-performance-and-explore.md:235-237

**User impact.** A listener who taps yes on "Help improve Turtle" sends crash data and track ids to a different project, and Settings has no switch to stop it, although the screen said there would be one. This contradicts the README's "Everything Turtle learns stays on your device" (.github/README.md:34).

**Fix.** Stopgap, 0 hook lines: drop "sentry" from HIDE_PRIVACY (ShellSettingsTurtle.kt:217) and give the switch a Turtle description naming Metrolist's Sentry project. Proper fix, 1 hook line: make isCrashReportingAvailable() in CrashReporting.kt:5 also return false when a TurtleUiSlots flag is set; this removes the onboarding page on both platforms and SentryManager.applyEnabled then closes Sentry. The flag must be set before App.kt:240 and desktop Main.kt:908 run. Have DesktopDataMigration.fixUp drop sentryEnabled. A forced sentryEnabled=false reset is redundant with the gate. Later, add a Turtle-owned DSN and show the switch with wording that names the receiver.
- **Effort:** S
- **Hook lines:** 0 (stopgap) or 1

### release-distribution-04 · high · Linux cannot ship: no release job, every recipe packages Metrolist, and a Turtle build would share Metrolist's package name, MPRIS bus and, with XDG set, its data

- **Platforms:** linux
- **State:** MISSING
- **Reach:** Linux listeners, who today only meet the absence of a build. The collisions would hit only someone building Turtle from source. XDG sharing also applies on macOS when XDG variables are set. (Originally "every-listener".)
- **Verification:** corrected (critical to high).
  - Code verifier: a deliberate pilot deferral with the packaging machinery already present; the Blacksmith runner detail is irrelevant because turtle-release.yml never calls the Linux workflow.
  - Reach verifier: "cannot ship" overstates it; the missing pieces are a CI job and identity work, and the XDG fix belongs in XdgUtils, not in "four callers" (there are about 20-30).

**Claim (corrected).** Turtle publishes no Linux build, and release.md:173 says Linux is "not part of the pilot". The tree can already build AppImage, deb and rpm, but any Linux build carries Metrolist's identity: packageName "Metrolist", AppDir launcher Name/Icon/StartupWMClass=Metrolist, and MPRIS bus org.mpris.MediaPlayer2.metrolist. Whether the second app to start loses media keys is not verifiable from this repo. Every Linux recipe (Flatpak com.metrolist.desktop with build-time --share=network, which Flathub refuses; AUR metrolist-git, which builds the local tree when run in a checkout but still packages it as metrolist-git; packaging/release.json) is Metrolist's. When XDG_DATA_HOME, XDG_CONFIG_HOME or XDG_STATE_HOME is set, XdgUtils returns it unchanged and callers append "metrolist/...", so Turtle shares Metrolist's database, settings and single-instance lock. With XDG_DATA_HOME unset, the Discord sign-in .desktop file lands under ~/.turtleplayer/data/applications. Both are documented known issues.

**Evidence**
- .github/workflows/turtle-release.yml:20,147,164,182,276,337
- .github/workflows/reusable-desktop-linux.yml:58
- desktopApp/build.gradle.kts:737-739, 879-880
- desktopApp/packaging-launchers.gradle.kts:16-17, 47-52
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/SystemMediaManager.kt:50; Main.kt:1539
- shared/src/desktopMain/kotlin/com/metrolist/shared/utils/XdgUtils.kt:11-45
- shared/src/desktopMain/kotlin/com/metrolist/shared/turtle/TurtleDesktopPaths.kt:15,38-43
- shared/src/desktopMain/kotlin/com/metrolist/shared/db/MusicDatabase.desktop.kt:12
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/DesktopSingleInstance.kt:137
- flatpak/com.metrolist.desktop.yaml:1,10-11,20-21
- flatpak/com.metrolist.desktop.metainfo.xml:3,6,25
- aur/PKGBUILD:2,11-21
- packaging/release.json:2-3,7-8
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/auth/DesktopDiscordRegistration.kt:42
- turtle/docs/release.md:32-34, 144-145, 173-174
- turtle/HOOKS.md:90, 134

**User impact.** Linux listeners have no Turtle to install, and the obvious channels deliver Metrolist. A home-made build would collide with Metrolist's package and media-player name, and on XDG-configured systems would open Metrolist's library.

**Fix.** Add a linux job on ubuntu-24.04 and ubuntu-24.04-arm that builds the AppImage with zsync update information. Override packageName and launcher Name/StartupWMClass/Icon from the Turtle overlay. Set the MPRIS name to org.mpris.MediaPlayer2.turtleplayer. Change the `File(env)` branch in each of XdgUtils' four functions to add a turtleplayer subfolder. Fix DesktopDiscordRegistration to use the real $XDG_DATA_HOME or ~/.local/share. Then a Flathub manifest with offline Gradle sources and a verifiable app id (io.github.dhawal_ss.TurtlePlayer unless the domain is owned), and an AUR turtle-player-bin.
- **Effort:** L
- **Hook lines:** about 4 for XdgUtils plus 1 for MPRIS, more for names unless the overlay covers them (originally 4)

### release-distribution-05 · high · Every packaged desktop launch starts the JVM twice, because Turtle's state folder no longer matches the launcher's -XX:ErrorFile

- **Platforms:** windows, macos, linux
- **State:** TURTLE
- **Reach:** Every cold launch of the packaged desktop app with XDG_STATE_HOME unset; today every listener on the Windows zip. Dev runs and the CI smoke test are not affected.
- **Verification:** confirmed.
  - Code verifier: every link holds, and scripts/desktop_smoke.py sets XDG and ErrorFile on purpose, so CI never sees the relaunch.
  - Reach verifier: the shipped zip is a jpackage app image, Windows never sets XDG_STATE_HOME, and the child's _JAVA_OPTIONS wins so there is no loop; the regression came in Turtle's 09ae8be75.

**Claim.** Before any window, configureDesktopJvmErrorFile compares the JVM's -XX:ErrorFile with XdgUtils.getXdgStateHome()/metrolist/logs. On a mismatch it spawns a second copy with _JAVA_OPTIONS fixing the flag, then exits. Upstream's launcher bakes in %USERPROFILE%/.local/state (Windows), $HOME/.local/state (macOS) and the launcher script's ~/.local/state (Linux). Hook #67 moved the fallback to %LOCALAPPDATA%\TurtlePlayer\state or ~/.turtleplayer/state. So every packaged launch without XDG_STATE_HOME pays a full second JVM start, including migration and crash-recovery setup twice. hs_err logs land in Metrolist's folder during the parent's brief life. The child also prints "Picked up _JAVA_OPTIONS" to stderr.

**Evidence**
- desktopApp/build.gradle.kts:724-729, 850
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/DesktopJvmErrorFile.kt:9, 11-22, 28-33
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/DesktopRelaunch.kt:35-36,51
- shared/src/desktopMain/kotlin/com/metrolist/shared/utils/XdgUtils.kt:28-35
- shared/src/desktopMain/kotlin/com/metrolist/shared/turtle/TurtleDesktopPaths.kt:38-43,52
- desktopApp/packaging-launchers.gradle.kts:241-247, 344-350
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:806-827
- .github/workflows/turtle-release.yml:322-328
- scripts/desktop_smoke.py:40-57

**User impact.** Each cold start on Windows (and macOS and Linux once shipped) waits for two JVM boots before the window appears, against the stated snappy-startup goal.

**Fix.** Point the baked-in ErrorFile at Turtle's state home: build.gradle.kts:727 `$LOCALAPPDATA/TurtlePlayer/state/metrolist/logs/hs_err_pid%p.log` (same form as hook #69), :728 `$HOME/.turtleplayer/state/metrolist/logs/hs_err_pid%p.log`, and packaging-launchers.gradle.kts:244 `$HOME/.turtleplayer/state/metrolist/logs`. Log it as a new HOOKS.md entry or widen #69. Add a desktop test that the launcher value matches jvmErrorFilePattern per OS, and a smoke run with XDG_STATE_HOME and _JAVA_OPTIONS unset that asserts a single process.
- **Effort:** S
- **Hook lines:** 3

### release-distribution-06 · high · Windows ships an unsigned portable zip with a fully manual update: SmartScreen warns, Smart App Control can block it, and no package manager carries it

- **Platforms:** windows
- **State:** MISSING
- **Reach:** Every Windows 10/11 listener: SmartScreen on each new version downloaded through a browser; a Smart App Control block only where SAC is on; manual updates for everyone.
- **Verification:** confirmed.
  - Code verifier: every cited line holds; canInstall is always false for the portable zip, as HOOKS.md #65 says.
  - Reach verifier: the update row in the account menu and Updates settings is reachable but only opens the release page; "most installs will stay on old versions" is a prediction.

**Claim.** The Windows release is a zip with unsigned Metrolist.exe, metro-wv2-helper.exe and bgutil-ytdlp-pot-provider-rs.exe. There is no Authenticode step. Mark-of-the-Web makes SmartScreen warn on every new version, and Smart App Control can block it. Updating means noticing the prompt, opening the release page, downloading, quitting and unzipping over the old folder. In-app install is impossible because DesktopUpdateManager needs Metrolist's registry key, appId com.metrolist.desktop and a metrolist-installer asset. The winget templates describe MetrolistGroup.Metrolist. Signing is a documented, deferred owner decision, and upstream ships unsigned too.

**Evidence**
- .github/workflows/turtle-release.yml:276-335, 327-328
- desktopApp/packaging-launchers.gradle.kts:282-287, 291-310
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/update/DesktopUpdateManager.kt:44, 239-275, 312-319
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/app/AppState.kt:54-79
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/layouts/AccountMenu.kt:156-163
- turtle/HOOKS.md:88
- .github/README.md:18
- turtle/docs/release.md:59-60
- packaging/winget/MetrolistGroup.Metrolist.installer.yaml.in:2-4; .github/workflows/release.yml:477-491

**User impact.** Spotify and Apple Music install from a store or signed installer and update silently. A Turtle listener gets a malware-style warning, may be blocked outright, has no Start-menu entry, and repeats a manual unzip for every release.

**Fix.** Sign every .exe and .dll in the windows job with Azure Trusted Signing or an OV/EV certificate in an environment-protected secret, and verify with `signtool verify /pa`. Reputation builds over time; no certificate type now promises immediate SmartScreen trust. Ship a Turtle-owned per-user installer (Inno Setup or WiX, own upgrade code, HKCU\Software\TurtlePlayer, Start-menu shortcuts) and point the updater's installer contract at it through hook #65's object. Publish a winget manifest (app.turtleplayer.Turtle) from the publish job; a zip with a portable nested installer works as an interim step.
- **Effort:** L
- **Hook lines:** 3 to 4 (code verifier estimates 6-8 inline, or one indirection hook through #65)

### release-distribution-07 · medium · The first public release will be the first time the signed, minified builds ever run, and the signing-key pin only warns

- **Platforms:** android, windows
- **State:** TURTLE
- **Reach:** No listener today; the maintainer at first tag. Listeners only if the manual draft check misses a keep-rule crash, or the keystore secret is wrong (which fixes the app id to that key for good). (Originally "common".)
- **Verification:** corrected (high to medium).
  - Code verifier: pinning after the first build is the documented design, releases are drafts checked on device before publishing, and the macOS smoke citation is wrong.
  - Reach verifier: "first found by listeners" is wrong for launch failures and main-path crashes; it holds only for keep-rule gaps on paths the manual check misses.

**Claim (corrected).** No v0.* tag exists, so the minified Android release, the ProGuard desktop distributable, the signed APK, the certificate check and the rollback drill have never run in CI. turtle/release/signing-cert.sha256 does not exist and turtle-release.yml:258-264 only warns. That is by design (release.md:46-49), but the key is generated offline beforehand, so its fingerprint could be committed before the first tag, and if it never is, every later release also only warns. Turtle's push CI runs only the engines check, hook ledger and endpoint script. Upstream's ci.yml would compile on push but needs Blacksmith runners and release.md says to disable it. turtle-release.yml has no launch step, although upstream's desktop_smoke.py handles a Windows zip (reusable-desktop-windows.yml:242-245). Original claim cited reusable-desktop-macos.yml:181-187, which is the DMG collection step.

**Evidence**
- `git tag -l 'v0.*'` empty at 463a5b79b; turtle/branding.properties version=0.1.0, androidVersionCode=1
- `git ls-files turtle/release`: only identity.android.gradle
- .github/workflows/turtle-release.yml:8-10, 180, 238, 258-264, 322, 369-374
- .github/workflows/turtle-engines.yml:3-6, 12-39
- .github/workflows/ci.yml:3-8; turtle/docs/release.md:29-35
- androidApp/build.gradle.kts:293-294; desktopApp/build.gradle.kts:655-660
- .github/workflows/reusable-desktop-windows.yml:242-245; scripts/desktop_smoke.py:65-69
- turtle/docs/release.md:36-39, 46-49, 82-87, 102-104
- turtle/docs/specs/2026-11-26-spotify-audit/audit/release-ops.md:84-88

**User impact.** A keep-rule gap on a less-visited screen could ship past the manual check. A wrong keystore secret would bind every later Android update to the wrong key.

**Fix.** Before tagging, commit the offline key's SHA-256 to turtle/release/signing-cert.sha256 and make turtle-release.yml:262-264 exit 1. Add a workflow_dispatch dry run that builds the APK and zip at 0.0.1-rc with a throwaway key and uploads them; walk them on a phone and a Windows PC. Add `python3 scripts/desktop_smoke.py <zip>` to the windows job. Add push jobs for `:turtle-bridge:desktopTest`, `:turtle-ui:desktopTest`, `:androidApp:compileReleaseKotlin` and `:desktopApp:compileKotlinJvm`. Drill the `gh api` draft=true rollback once.
- **Effort:** M
- **Hook lines:** 0

### release-distribution-08 · medium · No staged rollout, beta channel or kill switch, and desktop and both crash paths offer pre-releases to everyone

- **Platforms:** android, windows, desktop
- **State:** UPSTREAM-OK
- **Reach:** Every install with update checks on, when the maintainer publishes a defective release: all are offered it within about an hour. Installing still needs a listener tap. (Originally "common".)
- **Verification:** corrected (high to medium).
  - Code verifier: the portable Windows zip can never install in-app, Android's crash path needs a tap, and Turtle's workflow only makes drafts, so the pre-release scenario needs a manual flag flip.
  - Reach verifier: "reaches every listener" means "is offered to"; the real gap is all-or-nothing release with only an unrehearsed manual revert.

**Claim (corrected).** Turtle has no beta channel, no staged rollout and no remote kill switch or minimum version. A published release is offered to every install with update checks on within an hour. The only withdrawal is an unrehearsed `gh api` PATCH back to draft, and installs that already updated can only be fixed by a newer release. Pre-release flags are not a usable beta: the desktop availableUpdate and findUpdate (includePrereleases = true) and Android's crash dialog ignore them, while Android's normal check respects isPublishedStable. Desktop shows only a link, because canInstall needs upstream's registered installer and rejects pre-releases. Upstream's nightly channel would be an opt-in beta, but release.md says to disable nightly.yml.

**Evidence**
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/update/DesktopUpdateManager.kt:60-66, 113-131, 239-261, 318-319
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/crash/DesktopCrashRecovery.kt:153-175
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/app/AppState.kt:64-82
- androidApp/src/main/kotlin/com/metrolist/android/update/AppUpdateManager.kt:60-61, 226-234, 596
- androidApp/src/main/kotlin/com/metrolist/android/ui/screens/CrashActivity.kt:199-211
- androidApp/src/main/kotlin/com/metrolist/android/ui/MetrolistApp.kt:632-638
- .github/workflows/turtle-release.yml:364-372
- turtle/docs/release.md:30-38, 89-104
- Repo-wide search for rollout, killSwitch, minVersion, minimumVersion: no matches

**User impact.** A bad stable build is offered to everyone at once, with no volunteer cohort and no remote halt. Spotify and Apple ship to small cohorts and halt within minutes.

**Fix.** Gate includePrereleases on an opt-in channel setting in DesktopUpdateManager (under #65) and in AppUpdateManager's crash path (under #64), and add a "Beta" choice to Shell's Updates page. Add a Turtle-owned bridge helper that reads `rollout: NN` and `blocked: true` from the release body against a stable per-install bucket from 0 to 99, with one call per updater. Script the draft revert in turtle/scripts/ and rehearse it.
- **Effort:** M
- **Hook lines:** about 4

### release-distribution-11 · medium · Android has only one channel: no IzzyOnDroid build, no F-Droid path, and the only APK carries Metrolist's Sentry SDK

- **Platforms:** android
- **State:** UPSTREAM-HIDDEN
- **Reach:** Android listeners who discover apps through IzzyOnDroid, F-Droid clients or Obtainium, once the first release is tagged (originally "common").
- **Verification:** corrected (severity kept). Code verifier: the substance holds with line numbers off by two, and the proposed fix would leak the Lyprio secrets into the izzy build if added to the same Gradle step.

**Claim (corrected).** Turtle publishes one Android APK, with the opt-in Sentry SDK and a self-updater, and offers no IzzyOnDroid or Obtainium path. Upstream's izzy build type still exists (updater off, no-op Sentry reporters) and upstream lists it on IzzyOnDroid. It must be built in a separate step without the LYPRIO_BASE_URL and LYPRIO_HMAC_KEY secrets that the android job's build step currently passes. IzzyOnDroid's and F-Droid's scanners flag Sentry as a tracker.

**Evidence**
- androidApp/build.gradle.kts:234, 312-317, 349, 480
- .github/workflows/release.yml:104-125
- .github/workflows/turtle-release.yml:232-241
- .github/README.md:15-18
- README.md:89-90

**User impact.** Listeners on F-Droid-style clients cannot find Turtle, and those who do get an APK a scanner reports as containing tracking code.

**Fix.** Add a separate assembleIzzy step without the Lyprio env, name it turtle-izzy.apk, and check its identity and pin like the release APK; then request IzzyOnDroid inclusion for app.turtleplayer. Add an Obtainium deep link and an IzzyOnDroid badge to .github/README.md. Once the consent finding is fixed, drop Sentry from Turtle's release variant so the main APK scans clean too.
- **Effort:** S
- **Hook lines:** 0

### release-distribution-09 · low · The Android signing key is exposed to the whole Gradle build and to any workflow on the repository, with no environment protection

- **Platforms:** android
- **State:** TURTLE
- **Reach:** Developer and CI only: needs a compromised Gradle plugin or dependency, or a repository writer.
- **Verification:** corrected (medium to low). Code verifier: the mechanics are accurate, but signing inside Gradle is standard practice (upstream does the same), the repo looks single-owner, and v3 key rotation is documented, so "never revocable" is overstated.

**Claim (corrected).** The signing key and passwords are repository-level secrets, available while the full Gradle release build runs (third-party plugins and dependencies included). No job uses an Actions environment, and there is no build provenance attestation. This is hardening against a malicious dependency or a future collaborator, not a current exposure. The build also restores a writable Gradle cache and has no gradle/verification-metadata.xml.

**Evidence**
- .github/workflows/turtle-release.yml:8-10, 182-186, 210-242, 353-374
- androidApp/build.gradle.kts:269-272
- .github/actions/prepare-ci-gradle/action.yml:55-60
- .github/workflows/release.yml:92-97
- turtle/docs/release.md (Signing custody)

**User impact.** A leaked key would let someone push an update every install accepts until rotation.

**Fix.** Build the APK unsigned, then sign it in a separate job that only downloads the artifact and runs apksigner, bound to an environment with a required reviewer and a v* tag rule; move the four secrets there. Move the "Check application id" step after signing. Add actions/attest-build-provenance for the APK and zip and document `gh attestation verify` in .github/README.md.
- **Effort:** S
- **Hook lines:** 0

### release-distribution-10 · low · Updates depend on one unauthenticated GitHub API endpoint: rate-limited per IP and a single point of failure for a YouTube client

- **Platforms:** android, windows, desktop
- **State:** UPSTREAM-OK
- **Reach:** Only when the per-IP GitHub quota is exhausted or the repository is disabled. Ordinary failures recover on the next hourly check.
- **Verification:** corrected (medium to low). Code verifier: desktop does have a cache fallback, a 403 is transient, and the takedown scenario is a structural risk upstream shares.

**Claim (corrected).** Both updaters rely on one compiled-in, unauthenticated GitHub releases endpoint. Behind a heavily shared IP a check can fail with 403 until a later hourly retry; Android and desktop both keep showing their cached result. There is no second endpoint if the repository becomes unavailable. Original claim said desktop had no fallback; AppState applies cachedReleases() at startup.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRelease.kt:11-17
- androidApp/src/main/kotlin/com/metrolist/android/update/AppUpdateManager.kt:122, 205-216, 241-245
- androidApp/src/main/kotlin/com/metrolist/android/ui/MetrolistApp.kt:632-637
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/app/AppState.kt:54-56
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/update/DesktopUpdateManager.kt:42-43, 195-205

**User impact.** Listeners on shared networks may hear about updates late. A repository takedown would strand installs on their current version.

**Fix.** Optional, M-sized: publish a small signed update manifest from the publish job to a static host plus a mirror, with the public key compiled into TurtleRelease, and try it before the API. It would also hold the rollout and kill-switch fields. The verifier judges this more than the risk warrants before 1.0.
- **Effort:** M
- **Hook lines:** 2

### release-distribution-12 · low · Problem and vulnerability reports still route to Metrolist: SECURITY.md, issue templates, the macOS Report issue menu and Discord presence

- **Platforms:** all
- **State:** UPSTREAM-OK
- **Reach:** Security researchers looking for a contact, and listeners who turn on Discord presence. Bug reporters already reach Turtle's tracker. (Originally "common".)
- **Verification:** corrected (medium to low). Code verifier: the missing security contact is real, but issue forms already file into Turtle's tracker, the Report issue menu is macOS-only and Turtle ships no macOS build, and the Discord id is a recorded deferral.

**Claim (corrected).** Turtle has no security contact: the root SECURITY.md sends reports to security@metrolist.cc and .github/SECURITY.md does not exist. The issue forms file into Turtle's tracker but are worded for Metrolist. The macOS Report issue item links Metrolist's issues. Discord presence uses Metrolist's application id, reachable through Shell's Integrations page, and its button links Metrolist. Both updaters' User-Agents say Metrolist. Changing the Discord id needs at least 3 hook lines and a new Discord application, which does not fit the 4 lines left. Not a legal issue.

**Evidence**
- SECURITY.md:11
- .github/ISSUE_TEMPLATE/issue.yml:2,15; .github/ISSUE_TEMPLATE/config.yml:1
- .github/README.md:41
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/DesktopMenuBar.kt:726-730; Main.kt:1379-1380
- androidApp/build.gradle.kts:264
- shared/src/commonMain/kotlin/com/metrolist/shared/discord/DiscordAuth.kt:166; DiscordRpcManager.kt:46; DiscordDefaults.kt:15-16
- turtle/HOOKS.md:128-130, 135
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:609,729
- androidApp/src/main/kotlin/com/metrolist/android/update/AppUpdateManager.kt:211
- androidApp/src/main/kotlin/com/metrolist/android/utils/CrashLogUploader.kt:78

**User impact.** Turtle vulnerabilities would be disclosed to a different project. Friends see "Metrolist" in a listener's Discord status.

**Fix.** Add .github/SECURITY.md with a Turtle contact and turn on GitHub private vulnerability reporting (0 hook lines). Reword the issue forms as new Turtle files. Point the Report issue item at TurtleRelease's issues when macOS ships. Defer Discord and User-Agent changes until the hook budget allows.
- **Effort:** S
- **Hook lines:** 0 now; 4 or more for the rest

### release-distribution-13 · low · The 0.1.0 release notes predate the last twelve commits

- **Platforms:** all
- **State:** TURTLE
- **Reach:** Only if v0.1.0 is tagged without updating the changelog (originally "common").
- **Verification:** corrected (severity kept). Code verifier: the facts hold, but nothing has been released, so no listener has seen these notes; the proposed age check would be brittle.

**Claim (corrected).** The draft 0.1.0 changelog section, which turtle-release.yml will publish as the release notes and the Android updater shows, predates the twelve commits that would ship with 0.1.0. It omits Explore's moods and genres, the listening page, Play next and Add to queue, the lyrics offset, content blocks in search, and the car-stall and prefetch fixes. It needs updating before the first tag.

**Evidence**
- turtle/docs/changelog.md:10-28
- `git log -- turtle/docs/changelog.md`: 09ae8be75, 2026-11-24
- .github/workflows/turtle-release.yml:96-107, 369-374
- turtle/branding.properties: version=0.1.0, androidVersionCode=1

**User impact.** The first thing a new listener reads would undersell the release.

**Fix.** Update the 0.1.0 section before tagging. An automated freshness check is optional; one keyed to feat/fix commits would fire often.
- **Effort:** S
- **Hook lines:** 0

### release-distribution-14 · low · The release gate checks that versionCode grows but not that the version name grows, and the updaters compare only the name

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** Maintainer error only: a release re-tagged with the same version after deleting the earlier tag, or a lower one.
- **Verification:** confirmed. Code verifier: git refuses a duplicate tag, but delete-and-retag with a higher versionCode passes every check, and release.md's roll-forward procedure avoids it only if followed.

**Claim.** The prepare job requires androidVersionCode to exceed every earlier Turtle tag's but accepts any MAJOR.MINOR.PATCH. Both updaters decide "newer" by version name only. A release whose version is not above the last one passes every gate and installs nowhere through the updaters.

**Evidence**
- .github/workflows/turtle-release.yml:43, 61, 72-94
- androidApp/src/main/kotlin/com/metrolist/android/update/AppUpdateManager.kt:228-229
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/update/DesktopUpdateManager.kt:121
- turtle/docs/release.md (Rolling back means rolling forward)

**User impact.** A hotfix meant to replace a bad release could silently reach nobody.

**Fix.** In the "androidVersionCode must grow" step, also read version from each earlier tag's branding.properties and fail unless the new version is greater (`sort -V`).
- **Effort:** S
- **Hook lines:** 0

### release-distribution-15 · low · The release-endpoint guard skips turtle/, iosApp/ and Swift, and its allow-list matches the assignment text anywhere

- **Platforms:** ios, all
- **State:** TURTLE
- **Reach:** Developer and CI only. Listeners are affected only if Turtle publishes a "nightly" tag or ships iOS.
- **Verification:** confirmed. Code verifier: accurate, but the scope gap catches nothing today, and the iOS mis-pointing is missed because of the allow-list, not the scan scope, since LatestRelease.kt is in scanned shared/src.

**Claim.** check-release-endpoints.sh scans only androidApp/src, desktopApp/src and shared/src, and only *.kt. It exempts any line containing "LATEST_RELEASE_URL = " or "NIGHTLY_RELEASE_URL = ", in any file. The Android nightly re-fetch still points at MetrolistGroup, reached only after downloading a release tagged "nightly". Each exemption is safe only while Turtle never publishes a nightly or builds iOS.

**Evidence**
- turtle/scripts/check-release-endpoints.sh:8-12
- androidApp/src/main/kotlin/com/metrolist/android/update/AppUpdateManager.kt:122-123, 247-266
- shared/src/commonMain/kotlin/com/metrolist/shared/update/LatestRelease.kt:8
- shared/src/iosMain/kotlin/com/metrolist/shared/update/IosUpdateNotice.kt:50
- turtle/docs/specs/2026-11-26-spotify-audit/audit/code-health.md:98-100

**User impact.** None today. The guard would stay silent about the iOS mis-pointing once iOS is built.

**Fix.** Remove the LATEST_RELEASE_URL exemption or anchor exemptions to file:constant pairs; that is what would catch the iOS case. Also add turtle/ and iosApp/ with `--include='*.kt' --include='*.swift'`. Point NIGHTLY_RELEASE_URL at TurtleRelease (one line under #64) so its exemption can go. Re-pointing LATEST_RELEASE_URL costs its own hook line.
- **Effort:** S
- **Hook lines:** 1 to 2

## Strengths

- Release identity has one source and every gate fails closed: tag equals v<version>, versionCode grows across every earlier Turtle tag, the changelog section exists, the repository matches, and the upstream merge is fresh (turtle/branding.properties:9-14; turtle-release.yml:34-138; turtle/release/identity.android.gradle:11-29).
- Draft-only publication with a human gate. Drafts are invisible to both updaters (turtle-release.yml:369-374; AppUpdateManager.kt:219-221; DesktopUpdateManager.kt:104).
- Android updates are verified twice before install: GitHub asset sha256 digest, then same-signer or v3-rotation lineage and package name (AppUpdateManager.kt:338-351, 514-582). Debug, test and benchmark APKs are never offered (:605).
- The APK's identity is checked in CI with aapt2 badging (app id, versionCode, versionName) before it can become a release asset (turtle-release.yml:244-256).
- Signing secrets never enter the repository or the configuration cache: umask 077 into RUNNER_TEMP, key deleted after the build, persist-configuration-cache false (turtle-release.yml:198-242).
- Every third-party action in Turtle's release workflow is pinned to a commit SHA (turtle-release.yml:29,141,206,270,300,349).
- Turtle installs beside Metrolist on Android (app.turtleplayer) and Windows (%LOCALAPPDATA%\TurtlePlayer, taskbar id Turtle.Desktop), so trying it never costs a listener their existing app (branding.properties:9; TurtleDesktopPaths.kt:19-43).
- Readable crash traces without a private mapping file: -dontobfuscate keeps class and method names while R8 still shrinks (androidApp/proguard-rules.pro:3-7).
- The update cache is keyed by source, and the Windows migration drops it, so Metrolist's releases are never offered as a Turtle update (DesktopUpdateManager.kt:93-98; DesktopDataMigration.kt:48,92). Android excludes the update caches from backups (Settings.kt:1365-1369).

## Prior audit re-check

| Ref | Status | Note |
| --- | --- | --- |
| release-ops [BLOCKER] No export or import of Turtle's own database | still-open | Upstream's Android backup still writes only manifest, settings and database entries (BackupRestoreManager.kt:156,169,176). No turtle.db export in turtle/bridge or turtle/ui. release.md:116-134 still documents adb only, which does not work on the non-debuggable release build. |
| release-ops [MAJOR] Desktop migration is all-or-nothing per tree, never retries, no free-space check | still-open | turtle/bridge/src/desktopMain unchanged since 09ae8be7. DesktopDataMigration.kt:147 still returns ALREADY_MIGRATED on any existing target; :175 reports FAILED with no space check. |
| release-ops [MAJOR] The migration blocks startup before any window | still-open | Main.kt:806 still calls migrateDesktopDataAtStartup() first. Adds to the double-JVM-start finding, since the relaunched child runs the check again. |
| release-ops [MAJOR] Orphaned migration staging trees are swept only while the destination is absent | still-open | DesktopDataMigration.kt:147 still returns before removeStaleStaging at :153. |
| release-ops [MAJOR] The desktop cache tree is abandoned by the folder move | still-open | DesktopDataMigration.kt unchanged; XdgUtils.kt:20-27 still moves the cache home. |
| release-ops [MAJOR] Offline downloads are duplicated rather than moved | still-open | DesktopDataMigration.kt unchanged (copy-only by design). |
| release-ops [MAJOR] No CI job compiles Turtle's Android or desktop app, and the Shell UI tests never run in CI | still-open | turtle-engines.yml:29-39 still runs only the engines check. Folded into release-distribution-07. |
| release-ops [MAJOR] The release build path has never been executed | still-open | `git tag -l 'v0.*'` is empty. -dontobfuscate keeps traces readable, but R8 on Shell has never run. |
| release-ops [MAJOR] Every desktop install is offered pre-releases | still-open | DesktopUpdateManager.kt:120-131 unchanged: no prerelease filter, includePrereleases = true. |
| release-ops [MAJOR] The signing certificate is not pinned | still-open | turtle/release/ tracks only identity.android.gradle; turtle-release.yml:262-264 still warns and continues. |
| release-ops [MAJOR] The drive log is always on, records track titles, and is included in Android cloud backup | still-open | TurtleRuntime.kt:120 still calls DriveLog.start(scope) unconditionally; backup_rules.xml:3-15 and data_extraction_rules.xml:4-31 exclude no turtle-drive.log path. |
| release-ops [MAJOR] Crash reports go to upstream Metrolist's Sentry project and the setting never says so | changed | The prior audit said the switch was reachable from Shell. ShellSettingsTurtle.kt:216-217 has hidden it since 7c01004b6 (21 Nov). Onboarding, rebranded "Help improve Turtle", still enables it, so opting in cannot be undone in the app. Re-raised as release-distribution-01. |
| release-ops [MAJOR] The Android baseline profile covers the screens Shell replaced, not Shell | still-open | `grep -c turtleplayer androidApp/src/main/baseline-prof.txt` returns 0. |
| release-ops [MINOR] Upstream's release workflow fires on the same tag pattern as Turtle's | still-open | release.yml:3-6 still triggers on v*.*.*. Whether it is disabled on GitHub cannot be checked from the tree. |
| release-ops [MINOR] Turtle's own CI workflow pins no action versions | still-open | turtle-engines.yml:16,25,32-33,37,42 use @v4 tags. turtle-upstream-sync.yml:18 uses actions/checkout@v4 in a contents: write job (:11) that force-pushes (:26,:44). |

## Refuted

None. Every finding in this area survived verification.
