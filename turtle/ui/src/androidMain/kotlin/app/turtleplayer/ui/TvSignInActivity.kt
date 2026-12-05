package app.turtleplayer.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.turtleplayer.bridge.TvPairing
import app.turtleplayer.bridge.TvSendResult
import app.turtleplayer.bridge.TvSignIn
import app.turtleplayer.ui.screens.PhoneTvSignIn
import app.turtleplayer.ui.theme.ShellTheme

/**
 * The phone's half of signing a TV in (`TvSignIn` in the bridge). The page a TV serves opens this
 * with a `turtle-tv://signin` link holding the TV's address and the secret from its code. Nothing
 * is sent until the phone's owner has seen which account goes where, compared the four digits with
 * the TV, and confirmed ([PhoneTvSignIn]). A link that does not point at an address on a private
 * network is refused before there is anything to confirm.
 */
class TvSignInActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Another app drawing over this one must not be able to pass a tap through to Confirm.
        window.decorView.filterTouchesWhenObscured = true
        val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString?.let(TvPairing::parse)
        setContent {
            ShellTheme {
                val account = remember { TvSignIn.account() }
                // Android 17 asks before an app may reach other devices on the network; earlier versions do not.
                var allowed by remember {
                    mutableStateOf(
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
                            checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED,
                    )
                }
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
                PhoneTvSignIn(
                    link = link,
                    account = account,
                    allowed = allowed,
                    onAllow = { ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) },
                    // Signed out is caught before Confirm shows; a session lost in between counts as refused.
                    send = { TvSignIn.send(it) ?: TvSendResult.Rejected },
                    close = ::finish,
                )
            }
        }
    }
}
