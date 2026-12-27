package io.github.efrul.ozersheli.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.MediaStore
import androidx.annotation.StringRes
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.engine.Availability
import io.github.efrul.ozersheli.engine.ChoiceStore
import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.skills.SkillRegistry

/**
 * What "ברירות מחדל" chooses (U28, docs/design/screens.md §12): the app a pack opens is the answer kept for its
 * param, as "תמיד בגוגל מפות" keeps it (docs/skills-system/pack-format.md §5.1). One row per kind. [MUSIC_KIND] is no
 * app, and is kept the same way.
 */
enum class DefaultAppKind(
    val toolId: String,
    val param: String,
    @StringRes val title: Int,
    /** What such an app takes, where the pack can open any app that takes it; null where only the pack's are known. */
    val opens: (() -> Intent)? = null,
    /** What the row says while nothing was chosen and the pack has no default. */
    @StringRes val unset: Int = R.string.settings_default_android,
    /** Whether an app is chosen, so only those that are on the phone are listed. */
    val apps: Boolean = true,
) {
    NAVIGATION(
        "navigate.to",
        "app",
        R.string.settings_default_navigation,
        { Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")) },
    ),
    MUSIC(
        "music.play",
        "player",
        R.string.settings_default_music,
        { Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) },
    ),

    /** What is played for a name alone, when the player does not tell: "תנגנו את ירושלים של זהב". */
    MUSIC_KIND(
        "music.play",
        "kind",
        R.string.settings_default_music_kind,
        unset = R.string.settings_default_music_kind_unset,
        apps = false,
    ),
    MESSAGES("sms.compose", "app", R.string.settings_default_messages),
    CALENDAR(
        "calendar.add",
        "app",
        R.string.settings_default_calendar,
        { Intent(Intent.ACTION_INSERT).setDataAndType(CalendarContract.Events.CONTENT_URI, EVENTS) },
    ),
    TIMER("timer.set", "app", R.string.settings_default_timer),
}

/** The type of a calendar's events, which an app that adds one takes. */
private const val EVENTS = "vnd.android.cursor.dir/event"

/** An app that can be chosen: its id in the pack's list or its package, and its name. */
data class DefaultAppOption(val id: String, val label: String)

/** One row of "ברירות מחדל": what can be chosen, what is chosen now, and how the key of the kept answer is named. */
data class DefaultAppChoice(
    val kind: DefaultAppKind,
    /** The key of [ChoiceStore]: "<pack>/<list>". */
    val key: String,
    /** The apps that are on the phone; without any, there is nothing to choose. */
    val options: List<DefaultAppOption>,
    /** What opens when nothing was chosen, as an id of [options]; null leaves it to Android. */
    val defaultId: String?,
    /** Whether "לשאול בכל פעם" can be chosen: the param has a question, and more than one app can answer it. */
    val canAsk: Boolean,
    /** The kept answer: an id of [options], [ChoiceStore.ASK], or null for the default. */
    val chosen: String? = null,
    /** Whether some app of the phone does it. */
    val possible: Boolean = true,
) {
    /** What the row says now: the chosen app, "asks", the default, or that the phone has no such app. */
    val current: Current
        get() = when {
            !possible -> Current.Nothing
            chosen == ChoiceStore.ASK && canAsk -> Current.Asks
            chosen != null && options.any { it.id == chosen } -> Current.App(options.first { it.id == chosen }.label)
            defaultId != null -> Current.App(options.firstOrNull { it.id == defaultId }?.label ?: defaultId)
            else -> Current.Android
        }

    sealed interface Current {
        data class App(val label: String) : Current

        data object Asks : Current

        data object Android : Current

        data object Nothing : Current
    }

    companion object {
        /**
         * The rows the installed packs allow, in [DefaultAppKind] order; a kind whose pack is missing is left out. Each
         * offers the apps of its pack that are [here], and then the [others] of the phone that the pack can open.
         * [nameOf] gives the name of an installed app by its package, as the phone writes it.
         */
        fun of(
            registry: SkillRegistry,
            kept: Map<String, String>,
            here: Availability,
            others: Map<DefaultAppKind, List<DefaultAppOption>> = emptyMap(),
            nameOf: (String) -> String? = { null },
        ): List<DefaultAppChoice> = DefaultAppKind.entries.mapNotNull { kind ->
            val registered = registry.tool(kind.toolId) ?: return@mapNotNull null
            val spec = registered.tool.params[kind.param] ?: return@mapNotNull null
            val list = spec.list ?: return@mapNotNull null
            val pack = registered.pack ?: return@mapNotNull null
            val key = "${pack.id}/$list"
            val known = HashSet<String>()
            val listed = here.choices(kind.toolId, kind.param).map { entry ->
                val packages = here.packages(kind.toolId, kind.param, entry.id)
                known += packages
                DefaultAppOption(entry.id, packages.firstNotNullOfOrNull(nameOf) ?: labelOf(entry))
            }
            val more = others[kind].orEmpty().filter { it.id !in known && here.takes(kind.toolId, kind.param, it.id) }
            val options = listed + more
            val default = here.default(kind.toolId, kind.param)
            DefaultAppChoice(
                kind = kind,
                key = key,
                options = options,
                // The pack's default may be an app that is not here, and then the first that is opens.
                defaultId = default?.let { id -> (options.firstOrNull { it.id == id } ?: options.firstOrNull())?.id },
                canAsk = spec.ask != null && options.size > 1,
                chosen = kept[key],
                possible = options.isNotEmpty() || (default == null && here.runs(kind.toolId)),
            )
        }

        /**
         * The name of an app in a list: its first name that is not said with "ב" ("בגוגל מפות" is the chip under the
         * question; "גוגל מפות" is the app), or the first name.
         */
        fun labelOf(entry: ListEntry): String =
            entry.synonyms.firstOrNull { !it.startsWith("ב") } ?: entry.synonyms.firstOrNull() ?: entry.id
    }
}
