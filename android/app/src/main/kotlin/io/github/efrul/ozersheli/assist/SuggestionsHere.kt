package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.suggest.SuggestionFit
import io.github.efrul.ozersheli.data.suggest.SuggestionRanker
import io.github.efrul.ozersheli.executors.ListsAdd
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.skills.ParamValues
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * Which suggestions have something to do on this phone: the shopping list when there is one, music when there is a
 * player, the torch when there is a flash, and a request learned from history while its tool runs here and what it
 * names is still here ([RequestThings]). The request is read once, which has to wait for the packs, and what it names is
 * looked for each time.
 */
class SuggestionsHere(private val graph: AppGraph, private val things: PhoneThings = ThingsHere(graph)) :
    SuggestionFit {
    /** What the learned requests name, by their words and the packs they were read with. */
    private val read = ConcurrentHashMap<Pair<Int, String>, List<NamedThing>>()

    override suspend fun known(action: Action): Boolean? {
        val text = learned(action) ?: return builtIn(action)
        if (deletes(action.icon)) return false
        return read[key(text)]?.let { here(action.icon, it) }
    }

    override suspend fun fits(action: Action): Boolean {
        val text = learned(action) ?: return builtIn(action)
        if (deletes(action.icon)) return false
        val key = key(text)
        return here(action.icon, read[key] ?: named(text, action.icon).also { read[key] = it })
    }

    /** An action of the app itself. */
    private suspend fun builtIn(action: Action): Boolean = when (val does = action.does) {
        is ActionDoes.OpenScreen ->
            does.screen != AppScreen.SHOPPING_LIST || things.has(Thing.LIST, ListsAdd.DEFAULT_LIST)

        is ActionDoes.Toggle -> does.switch != Switch.TORCH || graph.capabilities.hasTorch

        is ActionDoes.Say -> action.id != ActionCatalog.MEDIA || graph.appIndex.hasPlayer()

        else -> true
    }

    /** The words of an action that was learned from history; the ranking gives it the tool that ran as its icon. */
    private fun learned(action: Action): String? = (action.does as? ActionDoes.Say)?.text
        ?.takeIf { action.id.startsWith(SuggestionRanker.LEARNED_PREFIX) && '.' in action.icon }

    /** "לבטל את כל התזכורות" was wanted then. As one tap on the dashboard it is only a way to lose things. */
    private fun deletes(toolId: String): Boolean =
        toolId.substringAfter('.').let { it.startsWith("delete") || it.startsWith("cancel") } ||
            toolId == "alarm.dismiss_all"

    private fun key(text: String) = graph.packStore.revision.value to text

    private suspend fun here(toolId: String, named: List<NamedThing>): Boolean = withContext(Dispatchers.IO) {
        graph.availability().runs(toolId) && named.all { things.has(it.thing, it.said, it.within) }
    }

    /** What [text] names as a request for [toolId]; nothing when it is now read as something else. */
    private suspend fun named(text: String, toolId: String): List<NamedThing> = withContext(Dispatchers.IO) {
        val packs = graph.engineFactory.loadRegistry()
        val context = RecognitionContext(
            LocalDateTime.now(graph.clock),
            kinds = setOf(IntentKind.ACTION, IntentKind.QUERY),
        )
        val best = packs.recognizer.recognize(text, context).firstOrNull { it.toolId == toolId }
            ?: return@withContext emptyList()
        RequestThings(packs.registry, graph.availability(), graph.settings.keptAnswers.first())
            .of(toolId, ParamValues.toJson(best.params))
    }
}
