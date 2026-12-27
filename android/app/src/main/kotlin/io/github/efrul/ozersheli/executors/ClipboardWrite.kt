package io.github.efrul.ozersheli.executors

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** `clipboard.write { text }`: copies the text, to paste in any app ("תעתיקו את התשובה"). */
class ClipboardWrite(private val context: Context) : Builtin {
    override val id = "clipboard.write"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = Args.string(args, "text")?.trim()?.ifEmpty { null } ?: return BuiltinResult.fail("missing text")
        val result = BuiltinResult(data = mapOf("copied" to text))
        if (context.dryRun) return result
        return withContext(Dispatchers.Main) {
            this@ClipboardWrite.context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText(null, text))
            result
        }
    }
}
