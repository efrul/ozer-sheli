package io.github.efrul.ozersheli.executors

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * `clipboard.read` ("מה העתקתי") → `found`, `copied` and `text`. Android lets an app read the clipboard only while its own
 * window is in front, as the assistant's is when it is asked. What the app that copied it marked as sensitive, such as a
 * password, is not said: the answer is spoken, and kept in the history.
 */
class ClipboardRead(private val context: Context) : Builtin {
    override val id = "clipboard.read"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult =
        withContext(Dispatchers.Main) {
            val clipboard = this@ClipboardRead.context.getSystemService(ClipboardManager::class.java)
            val sensitive = clipboard.primaryClipDescription?.let(::sensitive) == true
            val copied = if (sensitive) null else copied(clipboard)
            val text = when {
                sensitive -> "העתקתם משהו שסומן כרגיש, כמו סיסמה, ולכן לא אומרים אותו כאן."
                copied == null -> "לא מצאתי בלוח טקסט שהועתק."
                else -> "העתקתם: $copied"
            }
            BuiltinResult(data = mapOf("found" to (copied != null), "copied" to copied, "text" to text))
        }

    private fun copied(clipboard: ClipboardManager): String? {
        val clip = clipboard.primaryClip ?: return null
        return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).text?.toString()?.trim() }
            .filter { it.isNotEmpty() }.joinToString("\n").ifEmpty { null }
    }

    private fun sensitive(about: ClipDescription): Boolean {
        val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ClipDescription.EXTRA_IS_SENSITIVE
        } else {
            // What apps put there before Android 13 gave it a name.
            "android.content.extra.IS_SENSITIVE"
        }
        return about.extras?.getBoolean(key) == true
    }
}
