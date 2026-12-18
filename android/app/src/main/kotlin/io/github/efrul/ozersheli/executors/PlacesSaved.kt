package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/**
 * `places.saved { place: home | work }` → `address` (as the user wrote it in the settings), `label` ("הבית"), `to`
 * ("הביתה") and `geo` (`geo:0,0?q=…`, for a map app). Fails with `places.saved: none` when no address was saved, so the
 * tool says its `he.fail` (docs/skills-system/builtins.md).
 */
class PlacesSaved(private val addresses: suspend () -> Map<String, String?>) : Builtin {
    override val id = "places.saved"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val place = Args.string(args, "place") ?: return BuiltinResult.fail("missing place")
        val words = WORDS[place] ?: return BuiltinResult.fail("places.saved: unknown place '$place'")
        val address = addresses()[place]?.trim()?.takeIf { it.isNotEmpty() }
            ?: return BuiltinResult.fail("places.saved: none")
        return BuiltinResult(
            data = mapOf(
                "place" to place,
                "address" to address,
                "label" to words.first,
                "to" to words.second,
                "geo" to "geo:0,0?q=" + android.net.Uri.encode(address),
            ),
        )
    }

    private companion object {
        /** The place's name and where to: "הבית" and "הביתה". */
        val WORDS = mapOf("home" to ("הבית" to "הביתה"), "work" to ("העבודה" to "לעבודה"))
    }
}
