package io.github.efrul.ozersheli.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** What a call was, for the assistant's answer. A call that went to voicemail counts as missed. */
enum class CallKind { INCOMING, OUTGOING, MISSED, REJECTED, BLOCKED }

/**
 * One call of the call log: [name] as the dialer cached it from the contacts (null when the number is not a contact),
 * [number] as dialed, or null when it was withheld.
 */
data class CallEntry(
    val name: String?,
    val number: String?,
    val kind: CallKind,
    val at: LocalDateTime,
    val durationSeconds: Long = 0,
)

/** Where `calllog.last` reads calls from: the phone's call log, or a fake in tests. */
interface CallHistory {
    fun canRead(): Boolean

    /** The latest calls, newest first, up to [limit]. */
    suspend fun recent(limit: Int): List<CallEntry>
}

/**
 * Reads the phone's call log (`READ_CALL_LOG`, which the assistant role grants on Android 10 and later;
 * docs/platform/assistant.md §4.1). Names come from the log's cached contact name, so the contacts permission is not
 * needed.
 */
class CallLogReader(private val context: Context, private val zone: () -> ZoneId) : CallHistory {
    override fun canRead(): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
        PackageManager.PERMISSION_GRANTED

    override suspend fun recent(limit: Int): List<CallEntry> = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext emptyList()
        val uri = CallLog.Calls.CONTENT_URI.buildUpon()
            .appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, limit.toString())
            .build()
        val zone = zone()
        val result = mutableListOf<CallEntry>()
        context.contentResolver.query(uri, PROJECTION, null, null, "${CallLog.Calls.DATE} DESC")?.use { c ->
            while (c.moveToNext() && result.size < limit) {
                val kind = kindOf(c.getInt(2)) ?: continue
                val withheld = c.getInt(5) != CallLog.Calls.PRESENTATION_ALLOWED
                result += CallEntry(
                    name = c.getString(1)?.trim()?.takeIf { it.isNotEmpty() }?.let(ContactName::said),
                    number = c.getString(0)?.trim()?.takeIf { it.isNotEmpty() && !withheld },
                    kind = kind,
                    at = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(3)), zone),
                    durationSeconds = c.getLong(4),
                )
            }
        }
        result
    }

    private fun kindOf(type: Int): CallKind? = when (type) {
        // Answered on another device of the same account is still answered.
        CallLog.Calls.INCOMING_TYPE, CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> CallKind.INCOMING

        CallLog.Calls.OUTGOING_TYPE -> CallKind.OUTGOING

        CallLog.Calls.MISSED_TYPE, CallLog.Calls.VOICEMAIL_TYPE -> CallKind.MISSED

        CallLog.Calls.REJECTED_TYPE -> CallKind.REJECTED

        CallLog.Calls.BLOCKED_TYPE -> CallKind.BLOCKED

        else -> null
    }

    private companion object {
        val PROJECTION = arrayOf(
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.NUMBER_PRESENTATION,
        )
    }
}
