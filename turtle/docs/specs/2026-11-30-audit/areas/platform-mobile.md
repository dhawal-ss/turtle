# iOS, iPadOS and Android form factors

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

No iOS or iPad build of Turtle exists today, and Turtle publishes no iOS artifact. The only iOS app in the repo is upstream Metrolist. The Xcode build phase builds only `:shared`'s framework (project.pbxproj:157). MetrolistPlatform starts Koin without any Turtle module. turtle-ui, turtle-bridge and the engines declare no iOS targets. Anyone who builds iosApp gets no Shell, no event log and no Infinity or Steer. Listen Together stays under upstream's own setting, and the app keeps Metrolist's bundle id, update feed and Sentry DSN. Sentry only runs if the listener opts in.

Upstream's iOS app works well for basic listening. It has AVPlayer playback with the audio background mode, interruption and route-change handling, lock-screen Now Playing with artwork, remote transport commands, downloads and sign-in. It has no CarPlay. Its downloads stop once the app is backgrounded. It disables ±skip on the lock screen, and it has no Siri content requests, widgets or iPad keyboard shortcuts.

Porting is mostly plumbing, not a rewrite. Turtle's commonMain code uses no JVM-only APIs. Every shared symbol it imports lives in shared commonMain, and the shared MobileApp already calls the composables Turtle hooks. Two Shell crash points must be fixed first. rememberNavPosition requires LocalNavigator, which iOS never provides. Mix saving needs LocalPlayerPlatform outside the player sheet. The port needs about 8 upstream hook lines, and only 3 remain in the budget.

The App Store rules out a YouTube download client under guideline 5.2.3. The owner has already accepted this and chosen a sideloaded IPA. Upstream already builds the IPA and an AltStore/SideStore source on every release tag. What is missing is a written record of that decision and its limits in turtle/docs/release.md. Sideloading also rules out the CarPlay entitlement for most listeners.

On Android, Shell handles phones in portrait well, but its Now Playing is a single portrait column. On a landscape phone, for example in a car mount, the artwork collapses and the Steer dial is squeezed or cut off. On tablets the transport row stretches across the screen. The tablet rail ignores the status-bar inset, and the desktop three-panel layout never reaches large Android screens. Android Auto's browse tree and search, the notification buttons, the widgets and Wear still show upstream Metrolist behaviour. Car autoplay radio is still Turtle-ranked. Several OS surfaces still say "Metrolist". The prior system-bar blocker is still open, and a zero-hook fix exists.

## Findings

### platform-mobile-01 · critical · Turtle has no iOS or iPadOS build, and a naive port would crash on first frame

- **Platforms:** ios, ipados
- **State:** MISSING
- **Reach:** No listener today, since Turtle ships no iOS artifact. It blocks every future iPhone and iPad listener, because iOS is a declared target. The Navigator crash appears only once someone wires Shell into iOS without changing it.
- **Verification:** corrected. Code verifier (confirmed): every cited line says what the auditor claims, and :shared cannot load turtle-ui or turtle-bridge back because both depend on it. Reach verifier (corrected): no iOS Turtle build is distributed, so reach is a ship blocker rather than every listener, and the Sentry DSN is opt-in because sentryEnabled defaults to false.
- **Claim:** Turtle has no iOS or iPadOS build. The Xcode project embeds only `:shared`, iOS Koin startup never loads a Turtle module, and turtle-ui, turtle-bridge and the engines declare no iOS targets. `:shared` cannot depend on turtle-ui, because turtle-ui depends on `:shared`, so the Android and desktop wiring pattern has no iOS equivalent. Turtle's release workflow builds no IPA. Porting Shell as it stands would crash. rememberNavPosition() reads LocalNavigator, whose default throws "No Navigator provided", and iOS MobileApp never provides it. Mix saving reads LocalPlayerPlatform, which iOS provides only inside the player sheet. The iOS mini player has no slot, and iOS radio is never ranked by Turtle. Before any IPA ships, the upstream identity must be swapped: bundle id, PRODUCT_NAME, display name, Sentry DSN (used only on opt-in) and the GitHub update feed. *Original:* rated reach as every listener and treated Metrolist crash reporting as always on.
- **Evidence:**
  - iosApp/iosApp.xcodeproj/project.pbxproj:157
  - shared/build.gradle.kts:291-302
  - shared/src/iosMain/kotlin/com/metrolist/shared/MetrolistPlatform.kt:35-43 (compare androidApp App.kt:249, desktopApp Main.kt:988)
  - turtle/ui/build.gradle.kts:17,27,45; turtle/bridge/build.gradle.kts:17,27,46
  - turtle/engines/build.gradle.kts:17-18
  - turtle/bridge/src/commonMain/.../TurtleModule.kt:62,720; CrashResume.kt:89,92; DriveLog.kt:94,97
  - turtle/ui/src/commonMain/.../ShellBrowse.kt:143-147; ShellNavigation.kt:106, :282
  - shared/src/commonMain/.../ui/navigation/NavigationState.kt:249
  - shared/src/commonMain/.../ui/mobile/MobileApp.kt:802-805, :814, :2037-2041, :2076
  - turtle/ui/src/commonMain/.../ShellMixDetails.kt:139-145; shared/.../ui/player/PlayerPlatform.kt:164
  - shared/src/iosMain/.../playback/IosPlaybackController.kt:1378-1384
  - iosApp/Configuration/Config.xcconfig:6-7; Info.plist:7-8; iosApp.swift:30, :92; shared/.../settings/Settings.kt:612
  - shared/.../update/LatestRelease.kt:8; shared/src/iosMain/.../update/IosUpdateNotice.kt:50
  - .github/workflows/turtle-release.yml:184-185, :278-279; .github/workflows/build-ios.yml:3-4
  - turtle/HOOKS.md:7,22
- **User impact:** An iPhone or iPad user cannot get Turtle. Two of the six target platforms cannot ship.
- **Fix:** Add iosArm64 and iosSimulatorArm64 targets to the engines, bridge and turtle-ui. Add bridge iosMain actuals (bundled SQLite driver, no-op signals, no drive log, no crash resume). Make turtle-ui produce the "Shared" framework, exporting `:shared`, and add TurtleIos.start() to load turtleAppModule and attach the player observer. In Shell, stop requiring LocalNavigator (carry the route position on NavigationSlot inside hook #27's line) and give mix saving and the mini player a platform-neutral playlist adder. Hooks: the pbxproj task, a TurtleIos.start() call in iosApp.swift, the shared MiniPlayer slot, an iOS radio seam, and identity lines in Config.xcconfig, Info.plist and LatestRelease.kt. Add a macos-latest job to turtle-release.yml.
  - Effort: L
  - Hook lines: 8 (only 3 remain under 90; the owner must raise the budget or accept fewer identity lines)

### platform-mobile-03 · high · Android status-bar and gesture-bar icons go dark over Shell's dark ground whenever the phone is in light theme

- **Platforms:** android, android-tablet
- **State:** TURTLE
- **Reach:** Every Android phone or tablet in light system theme while themeMode is still AUTO, which is the default on every fresh install. It shows on every Shell screen, and Shell offers no in-app control.
- **Verification:** corrected. Code verifier: the Android core holds, but androidApp's MetrolistTheme never reads TurtleUiSlots.colorScheme, so the CommonTheme part applies to desktop only. Reach verifier: the light window background shows only where Compose paints nothing, and the cold-start white splash comes from colors.xml:3, which themeMode does not control.
- **Claim:** Shell is dark-only, but Android's root theme follows upstream's themeMode, which defaults to AUTO. In light system theme, Theme.kt:66 and :70-71 draw dark status-bar and gesture-bar icons over Shell's dark ground on Home, Search, Library and Now Playing. Theme.kt:128-131 sets the window background to upstream's light surface. Shell hides the theme-mode control. The TurtleUiSlots.colorScheme null path (TurtleUi.kt:34) affects desktop only, where desktopApp passes the same AUTO value into CommonTheme. *Original:* also claimed CommonTheme pages on Android used the light scheme and that screens flash white.
- **Evidence:**
  - androidApp/src/main/kotlin/com/metrolist/android/ui/theme/Theme.kt:66-73, :128-131
  - androidApp/src/main/kotlin/com/metrolist/android/ui/MetrolistApp.kt:426-427, :465, :477
  - shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:323, :1321-1326
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/theme/ShellTheme.kt:136-139, :168
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:197
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:34
  - shared/src/commonMain/kotlin/com/metrolist/shared/ui/theme/CommonTheme.kt:91; desktopApp/.../ui/theme/Theme.kt:85-92
  - turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleDefaults.kt:15-23; TurtleRuntime.kt:130
  - androidApp/src/main/res/values/colors.xml:3; androidApp/src/main/kotlin/com/metrolist/android/MainActivity.kt:196-201
- **User impact:** On any phone in light theme, the clock, battery and gesture pill are close to invisible over Turtle.
- **Fix:** Add a once-only TurtleDefaults entry, default_dark_theme_v1, that sets Settings.shared.themeMode = ThemeMode.DARK. Bars, window background and desktop CommonTheme then resolve dark. It applies asynchronously, so the first frame of the first launch can still be light. A dark splash needs 1 upstream resource line in colors.xml:3.
  - Effort: S
  - Hook lines: 0 (1 more for the splash)

### platform-mobile-04 · high · Shell's Now Playing is one portrait column: a landscape phone loses its artwork and Steer dial, and tablets stretch the controls

- **Platforms:** android, android-tablet
- **State:** TURTLE
- **Reach:** Android phones with auto-rotate on, or in a landscape mount without Android Auto, whenever Now Playing is open. Android tablets and unfolded foldables in any orientation get stretched controls. Not iOS, iPadOS or desktop.
- **Verification:** corrected. Code verifier: the structure is as claimed, but iPadOS is wrong because turtle-ui has no iOS target, and the mechanism is squeezing in measure order rather than simple bottom clipping. Reach verifier: the rows down to Devices/Lyrics/Queue fit on typical phones, so only the Steer dial is lost there, and tablet stretching is a medium polish gap.
- **Claim:** On Android only, ShellNowPlaying (ShellPlayer.kt:523-608) is a single non-scrolling fillMaxSize Column. Its fixed children total roughly 404-440dp, and only the artwork Box has weight(1f). On a landscape phone, the artwork gets zero height and the SteerCard is squeezed and clipped by its own clip. The Devices/Lyrics/Queue row is cut only in very short windows such as split screen. The comment at :540-541 says landscape keeps every control, which is false. Hook #26 bypasses upstream's landscape layout, so this is a regression from upstream. On tablets the transport row spans the full width with SpaceBetween, while only the artwork is capped at 480dp. *Original:* listed iPadOS and said the lower controls including Devices were clipped.
- **Evidence:**
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:523-526, :540-542, :550, :577-607, :585, :230, :277, :638-680
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:31
  - shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerScreen.kt:474, :487, :866-871
  - androidApp/src/main/AndroidManifest.xml:102-108
  - androidApp/src/main/kotlin/com/metrolist/android/ui/player/AndroidPlayerPlatform.kt:193-202
  - androidApp/src/main/kotlin/com/metrolist/android/MainActivity.kt:196
  - turtle/ui/build.gradle.kts:17,27
- **User impact:** A phone in a landscape car mount shows Now Playing with no artwork and a cut-off Steer dial. On a tablet, the controls sit far apart at the screen edges.
- **Fix:** Wrap the ShellNowPlaying body in BoxWithConstraints. For short landscape windows, use a Row with a height-bounded square artwork and a scrolling control column. At >= 600dp width, cap the control column at about 560dp and centre it. Plain verticalScroll cannot wrap a Column that has a weight(1f) child, so the scrolling path needs a measured art size. Add shot tests at 800x360 and 1280x800 dp.
  - Effort: M
  - Hook lines: 0

### platform-mobile-05 · medium · Android Auto's browse tree and search are still upstream Metrolist: raw YouTube home, no Infinity entry

- **Platforms:** android-auto
- **State:** UPSTREAM-OK
- **Reach:** Only Android listeners who use Android Auto or Automotive OS and start music from the car's browse tree or by voice. Radio and autoplay in the car are still Turtle-ranked and filter hidden items.
- **Verification:** corrected. Code verifier (kept high): the core holds, but car autoplay radio still runs through TurtleBridge.rankRadio, and hidden songs reappearing in search also happens in phone search. Reach verifier (medium): the online half of car search is YouTube's own typo-tolerant search, and Android Auto shows the manifest label "Turtle", so the stale root title is nearly invisible.
- **Claim:** AutomotiveMediaLibrary has no Turtle hook. The car offers no way to start the Infinity Mix or a Turtle mix: the root holds pinned playlists, Home, History, Liked and a Library folder. The car's Home folder is YouTube's raw home feed, filtered only by BlockedContent. Songs and artists hidden with Not interested on Shell Home can therefore appear in the car's Home folder. Car search uses a local SQL LIKE plus YouTube's SONG search, bypassing hooks #4 and #20; only the offline local half lacks Turtle's ranking. Phone search also skips HiddenSet, so that part is not car-specific. The root title is app_name ("Metrolist"), but the car header normally shows the manifest label "Turtle". *Original:* rated high, said the car had no Turtle at all, and treated search and the root title as car-specific leaks.
- **Evidence:**
  - androidApp/src/main/kotlin/com/metrolist/android/playback/AutomotiveMediaLibrary.kt:426-430, :443, :481-487, :490-536, :787-822, :1378
  - androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt:443, :2810-2824, :3298-3312
  - androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidQueueCoordinator.kt:566
  - shared/src/commonMain/kotlin/com/metrolist/shared/db/daos/SongDao.kt:500-507
  - shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeRepository.kt:1572, :1620
  - turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:493-520; TurtleSearch.kt:40-50; HomeLayout.kt:163-168
  - turtle/HOOKS.md:42
  - androidApp/build.gradle.kts:297; shared/src/commonMain/composeResources/values/strings.xml:11
- **User impact:** In the car the listener cannot start Turtle's mixes or Infinity, and the Home folder can show items they hid on the phone.
- **Fix:** Add TurtleBridge.auto in turtle/bridge with homeItems(upstream), rootFolder() and filter(songs) applying HiddenSet. Add three fully qualified lines in AutomotiveMediaLibrary.kt: wrap the Home list at :426-443, add the Infinity folder at the head of allRootChildren, and wrap filterSongs at :1378. The root title is fixed by the catalog change in platform-mobile-08.
  - Effort: S-M
  - Hook lines: 3

### platform-mobile-06 · medium · No CarPlay on iOS: an iPhone in the car gets only the generic Now Playing screen

- **Platforms:** carplay, ios
- **State:** MISSING
- **Reach:** iPhone listeners who connect to CarPlay. They can control playback from CarPlay's Now Playing and the steering wheel, but have no browse UI. Under the chosen sideload channel, a code fix would not reach them.
- **Verification:** corrected. Code verifier: the Android Auto tree is upstream code and the bridge exposes no car API to reuse, and the hook estimate is low because a new Swift file needs pbxproj entries. Reach verifier: the distribution decision is already made, and AltStore, SideStore and Sideloadly cannot carry Apple's restricted carplay-audio entitlement, so this is a platform limit rather than an actionable high.
- **Claim:** iOS has no CarPlay scene, template code or carplay-audio entitlement. iPhone drivers get CarPlay's generic Now Playing screen and steering-wheel controls through MPNowPlayingInfoCenter and MPRemoteCommandCenter, but cannot browse Home, mixes, the library or downloads. The owner has chosen sideloading, which cannot carry the entitlement; only TrollStore installs or a re-sign with an Apple-approved developer account could ship it. The Android Auto tree is upstream's, so a CarPlay layer would need a new Kotlin browse facade. Record it as a known platform gap. *Original:* rated high, said distribution was undecided, and proposed reusing bridge Android Auto calls.
- **Evidence:**
  - iosApp/Configuration/iosApp.entitlements:5-8
  - iosApp/Configuration/Info.plist:39-47
  - iosApp/iosApp.swift:35-39
  - shared/src/iosMain/kotlin/com/metrolist/shared/playback/MusicPlayer.kt:2049-2066, :2101-2102, :2127
  - androidApp/src/main/kotlin/com/metrolist/android/playback/AutomotiveMediaLibrary.kt:64
  - README.md:95-99
  - rg 'carplay|CPTemplate|CPNowPlaying|MPPlayableContent' over the repo: no iOS code
- **User impact:** Drivers with CarPlay can only control what is already playing; they cannot browse from the car screen.
- **Fix:** Document as a known gap of the sideload channel. If pursued with an approved entitlement: add a CarPlay scene and the entitlement, a Swift CarPlaySceneDelegate building CPTabBarTemplate lists from a new Kotlin facade, and CPNowPlayingTemplate for the player.
  - Effort: L
  - Hook lines: about 15-20 (original estimate 12)

### platform-mobile-07 · medium · Android tablets and foldables get a rail drawn under the status bar, no library sidebar and no posture awareness

- **Platforms:** android-tablet
- **State:** TURTLE
- **Reach:** Android tablets, unfolded foldables and landscape windows where upstream picks a rail, whenever Shell is enabled. Not iPadOS.
- **Verification:** corrected. Code verifier: each cited line holds, but Shell does not run on iPadOS, and Shell pages do widen past 840dp, so a tablet gets a stretched single page rather than literally the phone page.
- **Claim:** On a non-bottom-bar width, Shell's Rail Column (ShellNavigation.kt:289) has 12dp vertical padding and no status-bar inset. With edge-to-edge, no navigationHeader and only horizontal scaffold insets, the first rail item sits under the status bar, a regression against upstream's rail. The three-panel layout runs only when TurtleUiSlots.desktopLibrary is set, which only desktop does. NavigationSlot carries no pane count or posture, so Shell cannot use upstream's recommendedPaneCount, maximumPaneCount or isTabletop. *Original:* listed iPadOS and said tablets get the phone page.
- **Evidence:**
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellNavigation.kt:94, :279-300
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/theme/ShellTheme.kt:151-154
  - desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:991
  - androidApp/src/main/kotlin/com/metrolist/android/MainActivity.kt:196
  - androidApp/src/main/kotlin/com/metrolist/android/ui/MetrolistApp.kt:478, :1430-1433
  - androidApp/src/main/kotlin/com/metrolist/android/ui/Navigation.kt:188-249
  - shared/src/commonMain/kotlin/com/metrolist/shared/ui/navigation/AdaptiveNavigationScaffold.kt:228-243, :310
  - shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:167-181
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHome.kt:367
- **User impact:** On Android tablets the first rail item overlaps the status bar, and large screens waste space where Spotify shows library and Now Playing side by side.
- **Fix:** S: add `.windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical))` to the rail Column at ShellNavigation.kt:289. M: add TurtleUiSlots.tabletLibrary set by one line in MetrolistApp.kt, decouple ShellPlatform.desktop from desktopLibrary, render the sidebar and right panel at >= 1100dp, and pass pane count and isTabletop through NavigationSlot inside hook #27's line.
  - Effort: M
  - Hook lines: 1

### platform-mobile-08 · medium · Android OS surfaces still say "Metrolist": widgets, the startup notification and the Android Auto root

- **Platforms:** android, android-auto
- **State:** UPSTREAM-OK
- **Reach:** Any Android listener with a home-screen widget while nothing plays. The placeholder notification shows briefly at service start. Android Auto users may see the root title, depending on the head unit.
- **Verification:** corrected. Code verifier: generateAndroidStrings reads the raw catalog and applies no rename, but MusicService.kt:2328 feeds the widget state, not the media notification, and more strings carry the old name.
- **Claim:** generateAndroidStrings reads the raw shared catalog (androidApp/build.gradle.kts:389), not hook #44's filtered output, so every Android R.string keeps "Metrolist". Listeners see it in the idle text of all four widget layouts (including the widget state pushed from MusicService.kt:2328), the placeholder foreground notification title, and the Android Auto root title. The update channel description, the restore message, the Discord button and the crash report subject also say Metrolist. *Original:* called MusicService.kt:2328 an idle media notification.
- **Evidence:**
  - androidApp/build.gradle.kts:35-100, :387-403
  - shared/build.gradle.kts:487-497
  - shared/src/commonMain/composeResources/values/strings.xml:11, :3105
  - androidApp/src/main/res/layout/widget_music_player.xml:67, widget_compact.xml:69, widget_compact_wide.xml:68, widget_compact_square.xml:69
  - androidApp/src/main/kotlin/com/metrolist/android/widget/MetrolistWidgetManager.kt:119, :247
  - androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt:2320-2335
  - androidApp/src/main/kotlin/com/metrolist/android/playback/PlaybackServiceStart.kt:35
  - androidApp/src/main/kotlin/com/metrolist/android/playback/AutomotiveMediaLibrary.kt:481-487
- **User impact:** Widgets, the notification shade and the car screen name the wrong app.
- **Fix:** Point catalogDirectory at `:shared`'s prepareComposeResourceAliases output, with the task dependency in the same statement. Log it in HOOKS.md.
  - Effort: S
  - Hook lines: 1

### platform-mobile-09 · medium · Turtle's negative feedback cannot be given from the Android notification, the car or the watch

- **Platforms:** android, android-auto, wear
- **State:** UPSTREAM-OK
- **Reach:** Android listeners who control playback from the notification, the lock screen, Android Auto or a Wear watch's mirrored controls.
- **Verification:** corrected. Code verifier: the live button preferences also include radio and add-to-playlist, quick skips are already a weak taste signal, and the iOS half does not apply because Turtle has no iOS source set.
- **Claim:** The Media3 session's buttons are like, repeat, shuffle, start radio and add-to-playlist, plus add-to-queue for items. There is no Not interested, Less like this or Infinity thumbs-down. The notification, Android Auto and Wear therefore cannot give Turtle's negative feedback; a listener can only skip, which Turtle reads as a weaker quick-skip signal. These controls exist only in Shell's player. *Original:* also counted the iOS lock screen and said Turtle never learns.
- **Evidence:**
  - androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt:919-931, :946-952, :2112-2160
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:563-575
  - turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:493
  - turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Exploration.kt:96
  - shared/src/iosMain/kotlin/com/metrolist/shared/playback/MusicPlayer.kt:2048-2077
- **User impact:** When a bad pick plays in the car or on the lock screen, the listener can only skip, and Turtle gets only a weak signal.
- **Fix:** Add a createNotInterestedButton() CommandButton (ICON_THUMB_DOWN, SLOT_OVERFLOW) with a custom SessionCommand at MusicService.kt:931 and :950. In onCustomCommand, call a TurtleBridge.notInterested(currentSong) seam that also skips. iOS: register dislikeCommand after the port.
  - Effort: S
  - Hook lines: 3

### platform-mobile-10 · medium · iOS downloads stop as soon as the app is backgrounded without music playing

- **Platforms:** ios, ipados
- **State:** UPSTREAM-OK
- **Reach:** iOS and iPadOS listeners who start a download while nothing plays, then lock the device or switch apps.
- **Verification:** confirmed. Code verifier: the downloader uses a plain HttpClient(Darwin) with no background URLSession or beginBackgroundTask, and Info.plist declares only the audio background mode, so transfers stop while the app is suspended.
- **Claim:** The iOS downloader runs on a foreground Ktor Darwin HttpClient, with no background URLSession and no beginBackgroundTask around the queue. A download started while nothing plays halts when the app is suspended and continues only when the app runs again. Spotify and Apple Music download in the background.
- **Evidence:**
  - shared/src/iosMain/kotlin/com/metrolist/shared/storage/IosAudioDownloadManager.kt:32-34, :107-112, :210-214, :503-508
  - shared/src/iosMain/kotlin/com/metrolist/shared/playback/IosPlaybackController.kt:389, :1591
  - iosApp/Configuration/Info.plist:44-47
- **User impact:** Saving an album for a flight on iPhone requires keeping the app open on screen until it finishes.
- **Fix:** Behavior patch in IosAudioDownloadManager: move transfers to an NSURLSession background configuration with a delegate that moves the file and calls the existing completion path. As a first step, wrap each queue drain in beginBackgroundTaskWithName.
  - Effort: M
  - Hook lines: 0

### platform-mobile-11 · medium · iOS lock screen offers no ±15/30 s skip for podcasts and audiobooks

- **Platforms:** ios, ipados, carplay
- **State:** UPSTREAM-OK
- **Reach:** iOS and iPadOS listeners playing podcasts or audiobooks from the lock screen, Control Center or AirPods. CarPlay only as far as iOS mirrors Now Playing there.
- **Verification:** confirmed. Code verifier: MusicPlayer.kt:2068-2069 disables both interval skips and nothing re-enables them, but the fix needs its own spoken-word check because ShellSpoken has no iOS target.
- **Claim:** configureRemoteCommands always disables skipForwardCommand and skipBackwardCommand. Spoken-word items show only next and previous on the lock screen, Control Center, AirPods and CarPlay Now Playing. Shell's -15/+30 controls exist only in the app.
- **Evidence:**
  - shared/src/iosMain/kotlin/com/metrolist/shared/playback/MusicPlayer.kt:2066-2077, :2097-2104
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:597
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSpoken.kt:111-112, :249-251
- **User impact:** A podcast listener with the phone locked cannot jump back 15 s after missing something.
- **Fix:** Behavior patch in MusicPlayer.kt: register skipForward and skipBackward handlers that seek relative to the current position, set preferredIntervals to 30 and 15, and enable them only for spoken-word items using an iOS-side episode or podcast check. Toggle them where updateRemoteSkipAvailability runs.
  - Effort: S
  - Hook lines: 0

### platform-mobile-13 · medium · Shell's own overlays drop the predictive-back preview

- **Platforms:** android, android-tablet
- **State:** TURTLE
- **Reach:** Android 14+ listeners using gesture navigation, on every back-swipe from Browse, the lyrics and queue surfaces or a Shell bottom sheet.
- **Verification:** corrected. Code verifier: the core holds, but upstream's own player close also discards the progress and its host sheet does not enable predictiveBack, so Now Playing matches upstream rather than regressing.
- **Claim:** Shell's Browse overlay (ShellBrowse.kt:180), the player's lyrics and queue surfaces (ShellPlayer.kt:955) and ShellBottomSheet (ShellPlayerSheets.kt:563) discard the swipe progress NavigationBackHandler returns. They show no peek or shrink during the swipe and animate only after release. Upstream's equivalents, such as the queue and sleep timer sheets, do animate. The Now Playing case (ShellPlayer.kt:498) matches upstream. *Original:* treated Now Playing as falling behind upstream.
- **Evidence:**
  - androidApp/src/main/AndroidManifest.xml:76
  - shared/src/commonMain/kotlin/com/metrolist/shared/ui/navigation/NavigationBackHandler.kt:10-22
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:498, :955; ShellBrowse.kt:180; ShellPlayerSheets.kt:563
  - shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerScreen.kt:606-613
  - shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobileApp.kt:2042-2059
  - shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/BottomSheet.kt:195, :217-221, :381-382
  - shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/SheetBackHandler.kt:30-70
- **User impact:** Back feels abrupt and gives no hint of where it leads.
- **Fix:** Keep the returned progress at each call site and apply one shared Modifier.shellBackPreview(progress) in ShellComponents.kt. Reuse upstream's SheetBackEasing and applySheetBackTransform helpers rather than a new curve.
  - Effort: S
  - Hook lines: 0

### platform-mobile-02 · low · iOS can only ship as a sideloaded IPA, and that decision is not recorded

- **Platforms:** ios, ipados, carplay
- **State:** N/A
- **Reach:** No Turtle listener today, since Turtle ships no iOS build. Once iOS is in scope, every iOS listener sideloads, which the owner has already accepted.
- **Verification:** corrected. Code verifier: the IPA is not produced only on manual dispatch, since upstream's release.yml builds it on every tag and publishes an AltStore/SideStore source. Reach verifier: this is a known, accepted constraint of the chosen channel, so what remains is a documentation gap.
- **Claim:** App Store guideline 5.2.3 rules out a YouTube client with downloads, and the owner has chosen sideloading. Upstream already builds the IPA on every release tag and publishes an AltStore/SideStore source JSON. Turtle ships no iOS artifact, and release.md:191 says only that iOS is out of the pilot's scope. It does not record the sideload decision or its limits: a 7-day re-sign and 3-app limit on a free Apple ID, no in-app updates, and no CarPlay without a paid, Apple-approved entitlement. *Original:* rated critical, every listener, and said IPAs came only from manual dispatch.
- **Evidence:**
  - scripts/build_ios.sh:78-81, :105-114
  - .github/workflows/build-ios.yml:3-4
  - .github/workflows/release.yml:3-6, :223-234, :307-317
  - scripts/generate_altstore_source.py:1-40
  - .github/workflows/turtle-release.yml jobs at :147, :164, :182, :276, :337
  - turtle/docs/release.md:191
  - shared/src/iosMain/kotlin/com/metrolist/shared/storage/IosAudioDownloadManager.kt:210-214
  - README.md:95-99; docs/install/ios.md:7-18
  - https://developer.apple.com/app-store/review/guidelines/ (5.2.2, 5.2.3)
- **User impact:** iPhone users must sideload and re-sign. Without the limits written down, future iOS and CarPlay work may be scoped against the wrong channel.
- **Fix:** Replace the iOS row at turtle/docs/release.md:191 with the sideload decision and its limits. When iOS enters scope, add an ios job to turtle-release.yml that reuses reusable-ios-build.yml and a Turtle-branded generate_altstore_source invocation.
  - Effort: S
  - Hook lines: 0

### platform-mobile-12 · low · No Wear OS app or tile; the watch only mirrors the phone's media session

- **Platforms:** wear
- **State:** MISSING
- **Reach:** Listeners with a Wear OS watch who want to browse, start mixes or play offline from the wrist.
- **Verification:** corrected. Code verifier: the facts hold, but Wear OS is not among the product's target platforms, so medium is too high for an edge-case nice-to-have.
- **Claim:** There is no Wear module, Data Layer use or tile. Watch users get only the system media controls mirroring the phone's exported MediaLibraryService session. *Original:* rated medium.
- **Evidence:**
  - settings.gradle.kts:62-74
  - rg -il 'wearable|androidx.wear|wear-tiles|gms.wearable' over *.kt, *.kts, *.xml, *.toml: no matches
  - androidApp/src/main/AndroidManifest.xml:464-473
- **User impact:** Runners and gym users cannot start a Turtle mix from the wrist or play downloads without the phone.
- **Fix:** Phase 1 (M): a tile and complication in a new turtle/wear module that launches a shelf on the phone through the Data Layer and a MediaController. Phase 2 (XL): a standalone Wear app with downloads.
  - Effort: XL
  - Hook lines: 1

### platform-mobile-14 · low · Android's per-app language settings page does not list Turtle

- **Platforms:** android
- **State:** UPSTREAM-OK
- **Reach:** Android 13+ listeners who open Settings > Apps > Turtle > Language.
- **Verification:** confirmed. Code verifier: the manifest has no localeConfig and the build generates none, while AppLocale.kt sets applicationLocales from the in-app setting that Shell keeps on its Content page.
- **Claim:** Upstream sets LocaleManager.applicationLocales from its in-app picker, but the manifest has no android:localeConfig and the build does not generate one, so the system per-app language page shows nothing. Shell's own strings are English-only, so a language choice changes only upstream-drawn screens.
- **Evidence:**
  - androidApp/src/main/AndroidManifest.xml:66-79
  - androidApp/build.gradle.kts:240-266, :388-407
  - androidApp/src/main/kotlin/com/metrolist/android/locale/AppLocale.kt:54-57
  - turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:570
- **User impact:** Listeners who manage languages per app in system settings cannot find Turtle there.
- **Fix:** Set `androidResources { generateLocaleConfig = true }` in androidApp/build.gradle.kts and add res/resources.properties with `unqualifiedResLocale=en-US`. Verify with a build that the generated values-* folders are included.
  - Effort: S
  - Hook lines: 1

### platform-mobile-15 · low · iPad and iPhone lack platform integrations: one window, no keyboard shortcuts, no Siri content requests, no widgets

- **Platforms:** ipados, ios
- **State:** MISSING
- **Reach:** iPad listeners with a hardware keyboard, listeners who want a second Turtle window, and iOS listeners who try Siri content requests or look for widgets or Live Activities.
- **Verification:** corrected. Code verifier: single-scene apps still multitask beside other apps, Siri transport control already works through remote commands, and a SwiftUI WindowGroup app needs no scene-delegate conversion.
- **Claim:** Turtle can open only one window of itself on iPad, though it does take part in Split View, Slide Over and Stage Manager beside other apps. There is no app-level hardware-keyboard shortcut layer. Media keys and Siri transport commands work through MPRemoteCommandCenter. Siri and App Intents content requests, WidgetKit and Live Activities are missing. Shell does not run on iOS at all. *Original:* implied no Split View or Stage Manager, counted Siri control as missing, and proposed a scene-delegate conversion.
- **Evidence:**
  - iosApp/Configuration/Info.plist:39-43, :48-59
  - iosApp/Configuration/Config.xcconfig:17
  - iosApp/iosApp.swift:13-38, :71
  - shared/src/iosMain/kotlin/com/metrolist/shared/playback/MusicPlayer.kt:2049-2070
  - shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerScreen.kt:333-338
  - rg 'INPlayMediaIntent|AppIntent|WidgetKit|ActivityKit' over shared/src/iosMain and iosApp: no matches
- **User impact:** iPad users with a keyboard cannot press space to play or pause, and "play X on Turtle" and home-screen widgets are unavailable.
- **Fix:** After the port: add keyboard handling with onPreviewKeyEvent in Shell, reusing desktop's shortcut mapping in a commonMain helper. Add an App Intents target and a WidgetKit now-playing widget fed through an App Group. For multiple windows, flip the plist flag and make Kotlin singletons safe across windows.
  - Effort: L
  - Hook lines: 2

## Strengths

- Turtle's commonMain code is truly multiplatform. The engines, bridge and Shell have no java.* or javax.* imports. They use kotlin.concurrent.Volatile and kotlin.concurrent.atomics, and get Dispatchers.IO from the kotlinx.coroutines.IO import (RadioEligibility.kt:15-16, SqlitePlayEventStore.kt:23-24, TasteEngine.kt:21, PlayerObserver.kt:28-31). All 188 com.metrolist imports in turtle/bridge and turtle/ui commonMain resolve to shared commonMain, so the iOS port needs no API rework.
- The bridge's platform surface is small: six expect declarations (TurtleModule.kt:62,720; CrashResume.kt:89,92; DriveLog.kt:94,97). The desktop actuals are near no-ops, so an iOS actual set is about 25 lines.
- The shared iOS MobileApp already routes through the hooked upstream composables: AdaptiveNavigationScaffold (MobileApp.kt:814), HomeContent (:1065), SearchScreen (:1160) and PlayerScreen (:2123). Once Shell installs on iOS, most of hooks #22-#40 take effect with no new lines. ShellSettings already has an iOS swipe-back branch (ShellSettings.kt:255-257).
- Upstream's iOS playback is complete for basic listening: the audio background mode (Info.plist:44-47), the .playback session category (iosApp.swift:42-44), interruption and route-change handling (MusicPlayer.kt:654-690), Now Playing with 600px artwork, queue index and rate (MusicPlayer.kt:2122-2178), and remote play, pause, toggle, next, previous and seek (MusicPlayer.kt:2048-2077).
- Android targets SDK 37 with edge-to-edge enabled (MainActivity.kt:196), and Shell's phone surfaces pad their own system-bar insets (ShellPlayer.kt:524, ShellNavigation.kt:129).
- Android 15's dataSync time limit is handled: DownloadService and AndroidPlaylistImportService both implement onTimeout (DownloadService.kt:68, AndroidPlaylistImportService.kt:522).
- Upstream Android Auto support is thorough: a browse tree with pinned playlists, search, voice playFromSearch and playback resumption (AutomotiveMediaLibrary.kt:490-536, :781-822; MusicService.kt:2810, :3274-3357).

## Prior audit re-check

| Ref | Status | Note |
| --- | --- | --- |
| inherited-playback.md [BLOCKER] Car playback reportedly stops when the phone locks over Bluetooth and USB | partly-fixed | ca30f08d2 fixes a confirmed cause: the whole-track prefetch from behavior patches #15/#18 deduplicated in-flight ranges by start offset alone and stalled the song it was prefetching (on cellular plus A2DP). 671a49424 records Bluetooth output recovery as a possible second, rarer cause and leaves a drive checklist. Not reproduced in this audit. |
| inherited-playback.md [MAJOR] Android Auto shows YouTube Music's raw home, not a single Turtle shelf | still-open | AutomotiveMediaLibrary.kt:426-430 still calls repository.getHomePageData().sections, and the root list at :498-536 has no Infinity or mix folder. See platform-mobile-05. |
| inherited-playback.md [MAJOR] Turtle's taste feedback exists nowhere outside the app's own screens | still-open | Notification and Auto buttons are still upstream's (MusicService.kt:930-931, :2112-2160). The iOS lock screen (upstream only) has no feedback commands (MusicPlayer.kt:2048-2077). |
| inherited-playback.md [MAJOR] Turtle's widgets, update notifications and restore screen still say "Metrolist" | still-open | androidApp/build.gradle.kts:390 still reads the raw catalog. tap_to_play (strings.xml:3105) and app_name (strings.xml:11) say Metrolist. The leak also reaches the Auto root title (AutomotiveMediaLibrary.kt:484), the startup notification (PlaybackServiceStart.kt:35) and the idle widget state (MusicService.kt:2328). |
| inherited-playback.md [MAJOR] Turtle claims metrolist.cc App Links and the metrolist:// schemes it cannot own | still-open | The autoVerify metrolist.cc filter is unchanged at AndroidManifest.xml:133-147, followed by the metrolist and metrolist-auth scheme filters. iOS has the same problem (iosApp.entitlements applinks:metrolist.cc; Info.plist URL schemes). |
| inherited-playback.md [MAJOR] Android TV ships but Shell has no TV layout, focus order or initial focus | still-open | LEANBACK_LAUNCHER still appears 12 times in AndroidManifest.xml. turtle/ui reads LocalIsTv once (ShellSettings.kt:630), and TurtleUi.install (TurtleUi.kt:25-53) installs every slot without a TV gate. |
| inherited-playback.md MISSING Shell UI and Turtle taste engine on iOS | still-open | turtle/ui and turtle/bridge build files declare only android and jvm("desktop"), and the engines declare only jvm. No Turtle reference exists in iosApp/ or shared/src/iosMain. See platform-mobile-01. |
| inherited-playback.md MISSING Wear OS companion or tile | still-open | No wear module or Wearable API in settings.gradle.kts:62-72 or the source trees. |
| design-a11y.md [BLOCKER] Android system bars and window background follow upstream's light theme while Shell stays dark | still-open | Theme.kt:66-73 and :128-131 are unchanged, and themeMode still defaults to AUTO (Settings.kt:323). TurtleDefaults.kt:23 applies only keepPlayingOnTaskClear. Zero-hook fix in platform-mobile-03. |
| design-a11y.md [MAJOR] Shell's typography never reaches the app on Android | still-open | ShellTheme.kt:135-139 still calls MaterialTheme(colorScheme = scheme) without typography. |
| release-ops.md UPSTREAM-HIDDEN iOS client as a Turtle target | still-open | turtle-release.yml has no iOS job; it builds Android and Windows only (:184-185, :278-279). The iOS update notice still polls MetrolistGroup (LatestRelease.kt:8, IosUpdateNotice.kt:50). |
| inherited-playback.md [MAJOR] Desktop has no OS media session | not-checked | Desktop is outside this form-factor area. |

## Refuted

None. Every finding in this area survived verification, though most were corrected.
