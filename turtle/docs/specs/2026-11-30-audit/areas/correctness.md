# Correctness and concurrency bug hunt in bridge and engines

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

At HEAD `463a5b79b`, the bridge and engines handle concurrency carefully in most places. Most paths rethrow CancellationException. Ranking falls back to upstream's order when it fails. The engine keeps immutable profile snapshots, volatile controls and occurrence fencing. The newest work shows the team knows where the risks are: TurtleListening's keyset pager and TasteState's per-field decode.

No finding survived verification above medium. The first theme is a thread-safety leak. The engine's SongKeys cache is not thread-safe, but it escapes through `TasteProfile.hasHeard` into InfinityMix and into Home's mix descriptions. Both run outside the engine lock. This is a real data race, but the window is narrow. Usually the threads just lose cache entries, which get recomputed. An exception needs a full cache (20,000 identities) and a tight interleaving. If that exception is thrown inside `onPlayEvent`, it silently ends the engine's unguarded play collector for the rest of the process.

The second theme is lock scope. InfinityMix holds its mutex across YouTube network calls whenever a pool runs low. "Less like this" then waits for that refill before it skips. The skip also waits on several engine-mutex acquisitions and a fixed 250 ms. All store access goes through one Kotlin mutex, and several readers and writers hold it for a long time:

- the full rewrite of the co-listening graph, at most once a minute and only when the graph changed
- the 730-day profile read
- the read of every local play in TasteHistoryLens

The player observer appends plays while it holds its own lock. A long store read during a song change can therefore make a radio page go seedless. Unranked pages can also come out untagged. Ranked pages are still tagged, because that tag call has no timeout.

Some work still lands on the UI thread or runs when it doesn't need to:

- Shell's startup theme restore resolves the database through Koin on Main, so it is opened and migrated there.
- A discovery-dial tap rebuilds the whole profile on Main.
- LibrarySync re-maps the whole song table after every play, on a background dispatcher.
- A 1 Hz playhead sampler runs even while paused or hidden. This costs little.

The `5a50f174b` memoization is per instance, so it is bounded and thread-safe (lazy PUBLICATION). It does not help paths that create new TrackMeta instances on each pass. The prior audit's taste-state blocker is only partly fixed. An unread or unreadable state is still overwritten with defaults by the next play, but the triggers are rare faults. Every fix here lives in `turtle/` and needs no upstream hook lines.

## Findings

### correctness-01 · medium · The engine's song-identity cache leaks through TasteProfile.hasHeard to code outside the engine lock

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** Infinity Mix genre fills and Home shelf publishes that overlap engine work. Corruption needs both threads to touch the map at the same instant. The exception path also needs at least 20,000 cached identities. The original claim said "common".
- **Verification:** corrected (high → medium).
  - Code verifier: "Below capacity, the map is never iterated, so ConcurrentModificationException and NoSuchElementException cannot happen", and a private SongKeys per profile would still race, because InfinityMix and Home share one profile.
  - Reach verifier: the Home and Infinity paths catch an exception themselves. Only an exception thrown in the engine's own `onPlayEvent` ends learning, which is "severe but rare".

**Claim (corrected).** SongKeys is documented as not thread-safe. TasteProfile stores the engine's `songs::of`, and `hasHeard(TrackMeta)` calls it whenever the exact upload key is unheard. Two callers do this outside the engine mutex:

- InfinityMix `Batch.fresh`, during `fillGenre`, after the network awaits
- `knownBy(profile)` in `TurtleHomeShelves.publishLocked`

Meanwhile the engine mutates the same LinkedHashMap under its own lock on another Dispatchers.Default thread. Usually entries are just lost and recomputed. Once the cache holds 20,000 identities, `cache.remove(cache.keys.first())` can throw. If the throw happens inside `onPlayEvent`, it ends `TasteEngine.observe`'s collector until restart. The original claim said the race was common and fired at every song change.

**Evidence**
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/SongIdentity.kt:12-28`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteProfile.kt:211,221,234,438,507,517`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:102-103,122,207,213-222,349,473-476,733-737`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:377-379,581-584,745-753,764-774,781-786`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/MixAbout.kt:72-73`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:149,156-166`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:78-82`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellInfinity.kt:176-195`

**User impact.** Usually there is none, beyond recomputed identities. In the rare crash case, taste stops learning from plays until restart, and only one log line shows it.

**Fix.** Synchronise `SongKeys.of`, or have `hasHeard` compute `TrackKey.fromMeta` without the shared cache. A per-profile private cache is not enough on its own. Also guard `onPlayEvent` in `observe` (see correctness-07). Add a two-thread stress test in `turtle/engines/taste`.
- Effort: S
- Hook lines: 0

### correctness-02 · medium · "Less like this" skips only after engine-mutex waits and, sometimes, an Infinity network refill

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** The long wait happens only when the tap lands during an Infinity refill that tops up a low pool over the network. In every other case the skip still waits on two or three engine-mutex acquisitions plus a fixed 250 ms. The original claim said "common".
- **Verification:** corrected (high → medium).
  - Code verifier: `fillGenre` returns early when a pool holds 4 or more songs, so "about every sixth song" overstates how often the multi-second stall happens. The home refresh is already launched rather than awaited.
  - Reach verifier: the vote is acknowledged at once with a toast and a haptic, and Next still works. Skipping first would break the `currentSong()?.id == song.id` checks, so the fix must capture the origin before it skips.

**Claim (corrected).** `ShellActions.lessLikeThis` awaits `TurtleBridge.lessLikeThis`, then waits 250 ms, then calls `skipToNext`. Before that returns, the runtime does these steps in order:

1. `taste.lessLikeThis` (engine mutex)
2. `saveTasteState` → `exportState` (engine mutex)
3. a DB write of the hidden records
4. `publishHidden` → `displayName` (engine mutex)
5. `infinity.feedback`, which takes the InfinityMix mutex before it checks whether the song is a mix pick

`InfinityMix.next()` holds that mutex through a whole batch. When a genre or more-like pool is below `POOL_LOW = 4`, the batch makes YouTube search and radio calls inside the lock, bounded only by the 20 s batch timeout. The global `pending` flag drops further taps. The original claim also said profile rebuilds hold the engine mutex for seconds. Nobody has measured that.

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:177-189`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:487`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:474-486,556-558,590-611,725-730`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:257-260,268-279,376-387,660-661,678-699,738-744,765,790-795,820-824,841-861`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellInfinity.kt:186,191-199,250-251,458-461`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:566-573`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:449-459`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:191-204,443-450`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CoListeningSync.kt:73-77`

**User impact.** A thumbs-down that lands during a network refill leaves the rejected song playing until the YouTube calls finish. Further Less taps are ignored meanwhile.

**Fix.**
1. In `ShellActions.lessLikeThis`, capture the current origin and play identity, skip at once, then apply the vote with those values (S).
2. Launch `infinity.feedback` in turtleScope instead of awaiting it.
3. Take the network work out of InfinityMix's mutex: snapshot under the lock, fetch, then merge under the lock (M).
- Effort: M
- Hook lines: 0

### correctness-03 · medium · The whole co-listening graph is deleted and rewritten whenever it changed, at most once a minute

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** Listeners with history learning on, during radio, Infinity, recommendation seeds or mixed-artist listening. The original claim said "common".
- **Verification:** corrected (high → medium).
  - Code verifier: nothing bumps the version on a timer, so a full rewrite happens about once per song change, "not 'every minute'". It runs on Dispatchers.IO.
  - Reach verifier: about 40k edges is the ceiling, not a typical size, and the cost is "background-only", with no stall and no ANR.

**Claim (corrected).** When `graph.version()` changed since the last save, CoListeningSync does a full rewrite. It checks at most every 60 s. A rewrite JSON-encodes every remembered song still in SongCache. It then runs one transaction under the store mutex: DELETE on `artist_link` and `observed_song`, then a re-insert of every edge and song. The bounds are 2,000 artists, 40 neighbours and 6 songs per artist. A mature graph still means thousands of rows and a few MB of JSON per save. While the transaction runs, other store writers wait. The original claim said the rewrite ran every minute of listening.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CoListeningSync.kt:84-91,112-119,134`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:191-213,282`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/CoListening.kt:23-25,46-65,72-76,109-118`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:178,297`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/YouTubeSeams.kt:48-58`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/ArtistPicks.kt:218,221`
- Commit `76fe3dbb8` made the save cadence frequent on purpose, because a process kill loses unsaved learning.

**User impact.** Background CPU, flash writes and battery on long-time radio and Infinity users. Play appends and checkpoints are briefly delayed while a save runs.

**Fix.**
1. Track dirty artists and songs in CoListeningGraph.
2. Upsert only changed rows and delete only evicted ones.
3. Write song JSON only on first insert.
4. Keep the frequent cadence, but make each save incremental, and add a save when the app goes to the background.
- Effort: M
- Hook lines: 0

### correctness-04 · medium · A taste state that fails to read or decode is overwritten with defaults by the next play

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** Rare faults only: a real SQLite I/O error at startup, outside corruption of the stored text, or a future downgrade from a version 2 format. The original claim said "edge-case", with a wider set of triggers.
- **Verification:** corrected (high → medium).
  - Code verifier: VERSION is still `turtle-taste-state 1`, `encode()` only writes keys that already passed validation, and one connection behind a mutex rules out in-app lock contention.
  - Reach verifier: the loss is silent and permanent when it happens, but "No listener hits this on a common path".

**Claim (corrected).** The overwrite mechanism is real. `restoreTasteState` returns early when the read fails. When `importState` returns false, the failure is only logged. Either way `tasteRestored` completes in a `finally`. The next play's `saveTasteState`, or Home's `writeTasteState`, then writes default UserControls over the stored text.

Decode still maps `lessTracks` and `recent` through the TrackKey constructor. Its `require(':')` throws into the outer runCatching, so one bad key nulls the whole state. `InfinityMix.restoreLocked` sets `restored = true` before its reads, so a failed read lets the next tuning save overwrite weights, likes and passes (not genres).

The original claim named a locked or busy database and a downgrade as triggers. Neither is realistic today.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:132-137,182-186,725-735,809-814`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:192`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:754-756`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteState.kt:27,34,44,48-50,68,81-82`
- `turtle/engines/core/src/commonMain/kotlin/app/turtleplayer/core/Track.kt:15-17,60-61`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:217-228,299,329,354-361`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:38-45,174-179,282`
- `shared/src/desktopMain/kotlin/com/metrolist/shared/db/JdbcSQLiteDriver.kt:35`

**User impact.** When a trigger does occur, every mute, Not interested song, dismissed mix, onboarding pick and the exploration posterior disappear, silently and permanently.

**Fix.**
1. Add a `tasteStateUnreadable` flag. While it is set, back up the raw text to a `taste_state.bak` pref and skip all saves.
2. In `TasteState.decode`, parse keys with a safe `TrackKey.parseOrNull` and `mapNotNull`.
3. In `InfinityMix.restoreLocked`, set `restored` only after a successful read.
- Effort: S
- Hook lines: 0

### correctness-05 · medium · Turtle's database is opened and migrated on the UI thread at startup

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** every-listener
- **Verification:** confirmed. Code verifier: on a normal cold start the main thread builds the store, and "the real cost is the one-time index build on the first launch after updating", which scales with `play_event` size.

**Claim.** SqlitePlayEventStore opens the file and runs every migration in its init. That includes migration 8's CREATE INDEX over `play_event`. The store is a Koin single. `TurtleUi.install` runs inside `startKoin` and calls `ShellPalettes.restore()`, which launches on MainScope → `uiPref` → `waitForStore` → a Koin lookup with no dispatcher switch. The runtime's own start waits 1 s, so Main is normally first. Composition getters can also construct TurtleRuntime and TurtleHomeShelves on the UI thread.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:37-46,117-123,282`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:25-27,67-70`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/theme/ShellPalettes.kt:81-89`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:338-345,388-405,533,552,722-733`
- `androidApp/src/main/kotlin/com/metrolist/android/App.kt:247-250`

**User impact.** Every cold start does a small SQLite open and pragma on the UI thread. The first launch after this update builds an index over the whole play log there. On a long or imported history, that can freeze the first frame.

**Fix.**
1. Open the connection lazily and run `migrate()` inside `db{}` on Dispatchers.IO.
2. Wrap `waitForStore`'s lookup in `withContext(Dispatchers.IO)`.
3. Have the composition getters read only instances that already exist, never construct them.
- Effort: S
- Hook lines: 0

### correctness-06 · medium · A discovery-dial tap rebuilds the whole taste profile on the UI thread; "Less like this" runs on Main and is not fail-open

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** common
- **Verification:** confirmed. Code verifier: "Nothing in the snapshot reads the dial", so the rebuild is unnecessary. A throw from `taste.lessLikeThis`, `infinity.feedback`, `observer.feedback` or `refreshHome` reaches Main uncaught.

**Claim.** ShellPlayer calls `TurtleBridge.setDiscoveryDial` from `rememberCoroutineScope` (Main), with no `withContext`. It reaches `updateControls` → `updateProfileLocked` → `builder.snapshot`, which rebuilds every TrackStats and ArtistStats and sorts up to 1,000 vectors. `TurtleBridge.lessLikeThis` has neither `withContext` nor a catch. It is called from ShellQueue's bare MainScope.

**Evidence**
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:624,652-658`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:487,524-527`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:474-486,651-655`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:443-463,802-805`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteProfile.kt:456-509`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:151,177-189`

**User impact.** Dial taps can stall frames, in proportion to history size. An engine error from Less like this can crash the Android app instead of failing open, which breaks the promise in HOOKS.md.

**Fix.**
1. Wrap both entry points in `withContext(Dispatchers.Default)` plus the usual try/catch that rethrows CancellationException.
2. In `TasteEngine.setDiscoveryDial`, update the controls without rebuilding the profile.
- Effort: S
- Hook lines: 0

### correctness-07 · medium · One exception in TasteEngine.onPlayEvent ends live learning for the rest of the process

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** edge-case
- **Verification:** confirmed. Code verifier: nothing re-subscribes, because `observe` is called once from a guarded `start()`, while the other `newEvents` collectors are guarded per item.

**Claim.** `TasteEngine.observe` is `scope.launch { events.newEvents.collect { onPlayEvent(it) } }`, with no per-item guard. TurtleScope's handler only logs. Any throw in `onPlayEvent` ends the collector, so no later play reaches the profile, the session model or the exploration posterior. Possible throwers include `ensureLoaded`'s SQLite read, the SongKeys race and vector lookups.

**Evidence**
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:207,213-239`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:117-118,177,182-187`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:78-82`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CoListeningSync.kt:95`

**User impact.** Radio, Home and Infinity keep ranking against a frozen profile. Skips and finishes stop changing anything until restart, and nothing in the UI says so.

**Fix.**
1. In `observe`, wrap each `onPlayEvent` in a try/catch that rethrows CancellationException.
2. Report the error through a callback that the bridge wires to TurtleLog.
3. Mark the profile stale so the next `refresh()` rebuilds it.
- Effort: S
- Hook lines: 0

### correctness-08 · medium · Search's history-affinity cache is rebuilt inside the 800 ms re-rank budget

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** edge-case
- **Verification:** confirmed. Code verifier: when a rebuild runs past the budget, the timeout cancels it and throws it away, so the next search starts over. "Nothing warms the provider off the request path."

**Claim.** `TurtleSearch.rerank` runs SearchEngine under `withTimeoutOrNull(800)`. HistoryAffinityProvider rebuilds lazily, on first use and then every 10 min. A rebuild reads 180 days of plays under the store mutex, with no limit, and sets `builtAt` only at the end. When the rebuild takes longer than 800 ms, it is cancelled and repeated on every search. Both the local stage and the online re-rank then return null.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:52,72-73,144,171`
- `turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/Providers.kt:99-136`
- `turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/ResultMerger.kt:275`
- `turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/SearchEngine.kt:118-153`
- `turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/PlayEventStore.kt:25`
- `turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/HistoryLens.kt:99-109`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:282,319-324`

**User impact.** Heavy listeners can get YouTube's raw order and lose the library-first stage on every search.

**Fix.** Rebuild the provider in the background in turtleScope, stale-while-revalidate, and trigger the rebuild from `newEvents` and `historyChanged`. Never rebuild under the request timeout.
- Effort: S
- Hook lines: 0

### correctness-09 · medium · LibrarySync re-maps the entire song table on every play

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** Every song-table write: each play, like or save, after a 2 s debounce. The original claim said "common".
- **Verification:** corrected (severity stays medium). Code verifier: the cost scales with the whole song table, not just saved music. The largest piece is Room re-running the relation query. The work runs on a background dispatcher, and the SongCache hold is only "a single map refill".

**Claim (corrected).** LibrarySync is the only live subscriber to upstream's `@Transaction SELECT * FROM song`. Every song-table write therefore re-queries the whole table, which includes played songs as well as saved ones. After a 2 s debounce, LibrarySync re-maps every row to a new SongItem and TrackMeta, refills SongCache, rebuilds the indexes and the sorted SavedTrack list, and groups by `artistKey`. Each TrackMeta is new, so the memoized key is recomputed for every row. The work runs on Dispatchers.Default. The original claim said radio, Infinity and search wait on the SongCache mutex. That contention is minor.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/LibrarySync.kt:40,55-84,102`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SongItemMapping.kt:11-23`
- `turtle/engines/core/src/commonMain/kotlin/app/turtleplayer/core/Track.kt:90-99`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SongCache.kt:30-33`
- `shared/src/commonMain/kotlin/com/metrolist/shared/db/daos/SongDao.kt:329-331`

**User impact.** Per-play CPU and I/O that grows with history size.

**Fix.** Diff the new rows against the previous ones by song id. Re-map only the changed rows, reuse the old TrackMeta and SongItem otherwise, and update SongCache and `byArtist` incrementally.
- Effort: M
- Hook lines: 0

### correctness-11 · medium · Long single-query reads hold the store mutex, which holds the observer lock and can make radio seedless

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** A song change plus a radio page request that land during a long read. The window is wider for longer histories, and widest for an imported Spotify history. The original claim said "common".
- **Verification:** corrected (severity stays medium). Code verifier: "the claim that 'both give up' is overstated". The ranked page's `tagAll` has no timeout. Only the unranked `tagServed` path has the 200 ms bound.

**Claim (corrected).** Every store call runs under one mutex. Three things hold it for a long time:

- `refreshLocked` reads up to 730 days in one unbounded query, at startup, on a co-listening rebuild, and on saved-song or history changes.
- `TasteHistoryLens.load` reads every local play each time Turtle settings is composed.
- The co-listening save holds it for its whole transaction.

PlayerObserver calls `tracker.onSignal`, which appends and checkpoints through the store, while it holds its own mutex. A song change during a long read therefore holds the observer lock. The play is delayed, not lost. A radio page ranked in that window gives up on its seed after `SEED_WAIT_MS = 500` and is ranked seedless. Only unranked pages can come out untagged. Those are themselves more likely here, because `refreshLocked` also holds the taste mutex that `rankExternal` needs.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:282,319-324,405-409`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:787-797`
- `turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/PlayEventStore.kt:25`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TasteHistoryLens.kt:55-59`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:376`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CoListeningSync.kt:73-77,133-134`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlayerObserver.kt:133-135,374-383`
- `turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningSessionTracker.kt:134-139`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:257-267,295,322,411-425,786-790`

**User impact.** Some autoplay pages are ranked without their seed, and some unranked pages carry no attribution. Those plays teach the per-source learning nothing.

**Fix.**
1. Read history for `refreshLocked` and `TasteHistoryLens.load` through the keyset pager (`playsAfter`), releasing the mutex between pages.
2. In PlayerObserver, call `tracker.onSignal` after releasing the observer mutex, or hand signals to a single-consumer Channel.
- Effort: M
- Hook lines: 0

### correctness-10 · low · A play can be counted twice when a profile rebuild reads the store between the play's insert and its onPlayEvent

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** A play that closes while a profile rebuild reads history. The original claim said "edge-case".
- **Verification:** corrected (medium → low). Code verifier: the startup case where `onPlayEvent` runs `ensureLoaded` itself is erased by `start()`'s own `taste.refresh()`, and the window is narrow, so the effect is "bounded and self-healing".

**Claim (corrected).** `TasteProfileBuilder.add(PlayEvent)` does not dedupe by id, unlike `addFeedback`. Suppose a `refreshLocked` reads the store after a play's insert commits, while that play's `onPlayEvent` waits for the engine mutex. The play is then counted twice until the next full rebuild. That `refreshLocked` can come from the startup refresh, `embeddingsChanged`, `setSavedTracks`, or a repair or reset. The original claim said the startup recover path doubles a play lastingly. It does not.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:282-289`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:185,191-195,201-204,213-215,249-253,787-800`
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteProfile.kt:345-347,377-380,401-440`
- `turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningSessionTracker.kt:169-176`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlayerObserver.kt:248-256`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:122,132-155,177`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CoListeningSync.kt:73-82,133`

**User impact.** The doubled play counts twice in affinity and skip stats until the next rebuild. A doubled quick skip can briefly trigger the session's "skipped twice" push-back.

**Fix.** Have `add(PlayEvent)` skip any id it has already seen, using a `maxPlayId` watermark plus a set of ids for out-of-order imports. This mirrors `feedbackIds`.
- Effort: S
- Hook lines: 0

### correctness-12 · low · The player observer samples the playhead every second, even while paused or hidden

- **Platforms:** desktop, android
- **State:** TURTLE
- **Reach:** Whenever Shell's player bar is alive and a song is current. The 15 s PlaylistAdds poll runs for the whole process. The original claim said "common".
- **Verification:** corrected (medium → low). Code verifier: this loop runs at "a quarter of the rate 394869c10 removed", and while audio plays the sample is needed, so the waste is limited to paused or hidden time.

**Claim (corrected).** `PlayerObserver.attach` runs a 1 Hz loop that calls `currentPositionMs()` with no playing check. On desktop that call takes the player lock. `394869c10` gated Shell's 4 Hz seek-bar poll on visibility, but not this loop. PlaylistAddWatcher also wakes every 15 s. The result is a small idle cost, not a significant one.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlayerObserver.kt:176-181,387-407,458`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:730-733`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:128-138`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/DesktopPlaybackController.kt:72`
- `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/PlayerState.kt:4009-4012`
- `androidApp/src/main/kotlin/com/metrolist/android/playback/PlayerConnection.kt:1559`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlaylistAdds.kt:157-162,218`

**User impact.** One wake and one lock per second while paused or hidden.

**Fix.**
1. Drive the sampler from `isPlaying` with `collectLatest`, and take one sample on pause so seeks made while paused are still seen.
2. Schedule PlaylistAddWatcher's `recordDue` only while a burst is pending, instead of polling.
- Effort: S
- Hook lines: 0

### correctness-13 · low · The open-play checkpoint is replaced by a DELETE then an INSERT outside a transaction

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** edge-case
- **Verification:** confirmed. Code verifier: the window is tiny, and the gap also applies if the INSERT fails, but "wrapping take() in a transaction gains nothing". The real loss point in `recover` is after `take()` deletes the row and before `append` runs.

**Claim.** `save(play)` runs DELETE and INSERT as separate auto-commits. A process kill, or a failed INSERT, between the two leaves no checkpoint, so `recover()` at the next launch loses the play in progress.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:257-280,484-490`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlayerObserver.kt:248-256`
- `turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningSessionTracker.kt:142-152,169-176`

**User impact.** Occasionally, a song interrupted by a system kill is missing from history and taste.

**Fix.**
1. Wrap `save`'s two statements in `transaction {}`.
2. Make `recover` delete the checkpoint only after the append succeeds.
- Effort: S
- Hook lines: 0

### correctness-14 · low · homeShelves can drop kept shelves for one refresh when stable shelves are cleared between its two phases

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** A `refreshShelves()` call or a time-zone change that lands during the radio prefetch. A queued refresh restores the shelves right after. The original claim said "edge-case".
- **Verification:** corrected (severity stays low). Code verifier: phase 2 reuses phase 1's `now`, so local midnight cannot trigger it. The real triggers are `refreshShelves()` and a zone change.

**Claim (corrected).** Phase 1 nulls the plans for kept cadences. Two things can make `keptLocked` return null in phase 2:

- `refreshShelves()` clears `stable[cadence]`. It is called from `historyReadingChanged` (a repair, reset or import removal) and from ArtistPicks.
- The system time zone changes, and `deviceDay` reads it on each call.

Phase 2 then builds from the null plan, and that one refresh publishes Home without Daily Mixes, More like X or Weekly Discovery. The original claim said midnight passing during the prefetch triggers this. It cannot.

**Evidence**
- `turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:508-533,564-586,754-763`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:73-75`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:711-722`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:112-117`

**User impact.** Turtle's main mixes vanish from Home for a moment.

**Fix.** Carry the shelves that phase 1 saw in Plan, and return them when phase 2 finds a null plan but no kept entry.
- Effort: S
- Hook lines: 0

### correctness-15 · low · A dial change made during startup can be overwritten by the restore of the saved dial

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** edge-case
- **Verification:** confirmed. Code verifier: the window is only the duration of one pref read early in startup.

**Claim.** `restoreDiscoveryDial` reads `PREF_DIAL` and then sets the UI state and the engine dial unconditionally. A move the listener makes between that read and the assignment is reverted in this session. The pref keeps the new value, so the next launch disagrees with this one.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:131-146,651-655,736-741`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:524-527`
- `turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:655`

**User impact.** Rarely, a dial position chosen right after launch snaps back.

**Fix.** Set a `dialTouched` flag in `setDiscoveryDial`, and skip the restore's assignment when it is set.
- Effort: S
- Hook lines: 0

### correctness-16 · low · The drive-log writer does blocking file I/O on Dispatchers.Default

- **Platforms:** android
- **State:** TURTLE
- **Reach:** common
- **Verification:** confirmed. Code verifier: batching limits this to one write per wake-up, and appends are short, so it is "a minor pool-hygiene issue".

**Claim.** The writer loop runs in TurtleScope, which uses Dispatchers.Default. The Android sink calls `length`, `delete`, `renameTo` and `appendText` synchronously, so each batch holds a CPU-pool thread during disk I/O.

**Evidence**
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/DriveLog.kt:30-41`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:78-82`
- `turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:116-119`
- `turtle/bridge/src/androidMain/kotlin/app/turtleplayer/bridge/DriveLog.android.kt:28-41`

**User impact.** On slow storage, a playback burst can briefly starve the CPU pool.

**Fix.** Wrap `sink.append(batch)` in `withContext(Dispatchers.IO)`, or run the writer on `Dispatchers.IO.limitedParallelism(1)`.
- Effort: S
- Hook lines: 0

## Strengths

- **Fail-open hook paths.** `rankRadio`, `rerankSearch` and `searchLocal` rethrow CancellationException and fall back to upstream's order. A Served tag records why (TurtleRuntime.kt:247-332, 431-452).
- **Queue-occurrence fencing.** Tags, the engine's short-term session and late radio pages are bound to an occurrence id, and left occurrences are remembered. A late page cannot move the session back (PlayerObserver.kt:76-79, 223-232; TasteEngine.kt:387-406).
- **Lock-free controls.** The engine reads its controls through a `@Volatile` reference to an immutable UserControls, with an identity-checked merge cache (TasteEngine.kt:148-168). TasteProfile is an immutable snapshot.
- **Robust migrations.** SQLite migrations 7 and 8 survive a database whose version was set back (`hasColumn` checks, `CREATE INDEX IF NOT EXISTS`). `transaction()` keeps the original error when ROLLBACK fails (SqlitePlayEventStore.kt:104-123, 257-268).
- **Serialised checkpoints.** ListeningSessionTracker serialises checkpoints end to end with a documented lock order, so a stale checkpoint cannot resurrect a closed play (ListeningSessionTracker.kt:120-153).
- **Safe imports and removals.** History imports and removals run under NonCancellable plus a dedicated write lock, so an import is never stored without the rebuild that reads it (TurtleRuntime.kt:688-708).
- **Keyset paging.** `463a5b79b`'s listening page reads the log through a keyset cursor (`started_at_ms`, `id`). Imported plays with identical timestamps are never skipped or repeated, and the store mutex is released between pages (SqlitePlayEventStore.kt:357-374; TurtleListening.kt:148-168).
- **No lost rebuild requests.** CoListeningSync's rebuild-request channel re-queues requests that a cancelled receive took but never delivered, so no `rebuildNow` caller waits forever (CoListeningSync.kt:44-51).

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| code-health: [BLOCKER] Shell's entire UI is English-only, while a reachable picker offers 57 languages | still-open | `turtle/ui/src/commonMain/composeResources/` holds only `font/` and `values/`. `turtle/bridge/src/commonMain/composeResources/` holds only `values/`. There is no `values-XX` folder. |
| code-health: [BLOCKER] Android cloud backup carries the listening history and the drive log off-device by default | still-open | AndroidManifest.xml:71-73 still sets `allowBackup=true`. The backup rules exclude neither `turtle.db` (with its `-wal` and `-shm` files) nor `turtle-drive*.log`. A restore also brings back a stale `open_play` checkpoint (SqlitePlayEventStore.kt:276-280), which `recover()` appends as a play on first launch. |
| code-health: [MINOR] 36 runCatching and broad-catch sites with no CancellationException handling | partly-fixed | Suspend-context runCatching remains at TurtleRuntime.kt:152,184 and InfinityMix.kt:220-227,377,708,765,795. Lines 765 and 795 swallow the batch timeout's CancellationException, so the batch keeps filling with familiar picks after its own deadline. |
| code-health: [MAJOR] Only one CI workflow actually runs | not-checked | Outside this correctness and concurrency pass. |
| code-health: [MAJOR] 206 of 549 Turtle tests never run on a pull request or a push | not-checked | Outside this pass. None of the races above has a multi-threaded test. |
| taste-ranking: [BLOCKER] One malformed byte in the saved taste state discards every listener control | partly-fixed | `5a50f174b` decodes each field on its own (TasteState.kt:56-80). The TrackKey constructor in `lessTracks` and `recent` (TasteState.kt:68,81) can still throw and null the whole state. TurtleRuntime.kt:732-735 still lets the next play overwrite an unreadable state. See correctness-04. |
| taste-ranking: [BLOCKER] The engine's own Up Next, autoplay and seeded-radio pipeline has no caller | still-open | No production call exists to `taste.upNext`, `startAutoplay`, `startRadio`, `radio` or `nowPlaying`. `autoplayActive` is therefore never true, so every `if (autoplayActive) rerankLocked()` is dead code in production. |
| taste-ranking: [MAJOR] Profile rebuilds hold the mutex that ranking needs within 1500 ms | still-open | TasteEngine.kt:185,191-204,787-805 are unchanged. The scoring loop (TasteEngine.kt:355-361) has no suspension point, so the 1.5 s timeout cannot cut it. |
| taste-ranking: [MAJOR] Graph eviction drops niche favourites before popular strangers | still-open | CoListening.kt:119-124 still evicts by lowest total edge weight, with no protected set. |
| taste-ranking: [MINOR] weekendDays is hard-coded to ISO Saturday and Sunday | still-open | TasteProfile.kt:47 has `setOf(6, 7)`. TurtleModule.kt:129-137 passes no TasteConfig. TasteEngine.kt:568 still hard-codes a Monday week start. |
| taste-ranking: [MAJOR] HEARD_BEFORE / Infinity DISCOVERY tagging / POPULARITY-FRESHNESS / embeddings sizing / candidate universe / SEED_SIM / single objective / per-item why / mood-mute entry / unvalidated weights | not-checked | Ranking-quality findings, outside a correctness and concurrency hunt. |

## Refuted

None. Every finding survived verification. Eight were corrected, with six of them downgraded in severity, and eight were confirmed as written.
