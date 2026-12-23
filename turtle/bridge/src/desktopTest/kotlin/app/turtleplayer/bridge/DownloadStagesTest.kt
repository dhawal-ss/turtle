package app.turtleplayer.bridge

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadStagesTest {
    private fun entry(id: String, state: String?) =
        """{"song":{"id":"$id","title":"T","artists":[]},${if (state == null) "" else "\"state\":\"$state\","}"enqueuedAt":1}"""

    @Test
    fun readsTheStateOfEverySongStillToCome() {
        val json = listOf(entry("a", null), entry("b", "RUNNING"), entry("c", "PAUSED"), entry("d", "FAILED"), entry("q", "QUEUED")).joinToString(",", "[", "]")
        assertEquals(
            mapOf("a" to DownloadStage.WAITING, "b" to DownloadStage.RUNNING, "c" to DownloadStage.PAUSED, "d" to DownloadStage.FAILED, "q" to DownloadStage.WAITING),
            DownloadStages.parse(json),
        )
    }

    @Test
    fun finishedCancelledAndUnknownStatesSayNothing() =
        assertEquals(emptyMap(), DownloadStages.parse("[${entry("a", "COMPLETED")},${entry("b", "CANCELLED")},${entry("c", "NEW_ONE")}]"))

    @Test
    fun anEmptyOrBrokenQueueIsNoQueue() {
        assertEquals(emptyMap(), DownloadStages.parse(""))
        assertEquals(emptyMap(), DownloadStages.parse("{not json"))
        assertEquals(emptyMap(), DownloadStages.parse("""{"song":1}"""))
        assertEquals(emptyMap(), DownloadStages.parse("""[1,{"song":"x"},{"state":"FAILED"}]"""))
    }
}
