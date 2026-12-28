package io.github.efrul.ozersheli.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.ui.navigation.AutomationsRoute
import io.github.efrul.ozersheli.ui.navigation.CustomizeRoute
import io.github.efrul.ozersheli.ui.navigation.HomeSetupRoute
import io.github.efrul.ozersheli.ui.navigation.PacksRoute
import io.github.efrul.ozersheli.ui.navigation.PhoneIconsRoute
import io.github.efrul.ozersheli.ui.skills.normalizeForSearch
import io.github.efrul.ozersheli.wiki.WikiFile
import kotlinx.serialization.Serializable

/**
 * The topics of settings (docs/design/screens.md §12, "הגדרות לפי נושאים", U27), in the order of the list. [HOME],
 * [DASHBOARD], [ICONS], [AUTOMATIONS] and [SKILLS] open screens of their own; the others are pages of settings.
 * [ADVANCED] is a page inside [PRIVACY] and [HEARING] inside [VOICE], and they are not in the list.
 */
enum class SettingsTopic(@DrawableRes val icon: Int, @StringRes val title: Int, val parent: SettingsTopic? = null) {
    VOICE(OzerIcons.Mic, R.string.settings_topic_voice),
    DEFAULTS(OzerIcons.Grid, R.string.settings_topic_defaults),
    HOME(OzerIcons.Palette, R.string.settings_topic_home),
    DASHBOARD(OzerIcons.Home, R.string.settings_topic_dashboard),
    ICONS(OzerIcons.Apps, R.string.settings_topic_icons),
    AUTOMATIONS(OzerIcons.Bolt, R.string.settings_topic_automations),
    CALENDAR(OzerIcons.Month, R.string.settings_topic_calendar),
    WIKI(OzerIcons.Book, R.string.settings_topic_wiki),
    SKILLS(OzerIcons.Extension, R.string.settings_topic_skills),
    PRIVACY(OzerIcons.Shield, R.string.settings_topic_privacy),
    ABOUT(OzerIcons.Info, R.string.settings_topic_about),
    ADVANCED(OzerIcons.Shield, R.string.settings_advanced, parent = PRIVACY),
    HEARING(OzerIcons.Mic, R.string.hearing_title, parent = VOICE),
    ;

    companion object {
        /** The groups of the list: how the assistant behaves, what it works with, and the app itself. */
        val groups: List<List<SettingsTopic>> = listOf(
            listOf(VOICE, DEFAULTS, HOME, DASHBOARD, ICONS),
            listOf(AUTOMATIONS, CALENDAR, WIKI, SKILLS),
            listOf(PRIVACY, ABOUT),
        )

        /**
         * Where the settings of a pack are ("התאמה" on a skill's page, docs/design/screens.md §8): the apps it opens,
         * the city of its times, the access it needs. Null for a pack with no settings of its own.
         */
        fun ofPack(id: String): SettingsTopic? = when (id) {
            "core.navigation", "core.music", "core.messages", "core.calendar", "core.calls" -> DEFAULTS
            "core.hebcal" -> CALENDAR
            "core.automation", "core.automation.device" -> AUTOMATIONS
            "core.notifications" -> PRIVACY
            "core.device" -> ADVANCED
            "core.assistant" -> VOICE
            "core.wiki" -> WIKI
            else -> null
        }
    }
}

/** What stands at the end of a topic's row: a count, a city, a version. Null where nothing short is worth saying. */
@Composable
fun topicValue(topic: SettingsTopic, state: SettingsUiState): String? = when (topic) {
    SettingsTopic.AUTOMATIONS -> when {
        state.automationsOn == 0 -> null
        state.automationsPaused -> stringResource(R.string.settings_topic_automations_paused)
        state.automationsOn == 1 -> stringResource(R.string.settings_topic_automations_one)
        else -> stringResource(R.string.settings_topic_automations_on, state.automationsOn)
    }

    SettingsTopic.CALENDAR -> state.zmanimCity.name.takeIf { it.isNotBlank() }

    SettingsTopic.WIKI -> (state.wiki as? WikiFile.Ready)?.let { fileSize(it.bytes) }

    SettingsTopic.SKILLS -> state.packs.takeIf { it > 0 }?.toString()

    SettingsTopic.ABOUT -> state.version.takeIf { it.isNotEmpty() }?.let(::ltr)

    else -> null
}

/** What a topic is missing, under its name in the error color, or null when all is well. */
@Composable
fun topicProblem(topic: SettingsTopic, state: SettingsUiState): String? = when (topic) {
    SettingsTopic.PRIVACY -> when (val missing = missingAccess(state)) {
        0 -> null
        1 -> stringResource(R.string.settings_topic_privacy_one)
        else -> stringResource(R.string.settings_topic_privacy_missing, missing)
    }

    SettingsTopic.WIKI -> when (state.wiki) {
        WikiFile.Gone -> stringResource(R.string.wiki_gone)
        WikiFile.Damaged -> stringResource(R.string.wiki_damaged)
        else -> null
    }

    else -> null
}

/**
 * How many accesses something in use is waiting for: the microphone, notifications, and what active automations need.
 * What is only offered (reading notifications, secure settings) is not missing.
 */
internal fun missingAccess(state: SettingsUiState): Int =
    listOf(!state.micGranted, !state.notificationsAllowed).count { it } + state.automationsMissing

/**
 * A setting a search can find (docs/design/screens.md §12): its title, the words of its explanation, and the topic it is
 * on. A search shows the matching titles, and one opens its topic.
 */
data class SettingsSearchEntry(@StringRes val title: Int, @StringRes val body: Int?, val topic: SettingsTopic)

/** Every setting a search finds, in the order of the topics. */
val SETTINGS_SEARCH: List<SettingsSearchEntry> = listOf(
    SettingsSearchEntry(R.string.settings_default_title, R.string.settings_default_body, SettingsTopic.VOICE),
    SettingsSearchEntry(R.string.settings_engine, null, SettingsTopic.VOICE),
    SettingsSearchEntry(R.string.settings_auto_listen, R.string.settings_auto_listen_body, SettingsTopic.VOICE),
    SettingsSearchEntry(R.string.settings_speak_replies, R.string.settings_speak_replies_body, SettingsTopic.VOICE),
    SettingsSearchEntry(R.string.settings_voice_devices, R.string.settings_voice_devices_body, SettingsTopic.VOICE),
    SettingsSearchEntry(
        R.string.settings_listen_after_question,
        R.string.settings_listen_after_question_body,
        SettingsTopic.VOICE,
    ),
    SettingsSearchEntry(R.string.settings_listening_sound, R.string.settings_listening_sound_body, SettingsTopic.VOICE),
    SettingsSearchEntry(
        R.string.settings_listening_vibration,
        R.string.settings_listening_vibration_body,
        SettingsTopic.VOICE,
    ),
    SettingsSearchEntry(R.string.settings_headset, null, SettingsTopic.VOICE),
    SettingsSearchEntry(R.string.settings_mic, R.string.settings_mic_body, SettingsTopic.VOICE),
    SettingsSearchEntry(R.string.hearing_title, R.string.hearing_what_body, SettingsTopic.HEARING),
    SettingsSearchEntry(R.string.settings_default_navigation, R.string.settings_default_apps, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_default_music, R.string.settings_default_apps, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_default_music_kind, R.string.settings_default_apps, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_default_messages, R.string.settings_default_apps, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_default_calendar, R.string.settings_default_apps, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_direct_calls, R.string.settings_direct_calls_body, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_find_phone, R.string.settings_find_phone_body, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_place_home, R.string.settings_places, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_place_work, R.string.settings_places, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.place_add, R.string.settings_places, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.customize_title, R.string.settings_appearance_body, SettingsTopic.HOME),
    SettingsSearchEntry(R.string.home_setup_order, R.string.home_arrange_title, SettingsTopic.DASHBOARD),
    SettingsSearchEntry(R.string.home_suggested, R.string.home_setup_suggested, SettingsTopic.DASHBOARD),
    SettingsSearchEntry(R.string.home_quick, R.string.home_setup_content, SettingsTopic.DASHBOARD),
    SettingsSearchEntry(R.string.home_stats, R.string.home_setup_content, SettingsTopic.DASHBOARD),
    SettingsSearchEntry(R.string.phone_icons_icons, R.string.phone_icons_hint, SettingsTopic.ICONS),
    SettingsSearchEntry(R.string.phone_icons_widgets, R.string.phone_icons_hint, SettingsTopic.ICONS),
    SettingsSearchEntry(R.string.settings_calendar_dates, R.string.settings_calendar_words, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.settings_calendar_pick, R.string.settings_calendar_words, SettingsTopic.CALENDAR),
    SettingsSearchEntry(
        R.string.settings_calendar_device,
        R.string.settings_calendar_device_body,
        SettingsTopic.CALENDAR,
    ),
    SettingsSearchEntry(
        R.string.settings_calendar_reminders,
        R.string.settings_calendar_reminders_body,
        SettingsTopic.CALENDAR,
    ),
    SettingsSearchEntry(R.string.alert_style_title, R.string.settings_alerts_words, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.settings_calendar_alert, null, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.settings_open_calendar, null, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.settings_zmanim_city, null, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.settings_zmanim_sun, R.string.settings_zmanim_height_body, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.settings_zmanim_height, R.string.settings_zmanim_height_label, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.settings_home_chip, null, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.settings_open_zmanim, null, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.automations_open, null, SettingsTopic.AUTOMATIONS),
    SettingsSearchEntry(R.string.automations_pause_all, R.string.automations_pause_all_body, SettingsTopic.AUTOMATIONS),
    SettingsSearchEntry(R.string.settings_listen, R.string.settings_listen_body, SettingsTopic.AUTOMATIONS),
    SettingsSearchEntry(R.string.wiki_pick, R.string.wiki_pick_body, SettingsTopic.WIKI),
    SettingsSearchEntry(R.string.wiki_download, R.string.wiki_download_words, SettingsTopic.WIKI),
    SettingsSearchEntry(R.string.packs_add, null, SettingsTopic.SKILLS),
    SettingsSearchEntry(R.string.onboarding_notifications, null, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_notifications, null, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_background, R.string.settings_background_body, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_private_locked, R.string.settings_private_locked_body, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_history, R.string.settings_history_body, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_open_history, R.string.settings_open_history_body, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_clear_history, null, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_root, R.string.settings_root_body, SettingsTopic.ADVANCED),
    SettingsSearchEntry(R.string.settings_root_log, null, SettingsTopic.ADVANCED),
    SettingsSearchEntry(R.string.settings_secure, null, SettingsTopic.ADVANCED),
    SettingsSearchEntry(R.string.settings_updates_row, null, SettingsTopic.ABOUT),
    SettingsSearchEntry(R.string.backup_save, R.string.backup_save_body, SettingsTopic.ABOUT),
    SettingsSearchEntry(R.string.backup_restore, R.string.backup_restore_body, SettingsTopic.ABOUT),
    SettingsSearchEntry(R.string.settings_onboarding, R.string.settings_onboarding_body, SettingsTopic.ABOUT),
    SettingsSearchEntry(R.string.changelog_title, R.string.changelog_body, SettingsTopic.ABOUT),
    SettingsSearchEntry(R.string.understanding_title, R.string.understanding_body, SettingsTopic.ABOUT),
    SettingsSearchEntry(R.string.licenses_title, R.string.licenses_body, SettingsTopic.ABOUT),
    SettingsSearchEntry(R.string.about_source, null, SettingsTopic.ABOUT),
    SettingsSearchEntry(R.string.settings_offline, R.string.settings_offline_body, SettingsTopic.ABOUT),
)

/**
 * The entries whose title or explanation has every word of [query], with [text] giving a resource's text. A topic's own
 * name finds all of its settings.
 */
fun searchSettings(query: String, text: (Int) -> String): List<SettingsSearchEntry> {
    val words = normalizeForSearch(query).split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return SETTINGS_SEARCH.filter { entry ->
        val topic = entry.topic.parent ?: entry.topic
        val haystack = normalizeForSearch(
            listOfNotNull(text(entry.title), entry.body?.let(text), text(topic.title), text(entry.topic.title))
                .joinToString(" "),
        )
        words.all { it in haystack }
    }
}

/** Settings opened at one topic ([SettingsTopic.name]): "התאמה" on a skill's page. */
@Serializable
data class SettingsTopicRoute(val topic: String)

/** Where the settings of a topic are: its page in the settings, or the screen of its own that some topics have. */
val SettingsTopic.route: Any
    get() = when (this) {
        SettingsTopic.HOME -> CustomizeRoute
        SettingsTopic.DASHBOARD -> HomeSetupRoute
        SettingsTopic.ICONS -> PhoneIconsRoute
        SettingsTopic.AUTOMATIONS -> AutomationsRoute
        SettingsTopic.SKILLS -> PacksRoute
        else -> SettingsTopicRoute(name)
    }

/** Opens the settings of [topic]. */
fun NavController.openSettings(topic: SettingsTopic) = navigate(topic.route)
