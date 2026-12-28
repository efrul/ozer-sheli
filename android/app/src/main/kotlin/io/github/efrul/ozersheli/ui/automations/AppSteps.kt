package io.github.efrul.ozersheli.ui.automations

import io.github.efrul.ozersheli.engine.EntityValue
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.Template
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.platform.AppOffer
import io.github.efrul.ozersheli.platform.PhoneSetting
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What a step of an automation does in another app, as a call of the packs' tools: `apps.open`, `intent.send` and
 * `settings.open` (docs/platform/automation.md §10). What an app wrote may have braces, which are a plan's own, so every
 * text goes in as a [Template.literal].
 */
object AppSteps {
    const val OPEN = "apps.open"

    /** "תפעילו וייז", which opens an app as [OPEN] does. */
    const val START = "apps.start"
    const val SETTING = "settings.open"
    const val INTENT = "intent.send"

    /** The argument of [INTENT] that only an intent written by hand has: a screen that was picked needs none. */
    const val HOW = "how"

    /** Opens [app]. It is kept by its package, and told by its name. */
    fun open(app: AppEntry): PlanCall = PlanCall(
        OPEN,
        mapOf("app" to JsonObject(mapOf("query" to text(app.label), EntityValue.WHERE to text(app.id)))),
    )

    /** Opens [offer] of [app], which is told with the name of the app: "אמא (וואטסאפ)". */
    fun offer(app: AppEntry, offer: AppOffer): PlanCall {
        val name = offer.label.ifBlank { app.label }
        val label = if (app.label in name) name else "$name (${app.label})"
        return PlanCall(INTENT, mapOf("uri" to text(offer.intent), "label" to text(label)))
    }

    fun setting(setting: PhoneSetting): PlanCall = PlanCall(SETTING, mapOf("setting" to JsonPrimitive(setting.id)))

    /** Whether [call] sends an intent that was written by hand. */
    fun isByHand(call: PlanCall): Boolean = call.call == INTENT && HOW in call.args

    internal fun text(text: String) = JsonPrimitive(Template.literal(text))
}
