# Library, offline, playlists, history, import and backup

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

Library, playlists and downloads have not changed since the 26 November audit. ShellLibrary, ShellCollection, ShellPlaylistPicker, ShellDesktop and every upstream backup and download file are untouched in `09ae8be75..463a5b79b`. Every library-offline finding re-checked is still open at HEAD.

All the work since then is on history. Commit `463a5b79b` lets the listener see Turtle's own event log through a well-built listening page. It pages with a keyset cursor, takes the lock per page, keeps each window for 5 minutes and reports skip and streak figures honestly. With the log now visible, its data-quality problems are visible too:

- Metrolist upgraders only: the one-time backfill decodes upstream's UTC timestamps in the device time zone, so every backfilled play is hours off. Date-only rows synced from YouTube land at the bucket's midnight as 30 s listens. That makes a spike in the hour chart and inflates 'Longest session' and 'Replays'. Fresh installs and plays synced after Turtle starts are not affected.
- A play deleted from History still counts on the listening page.
- An Android listener who moves from Metrolist through the in-app backup never gets their history into Turtle. The new app id means restore is the only route, and the one-shot backfill latches on the empty first launch, before the restore can run. The repo's own migration guide promises the opposite.

`turtle.db` is still missing from the backup zip, and there is no export. Android Auto Backup and device-to-device transfer do carry it, and so does Time Machine on macOS. Windows and moves from Android to desktop have no path. The Spotify and ListenBrainz importers still have no entry point. This is a deliberate hold. The empty state's line 'Imported history counts too' is true for the automatic Metrolist import.

`turtle.db` failure handling is thin. On desktop a damaged file silently turns Turtle off. On Android the framework's default error handler deletes the file, so history is lost. On Android, opening and migrating the database can also run on the main thread when the playback service resolves the runtime first.

Compared with upstream, the new page drops calendar and custom periods, item taps and menus, and share. iOS has no Turtle data layer: the bridge has no iosMain and Shell is not loaded, so on iPhone and iPad this whole area is upstream's. The hook budget is 86 of under 90, and most fixes below need no hook lines.

## Findings

### library-data-01 · high · Moving from Metrolist via backup never brings history into Turtle on Android

- **Platforms:** android
- **State:** TURTLE
- **Reach:** common. Every Android listener who follows the documented route: back up in Metrolist, restore in app.turtleplayer. Desktop is not affected, because DesktopDataMigration copies Metrolist's data on first launch.
- **Verification:** corrected.
  - Code: every link in the chain holds at HEAD, and nothing under `turtle/` re-arms the import, so the listener cannot recover.
  - Reach: holds, but taste is not fully cold (liked and library songs from the restored song.db still feed it), and nothing is lost from upstream.

**Claim.** On Android the app id is app.turtleplayer, so a Metrolist listener can only bring data across by restoring upstream's backup zip. TurtleAutoStart is created eagerly and starts the runtime 1 s after every launch, with no onboarding gate. On first launch `runOnce()` runs against an empty upstream event table and writes PREF_DONE anyway. When the listener later restores the backup, which restarts the app, `runOnce()` returns early. None of the restored plays reach `turtle.db`, and nothing clears the pref.

As a result, 'Your listening' stays empty until the listener plays something new, and Jump back in and play-based taste start empty. Meanwhile upstream's History tab shows years of plays. Liked and library songs still feed taste (TurtleRuntime.kt:198-203). `turtle/docs/release.md:116-117` promises the plays are imported "on its next start", which is false. The original claim said taste starts fully cold.

**Evidence**
- turtle/branding.properties:9
- turtle/release/identity.android.gradle:28 (overrides upstream's com.metrolist.music at androidApp/build.gradle.kts:255)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:96, 723-733
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:148-149
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/MetrolistHistoryImport.kt:28, 40-41
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/imports/HistoryImport.kt:90, 157-158
- androidApp/src/main/kotlin/com/metrolist/android/backup/BackupRestoreManager.kt:338-346
- turtle/ui/src/commonMain/composeResources/values/strings_listening.xml:69-70
- turtle/docs/release.md:114-117

**User impact.** A listener moving from Metrolist, the fork's natural audience, restores their backup and sees years of plays in History. 'Your listening' says 'Nothing to show yet', Jump back in is empty, and nothing they do fixes it.

**Fix.** In MetrolistHistoryImport.kt, write PREF_DONE only when `report.committed` is true. Also store the newest upstream event id imported, and re-run at startup when upstream holds older rows beyond that id. The high-water mark is required: without it, a new listener would re-read the whole upstream table on every start. `replaceSource` already makes a re-run atomic and free of duplicates. Caveat: plays restored from after Turtle's first local play are excluded by `before`.
- Effort: S
- Hook lines: 0

### library-data-03 · high · A play deleted from History still shapes 'Your listening' and recommendations

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** common. Any listener who deletes plays in upstream's History on Android or desktop, then opens 'Your listening' or relies on taste-driven Home, radio or Infinity.
- **Verification:** corrected.
  - Code: confirmed. The single delete path touches only upstream's event table, and hook #72 now sends Stats to a page that reads play_event as stored.
  - Reach: corrected the comparison. Neither Spotify nor Apple offers per-play delete. The real defect is that Turtle's two pages disagree and the listener's own delete is ignored on the device.

**Claim.** All three upstream History delete paths (Android, desktop and shared mobile) go through `deleteHistoryEntries`. It deletes only upstream event rows, and optionally the YouTube items too. No code deletes a LOCAL play_event row. The only DELETE is a whole-source `replaceSource`, and `removeImportedHistory` refuses LOCAL. Since hook #72 the listening page folds play_event as stored. Even hidden or blocked songs keep counting there; they only lose their play action. A deleted play therefore still counts in top songs, listening time, streaks and taste.

The only related control is 'Reset taste'. It is all-or-nothing, keeps the rows and does not touch the listening page. Nothing leaves the device, so this is a gap in data control, not a breach. The original claim said Spotify and Apple clear history with one delete.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/db/HistoryStore.kt:537-552
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobileHistoryScreen.kt:157
- androidApp/src/main/kotlin/com/metrolist/android/data/PlayHistoryRepository.kt:335-340
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/history/HistoryRepository.kt:362-368
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:299-310
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:700-701, 669-670
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleListening.kt:70-72, 148-178, 186-221
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/StatisticsScreen.kt:231

**User impact.** A listener who removes a mistaken or embarrassing play, even from their YouTube account, still sees it as a top song and in their listening time, and still gets recommendations from it. History and 'Your listening' visibly disagree.

**Fix.** Add `deleteByTrack(trackKey, fromMs, toMs)` and `deleteAll(source = LOCAL)` to PlayEventStore and SqlitePlayEventStore. Then call `historyReadingChanged()` and drop the windows TurtleListening keeps. Mirror upstream's delete through a nullable seam at HistoryStore.kt:537, matching on song id plus a timestamp tolerance, and cover METROLIST_IMPORT rows too. Add 'Forget these plays' on listening-page rows and 'Clear listening history' in ShellSettingsTurtle; these need no hooks.
- Effort: M
- Hook lines: 3

### library-data-04 · high · turtle.db is in no backup and has no export, so a new device starts empty

- **Platforms:** android, desktop
- **State:** MISSING
- **Reach:** Listeners who reinstall on Android without a Google restore, set up a new PC, or move from Android to desktop. Android device transfer, Google cloud restore and macOS Time Machine do carry it.
- **Verification:** corrected.
  - Code: the zip holds only three entries. Android device transfer also carries `turtle.db`, and a Spotify-shaped export would lose YouTube ids, feedback and prefs.
  - Reach: high stands. Desktop's 'no OS backup' is overstated for macOS. The one-shot import also never re-reads a restored event table.

**Claim.** `turtle.db` is not in the in-app backup zip on Android or desktop. It holds every play, Not-interested vote, mute, the discovery and Infinity state, taste state and every Shell UI pref, audiobook positions included. Shell presents upstream's Backup and restore page as complete. A restore brings the library back, but Turtle's learning is silently gone. The upstream plays the zip does restore are not re-imported either (see library-data-01). Turtle has no export or import of its own.

On Android, Auto Backup and device-to-device transfer carry `turtle.db`, because no rule excludes it. On macOS, `~/.turtleplayer` is covered by Time Machine and Migration Assistant. Windows (`%LOCALAPPDATA%`) and Android-to-desktop moves have no path. The original claim said Android needed a Google transport and quota, and that desktop had no OS backup at all.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/backup/BackupFormat.kt:22-24
- androidApp/src/main/kotlin/com/metrolist/android/backup/BackupRestoreManager.kt:148-176
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/backup/DesktopBackupRestoreManager.kt:92-110, 143-165
- turtle/bridge/src/androidMain/kotlin/app/turtleplayer/bridge/TurtleDatabase.android.kt:8
- turtle/bridge/src/desktopMain/kotlin/app/turtleplayer/bridge/TurtleDatabase.desktop.kt:9
- shared/src/desktopMain/kotlin/com/metrolist/shared/turtle/TurtleDesktopPaths.kt:14, 38-41
- androidApp/src/main/res/xml/data_extraction_rules.xml
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:603
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/imports/SpotifyHistoryImporter.kt:181
- turtle/docs/plans/2026-11-29-performance-and-explore.md:230-235

**User impact.** On a new PC, a reinstall without Google backup, or a move from Android to desktop, every play, vote, mute, setting, Infinity weight and audiobook position is lost. The listening page reads 'Nothing to show yet'.

**Fix.** Add a Turtle-owned 'Back up / restore Turtle data' page in ShellSettingsTurtle. Give it `snapshot()` via VACUUM INTO under the mutex, and `restore()` that closes the database, swaps the file and reopens. Add SAF and FileDialog pickers. Keep any portable play export separate from the full snapshot, because a Spotify-shaped round trip re-keys plays by artist and title. Putting the file in upstream's zip would cost 4 to 6 hook lines instead. The library-data-01 fix is a cheap partial mitigation.
- Effort: M
- Hook lines: 0

### library-data-06 · high · In-app likes still never reach taste as likes

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** every-listener. Taste misses likes of songs that are not playing, every unlike of a song that is not playing, and all YouTube Music account likes.
- **Verification:** corrected.
  - Code: confirmed. No like path writes `song.liked`, and the gap is wider than stated, since account likes and unlikes are missed too.
  - Reach: likes of the playing song do reach taste through watchLikes, and the Infinity Mix reads every like directly.

**Claim.** The taste profile, which drives Home, radio and Up Next ranking, gets no like unless the liked song is playing at that moment. In-app likes and unlikes, and all YouTube Music account likes, live only in SongLikeState's settings snapshot and never set `Song.liked`. LibrarySync therefore emits SavedKind.LIKED only for stale or imported database rows, and those never clear on unlike. Taste ignores the SAVED rows that SaveWatcher records. Two paths partly offset this: a like on the playing song reaches taste through watchLikes, and the Infinity Mix's favourite pool reads every liked id. The original claim said a like teaches Turtle nothing.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/state/SongLikeState.kt:592-611, 615-627, 262-282, 125-151, 66
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/LibrarySync.kt:46-47, 68-76
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:201, 454-470
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:153
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:245-248
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/TrackFeedback.kt:10
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:64, 653

**User impact.** Liking a song from a list, search, the Liked page or History is the strongest explicit signal a listener gives. It does not reach the main taste model, and a newly signed-in listener gets no like-based cold start.

**Fix.** In LibrarySync.kt, merge `SongLikeState.likedSongsFlow` into the saved list as LIKED. Stop trusting `song.liked` for ids outside it, and diff against the previous set to handle unlikes. SongLikeState keeps no like times, so `atMs` must be approximated or recorded by Turtle from `newLikes`.
- Effort: M
- Hook lines: 0

### library-data-07 · high · The add-to-playlist sheet is unsorted, unsearchable, lacks per-row failure marks and is silent to screen readers

- **Platforms:** android
- **State:** TURTLE
- **Reach:** common. Every Android listener who uses Add to playlist. Desktop uses upstream's dialog.
- **Verification:** corrected.
  - Code: the sort is a regression from upstream, but failures are not hidden. A sheet-level error shows, and rows that succeeded say 'Added'.
  - Reach: confirmed for all Android listeners. A Shell-only sort cannot reproduce upstream's default, because PickerPlaylist has no dates.

**Claim.** Shell's sheet lists playlists in insertion order (`ORDER BY rowId`) in a 420 dp list with no sort control and no search. Upstream applies `playlistPickerSort`, whose default puts the newest playlists first, so this is a regression. Upstream has no search either, so missing search is a gap only against Spotify. Rows use Role.Button with the title as their description and never pass `selected`, so TalkBack cannot hear the tick state or the subtitles. A generic error line shows when any add fails, and rows that succeeded read 'Added'. What is missing is a per-row failed mark: a failed playlist stays ticked with its song count. The original claim said a failed add could not be told apart from a successful one.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/db/daos/PlaylistDao.kt:123
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobilePlaylistActions.kt:80, 119
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/PlaylistChooser.kt:80-99
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:743, 745
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlaylistPicker.kt:96-99, 117-134, 165
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellComponents.kt:101-130
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:231, 239

**User impact.** With 40 playlists, the most used ones sit at the bottom, a failed playlist is not labelled, and a TalkBack user cannot tell what is ticked.

**Fix.** Sort `editablePlaylists` inside the existing hook #33 line with `sortedForPlaylistPicker`, or add addedAt, lastUpdated and playtime to PickerPlaylist. Add a filter field once there are 8 or more playlists. Add a `failedIds` subtitle in `c.danger`. Pass role = Checkbox, `selected`, and a label built from the title plus the subtitle. No new hook lines.
- Effort: S
- Hook lines: 0

### library-data-02 · medium · Backfilled plays land at the wrong time for Metrolist upgraders

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** Metrolist upgraders whose upstream database held plays at Turtle's first start: desktop users sharing Metrolist's data, and Android installs over a Metrolist build with the same signature. Fresh installs import nothing.
- **Verification:** corrected (high to medium).
  - Code: every mechanism holds, but the import runs once at first start, so reach is not common.
  - Reach: a one-time migration group, no data lost, and a persistent distortion on one stats page.

**Claim.** For Metrolist upgraders only, the one-time import at Turtle's first startup decodes upstream's UTC timestamps in the device zone, so every backfilled play moves by the UTC offset. The stored PlayContext hour that feeds taste is wrong as well. Synced YouTube date-bucket rows, already at local midnight, are imported as 30 s listens at one shared instant. They collapse into one session per bucket and inflate repeats and the hour spike. Turtle-era YouTube syncs and fresh installs are not affected, because the import is marked done on first launch. The LibrarySync.kt:99 shift only nudges taste-decay timestamps and is negligible. Originally rated high, with common reach that included signed-in listeners syncing before Turtle's first play.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/db/Converters.kt:27-33
- androidApp/src/main/kotlin/com/metrolist/android/data/PlayHistoryRepository.kt:304
- shared/src/commonMain/kotlin/com/metrolist/shared/db/HistoryStore.kt:72, 155-161
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/MetrolistHistoryImport.kt:28-41
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/LibrarySync.kt:74, 99
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/db/HistoryImport.kt:130
- shared/src/commonMain/kotlin/com/metrolist/shared/db/HistoryStats.kt:376-378
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/imports/PlayerHistoryImporter.kt:53-55
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/imports/HistoryImport.kt:234-245
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningStats.kt:231-240

**User impact.** For upgraders, backfilled plays sit hours off in the hour and weekday charts and in streaks. Synced buckets produce a one-hour spike, an inflated 'Longest session', false 'Replays' and 30 s of listening time per play. Upstream's own page did not show these errors.

**Fix.** Decode with TimeZone.UTC in MetrolistHistoryImport.kt:36 and LibrarySync.kt:99. Pass `remoteDateLabel` and `playTimeKnown` through PastPlay and mark estimated rows in a play_event v9 column. ListeningStatsBuilder should then skip them for hour, weekday, session, replay and streak figures, and count listening time from measured plays only. Give each date-only row its own sessionId. Bump the PREF_DONE key so existing installs re-import once.
- Effort: M
- Hook lines: 0

### library-data-05 · medium · The history importers are still unreachable, and the page's copy overstates what it shows

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** Spotify or ListenBrainz migrants holding an export file. Listeners with history paused and an empty window.
- **Verification:** corrected (high to medium).
  - Code: the importers are unreachable by a documented, deliberate hold (status.md:70-71). The copy problems are small.
  - Reach: 'Imported history counts too' is true for the automatic Metrolist import. Last.fm appears only in the KDoc and HOOKS.md. No mainstream service imports another service's history.

**Claim.** The Spotify and ListenBrainz importers are registered, and commit and remove exist, but nothing calls them and no file layer exists. This is the prior blocker, still open and deliberately held. The empty-state line 'Imported history counts too' is true, because MetrolistHistoryImport brings upstream history in. The KDoc and HOOKS #72 name Last.fm, which has an enum value but no importer. When history is paused, the empty state still says 'Play something and this page fills up'. The original claim said the page promises imports the app cannot do.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:114-116
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:149, 688, 700
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/PlayEvent.kt:35
- turtle/ui/src/commonMain/composeResources/values/strings_listening.xml:69-71
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:169-173, 322-329, 356-360
- turtle/HOOKS.md:95
- turtle/docs/plans/2026-11-23-status.md:70-71, 81-84

**User impact.** A Spotify switcher with their Extended Streaming History cannot use it. A listener with history paused is told that playing will fill the page, which is not true for them.

**Fix.** Now (S): add a paused-specific empty state and drop 'Last.fm' from the KDoc and HOOKS #72. Later, once the owner decides (L): build the ExportFile layer (SAF plus ZipInputStream, FileDialog plus java.util.zip) and a Shell preview, confirm and remove screen.
- Effort: S now, L for the importer UI
- Hook lines: 0

### library-data-08 · medium · No download toggle on playlist or album headers

- **Platforms:** android, desktop
- **State:** MISSING in the header. Collection download itself is UPSTREAM-OK through More.
- **Reach:** every listener who opens a playlist or album page.
- **Verification:** corrected (high to medium).
  - Code: upstream never had a header toggle. Download works through More, which shows the downloaded state, and Library rows already mark downloaded collections.
  - Reach: one extra tap with nothing broken; the hook cost is much higher than 2 lines.

**Claim.** Shell's ActionRow has no one-tap download toggle and no downloaded indicator for the whole collection. Collection download works through the More menu on both platforms, and that menu shows the downloaded state. The gap is in Shell's design. The original claim rated this UPSTREAM-HIDDEN and high, with a 2-line hook fix.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellCollection.kt:999-1014, 1093-1118
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtlePageSlots.kt:64, 110
- androidApp/src/main/kotlin/com/metrolist/android/ui/menu/PlaylistMenu.kt:46
- androidApp/src/main/kotlin/com/metrolist/android/ui/menu/AlbumMenu.kt:57
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobileItemMenu.kt:246-260
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellLibrary.kt:489-493

**User impact.** Spotify shows a download arrow beside Play. In Turtle, making a collection available offline, or checking it from the page, takes the More menu.

**Fix.** Two routes:
- 0 hook lines: derive the downloaded state in Shell from `songs` plus `downloadedSongIds`, and route the tap to the existing menu. On Android, call `rememberSongDownloader()` instead. Watch for paged playlists (`hasMoreSongs`).
- Threading the state through AlbumContent and PlaylistContent and their 9 call sites costs about 10 hook lines.
- Effort: S to M
- Hook lines: 0 (preferred route)

### library-data-09 · medium · The listening page drops upstream's calendar periods, item taps, detail lists and share

- **Platforms:** android, desktop
- **State:** UPSTREAM-HIDDEN
- **Reach:** common. Every listener who opens the listening page.
- **Verification:** confirmed. Code: every cited line holds, and the gap is acknowledged in the commit and HOOKS #72. Upstream had no 'save top songs' either, so that one item is not a loss.

**Claim.** Hook #72 passes Shell only `onNavigateBack`, the modifier and the padding. Upstream's screen took callbacks for calendar mode, custom ranges, item click and menu, detail lists and image export. Shell offers five rolling windows only. Top artists and albums are inert rows without artwork, and top songs can be played but not saved.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/StatisticsScreen.kt:213-232
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:264-268
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/statistics/StatisticsDateRange.kt:56-59
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningStats.kt:11-20
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:589-611, 679-704

**User impact.** There is no 'this month' or 'my 2026' view, tapping a top artist does nothing, and top songs cannot be shared.

**Fix.** Add THIS_MONTH, THIS_YEAR and LAST_YEAR windows in the local zone, with an `until` bound on `playsAfter`. Add 'Save as playlist' as ShellMixDetails.kt:243-251 does. Widen StatisticsPageSlot with `onItemClick` and `onExport` inside hook #72's existing line.
- Effort: M
- Hook lines: 0

### library-data-10 · medium · A damaged turtle.db disables Turtle on desktop and is deleted on Android

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** edge-case. Only after storage damage or a failed migration.
- **Verification:** corrected. Code: the claim holds on desktop only. On Android, AndroidSQLiteDriver uses the framework's default error handler, which deletes a corrupt database, so the outcome there is data loss.

**Claim.** On desktop, an unreadable header or a throwing migration makes the store's constructor throw. Koin does not cache the failure, so every runtime access retries, leaks a connection, logs 'runtime unavailable' and returns null. Persistent corruption leaves Turtle off. A transient failure such as a full disk recovers once space is freed. Damaged data pages surface as failures of individual queries, not at open. On Android the framework deletes `turtle.db` on detected corruption, so Turtle silently restarts with an empty history and loses imported history. The original claim said Turtle is disabled indefinitely on both platforms.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:97-100, 174-191
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:37-48
- turtle/bridge/src/androidMain/kotlin/app/turtleplayer/bridge/TurtleDatabase.android.kt:7-8
- turtle/bridge/src/desktopMain/kotlin/app/turtleplayer/bridge/TurtleDatabase.desktop.kt:8-12
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleListening.kt:148-184
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:305-311

**User impact.** On desktop, Home, Infinity, ranking and the listening page stop being Turtle's with no message, and Retry never succeeds. On Android, history vanishes without warning.

**Fix.** On desktop, wrap the open and migrate in the Koin factory. On failure, rename `turtle.db`, `-wal` and `-shm` to `.damaged-<time>`, open a fresh database and set a pref flag. On Android, pass a custom error handler that renames instead of deleting. On both, show a one-line notice in ShellSettingsTurtle, and run `PRAGMA quick_check` on the background scope after start.
- Effort: S
- Hook lines: 0

### library-data-11 · medium · Opening turtle.db and running its migrations can happen on Android's main thread

- **Platforms:** android
- **State:** TURTLE
- **Reach:** common. Android cold starts where MusicService is created before AutoStart's delayed build finishes. The index cost applies only on the first launch after the update.
- **Verification:** confirmed. Code: `serviceScope` is Main, `isolatedChild` keeps it, and the first act is `koin.get<TurtleRuntime>()`, which builds the graph or waits on Koin's lock.

**Claim.** MusicService's `observePlayer` coroutine runs on Dispatchers.Main and resolves TurtleRuntime first. That builds SqlitePlayEventStore, with its open and `migrate()`, on the main thread whenever this happens before TurtleAutoStart's 1 s delayed build. If AutoStart is mid-build, the main thread waits for it instead. Migration 8 indexes the whole play_event table.

**Evidence**
- androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt:271, 517
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleLog.kt:28-32
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:174-177, 198-207, 723-733
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:117-123
- androidApp/src/main/kotlin/com/metrolist/android/playback/PlayerConnection.kt:398-399

**User impact.** When playback starts at launch (notification resume, media button, Android Auto), the first frames or the media session can stall. A long enough stall on a cold start becomes an ANR.

**Fix.** Run the lookup in `withContext(Dispatchers.Default) { runtimeOrThrow() }`, then attach on the caller's scope. Make the runtime getter return null on the main thread until AutoStart has finished building it.
- Effort: S
- Hook lines: 0

### library-data-13 · medium · Desktop Now Playing cannot download the current song

- **Platforms:** desktop
- **State:** UPSTREAM-HIDDEN
- **Reach:** common. Every desktop listener who opens the Now Playing More panel.
- **Verification:** confirmed. Code: `download = null` means the Download row is never drawn, so `isDownloaded` is never consulted. Android wires it.

**Claim.** Shell's desktop player services pass `download = null` and `isDownloaded = { false }`, so the More panel has no Download row.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:580-581
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:442-445
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:215-228

**User impact.** On Windows, macOS and Linux, the playing song can only be downloaded by finding it in a list and right-clicking it.

**Fix.** Add `download` and `isDownloaded` to DesktopPlayerExtras, fill them from DownloadManager in desktop Main.kt's hook #30 line, and wire them at ShellDesktop.kt:580-581.
- Effort: S
- Hook lines: 1

### library-data-15 · medium · The listening page's charts and tiles give screen readers no values

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** edge-case. Screen-reader users on the listening page.
- **Verification:** corrected. Code: the axis labels are read aloud, so the charts are not silent, but bar values and the busiest slot have no semantics, and each tile is two focus stops. The original claim said a screen reader hears nothing.

**Claim.** The hour and weekday charts expose only their axis labels (0/6/12/18, Mon to Sun). Bar values and the busiest slot, which is marked only by accent colour, are not exposed. Each stat tile reads as two separate stops, the value and then the label.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:484-497, 511, 515, 522-563

**User impact.** A TalkBack user hears axis labels but never learns when they listen most.

**Fix.** In Bars, add `semantics(mergeDescendants = true)` with a description built from the values, such as 'Busiest at 21:00, 34 plays'. In StatTile, merge the descendants.
- Effort: S
- Hook lines: 0

### library-data-12 · low · Library playlist rows hide their song count when they have an author

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** every listener who browses playlists in Shell's library list.
- **Verification:** corrected (medium to low). Code: the desktop grid is hard-coded, but Shell never shows the 'Library grid columns' setting, so no listener meets a dead control. Spotify's rows don't show a count either.

**Claim.** A playlist row shows the author or the song count, never both (`author ?: exactSongCount`). Upstream joins them with ' • '. The desktop grid ignores `libraryGridColumns`, but that setting is hidden under Shell. The original claim said Shell shows a setting that does nothing.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellLibrary.kt:369-376, 955-960
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:196, 298-312
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/YTItemCards.kt:923

**User impact.** Saved YouTube playlists never show their size.

**Fix.** At ShellLibrary.kt:955-960, join the count and the author with ' • '. Optionally use `GridCells.Fixed(libraryGridColumns)` on desktop at :373.
- Effort: S
- Hook lines: 0

### library-data-14 · low · Opening Shell's settings reads every local play into memory

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** every settings visit. The cost grows with history size.
- **Verification:** corrected (medium to low). Code: it runs for any settings screen, not only Recommendations. The work is off the UI thread, and a play write only suspends briefly.

**Claim.** `rememberTurtleSettings` launches `loadTasteRepair()`. It runs an unbounded SELECT of every LOCAL row on IO under the store mutex, then `legacySkipCount` over the result on Default, just to show one count that cannot change. Playback is not affected. The original claim said the play in progress waits to be written.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:287, 376
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TasteHistoryLens.kt:56-59
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:282, 404-409
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:473-484

**User impact.** Repeated allocation and I/O on long-lived installs, with nothing the listener can see.

**Fix.** Compute the count once in SQL, or with paged reads, and cache it in the pref table.
- Effort: S
- Hook lines: 0

### library-data-16 · low · 'Days listened' can exceed the window it is shown for

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** Listeners on 'Last 7 days' or 'Last 4 weeks' who played on the earliest partial day at a later clock time than now.
- **Verification:** confirmed. Code: rolling windows span up to 8 local calendar days, and the figure is shown unclamped.

**Claim.** Windows roll from now, but days are counted as local calendar days. A daily listener can see 8 'Days listened' under 'Last 7 days', or 29 under 4 weeks, and the streak tile is then hidden as capped.

**Evidence**
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningStats.kt:20, 181, 236, 280, 282
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:459-460

**User impact.** An impossible figure undermines trust in the rest of the page.

**Fix.** Start each window at local midnight of today minus (days - 1), computed in the bridge, and pass it to both ListeningStatsBuilder and `playsAfter`.
- Effort: S
- Hook lines: 0

### library-data-17 · low · The keyset cursor is not a seek bound, so later pages rescan from the window start

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** edge-case. Large histories on All-time or long windows.
- **Verification:** confirmed. Code: SQLite cannot seek on the OR cursor, so page k skips about k*2000 index entries while holding the mutex. The skipped entries need no table lookups.

**Claim.** `playsAfter` binds only `started_at_ms >= fromMs` as a range term. The cursor is an OR, so every page walks the index from the window start, under the store mutex.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:53, 139, 282, 364-373
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleListening.kt:154-168, 230

**User impact.** A large All-time summary is slower than it needs to be, and the last pages hold the write lock longer.

**Fix.** Use the row-value form `(started_at_ms, id) > (?, ?)`, or bind `max(fromMs, afterStartedAtMs)` as the lower bound.
- Effort: S
- Hook lines: 0

## Strengths

- The listening page reads the log as a fold, not one large query. It reads pages of 2,000 on a `(started_at_ms, id)` keyset cursor (TurtleListening.kt:148-168; SqlitePlayEventStore.kt:357-374) and yields between pages. It computes nothing until a window is chosen and keeps each window for 5 minutes (TurtleListening.kt:99-127). The store mutex is taken per page.
- The figures are honest. Counts are of listens, not starts (ListeningStats.kt:198-202). Skip and finish rates use only labelled plays from this device and are hidden below 20 of them (ListeningStats.kt:91-99, 191-196). A streak the window cannot measure is hidden, not capped (ListeningStats.kt:282; ShellListening.kt:457-459).
- Songs are grouped by name-based identity, so local, imported and backfilled plays of one song rank together. The representative play keeps a YouTube id where one exists, so the row stays playable (ListeningStats.kt:129-137, 311-312).
- Hidden, blocked and filtered-explicit songs are counted but never played. The filter fails open (TurtleListening.kt:195-223).
- A failed recompute keeps the figures already on screen and offers Retry. A window's figures never appear under another window's name (TurtleListening.kt:46-56, 119-121, 135-143; ShellListening.kt:188-189, 305-311).
- Migration 8 is additive and safe to restore over (SqlitePlayEventStore.kt:117-123). Import replacement is one transaction (:299-310), and the transaction helper keeps the original error (:257-268).
- The upstream takeover costs one hook line (#72, StatisticsScreen.kt:231) and covers both platforms, so the app shows one stats page, not two.

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| library-offline [BLOCKER] In-app backup and restore silently loses all of Turtle's data | still-open | BackupFormat.kt:22-24 names only three entries. The listening page now makes the loss visible. It is still an owner decision. See library-data-04. |
| library-offline [MAJOR] Desktop 'Library grid columns' has no effect | still-open | ShellLibrary.kt:373 is still Adaptive(180.dp). The setting is hidden under Shell (library-data-12). |
| library-offline [MAJOR] Playlist rows drop song count when authored | still-open | ShellLibrary.kt:955-960 still uses `author ?: exactSongCount`. |
| library-offline [MAJOR] Add-to-playlist sheet oldest-first, no sort or search | still-open | MobilePlaylistActions.kt:80; ShellPlaylistPicker.kt:96. |
| library-offline [MAJOR] Sheet never says which playlist failed | still-open | Nothing reads `failedIds`. A sheet-level error does show. |
| library-offline [MAJOR] Ticks invisible to screen readers | still-open | ShellPlaylistPicker.kt:165 sets no role or selected state. |
| library-offline [MAJOR] No Download control on collection header | still-open | ShellCollection.kt:1094-1118 is unchanged. |
| library-offline [MAJOR] Backup page carries a networked Spotify importer | still-open | Reachable at ShellSettingsTurtle.kt:603; the sp_dc path is unchanged. It is an owner decision. |
| library-offline [MAJOR] Desktop Now Playing cannot download | still-open | ShellDesktop.kt:580-581 is unchanged. |
| events-history [BLOCKER] turtle.db excluded from backup | still-open | Same as above. Windows has no OS backup either. |
| events-history [BLOCKER] Imported Spotify plays never match local track affinity | changed | Taste still keys on the raw TrackKey. The listening page groups by name, and the importer is still unreachable. |
| events-history [BLOCKER] History delete does not reach Turtle's log | still-open | Worse now: the listening page counts deleted plays (library-data-03). |
| events-history [BLOCKER] No way to feed the Spotify or ListenBrainz importers | still-open | No caller exists. The empty state mentions imported history (library-data-05). |
| events-history [MAJOR] Shell-out-of-composition skips recorded as UNKNOWN | still-open | PlayerObserver.kt is unchanged. The 'Skipped' rate now counts UNKNOWN in its denominator but never as skips. |
| events-history [MAJOR] Two divergent histories | partly-fixed | Stats reads Turtle's log, but History, its deletes and Top 100 still read upstream. |
| events-history [MAJOR] One-shot Metrolist backfill is latched | still-open | MetrolistHistoryImport.kt:28, 41 are unchanged. Combined with the app id change, this is library-data-01. |
| events-history [MAJOR] Imports invent a 30 s msPlayed | still-open | PlayerHistoryImporter.kt:55. Now shows in listening time and listen counts (library-data-02). |
| events-history [MAJOR] Spotify Account rows inside Extended span dropped | not-checked | File unchanged; the importer is unreachable. |
| events-history [MAJOR] Taste reset undone by later import | not-checked | Unchanged; the importer is unreachable. |
| events-history [MAJOR] In-app like never reaches taste unless playing | still-open | SongLikeState writes settings only (library-data-06). |
| events-history [MAJOR] Taste rebuild materialises two years of plays | not-checked | The history read is unchanged. The new pager is used only by the listening page. |
| events-history [MAJOR] Recommendation settings load every local play | still-open | ShellSettingsTurtle.kt:376; SqlitePlayEventStore.kt:404-409 (library-data-14). |
| events-history [MAJOR] Outcome-measurement layer is write-only | still-open | No production caller of ListenerOutcomes or OriginReport. |
| events-history [MAJOR] Bulk import records thousands of SAVED likes | not-checked | SaveWatcher.kt is unchanged. |
| events-history [MAJOR] No negative feedback kind for unlike or removal | still-open | TrackFeedback.kt:10 is unchanged. |

## Refuted

None.
