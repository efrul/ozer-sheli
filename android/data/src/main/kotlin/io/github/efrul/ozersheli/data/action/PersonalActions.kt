package io.github.efrul.ozersheli.data.action

import io.github.efrul.ozersheli.data.db.ActionDao
import io.github.efrul.ozersheli.data.model.PersonalAction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Clock
import java.util.UUID

/**
 * The user's own actions (U17, ADR-0019), kept in the `actions` table of database version 7. Each is an [Action] like
 * the app's own, so every surface shows and runs it the same way. Ids start with [PREFIX], apart from the app's.
 */
class PersonalActions(private val dao: ActionDao, private val clock: Clock) {
    /** Every personal action that reads, as an [Action], in the user's order. */
    val actions: Flow<List<Action>> = dao.observeAll().map { rows -> rows.mapNotNull { it.toAction() } }

    /** "מתי להציג" of each personal action that has a condition, by id. */
    val showWhen: Flow<Map<String, ShowWhen>> = dao.observeAll().map { rows ->
        rows.mapNotNull { row -> ShowWhen.parse(row.showWhen).takeIf { it != ShowWhen.Always }?.let { row.id to it } }
            .toMap()
    }

    suspend fun all(): List<Action> = dao.all().mapNotNull { it.toAction() }

    suspend fun showWhenOf(id: String): ShowWhen = ShowWhen.parse(dao.get(id)?.showWhen)

    suspend fun get(id: String): Action? = dao.get(id)?.toAction()

    /**
     * The personal action whose name is [said], as a request in its own words (U17: "שלום בית"), or null. Spaces,
     * punctuation and letter case do not count, so speech and typing both find it.
     */
    suspend fun named(said: String): Action? {
        val key = nameKey(said).ifEmpty { return null }
        return all().firstOrNull { nameKey(it.label) == key }
    }

    /** Saves [action], shown [showWhen], under its id, or under a new one when it has none; returns the id. */
    suspend fun save(action: Action, showWhen: ShowWhen = ShowWhen.Always): String {
        val now = clock.millis()
        val id = action.id.takeIf { it.startsWith(PREFIX) } ?: (PREFIX + UUID.randomUUID())
        val (kind, target) = kindAndTarget(action.does)
        val existing = dao.get(id)
        if (existing == null) {
            dao.insert(
                PersonalAction(
                    id = id,
                    name = action.label.trim(),
                    icon = action.icon,
                    kind = kind,
                    target = target,
                    showWhen = showWhen.toJson(),
                    places = PersonalAction.PLACE_HOME,
                    position = dao.all().size,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        } else {
            dao.update(
                existing.copy(
                    name = action.label.trim(),
                    icon = action.icon,
                    kind = kind,
                    target = target,
                    showWhen = showWhen.toJson(),
                    updatedAt = now,
                ),
            )
        }
        return id
    }

    suspend fun delete(id: String) = dao.delete(id)

    companion object {
        /** The ids of personal actions; the app's own never start with it. */
        const val PREFIX = "my:"

        private val json = Json { ignoreUnknownKeys = true }

        private val notInName = Regex("""[\p{P}\s]+""")

        /** [name] as it is compared: words only, one space between them, in lower case. */
        fun nameKey(name: String): String = name.replace(notInName, " ").trim().lowercase()

        /** The row as an [Action], or null when it does not read: a kind or a target that a newer version wrote. */
        fun PersonalAction.toAction(): Action? {
            val target = target?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
            fun text(key: String): String? = target?.get(key)?.jsonPrimitive?.contentOrNull
            val does = when (kind) {
                PersonalAction.KIND_OPEN_SCREEN -> AppScreen.of(text("screen"))?.let { ActionDoes.OpenScreen(it) }

                PersonalAction.KIND_TOGGLE -> {
                    val args = target?.get("args") as? JsonObject
                    val setting = args?.get("setting")?.jsonPrimitive?.contentOrNull
                    val switch = if (text("tool") == TORCH_TOOL) {
                        Switch.TORCH
                    } else {
                        Switch.entries.firstOrNull {
                            it.setting != null && it.setting == setting
                        }
                    }
                    val set = when (args?.get("state")?.jsonPrimitive?.contentOrNull) {
                        "on" -> true
                        "off" -> false
                        else -> null
                    }
                    switch?.let { ActionDoes.Toggle(it, set) }
                }

                PersonalAction.KIND_LISTEN -> text("tool")?.let { ActionDoes.Listen(it) }

                PersonalAction.KIND_SAY -> text("text")?.takeIf { it.isNotBlank() }?.let { ActionDoes.Say(it) }

                PersonalAction.KIND_TYPE -> text("text")?.let { ActionDoes.Type(it) }

                PersonalAction.KIND_RUN_PLAN -> target?.let { ActionDoes.RunPlan(it.toString()) }

                else -> null
            } ?: return null
            return Action(id, name, icon ?: iconOf(does), does)
        }

        /** What [does] is stored as: the kind of `PersonalAction`, and its target as JSON. */
        fun kindAndTarget(does: ActionDoes): Pair<String, String?> = when (does) {
            is ActionDoes.OpenScreen ->
                PersonalAction.KIND_OPEN_SCREEN to buildJsonObject { put("screen", does.screen.id) }.toString()

            is ActionDoes.Toggle -> PersonalAction.KIND_TOGGLE to buildJsonObject {
                put("tool", if (does.switch == Switch.TORCH) TORCH_TOOL else SETTING_TOOL)
                put(
                    "args",
                    buildJsonObject {
                        does.switch.setting?.let { put("setting", it) }
                        put("state", JsonPrimitive(does.set?.let { if (it) "on" else "off" } ?: "toggle"))
                    },
                )
            }.toString()

            is ActionDoes.Listen ->
                PersonalAction.KIND_LISTEN to
                    buildJsonObject { put("tool", does.toolId) }.toString()

            is ActionDoes.Say -> PersonalAction.KIND_SAY to buildJsonObject { put("text", does.text) }.toString()

            is ActionDoes.Type -> PersonalAction.KIND_TYPE to buildJsonObject { put("text", does.prefill) }.toString()

            is ActionDoes.RunPlan -> PersonalAction.KIND_RUN_PLAN to does.plan
        }

        /** The icon of an action the user did not give one: that of what it does. */
        fun iconOf(does: ActionDoes): String = when (does) {
            is ActionDoes.OpenScreen -> ActionCatalog.all.firstOrNull { it.does == does }?.icon ?: "app"

            is ActionDoes.Toggle -> ActionCatalog.all.firstOrNull {
                (it.does as? ActionDoes.Toggle)?.switch == does.switch
            }?.icon ?: "settings"

            is ActionDoes.Listen -> does.toolId

            is ActionDoes.Say, is ActionDoes.Type, is ActionDoes.RunPlan -> "lightbulb"
        }

        private const val TORCH_TOOL = "torch.set"
        private const val SETTING_TOOL = "setting.switch"
    }
}
