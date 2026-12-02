# Turtle Player audit: 30 November 2026

Audited at `463a5b79b`.

Sixteen area reports sit in [areas/](areas/). Every claim below cites the finding that backs it. Effort sizes: S is under a day, M is a few days, L is one to two weeks, XL is longer. "Hook lines" are upstream lines that count against the HOOKS.md budget. The ledger stands at 86 lines, and the budget is under 90, so 3 lines remain [architecture-health-05](areas/architecture-health.md). HOOKS.md:129 and some area files still say 4 lines remain; that figure went stale with hook #72.

## The verdict

On Android and Windows, Turtle already does things neither Spotify nor Apple Music offers for free. The Infinity Mix has a 5-stop Steer dial that re-mixes Up Next within a song, shows its blend as a percentage and labels each pick with a reason. Taste runs on the device with no paid tier, and mix pages and the new listening page report honest figures ([differentiation](areas/differentiation.md), [research-apple-music](areas/research-apple-music.md)). The engineering underneath is careful: ranking fails open within a budget, queue edits have a real Undo, and the engines are pure Kotlin with no JVM-only imports, so an iOS port is plumbing, not a rewrite ([platform-mobile-01](areas/platform-mobile.md), [performance](areas/performance.md), [ux-shell](areas/ux-shell.md)).

But Turtle reaches two of its six platforms, and it has never shipped: no Turtle tag exists, so the signed, minified builds have never run [release-distribution-07](areas/release-distribution.md). iPhone and iPad get plain Metrolist [platform-mobile-01](areas/platform-mobile.md), and macOS and Linux have no release job [release-distribution-03](areas/release-distribution.md) [release-distribution-04](areas/release-distribution.md). Where Turtle does run, it is slower than Spotify on the taps that matter most. The Infinity Mix plays nothing until a 12-song batch is built, which can take up to 20 s [performance-02](areas/performance.md). Made for you appears 2-3 s after a cold start [performance-04](areas/performance.md). Search shows nothing local while you type [search-explore-04](areas/search-explore.md), and a stall looks like a frozen player [playback-03](areas/playback.md). A privacy-first player also cannot afford its trust gaps: crash consent goes to Metrolist's Sentry and cannot be withdrawn [release-distribution-01](areas/release-distribution.md), deleted plays keep counting [new-commits-01](areas/new-commits.md), and Turtle's database has no backup or export [library-data-04](areas/library-data.md).

Four things decide whether Turtle can become the best:

1. Reach: Turtle on iOS and iPadOS, plus signed releases on macOS, Windows and Linux. This needs a hook-budget decision first.
2. Speed on the core taps: sound within a second of tapping Infinity, and no blank or frozen states.
3. Trust: honest consent, real deletion, and a backup that works.
4. Taking transparency beyond the Infinity Mix: a reason on every suggested song, a taste page, and a year-round Replay.

## Platform readiness

| Platform | What a listener gets today | Ship blockers | Distribution channel | Path to great |
| --- | --- | --- | --- | --- |
| Android phone | Full Turtle: Shell, Home mixes, the Infinity Mix with the Steer dial, Turtle-ranked radio and the listening page. No release has been tagged yet [release-distribution-07](areas/release-distribution.md). | None that stop a build. Before the first tag: pin the signing key and dry-run the signed build [release-distribution-07](areas/release-distribution.md), fix the near-invisible status bar in light mode [platform-mobile-03](areas/platform-mobile.md), and fix crash consent [release-distribution-01](areas/release-distribution.md). | Signed APK on GitHub with a verified in-app updater. Add IzzyOnDroid and Obtainium [release-distribution-11](areas/release-distribution.md). Register `app.turtleplayer` before Android developer verification reaches sideloaded installs in 2027 [privacy-security-legal-01](areas/privacy-security-legal.md). | M, 0 hook lines |
| Android tablet and foldable | The phone UI. The rail draws under the status bar, and Now Playing is one stretched column [platform-mobile-07](areas/platform-mobile.md) [platform-mobile-04](areas/platform-mobile.md). | None beyond the phone's. | Same APK. | M, 0-1 hook lines |
| Android Auto | Upstream Metrolist's browse tree: YouTube's raw home and no Infinity. The root title string still says "Metrolist", though most head units show the manifest label "Turtle". Autoplay radio is Turtle-ranked [platform-mobile-05](areas/platform-mobile.md) [platform-mobile-08](areas/platform-mobile.md). There is no thumbs-down in the car [platform-mobile-09](areas/platform-mobile.md). | One cause of the car stall is fixed. The Android prefetch can still rebuffer on links below about 1-1.5 Mbps; this is computed, not measured [playback-01](areas/playback.md). Nobody has re-tested it in a car. | Same APK. | M, 3-7 hook lines |
| iOS | Plain upstream Metrolist. No Shell, no engines, no Infinity [platform-mobile-01](areas/platform-mobile.md) [differentiation-07](areas/differentiation.md). | No Turtle module has an iOS target. An umbrella framework is needed because `:shared` cannot depend on `:turtle-ui` [architecture-health-01](areas/architecture-health.md). Two Shell crash points must be fixed first [platform-mobile-01](areas/platform-mobile.md). The bundle id and the update feed are still Metrolist's [release-distribution-02](areas/release-distribution.md). | Sideloaded .ipa. Turtle's CI builds no IPA yet. The plan is an unsigned IPA that SideStore, AltStore, iloader and similar tools re-sign, with a Turtle AltStore/SideStore source JSON for updates and the in-app update notice pointed there. A free Apple ID means re-signing every 7 days and at most 3 sideloaded apps [platform-mobile-02](areas/platform-mobile.md). Upstream already builds an IPA and a source on release tags, so the job can be reused [platform-mobile-02](areas/platform-mobile.md). | XL, 3-15 hook lines |
| iPadOS | Same as iOS. Upstream also has one window, no keyboard shortcuts, no Siri content requests and no widgets [platform-mobile-15](areas/platform-mobile.md). | Same as iOS. | Same as iOS. | XL with iOS, then L for iPad layout and keyboard [platform-mobile-15](areas/platform-mobile.md) [research-apple-music-08](areas/research-apple-music.md) |
| CarPlay | Only the generic iOS Now Playing screen [platform-mobile-06](areas/platform-mobile.md). | CarPlay audio needs an entitlement that Apple must approve. A free sideload certificate cannot carry it, so CarPlay is likely out of reach for sideloaded installs [platform-mobile-06](areas/platform-mobile.md) [research-apple-music-01](areas/research-apple-music.md). | None realistic. | L and 15-20 hook lines, only if Apple grants the entitlement |
| macOS | No download. A self-built app runs Shell and keeps its data in `~/.turtleplayer`, but it installs as Metrolist.app and replaces an installed Metrolist [release-distribution-03](areas/release-distribution.md) [platform-desktop-01](areas/platform-desktop.md). | No release job. jpackage refuses a 0.x DMG version. No Developer ID signing or notarization. The FFmpeg libraries force macOS 15 or later [release-distribution-03](areas/release-distribution.md). Dock Quit skips Turtle's shutdown [platform-desktop-06](areas/platform-desktop.md). | Notarized DMG and a Homebrew tap [release-distribution-03](areas/release-distribution.md). | L, 3 or more hook lines |
| Windows | Turtle as an unsigned portable zip. Every update is a manual unzip, SmartScreen warns, and Smart App Control can block it [release-distribution-06](areas/release-distribution.md). Each launch boots the JVM twice [release-distribution-05](areas/release-distribution.md). The title bar turns light in light mode [platform-desktop-02](areas/platform-desktop.md). Sign-in ships a .NET helper that takes 124 MiB on disk and about 48 MiB of the zip, and the whole package is still branded Metrolist [platform-desktop-11](areas/platform-desktop.md). | None that stop a build. Signing is needed to avoid the warnings. | GitHub zip today. Next: a signed per-user installer and a winget manifest [release-distribution-06](areas/release-distribution.md). | L, 1-4 hook lines |
| Linux | No download. A self-built app shares Metrolist's package name and MPRIS bus, and with XDG variables set, its data [release-distribution-04](areas/release-distribution.md) [playback-12](areas/playback.md). It also shares Metrolist's keyring item [privacy-security-legal-12](areas/privacy-security-legal.md). | No release job, and every recipe in the tree packages Metrolist [release-distribution-04](areas/release-distribution.md). | AppImage with zsync updates, then AUR and Flathub [release-distribution-04](areas/release-distribution.md). | L, about 5 hook lines |

## Fix first

Ranked by importance: severity times reach, with cheap fixes for a common path moved up. Where several areas found the same problem, it appears once.

| Rank | Item | Why it matters | Platforms | Effort | Hook lines | IDs |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | Ship Turtle on iOS and iPadOS. Add iOS targets to the engines, bridge and Shell. Add a `:turtle-ios` umbrella framework that exports `:shared` and starts `turtleAppModule`. Write the six iosMain actuals. Stop Shell requiring `LocalNavigator`. Give iOS a Turtle identity. Add an unsigned-IPA job and an AltStore/SideStore source. | Two of six target platforms get a different, older app. The engines are already pure commonMain. | iOS, iPadOS | XL | 5-15 (auditors' estimates range from 3 to about 15) | [platform-mobile-01](areas/platform-mobile.md) [ux-shell-01](areas/ux-shell.md) [architecture-health-01](areas/architecture-health.md) [release-distribution-02](areas/release-distribution.md) [taste-recs-07](areas/taste-recs.md) [search-explore-03](areas/search-explore.md) [differentiation-07](areas/differentiation.md) [research-apple-music-01](areas/research-apple-music.md) |
| 2 | Release macOS: add a macOS job, map 0.x to a DMG version of at least 1, sign with Developer ID and notarize, set a Turtle bundle id through an owned overlay, and publish a Homebrew cask. | No Mac download exists, and a self-built app overwrites Metrolist.app. | macOS | L | 3 or more | [release-distribution-03](areas/release-distribution.md) [platform-desktop-01](areas/platform-desktop.md) [privacy-security-legal-02](areas/privacy-security-legal.md) |
| 3 | Make crash consent honest. Unhide the Sentry switch now. Then gate crash reporting off with one hook. Drop `sentryEnabled` in the desktop migration. | "Help improve Turtle" sends reports to Metrolist's Sentry, and Shell hides the only switch that withdraws consent. The desktop migration carries Metrolist's consent over silently. | Android, Windows, macOS, Linux | S | 0 now, 1 later | [release-distribution-01](areas/release-distribution.md) [privacy-security-legal-03](areas/privacy-security-legal.md) |
| 4 | One dark theme everywhere. Set `themeMode = DARK` once through TurtleDefaults, have `TurtleUi.kt:34` always return `appScheme()`, and use DarkAqua on macOS. | On a phone in light mode, the clock, battery and gesture bar nearly vanish. Desktops show a light frame around dark Shell from the first launch. | Android, Windows, macOS, Linux | S | 0 (1 more for macOS DarkAqua, 1 for the splash) | [platform-mobile-03](areas/platform-mobile.md) [a11y-i18n-02](areas/a11y-i18n.md) [platform-desktop-02](areas/platform-desktop.md) |
| 5 | Start the Infinity Mix and Smart Shuffle at once. Play 1-2 local favourites immediately, build the rest in the background, fetch seed radios in parallel, and show an opening state that ignores repeat taps. Target: first audio under 1.0 s on Wi-Fi and under 2.0 s on LTE. | The core feature waits silently for a 12-song batch and several network round trips, up to 20 s. Smart Shuffle waits up to 3 s. | Android, desktop | M | 0 | [performance-02](areas/performance.md) [performance-03](areas/performance.md) |
| 6 | Keep the Infinity Mix infinite after a relaunch. Persist its anchor and reason labels in turtle.db and resume on the first attach. | An overnight kill or a desktop quit ends the "never ends" mix, and the dial and thumbs stop working without notice. | Android, desktop | M | 0 | [differentiation-01](areas/differentiation.md) |
| 7 | Show buffering and reconnecting on the play button. | A stall looks like a frozen player, and a tap pauses a song that is still loading. | Android, desktop | S | 0 | [playback-03](areas/playback.md) |
| 8 | Finish the car-stall fix. Pause background ranges while the player reads, clip demand reads at cached chunks, add the throttled regression test, and log slow demand requests to the drive log. | Android's prefetch still competes with the player. The next drive cannot tell Turtle's ranges from the network. | Android, Android Auto | M | 0 (amends behaviour patch #15) | [playback-01](areas/playback.md) [new-commits-05](areas/new-commits.md) [playback-08](areas/playback.md) [playback-09](areas/playback.md) |
| 9 | Boot the desktop JVM once: point the launcher's `-XX:ErrorFile` at Turtle's state folder. | Every packaged desktop launch starts two JVMs before the window appears. | Windows (macOS and Linux once shipped) | S | 3, or 0 extra if the desktop identity overlay can rewrite launcher arguments (unverified) | [release-distribution-05](areas/release-distribution.md) |
| 10 | Let listeners delete plays. Add "Remove from your listening" and "Clear listening history" now. Mirror upstream History deletes later. | Deleted and cleared plays stay in Top songs and keep shaping recommendations. The page this one replaced honoured deletes. | Android, desktop | M | 0 now, 3 for the History seam | [new-commits-01](areas/new-commits.md) [library-data-03](areas/library-data.md) [privacy-security-legal-14](areas/privacy-security-legal.md) |
| 11 | Back up Turtle's data. Add a "Back up / restore Turtle data" page using `VACUUM INTO`. Move the drive log to `noBackupFilesDir` and stop it while history is paused. Rename a damaged turtle.db instead of losing it. | A new device starts empty. Listening data goes to Google backup despite "stays on your device". | Android, desktop | M | 0 | [library-data-04](areas/library-data.md) [privacy-security-legal-04](areas/privacy-security-legal.md) [privacy-security-legal-07](areas/privacy-security-legal.md) [library-data-10](areas/library-data.md) |
| 12 | Bring Metrolist history across correctly. Mark the backfill done only after it commits, re-run it against a high-water mark, and decode timestamps as UTC. | Switchers who restore a Metrolist backup see "Nothing to show yet". Upgraders' plays sit hours off. | Android, desktop | S-M | 0 | [library-data-01](areas/library-data.md) [library-data-02](areas/library-data.md) |
| 13 | Make the lyrics offset work: pass the combined offset in `ShellLyricsFor`. | The control added in e8dfb87bb changes nothing. | Android, desktop | S | 0 | [ux-shell-02](areas/ux-shell.md) [new-commits-02](areas/new-commits.md) |
| 14 | Stop "Less like this" giving an artist two marks for one tap. | One tap on the playing song drops a loved artist from Home, Smart Shuffle and mixes, and "Show again" undoes only half. | Android, desktop | S | 0 | [taste-recs-01](areas/taste-recs.md) |
| 15 | Fix search basics. Offline, show only songs that can play. Stop duplicating sections in non-English content languages. Show library and history matches as you type. Re-rank off the UI thread. | Offline rows do not play. Spanish listeners see "Songs" and "Canciones". Offline typing shows a blank screen. | Android, desktop | S-M | 0 | [search-explore-02](areas/search-explore.md) [search-explore-16](areas/search-explore.md) [search-explore-04](areas/search-explore.md) [performance-05](areas/performance.md) [search-explore-01](areas/search-explore.md) |
| 16 | Make the desktop Home and Explore stand on their own. Guard upstream's placeholder and error screens with `TurtleUiSlots.home == null`, and start Explore's loads without waiting for Home. | While desktop Home loads or fails, upstream's screens replace Shell. Explore stays blank until Home has drawn. | Windows, macOS, Linux | S | 2 | Prior home-ui blocker, re-checked in [performance](areas/performance.md) and [ux-shell](areas/ux-shell.md); [search-explore-12](areas/search-explore.md) |
| 17 | Speed up startup. Open turtle.db off the UI thread. Publish the saved Made for you shelves before the library sync, without the debounce. Target: the row drawn within 300 ms of Home. Also move the discovery dial's profile rebuild and "Less like this" off the UI thread. | Every launch drops frames, and a migration can freeze the first frame. Made for you pulses for 2-3 s, then the page jumps. A dial tap rebuilds the whole taste profile on the UI thread. | Android, desktop | S | 0 | [performance-06](areas/performance.md) [correctness-05](areas/correctness.md) [library-data-11](areas/library-data.md) [performance-04](areas/performance.md) [correctness-06](areas/correctness.md) |
| 18 | Keep taste learning alive. Guard `onPlayEvent`, make `SongKeys` thread-safe, never overwrite unreadable taste state, and parse track keys safely. | One exception freezes learning until restart. One bad key wipes every mute and hide. | Android, desktop | S | 0 | [correctness-07](areas/correctness.md) [taste-recs-08](areas/taste-recs.md) [correctness-01](areas/correctness.md) [correctness-04](areas/correctness.md) [new-commits-03](areas/new-commits.md) [taste-recs-09](areas/taste-recs.md) |
| 19 | Count in-app likes as likes in taste. | The strongest signal a listener gives never reaches the main model. | Android, desktop | M | 0 | [library-data-06](areas/library-data.md) |
| 20 | Restore desktop menus: right-click on Search, Home, Explore, queue and Library rows, plus hover More and Create. | A desktop listener cannot right-click a search result to queue it or add it to a playlist. | Windows, macOS, Linux | S-M | 0 | [ux-shell-03](areas/ux-shell.md) [platform-desktop-10](areas/platform-desktop.md) |
| 21 | Fit Now Playing to landscape and tablets: a row layout with bounded artwork, and controls capped and centred at 600 dp or wider. | A phone in a car mount loses its artwork and Steer dial. Tablets stretch the controls edge to edge. | Android phone, Android tablet; iPadOS after the port | M | 0 | [platform-mobile-04](areas/platform-mobile.md) [research-apple-music-08](areas/research-apple-music.md) |
| 22 | Translate Shell. Fix plurals first, then add a Weblate pipeline that reuses the 179 strings upstream already translates. | A listener who picks one of 57 languages still sees English on every Turtle screen. Shell has 579 strings and no locale. | Android, desktop | L | 0 | [a11y-i18n-01](areas/a11y-i18n.md) [a11y-i18n-11](areas/a11y-i18n.md) |
| 23 | Add CI that catches broken merges, then catch up with upstream. A verify job compiles both apps and runs the bridge and Shell tests on every push. Fix the sync token, then merge the 638 commits and 7 conflicts. | Upstream YouTube fixes do not reach listeners. 229 of 589 tests never run on a push. | All | M, then L | 0 | [architecture-health-03](areas/architecture-health.md) [architecture-health-06](areas/architecture-health.md) [architecture-health-02](areas/architecture-health.md) [release-distribution-07](areas/release-distribution.md) |
| 24 | Sign Windows builds and ship an installer: Azure Trusted Signing or an OV certificate, a per-user installer, and winget. | Every release opens with a malware-style warning and a manual update. | Windows | L | 3-4 (1 if routed through hook #65's object; 6-8 if written inline) | [release-distribution-06](areas/release-distribution.md) [privacy-security-legal-10](areas/privacy-security-legal.md) |
| 25 | Release Linux: an AppImage job, a Turtle package name, its own MPRIS name and XDG folders, then AUR and Flathub. | No download exists, and a self-built app collides with Metrolist. | Linux | L | about 5 | [release-distribution-04](areas/release-distribution.md) [playback-12](areas/playback.md) [privacy-security-legal-12](areas/privacy-security-legal.md) |

## Roadmap

The order follows the dependencies. CI comes before the upstream merge, so that a bad merge fails a check. The merge comes before the iOS port, so the port is not done twice against moving upstream code. The desktop identity overlay comes before the macOS and Linux jobs, and the dark theme comes before any new screenshot tests.

### Now (next 2 weeks)

**Reliability and snappiness**
- Fast Infinity and Smart Shuffle starts (rank 5). Infinity survives a relaunch (rank 6). Buffering state (rank 7).
- The car-stall follow-up and its regression test (rank 8). Desktop single JVM start (rank 9).
- Startup off the UI thread and Made for you within 300 ms (rank 17). Taste learning cannot die silently (rank 18).
- The desktop Home and Explore guard (rank 16).
- The lyrics offset and the double mark (ranks 13 and 14).
- Android stops polling the playhead with the screen off [new-commits-04](areas/new-commits.md).

**Trust and distribution**
- Unhide the crash switch (rank 3, the 0-line stopgap).
- Add "Remove from your listening" and "Clear listening history" (rank 10, 0 lines). Fix the Metrolist backfill (rank 12).
- Pin the signing certificate and fail the release if it does not match. Dry-run the signed APK and zip once [release-distribution-07](areas/release-distribution.md).
- Turn the Paxsenix lyrics provider off by default [privacy-security-legal-05](areas/privacy-security-legal.md). Clear any stored Spotify `sp_dc` session at start [privacy-security-legal-06](areas/privacy-security-legal.md).
- Write `turtle/docs/privacy.md` [privacy-security-legal-09](areas/privacy-security-legal.md). Update the 0.1.0 release notes [release-distribution-13](areas/release-distribution.md).

**Cross-platform reach**
- Add the CI verify job and fix the sync token [architecture-health-03](areas/architecture-health.md) [architecture-health-06](areas/architecture-health.md).
- Add the desktop identity overlay with one apply line [platform-desktop-01](areas/platform-desktop.md) [architecture-health-05](areas/architecture-health.md).
- Add iOS targets to the engines on a macOS CI runner, so the compiler enforces their purity [research-apple-music-01](areas/research-apple-music.md).
- Record the sideload decision and its limits in `turtle/docs/release.md` [platform-mobile-02](areas/platform-mobile.md).

**Craft and accessibility**
- The dark theme everywhere (rank 4, its 0-line parts), plus the quick wins below.
- Sort the Android add-to-playlist sheet newest first, as upstream did, and give it a filter, per-row failure marks and TalkBack tick states (S, 0 lines) [library-data-07](areas/library-data.md).

**Discovery quality**
- Search basics (rank 15). Infinity stops saying "Because you liked" for songs nobody liked [differentiation-09](areas/differentiation.md).

Hook lines: delete hook #32, which has no effect on any platform (−1) [a11y-i18n-09](areas/a11y-i18n.md). Add the desktop identity overlay (+1) and the desktop Home guard (+2). The net is +2, which takes the ledger to 88 of 89. **First budget decision:** the JVM fix as specified costs 3 lines [release-distribution-05](areas/release-distribution.md). That would take the ledger to 91. Fold it into the identity overlay if Gradle allows it; otherwise drop the desktop Home guard to Next.

### Next (1 to 2 months)

**Cross-platform reach**
- Merge upstream first [architecture-health-02](areas/architecture-health.md). Add the slot-parity check during the merge [architecture-health-04](areas/architecture-health.md).
- Port to iOS and iPadOS (rank 1). Bridge and Shell targets, then the umbrella framework, then identity, the IPA job and the AltStore/SideStore source.
- Release macOS (rank 2), Windows signing and the installer (rank 24), and Linux (rank 25).
- Add the IzzyOnDroid build [release-distribution-11](areas/release-distribution.md). Register for Android developer verification [privacy-security-legal-01](areas/privacy-security-legal.md).
- Turtle in Android Auto [platform-mobile-05](areas/platform-mobile.md), and "Not interested" from the notification [platform-mobile-09](areas/platform-mobile.md).

**Trust and distribution**
- Gate crash reporting off with one hook [release-distribution-01](areas/release-distribution.md). Point the onboarding links at Turtle's privacy policy [privacy-security-legal-09](areas/privacy-security-legal.md).
- Turtle data backup and restore (rank 11).
- Optionally, mirror History deletes into turtle.db [new-commits-01](areas/new-commits.md).
- The Spotify and ListenBrainz file importers, if the owner approves them [library-data-05](areas/library-data.md).
- A Beta channel, so pre-releases stop reaching everyone [release-distribution-08](areas/release-distribution.md).

**Discovery quality**
- In-app likes reach taste (rank 19). Weekly Discovery remembers what it showed [taste-recs-11](areas/taste-recs.md). Discovery credit goes only to songs that were new [taste-recs-03](areas/taste-recs.md).
- The differentiators: a reason on every song, Infinity from anything, the taste page, and a year-round Replay. Start with the year-round Replay, so a recap can land while Wrapped and Replay are still fresh in December.

**Craft and accessibility**
- Translation (rank 22). Landscape and tablet layouts (rank 21). Desktop menus and drag and drop (rank 20).
- Phone Now Playing gestures and the source link [ux-shell-04](areas/ux-shell.md) [differentiation-12](areas/differentiation.md).
- Keyboard focus containment [a11y-i18n-16](areas/a11y-i18n.md) and reduced motion on desktop [a11y-i18n-13](areas/a11y-i18n.md).

Hook lines:

| Item | Lines |
| --- | --- |
| iOS port | 5-15 |
| macOS beyond the overlay | 2 or more |
| Linux | about 5 |
| Windows installer | 1-4 |
| Crash reporting gate | 1 |
| Privacy links | 1-2 |
| macOS quit handler | 1 |
| Android Auto | 3 |
| Notification "Not interested" | 3 |
| **Total** | **about 22-37** |

The total assumes Windows routes through hook #65 or stays at 3-4 lines, and that the macOS .app keeps its name; renaming it, or writing the Windows installer contract inline (6-8), adds more [release-distribution-03](areas/release-distribution.md) [release-distribution-06](areas/release-distribution.md). The optional History seam adds 3. One line remains after Now. **This is where the budget forces the main decision:** without a higher cap, none of iOS, Linux or Android Auto can ship.

### Later

- **Cross-platform reach:** iPad windows, keyboard, Siri and widgets (2 lines) [platform-mobile-15](areas/platform-mobile.md). A Wear OS tile (1) [platform-mobile-12](areas/platform-mobile.md). CarPlay, only if Apple grants the entitlement (15-20) [platform-mobile-06](areas/platform-mobile.md). Start at login and now-playing notifications on desktop [platform-desktop-15](areas/platform-desktop.md).
- **Reliability:** A data saver on mobile data (1) [playback-04](areas/playback.md). The co-listening graph saved as diffs, not full rewrites [correctness-03](areas/correctness.md). Taste refresh without the 730-day read under lock [performance-01](areas/performance.md).
- **Discovery quality:** Beat-aware transitions (4) [research-apple-music-05](areas/research-apple-music.md). A journey mix [differentiation-16](areas/differentiation.md). Concerts [research-apple-music-09](areas/research-apple-music.md). A music quiz [research-apple-music-11](areas/research-apple-music.md).
- **Trust and distribution:** Staged rollout and a kill switch (about 4) [release-distribution-08](areas/release-distribution.md). A signed update manifest on a mirror (2) [release-distribution-10](areas/release-distribution.md). A second forge as a takedown fallback [privacy-security-legal-11](areas/privacy-security-legal.md). Cast TLS validation (about 15) [privacy-security-legal-15](areas/privacy-security-legal.md).
- **Craft and accessibility:** A light Shell palette, which needs a darker accent sibling, because lime is 1.23:1 on white [a11y-i18n-02](areas/a11y-i18n.md).

Hook lines: about 45 or more, about two-thirds of them CarPlay (15-20) and Cast (about 15).

## Quick wins

These are S-effort fixes with real listener value. Unless a line says otherwise, each costs 0 hook lines.

- **Dark system bars and title bar** (rank 4) [platform-mobile-03](areas/platform-mobile.md) [platform-desktop-02](areas/platform-desktop.md).
- **The crash-report switch back in Settings** [privacy-security-legal-03](areas/privacy-security-legal.md).
- **A working lyrics offset** [ux-shell-02](areas/ux-shell.md).
- **A buffering spinner on Play** [playback-03](areas/playback.md).
- **One mark per "Less like this"** [taste-recs-01](areas/taste-recs.md).
- **Loudness normalisation on by default,** so Infinity stops jumping in volume [playback-10](areas/playback.md).
- **Offline search shows only playable songs** [search-explore-02](areas/search-explore.md). **No duplicate sections in non-English languages** [search-explore-16](areas/search-explore.md).
- **Metrolist history arrives after a backup restore** [library-data-01](areas/library-data.md).
- **"Added to queue" confirmation** [new-commits-11](areas/new-commits.md) [a11y-i18n-17](areas/a11y-i18n.md). Move Play next onto queue rows, where it is useful [ux-shell-06](areas/ux-shell.md).
- **Undo for "Never play"** instead of a toast [ux-shell-05](areas/ux-shell.md).
- **An add-to-playlist sheet that lists recent playlists first** on Android, marks a failed add on its row, and tells TalkBack what is ticked [library-data-07](areas/library-data.md).
- **Honest Infinity reasons:** "Because you kept X on", not "Because you liked X" [differentiation-09](areas/differentiation.md). **No Steer card under albums and podcasts** [differentiation-10](areas/differentiation.md).
- **Turtle's own Stage-layout fix:** a migrated Metrolist setting no longer removes Shell's player bar [platform-desktop-13](areas/platform-desktop.md). **A wider default window,** so Now Playing docks [platform-desktop-07](areas/platform-desktop.md).
- **Accessibility:** heading semantics on Explore and Listening [a11y-i18n-03](areas/a11y-i18n.md); readable genre-tile labels [a11y-i18n-04](areas/a11y-i18n.md); 48 dp chips announced as buttons [a11y-i18n-05](areas/a11y-i18n.md); a 48 dp seek bar that works from the keyboard [a11y-i18n-19](areas/a11y-i18n.md); back arrows that mirror in RTL [a11y-i18n-14](areas/a11y-i18n.md).

Upstream features that are hidden and need only a Shell entry point:

- **The desktop mini player button** on Windows and Linux. This amends hook #28's existing line [platform-desktop-09](areas/platform-desktop.md) [research-apple-music-10](areas/research-apple-music.md).
- **The keyboard shortcut list** on Windows and Linux, through hook #30's existing line [platform-desktop-05](areas/platform-desktop.md).
- **Hand playback to your own devices** on desktop. Hook #28 already passes the callback that Shell ignores [research-apple-music-03](areas/research-apple-music.md).
- **See all and Charts** for Popular picks and New releases [search-explore-15](areas/search-explore.md).
- **Voice search, Retry, edit-a-recent-search, and play on artist and album results.** One rewrite of hook #23 covers all of them, with no net change to the budget [search-explore-05](areas/search-explore.md) [search-explore-09](areas/search-explore.md).
- **Download toggles on playlist and album headers,** derived in Shell [library-data-08](areas/library-data.md).
- **Removing hook #32** frees one budget line, because it has no effect anywhere [a11y-i18n-09](areas/a11y-i18n.md).

## Differentiators

These ideas build on code Turtle already has. Most cost 0 hook lines, and each answers something rivals gate, charge for, or do not do.

1. **A reason on every suggested song.** The bridge already tags every suggested play with its source, slot and seed. Only the Infinity Mix shows it. Show "Added by Turtle · like X" on Smart Shuffle, radio and Home mix songs, with a "Not for this reason" action (M) [differentiation-02](areas/differentiation.md).
2. **Infinity from anything, and "describe a mix".** "Infinity from here" on any song, artist or playlist. A mood typed into search ("rainy Sunday jazz") starts a mix, because the search engine already parses mood phrases and the bridge throws the result away. This is YouTube's Ask Music control, for free and without prompts (M) [differentiation-05](areas/differentiation.md) [research-apple-music-06](areas/research-apple-music.md). Let Infinity use every YouTube mood and genre Explore already loads [differentiation-08](areas/differentiation.md).
3. **A "Your taste" page.** Show 3 to 6 clusters by top artists, with More of this and Less of this. The engine's cluster mute and boost exist and have no caller. Spotify sells this as a Premium beta in two markets (M) [differentiation-04](areas/differentiation.md).
4. **A year-round Replay.** Calendar months and years, "On this day" from imported history, and a share card. Turtle knows skips and finished plays that Replay and Wrapped never show (M) [differentiation-11](areas/differentiation.md) [research-apple-music-04](areas/research-apple-music.md) [library-data-09](areas/library-data.md).
5. **"Your finds".** The songs Turtle discovered that the listener kept: "Turtle found 14 songs you kept this month". No rival says which suggestions stuck (M-L) [differentiation-03](areas/differentiation.md).
6. **Keep a playlist out of your taste.** "Don't learn from this playlist" or "this song", for kids' music, sleep sounds and parties. Spotify offers this and Turtle does not (M) [differentiation-06](areas/differentiation.md).
7. **A "Right now" mix.** An on-device daylist built from Turtle's time-of-day taste, with an honest line saying why (M) [differentiation-13](areas/differentiation.md).
8. **One-tap lyrics translation and pronunciation,** plus lyric cards to share. Upstream already ships keyless translation; Shell needs a chip (M) [research-apple-music-02](areas/research-apple-music.md) [differentiation-17](areas/differentiation.md) [research-apple-music-07](areas/research-apple-music.md).
9. **Transitions that flow.** A gentle crossfade for continuous listening that keeps albums gapless (S) [differentiation-15](areas/differentiation.md), then beat-aware fades and tempo ordering (L, 4 lines) [research-apple-music-05](areas/research-apple-music.md).
10. **A journey mix:** "From Coldplay to Daft Punk in 20 songs" over the co-listening vectors (L) [differentiation-16](areas/differentiation.md).

Two platform advantages are also worth keeping: Linux is a first-class target, and Apple has no Linux music app. Handing playback between your own devices is already built upstream [research-apple-music-03](areas/research-apple-music.md).

## Decisions for the owner

1. **The hook budget.** 3 lines remain [architecture-health-05](areas/architecture-health.md). Next needs about 22-37 more, and iOS alone needs 3-15.
   - Options: (a) keep the cap and leave iOS, Linux and Android Auto unshipped; (b) raise the cap; (c) move code into owned script plugins and overlays first, then raise the cap by what is left.
   - Recommendation: (c), then raise the cap to about 125 for platform reach and trust only. Make the raise conditional on the CI anchor check that enforces the ledger [architecture-health-03](areas/architecture-health.md). Also correct the behaviour-patch counts, which understate about 115 lines as about 67 [architecture-health-05](areas/architecture-health.md).
2. **When to start iOS.** Kotlin/Native iOS targets need a macOS build host.
   - Options: start the port now, or wait until after the upstream merge.
   - Recommendation: add the engines' iOS targets now on a macOS CI runner. Port the bridge and Shell after the merge [architecture-health-02](areas/architecture-health.md) [research-apple-music-01](areas/research-apple-music.md).
3. **iOS updates.** A sideloaded app cannot update itself.
   - Recommendation: publish a Turtle-branded AltStore/SideStore source JSON from the release job, and point the in-app notice at it, not at Metrolist's releases [release-distribution-02](areas/release-distribution.md) [platform-mobile-02](areas/platform-mobile.md). Tell listeners plainly about the 7-day re-sign and the 3-app limit.
4. **CarPlay.**
   - Options: apply for the entitlement on a paid account, or document CarPlay as a gap of the sideload channel.
   - Recommendation: document it as a gap. A free-certificate install cannot carry the entitlement [platform-mobile-06](areas/platform-mobile.md).
5. **Signing spend.**
   - Options: an Apple Developer ID for notarized macOS builds; Azure Trusted Signing or an OV certificate for Windows; or stay unsigned.
   - Recommendation: buy both before promoting desktop releases. Unsigned builds meet Gatekeeper and SmartScreen walls on first launch [release-distribution-03](areas/release-distribution.md) [release-distribution-06](areas/release-distribution.md).
6. **Crash reporting.**
   - Options: keep Metrolist's Sentry with honest wording; run Turtle's own Sentry project; or ship no crash reporting.
   - Recommendation: gate it off now with one line [release-distribution-01](areas/release-distribution.md). Add a Turtle-owned DSN only once a privacy policy names it. Dropping Sentry also lets the APK scan clean for IzzyOnDroid [release-distribution-11](areas/release-distribution.md).
7. **Deleting history.**
   - Options: (a) 3 lines so that upstream History deletes reach turtle.db; (b) 0 lines for Turtle-side delete controls only.
   - Recommendation: (b) now, then (a) once the budget is raised [new-commits-01](areas/new-commits.md).
8. **Android cloud backup of turtle.db.**
   - Options: keep it, which preserves device transfer; exclude it, which keeps the "stays on your device" promise; or reword the README.
   - Recommendation: exclude the drive log now. Exclude turtle.db only once Turtle's own export exists [privacy-security-legal-04](areas/privacy-security-legal.md) [library-data-04](areas/library-data.md).
9. **The Spotify scrapers and history importers.**
   - Recommendation: clear the `sp_dc` session now, and hide the scrapers when the budget allows (about 3 lines) [privacy-security-legal-06](areas/privacy-security-legal.md). Ship the compliant file importers in their place [library-data-05](areas/library-data.md).
10. **Defaults that change behaviour for existing listeners.**
    - Recommendation: turn normalisation on for everyone [playback-10](areas/playback.md), and gentle crossfade on for fresh installs only [differentiation-15](areas/differentiation.md).
11. **Smaller calls.**
    - The macOS 15 floor, or FFmpeg rebuilt for macOS 12 or later [platform-desktop-01](areas/platform-desktop.md).
    - The Omarchy refusal inherited from upstream (1 line) [platform-desktop-12](areas/platform-desktop.md).
    - Android TV, which ships with no Shell TV layout. The prior audit's TV finding is still open [platform-mobile](areas/platform-mobile.md).
    - A second forge as a takedown fallback [privacy-security-legal-11](areas/privacy-security-legal.md).

## Prior audit status

The 26 November audit (at `09ae8be7`) had 23 blockers. At HEAD, 1 is fixed, 3 are partly fixed and 19 are still open [new-commits](areas/new-commits.md). The 3 partly fixed are the car stall, the taste-state wipe and imported play identity. new-commits rates the car stall "changed" and playback and platform-mobile rate "partly fixed". new-commits did not re-check 5 of the 19 open blockers (Android system bars, first-run silence, desktop consent migration, the podcast Continue listening shelf, Weekly Discovery's candidates); ux-shell, platform-mobile and taste-recs found all 5 still open. The lists below also include prior majors.

**Fixed**
- Local search results bypassed content blocks (blocker). dbf815247 filters the local stage, though Turtle's own "Not interested" still does not reach search, and search-explore rates it only partly fixed [search-explore-08](areas/search-explore.md).
- Explore showed six genre tiles with no See all. 156b12217 shows every category, which now over-fills phones [search-explore-06](areas/search-explore.md).

**Partly fixed**
- The car stall (blocker). ca30f08d2 removes one confirmed cause, and 67fc92307 keeps the Bluetooth signal in the drive log. It is unverified in a car, and the Android prefetch still competes [playback-01](areas/playback.md).
- One bad byte wiped all taste controls (blocker). Fields now decode on their own, but a malformed track key still wipes everything [new-commits-03](areas/new-commits.md).
- Radio ranking on the main thread. Radio and Infinity moved off it in 7e6a83f08. Search re-rank did not [search-explore-01](areas/search-explore.md).
- Background work with nothing on screen. 394869c10 gates it on desktop only [new-commits-04](areas/new-commits.md).
- The drive log now beats only while playing, but it still ignores Pause history [privacy-security-legal-07](areas/privacy-security-legal.md).
- Imported play identity (blocker). The new listening page groups by name, but taste does not [new-commits](areas/new-commits.md).

**Changed**
- The prior claim that desktop had no OS media session was wrong: MPRIS and SMTC exist [playback](areas/playback.md).
- Crash consent is worse than reported: Shell has hidden the switch since 21 November [release-distribution-01](areas/release-distribution.md).
- Lyrics timing. e8dfb87bb exposes the global offset, but Shell's lyrics never read it, so a listener still cannot correct sync (playback rates this partly fixed) [ux-shell-02](areas/ux-shell.md) [new-commits-02](areas/new-commits.md).

**Still open** (the most important)
- Shell is English-only [a11y-i18n-01](areas/a11y-i18n.md).
- turtle.db has no export and goes to Android cloud backup [library-data-04](areas/library-data.md) [privacy-security-legal-04](areas/privacy-security-legal.md).
- Desktop Home falls back to upstream's placeholder and error screens (rank 16).
- First run can end in silence on a cold profile, because the Infinity start has no empty handler [ux-shell](areas/ux-shell.md).
- The desktop migration inherits Metrolist's consent [privacy-security-legal-03](areas/privacy-security-legal.md).
- Android system bars follow the light theme [platform-mobile-03](areas/platform-mobile.md).
- The engine's own Up Next and autoplay pipeline has no caller [taste-recs](areas/taste-recs.md).
- Weekly Discovery can only propose songs already seen on a radio page [taste-recs-06](areas/taste-recs.md).
- Podcast episodes are never recorded [taste-recs](areas/taste-recs.md).
- History deletes do not reach Turtle [new-commits-01](areas/new-commits.md).
- The importers have no UI [library-data-05](areas/library-data.md).
- Offline search offers songs that cannot play [search-explore-02](areas/search-explore.md).
- iOS has no Turtle [platform-mobile-01](areas/platform-mobile.md).
- The other release-ops majors are open: desktop migration robustness, pre-releases offered to all, an unpinned signing key, and a baseline profile with no Shell entries ([release-distribution](areas/release-distribution.md), [platform-desktop](areas/platform-desktop.md)).

Each area report lists its full re-check table under "Prior audit re-check".

## How this was produced

- Sixteen auditors each took one area and read the code at `463a5b79b`. Every finding cites file and line.
- Each critical or high finding then went to two independent skeptics. One checked code truth: do the cited lines say what the auditor claims? The other checked listener reach: can a listener actually hit this path, and how often? Medium and low findings went to skeptics in batches.
- Results: 16 areas and 232 findings. All 232 survived, and none were refuted. By severity: 5 critical, 34 high, 141 medium and 52 low. By verification: 73 confirmed and 159 corrected, with none downgraded, unclear or unverified. Most corrections narrowed reach, changed a capability's state, or raised a hook-line estimate.

Limits:

- Nothing was built or run. There were no device tests, no car drives and no profiling.
- Latency and bandwidth figures are computed from the code, not measured. Examples are the 1-1.5 Mbps rebuffer threshold [playback-01](areas/playback.md) and the 2-3 s Made for you delay [performance-04](areas/performance.md).
- Hook-line estimates for the iOS port range from 3 to about 15 across auditors, because the framework approach is not yet chosen.
- Rival features and Apple and Android policy come from public sources as of November 2026.
- Some prior findings were marked "not-checked" where they fell outside an area's scope.
- The iOS distribution framing follows the owner's 30 November sideload decision, not the App Store analysis in some area files.
