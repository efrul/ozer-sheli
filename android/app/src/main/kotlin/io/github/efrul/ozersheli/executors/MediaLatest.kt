package io.github.efrul.ozersheli.executors

import android.content.ClipData
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.CapabilityChecker
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.platform.MediaAccess
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.PhoneSongs
import io.github.efrul.ozersheli.platform.Screens
import io.github.efrul.ozersheli.platform.Unattended
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.time.Instant

/**
 * `media.latest { kind, share? }`: opens the newest photo, screenshot, video or recording of the phone in the app that
 * shows it, with `share` the system's share menu with it, or with `trash` Android's question whether to move it there → `text`, `what` ("התמונה האחרונה"), `when` ("היום
 * ב-14:32") and `name`. A photo is one that the camera took, when there is any, and not a picture that an app saved. Fails with [NONE] when there is nothing of the
 * kind, and for want of access to it with [MissingAccess.reason], which is asked for then: of photos, of videos and of
 * sounds each on its own, since Android 13.
 */
class MediaLatest(
    private val context: Context,
    private val capabilities: CapabilityChecker = CapabilityChecker(context),
    private val screens: Screens = Screens(context, capabilities),
    /** Android's own question whether the file may go to the trash; null before Android 11, which has none. */
    private val trashing: (Uri) -> IntentSender? = { uri ->
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            null
        } else {
            MediaStore.createTrashRequest(context.contentResolver, listOf(uri), true).intentSender
        }
    },
) : Builtin {
    override val id = "media.latest"

    /** The kinds, each with where Android's library has it, and how it is told from others there. */
    enum class Kind(
        val id: String,
        /** As the answer calls it. */
        val said: String,
        val library: Uri,
        val type: String,
        val access: String,
        /** The first of these that anything fits. */
        vararg val where: String,
    ) {
        PHOTO(
            "photo",
            "התמונה האחרונה",
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            "image/*",
            MediaAccess.PHOTOS,
            "$CAMERA AND NOT $SHOT",
            "NOT $SHOT",
        ),
        SCREENSHOT(
            "screenshot",
            "צילום המסך האחרון",
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            "image/*",
            MediaAccess.PHOTOS,
            SHOT,
        ),
        VIDEO(
            "video",
            "הסרטון האחרון",
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            "video/*",
            MediaAccess.VIDEOS,
            CAMERA,
            "1",
        ),
        RECORDING(
            "recording",
            "ההקלטה האחרונה",
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            "audio/*",
            PhoneSongs.ACCESS,
            RECORDED,
        ),
    }

    private class Found(val uri: Uri, val name: String, val at: Instant, val type: String)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val said = Args.string(args, "kind")
        val kind = Kind.entries.firstOrNull { it.id == said } ?: return BuiltinResult.fail("unknown kind: $said")
        if (!capabilities.hasPermission(kind.access)) {
            // The newest of the few that were chosen is not the newest there is.
            val some = kind != Kind.RECORDING && capabilities.hasPermission(MediaAccess.SOME)
            return BuiltinResult.fail((if (some) PREFIX_SOME else PREFIX) + MissingAccess.reason(kind.access))
        }
        val found = withContext(Dispatchers.IO) { kind.where.firstNotNullOfOrNull { newest(kind, it) } }
            ?: return BuiltinResult.fail(NONE)
        val at = found.at.atZone(context.zone)
        val whenTaken =
            Agenda.dayLabel(at.toLocalDate(), context.now.toLocalDate()) + " ב-" + HebrewDates.time(at.toLocalTime())
        val share = Args.bool(args, "share") == true
        val text = if (share) {
            "פתחתי את השיתוף של ${kind.said}, $whenTaken. נשאר לבחור למי."
        } else {
            "פתחתי את ${kind.said}, $whenTaken."
        }
        val data = mapOf("what" to kind.said, "name" to found.name, "when" to whenTaken, "text" to text)
        if (Args.bool(args, "trash") == true) return trash(found, data, context.dryRun)
        if (context.dryRun) return BuiltinResult(data = data)
        val intent = if (share) sending(found) else showing(found)
        return try {
            screens.open(intent, null, data)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BuiltinResult.fail("cannot open ${kind.id}: ${e.message}")
        }
    }

    /**
     * Android asks, with the picture before the eyes, and nothing moves before the answer. So there is no question of the
     * assistant's own, and no automation can do it. Before Android 11 the file is only opened, to be deleted there.
     */
    private suspend fun trash(found: Found, data: Map<String, Any?>, dryRun: Boolean): BuiltinResult {
        if (currentCoroutineContext()[Unattended] != null) return BuiltinResult.fail("media.latest: trash unattended")
        val what = "${data["what"]}, ${data["when"]}"
        val asks = data + ("text" to "$what: אנדרואיד שואל אם להעביר לאשפה.")
        if (dryRun) return BuiltinResult(data = asks)
        return try {
            val sender = withContext(Dispatchers.IO) { trashing(found.uri) }
            if (sender == null) {
                screens.open(showing(found), null, data + ("text" to "פתחתי את $what. למחוק אפשר משם."))
            } else {
                screens.ask(sender)
                BuiltinResult(data = asks)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BuiltinResult.fail("cannot trash: ${e.message}")
        }
    }

    private fun showing(found: Found) = Intent(Intent.ACTION_VIEW).setDataAndType(found.uri, found.type)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    private fun sending(found: Found): Intent {
        val send = Intent(Intent.ACTION_SEND).setType(found.type).putExtra(Intent.EXTRA_STREAM, found.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The menu itself reads the picture from here, to show it.
        send.clipData = ClipData.newRawUri(null, found.uri)
        return Intent.createChooser(send, context.getString(R.string.share_latest))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun newest(kind: Kind, where: String): Found? {
        val columns = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        val order = "${MediaStore.MediaColumns.DATE_ADDED} DESC, ${MediaStore.MediaColumns._ID} DESC"
        // Rows after the first are not read. A limit in the order is refused since Android 11.
        return context.contentResolver.query(kind.library, columns, where, null, order)?.use { row ->
            if (!row.moveToFirst()) return null
            Found(
                uri = ContentUris.withAppendedId(kind.library, row.getLong(0)),
                name = row.text(1).orEmpty(),
                at = Instant.ofEpochSecond(row.getLong(2)),
                type = row.text(3) ?: kind.type,
            )
        }
    }

    private fun Cursor.text(column: Int): String? = getString(column)?.ifBlank { null }

    companion object {
        /** What a failure for want of access begins with, for its own words ([io.github.efrul.ozersheli.assist.Failures]). */
        const val PREFIX = "latest: "
        const val PREFIX_SOME = "latest: of some, "
        const val NONE = "latest: none"
        private const val PATH = "_data"
        private const val CAMERA = "$PATH LIKE '%/DCIM/%'"

        /** Samsung keeps them in DCIM/Screenshots, and others in Pictures/Screenshots. */
        private const val SHOT = "$PATH LIKE '%/Screenshot%'"

        /** The folders of the recorders of phones: Recordings, Voice Recorder, Sounds, sound_recorder. */
        private const val RECORDED =
            "($PATH LIKE '%/Recordings/%' OR $PATH LIKE '%recorder/%' OR $PATH LIKE '%/Sounds/%')"
    }
}
