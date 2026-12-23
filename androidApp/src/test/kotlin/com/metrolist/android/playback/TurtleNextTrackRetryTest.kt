package com.metrolist.android.playback

import androidx.media3.common.Player
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.metrolist.shared.api.musicvideo.MusicVideoResolver
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.SleepTimerController
import com.metrolist.shared.playback.SleepTimerPlayer
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackNetworkState
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import com.metrolist.shared.youtube.playback.PlaybackResource
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

/** A next song that could not be fetched or opened gets one more try (HOOKS.md #17), and a crossfade waits for one that stalls (#97). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class TurtleNextTrackRetryTest {
    private val songs = listOf("now", "next", "later").map { SongItem(it, it, null, emptyList(), null) }
    private val position = MutableStateFlow(0L)
    private val playing = MutableStateFlow(true)
    private val instance = MutableStateFlow(1L)
    private val index = MutableStateFlow(0)
    private val fetches = mutableListOf<Pair<Long, String>>()
    private val failures = mutableListOf<(Throwable) -> Unit>()
    private var fetchWorks: (Int) -> Boolean = { true }
    private var prepareWorks: (Int) -> Boolean = { true }
    private var prepares = 0
    private var nextPlayed = 0L
    private var nextMoves = true
    private var volumes = 100f to 0f
    private var active: AndroidPlaybackPlayer.PlaybackPreloadToken? = null

    @Before
    fun setUp() {
        Settings.replaceSharedForTest(Settings(MapSettings()).apply { maxSongCacheSize = 0 })
        online(true)
    }

    @After
    fun tearDown() = online(true)

    @Test
    fun aMissedFetchIsTriedOnceMore() = playNow {
        fetchWorks = { it > 1 }
        run(4_000)
        assertEquals(1, fetches.size)
        assertNull(active)
        run(8_000)
        assertEquals(2, fetches.size)
        assertEquals("next", active?.queueSongId)
        run(30_000)
        assertEquals(2, fetches.size)
    }

    @Test
    fun aSongThatNeverComesIsNotAskedForAgainAndAgain() = playNow {
        fetchWorks = { false }
        run(60_000)
        assertEquals(2, fetches.size)
    }

    @Test
    fun aSongThatCannotBeOpenedIsTriedOnceMore() = playNow {
        prepareWorks = { it > 1 }
        run(12_000)
        assertEquals(2, prepares)
        assertEquals("next", active?.queueSongId)
    }

    @Test
    fun aPreparedSongThatBreaksLaterIsPreparedAgain() = playNow {
        run(4_000)
        assertEquals("next", active?.queueSongId)
        active = null
        failures.last()(IllegalStateException("stream gone"))
        run(12_000)
        assertEquals(2, prepares)
        assertEquals("next", active?.queueSongId)
    }

    @Test
    fun theSecondTryWaitsForTheConnectionAndForPlayback() = playNow {
        fetchWorks = { it > 1 }
        online(false)
        run(20_000)
        assertEquals(1, fetches.size)
        playing.value = false
        online(true)
        run(10_000)
        assertEquals(1, fetches.size)
        playing.value = true
        run(3_000)
        assertEquals(2, fetches.size)
        assertEquals("next", active?.queueSongId)
    }

    @Test
    fun theSecondTryIsDroppedOnceTheSongHasChanged() = playNow {
        fetchWorks = { it > 1 }
        run(4_000)
        instance.value = 2L
        index.value = 1
        position.value = 0L
        run(15_000)
        assertEquals(listOf("next", "later"), fetches.map { it.second })
        assertEquals("later", active?.queueSongId)
    }

    @Test
    fun aSongThatCameTheFirstTimeIsFetchedOnce() = playNow {
        run(40_000)
        assertEquals(1, fetches.size)
        assertEquals(1, prepares)
        assertTrue(fetches.single().first < 4_000)
    }

    @Test
    fun aCrossfadeHoldsWhileTheNextSongIsStuck() = playNow {
        crossfadeFrom(195_000L)
        run(1_000)
        nextMoves = false
        val held = volumes
        run(3_000)
        assertEquals(held.first, volumes.first, 3f)
        assertTrue("the playing song was faded out to $volumes", volumes.first > 80f)
        nextMoves = true
        run(1_000)
        assertTrue("the fade did not go on: $volumes", volumes.first < held.first - 5f)
    }

    @Test
    fun aCrossfadeIntoAPlayingSongIsUnchanged() = playNow {
        crossfadeFrom(195_000L)
        run(2_500)
        assertEquals(50f, volumes.first, 8f)
        run(2_000)
        assertTrue("still at $volumes", volumes.first < 10f)
    }

    /** Prepares the next song, then plays from just before its five-second crossfade. */
    private fun TestScope.crossfadeFrom(startMs: Long) {
        Settings.shared.crossfadeEnabled = true
        Settings.shared.crossfadeDuration = 5f
        run(4_000)
        assertEquals("next", active?.queueSongId)
        position.value = startMs - STEP_MS
        run(STEP_MS)
    }

    private fun playNow(body: suspend TestScope.() -> Unit) = runTest {
        val context = RuntimeEnvironment.getApplication()
        val database = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).setDriver(AndroidSQLiteDriver()).build()
        val player = player()
        val queue =
            AndroidQueueCoordinator(context, player, backgroundScope, MutableStateFlow(Player.REPEAT_MODE_OFF), MutableStateFlow(false), {}, {})
        val transitions =
            AndroidQueueTransitions(
                player = player,
                scope = backgroundScope,
                audioCacheManager = AudioCacheManager(context, database),
                musicVideoResolver = MusicVideoResolver(),
                queue = queue,
                fetchPlaybackResource = { song, _ ->
                    fetches += currentTime to song.id
                    if (fetchWorks(fetches.size)) resource(song.id) else null
                },
                onPreloadFailure = { _, _, _, _ -> },
                onAdvance = {},
                episodeResumePosition = { _, _ -> 0L },
            )
        queue.transitions = transitions
        transitions.observe(SleepTimerController(backgroundScope, stub(SleepTimerPlayer::class.java) { _, _ -> null }))
        try {
            body()
        } finally {
            database.close()
        }
    }

    /** Plays on in steps, with a moment of real time in each for the parts that run on the IO dispatcher. */
    private fun TestScope.run(ms: Long) {
        repeat((ms / STEP_MS).toInt()) {
            if (playing.value) position.value += STEP_MS
            if (playing.value && nextMoves && position.value > 195_000L) nextPlayed += STEP_MS
            advanceTimeBy(STEP_MS)
            Thread.sleep(2)
        }
    }

    private fun online(connected: Boolean) = PlaybackNetworkStateStore.publish(PlaybackNetworkState("test", connected))

    private fun resource(id: String) = PlaybackResource(id, "http://127.0.0.1:9/$id", emptyMap(), null, null)

    private fun player(): AndroidPlaybackPlayer {
        val queue = MutableStateFlow(songs)
        var generation = 0L
        return stub(AndroidPlaybackPlayer::class.java) { name, args ->
            when (name) {
                "getCurrentPosition" -> position
                "getCurrentMediaItemIndex" -> index
                "getSongQueue" -> queue
                "isPlaying" -> playing
                "getWantsPlaybackState" -> playing
                "getDuration" -> MutableStateFlow(200_000L)
                "getCurrentSong" -> MutableStateFlow(songs[index.value])
                "getCurrentPlaybackResource" -> MutableStateFlow(resource(songs[index.value].id))
                "getPlaybackStateFlow" -> MutableStateFlow(Player.STATE_READY)
                "getPlaybackInstanceId" -> instance
                "getCurrentPlaybackInstanceId" -> instance.value
                "isPreloadedPlaybackActive" -> args[0] == active
                "cancelNext" -> active = null
                "startNextPlayback", "isNextPlaybackRendering" -> true
                "getNextPlaybackPositionMs" -> nextPlayed
                "getRealtimePositionMs" -> position.value
                "setCrossfadeVolumes" -> volumes = (args[0] as Float) to (args[1] as Float)
                "prepareNextTrack" -> {
                    @Suppress("UNCHECKED_CAST")
                    val onFailure = args.last { it is Function1<*, *> && it !is kotlin.coroutines.Continuation<*> } as (Throwable) -> Unit
                    failures += onFailure
                    prepares++
                    if (prepareWorks(prepares)) {
                        AndroidPlaybackPlayer.PlaybackPreloadToken(++generation, generation, args[4] as String, args[4] as String).also { active = it }
                    } else {
                        onFailure(IllegalStateException("cannot open"))
                        null
                    }
                }
                else -> null
            }
        }
    }

    private fun <T> stub(
        type: Class<T>,
        answer: (String, Array<Any?>) -> Any?,
    ): T =
        type.cast(
            Proxy.newProxyInstance(
                type.classLoader,
                arrayOf(type),
                InvocationHandler { _, method, args ->
                    val value = answer(method.name, args ?: emptyArray())
                    when {
                        value != null && value != Unit -> value
                        method.returnType == Boolean::class.javaPrimitiveType -> false
                        method.returnType == Long::class.javaPrimitiveType -> 0L
                        method.returnType == Int::class.javaPrimitiveType -> 0
                        method.returnType == Float::class.javaPrimitiveType -> 1f
                        else -> null
                    }
                },
            ),
        )!!

    private companion object {
        const val STEP_MS = 100L
    }
}
