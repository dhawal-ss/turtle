package app.turtleplayer.bridge

import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.search.LocalLibrary
import app.turtleplayer.search.LocalSource
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SearchSummary
import com.metrolist.shared.model.SearchSummaryPage
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurtleSearchTest {
    private fun song(id: String, title: String, artist: String, type: String? = null) =
        SongItem(id = id, title = title, thumbnail = null, artists = listOf(ArtistTiny(null, artist)), album = null, duration = 300, musicVideoType = type)

    private val karaoke = song("k1", "Bohemian Rhapsody (Karaoke Version)", "Sing King")
    private val official = song("q1", "Bohemian Rhapsody", "Queen", type = "MUSIC_VIDEO_TYPE_ATV")
    private val live = song("q2", "Bohemian Rhapsody (Live Aid 1985)", "Queen")
    private val queen = ArtistItem(id = "UCqueen", title = "Queen", thumbnail = null)
    private val videos = SearchSummary("Videos", listOf(song("v9", "Bohemian Rhapsody reaction", "Some Channel")))

    // Upstream's order is deliberately unhelpful: karaoke on top, official buried.
    private val page = SearchSummaryPage(
        listOf(
            SearchSummary("", listOf(karaoke), isTopResult = true),
            SearchSummary("Songs", listOf(live, official)),
            SearchSummary("Artists", listOf(queen)),
            videos,
        ),
    )

    @Test
    fun savedRecordingWinsInsideAnUploadGroupButNeverOverridesLiveOrBlocks() = runBlocking {
        val saved = song("saved", "Bohemian Rhapsody", "Queen")
        val library = LocalLibrary().apply { upsert(saved.toTrackMeta()) }
        val cache = SongCache().apply { replaceLibrary(listOf(saved)) }
        var hide = false
        val search = TurtleSearch(library, InMemoryPlayEventStore(), cache) { items -> items.filterNot { hide && it.id == saved.id } }
        suspend fun firstId(q: String) = search.rerank(q, page)?.summaries?.first()?.items?.first()?.id
        assertEquals(saved.id, firstId("bohemian rhapsody"))
        assertEquals(live.id, firstId("bohemian rhapsody live"))
        hide = true
        assertEquals(official.id, firstId("bohemian rhapsody"))
    }

    @Test
    fun offlineAndBlockedFiltersPrecedeCutoffs() = runBlocking {
        val songs = List(120) { song("song$it", "Silver $it", "Band $it") }
        val library = LocalLibrary().apply { upsertAll(songs.map { it.toTrackMeta() }) }
        val cache = SongCache().apply { replaceLibrary(songs) }
        val search = TurtleSearch(library, InMemoryPlayEventStore(), cache, blocked = { it })
        for (id in listOf("song3", "song119")) {
            val page = assertNotNull(search.local("silver", setOf(id), typing = true))
            assertEquals(listOf(id), page.summaries.flatMap { it.items }.map { it.id })
        }
        val filtered = TurtleSearch(library, InMemoryPlayEventStore(), cache, blocked = { items -> items.filter { it.id == "song119" } })
        assertEquals("song119", filtered.local("silver")?.summaries?.first()?.items?.first()?.id)
    }

    @Test
    fun desktopQueueEditsCheckLockRefusalReplacementAndDuplicateOccurrences() {
        val queue = com.metrolist.shared.playback.MusicQueue()
        val songs = List(501) { song("id" + (it % 5), "Same", "Band") }
        queue.setQueue(songs)
        var locked = true
        var refused = false
        var calls = 0
        val edits = com.metrolist.shared.turtle.DesktopQueueEdits(
            queue, { locked },
            { ids, _ ->
                calls++
                if (refused) null else queue.removeAt(ids)
            },
            { queue.restore(it) },
        )
        val upcoming = (1..500).toSet()
        assertEquals(null, edits.apply(songs, upcoming))
        assertEquals(0, calls)
        assertEquals(null, edits.apply(songs.drop(1), setOf(1)), "chosen from another queue")
        locked = false
        refused = true
        assertEquals(null, edits.apply(songs, upcoming))
        refused = false
        val undo = assertNotNull(edits.apply(songs, upcoming))
        assertEquals(2, calls)
        assertEquals(1, queue.items.value.size)
        undo()
        undo()
        assertEquals(songs, queue.items.value)
        val stale = assertNotNull(edits.apply(songs, upcoming))
        queue.setQueue(songs.take(1))
        stale()
        assertEquals(1, queue.items.value.size)
    }

    /** Autoplay tops the queue up right after a Clear; Undo must still bring the cleared songs back, in place. */
    @Test
    fun queueUndoSurvivesAutoplayRefillAndASkip() {
        for (size in listOf(30, 500, 5_000)) {
            val queue = com.metrolist.shared.playback.MusicQueue()
            val songs = List(size + 1) { song("id" + (it % 7), "Same", "Band") }
            queue.setQueue(songs)
            val edits = com.metrolist.shared.turtle.DesktopQueueEdits(queue, { false }, { ids, _ -> queue.removeAt(ids) }, queue::restore)
            val undo = assertNotNull(edits.apply(songs, (1..size).toSet()))
            val refill = List(3) { song("radio$it", "Radio $it", "Station") }
            queue.appendPage(refill)
            undo()
            assertEquals(songs + refill, queue.items.value)
            assertEquals(0, queue.currentIndex.value)

            val undoAfterSkip = assertNotNull(edits.apply(songs + refill, (1..size).toSet()))
            queue.skipTo(1)
            undoAfterSkip()
            assertEquals(songs + refill, queue.items.value)
            assertEquals("radio0", queue.currentItem()?.id, "the song now playing keeps playing")
        }
    }

    /** With a connected device the removal reaches the queue only after the call returned. */
    @Test
    fun queueUndoWorksWhenTheRemovalIsAppliedLater() {
        val queue = com.metrolist.shared.playback.MusicQueue()
        val songs = List(4) { song("id$it", "Song $it", "Band") }
        queue.setQueue(songs)
        val removal = com.metrolist.shared.playback.MusicQueue().apply { setQueue(songs) }.removeAt(setOf(1, 2))
        val restored = mutableListOf<Any>()
        val edits = com.metrolist.shared.turtle.DesktopQueueEdits(queue, { false }, { _, _ -> removal }, { restored += it })
        val undo = assertNotNull(edits.apply(songs, setOf(1, 2)))
        queue.removeAt(setOf(1, 2))
        undo()
        undo()
        assertEquals(listOf<Any>(assertNotNull(removal)), restored)
    }

    /** Artists named like the query fill the ranked page; the one song that plays offline must still be found. */
    @Test
    fun offlineSearchFindsTheOnlyPlayableSongBehindManyMatchingArtists() = runBlocking {
        val songs = List(300) { song("song$it", "Track $it", "Silver $it") } + song("only", "A Long Way Past The Silver Harbour Lights", "Other Band")
        val library = LocalLibrary().apply { upsertAll(songs.map { it.toTrackMeta() }) }
        val cache = SongCache().apply { replaceLibrary(songs) }
        val search = TurtleSearch(library, InMemoryPlayEventStore(), cache, blocked = { it })
        val page = assertNotNull(search.local("silver", setOf("only"), typing = true))
        assertEquals(listOf("only"), page.summaries.flatMap { it.items }.map { it.id })
    }

    private fun search(library: LocalLibrary = LocalLibrary()) = TurtleSearch(library, InMemoryPlayEventStore(), SongCache())

    @Test
    fun whatTheListenerBlockedStaysOutOfEveryResultSection() = runBlocking {
        // Search was the one Turtle surface that applied no content blocks, so a hidden song, a blocked
        // artist or an explicit song came back on the first paint of every search.
        val hidden = setOf("q1", "UCqueen", "v9")
        val turtle = TurtleSearch(LocalLibrary(), InMemoryPlayEventStore(), SongCache(), blocked = { items -> items.filterNot { it.id in hidden } })
        val result = assertNotNull(turtle.rerank("bohemian rhapsody", page))
        val ids = result.summaries.flatMap { it.items }.map { it.id }
        assertTrue(hidden.none { it in ids }, "a blocked item came back: $ids")
        // What is left still ranks: the live version takes the top spot the official upload would have had.
        assertEquals("q2", result.summaries.first().items.single().id)
        // A section emptied by the block list is dropped rather than drawn bare.
        assertTrue(result.summaries.none { it.title == "Videos" }, "an emptied section was kept")
        assertTrue(result.summaries.none { it.title == "Artists" })
    }

    @Test
    fun blocksAlsoCoverTheLocalStageAndFailOpen() = runBlocking {
        val library = LocalLibrary()
        val mine = song("lib1", "Under Pressure", "Queen")
        library.upsert(mine.toTrackMeta(), setOf(LocalSource.LIBRARY))
        val cache = SongCache().apply { replaceLibrary(listOf(mine)) }

        // The local stage takes its songs from the library index and the cache, not from upstream's page,
        // so filtering only the input would have missed them.
        val blockedLocal = TurtleSearch(library, InMemoryPlayEventStore(), cache, blocked = { items -> items.filterNot { it.id == "lib1" } })
        // An empty page, deliberately, and not null: null means "use upstream's page", which on the
        // online path would put the blocked songs straight back on screen.
        val empty = assertNotNull(blockedLocal.rerank("under pressure", SearchSummaryPage(emptyList())))
        assertTrue(empty.summaries.flatMap { it.items }.isEmpty(), "a blocked library song came back: $empty")
        val onlineAllBlocked = TurtleSearch(library, InMemoryPlayEventStore(), cache, blocked = { emptyList() })
        val nothing = assertNotNull(onlineAllBlocked.rerank("bohemian rhapsody", page), "search fell back to the unfiltered page")
        assertTrue(nothing.summaries.flatMap { it.items }.isEmpty(), "unfiltered results came back: $nothing")
        assertEquals("bohemian rhapsody", SearchBlocks.emptied.value, "Search is not told that blocks emptied this page")
        search().rerank("bohemian rhapsody", page)
        assertEquals(null, SearchBlocks.emptied.value)

        // Block lists failing leaves the results as they are, as everywhere else Turtle applies them.
        val broken = TurtleSearch(library, InMemoryPlayEventStore(), cache, blocked = { error("settings not ready") })
        val open = assertNotNull(broken.rerank("under pressure", SearchSummaryPage(emptyList())))
        assertEquals("lib1", open.summaries.first().items.single().id)
    }

    @Test
    fun officialSongBecomesTopResultAndOtherSectionsPassThrough() = runBlocking {
        val result = assertNotNull(search().rerank("bohemian rhapsody", page))
        val top = result.summaries.first()
        assertTrue(top.isTopResult)
        assertEquals("q1", top.items.single().id, "official upload should beat karaoke and live versions")
        val songs = result.summaries.first { it.title == "Songs" }.items.map { it.id }
        assertTrue(songs.indexOf("q2") < songs.indexOf("k1"), "karaoke ranks below other versions: $songs")
        assertEquals(videos, result.summaries.last(), "sections we do not rank are kept as they are")
    }

    @Test
    fun typoFindsLibrarySongAndArtistQueryTopsWithArtist() = runBlocking {
        val library = LocalLibrary()
        val mine = song("lib1", "Under Pressure", "Queen")
        library.upsert(mine.toTrackMeta(), setOf(LocalSource.LIBRARY))
        val cache = SongCache().apply { replaceLibrary(listOf(mine)) }
        val turtle = TurtleSearch(library, InMemoryPlayEventStore(), cache)

        val typo = assertNotNull(turtle.rerank("undr presure", SearchSummaryPage(emptyList())))
        assertEquals("lib1", typo.summaries.first().items.single().id, "library song found despite typos, with no online results")

        val artist = assertNotNull(turtle.rerank("queen", page))
        assertEquals("UCqueen", artist.summaries.first().items.single().id)
    }

    @Test
    fun artistNameQueryTopsWithArtistOnARealisticPage() = runBlocking {
        val ts = ArtistItem(id = "UCts", title = "Taylor Swift", thumbnail = null)
        val atv = "MUSIC_VIDEO_TYPE_ATV"
        val tsPage = SearchSummaryPage(
            listOf(
                SearchSummary("", listOf(ts), isTopResult = true),
                SearchSummary(
                    "Songs",
                    listOf(
                        song("s1", "Patient Zero", "Taylor Swift", atv),
                        song("s2", "Taylor Swift - You Belong With Me (Taylor's Version) (Music Video 4K)", "Swift Leaks Backup"),
                        song("s3", "Look What You Made Me Do", "Taylor Swift", atv),
                        song("s4", "Jump Then Fall (Taylor’s Version)", "Taylor Swift", atv),
                    ),
                ),
                SearchSummary(
                    "Artists",
                    listOf(ts, ArtistItem(id = "UCsc", title = "Sabrina Carpenter", thumbnail = null), ArtistItem(id = "UCed", title = "Ed Sheeran", thumbnail = null)),
                ),
            ),
        )
        // From a phone library: "swift", read as a typo of the artist being typed, once made this "taylor" by SwitchOTR.
        val library = LocalLibrary().apply { upsert(song("lib-so", "Hunnid", "SwitchOTR").toTrackMeta(), setOf(LocalSource.LIBRARY)) }
        val result = assertNotNull(search(library).rerank("taylor swift", tsPage))
        assertEquals("UCts", result.summaries.first().items.single().id, "artist first: ${result.summaries.first().items}")
    }

    // ---- Title collisions (the Windows walkthrough: "lofi loft" and "lofi lof") -------------------

    private val lofiLoft = PlaylistItem(id = "VLlofiloft", title = "Lofi Loft", thumbnail = null, author = "Lofi Records")
    private val sameNameArtist = ArtistItem(id = "UClofiloft", title = "Lofi Loft", thumbnail = null)

    /** YouTube's page for the playlist's name: the playlist on top, a same-name artist and a few songs below. */
    private fun lofiPage(top: com.metrolist.shared.model.YTItem = lofiLoft) =
        SearchSummaryPage(
            listOf(
                SearchSummary("", listOf(top), isTopResult = true),
                SearchSummary("Songs", listOf(song("lf1", "Lofi Loft Sessions", "Chill Beats"), song("lf2", "Rainy Loft", "Lofi Loft"))),
                SearchSummary("Artists", listOf(sameNameArtist)),
                SearchSummary("Community playlists", listOf(PlaylistItem(id = "VLother", title = "Lofi Loft vibes", thumbnail = null))),
            ),
        )

    @Test
    fun rerankKeepsAnExactTitlePlaylistTopOverASameNameArtist() = runBlocking {
        val result = assertNotNull(search().rerank("lofi loft", lofiPage()))
        val top = result.summaries.first()
        assertTrue(top.isTopResult)
        assertEquals("VLlofiloft", top.items.single().id, "the playlist that was typed stays on top: ${top.items}")
        // The same-name artist is still found, just not above the playlist.
        assertEquals(listOf("UClofiloft"), result.summaries.first { it.title == "Artists" }.items.map { it.id })
        assertTrue(result.summaries.any { it.title == "Community playlists" }, "sections we do not rank pass through")
    }

    @Test
    fun aTypoOfThePlaylistTitleKeepsItOnTopToo() = runBlocking {
        val result = assertNotNull(search().rerank("lofi lof", lofiPage()))
        assertEquals("VLlofiloft", result.summaries.first().items.single().id, "top: ${result.summaries.first().items}")
    }

    @Test
    fun anUpstreamPlaylistTopThatIsNotTheQueryLeavesOurTop() = runBlocking {
        // A playlist on top whose title is not what was typed: our engine's pick stands.
        val other = PlaylistItem(id = "VLchill", title = "Chill Evening Mix", thumbnail = null)
        val result = assertNotNull(search().rerank("lofi loft", lofiPage(top = other)))
        assertTrue(result.summaries.first().items.single().id != "VLchill", "top: ${result.summaries.first().items}")
    }

    @Test
    fun localStageFindsLibrarySongsBeforeTheNetwork() = runBlocking {
        val library = LocalLibrary()
        val mine = song("lib1", "Under Pressure", "Queen")
        library.upsert(mine.toTrackMeta(), setOf(LocalSource.LIBRARY))
        val cache = SongCache().apply { replaceLibrary(listOf(mine)) }
        val turtle = TurtleSearch(library, InMemoryPlayEventStore(), cache)
        val local = assertNotNull(turtle.local("undr presure"))
        assertEquals("lib1", local.summaries.first().items.single().id)
        assertTrue(local.summaries.first().isTopResult)
        assertNull(turtle.local("zzzz qqqq"), "nothing in the library matches")
    }

    @Test
    fun offlineLocalStageKeepsOnlyPlayableSongs() = runBlocking {
        // Offline, the library index still holds every song the listener ever browsed or queued; only
        // downloaded, cached or local ones can play.
        val library = LocalLibrary()
        val studio = song("lib1", "Under Pressure", "Queen")
        val live = song("lib2", "Under Pressure (Live)", "Queen")
        listOf(studio, live).forEach { library.upsert(it.toTrackMeta(), setOf(LocalSource.LIBRARY)) }
        val cache = SongCache().apply { replaceLibrary(listOf(studio, live)) }
        val turtle = TurtleSearch(library, InMemoryPlayEventStore(), cache)

        val offline = assertNotNull(turtle.local("under pressure", playable = setOf("lib2")))
        val ids = offline.summaries.flatMap { it.items }.map { it.id }
        assertTrue(ids.isNotEmpty() && ids.all { it == "lib2" }, "a song that cannot play offline came back: $ids")
        // The engine's top (the studio take) cannot play, so the best one that can takes the top spot.
        assertTrue(offline.summaries.first().isTopResult)
        assertEquals("lib2", offline.summaries.first().items.single().id)

        // Nothing playable: null, so Search falls back to upstream's own offline page.
        assertNull(turtle.local("under pressure", playable = emptySet()))
        // Online, nothing is filtered.
        val online = assertNotNull(turtle.local("under pressure")).summaries.flatMap { it.items }.map { it.id }
        assertEquals(setOf("lib1", "lib2"), online.toSet())
    }

    @Test
    fun localizedSectionsAreReplacedNotDuplicated() = runBlocking {
        // Content language Spanish: YouTube titles its shelves "Canciones" and "Artistas", which no English
        // title match catches, so they once passed through beside our own Songs and Artists.
        val clip = song("v8", "Reacción en directo", "Some Channel", type = "MUSIC_VIDEO_TYPE_UGC")
        val videos = SearchSummary("Vídeos", listOf(clip))
        val playlists = SearchSummary("Listas de la comunidad", listOf(PlaylistItem(id = "VLbr", title = "Queen hits", thumbnail = null)))
        val spanish = SearchSummaryPage(
            listOf(
                SearchSummary("", listOf(karaoke), isTopResult = true),
                SearchSummary("Canciones", listOf(live, official)),
                SearchSummary("Artistas", listOf(queen)),
                videos,
                playlists,
            ),
        )
        val result = assertNotNull(search().rerank("bohemian rhapsody", spanish))
        val ids = result.summaries.flatMap { it.items }.map { it.id }
        for (id in listOf("k1", "q1", "q2", "UCqueen")) assertEquals(1, ids.count { it == id }, "$id shown more than once: ${result.summaries}")
        assertTrue(result.summaries.none { it.title == "Canciones" || it.title == "Artistas" }, "a localized duplicate section was kept")
        assertTrue(result.summaries.any { it.title == "Songs" })
        // Video and playlist shelves are not ours to replace.
        assertTrue(videos in result.summaries, "the videos shelf was dropped")
        assertTrue(playlists in result.summaries, "the playlists shelf was dropped")
    }

    @Test
    fun moodPhraseOffersAMixOnlyForMoodQueries() = runBlocking {
        val turtle = search()
        assertEquals("rainy sunday jazz", turtle.moodPhrase("  rainy sunday jazz "))
        assertNotNull(turtle.moodPhrase("gym hype"))
        assertNull(turtle.moodPhrase("coldplay"))
        assertNull(turtle.moodPhrase("   "))
        // A library artist named like a mood stays an artist.
        val library = LocalLibrary()
        library.upsert(song("ch1", "Low Tide", "Chill").toTrackMeta(), setOf(LocalSource.LIBRARY))
        assertNotNull(search().moodPhrase("chill"))
        assertNull(search(library).moodPhrase("chill"))
    }
}
