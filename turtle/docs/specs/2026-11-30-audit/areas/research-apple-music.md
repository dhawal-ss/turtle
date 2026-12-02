# Apple Music and Spotify 2026 feature research, mapped to Turtle

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

At HEAD 463a5b79b, Turtle already matches or beats Apple Music on several things a listener notices every day. Lyrics are word-synced. The karaoke sweep is drawn without recomposing on every tick, and there are romanization and translation lines. Crossfade, the EQ, casting, Android Auto, widgets and voice play-from-search come from upstream and are still reachable. The Steer dial shows its effect as a percentage. That answers the 2026 press complaint that Apple Music gives listeners no manual control over its recommendations. A new on-device Listening page shows habits, skips and finished plays.

The biggest gap is Apple's own platform. No Turtle module has an iOS target, and the iOS host is plain upstream Metrolist. The owner has decided that iOS ships as a sideloaded IPA, so App Store guideline 5.2.3 is not the blocker. The blocker is engineering work: new iOS targets and a set of iOS hooks, against a hook budget with almost no room left. CarPlay, Watch, Live Activities, widgets and Siri are missing upstream too. CarPlay audio also needs an Apple entitlement that a free sideload certificate cannot carry.

Lossless, hi-res and Dolby Atmos cannot be matched, because the YouTube source caps quality. The headline Apple features of iOS 26 and 27 are AutoMix, one-tap lyrics translation and pronunciation, native Replay, Concerts, Playlist Playground and landscape Now Playing. Turtle has none of these as a one-tap experience. Translation works upstream once a listener turns it on in settings, and after that it runs automatically. It is off by default, which follows Turtle's opt-in rule for anything sent off the device. Shell's lyrics view has no translate button, and Shell ignores the "romanize as main" setting it still shows.

Several gaps need no upstream lines, or one to three:
- one-tap translation;
- handing playback to your own devices (zero hook lines on desktop, because hook #28 already passes the callback Shell ignores);
- a year-in-review in time for Replay and Wrapped season;
- a "describe a mix" entry point. Turtle's search engine already parses mood phrases into a mix seed, and the bridge throws that result away.

Apple's documented weaknesses are real openings for Turtle:
- no Linux app;
- clumsy device switching;
- Sync Library capped at 100,000 songs and prone to failures;
- Playlist Playground limited to the US, and Siri AI starting in English only;
- no listener control over the algorithm.

Spotify has launched these features since November 2025, and the prior research does not cover them: Smart Reorder (BPM and key ordering, Feb 2026), Music Quiz (Oct 2026), Reserved concert tickets and an AI remix add-on (May 2026), editor videos on New Music Friday (Jun 2026), and Fitness with Peloton (Apr 2026). Of these, only Smart Reorder and Music Quiz map onto anything Turtle could reasonably build.

## Findings

### research-apple-music-01 · high · No Turtle on iOS or iPadOS

- **Platforms:** ios, ipados, carplay
- **State:** MISSING
- **Reach:** every-listener. Every iPhone and iPad listener gets no Turtle features. Turtle's release workflow publishes no IPA. The only iOS build path is upstream's manually run workflow, and it produces Metrolist without Shell, the bridge or the engines.
- **Verification:** corrected. Original: critical, with an App Store blocker and 2 hook lines.
  - Code verifier (rated high): the core gap holds, but the App Store argument does not apply to the chosen sideload route, upstream already has lock screen controls and universal links, and 2 hook lines is badly low.
  - Reach verifier (rated critical): a missing build on a named target platform still rates critical, but the store half is wrong and the hook cost is understated, because the iOS binary is `:shared` itself and cannot depend on `:turtle-ui`.
  - Final severity is high. The pilot's scope leaves out iOS on purpose, and an IPA build path exists.

**Claim (corrected).** No Turtle module targets iOS. `:turtle-ui` and `:turtle-bridge` declare only `android {}` and `jvm("desktop")`. The engines declare a single jvm target, and a comment defers iOS until there is a macOS build. `iosApp` boots upstream Metrolist with no Turtle reference. So iPhone and iPad listeners get no Turtle features. The App Store guidelines (5.2.2, 5.2.3) do not block the owner's chosen route, a sideloaded IPA. Upstream's iOS player already drives Now Playing and the remote command center, and it handles universal links. CarPlay, Live Activities, widgets, Watch and Siri are missing upstream as well, so Turtle's targets do not cause that gap. CarPlay audio also needs an Apple entitlement that a free sideload certificate cannot carry.

**Evidence**
- turtle/ui/build.gradle.kts:16-29: only android and jvm("desktop")
- turtle/bridge/build.gradle.kts:16-29: android and jvm("desktop") only
- turtle/engines/build.gradle.kts:15-20: a single jvm target, with the comment "iOS targets are added once we build on macOS"
- iosApp/iosApp.swift:13-38: boots MetrolistPlatform and AppHostView, with no Turtle reference
- iosApp/iosApp.swift:71: upstream already handles universal links
- shared/build.gradle.kts:291-304: iosArm64 and iosSimulatorArm64 frameworks named "Shared"
- shared/src/iosMain/kotlin/com/metrolist/shared/MainViewController.kt:574-594: composes MetrolistIOSApp and installs no Turtle slots
- shared/src/iosMain/kotlin/com/metrolist/shared/playback/MusicPlayer.kt:136-143: MPNowPlayingInfoCenter and MPRemoteCommandCenter (UPSTREAM-OK)
- "Turtle: HOOKS" lines: androidApp 6, desktopApp 9, shared/src/iosMain 0
- turtle/HOOKS.md:22: 86 hook lines used, against a budget of under 90
- .github/workflows/build-ios.yml:3-4: runs on workflow_dispatch only. reusable-ios-build.yml:230-236 builds an IPA.
- turtle/docs/release.md:191: iOS is "Out of the pilot's scope"
- https://developer.apple.com/app-store/review/guidelines/: 5.2.3 (does not apply to the sideload route)

**User impact.** iPhone and iPad listeners get no Turtle features. These are the users Apple Music serves best.

**Fix.** The distribution decision is made: a sideloaded IPA. Add iosArm64 and iosSimulatorArm64 to turtle/engines/build.gradle.kts first (S). The compiler then enforces the engines' purity rule. Next, add iOS targets and an iosMain to `:turtle-bridge` (M). Then add an iOS target to `:turtle-ui` (L). Linking Turtle into the iOS binary needs a new umbrella framework module or a repointed Xcode setup. It also needs Koin and install hooks in iosMain, data-path and name hooks, and Shell takeover hooks in the iosMain UI. That costs about as many hook lines as Android and desktop combined, so the hook budget needs a decision first. CarPlay stays out of reach under a free certificate.
- Effort: XL
- Hook lines: many more than the original estimate of 2. Expect roughly 15, which is over the remaining budget.

### research-apple-music-02 · medium · Lyrics translation and pronunciation have no in-view control

- **Platforms:** android, android-tablet, desktop (Windows, macOS, Linux)
- **State:** mixed. The settings route is UPSTREAM-OK, the per-song manual trigger is UPSTREAM-HIDDEN, and the ignored romanization display choices are a TURTLE rendering gap.
- **Reach:** listeners who want translated or romanized lyrics. Turning translation on is a one-time trip to Settings > Lyrics > AI translation. After that, translations arrive automatically in the default Automatic mode.
- **Verification:** corrected. Original: high.
  - Code verifier (confirmed high): every part holds. The path is three settings levels, not four, and Shell also ignores lyricsShowTranslations.
  - Reach verifier (rated medium): Automatic is the default mode, so translation works without further taps once a listener opts in. The broken cases need non-default settings, and the prior audit already raised this gap.

**Claim (corrected).** Shell's lyrics surfaces (the phone SurfaceHeader and the desktop LYRICS panel) have no translate or romanize control, and Shell never calls the per-song manual trigger. Translation can still be reached through the upstream settings page that Shell keeps. Leaving it off by default is correct, because lyric text goes off the device. There are three real gaps:
1. There is no in-context entry point and no per-song on or off.
2. In Manual mode, nothing is ever translated in Shell, apart from results already cached.
3. Shell ignores the romanize-as-main, show-original and show-translations display settings, even though it still shows their settings page.

Apple (iOS 26 and 27) and Spotify (February 2026) both offer translation from the lyrics view.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:486-487: translation is off and the provider is OpenRouter. Settings.kt:540: activation mode defaults to Automatic. Settings.kt:544-546: romanization defaults.
- shared/src/commonMain/kotlin/com/metrolist/shared/api/lyrics/LyricsTranslationClient.kt:126-135: keyless DeepL and Google paths
- shared/src/commonMain/kotlin/com/metrolist/shared/repository/LyricsRepository.kt:940-964: Automatic mode translates on its own. Manual mode without forceAiTranslation returns null.
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/PlayerViewModel.kt:1567-1577: setManualLyricsTranslation, with no caller under turtle/
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/LyricsState.kt:576-586: the desktop setManualLyricsTranslation
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:590-616: SurfaceHeader and ShellLyricsFor have no translation control
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellLyrics.kt:159-196, 431-436: the main line is always the entry text
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/lyrics/Lines.kt:304-307, 640-648, 834: upstream's renderer honours the display settings
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:225-228: Shell keeps the translation and romanization pages
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/LyricsSettingsRegistration.kt:311-323, 473-495: the activation choice and the romanization display choices
- turtle/AGENTS.md:53: anything sent off the device is opt-in
- turtle/docs/specs/2026-11-26-spotify-audit/audit/player-queue.md:26, :112: the prior audit flagged the missing control
- https://www.apple.com/newsroom/2025/06/apple-services-deliver-powerful-features-and-intelligent-updates-to-users-this-fall/
- https://www.musicbusinessworldwide.com/apple-music-to-expand-lyrics-translation-upgrade-automix-and-lossless-audio-this-fall/

**User impact.** A listener to K-pop, J-pop, Latin or Arabic music has to find a settings page before any translation appears. In Manual mode, translation never appears. A listener who asked for romanization as the main line still sees the original script.

**Fix.** Add a Translate chip to SurfaceHeader and the desktop lyrics panel, plus a Pronounce chip when the line is in a non-Latin script. On phones, the chip calls `slot.viewModel.setManualLyricsTranslation(true)` from rememberPhoneServices (ShellPlayer.kt:878). On desktop, it calls `LyricsState.setManualLyricsTranslation` through a new DesktopPlayerExtras lambda. Setting the field directly would not start a new fetch. The first tap shows a one-time opt-in. If no key is set, the chip switches the provider to Google Translate and the target language to the device language. In lineModel, swap the main line and the sub-line when romanize-as-main is on, and honour show-original and show-translations.
- Effort: M
- Hook lines: about 1, for the desktop Main.kt:991 line plus a TurtleUiSlots parameter

### research-apple-music-03 · medium · The player can't hand playback to your own phone or computer

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** Android: UPSTREAM-HIDDEN. Desktop: UPSTREAM-OK but hard to find from Shell.
- **Reach:** listeners with Turtle on two devices on the same LAN. Device Connect is off by default and must be enabled and paired on both devices.
- **Verification:** corrected. Original: high, with common reach.
  - Code verifier (rated medium): on desktop, the "D" key and the Stage layout still open upstream's working picker, and Device Connect is off by default.
  - Reach verifier (rated high): moving playback between your own devices is Spotify Connect's core path, and Shell's own UI offers no way to start it.
  - Final severity is medium. This is a discoverability gap for an opt-in feature.

**Claim (corrected).** Shell's Devices sheet and desktop DEVICES panel list only this device and Cast devices. On Android, nothing can start a handoff. Upstream's transfer picker lives only in upstream's PlayerScreen, which hook #26 replaces. The Integrations page can enable, pair and forget, but it cannot transfer. On desktop, Shell never calls hook #28's onToggleDevices. Upstream's side sheet can still be opened with the undocumented "D" key, or from the non-default Stage layout's title bar. A device can still receive a handoff once Device Connect is on. Press coverage lists clumsy device switching as an Apple Music weakness.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:478-512: lists Cast devices only
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:635-636: the DEVICES panel renders ShellDevices
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/Player.kt:552: hook #28 passes onToggleDevices
- git grep onToggleDevices: only TurtleUiSlots.kt:188 and the test file ShellFakes.kt:291
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/input/DesktopShortcuts.kt:462-463: the "D" key opens the panel
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/layouts/AppLayouts.kt:640-653: the side sheet is still hosted under Shell
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/DeviceConnectSideSheet.kt:203-214: onTransferTo
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/TopBar.kt:639-642: the Devices button exists only in the Stage layout
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerScreen.kt:474, 2434-2438: hook #26, and upstream's sheet host
- androidApp/src/main/kotlin/com/metrolist/android/ui/screens/DeviceConnectSheet.kt:85-100
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/DeviceConnectSettings.kt:31-43: no transfer
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:675: deviceConnectEnabled defaults to false
- turtle/docs/specs/2026-11-26-spotify-audit/audit/inherited-playback.md:72-76: raised before, still open
- https://www.bgr.com/2257028/why-users-ditch-apple-music/ (not checked by a verifier)

**User impact.** A listener who starts a song on the laptop and wants it on the phone, or the other way round, has to start it again by hand. Turtle already has the code to make this one tap.

**Fix.** On desktop, add a "Your devices" row to ShellDevices that calls `DesktopPlayerBarSlot.onToggleDevices`. That needs 0 hook lines and is size S. On Android, add a nullable `openDeviceConnect` slot and set it where Shell is installed (about 1 hook line). Better still, list peers inline above the Cast devices, with an Enable row when Device Connect is off.
- Effort: M
- Hook lines: 1

### research-apple-music-04 · medium · No year-in-review or monthly recap during Replay and Wrapped season

- **Platforms:** android, desktop. iOS still runs upstream's screen.
- **State:** TURTLE. This is partly a regression caused by the hook #72 takeover.
- **Reach:** every Android and desktop listener who opens Listening.
- **Verification:** corrected. Original severity medium kept. Code verifier: the cited lines are accurate, but upstream's replaced statistics screen already had a calendar mode, custom dates and share-as-image, so Shell removed them.

**Claim (corrected).** Shell's Listening page replaces upstream's statistics screen through hook #72. It offers only rolling windows (7, 28, 182 and 365 days, and all time), and only Play and Shuffle on top songs. It has no calendar month or year, no custom date range, no save-as-playlist, no share card and no year-end story. Upstream's replaced screen had a calendar mode, custom dates and share-as-image. HOOKS.md:95 says share was "not carried over yet". Apple Replay is native in iOS 26 and has monthly playlists. Spotify Wrapped dominates December, and today is 30 November.

**Evidence**
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningStats.kt:7-25: rolling windows only
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:597-604: Play, Shuffle and Show all only
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/StatisticsScreen.kt:231: the slot takeover
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/StatisticsScreen.kt:512-560: upstream's calendar mode and date picker
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/StatisticsScreen.kt:236-240, 429-440: upstream's share dialog and button
- turtle/HOOKS.md:95
- https://9to5mac.com/2025/06/12/ios-26-makes-apple-music-replay-fully-native-inside-the-app/
- https://www.macrumors.com/2025/12/02/apple-music-replay-2025-fully-available/
- https://bgr.com/tech/apple-music-monthly-replay-2025-is-now-available

**User impact.** In December, friends share their Wrapped or Replay. Turtle users have numbers but nothing to keep or show, even though Turtle knows more (skips, finished plays, habits) than either rival shows.

**Fix.** Add calendar windows to ListeningStats (this month, a named month, this year). In ShellListening, add a "Save as playlist" chip, a "Your 2026" story of 5 or 6 cards, and a share card rendered to an image. Reuse upstream's calendar mode and share dialog pattern. Keep everything on the device.
- Effort: M
- Hook lines: 0

### research-apple-music-05 · medium · No beat-aware transitions (AutoMix, Smart Reorder)

- **Platforms:** all
- **State:** UPSTREAM-OK. Upstream has a fixed crossfade.
- **Reach:** every listener at every song change.
- **Verification:** confirmed. Code verifier: the crossfade defaults and the fixed-duration fade check out, nothing computes tempo or key, and crossfade is reachable in Shell's playback settings.

**Claim.** Apple's AutoMix time-stretches and beat-matches between songs. Spotify's Mix and Smart Reorder (February 2026) order and blend playlists by BPM and key. Turtle has upstream's fixed-duration crossfade, which is off by default and has a gapless exception. Nothing computes tempo, key or energy. The taste engine's SoundVectors (tempo, key) has no implementation.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:446-448
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/DesktopQueueTransitions.kt:191-192
- androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidQueueTransitions.kt:135-158
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TrackRepresentation.kt:14-17, 49
- turtle/engines/taste/src/commonTest/kotlin/app/turtleplayer/taste/EmbeddingStoreTest.kt:71: the only SoundVectors implementation, a test stub
- https://www.apple.com/newsroom/2025/06/apple-services-deliver-powerful-features-and-intelligent-updates-to-users-this-fall/
- https://newsroom.spotify.com/2026-02-25/smart-reorder-playlist-mixing/
- https://support.apple.com/guide/iphone/play-lossless-audio-iph14e213417/ios: AutoMix is disabled with Hi-Res Lossless

**User impact.** Songs, and above all the Infinity Mix, change with a hard cut or a fixed fade that ignores the music.

**Fix.** Do this in stages.
1. Outro-aware crossfade: during #15's whole-file background fetch, decode a mono envelope and store fade points per videoId in turtle.db. Each transition scheduler needs about 2 lines to read them.
2. Estimate tempo from the same envelope and fill SoundVectors.
3. Let the Infinity Mix order its queue head by tempo and key closeness.

- Effort: L
- Hook lines: 4

### research-apple-music-06 · medium · Typed mix descriptions never start a mix

- **Platforms:** all
- **State:** MISSING in the UI. The engine feature exists but the bridge drops its result.
- **Reach:** any listener who types a mood or activity phrase into search, or who wants to describe a mix.
- **Verification:** corrected. Original severity medium kept. Code verifier: "nothing accepts free text" is wrong. The search engine already parses mood queries into a MixSeed, and TurtleSearch.kt:85 discards it.

**Claim (corrected).** The Infinity sheet takes only genre and mood chips plus the Steer dial. Turtle's search engine already parses free-text mood and activity queries into a MixSeed (Intent.MOOD, with an English-only MoodLexicon). TurtleSearch.kt:85 discards that generated-mix top result, and no UI uses it, so typed descriptions never start a mix. Apple's Playlist Playground is US-only, and Spotify's Prompted Playlist is English-only.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellInfinity.kt:324-379, 407-419: chips only
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/QueryParser.kt:20-21: Intent.MOOD is "answered with a generated mix"
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/QueryParser.kt:270-299: the English MoodLexicon
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/ResultMerger.kt:138-139: MixResult is the top result for MOOD
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/SearchResults.kt:104-112
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:81-86: maps the mix to null
- https://routenote.com/blog/apple-music-gains-concert-discovery-and-playlist-playground/
- https://bgr.com/2179163/best-features-added-spotify-2026

**User impact.** "Rainy Sunday jazz" typed into search returns upstream's results, not a mix. Rivals limit this feature to English or the US.

**Fix.** Show the MixResult in Shell search as a "Start this mix" card. Map its MoodTerms to Infinity genre ids, start the Infinity Mix, and echo the chips it selected. Optionally reuse the parser in a text box in the Infinity sheet. Localize the lexicon. No LLM and no network.
- Effort: S-M
- Hook lines: 0

### research-apple-music-07 · medium · Lyrics can't be shared as a card or fixed when they're wrong

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** UPSTREAM-HIDDEN
- **Reach:** Android and desktop listeners on Shell's lyrics view, whenever the lyrics are wrong or they want to share a line.
- **Verification:** corrected. Original: 1 hook line, calling renderLyricsImage. Code verifier: renderLyricsImage is `internal` to `:shared`, so the fix must call the public LyricsShareDialog and LyricsMenu instead, at about 2-3 hook lines.

**Claim (corrected).** Shell's lyrics are tap-to-seek only, with no line selection or share. SurfaceHeader has an empty spacer where an overflow menu would go. So upstream's public LyricsMenu (pick a provider, search, edit) and LyricsShareDialog cannot be reached from Shell. Apple and Spotify both let listeners share lyric lines.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellLyrics.kt:354, 414: onClick only
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:591-600: SurfaceHeader ends with Spacer(48.dp)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:428-456: the More sheet has no lyrics actions
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/menu/LyricsMenu.kt:74-110: public
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/lyrics/LyricsImageRenderer.kt:44, 51: internal
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/lyrics/LyricsShareDialog.kt:110: public
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/lyrics/LyricsSelectionState.kt:14-26
- androidApp/src/main/kotlin/com/metrolist/android/ui/player/AndroidPlayerPlatform.kt:372: the LyricsMenu override

**User impact.** A listener can't post the line that moved them. When the lyrics belong to the wrong song, which is common with YouTube titles, there is no way to fix them.

**Fix.** Add a long-press in SyncedLine that enters selection mode and opens LyricsShareDialog. Add a lyrics overflow menu in SurfaceHeader with "Wrong lyrics?". On Android it opens LyricsMenu through PlayerPlatform. On desktop it uses a DesktopPlayerExtras lambda.
- Effort: M
- Hook lines: about 2-3

### research-apple-music-08 · medium · Now Playing is one column on tablets and in landscape

- **Platforms:** android, android-tablet
- **State:** TURTLE
- **Reach:** Android tablets, unfolded foldables and phones in landscape, every time Now Playing is open.
- **Verification:** confirmed. Code verifier: the player is a single Column with no width check, Android tablets keep the phone player, and ShellDesktop's side panel shows that the proposed reuse is plausible.

**Claim.** The phone player is a single Column whose artwork shrinks to fit. Lyrics and queue take over the whole screen. Tablets get a navigation rail but the same one-column player. iOS 27 added landscape Now Playing with lyrics beside the artwork.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:522-548
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:934-967
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellNavigation.kt:89-94, 278-296
- https://9to5mac.com/2026/09/18/apple-music-in-ios-27-five-new-features-iphone/

**User impact.** On a tablet, a foldable or a docked phone, the player wastes half the screen. You can't see lyrics and controls at the same time.

**Fix.** Wrap the player in BoxWithConstraints. When it is at least 600dp wide and wider than it is tall, lay out a Row with a persistent Lyrics, Queue and Steer pane, reusing ShellLyricsFor and ShellQueueList. Add a screenshot test at 1280x800.
- Effort: M
- Hook lines: 0

### research-apple-music-09 · low · No concerts or tour dates for artists you love

- **Platforms:** all
- **State:** MISSING
- **Reach:** every listener lacks the feature. It touches no existing flow.
- **Verification:** corrected. Original: medium. Code verifier: MISSING is confirmed. This is a non-core feature that needs a licensed third-party API and an opt-in off-device lookup, so it rates low.

**Claim (corrected).** Neither Turtle nor upstream has any concert or tour-date data. Apple added Concerts in iOS 26.4, and Spotify has Live Events and, since May 2026, Reserved tickets. Building this needs an opt-in lookup that sends artist names and a city off the device, plus a licensed events API.

**Evidence**
- git grep concert|bandsintown|songkick|ticketmaster|tourdate|setlist: only an unrelated flag at shared/src/jvmSharedMain/kotlin/com/metrolist/shared/api/artwork/DirectCanvasProvider.kt:165
- https://routenote.com/blog/apple-music-gains-concert-discovery-and-playlist-playground/
- https://9to5mac.com/2026/05/21/spotify-building-ai-powered-tool-that-will-let-subscribers-make-music-covers-and-remixes/

**User impact.** Fans learn that their favourite artist played nearby only after the show.

**Fix.** Add an opt-in "Shows near you" setting. Fetch events for the top artists by affinity in `:turtle-bridge` and cache them for a day in turtle.db. Show an "On tour" row on ShellArtist and a Home shelf. Check the provider's terms first.
- Effort: L
- Hook lines: 0

### research-apple-music-10 · low · The desktop mini player lost its button on Windows and Linux

- **Platforms:** windows, linux
- **State:** UPSTREAM-HIDDEN
- **Reach:** Windows and Linux listeners on Shell who want the floating mini player. The tray menu is the only way in.
- **Verification:** confirmed. Code verifier: every cited line checks out. The new control should be a plain GlyphButton, because PanelButton is tied to a DesktopPanel value.

**Claim.** Shell replaces upstream's desktop bar, and the slot it receives has no mini-player callback. On macOS, Cmd-Shift-M and the menu bar still work. On Windows and Linux, only the tray menu opens the mini player. Apple Music has a mini player on Mac and Windows.

**Evidence**
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/Player.kt:552, 1118-1119
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:184-200
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:822-825, 993
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:1379-1380: the menu bar exists only on macOS
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/DesktopMenuBar.kt:705-709
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/input/DesktopShortcuts.kt:487-494: M is mute
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/ComposeTrayManager.kt:249, 303

**User impact.** Windows and Linux users who want a small always-visible player while they work can't find it.

**Fix.** Add `onToggleMiniplayer` and `isMiniplayerOn` to DesktopPlayerBarSlot. Pass them by amending the existing hook #28 line. Add a GlyphButton that turns lime while the mini player is on, next to Devices in Shell's desktop bar.
- Effort: S
- Hook lines: 0

### research-apple-music-11 · low · No music quiz built from your own history

- **Platforms:** all
- **State:** MISSING (the quiz). The sing-along lyric display is TURTLE and already exists.
- **Reach:** edge-case. No path is broken. It is an optional feature that does not exist yet.
- **Verification:** corrected. Original: "no sing mode". Code verifier: the quiz is missing, but Shell already paints a word-by-word karaoke sweep. Only vocal reduction, which needs source separation, is absent. The web claims about Music Quiz fall after the verifier's knowledge cutoff.

**Claim (corrected).** Turtle has no quiz or trivia game built from listening history. Shell's lyrics view already provides the visual half of a sing-along mode. What is missing is an adjustable vocal level like Apple Music Sing's slider. Spotify's Music Quiz (October 2026) is limited to Premium subscribers, ages 18 and up, and 11 countries.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellLyrics.kt:438-459: the word-synced karaoke sweep
- git grep quiz|trivia: no game code
- git grep vocalRemov|karaokeMode|centerChannel|vocalReduc: no hits
- https://www.androidauthority.com/spotify-music-quiz-us-uk-rollout-3719658/
- https://support.apple.com/en-vn/105076

**User impact.** This is a delight feature with no core impact. It gives people a reason to share and come back.

**Fix.** Add an on-device "How well do you know ...?" card on ShellArtist for artists with 20 or more listens. Rounds: which song came first, finish the line, and your most-finished song. End with a shareable score card. Skip vocal removal.
- Effort: M
- Hook lines: 0

## Strengths

- Word-synced lyrics with a karaoke sweep painted in the draw phase, plus romanized and translated sub-lines and background vocals (ShellLyrics.kt:136-196, 431-460). This matches Apple's time-synced lyrics.
- The Steer dial shows its blend as a percentage, and "Up next re-mixed" appears when you change it (ShellPlayer.kt:632-672). It answers the 2026 press complaint that Apple Music offers no manual control over its algorithm.
- The Listening page is built from on-device history: time listened, streak, new artists, finished, skipped and repeated plays, and bars by hour and by weekday (ShellListening.kt:179-240, 566-602). Apple Replay never shows skips or finished plays.
- Crossfade with a gapless exception runs on Android and desktop (Settings.kt:446-448; DesktopQueueTransitions.kt:191; AndroidQueueTransitions.kt:139-152). It is reachable on Shell's Playback page, and the EQ and loudness normalization stay too (ShellSettingsTurtle.kt:219-236).
- Upstream already ships keyless Google Translate and DeepL lyrics translation and a per-language romanizer (LyricsTranslationClient.kt:120-135, 788, 834, 869; Settings.kt:544-553). The hard part of one-tap translation is done.
- Upstream Device Connect (about 28 files under shared/.../deviceconnect/) already hands playback between Turtle installs on a LAN. Desktop's hook #28 already passes Shell the callback that opens it (Player.kt:552).
- Linux is a first-class desktop target (flatpak/, aur/, MPRIS at SystemMediaManager.kt:51). Apple has no Linux Music app.
- Casting from Shell's Devices sheet (ShellPlayerSheets.kt:478-512), Android widgets including song recognition, voice play-from-search (AndroidManifest.xml:124), and Android Auto (AutomotiveMediaLibrary.kt).

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| spotify/*.md and spotify/sp-gating.md (research files) | changed | These files' 2026 claims still hold. They miss Smart Reorder (25 Feb), Music Quiz (6 Oct), Reserved tickets and the remix add-on (21 May), New Music Friday editor videos (12 Jun), Fitness with Peloton (27 Apr), narrated magazine articles (26 May) and Verified podcasts (19 May). |
| audit/player-queue.md [MINOR] Lyrics failures and translation state are invisible; Manual translation can never be triggered | still-open | Turtle still never calls setManualLyricsTranslation (PlayerViewModel.kt:1567), and Shell's lyrics view has no controls. New since then: Shell ignores lyricsRomanizeAsMain and lyricsShowOriginalLyrics. This audit rates it medium (finding 02). |
| audit/inherited-playback.md [MAJOR] Playback cannot be handed to another device from the player | still-open | ShellDevices still lists only Cast devices. Shell still never calls onToggleDevices, although hook #28 wires it (Player.kt:552). The desktop fix needs zero hook lines (finding 03). |
| audit/release-ops.md UPSTREAM-HIDDEN iOS client as a Turtle target | still-open | turtle/ui, the bridge and the engines still have no iOS targets. The App Store is not a blocker on the owner's sideload route. The hook cost is the real constraint (finding 01). |
| audit/library-offline.md MISSING local files; playlist folders; collaborative playlists; library pins | still-open | There is still no MediaStore scan and no folder or collaborative code. Shell's pins are still limited to auto-playlists (ShellLibrary.kt:418). Apple's iOS 26 folders and pins widen the gap. This audit did not file these again. |

## Refuted

None. No finding in this area was refuted.
