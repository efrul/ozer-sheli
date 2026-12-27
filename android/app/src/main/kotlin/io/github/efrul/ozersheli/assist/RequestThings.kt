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
 * pack too: its contacts and apps by the type of the param, and the user's own lists, notes, automations and places by
 * what the builtin that it calls does with the name ([NAMES]), or by the names that the param takes ([KNOWN]). [chosen] are the answers the user asked to keep, since
 * what a tool calls depends on them.
 */
class RequestThings(
    private val registry: SkillRegistry,
    private val availability: Availability,
    private val chosen: Map<String, String> = emptyMap(),
) {
    /** What a request for [toolId] with [params] is about, each thing once. */
    fun of(toolId: String, params: Map<String, JsonElement>): List<NamedThing> {
        val registered = registry.tool(toolId) ?: return emptyList()
        val tool = registered.tool
        val typed = tool.params.mapNotNull { (name, spec) ->
            val said = params[name].text()
            val thing = when (spec.type) {
                ParamType.CONTACT -> Thing.CONTACT
                ParamType.APP -> Thing.APP
                else -> null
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
        val known = tool.params.mapNotNull { (name, spec) ->
            // Without `known_only` another name is understood too. An item of a list that stands for names is only them.
            val kinds = listOfNotNull(spec.known.takeIf { spec.knownOnly }) +
                registered.pack?.lists?.get(spec.list).orEmpty().mapNotNull { it.known }
            val thing = kinds.firstNotNullOfOrNull(KNOWN::get)
            params[name].text().takeIf { thing != null && it.isNotBlank() }?.let { NamedThing(thing!!, it, name) }
        }
        return (typed + called + known).distinctBy { it.thing to it.said }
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

    private companion object {
        /** What the arguments of the app's builtins name (docs/skills-system/builtins.md). */
        val NAMES: Map<String, List<Pair<String, Thing>>> = mapOf(
            "lists.show" to listOf("list" to Thing.LIST),
            "lists.remove" to listOf("list" to Thing.LIST, "item" to Thing.ITEM),
            "notes.search" to listOf("query" to Thing.NOTE),
            "notes.delete" to listOf("note" to Thing.NOTE),
            "automations.run" to listOf("name" to Thing.AUTOMATION),
            "automations.pause" to listOf("" to Thing.AUTOMATION),
            "automations.resume" to listOf("" to Thing.AUTOMATION),
            "reminders.complete" to listOf("text" to Thing.REMINDER),
            "places.saved" to listOf("place" to Thing.PLACE),
            "apps.open" to listOf("app" to Thing.APP),
            "apps.actions" to listOf("app" to Thing.APP),
        )

        /** What the names are of that a param is one of (`known`), beside what [NAMES] says of the builtins. */
        val KNOWN: Map<KnownKind, Thing> = mapOf(
            KnownKind.ARTISTS to Thing.ARTIST,
            KnownKind.LISTS to Thing.LIST,
            KnownKind.NOTES to Thing.NOTE,
            KnownKind.SHULS to Thing.SHUL,
        )

        /** A name said with this many digits is a number. */
        const val DIGITS = 3
    }
}
