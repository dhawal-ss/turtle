package app.turtleplayer.events

import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val DAY = ListeningWindow.DAY_MS
private const val NOW = 1_700_000_000_000L

/** Local day in UTC, which is what [LocalTimeResolver.fixedOffset] with no offset reports too. */
private val utcDay: (Long) -> Long = { it.floorDiv(DAY) }

private fun meta(
    key: TrackKey,
    title: String,
    artist: String,
    album: String? = null,
    youtubeId: String? = null,
) = TrackMeta(key, title, listOf(artist), album = album, durationMs = 200_000, youtubeId = youtubeId)

private fun play(
    track: TrackMeta,
    atMs: Long = NOW - DAY,
    msPlayed: Long = 180_000,
    session: String = "s1",
    position: Int = 0,
    endReason: EndReason = EndReason.COMPLETED,
    source: EventSource = EventSource.LOCAL,
    labelVersion: Int? = PlayEvent.LABEL_VERSION,
    surface: Surface = Surface.SHELF,
    replayed: Boolean = false,
    context: PlayContext? = null,
) = PlayEvent(
    track = track,
    sessionId = session,
    position = position,
    surface = surface,
    startReason = StartReason.TAPPED,
    endReason = endReason,
    startedAtMs = atMs,
    msPlayed = msPlayed,
    durationMs = track.durationMs,
    replayed = replayed,
    context = context,
    source = source,
    labelVersion = labelVersion,
)

private fun builder(window: ListeningWindow = ListeningWindow.FOUR_WEEKS, nowMs: Long = NOW, topLimit: Int = 50) =
    ListeningStatsBuilder(window, nowMs, utcDay, LocalTimeResolver.fixedOffset(), topLimit)

class ListeningStatsTest {
    @Test
    fun theSameSongFromThisDeviceAndFromAnImportIsOneTopSong() {
        // Imported history keys songs by name, this device by YouTube id: a split would rank both halves low.
        val local = meta(TrackKey.youtube("abc"), "Ivy", "Frank Ocean", youtubeId = "abc")
        val imported = meta(TrackKey.fromMeta("Frank Ocean", "Ivy"), "Ivy", "Frank Ocean")
        val other = meta(TrackKey.youtube("zzz"), "Nikes", "Frank Ocean", youtubeId = "zzz")
        val stats = builder()
            .add(List(2) { play(local, atMs = NOW - DAY) })
            .add(List(2) { play(imported, atMs = NOW - 2 * DAY, source = EventSource.SPOTIFY_IMPORT, labelVersion = null) })
            .add(List(3) { play(other, atMs = NOW - DAY) })
            .build()

        assertEquals(2, stats.tracks)
        val top = stats.topTracks.first()
        assertEquals("Ivy", top.track.title)
        assertEquals(4, top.listens)
        // The representative keeps a YouTube id, so the row stays playable.
        assertEquals("abc", top.track.youtubeId)
        assertEquals(1, stats.artists)
    }

    @Test
    fun aTopSongCarriesTheIdentityItsPlaysAreGroupedUnder() {
        // A delete by this identity has to reach both the yt: play and the imported one.
        val local = meta(TrackKey.youtube("abc"), "Ivy", "Frank Ocean", youtubeId = "abc")
        val imported = meta(TrackKey.fromMeta("Frank Ocean", "Ivy"), "Ivy", "Frank Ocean")
        val stats = builder()
            .add(listOf(play(local, atMs = NOW - DAY)))
            .add(listOf(play(imported, atMs = NOW - 2 * DAY, source = EventSource.SPOTIFY_IMPORT, labelVersion = null)))
            .build()

        val top = stats.topTracks.single()
        assertEquals(2, top.listens)
        assertEquals(listeningIdentity(local), top.identity)
        assertEquals(listeningIdentity(imported), top.identity)
        // And the stored keys grouped there, so a delete takes exactly those.
        assertEquals(setOf(local.key.value, imported.key.value), top.storedKeys)
    }

    @Test
    fun everyStoredPlayCountsAsMinutesAndOnlyRealListensAsPlays() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        val stats = builder()
            .add(listOf(play(song, msPlayed = 180_000), play(song, msPlayed = 5_000, endReason = EndReason.SKIPPED)))
            .build()

        assertEquals(2, stats.plays)
        assertEquals(1, stats.listens)
        assertEquals(185_000, stats.msPlayed)
    }

    @Test
    fun importedScrobblesWithNoEndReasonStillCountTowardTotals() {
        // ListenBrainz and Last.fm scrobbles arrive with no duration and no reason; dropping them
        // would empty the all-time totals of anyone who imported their history.
        val song = meta(TrackKey.fromMeta("Artist", "Scrobbled"), "Scrobbled", "Artist")
        val stats = builder(ListeningWindow.ALL)
            .add(
                List(5) {
                    play(
                        song.copy(durationMs = null),
                        atMs = NOW - 300 * DAY,
                        msPlayed = PlayEvent.LISTEN_MS,
                        endReason = EndReason.UNKNOWN,
                        source = EventSource.LISTENBRAINZ_IMPORT,
                        labelVersion = null,
                    )
                },
            ).build()

        assertEquals(5, stats.plays)
        assertEquals(5, stats.listens)
        assertEquals(0, stats.labelledPlays)
        // Nothing trustworthy to divide by, so no rate is claimed.
        assertNull(stats.skipRate)
        assertNull(stats.finishRate)
    }

    @Test
    fun endReasonRatesUseOnlyPlaysLabelledByTheCurrentTracker() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        val labelled = List(ListeningStats.MIN_LABELLED) { i ->
            play(song, msPlayed = 180_000, endReason = if (i < 5) EndReason.SKIPPED else EndReason.COMPLETED)
        }
        // Plays from before label versioning carry the old false-skip labelling: out of the denominator.
        val legacy = List(40) { play(song, endReason = EndReason.SKIPPED, labelVersion = null) }
        val stats = builder().add(labelled + legacy).build()

        assertEquals(ListeningStats.MIN_LABELLED, stats.labelledPlays)
        assertEquals(5, stats.skips)
        assertEquals(15, stats.finished)
        assertEquals(0.25f, stats.skipRate)
        assertEquals(0.75f, stats.finishRate)
    }

    @Test
    fun aStreakCountsBackFromTodayAcrossMidnightAndEndsAtAGap() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        // Just after local midnight today, late yesterday, and the day before; then a missed day.
        val plays = listOf(
            play(song, atMs = utcDay(NOW) * DAY + 600_000),
            play(song, atMs = utcDay(NOW) * DAY - 600_000),
            play(song, atMs = (utcDay(NOW) - 2) * DAY + 3_600_000),
            play(song, atMs = (utcDay(NOW) - 5) * DAY),
        )
        val stats = builder().add(plays).build()

        assertEquals(3, stats.streakDays)
        assertEquals(4, stats.daysListened)
    }

    @Test
    fun aStreakThatEndedYesterdayIsStillLiveAndOneThatEndedBeforeIsNot() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        val yesterday = builder().add(listOf(play(song, atMs = utcDay(NOW) * DAY - 600_000))).build()
        assertEquals(1, yesterday.streakDays)

        val older = builder().add(listOf(play(song, atMs = (utcDay(NOW) - 3) * DAY))).build()
        assertEquals(0, older.streakDays)
        assertEquals(1, older.daysListened)
    }


    @Test
    fun aSongSkippedAgainAndAgainDoesNotOutrankOneActuallyHeard() {
        // Whatever autoplay keeps serving and the listener keeps skipping is not a top song.
        val skipped = meta(TrackKey.youtube("skip"), "Skipped Over", "Pushed Artist", youtubeId = "skip")
        val heard = meta(TrackKey.youtube("heard"), "Really Heard", "Chosen Artist", youtubeId = "heard")
        val stats = builder()
            .add(List(10) { play(skipped, msPlayed = 5_000, endReason = EndReason.SKIPPED) })
            .add(List(3) { play(heard, msPlayed = 180_000) })
            .build()

        assertEquals(listOf("Really Heard"), stats.topTracks.map { it.track.title })
        assertEquals(3, stats.topTracks.single().listens)
        assertEquals(1, stats.tracks)
        assertEquals(1, stats.artists)
        assertEquals(13, stats.plays)
        assertEquals(3, stats.listens)
        // The time is still time spent: ten five-second starts plus three whole songs.
        assertEquals(10 * 5_000L + 3 * 180_000L, stats.msPlayed)
    }

    @Test
    fun aStreakThatFillsTheWindowIsNotReportedAsThatShort() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        val everyDay = (0 until 7).map { play(song, atMs = (utcDay(NOW) - it) * DAY + 3_600_000) }

        // A week's window cannot tell a seven-day streak from a seven-hundred-day one.
        val week = builder(ListeningWindow.WEEK).add(everyDay).build(historyBeforeWindow = true)
        assertEquals(7, week.streakDays)
        assertTrue(week.streakCapped)

        // With nothing stored before the window, seven days is the whole truth.
        val fresh = builder(ListeningWindow.WEEK).add(everyDay).build(historyBeforeWindow = false)
        assertTrue(!fresh.streakCapped)

        // And over all time there is no window to cap it.
        val all = builder(ListeningWindow.ALL).add(everyDay).build(historyBeforeWindow = true)
        assertEquals(7, all.streakDays)
        assertTrue(!all.streakCapped)
    }

    @Test
    fun playsOutsideTheWindowAreIgnoredSoAWiderReadIsSafe() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        val stats = builder(ListeningWindow.WEEK)
            .add(listOf(play(song, atMs = NOW - 2 * DAY), play(song, atMs = NOW - 30 * DAY)))
            .build()

        assertEquals(1, stats.plays)
        assertEquals(NOW - 2 * DAY, stats.firstPlayMs)
    }

    @Test
    fun allTimeReachesEveryStoredPlay() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        val stats = builder(ListeningWindow.ALL).add(listOf(play(song, atMs = 1_000))).build()
        assertEquals(1, stats.plays)
        assertEquals(0L, ListeningWindow.ALL.startMs(NOW))
    }

    @Test
    fun hoursComeFromTheRecordedContextAndFallBackToTheResolver() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        val atMs = utcDay(NOW) * DAY + 9 * 3_600_000 // 09:00 UTC
        val stats = builder()
            .add(
                listOf(
                    // Recorded in another zone: the context wins over the resolver.
                    play(song, atMs = atMs, context = PlayContext(hour = 2, weekday = 3)),
                    play(song, atMs = atMs),
                ),
            ).build()

        assertEquals(1, stats.byHour[2])
        assertEquals(1, stats.byHour[9])
        assertEquals(1, stats.byWeekday[2])
        assertEquals(24, stats.byHour.size)
        assertEquals(7, stats.byWeekday.size)
    }

    @Test
    fun repeatsCountSongsHeardAgainInTheSameSitting() {
        val a = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        val b = meta(TrackKey.youtube("b"), "B", "Artist", youtubeId = "b")
        val stats = builder()
            .add(
                listOf(
                    play(a, session = "s1", position = 0),
                    play(b, session = "s1", position = 1),
                    play(a, session = "s1", position = 2),
                    play(a, session = "s2", position = 0),
                ),
            ).build()

        assertEquals(1, stats.repeats)
    }

    @Test
    fun albumsAndSurfacesAreTalliedAndSessionLengthIsTheLongestSitting() {
        val a = meta(TrackKey.youtube("a"), "A", "Artist", album = "Record", youtubeId = "a")
        val b = meta(TrackKey.youtube("b"), "B", "Artist", album = "Record", youtubeId = "b")
        val c = meta(TrackKey.youtube("c"), "C", "Other", youtubeId = "c")
        val stats = builder()
            .add(
                listOf(
                    play(a, session = "long", msPlayed = 100_000, surface = Surface.ALBUM),
                    play(b, session = "long", msPlayed = 150_000, surface = Surface.ALBUM),
                    play(c, session = "short", msPlayed = 60_000, surface = Surface.RADIO),
                ),
            ).build()

        assertEquals(1, stats.albums)
        assertEquals(250_000, stats.longestSessionMs)
        assertEquals(Surface.ALBUM to 2, stats.bySurface.first())
    }

    @Test
    fun topListsAreCappedAndOrderedByPlaysThenListeningTime() {
        val plays = (1..5).flatMap { i ->
            val song = meta(TrackKey.youtube("s$i"), "Song $i", "Artist $i", youtubeId = "s$i")
            List(i) { play(song, msPlayed = 100_000L * i) }
        }
        val stats = builder(topLimit = 3).add(plays).build()

        assertEquals(3, stats.topTracks.size)
        assertEquals(listOf("Song 5", "Song 4", "Song 3"), stats.topTracks.map { it.track.title })
        assertEquals(3, stats.topArtists.size)
        assertEquals(5, stats.topArtists.first().listens)
        assertEquals(1, stats.topArtists.first().tracks)
    }

    @Test
    fun anEmptyWindowReportsNothingRatherThanZeroesThatLookLikeData() {
        val stats = builder().build()
        assertTrue(stats.isEmpty)
        assertEquals(0, stats.streakDays)
        assertTrue(!stats.streakCapped)
        assertNull(stats.firstPlayMs)
        assertNull(stats.newArtists)
        assertEquals(0L, stats.longestSessionMs)
    }

    private val utc = ListeningCalendar.fixedOffset()

    /** A builder over a calendar period in UTC, ending now at [NOW] (14 November 2023, 22:13 UTC). */
    private fun calendarBuilder(period: ListeningPeriod): ListeningStatsBuilder {
        val range = period.range(utc, NOW)
        return ListeningStatsBuilder(period, range.fromMs, range.untilMs, NOW, utcDay, LocalTimeResolver.fixedOffset())
    }

    @Test
    fun anExplicitRangeKeepsItsFirstMillisecondAndDropsItsEnd() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        val november = ListeningPeriod.Month(2023, 11)
        val range = november.range(utc, NOW)
        val stats =
            calendarBuilder(november)
                .add(listOf(play(song, atMs = range.fromMs), play(song, atMs = range.untilMs), play(song, atMs = range.fromMs - 1)))
                .build()

        assertEquals(1, stats.plays)
        assertEquals(range.fromMs, stats.firstPlayMs)
        assertEquals(november, stats.period)
        // The rolling constructor reports its window as a period too.
        assertEquals(ListeningPeriod.Rolling(ListeningWindow.WEEK), builder(ListeningWindow.WEEK).build().period)
    }

    @Test
    fun aPastMonthHasNoStreakAndThisMonthsStreakIsCappedOnlyWithEarlierHistory() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        val october = (1..31).map { play(song, atMs = utc.startOf(LocalDay(2023, 10, it)) + 3_600_000) }
        val past = calendarBuilder(ListeningPeriod.Month(2023, 10)).add(october).build(historyBeforeWindow = true)
        assertEquals(31, past.daysListened)
        assertEquals(0, past.streakDays)
        assertTrue(!past.streakCapped)

        // Every day from the 1st to today, the 14th.
        val november = (1..14).map { play(song, atMs = utc.startOf(LocalDay(2023, 11, it)) + 3_600_000) }
        val thisMonth = ListeningPeriod.Month(2023, 11)
        val capped = calendarBuilder(thisMonth).add(november).build(historyBeforeWindow = true)
        assertEquals(14, capped.streakDays)
        assertTrue(capped.streakCapped)

        val fresh = calendarBuilder(thisMonth).add(november).build(historyBeforeWindow = false)
        assertEquals(14, fresh.streakDays)
        assertTrue(!fresh.streakCapped)

        // A run that starts after the 1st is measured whole, earlier history or not.
        val late = calendarBuilder(thisMonth).add(november.drop(4)).build(historyBeforeWindow = true)
        assertEquals(10, late.streakDays)
        assertTrue(!late.streakCapped)
    }

    @Test
    fun anArtistsAndAnAlbumsSampleIdIsTheMostHeardKeyThatHasOne() {
        val imported = meta(TrackKey.fromMeta("Artist", "Imported"), "Imported", "Artist", album = "Record")
        val once = meta(TrackKey.youtube("once"), "Once", "Artist", album = "Record", youtubeId = "once")
        val often = meta(TrackKey.youtube("often"), "Often", "Artist", album = "Record", youtubeId = "often")
        val stats =
            builder()
                .add(List(5) { play(imported, source = EventSource.SPOTIFY_IMPORT, labelVersion = null) })
                .add(listOf(play(once)))
                .add(List(3) { play(often) })
                .build()

        assertEquals("often", stats.topArtists.single().sampleYoutubeId)
        assertEquals("often", stats.topAlbums.single().sampleYoutubeId)

        // Only imported plays: nothing to find a page by.
        val onlyImported = builder().add(listOf(play(imported, source = EventSource.SPOTIFY_IMPORT, labelVersion = null))).build()
        assertNull(onlyImported.topArtists.single().sampleYoutubeId)
    }

    @Test
    fun newArtistsIsWhateverTheBridgeCounted() {
        val song = meta(TrackKey.youtube("a"), "A", "Artist", youtubeId = "a")
        assertEquals(7, builder().add(listOf(play(song))).build(newArtists = 7).newArtists)
    }
}
