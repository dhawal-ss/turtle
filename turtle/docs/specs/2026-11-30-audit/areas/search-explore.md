# Search, Browse and Explore

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

At HEAD 463a5b79b the search engine itself (turtle/engines/search) has not changed since the 26 Nov audit. Its matching, de-duplication and staged retrieval are still among the strongest parts of the codebase. The bridge and Shell wiring around it have real problems.

dbf815247 closes the leak the verification pass found (Turtle's local "From your library" stage). It does not re-filter that page when the listener blocks something while it is on screen. Blocked library songs still take ranking slots, on both the local and online paths, and can wipe out the Top result. Turtle's own Not interested, Less like this and muted-artist controls still never reach search or Explore.

The online re-rank hook (YouTubeRepository.kt:1572, set at TurtleRuntime.kt:189) runs the merge on the caller's Dispatchers.Main scope on both Android and desktop. The per-search cost is a few milliseconds. The larger cost is the 180-day history-affinity fold, which lands on the UI thread after its 10-minute cache expires when Shell's off-main local stage has not rebuilt it first. The 29 Nov plan's "done" line covers radio and Infinity ranking only; it does not claim search, but it should list search as open.

Most of the prior audit's blocker and major findings are still open. Offline results still include undownloaded songs. Offline search is songs-only. Retry after a failed page load is dead. Nothing appears while typing beyond network suggestions. Lyrics search and mood search are built but unreachable. Non-English content languages get duplicated sections. SearchSlot still drops voice search, play/shuffle/radio buttons on artists and albums, the edit arrow on recent searches and the recent-items shelf. Song recognition and clear-all history remain reachable elsewhere (the Android Recognition FAB and Settings > Privacy). All the dropped callbacks could come back by rewriting the one existing #23 line.

156b12217 fixes "six tiles, no See all" by loading YouTube's full Moods & genres page on its own context-keyed loader, which is well built. The trade-off is that on phones the uncapped 2-column grid now sits above New releases, Popular picks and Charts. Explore's own loader still has no account or region invalidation, and Explore still shows nothing until Home has drawn.

iOS and iPadOS get none of this: turtle/bridge, turtle/ui and the engines build no iOS targets. That is one platform-wide gap, already recorded by the prior audit, rather than a search-specific one.

## Findings

### search-explore-02 · high · Offline search offers undownloaded songs that cannot play

- **Platforms:** android, android-tablet, desktop
- **State:** TURTLE
- **Reach:** common. Offline, Top filter, and the query matches at least one row in the song table.
- **Verification:** corrected (code), confirmed (reach).
  - Code: "Tapping one fails with an error" is wrong for Android, where MusicService silently skips or pauses; desktop goes through network recovery and then fails.
  - Reach: every link holds, and the swap also drops upstream's availability-filtered offline Albums, Artists and Playlists.

**Claim.** Offline, with the Top filter and at least one local match, Shell draws Turtle's local page instead of upstream's page. Upstream keeps only rows that are local, downloaded or cached (or in OfflineSongAvailability on desktop). Turtle's page is built from every row of the song table (`SELECT * FROM song`), including rows only stored from queues or browsed albums. Song caching is off by default, so a listener with no downloads gets a "From your library" page of rows that cannot play, with no per-row marker. On Android a tap silently skips to another item or pauses. On desktop it enters network recovery and then fails.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/LibrarySync.kt:56-59, :94-97
- shared/src/commonMain/kotlin/com/metrolist/shared/db/daos/SongDao.kt:330-331
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:78, :144
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:216-219, :329-336
- shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeRepository.kt:1548-1556
- shared/src/commonMain/kotlin/com/metrolist/shared/db/OfflineMedia.kt:18-19, :103
- androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt:1676-1681, :2053-2072
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/PlayerState.kt:1153-1176, :1632-1650
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:583
- turtle/docs/plans/2026-11-29-performance-and-explore.md:220

**User impact.** On a plane or underground, rows labelled "From your library" look playable and do not play, exactly when the listener has no alternative. Spotify's offline search shows only what is downloaded.

**Fix.** Carry per-row availability (isLocal, isDownloaded, isCached) from the rows LibrarySync already reads, plus Koin's OfflineSongAvailability on desktop. Apply it in TurtleSearch.local while PlaybackNetworkStateStore reports disconnected, pick the top again after filtering, and fall back to upstream's page when the filtered page is empty.
- Effort: S
- Hook lines: 0

### search-explore-03 · high · iOS and iPadOS ship none of Turtle's Search, Browse or Explore

- **Platforms:** ios, ipados
- **State:** MISSING
- **Reach:** no listener today, since Turtle releases no IPA. Every iOS and iPadOS listener once the sideloaded-IPA plan ships.
- **Verification:** corrected (code), corrected (reach).
  - Code: the build targets and wiring match, but this is one platform-wide gap already logged (inherited-playback.md:34), and installing TurtleUi from shared/iosMain would be a dependency cycle.
  - Reach: every Shell slot is unset on iOS, turtle-release.yml has no iOS job, and the fix needs several upstream hook lines, not 1.

**Claim (corrected).** Turtle has no iOS or iPadOS build. turtle/engines is jvm only; turtle/bridge and turtle/ui are android and desktop only. The iOS Koin graph never loads turtleAppModule. An IPA built from this repo is upstream Metrolist with every TurtleUiSlots slot null: no Shell, Search, Explore, Infinity or taste ranking. This is one platform-wide gap, already recorded by the prior audit (release-ops.md:30, inherited-playback.md:34). It should be merged into that platform finding rather than counted twice. Originally filed as a search gap reaching every listener, with a 1-line fix.

**Evidence**
- turtle/bridge/build.gradle.kts:17-30, :46
- turtle/ui/build.gradle.kts:17-30, :45
- turtle/engines/build.gradle.kts:15-20
- shared/build.gradle.kts:291-293
- shared/src/iosMain/kotlin/com/metrolist/shared/MetrolistPlatform.kt:34-43
- androidApp/src/main/kotlin/com/metrolist/android/App.kt:249
- iosApp/iosApp.swift:6-11
- .github/workflows/turtle-release.yml:1-3, :20-340
- .github/workflows/build-ios.yml:3-4
- turtle/docs/release.md:191
- turtle/docs/specs/2026-11-26-spotify-audit/audit/release-ops.md:30

**User impact.** Two of the six target platforms have no Turtle Player at all.

**Fix.**
1. Add iosArm64 and iosSimulatorArm64 to the engines and check Mutex use on Native. LazyThreadSafetyMode.PUBLICATION is supported there.
2. Add iosMain to the bridge, with a play-event store over upstream's iOS SQLite driver.
3. Add iOS targets to turtle-ui.
4. Create an iOS umbrella framework module that depends on :shared and :turtle-ui and installs the slots.
5. Point iosApp.swift and the Xcode config at it, and add turtleAppModule to the iOS Koin list.
6. Add an IPA job to turtle-release.yml.

Get the owner to agree the order.
- Effort: XL
- Hook lines: several (Koin list, Swift host, Xcode or build config)

### search-explore-04 · high · As you type, Shell shows only network suggestions: nothing offline, nothing from the library, nothing for one character

- **Platforms:** android, android-tablet, desktop
- **State:** TURTLE
- **Reach:** every-listener
- **Verification:** confirmed (code), confirmed (reach).
  - Code: every cited line holds and ShellSearch.kt is unchanged since the prior audit; stale suggestions can linger after going offline mid-query.
  - Reach: the wait applies mainly to the first fetch of each fresh query, but nothing from the library or history ever appears.

**Claim.** The engine and a personal suggester exist for per-keystroke use, but Shell runs the local stage only after Enter. While typing it shows only upstream's network suggestions, which need two or more characters, a 300 ms debounce and a connection. SearchSuggester has no production caller.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:208-212, :227-228, :311-320
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/SearchViewModel.kt:108-124, :686
- shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeSearchOperations.kt:348-391
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/SearchEngine.kt:96-99
- git grep SearchSuggester: only Suggestions.kt:120 and SuggestionsTest.kt

**User impact.** Offline, typing shows a blank screen until Enter. Online, nothing appears for the first keystroke, then there is a wait. Spotify and Apple Music answer from the device as you type.

**Fix.** Build SearchSuggester in TurtleModule over LocalLibrary, PlayEventStore and a SearchHistory backed by Settings.shared.searchHistory. Expose TurtleBridge.suggest(prefix) on Dispatchers.Default. In ShellSearch's !isQuerySubmitted branch, collectLatest on the query and render personal rows above the network ones, with no length gate.
- Effort: M
- Hook lines: 0

### search-explore-16 · high · Non-English content language duplicates the song, artist and album sections

- **Platforms:** android, android-tablet, desktop
- **State:** TURTLE
- **Reach:** every online search by a listener whose system or content language is not English.
- **Verification:** corrected (code), raised from medium to high. Code: section titles come from YouTube's response under a locale-driven hl, and the bug is a visible duplicate on the main search path for every non-English locale.

**Claim.** TurtleSearch.rerank decides which upstream sections it replaced by comparing titles with the literal English "Songs", "Artists" and "Albums". Upstream takes shelf titles straight from YouTube's response, and hl defaults to the system language. So localized shelves pass through beside Turtle's re-ranked sections holding the same items. Shell de-duplicates only within a section, and turtle/ui has English resources only. Originally rated medium.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:62-65, :108-114, :166-170
- shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeSearchOperations.kt:159-183, :223-262
- shared/src/commonMain/kotlin/com/metrolist/shared/state/GlobalYouTube.kt:95, :113
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:218-226, :538-547

**User impact.** The listener sees the same songs twice, as "Songs" and as, say, "Canciones".

**Fix.** Stop matching titles. In rerank, drop every upstream non-top section whose items are all SongItem, ArtistItem or AlbumItem. Name Turtle's sections from a structural tag that ShellSearch localizes.
- Effort: S
- Hook lines: 0

### search-explore-01 · medium · Every online search's re-ranking runs on the UI thread on Android and desktop

- **Platforms:** android, android-tablet, desktop (Windows, macOS, Linux)
- **State:** TURTLE
- **Reach:** every-listener for the merge cost. The affinity fold lands on main only after the 10-minute expiry when the local stage did not rebuild it first.
- **Verification:** corrected (code), corrected (reach); lowered from high to medium.
  - Code: the core claim holds, but the plan's "(done)" line refers to radio and Infinity, and the rebuild usually runs on Default via the concurrent local stage.
  - Reach: the routine merge is a few milliseconds over at most about 60 local hits plus one page, so the cost is conditional, not a broken common path.

**Claim (corrected).** TurtleRuntime.rerankSearch runs on the UI thread, because upstream's SearchViewModel calls getSearchSummary from a main-dispatcher scope and only the fetch and parse move to responseDecodeDispatcher. Query parsing (under the library mutex), one or two ResultMerger passes, block filtering and cache.putAll all run on main, split across a few suspension points. withTimeoutOrNull(800) cannot cut a running merge short. HistoryAffinityProvider's 180-day fold also lands on main when its cache has expired and Shell's Default-dispatched local stage has not rebuilt it. That happens when the query has no library match, the index is not ready, or the network answers first. Its cost scales with history size. Originally the claim said the plan recorded search ranking as done and that the rebuild hits main every 10 minutes.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeRepository.kt:1572
- shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeSearchOperations.kt:72-76
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/SearchViewModel.kt:163-182
- androidApp/src/main/kotlin/com/metrolist/android/viewmodels/SearchViewModel.kt:13
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/content/SearchState.kt:26; desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/app/AppState.kt:49
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:189, :444-452
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:323-325
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:57-118, :73
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/SearchEngine.kt:118-119, :144-153
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/ResultMerger.kt:83-106, :159-186, :275
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/Providers.kt:121-134
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/SqlitePlayEventStore.kt:282
- turtle/docs/plans/2026-11-29-performance-and-explore.md:217 (the "done" note covers rankExternal, not search)

**User impact.** The frames that deliver YouTube's answer also carry Turtle's ranking work, so the result animation can hitch. On a heavy or imported history, an occasional longer stall follows a cache expiry.

**Fix.** Wrap search.rerank in withContext(Dispatchers.Default) in TurtleRuntime.rerankSearch, as searchLocal already does. SongCache, the affinity provider and LocalLibrary are mutex-guarded, so this is safe. List the item as open in the plan.
- Effort: S
- Hook lines: 0

### search-explore-05 · medium · Shell's search drops voice search, play/shuffle/radio on artist and album results, edit-a-recent-search, swipe actions and the recent-items shelf

- **Platforms:** android, android-tablet, desktop
- **State:** UPSTREAM-HIDDEN
- **Reach:** every listener who opens Search sees some missing one-tap affordances. Voice search is lost only on Android.
- **Verification:** corrected (code), corrected (reach); lowered from high to medium.
  - Code: the 18-field forwarding is true, but recognition stays reachable via the host FAB, a long-press on the Search tab and the intent, and clear-all is in Settings > Privacy.
  - Reach: album play and artist shuffle are a long-press or right-click away, so these are convenience gaps, not a broken path.

**Claim (corrected).** Hook #23 forwards 18 fields and drops onHistoryItemInsert, onClearHistory, onRetryLoadMore, onRemoveRecentItem, onClearRecentItems, onShuffleClick, onMixClick, itemContainer, onMicrophoneClick, onAlbumPlay and onSongSave. Listener-visible gaps:
- No voice search on Android, where it is on by default.
- No one-tap play on artist or album results.
- No edit arrow on a recent search.
- The "From recent searches" shelf is never drawn, so its Hide toggle is a dead setting, not a privacy failure.
- No song swipe actions.
- A dead load-more Retry (see search-explore-09).

Song recognition and clear-all history remain reachable. The original claim said both were gone and that the privacy toggle failed.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:124-143
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/SearchScreen.kt:99-133
- androidApp/src/main/kotlin/com/metrolist/android/ui/screens/SearchScreen.kt:533-584, :592-612, :640-672
- androidApp/src/main/kotlin/com/metrolist/android/ui/Navigation.kt:160-176, :220-222
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/SearchResultsList.kt:69-130, :141-200
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:440-474, :478-489, :584, :667
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/PrivacySettingsRegistration.kt:102-114
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/SearchViewModel.kt:64, :94
- turtle/HOOKS.md:47, :63

**User impact.** No in-app voice search on a phone. Artist and album Top results need an extra step to play. A long recent query must be retyped to tweak it. A settings toggle does nothing.

**Fix.** Add the dropped callbacks to SearchSlot and pass them in a rewrite of the existing #23 line. In ShellSearch, add:
- a mic GlyphButton when onMicrophoneClick != null
- HoverPlayButton for ArtistItem and AlbumItem
- a Clear action with a confirm
- an edit arrow on HistoryRow
- a recent-items LazyRow gated on !hideRecentSearches
- ResultRow wrapped in itemContainer
- Effort: M
- Hook lines: 1 (rewrite of #23; budget unchanged)

### search-explore-06 · medium · On phones the uncapped category grid sits above New releases, Popular picks and Charts

- **Platforms:** android (and any window at or below 760 dp, including desktop)
- **State:** TURTLE
- **Reach:** common. Every phone open of Explore, from the tab or from Search's See all.
- **Verification:** corrected (code), corrected (reach); lowered from high to medium.
  - Code: the structure holds, but the "50 categories" count predates 156b12217 and Spotify's Browse is also a full 2-column grid.
  - Reach: nothing is broken or unreachable, and Search already shows a capped set of the same categories.

**Claim (corrected).** Since 156b12217, Explore draws every group of YouTube's Moods & genres page first, uncapped. Below 760 dp that is 2 columns, 120 dp per row plus a heading per group, ahead of New releases, Popular picks, Charts and Community. The real category count is unknown from the code, so about 3,000 dp is an estimate and a lower bound for 50 tiles. Nothing on the page lets a listener jump past the grid. Originally rated high, with a firm 50-category figure.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellExplore.kt:130, :163-168, :184-197, :220-229, :239-254, :315
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellBrowse.kt:157-161, :185
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellNavigation.kt:109, :139
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:271-284, :291
- turtle/docs/plans/2026-11-29-performance-and-explore.md:116-133
- turtle/docs/plans/2026-11-23-status.md:58

**User impact.** A phone listener looking for what is new must scroll past many tile rows, and the first screens repeat what Search already shows.

**Fix.** On compact widths, cap the grid at 3 to 4 rows with an expand action through SectionHeader's action/onAction, or move it below New releases and Popular picks. Keep the full grid on wide layouts and on Search's See all entry. Add a phone-width shot test.
- Effort: S
- Hook lines: 0

### search-explore-07 · medium · The first page of an artist search has no Top result

- **Platforms:** android, android-tablet, desktop
- **State:** TURTLE
- **Reach:** a query whose best local match is a library artist or album, on first paint and for the whole offline session.
- **Verification:** corrected (code). Code: the core claim holds, but the layout jump on online arrival is a whole-list swap for every query, not just an inserted card.

**Claim (corrected).** The local stage cannot turn a library artist or album into a card. Local artists carry no browse id, and artistOf and albumOf resolve ids only from the page, which is empty. When the engine's top is a library ArtistResult, the local page has no Top card and no top-plus-songs row on wide layouts. Offline the artist never shows. When the online page lands, Shell swaps the whole list for every query. Artist queries jump further only because a Top card also appears.

**Evidence**
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/ResultMerger.kt:144-145, :336-341, :347
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/LexicalIndex.kt:11
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:79-80, :88-93, :110, :144
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/SearchViewModel.kt:144
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:208-220, :233-234, :338

**User impact.** Searching a known artist shows only their songs, then the layout jumps. A tap made as YouTube answers can land on another row.

**Fix.** In TurtleSearch.local, map ArtistResult and AlbumResult through the ArtistTiny or album ids on cached SongItems with a matching key, or index the artist browse id in LibrarySync. Alternatively, reserve the Top card's height while searching.
- Effort: S
- Hook lines: 0

### search-explore-08 · medium · dbf815247 leaves three holes: no re-filter after a block on screen, blocked library songs still rank, and Turtle's own Not interested is ignored

- **Platforms:** android, android-tablet, desktop
- **State:** TURTLE
- **Reach:** edge-case for hole 1. Any search whose best library match is blocked for hole 2. Any listener who used Turtle's taste controls for hole 3.
- **Verification:** corrected (code). Code: all three holes are real, and hole 2 also hits online searches, with no fallback to the unblocked upstream top.

**Claim (corrected).**
1. The local page's produceState is keyed only on (query, isQuerySubmitted), so a block from the long-press menu leaves the row on screen while Shell shows the local page (offline, or before the online page lands).
2. The pre-filter sees only page items, but the engine also ranks library songs from LocalLibrary and the song cache. A blocked library song can become the top on the local and online paths alike. The output filter then drops the Top section and does not substitute upstream's top. The code comment at TurtleSearch.kt:58-60 wrongly says this cannot happen.
3. Not interested, Less like this and muted artists live only in Turtle's taste store, and neither TurtleSearch nor TurtleExplore reads them. The 1d27db783 doc change removed an open row that named "Not-interested songs".

Originally hole 2 was described as local-only.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:208, :217-220
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/SearchViewModel.kt:62-83
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:58-61, :78, :88-98, :110, :118, :122-127
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRuntime.kt:473-510, :563-616
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayerSheets.kt:445-461
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleExplore.kt:227-232
- git show 1d27db783

**User impact.** A blocked artist stays on an offline results page. A search whose best library match is blocked shows no Top result. A song marked Not interested on Home still comes up in search and Popular picks.

**Fix.** Add BlockedContent.version to the produceState keys at ShellSearch.kt:208. Filter the mapped library songs before picking the top, and fall back to upstream's top. Give TurtleSearch and TurtleExplore a second predicate over the taste controls, reusing InfinityMix's recording-identity exclusions.
- Effort: S
- Hook lines: 0

### search-explore-09 · medium · Retry after a failed results page does nothing

- **Platforms:** android, android-tablet, desktop
- **State:** TURTLE
- **Reach:** edge-case. A filtered list whose continuation request fails.
- **Verification:** confirmed (code). Code: only retryLoadMoreFilteredResults clears loadMoreFailed, and SearchSlot does not carry it, so Retry is a dead button.

**Claim.** When paging a filtered list fails, Shell's Retry chip calls onLoadMore. Upstream ignores that call while loadMoreFailed is set. The near-end paging effect also bails on loadMoreFailed, so only a new query or filter clears the flag.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:239-240, :356-361
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:124-143
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/SearchScreen.kt:113-114, :133
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/SearchViewModel.kt:254-257, :265, :718-727
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/ui/screens/SearchResultsList.kt:100-103
- androidApp/src/main/kotlin/com/metrolist/android/ui/screens/SearchScreen.kt:545-546

**User impact.** On a flaky connection a Songs or Albums list stops partway, with a button that does nothing.

**Fix.** Pass onRetryLoadMore through SearchSlot, in the same rewrite of the #23 line as search-explore-05, and call it from the chip at ShellSearch.kt:360.
- Effort: S
- Hook lines: 1

### search-explore-10 · medium · Offline search finds songs only: the listener's playlists, albums and artists disappear

- **Platforms:** android, android-tablet, desktop
- **State:** TURTLE
- **Reach:** an offline, unfiltered query that matches at least one library song along with a playlist, album or artist.
- **Verification:** corrected (code). Code: the swap happens only when the local stage finds a song; otherwise local returns null and upstream's offline page, with playlists, still shows.

**Claim (corrected).** Offline, whenever Turtle's local stage finds at least one library song, Shell shows that songs-only page in place of upstream's offline page, which holds songs, albums, artists and playlists. Offline filter chips still go to upstream's substring SQL, so filtered and unfiltered offline results come from different engines. Originally the claim said this happens whenever offline.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeRepository.kt:1544, :1548-1556, :1571-1582
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:79-80, :104-105, :144
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:217-220
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/LexicalScoring.kt:10

**User impact.** Offline, "gym" can miss the listener's own Gym playlist when a song also matches, and an artist name gives a song list.

**Fix.** Have TurtleSearch.local accept upstream's offline page and pass its playlist, album and artist sections through. In ShellSearch, merge rather than replace while offline. Longer term, index playlist names as a DocType.PLAYLIST.
- Effort: M
- Hook lines: 0

### search-explore-11 · medium · Explore's own rows ignore account and region changes for up to 3 hours

- **Platforms:** android, android-tablet, desktop
- **State:** TURTLE
- **Reach:** edge-case. A signed-in listener who switches account or changes content country or language within 3 hours, in the same process.
- **Verification:** corrected (code). Code: after a sign-out Home's own rows win, so the stale case is a signed-in context change, not "signs in or out".

**Claim (corrected).** TurtleExplore judges freshness by age alone, unlike TurtleMoods. Its data feeds only the rows Home leaves empty, which in practice means a signed-in listener's New releases, Popular picks, Top albums and Community. After an account switch or a content country or language change, those rows keep the previous context's data under a refreshed category grid for up to 3 hours. Retry is offered only in the failed state.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleMoods.kt:100, :117, :138-143, :220-223
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleExplore.kt:117-125, :154-158, :225-232
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellExplore.kt:123-124, :136-139, :174-179
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellBrowse.kt:100-105

**User impact.** One market's categories can sit above another market's new releases and trending songs, with no way to refresh.

**Fix.** Give TurtleExplore the same context parameter and loadedContext check as TurtleMoods, reusing its lambda. Add a test mirroring changingTheContentRegionOrSigningInDropsTheKeptCategories.
- Effort: S
- Hook lines: 0

### search-explore-12 · medium · Explore stays blank until Home has drawn, and signed in it can lack every row but the grid

- **Platforms:** android, android-tablet, desktop
- **State:** TURTLE
- **Reach:** edge-case. A non-Home default tab, or a signed-in Home paged to the end before Explore first opens.
- **Verification:** confirmed (code). Code: the early return runs before either loader starts, and a signed-in Home with appended moods leaves ownLoad false and the four rows empty, with no pending or failed state.

**Claim.** ShellExplorePage returns "Explore fills in once Home has loaded" when no HomeSlot has been drawn, before either loader runs. Separately, Explore's own load is requested only while Home has no genres. A signed-in Home that has appended moods therefore leaves New releases, Popular picks, Top albums and Community empty under a full grid.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellExplore.kt:108-111, :123-124, :129, :136-143
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellHome.kt:282
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellBrowse.kt:50, :185
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellDesktop.kt:156, :782
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/HomeMoodsFallback.kt:7-25
- shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/HomeViewModel.kt:578-589, :931-956

**User impact.** A listener whose default tab is Search or Library sees a sentence with no spinner and no Retry. A signed-in listener can see categories and nothing new or trending.

**Fix.** Start both loads from BrowseOverlay or ShellDesktop, not after the home == null return. Open items through LocalNavigator so the page renders without Home. Set ownLoad whenever any of Home's four row lists is empty.
- Effort: S
- Hook lines: 0

### search-explore-13 · medium · Lyrics and mood search are gated by the golden set but unreachable; the "focus, no lyrics" chip misfires

- **Platforms:** all
- **State:** TURTLE
- **Reach:** common. Anyone typing a lyric line or mood query, or tapping the chip.
- **Verification:** corrected (code). Code: the gate does certify unreachable behaviour, but the chip's effect is small: with an empty lyrics index, ordering follows YouTube's rank plus personal boosts.

**Claim (corrected).** The golden set holds 7 LYRICS and 4 MOOD rows among about 96 queries. The gate (top-1 and top-3 of at least 0.98) allows about one miss, so these rows must pass. In the app nothing calls putLyrics, and TurtleSearch maps a MOOD query's MixResult top to null. The gate therefore vouches for two behaviours no listener can reach. The "focus, no lyrics" chip is classified LYRICS and searched as [focus, no], but the result mostly follows YouTube's order, not "near-arbitrary ordering" as first claimed. SCRIPTS rows cover Cyrillic and Japanese only.

**Evidence**
- turtle/engines/search/src/commonTest/kotlin/app/turtleplayer/search/golden/GoldenQueries.kt:111-122, :125-132, :140-143
- turtle/engines/search/src/commonTest/kotlin/app/turtleplayer/search/golden/GoldenQuerySetTest.kt:52, :77, :118-124
- git grep putLyrics: only SearchEngine.kt:44 and two tests
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleSearch.kt:81-86, :93
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/ResultMerger.kt:137-139, :270, :467
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/QueryParser.kt:317-329, :425
- turtle/ui/src/commonMain/composeResources/values/strings.xml:35
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSearch.kt:493-497

**User impact.** "Find the song from a line I remember" and "gym hype" look tested and do nothing special.

**Fix.**
- Feed cached lyrics into library.putLyrics from LibrarySync and show the matched line on the row.
- Route a MixResult top to an Infinity Mix seeded from MixSeed, or to a matching category.
- Stop treating "lyrics" as a cue after a negation or mood words.
- Split the golden report into "reachable in app" and "engine only", and run the reachable half through TurtleSearch.rerank with recorded fixtures.
- Add Devanagari, Gurmukhi and Hangul rows.
- Effort: M
- Hook lines: 0

### search-explore-14 · medium · No romanized-to-native matching for Indic, Hangul, Han or Arabic titles in local and offline search

- **Platforms:** all
- **State:** TURTLE
- **Reach:** offline or local-first-paint searches with a romanized query for a library title stored in native script. Narrower than "common", since many uploads are titled in Latin script.
- **Verification:** corrected (code). Code: the core claim holds, with slightly off line citations; Han is split per character with no pinyin.

**Claim (corrected).** TextNormalizer romanizes only kana and Cyrillic, and folds Latin, Vietnamese and Greek. Indic scripts keep native letters, Hangul and Arabic pass through, and Han is split per character. No alias or romanized-token mechanism exists. A romanized query cannot match a native-script library title through the local stage. Online, YouTube's ranking supplies cross-script results.

**Evidence**
- turtle/engines/core/src/commonMain/kotlin/app/turtleplayer/core/TextNormalizer.kt:3-5, :39-46, :76-77, :82-92
- turtle/engines/core/src/commonTest/kotlin/app/turtleplayer/core/TextNormalizerTest.kt:38
- turtle/engines/search/src/commonMain/kotlin/app/turtleplayer/search/ResultMerger.kt:461-468
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/InfinityMix.kt:104-105

**User impact.** Offline, "tum hi ho" does not find a saved "तुम ही हो", and a romanized K-pop title does not find its Hangul form.

**Fix.** Add alias tokens at index time, keeping canonical keys stable. Romanize Devanagari and Gurmukhi with an ISO-15919-lite table and Hangul with Revised Romanization, and index both forms. Add golden SCRIPTS rows.
- Effort: M
- Hook lines: 0

### search-explore-15 · medium · Popular picks, New releases and charts are dead ends: capped at ten, no See all, no Charts page

- **Platforms:** android, android-tablet, desktop
- **State:** UPSTREAM-HIDDEN
- **Reach:** common
- **Verification:** confirmed (code). Code: no SectionHeader in turtle/ui is given an action, ExploreData has no browse ids, and no charts route exists anywhere.

**Claim.** Popular picks is cut to 10 songs and carries no source playlist id. New releases, Top albums and Community draw SectionHeader with no action. Turtle reads FEmusic_charts as data only and offers no navigable charts page.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellExplore.kt:137, :194-197, :326-331, :354-365
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellComponents.kt:173
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleExplore.kt:30-38, :74-92

**User impact.** The listener cannot see the full trending list, save its source, or browse all new releases. Spotify's Browse and Apple Music's Top Charts are full destinations.

**Fix.** Add sourceBrowseId to each ExploreData list in ExploreMapping.from. Pass action/onAction to SectionHeader to open BrowseItem(sourceBrowseId). Add a Charts row that opens FEmusic_charts. Raise the Popular picks cap or let See all open the source.
- Effort: S
- Hook lines: 0

### search-explore-17 · low · The category grid redraws itself when the full Moods & genres page lands

- **Platforms:** android, android-tablet, desktop
- **State:** TURTLE
- **Reach:** the first Explore open of a process, when the flat list arrives before the Moods & genres page.
- **Verification:** corrected (code). Code: a stale refresh keeps the old grouped data on screen, so the redraw does not recur after 24 h or a context change.

**Claim (corrected).** On the first Explore open of a process, the grid may draw Home's or Explore's flat list first, then redraw with YouTube's grouped list. Headings, the set, the order and per-tile tint (tint follows grid position) all change. Originally the claim said this repeats after each 24 h or context change.

**Evidence**
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellExplore.kt:97, :129-135, :171, :225-228, :253-259
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleMoods.kt:120-143, :161-173
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellBrowse.kt:130-136

**User impact.** A tile can move or change colour under the listener's finger in the first second.

**Fix.** Show placeholders while moods load for up to about 1 s before falling back to the flat list, or warm TurtleMoods at app start. Tint by a hash of the tile id rather than by position.
- Effort: S
- Hook lines: 0

## Strengths

- Content blocks now cover Turtle's local stage at the bridge rather than in the UI, so first paint and offline are both covered. An emptied section is removed rather than drawn bare, and a block-list failure leaves results unfiltered. Both are tested (TurtleSearch.kt:57-137; TurtleSearchTest.kt whatTheListenerBlockedStaysOutOfEveryResultSection, blocksAlsoCoverTheLocalStageAndFailOpen).
- TurtleMoods is a careful loader. It keeps one load in flight, a failure leaves the rest of Explore alone, stale data beats nothing, and it stays fresh for a day. Freshness is keyed to content language, country and sign-in state. It has nine tests (TurtleMoods.kt:92-227, :100, :138-143, :220-223).
- The full category grid is drawn as lazy rows, so only on-screen rows compose. Group headings are YouTube's own, so they arrive in the listener's content language. Tile keys survive repeats across groups (ShellExplore.kt:225-267; TurtleMoods.kt:70-77).
- Explore reads every label once in the page's own composition. That fixed a real JVM deadlock in runResourceBlocking during scroll (ShellExplore.kt:144-159; 2026-11-29-performance-and-explore.md:137-141).
- The local search stage runs off the UI thread and fails open (TurtleModule.kt:323-330; TurtleRuntime.kt:431-441). Its page is keyed to the query and tagged with it, so a late answer never shows under a newer query (ShellSearch.kt:208-213).
- The engine merges cross-upload duplicates with union-find while keeping explicit and clean versions apart. It has typo tolerance, a cross-script rank-evidence guard, and staged retrieval with a status per retriever (ResultMerger.kt:83-106, :193-226; SearchEngine.kt:100-153).
- Popular picks stays honest: no rank numbers, plus a source line, because the data carries no chart issue or market (ShellExplore.kt:354-370).

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| search.md BLOCKER: Local and offline results bypass every content block | partly-fixed | dbf815247 filters the local stage at the bridge (TurtleSearch.kt:61, :118). Still open: no re-filter after a block on screen (ShellSearch.kt:208 lacks BlockedContent.version); blocked library songs can still become the top and delete the Top card; Turtle's Not interested, Less like this and muted artists (TurtleRuntime.kt:474-510) are not in BlockedContent. |
| search.md BLOCKER: Offline, the local page offers songs that are not downloaded | still-open | LibrarySync.kt:56-59 indexes every row; ShellSearch.kt:216-219 prefers the local page offline. Listed as known (2026-11-29-performance-and-explore.md:220). |
| search.md MAJOR: Offline search loses playlists, albums and artists | still-open | local() is rerank over an empty page (TurtleSearch.kt:144); Shell replaces upstream's offline page (ShellSearch.kt:217-219). |
| search.md MAJOR: The Retry chip after a failed page load does nothing | still-open | ShellSearch.kt:360 calls onLoadMore; onRetryLoadMore (SearchScreen.kt:114) is not in SearchSlot. |
| search.md MAJOR: Non-English content language duplicates sections | still-open | TurtleSearch.kt:108, :114 drop sections by English titles at :168-170. |
| search.md MAJOR: No local results and no suggestions while typing | still-open | Local stage only after submit (ShellSearch.kt:208-212); SearchSuggester has no production caller. |
| search.md MAJOR: Lyrics search can never match | still-open | No caller of putLyrics outside turtle/engines/search. |
| search.md MAJOR: Taste controls do not reach search ranking | still-open | TurtleSearch.kt:52 still uses HistoryAffinityProvider (raw play counts). |
| search.md MAJOR: Mood and vibe queries are plain text search; "focus, no lyrics" parses as lyrics | still-open | TurtleSearch.kt:85 drops a MixResult; strings.xml:35 and QueryParser.kt:425 unchanged. |
| search.md MAJOR: Intent rules, mood vocabulary and version filters are English-only | still-open | turtle/engines/search untouched in 09ae8be75..463a5b79b; QueryParser.kt:425 holds English cues. |
| search.md MAJOR: In-library search is a plain substring match | not-checked | ShellLibrary.kt and PlaylistSongSorting.kt are not in the diff; presumably unchanged, not re-read. |
| search.md MAJOR: Filtered and unfiltered offline searches disagree | still-open | Only the Top tab takes the local page (ShellSearch.kt:217); chips go to upstream's SQL path (YouTubeRepository.kt:1544-1556). |
| explore-charts.md MAJOR: Signed in, Explore can show genres only | partly-fixed | The grid now loads from TurtleMoods (ShellExplore.kt:129). The four other rows still load only while homeGenres is empty (:123-124, :136-139). |
| explore-charts.md MAJOR: Explore renders and loads nothing until Home has drawn | still-open | ShellExplore.kt:108-111 early return; the moods load sits after it too. |
| explore-charts.md MAJOR: Six genre tiles on a phone, no See all | fixed | 156b12217 draws every category as lazy rows (ShellExplore.kt:225-267). Overcorrected on phones; see search-explore-06. |
| explore-charts.md MAJOR: Popular picks capped at ten, cannot open its source | still-open | ShellExplore.kt:137 .take(10); ExploreData has no source id (TurtleExplore.kt:30-41). |
| explore-charts.md MAJOR: Turtle's Not interested songs and muted artists appear on Explore | still-open | TurtleExplore.kt:231 and TurtleMoods (:216) filter only through BlockedContent. |
| explore-charts.md MAJOR: Podcast-typed chart rows reach Popular picks with Hide podcasts on | changed | The Hide-podcasts part was wrong at 09ae8be7 too: filterSections drops podcasts per song (BlockedContent.kt:163-172, :288). The default-off mistyping case belongs to the spoken-word area. |
| explore-charts.md MAJOR: Start Infinity Mix from the sheet fails silently | still-open | ShellInfinity.kt:220-225 calls play with onEmpty = null and onNothing = {} (:159). |
| explore-charts.md MAJOR: Up to 20 seconds of silence while the first batch builds | still-open | InfinityMix.kt:860 BATCH_TIMEOUT_MS = 20_000L. |
| explore-charts.md MAJOR: Infinity genre seeds are hard-coded English phrases | still-open | InfinityMix.kt:104 InfinityGenre("bollywood", "bollywood hits"). |
| explore-charts.md MAJOR: Thumbs up on a liked mix song unlikes it and reports Less like this | still-open | ShellInfinity.kt:466-469 toggleLike then onFeedback(now). |
| explore-charts.md MAJOR: White genre-tile labels fail WCAG AA | still-open | GenreTints unchanged (ShellExplore.kt:87, :313, :316); Search's tiles the same (ShellSearch.kt:159, :552). |

## Refuted

None. Every finding survived verification, though several were corrected in scope or severity.
