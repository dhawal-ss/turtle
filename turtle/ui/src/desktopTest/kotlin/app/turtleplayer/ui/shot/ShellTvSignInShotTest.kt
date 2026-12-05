@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.turtleplayer.ui.shot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import app.turtleplayer.bridge.QrCode
import app.turtleplayer.bridge.TvPairingLink
import app.turtleplayer.bridge.TvSendResult
import app.turtleplayer.bridge.TvSignInState
import app.turtleplayer.ui.screens.PhoneTvSignIn
import app.turtleplayer.ui.screens.TvSignInBody
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellTheme
import com.metrolist.shared.ui.LocalIsTv
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Signing a TV in from a phone, as each side draws it: the TV's page with its code, and the phone's
 * confirm screen. The session itself is covered in the bridge (TvPairingTest); here it is what the
 * owner reads and presses, and that the code on screen is the symbol module for module.
 */
class ShellTvSignInShotTest {
    @BeforeTest
    fun reset() = resetShellState()

    @AfterTest
    fun cleanUp() = resetShellState()

    private val url = "http://192.168.1.20:41873/#00112233445566778899aabbccddeeff"
    private val qr = assertNotNull(QrCode.encode(url))
    private val waiting = TvSignInState.Waiting(url, "192.168.1.20:41873", "4116", qr)
    private val link = TvPairingLink("192.168.1.20", 41873, ByteArray(16) { it.toByte() })

    @Composable
    private fun Tv(state: TvSignInState, onRemote: () -> Unit = {}, onAgain: () -> Unit = {}) {
        CompositionLocalProvider(LocalIsTv provides true) {
            ShellTheme {
                Box(Modifier.fillMaxSize().background(Shell.colors.ground).padding(28.dp), contentAlignment = Alignment.CenterStart) {
                    TvSignInBody(state, onRemote, onAgain)
                }
            }
        }
    }

    @Test
    fun theTvShowsTheCodeTheStepsAndTheNumber() = shellShots(868.dp, 540.dp) {
        var remote = 0
        render { Tv(waiting, onRemote = { remote++ }) }
        text("Scan to sign in").assertIsDisplayed()
        text("41 16").assertIsDisplayed()
        text("This TV is at 192.168.1.20:41873").assertIsDisplayed()
        val shot = shot("tv-signin-waiting")

        // The picture is the symbol: every module where it should be, on white, with a reader's margin.
        val box = label("Sign-in code").fetchSemanticsNode().boundsInRoot
        val pixels = shot.image.toPixelMap()
        fun dark(x: Int, y: Int) = pixels[x, y].let { it.red < 0.5f && it.green < 0.5f && it.blue < 0.5f }
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = -1
        var bottom = -1
        for (y in box.top.toInt() until box.bottom.toInt()) for (x in box.left.toInt() until box.right.toInt()) {
            // The card's rounded corners show the dark ground; they are not part of the symbol.
            val nearX = x - box.left.toInt() < 24 || box.right.toInt() - x <= 24
            val nearY = y - box.top.toInt() < 24 || box.bottom.toInt() - y <= 24
            if ((nearX && nearY) || !dark(x, y)) continue
            left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y)
        }
        val side = right - left + 1
        assertEquals(side, bottom - top + 1, "the symbol is square")
        assertEquals(0, side % qr.size, "every module is a whole number of pixels")
        val cell = side / qr.size
        for (y in 0 until qr.size) for (x in 0 until qr.size) {
            assertEquals(qr.dark(x, y), dark(left + x * cell + cell / 2, top + y * cell + cell / 2), "module $x,$y")
        }
        val margin = minOf(left - box.left.toInt(), top - box.top.toInt(), box.right.toInt() - 1 - right, box.bottom.toInt() - 1 - bottom)
        assertTrue(margin >= 4 * cell, "a reader needs four modules of white around the symbol; there are ${margin.toFloat() / cell}")
        assertEquals(Color.White, pixels[left - 2 * cell, top - 2 * cell])

        clickText("Use the remote instead")
        assertEquals(1, remote)
    }

    @Test
    fun aRefusedSessionIsSaidOnTheTvWithTheCodeStillUp() = shellShots(868.dp, 540.dp) {
        render { Tv(TvSignInState.Waiting(url, "192.168.1.20:41873", "4116", qr, refused = true)) }
        text("YouTube did not accept", substring = true).assertIsDisplayed()
        label("Sign-in code").assertIsDisplayed()
        shot("tv-signin-refused")
    }

    @Test
    fun aCodeThatRanOutOffersANewOne() = shellShots(868.dp, 540.dp) {
        var again = 0
        render { Tv(TvSignInState.Expired, onAgain = { again++ }) }
        text("This code has run out.").assertIsDisplayed()
        clickText("New code")
        assertEquals(1, again)
        text("Use the remote instead").assertIsDisplayed()
        shot("tv-signin-expired")
    }

    @Test
    fun noNetworkAndSignedInAreSaid() = shellShots(868.dp, 540.dp) {
        var again = 0
        render { Tv(TvSignInState.NoNetwork, onAgain = { again++ }) }
        text("This TV is not on a home network", substring = true).assertIsDisplayed()
        clickText("Try again")
        assertEquals(1, again)
        render { Tv(TvSignInState.Done("Ada")) }
        text("Signed in as Ada").assertIsDisplayed()
        shot("tv-signin-done")
    }

    @Composable
    private fun Phone(
        link: TvPairingLink? = this.link,
        account: String? = "Ada · ada@example.com",
        allowed: Boolean = true,
        onAllow: () -> Unit = {},
        send: suspend (TvPairingLink) -> TvSendResult = { TvSendResult.Sent },
        close: () -> Unit = {},
    ) {
        ShellTheme { PhoneTvSignIn(link, account, allowed, onAllow, send, close) }
    }

    @Test
    fun thePhoneAsksBeforeItSendsAnything() = shellShots(412.dp, 860.dp) {
        val sent = ArrayList<TvPairingLink>()
        var closed = 0
        render { Phone(send = { sent += it; TvSendResult.Sent }, close = { closed++ }) }
        text("Turtle on the TV at 192.168.1.20 will be signed in as Ada · ada@example.com.").assertIsDisplayed()
        text(link.code.chunked(2).joinToString(" ")).assertIsDisplayed()
        shot("phone-tv-signin-confirm")
        assertEquals(0, sent.size, "nothing goes out before Confirm")
        clickText("Sign in the TV")
        assertSame(link, sent.single())
        text("Your TV is signed in.").assertIsDisplayed()
        shot("phone-tv-signin-sent")
        clickText("Close")
        assertEquals(1, closed)
    }

    @Test
    fun cancelSendsNothing() = shellShots(412.dp, 860.dp) {
        var sent = 0
        var closed = 0
        render { Phone(send = { sent++; TvSendResult.Sent }, close = { closed++ }) }
        clickText("Cancel")
        assertEquals(1, closed)
        assertEquals(0, sent)
    }

    @Test
    fun thePhoneSaysWhyItCannotGoOn() = shellShots(412.dp, 860.dp) {
        var sent = 0
        render { Phone(link = null, send = { sent++; TvSendResult.Sent }) }
        text("This is not a sign-in code from Turtle on a TV.", substring = true).assertIsDisplayed()
        render { Phone(account = null, send = { sent++; TvSendResult.Sent }) }
        text("Sign in to Turtle on this phone first", substring = true).assertIsDisplayed()
        var asked = 0
        render { Phone(allowed = false, onAllow = { asked++ }, send = { sent++; TvSendResult.Sent }) }
        text("Turtle needs permission", substring = true).assertIsDisplayed()
        clickText("Allow")
        assertEquals(1, asked)
        assertEquals(0, sent)
    }

    @Test
    fun eachWayItCanEndHasItsOwnWords() {
        val words = mapOf(
            TvSendResult.Rejected to "The TV could not use this sign-in.",
            TvSendResult.Stale to "That code is no longer on the TV.",
            TvSendResult.Unreachable to "The TV did not answer.",
        )
        for ((result, message) in words) {
            shellShots(412.dp, 860.dp) {
                render { Phone(send = { result }) }
                clickText("Sign in the TV")
                text(message, substring = true).assertIsDisplayed()
            }
        }
    }
}
