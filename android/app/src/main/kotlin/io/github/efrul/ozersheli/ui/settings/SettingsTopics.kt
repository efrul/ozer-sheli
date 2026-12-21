package io.github.efrul.ozersheli.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.ui.skills.normalizeForSearch
import kotlinx.serialization.Serializable

/**
 * The topics of settings (docs/design/screens.md §12, "הגדרות לפי נושאים", U27), in the order of the list. Each is a page
 * of its own. [ADVANCED] is a page inside [PRIVACY], and is not in the list.
 */
enum class SettingsTopic(@DrawableRes val icon: Int, @StringRes val title: Int, val parent: SettingsTopic? = null) {
    VOICE(OzerIcons.Mic, R.string.settings_topic_voice),
    DEFAULTS(OzerIcons.Grid, R.string.settings_topic_defaults),
    HOME(OzerIcons.Palette, R.string.settings_topic_home),
    CALENDAR(OzerIcons.Today, R.string.settings_topic_calendar),
    AUTOMATIONS(OzerIcons.Bolt, R.string.settings_topic_automations),
    SKILLS(OzerIcons.Sparkle, R.string.settings_topic_skills),
    PRIVACY(OzerIcons.Shield, R.string.settings_topic_privacy),
    ABOUT(OzerIcons.Update, R.string.settings_topic_about),
    ADVANCED(OzerIcons.Shield, R.string.settings_advanced, parent = PRIVACY),
    ;

    companion object {
        /** The topics of the list, without the pages inside them. */
        val listed: List<SettingsTopic> = entries.filter { it.parent == null }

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
            else -> null
        }
    }
}

/** The second line of a topic in the list: what is set there now, or what it holds. */
@Composable
fun topicSummary(topic: SettingsTopic, state: SettingsUiState): String = when (topic) {
    SettingsTopic.VOICE -> stringResource(
        when (state.voiceReplies) {
            VoiceReplies.ALWAYS -> R.string.settings_topic_voice_replies
            VoiceReplies.DEVICES -> R.string.settings_topic_voice_devices
            VoiceReplies.NEVER -> R.string.settings_topic_voice_silent
        },
    )

    SettingsTopic.DEFAULTS -> stringResource(
        if (state.directCalls) R.string.settings_topic_defaults_direct else R.string.settings_topic_defaults_body,
    )

    SettingsTopic.HOME -> stringResource(R.string.settings_topic_home_body)

    SettingsTopic.CALENDAR -> stringResource(R.string.settings_topic_calendar_body, cityLabel(state))

    SettingsTopic.AUTOMATIONS -> stringResource(
        if (state.automationsPaused) {
            R.string.settings_topic_automations_paused
        } else {
            R.string.settings_topic_automations_on
        },
    )

    SettingsTopic.SKILLS -> stringResource(
        R.string.settings_topic_skills_body,
        state.builtinPacks + state.importedPacks.size,
    )

    SettingsTopic.PRIVACY -> {
        val (given, all) = grants(state)
        stringResource(R.string.settings_topic_privacy_body, given, all)
    }

    SettingsTopic.ABOUT -> when (state.updateMode) {
        UpdateMode.OFF -> stringResource(R.string.settings_topic_about_off, ltr(state.version))
        else -> stringResource(R.string.settings_topic_about_body, ltr(state.version))
    }

    SettingsTopic.ADVANCED -> stringResource(
        if (state.secureSettings) R.string.settings_secure_on else R.string.settings_advanced_body,
    )
}

/** The access settings ask for, and how many of them were given: microphone, notifications, secure settings. */
internal fun grants(state: SettingsUiState): Pair<Int, Int> {
    val all = listOf(state.micGranted, state.notificationAccess, state.secureSettings)
    return all.count { it } to all.size
}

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
    SettingsSearchEntry(R.string.settings_default_navigation, R.string.settings_default_apps, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_default_music, R.string.settings_default_apps, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_default_messages, R.string.settings_default_apps, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_default_calendar, R.string.settings_default_apps, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_direct_calls, R.string.settings_direct_calls_body, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_place_home, null, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.settings_place_work, null, SettingsTopic.DEFAULTS),
    SettingsSearchEntry(R.string.customize_title, R.string.settings_appearance_body, SettingsTopic.HOME),
    SettingsSearchEntry(R.string.settings_zmanim_city, null, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.settings_home_chip, null, SettingsTopic.CALENDAR),
    SettingsSearchEntry(R.string.automations_open, null, SettingsTopic.AUTOMATIONS),
    SettingsSearchEntry(R.string.automations_pause_all, R.string.automations_pause_all_body, SettingsTopic.AUTOMATIONS),
    SettingsSearchEntry(R.string.settings_listen, R.string.settings_listen_body, SettingsTopic.AUTOMATIONS),
    SettingsSearchEntry(R.string.skills_all_skills, null, SettingsTopic.SKILLS),
    SettingsSearchEntry(R.string.settings_packs_import, R.string.settings_packs_import_body, SettingsTopic.SKILLS),
    SettingsSearchEntry(R.string.settings_notifications, null, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_private_locked, R.string.settings_private_locked_body, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_history, R.string.settings_history_body, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_open_history, R.string.settings_open_history_body, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_clear_history, null, SettingsTopic.PRIVACY),
    SettingsSearchEntry(R.string.settings_root, R.string.settings_root_body, SettingsTopic.ADVANCED),
    SettingsSearchEntry(R.string.settings_root_log, null, SettingsTopic.ADVANCED),
    SettingsSearchEntry(R.string.settings_secure, null, SettingsTopic.ADVANCED),
    SettingsSearchEntry(R.string.settings_updates_row, null, SettingsTopic.ABOUT),
    SettingsSearchEntry(R.string.settings_onboarding, R.string.settings_onboarding_body, SettingsTopic.ABOUT),
    SettingsSearchEntry(R.string.settings_version, null, SettingsTopic.ABOUT),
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
