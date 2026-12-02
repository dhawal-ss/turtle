# Performance and snappiness

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

Turtle was built with performance in mind. Calm playback state, leaf-level position reads, scroll and glow drawn in the layer and draw phases, held layout slots and keyed lists are all in place.

The three perf commits are correct, but they do less than their messages suggest.

- **7e6a83f08** moves radio and Infinity ranking off the UI thread and adds no data race, because SongCache and the engines are mutex-guarded. Search re-ranking (hook #20) still runs on the main thread on both Android and desktop. On first use, Turtle's database is still opened and migrated on the main thread through the MainScope pref restores. The whole Turtle graph is also built there whenever observePlayer's poll, which inherits Dispatchers.Main, runs before the 1 s auto-start.
- **394869c10** works on desktop only. LocalVisualWorkActive is always true on Android, so the 4 Hz poll, the 1 Hz spoken-word loop, the 1 Hz sampler and the 5-10 s SQLite writes keep running with the screen off. Without a wakelock the battery cost on phones is small. The main cost falls on a desktop app parked in the tray.
- **5a50f174b** is sound and keeps equality intact. It misses the hottest path, because every event decoded from the database is a fresh TrackMeta. SongKeys' FIFO cache also misses heavily once history passes 20k distinct tracks.

The largest structural cost is the taste refresh. It reads 730 days of history in one query, holding the store lock and then the engine lock for the whole rebuild. It reruns at startup, on library adds and removes, on liked flags that imports or syncs write, and on co-listening rebuilds. Co-listening rebuilds run at most every 15 minutes, and only when the graph changed. In-app likes do not trigger it today, because SongLikeState never writes Song.liked. For listeners with large imported histories, a radio or Infinity page that lands during a refresh can miss its 1.5 s budget and come back in upstream order.

Turtle feels slower than Spotify mostly because of latency on the paths people tap:

- The Infinity Mix waits for a full 12-song batch, which needs the network, before any sound.
- Smart Shuffle waits up to 3 s before it plays anything. It shows a busy state while it waits.
- Made for you cannot appear sooner than about 2-3 s after a process cold start. A 2 s debounce that also delays the first emission and a 500 ms poll are always in the way. A 1 s auto-start delay adds to that when no player hook starts the runtime first.
- Search shows no library results while you type. Online you see only YouTube's suggestions, and offline you see nothing until you press Enter.

On desktop, the sidebar Equalizer redraws at the display refresh rate for the whole of playback, and hovering a Home tile recomposes all of Home's body.

Every fix listed here needs 0 upstream hook lines. The prior desktop Home blocker is still open and needs 2.

## Findings

### performance-02 · high · The Infinity Mix makes no sound until a full 12-song batch, network fetches included, has been built

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** common. This affects listeners who have picked at least one Infinity genre. They pay the cost on the first Infinity start after each process start, after they change genres, and whenever a genre's pool drops below 4 songs. A listener with no genres picked falls back to the local taste.forYou and pays much less.
- **Verification:** confirmed.
  - Code verifier: batchLocked returns only when the loop ends, so no song can play before the batch exists; when the 20 s timeout fires it returns a partial batch.
  - Reach verifier: the dial's familiar share tops out at 0.85, so every 12-song batch has discovery picks. The worst case is about 6 network round trips in series plus up to 3 s of ranking.

**Claim.** ShellInfinity.play awaits TurtleBridge.infinityMix() before it calls ShellQueue.play. InfinityMix.start builds FIRST_BATCH = 12 picks under a 20 s BATCH_TIMEOUT_MS. A discovery pick calls fillGenre, which runs one YouTube search, then the seed radios one after another, then taste ranking. A batch can run up to FILLS_PER_BATCH = 2 fills. Genre pools live only in memory. Nothing shows the listener that a batch is building, and a second tap starts a second batch, which replaces the queue again.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellInfinity.kt:159-165
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:246
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:185, 217-229, 244-251, 382-405, 698, 744, 763-766, 820, 836, 860
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHome.kt:247-255
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:155-162; ShellPlayer.kt:810
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellInfinity.kt:219-225, 369-376

**User impact.** Turtle's core feature feels slow. The first tap waits for several network round trips, and up to 20 s on a weak link, with no feedback. Spotify's mixes start in about a second.

**Fix.**
- Split start() into two steps. First return 1-2 local favourites at once so audio starts. Then build the rest in the background and append it with controller.addToQueue, as refill() already does.
- Fetch the seed radios in fillGenre concurrently.
- Prewarm one genre pool off the main thread.
- Add an "opening" state that shows a spinner and ignores repeat taps.
- Target: tap to first audio under 1.0 s on Wi-Fi and under 2.0 s on LTE (P50).
- Effort: M. Hook lines: 0.

### performance-04 · high · Turtle's Made for you row cannot appear before about 2-3 s after a process cold start

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** every listener, on every process cold start (not on a warm start). Whether the row arrives after the 4 s placeholder and makes the page jump depends on library size and device speed.
- **Verification:** corrected (severity unchanged).
  - Code verifier: the 1 s auto-start delay applies only when no player hook starts the runtime first. On desktop the player hook usually wins, so the floor there is about 2-2.5 s.
  - Reach verifier: the first publish needs no library mirror except for titles taken from the catalog. A "Because you liked X" shelf whose seed is known only from the catalog is dropped until the next refresh, so the shelves must be published again after the first sync.

**Claim (corrected).** TurtleRuntime.start launches TurtleHomeShelves.start only after LibrarySync's first full sync, which it checks with a 500 ms poll. LibrarySync debounces allSongs() by 2,000 ms, and kotlinx debounce holds the first value too. Each song-table write during that window restarts the wait. The kept shelves and their pinned songs come from Turtle's own database, so they could be published sooner. On Android, when MusicService has not yet run its player hook, TurtleAutoStart adds a 1 s delay first. Home holds the slot as a pulsing placeholder for up to SHELVES_WAIT_MS = 4 s, and after that the row pops in and pushes the rows below it down. The original claim treated the 1 s delay as a fixed cost and gave about 3 s for every platform.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:174-191, 198-210, 723-735
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:117-121, 191-197
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/LibrarySync.kt:52, 55-90, 101-103
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:79-92, 118-139, 216-228
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SongCache.kt:19
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:542-553, 616-632
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHome.kt:153, 353-358, 471-473
- androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt:517; desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/PlayerState.kt:2051

**User impact.** Every cold start shows a pulsing Made for you placeholder for a few seconds, even though the mixes are saved on disk. On a slower phone the row arrives after the 4 s hold and the page jumps.

**Fix.**
- Launch home.start right after tasteRestored. Gate only the first fresh refresh on library readiness, using a CompletableDeferred instead of the poll, and publish the shelves again after the first sync.
- Emit LibrarySync's first value without the debounce.
- Replace AUTO_START_DELAY_MS with a short poll that waits until Koin is ready. Do not just set it to 0: startInBackground never retries, so a start that races Koin's module loading would be lost.
- Target: Made for you drawn within 300 ms of Home's first frame on a warm disk. This is optimistic for large histories.
- Effort: S. Hook lines: 0.

### performance-01 · medium · Taste refresh reads up to 730 days of history in one query and holds the engine lock for the whole rebuild

- **Platforms:** all
- **State:** TURTLE
- **Reach:** listeners with a large history in the 730-day window, typically after a Spotify, Last.fm or ListenBrainz import. For ordinary on-device histories the cost is wasted work that nobody sees.
- **Verification:** corrected (high to medium).
  - Code verifier: in-app likes never reach setSavedTracks, because SongLikeState.toggleLike does not write Song.liked. The graph version changes on radio pages and on finished plays that switch artist, not on every play.
  - Reach verifier: a TIMEOUT page needs a rank request that lands during a refresh and a refresh that takes more than 1.5 s. No one has timed a taste refresh. The failure is fail-open, with no crash and no ANR.

**Claim (corrected).** refreshLocked calls events.since(now - 730 days) with no limit. SqlitePlayEventStore.since runs that as one SELECT inside db {}, so the store mutex is held for the whole read. Every play append and checkpoint goes through that same mutex. The lens pass, the builder fold and the clustering then run while the engine mutex is held. A refresh runs:

- at startup;
- on a library add or remove, or a liked flag written to the song table by an import or sync;
- on a co-listening rebuild, at most every 15 minutes and only when the graph changed;
- on saving artist picks;
- on importing or removing history.

While a refresh runs, rankExternal, profile(), onPlayEvent and Home row scoring all wait on the engine mutex, and Jump back in waits on the store mutex. A radio or Infinity rank that times out serves upstream order (Served.TIMEOUT). The original claim said this happened after "each like" and on a graph that changes with every play, and rated it high.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:39, 185-204, 339, 734-737, 787-809
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/PlayEventStore.kt:25
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/HistoryLens.kt:99-103
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:282, 319-324, 357-374
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CoListeningSync.kt:68-80, 133
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/CoListening.kt:46-69
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:152, 198-202, 293-319, 785
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/LibrarySync.kt:68-76, 102
- shared/src/commonMain/kotlin/com/metrolist/shared/state/SongLikeState.kt:263-267, 592-610
- turtle/docs/plans/2026-11-23-status.md:94
- turtle/docs/plans/2026-11-29-performance-and-explore.md:165-172. Its 900 ms figure is the listening page's paged read of 100k plays, not a timed taste refresh.

**User impact.** Heavy-history listeners sometimes get a radio or Infinity page in YouTube's order. Every rebuild wastes CPU and battery and allocates the whole history list at once.

**Fix.**
- Fold history outside the engine lock, in pages read with playsAfter's keyset cursor, and swap the result in under a generation check.
- Make setSavedTracks apply saved-set changes as deltas. This becomes necessary once in-app likes are wired in.
- Target: the engine mutex never held more than 50 ms; no Served.TIMEOUT page in a 1-hour session with 100k imported plays.
- Effort: M. Hook lines: 0.

### performance-03 · medium · Smart Shuffle plays nothing for up to 3 s after the tap

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** every online tap on the Smart Shuffle radar on a playlist or album page. Plain Shuffle is not affected.
- **Verification:** corrected (high to medium).
  - Code verifier: an exception falls back to plain() at once, and if every radio times out the fallback comes at about 2.2 s. The button shows a busy state the whole time.
  - Reach verifier: this is a bounded delay on a secondary action. The fix must tag appended songs with tagAll, because calling attribute() a second time would reset the occurrence.

**Claim (corrected).** No audio starts until TurtleBridge.smartShuffle returns. The wait lasts as long as the slowest of three parallel YouTube radio calls, each capped at 2.2 s. For a paged playlist, the rest of the playlist loads at the same time and can stretch the wait to 2 s. Ranking comes last, and the whole job is capped at 3 s. Meanwhile the radar turns lime and shows "Finding songs that fit". The original claim said it "feels broken" and that the fallback always comes at 3 s.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSmartShuffle.kt:35-47, 52-64
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:589-595
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SmartShuffleBridge.kt:41-50, 55-60, 88-102, 127-133
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/YouTubeSeams.kt:53-58
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellCollection.kt:398-407, 759
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/playback/PlaybackController.kt:115-117
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlayerObserver.kt:211-243

**User impact.** There is a noticeable wait before music starts. Spotify starts shuffle at once and adds recommendations later.

**Fix.**
- Play a locally arranged head at once.
- When the mix returns, append the remainder with addToQueue, leaving out the songs already queued, and tag those songs with tagAll.
- Target: under 400 ms from tap to first audio beyond the stream resolve; recommendations in the queue within 3 s.
- Effort: S-M. Hook lines: 0.

### performance-05 · medium · Search shows no library results as you type; the typo-tolerant library index runs only after Enter

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** everyone who types on the Search tab. The Library tab has its own search that filters on every keystroke.
- **Verification:** corrected (high to medium). The two verifiers disagreed.
  - Code verifier (confirmed, high): offline, Shell shows less than upstream does, because it drops upstream's fallback row with the typed query. It also notes that "returns quickly" is unproven, since local() builds a SearchEngine on every call and awaits the final result under an 800 ms timeout.
  - Reach verifier (corrected, medium): online, typing still shows YouTube's suggestion queries and up to 5 recommended items, and the local stage yields only songs. That makes this a personalization and offline gap, not a broken path.

**Claim (corrected).** ShellSearch calls ShellSearchLocal.search only after the query is submitted. While you type, the page shows only upstream's network suggestions, which arrive after a 300 ms debounce and only for queries of 2 or more characters. Online, your own songs are never shown above them. Offline, nothing shows below the field until Enter, and after Enter the local ranked page appears.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:204-217, 226-228, 310-319
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/SearchViewModel.kt:101-124
- shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeSearchOperations.kt:348-352
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/SearchContent.kt:680-685
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/SearchEngine.kt:96-99
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:431-434
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:72, 139-144, 188
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellLibrary.kt:615-621, 1302-1303
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:29

**User impact.** Spotify and Apple Music show your own songs as you type. Turtle does not, and offline its Search tab stays blank until you press Enter.

**Fix.**
- Add a produceState keyed on the query and debounced by 60-80 ms that calls ShellSearchLocal.search for queries of 2 or more characters.
- Render up to 4 "In your library" rows above the suggestions, with stable keys.
- Target: library rows within 50 ms of a keystroke (P95) on a 10k-song library, offline included. This target is unmeasured.
- Effort: S. Hook lines: 0.

### performance-06 · medium · Turtle's database, and sometimes its whole object graph, are built on the UI thread at launch

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** every launch.
- **Verification:** confirmed. Code verifier: the path that runs on every launch is the MainScope restore of palettes and Home rows, which builds SqlitePlayEventStore on Main before the 1 s auto-start can. The full TurtleRuntime graph is built on Main only when observePlayer's poll wins that race.

**Claim.** observePlayer launches its wait loop in a child of the caller's scope, which runs on Dispatchers.Main on both platforms. So koin.get<TurtleRuntime>() can resolve the whole graph on the UI thread. TurtleUi.install(), a createdAtStart single, starts MainScope restores whose call to uiPref reaches waitForStore and then getOrNull<SqlitePlayEventStore>(). SqlitePlayEventStore's constructor opens turtle.db and runs migrate() synchronously, including migration 8's CREATE INDEX on the first launch after an upgrade. The getters that composition calls (homeShelvesReady, homeJumpBackIn, homeRowsPick) also construct singles on first use.

**Evidence**
- androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt:271, 517
- androidApp/src/main/kotlin/com/metrolist/android/App.kt:247-250
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/PlayerState.kt:434, 2051
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleLog.kt:28-32
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:174-177, 197-211, 398-405, 552-567, 723-732
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:37-46, 113-121
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:25-27, 69-71
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHomeRows.kt:13, 20-25

**User impact.** Disk I/O and SQLite schema work run on the main thread during startup, while the first screen is drawn. Every launch drops frames, and the first launch after a migration freezes. StrictMode would flag it.

**Fix.**
- Move first resolution in observePlayer, waitForStore and uiPref/setUiPref onto Dispatchers.IO.
- Add a TurtleBridge.ready StateFlow, and have the getters that composition calls return their fail-open defaults until it is true.
- Target: StrictMode detectDiskReads clean, and under 5 ms of Turtle work on the main thread at startup.
- Effort: S. Hook lines: 0.

### performance-07 · medium · Search re-ranking runs on the main thread, including the 180-day affinity fold

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** every submitted online search. The fold runs on the first search and then whenever the 10-minute snapshot has expired.
- **Verification:** corrected (severity unchanged). Code verifier: events.since reads on Dispatchers.IO, so only the fold runs on Main. The local stage that runs when you submit warms the affinity snapshot before the network page arrives, so the online rerank rarely times out.

**Claim (corrected).** Hook #20 runs in the SearchViewModel's scope, which is viewModelScope on Android and AppState.scope (Main) on desktop. Neither rerankSearch nor TurtleSearch.rerank switches dispatcher. So the TrackMeta mapping, block filtering, ResultMerger.merge and the HistoryAffinityProvider fold over 180 days of events all run on the UI thread. A rerank timeout is plausible only with a very large 180-day history, and if one happens the local stage is the more likely to lose. The original claim said the first search after launch would often time out.

**Evidence**
- androidApp/src/main/kotlin/com/metrolist/android/viewmodels/SearchViewModel.kt:13
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/app/AppState.kt:49
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/SearchViewModel.kt:163-182
- shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeRepository.kt:1572
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:444-452
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:56-73, 171
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/SearchEngine.kt:118-151
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/Providers.kt:121-136
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:282, 319-324
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:208-212

**User impact.** A few frames of jank when results land, worse with a long history.

**Fix.**
- Wrap rerankSearch and searchLibrary in withContext(Dispatchers.Default).
- Warm HistoryAffinityProvider off the main thread at startup, then update it incrementally from newEvents.
- Target: under 2 ms of Turtle main-thread work per search.
- Effort: S. Hook lines: 0.

### performance-09 · medium · The 'now playing' Equalizer animates at the display refresh rate for the whole of playback, including in the always-visible desktop sidebar

- **Platforms:** desktop (Windows, macOS, Linux), android
- **State:** TURTLE
- **Reach:** common. This happens whenever a desktop window is visible while it plays from Infinity, Liked, or a library item in the sidebar. On Android it happens only while a tile or row showing the Equalizer is on screen.
- **Verification:** confirmed. Code verifier: graphicsLayer keeps the animation out of recomposition, but each animation frame still asks the window for a new frame. Playing from search or from an album outside the library does not light the sidebar.

**Claim.** Equalizer is three infinite transitions with no visibility or rate gate. The sidebar row for the playing source shows it for as long as music plays, so the window renders a frame on every vsync (60-144 Hz). 394869c10 did not gate this animation.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellComponents.kt:182-191, 256-258
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:404-409, 486, 533-536
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellVisibility.kt:19-23

**User impact.** Laptop battery drain and fan noise from a window that is only open. Spotify marks the playing item with a static icon.

**Fix.**
- Step the animation at about 8 redraws a second.
- Stop it when shellVisible() is false or the window is unfocused.
- Use a static glyph in the desktop sidebar.
- Target: under 10 frames per second while the window is visible and idle; 0 when hidden.
- Effort: S. Hook lines: 0.

### performance-10 · medium · Every finished play re-maps the whole song table and re-reads 30 days of history, with fresh caches each time

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** every listener, on every play. The cost grows with library and history size.
- **Verification:** confirmed. Code verifier: re-indexing is already diffed, and savedFlow emits only when the list really changes, but the full map and sort still run on every play, off the main thread.

**Claim.** Upstream's play-time update touches the song table, so allSongs() emits. LibrarySync then converts every row to a new SongItem and a new TrackMeta, replaces the library cache, rebuilds and sorts the saved list, and regroups the songs by artist. The memo from 5a50f174b does not help, because every TrackMeta is new. Each finished play also runs:

- jumpBackIn, which reads 30 days of history with a fresh SongKeys cache;
- ArtistPicks.refresh, which takes the engine mutex;
- saveTasteState.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/db/daos/SongDao.kt:329-331
- shared/src/commonMain/kotlin/com/metrolist/shared/db/HistoryStore.kt:459
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/LibrarySync.kt:55-82
- turtle/engines/core/src/commonMain/kotlin/app/turtleplayer/core/Track.kt:94-98
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeRows.kt:61-68
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:730-738
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/ArtistPicks.kt:130-134
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:180-187

**User impact.** Background CPU, allocations and GC churn mid-playback that grow with the library and history.

**Fix.**
- In LibrarySync, rebuild only the rows whose relevant columns changed, and patch the maps incrementally.
- Maintain Jump back in from newEvents, or keep a persistent SongKeys for it.
- Target: under 5 ms of CPU per finished play on a 10k-song library.
- Effort: M. Hook lines: 0.

### performance-11 · medium · SongKeys' FIFO cache misses heavily once history passes 20k distinct tracks, and the title canonicalizer compiles regexes on some calls

- **Platforms:** all
- **State:** TURTLE
- **Reach:** edge case. It affects listeners whose 730-day history has more than 20k distinct tracks, on every full taste refresh.
- **Verification:** corrected (severity unchanged). Code verifier: plays of the same song close together still hit the cache, so the miss rate is high but not "almost every lookup". An access-ordered cache would also thrash on a repeated scan larger than its capacity. The regexes are compiled only for titles with brackets, dashes or featured artists.

**Claim (corrected).** SongKeys is an insertion-ordered LinkedHashMap capped at 20,000 entries with FIFO eviction, and one instance is kept across refreshes. When the 730-day fold covers more than 20k distinct tracks, every first touch of a track in each pass misses, and so does every repeat more than 20k insertions later. Each miss re-runs TrackKey.fromMeta. removeNoise compiles Regex(" +") for each bracketed or dash segment, and splitArtists compiles its regex for featured-artist segments.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/SongIdentity.kt:15-29
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:102, 185-203, 787-800
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteProfile.kt:438, 507
- turtle/engines/core/src/commonMain/kotlin/app/turtleplayer/core/TitleCanonicalizer.kt:73, 84-92, 107-109, 137-138, 159-162
- turtle/engines/core/src/commonMain/kotlin/app/turtleplayer/core/Track.kt:37-44

**User impact.** Slower profile rebuilds for the heaviest listeners, which lengthen the lock holds in performance-01.

**Fix.**
- Hoist both regexes into vals.
- Size the cache from the distinct-track count, or persist a song_key column in play_event. Switching to access order alone does not fix this.
- Target: refreshLocked under 300 ms for 100k plays and 30k distinct tracks on the desktop JVM.
- Effort: S. Hook lines: 0.

### performance-12 · medium · On desktop, hovering a Home tile recomposes ShellHome's whole body for about 600 ms, and the header glow dips to grey

- **Platforms:** desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** common on desktop, whenever the pointer moves over Home's shortcut grid.
- **Verification:** corrected (severity unchanged). Code verifier: artworkTint returns its animated value into ShellHome's scope, so ShellHome recomposes on every frame of the 600 ms tint animation, which is worse than first claimed. Strong skipping, on by default in Kotlin 2.4.21, lets ItemRow skip, so not every row recomposes.

**Claim (corrected).** glowArt and glowInfinity are read in ShellHome's top-level scope, and so is the animated tint. Every tile hover recomposes ShellHome's body on each frame of the 600 ms tint animation. Each pass reruns cache.build, which copies HomeUiState and deep-compares it, and mergeInto, which allocates a new list. It also rebuilds the LazyColumn content lambda. rememberArtworkSeedColor caches nothing across urls and starts each one at null, and artworkTint maps null to surface2. So every hover animates toward grey until the color extraction finishes. The original claim that every visible ItemRow recomposes is wrong.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHome.kt:284-290, 315-332, 434, 445, 456, 854-866
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:182-196
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/theme/ShellTheme.kt:83
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/theme/CommonTheme.kt:250-268
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/HomeShelfBuilder.kt:466-484
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:219-224; TurtleRuntime.kt:190
- gradle/libs.versions.toml:10

**User impact.** Sweeping the pointer across the grid stutters, and the glow flashes grey before it takes each cover's color.

**Fix.**
- Move the glow into a leaf composable that owns its own state.
- Keep an LRU of about 64 seed colors, and hold the previous color while a new one loads.
- Target: zero ShellHome recompositions per hover, and no grey dip.
- Effort: S. Hook lines: 0.

### performance-08 · low · On Android the 'nothing on screen' gate never closes; 1-4 Hz main-thread loops and 5-10 s SQLite writes run with the screen off

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:**
  - Android: a 4 Hz main-thread poll while playing with the screen off, plus 1 Hz ticks.
  - Desktop in the tray: a 1 Hz sampler and a 1 Hz Spoken tick on the EDT, plus a 10 s SQLite write, even when idle.
- **Verification:** corrected (medium to low). Code verifier: the Android gap is deliberate (ShellVisibility.kt says phones "behave as before"). None of these timers holds a wakelock, so on phones they run while audio is already keeping the CPU awake and stall in Doze when idle.

**Claim (corrected).** shellVisible() is always true on Android, so the mini player's 4 Hz position poll keeps running on Main while the screen is off during playback. Several timers also ignore whether anything is playing:

- ShellSpoken's follow loop ticks at 1 Hz on MainScope for the life of the process.
- PlayerObserver's sampler ticks at 1 Hz on Main.
- The 10 s checkpoint runs DELETE FROM open_play even when no play is open.
- CrashResume writes its pref every 5 s while playing.

The battery cost on phones is small. The real target is a desktop app parked in the tray. The original claim rated this medium and framed it as a screen-off battery cost on phones.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/VisualWork.kt:7-9
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellVisibility.kt:16-23
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:129-143
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:354-359
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSpoken.kt:84, 90, 113-157; ShellHome.kt:294
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlayerObserver.kt:175-180, 248-255, 458-461
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningSessionTracker.kt:142-152
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:270-274
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CrashResume.kt:34, 68-80

**User impact.** Idle CPU and disk wakeups for a desktop app left in the tray, and minor main-thread work on phones with the screen off.

**Fix.**
- Make shellVisible() also require the lifecycle to be at least STARTED.
- Drive ShellSpoken from the controller state.
- Gate the sampler and the checkpoints on isPlaying, and skip a repeated save(null).
- Fold the CrashResume mark into the checkpoint write.
- Target: zero Turtle timer wakeups while idle.
- Effort: S. Hook lines: 0.

### performance-13 · low · A radio rank that misses its budget cannot be cancelled and still marks songs as recently recommended

- **Platforms:** all
- **State:** TURTLE
- **Reach:** edge case, only when a rank takes more than 1.5 s inside the engine lock.
- **Verification:** corrected (medium to low). Code verifier: on a timeout the bridge serves the same eligible songs in upstream order, so the marked songs are served, just not at the head of the queue. The occurrence entry matches the live station, so it does no harm.

**Claim (corrected).** Once rankExternal holds the lock, it has no suspension point, so withTimeoutOrNull cannot stop it. A slow rank runs to the end on Default, which the plan already lists as owed. It also adds up to 20 songs at the head of the page to the recently-recommended memory. Those marks stay after a timeout, even though the songs were served in upstream order. The original claim said the listener was "never served" those songs.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:36, 339-374
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:286-319, 395-404
- turtle/docs/plans/2026-11-29-performance-and-explore.md:211-217

**User impact.** CPU spent past the budget, and a mild ordering effect on later recommendations.

**Fix.**
- Call ensureActive() every 16 candidates and before assemble().
- Commit the recent marks only after the bridge accepts the result.
- Target: a timed-out rank stops within 20 ms of its deadline and leaves recent unchanged.
- Effort: S. Hook lines: 0.

### performance-14 · low · Home and Search lists declare no contentType

- **Platforms:** android, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** everyone who scrolls Home or Search's mixed results. The size of the cost is unmeasured.
- **Verification:** corrected (severity unchanged). Code verifier: strong skipping means ItemRow skips, and the calm.value read recomposes only the grid item, not all eight tiles. Only the missing contentType holds.

**Claim (corrected).** Home's LazyColumn item() calls and Search's mixed results list declare no contentType, although ShellArtist, ShellCollection and ShellLibrary do. During scrolling, Compose can reuse a slot of one shape for an item of another. The original claims, that ItemRow never skips and that every play/pause recomposes all tiles, are wrong.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHome.kt:378, 409, 413, 416, 485, 509, 516, 538
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:394-403
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellArtist.kt:295-359
- gradle/libs.versions.toml:10

**User impact.** Possibly extra layout during fast flings. No dropped frames have been shown.

**Fix.**
- Add contentType values ("row", "grid", "mixes", "card") to the item() calls.
- Target: no frame over 16 ms during a fling on a Pixel 6a-class phone.
- Effort: S. Hook lines: 0.

### performance-15 · low · The drive-log 'paused' line can be written up to 30 s after the pause

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** developer only.
- **Verification:** confirmed. Code verifier: on Android, DriveLog's real-time "audio players" line partly makes up for it, but the heartbeat line itself is still misleading.

**Claim.** The heartbeat loop checks isPlaying only after delay(HEARTBEAT_MS = 30 s). A pause is therefore logged at the next tick, with that tick's time, and a pause and resume inside one window leaves no trace.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:224-237, 713
- turtle/bridge/src/androidMain/kotlin/app/turtleplayer/bridge/DriveLog.android.kt:162

**User impact.** A misleading timestamp in the log used to diagnose the car stall.

**Fix.**
- Wait with withTimeoutOrNull(HEARTBEAT_MS) { isPlaying.first { !it } }.
- Target: the "paused" line within 100 ms of the pause.
- Effort: S. Hook lines: 0.

## Strengths

- rememberCalmState strips position, buffer and sleep-timer ticks, so screens recompose only on song, queue and play/pause changes. LivePosition is read only in leaf composables (ShellQueue.kt:100-143).
- Home's desktop header glow and scroll offset are read in graphicsLayer and drawBehind, and the rise-in animation uses graphicsLayer only (ShellHome.kt:314-321, 852-866).
- Home holds layout slots for late content (shortcut placeholders, pending tiles with a 4 s cap, the Made for you placeholder), so the page does not jump at first paint (ShellHome.kt:351-366).
- 7e6a83f08 is correct: rankRadio, infinityMix and infinityNext run on Dispatchers.Default, and their shared state is mutex-guarded.
- 5a50f174b memoizes artistKey and albumKey without touching equals, hashCode or copy. TasteState.decode now loses only the damaged field.
- The listening page reads history in 2,000-row keyset pages with yield() and caches each window for 5 minutes. Migration 8 makes its new-artist query an index scan.
- Lists are keyed almost everywhere. Library, artist and collection pages set contentType, and queue rows use animateItem with a local reorder state.
- Every engine entry point fails open within a budget (rank 1.5 s, search rerank 800 ms, Smart Shuffle 3 s). The worst case is upstream behaviour, never a blank.

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| home-ui BLOCKER: Desktop Home is replaced wholesale by upstream's placeholder and error screens | still open | desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/HomeScreen.kt:89-97 still returns HomeLoadingPlaceholder and RetryableError before the Turtle slot. Fix: guard both with `TurtleUiSlots.home == null` (2 hook lines). |
| home-ui MAJOR: The shortcut grid's local gate has no timeout | still open | ShellHome.kt:413 and HomeLayout.kt:221 are unchanged, with no cap. At cold start the gate also waits behind the taste refresh's hold on the store lock. |
| home-ui MAJOR: On a phone no shortcut tile has a visible Play button | still open | ShellComponents.kt:259 is still HoverPlayButton(hovered, ...), and hovered is always false on touch. |
| home-ui MAJOR: Shell Home has no refresh or retry when YouTube fails | still open | OfflineCard (ShellHome.kt:722-733) has no action. Only the paging retry exists (:542-551). |
| code-health BLOCKER: Shell's entire UI is English-only | still open | turtle/ui composeResources has only values/ (plus fonts). |
| code-health BLOCKER: Android cloud backup carries listening history off-device | still open | AndroidManifest.xml:71-73 sets allowBackup=true, and no backup rule excludes databases/turtle.db. |
| 2026-11-29 plan, Known not fixed: cancellation point inside rankExternal | still open | TasteEngine.kt:355-361 still has no suspension point. The side effect on discarded results is performance-13. |
| 2026-11-29 plan, Known not fixed: timers on bare clocks | partly fixed | 394869c10 gated only the seek-bar poll, and only on desktop. PlayerObserver, ShellSpoken, TurtleHomeShelves and the 10 s checkpoint are unchanged. |
| 2026-11-29 plan, Known not fixed: LibrarySync re-indexes the whole song table on every finished play | still open | LibrarySync.kt:56-82 still maps every row on each emission. Only the search-index upsert is diffed. |
| home-ui other MAJORs (one-song queue, provider row reasons, chips, mix tints, Not interested on provider rows) | not checked | Outside the performance area. |

## Refuted

None. No finding in this area was refuted.
