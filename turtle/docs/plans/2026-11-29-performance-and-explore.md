# Performance, Explore and the car stall — 29 November 2026

Read at `3a5d4ff8`. This records what was changed, how the car stall was diagnosed, what is still
unverified, and the decisions waiting on the product owner.

The evidence behind it is a review of eight areas (the car Bluetooth stall from two independent
hypotheses, Android performance, desktop idle cost, Explore's categories, the engines' hot paths,
hidden upstream capabilities, and Spotify parity), with every top claim handed to a second reader
briefed to refute it. Two claims were refuted and are recorded as such below, because they would
otherwise look like findings.

## The car stall

The owner's report: in a Tesla Model 3, phone on USB power and A2DP Bluetooth, every first play and
most skips start immediately, pause for a few seconds, then resume. It never reproduced at home on
Wi-Fi.

### What it is

Turtle's own whole-track prefetch (behavior patches #15 and #18) starts a background range **at
exactly the byte offset the player will read next**, sized at `chunkSize` — up to 1 MB, about a
minute of audio. `HttpRangeInputStream.getOrDownloadChunk` deduplicates in-flight ranges **by their
start offset alone**, so the player's own small adaptive read (sized to take about two seconds) finds
that range already in flight and waits for all of it. The whole body is buffered before it is
returned, so playback gets nothing until the megabyte lands.

That happens at the first chunk boundary after the 64 KB startup probe — a few seconds into every
track — and again after every skip. On a home Wi-Fi link a megabyte arrives fast enough to go
unnoticed; on a phone on cellular in a moving car it does not. Media3 then drops to
`STATE_BUFFERING`, and upstream's `bufferForPlaybackAfterRebufferMs` of 5 s (verified against the
media3 1.12.0-beta01 jar, whose own default is 2 s) sets how long the silence lasts.

Two changes keep the prefetch off the player's path. Background ranges are split at the demand path's
own adaptive limit instead of `chunkSize`, and the forward ranges now start one such window *after* the
position the player reads next, leaving that window to the player itself; it is still fetched, last,
where it costs nothing because the player has cached it by then. Desktop sets no target duration, so
its limit stays `chunkSize` and its ranges only shift by one window.

A fourth download used to land in the same window: patch #17 had moved the next track's byte pre-cache
to about 2 s into the current song along with its resolve. The resolve stays early — that is what makes
a manual skip instant — and only the bytes are back at the old 5 s mark.

How much silence remains is not claimed here. Three background ranges still share the link, and the
adaptive limit was measured while the startup probe ran alone, so a joined range can take longer than
the target it was sized for. The drive log will say.

### What was refuted

Two plausible explanations were checked and dropped:

- **Behavior patch #14 (the 750 ms start buffer) is not the cause.** It does mean playback starts on
  a thin cushion, but `PlaybackLoadControl` passes 750 ms to `bufferForPlayback` and
  `bufferForPlaybackForLocalPlayback`, not to the after-rebuffer pair, so the claim's mechanism was
  wrong. A downloaded track starts on the same 750 ms floor, so "play a download" does not isolate
  it either.
- **Lowering the 5 s after-rebuffer value would not have fixed this.** When a megabyte is the stall,
  playback resumes as soon as that block lands; the gate saves tens of milliseconds out of a wait of
  seconds. It was left at upstream's value.

Separately, the Bluetooth output recovery **is not ruled out** as a second, rarer cause, and the
first reading that said it was has been corrected. Its `attempted` flag stops the route-change and
stall reasons from firing more than once per route connection, but the user-triggered reasons
(`user_seek`, `user_resume`) are not bound by that flag at all: they ride a `sessionSuspect` flag that
is only ever cleared by a new audio session, so once the route has looked suspect once, every seek and
every resume after a pause of a second is a rebuild candidate, at up to one a minute. That fits the
earlier report — playback stopping on screen lock until unlock and resume — rather than the
every-song stall.

Nothing in the recovery was changed. A narrowing was written and then reverted: requiring the phone's
own `stalled` evidence before `a2dp_not_playing` would have made that reason unreachable, because
`timestamp_stalled` tests the same signal 4 s earlier and wins the precedence in `reason` — a deleted
recovery reason rather than a narrowed one, and it would have excluded the very failure the reason
exists for, the phone's `AudioTrack` consuming PCM that the car never renders. Its false positive has
never been observed, and neither has the `sessionSuspect` latch firing. The drive log now keeps
`outputRecoverySignal`, so the next drive can show whether either happens before anything is changed.

### Checking it on the next drive

Nothing here was verified in a car; no device was attached. The drive log records what is needed:

Nothing here reaches the phone by pushing to GitHub: a debug build has to be installed. `run-as` only
works on a debug build, so the drive log is readable only from one. Find which package is installed
first, because three ids have been in play (`app.turtleplayer.debug` from a plain debug build,
`app.turtleplayer.debug.t2` from the side-by-side init script, and the older
`com.metrolist.music.debug.t2` whose data does not carry over):

```bash
~/Library/Android/sdk/platform-tools/adb shell pm list packages | grep -iE 'turtle|metrolist'
```

```bash
~/Library/Android/sdk/platform-tools/adb exec-out run-as <that package> cat files/turtle-drive.log
```

Read it for `Android playback state changed.` lines and their `playerState`, `playbackPositionMs` and
`bufferedPositionMs` fields. Those three answer the question directly:

- `playerState=buffering` a few seconds into a track, with `bufferedPositionMs` close to
  `playbackPositionMs`, is data starvation — the mechanism fixed here.
- `Android Bluetooth output recovery requested.` with an `outputRecoverySignal` naming a reason is an
  output rebuild instead. That field used to be cut off: an event's standard keys come first and the
  caller's last, and the log clipped the tail. It now keeps both ends.

In the app, the same events are on Settings → the playback event log, which is a 500-event buffer in
memory, so it has to be read before the phone kills the process.

One drive separates the two causes without reading anything, if that is easier:

- **Three skips inside a minute.** The output recovery cannot rebuild more than once a minute, so a
  stall on the second and third skip is not a rebuild.
- **One downloaded track.** A download reads from local storage, so no range prefetch and no network
  can stall it. Note it does *not* isolate the 750 ms start buffer, which applies to local playback too.
- **One track on the phone's own speaker, Bluetooth off.** If the stall survives with no A2DP route at
  all, nothing in the Bluetooth recovery is involved.

## Explore

Shell drew the categories grid from whatever handful of mood and genre tiles happened to sit on the
`FEmusic_explore` page, and then capped it at `columns * 3` — six tiles on a phone, eighteen on the
widest desktop window. YouTube Music's own Moods & genres page (`FEmusic_moods_and_genres`) carries
every category it offers, grouped as YouTube groups them.

`TurtleMoods` now loads that page on its own loader, deliberately not as a third request inside
Explore's: a failure there must not mark the whole Explore page failed, and Explore's own request
counts stay as they were. The grid draws every group, one lazy row per grid row, so a page of fifty
tiles composes only the rows on screen. Group headings come from YouTube, so they arrive in the
listener's content language; a group sent without a heading draws its tiles with none rather than
inventing a name. The flat list stays as the fallback when the page is unavailable.

Its grouped shape is **inferred from upstream's parser, not from a recorded response** — no capture of
that page exists in the repository. The mapping is therefore written to be tolerant: one untitled grid
becomes one untitled group and still renders every tile. A real capture, reduced into a fixture, would
be worth having before anything depends on the grouping.

While doing this, two things came out that are worth naming on their own:

- Every label Explore's lazy items drew was read inside the item. On the JVM `stringResource` loads
  through `runResourceBlocking`, which parks the calling thread until the resource arrives; from an
  item composed during a scroll that can deadlock. It did: `popularPicksAreUnranked` hangs at
  `3a5d4ff8` on a clean checkout, before any change here. Labels are now read once in the page's own
  composition, which removes the deadlock and the repeated lookup per scroll pass.
- That test's `wheel < 80` loop bound is a scroll budget, not an assertion. The categories grid is no
  longer capped at three rows, so the page above Popular picks is taller and the bound was raised.

## Engines

- `TrackMeta.artistKey` and `albumKey` were computed getters, each running a regex and a full Unicode
  normalization on every read, and the ranking, spacing and shuffle loops read them per candidate per
  slot — hundreds of thousands of times while one shelf is built. They are memoized per instance, in
  the class body, so they take no part in `equals`, `hashCode`, `copy` or serialization.
- `TasteState.decode` was a single `runCatching` over every field, so one malformed float or one
  missing pair separator discarded every mute, every "less like this", every dismissed shelf and the
  exploration posterior at once — and the next play wrote the empty state back over the stored text,
  which made one damaged character permanent. Each field is now read on its own.

## The listening page

Upstream's statistics screen reads its own history table. Turtle's event log holds more: how much of
each song was heard, what was skipped and how soon, which surface a play came from, sessions, and
imported Spotify, Last.fm and ListenBrainz history. Two pages over the same listening would have
shown two sets of figures, so Shell's page replaces upstream's through one slot (hook #72, taking the
ledger to 86 of under 90) rather than sitting beside it. Both platforms' stats screens render the one
shared composable, so a single line covers the account menu on phones and the sidebar on desktop.

The figures come from `ListeningStats` in `turtle/engines/events`, a fold rather than a query: the
bridge reads the log a page at a time (`SqlitePlayEventStore.playsAfter`, a keyset cursor on
`(started_at_ms, id)` because imported history carries many plays at the same instant) and feeds
`ListeningStatsBuilder`. A hundred thousand imported plays therefore never sit in memory at once, and
the store's mutex — the one the play in progress is written through — is taken per page rather than
for the whole read. Measured on the JVM against a 100,000-play database: the whole-history read is
about 900 ms in 50 pages of 2,000, so roughly 18 ms of held lock at a time, off the main thread, with
`yield()` between pages. Each period's summary is kept for five minutes; nothing is computed or
watched while the page is closed.

One query does look at the whole log: the new-artist count groups it by artist to find each one's
first play. Migration 8 adds `idx_play_event_artist_heard (artist_key, ms_played, started_at_ms)` so
that is an index scan — about 10 ms on the same 100,000-play database, against roughly 300 ms before
the index. Both numbers are from a scratch timing run, not a test: the suite pins no timings.

Four decisions are worth recording, because each could reasonably have gone the other way:

- **Stored rows are read as they are, not through the taste lens.** Resetting what the
  recommendations learn must not rewrite what the listener actually played.
- **Skip and finish rates count only plays this device labelled under the current revision**
  (`labelVersion`), and are hidden below twenty of them. Plays from before label versioning carry the
  false-skip mislabel, and imports carry no end reason at all; including either would have published
  a wrong number rather than no number.
- **Songs are grouped by name-based identity, not by the stored key.** The same song is `yt:…` from
  this device and `spotify:…` or `meta:…` from an import, so grouping by the stored key would have
  split a favourite in two and ranked both halves low. The representative keeps a YouTube id where
  one exists, so the row stays playable; a song only imported history knows is listed and counted but
  has no play action, because nothing on the device can play it and guessing an artwork URL is not a
  substitute for knowing. A song the listener hid, a blocked artist and (with explicit hidden)
  an explicit song are listed and counted too, for the same reason, and are likewise unplayable —
  they must not arrive through Play or Shuffle.
- **Every count is of listens, not of starts.** A play counts when it reaches half a minute or half
  the song (`PlayEvent.isListen`), so whatever autoplay keeps serving and the listener keeps skipping
  cannot become their own top song. Listening time still includes the parts that were skipped,
  because that time was spent. The same rule is in the new-artist SQL: skipping past an unknown
  artist does not make them one the listener discovered.
- **A streak the period cannot see is not reported.** The fold only knows the days inside the window,
  so a 300-day streak would read as 28 under "Day streak" on the four-week period. When the streak
  runs back to the window's first day and there is older history, the tile is left out instead; All
  time always shows the real number.

Not carried over from upstream's page: sharing the summary as an image, and the song, artist and
album menus (those need an upstream menu callback the slot does not pass). The page was verified
headless — it renders, switches periods and plays its top list in `ShellListeningShotTest` — and has
not been seen on a phone or a desktop window.

## Known, not fixed

Each is evidenced and costs no upstream hook lines unless noted.

| What | Where | Why it matters |
| --- | --- | --- |
| A cancellation point inside `rankExternal`'s scoring loop, so the 1.5 s fail-open budget actually bounds CPU work. Moving the ranking off the UI thread (done) does not make a cooperative timeout interruptible | `turtle/engines/taste/.../TasteEngine.kt`, `Queue.kt` | The budget HOOKS.md promises is still not enforced |
| The timers still on bare clocks: a 1 Hz listening sampler and a 2 h shelf rebuild in the bridge, a 1 Hz spoken-word loop in Shell, 15 s save watchers. The listening sampler sits on the code the false-skip bug lived in, so it wants its own careful pass | `turtle/bridge/`, `turtle/ui/` | Battery and idle CPU |
| `LibrarySync` re-indexes the whole song table on every finished play, off a query the play-time write also triggers | `turtle/bridge/.../LibrarySync.kt` | Cost grows with listening history, not library size |
| Offline search offers songs that are not downloaded and cannot play | `turtle/bridge/.../LibrarySync.kt` | Upstream got this right; Shell's takeover regressed it |
| Songs YouTube mistypes as `PODCAST_EPISODE` are treated as spoken word end to end | `turtle/bridge/.../TurtleSpoken.kt` | 24% of India's weekly top 100 by an earlier count |
| Desktop Home falls back to upstream's placeholder and a bare "Home unavailable" | `desktopApp/.../HomeScreen.kt` | 2 upstream lines; exactly when the network fails |
| Turtle never builds a queue: seven engine generators have no production caller, and the gap is a `TrackMeta`-to-`SongItem` resolver, not the generators. The listening page now resolves its top songs that way (`SongCache`, then the play's own metadata), which is the narrow case; the generators still have no caller | `turtle/engines/taste/`, `turtle/bridge/` | Turtle can only reorder the page YouTube returned |
| About fifteen upstream capabilities are reachable by widening `HomeSlot`/`SearchSlot` — but a callback upstream *declares* is not always one its callers *pass*, and `selectQueueChip` and `removeQueueItems` are unimplemented on both shipping platforms | `shared/.../turtle/TurtleUiSlots.kt` | Check each call site before building UI on it |

## Waiting on the product owner

None of these is an engineering call, and none was decided here.

1. **What may leave the device.** `turtle.db` is absent from the in-app backup zip, so a reinstall
   wipes everything Turtle learned; at the same time `allowBackup="true"` with no exclusion sends the
   same history to Google's cloud backup. The answers interact: exclude from cloud backup, include in
   the in-app zip, ship a Turtle-owned export, or some combination. The XML excludes and the zip entry
   are upstream lines, against four remaining.
2. **Crash reports.** First run asks for consent and Shell then offers no way to switch them off
   (`HIDE_PRIVACY = setOf("sentry")`). Restoring the switch is one word; forcing it off needs upstream
   lines. Reports go to Metrolist's servers, not Turtle's.
3. **Localisation.** 532 Shell string keys exist in English only, behind a reachable picker offering
   57 languages, while upstream ships 58 locales. Either the keys move into the shared catalogue for
   Weblate, or English-only is accepted for 0.1.0.
4. **Data saver.** Nothing in the app adapts to a metered connection, and Turtle's own prefetch patches
   made that matter more. A data-saver setting that lowers quality and switches off whole-track
   prefetch while metered is bridge-and-Shell work with no hook cost — but it is a product choice
   whether it defaults on.
5. **The upstream defaults Turtle inherits**: song caching, loudness normalisation, update checks, and
   what a Speed Dial tap does. All settable from `TurtleDefaults` once decided.
