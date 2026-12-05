package app.turtleplayer.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.turtleplayer.bridge.QrCode
import app.turtleplayer.bridge.TvSignIn
import app.turtleplayer.bridge.TvSignInState
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.ShellTv
import app.turtleplayer.ui.components.TvPage
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.components.tvPage
import app.turtleplayer.ui.components.tvStartFocus
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_tv_signin_address
import app.turtleplayer.ui.generated.resources.shell_tv_signin_checking
import app.turtleplayer.ui.generated.resources.shell_tv_signin_done
import app.turtleplayer.ui.generated.resources.shell_tv_signin_done_as
import app.turtleplayer.ui.generated.resources.shell_tv_signin_expired
import app.turtleplayer.ui.generated.resources.shell_tv_signin_index
import app.turtleplayer.ui.generated.resources.shell_tv_signin_new_code
import app.turtleplayer.ui.generated.resources.shell_tv_signin_no_network
import app.turtleplayer.ui.generated.resources.shell_tv_signin_preparing
import app.turtleplayer.ui.generated.resources.shell_tv_signin_qr
import app.turtleplayer.ui.generated.resources.shell_tv_signin_refused
import app.turtleplayer.ui.generated.resources.shell_tv_signin_remote
import app.turtleplayer.ui.generated.resources.shell_tv_signin_retry
import app.turtleplayer.ui.generated.resources.shell_tv_signin_step1
import app.turtleplayer.ui.generated.resources.shell_tv_signin_step2
import app.turtleplayer.ui.generated.resources.shell_tv_signin_step3
import app.turtleplayer.ui.generated.resources.shell_tv_signin_title
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import com.metrolist.shared.ui.navigation.NavigationBackHandler
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/**
 * Signing in on a TV without typing a Google password on a remote: the TV shows a code, a phone
 * that is already signed in to Turtle scans it and sends its session across the home network
 * (`TvSignIn` in the bridge has the how and the why). The rail's Log in entry opens this; upstream's
 * own sign-in page stays one button away.
 */
internal object ShellTvSignIn {
    /** True while the code is on screen. The listener behind it lives exactly that long. */
    var open by mutableStateOf(false)

    /** Its page on the TV, kept here so the rail can send focus into it. */
    val page = TvPage()

    /** The rail entry that opens it, where Back returns. */
    val opener = FocusRequester()
}

/** How long "Signed in" stays up before the page under it comes back. */
private const val DONE_SHOWN_MS = 1_800L

/**
 * The sign-in page, over the page area while [ShellTvSignIn.open]. [onRemote] goes to upstream's
 * sign-in page instead; [onSignedIn] runs after it closes itself once the TV is signed in.
 */
@Composable
internal fun TvSignInLayer(onRemote: () -> Unit, onSignedIn: () -> Unit) {
    val open = ShellTvSignIn.open
    // It leaves at once: Back's focus check must not find a page that is still fading out.
    AnimatedVisibility(open, enter = fadeIn(ShellMotion.emphasized()), exit = ExitTransition.None) {
        // Registered as the page shows, so it is the newest handler and the one a back gesture reaches.
        NavigationBackHandler { ShellTvSignIn.open = false }
        // A new host, and so a new secret and a new code, for every showing and every "New code".
        var attempt by remember { mutableIntStateOf(0) }
        val host = remember(attempt) { TvSignIn.host() }
        LaunchedEffect(host) { host.run() }
        val state by host.state.collectAsState()
        LaunchedEffect(state) {
            if (state is TvSignInState.Done) {
                delay(DONE_SHOWN_MS)
                ShellTvSignIn.open = false
                onSignedIn()
            }
        }
        Box(
            Modifier.fillMaxSize().background(Shell.colors.ground).pointerInput(Unit) { }
                // A remote's Back comes as a key, and upstream's page under this one would take it
                // first (at Home's top level it does nothing with it). Closed on the way up, so the
                // press that opened nothing else is spent here.
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.Back) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyUp) ShellTvSignIn.open = false
                    true
                }
                .tvPage(kept = ShellTvSignIn.page)
                .padding(start = 28.dp, end = ShellTv.EdgeH + 28.dp, top = 28.dp, bottom = 28.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            TvSignInBody(state, onRemote = { ShellTvSignIn.open = false; onRemote() }, onAgain = { attempt++ })
        }
    }
}

@Composable
internal fun TvSignInBody(state: TvSignInState, onRemote: () -> Unit, onAgain: () -> Unit) {
    val c = Shell.colors
    val waiting = state as? TvSignInState.Waiting
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(44.dp)) {
        // The code stays up while a session is being checked, so a refusal does not blank the screen.
        val last = remember { arrayOfNulls<TvSignInState.Waiting>(1) }
        if (waiting != null) last[0] = waiting
        if (state is TvSignInState.Expired || state is TvSignInState.NoNetwork || state is TvSignInState.Starting) last[0] = null
        val shown = last[0]
        Box(Modifier.size(264.dp).clip(RoundedCornerShape(22.dp)).background(if (shown != null) Color.White else c.surface2), contentAlignment = Alignment.Center) {
            if (shown != null) {
                val label = stringResource(Res.string.shell_tv_signin_qr)
                QrImage(shown.qr, 264.dp, Modifier.semantics { contentDescription = label })
            }
        }
        Column(Modifier.widthIn(max = 460.dp)) {
            IndexLabel(stringResource(Res.string.shell_tv_signin_index))
            Spacer(Modifier.height(10.dp))
            val headline =
                when (state) {
                    is TvSignInState.Done ->
                        if (state.account.isBlank()) stringResource(Res.string.shell_tv_signin_done)
                        else stringResource(Res.string.shell_tv_signin_done_as, state.account)
                    TvSignInState.Checking -> stringResource(Res.string.shell_tv_signin_checking)
                    else -> stringResource(Res.string.shell_tv_signin_title)
                }
            Text(headline, style = Shell.type.display.copy(fontSize = 34.sp, lineHeight = 38.sp), color = c.ink, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(18.dp))
            when (state) {
                TvSignInState.Starting -> Note(stringResource(Res.string.shell_tv_signin_preparing))
                TvSignInState.NoNetwork -> Note(stringResource(Res.string.shell_tv_signin_no_network))
                TvSignInState.Expired -> Note(stringResource(Res.string.shell_tv_signin_expired))
                is TvSignInState.Done -> Unit
                else -> if (shown != null) Steps(shown)
            }
            if (state !is TvSignInState.Done) {
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val again = state is TvSignInState.Expired || state is TvSignInState.NoNetwork
                    if (again) {
                        val label = stringResource(if (state is TvSignInState.Expired) Res.string.shell_tv_signin_new_code else Res.string.shell_tv_signin_retry)
                        SignInButton(label, filled = true, Modifier.tvStartFocus(key = state), onAgain)
                    }
                    SignInButton(stringResource(Res.string.shell_tv_signin_remote), filled = false, if (again) Modifier else Modifier.tvStartFocus(), onRemote)
                }
            }
        }
    }
}

/** The three steps, the number to compare, and where this TV is on the network. */
@Composable
private fun Steps(waiting: TvSignInState.Waiting) {
    val c = Shell.colors
    Step("1", stringResource(Res.string.shell_tv_signin_step1))
    Step("2", stringResource(Res.string.shell_tv_signin_step2))
    Step("3", stringResource(Res.string.shell_tv_signin_step3))
    Spacer(Modifier.height(6.dp))
    Row(Modifier.padding(start = 34.dp), verticalAlignment = Alignment.CenterVertically) {
        // Space Grotesk, as every other number that matters in Turtle; the two pairs read across a room.
        Text(
            waiting.code.chunked(2).joinToString(" "),
            style = Shell.type.display.copy(fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = 2.sp), color = c.accent,
        )
    }
    if (waiting.refused) {
        Spacer(Modifier.height(10.dp))
        Text(stringResource(Res.string.shell_tv_signin_refused), style = Shell.type.bodySmall, color = c.danger)
    }
    Spacer(Modifier.height(10.dp))
    // An address is a code of its own kind, so it is set like one.
    IndexLabel(stringResource(Res.string.shell_tv_signin_address, waiting.address), caps = false)
}

@Composable
private fun Step(number: String, text: String) {
    val c = Shell.colors
    Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(c.surface3), contentAlignment = Alignment.Center) {
            Text(number, style = Shell.type.index, color = c.ink2)
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = Shell.type.body, color = c.ink2)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = Shell.type.body, color = Shell.colors.ink2)
}

@Composable
private fun SignInButton(label: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Shell.colors
    Box(
        modifier.height(44.dp).clip(CircleShape)
            .then(if (filled) Modifier.background(c.accent) else Modifier.border(1.dp, c.hairline, CircleShape))
            .shellPressable(onClick, label = label, focusShape = CircleShape).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = if (filled) c.onAccent else c.ink, maxLines = 1)
    }
}

/**
 * [qr] drawn black on white in a square of [side], with the four light modules of margin a reader
 * needs on every side. The caller supplies the white behind it.
 */
@Composable
internal fun QrImage(qr: QrCode, side: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(side)) {
        val cells = qr.size + 2 * QR_MARGIN
        // Whole pixels per module, so no module edge is blurred across two pixels.
        val cell = kotlin.math.floor(size.minDimension / cells).coerceAtLeast(1f)
        val origin = kotlin.math.floor((size.minDimension - cell * qr.size) / 2f)
        for (y in 0 until qr.size) for (x in 0 until qr.size) {
            if (qr.dark(x, y)) drawRect(Color.Black, Offset(origin + x * cell, origin + y * cell), Size(cell, cell))
        }
    }
}

private const val QR_MARGIN = 4
