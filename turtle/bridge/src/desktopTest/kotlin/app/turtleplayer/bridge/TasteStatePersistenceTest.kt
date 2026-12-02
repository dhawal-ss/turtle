package app.turtleplayer.bridge

import app.turtleplayer.core.ArtistKey
import app.turtleplayer.events.InMemoryPlayEventStore
import app.turtleplayer.taste.InMemoryEmbeddingStore
import app.turtleplayer.taste.InMemoryTrackCatalog
import app.turtleplayer.taste.TasteEngine
import app.turtleplayer.taste.TasteState
import app.turtleplayer.taste.UserControls
import com.metrolist.shared.db.JdbcSQLiteDriver
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Saved taste state is never replaced by defaults just because it could not be read. */
class TasteStatePersistenceTest {
    private val stores = ArrayList<SqlitePlayEventStore>()

    @AfterTest
    fun close() = stores.forEach { runCatching { it.close() } }

    private fun store(): SqlitePlayEventStore {
        val file =
            File.createTempFile("taste-state", ".db").apply {
                delete()
                deleteOnExit()
            }
        return SqlitePlayEventStore(JdbcSQLiteDriver(), file.absolutePath).also(stores::add)
    }

    private fun engine(controls: UserControls = UserControls()) =
        TasteEngine(
            events = InMemoryPlayEventStore(),
            store = InMemoryEmbeddingStore(),
            catalog = InMemoryTrackCatalog(emptyList()),
            controls = controls,
        )

    @Test
    fun unreadableTasteStateIsKeptBeforeAnySave() =
        runTest {
            val db = store()
            db.setPref(PREF_TASTE_STATE, "garbage")
            val engine = engine()
            readTasteState(db, engine)
            writeTasteState(db, engine)
            // Before, the first play saved defaults over it and the listener's controls were gone for good.
            assertEquals("garbage", db.pref(PREF_TASTE_STATE_UNREADABLE))
            assertNotNull(TasteState.decode(assertNotNull(db.pref(PREF_TASTE_STATE))), "saves did not resume after the copy")
        }

    @Test
    fun aFailedReadHoldsEverySave() =
        runTest {
            val db = store()
            db.close()
            val engine = engine()
            // Neither throws: the read failure is logged, and the save is skipped rather than tried on
            // the closed connection, which would throw.
            readTasteState(db, engine)
            writeTasteState(db, engine)
        }

    @Test
    fun aReadableStateRoundTrips() =
        runTest {
            val db = store()
            val controls = UserControls(mutedArtists = setOf(ArtistKey("a")))
            writeTasteState(db, engine(controls))
            val restarted = engine()
            readTasteState(db, restarted)
            assertEquals(controls, restarted.listenerControls)
            assertNull(db.pref(PREF_TASTE_STATE_UNREADABLE))
        }
}
