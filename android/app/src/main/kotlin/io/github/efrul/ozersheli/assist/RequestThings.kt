package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.engine.Availability
import io.github.efrul.ozersheli.engine.BuiltinCall
import io.github.efrul.ozersheli.engine.Scope
import io.github.efrul.ozersheli.engine.Template
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.executors.ListsAdd
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.ParamType
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * One of the phone's things that a request is about: [said] is its name in the request, blank when the request only
 * needs one to be there ("תמחקו פתק"). [param] is the param that says the name, null when the pack itself does.
 * [within] is the list of an item.
 */
data class NamedThing(val thing: Thing, val said: String, val param: String? = null, val within: String? = null)

/**
 * What the requests of a tool are about, by the pack's data and not by the tool's id, so that it holds for an imported
 * pack too: its contacts and apps by the type of the param, the names it takes only when the phone knows them
 * ([NAMES_ONLY]), and the user's own lists, notes, automations and places by what the builtin that it calls does with the
 * name ([NAMES]). [chosen] are the answers the user asked to keep, since
 * what a tool calls depends on them.
 */
class RequestThings(
    private val registry: SkillRegistry,
    private val availability: Availability,
    private val chosen: Map<String, String> = emptyMap(),
) {
    /** What a request for [toolId] with [params] is about, each thing once. */
    fun of(toolId: String, params: Map<String, JsonElement>): List<NamedThing> {
        val tool = registry.tool(toolId)?.tool ?: return emptyList()
        val typed = tool.params.mapNotNull { (name, spec) ->
            val said = params[name].text()
            val thing = when (spec.type) {
                ParamType.CONTACT -> Thing.CONTACT
                ParamType.APP -> Thing.APP
                ParamType.ENUM -> Thing.SHUL.takeIf { registry.takesShuls(toolId, name) }
                else -> NAMES_ONLY[spec.known].takeIf { spec.knownOnly }
            }
            // A number is dialed as it is.
            if (thing == null || said.isBlank() ||
                said.count(Char::isDigit) >= DIGITS
            ) {
                null
            } else {
                NamedThing(thing, said, name)
            }
        }
        val scope = Scope(tool.params.mapValues { (name, spec) -> Values.fromJson(params[name] ?: spec.default) })
        val called = availability.calls(toolId, chosen, params).flatMap { call ->
            NAMES[call.builtin].orEmpty().mapNotNull { (arg, thing) -> named(call, arg, thing, scope) }
        }
        return (typed + called).distinctBy { it.thing to it.said }
    }

    /** What [arg] of [call] says; null when it depends on what the steps before it answer. */
    private fun named(call: BuiltinCall, arg: String, thing: Thing, scope: Scope): NamedThing? {
        fun said(name: String): String? {
            val value = (call.args[name] as? JsonPrimitive)?.content ?: return ""
            return runCatching { Template.parse(value).render(scope) }.getOrNull()?.trim()
        }
        val said = said(arg) ?: return null
        val param = (call.args[arg] as? JsonPrimitive)?.content
            ?.let { runCatching { Template.parse(it) }.getOrNull() }
            ?.takeIf { it.isWholeValue }?.placeholders?.single()?.root
        // The lists' tools take the shopping list when none is named.
        val list = if (thing == Thing.LIST ||
            thing == Thing.ITEM
        ) {
            said("list")?.ifEmpty { ListsAdd.DEFAULT_LIST }
        } else {
            null
        }
        return when (thing) {
            Thing.LIST -> NamedThing(thing, list.orEmpty(), param.takeIf { said.isNotEmpty() })
            Thing.ITEM -> NamedThing(thing, said, param, within = list)
            else -> NamedThing(thing, said, param.takeIf { said.isNotEmpty() })
        }
    }

    /** The words of a param: a contact that was read from a request is written with what it was called by. */
    private fun JsonElement?.text(): String = when (this) {
        is JsonPrimitive -> content
        is JsonObject -> this["query"].text()
        else -> ""
    }

    /** Whether [param] of [toolId] is one of the user's synagogues (`known: shuls`, ADR-0024). */
    private fun SkillRegistry.takesShuls(toolId: String, param: String): Boolean {
        val tool = tool(toolId) ?: return false
        val list = tool.tool.params[param]?.list ?: return false
        return tool.pack?.lists?.get(list).orEmpty().any { it.known == KnownKind.SHULS }
    }

    private companion object {
        /** What a param of names that the phone knows (`known_only`) is: a request with another one is not understood. */
        val NAMES_ONLY = mapOf(
            KnownKind.LISTS to Thing.LIST,
            KnownKind.NOTES to Thing.NOTE,
            KnownKind.ARTISTS to Thing.ARTIST,
        )

        /** What the arguments of the app's builtins name (docs/skills-system/builtins.md). */
        val NAMES: Map<String, List<Pair<String, Thing>>> = mapOf(
            "lists.show" to listOf("list" to Thing.LIST),
            "lists.remove" to listOf("list" to Thing.LIST, "item" to Thing.ITEM),
            "notes.search" to listOf("query" to Thing.NOTE),
            "notes.delete" to listOf("note" to Thing.NOTE),
            "automations.run" to listOf("name" to Thing.AUTOMATION),
            "automations.delete" to listOf("name" to Thing.AUTOMATION),
            "automations.pause" to listOf("" to Thing.AUTOMATION),
            "automations.resume" to listOf("" to Thing.AUTOMATION),
            "reminders.complete" to listOf("text" to Thing.REMINDER),
            "places.saved" to listOf("place" to Thing.PLACE),
            "minyanim.next" to listOf("" to Thing.SHUL),
            "minyanim.remind" to listOf("" to Thing.SHUL),
            "minyanim.change" to listOf("" to Thing.SHUL),
            "minyanim.remove" to listOf("" to Thing.SHUL),
            "apps.open" to listOf("app" to Thing.APP),
            "apps.actions" to listOf("app" to Thing.APP),
        )

        /** A name said with this many digits is a number. */
        const val DIGITS = 3
    }
}
