package io.github.efrul.ozersheli.data.action

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * "מתי להציג" of a personal action (U17, docs/design/screens.md §17): when it goes up to "מתאים לעכשיו". Stored in
 * `PersonalAction.showWhen` as the conditions of `ozer-plan/1`, `{"if": [<condition>, …]}` (all of them), so they are
 * checked by the tools of automations. [Other] keeps conditions this version can't edit, as they are.
 */
sealed interface ShowWhen {
    /** No condition: it is in "גישה מהירה" or nowhere, never suggested. */
    data object Always : ShowWhen

    /** From [from] until [to] (the next day when [to] is earlier). */
    data class Hours(val from: LocalTime, val to: LocalTime) : ShowWhen

    data object Headphones : ShowWhen

    data object Car : ShowWhen

    data class Other(val json: String) : ShowWhen

    /** The stored JSON, or null for [Always]. */
    fun toJson(): String? = when (this) {
        Always -> null
        is Hours -> wrap(call(TIME, mapOf("from" to from.format(HH_MM), "to" to to.format(HH_MM))))
        Headphones -> wrap(call(HEADPHONES, emptyMap()))
        Car -> wrap(call(CAR, emptyMap()))
        is Other -> json
    }

    /** The condition alone, `{"call": …}` or `{"all": […]}`, as `conditions` of a plan. */
    fun condition(): String? {
        val json = toJson() ?: return null
        val items = (JSON.parseToJsonElement(json) as? JsonObject)?.get("if") as? JsonArray ?: return null
        return if (items.size == 1) items.single().toString() else buildJsonObject { put("all", items) }.toString()
    }

    companion object {
        const val TIME = "condition.time.between"
        const val HEADPHONES = "condition.headphones"
        const val CAR = "condition.car"

        /** [json] as [toJson] wrote it for several actions, by their ids; what does not read is left out. */
        fun parseAll(json: String?): Map<String, ShowWhen> {
            val root = json?.let { runCatching { JSON.parseToJsonElement(it) }.getOrNull() } as? JsonObject
            return root.orEmpty().mapValues { (_, value) -> parse(value.toString()) }.filterValues { it != Always }
        }

        /** The conditions of several actions, by their ids, as one text. */
        fun toJson(rules: Map<String, ShowWhen>): String = buildJsonObject {
            rules.forEach { (id, show) -> show.toJson()?.let { put(id, JSON.parseToJsonElement(it)) } }
        }.toString()

        /** The condition [call] with [args], as `ozer-plan/1` writes them, for one that is chosen from a list. */
        fun of(call: String, args: JsonObject): ShowWhen = parse(
            wrap(
                buildJsonObject {
                    put("call", call)
                    if (args.isNotEmpty()) put("args", args)
                },
            ),
        )

        private val JSON = Json { ignoreUnknownKeys = true }
        private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /** [json] as stored; [Always] for none, and [Other] for any shape this version does not edit. */
        fun parse(json: String?): ShowWhen {
            if (json.isNullOrBlank()) return Always
            val root = runCatching { JSON.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return Other(json)
            val items = root["if"] as? JsonArray ?: return Other(json)
            if (items.isEmpty()) return Always
            val one = items.singleOrNull() as? JsonObject ?: return Other(json)
            val args = one["args"] as? JsonObject
            fun arg(name: String) = args?.get(name)?.jsonPrimitive?.contentOrNull
            return when (one["call"]?.jsonPrimitive?.contentOrNull) {
                TIME -> {
                    val from = arg("from")?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                    val to = arg("to")?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                    if (from != null && to != null && args?.size == 2) Hours(from, to) else Other(json)
                }

                HEADPHONES -> if (args.isNullOrEmpty()) Headphones else Other(json)

                CAR -> if (args.isNullOrEmpty()) Car else Other(json)

                else -> Other(json)
            }
        }

        private fun call(name: String, args: Map<String, String>) = buildJsonObject {
            put("call", name)
            if (args.isNotEmpty()) put("args", buildJsonObject { args.forEach { (k, v) -> put(k, v) } })
        }

        private fun wrap(condition: JsonObject) = buildJsonObject {
            put("if", buildJsonArray { add(condition) })
        }.toString()
    }
}
