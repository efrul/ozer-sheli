package io.github.efrul.ozersheli.executors

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.ScreenContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter

/**
 * `screen.capture` (U65): saves the screenshot of the screen the assistant was opened over to Pictures/Screenshots, as
 * a PNG, through `MediaStore` (no permission from Android 10) → `name`, `uri`, `text`. Fails with "no screenshot" when
 * there is none: the window was opened from the app or a widget, or "use screenshot" is off in the phone's assistant
 * settings. Before Android 10 saving would need WRITE_EXTERNAL_STORAGE, which the app does not ask for, so it fails
 * with "needs android 10" there, and the tool says to use the side buttons. Never the camera.
 */
class ScreenCapture(private val context: Context, private val screen: ScreenContent) : Builtin {
    override val id = "screen.capture"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return BuiltinResult.fail(OLD_ANDROID)
        val shot = screen.screenshot ?: return BuiltinResult.fail("no screenshot")
        val name = "Screenshot_" + context.now.format(NAME) + "_ozer.png"
        if (context.dryRun) return BuiltinResult(data = mapOf("name" to name, "text" to SAVED))
        val uri = withContext(Dispatchers.IO) { save(shot, name) } ?: return BuiltinResult.fail("could not save")
        return BuiltinResult(data = mapOf("name" to name, "uri" to uri, "text" to SAVED))
    }

    /** The new image's uri, or null when it could not be written; nothing is left behind then. */
    private fun save(shot: Bitmap, name: String): String? = try {
        insert(shot, name)
    } catch (_: SecurityException) {
        null
    } catch (_: java.io.IOException) {
        null
    }

    private fun insert(shot: Bitmap, name: String): String? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Screenshots")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val written = try {
            resolver.openOutputStream(uri)?.use { shot.compress(Bitmap.CompressFormat.PNG, QUALITY, it) }
        } catch (e: java.io.IOException) {
            resolver.delete(uri, null, null)
            throw e
        }
        if (written != true) {
            resolver.delete(uri, null, null)
            return null
        }
        return uri.toString()
    }

    private companion object {
        val NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        const val SAVED = "שמרתי צילום מסך בתמונות."
        const val QUALITY = 100
        const val OLD_ANDROID = "needs android 10"
    }
}
