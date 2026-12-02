# Windows, macOS and Linux desktop

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

Nothing in this area changed between `09ae8be7` and HEAD `463a5b79b`. None of the 12 commits since the prior audit touched `desktopApp/`, the bridge's `desktopMain`, the desktop packaging or any workflow, so every desktop finding from 26 November is still open.

On Windows the app is in good shape. Upstream's custom window frame does Windows hit testing, including the maximize button that Snap Layouts needs. The app also has single-instance hand-off of links, SMTC, MPRIS and Now Playing media integration on all three systems, a bounded shutdown on SIGTERM and SIGINT, and backend start-up off the UI thread after the first frame.

macOS and Linux have no Turtle download. `turtle-release.yml` builds only the Android APK and a Windows x64 zip. The release doc records this as a pilot-scope deferral, and adding the jobs has no technical blocker. Before those jobs ship, three things need work. The desktop identity still says Metrolist on every desktop OS, Windows included. Upstream's macOS bundle is unsigned and unnotarized. The FFmpeg dylibs force macOS 15 as the minimum.

The most visible bug on the platforms that do run is the theme. Shell is dark-only, but upstream's title bar, caption buttons, window background and the pages Shell does not replace follow the system theme (AUTO by default). So any desktop in system light mode shows a light frame around Shell's dark panels.

Some Turtle desktop behaviour depends on Shell's player bar being on screen. The bar is absent in the Stage layout carried over from Metrolist, before any track exists, and while upstream's expanded player is open. In those cases the listening log misses seeks and queue changes. In the Stage layout every song change is logged as UNKNOWN. The sidebar's Infinity row does nothing until the listener next visits Home.

Keyboard and OS polish lags Spotify. On Windows and Linux there is no visible way to open the shortcut list. T, D and Cmd+L open upstream surfaces Shell was meant to replace. The mini player is reachable only from the tray, there is no drag and drop anywhere, and the sidebar has no right-click menus. On macOS, Dock Quit and logout skip the app's shutdown. The default 1080dp window is narrower than Shell's 1100dp breakpoint for docking the Now Playing panel.

The hook budget allows 4 more lines (86 used of 90). An identity override that leaves `packageName` alone fits in 1 to 2 lines. A full rename would need about 20. The owner has to choose among the fixes that need hook lines.

## Findings

### platform-desktop-01 · high · macOS and Linux have no Turtle release build, and upstream's desktop identity is not yet overridden

- **Platforms:** macOS, Linux (identity: all desktops)
- **State:** MISSING (originally UPSTREAM-HIDDEN)
- **Reach:** Only people who want Turtle on macOS or Linux, and none of them can get it today. Android and Windows listeners are unaffected. The naming, bundle-id, notarization and macOS 15 issues would reach listeners only once someone adds a job without an identity override.
- **Verification:** corrected. Original severity critical. Code verifier: every cited line reads as claimed, but the state is MISSING, the shared-data concern is narrower because data already lives in `~/.turtleplayer`, and 1 hook line holds only if `packageName` is not renamed. Reach verifier: the gap is a recorded pilot-scope deferral, and upstream's workflows can be reused, so the gap is serious but not a blocker. It rates high, not critical.

**Claim.** Turtle's release pipeline produces only the Android APK and a Windows x64 zip, so macOS and Linux have no downloadable build. `release.md` records this as a deliberate pilot deferral. Adding the jobs means reusing upstream's `reusable-desktop-macos` and `reusable-desktop-linux` workflows. Three things must be dealt with first. (1) The desktop identity is still upstream's on every desktop OS, Windows included: packageName and dockName Metrolist, bundleID `com.metrolist.desktop`, Info.plist strings, URL schemes, the Linux `.desktop` entry, WM class and the MPRIS name. (2) Upstream's DMG is unsigned and unnotarized, so Sequoia users need "Open Anyway". (3) The FFmpeg dylibs force macOS 15 as the minimum. Data is not shared with Metrolist, because the data folder is already `~/.turtleplayer`. The overlap is bundle and window identity, link schemes and MPRIS. Original claim: "cannot ship", with the state given as UPSTREAM-HIDDEN.

**Evidence**
- `.github/workflows/turtle-release.yml:1-3`: the header says it builds the Android APK and the Windows zip
- `.github/workflows/turtle-release.yml:276-279`: the only desktop job is "Windows portable zip"
- `.github/workflows/turtle-release.yml:322-328`: `-Pmetrolist.desktop.arch=x86_64`, and only the Windows zip is renamed
- `.github/workflows/turtle-release.yml:338-339`: publish needs `[prepare, android, windows]`
- `desktopApp/build.gradle.kts:739`, `:764-766`: packageName, description, vendor are Metrolist
- `desktopApp/build.gradle.kts:813-815`: bundleID `com.metrolist.desktop`; `minimumSystemVersion = "15.0"` (Bytedeco FFmpeg)
- `desktopApp/build.gradle.kts:819-842`: "Metrolist uses...", schemes metrolist/metrolist-auth, dockName Metrolist
- `.github/workflows/reusable-desktop-macos.yml:114-142`: packageReleaseDmg, no codesign/notarytool; verify step hardcodes `Metrolist.app`
- `scripts/desktop-native-image/package.py:195-197`: the only codesign is ad hoc (`--sign -`)
- `desktopApp/packaging-launchers.gradle.kts:42-55`: `.desktop` Name/Icon/StartupWMClass Metrolist
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:707-718`: awt.app.id and X11 class "Metrolist"
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/SystemMediaManager.kt:51`: `org.mpris.MediaPlayer2.metrolist`
- `turtle/HOOKS.md:129-134`: 4 lines left, rename deferred at about 20 lines
- `turtle/docs/release.md:144-145`: data folder already `~/.turtleplayer`
- `turtle/docs/release.md:173`, `:187`, `:190`: Linux not in the pilot; rename deferred; the x64 zip covers the pilot
- `turtle/docs/specs/2026-11-26-spotify-audit/audit/release-ops.md:31`: prior audit already listed this

**User impact.** Two of the stated target platforms have nothing to download. A build made with upstream's workflow would say Metrolist in the Dock and menu bar, would need "Open Anyway" on macOS 15, and would not run on macOS 14 or earlier.

**Fix.** (1) Add `turtle/release/identity.desktop.gradle.kts`, applied by one line at the end of `desktopApp/build.gradle.kts`, that overrides description, vendor, bundleID (`app.turtleplayer.desktop`), dockName and infoPlist, and rewrites the `.desktop` Name, Icon and Comment in a doLast. Leave `packageName` alone, because upstream hardcodes `Metrolist.app`, `Metrolist.desktop` and `Exec=Metrolist`. (2) Add macOS arm64/x64 and Linux AppImage jobs to `turtle-release.yml` that reuse the reusable workflows. (3) Add Developer ID codesign, `notarytool submit --wait` and `stapler staple` (optional for a first release). (4) Decide on the macOS 15 floor, or ship FFmpeg dylibs built against macOS 12 or later. Leave the WM class and MPRIS name until budget allows.
- Effort: L
- Hook lines: 1 (1 to 2 without renaming `packageName`; about 20 with it)

### platform-desktop-02 · high · In system light mode the desktop draws upstream's light title bar, caption buttons and frame around Shell's dark panels

- **Platforms:** Windows, macOS, Linux
- **State:** TURTLE
- **Reach:** Every desktop listener whose OS is in light mode (the default on Windows 11 and macOS) with the default themeMode AUTO. That covers every fresh install, from the first frame.
- **Verification:** confirmed. Code verifier: every link holds, from `TurtleUi.kt:34` returning null in light mode to `CustomTitleBar` painting upstream's light `surfaceContainer` outside `ShellTheme`. Reach verifier: nothing under `turtle/` writes themeMode, Shell hides the control, and HOOKS.md #29 documents "Light theme keeps upstream's scheme", so the bug is current and visible on every launch.

**Claim.** Shell's palette replaces the app's Material scheme only when the theme is dark (`if (dark) appScheme() else null`). themeMode defaults to AUTO and follows the OS, and Shell hides the setting. On a light-mode desktop, upstream's title bar and window background use the light scheme while Shell's sidebar, page and Now Playing panels stay dark. The Windows caption-button colour comes from that light background. On macOS the system frame is the default and the AppKit appearance is "system", so the native title bar is light.

**Evidence**
- `shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:323`, `:1321-1326`: AUTO resolves to systemInDarkTheme
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/ThemeUtils.kt:11-40`: kept live from the OS
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:34`: `if (dark) appScheme() else null`
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/theme/CommonTheme.kt:91`: null falls through to upstream's scheme
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/theme/ShellTheme.kt:136-140`, `:167-169`: Shell always dark
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/layouts/AppLayouts.kt:374`, `:421`: the title bar gets the root scheme
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/TopBar.kt:235`, `:292`, `:306-307`: `surfaceContainer` on every OS branch
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:306-316`, `:1606-1635`: caption colour from background luminance
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:648-659`: Windows window, content pane and Skia backgrounds
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:895`, `:1124-1126`: macOS appearance "system", system frame by default
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:197`: only density is kept from Appearance
- `turtle/HOOKS.md:53`: hook #29

**User impact.** On a light-mode desktop Turtle opens with a light strip and light window controls above a black layout. It looks broken from the first launch, and no setting in the app fixes it.

**Fix.** (1) In `TurtleUi.kt:34` return `appScheme()` whatever the flag says. This alone darkens the title bar, the backgrounds and the Windows caption buttons. (2) Add a TurtleDefaults entry that sets `themeMode = ThemeMode.DARK` once. (3) On macOS change `Main.kt:895` to `NSAppearanceNameDarkAqua` while Shell is installed. Steps 1 and 2 are Turtle code. If a light Shell palette ships later, revert step 1.
- Effort: S
- Hook lines: 1 (step 3 only)

### platform-desktop-03 · medium · Turtle's desktop features weaken when Shell's player bar is not composed: listening-log seeks and the sidebar's Infinity row

- **Platforms:** desktop
- **State:** TURTLE
- **Reach:** Full loss for listeners on the Stage layout. In the default layout: seeks and queue changes made while upstream's expanded player is open (reached only through T, Cmd+L or the View menu), and Infinity clicks before any track exists.
- **Verification:** corrected. Code verifier: the wiring is right, but PlayerObserver degrades by design. In the default EXPRESS layout, a skip made while expanded is usually still classified USER_NEXT from the retained queue and the reckoned playhead, so "every skip is UNKNOWN" holds only in the Stage layout.

**Claim.** On desktop, `ShellDesktopPlayerBar` is the only place that attaches the controller, and the only Infinity host apart from Home. The bar is absent in three cases: in the Stage (FOCUSED/DYNAMIC) layout, before any track exists, and while upstream's expanded player is open. In the default layout, a next-skip made while expanded is usually still recorded as USER_NEXT. It falls to UNKNOWN only when the song has no duration or the queue changed while the bar was gone. Seeks are never seen in that window. In the Stage layout no queue is ever sampled, so every song change is UNKNOWN and no seek is recorded. With no host composed, the sidebar's Infinity row does nothing, and the sheet opens on the next visit to Home. Original claim: every skip becomes UNKNOWN whenever the bar is gone.

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:730-733`, `:745`: attach/detach and InfinitySheetHost live in the bar
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:491-495`: the other attach is phone-only
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/layouts/AppLayouts.kt:409-418`, `:455-458`: bar conditions
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/DesktopPlayerMotion.kt:31-45`: AnimatedVisibility disposes the bar
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/TopBar.kt:313`: Stage player, no Turtle slot
- `shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:340`: EXPRESS is the default
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlayerObserver.kt:176-180`, `:304-327`, `:387-388`, `:434-438`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:418-422`: the Infinity row only sets `sheetOpen`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellInfinity.kt:256-263`, `:335`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHome.kt:275`: the only other desktop host
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellNavigation.kt:279`; `desktopApp/.../Main.kt:577-600`

**User impact.** Seeks, and on the Stage layout all skips, teach the taste engine nothing. On a fresh install the sidebar's Infinity button looks dead until the listener goes Home.

**Fix.** Move the attach/detach DisposableEffect and `InfinitySheetHost()` from `ShellDesktopPlayerBar` into `ShellDesktopLayout` (`ShellDesktop.kt:201`). That layout is composed under both upstream layouts, stays composed beneath the expanded player, and does not need a track. Keep the bar's Q and L redirect.
- Effort: S
- Hook lines: 0

### platform-desktop-04 · medium · Shortcuts and menus still open the upstream surfaces Shell was built to replace (T, Cmd+L, View > Fullscreen player; D)

- **Platforms:** desktop
- **State:** UPSTREAM-OK
- **Reach:** Any desktop keyboard user who presses T or D, both listed in the shortcut sheet. Mac users of View > Fullscreen player or Cmd+L.
- **Verification:** confirmed. Code verifier: each cited line is accurate, nothing in `turtle/` references `isExpanded` or Device Connect, and Shell's Devices panel lists only Cast.

**Claim.** Shell's comment says upstream's drawers and expanded player are never shown, but three ways in remain. T, Cmd+L and View > Fullscreen player open upstream's `FullscreenPlayerView`, which has none of Turtle's Now Playing features (Steer, Infinity reasons, Less like this). D opens upstream's Device Connect side sheet over Shell's page. Shell's own Devices panel offers only Cast. T and D work on every desktop OS. The menu paths exist only on macOS.

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:592-595`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/input/DesktopShortcuts.kt:462-465`, `:526-532`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/DesktopMenuBar.kt:448-452`, `:521-531`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:591-600`, `:1379-1403`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/layouts/AppLayouts.kt:640-654`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/app/UiState.kt:119-125`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:480-512`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/ShortcutsOverlay.kt:417`, `:450`

**User impact.** A keyboard user who presses T or D lands in a different app's design and loses Turtle's player features and taste signals.

**Fix.** Redirect these keys and menu items in Shell, the same way Q and L are already redirected (`ShellPlayer.kt:748-761`). Expose `PlayerState.isExpanded` through a new `DesktopPlayerBarSlot.isExpanded` getter, amending hook #28's existing line. When it opens, collapse it and call `ShellDesktop.show(DesktopPanel.NOW_PLAYING)`. Route `showDeviceConnectPanel` to `DesktopPanel.DEVICES` and add Device Connect pairing to ShellDevices, or drop D if Device Connect is out of scope.
- Effort: M
- Hook lines: 0

### platform-desktop-05 · medium · The desktop shortcut list cannot be found on Windows or Linux, and Shell's own actions have no shortcuts

- **Platforms:** Windows, Linux, desktop
- **State:** UPSTREAM-HIDDEN
- **Reach:** Windows and Linux listeners have no visible way to open the sheet. All desktop keyboard users lack shortcuts for Shell's actions.
- **Verification:** confirmed. Code verifier: there are only three ways to open the sheet (Ctrl+/, Ctrl+`, and the macOS-only Help menu), `turtle/ui` has no key handlers, and the F label is wrong.

**Claim.** On Windows and Linux the shortcut sheet opens only for someone who already knows Ctrl+/ or Ctrl+`. Shell offers no link to it. None of Turtle's actions has a shortcut: like, Less like this, Infinity, Explore, Your Library and Now Playing. Spotify binds like to Alt+Shift+B. There is no Ctrl+= or Ctrl+- zoom, although a density scale exists. The sheet labels F "Toggle fullscreen video", but F toggles window fullscreen.

**Evidence**
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/input/DesktopShortcuts.kt:343-346`, `:358-363`, `:449`, `:534-537`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/DesktopMenuBar.kt:714-718`; `Main.kt:1379-1403`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/ShortcutsOverlay.kt:409-455`, `:436`
- `shared/src/commonMain/composeResources/values/strings.xml:4103`
- `shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:404`

**User impact.** Windows and Linux listeners never learn that Space, N, P and the digit keys work. Power users cannot like or steer without the mouse.

**Fix.** (1) Add `showShortcuts` to `DesktopPlayerExtras`, set on hook #30's existing line, and show it as a "Keyboard shortcuts" row and a "?" button in the sidebar footer. (2) Add an `onPreviewKeyEvent` handler in `ShellDesktopLayout` for Alt+Shift+B, N, I, E and Y, and list these in a Turtle section of the sheet. (3) Map Ctrl+= and Ctrl+- to density steps. (4) Fix the F label through Turtle's strings filter.
- Effort: S
- Hook lines: 0

### platform-desktop-06 · medium · macOS: no quit handler, so Dock Quit, the AppKit app-menu Quit and logout skip Turtle's shutdown

- **Platforms:** macOS
- **State:** UPSTREAM-OK
- **Reach:** Mac listeners who quit from the Dock or the AppKit app menu, or who log out or restart with the app open.
- **Verification:** corrected. Code verifier: the core claim holds, but the File menu's own Quit (Cmd+Q) goes through shutdownApp and the File menu has a Settings item. Disabled Edit items do not block clipboard keys, so that part is cosmetic.

**Claim.** On macOS no QuitHandler is installed. Quitting from the Dock, from the AppKit application menu's Quit item, or by logout or restart therefore skips `shutdownApp`. Only the JVM shutdown hooks run (Discord, settings flush, instance lock). PlayerState.release never records the final listening session or flushes playback state. The window geometry saved in `onDispose` is lost, and the download and cache managers are not released. Upstream's File menu "Quit" does run shutdownApp, and only the AppKit app menu lacks a Settings item. The Edit menu's items are permanently disabled, which is cosmetic. Original claim: the app menu lacks Settings, and the Edit menu is broken.

**Evidence**
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:892-900`, `:721-755`, `:785-799`, `:1174-1183`, `:1379-1403`, `:1558-1577`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/DesktopUrlHandler.kt:36-49`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/PlayerState.kt:648-656`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/DesktopMenuBar.kt:263-278`, `:281-313`
- `shared/src/desktopMain/kotlin/com/metrolist/shared/settings/PlatformSettings.desktop.kt:150`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/DesktopSingleInstance.kt:159`

**User impact.** A Mac listener who quits from the Dock reopens Turtle at its old window size and position, and the last song's history row is never written.

**Fix.** Add one fully qualified line in the macOS block at `Main.kt:892-900`: `java.awt.Desktop.getDesktop().setQuitHandler { _, response -> shutdownApp { response.performQuit() } }`. Also set a preferences handler and an About handler. Wire the Edit items to the focused field, or remove them.
- Effort: S
- Hook lines: 1

### platform-desktop-07 · medium · The default window is below Shell's docking breakpoint, and the player bar does not adapt below about 1086dp

- **Platforms:** desktop
- **State:** TURTLE
- **Reach:** Every first launch (1080dp window), plus any window narrower than about 1086dp, such as half-screen snaps and small laptops.
- **Verification:** confirmed. Code verifier: the defaults, the breakpoint and the bar arithmetic (310dp right cluster, W ≥ about 1086dp) all hold.

**Claim.** A first launch opens a 1080x720dp window. Shell docks Now Playing only at 1100dp or wider. The bar splits its width 1 : 1.4 : 1 after 32dp of padding, and its right cluster needs 310dp, which fits only from about 1086dp. At 960dp (a half-screen snap at 1920px and 100% scaling) the fullscreen button gets no width. At the 800dp minimum the volume slider gets about 48dp. Nothing hides or regroups.

**Evidence**
- `shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:931-932`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:1147-1149`, `:1163`, `:1407`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:192`, `:214-220`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktopState.kt:63-77`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:775-776`, `:797`, `:821-862`, `:993-995`

**User impact.** New listeners never see the Now Playing panel the design is built around. In snapped or small windows the fullscreen button disappears and the volume slider is too small to drag.

**Fix.** (1) Dock Now Playing from about 1000dp by collapsing the sidebar between 1000 and 1240dp, and lower `PanelBreakpoint` to match. (2) Wrap the bar's Row in `BoxWithConstraints`. Below about 1090dp, drop the Now Playing button and set the volume bar to 72dp. Below 960dp, show only the mute button. (3) Add a TurtleDefaults entry that sets `savedWidth` to 1280 when no position is saved. It takes effect from the second launch. Changing `Settings.kt:931` would cover the first launch for 1 hook line.
- Effort: S
- Hook lines: 0

### platform-desktop-08 · medium · Keyboard focus reaches invisible controls under Explore and under the narrow-window panel overlay

- **Platforms:** desktop
- **State:** TURTLE
- **Reach:** Desktop keyboard users who press Tab while Explore or the narrow-window overlay is open.
- **Verification:** confirmed. Code verifier: `clearAndSetSemantics` does not affect focus traversal, neither overlay has focus properties, and Tab is a supported navigation mode.

**Claim.** While Explore or the narrow-window overlay covers the page, the covered page stays composed and focusable. `hiddenUnderBrowse` removes only semantics, and the overlay scrim has no focus barrier. Tab walks into controls the listener cannot see, and Enter or Space activates them. Focus does not move into the overlay when it opens and does not come back when it closes. Escape and mouse Back do close both overlays.

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellBrowse.kt:150-154`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:229-236`, `:259-288`, `:775-784`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellComponents.kt:119`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/input/DesktopShortcuts.kt:146-153`

**User impact.** Keyboard users lose their place, and Enter can play or open something they cannot see.

**Fix.** Block focus in the covered page (`focusProperties { canFocus = false }`, or a focusGroup whose `enter` cancels) while Explore or the overlay is open, and extend `hiddenUnderBrowse` the same way. When an overlay opens, request focus on its first control. When it closes, return focus to where it was.
- Effort: S
- Hook lines: 0

### platform-desktop-09 · medium · The mini player is reachable only from the tray menu on Windows and Linux

- **Platforms:** Windows, Linux
- **State:** UPSTREAM-HIDDEN
- **Reach:** Every Windows and Linux listener, and the tray entry exists only while the tray is enabled.
- **Verification:** confirmed. Code verifier: the menu bar is macOS-only, M is mute, the video-overlay button needs upstream's expanded video mode, and Shell's bar never calls `onExpand`, so the tray item is the only entry.

**Claim.** Upstream's mini player works and is themed by Shell, but Shell's bar replaced the bar that had the mini-player button, and `DesktopPlayerBarSlot` has no mini-player callback. On Windows and Linux the only way in is the tray menu, with no keyboard shortcut. macOS has Window > Miniplayer (Cmd+Shift+M).

**Evidence**
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/Player.kt:552`, `:1118`
- `shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:184-200`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:821-862`, `:382`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:1379-1380`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/input/DesktopShortcuts.kt:487-495`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/VideoFullscreenOverlay.kt:136`, `:898-901`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/ComposeTrayManager.kt:146`, `:249`, `:303`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/DesktopMenuBar.kt:705-711`

**User impact.** Most Windows listeners will never find the mini player, which Spotify and Apple Music put one click away.

**Fix.** Add `onToggleMiniplayer` and `isMiniplayerOpen` to `DesktopPlayerBarSlot`, passed on hook #28's existing line. Draw a toggle beside the fullscreen button, and handle Ctrl+Shift+M in Shell.
- Effort: S
- Hook lines: 0

### platform-desktop-10 · medium · No drag and drop anywhere, and Your Library rows have no right-click menu, hover play or Create button

- **Platforms:** desktop
- **State:** MISSING
- **Reach:** Every desktop listener who uses the Your Library sidebar or tries to drag songs or links.
- **Verification:** confirmed. Code verifier: a repository-wide search finds no drag-and-drop API in product code, and sidebar rows have only `onClick`, while Shell's song rows do use `onSecondaryClick`.

**Claim.** No code registers a drop target or a drag source. Songs cannot be dragged to a playlist, and links cannot be dropped onto the window. Sidebar library rows take only a primary click: no right-click menu and no hover play. The Your Library header has no "+ Create playlist". That action exists only as the Library page's floating button.

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:364-374`, `:447-471`, `:509-516`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellCollection.kt:1272-1273`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/LibraryScreen.kt:389-418`
- `shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:206-209`
- `turtle/HOOKS.md:54`: precedent for amending #30 with no change to the count

**User impact.** Spotify desktop users rely on dragging songs to playlists and right-clicking sidebar playlists. Without them Turtle feels like a phone app in a window.

**Fix.** (1) Extend `DesktopLibrarySlot` with `menu` and `create`, set on hook #30's existing line. Wire `onSecondaryClick`, a hover play button and a "+" in the header. (2) Make playlist rows drop targets through a new `addSongsTo` extra, and make song rows in ShellCollection and ShellQueue drag sources. (3) Add a window-level drop target that sends dropped URLs or text to the link opener.
- Effort: M
- Hook lines: 0

### platform-desktop-11 · medium · Windows sign-in uses a 124 MiB self-contained .NET helper

- **Platforms:** Windows
- **State:** UPSTREAM-OK
- **Reach:** Every Windows download: about 48 MiB more in the zip and about 124 MiB on disk. The helper runs only while a listener signs in.
- **Verification:** corrected. Code verifier: size, csproj and workflow all match, but the zip compresses the helper to about 48 MiB. The Metrolist branding and Defender risk apply to the whole Windows package, not just the helper. The csproj comment warns about placeholder version info, not the name.

**Claim.** Windows sign-in runs `metro-wv2-helper.exe`, a self-contained single-file .NET 10 WinForms WebView2 host for win-x64. It is 130,394,746 bytes (about 124 MiB) on disk, and the release workflow publishes it with ReadyToRun. In the zip it takes about 48 MiB. Its metadata says Metrolist, but so does the whole Windows package (`Metrolist.exe`, unsigned zip, rename deferred), so the branding risk is not specific to the helper. The app already embeds kdroidfilter's WebView. Original claim: every download carries 124 MiB, and the helper's name is a Defender risk in itself.

**Evidence**
- `desktopApp/src/desktopMain/resources/windows/metro-wv2-helper.exe`: 130,394,746 bytes; gzip -6 gives 50,322,121
- `metro-wv2-helper/metro-wv2-helper.csproj:4`, `:6`, `:12-16`, `:18-21`
- `.gitignore:39`
- `.github/workflows/turtle-release.yml:304-310`, `:327-328`
- `turtle/HOOKS.md:134`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/LoginDialog.kt:230-236`, `:424-447`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/web/DesktopWebView.kt:22`

**User impact.** Every Windows download carries a large binary that runs once, at sign-in.

**Fix.** Keep the helper's command-line and JSON contract. Move a copy to `turtle/tools/wv2-helper` and port it from WinForms (which PublishAot does not support) to a plain Win32 message loop using the WebView2 COM API, built in C++ or with C# PublishAot. That brings it down to a few MB. Set Turtle's metadata and build it under the same file name, so `LoginDialog.kt` needs no change. Add win-arm64 when Windows ARM64 ships.
- Effort: M
- Hook lines: 0

### platform-desktop-13 · medium · A migrated Stage layout removes Shell's player bar with no way back, and Shell's desktop settings offer a phone tab bar

- **Platforms:** desktop
- **State:** TURTLE
- **Reach:** Path 1: a listener who turns on "Force bottom navigation bar", who can turn it off again. Path 2: a listener who migrated from Metrolist desktop with the Stage layout set. That listener is stuck.
- **Verification:** corrected. Code verifier: the whole chain holds, but the bottom-bar switch stays visible in Shell settings, so it can be undone. The Stage layout carried over from Metrolist is the real trap.

**Claim.** (1) Shell keeps "Force bottom navigation bar" in its desktop navigation settings. Turning it on makes Shell draw the phone's BottomTabs instead of `ShellDesktopLayout`. The switch is labelled and can be turned off on the same page, so it is a confusing option, not an unrecoverable state. (2) Shell never offers the desktop App layout choice. `DesktopDataMigration` copies Metrolist's `settings.properties`, so a listener who used Stage (FOCUSED or DYNAMIC) lands in upstream's `TopBarWithPlayer` with no Shell bar, and gets the losses in platform-desktop-03. The only fix is editing the file by hand. Original claim: neither path can be undone.

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:197-204`, `:634`
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/AppearanceSettingsRegistration.kt:229`, `:259-264`, `:267-287`
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/navigation/AdaptiveNavigationScaffold.kt:270-278`, `:310`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/layouts/AppLayouts.kt:349`, `:363`, `:383`, `:409-419`, `:455`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:578-585`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellNavigation.kt:93-95`, `:278-279`
- `turtle/bridge/src/desktopMain/kotlin/app/turtleplayer/bridge/DesktopDataMigration.kt:131-136`
- `shared/src/desktopMain/kotlin/com/metrolist/shared/settings/PlatformSettings.desktop.kt:100-111`

**User impact.** One setting carried over from Metrolist replaces the Spotify-style layout with upstream's bar, and the listener cannot restore it from the app.

**Fix.** (1) Drop `forceBottomNavBar` from KEEP_NAVIGATION on desktop. (2) Add a TurtleDefaults entry that sets `appLayout = EXPRESS` and `forceBottomNavBar = false` once on desktop. (3) Have `DesktopDataMigration.fixUp` drop `appLayout` from the copied settings, as it already drops `updateCacheSource`.
- Effort: S
- Hook lines: 0

### platform-desktop-12 · low · Linux: Turtle refuses to start on Omarchy (inherited from upstream)

- **Platforms:** Linux
- **State:** UPSTREAM-OK
- **Reach:** Only Omarchy users who run a Linux build of Turtle. Since Turtle publishes no Linux release, today that means people who build it from source.
- **Verification:** corrected. Original severity medium. Code verifier: there are seven marker paths, not six. The site opens only if the listener clicks Learn more. With no Linux release, the reach is edge-case and the severity is low.

**Claim.** On Linux, `runDesktopApp` first calls `isOmarchy()`. It checks os-release, `OMARCHY_PATH`, an `[omarchy]` section in `/etc/pacman.conf` and seven marker paths. On a match it prints a message to stderr, shows "Turtle does not run on Omarchy…" with Learn more and Close, and exits with status 1. The stopomarchy.org site opens only through Learn more. This is a deliberate upstream policy (`b0011c182`) that Turtle inherits. Original claim: six markers, the app opens the site, and the audience is "fast-growing".

**Evidence**
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:838-863`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/DesktopPlatformSupport.kt:9`, `:16-35`, `:37-39`
- `shared/src/commonMain/composeResources/values/strings.xml:5199`
- `turtle/HOOKS.md:68`: #44 rebrand filter
- `.github/workflows/turtle-release.yml:1`, `:183`, `:277`: no Linux job

**User impact.** An Omarchy user gets a refusal instead of a music player.

**Fix.** This is the owner's call. To allow it, gate `Main.kt:863` on a dedicated TurtleUiSlots flag, not `hideSupportPrompt`, which means something else. That is one fully qualified hook line. The Hyprland render path already exists.
- Effort: S
- Hook lines: 1

### platform-desktop-14 · low · Desktop writes a "playing mark" every 5 s for a crash resume that can never run on desktop

- **Platforms:** desktop
- **State:** TURTLE
- **Reach:** Every desktop listener: one write every 5 s while music plays, plus one on each pause.
- **Verification:** confirmed. Code verifier: `previousExit()` is null on desktop, `keepMark` runs anyway with an INSERT OR REPLACE into the WAL store, and the battery cost is plausible but unmeasured.

**Claim.** `CrashResume.run` starts on every platform and writes a playing mark through `setPref` every 5 s while music plays. On desktop `previousExit()` always returns null, so the mark is never read.

**Evidence**
- `turtle/bridge/src/desktopMain/kotlin/app/turtleplayer/bridge/CrashResume.desktop.kt:4`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CrashResume.kt:24-25`, `:44-85`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:198-219`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:51`, `:181-188`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/PlayerState.kt:2051`

**User impact.** A small SQLite write every 5 s for no benefit, which may keep laptop disks from idling.

**Fix.** Add `internal expect val crashResumeSupported: Boolean`, false on desktop, and return before `keepMark` when it is false. Or implement desktop crash resume using `DesktopNativeCrashRecovery`'s session marker.
- Effort: S
- Hook lines: 0

### platform-desktop-15 · low · No start-at-login option and no OS notifications on any desktop

- **Platforms:** Windows, macOS, Linux
- **State:** MISSING
- **Reach:** Every desktop listener who wants Turtle at login, or a cue when the song changes while the window is hidden.
- **Verification:** corrected. Code verifier: there is no login item anywhere, and the update notice is an in-app snackbar, not an OS notification. The proposed fix assumed a `turtle/ui` desktopMain that does not exist, and an AWT `displayMessage` that the nucleus NativeTray lacks.

**Claim.** Nothing writes a Windows Run key, a macOS LaunchAgent or SMAppService entry, or an XDG autostart file. The packaging sets only StartupWMClass. Desktop raises no OS-level notifications at all. The "update notification" is an in-app Compose snackbar, and the tray only updates its tooltip and menu. Original claim: the update notice was the only desktop notification.

**Evidence**
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/app/AppState.kt:119-126`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/settings/UpdatesSettingsScreen.kt:197-200`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:200`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/ComposeTrayManager.kt:48`, `:169-177`, `:201`, `:265`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:96`, `:723`: TurtleAutoStart is in-process, not a login item
- `desktopApp/packaging-launchers.gradle.kts:51`

**User impact.** Listeners who want music ready at boot must add Turtle to startup by hand, and song changes while the window is hidden give no cue.

**Fix.** Put `LoginItem.set(enabled)` in `turtle/bridge` desktopMain behind a slot or expect/actual. It writes the HKCU Run key on Windows, a LaunchAgent or SMAppService entry on macOS, and an XDG autostart file on Linux. Show it as a switch in Shell's Window settings. For notifications, use a separate path for each OS, behind an off-by-default switch: a WinRT toast or AWT TrayIcon on Windows, `org.freedesktop.Notifications` over D-Bus on Linux, and UNUserNotificationCenter on macOS.
- Effort: M
- Hook lines: 0

## Strengths

- **Windows window frame.** Upstream's custom caption reports HTMAXBUTTON, HTCLOSE and HTCAPTION to Windows (`desktopApp/.../window/WindowsCaptionHitTester.kt:28-41`), so Windows 11 Snap Layouts work on the custom title bar.
- **Single instance with link forwarding.** A second launch writes its URL atomically, and the running instance raises its window and opens the link (`desktopApp/.../utils/DesktopSingleInstance.kt:35-74`, `145-164`; `Main.kt:1547-1552`).
- **OS media integration on all three desktops through one service.** It handles play, pause, next, previous, seek, set position, volume, open URI, raise and quit, with MPRIS on Linux (`desktopApp/.../utils/SystemMediaManager.kt:41-178`).
- **Shutdown is bounded and handles signals.** A 2 s watchdog thread runs, and SIGTERM and SIGINT handlers run the same cleanup as the close button (`Main.kt:757-799`).
- **Start-up draws a placeholder Home frame first.** The backend then initializes on `Dispatchers.IO`, so the window appears before the database and Koin are ready (`desktopApp/.../utils/DesktopStartup.kt:19-25`; `Main.kt:1334-1364`).
- **Shell handles narrow windows carefully.** An open queue or lyrics panel moves into an overlay below 1100dp and docks again when the window widens, and the queue keeps its scroll position (`turtle/ui/.../ShellDesktopState.kt:13-80`; `ShellDesktop.kt:162-165`, `259-288`).
- **Shell takes over Q and L.** It also takes over the View-menu queue and lyrics items, so they open Shell's own panels (`turtle/ui/.../ShellPlayer.kt:741-761`).
- **The macOS menu bar is complete.** It has File, Edit, Song, View, Controls, Account, Window and Help menus with the standard Cmd shortcuts (`desktopApp/.../ui/components/DesktopMenuBar.kt:238-720`).
- **Saved window positions are validated.** The app checks the position against the screens attached now, so it never restores a window onto a monitor that has been unplugged (`Main.kt:1151-1157`).
- **The player bar's volume control works the way desktop users expect.** The mouse wheel changes volume anywhere over it, and unmute returns to the last level (`turtle/ui/.../ShellPlayer.kt:826-860`).

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| release-ops [BLOCKER] No export or import of Turtle's own database | still-open | No export or import function exists in `turtle/bridge` commonMain or desktopMain. SqlitePlayEventStore changed only to add listening-page queries. |
| release-ops [MAJOR] Desktop migration is all-or-nothing per tree, never retries, no free-space check | still-open | `DesktopDataMigration.kt` is unchanged. It still copies four trees with `data/metrolist` as one unit (`:130-136`), returns early once the destination exists, and does not check free space. |
| release-ops [MAJOR] The migration blocks startup before any window | still-open | `Main.kt:806` still calls `migrateDesktopDataAtStartup()` first, before any window or the single-instance lock (`:880`). |
| release-ops [MAJOR] Orphaned staging swept only while the destination is absent | still-open | `copyTree` returns ALREADY_MIGRATED before `removeStaleStaging` runs. |
| release-ops [MAJOR] Desktop cache tree abandoned by the folder move | still-open | The tree list at `DesktopDataMigration.kt:130-136` still has no cache home. |
| release-ops [MAJOR] Offline downloads duplicated rather than moved | still-open | `data/metrolist` is still copied as one unit (`:132`), and the source is never removed. |
| release-ops [MAJOR] No CI job compiles Turtle's desktop app; Shell UI tests never run in CI | still-open | `turtle-engines.yml:38-39` runs only the engines' check. `turtle-release.yml:179-180` runs only `:turtle-bridge:desktopTest`. |
| release-ops [MAJOR] The release build path has never been executed | still-open | None of the 101 tags matches `v0.*`. |
| release-ops [MAJOR] Every desktop install is offered pre-releases | still-open | `DesktopUpdateManager.kt:120-131` has no prerelease filter, and `includePrereleases` still defaults to true. |
| release-ops [MAJOR] Crash reports go to upstream Metrolist's Sentry project | still-open | `SentryManager.kt` was last touched in `09ae8be75`, so the DSN is unchanged. |
| home-ui [BLOCKER] Desktop Home replaced by upstream's placeholder and error screens | still-open | `HomeScreen.kt:89-97` still returns `HomeLoadingPlaceholder` and `RetryableError` before the Turtle hook. |
| home-ui [MAJOR] Shell Home has no refresh or retry when YouTube fails | still-open | `ShellHome.kt` is unchanged, and the desktop early return still pre-empts Shell's OfflineCard. |

## Refuted

None. Verifiers corrected several findings in this area but refuted none.
