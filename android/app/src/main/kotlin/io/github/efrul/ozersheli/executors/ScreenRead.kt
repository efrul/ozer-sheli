package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.ScreenContent

/**
 * `screen.read`: the text of the screen the assistant was opened over → `text`, and `numbers` (the phone numbers in
 * it); since 0.5 also `addresses` and `address` (the first), and `gist`, the line a reminder "על זה" is about (U33).
 * Fails with "no screen content" when there is none: the window was opened from the app or a widget, or "use text
 * from screen" is off in the phone's assistant settings.
 */
class ScreenRead(private val screen: ScreenContent) : Builtin {
    override val id = "screen.read"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = screen.text ?: return BuiltinResult.fail("no screen content")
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
