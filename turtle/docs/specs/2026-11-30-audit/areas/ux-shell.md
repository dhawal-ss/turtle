# Shell UX, information architecture and interaction design

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

At HEAD `463a5b79b`, Shell is a well-built Spotify-shaped shell on Android and desktop. Browse is anchored to the route history. The collection, artist and mix pages keep every upstream action. The queue supports swipe, drag and screen-reader edits, with a real Undo. The new listening page reports honest figures.

The biggest product gap is reach. Shell, along with the engines and the bridge, targets only Android and JVM desktop. iPhone and iPad listeners get plain Metrolist with no Turtle surfaces, and Turtle's release workflow builds no IPA.

Of the two commits in this area, e8dfb87bb only half works. The global lyrics offset it restores to Settings writes a preference that Shell's lyrics never read, so the control changes nothing on either platform. Its Play next and Add to queue items sit in the Now Playing menu, where they act on the song already playing. Queue rows still have no menu at all.

On desktop, Shell dropped the right-click menu that upstream had on Search results, Home tiles and cards, and Explore rows. Queue and listening-page rows have no item menu on any platform. Only collection and artist pages kept right-click.

The phone Now Playing screen is behind Spotify on the basics. Swiping the artwork does not skip. "Playing from" does not open the playlist the queue came from. Only the first artist is reachable. The album can be reached through More > Go to album.

Negative actions are inconsistent. "Never play <artist>" blocks the artist in one tap and shows a toast with no Undo, even though Shell has an Undo snackbar and the queue uses it. Recovery goes through Settings, Privacy or the artist page. "Never play this song" also sends a dislike vote to the listener's YouTube Music account without saying so.

Every prior blocker in this area is still open. Desktop Home falls back to upstream's placeholder and error screens. The three first-run consent and cold-start problems remain. Android's status bar follows upstream's light theme. Most prior Home majors are unchanged: no See all, no row subtitles, More like X cannot be opened, the mix tint is keyed to position, and the All and Music chips are identical.

## Findings

### ux-shell-01 · critical · iPhone and iPad get no Shell and no Turtle engines

- **Platforms:** iOS, iPadOS
- **State:** MISSING
- **Reach:** Every iOS and iPadOS listener. None of them can get Turtle today.
- **Verification:** corrected.
  - Code verifier: the core claim holds, since turtle/ui, turtle/bridge and turtle/engines have no iOS target and the iOS Koin start never loads turtleAppModule, but "no Turtle at all" goes slightly too far and the proposed 2-line fix creates a circular dependency.
  - Reach verifier: severity stays critical because the owner ships iOS as a sideloaded IPA, but the fix is badly undersized: the engines are JVM-only, shared cannot reference turtleAppModule, and turtle-release.yml has no iOS job.

**Claim (corrected):** iOS and iPadOS get none of Turtle's engines or Shell surfaces. That means no Shell Home, Explore, Infinity Mix, Discovery dial, listening page, Shell player or search re-ranking. Neither `:turtle-ui`, `:turtle-bridge` nor `turtle/engines` has an iOS target, and the iOS Koin start loads only upstream modules. A few hooks in `shared/commonMain` still run on iOS: the 5 s playback checkpoint (#60) and the branding resources (#44). The search hook (#20) is reached but does nothing there. The original claim said "no Turtle at all".

**Evidence:**
- `turtle/ui/build.gradle.kts:17`, `:27` – android and jvm("desktop") only
- `turtle/bridge/build.gradle.kts:17`, `:27` – the same two targets
- `turtle/engines/build.gradle.kts:16-20` – a single jvm target; the comment says iOS comes "once we build on macOS"
- `androidApp/src/main/kotlin/com/metrolist/android/App.kt:249` and `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:988` – the only loads of turtleAppModule
- `shared/src/iosMain/kotlin/com/metrolist/shared/MetrolistPlatform.kt:35-44` – the iOS startKoin has no Turtle modules
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:25-52`, `:67-70` – every slot is set in install(), and only turtleAppModule calls it
- `shared/build.gradle.kts:292-299`, `iosApp/iosApp.xcodeproj/project.pbxproj:157`, `iosApp/iosApp.swift:10`, `:28` – the iOS framework "Shared" is built from `:shared`
- `.github/workflows/turtle-release.yml:183-333` – release jobs build an Android APK and a Windows zip only
- `turtle/docs/plans/2026-11-23-music-discovery.md:86` – "iOS Shell integration needs separate platform work"
- `turtle/HOOKS.md:46` (#22) – stale; it says Shell Home replaces upstream's on iOS

**User impact:** On two of the six target platforms the listener gets a different product, so Turtle cannot ship there.

**Fix (corrected):** Add iOS targets to engines, bridge and UI, and clean up any JVM-only API use in the engines. Provide iosMain actuals for ShellPlatform, shellVisible() and the window and haptics hooks. `shared/src/iosMain` cannot load turtleAppModule because `:turtle-ui` depends on `:shared`, which would create a cycle. Instead, add a Turtle-owned umbrella framework that exports `:shared` and calls initialize() with turtleAppModule. Point the Xcode build phase and the Swift import at that framework. Add an IPA job to turtle-release.yml. Then run the desktop shot tests at iPad width so the Rail layout is exercised. The original fix was a 2-line hook in `shared/src/iosMain`.
- Effort: XL (requires a macOS build host)
- Hook lines: at least 3-6 across the framework config, iosApp.swift and the Xcode project. The exact count is unclear until the framework approach is chosen. The original estimate was 2.

### ux-shell-02 · high · The lyrics offset added in e8dfb87bb has no effect on Shell's lyrics

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Any listener who moves the global offset in Shell Settings > Lyrics. Only listeners fixing out-of-sync lyrics hit this, but for them the control does nothing.
- **Verification:** confirmed.
  - Code verifier: no reader of globalLyricsOffsetMs exists under turtle/, and Shell's lyrics use only the per-song offset on both platforms, so the slider has no effect. The upstream settings preview may still move, which makes the bug more confusing.
  - Reach verifier: every link in the chain holds. "Common" overstates how many listeners use this setting, but a visible control that does nothing, backed by a commit message saying it works, is a high bug.

**Claim:** e8dfb87bb restored upstream's global lyrics offset control on the claim that Shell still applies it. It does not. The control writes `Settings.globalLyricsOffsetMs`, but Shell's lyrics get only the per-song offset, from the view model on phones and from LyricsState on desktop. Nothing under turtle/ui reads the global value. Shell has no per-song offset control either.

**Evidence:**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:209-212` – KEEP list, and a comment that wrongly says Shell applies the global value
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/LyricsSettingsRegistration.kt:89-99` – the control writes globalLyricsOffsetMs
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/lyrics/LyricsView.kt:262-263`, `LyricsDeadlinePosition.kt:258` – the only readers, both upstream
- `shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/PlayerViewModel.kt:1449`, `:1958-1960` – uiState.lyricsOffsetMs is per-song
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:885`, `:891` – phone passes the per-song value
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:991`; `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/LyricsState.kt:122-129`, `:527` – desktop is per-song too
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:605-617` – ShellLyricsFor passes the offset unchanged
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellLyrics.kt:277`, `:337`, `:455` – the active line, seek and word sweep use only that offset
- `shared/src/commonMain/kotlin/com/metrolist/shared/api/lyrics/LyricsUtils.kt:94-97` – combinedLyricsOffsetMs is available for the fix

**User impact:** A listener whose lyrics run early or late moves the offset, and nothing changes. A control that does nothing is worse than no control.

**Fix:** At `ShellPlayerSheets.kt:611`, pass `LyricsUtils.combinedLyricsOffsetMs(services.lyricsOffsetMs(), Settings.shared.globalLyricsOffsetMs)`. That one change covers both platforms and keeps tap-to-seek consistent. Correct the comment at `ShellSettingsTurtle.kt:209-211`. Separately, add a per-song nudge (-100 ms, reset, +100 ms) behind the lyrics header overflow. Wire it to `PlayerViewModel.setLyricsOffset` on phones and to LyricsState's setter on desktop. Add a shot test that moves the global offset and checks which line is active.
- Effort: S for the combined offset. The per-song nudge is a separate S/M addition.
- Hook lines: 0 for the combined offset. The desktop per-song setter needs about 1-2, in DesktopPlayerExtras and Main.kt:991.

### ux-shell-03 · high · Desktop lost right-click menus on Search, Home and Explore

- **Platforms:** desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** Every desktop listener who right-clicks an item in Search, Home or Explore. Queue and listening-page rows have no item menu on any platform.
- **Verification:**
  - Code verifier: corrected. The claim holds, but the proposed one-line fix in shellPressable would hijack the collection TrackRow's right-click, and podcast pages also have More buttons.
  - Reach verifier: confirmed. Desktop routes Home and Search through Shell's slots, so every desktop listener loses upstream's right-click, and the fix needs no hook lines.

**Claim (corrected):** On desktop, right-click does nothing on any of these:
- Search: the top result, result rows and card rows
- Home: shortcut tiles, item-row cards and mix cards
- Explore: cards and Popular picks

Each of these wires its menu only through shellPressable's onLongClick. A mouse reaches that only by press-and-hold, and none of them draws a More button. Upstream opened the same menu on right-click. Queue rows and listening-page top-song rows have no item menu at all. Right-click survives only on the collection TrackRow, its header, and artist-page items. Podcast pages have More buttons but no right-click. The prior audit logged the Home part as MINOR (home-ui.md:144). Search makes it a common desktop path.

**Evidence:**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellComponents.kt:99-125` – shellPressable: combinedClickable with no secondary click
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/menu/ContextMediaMenu.kt:212-238` – the public onSecondaryClick. Its comment at :231 says awaitFirstDown accepts only the primary button on desktop.
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:567`, `:598`, `:662` – long click only, with no More glyph
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHome.kt:457`, `:647`, `:704`; `ShellComponents.kt:250`, `:297` – long click only
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellExplore.kt:339`, `:382` – long click only
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:329-332` – QueueRow has no menu
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:636` – tap only
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/SearchContent.kt:1417`, `:1499`; `YTItemCards.kt:293`, `:806`; `SpeedDialGrid.kt:431` – upstream had right-click
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/SearchScreen.kt:133`, `HomeContent.kt:217` – the slots route desktop to Shell
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/SearchResultsList.kt:82-85` – the host opens the menu at the cursor
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellCollection.kt:1271-1273`, `:1343` – TrackRow: long press starts selection, and right-click opens the menu through a separate inner handler

**User impact:** On desktop, a listener cannot right-click a search result to add it to a playlist, play it next or go to the artist, which every desktop music app supports.

**Fix (corrected):** Do not add onSecondaryClick(onLongClick) inside shellPressable. The outer handler would consume the secondary down first, so right-click on TrackRow (and possibly ShellArtist) would start selection instead of opening the menu. Instead, either add a separate secondary-click parameter to shellPressable, or add an explicit `.onSecondaryClick` at the Search, Home and Explore call sites. Add a hover-revealed More button to ResultRow and the card rows on desktop. Give QueueRow a long-press and right-click menu.
- Effort: S
- Hook lines: 0

### ux-shell-04 · medium · Phone Now Playing lacks Spotify's swipe and source link

- **Platforms:** Android
- **State:** TURTLE
- **Reach:** Every Android listener who opens the full player.
- **Verification:** corrected, downgraded from high to medium.
  - Code verifier: the code facts hold, but the album is reachable through More > Go to album, and activeSourceId is not set for ordinary playlist and album queues, so the proposed fix does not work as written.
  - Reach verifier: nothing is broken, since skip, album and artist all have buttons and swipe-on-art is a Spotify habit, so this is a polish gap.

**Claim (corrected):**
- The artwork has no swipe-to-skip, although Shell's mini player has one.
- "Playing from <source>" can be pressed only for the Infinity Mix. The player gives no route back to the playlist or mix the queue came from.
- The title does nothing, and the artist line opens only the first artist.

The album and the first artist can be reached in two taps through More > Go to album and Go to artist. The original claim said the album could not be reached from the player.

**Evidence:**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:542-552` – the art Box has no pointerInput
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:345`, `:372-381` – the mini player swipes to skip
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:533-536` – the source text is pressable only when infinityOn
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:556-560` – the title has no action; the artist line opens the first artist only
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:428-436`; `ShellPlayer.kt:901-902` – Go to artist and Go to album exist
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:28-32`, `:40`, `:44-49` – activeSourceId is set only through ShellQueue.play(sourceId); markSource stores a separate private field
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellCollection.kt:339`, `:395`, `:746-751` – playlist and album pages use onPlayAll and markSource

**User impact:** A listener cannot get back to the playlist that is playing, and cannot thumb through songs on the artwork, which Shell's own mini player teaches.

**Fix (corrected):**
- Expose the markSource or anchor id together with its kind (playlist, album or mix), and route a press on the source text to that page.
- Add a drag on the art that reuses the mini player's threshold.
- Make the title open the album when `song.album?.id` exists.
- Offer an artist chooser when the song has several artists.

The original fix relied on `ShellQueue.activeSourceId` alone.
- Effort: M
- Hook lines: 0

### ux-shell-05 · medium · "Never play" acts in one tap, with no Undo where it happened

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Any listener who opens the Now Playing More menu and taps a Never play row, or taps Less or thumbs-down. It takes a deliberate menu open followed by a mis-tap.
- **Verification:** corrected, downgraded from high to medium.
  - Code verifier: the mechanics hold, but Less and thumbs-down are soft steering rather than blocks, and recovery is reachable, so this is polish. It also found that Never play this song sends a dislike vote to YouTube Music.
  - Reach verifier: a blocked artist's page also has an Unblock chip, and Spotify's own "Don't play this artist" is one tap, so "clearly worse than Spotify" is not established.

**Claim (corrected):** In the Now Playing More sheet on phones and the MORE panel on desktop, "Never play this song" and "Never play <artist>" act in one tap with no confirmation. They skip the song if it is still playing, and they show only the action-less toast "Blocked. Undo it in Settings, Privacy.". "Never play this song" also removes the song from Liked Songs and queues a dislike vote to the listener's YouTube Music account. Recovery is possible through Settings and through an Unblock chip on the artist page, but there is no Undo at the point of the tap. ShellSnackbar already supports Undo, and the queue uses it.

The softer actions have the same gap:
- "Less like this" and Infinity thumbs-down steer rather than block, but they also skip with no Undo.
- The desktop bar's thumbs-down gives no feedback at all.

Like feedback is split. The phone player's Like uses an undo-less toast, while the mini player and desktop bar offer Undo. The "Less like this" toast says "in your mix", yet it appears only outside the Infinity Mix. The original said all four actions work the same way and that the toast shows for any queue.

**Evidence:**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:449-461` – one tap with no confirmation, then onToast
- `turtle/ui/src/commonMain/composeResources/values/strings_player.xml:28` – "Blocked. Undo it in Settings, Privacy."
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:177-189` – lessLikeThis skips the song
- `shared/src/commonMain/kotlin/com/metrolist/shared/state/SongLikeState.kt:675-690`, `:763-766` – dislike also unlikes the song and queues a DISLIKE vote
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellComponents.kt:354-376` – ShellToast has no action; `:392-416` – ShellSnackbar supports Undo
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:206-213` – the queue uses Undo
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:566-574` – the Less toast appears only when the Infinity Mix is off; the phone Like uses a toast
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:412`, `:793`; `ShellDesktop.kt:695` – rememberLikeSnackbar
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:791` – desktop InfinityThumbs has no onFeedback
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellArtist.kt:548-553` – Unblock chip
- `shared/src/commonMain/kotlin/com/metrolist/shared/settings/BlockedContent.kt:205-229` – unblockArtist is public
- `turtle/ui/src/commonMain/composeResources/values/strings.xml:54` – "Got it, less like this in your mix"

**User impact:** A mis-tap silences an artist across the app, and for a song also changes the listener's YouTube Music account. Recovering means leaving the player, and feedback behaves differently from screen to screen.

**Fix:** In turtle/ui only:
- Show ShellSnackbar with Undo for the block and dislike actions. Undo calls `BlockedContent.unblockArtist` or `SongLikeState.removeDislike` and returns to the skipped song. To restore the liked state, capture it before the dislike.
- Use rememberLikeSnackbar for the phone Like.
- Pass onFeedback on desktop.
- Reword the Less toast, for example "You'll hear less like this".
- Keep ShellToast only for neutral confirmations.
- Effort: S
- Hook lines: 0

### ux-shell-06 · medium · Play next and Add to queue act on the song already playing

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Any listener who taps either item in the Now Playing More menu.
- **Verification:** confirmed. Code verifier: both callers pass the playing song. The tap inserts a duplicate of the current song, or does nothing when preventDuplicateTracksInQueue is on, and it shows no confirmation. Queue rows have no menu, though drag reordering does exist.

**Claim:** e8dfb87bb put Play next and Add to queue in the Now Playing More menu, which always targets the current song. Both actions re-queue the track that is already playing, and neither shows a confirmation. Queue rows, where "play this next" would make sense, have no menu at all.

**Evidence:**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:415-441` – playNext and addToQueue on `song`, then onDone()
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:502`, `:986`; `ShellDesktop.kt:645-650` – both callers pass the current song
- `shared/src/commonMain/kotlin/com/metrolist/shared/playback/MusicQueue.kt:213-228`; `shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:687` – duplicate entry, or nothing when dedupe is on
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:300-354` – QueueRow: tap, remove and reorder only

**User impact:** Two actions that look useful add a duplicate nobody wants, silently. The useful one-tap version on queue rows is missing.

**Fix:**
- Remove Play next from ShellMoreActions, or relabel it "Play again after this".
- Keep Add to queue only with a "Added to queue · Undo" snackbar.
- Give QueueRow a long-press and right-click menu with Play next (via editor.reorder), Go to artist, Add to playlist and Like.
- Add a "Next from <source>" heading to the queue.
- Effort: S
- Hook lines: 0

### ux-shell-07 · medium · The listening page is a dead end, and its charts are silent to screen readers

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Every listener who opens the listening page. The accessibility parts affect screen-reader users.
- **Verification:** corrected. Code verifier: the UI claims hold, but "Imported history counts too" is not false, because MetrolistHistoryImport runs at startup; only the Spotify and ListenBrainz importers lack an entry point, so that part is minor.

**Claim (corrected):**
- Top artists and Top albums rows are text only, with no artwork, click or menu.
- Top song rows play on tap but have no long-press menu. Their accessible label is the title, which hides the artist and play count.
- The by-hour and by-weekday bars have no semantics.
- Play, Shuffle, Show all and Retry are ShellChips, which announce as tabs.
- The page is titled "Your listening", while every entry point says "Statistics".

The empty-state line "Imported history counts too" is true for upstream Metrolist history, which is imported automatically. The Spotify and ListenBrainz importers, however, have no listener entry point.

**Evidence:**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:677-704` – RankBlock is text only
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:634-637` – tap only, with label = title
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellComponents.kt:123`, `:162` – the label overrides contentDescription; ShellChip uses Role.Tab
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:520-563` – the bars have no semantics
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:309`, `:603-608` – chips used as buttons
- `turtle/ui/src/commonMain/composeResources/values/strings_listening.xml:3`, `:70`; `shared/src/commonMain/composeResources/values/strings.xml:2901`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:114-116`; `TurtleRuntime.kt:149` – history.runOnce() imports upstream history

**User impact:** The page reads like a report rather than a way back into the music. Screen-reader users get headings with nothing usable under them.

**Fix:**
- Make RankBlock rows open the artist or album, show artwork, and give them the song long-press menu.
- Use a 48 dp Role.Button style instead of chips.
- Give each bar group a merged contentDescription, for example "Most listening at 21:00, 14 plays".
- Add a Spotify history import or adjust the copy.
- Align the page title with its entry label.
- Effort: M
- Hook lines: 0

### ux-shell-08 · medium · Albums and playlists on Home and Explore cannot be played from their card

- **Platforms:** desktop, Android
- **State:** UPSTREAM-HIDDEN
- **Reach:** Any listener browsing album, playlist or artist cards on Home, Explore or Search. It is most noticeable on desktop.
- **Verification:** confirmed. Code verifier: HoverPlayButton is drawn only for SongItem, and both hosts wire HomeSlot.onPlayAlbum but Shell never reads it; album play stays reachable through the long-press menu, so this is a one-click gap.

**Claim:** Shell draws a Play button only on SongItem cards. Album, playlist and artist cards in Home rows, Explore rows and Search card rows can only be opened. HomeSlot already carries onPlayAlbum, onPlaySongs and onShuffleSongs, and Shell never calls them.

**Evidence:**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHome.kt:694`, `:710`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellExplore.kt:336`, `:345`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:667`
- `shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:104-121` – the HomeSlot play callbacks
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/HomeScreen.kt:151`; `androidApp/src/main/kotlin/com/metrolist/android/ui/screens/HomeScreen.kt:271` – both hosts wire onPlayAlbum
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellLibrary.kt:498`, `:814`; `ShellArtist.kt:900` – Shell already uses this pattern elsewhere

**User impact:** Playing a new release takes three steps (open, wait, Play) instead of Spotify's one-click hover Play.

**Fix:**
- In ItemRow (`ShellHome.kt:702-711`) and ExploreRow (`ShellExplore.kt:334-346`), show HoverPlayButton for AlbumItem and call `slot.onPlayAlbum`.
- On desktop show it on hover or focus. On phones show it always for albums, as MixCard does.
- Playlists need a play-playlist callback on HomeSlot.
- Effort: S
- Hook lines: 2

### ux-shell-09 · medium · The mix page and Browse are pseudo-routes, so they close on a tab switch and cannot be linked

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Any listener who opens a Turtle mix and switches tabs or sidebar pages, or whose process is reclaimed.
- **Verification:** confirmed. Code verifier: a tab switch explicitly closes the mix, and the mix state is an in-memory global, while upstream keeps saved per-tab back stacks, so an album pushed from Home survives where a Shell mix does not.

**Claim:** A Turtle mix page is a global variable drawn in place of Home's list, and Browse is an in-memory overlay. Switching tabs, or picking another desktop sidebar page, closes an open mix. Neither survives process death. A mix cannot be deep-linked, shared or reopened from history.

**Evidence:**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellNavigation.kt:243-246` – selectTab calls ShellMixDetails.close()
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:324-326` – the desktop sidebar does the same
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHome.kt:306-312`, `:371-372` – the mix replaces Home's LazyColumn
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellMixDetails.kt:104-122` – in-memory global state
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellBrowse.kt:38-44` – Browse state is not restored after the process is killed
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/navigation/NavigationState.kt:100-133`, `:223-240` – upstream keeps saved per-tab stacks

**User impact:** A listener who opens Daily Mix 2, checks Search and comes back finds the top of Home instead of their mix.

**Fix:**
- Stop closing the mix on tab switch. Close it only when Home is reselected.
- Persist the mix key and the Browse anchor in rememberSaveable state.
- Longer term, add a single `Screen.TurtlePage(kind, key)` route, at 2-3 hook lines.
- Effort: M
- Hook lines: 0 for the first step

### ux-shell-10 · medium · On Android, the Add to playlist sheet does not scale and hides its state from screen readers

- **Platforms:** Android only (corrected from Android and desktop)
- **State:** TURTLE
- **Reach:** Android listeners adding songs to playlists, especially those with many playlists or using TalkBack. Desktop uses upstream's dialog.
- **Verification:** corrected. Code verifier: the code claims hold, but the picker is hooked only on phones, it lists playlists oldest first, and it bypasses upstream's playlistPickerSort setting.

**Claim (corrected):** On Android, Shell's playlist picker lists every editable playlist in a 420 dp list with no find field. Playlists come oldest first, so new ones sit at the bottom. The picker bypasses upstream's PlaylistChooser, which honoured the listener's playlistPickerSort setting, so the hook silently drops a working setting. For screen readers:
- Each row's label is the playlist name, which hides "Already added", "Added" and the song count.
- The tick has no checkbox role or toggle state.

Upstream also had no search, so the missing find field is a gap against Spotify, not a regression.

**Evidence:**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlaylistPicker.kt:96-98`, `:142-149`, `:163-166`
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobilePlaylistActions.kt:80`, `:119` – oldest-first list; the only hook site
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/PlaylistChooser.kt:80-97` – upstream sorting, which the hook bypasses
- `androidApp/src/main/kotlin/com/metrolist/android/ui/MetrolistApp.kt:722`; `shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobilePlaylistWorkflow.kt:274-280`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/layouts/AppLayouts.kt:451` – desktop uses upstream's dialog
- `turtle/HOOKS.md:57` – hook #33 is "on phones"

**User impact:** Adding a song, the most frequent library action, gets slow once a listener has a few dozen playlists, and it is unreliable with TalkBack.

**Fix:**
- Honour playlistPickerSort, or sort by most recently added to.
- Add a find field when there are more than 8 playlists.
- Give PickerRow Role.Checkbox with toggleableState, and drop the label override.
- Consider a pinned Liked Songs row.
- Effort: S
- Hook lines: 0

### ux-shell-11 · low · Shell's player has no haptics, and its own haptics ignore the setting

- **Platforms:** Android
- **State:** UPSTREAM-HIDDEN
- **Reach:** Android listeners using player controls. Listeners who turned haptics off still feel the dial and Infinity haptics.
- **Verification:** corrected. Code verifier: the player gap is real, but "only three places" is wrong, because settings controls and library drag use the settings-gated haptics and tab switches keep upstream's haptic; the dial and Infinity bypass the haptics setting.

**Claim (corrected):** Shell's player has no haptics on Like, Play/Pause, skip, the queue's swipe-to-remove threshold or the mini player's swipe. Upstream's PlayerBottomControls fires PRESS and TOGGLE on those controls. Shell does use settings-gated haptics in Library drag and in its settings toggles and sliders. Tab switches keep upstream's haptic. The Discovery dial and Infinity thumbs call LocalHapticFeedback directly, so they ignore the listener's haptics setting.

**Evidence:**
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerBottomControls.kt:120-196` – upstream haptics
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:625`, `:653`; `ShellInfinity.kt:454-465` – raw LocalHapticFeedback
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsControls.kt:155-202`, `:343-364`; `ShellSettingsPage.kt:251-262`, `:438-448`; `ShellLibrary.kt:237`, `:307`, `:508` – other Shell haptic uses
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:357-410` – SwipeToRemove has no haptic
- `androidApp/src/main/kotlin/com/metrolist/android/ui/Navigation.kt:197` – the tab-select haptic still fires
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:204` – the haptics setting is exposed in Shell

**User impact:** The player feels flatter in the hand than the app it replaced, and swipe thresholds give no physical cue.

**Fix:**
- Use rememberMetrolistHaptics() in LikeButton, PlayPauseButton, the mini player skip, SwipeToRemove and the art swipe.
- Move the dial and Infinity haptics onto rememberMetrolistHaptics() as well.
- Effort: S
- Hook lines: 0

## Strengths

- Browse is a stable tab on phones and a sidebar row on desktop. It is anchored to the route history, keeps its scroll under pages opened from it, and closes on system Back before upstream's handler runs (`ShellBrowse.kt:168-189`, `ShellNavigation.kt:203-230`).
- There is one app-wide snackbar with an Undo action and accessibility-aware timeouts that pause on hover (`ShellComponents.kt:392-479`). Queue removal and Clear use it properly, settling the previous undo before showing a new one (`ShellPlayerSheets.kt:206-213`).
- Queue editing is complete and accessible. It supports swipe to remove and drag to reorder, plus the same edits as screen-reader custom actions. All edits are keyed by song occurrence so rows keep their identity (`ShellPlayerSheets.kt:185-201`, `319-324`, `360-407`).
- Collection pages draw upstream's selection, search, reorder, pagination and empty-state pieces inside Shell's layout. Every track row has a visible More button and a right-click menu (`ShellCollection.kt:250-542`, `1273`, `1343`).
- Explore distinguishes pending, failed and offline, and offers Retry instead of placeholders that pulse forever. Its labels are read up front to avoid JVM resource deadlocks in lazy items (`ShellExplore.kt:131-159`, `187-192`, `269-285`).
- The listening page is honest by construction. It counts listens, not starts. It leaves out rates below a sample floor and capped streaks rather than showing wrong numbers. Its plurals are read outside lazy items (`ShellListening.kt:191-209`, `443-469`).
- Motion has a purpose:
  - Skip transitions are directional (`ShellPlayer.kt:338-342`).
  - The staggered rise-in is limited to the first eight results and plays once per key (`ShellSearch.kt:425-437`).
  - The Discovery dial shows its blend as numbers and confirms with "Up next re-mixed" (`ShellPlayer.kt:620-681`).
- In narrow windows, the desktop three-panel layout falls back to an overlay panel with a scrim and Escape-to-close. The queue keeps its scroll across that switch (`ShellDesktop.kt:200-289`).

## Prior audit re-check

| Ref | Status | Note |
| --- | --- | --- |
| home-ui.md [BLOCKER] Desktop Home is replaced wholesale by upstream's placeholder and error screens | still-open | `desktopApp/.../HomeScreen.kt:89-97` still returns HomeLoadingPlaceholder or RetryableError before HomeContent runs. New consequence: while desktop Home loads or fails, Explore shows "Explore fills in once Home has loaded" (`ShellExplore.kt:108-111`), and Search's Browse-all tiles fall back to fixed text searches (`ShellSearch.kt:289-306`). A 2-line guard fixes both. |
| onboarding-controls.md [BLOCKER] First run asks consent for crash reports, then gives no way to switch them off | still-open | `HIDE_PRIVACY = setOf("sentry")` is still at `ShellSettingsTurtle.kt:217`, applied at `:596`. |
| onboarding-controls.md [BLOCKER] The one "just press play" path on a cold profile can end in silence | still-open | `ShellInfinity.applyPicks` (`ShellInfinity.kt:220-225`) still calls play with no onEmpty or onNothing. |
| onboarding-controls.md [BLOCKER] A fresh desktop install beside Metrolist inherits its consent | still-open | `DesktopDataMigration.kt:48`, `:92` still drop only updateCacheSource. `DesktopDataMigrationTest.kt:86` asserts that sentryEnabled is kept. |
| design-a11y.md [BLOCKER] Android system bars follow upstream's light theme while Shell stays dark | still-open | `Theme.kt:66-72`, `:130-133` are unchanged. themeMode still defaults to AUTO (`Settings.kt:323`). `TurtleUiSlots.colorScheme` returns null when not dark (`TurtleUi.kt:34`). |
| home-ui.md [MAJOR] On a phone no shortcut tile has a visible Play button | still-open | `ShellComponents.kt:259` still draws HoverPlayButton(hovered, ...). |
| home-ui.md [MAJOR] Tapping a song tile in the grid yields a one-song finite queue | still-open | `ShellHome.kt:266-267` still calls slot.onItemClick(item). |
| home-ui.md [MAJOR] No provider row says why it is there / No row offers See all | still-open | HomeSectionTitle takes only a title (`ShellHome.kt:655-664`), and ItemRow passes no label or action (`:668-686`). |
| home-ui.md [MAJOR] "More like X" rows cannot be opened | still-open | MixTile is the only caller of ShellMixDetails.open (`ShellHome.kt:637`). moreLike is a plain ItemRow (`:522-525`). |
| home-ui.md [MAJOR] Shell Home has no refresh or retry when YouTube fails | still-open | OfflineCard is text only (`ShellHome.kt:722-733`). |
| home-ui.md [MAJOR] Mix card white titles / tint keyed to position | still-open | Titles are Color.White over artwork at alpha 0.55 (`ShellComponents.kt:301-308`). The tint is `MIX_TINTS[i % size]` (`ShellHome.kt:196`). |
| home-ui.md [MAJOR] All and Music chips identical / Mixes chip shows the wrong rows | still-open | `ShellHome.kt:300`, `:513` still treat ALL and MUSIC together. Under Mixes, moreLike (`:522`) and the shortcut grid (`:413-466`) still render. |
| home-ui.md [MAJOR] Hiding a mix gives no confirmation and no undo | still-open | MixMenu still hides and dismisses with no feedback (ShellHomeFeedback.kt). |
| home-ui.md [MAJOR] Provider rows offer no "Not interested" | still-open | `ShellHome.kt:699` still bypasses ShellHomeFeedback.openMenu for HOME_YOUTUBE. |
| player-queue.md [MAJOR] Starting a radio keeps the previous queue's Turtle identity | still-open | `ShellActions.startRadio` (`ShellQueue.kt:168-173`) never clears the anchor, and active() keys on it (`:34`). |
| player-queue.md [MAJOR] Lyrics timing cannot be corrected at all: both offsets are unreachable | changed | e8dfb87bb exposed the global offset (`ShellSettingsTurtle.kt:212`), but Shell's lyrics never read it, so the control is inert (ux-shell-02). The per-song offset still has no Turtle caller. |
| player-queue.md [MAJOR] Negative feedback has no undo anywhere | still-open | Thumbs down, Less like this and both Never play actions still use ShellToast (`ShellComponents.kt:354-376`; `ShellPlayerSheets.kt:449-461`; `ShellInfinity.kt:458-462`). See ux-shell-05. |
| player-queue.md [MAJOR] Sleep timer shows no remaining time, no fade-out | still-open | calm() strips remainingMs (`ShellQueue.kt:103-107`). fadeOut is false on phone (`ShellPlayer.kt:903`) and desktop (`Main.kt:991`). Presets only (`ShellPlayerSheets.kt:465-476`). |
| player-queue.md [MAJOR] Seek bar and volume slider cannot be used from the keyboard | still-open | ShellSeekBar (`ShellPlayer.kt:276-290`) has no focusable or key handling. |
| design-a11y.md [MAJOR] ShellChip is a 32 dp target and announces itself as a tab even when it is a button | still-open | Still Role.Tab at 32 dp (`ShellComponents.kt:157-165`). 463a5b79b adds four more button uses (`ShellListening.kt:309`, `603-608`). |
| design-a11y.md [MAJOR] Shell's entire UI is English-only | still-open | composeResources holds only `values/` (17 files, about 579 strings). strings_listening.xml is English only. |
| design-a11y.md [MAJOR] No reduced-motion support anywhere in Shell | still-open | No reduced-motion read under turtle/ui. Infinite transitions remain (`ShellComponents.kt:184-192`, `ShellSearch.kt:513-530`). |
| player-queue.md [MAJOR] Lyrics are never prefetched | not-checked | Not re-verified in this pass. |
| player-queue.md [MAJOR] Smart Shuffle findings (three majors) | not-checked | Outside the surfaces re-read in this pass. |

## Refuted

No findings in this area were refuted.
