# Privacy, security, licensing and store policy

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

None of the 12 commits between 09ae8be7 and 463a5b79b touched privacy, security, licensing or distribution code. Every blocker and major finding in the prior privacy-legal and release-ops audits is still open. Two of them now matter more, because the new listening page (hook #72) shows turtle.db figures that the listener still cannot delete.

Upstream Metrolist's security work is solid:
- Secrets use Android Keystore AES-GCM, Windows DPAPI, and the macOS and Linux keyrings.
- Cleartext traffic is off on Android and iOS.
- The login WebViews are pinned to their origins.
- The exported artwork provider and the Cast proxy check who is calling.
- Diagnostics redact URLs and cookies.
- The repository holds no private keys or tokens.

The serious problems are Turtle's own:
- Crash consent cannot be withdrawn inside Shell. On desktop, the first-run migration carries Metrolist's consent over and skips onboarding.
- Turtle's history and drive log go into the listener's own Google backup, which contradicts the README's "stays on your device".
- The drive log ignores Pause listening history.
- Turtle has no privacy policy of its own.
- Shell offers no link to Turtle's source, and About has no copyright or no-warranty line. Verifiers found this is a gap in transparency, not a GPL breach.
- Two inherited scrapers conflict with Turtle's no-scrape rule: the Spotify sp_dc login, and a default-on fallback lyrics provider that lifts Apple Music's web token. The prior audit missed the lyrics provider.

Distribution is a planning gap, not a current blocker:
- Turtle has not shipped a release yet (0.1.0, versionCode 1).
- Android developer verification currently applies only to installs from listed stores, not to sideloaded APKs. It reaches Turtle with the global rollout in 2027, unless app.turtleplayer is registered first.
- The App Store is not a goal, because iOS ships as a sideloaded IPA. The real Apple gaps are engineering ones: there is no iOS port of Shell and no macOS release job.
- Neither desktop binary is code-signed.

The hook budget is 86 of under 90, so 3 lines remain. Most fixes below need 0 or 1 hook line.

## Findings

### privacy-security-legal-02 · high · Turtle has no Apple-platform build; the cause is engineering, not App Store law

- **Platforms:** iOS, iPadOS, macOS, CarPlay
- **State:** MISSING
- **Reach:** Only iPhone, iPad, Mac and CarPlay listeners are affected. No Turtle build exists for iOS or iPadOS. A Mac listener who has a DMG can install it by allowing it under Privacy & Security. Android, Windows and Linux listeners are not affected.
- **Verification:** corrected (critical to high).
  - Code verifier: the owner chose sideloaded IPA distribution on 30 Nov 2026, so App Store review is moot. What is left is a known roadmap gap that the prior audit already recorded.
  - Reach verifier: Apple platforms are scoped out of the pilot on purpose (release.md:191), Android and Windows listeners are untouched, and a non-store route is viable.
  - Original claim: App Store guidelines 5.2.3, 5.2.2 and 2.5.1 and the GPL block Turtle on every Apple store, affecting every listener.

**Claim.** Turtle has no deliverable for any Apple platform at HEAD.
- **iOS and iPadOS.** :turtle-ui has no iOS target, so Shell cannot run there. iosApp is still upstream's host (PRODUCT_NAME Metrolist, bundle id com.metrolist.MetrolistApp). The only IPA the repository can build is upstream Metrolist's, and only through a manually dispatched workflow.
- **macOS.** desktopApp already links :turtle-ui, but turtle-release.yml builds only Android and Windows. There is no Developer ID signing or notarization, so a DMG would meet a Gatekeeper block on first launch. The listener can override that block. Windows is in the same unsigned position by owner decision.
- **App Store.** The App Store is ineligible, but that is a known constraint, not a defect.

**Evidence**
- iosApp/Configuration/Config.xcconfig:6-7: PRODUCT_NAME = Metrolist, PRODUCT_BUNDLE_IDENTIFIER = com.metrolist.MetrolistApp. `grep -ril turtle iosApp` finds nothing.
- turtle/ui/build.gradle.kts:19-30: declares only the android and jvm("desktop") targets.
- .github/workflows/reusable-ios-build.yml:159-290 packages dist/Metrolist.ipa. build-ios.yml:3-4 runs only on workflow_dispatch.
- .github/workflows/turtle-release.yml:238 and :322 are the only package builds (Android and Windows).
- desktopApp/build.gradle.kts:812-842: the macOS block sets bundleID com.metrolist.desktop and has no signing or notarization.
- turtle/docs/release.md:59-60 (Windows is unsigned by owner decision); :191 (iOS is outside the pilot's scope).
- .github/workflows/release.yml:203-234 and :307-324: upstream ships its DMG and IPA plus an AltStore source outside Apple's stores.
- shared/src/androidMain/kotlin/com/metrolist/shared/youtube/playback/BotGuardPoTokenMinter.kt:399-407: upstream code. It matters only for App Review.
- https://developer.apple.com/app-store/review/guidelines/

**User impact.** Today, people on iPhone, iPad and Mac cannot get Turtle at all.

**Fix.**
1. Add a macOS DMG job to turtle-release.yml that reuses reusable-desktop-macos.yml.
2. Treat Developer ID signing and notarytool notarization as a separate owner decision.
3. Later, port Shell to iOS: add iOS targets to :turtle-ui and :turtle-bridge, give iosApp a Turtle bundle id, and add an unsigned IPA plus a SideStore or AltStore source to the release.
4. Record in turtle/docs/distribution.md that Turtle never submits to the App Store.

- Effort: S to M for the macOS job and signing; XL for the iOS port.
- Hook lines: 0 for macOS CI. The iOS port touches upstream iosApp and has not been sized.

### privacy-security-legal-03 · high · Crash reports go to Metrolist's Sentry, Shell has no off switch, and the desktop migration carries consent over silently

- **Platforms:** Android, Windows. macOS and Linux run the same code, but Turtle ships no release for them.
- **State:** UPSTREAM-HIDDEN
- **Reach:** Any listener who taps Yes on the first-run crash-report page. The page appears on every Turtle build and defaults to off. The silent path reaches desktop listeners who already had an opted-in upstream Metrolist, or an older Turtle, at ~/.config/metrolist, and who have no Turtle config folder yet. Once a listener has opted in, the only way out is to clear app data or edit settings.properties by hand.
- **Verification:** corrected (severity stays high).
  - Code verifier: the migration path applies on all three desktop OSes, not only Windows. Keeping sentryEnabled is deliberate, because DesktopDataMigrationTest.kt:86 asserts it. Copied onboarding flags give a second way to skip onboarding.
  - Reach verifier: only the Android and Windows builds ship. The carried-over consent was given to the same Metrolist Sentry project. Removing "sentry" from HIDE_PRIVACY fixes this with 0 hook lines.

**Claim.** Turtle's shipped builds send opted-in crash reports to Metrolist's Sentry under a Metrolist release name (com.metrolist.music.kmp@ or com.metrolist.desktop@).
- Android sends crashes, ANRs, tombstones, sessions and playback-stats logs. Desktop sends crashes and a previous-exit report.
- isCrashReportingAvailable() is true for every Turtle build, because neither 0.1.0 nor 14.0.1 contains a '+'.
- Shell filters out the only opt-out switch, and Settings search uses the same filtered registry. The onboarding promise "You can change this anytime in Settings" is therefore false.
- On desktop, DesktopDataMigration copies upstream's settings.properties and drops only updateCacheSource. The listener's sentryEnabled value and onboarding flags come across with it. Onboarding is then skipped, either because of the copied flags or because Main.kt:905 sees the copied metrolist.db, and Sentry starts at Main.kt:1110 without the listener ever seeing Turtle's consent page.

**Evidence**
- androidApp/src/release/kotlin/com/metrolist/android/utils/SentryManager.kt:26 (release name), :56 (Metrolist DSN), :65-74 (what it collects).
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/SentryManager.kt:27 (release name), :129 (the same DSN).
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:216-217 HIDE_PRIVACY, applied at :594-596.
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettings.kt:118-119: pages and search share the reshaped registry.
- shared/src/commonMain/kotlin/com/metrolist/shared/utils/CrashReporting.kt:5
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/PrivacySettingsRegistration.kt:143-152: the only switch.
- shared/src/commonMain/composeResources/values/strings.xml:3321, :3323
- turtle/bridge/src/desktopMain/kotlin/app/turtleplayer/bridge/DesktopDataMigration.kt:92, :130-136, :246-259
- turtle/bridge/src/desktopTest/kotlin/app/turtleplayer/bridge/DesktopDataMigrationTest.kt:86
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:904-906, :1110
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:1351-1355: sentryEnabled is non-portable, so an Android backup restore does not carry it.
- turtle/docs/release.md:176-181; turtle/HOOKS.md:136

**User impact.** A listener who said yes once keeps sending diagnostics and cannot turn them off in Settings. GDPR Article 7(3) requires withdrawing consent to be as easy as giving it.

**Fix.**
- Cheapest (0 hook lines): remove "sentry" from HIDE_PRIVACY. Upstream's switch already calls SentryManager.setEnabled(false).
- To force reports off instead (1 hook line): make isCrashReportingAvailable() at CrashReporting.kt:5 return false. That one function gates both SentryManagers, both onboarding pages, the Settings item and PlaybackErrorReporter.
- Optional (0 hook lines): drop sentryEnabled and desktopPendingOnboardingSentryConsent in the migration fix-up, and update DesktopDataMigrationTest.kt:86 to match.
- Effort: S. Hook lines: 0 or 1.

### privacy-security-legal-10 · high · Desktop releases are unsigned, and macOS and Linux get no release

- **Platforms:** Windows, macOS, Linux
- **State:** MISSING
- **Reach:** Every Windows listener who downloads the zip in a browser and extracts it with Explorer sees a SmartScreen prompt once, on first launch. Listeners on macOS and Linux get no release artifact.
- **Verification:** corrected (severity stays high).
  - Code verifier: Windows has no MSI target, because build.gradle.kts:735 maps "win" to Unit. Sidecar exes must be signed before generateSidecarChecksums runs.
  - Reach verifier: the prompt appears once and can be dismissed. Signing alone does not clear SmartScreen on day one. The Microsoft Store is not a goal.

**Claim.** turtle-release.yml builds only a signed Android APK and an unsigned portable Windows zip. The zip holds Metrolist.exe, metro-wv2-helper.exe and bgutil-ytdlp-pot-provider-rs.exe. No release file is Authenticode-signed, and release.md:59-60 records this as a deferred owner decision. Unsigned exes extracted from a browser download produce a SmartScreen "Windows protected your PC" prompt. macOS and Linux get no release, even though nativeDistributions defines DMG, Deb, Rpm and AppImage formats.

The original fix needs three corrections:
- No MSI exists yet.
- assembleWindowsRelease has to be split into build, sign and zip steps in the workflow.
- The sidecar exes must be signed before their checksums are pinned.

The original point about Microsoft Store 11.2 and takedowns was speculation.

**Evidence**
- .github/workflows/turtle-release.yml:1-3, :238, :276-335 (:322 builds the zip, :328 renames it), :358-359
- .github/README.md:6, :18
- turtle/docs/release.md:59-60, :167-168
- desktopApp/build.gradle.kts:733-737 (no Windows target format), :366-372 (sidecar checksums)
- desktopApp/packaging-launchers.gradle.kts:344-350
- desktopApp/packaging-integrity.gradle.kts:439-445
- A grep for signtool, codesign, notar and authenticode across .github/workflows/*.yml and desktopApp/*.gradle.kts finds only Android signing.
- turtle/docs/specs/2026-11-26-spotify-audit/audit/release-ops.md:37 (prior audit)
- https://learn.microsoft.com/en-us/windows/apps/publish/store-policies

**User impact.** A Windows listener's first sight of Turtle is a warning on an exe named Metrolist.exe. That first minute is worse than Spotify's or Apple Music's.

**Fix.**
1. In the workflow, run createReleaseDistributable, then sign with Azure Trusted Signing or an OV certificate, then zip.
2. Sign the sidecar exes before Gradle hashes them, and keep the integrity verification step.
3. Optionally add an MSI target, which costs about 1 to 6 hook lines in desktopApp/build.gradle.kts, or build the MSI with a separate WiX step.
4. Add macOS and Linux jobs that reuse upstream's reusable workflows.

- Effort: L. Hook lines: 0 for the workflow work.

### privacy-security-legal-01 · medium · Android developer verification is unplanned and will reach Turtle's sideloaded APK in 2027

- **Platforms:** Android, Android tablet, Android Auto
- **State:** MISSING
- **Reach:** No listener today. Turtle has not shipped a release, and the 30 Sep 2026 enforcement in Brazil, Indonesia, Singapore and Thailand does not cover direct sideloads. From the 2027 global rollout, if app.turtleplayer is still unregistered, every new install and every in-app update on certified Android 8+ phones and tablets will need the one-time advanced flow (developer mode, restart, a 24-hour wait, biometric confirmation) or ADB.
- **Verification:** corrected (critical to medium). The two verifiers disagreed: the code verifier rated it high, the reach verifier medium.
  - Code verifier: Google's FAQ says that if users sideload the app directly, "these new verification requirements won't apply to your app yet". The limited distribution account covers 50 devices, not 20.
  - Reach verifier: Android can ship today, and the remedy is administrative and cheap. That makes this a planning gap with near-term cost.
  - Original claim: verification was already blocking sideloads in the four launch countries.

**Claim.** Turtle's only Android channel is a GitHub APK built from the release variant, which includes the self-updater. Nothing in turtle/ plans for Android developer verification:
- There is no Developer Console account and no package registration.
- No signing certificate is pinned. release.md plans to create the key with the first release.
- The izzy variant, which has no updater, is not built by Turtle's workflow.

From 2027, an unregistered app.turtleplayer needs the advanced flow or ADB for every install and every update. Registration costs $25 plus ID verification, and requires an APK signed with the permanent key. If that key is lost, the package can never be registered. Google Play is not a realistic channel, but that is upstream's position too and not a Turtle defect.

**Evidence**
- .github/README.md:15-17
- .github/workflows/turtle-release.yml:237-241, :258-264 (the certificate pin only warns)
- turtle/release/ contains only identity.android.gradle.
- turtle/docs/release.md:14, :36-49, :53-56
- turtle/branding.properties: androidApplicationId=app.turtleplayer, version 0.1.0. There is no v0.x tag.
- androidApp/src/main/AndroidManifest.xml:46-49 (REQUEST_INSTALL_PACKAGES), :457-461 (DownloadService)
- androidApp/build.gradle.kts:312-317 and androidApp/src/izzy/AndroidManifest.xml:5-15 (the izzy variant). Only upstream's release.yml:104-116 builds izzy.
- https://developer.android.com/developer-verification/guides
- https://developer.android.com/developer-verification/guides/faq

**User impact.** From 2027, unless the package is registered, every new Android listener faces a 24-hour developer-mode setup, and silent updates break.

**Fix.**
1. Generate the permanent release key offline and commit its SHA-256 to turtle/release/signing-cert.sha256. Make a missing pin fail the build instead of warning.
2. Create a full-distribution Developer Console account and register app.turtleplayer before 2027.
3. Optionally, publish the izzy APK for repository channels such as IzzyOnDroid.
4. Write turtle/docs/distribution.md.

- Effort: S to M, mostly owner admin work. Hook lines: 0.

### privacy-security-legal-04 · medium · Turtle's listening data and the drive log go into Android backup, contradicting "stays on your device"

- **Platforms:** Android, Android tablet
- **State:** TURTLE
- **Reach:** Android listeners with Google or OEM backup turned on, which is the default on phones signed in to a Google account, and listeners who use device-to-device transfer. Desktop and iOS are not affected.
- **Verification:** corrected (high to medium).
  - Code verifier: the data goes to the listener's own backup, and upstream's song.db already sends play history the same way. Pausing history does stop turtle.db from recording plays.
  - Reach verifier: on Android 9 and later with a screen lock, the backup is end-to-end encrypted. This is a broken privacy promise, not a disclosure to third parties.
  - Original claim: the main promise was false on every phone, and the backup included what the listener had paused history for.

**Claim.** allowBackup is true, and both backup rule files exclude only upstream paths. Auto Backup and device transfer therefore include:
- turtle.db: Not interested and other feedback, taste state, artist links and Turtle's play events.
- files/turtle-drive.log and turtle-drive.1.log: song ids and titles from the heartbeat, and audio-device product names, up to about 6 MB.

This contradicts README.md:34 and DriveLog.kt:17. Plays made while history is paused are dropped from turtle.db. Only the drive-log heartbeat keeps logging titles while paused (see -07). The logs also count against Auto Backup's 25 MB per-app quota.

**Evidence**
- androidApp/src/main/AndroidManifest.xml:71-73
- androidApp/src/main/res/xml/backup_rules.xml:3-15 (the only database exclude is at :13)
- androidApp/src/main/res/xml/data_extraction_rules.xml:4-16, :19-31
- turtle/bridge/src/androidMain/kotlin/app/turtleplayer/bridge/TurtleDatabase.android.kt:8
- turtle/bridge/src/androidMain/kotlin/app/turtleplayer/bridge/DriveLog.android.kt:29-32, :44, :140-144
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:120, :122-125
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:110, :128, :153, :229, :235
- .github/README.md:34; turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/DriveLog.kt:17
- shared/src/androidMain/kotlin/com/metrolist/shared/db/MusicDatabase.android.kt:17 (upstream song.db is backed up too)
- shared/src/androidMain/kotlin/com/metrolist/shared/settings/AndroidFileSettings.kt:22 (upstream already uses noBackupFilesDir)
- turtle/docs/plans/2026-11-29-performance-and-explore.md:230-235 (an open owner decision)
- turtle/HOOKS.md:22

**User impact.** Turtle's public privacy statement is inaccurate, and an extra copy of Turtle-specific taste data sits in the listener's own cloud backup.

**Fix.**
1. Write the drive log to context.noBackupFilesDir in DriveLog.android.kt:29.
2. Either open turtle.db from noBackupFilesDir, with a one-time move of the db, -wal and -shm files, or reword the README and DriveLog.kt:17.

Moving turtle.db out of backup also drops it from device transfer, so pair that move with a turtle.db export. The XML-exclude alternative needs about 10 hook lines, which is over budget.

- Effort: S. Hook lines: 0.

### privacy-security-legal-05 · medium · A default-on fallback lyrics provider lifts Apple Music's private web-player token

- **Platforms:** Android, desktop (every platform that runs Shell)
- **State:** UPSTREAM-OK
- **Reach:** It runs when a listener opens lyrics for a song that has no usable cached result, and the six providers ranked above it (Lyprio, BetterLyrics, lrc.red, Unison, LrcLib, KuGou) all fail to return line-synced lyrics. If the listener has turned on "prefer word-synced lyrics", the bar is word-synced lyrics instead. It is on by default. The listener can turn it off in Shell Settings > Lyrics > Sources.
- **Verification:** corrected (high to medium).
  - Code verifier: Paxsenix is last of the seven providers, results are cached, and the proposed fix fails because parseUserOrderFromStoredCsv re-appends any missing provider.
  - Reach verifier: paxsenix.org receives only the Apple song id. App Store guidelines do not apply to a sideloaded app. Sending track metadata to lyrics hosts is normal for any lyrics feature.
  - Original claim: it ran every time lyrics loaded, sent metadata to seven hosts, and created App Store exposure.

**Claim.** Upstream's PaxsenixLyricsProvider is enabled by default, and Shell reaches it. It:
1. scrapes the developer JWT out of beta.music.apple.com's index JS bundle;
2. calls Apple's private amp-api catalog search with spoofed Origin, Referer and Firefox headers, sending the title, artist and album;
3. sends the matched Apple song id to lyrics.paxsenix.org with User-Agent "Metrolist".

It is opt-out rather than the opt-in that AGENTS.md:53 requires, no privacy notice covers it, and it is the same kind of private-API scraping that AGENTS.md:56 forbids for Spotify. The prior audit did not cover it.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/api/lyrics/PaxsenixLyricsProvider.kt:339-370 (token scrape), :101-124 (amp-api search), :148-153 (paxsenix call), :382 (User-Agent)
- shared/src/commonMain/kotlin/com/metrolist/shared/model/Models.kt:512-513, :556-558, :562-571
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:480-482
- shared/src/commonMain/kotlin/com/metrolist/shared/repository/LyricsRepository.kt:366, :391-403, :448-459
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:892-895; ShellDesktop.kt:570; ShellPlayerSheets.kt:606
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:212, :217, :225
- shared/src/commonMain/composeResources/values/strings.xml:1181
- turtle/AGENTS.md:53, :56

**User impact.** Turtle ships a default-on private-API token scrape that its own project rules forbid in spirit. It does not cause a data breach.

**Fix.**
1. In Turtle startup code, set Settings.shared.lyricsEnabledProviders to an explicit CSV without PAXSENIX whenever it is blank or contains PAXSENIX. Editing lyricsProviderOrder has no effect.
2. Hide PAXSENIX on the LYRICS_SOURCES page that Shell keeps.
3. List the lyrics hosts in the privacy policy, and widen AGENTS.md:56 to cover any streaming service's private API.

- Effort: S. Hook lines: 0.

### privacy-security-legal-06 · medium · Shell still offers two Spotify scrapers and never revokes a stored sp_dc session

- **Platforms:** Android, Windows, macOS, Linux
- **State:** UPSTREAM-OK
- **Reach:** Listeners who deliberately go to Settings > Library > Backup > Import > Spotify, then connect an account or paste a link. On Android only, reopening the Backup page later contacts Spotify again, but only if an account was connected before. Anyone who connected once cannot revoke the session from the app.
- **Verification:** corrected. The code verifier kept high; the reach verifier rated it medium, and medium is the final rating.
  - Code verifier: the cited lines 74-77 and 198 are imports; the real wiring is at :631, :958-985 and :1307-1340. A compliant CSV playlist import is already reachable.
  - Reach verifier: both Spotify paths are opt-in and several taps deep. Status.md:68-71 already records this as an open owner decision. The history importer imports listening history, not playlists, so it cannot replace these flows.

**Claim.** Shell's Backup page renders upstream's screen and offers two Spotify paths, against AGENTS.md:56:
- **Account connect.** It reads the sp_dc cookie from a WebView and gets a token through spotlib's reverse-engineered TOTP.
- **Link importer.** It calls Spotify's embed page and the api-partner Pathfinder endpoint.

On Android only, after an account has been connected once, opening the page restores the session and contacts Spotify. Nothing in production calls SpotifyImportManager.logout(), so the stored sp_dc credential, which grants access to the whole account, cannot be revoked short of clearing app data. Turtle's history-file importer has no UI. It imports listening history, not playlists, so it is not a substitute for these flows.

**Evidence**
- androidApp/src/main/kotlin/com/metrolist/android/ui/screens/settings/BackupRestoreScreen.kt:300-303 (session restore on open), :461-518 (CSV import), :631, :958-985, :1307-1340
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/spotifyimport/SpotifyImportManager.kt:154, :167, :202-212
- shared/src/jvmSharedMain/kotlin/meow/nyx/spotlib/Auth.kt:48-49
- shared/src/commonMain/kotlin/com/metrolist/shared/playlistimport/SpotifyUrlPlaylistImporter.kt:45-46, :191
- androidApp/src/main/kotlin/com/metrolist/android/spotifyimport/SpotifyLoginScreen.kt:86, :260-265
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/settings/BackupRestoreSettings.kt:484-491, :893-899; DesktopSpotifyImportFlow.kt:85-95
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:603, :724
- shared/src/commonMain/kotlin/com/metrolist/shared/auth/AuthManager.kt:123-141
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/SecureSettingsKeys.kt:33
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:688, :700
- turtle/AGENTS.md:56; turtle/docs/plans/2026-11-23-status.md:68-71; turtle/HOOKS.md:22

**User impact.** Turtle's own rule is broken in shipping code, and a listener who connected Spotify once cannot disconnect.

**Fix.**
1. Clear Settings.shared.spotifySession at every start from turtle/bridge. This needs 0 hook lines and is effort S.
2. If the owner decides to hide the Spotify tile, the account entry and the link route, that costs about 3 hook lines, the whole remaining budget.
3. A compliant playlist path needs its own design, such as a reader for Spotify's data export.

- Effort: M. Hook lines: 0 to 3.

### privacy-security-legal-07 · medium · The drive log ignores Pause listening history and has no switch, viewer or clear action

- **Platforms:** Android (on desktop the log's sink is null)
- **State:** TURTLE
- **Reach:** Every Android listener on every build, release included. The file is in app-private storage and leaves the device only through Auto Backup or device transfer. Otherwise only root, or adb run-as on a debuggable build, can read it.
- **Verification:** corrected (high to medium).
  - Code verifier: the log is not readable by other apps, and its only route off the device is backup. FileProvider exposes cache paths only, so sharing the log needs a copy into the cache first.
  - Reach verifier: dropping the title is not enough, because the video id and upstream PlaybackEvents also identify songs. Honouring the pause needs a gate on both, or on the whole log.

**Claim.** DriveLog runs unconditionally from TurtleRuntime.start and writes files/turtle-drive.log, rotated at 3 MB. It records:
- `<videoId> <title>` every 30 s while music plays, plus one line on each pause;
- the productName of each audio output added or removed, which for Bluetooth is usually a personal device name;
- every upstream PlaybackEvent, each carrying a video id.

None of this checks listenHistoryPaused(), although Turtle's other recorders do. Shell offers no switch, viewer, share or clear action for the log.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:85, :110, :128, :153, :224-237, :713
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:120, :124
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/DriveLog.kt:17, :30-57
- turtle/bridge/src/androidMain/kotlin/app/turtleplayer/bridge/DriveLog.android.kt:29-32, :44, :140-144
- turtle/bridge/src/desktopMain/kotlin/app/turtleplayer/bridge/DriveLog.desktop.kt:6
- androidApp/src/main/res/xml/file_provider_paths.xml (cache paths only)
- androidApp/build.gradle.kts:308
- turtle/ui/src/commonMain/composeResources/values/strings_listening.xml:71
- turtle/docs/specs/2026-11-26-spotify-audit/audit/privacy-legal.md:72-76 (prior audit)

**User impact.** A listener who pauses history to keep a session private still leaves a hidden record of the songs they played and the headphones or car they used.

**Fix.**
1. Gate both the heartbeat and the PlaybackEventLog collector on listenHistoryPaused(), or pause the whole log while history is paused.
2. Move the file to noBackupFilesDir.
3. Add a "Playback diagnostics" row under Shell's Privacy group with an on/off switch, view, share and delete. Share through a copy into cache/playback_logs/.

- Effort: S to M. Hook lines: 0.

### privacy-security-legal-09 · medium · Turtle has no privacy policy, and both first-run links open Metrolist's

- **Platforms:** all
- **State:** MISSING
- **Reach:** Every new install sees the policy link once, on the welcome and crash-report onboarding pages. Only listeners who tap it reach Metrolist's policy. Shell's Settings have no privacy-policy row.
- **Verification:** corrected (high to medium).
  - Code verifier: desktop has its own hardcoded link at DesktopOnboarding.kt:373, so the fix needs 2 hook lines. Apple notarization has no privacy-policy requirement.
  - Reach verifier: no store submission is planned, so this is a gap in accuracy and credibility, not a store blocker.

**Claim.** Turtle has no privacy policy of its own. The shared onboarding (OnboardingContent.kt:331, used on Android and iOS) and desktop onboarding (DesktopOnboarding.kt:373) both open https://metrolist.cc/privacy. That policy cannot describe turtle.db, the co-listening graph, the drive log or Turtle's update check against api.github.com. This contradicts AGENTS.md:52-53 ("Anything sent off-device is opt-in and documented"); the update check is also on by default. It would become a store blocker only if Turtle ever went to the Play Store, Microsoft Store or App Store.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/onboarding/OnboardingContent.kt:198, :298-300, :331
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/DesktopOnboarding.kt:370-376
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:30-100 (no onboarding slot)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:586-601
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRelease.kt:14
- turtle/AGENTS.md:52-53
- turtle/docs/ contains only changelog.md, plans, release.md and specs.
- turtle/docs/release.md:3-12
- https://learn.microsoft.com/en-us/windows/apps/publish/store-policies (10.5.1)

**User impact.** Listeners cannot find out what Turtle keeps or sends, and Metrolist gets questions about an app it does not make.

**Fix.**
1. Write turtle/docs/privacy.md. Cover turtle.db, the drive log, Pause and Reset, every off-device host, credential storage, and deletion.
2. Repoint both onboarding links (2 hook lines, or 1 through a shared constant).
3. Add a "Privacy policy" row to Shell's Privacy & connections group (0 hook lines).

- Effort: S. Hook lines: 2.

### privacy-security-legal-13 · medium · The dependency supply chain has unfiltered mirrors, no verification metadata or lockfile, pre-release libraries in release builds, and no vulnerability scanning

- **Platforms:** all
- **State:** UPSTREAM-OK
- **Reach:** Every release build and every install that updates. It becomes exploitable only if a mirror serves a bad artifact or a shipped library gets an unpatched CVE.
- **Verification:** confirmed (medium).
  - Code verifier: every cited fact holds. Koin and slf4j-simple ship in the release apps, and .github has no dependabot, osv, codeql or trivy configuration.

**Claim.**
- Plugin and dependency resolution falls through to maven.aliyun.com, jogamp and maven.firstdark.dev with no content filters.
- InnerTubeX v0.12.0 comes from a JitPack git tag.
- There is no gradle/verification-metadata.xml and no lockfile.
- Release builds ship dev, beta, RC and alpha libraries.
- No workflow scans for vulnerabilities.

**Evidence**
- settings.gradle.kts:14, :37-50
- gradle.properties:42; shared/build.gradle.kts:319
- gradle/libs.versions.toml:9, :16, :17, :35, :44
- androidApp/build.gradle.kts:447-448; desktopApp/build.gradle.kts:311, :324-325
- git ls-files finds no verification-metadata.xml or lockfile. .github has no dependabot.yml, and its workflows have no osv, codeql or trivy step.

**User impact.** The risk is indirect but reaches every listener. A compromised artifact or an unpatched CVE would ship to every install through the updater.

**Fix.**
1. Generate gradle/verification-metadata.xml (SHA-256) in one controlled run and commit it.
2. Add .github/workflows/turtle-osv.yml to run weekly and on each tag, plus a dependabot.yml for GitHub Actions.
3. Document the pre-release libraries in release.md.
4. Defer content filters on the mirrors. They cost about 4 hook lines.

- Effort: M. Hook lines: 0.

### privacy-security-legal-14 · medium · Turtle's listening history cannot be deleted, and plays deleted in upstream History stay on the listening page

- **Platforms:** Android, Windows, macOS, Linux
- **State:** MISSING
- **Reach:** Any Android or desktop listener who wants one play, or all of their history, removed from the listening page and from recommendations.
- **Verification:** corrected (severity stays medium).
  - Code verifier: the gap is real and visible on a page Turtle owns. GDPR Article 17 does not govern data that stays on the listener's device, so the original legal framing is dropped.

**Claim.** Hook #72 made Shell's listening page, which reads turtle.db, replace upstream's stats screen on every platform. Deleting a play in upstream History (HistoryDao.delete) never reaches turtle.db: MetrolistHistoryImport is a one-time copy, and Turtle records its own plays separately.
- Reset taste is a reversible lens with Undo, not a deletion.
- removeImportedHistory has no UI caller, and it cannot remove Turtle's own plays anyway.
- The only full erase is clearing app storage or deleting the data folder.

**Evidence**
- turtle/HOOKS.md:95 (#72)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:169-172, :356-359
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:670-679, :699-708
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:462-468
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/MetrolistHistoryImport.kt:27-43
- shared/src/commonMain/kotlin/com/metrolist/shared/db/daos/HistoryDao.kt:270
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/PlayEventStore.kt:42

**User impact.** A play the listener deleted in History still appears in Top songs and still shapes Home and radio.

**Fix.**
1. Add "Delete listening history" (all, or the last hour, day or 4 weeks) next to Reset taste and on the listening page. Show a confirmation that says the deletion cannot be undone.
2. Back it with a delete-by-time-range transaction over play_event and its derived tables, plus deleteSource for each import source, then rebuild taste.
3. Later, propagate upstream single-play deletes to turtle.db.

- Effort: M. Hook lines: 0.

### privacy-security-legal-08 · low · About has no link to Turtle's source and no copyright or no-warranty line

- **Platforms:** Android, Windows, macOS, Linux
- **State:** TURTLE
- **Reach:** Any listener who opens Settings > About Turtle. Nothing breaks, and no licence obligation goes unmet.
- **Verification:** corrected (high to low).
  - Code verifier: the GPL §5(d) exception applies, because upstream's interface shows no Appropriate Legal Notices. The TTFs carry their OFL notices in name-table metadata, which OFL condition 2 allows.
  - Reach verifier: the GPL source obligation is met where the binaries are distributed, and the "Metrolist source code" label is accurate.
  - Original claim: About broke GPL §5(d), and the font licences were not packaged.

**Claim.** Shell's About has no link to Turtle's own repository. Its only source row, labelled "Metrolist source code", opens upstream's GitHub, so a listener cannot reach Turtle's source from inside the app. About also shows no copyright line and no no-warranty line. Neither gap is a GPL or OFL compliance failure; this is a transparency and polish gap.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:194, :648, :659-663, :700
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/AboutContent.kt:91-92, :244-252
- turtle/ui/src/commonMain/composeResources/values/strings_settings.xml:70-71, :84-85
- shared/src/commonMain/composeResources/values/strings.xml:763
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRelease.kt:11 (REPOSITORY), :17 (RELEASES_PAGE)
- turtle/ui/build.gradle.kts:46
- turtle/ui/src/commonMain/composeResources/font/{inter,jetbrains_mono,space_grotesk}.ttf: their name tables carry the copyright and OFL notices.
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/update/DesktopUpdateManager.kt:316

**User impact.** Listeners cannot find Turtle's source from the app.

**Fix.**
1. Add a "Turtle source code" action that opens `https://github.com/` + TurtleRelease.REPOSITORY.
2. Optionally add a copyright line and a no-warranty line, and an open-source licences row.

- Effort: S. Hook lines: 0.

### privacy-security-legal-11 · low · Releases have no fallback if the GitHub repository is taken down

- **Platforms:** all
- **State:** MISSING
- **Reach:** Every install, but only if a third party files a takedown that GitHub acts on. No runtime path triggers it.
- **Verification:** corrected (medium to low).
  - Code verifier: the circumvention code is inherited from upstream, which carries the same exposure on GitHub. The youtube-dl case ended in reinstatement, and GitHub now reviews 1201 claims before disabling a repository. A takedown would stop updates and downloads but would break no listener's playback or data.

**Claim.** TurtleRelease.kt hard-codes one GitHub repository, releases API and releases page, and both updaters read them. There is no mirror and no fallback endpoint. Nothing in turtle/docs covers a takedown or YouTube's terms. The anti-circumvention-exposed code (the BotGuard and PoToken minters, with a web API key and a spoofed Chrome UA) is upstream's.

**Evidence**
- shared/src/androidMain/kotlin/com/metrolist/shared/youtube/playback/BotGuardPoTokenMinter.kt:401-407
- shared/src/commonMain/kotlin/com/metrolist/shared/youtube/playback/PageBoundPoTokenMinter.kt:62-63
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRelease.kt:11, :14, :17
- turtle/HOOKS.md #64, #65
- https://www.youtube.com/static?template=terms
- https://github.blog/2020-11-16-standing-up-for-developers-youtube-dl-is-back/

**User impact.** If the repository were disabled, existing installs would stop getting updates and new listeners would have nowhere to download.

**Fix.**
1. Mirror the source and releases on a second forge.
2. Add a fallback RELEASES_API candidate in the bridge for 404 and 451 responses. Check the second forge's JSON shape, because the updaters parse GitHub's format.
3. Keep circumvention code upstream, and avoid YouTube marks in Turtle's name and icon.
4. Write up the stance and a counter-notice plan in distribution.md.

- Effort: M. Hook lines: 0.

### privacy-security-legal-12 · low · On Linux, Turtle and Metrolist share one keyring item

- **Platforms:** Linux
- **State:** UPSTREAM-OK
- **Reach:** Linux listeners who build Turtle from source, also have upstream Metrolist installed under the same user, and have a working Secret Service.
- **Verification:** corrected (medium to low).
  - Code verifier: the mechanism holds, but Turtle ships no Linux build. The macOS keychain key is shared too, but it is only created when missing and is never overwritten.

**Claim.** LinuxSecretServiceStore keeps every desktop secret in one Secret Service item with fixed attributes: service=com.metrolist.desktop, schema=metrolist-settings, account=desktop-secrets. Hook #67 moved folders only. Turtle and Metrolist under the same user therefore overwrite each other's item: a sign-out in either app signs both out, and the last app to sign in decides the account for both. HOOKS.md #67's claim that secrets "no longer collide" is wrong for Linux.

**Evidence**
- shared/src/desktopMain/kotlin/com/metrolist/shared/settings/PlatformSettings.desktop.kt:123-125, :801-809, :872, :949
- shared/src/desktopMain/kotlin/com/metrolist/shared/utils/XdgUtils.kt:16, :25, :34, :43
- turtle/HOOKS.md:90 (#67)
- .github/workflows/turtle-release.yml:1, :183, :277

**User impact.** A Linux listener who keeps Metrolist installed gets signed out of YouTube, or signed in with the wrong account, after using the other app.

**Fix.**
1. Derive the service attribute at PlatformSettings.desktop.kt:949 from TurtleDesktopPaths (1 hook line).
2. Copy the old keyring item into the new one once in DesktopDataMigration (0 hook lines).
3. Correct HOOKS.md #67.

- Effort: S. Hook lines: 1.

### privacy-security-legal-15 · low · The Google Cast control socket accepts any TLS certificate

- **Platforms:** Android, Windows, macOS, Linux
- **State:** UPSTREAM-OK
- **Reach:** A listener who casts on a network where an attacker can spoof discovery or ARP.
- **Verification:** confirmed (low).
  - Code verifier: the trust manager is empty and Shell reaches Cast. The media URL is already served over plain HTTP with its token, which limits the extra exposure.

**Claim.** GoogleCastSession's X509TrustManager has an empty checkServerTrusted, and there is no Cast device authentication. A fake receiver could read the LOAD messages and playback commands.

**Evidence**
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/cast/GoogleCastSession.kt:174, :326-342
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/cast/JvmCastManager.kt:199
- androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt:427; desktopApp/.../PlayerState.kt:437
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:479-501
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/cast/CastProxyServer.kt:204

**User impact.** On a hostile shared network, a fake receiver can see what is being cast. The impact is limited to the current stream.

**Fix.**
1. Pin each receiver's certificate on first connect, per device id (trust on first use), or implement Cast device authentication.
2. Until hook budget frees up, record the risk in the privacy policy.

- Effort: M. Hook lines: about 15.

### privacy-security-legal-16 · low · Any process of the same user can read the macOS secrets key, which is also passed on a command line

- **Platforms:** macOS
- **State:** UPSTREAM-OK
- **Reach:** macOS users of a self-built Turtle, against malware already running as that user. No macOS release ships.
- **Verification:** confirmed (low).
  - Code verifier: the item is created through the security CLI with the key in argv and no -T or ACL options. runSecurity resolves `security` through PATH.

**Claim.** The AES key that protects desktop secrets is created with `security add-generic-password -U ... -w <base64 key>`, so it briefly appears in the process list. It is read with `find-generic-password -w`. The item's access list trusts the security tool, so any same-user process can read the key without a prompt. The service name is Metrolist's, so the key is shared with Metrolist, though nothing overwrites it.

**Evidence**
- shared/src/desktopMain/kotlin/com/metrolist/shared/settings/PlatformSettings.desktop.kt:46-47, :127-129, :1041-1069, :1110-1118
- .github/workflows/turtle-release.yml:183, :277

**User impact.** Malware running as the user can decrypt the stored YouTube cookie without a Keychain prompt.

**Fix.**
1. When a macOS build ships, create the item through the Security framework via JNA, with an access list that names only the signed Turtle binary.
2. Use a Turtle service name, with a one-time copy in DesktopDataMigration.

- Effort: M. Hook lines: about 3. Defer until a macOS target ships.

## Strengths

- Credentials are encrypted at rest on every platform.
  - Android: AES-GCM keyed by the Android Keystore, with plaintext secrets migrated and secure_settings.xml kept out of backup (shared/src/androidMain/kotlin/com/metrolist/shared/settings/AndroidSecureSettings.kt:24-140; androidApp/src/main/res/xml/backup_rules.xml:4).
  - Desktop: Windows uses DPAPI, Linux the Secret Service through secret-tool on stdin, and macOS a Keychain-held AES key. An unknown OS fails closed (shared/src/desktopMain/kotlin/com/metrolist/shared/settings/PlatformSettings.desktop.kt:119-134, :1180-1185).
- Transport security is locked down. Android sets cleartextTrafficPermitted=false and trusts only system anchors (androidApp/src/main/res/xml/network_security_config.xml:3-5). iOS sets NSAllowsArbitraryLoads=false (iosApp/Configuration/Info.plist:61-64).
- The YouTube login WebView is hardened.
  - File and content access are off, and mixed content is never allowed.
  - Navigation is limited to https on port 443, on youtube.com or google.com hosts, with no userinfo.
  - The JS bridge exposes only three setters and is removed on dispose (androidApp/src/main/kotlin/com/metrolist/android/ui/screens/LoginScreen.kt:179-198, :758-776; androidApp/src/main/kotlin/com/metrolist/android/ui/LoginWebViewNavigation.kt:10-28).
- The exported MediaArtworkProvider serves only mode r on /artwork. Callers must be the app, an allow-listed media controller or the system media UI, and the key must name currently approved artwork (androidApp/src/main/kotlin/com/metrolist/android/playback/MediaArtworkProvider.kt:89-102).
- Playback diagnostics never record raw stream URLs or cookies. URLs go through PlaybackUrlRedaction, and the cookie is logged only as present or absent (shared/src/commonMain/kotlin/com/metrolist/shared/youtube/playback/PlaybackDiagnosticDetails.kt:88, :193, :294). Sentry events are scrubbed before sending (androidApp/src/release/kotlin/com/metrolist/android/utils/SentryManager.kt:102-135).
- The LAN Cast proxy:
  - issues a 24-byte random token per stream;
  - checks every client address;
  - accepts only validated googlevideo upstreams;
  - follows redirects only to trusted media hosts (shared/src/jvmSharedMain/kotlin/com/metrolist/shared/cast/CastProxyServer.kt:97-170).
- The repository tracks no private keys, keystores, google-services.json or live tokens. Build secrets reach Gradle only through CI secrets (.github/workflows/turtle-release.yml:213-235).
- A store-clean Android variant already exists. The izzy build type drops REQUEST_INSTALL_PACKAGES, both update receivers, the updater and Sentry (androidApp/src/izzy/AndroidManifest.xml:5-15; androidApp/build.gradle.kts:234, :313-315).
- TurtleDefaults lets turtle/bridge change upstream settings without spending any hook lines (turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleDefaults.kt:10-46).

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| privacy-legal BLOCKER: history and taste profile lost on device move, and sitting in Google's backup | still-open | turtle.db is still at getDatabasePath("turtle.db") (TurtleDatabase.android.kt:8). backup_rules.xml:13 and data_extraction_rules.xml:14,29 exclude only exoplayer_internal.db. There is no export. |
| privacy-legal MAJOR: sp_dc Spotify scraper three taps from Settings | still-open | BackupRestoreScreen.kt:74-77,198 still wires the Spotify flow, and :300-302 still restores the session on open. These files are untouched in 09ae8be75..463a5b79b. |
| privacy-legal MAJOR: compliant file importers have no UI | still-open | commitHistoryImport (TurtleRuntime.kt:688) and removeImportedHistory (:700) still have no UI caller. Hook #72 now counts imported history that no listener can import. |
| privacy-legal MAJOR: crash reporting can be switched on but never off | still-open | HIDE_PRIVACY at ShellSettingsTurtle.kt:216-217, applied at :596. CrashReporting.kt:5 is unchanged. New: the desktop migration carries consent over silently. |
| privacy-legal / release-ops MAJOR: crash reports go to Metrolist's Sentry as a Metrolist release | still-open | Same DSN and release prefix. Correction: sentryEnabled is non-portable (Settings.kt:1355), so an Android restore does not carry it. The desktop migration does. |
| privacy-legal MAJOR: Pause listening history does not stop the drive log | partly-fixed | 394869c10 made the heartbeat beat only while playing. It still writes id and title every 30 s, checks no pause setting, and still logs device names. |
| privacy-legal MAJOR: drive log "nothing leaves the device" is false on Android | still-open | DriveLog.kt:17 is unchanged, the file is still in filesDir, and no backup exclude exists. |
| privacy-legal MAJOR: Spotify Canvas can be enabled by a restored preference | still-open | The fetch path in PlayerViewModel.kt:334-341, :934-945 is unchanged, and TurtleDefaults does not force it off. Whether the Canvas keys are portable was not re-checked. |
| privacy-legal MAJOR: no way to permanently delete listening history | still-open | It is now more visible, because hook #72's listening page has no delete action. |
| privacy-legal MAJOR: no privacy policy; first run links Metrolist's | still-open | OnboardingContent.kt:331 is unchanged, and turtle/docs/ has no privacy document. |
| privacy-legal MAJOR: About omits GPL notices and offers Metrolist's source | still-open | Unchanged (ShellSettingsTurtle.kt:194, :658-664, :697-703). This audit's verifiers found it is not a GPL breach (see -08). |
| privacy-legal MAJOR: first run is unbranded Metrolist | still-open | TurtleUiSlots has no onboarding slot. strings.xml:3321 and :3323 are unchanged. |
| privacy-legal MAJOR: Spotify session persists with no revocation | still-open | It is still restored on open, and spotifySession is never cleared (SecureSettingsKeys.kt:33). |
| release-ops BLOCKER: no export or import of Turtle's database | still-open | There is no export code, and no backup entry for turtle.db. |
| release-ops MAJOR: drive log always on, titles every 30 s, in cloud backup | partly-fixed | It now beats only while playing. It is still always on, still records titles, and is still in backup. |
| release-ops MAJOR: signing certificate not pinned | still-open | turtle/release/ holds only identity.android.gradle, and turtle-release.yml:258-264 only warns. This also blocks Android developer verification. |

## Refuted

None. No finding in this area was refuted outright, though verifiers corrected eleven of the sixteen.
