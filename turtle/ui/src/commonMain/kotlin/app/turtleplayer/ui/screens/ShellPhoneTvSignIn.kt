package app.turtleplayer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.turtleplayer.bridge.TvPairingLink
import app.turtleplayer.bridge.TvSendResult
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_phone_tv_allow
import app.turtleplayer.ui.generated.resources.shell_phone_tv_bad_link
import app.turtleplayer.ui.generated.resources.shell_phone_tv_body
import app.turtleplayer.ui.generated.resources.shell_phone_tv_cancel
import app.turtleplayer.ui.generated.resources.shell_phone_tv_check
import app.turtleplayer.ui.generated.resources.shell_phone_tv_close
import app.turtleplayer.ui.generated.resources.shell_phone_tv_confirm
import app.turtleplayer.ui.generated.resources.shell_phone_tv_index
import app.turtleplayer.ui.generated.resources.shell_phone_tv_permission
import app.turtleplayer.ui.generated.resources.shell_phone_tv_rejected
import app.turtleplayer.ui.generated.resources.shell_phone_tv_sending
import app.turtleplayer.ui.generated.resources.shell_phone_tv_sent
import app.turtleplayer.ui.generated.resources.shell_phone_tv_signed_out
import app.turtleplayer.ui.generated.resources.shell_phone_tv_stale
import app.turtleplayer.ui.generated.resources.shell_phone_tv_title
import app.turtleplayer.ui.generated.resources.shell_phone_tv_unreachable
import app.turtleplayer.ui.theme.Shell
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private sealed interface PhoneStep {
    data object Ask : PhoneStep

    data object Sending : PhoneStep

    class Ended(val result: TvSendResult) : PhoneStep
}

/**
 * What the phone shows when a TV's code has been scanned: which account goes to which TV, the four
 * digits to compare with the TV, and Confirm. Nothing is sent before Confirm. [link] is null for a
 * link that is not a TV's, [account] for a phone that is signed out, and [allowed] is false until
 * the phone's owner has let Turtle reach the home network (Android 17 asks; [onAllow] brings that
 * up).
 */
@Composable
internal fun PhoneTvSignIn(
    link: TvPairingLink?,
    account: String?,
    allowed: Boolean,
    onAllow: () -> Unit,
    send: suspend (TvPairingLink) -> TvSendResult,
    close: () -> Unit,
) {
    val c = Shell.colors
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<PhoneStep>(PhoneStep.Ask) }
    Box(Modifier.fillMaxSize().background(c.ground).windowInsetsPadding(WindowInsets.systemBars).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
            IndexLabel(stringResource(Res.string.shell_phone_tv_index))
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(Res.string.shell_phone_tv_title), style = Shell.type.display.copy(fontSize = 32.sp, lineHeight = 36.sp),
                color = c.ink, modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(16.dp))
            val current = step
            when {
                link == null -> Ending(stringResource(Res.string.shell_phone_tv_bad_link), close)
                account == null -> Ending(stringResource(Res.string.shell_phone_tv_signed_out), close)
                current is PhoneStep.Ended -> {
                    val message =
                        when (current.result) {
                            TvSendResult.Sent -> Res.string.shell_phone_tv_sent
                            TvSendResult.Rejected -> Res.string.shell_phone_tv_rejected
                            TvSendResult.Stale -> Res.string.shell_phone_tv_stale
                            TvSendResult.Unreachable -> Res.string.shell_phone_tv_unreachable
                        }
                    Ending(stringResource(message), close)
                }
                current == PhoneStep.Sending -> Text(stringResource(Res.string.shell_phone_tv_sending), style = Shell.type.body, color = c.ink2)
                !allowed -> {
                    Text(stringResource(Res.string.shell_phone_tv_permission), style = Shell.type.body, color = c.ink2)
                    Spacer(Modifier.height(28.dp))
                    Choice(stringResource(Res.string.shell_phone_tv_allow), filled = true, onAllow)
                    Spacer(Modifier.height(10.dp))
                    Choice(stringResource(Res.string.shell_phone_tv_cancel), filled = false, close)
                }
                else -> {
                    Text(stringResource(Res.string.shell_phone_tv_body, link.host, account), style = Shell.type.body, color = c.ink2)
                    Spacer(Modifier.height(24.dp))
                    Text(stringResource(Res.string.shell_phone_tv_check), style = Shell.type.bodySmall, color = c.ink2)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        link.code.chunked(2).joinToString(" "),
                        style = Shell.type.display.copy(fontSize = 44.sp, lineHeight = 48.sp, letterSpacing = 2.sp), color = c.accent,
                    )
                    Spacer(Modifier.height(28.dp))
                    Choice(stringResource(Res.string.shell_phone_tv_confirm), filled = true) {
                        step = PhoneStep.Sending
                        scope.launch { step = PhoneStep.Ended(send(link)) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Choice(stringResource(Res.string.shell_phone_tv_cancel), filled = false, close)
                }
            }
        }
    }
}

@Composable
private fun Ending(message: String, close: () -> Unit) {
    Text(message, style = Shell.type.body, color = Shell.colors.ink2)
    Spacer(Modifier.height(28.dp))
    Choice(stringResource(Res.string.shell_phone_tv_close), filled = false, close)
}

@Composable
private fun Choice(label: String, filled: Boolean, onClick: () -> Unit) {
    val c = Shell.colors
    Box(
        Modifier.fillMaxWidth().height(52.dp).clip(CircleShape)
            .then(if (filled) Modifier.background(c.accent) else Modifier.border(1.dp, c.hairline, CircleShape))
            .shellPressable(onClick, label = label, focusShape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = if (filled) c.onAccent else c.ink, maxLines = 1)
    }
}
