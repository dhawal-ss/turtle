package app.turtleplayer.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf
import com.metrolist.shared.turtle.TurtleUiSlots
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import app.turtleplayer.ui.components.ShellTv
import app.turtleplayer.ui.components.TvBringIntoView
import app.turtleplayer.ui.components.isTv
import app.turtleplayer.bridge.TurtleSystemMotion
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.inter
import app.turtleplayer.ui.generated.resources.jetbrains_mono
import app.turtleplayer.ui.generated.resources.space_grotesk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.FontResource

/** Shell color tokens: tonal layers on a near-black ground, one accent (see the design system sheet). */
@Immutable
data class ShellColors(
    val ground: Color = Color(0xFF0B0B0C),
    /** Desktop: the black frame between panels (title bar, gaps, player bar). */
    val frame: Color = Color(0xFF000000),
    /** Desktop: the rounded panels (library, content, now playing). */
    val panel: Color = Color(0xFF121214),
    val surface1: Color = Color(0xFF131315),
    val surface2: Color = Color(0xFF1A1A1D),
    val surface3: Color = Color(0xFF222226),
    val hairline: Color = Color(0xFF2C2C31),
    val hairlineSoft: Color = Color(0xFF1E1E22),
    val ink: Color = Color(0xFFF2F2F2),
    val ink2: Color = Color(0xFFA1A1A6),
    val index: Color = Color(0xFF8E8E93),
    /** Only for "yours" and "now". */
    val accent: Color = Color(0xFFD4F55A),
    val onAccent: Color = Color(0xFF0B0B0C),
    val accentSoft: Color = Color(0x24D4F55A),
    val accentContainer: Color = Color(0xFF2A3310),
    val danger: Color = Color(0xFFFF8A7A),
)

@Immutable
data class ShellType(
    val display: TextStyle,
    val headline: TextStyle,
    val sectionTitle: TextStyle,
    val title: TextStyle,
    val body: TextStyle,
    val bodySmall: TextStyle,
    val label: TextStyle,
    /** Mono index labels: "002 / ON REPEAT". */
    val index: TextStyle,
)

/** Shell motion tokens: Material 3 curves plus one spring-like curve for delight. */
object ShellMotion {
    val Emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val Spring: Easing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)
    val Exit: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)
    const val TAP_MS = 90
    const val EMPHASIZED_MS = 300
    const val SPRING_MS = 360
    const val EXIT_MS = 150
    const val STAGGER_MS = 40
    const val TINT_MS = 600

    /** Follows the OS reduce-motion setting ([FollowSystemMotion]); every builder below then snaps. */
    var reduced: Boolean by mutableStateOf(false)
        internal set

    fun <T> emphasized(delay: Int = 0): FiniteAnimationSpec<T> = if (reduced) snap() else tween(EMPHASIZED_MS, delay, Emphasized)
    fun <T> spring(delay: Int = 0): FiniteAnimationSpec<T> = if (reduced) snap() else tween(SPRING_MS, delay, Spring)
    fun <T> exit(): FiniteAnimationSpec<T> = if (reduced) snap() else tween(EXIT_MS, 0, Exit)

    /** Any other length on the Emphasized curve; use this rather than a bare tween, which ignores [reduced]. */
    fun <T> timed(millis: Int, delay: Int = 0): FiniteAnimationSpec<T> = if (reduced) snap() else tween(millis, delay, Emphasized)
}

/** Where the OS reduce-motion setting comes from: the bridge in the app, a fake in headless UI tests. */
internal object ShellSystemMotion {
    var read: suspend () -> Boolean = { TurtleSystemMotion.reduced() }
}

/**
 * Asks the OS at launch, so the first screens already hold still for a listener who wants that:
 * [FollowSystemMotion] only asks once the window is up and focused. Off the main thread, since
 * GNOME's answer comes from another program.
 */
internal fun readSystemMotionEarly(): Job {
    ShellMotion.reduced // Made here, not on the other thread, where a composition under way could not read it.
    return CoroutineScope(Dispatchers.Default).launch { ShellMotion.reduced = ShellSystemMotion.read() }
}

/**
 * Reads the OS reduce-motion setting into [ShellMotion.reduced] each time the window gains focus,
 * so a change made in system settings shows as soon as the listener switches back.
 */
@Composable
internal fun FollowSystemMotion() {
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (focused) ShellMotion.reduced = ShellSystemMotion.read() }
}

/** True while the OS asks for reduced motion: Shell's infinite and entrance animations stand still. */
val LocalShellReducedMotion = compositionLocalOf { false }

object ShellShapes {
    val Art = RoundedCornerShape(6.dp)
    val Tile = RoundedCornerShape(6.dp)
    val Card = RoundedCornerShape(14.dp)
    val Sheet = RoundedCornerShape(22.dp)
    val Pill = CircleShape
    val Tag = RoundedCornerShape(8.dp)
}

private val LocalShellColors = staticCompositionLocalOf { ShellColors() }
private val LocalShellType = staticCompositionLocalOf<ShellType> { error("ShellTheme not set") }

object Shell {
    val colors: ShellColors @Composable get() = LocalShellColors.current
    val type: ShellType @Composable get() = LocalShellType.current
    val reducedMotion: Boolean @Composable get() = LocalShellReducedMotion.current
}

@Composable
private fun variable(resource: FontResource, weight: Int) =
    Font(resource, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/**
 * In a mirrored layout, words are read in their own direction and still sit on the right. Turtle's
 * words are English there too, and an English line taken as right-to-left puts its number last
 * ("of 5 ready offline 2").
 */
private fun TextStyle.mirrored(): TextStyle = copy(textDirection = TextDirection.Content, textAlign = TextAlign.Right)

/** The far side of a line, whichever way its own words run: the right, or the left in a mirrored layout. */
internal val farSide: TextAlign @Composable get() = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Left else TextAlign.Right

@Composable
private fun shellType(): ShellType {
    val grotesk = FontFamily(variable(Res.font.space_grotesk, 500), variable(Res.font.space_grotesk, 700))
    val inter = FontFamily(variable(Res.font.inter, 400), variable(Res.font.inter, 500), variable(Res.font.inter, 600), variable(Res.font.inter, 700))
    val mono = FontFamily(variable(Res.font.jetbrains_mono, 500))
    // Remembered: a new ShellType each recomposition would invalidate every reader of LocalShellType.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(grotesk, inter, mono, rtl) {
        val type = ShellType(
            display = TextStyle(fontFamily = grotesk, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 32.sp, letterSpacing = (-0.035).em),
            headline = TextStyle(fontFamily = grotesk, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 28.sp, letterSpacing = (-0.02).em),
            sectionTitle = TextStyle(fontFamily = grotesk, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 26.sp, letterSpacing = (-0.02).em),
            title = TextStyle(fontFamily = inter, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 16.sp),
            body = TextStyle(fontFamily = inter, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp),
            bodySmall = TextStyle(fontFamily = inter, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
            label = TextStyle(fontFamily = inter, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp),
            index = TextStyle(fontFamily = mono, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.06.em),
        )
        if (!rtl) type else type.run {
            ShellType(
                display.mirrored(), headline.mirrored(), sectionTitle.mirrored(), title.mirrored(),
                body.mirrored(), bodySmall.mirrored(), label.mirrored(), index.mirrored(),
            )
        }
    }
}

/**
 * Shell's theme. Also provides a matching Material 3 dark scheme so upstream components drawn
 * inside our screens (menus, dialogs, sheets) blend in.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ShellTheme(colors: ShellColors = ShellThemes.active, content: @Composable () -> Unit) {
    val scheme = remember(colors) { shellMaterialScheme(colors, ShellPlatform.desktop) }
    CompositionLocalProvider(LocalShellColors provides colors, LocalShellType provides shellType(), LocalShellReducedMotion provides ShellMotion.reduced) {
        MaterialTheme(colorScheme = scheme) {
            val tv = isTv()
            SideEffect { ShellTv.active = tv }
            if (tv) {
                // Lists follow focus by Shell's rule on a TV, not Android TV's 30% pivot (see TvBringIntoView).
                val margin = with(LocalDensity.current) { TV_FOCUS_MARGIN.toPx() }
                CompositionLocalProvider(LocalBringIntoViewSpec provides remember(margin) { TvBringIntoView(margin) }, content = content)
            } else {
                content()
            }
        }
    }
}

/** Room a TV list keeps between the focused control and its edge: a little over one song row. */
private val TV_FOCUS_MARGIN = 72.dp

/**
 * The active theme. Today only Shell's default; this is the seam where user themes (Spicetify-style
 * color schemes loaded from files) will plug in, so every screen already draws from swappable tokens.
 */
object ShellThemes {
    var active: ShellColors by mutableStateOf(ShellColors())
}

object ShellPlatform {
    /** True on desktop, where the app shows Shell's three-panel layout (the desktop app registers its library). */
    val desktop: Boolean get() = TurtleUiSlots.desktopLibrary != null
}

/**
 * The background a Shell screen paints. Phones use the ground; on desktop, screens sit inside a
 * rounded panel, so the layout provides the panel color.
 */
val LocalShellGround = compositionLocalOf<Color?> { null }

/**
 * Shell's palette as a full Material 3 dark scheme, applied to the whole app (turtle/HOOKS.md #29) so
 * upstream's screens, menus and dialogs share our look. On desktop, `surfaceContainer` is the black
 * frame (upstream uses it for the title bar, the gaps between panels and menus) and `surface` the panel.
 */
fun shellMaterialScheme(colors: ShellColors, desktop: Boolean): ColorScheme {
    val back = if (desktop) colors.frame else colors.ground
    return darkColorScheme(
        primary = colors.accent,
        onPrimary = colors.onAccent,
        primaryContainer = colors.accentContainer,
        onPrimaryContainer = colors.accent,
        inversePrimary = colors.accent,
        secondary = colors.ink2,
        onSecondary = colors.ground,
        secondaryContainer = colors.surface3,
        onSecondaryContainer = colors.ink,
        tertiary = colors.accent,
        onTertiary = colors.onAccent,
        tertiaryContainer = colors.surface3,
        onTertiaryContainer = colors.ink,
        background = back,
        onBackground = colors.ink,
        surface = if (desktop) colors.panel else colors.ground,
        onSurface = colors.ink,
        surfaceVariant = colors.surface2,
        onSurfaceVariant = colors.ink2,
        surfaceTint = Color.Transparent,
        inverseSurface = colors.ink,
        inverseOnSurface = colors.ground,
        error = colors.danger,
        onError = colors.ground,
        errorContainer = Color(0xFF3A1A17),
        onErrorContainer = Color(0xFFFFB4A8),
        outline = colors.hairline,
        outlineVariant = colors.hairlineSoft,
        scrim = Color.Black,
        surfaceBright = colors.surface3,
        surfaceDim = back,
        surfaceContainerLowest = back,
        surfaceContainerLow = colors.surface1,
        surfaceContainer = if (desktop) colors.frame else colors.surface2,
        surfaceContainerHigh = if (desktop) colors.surface2 else colors.surface3,
        surfaceContainerHighest = colors.surface3,
    )
}

/**
 * Shell's type for the whole app (turtle/HOOKS.md #32): upstream's own screens (Library, album,
 * artist, playlist, settings, dialogs) set display and headline styles in Space Grotesk and text in
 * Inter, so the app reads as one product.
 */
@Composable
fun shellMaterialTypography(): androidx.compose.material3.Typography {
    val grotesk = FontFamily(variable(Res.font.space_grotesk, 500), variable(Res.font.space_grotesk, 700))
    val inter = FontFamily(variable(Res.font.inter, 400), variable(Res.font.inter, 500), variable(Res.font.inter, 600), variable(Res.font.inter, 700))
    return remember(grotesk, inter) {
        val base = androidx.compose.material3.Typography()
        fun TextStyle.display() = copy(fontFamily = grotesk, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em)
        fun TextStyle.text(weight: FontWeight) = copy(fontFamily = inter, fontWeight = weight)
        base.copy(
            displayLarge = base.displayLarge.display(),
            displayMedium = base.displayMedium.display(),
            displaySmall = base.displaySmall.display(),
            headlineLarge = base.headlineLarge.display(),
            headlineMedium = base.headlineMedium.display(),
            headlineSmall = base.headlineSmall.display(),
            titleLarge = base.titleLarge.display(),
            titleMedium = base.titleMedium.text(FontWeight.SemiBold),
            titleSmall = base.titleSmall.text(FontWeight.SemiBold),
            bodyLarge = base.bodyLarge.text(FontWeight.Normal),
            bodyMedium = base.bodyMedium.text(FontWeight.Normal),
            bodySmall = base.bodySmall.text(FontWeight.Normal),
            labelLarge = base.labelLarge.text(FontWeight.SemiBold),
            labelMedium = base.labelMedium.text(FontWeight.Medium),
            labelSmall = base.labelSmall.text(FontWeight.Medium),
        )
    }
}
