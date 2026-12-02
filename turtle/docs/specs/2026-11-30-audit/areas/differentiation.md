# Best-in-class features and Turtle differentiators

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

Turtle's differentiators at 463a5b79b are real and mostly honest. You get on-device taste with no paid tier. The Infinity Mix has a 5-stop Steer dial. It re-mixes Up Next within a song, shows its blend as a number, and labels each pick with why it was chosen. Mix pages state the true share of songs you already know. The new listening page counts only real listens and hides figures it cannot back up. Search is local-first.

Per-song transparency stops at the Infinity Mix. Home mixes explain themselves at the mix level: shelf titles carry the reason, and the mix page gives the seed, the familiar/new share and the refresh cadence. Once their songs play, no song carries a reason. Smart Shuffle insertions look exactly like the playlist's own songs, even though the bridge tags each one with its source and slot (PlayerObserver.currentOrigin has no UI caller). Several engine capabilities have no caller at all: cluster boost and mute (TasteEngine.kt:468-470), boosted artists, the discovery-retention measure (DiscoveryReturn, developer-only) and the lyrics index. Taste clusters do reach Home as Daily Mixes, and a mix can be dismissed and undone.

The flagship has one high bug. The Infinity Mix stops being infinite after any relaunch, because its anchor, watcher, occurrence and why-labels live only in memory. One reason label claims "BECAUSE YOU LIKED X" for songs the listener only kept playing for a minute.

None of these differentiators exist on iOS or iPadOS. The engines build a JVM target only, and turtle-ui and turtle-bridge target only Android and desktop. Turtle also publishes no iOS build today. Porting needs an umbrella framework module, six bridge actuals and a player-observation hook, likely more than the 4 hook lines left in the budget.

Rival research shows openings Turtle can fill from code it already has. Spotify's Taste Profile is a two-market Premium beta. Deezer's Flow Tuner and YouTube's Ask Music show that listeners want direct steering. Apple Replay, Last.fm Pro and Spotify Wrapped show the value of year-round recaps; Turtle could offer one free, on-device and with imported history. Plexamp's Sonic Adventure and Guest DJ are paid. Spotify can exclude a playlist from your taste, and Turtle cannot. Most proposals need 0 upstream hook lines. The exceptions are iOS (likely 6 to 10 or more) and "Infinity from here" entries in upstream context menus (about 1 to 2 per menu builder).

## Findings

### differentiation-01 · high · The Infinity Mix stops being infinite after a relaunch

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** common. Desktop: every quit and relaunch while an Infinity queue is saved (persistentQueue defaults to true). Android: every process death followed by a queue restore. One tap on the Home Infinity card starts a fresh mix, which replaces the restored queue.
- **Verification:** confirmed.
  - Code: every link holds at HEAD; upstream restores the queue on both platforms and none of Turtle's Infinity state survives.
  - Reach: the header still reads "Playing from Infinity Mix" on Android while thumbs, refill, steering and learning are gone, which is a misleading, listener-visible break.

**Claim.** Everything that makes the Infinity Mix live is held in memory only: the queue anchor, the refill watcher, the mix's queue occurrence and the why-labels. Upstream restores the queue on relaunch, but Shell re-arms none of these. After the Android process dies or the desktop app restarts, the restored mix is a finite queue: no refill, no re-steer, no thumbs, no why-labels, and its plays tune nothing.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:431 (persistentQueue defaults to true)
- androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt:2545-2575; PlayerConnection.kt:480-497 (Android restore)
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/PlaybackStatePersistence.kt:177-200 (desktop restore)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:15-37 (anchor is in-memory, set only in play())
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellInfinity.kt:140-189, 205-209 (title and watcher in-memory; refill and resteer gated on isActive)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:210-229, 244-254 (mixGen = -1 until start(); restoreLocked skips why)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:274-279, 308-312 (feedback and onPlayEvent ignore untagged plays)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlayerObserver.kt:85-100, 200-231, 380 (tags in memory; stale-occurrence tags dropped)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:519-520, 561, 566-575, 773; ShellDesktop.kt:682, 689-690 (infinityOn gates thumbs and why-label)

**User impact.** The "never ends" promise breaks after an ordinary event, such as the phone killing the app overnight or quitting the desktop app. The mix plays out the queued songs, then stops or falls to upstream autoplay. Thumbs and the dial silently stop working.

**Fix.** Persist the anchor (first song id, title, sourceId) and the why entries of queued Infinity songs (capped by MAX_WHY) in turtle.db through a bridge pref. On the first TurtleBridge.attachController after launch, if the restored queue contains the anchor id, restore the anchor. If the title is the Infinity title, call a new InfinityMix.resume(queueIds, currentIndex): begin a new occurrence (observer.beginOccurrence), mark queued ids as served, re-tag them from the persisted why map with observer.tagAll using the new gen, then have ShellInfinity re-arm watch(controller, title). Add a desktop bridge test that restores into a new InfinityMix and checks refills and resteerRemovals.
- Effort: M
- Hook lines: 0

### differentiation-07 · high · None of Turtle's differentiators exist on iOS or iPadOS

- **Platforms:** iOS, iPadOS
- **State:** MISSING (the iOS app is upstream-only)
- **Reach:** No listener today, since Turtle publishes no iOS build. Every iOS and iPadOS listener once iOS ships, and anyone who builds or sideloads an IPA from this fork now.
- **Verification:** corrected (severity kept at high).
  - Code: shared/iosMain cannot install turtleAppModule, because turtle-ui depends on :shared and :shared builds the iOS framework; the bridge needs six actuals and iOS lacks an end-of-track flow.
  - Reach: a known, documented scope gap (release.md:191, prior audit release-ops.md:30), not a regression; high is defensible, critical is not.

**Claim (corrected).** Turtle has no iOS or iPadOS product. The engines, :turtle-bridge and :turtle-ui have no iOS targets. turtleAppModule is installed only by androidApp and desktopApp, so an iOS build is upstream Metrolist's UI with every TurtleUiSlots slot null: no taste, no Infinity Mix, no Steer, no why-labels, no listening page. turtle-release.yml publishes no iOS build. The work is more than adding targets: it needs a Turtle umbrella framework module plus upstream iosApp and Xcode edits (or a host registration seam), six bridge actuals and a player-observation hook against IosPlaybackController. Original claim: "mostly adding targets and three platform actuals", about 3 hook lines.

**Evidence**
- turtle/engines/build.gradle.kts:16-20 (only jvm; iOS "once we build on macOS")
- turtle/ui/build.gradle.kts:17, 27, 45 and turtle/bridge/build.gradle.kts:17, 27, 46 (android and desktop only; both depend on :shared)
- shared/src/iosMain/kotlin/com/metrolist/shared/MetrolistPlatform.kt:35-44 (Koin without turtleAppModule)
- shared/src/iosMain/kotlin/com/metrolist/shared/MainViewController.kt:83, 438 (renders MobileApp)
- shared/build.gradle.kts:291-301; iosApp/iosApp.xcodeproj/project.pbxproj:157; iosApp/iosApp.swift:10, 159 (framework "Shared" built from :shared)
- androidApp/src/main/kotlin/com/metrolist/android/App.kt:249; desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:988 (only loaders of turtleAppModule)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CrashResume.kt:89, 92; DriveLog.kt:94, 97; TurtleModule.kt:62, 720 (six expect declarations)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:198 (observePlayer needs onEndOfTrack); shared/src/iosMain/kotlin/com/metrolist/shared/playback/MusicPlayer.kt:332 (no EOF flow)
- turtle/HOOKS.md:22, 129 (86 lines used, 4 left under 90)
- turtle/docs/release.md:191; .github/workflows/turtle-release.yml; .github/workflows/reusable-ios-build.yml:59, 161

**User impact.** Two of the six target platforms get a different, older app with none of the features meant to make listeners choose Turtle over Apple Music on Apple's own devices.

**Fix.** Add iosArm64 and iosSimulatorArm64 to the engines (already pure commonMain). Add iOS targets and an iosMain to turtle-bridge with the six actuals (TurtleDatabase via the SQLite driver upstream uses on iOS, DriveLog, CrashResume and the rest) and to turtle-ui. Create a Turtle umbrella framework that exports shared, turtle-ui and turtle-bridge, or add a registration seam the Swift host calls, and install turtleAppModule from it. Add an end-of-track flow to the iOS player and feed it to TurtleBridge.observePlayer. Port radio-ranking and playback hooks (#10, #11, #25, #61) to iOS. Add an iOS job to turtle-release.yml on a macOS runner. Reconcile the hook budget with the owner first.
- Effort: XL
- Hook lines: about 6 to 10 or more (original estimate: 3)

### differentiation-02 · medium · Per-song "why" exists only inside the Infinity Mix; Smart Shuffle picks are unmarked

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Listeners who tap Smart Shuffle on a playlist or album page (ShellCollection.kt:407, :759) or start radio, then look at Now Playing or Up Next. Home mix listeners see mix-level reasons but not per-song ones.
- **Verification:** corrected (high to medium).
  - Code: "the only reason the listener ever sees is InfinityWhyLabel" is false, because Home shelf titles and the mix details page explain mixes.
  - Reach: the gap is per-song attribution, mainly for opt-in Smart Shuffle; nothing is broken, so medium.

**Claim (corrected).** InfinityWhyLabel reads only the Infinity state's why map, so it renders nothing for any other song. Songs that Smart Shuffle inserts into a playlist or album queue look exactly like the listener's own songs, even though the bridge tags them with source and slot. Started radio gives no per-song reason either. Home mixes explain themselves at the mix level ("Because you replayed X", "X Mix", seed, familiar/new share, refresh cadence), but that is lost once their songs play. Original claim: every suggestion outside Infinity is silent, reaching every listener.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellInfinity.kt:267-276 (InfinityWhyLabel reads only the Infinity why map)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:520, 561; ShellPlayerSheets.kt:342-343; ShellDesktop.kt:682
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlayerObserver.kt:194 (currentOrigin; only callers TurtleRuntime.kt:465, :483)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SmartShuffleBridge.kt:70-82 (SMART_SHUFFLE tags for attribution only)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSmartShuffle.kt:33-48 (no marker, count or toast)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Candidates.kt:88-96, 166-253; Queue.kt:26-37 (PlayOrigin, typed Reasons, QueueItem.reason)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:242-258; ShellMixDetails.kt:174-230; ShellHome.kt:637 (mix-level reasons exist)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/UserControls.kt:78, 92 (LessLikeThis.ForReason)
- https://newsroom.spotify.com/tag/shuffle/ (Spotify marks and explains Smart Shuffle picks)

**User impact.** Transparency is Turtle's headline promise, yet Spotify marks and explains Smart Shuffle picks and Turtle does not. The listener cannot tell a recommendation from their own playlist song, so cannot skip it knowingly or teach Turtle.

**Fix.** In the bridge, keep a per-id WhyInfo map beside the observer's tags, filled where tags are written: SmartShuffleBridge (source, slot, seed), rankRadio (RadioFrom plus Served RANKED, PROVIDER or TIMEOUT), the Home shelf launch (the shelf's Reason) and the engine Up Next (QueueItem.reason). Expose TurtleBridge.why(songId) as a StateFlow. Replace InfinityWhyLabel at ShellPlayer.kt:561, ShellPlayerSheets.kt:343 and ShellDesktop.kt:682 with a general WhyLabel ("ADDED BY TURTLE · LIKE <seed>", "NEW TO YOU · RADIO FROM <seed>"). Draw a radar glyph on Smart Shuffle queue rows. Tapping the label opens a sheet with source, familiar or new, who ordered it, and "Not for this reason" via LessLikeThis.ForReason.
- Effort: M
- Hook lines: 0

### differentiation-03 · medium · "Your finds": show the songs Turtle discovered that the listener kept

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Every listener who opens the listening page. Today the list would be nearly empty: measurement started 24 November, each find waits out a 7-day pending window, and untagged first plays make no pair.
- **Verification:** corrected (high to medium).
  - Code: a missing differentiator, not a broken path; and the proposed fix would count songs heard before the window as new finds.
  - Reach: no rival shows this, so Turtle is not worse than Spotify; report() also needs whole history in memory, against the paged design of 463a5b79b.

**Claim (corrected).** Turtle computes on device a per-surface rate of new-to-you songs saved or deliberately replayed within 7 days (DiscoveryReturn). Nothing in the app reads it, and the listening page shows only a bare new-artist count, so the discovery engine's payoff is invisible. Original claim rated this high under the owner's "features must visibly work" rule.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/eval/ListenerOutcomes.kt:18-23 ("developer diagnostics, never shown in the app")
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/eval/ListenerOutcomes.kt:200-307 (whole-history newness, pending pairs at 285-288, aggregate output only)
- turtle/bridge/src/desktopTest/kotlin/app/turtleplayer/bridge/LocalOriginReportProbe.kt:41 (only non-engine caller)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:331-355, 461 (no discovery section; newArtists tile only)
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningStats.kt:81-85
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleListening.kt:150-176; SqlitePlayEventStore.kt:357-373, 383-394 (window-scoped paged read)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Candidates.kt:42-43 (HOME_TURTLE covers all Home shelves)
- https://blog.metabrainz.org/2025/01/01/explore-your-year-in-music-2024/

**User impact.** Listeners would see the payoff of the dial and thumbs: "Turtle found 14 songs you kept this month", grouped by source, playable, with Play all. Spotify, Apple and YouTube never say which suggestions stuck.

**Fix.** Add a per-pair list output to DiscoveryReturn (track, surface, saved, replayed or both). Compute newness over all stored history, not the selected window: a paged pre-pass that builds the SongKeys seen-set, or a persisted first-heard-by-identity table. Do not call report() over full history in memory. Show saves and replays so far instead of waiting for closed windows. Resolve songs through SongCache. Show "Your finds" after Totals in ShellListening with a headline count, a per-surface chip row (group Home shelves by row, not just place), song rows with source chips, Play and Save as playlist. Hide until 3 finds exist and say finds count from this build onward.
- Effort: M-L
- Hook lines: 0

### differentiation-04 · medium · "Your taste" page: show and steer the clusters Turtle has learned

- **Platforms:** Android, desktop
- **State:** MISSING
- **Reach:** Any listener who opens Settings > Recommendations. Listeners with real clusters already see them on Home as Daily Mixes and can dismiss one and undo it.
- **Verification:** corrected (high to medium).
  - Code: clusters already reach Home as Daily Mixes, with Not interested and undo; what is missing is a profile view, any boost, and anchor-stable mutes.
  - Reach: Apple Music has nothing equivalent and Spotify's is a limited beta, so this is a differentiator gap, not a broken path.

**Claim (corrected).** muteCluster and boostCluster have no caller outside engine tests. Nothing writes boostedArtists, so USER_BOOST never fires. hidden() and undo() have no cluster entry. No page shows each cluster's share and top artists. "Less of this" exists for a Daily Mix through Not interested, but it is keyed on "mix:<lead artist>", not a ClusterAnchor, so it can drift when clusters rebuild. There is no positive "more of this" for a cluster or an artist. Original claim: the listener cannot see what Turtle thinks they like nor say less of a corner.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:468-476 (muteCluster, boostCluster, profile())
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteProfile.kt:179-188 (TasteCluster)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Features.kt:178 (USER_BOOST reads boostedArtists)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/UserControls.kt:46-56, 93-108 (no cluster in hidden())
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:957-958, 998-1014 (one DAILY_MIX per cluster)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Candidates.kt:228-229 ("mix:<first top artist>" key)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:511-515, 544-545; ShellHidden.kt:64 (mix dismissal and undo)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:438-448; ArtistPicks.kt:175 ("Your artists" feeds onboardingArtists)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:811-826 (cold-start pseudo-clusters)
- https://newsroom.spotify.com/2026-11-12/home-feed-updates/
- https://www.musicbusinessworldwide.com/deezer-launches-flow-tuner-to-give-users-more-control-over-algorithmic-playlists

**User impact.** A free, worldwide, on-device version of what Spotify sells as a two-market beta: 3 to 6 cards named by top artists, with share of listening and sample songs, each with Play, More of this and Less of this, plus artist Boost toggles, all undoable on the Hidden page.

**Fix.** Bridge: TurtleBridge.tasteClusters() maps profile().clusters to UI models via SongCache; add muteCluster, boostCluster and a new TasteEngine.setBoostedArtist(artist, on). Engine: add Hidden.Cluster(anchor) to hidden() and undo(), matched by ClusterAnchor (UserControls.kt:31-43). Route Daily Mix "Not interested" through muteCluster. UI: a ShellTasteProfile page under Recommendations; show "Not enough listening yet" for empty or cold-start clusters.
- Effort: M
- Hook lines: 0

### differentiation-05 · medium · Infinity from anything: a seeded, explained mix from a song, artist, playlist or mood search

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Listeners who want a mix around a specific song, artist, playlist or mood search. Today they get a seedless Infinity or a taste-ranked, dial-steered radio without why-labels, genre thumbs or a shown blend.
- **Verification:** corrected (high to medium).
  - Code: Infinity has more entry points than claimed, and radio is not static: rankRadio re-ranks it with the taste engine.
  - Reach: radio already has Like and Less like this and matches Spotify's song radio; and upstream context-menu entries need hook lines because MenuActionsSlot carries no item.

**Claim (corrected).** Every Infinity entry point (Home card, grid tile and shortcut, desktop transport button, desktop library row, Infinity sheet) starts the same seedless mix. InfinityMix.start() takes no seed; seeds come only from likes and minute-long keeps during play. No listener can open a seeded Infinity from a chosen song, artist, playlist or mood query. "Start radio" is taste-ranked and dial-steered, with Like and Less like this, but lacks why-labels, genre thumbs and the shown blend. Search's MOOD intent yields only a MixResult marker, which TurtleSearch drops. Original claim: radio is upstream's static radio with no thumbs, and the fix needs 0 hook lines.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:244-251 (start() takes no seed)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:286-288, 314-318, 679-692, 790-807 (likedSeeds and moreLike)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:155-173; ShellInfinity.kt:159-166
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:520, 561, 566-574, 683-687, 808-811; ShellDesktop.kt:419-422; ShellHome.kt:247-254, 444, 480, 510
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:611-625; TurtleRuntime.kt:225-300 (rankRadio)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:85-91; turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/ResultMerger.kt:138-139
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleSettingsSlots.kt:84-90 (MenuActionsSlot has no item); ContextMediaMenu.kt:534, 619; PlayerMenuComponents.kt:55, 126
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:441 (Shell's own Start radio row)
- https://9to5google.com/2025/03/26/youtube-music-ai-radios-tune/; https://support.google.com/youtubemusic/answer/17090260?hl=en

**User impact.** "Infinity from here" on any song, artist or playlist would open a seeded mix ("Infinity · from Blinding Lights") with the dial, thumbs and why-labels working. Typing "focus" in search would offer "Play a focus Infinity". This is the control YouTube's Ask Music sells, free and with no prompts.

**Fix.** Bridge: add InfinityMix.start(seed: SongItem?, moods: List<String>?) that pushes the seed onto likedSeeds and forces the more-like branch for the first FIRST_BATCH/2 picks; adjust the familiar/discovery split too, or the seed shapes fewer opening songs. UI: add "Infinity from here" in Shell's now-playing sheet, the artist page and a search card (0 hooks), keeping the Infinity title so title-based detection holds, with the seed on a subtitle line. Entries in upstream song, album and playlist context menus need the slot to pass the item. Search: when the top is a MOOD mix, render "Play an Infinity Mix for <mood>" mapped to InfinityGenres ids. Artist seed uses the artist's top song.
- Effort: M
- Hook lines: 0 for Shell surfaces; about 1-2 per upstream menu builder for context menus (original estimate: 0)

### differentiation-06 · medium · No way to keep a playlist or song out of Turtle's taste, or to take a play back

- **Platforms:** Android, desktop
- **State:** MISSING
- **Reach:** Listeners whose history mixes in plays that aren't theirs or aren't taste: a child's playlist, sleep sounds, a party queue. Pause history works only if turned on beforehand; recorded plays can only go via a full Reset taste.
- **Verification:** corrected (high to medium).
  - Code: Not interested is negative learning, not exclusion; workarounds exist (Pause history, Reset taste), so medium.
  - Reach: the gap is against Spotify only, since Apple Music has no per-playlist exclusion; plays from a playlist carry its title but not its id.

**Claim (corrected).** Turtle has no per-playlist or per-song "don't learn from this" and no way to remove one play from what taste reads. The controls are global: Pause history and Reset taste (a row-id cutoff). Per-song Not interested lowers affinity but keeps the plays. The listening page reads stored rows without the taste lens by design, so it would need its own filter. Original claim rated this high.

**Evidence**
- turtle/ui/src/commonMain/composeResources/values/strings_settings.xml:98-104 (Reset taste, Undo, Pause history only)
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/HistoryLens.kt:17-38 (repairLegacySkips and ignoreThroughId only)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TasteHistoryLens.kt:73-98 (whole-history reset and undo)
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/TrackFeedback.kt:10 (no exclude kind)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Candidates.kt:35-52 (no PLAYLIST place)
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/PlayEventStore.kt:42 (only deleteSource)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteProfile.kt:391-395; TasteEngine.kt:243-260 (Not interested is negative learning)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/PlayerObserver.kt:268, 380 (surfaceDetail falls back to queueSourceTitle)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleListening.kt:70 (no taste lens on the listening page)
- turtle/docs/plans/2026-11-23-status.md:75 (owner lists "don't learn from this" as a candidate)
- https://support.spotify.com/us/article/exclude-playlists-or-tracks-from-your-taste-profile

**User impact.** Parents, sleep-sound listeners and party hosts see recommendations and the listening page polluted, with no fix short of pausing history. Spotify offers this per playlist and per track.

**Fix.** Engine: extend HistoryLens with excludedTracks (SongKeys identities) and excludedRows (playlist ids), filtered in read() and stored in encode/decode, reversible. Bridge: add PlayPlace.PLAYLIST and tag queues started by ShellQueue.play with a sourceId as row "pl:<id>". UI: "Don't learn from this playlist" in the playlist overflow (ShellCollection) and "Don't learn from this song" in the Now Playing More sheet, both listed on the Hidden page with Show again. On the listening page, add a filter chip to leave out excluded music.
- Effort: M
- Hook lines: 0

### differentiation-08 · medium · Infinity's genres are 38 fixed English search phrases while Explore has every YouTube mood and genre

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Listeners who open the Infinity sheet or the Infinity settings picker and want a category outside the 38 fixed ids.
- **Verification:** corrected (severity kept at medium).
  - Code: every cited line holds, but the list already covers bollywood, punjabi, latin, reggaeton, afrobeats and kpop, and the claim that English queries pull English-language hits is an untested guess.

**Claim (corrected).** Infinity's genre and mood picks are a fixed list of 38 ids with English search phrases. fillGenre resolves only those ids, the InfinitySource seam has only search and radio, and restore and setGenres drop any other id. Both pickers list only InfinityGenres.all. TurtleMoods already holds YouTube's full, localized Moods & genres page with browse params, but categories outside the 38 cannot go into the mix. Original claim also said English queries pull English hits in non-English markets; that is dropped.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:39-43, 76-116, 222, 234, 739-744
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellInfinity.kt:352, 356; ShellSettingsTurtle.kt:761-768
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleMoods.kt:31-44, 66-77
- shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeRepository.kt:528-533 (getBrowsePageData)
- turtle/docs/plans/2026-11-23-status.md:104 (known issue)

**User impact.** A listener can browse dozens of local genres in Explore but cannot steer the Infinity Mix toward most of them. The mix sheet feels generic next to Explore.

**Fix.** Add InfinitySource.category(browseId, params) that calls getBrowsePageData, takes songs from the category's first playlists and feeds them as seeds into fillGenre (radio plus rankByTaste). Render TurtleMoods' groups with YouTube's headings above the fixed chips; keep the fixed list as the offline fallback. Save a picked tile as "yt:<params>" with its title, and update the id filters at InfinityMix.kt:222/234, the genreRes name lookup and the Settings picker so saved picks survive restore. Drop a tile whose params stop resolving with a quiet note.
- Effort: M
- Hook lines: 0

### differentiation-09 · medium · Infinity says "BECAUSE YOU LIKED X" for songs the listener never liked

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Infinity Mix listeners who keep a new pick playing 60 s or more without tapping like, after which a more-like pick is served (MORE_LIKE_CHANCE 0.35 per pick).
- **Verification:** confirmed.
  - Code: kept songs and thumbs-up songs go into the same likedSeeds deque with no record of which path added them, and the UI renders "BECAUSE YOU LIKED %1$s"; a copy overclaim, so medium.

**Claim.** A new song the listener simply kept for a minute is pushed into likedSeeds, the same list thumbs-up uses. Every "more like" pick it seeds is labelled with the liked string, so the why-label states a like that never happened.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:286-288, 314-319 (both paths add to likedSeeds)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:686-688, 794, 803 (MoreLike(seed.title))
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:849 (KEEP_MS = 60 s)
- turtle/ui/src/commonMain/composeResources/values/strings_infinity.xml:16
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellInfinity.kt:274

**User impact.** A listener who never tapped like sees "BECAUSE YOU LIKED" and wonders what else Turtle invents. That undercuts the trust the why-labels exist to build.

**Fix.** Store the cause with each seed: likedSeeds becomes ArrayDeque<Pair<SongItem, SeedCause>> (LIKED or KEPT), carried through moreLike. Give InfinityWhy.MoreLike a liked flag and add "BECAUSE YOU KEPT %1$s ON" for KEPT. Add an InfinityMixTest case for a kept-not-liked seed.
- Effort: S
- Hook lines: 0

### differentiation-10 · medium · The Steer card shows the Infinity Mix's blend under albums, playlists and podcasts

- **Platforms:** Android (phone layout)
- **State:** TURTLE
- **Reach:** Every phone Now Playing view whose queue is not the Infinity Mix: albums, playlists, radio, podcasts and audiobooks.
- **Verification:** confirmed.
  - Code: SteerCard is drawn unconditionally with Infinity captions; minor correction: the dial clamps the sampled discovery share for Up Next, radio, forYou and Home slot plans, not only autoplay.

**Claim.** The phone player draws SteerCard for every queue, spoken word included, with captions such as "Aim: 85% favourites · 15% new" from the Infinity formula. On an album or podcast nothing playing follows that blend. Off Infinity, the dial clamps the sampled discovery share within preset bounds (for example 10-50% at Balanced) for Up Next, radio, autoplay and Home, which the card never states.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:599, 606 (unconditional SteerCard)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:635, 663-677, 683-687
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/UserControls.kt:10-28 (presets and bounds)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteEngine.kt:364, 428, 653, 876 (sampleShare)
- turtle/docs/specs/2026-11-22-paper-gap-review.md:25, 487 (calm-now-playing awaiting an owner decision)

**User impact.** Numbers describing something that isn't happening make the most distinctive control look fake, and a dial under an audiobook is clutter.

**Fix.** Pass a mode to SteerCard in ShellNowPlaying. With Infinity on, keep today's card. For other music queues, title it "After this ends" and caption it from DiscoveryDial.fromPosition ("Autoplay brings 10-50% new music"). For spoken word, don't draw it. No engine change.
- Effort: S
- Hook lines: 0

### differentiation-11 · medium · Turn the listening page into a year-round Replay: calendar months and years, and "on this day"

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Every listener who opens the listening page; most visible with long or imported histories.
- **Verification:** confirmed.
  - Code: ListeningWindow is rolling only, WindowChips is the only period control, and no calendar or on-this-day feature exists; already planned as on-device-listening-recap (W14).

**Claim.** The listening page offers only rolling windows ending now (7 days, 4 weeks, 6 months, 1 year, all). It cannot show "October 2026" or "2025", so there is no monthly archive or year recap, and no "on this day" from earlier years, even though imported history can span many years. Sharing a summary as an image was dropped when the page replaced upstream's.

**Evidence**
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningStats.kt:7-25
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:185-187, 300
- turtle/ui/src/commonMain/composeResources/values/strings_listening.xml:70 ("Imported history counts too.")
- turtle/docs/plans/2026-11-29-performance-and-explore.md:206 (share image not carried over)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:357 (playsAfter)
- https://www.macrumors.com/2024/02/20/apple-music-launches-monthly-replay-experience/
- https://www.last.fm/pro/benefits
- https://newsroom.spotify.com/2025-12-05/wrapped-methodology-explained/

**User impact.** Wrapped-style moments every month, free, private and including December. "3 years ago today you played…" rows bring back songs from imported history, which no streaming service can do for music played elsewhere.

**Fix.** Let ListeningStatsBuilder take an explicit [fromMs, toMs) range; the bridge computes local calendar months and years with dayOf. Add a "Months" and "Years" chip row listing only periods with plays, with the year view headed "Your 2026". Add an "On this day" card reading plays within ±1 local day in earlier years via playsAfter, capped, playable when a YouTube id exists. Add a share card (composable to PNG via the existing platform share) with top 5 songs, top artist and minutes.
- Effort: M
- Hook lines: 0

### differentiation-12 · medium · Full Now Playing lacks swipe-to-skip and most haptics

- **Platforms:** Android
- **State:** TURTLE (originally UPSTREAM-HIDDEN)
- **Reach:** Every Android listener on the expanded Now Playing screen. Mini-player swipe already works.
- **Verification:** corrected (severity kept at medium).
  - Code: Shell's mini player already swipes to skip, and the upstream swipeThumbnail setting defaults off and is unreachable in Shell, so nothing is "silently ignored" for most listeners.

**Claim (corrected).** Shell's full Now Playing artwork is an AnimatedContent with no drag handling, so the cover cannot be swiped to skip. The mini player already supports it with accessibility actions. Upstream's swipeThumbnail defaults to false and Shell does not expose it, so it matters only to a listener who turned it on before switching to Shell. turtle/ui has only three haptic calls (Steer segment, thumbs down, thumbs up); like, play/pause and queue swipe-to-remove give no haptic. Original claim: Now Playing lacks swipe-to-skip and upstream's swipe setting is silently ignored.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:542-552 (no drag on artwork)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:371-389 (mini player swipe)
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerScreen.kt:627-632; Settings.kt:681; AppearanceSettingsRegistration.kt:500-506
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:180-183, 202-204 (setting not exposed)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:449, 653; ShellInfinity.kt:459, 465; ShellPlayerSheets.kt:387-395 (haptics)
- shared/src/commonMain/kotlin/com/metrolist/shared/api/artwork/AnimatedArtworkService.kt:911-991 (upstream animated artwork uses Apple's endpoints; do not surface it)

**User impact.** Spotify and Apple Music users swipe the cover to skip without looking and expect a tick on like. Shell's player feels flatter by comparison.

**Fix.** Wrap the artwork in a horizontal anchoredDraggable: past 30% of the width, skip with skipTransition and a GestureThresholdActivate haptic; otherwise spring back. Peek the next song's art while dragging. Default it on (TalkBack off), matching the mini player. Add Confirm/Reject haptics to LikeButton, ContextClick to play/pause and a threshold tick to SwipeToRemove. For motion artwork, build Turtle's own slow-zoom on the tinted ground.
- Effort: M
- Hook lines: 0

### differentiation-13 · medium · A "Right now" mix from Turtle's time-of-day taste (an on-device daylist)

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** Every listener with enough history for a context lift. Home never shows it today.
- **Verification:** confirmed.
  - Code: CONTEXT_AFFINITY is a per-artist log lift used only at weight 0.3 and no shelf surfaces it; buckets are 6 hours wide, so copy must stay coarse.

**Claim.** Ranking learns, per artist, how much more the listener enjoys them at this time of day and on this kind of day than their own baseline. It only nudges scores invisibly. No shelf surfaces it.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Features.kt:67-74, 184-193
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TasteProfile.kt:142-170 (ContextMix)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Ranker.kt:79-81 (weight 0.3)
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Surfaces.kt:4-30 (no context shelf)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleHomeShelves.kt:264-265 (refresh every 8 plays or 2 h)
- https://techcrunch.com/2023/09/12/spotifys-latest-personalized-playlist-daylist-evolves-with-you-throughout-the-day/

**User impact.** Home gains a card that changes with the day ("Weekday evening · Your usual: …"), with an honest details line: "Artists you play more on weekday evenings than at other times".

**Fix.** Add ShelfKind.RIGHT_NOW: top 8 artists by CONTEXT_AFFINITY for the current bucket (minimum ContextMix.total), their best tracks plus about 30% discovery from the same clusters, with Reason.RightNow(bucket, dayType, artists). Rebuild on the existing shelf refresh timer. Add a Home card and MixAbout copy naming the bucket. Hide it when no artist clears the bar.
- Effort: M
- Hook lines: 0

### differentiation-14 · medium · Listening page polish: tappable artists and albums, readable charts, a plain-language insight

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** common (slightly overstated: the page is the statistics slot, not a main tab). Any listener who opens it with history in the chosen period.
- **Verification:** confirmed.
  - Code: RankBlock is plain text rows, Bars have no semantics, and ListeningArtist carries no browse id, so the resolution step is needed.

**Claim.** Top artists and top albums are plain text rows with no artwork, tap target or menu. The by-hour and by-day charts are unlabelled Boxes, so a screen reader hears only axis labels. The page shows numbers but never says what they mean.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:677-704 (RankBlock)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:521-563 (Bars, no semantics)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellListening.kt:617-675 (top songs have art and play)
- turtle/engines/events/src/commonMain/kotlin/app/turtleplayer/events/ListeningStats.kt:33 (no browse id)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:51 (statisticsPage slot)

**User impact.** A "#1 artist" you can't open feels broken next to Spotify and Apple Replay. Blind listeners get no value from the charts.

**Fix.** Resolve each top artist's browse id from its representative song via SongCache and open the artist page with slot navigation; albums likewise. Add ShellArt thumbnails. Give each Bars group one semantics node ("Most plays at 22:00; 31% on Fridays"). Add one insight line under Totals from peak hour, peak weekday and new-artist count, omitted when data is thin.
- Effort: S
- Hook lines: 0

### differentiation-15 · low · Smart default: gentle crossfade for continuous listening, gapless kept for albums

- **Platforms:** Android
- **State:** UPSTREAM-OK
- **Reach:** Every Android listener if the default changes; today only listeners who turn crossfade on.
- **Verification:** corrected (severity kept at low).
  - Code: the facts are right, but turning crossfade on disables audio offload, routes skips through a second preloaded playback that hook #19 and the prefetch fixes did not assume, and tightens polling; TurtleDefaults also has no fresh-install condition.

**Claim (corrected).** Crossfade ships off with a 10 s duration; upstream keeps same-album gapless (crossfadeGapless, default true); TurtleDefaults sets one value. A short default crossfade would make endless mixes flow, but it is not a free switch: it disables audio offload for every song (battery cost), sends transitions through startAndroidCrossfade instead of the tuned Media3 preload, and polls at 100 ms near transitions. Original claim presented it as a simple default change.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:446-448
- androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidQueueTransitions.kt:135-155, 186-189, 367-395
- androidApp/src/main/kotlin/com/metrolist/android/playback/AudioOffloadEligibility.kt:16-23
- androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt:1764, 2070-2093
- androidApp/src/main/kotlin/com/metrolist/android/playback/PlaybackPollingPolicy.kt:104-115
- turtle/HOOKS.md:110, 113 (hooks #16 and #19 assume crossfade off)
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleDefaults.kt:10-46
- https://www.macrumors.com/2025/06/12/ios-26-automix-apple-music/

**User impact.** The Infinity Mix would flow instead of dropping to silence, while albums stay gapless, as Apple Music does by default.

**Fix.** Add a TurtleDefaults entry "default_crossfade_v1" setting crossfadeEnabled = true and crossfadeDuration = 5f, crossfadeGapless left true, applied only on a fresh install (no plays in the event store; applyOnce needs a new condition). Verify on device over Bluetooth and car playback, and check desktop's DesktopQueueTransitions, before shipping.
- Effort: S (code), plus device verification
- Hook lines: 0

### differentiation-16 · low · A "journey" mix from one song to another over Turtle's co-listening vectors

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** edge-case. Quality depends on how much of the graph radio pages have taught.
- **Verification:** corrected (severity kept at low).
  - Code: the vectors already generate candidates, not only score; they are random-indexing artist vectors, so a path is an artist-to-artist walk and a straight lerp between unlinked artists has no meaningful midpoints.

**Claim (corrected).** The on-device CoListeningStore could seed a journey feature, and none exists. The vectors already generate candidates (SessionNeighborsGenerator, TasteClusterGenerator via nearestTracks). A song's vector is its artist's vector plus a little of its own signature, so a journey is effectively an artist walk, valid only along artists linked in the graph. Coverage comes from radio pages and finished plays while history records. Plex Sonic Adventure uses audio analysis, a richer signal. Original claim: the vectors only score candidates, and a vector lerp would work.

**Evidence**
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/TrackRepresentation.kt:8-37
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/CoListening.kt:141-152
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:126
- turtle/engines/taste/src/commonMain/kotlin/app/turtleplayer/taste/Generators.kt:44-56, 65-90
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/CoListeningSync.kt:20-42
- https://techcrunch.com/2021/08/12/plexs-new-feature-matches-your-sonically-similar-music-to-make-playlists

**User impact.** "Take me from Coldplay to Daft Punk in 20 songs" is a playful, shareable feature no streaming service offers free.

**Fix.** A bridge JourneyBuilder that walks the co-listening graph between linked artists and uses store.nearestTracks at each step, with artist spacing and exclusions. Fall back to fewer steps when coverage is thin and say so ("Turtle knows too little about this path yet"). UI: "Journey to…" in the song menu, destination picked from search, and a "STEP 7 OF 20" queue label.
- Effort: L
- Hook lines: 0

### differentiation-17 · low · Share a lyric line as a card

- **Platforms:** Android, desktop
- **State:** UPSTREAM-HIDDEN (originally MISSING)
- **Reach:** Shell listeners who want to share a lyric; upstream's implementation sits unreachable behind Shell's player.
- **Verification:** corrected (severity kept at low).
  - Code: upstream already ships lyric selection (up to 5 lines) and a LyricsShareDialog with image and text sharing; Shell's lyrics view has no selection or share, and Shell never hands over to upstream's player. Whether desktop can still reach upstream's fullscreen lyrics was not settled.

**Claim (corrected).** Lyric-card sharing exists upstream: LyricsSelectionState with a 5-line limit, and a public LyricsShareDialog with artwork background, colours, text size and share-as-text. Android shares through AndroidPlayerPlatform.lyricsShareAction, and desktop's fullscreen lyrics save a PNG and copy text. Shell's ShellLyricsView has neither, and showUpstreamPlayer is always false, so on Android the feature is hidden. Original claim: the feature is missing and needs a new card design.

**Evidence**
- shared/src/commonMain/composeResources/values/strings.xml:4922-4933, 4962-4967
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/lyrics/LyricsShareDialog.kt:110; LyricsSelectionState.kt:14; LyricsImage.kt:18
- androidApp/src/main/kotlin/com/metrolist/android/ui/player/AndroidPlayerPlatform.kt:339-360
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/components/FullscreenContentLayout.kt:268-293
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellLyrics.kt:107-131, 136-195
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:607
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:89
- https://www.androidcentral.com/apps-software/youtube/youtube-music-tests-new-spotify-like-lyrics-sharing-feature

**User impact.** A small social moment that also spreads the Turtle name.

**Fix.** Add long-press selection to ShellLyricsView using upstream's LyricsSelectionState, and open upstream's LyricsShareDialog, reusing the platform share or export path (reach or reimplement the Android shareImage helper in turtle/ui androidMain).
- Effort: S-M (originally M)
- Hook lines: 0

## Strengths

- The Steer dial is a showcase interaction. Five segments fill outward with staggered animation and a SegmentTick haptic, and the caption shows the blend as a percentage. Changing the stop re-mixes Up Next, keeping the next 2 songs, so the change is heard within a song. Then "Up next re-mixed" and the actual "N of M favourites" appear (ShellPlayer.kt:620-715, InfinityMix.kt:428-440).
- Honest copy is enforced in code. MixAbout counts songs the listener actually knows ("You know 4% of these songs"). The listening page leaves out skip rates below 20 labelled plays, leaves out a streak the window cannot measure, and counts listens rather than starts (ShellListening.kt:448-481, ListeningStats.kt:42-100).
- Every suggested play is tagged with its place, generator, slot, row and whether Turtle or the provider ordered it (Candidates.kt:88-96, SurfaceTag). That is exactly the data a universal "Why this song" needs.
- On-device co-listening vectors are built from radio pages (CoListeningSync.kt:20-42). Ranking is context-aware, using lift by time of day and day type over the listener's own baseline (Features.kt:67-74, 184-193). Spotify's published systems are all server-side (sp-research-arch).
- Taste controls are reversible. Reset taste has Undo, older skips can be repaired, and every mark on the Hidden page can be taken back (TasteHistoryLens.kt:73-97, UserControls.kt:99-129).
- Craft on Now Playing: the background tint comes from the artwork and is clamped so text stays readable (ShellPlayer.kt:182-196). The artwork shrinks when paused, skip transitions follow direction, the like button has a halo animation, and lyrics fill word by word with romanised and translated lines (ShellLyrics.kt:136-195).
- There is no paid tier and nothing is market-gated. Rival equivalents are all gated: Taste Profile, Ask Music, DJ, Plexamp's sonic features, Last.fm's "Blasts from the past".

## Prior audit re-check

| Ref | Status | Note |
| --- | --- | --- |
| spotify/sp-weaknesses.md | changed | Research file, no blocker or high findings. "Wrapped drops the last six weeks" is answered in part: the listening page's rolling windows include December, but there are no calendar periods (differentiation-11). "The real taste control is a two-market Premium beta" is still unanswered: cluster mute and boost have no UI (TasteEngine.kt:468-470). |
| spotify/sp-research-arch.md | changed | Research file, no findings. Spotify still publishes no on-device recommendation mode; Turtle's on-device co-listening and context ranking remain the contrast. "Natural-language taste profiles cannot handle negation" points to the mute and boost controls Turtle has in its engine but does not show. |
| paper-gap-review B3 why-this-song | partly-fixed | Why-labels exist only for Infinity picks (InfinityWhyLabel at ShellPlayer.kt:561 under infinityOn, ShellDesktop.kt:682, ShellPlayerSheets.kt:343). Smart Shuffle and radio plays carry tags (PlayerObserver.kt:194) that no UI reads; Home mixes explain themselves only at the mix level. |
| paper-gap-review B4 taste-exclusion (not-my-usual-taste, forget-history-controls) | still-open | TrackFeedbackKind has no exclude kind (TrackFeedback.kt:10). HistoryLens can only ignore everything up to one row id (HistoryLens.kt:17-38). The only per-listener learning control is the global pause (strings_settings.xml:104). |
| paper-gap-review your-taste-page | still-open | muteCluster and boostCluster (TasteEngine.kt:468-470) have no caller outside the engine. Nothing sets boostedArtists. UserControls.hidden() has no cluster entry (UserControls.kt:99-102). |
| paper-gap-review on-device-listening-recap | partly-fixed | 463a5b79b shipped the listening page over Turtle's own log, imports included. Rolling windows only (ListeningStats.kt:11-17): no calendar months or years, no recap, no share card, and artists and albums cannot be tapped (ShellListening.kt:677-704). |
| paper-gap-review lyrics-search-wired | still-open | SearchEngine.kt:44 putLyrics is still called only from tests, so the lyrics index stays empty in the app. |
| paper-gap-review mood-query-mix | still-open | TurtleSearch.kt:85 still drops a generated mix. Folded into differentiation-05. |
| paper-gap-review calm-now-playing | still-open | SteerCard is still drawn on every phone queue, podcasts included (ShellPlayer.kt:606), with Infinity's blend captions. See differentiation-10. |
| paper-gap-review share-turtle-mix | still-open | ShellMixDetails has Save but no Share; its only "share" references are the know-share strings. |

## Refuted

No findings were refuted.
