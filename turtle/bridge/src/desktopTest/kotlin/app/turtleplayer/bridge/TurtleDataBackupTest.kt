package app.turtleplayer.bridge

import androidx.sqlite.SQLiteException
import androidx.sqlite.execSQL
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.events.EndReason
import app.turtleplayer.events.PlayContext
import app.turtleplayer.events.PlayEvent
import app.turtleplayer.events.StartReason
import app.turtleplayer.events.Surface
import app.turtleplayer.taste.CoListeningGraph
import app.turtleplayer.taste.TasteEngine
import com.metrolist.shared.api.searchSummaryOverride
import com.metrolist.shared.db.JdbcSQLiteDriver
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.getDatabaseBuilder
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.viewmodels.libraryContentSearchOverride
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Backing up and restoring turtle.db, and setting a damaged one aside (TurtleBackup.kt). */
class TurtleDataBackupTest {
    private val dir = Files.createTempDirectory("turtle-backup-test").toFile()
    private val path = File(dir, "turtle.db").absolutePath

    @AfterTest
    fun tearDown() {
        GlobalContext
            .getOrNull()
            ?.getOrNull<TurtleScope>()
            ?.scope
            ?.cancel()
        libraryContentSearchOverride = null
        searchSummaryOverride = null
        stopKoin()
        dir.deleteRecursively()
    }

    private fun store(
        at: String = path,
        files: TurtleDbFiles = platformDbFiles,
    ) = SqlitePlayEventStore(JdbcSQLiteDriver(), at, files, nowMs = { NOW }, zone = TimeZone.UTC)

    private fun event(id: String, at: Long) =
        PlayEvent(
            track = TrackMeta(TrackKey.youtube(id), "Title $id", listOf("Artist $id"), album = "Album", durationMs = 200_000),
            sessionId = "s1",
            position = 0,
            surface = Surface.AUTOPLAY,
            startReason = StartReason.AUTOPLAY,
            endReason = EndReason.COMPLETED,
            startedAtMs = at,
            msPlayed = 190_000,
            durationMs = 200_000,
            shuffle = null,
            context = PlayContext(21, 5),
        )

    private fun threePlays() = listOf(event("a", MARCH), event("b", MARCH + 60_000), event("c", MAY))

    /** One value from a raw connection to [file], the way another tool would read it. */
    private fun rawText(file: String, sql: String): String? =
        JdbcSQLiteDriver().open(file).let { c ->
            try {
                c.prepare(sql).use { if (it.step() && !it.isNull(0)) it.getText(0) else null }
            } finally {
                c.close()
            }
        }

    private fun raw(file: String, vararg sql: String) {
        val c = JdbcSQLiteDriver().open(file)
        try {
            sql.forEach { c.execSQL(it) }
        } finally {
            c.close()
        }
    }

    @Test
    fun aSnapshotHoldsThePlaysAndSettingsButNotThePlayInProgress() =
        runTest {
            val s = store()
            s.appendAll(threePlays())
            s.setPref(PREF_TASTE_STATE, "saved taste")
            s.save(event("open", MAY + 1_000))

            val snap = File(dir, "snap.db").absolutePath
            val made = s.snapshotTo(snap)

            assertEquals(3L, made.plays)
            val check = assertIs<TurtleBackupCheck.Ready>(s.inspectBackup(snap))
            assertEquals(3L, check.info.plays)
            assertEquals("2024-03-03", check.info.firstPlayDay)
            assertEquals("2024-05-10", check.info.lastPlayDay)
            assertEquals("2026-12-01", check.info.madeAtDay)
            assertEquals(SqlitePlayEventStore.SCHEMA_VERSION, check.info.schemaVersion)
            assertEquals("0", rawText(snap, "SELECT COUNT(*) FROM open_play"))
            assertEquals("saved taste", rawText(snap, "SELECT value FROM pref WHERE key = '$PREF_TASTE_STATE'"))
            // The live database still has its play in progress, and no backup stamp.
            assertTrue(s.take() != null)
            assertNull(s.summary().madeAtDay)
            s.close()
        }

    @Test
    fun aRestoreBringsBackTheBackupAndKeepsTheCurrentDataAside() =
        runTest {
            val s = store()
            s.appendAll(threePlays())
            s.setPref("discovery_dial", "0.9")
            s.snapshotTo(s.restoreScratchPath)
            s.appendAll(listOf(event("d", MAY + 1), event("e", MAY + 2)))
            s.setPref("discovery_dial", "0.1")
            assertIs<TurtleBackupCheck.Ready>(s.inspectBackup(s.restoreScratchPath))

            val restored = s.restoreFrom(s.restoreScratchPath)

            assertEquals(3L, restored.plays)
            assertEquals(3L, s.count())
            assertEquals("0.9", s.pref("discovery_dial"))
            assertFalse(File(s.restoreScratchPath).exists())
            val before = store(at = "$path.before-restore")
            assertEquals(5L, before.count())
            before.close()
            // The store keeps working on the restored file, in WAL mode again.
            s.append(event("f", MAY + 3))
            assertEquals(4L, s.count())
            assertEquals("wal", rawText(path, "PRAGMA journal_mode"))
            s.close()
        }

    @Test
    fun aBackupFromAnOlderSchemaIsMigratedOnRestore() =
        runTest {
            val s = store()
            s.appendAll(threePlays())
            s.snapshotTo(s.restoreScratchPath)
            // As an older Turtle wrote it: no label_version (v7) and no artist-heard index (v8).
            raw(
                s.restoreScratchPath,
                "DROP INDEX idx_play_event_artist_heard",
                "ALTER TABLE play_event DROP COLUMN label_version",
                "ALTER TABLE open_play DROP COLUMN label_version",
                "PRAGMA user_version = 6",
            )
            val check = assertIs<TurtleBackupCheck.Ready>(s.inspectBackup(s.restoreScratchPath))
            assertEquals(6, check.info.schemaVersion)

            val restored = s.restoreFrom(s.restoreScratchPath)

            assertEquals(8, restored.schemaVersion)
            assertEquals("8", rawText(path, "PRAGMA user_version"))
            assertEquals("label_version", rawText(path, "SELECT name FROM pragma_table_info('play_event') WHERE name = 'label_version'"))
            assertEquals(3, s.since(0).size)
            s.close()
        }

    @Test
    fun inspectingTellsAForeignFileANewerBackupAndADamagedOneApart() =
        runTest {
            val s = store()
            val randomBytes = File(dir, "random.db").apply { writeBytes(Random(7).nextBytes(8192)) }
            assertEquals(TurtleBackupCheck.NotTurtle, s.inspectBackup(randomBytes.absolutePath))

            val other = File(dir, "other.db").absolutePath
            raw(other, "CREATE TABLE notes (a TEXT)")
            assertEquals(TurtleBackupCheck.NotTurtle, s.inspectBackup(other))

            s.appendAll(threePlays())
            val newer = File(dir, "newer.db").absolutePath
            s.snapshotTo(newer)
            raw(newer, "PRAGMA user_version = 99")
            assertEquals(TurtleBackupCheck.TooNew(99), s.inspectBackup(newer))

            val damaged = File(dir, "damaged.db").absolutePath
            s.snapshotTo(damaged)
            RandomAccessFile(damaged, "rw").use { f ->
                // Page 2 is the root of the first table; the header (page 1) stays readable.
                f.seek(16)
                val pageSize = ((f.read() shl 8) or f.read()).let { if (it == 1) 65_536 else it }
                f.seek(pageSize.toLong())
                f.write(ByteArray(pageSize) { 0xA5.toByte() })
            }
            assertEquals(TurtleBackupCheck.Damaged, s.inspectBackup(damaged))
            s.close()
        }

    @Test
    fun aDamagedFileIsSetAsideAndAFreshOneOpened() =
        runTest {
            val junk = "not a database".encodeToByteArray()
            File(path).writeBytes(junk)

            val s = store()
            assertEquals(0L, s.count())

            val aside = File(dir, "turtle.db.damaged-20261201-120000")
            assertTrue(aside.exists(), "set aside: ${dir.list()?.toList()}")
            assertContentEquals(junk, aside.readBytes())
            assertEquals(TurtleDataSetAside("turtle.db.damaged-20261201-120000", "2026-12-01"), s.setAside())
            s.append(event("a", MAY))
            s.close()

            // The note stays across a restart until the listener dismisses it.
            val again = store()
            assertEquals(1L, again.count())
            assertEquals("turtle.db.damaged-20261201-120000", again.setAside()?.fileName)
            again.dismissSetAside()
            assertNull(again.setAside())
            again.close()
        }

    @Test
    fun aFileThatCannotBeOpenedIsNotSetAside() =
        runTest {
            File(dir, "plain").writeText("a file, not a folder")
            val s = store(at = File(dir, "plain/turtle.db").absolutePath)
            assertFailsWith<Exception> { s.count() }
            assertTrue(dir.walkTopDown().none { it.name.contains("damaged") })
        }

    @Test
    fun aRestoreThatFailsPutsTheCurrentDataBack() =
        runTest {
            val stuck =
                object : TurtleDbFiles by platformDbFiles {
                    override fun rename(from: String, to: String): Boolean = if (from.endsWith(".restoring") && to == path) false else platformDbFiles.rename(from, to)
                }
            val s = store(files = stuck)
            s.appendAll(threePlays())
            s.snapshotTo(s.restoreScratchPath)
            s.appendAll(listOf(event("d", MAY + 1), event("e", MAY + 2)))

            assertFailsWith<IllegalStateException> { s.restoreFrom(s.restoreScratchPath) }

            assertEquals(5L, s.count())
            assertTrue(File(path).exists())
            assertFalse(File("$path.before-restore").exists())
            s.close()
        }

    @Test
    fun onlyCorruptAndNotADatabaseCountAsDamage() {
        assertTrue(SQLiteException("Error code: 26, message: file is not a database").isTurtleDbDamage())
        assertTrue(SQLiteException("Error code: 11").isTurtleDbDamage())
        // An extended code (SQLITE_CORRUPT_INDEX) is still corruption.
        assertTrue(SQLiteException("Error code: 779, message: corrupt index").isTurtleDbDamage())
        assertFalse(SQLiteException("Error code: 13, message: database or disk is full").isTurtleDbDamage())
        assertFalse(SQLiteException("Error code: 14, message: unable to open database file").isTurtleDbDamage())
        assertTrue(RuntimeException("while saving", SQLiteException("Error code: 11, message: malformed")).isTurtleDbDamage())
        assertFalse(IllegalStateException("Error code: 26").isTurtleDbDamage())
    }

    @Test
    fun aBackupIsOfferedUnderTodaysName() {
        assertEquals("turtle-backup-2026-12-01.db", turtleBackupFileName(NOW, TimeZone.UTC))
    }

    // ---- The runtime ---------------------------------------------------------------------------

    private fun song(id: String, title: String, artist: String) =
        SongItem(id = id, title = title, thumbnail = null, artists = listOf(ArtistTiny(null, artist)), album = null, duration = 200)

    @Test
    fun restoringReloadsTheDialTheHiddenListAndTheCoListeningGraph() =
        runBlocking {
            val db =
                SqlitePlayEventStore(JdbcSQLiteDriver(), path).also {
                    // TurtleDefaults' keys, marked applied so a fresh database does not write the real desktop settings file.
                    it.setPref("default_keep_playing_on_task_clear_v1", "applied")
                    it.setPref("default_lyrics_paxsenix_off_v1", "applied")
                }
            hiddenEntriesState.value = emptyList()
            val koin =
                startKoin {
                    modules(
                        listOf(
                            module { single<MusicDatabase> { getDatabaseBuilder(File(dir, "metrolist.db")).build() } },
                            turtleModule,
                            module { single<SqlitePlayEventStore> { db } },
                        ),
                    )
                }.koin
            val runtime = koin.get<TurtleRuntime>()
            runtime.start()
            runtime.awaitStartupImport()
            val hiddenSong = song("n1", "Never Again", "Artist N")
            val key = hiddenSong.toTrackMeta().key
            fun isHidden() = hiddenEntriesState.value.any { it.kind == HiddenKind.SONG && it.key == key.value }

            // The backup: one song hidden, the dial at 0.2, no co-listening links.
            runtime.lessLikeThis(hiddenSong)
            runtime.setDiscoveryDial(0.2)
            db.snapshotTo(db.restoreScratchPath)

            // Since then: the song shown again, the dial moved, and links learned in memory.
            runtime.undoLessLikeThis(hiddenSong)
            runtime.setDiscoveryDial(0.8)
            discoveryDialState.value = 0.8
            withTimeout(30_000) { while (isHidden()) delay(20) }
            val graph = koin.get<CoListeningGraph>()
            graph.observeRadio(song("s1", "Seed", "Artist S").toTrackMeta(), listOf(song("o1", "Other", "Artist O").toTrackMeta()))
            assertTrue(graph.export().edges.isNotEmpty())
            assertIs<TurtleBackupCheck.Ready>(db.inspectBackup(db.restoreScratchPath))

            runtime.restoreTurtleData(db.restoreScratchPath)

            assertEquals(0.2, discoveryDialState.value)
            assertTrue(isHidden(), "the Hidden list is published again")
            assertTrue(key in koin.get<TasteEngine>().controls.lessLikeThisTracks)
            assertTrue(graph.export().edges.isEmpty(), "the graph from before the restore is gone")
            // The sync loop's next save writes the restored graph, never the old one.
            withTimeout(30_000) { koin.get<CoListeningSync>().rebuildNow() }
            assertTrue(db.loadCoListening().first.isEmpty())
            assertTrue(graph.export().edges.isEmpty())
        }

    private companion object {
        /** 1 Dec 2026, 12:00 UTC. */
        const val NOW = 1_796_126_400_000L

        /** 3 Mar 2024 and 10 May 2024, 10:00 UTC. */
        const val MARCH = 1_709_460_000_000L
        const val MAY = 1_715_335_200_000L
    }
}
