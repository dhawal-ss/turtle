# Recommendation and taste engine

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

At HEAD 463a5b79b the taste engine is unchanged since the 26 Nov audit, with one exception: commit 5a50f174b made TasteState decode each field on its own. Every other prior blocker and high finding in turtle/engines/taste is still open, so this report concentrates on what that audit missed.

In production the engine still only reorders lists that other code produced: radio pages, Smart Shuffle candidates and Infinity genre pools, all through rankExternal. It also supplies Infinity's "for you" picks (forYou) and the Home shelves. Its own Up Next, autoplay, startRadio, setMood and cluster mute/boost still have no caller. Retrieval is still limited to what YouTube radio pages taught the on-device graph. Release Radar downloads artist pages and then throws away their top-songs and related-artist shelves. Those shelves are a cheap signal, but related artists come with no songs, so making them playable would need a few extra fetches.

The most serious new defect is in the feedback loop. One "Less like this" tap on the playing song gives the artist two marks. Two marks is the Home threshold for treating the whole artist as disliked, and "Show again" takes back only one.

Three ranking-quality gaps are medium. They bias the engine but break no path:
- Discovery credit is booked on songs the listener already knows: kept shelves, Infinity picks and saved songs. This biases the Thompson posterior upward, but only within the listener's dial range.
- Long-term surfaces score candidates twice against the mean taste and never calibrate across clusters. Per-cluster Daily Mixes soften this on Home.
- Smart Shuffle and Infinity rank a mix of several seeds' radios against the first seed only, at SEED_SIM 3.5. In Infinity this mostly delays the second seed's songs rather than dropping them.

The lock problem is narrower than first claimed. A full profile rebuild runs under the engine mutex when the library set changes (in-app likes do not trigger it), on co-listening rebuilds, and on the first Home build of a day or week. A radio page requested during that window can fall back to YouTube order. That needs a large history to hold the lock past 1.5 s.

There are two robustness gaps. TasteProfile carries the engine's non-thread-safe SongKeys cache across threads, and one exception ends the engine's play observer for the rest of the run. Persisted state is checked for syntax but not for valid ranges, and a record that cannot be read is overwritten with defaults on the next play.

Nothing from Turtle runs on iOS or iPadOS: no engine, no bridge and no Shell. Tests gate a synthetic replay of recommendations(), a path no listener reaches, and bridge tests run only on release tags.

## Findings

### taste-recs-01 · high · One "Less like this" tap on the playing song gives the artist two marks; "Show again" takes back one

- **Platforms:** android, windows, macos, linux
- **State:** TURTLE
- **Reach:** common
- **Verification:** confirmed.
  - Code verifier: "I traced the whole chain at HEAD 463a5b79b and it holds as stated."
  - Reach verifier: "It is a listener-visible bug on a common path: one dislike hides a loved artist from Home, and 'Show again' does not fully restore them."

**Claim.** TurtleRuntime.lessLikeThis applies LessLikeThis.Track to the controls, which adds one artist mark. It then flags the playing song's play event as lessLikeThis. When that play closes, TasteEngine.onPlayEvent applies LessLikeThis.Track again and adds a second mark. HomeRowConfig.dislikedArtistMarks is 2, although its own KDoc says a song mark "adds one". Undo removes only one mark. The mark left behind keeps the artist out of Smart Shuffle and out of mix seeds, and the Hidden page does not show it.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:478, 484
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningSessionTracker.kt:238, 300
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:217 (second apply), 941 (mix seeds need 0 marks)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/UserControls.kt:82-85 (always +1), 114-126 (undo removes one), 105-108 (hidden() lists no artist marks)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/HomeRows.kt:54-58, 214
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/SmartShuffle.kt:92
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Ranker.kt:76; Features.kt:179
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:183-186 (the doubled count is saved), 524-537 (undo)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:570-572; ShellDesktop.kt:693; ShellInfinity.kt:461; ShellPlayerSheets.kt:452, 459
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:177-184 (skips 250 ms later, which closes the marked play)
- turtle/engines/taste/src/commonTest/kotlin/app/turtleplayer/taste/TasteEngineTest.kt:122-131 (asserts 1 mark but never feeds the marked play)

**User impact.** A listener marks one disliked song by an artist they love. The artist then drops out of Home rows, loses 1.4 logits instead of 0.7 in every ranking, vanishes from Smart Shuffle and stops seeding mixes. "Show again" does not bring the artist back to Smart Shuffle or to mixes. A Less tap on a song that is not playing adds only one mark.

**Fix.** Make UserControls.apply(LessLikeThis.Track) idempotent per track: increment the artist count only when the track is not already in lessLikeThisTracks (UserControls.kt:82-85). Add an engine test that taps Less, feeds the marked play, asserts 1 mark, and asserts 0 after undo.
- Effort: S
- Hook lines: 0

### taste-recs-07 · high · Nothing from Turtle runs on iOS or iPadOS

- **Platforms:** ios, ipados
- **State:** MISSING
- **Reach:** every-listener
- **Verification:** corrected, severity stays high.
  - Code verifier: "The claim understates the scope": turtle-ui is also android/desktop only, and turtleAppModule loads only in androidApp and desktopApp.
  - Reach verifier: "an iOS or iPadOS build at HEAD is plain upstream Metrolist", and the proposed Koin hookup "creates a dependency cycle".
  - Original claim: only the taste engine was missing.

**Claim (corrected).** No Turtle code reaches iOS or iPadOS.
- The engines target only jvm.
- :turtle-bridge and :turtle-ui target only android and jvm("desktop").
- shared's iOS Koin start loads only upstream modules.
- The iOS radio loader (IosPlaybackController.loadRadioRecommendations) has no Turtle call.

An iOS build is therefore plain Metrolist: no Shell, no shelves, no radio re-ranking, no Infinity Mix, and no Turtle history or search. build-ios.yml is manual dispatch only and is not part of turtle-release.yml. This is a documented deferral (release.md:191), but it conflicts with the six-platform goal and the sideloaded IPA plan. The engine code itself is commonMain-only, so a port is plausible.

**Evidence**
- turtle/engines/build.gradle.kts:16-20
- turtle/engines/taste/build.gradle.kts:1-11
- turtle/bridge/build.gradle.kts:16-29, 46 (depends on :shared)
- turtle/ui/build.gradle.kts:17, 27
- turtle/bridge/src (no iosMain)
- shared/src/iosMain/kotlin/com/metrolist/shared/MetrolistPlatform.kt:35-44
- shared/src/iosMain/kotlin/com/metrolist/shared/playback/IosPlaybackController.kt:1378-1400
- shared/build.gradle.kts:292-299
- androidApp/src/main/kotlin/com/metrolist/android/App.kt:249; desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:988
- .github/workflows/build-ios.yml:1-4
- turtle/docs/release.md:191
- turtle/HOOKS.md:46 (wrongly says Shell Home replaces upstream's on iOS)

**User impact.** iPhone and iPad listeners get none of Turtle. Two of the six target platforms ship without the product.

**Fix (corrected).** The original fix proposed loading turtleModule from shared's iOS Koin start, which would create a dependency cycle. The work needed:
1. Add iosArm64 and iosSimulatorArm64 to the engines, :turtle-bridge and :turtle-ui, with iosMain actuals for turtleDatabaseSpec, previousExit, driveLogSink and startPlatformSignals.
2. Add an iOS umbrella framework module that depends on :shared and :turtle-ui and starts Koin with turtleAppModule. iosApp then links that framework.
3. Add a rankRadio slot in shared, called from IosPlaybackController, plus an observePlayer call on iOS.
4. Add a macOS CI job and an iOS entry in turtle-release.

- Effort: XL (originally L)
- Hook lines: about 4 to 6 (originally 2)

### taste-recs-02 · medium · Full profile rebuilds hold the lock that radio ranking waits on

- **Platforms:** android, windows, macos, linux
- **State:** TURTLE
- **Reach:** conditional
- **Verification:** corrected from high to medium.
  - Code verifier: "Every Home build" is wrong, because "the heavy build under the lock happens only" on the first build of a period, after refreshShelves, or after an empty build.
  - Reach verifier: "The headline trigger, 'liking the playing song', does not reach this code", because SongLikeState never writes Song.liked.
  - Original claim: every like and every Home build rebuilt the profile under the lock.

**Claim (corrected).** A full refreshLocked runs under the engine mutex in three cases:
- the saved set changes through a library add or remove, a YouTube library sync or an import;
- CoListeningSync rebuilds embeddings, at most every 15 minutes and only after the graph changed;
- the first Home build of a day or week builds the uncached shelves.

refreshLocked reads up to 730 days of events with no limit, then rebuilds the stats and k-means. The engine's own comment says this holds the lock "for seconds". rankRadio waits on the same mutex twice within its 1.5 s budget, once in profile() and once in rankExternal. If the lock is held for 1.5 s or more, the page falls back to YouTube order, tagged Served.TIMEOUT, and the listener is not told. Waiting on the mutex can be cancelled, so playback is never delayed past the budget. The 7e6a83f08 note about the missing cancellation point concerns rankExternal's own scoring loop, which is a separate issue. In-app likes do not trigger a rebuild, and routine Home refreshes reuse the kept shelves.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:191-195, 787-800, 734, 473, 339, 508-534, 572-586
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteProfile.kt:512-533
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/LibrarySync.kt:56, 68-77
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:200-201, 295-319, 785
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CoListeningSync.kt:73-77, 133
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:319-323 (unbounded read)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:96-107, 264-265
- shared/src/commonMain/kotlin/com/metrolist/shared/state/SongLikeState.kt:592-610
- shared/src/commonMain/kotlin/com/metrolist/shared/state/SongLibraryState.kt:33-50
- turtle/docs/plans/2026-11-29-performance-and-explore.md:170-171 (reading 100k plays takes about 900 ms)

**User impact.** For listeners with large or imported histories, a radio, autoplay or Infinity page requested during a rebuild can lose its personal ranking without notice. Light histories are unlikely to cross the budget.

**Fix.**
1. Make setSavedTracks incremental: call builder.addSaved and then updateProfileLocked, and defer k-means to CoListeningSync's cadence.
2. Make refreshLocked copy-on-write: build without the lock and swap the result in under it.
3. Add ensureActive() in the scoring loops of rankExternal; this belongs with the separate cancellation issue.

Building Home on a snapshot, which the original fix proposed, is unnecessary because of the kept-shelf caching.
- Effort: M
- Hook lines: 0

### taste-recs-03 · medium · Discovery successes are booked on songs the listener already knows

- **Platforms:** android, windows, macos, linux
- **State:** TURTLE
- **Reach:** common
- **Verification:** corrected from high to medium.
  - Code verifier: the effect "is bounded by the discovery dial's clamp", and old evidence decays at 0.99 with total evidence capped at 200.
  - Reach verifier: "a learning-quality bias on a real path, not a broken common path".

**Claim (corrected).** TasteEngine.onPlayEvent (TasteEngine.kt:220-221) trusts the play's stored slot and never checks whether the song was already known. Stale DISCOVERY slots come from three places:
- Kept Home shelves keep each item's build-time slot for the whole day, or the whole week for Weekly Discovery.
- Infinity hardcodes DISCOVERY for Genre and More-like picks, and fresh() admits songs with fewer than 3 plays.
- HEARD_BEFORE ignores saves, so a saved but unplayed song gets a DISCOVERY slot.

Each later play of such a song that is finished, liked or added, and is not back to back, books another SUCCESS. The skew runs one way, upward, but it stays inside the listener's dial range.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:213-222, 565-585, 364, 428, 653, 876, 745
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Exploration.kt:86-99, 115-116
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningSessionTracker.kt:199
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/KeptShelves.kt:117, 140-141
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:207-213; TurtleModule.kt:444-450
- turtle/bridge/src/desktopTest/kotlin/app/turtleplayer/bridge/TurtleHomeShelvesTest.kt:289-292 (stale slots acknowledged)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:461-467, 581-584
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Ranker.kt:107; Features.kt:148; TasteProfile.kt:218-221
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/UserControls.kt:15-20

**User impact.** The discovery share in ranked radio, Infinity "for you" and Daily Mix composition drifts toward the top of the range the listener chose. It never goes past that range.

**Fix.** Read `profile.hasHeard(event.track)` before `builder.add(event)`; `profile` is still the pre-event snapshot at that point. Update the posterior only when the slot is DISCOVERY and the song was not known. Otherwise treat the play as NEUTRAL. Add a test in which a kept Weekly item played on two days updates the posterior once.
- Effort: S
- Hook lines: 0

### taste-recs-04 · medium · Long-term surfaces count the mean taste twice and never calibrate across clusters

- **Platforms:** all
- **State:** TURTLE
- **Reach:** common
- **Verification:** corrected from high to medium.
  - Code verifier: "Each taste cluster already gets its own Daily Mix, ranked against that cluster's centroid", so a minority taste does have a Home surface.
  - Reach verifier: "the real defect is the missing calibration, not only the double count", and nulling sessionVector for forYou "drops that generator's candidates".

**Claim (corrected).** These surfaces pass sessionVector = profile.longTermVector:
- Weekly Discovery, both the vector path and its fallback (TasteEngine.kt:1071, 1085)
- forYou (:426)
- Fresh for You (:1124)
- Rediscover (:1131)
- cold-start autoplay, through SessionModel.vector()'s fallback

So SESSION_SIM (1.6) and LONG_TERM_SIM (1.0) score the same cosine, 2.6 logits per unit. For an 80/20 listener split across two unrelated scenes, minority candidates trail by about 1.9 logits; without the double count the gap would be about 0.7. The square-root retrieval quota is undone by the single global sort and the greedy assembler, and nothing calibrates the delivered list. Per-cluster Daily Mixes and boostCluster soften this on Home. Infinity reaches forYou only as its third discovery fallback. The familiar-fallback point does not apply to Weekly Discovery, which composes with familiarShare 0.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:426, 1071, 1085, 1124, 1131, 883-890, 999-1015, 958, 1072, 1079-1083, 115
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/SessionModel.kt:142-151
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Ranker.kt:51-53
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Features.kt:134-139
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteProfile.kt:494-499
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Generators.kt:78-80, 98-103
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Queue.kt:144-155
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Clustering.kt:14
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:677-718
- turtle/docs/specs/2026-11-26-spotify-audit/spotify/sp-research-arch.md:24, 41

**User impact.** A listener with uneven tastes gets Weekly Discovery, Fresh for You and Rediscover shelves that lean heavily toward their majority taste. "Nearly all pop" is plausible, but no test demonstrates it.

**Fix (corrected).**
1. Zero the SESSION_SIM feature on surfaces with no live session. Do not null sessionVector for forYou, because SessionGenerator retrieves with it.
2. Add cluster-share calibration to compose() and QueueAssembler: either a KL penalty or an SPDD dual variable per cluster.
3. Gate the change with a cluster-coverage metric.

- Effort: S for step 1, M for calibration
- Hook lines: 0

### taste-recs-05 · medium · Smart Shuffle and Infinity genre pools rank several seeds' radios against the first seed only

- **Platforms:** android, windows, macos, linux
- **State:** TURTLE
- **Reach:** common
- **Verification:** corrected from high to medium.
  - Code verifier: in Infinity "seed 2's songs are delayed, not removed".
  - Reach verifier: "no data is lost and nothing crashes or breaks", and the eligibleExternal part of the fix "does nothing".

**Claim (corrected).** SmartShuffleBridge picks up to three seeds by different artists "so the mix spans the playlist". It merges their radios and then calls rankExternal(seeds.first(), ...). Once the co-listening store has vectors, SEED_SIM (3.5) rewards closeness to seed 1 only. That outweighs RETRIEVAL's spread of at most 0.25. Smart Shuffle uses only the top of the ranking, about one pick per 3 playlist songs and at most 2 per artist, so songs near seeds 2 and 3 can drop out. Seeds are reshuffled on each press.

InfinityMix.fillGenre does the same with two seeds, but there every ranked song is pooled. The second seed's songs are therefore played later rather than lost, and both seeds come from the same genre query.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SmartShuffleBridge.kt:56-57, 59, 65, 70, 86-110
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:352-358, 82
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Features.kt:135
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Ranker.kt:73, 78
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/SmartShuffle.kt:11, 13, 77-105
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:742-750, 763-780, 817-824, 842
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:122-126; YouTubeSeams.kt:57
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSmartShuffle.kt:39

**User impact.** On a playlist that mixes styles, Smart Shuffle's added songs lean toward one randomly chosen corner of it. The skew is strongest on short and medium playlists.

**Fix.** Add an optional seeds list, or a candidate-to-seed map, to rankExternal. Compute SEED_SIM as the maximum over the seeds or against the seed that proposed the candidate. Pass every seed from SmartShuffleBridge.kt:70 and InfinityMix.kt:775. No eligibleExternal change is needed, because both callers already exclude the seeds. Add a test that checks two seeds' neighbourhoods are interleaved in the top 10.
- Effort: S
- Hook lines: 0

### taste-recs-06 · medium · Retrieval is bounded by radio pages, and Release Radar's artist pages are only partly used

- **Platforms:** android, windows, macos, linux
- **State:** TURTLE
- **Reach:** common
- **Verification:** corrected from high to medium.
  - Code verifier: feeding a known artist's top songs "adds almost no edges", and related ArtistItems "carry no songs".
  - Reach verifier: the root limit "was already the prior audit's BLOCKER", and this finding adds "a cheap extra signal".
  - Original claim: the fix added no network calls and would widen the pool.

**Claim (corrected).** The co-listening graph learns only from radio pages, including ArtistPicks' top-songs and radio pass, and from back-to-back finishes. YouTubeReleaseCatalog.releases() fetches up to 15 known artists' pages per refresh, cached for 12 hours. It keeps only AlbumItems and discards the top-songs shelf and any related-artist shelves. The top songs are same-artist, and observeRadio skips same-artist links, so feeding them back mainly gives familiar artists more remembered songs. The related-artist items are the real new-artist signal. But candidates need remembered tracks, so an artist that has only a related link still yields nothing to play. Making those artists playable needs extra fetches.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/CoListening.kt:22-26, 46-55, 269-280
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/YouTubeFreshReleases.kt:309-319, 370-379
- shared/src/commonMain/kotlin/com/metrolist/shared/model/Models.kt:297-321
- shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeArtistParser.kt:256-270 (the "header" section holds the artist itself)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/ArtistPicks.kt:211-221
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Generators.kt:53-55, 184-188
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:117
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:123-136; YouTubeSeams.kt:51-58; TurtleRuntime.kt:297

**User impact.** Discovery keeps proposing the same neighbour artists. Turtle cannot surface an artist that no radio page on this device has included.

**Fix (corrected).**
1. Harvest ArtistItems from the page's shelves, excluding the "header" section, into a weak observeRelated edge.
2. Fetch one or two top songs for the strongest new neighbours on a small network budget, so those artists become playable.
3. Optionally cache the scanned artist's top songs in SongCache and the graph.
4. Protect profile artists from graph eviction first.

- Effort: M
- Hook lines: 0

### taste-recs-08 · medium · TasteProfile shares the engine's non-thread-safe SongKeys across threads, and one exception ends the play observer

- **Platforms:** android, windows, macos, linux
- **State:** TURTLE
- **Reach:** edge-case
- **Verification:** confirmed. Code verifier: "The engine's own comment at TasteEngine.kt:735 says '[songs] is not' thread-safe ... so the hazard is known and this path was missed."

**Claim.** TasteProfile stores `songKey = songs::of`, which points at the engine's unsynchronized LinkedHashMap cache (documented "Not thread-safe"). profile() returns the profile after it releases the lock. InfinityMix.fresh() and MixAbout.knownBy then call hasHeard on Dispatchers.Default, while engine work writes to the same map under the lock. Concurrent writes can corrupt the map. Once the 20,000-entry cap is reached, `cache.keys.first()` eviction can throw ConcurrentModificationException. TasteEngine.observe's collect has no try/catch, so one exception in onPlayEvent ends learning until the app restarts.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/SongIdentity.kt:12-13, 15-29
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteProfile.kt:211, 221-222, 438, 507, 517
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:102-103, 122, 207, 473-476, 733-737
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:377, 581-584
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/MixAbout.kt:72-73
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:159
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:246-255
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:177

**User impact.** This needs an Infinity fill or a Home shelf description to run at the same moment as engine work. The effect can be wrong song identities, for example a twin upload counted as new. At worst, taste silently stops learning for the rest of the session.

**Fix.** Memoize song identity on TrackMeta, the way 5a50f174b memoized artistKey, so that SongKeys becomes pure and TasteProfile captures no lambda. Failing that, synchronize SongKeys.of. Wrap onPlayEvent in TasteEngine.observe in a try/catch that rethrows only CancellationException and logs everything else.
- Effort: S
- Hook lines: 0

### taste-recs-09 · medium · Persisted taste state is checked for syntax only, and a record that cannot be read is overwritten on the next play

- **Platforms:** android, windows, macos, linux
- **State:** TURTLE
- **Reach:** edge-case
- **Verification:** corrected, severity stays medium. Code verifier: "The auditor missed that rerankLocked runs inside onPlayEvent (line 237), so with autoplay active the bad state also kills the observer", and the version-mismatch case "cannot happen yet, because VERSION has only ever been 1".

**Claim (corrected).** TasteState.decode (TasteState.kt:77-79) accepts any parseable double for exploration alpha and beta, including 0, negative numbers, NaN and Infinity. Encode never writes such values, so they appear only if the stored text is damaged or edited. When they do appear, Distributions.gamma's require throws in every sampleShare call, which breaks:
- rankExternal (radio served Served.FAILED)
- forYou (Infinity's runCatching returns an empty list)
- radio()
- rerankLocked, which runs inside onPlayEvent when autoplay is active, so the play observer dies as well

NaN and Infinity never heal through update.

Separately, a first line other than "turtle-taste-state 1" makes decode return null. restoreTasteState only logs. tasteRestored still completes, so the next play's save writes default controls over the stored text. Today this needs first-line damage; it becomes a downgrade or restore hazard at the first VERSION bump. Cluster anchors of the wrong dimension decode but never match.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteState.kt:44, 48-50, 77-79
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Exploration.kt:30, 63-69, 101-111, 115-116
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:213-239, 364, 428, 653, 876, 754-765
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:132-136, 183-186, 308-312, 725-735
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:708
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/UserControls.kt:37-38
- turtle/engines/taste/src/commonTest/kotlin/app/turtleplayer/taste/TasteEngineTest.kt:463-497 (unparseable text only)

**User impact.** This happens only after the stored state is damaged, or, later, after a version change. Then either taste ranking and learning stop for good, or every mute and hide the listener set is wiped without notice.

**Fix.**
1. Accept alpha and beta only when they are finite, greater than 0 and at most 1e6. Otherwise use the prior.
2. Keep anchors only when their size equals EMBEDDING_DIM and their values are finite.
3. Coerce invalid state to the prior in sampleShare as a second guard.
4. When importState fails, copy the raw text to a "taste_state_unreadable" pref before anything can save over it.
5. Read the known fields of higher versions instead of returning null.
6. Add a test for each case.

- Effort: S
- Hook lines: 0

### taste-recs-10 · medium · A thin vector build of Weekly Discovery or More like X skips the radio fallback and hides the row for the whole period

- **Platforms:** android, windows, macos, linux
- **State:** TURTLE
- **Reach:** edge-case
- **Verification:** confirmed. Code verifier: a vector Weekly ranking spanning one artist "is kept for its period and never shown. The fallback radio is never fetched for it." The verifier also noted that the offline Daily Mix point is a quality issue only, not a missing row.

**Claim.** Weekly Discovery falls back to radios only when the vector ranking is completely empty, and the vector branch has no size floor. Because compose caps each artist at 2, a ranking that covers one artist yields 2 items or fewer. More like X with a vector never prefetches X's radio. stableLocked keeps any non-empty build for its day or week, while the bridge hides shelves with fewer than 4 items. The row is then missing for the whole period, even though a fallback existed.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:512-519, 1046-1066, 1077-1091, 565-585, 52
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:226-228, 262
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/HistoryFallback.kt:38-44

**User impact.** For a listener with a young co-listening graph, Weekly Discovery can be absent from Monday to Sunday.

**Fix.**
1. Treat a vector build below minFallbackShelfSize as empty.
2. Always prefetch the discovery seeds and the More like X pick, then compose vector picks first and radio picks after.
3. Keep a build in stableLocked only when each shelf meets a floor shared with the bridge through TasteConfig.
4. Do not keep a build made while a prefetch failed.

- Effort: S
- Hook lines: 0

### taste-recs-11 · medium · Weekly Discovery has no exposure memory, so unplayed songs can come back

- **Platforms:** all
- **State:** TURTLE
- **Reach:** common
- **Verification:** corrected, severity stays medium. Code verifier: "Repetition is therefore conditional on low graph churn, not guaranteed", and the Daily Mix generalization "is partly wrong for artist mixes".

**Claim (corrected).** Weekly Discovery's only freshness filter is !profile.hasHeard. compose passes no history and a fresh RecentlyRecommended(1), and kept shelves cover only the current period. A song shown last week and not played can therefore return. Ranking is deterministic, so how much repeats depends on graph churn. The graph returns neighbour songs newest first and shifts as it learns from radio pages. Heavy radio and Infinity users see some natural churn. Listeners whose graph rarely changes see mostly the same picks. Cluster mixes share the issue. Artist Daily Mixes draw fresh upstream radios for each build, so it does not apply to them.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:1070-1073, 895-911, 565-575, 882-891, 966-996
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Generators.kt:151-196
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/CoListening.kt:100-107, 270-278

**User impact.** A listener who skims past this week's discoveries can see many of them again next Monday.

**Fix.** Keep an impression log in TasteState: the item keys placed by each WEEKLY and DAILY build, about 4 weeks and 7 days of history respectively, capped at a few hundred keys. Drop items shown in the last 2 to 3 weeks and not played. Apply an impression discount in compose. The log also gives measurement an impression denominator.
- Effort: S
- Hook lines: 0

### taste-recs-13 · medium · Infinity genres come from hardcoded English searches, not YouTube's localized Moods & genres

- **Platforms:** android, windows, macos, linux
- **State:** TURTLE
- **Reach:** common
- **Verification:** corrected, severity stays medium. Code verifier: the "mostly English-language songs" impact "is a runtime guess the code cannot settle", but the structural gap is real.

**Claim (corrected).** Infinity's 38 genres and moods are fixed English search strings, sent through source.search to seed radios. They are unrelated to the localized Moods & genres taxonomy that TurtleMoods has loaded since 156b12217, which carries YouTube's browse ids and localized headings. A market's own categories cannot become Infinity sources. How much English content non-English listeners actually get depends on YouTube's regional search localization.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:72-116, 733-745
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleMoods.kt:25-35, 64-78
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:180-186 (skips tune genre weights)

**User impact.** Listeners outside English-language markets may get off-target pools. Skips on those pools then push down a genre's weight when the query, not the genre, was the problem.

**Fix.**
1. Let InfinityGenre optionally carry a browse id and params from TurtleMoods.
2. When those are present, stock the pool from that category's playlists instead of from search.
3. Offer the picker from MoodsData, and use the English queries only until the page loads.
4. Map the current ids onto category ids where they match.

- Effort: M
- Hook lines: 0

### taste-recs-14 · medium · Tests and the replay gate never exercise the paths listeners hit

- **Platforms:** all
- **State:** TURTLE
- **Reach:** developer-only
- **Verification:** confirmed. Code verifier: "A pull request that changes turtle/bridge ... gets no bridge test run until a version tag is pushed", although regressions "are caught at release time, not missed entirely".

**Claim.** The replay gate scores TasteEngine.recommendations(), which has no production caller, on one synthetic world. No engine test covers:
- multi-seed rankExternal
- the lessLikeThis-then-play cycle
- discovery credit on kept shelves
- out-of-range persisted state

Those gaps are where taste-recs-01, 03, 05 and 09 sit. Bridge tests run only on release tags.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/eval/ReplayEvaluator.kt:18-28
- turtle/engines/taste/src/commonTest/kotlin/app/turtleplayer/taste/OfflineReplayTest.kt:20-22
- turtle/engines/taste/src/commonTest/kotlin/app/turtleplayer/taste/TasteEngineTest.kt:122-131, 493-496
- .github/workflows/turtle-engines.yml:29-39
- .github/workflows/turtle-release.yml:8-10, 164-180
- .github/workflows/reusable-desktop-verify.yml:126-128
- turtle/scripts/check-hooks.sh:16

**User impact.** Defects such as the double artist mark ship green, and regressions in Smart Shuffle or Infinity go uncaught until a release.

**Fix.**
1. Add an engine test for each defect above.
2. Add a replay Recommender that runs synthetic radio pages through rankExternal and Home through homeShelves. Gate it on NEW_ONLY recall and cluster coverage.
3. Run :turtle-bridge:desktopTest in turtle-engines.yml on pull requests.

- Effort: M
- Hook lines: 0

### taste-recs-12 · low · The co-listening graph's saved songs depend on an in-memory cache

- **Platforms:** android, windows, macos, linux
- **State:** TURTLE
- **Reach:** edge-case
- **Verification:** corrected from medium to low. Code verifier: "LibrarySync mirrors upstream's entire song table into SongCache's pinned `library` map", and upstream writes a row for every local play, so played favourites do resolve after a restart.
  - Original claim: Infinity's favourites also shrank across restarts.

**Claim (corrected).** CoListeningSync.load puts graph songs into SongCache's unpinned LRU, and save keeps a graph song only while cache.get(id) is non-null. Suppose a single run pushes more than 20,000 newer distinct songs through the LRU. Graph songs that were not seen again and are not in the song table are then left out of the next save, so the reloaded graph has fewer playable songs for those artists. Edges are kept. Favourites fail to resolve only when their row is missing from upstream's song table, which normal local plays do not cause.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/LibrarySync.kt:27-31, 55-59, 94-97
- shared/src/commonMain/kotlin/com/metrolist/shared/db/daos/SongDao.kt:329-331
- shared/src/commonMain/kotlin/com/metrolist/shared/db/HistoryStore.kt:436-440
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SongCache.kt:13-28
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:626-655
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CoListeningSync.kt:98-117

**User impact.** Very long sessions slowly shrink the set of songs the graph remembers for rarely refreshed neighbour artists.

**Fix.** On a cache miss in CoListeningSync.save, build a minimal SongItem from the TrackMeta, or persist the graph songs' SongItem JSON on their own.
- Effort: S
- Hook lines: 0

## Strengths

- Per-field TasteState decode (5a50f174b): a bad float, a missing pair separator or a bad posterior now costs only that field (TasteState.kt:61-79), with a test for each case (TasteEngineTest.kt:463-497).
- Track keys are memoized per TrackMeta instance without affecting equals or copy (Track.kt:90-99). This removes a regex and a Unicode normalization from every per-candidate, per-slot check.
- Ranking entry points moved off the UI thread (TurtleModule.kt:246, 254, plus rankRadio in 7e6a83f08). The commit message honestly records that the 1.5 s budget still lacks a cancellation point.
- Exclusions run on every path: eligibleExternal is pure and lock-free (ExternalEligibility.kt:47-63) and is applied before ranking and on every fallback (TurtleRuntime.kt:283-331).
- Attribution is honest. Unranked pages are tagged with no source or slot (TurtleRuntime.kt:406-416), so per-source learning ignores them, and TIMEOUT, FAILED and PROVIDER are kept apart from RANKED.
- Clustering is deterministic: inputs are sorted by key and the seed is fixed (TasteProfile.kt:524-535). Clusters are ordered by weight, with ties broken by first artist (TasteProfile.kt:555-566).
- The exploration policy refuses evidence the listener produced by hand: replays, steps back and imports are NEUTRAL (Exploration.kt:93-99).
- The queue assembler never relaxes its spacing, album-cap or repeat rules, and it dedupes by song identity across uploads (Queue.kt:97-155).
- Time is injected everywhere it matters (Clock, localDay and contextAt in TasteEngine.kt:84-95), and the Monday week start is computed correctly (TasteEngine.kt:566-569).

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| taste-ranking [BLOCKER] One malformed byte in the saved taste state discards every listener control | partly-fixed | Each field now parses on its own (TasteState.kt:61-79). Values are not range-checked: an alpha or beta that is 0, negative, NaN or Infinity throws in Distributions.gamma (Exploration.kt:30). A record that cannot be read (TasteState.kt:50) is still overwritten on the next play (TurtleRuntime.kt:732-735, 183-186). See taste-recs-09. |
| taste-ranking [BLOCKER] The engine's own Up Next, autoplay and seeded-radio pipeline has no caller | still-open | No production caller of startAutoplay, upNext, startRadio, radio, recommendations, setMood, muteCluster or boostCluster. Production uses rankExternal, forYou, homeShelves, keptShelves, the row scorers and the feedback calls. |
| taste-ranking [MAJOR] HEARD_BEFORE ignores saved songs and twin uploads | still-open | Features.kt:148 still tests only ts.plays > 0; the slot is derived from it (Ranker.kt:107). |
| taste-ranking [MAJOR] Infinity tags every genre and more-like pick DISCOVERY | still-open | InfinityMix.kt:461-466 still hardcodes DISCOVERY; fresh() still allows plays < 3 (581-584). taste-recs-03 gives one engine-side guard that also covers this. |
| taste-ranking [MAJOR] Two unrelated discovery-share mechanisms | still-open | infinityFamiliarShare is still linear (InfinityMix.kt:70, 375); the engine still uses a Thompson draw (TasteEngine.kt:364, 428). |
| taste-ranking [MAJOR] POPULARITY and FRESHNESS are never populated | still-open | SongItemMapping.kt:11-22 still sets neither. Features.kt:151-158 and 176 are unchanged. |
| taste-ranking [MAJOR] Part confidence is a no-op | still-open | TrackRepresentation.kt:83-84 still normalizes after scaling, which cancels the confidence. |
| taste-ranking [MAJOR] 64 dimensions with 8-nonzero random indexing | still-open | Vectors.kt:6 and CoListening.kt:257 are unchanged. Raising the dimension would silently disable saved cluster anchors (UserControls.kt:37-38). |
| taste-ranking [MAJOR] The whole candidate universe is about twelve thousand songs | still-open | CoListening.kt:22-26 is unchanged. See taste-recs-06. |
| taste-ranking [MAJOR] Graph eviction drops niche favourites before popular strangers | still-open | CoListening.kt:119-124 still evicts by total edge weight. |
| taste-ranking [MAJOR] Profile rebuilds hold the mutex that ranking needs within 1500 ms | still-open | Unchanged. Library changes and first-of-period Home builds also hold the lock. See taste-recs-02. |
| taste-ranking [MAJOR] SEED_SIM at 3.5 collapses radio toward the seed artist | still-open | Ranker.kt:78 is unchanged. It now also skews multi-seed surfaces (taste-recs-05). |
| taste-ranking [MAJOR] One "will it finish" objective serves every shelf | still-open | Every shelf still goes through rankLocked with HandTunedRanker defaults (TasteEngine.kt:882-891). |
| taste-ranking [MAJOR] A single song mark quietly penalises a whole artist, at three thresholds | still-open | SmartShuffle.kt:92, TasteEngine.kt:941 and HomeRows.kt:214 are unchanged. It is worse now: one tap writes two marks (taste-recs-01). |
| taste-ranking [MAJOR] Per-item "why this song" never reaches a listener | still-open | No Reason rendering beyond shelf titles and Infinity's four categories. |
| taste-ranking [MAJOR] Mood and cluster mute/boost have no Shell entry point | still-open | No caller of setMood, muteCluster or boostCluster outside the engine. |
| taste-ranking [MAJOR] The hand-set weights have never been validated against real listening | still-open | OfflineReplayTest still uses only SyntheticWorld (OfflineReplayTest.kt:20-21); ReplayEvaluator drives recommendations() (eval/ReplayEvaluator.kt:27). |
| taste-candidates [BLOCKER] Weekly discovery can only ever propose songs the device has already seen on a radio page | still-open | discoveryCollector is still onboarding, cluster and CF over the graph (TasteEngine.kt:117, 1070-1073). |
| taste-candidates [MAJOR] A dismissed mix is still built and keeps its slot | still-open | topArtistSeedsLocked, artistMixPlanLocked and clusterMixesLocked never read suppressedReasons (TasteEngine.kt:936-953, 999-1003). |
| taste-candidates [MAJOR] Dismissing "Because you replayed X" also removes X | still-open | Generators.kt:111-113, 138-140 and HistoryFallback.kt:88-90 are unchanged; CandidateCollector drops it (Generators.kt:352). |
| taste-candidates [MAJOR] No rotation mechanism | still-open | compose still passes RecentlyRecommended(1) and an empty history (TasteEngine.kt:907-910). See taste-recs-11. |
| taste-candidates [MAJOR] No cross-shelf dedup | still-open | Each shelf still uses its own RecentlyRecommended(1) (TasteEngine.kt:909, 526-533). |
| taste-candidates [MAJOR] Up to eight Daily Mix tiles | still-open | TasteEngine.kt:1003 and HomeLayout.kt:184-186 are unchanged. |
| taste-candidates [MAJOR] Artist mixes, More like X and the Weekly fallback share five radio pages | still-open | shelfUpstreamSeeds is still 5 (TasteEngine.kt:55, 916-917, 955). |
| taste-candidates [MAJOR] Only one "Because you ..." row, sticky seed | still-open | TasteEngine.kt:528 still uses listOfNotNull(pick). |
| taste-candidates [MAJOR] A mix's cover colour is positional | still-open | ShellHome.kt:196 still uses MIX_TINTS[i % MIX_TINTS.size]. |
| taste-candidates [MAJOR] On repeat can list the same song twice from two uploads | still-open | No SongKeys dedup in onRepeatLocked (TasteEngine.kt:1102-1112). |
| taste-candidates [MAJOR] Playlist-only rows score zero | still-open | HomeLayout.kt:300-306 is unchanged. |
| taste-candidates [MAJOR] Signed out with artist picks skipped, Made for you disappears | still-open | skip() still sets PREF_DISMISSED for good (ArtistPicks.kt:188-190). The Home empty state was not re-checked. |
| measurement [BLOCKER] PODCAST_EPISODE songs are never recorded and break run splitting | still-open | PlayerObserver.kt:274-276 and TurtleSpoken.kt:304-305 are unchanged. |
| measurement [MAJOR] Playback errors are never recorded locally | still-open | No ERROR signal; a failed start still reaches TasteProfile as a quick skip (TasteProfile.kt:49-56). |
| measurement [MAJOR] StartReason.UNKNOWN counts as a deliberate run restart | still-open | EarlyRuns.kt:47 still includes UNKNOWN. |
| measurement [MAJOR] The replay gate is saturated and partly circular | still-open | Goldens unchanged (OfflineReplayTest.kt:90-99). |
| measurement [MAJOR] The replay exercises a path no listener experiences | still-open | Still calls recommendations() (eval/ReplayEvaluator.kt:27). See taste-recs-14. |
| measurement [MAJOR] One seed, 30 listeners, no variance estimate | still-open | OfflineReplayTest.kt:20-21 is unchanged. |
| measurement [MAJOR] Bridge and Shell tests run only on release tags | still-open | turtle-engines.yml:29-38 runs only the engines check; bridge tests run only in turtle-release.yml:164-180. |
| measurement [MAJOR] Turtle's own log drives no listener-facing view | changed | 463a5b79b adds a listening page over Turtle's history (TurtleModule.kt:137-145), which resolves songs through the in-memory SongCache. |
| measurement [MAJOR] Two early-skip numbers / untagged surfaces / joined runs / no outcome evidence / holdout collapse / no non-developer evidence path / maturity ignores reset / no latency guardrail | not-checked | Measurement plumbing outside the engine's logic. |
| spoken-word [BLOCKER] Songs mistyped PODCAST_EPISODE are treated as spoken word end to end | still-open | TurtleSpoken.kt:304-305 is unchanged. |
| spoken-word [BLOCKER] Nothing can be removed from the podcast Continue listening shelf | still-open | continueEpisodes (TurtleSpoken.kt:185-196) still has no exclusion set. |
| spoken-word [MAJOR] findings (ordering, speed, backup, follow, played state, show notes, catalog, series, deletion, chapter playlist, desktop/Android tap, popularity, chapter list) | not-checked | Outside the recommendation engine. |

## Refuted

None. Every finding in this area survived verification, some in corrected form.
