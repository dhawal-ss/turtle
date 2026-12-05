package app.turtleplayer.ui.screens

import kotlin.test.Test
import kotlin.test.assertEquals

/** The size Settings > Privacy shows for the playback diagnostics log. */
class DriveLogSizeTest {
    @Test
    fun noBytesIsEmpty() {
        assertEquals(DriveLogSize.Empty, driveLogSize(0))
        assertEquals(DriveLogSize.Empty, driveLogSize(-1))
    }

    @Test
    fun aSmallLogIsNeverZeroKilobytes() {
        assertEquals(DriveLogSize.Kilobytes(1), driveLogSize(1))
        assertEquals(DriveLogSize.Kilobytes(1), driveLogSize(1_000))
        assertEquals(DriveLogSize.Kilobytes(2), driveLogSize(1_001))
    }

    @Test
    fun kilobytesStopAt999ThenMegabytesBegin() {
        assertEquals(DriveLogSize.Kilobytes(999), driveLogSize(999_000))
        assertEquals(DriveLogSize.Megabytes(1, 0), driveLogSize(999_001))
        assertEquals(DriveLogSize.Megabytes(1, 0), driveLogSize(1_000_000))
    }

    @Test
    fun megabytesRoundToTheNearestTenth() {
        assertEquals(DriveLogSize.Megabytes(1, 4), driveLogSize(1_449_999))
        assertEquals(DriveLogSize.Megabytes(1, 5), driveLogSize(1_450_000))
        assertEquals(DriveLogSize.Megabytes(6, 0), driveLogSize(6_000_000))
    }
}
