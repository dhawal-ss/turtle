package app.turtleplayer.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.turtleplayer.bridge.HomeYouTubeRows
import app.turtleplayer.bridge.InfinityCategories
import app.turtleplayer.bridge.InfinityGenres
import app.turtleplayer.bridge.TurtleBridge
import app.turtleplayer.bridge.TurtleDataSetAside
import app.turtleplayer.bridge.TurtleRelease
import app.turtleplayer.bridge.turtleBackupFileName
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.IndexLabel
import app.turtleplayer.ui.components.ShellSnackbar
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.components.ShellTv
import app.turtleplayer.ui.generated.resources.Res
import app.turtleplayer.ui.generated.resources.shell_data_backup
import app.turtleplayer.ui.generated.resources.shell_data_backup_action
import app.turtleplayer.ui.generated.resources.shell_data_backup_body
import app.turtleplayer.ui.generated.resources.shell_data_backup_body_empty
import app.turtleplayer.ui.generated.resources.shell_data_group
import app.turtleplayer.ui.generated.resources.shell_data_plays
import app.turtleplayer.ui.generated.resources.shell_data_restore
import app.turtleplayer.ui.generated.resources.shell_data_restore_action
import app.turtleplayer.ui.generated.resources.shell_data_restore_body
import app.turtleplayer.ui.generated.resources.shell_data_set_aside
import app.turtleplayer.ui.generated.resources.shell_data_set_aside_dismiss
import app.turtleplayer.ui.generated.resources.shell_data_set_aside_short
import app.turtleplayer.ui.generated.resources.shell_data_sub
import app.turtleplayer.ui.generated.resources.shell_data_title
import app.turtleplayer.ui.generated.resources.shell_data_working
import app.turtleplayer.ui.generated.resources.shell_inf_fresh
import app.turtleplayer.ui.generated.resources.shell_inf_fresh_body
import app.turtleplayer.ui.generated.resources.shell_inf_genres
import app.turtleplayer.ui.generated.resources.shell_inf_moods
import app.turtleplayer.ui.generated.resources.shell_inf_sheet_body
import app.turtleplayer.ui.generated.resources.shell_infinity_title
import app.turtleplayer.ui.generated.resources.shell_set_about
import app.turtleplayer.ui.generated.resources.shell_set_about_sub
import app.turtleplayer.ui.generated.resources.shell_set_advanced
import app.turtleplayer.ui.generated.resources.shell_set_advanced_sub
import app.turtleplayer.ui.generated.resources.shell_set_latest_release
import app.turtleplayer.ui.generated.resources.shell_set_latest_release_body
import app.turtleplayer.ui.generated.resources.shell_set_updates
import app.turtleplayer.ui.generated.resources.shell_set_app_name
import app.turtleplayer.ui.generated.resources.shell_set_built_on_body
import app.turtleplayer.ui.generated.resources.shell_set_clear_listening
import app.turtleplayer.ui.generated.resources.shell_set_clear_listening_action
import app.turtleplayer.ui.generated.resources.shell_set_clear_listening_body
import app.turtleplayer.ui.generated.resources.shell_set_clear_listening_confirm
import app.turtleplayer.ui.generated.resources.shell_set_clear_listening_done
import app.turtleplayer.ui.generated.resources.shell_set_clear_listening_failed
import app.turtleplayer.ui.generated.resources.shell_set_content
import app.turtleplayer.ui.generated.resources.shell_credit_innertune_creator
import app.turtleplayer.ui.generated.resources.shell_credit_metrolist_creator
import app.turtleplayer.ui.generated.resources.shell_credit_turtle_creator
import app.turtleplayer.ui.generated.resources.shell_credits_open
import app.turtleplayer.ui.generated.resources.shell_set_crash_reports_body
import app.turtleplayer.ui.generated.resources.shell_set_creator_name
import app.turtleplayer.ui.generated.resources.shell_set_creator_role
import app.turtleplayer.ui.generated.resources.shell_set_credits
import app.turtleplayer.ui.generated.resources.shell_set_devtools_on
import app.turtleplayer.ui.generated.resources.shell_set_display
import app.turtleplayer.ui.generated.resources.shell_set_drive_log
import app.turtleplayer.ui.generated.resources.shell_set_drive_log_action
import app.turtleplayer.ui.generated.resources.shell_set_drive_log_body
import app.turtleplayer.ui.generated.resources.shell_set_drive_log_confirm
import app.turtleplayer.ui.generated.resources.shell_set_drive_log_done
import app.turtleplayer.ui.generated.resources.shell_set_drive_log_failed
import app.turtleplayer.ui.generated.resources.shell_set_gpl
import app.turtleplayer.ui.generated.resources.shell_set_gpl_link
import app.turtleplayer.ui.generated.resources.shell_set_github_handle
import app.turtleplayer.ui.generated.resources.shell_set_group_app
import app.turtleplayer.ui.generated.resources.shell_set_group_library
import app.turtleplayer.ui.generated.resources.shell_set_group_listening
import app.turtleplayer.ui.generated.resources.shell_set_group_privacy
import app.turtleplayer.ui.generated.resources.shell_set_group_turtle
import app.turtleplayer.ui.generated.resources.shell_set_hidden
import app.turtleplayer.ui.generated.resources.shell_set_hidden_sub
import app.turtleplayer.ui.generated.resources.shell_set_home_youtube
import app.turtleplayer.ui.generated.resources.shell_set_tv_layout
import app.turtleplayer.ui.generated.resources.shell_set_tv_layout_body
import app.turtleplayer.ui.generated.resources.shell_set_home_youtube_all
import app.turtleplayer.ui.generated.resources.shell_set_home_youtube_body
import app.turtleplayer.ui.generated.resources.shell_set_home_youtube_matched
import app.turtleplayer.ui.generated.resources.shell_set_home_youtube_off
import app.turtleplayer.ui.generated.resources.shell_set_infinity_sub
import app.turtleplayer.ui.generated.resources.shell_set_integrations_sub
import app.turtleplayer.ui.generated.resources.shell_set_metrolist_source
import app.turtleplayer.ui.generated.resources.shell_set_metrolist_team
import app.turtleplayer.ui.generated.resources.shell_set_metrolist_team_role
import app.turtleplayer.ui.generated.resources.shell_set_more
import app.turtleplayer.ui.generated.resources.shell_set_navigation
import app.turtleplayer.ui.generated.resources.shell_set_palette
import app.turtleplayer.ui.generated.resources.shell_set_playback
import app.turtleplayer.ui.generated.resources.shell_set_pause_history_body
import app.turtleplayer.ui.generated.resources.shell_set_playback_sub
import app.turtleplayer.ui.generated.resources.shell_set_privacy_policy
import app.turtleplayer.ui.generated.resources.shell_set_privacy_policy_body
import app.turtleplayer.ui.generated.resources.shell_set_privacy_policy_link
import app.turtleplayer.ui.generated.resources.shell_set_recs
import app.turtleplayer.ui.generated.resources.shell_set_recs_dial
import app.turtleplayer.ui.generated.resources.shell_set_recs_dial_body
import app.turtleplayer.ui.generated.resources.shell_set_recs_familiar_body
import app.turtleplayer.ui.generated.resources.shell_set_recs_familiar_title
import app.turtleplayer.ui.generated.resources.shell_set_recs_how
import app.turtleplayer.ui.generated.resources.shell_set_recs_new_body
import app.turtleplayer.ui.generated.resources.shell_set_recs_new_title
import app.turtleplayer.ui.generated.resources.shell_set_recs_sub
import app.turtleplayer.ui.generated.resources.shell_set_recs_tune
import app.turtleplayer.ui.generated.resources.shell_set_picks
import app.turtleplayer.ui.generated.resources.shell_set_picks_edit
import app.turtleplayer.ui.generated.resources.shell_set_picks_group
import app.turtleplayer.ui.generated.resources.shell_set_picks_none
import app.turtleplayer.ui.generated.resources.shell_set_recs_tuning_body
import app.turtleplayer.ui.generated.resources.shell_set_recs_tuning_title
import app.turtleplayer.ui.generated.resources.shell_set_repair_skips
import app.turtleplayer.ui.generated.resources.shell_set_repair_skips_body
import app.turtleplayer.ui.generated.resources.shell_set_repair_skips_off
import app.turtleplayer.ui.generated.resources.shell_set_repair_skips_on
import app.turtleplayer.ui.generated.resources.shell_set_spoken
import app.turtleplayer.ui.generated.resources.shell_set_spoken_speed_body
import app.turtleplayer.ui.generated.resources.shell_set_spoken_sub
import app.turtleplayer.ui.generated.resources.shell_set_not_learned
import app.turtleplayer.ui.generated.resources.shell_set_not_learned_body
import app.turtleplayer.ui.generated.resources.shell_set_taste_history
import app.turtleplayer.ui.generated.resources.shell_set_taste_reset
import app.turtleplayer.ui.generated.resources.shell_set_taste_reset_body
import app.turtleplayer.ui.generated.resources.shell_set_taste_reset_confirm
import app.turtleplayer.ui.generated.resources.shell_set_taste_undo
import app.turtleplayer.ui.generated.resources.shell_set_taste_undo_body
import app.turtleplayer.ui.generated.resources.shell_set_taste_undo_confirm
import app.turtleplayer.ui.generated.resources.shell_set_theme_sub
import app.turtleplayer.ui.generated.resources.shell_set_tuning_none
import app.turtleplayer.ui.generated.resources.shell_set_version
import app.turtleplayer.ui.generated.resources.shell_set_window
import app.turtleplayer.ui.generated.resources.shell_sp_speed
import app.turtleplayer.ui.generated.resources.shell_sp_speed_value
import app.turtleplayer.ui.generated.resources.shell_steer_title
import app.turtleplayer.ui.generated.resources.shell_taste_body
import app.turtleplayer.ui.generated.resources.shell_taste_sub
import app.turtleplayer.ui.generated.resources.shell_taste_title
import app.turtleplayer.ui.generated.resources.shell_theme_body
import app.turtleplayer.ui.generated.resources.shell_theme_title
import app.turtleplayer.ui.theme.Shell
import app.turtleplayer.ui.theme.ShellMotion
import app.turtleplayer.ui.theme.ShellPalettes
import app.turtleplayer.ui.theme.ShellPlatform
import com.metrolist.shared.BuildConfig
import com.metrolist.shared.generated.resources.credits_license_desc
import com.metrolist.shared.generated.resources.credits_license_name
import com.metrolist.shared.generated.resources.equalizer
import com.metrolist.shared.generated.resources.integrations
import com.metrolist.shared.generated.resources.logo
import com.metrolist.shared.generated.resources.settings_artist_sources
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.navigation.LocalNavigator
import com.metrolist.shared.ui.navigation.Screen
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.ui.screens.AboutCommunityLinkKind
import com.metrolist.shared.ui.screens.aboutCommunityLinks
import com.metrolist.shared.ui.settings.SettingsChoice
import com.metrolist.shared.ui.settings.SettingsControl
import com.metrolist.shared.ui.settings.SettingsGroupRegistration
import com.metrolist.shared.ui.settings.SettingsItemRegistration
import com.metrolist.shared.ui.settings.SettingsPageId
import com.metrolist.shared.ui.settings.SettingsPageRegistration
import com.metrolist.shared.ui.settings.SettingsPlatform
import com.metrolist.shared.ui.settings.SettingsRootGroupRegistration
import com.metrolist.shared.ui.settings.SettingsTone
import com.metrolist.shared.ui.settings.SettingsUiRegistry
import com.metrolist.shared.ui.settings.SharedSettingsHost
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.metrolist.shared.generated.resources.Res as SharedRes

/*
 * Turtle's own Settings (product owner, 20 Nov 2026: "only specific to Turtle, not to Metrolist").
 * Upstream's registry still owns every setting that changes behaviour; this file reshapes it before
 * Shell draws it: Metrolist-only and Shell-overridden settings are left out (see the KEEP lists below,
 * each checked against the code that reads the setting), the kept ones are regrouped under plain
 * names, and Turtle's own pages come first: Theme, Infinity Mix, Recommendations, Your taste
 * (on MINI_PLAYER_STYLE) and Spoken word, plus About Turtle with the GPL notice and the Metrolist
 * credits.
 *
 * SettingsPageId is upstream's enum, so Turtle pages reuse ids of upstream pages Turtle hides
 * (APPEARANCE, PLAYER_STYLE, PLAYER_ARTWORK, MINI_PLAYER_STYLE for Turtle data, FONTS, UPDATES, ABOUT,
 * DISCORD); no upstream page with those ids is shown. Search only sees this reshaped registry, so it never finds
 * a hidden setting. The Integrations screen (its own registry, without PLAYER) passes through as is.
 */

/** The registry Shell draws, plus pages that open elsewhere (Integrations on Android). */
internal class TurtleSettingsModel(
    val registry: SettingsUiRegistry,
    val openers: Map<SettingsPageId, () -> Unit>,
)

private val settingsScope = MainScope()

private const val GPL_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

/** Upstream Appearance items that still work under Shell: display size (Android and desktop density). */
private val KEEP_DISPLAY = listOf("densityScaleFactor", "enableLandscapeScaling")

/** Desktop window behaviour (frame, Wayland scaling, tray) and the search shortcut. */
private val KEEP_WINDOW = listOf("systemWindowFrame", "disableWaylandScaleFix", "minimizeToTrayOnClose", "desktopTrayToggleOnClick", "floatingSearch")

/**
 * Tabs Shell's navigation shows, the start tab, tablet bottom bar (Android only; desktop always shows
 * Shell's layout), song-row swipes and haptics.
 */
private val KEEP_NAVIGATION =
    listOf("defaultOpenTab", "showHomeTab", "showSearchTab", "showLibraryTab", "forceBottomNavBar", "swipeToSong", "swipeToRemoveSong", "haptics")

/** [KEEP_NAVIGATION] for this platform: desktop ignores the bottom-bar switch (ShellNavigation). */
internal fun navigationKeep(desktop: Boolean): List<String> = if (desktop) KEEP_NAVIGATION - "forceBottomNavBar" else KEEP_NAVIGATION

/**
 * Lyrics: Shell draws its own lyrics, so only fetching settings and the text size and line spacing it
 * reads apply (plus the sources, AI and romanization pages).
 */
// The global offset is the one lyrics-behaviour setting Shell's own lyrics obey: ShellLyricsFor adds it
// to the song's own offset for the active line, word fill and tap-to-seek.
private val KEEP_LYRICS_BEHAVIOR = setOf("preferWordSyncedLyrics", "globalLyricsOffset")
private val KEEP_LYRICS_DISPLAY = setOf("lyricsTextSize", "lyricsLineSpacing")
private val HIDE_LYRICS_GROUPS = setOf("alignment", "accessibility")

/** Upstream pages kept as they are (reached from the pages above). */
private val KEEP_SUBPAGES =
    listOf(
        SettingsPageId.PLAYER_QUEUE,
        SettingsPageId.CONTENT_HOME,
        SettingsPageId.EQUALIZER,
        SettingsPageId.LYRICS_SOURCES,
        SettingsPageId.LYRICS_AI_TRANSLATION,
        SettingsPageId.LYRICS_AI_SETUP,
        SettingsPageId.LYRICS_ROMANIZATION,
        SettingsPageId.HIDDEN_HOME_ITEMS,
        SettingsPageId.HIDDEN_LIBRARY_ITEMS,
        SettingsPageId.BLOCKED_ARTISTS,
        SettingsPageId.BLOCKED_SONGS,
        SettingsPageId.ANDROID_AUTO,
        SettingsPageId.SUPPORTED_LINKS,
        SettingsPageId.DEVTOOLS,
        SettingsPageId.PLAYBACK_BENCHMARK,
    )

private fun group(id: String, title: String, items: List<SettingsItemRegistration>, description: String? = null) =
    SettingsGroupRegistration(id = id, title = title, description = description, items = items)

private fun customItem(
    id: String,
    title: String,
    description: String? = null,
    content: @Composable (onSettingValueChanged: () -> Unit) -> Unit,
) = SettingsItemRegistration(id = id, title = title, description = description, control = SettingsControl.CUSTOM, customContent = content)

private fun actionItem(
    id: String,
    title: String,
    description: String? = null,
    valueLabel: String? = null,
    confirmationMessage: String? = null,
    onClick: () -> Unit,
) = SettingsItemRegistration(
    id = id,
    title = title,
    description = description,
    control = SettingsControl.ACTION,
    valueLabel = valueLabel,
    confirmationMessage = confirmationMessage,
    onClick = onClick,
)

private fun navigationItem(id: String, title: String, destination: SettingsPageId, description: String? = null) =
    SettingsItemRegistration(id = id, title = title, description = description, control = SettingsControl.NAVIGATION, destination = destination)

private fun turtlePage(id: SettingsPageId, title: String, subtitle: String?, icon: ImageVector, groups: List<SettingsGroupRegistration>) =
    SettingsPageRegistration(id = id, title = title, subtitle = subtitle, icon = icon, tone = SettingsTone.NEUTRAL, groups = groups.filter { it.items.isNotEmpty() })

/** Items with these ids from [pages], in the order given; a disabled group's items stay disabled. */
private fun SettingsUiRegistry.pick(ids: List<String>, vararg pages: SettingsPageId): List<SettingsItemRegistration> {
    val found = LinkedHashMap<String, SettingsItemRegistration>()
    pages.forEach { pageId ->
        get(pageId)?.groups?.forEach { group ->
            group.items.forEach { item ->
                if (item.id in ids && item.id !in found) found[item.id] = if (group.enabled) item else item.copy(enabled = false)
            }
        }
    }
    return ids.mapNotNull { found[it] }
}

/** Reshapes upstream's main settings registry into Turtle's; any other registry (Integrations) is returned as is. */
@Composable
internal fun rememberTurtleSettings(raw: SettingsUiRegistry, host: SharedSettingsHost): TurtleSettingsModel {
    if (raw[SettingsPageId.PLAYER] == null && raw[SettingsPageId.APPEARANCE] == null) return TurtleSettingsModel(raw, emptyMap())
    val controller = LocalPlaybackController.current
    LaunchedEffect(controller) { ShellSpoken.track(controller) }
    val navigator = if (host.platform == SettingsPlatform.ANDROID) LocalNavigator.current else null
    val uriHandler = LocalUriHandler.current
    val infinity by TurtleBridge.infinity.collectAsState()

    // ---- Turtle --------------------------------------------------------------------------------
    val theme =
        turtlePage(
            SettingsPageId.APPEARANCE,
            stringResource(Res.string.shell_theme_title),
            stringResource(Res.string.shell_set_theme_sub),
            Glyphs.Palette,
            listOf(
                group(
                    "palette",
                    stringResource(Res.string.shell_set_palette),
                    listOf(
                        customItem("palette", stringResource(Res.string.shell_set_palette), ShellPalettes.all.map { stringResource(it.name) }.joinToString(", ")) { PaletteGrid() },
                    ),
                    description = stringResource(Res.string.shell_theme_body),
                ),
                group("display", stringResource(Res.string.shell_set_display), raw.pick(KEEP_DISPLAY, SettingsPageId.APPEARANCE)),
            ),
        )

    val tuned =
        if (infinity.likes + infinity.passes > 0) {
            infinityTunedLine(infinity.likes, infinity.passes)
        } else {
            stringResource(Res.string.shell_set_tuning_none)
        }
    val genresTitle = stringResource(Res.string.shell_inf_genres)
    val moodsTitle = stringResource(Res.string.shell_inf_moods)
    val infinityPage =
        turtlePage(
            SettingsPageId.PLAYER_STYLE,
            stringResource(Res.string.shell_infinity_title),
            stringResource(Res.string.shell_set_infinity_sub),
            Glyphs.Infinity,
            listOf(
                group(
                    "genres",
                    genresTitle,
                    listOf(customItem("infinityGenres", genresTitle) { InfinityChips(mood = false) }),
                    description = stringResource(Res.string.shell_inf_sheet_body),
                ),
                group("moods", moodsTitle, listOf(customItem("infinityMoods", moodsTitle) { InfinityChips(mood = true) })),
                group(
                    "steer",
                    stringResource(Res.string.shell_steer_title),
                    listOf(customItem("infinitySteer", stringResource(Res.string.shell_steer_title)) { SteerItem() }),
                ),
                group(
                    "tuning",
                    "",
                    listOf(
                        actionItem(
                            id = "infinityStartFresh",
                            title = stringResource(Res.string.shell_inf_fresh),
                            description = tuned,
                            valueLabel = stringResource(Res.string.shell_inf_fresh),
                            confirmationMessage = stringResource(Res.string.shell_inf_fresh_body),
                        ) { settingsScope.launch { TurtleBridge.infinityStartFresh() } },
                    ),
                ),
            ),
        )

    val familiarTitle = stringResource(Res.string.shell_set_recs_familiar_title)
    val familiarBody = stringResource(Res.string.shell_set_recs_familiar_body)
    val newTitle = stringResource(Res.string.shell_set_recs_new_title)
    val newBody = stringResource(Res.string.shell_set_recs_new_body)
    val tuningTitle = stringResource(Res.string.shell_set_recs_tuning_title)
    val tuningBody = stringResource(Res.string.shell_set_recs_tuning_body)
    val homeYouTubeLabels =
        HomeYouTubeRows.entries.associateWith { m ->
            stringResource(
                when (m) {
                    HomeYouTubeRows.MATCHED -> Res.string.shell_set_home_youtube_matched
                    HomeYouTubeRows.ALL -> Res.string.shell_set_home_youtube_all
                    HomeYouTubeRows.OFF -> Res.string.shell_set_home_youtube_off
                },
            )
        }
    val homeYouTube = ShellHomeRows.mode ?: HomeYouTubeRows.MATCHED
    // Repairing older skips and resetting taste change how taste reads history, never the history itself.
    LaunchedEffect(Unit) { TurtleBridge.loadTasteRepair() }
    val repair by TurtleBridge.tasteRepair.collectAsState()
    val olderSkips = repair.olderSkips
    val repairBody =
        when {
            olderSkips == null -> stringResource(Res.string.shell_set_repair_skips_body)
            repair.repairOlderSkips -> pluralStringResource(Res.plurals.shell_set_repair_skips_on, olderSkips, olderSkips)
            else -> pluralStringResource(Res.plurals.shell_set_repair_skips_off, olderSkips, olderSkips)
        }
    val undoReset = repair.reset
    val resetTitle = stringResource(if (undoReset) Res.string.shell_set_taste_undo else Res.string.shell_set_taste_reset)
    val resetBody = stringResource(if (undoReset) Res.string.shell_set_taste_undo_body else Res.string.shell_set_taste_reset_body)
    val resetConfirm = stringResource(if (undoReset) Res.string.shell_set_taste_undo_confirm else Res.string.shell_set_taste_reset_confirm)
    // Starting artists: the same sheet Home's card opens, prefilled with the saved picks to edit.
    LaunchedEffect(Unit) { TurtleBridge.loadArtistPicks() }
    ArtistPicksSheetHost()
    // Turtle data: the backup pickers and the restore confirmation (ShellTurtleData.kt).
    LaunchedEffect(Unit) { ShellTurtleData.load() }
    val dataPickers = TurtleDataHost()
    val picked =TurtleBridge.artistPicks?.picked.orEmpty()
    val picksBody = if (picked.isEmpty()) stringResource(Res.string.shell_set_picks_none) else picked.joinToString(", ") { it.title }
    val tasteTitle = stringResource(Res.string.shell_taste_title)
    val tasteSub = stringResource(Res.string.shell_taste_sub)
    val recommendations =
        turtlePage(
            SettingsPageId.PLAYER_ARTWORK,
            stringResource(Res.string.shell_set_recs),
            stringResource(Res.string.shell_set_recs_sub),
            Glyphs.Discover,
            listOf(
                group(
                    "how",
                    stringResource(Res.string.shell_set_recs_how),
                    listOf(
                        customItem("recsExplained", newTitle, "$familiarBody $newBody $tuningBody") {
                            ExplainList(
                                listOf(
                                    Triple(Glyphs.HeartLine, familiarTitle, familiarBody),
                                    Triple(Glyphs.Discover, newTitle, newBody),
                                    Triple(Glyphs.ThumbUp, tuningTitle, tuningBody),
                                ),
                            )
                        },
                    ),
                ),
                group("taste", "", listOf(navigationItem("recsTaste", tasteTitle, SettingsPageId.MINI_PLAYER_STYLE, tasteSub))),
                group(
                    "dial",
                    stringResource(Res.string.shell_set_recs_dial),
                    listOf(customItem("discoveryDial", stringResource(Res.string.shell_set_recs_dial)) { SteerItem() }),
                    description = stringResource(Res.string.shell_set_recs_dial_body),
                ),
                group(
                    "homeYouTube",
                    "",
                    listOf(
                        SettingsItemRegistration(
                            id = "homeYouTubeRows",
                            title = stringResource(Res.string.shell_set_home_youtube),
                            description = stringResource(Res.string.shell_set_home_youtube_body),
                            control = SettingsControl.CHOICE,
                            valueLabel = homeYouTubeLabels.getValue(homeYouTube),
                            choices = HomeYouTubeRows.entries.map { SettingsChoice(it.prefValue, homeYouTubeLabels.getValue(it)) },
                            selectedChoiceId = homeYouTube.prefValue,
                            onChoiceSelected = { id -> ShellHomeRows.choose(HomeYouTubeRows.fromPref(id)) },
                        ),
                    ),
                ),
                // A real TV shows its layout by itself and desktop has its own, so neither offers the switch.
                *(
                    if (ShellPlatform.desktop || com.metrolist.shared.ui.LocalIsTv.current) {
                        emptyArray()
                    } else {
                        arrayOf(
                            group(
                                "tvLayout",
                                "",
                                listOf(
                                    SettingsItemRegistration(
                                        id = "tvLayout",
                                        title = stringResource(Res.string.shell_set_tv_layout),
                                        description = stringResource(Res.string.shell_set_tv_layout_body),
                                        control = SettingsControl.SWITCH,
                                        checked = ShellTv.forced,
                                        onCheckedChange = { on -> ShellTv.choose(on) },
                                    ),
                                ),
                            ),
                        )
                    }
                ),
                group(
                    "artistPicks",
                    stringResource(Res.string.shell_set_picks_group),
                    listOf(
                        actionItem(
                            id = "artistPicks",
                            title = stringResource(Res.string.shell_set_picks),
                            description = picksBody,
                            valueLabel = stringResource(Res.string.shell_set_picks_edit),
                        ) { ShellArtistPicks.open(ShellBrowse.homeItems()) },
                    ),
                ),
                group(
                    "tasteHistory",
                    stringResource(Res.string.shell_set_taste_history),
                    listOf(
                        SettingsItemRegistration(
                            id = "repairOlderSkips",
                            title = stringResource(Res.string.shell_set_repair_skips),
                            description = repairBody,
                            control = SettingsControl.SWITCH,
                            checked = repair.repairOlderSkips,
                            onCheckedChange = { on -> settingsScope.launch { TurtleBridge.setRepairOlderSkips(on) } },
                        ),
                        actionItem(
                            id = "resetTaste",
                            title = resetTitle,
                            description = resetBody,
                            valueLabel = resetTitle,
                            confirmationMessage = resetConfirm,
                        ) { settingsScope.launch { if (undoReset) TurtleBridge.undoTasteReset() else TurtleBridge.resetTaste() } },
                        // What taste leaves out, with the plays each covers; counted by loadTasteRepair above.
                        customItem("notLearned", stringResource(Res.string.shell_set_not_learned), stringResource(Res.string.shell_set_not_learned_body)) {
                            NotLearnedList()
                        },
                    ),
                ),
                group(
                    "tune",
                    "",
                    listOf(
                        navigationItem(
                            "recsInfinity",
                            stringResource(Res.string.shell_set_recs_tune),
                            SettingsPageId.PLAYER_STYLE,
                            stringResource(Res.string.shell_set_infinity_sub),
                        ),
                    ),
                ),
                group(
                    "hidden",
                    "",
                    listOf(
                        navigationItem(
                            "recsHidden",
                            stringResource(Res.string.shell_set_hidden),
                            SettingsPageId.APPEARANCE_NAVIGATION,
                            stringResource(Res.string.shell_set_hidden_sub),
                        ),
                    ),
                ),
            ),
        )

    // Your taste: the corners Turtle learned, from Recommendations and Turtle's root group. MINI_PLAYER_STYLE
    // is free in Turtle's registry since the DJ page went.
    val tasteLabels = rememberTasteLabels()
    val tastePage =
        turtlePage(
            SettingsPageId.MINI_PLAYER_STYLE,
            tasteTitle,
            tasteSub,
            Glyphs.ThumbUp,
            listOf(
                group(
                    "taste",
                    "",
                    listOf(
                        customItem("tasteClusters", tasteTitle, tasteSub) {
                            TasteClusters(tasteLabels, Modifier.fillMaxWidth().padding(16.dp), showHeading = false)
                        },
                    ),
                    description = stringResource(Res.string.shell_taste_body),
                ),
            ),
        )

    // Reached only from Recommendations. Upstream's APPEARANCE_NAVIGATION id is free in Turtle's registry
    // (its items moved to Advanced), and adding an id of our own would be an upstream edit.
    val hiddenTitle = stringResource(Res.string.shell_set_hidden)
    val hiddenPage =
        turtlePage(
            SettingsPageId.APPEARANCE_NAVIGATION,
            hiddenTitle,
            stringResource(Res.string.shell_set_hidden_sub),
            Glyphs.Less,
            listOf(group("hidden", "", listOf(customItem("hiddenList", hiddenTitle) { HiddenList() }))),
        )

    val speedChoices = ShellSpoken.SPEEDS.map { SettingsChoice(it.toString(), stringResource(Res.string.shell_sp_speed_value, speedText(it))) }
    val speed = ShellSpoken.speed
    val spoken =
        turtlePage(
            SettingsPageId.FONTS,
            stringResource(Res.string.shell_set_spoken),
            stringResource(Res.string.shell_set_spoken_sub),
            Glyphs.Podcast,
            listOf(
                group(
                    "speed",
                    "",
                    listOf(
                        SettingsItemRegistration(
                            id = "spokenSpeed",
                            title = stringResource(Res.string.shell_sp_speed),
                            description = stringResource(Res.string.shell_set_spoken_speed_body),
                            control = SettingsControl.CHOICE,
                            valueLabel = stringResource(Res.string.shell_sp_speed_value, speedText(speed)),
                            choices = speedChoices,
                            selectedChoiceId = speed.toString(),
                            onChoiceSelected = { id -> id.toFloatOrNull()?.let { ShellSpoken.setDefaultSpeed(controller, it) } },
                        ),
                    ),
                ),
            ),
        )

    // ---- Upstream pages, kept and renamed ------------------------------------------------------
    val equalizerTitle = stringResource(SharedRes.string.equalizer)
    val playback =
        raw[SettingsPageId.PLAYER]?.let { page ->
            page.copy(
                title = stringResource(Res.string.shell_set_playback),
                subtitle = stringResource(Res.string.shell_set_playback_sub),
                icon = Glyphs.Volume,
                groups = page.groups.map { g -> g.copy(items = g.items.map { if (it.id == "equalizer") it.copy(title = equalizerTitle) else it }) },
            )
        }
    val lyrics =
        raw[SettingsPageId.LYRICS]?.let { page ->
            page.copy(
                icon = Glyphs.Lyrics,
                groups =
                    page.groups
                        .filter { it.id !in HIDE_LYRICS_GROUPS }
                        .map { g ->
                            when (g.id) {
                                "behavior" -> g.copy(items = g.items.filter { it.id in KEEP_LYRICS_BEHAVIOR })
                                // A new id keeps pinsLyricsPreview() off: upstream's preview is not what Shell draws.
                                "display" -> g.copy(id = "textSize", items = g.items.filter { it.id in KEEP_LYRICS_DISPLAY })
                                else -> g
                            }
                        }
                        .filter { it.items.isNotEmpty() },
            )
        }
    val artistImages = raw.pick(listOf("appleMusicArtistImages"), SettingsPageId.PLAYER_ARTWORK)
    val artistSourcesTitle = stringResource(SharedRes.string.settings_artist_sources)
    val content =
        raw[SettingsPageId.CONTENT]?.let { page ->
            val groups =
                if (artistImages.isEmpty()) {
                    page.groups
                } else if (page.groups.any { it.id == "artistSources" }) {
                    page.groups.map { if (it.id == "artistSources") it.copy(items = it.items + artistImages) else it }
                } else {
                    page.groups + group("artistSources", artistSourcesTitle, artistImages)
                }
            page.copy(title = stringResource(Res.string.shell_set_content), icon = Glyphs.Explore, groups = groups)
        }
    // Turtle stores no play while history is paused, the one playing when it is paused included; explicit votes still count.
    val pauseHistoryBody = stringResource(Res.string.shell_set_pause_history_body)

    // The crash-report switch is upstream's; its toggle reaches SentryManager.setEnabled through the host.
    // Upstream's description doesn't say who receives the reports: Metrolist's Sentry project, until
    // Turtle has its own DSN. While behavior patch #86 turns crash reporting off, upstream doesn't
    // register the switch at all, so this only applies once it comes back.
    val crashReportsBody = stringResource(Res.string.shell_set_crash_reports_body)

    fun SettingsItemRegistration.turtleDescribed() =
        when {
            id == "pauseListenHistory" && description == null -> copy(description = pauseHistoryBody)
            id == "sentry" -> copy(description = crashReportsBody)
            else -> this
        }
    val clearTitle = stringResource(Res.string.shell_set_clear_listening)
    val clearBody = stringResource(Res.string.shell_set_clear_listening_body)
    val clearConfirm = stringResource(Res.string.shell_set_clear_listening_confirm)
    val clearAction = stringResource(Res.string.shell_set_clear_listening_action)
    val clearDone = stringResource(Res.string.shell_set_clear_listening_done)
    val clearFailed = stringResource(Res.string.shell_set_clear_listening_failed)
    // Turtle's own plays, deleted beside upstream's history settings; not offered where Turtle's module is not loaded.
    val clearListening =
        if (TurtleBridge.listeningAvailable) {
            actionItem(
                id = "clearTurtleListening",
                title = clearTitle,
                description = clearBody,
                valueLabel = clearAction,
                confirmationMessage = clearConfirm,
            ) { settingsScope.launch { ShellSnackbar.show(if (TurtleBridge.clearListeningHistory()) clearDone else clearFailed) } }
        } else {
            null
        }
    // The drive log's size, live, rounded so Settings recomposes only when the shown size changes;
    // null (no row) where no log is kept, as on desktop.
    val driveLogShown by remember { TurtleBridge.driveLogBytes.map { it?.let(::driveLogSize) } }
        .collectAsState(TurtleBridge.driveLogBytes.value?.let(::driveLogSize))
    val driveLogTitle = stringResource(Res.string.shell_set_drive_log)
    val driveLogConfirm = stringResource(Res.string.shell_set_drive_log_confirm)
    val driveLogAction = stringResource(Res.string.shell_set_drive_log_action)
    val driveLogDone = stringResource(Res.string.shell_set_drive_log_done)
    val driveLogFailed = stringResource(Res.string.shell_set_drive_log_failed)
    val clearDriveLog =
        driveLogShown?.let { size ->
            actionItem(
                id = "clearDriveLog",
                title = driveLogTitle,
                description = stringResource(Res.string.shell_set_drive_log_body, driveLogSizeText(size)),
                valueLabel = driveLogAction,
                confirmationMessage = driveLogConfirm,
            ) { settingsScope.launch { ShellSnackbar.show(if (TurtleBridge.clearDriveLog()) driveLogDone else driveLogFailed) } }
        }
    val historyExtras = listOfNotNull(clearListening, clearDriveLog)
    // Turtle's own policy, first on the Privacy page. First run opens the same page (HOOKS.md #80, #81).
    val privacyPolicy =
        group(
            "policy",
            stringResource(Res.string.shell_set_privacy_policy),
            listOf(
                actionItem("privacyPolicy", stringResource(Res.string.shell_set_privacy_policy_link), stringResource(Res.string.shell_set_privacy_policy_body)) {
                    runCatching { uriHandler.openUri(TurtleRelease.PRIVACY_POLICY) }
                },
            ),
        )
    val privacy =
        raw[SettingsPageId.PRIVACY]?.let { page ->
            page.copy(
                icon = Glyphs.Lock,
                groups =
                    listOf(privacyPolicy) + page.groups
                        .map { g ->
                            val items = g.items.map { it.turtleDescribed() }
                            // Right under "Pause listening history", or last when upstream drops that row.
                            val extras = if (g.id == "history") historyExtras else emptyList()
                            g.copy(
                                items =
                                    when {
                                        extras.isEmpty() -> items
                                        items.none { it.id == "pauseListenHistory" } -> items + extras
                                        else -> items.flatMap { if (it.id == "pauseListenHistory") listOf(it) + extras else listOf(it) }
                                    },
                            )
                        }.filter { it.items.isNotEmpty() },
            )
        }
    val storage = raw[SettingsPageId.STORAGE]?.copy(icon = Glyphs.Download)
    val backup = raw[SettingsPageId.BACKUP_RESTORE]?.copy(icon = Glyphs.History)
    // Turtle's own database, which upstream's backup does not hold. MINI_PLAYER_STYLE has been free since
    // Turtle DJ was removed, and adding an id of our own would be an upstream edit.
    val dataSummary = ShellTurtleData.summary
    val dataSetAside = ShellTurtleData.setAside
    val dataBusy = ShellTurtleData.busy
    val dataPlays = dataSummary?.plays ?: 0L
    val dataFirstDay = dataSummary?.firstPlayDay
    val dataBackupBody =
        if (dataPlays > 0 && dataFirstDay != null) {
            stringResource(
                Res.string.shell_data_backup_body,
                pluralStringResource(Res.plurals.shell_data_plays, ShellTurtleData.quantity(dataPlays), dataPlays),
                dataFirstDay,
            )
        } else {
            stringResource(Res.string.shell_data_backup_body_empty)
        }
    val setAsideShort = stringResource(Res.string.shell_data_set_aside_short)
    val turtleData =
        if (TurtleBridge.turtleDataAvailable) {
            turtlePage(
                SettingsPageId.MINI_PLAYER_STYLE,
                stringResource(Res.string.shell_data_title),
                if (dataSetAside != null) setAsideShort else stringResource(Res.string.shell_data_sub),
                Glyphs.Stats,
                listOfNotNull(
                    dataSetAside?.let { aside ->
                        group("setAside", "", listOf(customItem("turtleDataSetAside", setAsideShort) { SetAsideNote(aside) }))
                    },
                    group(
                        "turtleBackup",
                        stringResource(Res.string.shell_data_group),
                        listOf(
                            actionItem(
                                id = "turtleDataBackup",
                                title = stringResource(Res.string.shell_data_backup),
                                description = dataBackupBody,
                                valueLabel = stringResource(if (dataBusy) Res.string.shell_data_working else Res.string.shell_data_backup_action),
                            ) { if (!ShellTurtleData.busy) dataPickers.create(turtleBackupFileName()) },
                            // No confirmation here: it comes once the file is read, and shows what it holds.
                            actionItem(
                                id = "turtleDataRestore",
                                title = stringResource(Res.string.shell_data_restore),
                                description = stringResource(Res.string.shell_data_restore_body),
                                valueLabel = stringResource(Res.string.shell_data_restore_action),
                            ) { if (!ShellTurtleData.busy) dataPickers.open() },
                        ),
                    ),
                ),
            )
        } else {
            null
        }
    val equalizerPage = raw[SettingsPageId.EQUALIZER]?.copy(title = equalizerTitle)

    val integrations =
        navigator?.let {
            SettingsPageRegistration(
                id = SettingsPageId.DISCORD,
                title = stringResource(SharedRes.string.integrations),
                subtitle = stringResource(Res.string.shell_set_integrations_sub),
                icon = Glyphs.Devices,
                tone = SettingsTone.NEUTRAL,
                groups = emptyList(),
                custom = true,
                searchTerms = listOf("Discord", "Last.fm", "ListenBrainz"),
            )
        }

    val moreLinks =
        listOf(SettingsPageId.ANDROID_AUTO, SettingsPageId.SUPPORTED_LINKS, SettingsPageId.DEVTOOLS).mapNotNull { id ->
            raw[id]?.let { navigationItem("more:${id.name}", it.title, id, it.subtitle) }
        }
    // Every platform can at least get to the newest release from Settings. The desktop "update
    // available" notice opens SettingsPageId.UPDATES, which is this Advanced page, so the row leads it;
    // About has it too. A TV has no browser to open, and updates itself through upstream's updater.
    val updatesTitle = stringResource(Res.string.shell_set_updates)
    val latestTitle = stringResource(Res.string.shell_set_latest_release)
    val latestBody = stringResource(Res.string.shell_set_latest_release_body, BuildConfig.APP_VERSION)
    val showLatest = !app.turtleplayer.ui.components.isTv()
    val updatesGroup = { id: String ->
        group(
            id,
            updatesTitle,
            if (showLatest) {
                listOf(actionItem("$id:latestRelease", latestTitle, latestBody) { runCatching { uriHandler.openUri("${TurtleRelease.RELEASES_PAGE}/latest") } })
            } else {
                emptyList()
            },
        )
    }
    val advanced =
        turtlePage(
            SettingsPageId.UPDATES,
            stringResource(Res.string.shell_set_advanced),
            stringResource(Res.string.shell_set_advanced_sub),
            Glyphs.Sliders,
            listOf(
                updatesGroup("updates"),
                group(
                    "navigation",
                    stringResource(Res.string.shell_set_navigation),
                    raw.pick(navigationKeep(ShellPlatform.desktop), SettingsPageId.APPEARANCE_NAVIGATION, SettingsPageId.APPEARANCE),
                ),
                group("window", stringResource(Res.string.shell_set_window), raw.pick(KEEP_WINDOW, SettingsPageId.APPEARANCE)),
                group("more", stringResource(Res.string.shell_set_more), moreLinks),
            ),
        )

    // ---- About Turtle --------------------------------------------------------------------------
    val appName = stringResource(Res.string.shell_set_app_name)
    val version = stringResource(Res.string.shell_set_version, BuildConfig.APP_VERSION)
    val creatorName = stringResource(Res.string.shell_set_creator_name)
    val creatorRole = stringResource(Res.string.shell_set_creator_role)
    val metrolistTeam = stringResource(Res.string.shell_set_metrolist_team)
    val metrolistTeamRole = stringResource(Res.string.shell_set_metrolist_team_role)
    val repository = aboutCommunityLinks.firstOrNull { it.kind == AboutCommunityLinkKind.REPOSITORY }?.url
    val about =
        turtlePage(
            SettingsPageId.ABOUT,
            stringResource(Res.string.shell_set_about),
            stringResource(Res.string.shell_set_about_sub),
            Glyphs.Info,
            listOf(
                group("turtle", "", listOf(customItem("aboutTurtle", appName, version) { changed -> AboutHeader(appName, version, changed) })),
                updatesGroup("aboutUpdates"),
                group(
                    "license",
                    stringResource(SharedRes.string.credits_license_name),
                    listOf(
                        actionItem("gpl", stringResource(Res.string.shell_set_gpl_link), stringResource(Res.string.shell_set_gpl)) {
                            runCatching { uriHandler.openUri(GPL_URL) }
                        },
                    ),
                ),
                group(
                    "credits",
                    stringResource(Res.string.shell_set_credits),
                    buildList {
                        add(
                            customItem("credits", creatorName, "$creatorRole $metrolistTeam $metrolistTeamRole") {
                                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                    val turtleCreatorRole = stringResource(Res.string.shell_credit_turtle_creator)
                                    val metrolistCreatorRole = stringResource(Res.string.shell_credit_metrolist_creator)
                                    val innerTuneCreatorRole = stringResource(Res.string.shell_credit_innertune_creator)
                                    val heart = remember(creatorName, turtleCreatorRole, metrolistCreatorRole, innerTuneCreatorRole) {
                                        listOf(HeartCredit(creatorName, turtleCreatorRole)) +
                                            MetrolistContributors.everyone.map { name ->
                                                when (name) {
                                                    MetrolistContributors.CREATOR -> HeartCredit(name, metrolistCreatorRole)
                                                    MetrolistContributors.INNERTUNE_CREATOR -> HeartCredit(name, innerTuneCreatorRole)
                                                    else -> HeartCredit(name)
                                                }
                                            }
                                    }
                                    var fullScreen by remember { mutableStateOf(false) }
                                    CreditsHeart(heart, Modifier.shellPressable({ fullScreen = true }, label = stringResource(Res.string.shell_credits_open)))
                                    if (fullScreen) CreditsHeartFullScreen(heart) { fullScreen = false }
                                    CreditRow(creatorName, creatorRole, stringResource(Res.string.shell_set_github_handle, TURTLE_CREATOR_GITHUB)) {
                                        runCatching { uriHandler.openUri("https://github.com/$TURTLE_CREATOR_GITHUB") }
                                    }
                                    CreditRow(metrolistTeam, metrolistTeamRole) {
                                        runCatching { uriHandler.openUri(MetrolistContributors.CONTRIBUTORS_URL) }
                                    }
                                }
                            },
                        )
                        repository?.let { url ->
                            add(
                                actionItem("metrolistSource", stringResource(Res.string.shell_set_metrolist_source), stringResource(SharedRes.string.credits_license_desc)) {
                                    runCatching { uriHandler.openUri(url) }
                                },
                            )
                        }
                    },
                    description = stringResource(Res.string.shell_set_built_on_body),
                ),
            ),
        )

    val pages =
        listOfNotNull(theme, infinityPage, recommendations, tastePage, hiddenPage, spoken, playback, lyrics, content, storage, backup, turtleData, privacy, integrations, advanced, about) +
            KEEP_SUBPAGES.mapNotNull { id -> if (id == SettingsPageId.EQUALIZER) equalizerPage else raw[id] }
    val rootGroups =
        listOf(
            SettingsRootGroupRegistration(
                stringResource(Res.string.shell_set_group_turtle),
                listOf(SettingsPageId.APPEARANCE, SettingsPageId.PLAYER_STYLE, SettingsPageId.PLAYER_ARTWORK, SettingsPageId.FONTS),
            ),
            SettingsRootGroupRegistration(
                stringResource(Res.string.shell_set_group_listening),
                listOfNotNull(playback?.id, lyrics?.id, content?.id),
            ),
            SettingsRootGroupRegistration(stringResource(Res.string.shell_set_group_library), listOfNotNull(storage?.id, backup?.id, turtleData?.id)),
            SettingsRootGroupRegistration(stringResource(Res.string.shell_set_group_privacy), listOfNotNull(privacy?.id, integrations?.id)),
            SettingsRootGroupRegistration(stringResource(Res.string.shell_set_group_app), listOf(SettingsPageId.UPDATES, SettingsPageId.ABOUT)),
        ).filter { it.pages.isNotEmpty() }
    val openers: Map<SettingsPageId, () -> Unit> =
        if (navigator != null) mapOf(SettingsPageId.DISCORD to { navigator.navigate(Screen.Integrations) }) else emptyMap()
    // A TV lists the handful a couch needs: the look, what Home offers, sound, language, and what this is.
    // The other pages stay in the registry, so a row that links to one still opens it.
    val shown =
        if (app.turtleplayer.ui.components.isTv()) {
            listOf(
                SettingsRootGroupRegistration(
                    stringResource(Res.string.shell_set_group_turtle),
                    listOfNotNull(SettingsPageId.APPEARANCE, SettingsPageId.PLAYER_ARTWORK, playback?.id, content?.id, SettingsPageId.ABOUT),
                ),
            )
        } else {
            rootGroups
        }
    return TurtleSettingsModel(SettingsUiRegistry(pages, shown), openers)
}

// ---- Custom items ----------------------------------------------------------------------------

/** Turtle's palettes as swatches; choosing one re-skins the app at once (and is saved). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaletteGrid() {
    FlowRow(
        Modifier.fillMaxWidth().padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val selected = ShellPalettes.selected.id
        ShellPalettes.all.forEach { p -> Swatch(p, p.id == selected) { ShellPalettes.choose(p) } }
    }
}

/** The Infinity Mix's genres or moods as chips; a change is saved and re-mixes Up Next if the mix is playing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InfinityChips(mood: Boolean) {
    val controller = LocalPlaybackController.current
    val state by TurtleBridge.infinity.collectAsState()
    var picks by remember(state.genres) { mutableStateOf(state.genres.toSet()) }
    FlowRow(
        Modifier.fillMaxWidth().padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val toggle = { id: String ->
            val next = if (id in picks) picks - id else picks + id
            picks = next
            // YouTube categories picked in the Infinity sheet are kept, after Turtle's own chips.
            val ordered = orderedInfinityPicks(InfinityGenres.all.map { it.id }, next, state.genres)
            ShellInfinity.settingChanging()
            settingsScope.launch {
                TurtleBridge.setInfinityGenres(ordered)
                ShellInfinity.resteer(controller)
            }
        }
        InfinityGenres.all.filter { it.mood == mood }.forEach { genre ->
            SettingsGenreChip(genreName(genre.id), genre.id in picks) { toggle(genre.id) }
        }
        // The listener's YouTube picks show with the genres, so they can be taken out here too.
        if (!mood) {
            state.genres.filter { InfinityCategories.isCategory(it) }.forEach { id ->
                SettingsGenreChip(genreName(id), id in picks) { toggle(id) }
            }
        }
    }
}

@Composable
private fun SettingsGenreChip(label: String, on: Boolean, onClick: () -> Unit) {
    val c = Shell.colors
    val bg by animateColorAsState(if (on) c.accent else c.surface2, ShellMotion.emphasized())
    val fg by animateColorAsState(if (on) c.onAccent else c.ink, ShellMotion.emphasized())
    Row(
        Modifier.heightIn(min = 36.dp).clip(CircleShape).background(bg).border(1.dp, if (on) Color.Transparent else c.hairline, CircleShape)
            .shellPressable(onClick, label = label, focusShape = CircleShape).padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on) {
            Glyph(Glyphs.Check, fg, 14.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = Shell.type.body.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal), color = fg)
    }
}

/** The discovery dial (the same one as the player's Steer card). */
@Composable
private fun SteerItem() {
    Box(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 6.dp)) { SteerCard(Shell.colors.surface2) }
}

@Composable
private fun ExplainList(rows: List<Triple<ImageVector, String, String>>) {
    val c = Shell.colors
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        rows.forEach { (glyph, title, body) ->
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(c.surface3), contentAlignment = Alignment.Center) {
                    Glyph(glyph, c.accent, 18.dp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = Shell.type.body.copy(fontWeight = FontWeight.SemiBold), color = c.ink)
                    Spacer(Modifier.height(2.dp))
                    Text(body, style = Shell.type.bodySmall, color = c.ink2)
                }
            }
        }
    }
}

/** The note on a damaged turtle.db that was set aside, until the listener dismisses it. */
@Composable
private fun SetAsideNote(aside: TurtleDataSetAside) {
    val c = Shell.colors
    val dismiss = stringResource(Res.string.shell_data_set_aside_dismiss)
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(c.surface3), contentAlignment = Alignment.Center) {
                Glyph(Glyphs.Info, c.accent, 18.dp)
            }
            Spacer(Modifier.width(14.dp))
            Text(
                stringResource(Res.string.shell_data_set_aside, aside.day, aside.fileName),
                style = Shell.type.body,
                color = c.ink2,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .align(Alignment.End)
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .shellPressable({ ShellTurtleData.dismissSetAside() }, label = dismiss, focusShape = CircleShape)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(dismiss, style = Shell.type.label.copy(fontWeight = FontWeight.SemiBold), color = c.accent)
        }
    }
}

/** Turtle's logo, name and version. Three taps on the version turn on developer tools, as upstream's logo did. */
@Composable
private fun AboutHeader(appName: String, version: String, onSettingValueChanged: () -> Unit) {
    val c = Shell.colors
    var taps by remember { mutableIntStateOf(0) }
    var unlocked by remember { mutableStateOf(Settings.shared.devtoolsUnlocked) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painterResource(SharedRes.drawable.logo),
            contentDescription = null,
            modifier = Modifier.size(88.dp).clip(RoundedCornerShape(22.dp)),
        )
        Spacer(Modifier.height(14.dp))
        Text(appName, style = Shell.type.display.copy(fontSize = 30.sp, lineHeight = 32.sp), color = c.ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            version,
            style = Shell.type.label,
            color = c.ink2,
            modifier = Modifier.clip(CircleShape).shellPressable({
                if (!unlocked) {
                    taps += 1
                    if (taps >= 3) {
                        unlocked = true
                        Settings.shared.setDevtoolsEnabled(true)
                        onSettingValueChanged()
                    }
                }
            }, label = version, focusShape = CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
        )
        if (unlocked) {
            Spacer(Modifier.height(6.dp))
            IndexLabel(stringResource(Res.string.shell_set_devtools_on), color = c.accent)
        }
    }
}

/** One line of About's credits: a name, what they made, and where to find them. */
@Composable
private fun CreditRow(name: String, role: String, handle: String? = null, onClick: () -> Unit) {
    val c = Shell.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(10.dp))
            .shellPressable(onClick, label = name, focusShape = RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = Shell.type.body.copy(fontWeight = FontWeight.SemiBold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(role, style = Shell.type.bodySmall, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        handle?.let { Text(it, style = Shell.type.bodySmall, color = c.ink2, maxLines = 1) }
    }
}
