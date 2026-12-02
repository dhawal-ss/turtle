# Review of the 12 commits since the prior audit

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

I reviewed all 12 commits in `09ae8be75..463a5b79b` line by line. The upstream changes follow the ledger. There is one new hook line, #72: a single line with fully qualified names at `StatisticsScreen.kt:231`. Summing the HOOKS.md Lines column gives exactly the stated 86, which leaves 3 lines under the cap of 90. The two behavior-patch amendments (#15, #17) are recorded, but #15 understates what changed.

The new code is generally well engineered. It has keyset paging that is safe across tied timestamps, a moods loader that is isolated and keyed on region, a search block fix that is tested and fails open, and ranking moved off the UI thread.

Most of the risk is in what the commits claim, not in crashes:

- e8dfb87bb brings back the global lyrics offset control because Shell "still applies the stored offset". It does not. Shell's lyrics use only the per-song offset, so the slider does nothing. Few listeners touch it, so this is medium, not high.
- 5a50f174b says one damaged field now costs only that field. A damaged track key still throws out of the whole decode.
- 394869c10 says it stops work while nothing is on screen. Only desktop provides the visibility signal, so the Android mini player still polls the position 4 times a second with the screen off.

The most serious new problem is in 463a5b79b. The listening page replaces upstream's statistics screen on Android and desktop (iOS keeps upstream's page). It reads Turtle's play_event log, which no History delete reaches and which has no way to delete a play recorded on the device. A song the listener deleted, or a history they cleared completely, keeps counting: permanently in All time, and in shorter windows until it ages out. Before this commit, upstream's page reflected the delete. The page also drops upstream's artwork, item menus, custom date ranges, detail views and sharing. Its Play and Shuffle controls are announced as tabs.

The car-stall fix (ca30f08d2) is plausible, but no test covers the Android adaptive path that stalled.

Of the 23 prior blockers, search-1 is fixed, taste-ranking-1 and events-history-2 are partly fixed, and inherited-playback-1 has changed. These commits leave the rest untouched.

## Findings

### new-commits-01 · high · Listening page ignores History deletes: a deleted or cleared play keeps counting (463a5b79b)

- **Platforms:** Android, desktop (Windows, macOS, Linux). iOS keeps upstream's page.
- **State:** TURTLE
- **Reach:** Common. Any listener who deletes History entries (select-all included), then opens 'Your listening' from the phone account menu or the desktop sidebar.
- **Verification:** confirmed.
  - Code: "the stored rows would come back" even with a refresh, because no LOCAL delete on play_event exists, and upstream's stats read the `event` table that deletes act on.
  - Reach: confirmed, with the claim narrowed. "Indefinitely" holds for All time; shorter windows drop the play as they move, and the 5-minute cache gap matters today only for removed imported history.

**Claim.** 463a5b79b routes upstream's statistics screen, on every Shell platform, to a page built from Turtle's play_event log. History deletes, select-all included, remove only upstream event rows, and play_event has no delete for LOCAL plays. A play the listener deleted keeps counting: permanently in All time, and in the shorter windows until it ages out. Upstream's page read the event table, so this is a regression. Separately, `historyReadingChanged` does not clear TurtleListening's 5-minute kept summaries. After an imported source is removed, its plays can stay on the page for up to 5 minutes. (The original claim said "indefinitely" for all windows and stressed the cache gap.)

**Evidence**
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/StatisticsScreen.kt:231`: the hook returns Shell's page before upstream's page reads its history.
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:51`: the slot is always installed by Shell.
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleListening.kt:148-175`: `compute()` folds every play_event row from `db.playsAfter`, with no exclusion.
- `shared/src/commonMain/kotlin/com/metrolist/shared/db/HistoryStore.kt:537-555`: `deleteHistoryEntries` deletes only upstream event rows. Callers are `PlayHistoryRepository.kt:340`, `HistoryRepository.kt:368` and `MobileHistoryScreen.kt:157`.
- `shared/src/commonMain/kotlin/com/metrolist/shared/db/HistoryStats.kt:102` and `daos/SongDao.kt:250-254`: upstream stats read FROM event, so deletes used to change them.
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:303`: the only DELETE on play_event, keyed by source.
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:701`: `removeImportedHistory` rejects `EventSource.LOCAL`.
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:711-723`: `historyReadingChanged()` never touches TurtleListening (5-minute kept summaries at `TurtleListening.kt:114, :134, :233`).
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:187, :305-309`: the page loads with `force=false`. Only Retry after a failure forces a reload.
- `turtle/docs/plans/2026-11-29-performance-and-explore.md:177-200`: stored rows are read "as they are".
- `turtle/HOOKS.md:22`: the current total is 86 hook lines.

**User impact.** A listener deletes a song they don't want linked to them, or clears their whole history. They open 'Your listening' and the song is still a top song, with its play count, in All time. Spotify and Apple both reflect a history removal, and so did the page this one replaced.

**Fix.** Pick one option.
- (a) 3 hook lines. Add a nullable seam in `HistoryStore.deleteHistoryEntries` that passes the deleted rows' songId and timestamp to a new `TurtleRuntime.forgetPlays`. Back it with `PlayEventStore.deleteMatching(trackKey, startedAt ± tolerance)` and the matching DELETE, then call `historyReadingChanged()`. This brings the ledger to 89 of 90. Only this option makes History deletes reach the page, as upstream's page did.
- (b) 0 hook lines. Add 'Remove from your listening' on top-song rows and a 'Clear listening history' setting, both backed by the same store delete.

Either way, add `TurtleListening.invalidate()` and call it from `historyReadingChanged()`.
- Effort: M
- Hook lines: 3 for (a), 0 for (b)
- Prior ref: events-history-3

### new-commits-02 · medium · The lyrics offset control e8dfb87bb brought back does nothing in Shell's lyrics

- **Platforms:** Android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** Uncommon. Only listeners who move the Global lyrics offset slider, and they hit it every time. Shell has no per-song offset control either, so no listener can correct lyrics sync in Shell.
- **Verification:** corrected (high to medium).
  - Code: confirmed. "A repo-wide grep finds Settings.globalLyricsOffsetMs read in only two places, both upstream."
  - Reach: corrected. "Adjusting a lyrics offset is a deliberate, minority action, not a common path," so this is a dead-control polish bug.

**Claim.** e8dfb87bb re-exposed the Global lyrics offset slider in Shell Settings. Its comment and commit message say Shell's lyrics still apply the stored value. They do not. `ShellLyricsFor` passes only the per-song offset: `uiState.lyricsOffsetMs` on phones and `LyricsState.currentLyricsOffsetMs` on desktop. Both come from `LyricsRepository.getLyricsOffset`. Nothing under `turtle/` reads `Settings.globalLyricsOffsetMs`. Moving the slider changes nothing in Shell's lyrics: not the active line, not the word sweep, and not tap-to-seek. (The original rated this high and common.)

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:209-212`: the comment claims the value is applied, and `KEEP_LYRICS_BEHAVIOR` includes `globalLyricsOffset`.
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/LyricsSettingsRegistration.kt:90-98`: the editor writes `settings.globalLyricsOffsetMs`.
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:605-615`: `offsetMs = services.lyricsOffsetMs()` only.
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:885, :891`; `ShellDesktop.kt:569`; `desktopApp/.../Main.kt:991`; `desktopApp/.../LyricsState.kt:127-129`: the per-song value is wired in on each platform.
- `shared/src/commonMain/kotlin/com/metrolist/shared/repository/LyricsRepository.kt:720`: `getLyricsOffset = savedLyricsOffset(videoId)`.
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellLyrics.kt:273-277, :329, :337`: the active line, SyncedLine and tap-to-seek have no global term.
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/lyrics/LyricsView.kt:262-263` and `LyricsDeadlinePosition.kt:258`: the only consumers of the global value are upstream code.

**User impact.** A listener whose lyrics run early or late (for example over Bluetooth) moves the slider, and nothing changes.

**Fix.** In `ShellLyricsFor`, pass `offsetMs = LyricsUtils.combinedLyricsOffsetMs(services.lyricsOffsetMs(), Settings.shared.globalLyricsOffsetMs)`. That one change covers the active line, SyncedLine and tap-to-seek. Correct the comment at `ShellSettingsTurtle.kt:209-211`. Add a headless test where a non-zero global offset moves the active line.
- Effort: S
- Hook lines: 0

### new-commits-03 · medium · One malformed track key still wipes every taste control, despite 5a50f174b's per-field decode

- **Platforms:** all
- **State:** TURTLE
- **Reach:** Edge case. The stored text must have a lessTracks or recent item with no ':', for example after a truncated write or a partial restore.
- **Verification:** confirmed.
  - Code: "ArtistKey (Track.kt:60) has no validating init, so TrackKey is the only value class affected." The test damages a float, a pair and the posterior, never a track key.

**Claim.** 5a50f174b says each field is read on its own. `lessLikeThisTracks` and `recent` still map raw strings through `::TrackKey`, whose init calls `require(':' present)`. One damaged key throws out of the field. The outer `runCatching` then returns null, `restoreTasteState` starts from defaults, and the next save writes the empty state over the stored text.

**Evidence**
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteState.kt:68, :81`: `::TrackKey` mapping.
- `turtle/engines/core/src/commonMain/kotlin/app/turtleplayer/core/Track.kt:15-16`: `require(value.indexOf(':') > 0)`.
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteState.kt:48, :82`: a single outer `runCatching`.
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:754-755`: `importState` returns false.
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:725-735`: restore falls back to defaults, and a later save overwrites the stored text.
- `git show 5a50f174b -- TasteEngineTest.kt`: no case with a bad track key.

**User impact.** Every mute, every 'less like this', every dismissed shelf and the exploration state are lost permanently, with no warning.

**Fix.** Parse safely: `mapNotNull { s -> s.takeIf { it.indexOf(':') > 0 }?.let(::TrackKey) }` for both fields. Add a test with a key that has no colon. Before any save, keep unreadable text under a backup pref key.
- Effort: S
- Hook lines: 0
- Prior ref: taste-ranking-1

### new-commits-04 · medium · Android still polls the playhead 4 times a second with the screen off: 394869c10 gates only desktop

- **Platforms:** Android, Android tablet
- **State:** TURTLE
- **Reach:** Every listener. It applies whenever music plays with the screen off or the app in the background.
- **Verification:** confirmed.
  - Code: "Shell's 4 Hz poll partly undoes" upstream's deliberate 1 s backoff when the process is not STARTED. The commit message says phones are unchanged, so it is honest about scope.

**Claim.** `shellVisible()` reads `LocalVisualWorkActive`, whose default is always visible. Only desktop provides a real flow. On Android, the `rememberLivePosition` loop in ShellMiniPlayer (`delay(250)` and then `currentPositionMs()`) ignores the lifecycle. It keeps reading ExoPlayer's position while the activity is stopped, and nothing is drawn.

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellVisibility.kt:16-23`
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/VisualWork.kt:7-9`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/window/WindowVisibility.kt:74`: the only provider.
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:129-144`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:354-360`
- `androidApp/src/main/kotlin/com/metrolist/android/playback/PlayerConnection.kt:1559`
- `androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt:992-1021` and `PlaybackPollingPolicy.kt:111-112`: upstream's backoff.

**User impact.** Battery cost in the most common listening state, with the phone locked.

**Fix.** In `ShellVisibility.kt`, also require the lifecycle to be at least STARTED (`LocalLifecycleOwner.current.lifecycle.currentStateAsState()`). Desktop behavior does not change.
- Effort: S
- Hook lines: 0

### new-commits-05 · medium · Car-stall prefetch fix has no test on the adaptive path, and briefly overlaps ramp-up reads (ca30f08d2)

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Common. It applies to Android audio streams on every track start, skip and seek. The overlap needs a post-probe limit above 128 KB. Desktop has no adaptive target.
- **Verification:** corrected.
  - Code: "the duplication is bounded to roughly one window per start or seek, not ongoing, and it disappears entirely when L ≤ 128 KB". The test gap is real.

**Claim.** The amendment to behavior patch #15 has no test on the path it changes. `WholeTrackStreamTest.stream()` passes no `targetRequestDurationMs`, so the adaptive split and the lead window never run under test. The file was last touched in 99ccd36dd. No test asserts that a demand read can't join a larger in-flight background range. When the limit L is above 128 KB, the doubling ramp does not line up with the background grid, so one read can download up to about one window twice. That happens about once per start or seek. HOOKS.md #15 says "one line", but about 6 code lines changed. Its "Covered by WholeTrackStreamTest" holds only for the whole-track behavior. The larger remaining risk, which the commit admits, is that three background ranges still share the slow link with demand reads. (The original described the double download as ongoing until realigned.)

**Evidence**
- `shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/ffmpeg/HttpRangeInputStream.kt:85-86, :300-332, :344-365, :409-438, :601-605`
- `androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt:3983`: a 2 s audio target, set only on Android.
- `turtle/bridge/src/desktopTest/kotlin/app/turtleplayer/bridge/WholeTrackStreamTest.kt:43-50`
- `turtle/HOOKS.md:109`

**User impact.** The stall (a pause of seconds in every song, in the car) was not reproduced, and nothing guards against it coming back.

**Fix.** Add a test case with `targetRequestDurationMs` set and a throttled server. Assert that each demand read stays within its own size budget and that no byte range is requested twice. Align the grid with the ramp. Correct the line count and coverage claim for HOOKS.md #15.
- Effort: M
- Hook lines: 0 (behavior patch only)
- Prior ref: inherited-playback-1

### new-commits-06 · medium · The page that replaced upstream statistics drops artwork, menus, custom ranges, detail views and sharing (463a5b79b)

- **Platforms:** Android, desktop (Windows, macOS, Linux)
- **State:** UPSTREAM-HIDDEN
- **Reach:** Common. Every listener who opens the page.
- **Verification:** corrected.
  - Code: "The empty-state point fails", because `MetrolistHistoryImport.runOnce` imports upstream history at startup. "Item navigation" overstates what upstream did: it opened menus for artists and albums rather than navigating.

**Claim.** The slot passes only `onNavigateBack`, `modifier` and `bottomContentPadding`. That makes these upstream features unreachable: share-as-image, the calendar mode and custom date-range picker, the per-section detail views, item menus, and artist and album artwork. In Shell, Top artists and Top albums are inert text rows with no artwork. Song rows only play, with no menu. Periods are limited to five rolling windows. (The original also faulted the "Imported history counts too." copy; that copy is accurate.)

**Evidence**
- `shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/StatisticsScreen.kt:216-231, :502, :764, :947`
- `androidApp/src/main/kotlin/com/metrolist/android/ui/screens/settings/StatsScreen.kt:65-99, :221-227`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:404-417` (WindowChips), `:633-674` (TopSongRow), `:678-703` (RankBlock)
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/MetrolistHistoryImport.kt:15-40`, `TurtleRuntime.kt:149`

**User impact.** Listeners lose capabilities the previous page had: menus on top items, picking a month, and sharing. Wrapped and Replay are rich, visual and tappable.

**Fix.** Make artist and album rows open Shell's existing navigation, and resolve artwork the way Home already does. Add calendar windows ('This month' and 'Last month'). Render a Totals and Top-5 card to an image for the platform share.
- Effort: L
- Hook lines: 0
- Prior ref: events-history-4

### new-commits-07 · medium · Listening page accessibility: charts invisible to screen readers, Play and Shuffle announced as tabs, 32 dp targets (463a5b79b)

- **Platforms:** Android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** Edge case for screen-reader users. The 32 dp targets affect every touch user of the page.
- **Verification:** confirmed.
  - Code: "ShellExplore's ExploreFailed avoids chips for exactly this reason", and every cited line says what the finding claims.

**Claim.** The 'When you listen' bar charts are bare Boxes with no semantics. Play, Shuffle, Show all and Try again are ShellChips with `Role.Tab` and `selected=false`, so screen readers announce them as unselected tabs. Each is 32 dp tall. In each StatTile the value and the label are separate nodes. Song rows that can't play give no cue why.

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:522-563` (Bars), `:309, :603-605, :608` (chips), `:483-497` (StatTile), `:636` (unplayable rows)
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellComponents.kt:101-125, :156-164`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellExplore.kt:275-277`

**User impact.** Blind and low-vision listeners can't read their listening patterns, and they hear actions announced as navigation tabs. The small targets are hard to hit on any phone.

**Fix.** Give each chart a `clearAndSetSemantics` summary. Use Role.Button controls with a 48 dp minimum height. Merge each StatTile's nodes. Give unplayable rows a state description.
- Effort: S
- Hook lines: 0

### new-commits-08 · medium · Explore's category grid can swap from flat to grouped on first open; repeats vanish from later groups (156b12217)

- **Platforms:** Android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** Common. It applies to the first Explore open in each app process: always when signed out, and as a race when signed in.
- **Verification:** corrected.
  - Code: "'On each cold start' is too broad". The mis-tap risk is plausible but not demonstrated, and the cross-page dedupe is deliberate and documented.

**Claim.** On the first Explore open in a process, the grid can render YouTube's flat genre list and then be replaced by the grouped Moods & genres page when that load lands. The moods load starts only when Explore is first drawn and is kept only in memory. When signed out, Home already carries the flat list, so the swap always happens. When signed in, it depends on which load finishes first. Separately, `MoodsMapping.from` drops repeats across the whole page, so a category listed in two groups appears only in the first. That contradicts the `genreGrid` comment. (The original said this happens on every cold start.)

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellExplore.kt:114-116, :129-135, :170-171, :184-186, :225-234`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellBrowse.kt:130-135`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleMoods.kt:69-77, :88-114`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:666-672`

**User impact.** Explore's first screen visibly reshuffles soon after it appears, which can cause a mis-tap. A mood the listener expects under one heading can be missing.

**Fix.** Show placeholders until the moods load succeeds or fails, and use the flat list only after a failure. Persist the last moods page in the Turtle pref table with its context key. Remove repeats within each group only, not across the page.
- Effort: S
- Hook lines: 0

### new-commits-09 · low · Listening figures: artist names follow the last play's raw spelling; the new-artist SQL and docs disagree with isListen (463a5b79b)

- **Platforms:** all
- **State:** TURTLE
- **Reach:** Edge case.
- **Verification:** confirmed.
  - Code: "the name is overwritten on every listen", so the intended most-listened spelling is never achieved, and the plan's "same rule" sentence is false.

**Claim.** `artist.listens > artist.namePlays` is always true right after the increment, so the page shows the raw `primaryArtist` of the most recent listen, possibly a channel spelling such as 'ColdplayVEVO'. `artistsFirstHeardSince` counts a listen only as `ms_played >= 30 s`, while `isListen` also accepts completion of 50% or more. The KDoc calls the hour, weekday and day counts "plays", but they count listens.

**Evidence**
- `turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningStats.kt:56-63, :201, :214-221, :236-240`
- `turtle/engines/core/src/commonMain/kotlin/app/turtleplayer/core/Track.kt:64, :71, :89`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:383-390`
- `turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/PlayEvent.kt:107`
- `turtle/docs/plans/2026-11-29-performance-and-explore.md:197-199`

**User impact.** A top artist can appear under an odd channel spelling. The new-artist count can be off for listeners of very short tracks.

**Fix.** Track listens per spelling and show the most-listened spelling, cleaned. Add the completion rule to the SQL. Correct the KDoc and the plan sentence.
- Effort: S
- Hook lines: 0

### new-commits-10 · low · Commit messages and ledger overstate or misplace changes (394869c10, ca30f08d2, 463a5b79b)

- **Platforms:** all
- **State:** N/A
- **Reach:** Developer-only.
- **Verification:** corrected.
  - Code: all three inaccuracies are real. "Behaviour patches do not count toward the hook budget", so the #15 error does not distort the budget control.

**Claim.** (1) 394869c10's message describes the drive-log heartbeat change, but that code is in 7e6a83f08. (2) HOOKS.md #15 calls the amendment "one line". About 7 code lines and 15 KDoc lines changed, and the same cell later describes "two changes". #15 is a behavior patch, so this does not affect the 90-line budget. (The original said it did.) (3) HOOKS #72 and 463a5b79b say "on every platform", but iOS reaches upstream's StatisticsScreen with no slot set.

**Evidence**
- `git show 394869c10 --stat` (3 files: UpstreamBlocks.kt, ShellVisibility.kt, ShellQueue.kt) and `git show 7e6a83f08` (heartbeat loop)
- `turtle/HOOKS.md:22-25, :95, :109`
- `shared/src/iosMain/kotlin/com/metrolist/shared/MainViewController.kt:438`, `shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobileApp.kt:1286`, `MobileStatisticsScreen.kt:88`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:51`

**User impact.** None for listeners. It misleads anyone who later audits the car stall or the ledger.

**Fix.** Correct the #15 line count. Change #72 and the plan to say "Android and desktop (iOS keeps upstream's page)". Note in the plan that the heartbeat change is in 7e6a83f08.
- Effort: S
- Hook lines: 0

### new-commits-11 · low · Play next and Add to queue in the player's More menu close silently (e8dfb87bb)

- **Platforms:** Android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** Uncommon. A listener picks Play next or Add to queue for the song already playing, from the phone More menu or the desktop MORE panel.
- **Verification:** corrected.
  - Code: "both callers pass the now-playing song", so this is far less common than claimed. The desktop no-op cases are narrow.

**Claim.** In the player's More menu, Play next and Add to queue close the menu with no toast, although `onToast` is in scope and the block actions use it. The menu acts only on the now-playing song. On desktop, the silent no-op cases are narrow: the current song blocked while playing, or a Listen Together guest. A `deviceConnect` intercept forwards the command rather than dropping it. (The original rated reach as common and called the no-ops general.)

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:422-425, :439-440, :447-460`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:986`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:645-650`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/PlayerState.kt:3552-3564`

**User impact.** There is no 'Added to queue' confirmation, which Spotify and Apple both show.

**Fix.** Add strings `shell_np_queued_next` and `shell_np_queued`, and call `onToast` after each action.
- Effort: S
- Hook lines: 0

## Strengths

- **Hook budget respected and ledger exact.** The Lines column of `turtle/HOOKS.md` sums to 86. #72 is one fully qualified line at `StatisticsScreen.kt:231`, with no imports, as `turtle/AGENTS.md:17-18` requires.
- **Paging that is safe with ties.** 463a5b79b pages the log on a keyset cursor over the whole sort key, so pages neither skip nor repeat plays that share a timestamp (`SqlitePlayEventStore.kt:357-373`). Each page takes the store lock separately, and a test covers ties (`SqlitePlayEventStoreTest.kt:384`).
- **Honest listening figures.**
  - Skip and finish rates are withheld below 20 tracked plays (`ListeningStats.kt:92-99`).
  - A streak the window can't measure is omitted rather than capped (`:282`).
  - Only listens count, not starts (`:201`).
  - Hidden or blocked songs never reach the Play or Shuffle queue (`TurtleListening.kt:217-223`).
- **Isolated moods loader.** 156b12217 gives moods its own loader, keyed on language, country and sign-in, so a failure there cannot fail Explore. It is well tested (`TurtleExploreTest.kt:359-448`).
- **Search filters before ranking.** In dbf815247 a blocked item can't take the top result, and the code does not fall back to an unfiltered page (`TurtleSearch.kt:61, :99-105`). Tests cover both paths (`TurtleSearchTest.kt:69-77`).
- **Ranking off the UI thread.** 7e6a83f08 moves rankRadio, infinityMix and infinityNext onto `Dispatchers.Default` (`TurtleModule.kt:236-245, :610-615`). The commit message openly says the timeout still cannot interrupt scoring.
- **No resource deadlock.** Shell pages read string labels once per page composition, not inside lazy items, which avoids the `runResourceBlocking` deadlock on the JVM (`ShellExplore.kt` ExploreLabels; `ShellListening.kt:213-276`).
- **Drive log keeps the key field.** 67fc92307 clips drive-log events from the middle, so `outputRecoverySignal` survives (`DriveLog.kt` clipEvent).

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| search-1 | fixed | dbf815247 filters before ranking and on output (`TurtleSearch.kt:61, :118`), so `local()` is covered. The page does not re-filter when blocks change mid-session (`ShellSearch.kt:208`). 'Not interested' is still not applied, which the verifiers had already called a separate design question. |
| search-2 | still-open | No commit touches `LibrarySync.kt` or the offline gate. It is still listed under Known, not fixed. |
| taste-ranking-1 | partly-fixed | Per-field decode added, but `::TrackKey` can still throw and discard everything (`TasteState.kt:68, :81`). See new-commits-03. |
| taste-ranking-2 | still-open | The seven generators still have no production caller. Only a narrow resolve was added for top songs (`TurtleListening.kt` playable()). |
| inherited-playback-1 | changed | ca30f08d2 fixes a concrete mechanism (`HttpRangeInputStream.kt:409-415`; 3 s next-track delay). It was not verified in a car, and no test covers the adaptive path. The Bluetooth sessionSuspect latch can still occur. |
| events-history-3 | still-open | There is still no LOCAL delete (`SqlitePlayEventStore.kt:303`, `TurtleRuntime.kt:701`, `HistoryStore.kt:537`). It is now worse, because the listening page shows this log. See new-commits-01. |
| events-history-4 | still-open | `commitHistoryImport` and `removeImportedHistory` have no caller in turtle/ui. (Automatic import of upstream history does run at startup.) |
| events-history-1 | still-open | No 'turtle.db' in shared/, androidApp/ or desktopApp/. The backup still leaves out Turtle's database, which now holds every listening figure. |
| events-history-2 | partly-fixed | Fixed only for the listening page, which groups plays by name-based identity (`ListeningStats.kt:311-312`). Taste and InfinityMix are untouched. |
| code-health-1 | still-open | There are no values-* directories, and about 70 new English-only strings were added (`strings_listening.xml`). |
| code-health-2 | still-open | `AndroidManifest.xml:71-73` still sets allowBackup=true, and the rules exclude neither turtle.db nor turtle-drive.log. |
| privacy-legal-1 | still-open | Same evidence as code-health-2 and events-history-1. |
| library-offline-1 | still-open | The backup zip is untouched, and nothing references turtle.db. |
| release-ops-1 | still-open | No export or import of Turtle's database was added. |
| onboarding-controls-1 | still-open | `HIDE_PRIVACY = setOf("sentry")` is unchanged (`ShellSettingsTurtle.kt:217`, `:596`). |
| home-ui-1 | still-open | Still listed under Known, not fixed. Desktop `HomeScreen.kt` is untouched. |
| spoken-word-1 | still-open | Still listed under Known, not fixed. `TurtleSpoken.kt` is untouched. |
| measurement-1 | still-open | Same root cause as spoken-word-1. PlayerObserver is untouched. |
| design-a11y-1 | not-checked | Theme and system-bar code are untouched. Not re-read. |
| onboarding-controls-2 | not-checked | Onboarding and the cold-start play path are untouched. |
| onboarding-controls-3 | not-checked | Desktop consent and first-run migration are untouched. |
| spoken-word-2 | not-checked | `TurtleSpoken.kt` is unchanged. Its only removal function is `forget(bookId)` (`:350`), which is for books. |
| taste-candidates-1 | not-checked | Candidate retrieval is untouched. |

## Refuted

None. All 11 findings survived verification. Six were corrected in severity or scope (new-commits-02, -05, -06, -08, -10 and -11).
