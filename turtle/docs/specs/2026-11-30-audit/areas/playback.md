# Playback reliability and audio quality

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

At HEAD `463a5b79b`, playback runs on upstream's engines: Media3 on Android and FFmpeg on desktop. Turtle's behaviour patches #15 to #19 sit on top of them, and most of Turtle's own playback risk comes from those patches.

Commit `ca30f08d2` removes the mechanism it names: the player's small read no longer joins a 1 MB background range at the first chunk edge. On desktop the fix is clean. chunkSize there is capped at 128 KB, so the window equals the player's second read, and later joins are the same size.

On Android the fix is incomplete. Upstream Android ran no background ranges at all. Patch #18 runs three of them beside the player from the first 64 KB onward. Player reads are never clipped at a cached or in-flight range, so a demand read that crosses a background range start fetches bytes twice. Background requests also re-measure the player's chunk limit. By rough calculation, a link of about 1 to 1.5 Mbps or less can still rebuffer at track start. This is computed, not measured.

The next track's own player stream still starts a whole-track fetch early. On desktop this happens about 1.5 s plus resolve time into every song. On Android the cited path needs crossfade on, which is off by default. A skip closes the stream, so only part of the next track is wasted. Whether this causes audible stalls is unmeasured.

Three side effects of #15 and #18 are new findings:
- A song skipped after its whole file has downloaded now goes into the song cache.
- On desktop, background ranges overwrite the stream-failure flag the decoder reads at EOF.
- The next-track pre-cache cannot be cancelled. This part is mostly upstream, made heavier by #18.

Shell never shows buffering or reconnecting. While a song resolves, Shell shows a static Play glyph that looks paused, and a tap pauses a song that is still loading.

Commit `67fc92307` is correct for the event it targets. The drive log still holds no request-level timing, so the next drive can show that a stall happened but not whether Turtle's own ranges caused it.

Several prior majors are still open: no data saver, normalisation off, Android Auto and the notification without Turtle, an abrupt sleep timer, and no Android speed control. The prior claim that desktop has no OS media session was wrong; SystemMediaManager registers one.

iOS and iPadOS get none of this work: turtle/bridge has no iosMain, and Shell builds for Android and desktop only.

## Findings

### playback-01 · high · Android's whole-track prefetch still competes with the player and can make it download duplicate bytes; the car stall can remain on slow links

- **Platforms:** Android
- **State:** TURTLE
- **Reach:** Android audio of direct HTTPS streams of 32 MB or less, on the first play of an uncached track or after a seek outside the cache. The duplicate download can happen at any link speed. An audible rebuffer needs a weak link, about 1 to 1.5 Mbps effective or less, such as cellular in a moving car. Originally rated "common".
- **Verification:** corrected (severity kept at high).
  - Code verifier: "Bytes are fetched twice only when a demand read starts before a background range start and runs past it, which depends on how chunk sizes line up."
  - Reach verifier: "Reach is not 'common' for the stall. It is conditional on a weak link and an uncached first play."

**Claim (corrected).** On Android audio, patch #18 sets prefetchAhead = !video, so the whole-track prefetch (#15, amended in `ca30f08d2`) starts three background ranges once the 64 KB probe returns. The player's demand read takes no permit. It is not clipped at a cached or in-flight range, and it joins an in-flight range only on an exact start offset. Every request, background ones included, overwrites demandChunkLimit. On a slow link this has three effects:
- The first demand reads after the probe share the link four ways.
- If a player read lands exactly on a range that is still downloading, the player waits for that whole `split` range at about a third of the link. On slow links this is possible but unlikely.
- Player reads shrink toward the 64 KB floor. The harm here is small, because a shared-link sample is close to the player's real share.

A demand read that crosses the start of a background range, cached or in flight, fetches the overlap again. The overlap is up to the read's own size: about 0.9 MB on a fast link, where the cost is data, not time. Upstream Android ran no background ranges. The original claim said every track start pays up to 1 MB twice and that the batch-boundary join was a main cause; both were overstated.

**Evidence**
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/ffmpeg/HttpRangeInputStream.kt:69 - prefetchAhead defaults to false upstream
- androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt:3983-3985 - targetRequestDurationMs 2000 and prefetchAhead = !video (#18)
- HttpRangeInputStream.kt:39,44 - 64 KB probe; MAX_CONCURRENT_CHUNK_REQUESTS = 3
- HttpRangeInputStream.kt:221-228 - the first fetch triggers the prefetch loop
- HttpRangeInputStream.kt:410-414 - split snapshots demandChunkLimit; forward ranges start one window after resumeAt
- HttpRangeInputStream.kt:418-436 - batches of three, each awaited in full
- HttpRangeInputStream.kt:315 - in-flight ranges joined by exact start only
- HttpRangeInputStream.kt:345 - cachedChunkAt finds only completed covering chunks
- HttpRangeInputStream.kt:359 - demand read with no clip and no permit
- HttpRangeInputStream.kt:600-606, 628-634 - every request sets or clamps demandChunkLimit
- HttpRangeInputStream.kt:702-710 - 64 KB floor
- ExoPlaybackPlayer.kt:420 - bufferForPlaybackMs 750 (#14)
- ExoPlaybackPlayer.kt:4213-4225 - audio chunkSize at most about 1 MB
- androidApp/src/main/kotlin/com/metrolist/android/playback/PlaybackLoadControl.kt:32-33 - 5 s after-rebuffer gate (originally cited as 31-32)
- shared/.../ffmpeg/DirectPlaybackCache.kt:154-166 - cached replays skip the network
- turtle/docs/plans/2026-11-29-performance-and-explore.md:43-45 - the doc does not claim the silence is gone
- turtle/HOOKS.md:25, 109, 112

**User impact.** This is computed, not measured. Take a link of about 1 Mbps. The 64 KB probe holds about 4 s of 128 kbps audio. The next 128 KB read gets about a quarter of the link and takes about 4 s. That can rebuffer, and Media3 then waits for 5 s of audio. This is the car symptom at a lower threshold. Links of about 2 Mbps or more are unaffected audibly but still pay the duplicate bytes.

**Fix** (effort M, hook lines 0). Amend behaviour patch #15, which sits outside the hook budget (HOOKS.md:25). About 25 lines.
1. Count demand requests in flight. Pause the background loop while that count is above zero, and run one range at a time on streams that have a target duration. Requests already in flight also need handling, not only new ones.
2. Clip each demand read at the next cached chunk start. Await an in-flight range only when it has less left to download than the player's own read.
3. Update demandChunkLimit only from demand requests.

Add the test from playback-08.

### playback-03 · high · Shell never shows buffering or reconnecting, so a loading song looks paused

- **Platforms:** Android, desktop
- **State:** UPSTREAM-HIDDEN
- **Reach:** common. It applies to every song start, and every skip, that has to resolve a stream, and to network recovery once it has stalled for 1 s or more. On desktop it also covers stalls in the middle of a song. A rebuffer in the middle of a song on Android sets neither flag.
- **Verification:** corrected (severity kept at high).
  - Code verifier: "ShellSpoken.kt:140 reads `s.isLoading` to delay an audiobook seek. That read is not visual, so the substance holds."
  - Reach verifier: "'Seems to be playing in silence' is wrong. isPlaying is false while the player is buffering."

**Claim (corrected).** PlaybackUiState carries isLoading and isReconnecting. Both controllers fill both fields; the original claim said desktop filled only isReconnecting. Shell's play controls ignore both fields: ShellMiniPlayer, ShellNowPlaying, ShellDesktopPlayerBar, and the Home and Collection play buttons. The only turtle/ui reader is a non-visual audiobook seek gate. isPlaying is false while the player buffers or resolves, so Shell shows a static Play glyph that looks paused. There is no spinner and no "Reconnecting" text, and a tap pauses a song that is still loading. Upstream's loading UI appears only through showUpstreamPlayer. On Android, isLoading covers resolve and queue work only, so a Media3 rebuffer in the middle of a song is not covered. The original said the player "seems to be playing in silence".

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/playback/PlaybackController.kt:28-31
- androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidPlaybackController.kt:48-56
- androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidQueueCoordinator.kt:1073-1087 - Android isLoading is set only inside withQueueLoading
- androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt:1460-1472; shared/src/commonMain/kotlin/com/metrolist/shared/playback/PlaybackNetworkRecovery.kt:87
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/state/playback/DesktopPlaybackController.kt:52-55; PlayerState.kt:734
- androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt:729-731, 1084 - isPlaying is false while buffering
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerScreen.kt:2415-2427 - upstream's reconnecting label and loading screen
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/components/ShellComponents.kt:322-333 - PlayPauseButton has no busy state
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellPlayer.kt:413,588,803,974; ShellHome.kt:617; ShellCollection.kt:1124
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSpoken.kt:140
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellQueue.kt:103-107 - calm() keeps both flags
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:33-36, 88-89

**User impact.** The listener can't tell loading from paused or crashed. A tap pauses the song, which makes the wait longer. Spotify and Apple Music show a busy state on the play control.

**Fix** (effort S, hook lines 0, turtle/ui only). Add `busy: Boolean = false` to PlayPauseButton. When busy, draw a thin rotating arc and set the semantics label to "Buffering". Pass `state.isLoading || state.isReconnecting` at every Shell call site. Add a "Reconnecting…" line under the title in the full player. Covering an Android rebuffer in the middle of a song needs a buffering flag from the Android controller, which is extra work outside turtle/ui.

### playback-02 · medium · The next track's whole-track fetch starts early: on every desktop song, and on Android with crossfade on

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** On desktop, every song whose next item is a direct stream of 32 MB or less. On Android, only with crossfade on (off by default) for pairs that are not same-album gapless, or when the next item has video. The default Android path probably does the same through Media3 playlist preload (#19), at a time that can't be verified from the repo. The cost matters mainly on slow or metered links. Originally rated "common".
- **Verification:** corrected (high to medium). Both verifiers lowered it.
  - Code verifier: "The preloaded player and stream are promoted when the next song plays... So a song played through is not downloaded twice."
  - Reach verifier: "The Android stall path needs a non-default setting plus a slow link, and on desktop the effect is negligible on typical links."

**Claim (corrected).** `ca30f08d2` delayed only the 1 MB pre-cache. The next track's own player stream still opens early, and its first read starts a whole-track fetch of three concurrent ranges. On desktop this happens about 1.5 s plus resolve time into every song. On Android the SECONDARY-player path does it about 2 s plus resolve time in, after the 0.5 s settle delay and the resolve. This competes for the link with the current song's own prefetch. The preloaded stream is promoted when the next song plays, so a song played through is not downloaded twice. A skip or queue change closes the stream and stops the download, so only partial data is lost. This is bandwidth sharing, not the join-and-wait bug, and whether it causes audible stalls is unmeasured. The original said "always" on Android with crossfade, "two tracks' worth" of data per song, and "downloaded in full even when skipped".

**Evidence**
- androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt:1760-1766 - gapless playlist path only when crossfade is off or the songs share an album
- ExoPlaybackPlayer.kt:1805-1810, 1878-1879 - SECONDARY player; setMediaSource and prepare() at preload time
- ExoPlaybackPlayer.kt:3960-3996 - HttpRangeInputStream with prefetchAhead = !video
- ExoPlaybackPlayer.kt:2385, 3030 - the preloaded stream is promoted
- ExoPlaybackPlayer.kt:460-461 - PreloadConfiguration(5 s) (#19)
- androidApp/.../AndroidPlaybackPolicies.kt:138-149 - 1.5 s preload, 0.5 s settle, 3 s pre-cache delay
- androidApp/.../AndroidQueueTransitions.kt:104-110, 289-301, 331-336
- androidApp/.../PlaybackLoadControl.kt:67-83 - loads while less than 20 s is buffered
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:446 - crossfadeEnabled defaults to false
- desktopApp/.../PlayerState.kt:459, 2126-2130 - nearEnd at 1.5 s
- desktopApp/.../DesktopQueueTransitions.kt:175-183 - prepareNextTrack(startPaused = true)
- shared/src/desktopMain/kotlin/com/metrolist/shared/playback/MusicPlayer.kt:1243-1251, 1866-1884 - prepareResource, prebuffer, prefetchAhead = true (upstream)
- shared/.../ffmpeg/HttpRangeInputStream.kt:227, 285-297, 409-447 - first read triggers the whole-track fetch; close() stops it

**User impact.** On slow links the current song gets less bandwidth early on, and some data goes on a next track the listener may skip. On desktop over a hotspot or metered link, the next song starts downloading within seconds of each song starting. On Wi-Fi the effect is negligible.

**Fix** (effort M; about 3 hook lines on desktop, 5 to 8 on Android). Add a `wholeTrackArmed` flag to HttpRangeInputStream. Set it false for preload and secondary streams, and call `armWholeTrack()` when the stream is promoted (ExoPlaybackPlayer.kt:2385, :3030, and desktop's promotion). On Android the flag has to be passed through buildSource, buildMediaSource, buildAudioMediaSource and buildDirectDataSourceFactory. A cheaper option is a #15 amendment that holds off the whole-track fetch until playback passes a position threshold. "Keeps upstream's bounded read-ahead" applies only to desktop, because upstream Android had no prefetch.

### playback-04 · medium · No data saver: on mobile data each started track downloads whole

- **Platforms:** Android
- **State:** MISSING
- **Reach:** Android listeners on mobile data playing direct audio streams of 32 MB or less. The cost falls on skip-heavy sessions (Infinity, radio) on links fast enough to finish the download before the skip. Originally rated "common".
- **Verification:** corrected (high to medium).
  - Code verifier (confirmed at high): "AUTO cannot pick lower audio on cellular either", per javap of the innertubex v0.12.0 selector.
  - Reach verifier: "Shell keeps upstream's PLAYER page as 'Playback & audio'... so 'no lever' is false."

**Claim (corrected).** Turtle's whole-track fetch (#15, #18) runs on every direct audio stream of 32 MB or less, whatever the network. After a skip it keeps downloading until close() stops the loop, which is checked only between batches of three. On a fast link a skipped song arrives almost whole. Nothing checks for a metered network. Quality is one global LOW/AUTO/HIGH setting, which Shell's "Playback & audio" page exposes, so a listener can drop to LOW by hand. There is no automatic data saver and no cellular-only quality. The next-track part is overstated. Upstream's pre-cache reads only 1 MB, and on the default path the next track is fetched whole only when ExoPlayer reaches it near the end of the current song. The original said capped-plan listeners had "no lever", and that the preloaded next track always downloads whole.

**Evidence**
- androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt:3975-3986 - prefetchAhead = !video with no network input
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/ffmpeg/HttpRangeInputStream.kt:48-49, 227-228, 368-369, 409-447
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:423 - one global audioQuality
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/PlaybackSettingsRegistration.kt:33-38, 74-81
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellSettingsTurtle.kt:540-547
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/PlaybackPreCache.kt:12, 41-47 - 1 MB pre-cache
- androidApp/src/main/kotlin/com/metrolist/android/playback/PlaybackLoadControl.kt:26-29; ExoPlaybackPlayer.kt:461, 1790
- androidApp/src/main/kotlin/com/metrolist/android/utils/ListenTogetherDebugReport.kt:99 - the only NOT_METERED reference
- innertubex v0.12.0 selectBestAudioFormat has no network input (gradle.properties:42)
- androidApp/src/main/kotlin/com/metrolist/android/ui/GlobalPlaybackNetworkMonitor.kt:141-154 - Android scope is "network-<hash>"
- shared/.../youtube/playback/PlaybackNetworkState.kt:7-11 - isCellular is available
- shared/.../extraction/models/ContentHints.kt:62; PlaybackBandwidthMeter.kt:36 - scope.contains("cell") never matches on Android
- androidApp/src/main/kotlin/com/metrolist/android/playback/PlaybackAudioQuality.kt:6-11

**User impact.** In skip-heavy sessions on fast mobile data, each skipped song can cost nearly its full size (about 4-5 MB at high quality). Spotify offers a data saver and a separate cellular quality.

**Fix** (effort M, hook lines 1). Add a Turtle "Data saver on mobile data" preference, with a bridge setting and a row on Shell's Playback page. Change the #18 line in place to `prefetchAhead = !video && TurtleBridge.wholeTrackAllowed()`; it is a behaviour patch, so it costs nothing against the budget. Supply a lower quality at playbackAudioQuality() (one hook line). Key the check on `PlaybackNetworkState.isCellular` or a new NOT_METERED flag, not on `scope`, which never contains "cell" on Android. isCellular misses metered Wi-Fi hotspots. A new metered flag costs more hook lines.

### playback-06 · medium · Desktop: any request overwrites the stream-failure flag the decoder reads at EOF

- **Platforms:** desktop
- **State:** TURTLE (case b also existed upstream)
- **Reach:** edge-case. It needs a desktop listener who resumes mid-song or seeks forward on a flaky network, and a backward-range request that fails late in the track.
- **Verification:** corrected (medium kept). Code verifier: "Desktop builds the stream with prefetchAhead = true at MusicPlayer.kt:1870-1883, which is upstream code, so the shared-flag race predates Turtle. The backward-range case is Turtle's."

**Claim (corrected).** `failure` in HttpRangeInputStream is a single field, and any request writes it: demand reads, background reads and LOCAL capture hits. Desktop's AudioPlayer reads it at reachedEnd to tell a real EOF from a failed read.
- **Case (a), new with #15.** Backward ranges (0..resumeAt) exist only after a mid-song start or a seek. The player never demand-reads them, and cached reads never touch the flag. A failed retry of a backward range late in the track therefore leaves `failure` set, and a clean EOF is reported as a STREAM failure.
- **Case (b).** A background success clears a demand failure, so a cut-off song is treated as finished. This existed upstream through the 3-chunk forward prefetch; #15 widens the window.

**Evidence**
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/ffmpeg/HttpRangeInputStream.kt:505, 616 - failure cleared; :649, 676 - failure set
- HttpRangeInputStream.kt:409-430 - forward, backward 0..resumeAt, then the lead window
- HttpRangeInputStream.kt:343-366 - cached chunks served without downloadChunkSuspend
- HttpRangeInputStream.kt:437-441 - whole-track fetch relaunched at chunk edges
- shared/src/desktopMain/kotlin/com/metrolist/shared/playback/ffmpeg/AudioDecoder.kt:130-131
- shared/src/desktopMain/kotlin/com/metrolist/shared/playback/ffmpeg/AudioPlayer.kt:311-315, 677
- shared/src/desktopMain/kotlin/com/metrolist/shared/playback/MusicPlayer.kt:1870-1883

**User impact.** Case (a): playback failure and recovery at the end of a song instead of a clean transition. Case (b): a song stops early and the next one starts, with no message.

**Fix** (effort S, hook lines 0). Pass `demand: Boolean` into downloadChunkSuspend and assign `failure` only for demand requests. Optionally track a separate backgroundFailure for logging. About 6 lines, as a #15 amendment.

### playback-07 · medium · The next-track pre-cache cannot be cancelled, so a skip can download the same bytes twice

- **Platforms:** Android
- **State:** mostly upstream, made heavier by #18 (filed as TURTLE)
- **Reach:** Android listeners on a slow link who skip manually between about 4.5 s into a song and the moment the next track's 1 MB pre-cache completes. Originally rated "common".
- **Verification:** corrected (medium kept). Code verifier: "The reach is conditional, not 'common': the skip must fall inside the in-flight window, which is short on a fast link."

**Claim (corrected).** PlaybackPreCache makes one request of up to 1 MB. The read blocks inside runBlocking, so cancelling preCacheJob does not abort the HTTP call, and the stream is closed only in `finally`. A second stream for the same song does not share in-flight chunks with it, and bytes reach the shared capture only after the full body is read. A skip that lands while the request is in flight therefore downloads the same bytes twice. The window starts about 3 s after the next-track resolve and lasts until the 1 MB lands, which can be many seconds on a slow link. Upstream ran the same pre-cache at 5 s, so this is mostly upstream. #18 makes the new stream's own fetch heavier. The link to "most skips stall" in the car is speculation.

**Evidence**
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/PlaybackPreCache.kt:23-54
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/ffmpeg/HttpRangeInputStream.kt:286, 359, 595-597
- androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidQueueTransitions.kt:331-337, 350-352
- turtle/HOOKS.md row 17

**User impact.** On a slow link, a skip starts alongside a 1 MB download of the same song, which slows the new song's first reads.

**Fix** (effort S, hook lines 0). Close the stream on cancellation. Use `invokeOnCompletion(onCancelling = true)`, a separate watcher, or runInterruptible. The originally proposed default `invokeOnCompletion` fires only after the blocked body returns, so it does not work. Better: skip the pre-cache when the next stream will fetch the whole track anyway, by guarding the launch at AndroidQueueTransitions.kt:333 inside the existing #17 lines.

### playback-08 · medium · The prefetch fix has no regression test for the case it fixes

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** developer-only
- **Verification:** confirmed. Code verifier: "No other test in the repository references HttpRangeInputStream or targetRequestDurationMs."

**Claim.** `ca30f08d2` changed no test. WholeTrackStreamTest never sets targetRequestDurationMs, the Android setting the bug depended on. The test player reads only 4096 bytes and then waits, so the test never has the player reading while the prefetch runs. Three things go unasserted: joined ranges stay no larger than the player's own read, no bytes are fetched twice, and backward or seek paths keep their cache hits. HOOKS.md #15 still says the patch is "Covered by WholeTrackStreamTest", which overstates it.

**Evidence**
- turtle/bridge/src/desktopTest/kotlin/app/turtleplayer/bridge/WholeTrackStreamTest.kt:43-50, 75
- androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt:3978-3985
- git log on WholeTrackStreamTest.kt - last changed in 99ccd36dd
- git show --stat ca30f08d2 - four files, no test
- turtle/HOOKS.md:109

**User impact.** The car stall was found only by the owner driving, and the next regression in this code will be found the same way.

**Fix** (effort S, hook lines 0). Add a throttled HttpServer handler with targetRequestDurationMs = 2000 and chunkSize = 1 MB. Read continuously from 0 and record every Range header. Assert three things:
- Total bytes served are at most the media size plus one probe.
- The player's first demand range is never joined to a larger background range.
- A seek into a region already fetched makes no request.

Avoid wall-clock assertions, which will be flaky on CI.

### playback-09 · medium · The drive log cannot show whether a stall came from Turtle's own ranges or the network

- **Platforms:** Android
- **State:** TURTLE
- **Reach:** developer-only
- **Verification:** confirmed. Code verifier: "Nothing routes Timber to DriveLog. The only PlaybackEventLog call in the stream is the invalid-range error at :669."

**Claim.** The drive log records only PlaybackEventLog events, Turtle log lines and platform signals. HttpRangeInputStream logs each request's range, size and timing through Logger.d, which never reaches PlaybackEventLog. On Android that goes to Timber, which is planted only in debug builds. The next drive will show playerState=buffering. It will not show which request the player was waiting on, how long that request took, or how many background ranges were in flight.

**Evidence**
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/DriveLog.kt:42-55, 79-80
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/ffmpeg/HttpRangeInputStream.kt:504, 512, 611 (Logger.d), 669 (only event)
- shared/src/androidMain/kotlin/com/metrolist/shared/utils/Logger.android.kt
- androidApp/src/main/kotlin/com/metrolist/android/App.kt:243
- turtle/docs/plans/2026-11-29-performance-and-explore.md:95-101

**User impact.** Each car test costs the owner a drive. Without request-level data, a remaining stall can't be pinned on the prefetch, the pre-cache, the next-track preload or plain coverage.

**Fix** (effort S, hook lines 0). In downloadChunkSuspend, emit `PlaybackEventLog.info(PlaybackEventKind.STREAM, "HttpRange demand request slow", ...)` for demand requests slower than targetRequestDurationMs. Include the range, bytes, ms, background ranges in flight, whether the request joined one, and demandChunkLimit. About 6 lines, as a #15 amendment. DriveLog picks these up with no Turtle change.

### playback-10 · medium · Loudness normalisation is still off by default, so Turtle's mixes jump in volume

- **Platforms:** all
- **State:** UPSTREAM-OK
- **Reach:** every-listener
- **Verification:** confirmed. Code verifier: "Desktop clamps the gain with coerceAtMost(1f) (MusicPlayer.kt:1000), so it only turns loud tracks down and never boosts quiet uploads."

**Claim.** Normalisation works on Android, desktop and iOS, and Shell's Playback page exposes it. It defaults to false, and Turtle sets no default for it. Infinity, mixes and radio splice uploads of very different loudness.

**Evidence**
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:424-425
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleDefaults.kt:18-24
- androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt:2134-2140
- shared/src/desktopMain/kotlin/com/metrolist/shared/playback/MusicPlayer.kt:1000, 1003-1009
- shared/src/iosMain/kotlin/com/metrolist/shared/playback/MusicPlayer.kt:422, 1187
- turtle/docs/specs/2026-11-26-spotify-audit/audit/inherited-playback.md:50-52

**User impact.** In an Infinity Mix, a quiet live upload followed by a loud modern master sounds broken next to Spotify, which normalises by default.

**Fix** (effort S, hook lines 0). Add `Default("default_audio_normalization_v1") { audioNormalization = true; loudnessLevel = BALANCED }` to TurtleDefaults and append it to `all`. Note in the change that this also turns normalisation on for existing listeners who had left it off.

### playback-05 · low · Songs skipped after their whole file has downloaded are now written to the song cache

- **Platforms:** Android
- **State:** TURTLE
- **Reach:** Android listeners with the default cache whose link finishes the whole-file fetch before they skip, typically on Wi-Fi or fast 4G/5G. Originally rated "common".
- **Verification:** corrected (medium to low). Code verifier: "The bytes are already downloaded by #18 whatever happens, so caching them costs no extra data. The only cost is LRU churn."

**Claim (corrected).** The Android song cache is on by default at 1024 MB. The current song is queued for caching while it plays, and cacheSong publishes it once the whole-track capture is complete. With #15 and #18 the whole file is fetched in the background, so a song skipped after the fetch completes is now cached. Upstream usually would not have cached it. A skip before the fetch completes closes the stream, and the song is not cached. So whether a 3 s skip is cached depends on the link. Eviction is by last access, so many fully downloaded skips can push out older replays. The original said every song started is cached, skips included.

**Evidence**
- androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidPlaybackPolicies.kt:176-180
- androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidQueueTransitions.kt:510-580
- androidApp/src/main/kotlin/com/metrolist/android/playback/QueuePreCacheScheduler.kt:14-37
- androidApp/src/main/kotlin/com/metrolist/android/playback/AudioCacheManager.kt:417-425, 1371-1399
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/ffmpeg/DirectPlaybackCache.kt:228-246, 266-276
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/ffmpeg/HttpRangeInputStream.kt:278-297
- shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt:583-584

**User impact.** After about 1 GB of fully downloaded skips, favourites can fall out of the cache and must be streamed again. No extra data is spent on the skipped songs themselves.

**Fix** (effort S, hook lines 1). In AudioCacheManager.cacheSong, publish only if playback completed or the play passed 30 s or half the track. Alternatively, make Capture.awaitCompletion also wait for a completed play (a 1-2 line behaviour patch).

### playback-11 · low · A seek cancels the whole-track fetch even when the target is already cached

- **Platforms:** Android, desktop
- **State:** TURTLE
- **Reach:** edge-case. It needs a seek or re-open into a cached region while the background fetch still has ranges in flight.
- **Verification:** confirmed. Code verifier: "The cancel in seekToMediaPosition is therefore redundant for uncached seeks and harmful only for cached ones."

**Claim.** seekToMediaPosition cancels prefetchJob whenever the target is outside the active chunk, even when the target is cached. Media3 calls it from every DataSource.open, and desktop calls it from the AVIO seek callback. Up to three in-flight ranges are discarded mid-body, and the restarted fetch downloads them again.

**Evidence**
- shared/src/jvmSharedMain/kotlin/com/metrolist/shared/playback/ffmpeg/HttpRangeInputStream.kt:245-259, 300-332, 344-351, 409-447, 44
- androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt:3978-3997, 4122-4125, 4217
- shared/src/desktopMain/kotlin/com/metrolist/shared/playback/ffmpeg/FFmpegFrameGrabber.kt:120-132

**User impact.** Each such seek wastes up to 3 × split bytes (about 3 MB on a fast Android link) and delays the point where the track is fully local. There is no audible stall.

**Fix** (effort S, hook lines 0). Drop the cancel in seekToMediaPosition and keep the activeChunk reset. fetchChunk already cancels the job for uncached non-sequential fetches. This is a #15 amendment.

### playback-12 · low · Linux media controls register under Metrolist's D-Bus name

- **Platforms:** Linux
- **State:** UPSTREAM-OK
- **Reach:** edge-case. It affects only Linux users who build from source, because no Linux release is published, and who run Metrolist at the same time.
- **Verification:** corrected (low kept). Code verifier: "turtle-release.yml builds only 'Signed Android APK' and 'Windows portable zip'... so Linux is not a platform Turtle currently ships."

**Claim (corrected).** Desktop media controls exist and register `org.mpris.MediaPlayer2.metrolist`. That name is used only on Linux, and upstream Metrolist claims the same name. A source build running beside Metrolist can clash; how the nucleus library handles the clash was not inspected. No released Turtle build is affected today. The flatpak manifest grants `--own-name` only for the metrolist name.

**Evidence**
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/utils/SystemMediaManager.kt:49-52
- desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/Main.kt:1532-1540
- flatpak/com.metrolist.desktop.yaml:20
- turtle/HOOKS.md:22, 86-94 (#63-#71, #67 at :90)
- .github/workflows/turtle-release.yml:1, 183, 277

**User impact.** In a clash, the second app to start may not appear in the media widget or respond to media keys. Running alone, Turtle registers under a Metrolist identifier.

**Fix** (effort S, hook lines 1, or 2 with the manifest). Rename the bus name to `org.mpris.MediaPlayer2.turtleplayer` at SystemMediaManager.kt:51 and in flatpak/com.metrolist.desktop.yaml:20. Log both in HOOKS.md.

## Strengths

- `ca30f08d2` is correct on desktop. chunkSize is capped at 128 KB (MusicPlayer.kt:1948-1949, 1881), so the lead equals the player's second demand read. The player's next read lands on the first background start and joins a range of its own size, and the chain stays aligned (HttpRangeInputStream.kt:150-158).
- Once a track is fetched whole, seeks, replays and long pauses are served from memory. A refused range stops the background loop instead of hammering YouTube (HttpRangeInputStream.kt:435). WholeTrackStreamTest covers both.
- Every 206 response is validated strictly: start, end, total and body length (HttpRangeInputStream.kt:548-584).
- `67fc92307` is right for its target. outputRecoverySignal is appended last and survives the log clip (ExoPlaybackPlayer.kt:3606; DriveLog.kt:80-81).
- Bluetooth output recovery is bounded by a 60 s backoff and a per-route attempted flag (AudioOutputRecovery.kt:3, 113-116). The 29 Nov doc is honest about what remains unverified (2026-11-29-performance-and-explore.md:43-45, 79).
- Desktop registers an OS media session (MPRIS on Linux) with metadata, state, volume and quit/raise (SystemMediaManager.kt:41-120, Main.kt:1539).
- Audio focus, becoming-noisy and the network wake lock are delegated to Media3 correctly (ExoPlaybackPlayer.kt:454-462). The equaliser, normalisation, crossfade and quality settings reach Shell through upstream's Playback page (ShellSettingsTurtle.kt:541, 713).

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| inherited-playback: [BLOCKER] Car playback reportedly stops when the phone locks over Bluetooth and USB | partly-fixed | `ca30f08d2` removes the join-a-1MB-range stall; `67fc92307` keeps outputRecoverySignal in the drive log. Still unverified in a car. On Android, three background ranges share the link from the first chunk (playback-01), and the next track's fetch starts early (playback-02). Bluetooth recovery stays an open second cause (2026-11-29-performance-and-explore.md:62-77). |
| inherited-playback: [MAJOR] Nothing in the app adapts to metered connections | still-open | No metered check outside ListenTogetherDebugReport.kt:99. prefetchAhead = !video is unconditional (ExoPlaybackPlayer.kt:3985); one global audioQuality (Settings.kt:423). See playback-04. |
| inherited-playback: [MAJOR] Volume normalization is off by default | still-open | Settings.kt:424 still preference(false); TurtleDefaults.kt:22 lists only keepPlayingOnTaskClear. |
| inherited-playback: [MAJOR] Shell's sleep timer cuts the audio dead mid-song | still-open | ShellPlayer.kt:903 passes fadeOut false; desktopApp Main.kt:991 hard-codes fadeOut = false. |
| inherited-playback: [MAJOR] Android listeners have no way to change music playback speed | still-open | The only speed UI is ShellSpoken's, gated to spoken word or long videos (ShellSpoken.kt:110-111). |
| inherited-playback: [MAJOR] Android Auto shows YouTube Music's raw home, not a single Turtle shelf | still-open | AutomotiveMediaLibrary.kt:426-430 still calls repository.getHomePageData().sections; no Turtle reference. |
| inherited-playback: [MAJOR] Turtle's taste feedback exists nowhere outside the app's own screens | still-open | MusicService.kt's only Turtle touch is TurtleBridge.observePlayer at :517; no Turtle session command. |
| inherited-playback: [MAJOR] Desktop has no OS media session | changed | The prior finding was wrong. SystemMediaManager.kt:41-120 registers an MPRIS session, initialised at Main.kt:1539. The remaining issue is the bus name (playback-12). |
| radio-playback: [MAJOR] Radio ranking runs on the main thread and its 1.5 s budget cannot be enforced | partly-fixed | 7e6a83f08 moved rankRadio and Infinity off the calling thread (TurtleModule.kt:616-624). The scoring loop still has no cancellation point. |
| radio-playback: [MAJOR] Station switched while a page is in flight gets the previous station's songs (Android) | still-open | AndroidQueueCoordinator.kt:633, 660-672 write chips and continuation and call addToQueue with no isCurrent() re-check. |
| radio-playback: [MAJOR] Same stale-page race on desktop's continuation path | still-open | DesktopQueueRadio.kt:103-109 has no canLoad() re-check. |
| player-queue: [MAJOR] Infinity controls disappear after an app restart | still-open | ShellQueue.kt:24 anchor is still a memory-only mutableStateOf. |
| player-queue: [MAJOR] Lyrics timing cannot be corrected at all | partly-fixed | e8dfb87bb restored the global offset (ShellSettingsTurtle.kt:212). Per-song offset not checked. |
| player-queue: [MAJOR] The sleep timer shows no remaining time, offers no fade-out | still-open | ShellQueue.kt:103-107 calm() strips remainingMs; ShellPlayer.kt:903 passes fadeOut false. |

## Refuted

None. No finding in this area was refuted.
