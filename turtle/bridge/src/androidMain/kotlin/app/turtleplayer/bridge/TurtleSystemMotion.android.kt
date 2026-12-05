package app.turtleplayer.bridge

import android.content.Context
import android.provider.Settings
import org.koin.core.context.GlobalContext

/** Animator duration scale at 0: Accessibility > Remove animations, or Developer options > Animator duration scale off. */
internal actual fun systemReducesMotion(): Boolean {
    val context = GlobalContext.getOrNull()?.getOrNull<Context>() ?: return false
    return Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}
