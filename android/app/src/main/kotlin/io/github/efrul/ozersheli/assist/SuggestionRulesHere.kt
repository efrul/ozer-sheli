package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.suggest.SuggestionRules
import io.github.efrul.ozersheli.engine.ConditionNode
import io.github.efrul.ozersheli.engine.parts
import io.github.efrul.ozersheli.platform.HebrewDates

/** "מתי להציע" on this phone: the engine checks it, with the tools that check the conditions of automations. */
class SuggestionRulesHere(private val graph: AppGraph) : SuggestionRules {
    override suspend fun holds(show: ShowWhen): Boolean? = ActionPlans.conditions(show)?.let { graph.engine.holds(it) }

    override suspend fun why(show: ShowWhen): String {
        val context = graph.context
        return when (show) {
            is ShowWhen.Hours -> context.getString(R.string.action_when_hours_short, HebrewDates.time(show.to))
            ShowWhen.Headphones -> context.getString(R.string.action_when_headphones_short)
            ShowWhen.Car -> context.getString(R.string.action_when_car_short)
            ShowWhen.Always -> ""
            is ShowWhen.Other -> words(show) ?: context.getString(R.string.action_when_other_short)
        }
    }

    /** The condition in its own words ("כשהמסך דולק"), when it is one. */
    private suspend fun words(show: ShowWhen): String? {
        val one = ActionPlans.conditions(show)?.conditions.parts().singleOrNull() as? ConditionNode.Call
        return one?.let { graph.engine.describe(it.call) }
    }
}
