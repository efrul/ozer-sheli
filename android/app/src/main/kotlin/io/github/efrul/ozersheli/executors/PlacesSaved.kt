package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.assist.called
import io.github.efrul.ozersheli.assist.where
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/**
 * `places.saved { place }`, for `home`, `work`, or a place the user added, by its id or its name → `place` (the id),
 * `address` (as the user wrote it, or "latitude,longitude" when only the position was saved), `label` ("הבית"), `to`
 * ("הביתה"), `geo` (`geo:0,0?q=…`, for a map app), `point` ("latitude,longitude(name)", or the address of one without a
 * position), and `latitude` and `longitude` when the position was saved. Fails with `places.saved: none` when nothing was
 * saved for it, so the tool says its `he.fail` (docs/skills-system/builtins.md).
 */
class PlacesSaved(private val places: suspend () -> List<SavedPlace>) : Builtin {
    override val id = "places.saved"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val said = Args.string(args, "place") ?: return BuiltinResult.fail("missing place")
        val place = places().called(said) ?: return BuiltinResult.fail("places.saved: unknown place '$said'")
        val where = place.where ?: return BuiltinResult.fail("places.saved: none")
        return BuiltinResult(
            data = buildMap {
                put("place", place.id)
                put("address", where)
                put("label", place.words.name)
                put("to", place.words.to)
                put("geo", "geo:0,0?q=" + android.net.Uri.encode(where))
                put("point", place.position?.let { "$it(${place.words.name})" } ?: where)
                place.position?.let {
                    put("latitude", it.latitude)
                    put("longitude", it.longitude)
                }
            },
        )
    }
}
