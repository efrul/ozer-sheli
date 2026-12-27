package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.ScreenContent
import io.github.efrul.ozersheli.platform.ScreenLook

/**
 * `screen.read`: the text of the screen under the assistant → `text`, and `numbers` (the phone numbers in it); since 0.5
 * also `addresses` and `address` (the first), and `gist`, the line a reminder "על זה" is about (U33). It fails with one
 * of the reasons of [ScreenLook].
 */
class ScreenRead(private val screen: ScreenLook) : Builtin {
    override val id = "screen.read"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val look = screen.text()
        val text = look.value ?: return BuiltinResult.fail(look.reason ?: ScreenLook.NO_TEXT)
        return BuiltinResult(
            data = mapOf(
                "text" to text,
                "numbers" to ScreenContent.phoneNumbers(text, limit = 5),
                "addresses" to ScreenContent.addresses(text),
                "address" to ScreenContent.addresses(text, limit = 1).firstOrNull(),
                "gist" to ScreenContent.gist(text),
            ),
        )
    }
}
