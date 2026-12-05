package app.turtleplayer.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The OS reduce-motion setting, as Shell reads it: Windows "Animation effects", macOS "Reduce
 * motion", GNOME's enable-animations and Android's animator duration scale.
 */
object TurtleSystemMotion {
    /** Whether the OS asks apps to reduce motion right now; false when it cannot tell. */
    suspend fun reduced(): Boolean = withContext(Dispatchers.Default) {
        try {
            systemReducesMotion()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            false
        }
    }
}

/** How the platform answers become a reduce-motion value, kept pure so tests reach them. */
internal object SystemMotionReads {
    /** SystemParametersInfo(SPI_GETCLIENTAREAANIMATION): animations are off when the call worked and gave 0. */
    fun windows(callOk: Boolean, clientAreaAnimation: Int): Boolean = callOk && clientAreaAnimation == 0

    /** `gsettings get org.gnome.desktop.interface enable-animations`: "false" means reduce. */
    fun gnome(output: String?): Boolean = output?.trim() == "false"
}

/** Whether the OS asks apps to reduce motion. May throw; [TurtleSystemMotion.reduced] treats that as false. */
internal expect fun systemReducesMotion(): Boolean
