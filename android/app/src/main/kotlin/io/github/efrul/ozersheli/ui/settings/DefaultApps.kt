package io.github.efrul.ozersheli.ui.settings

import androidx.annotation.StringRes
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.engine.ChoiceStore
import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.serialization.json.JsonPrimitive

/**
 * The apps "ברירות מחדל" chooses (U28, docs/design/screens.md §12): the app a pack opens is the answer kept for its
 * param, as "תמיד בגוגל מפות" keeps it (docs/skills-system/pack-format.md §5.1). One row per kind.
 */
enum class DefaultAppKind(val toolId: String, val param: String, @StringRes val title: Int) {
    NAVIGATION("navigate.to", "app", R.string.settings_default_navigation),
    MUSIC("music.play", "player", R.string.settings_default_music),
    MESSAGES("sms.compose", "app", R.string.settings_default_messages),
    CALENDAR("calendar.add", "app", R.string.settings_default_calendar),
    TIMER("timer.set", "app", R.string.settings_default_timer),
}

/** An app that can be chosen: its id in the pack's list, and its name. */
data class DefaultAppOption(val id: String, val label: String)

/** One row of "ברירות מחדל": what can be chosen, what is chosen now, and how the key of the kept answer is named. */
data class DefaultAppChoice(
    val kind: DefaultAppKind,
    /** The key of [ChoiceStore]: "<pack>/<list>". */
    val key: String,
    val options: List<DefaultAppOption>,
    /** The pack's own default when nothing is chosen, as an id of [options]; null leaves it to Android. */
    val defaultId: String?,
    /** Whether "לשאול בכל פעם" can be chosen: the param has a question. */
    val canAsk: Boolean,
    /** The kept answer: an id of [options], [ChoiceStore.ASK], or null for the default. */
    val chosen: String? = null,
) {
    /** What the row says now: the chosen app, "asks", or the default. */
    val current: Current
        get() = when {
            chosen == ChoiceStore.ASK && canAsk -> Current.Asks
            chosen != null && options.any { it.id == chosen } -> Current.App(options.first { it.id == chosen }.label)
            defaultId != null -> Current.App(options.firstOrNull { it.id == defaultId }?.label ?: defaultId)
            else -> Current.Android
        }

    sealed interface Current {
        data class App(val label: String) : Current

        data object Asks : Current

        data object Android : Current
    }

    companion object {
        /** The rows the installed packs allow, in [DefaultAppKind] order; a kind whose pack is missing is left out. */
        fun of(registry: SkillRegistry, kept: Map<String, String>): List<DefaultAppChoice> =
            DefaultAppKind.entries.mapNotNull { kind ->
                val registered = registry.tool(kind.toolId) ?: return@mapNotNull null
                val spec = registered.tool.params[kind.param] ?: return@mapNotNull null
                val list = spec.list ?: return@mapNotNull null
                val entries = registry.listEntries(kind.toolId, kind.param).orEmpty()
                if (entries.isEmpty()) return@mapNotNull null
                val pack = registered.pack ?: return@mapNotNull null
                val key = "${pack.id}/$list"
                DefaultAppChoice(
                    kind = kind,
                    key = key,
                    options = entries.map { DefaultAppOption(it.id, labelOf(it)) },
                    defaultId = (spec.default as? JsonPrimitive)?.takeIf { it.isString }?.content,
                    canAsk = spec.ask != null,
                    chosen = kept[key],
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
