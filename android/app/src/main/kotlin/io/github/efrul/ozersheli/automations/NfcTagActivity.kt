package io.github.efrul.ozersheli.automations

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.automations.AutomationManager.Companion.watched
import io.github.efrul.ozersheli.builtins.PhoneEvents
import io.github.efrul.ozersheli.data.backup.Backups
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.Values
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The NFC tags that automations wait for, each by the name the user gave it in the request ("כשאני מצמיד את הטלפון לתג של
 * המטבח"). Which tag that is becomes known when an unknown one is tapped while an automation waits for a name that no
 * tag has yet: the tag gets the name. A name that no automation has any more is forgotten, so its tag can get another.
 * They are in the backup too (docs/platform/backup.md).
 */
class NfcTags(
    private val prefs: SharedPreferences,
    private val automations: suspend () -> List<SavedAutomation>,
    private val dispatch: suspend (Map<String, Any?>) -> List<String>,
) : Backups.NfcTagNames {
    /** What a tap came to. */
    sealed interface Tapped {
        /** The tag has just got its [name], and its automations run. */
        data class Learned(val name: String) : Tapped

        /** Automations run. */
        data object Ran : Tapped

        /** No automation waits for this tag. */
        data object Unknown : Tapped

        /** The number of this card is another one each time, as a phone's or a passport's is, so it cannot be known again. */
        data object Changing : Tapped
    }

    /** The tag with [id] was tapped. */
    suspend fun tapped(id: ByteArray): Tapped {
        val key = id.joinToString("") { "%02x".format(it) }
        val all = automations()
        forget(all)
        val known = prefs.getString(key, null)
        if (known != null) return if (ran(known)) Tapped.Ran else Tapped.Unknown
        val names = all.mapNotNull { saved -> saved.watched()?.takeIf { it["watch"] == PhoneEvents.NFC } }
            .mapNotNull { it["tag"]?.toString() }
        val taken = prefs.all.values.map { it.toString() }
        // The newest automation: the tag is being set up for it now.
        val free = names.lastOrNull { name -> taken.none { PhoneEvents.isTag(name, it) } }
        if (free == null) return if (ran(null)) Tapped.Ran else Tapped.Unknown
        if (changes(id)) return Tapped.Changing
        prefs.edit { putString(key, free) }
        ran(free)
        return Tapped.Learned(free)
    }

    private suspend fun ran(name: String?) = dispatch(mapOf("watch" to PhoneEvents.NFC, "tag" to name)).isNotEmpty()

    override suspend fun names(): Map<String, String> = called(automations())

    override fun replace(names: Map<String, String>) = prefs.edit {
        clear()
        names.forEach { (id, name) -> putString(id, name) }
    }

    /** Forgets the tags whose name is in no automation of [all]. */
    private fun forget(all: List<SavedAutomation>) {
        val gone = prefs.all.keys - called(all).keys
        if (gone.isNotEmpty()) prefs.edit { gone.forEach(::remove) }
    }

    /** The names of the tags that an automation of [all] calls, one that is off included. */
    private fun called(all: List<SavedAutomation>): Map<String, String> {
        val named = all.mapNotNull { AutomationManager.plan(it)?.trigger?.args?.get("tag") }
            .mapNotNull { Values.fromJson(it)?.toString() }
        return prefs.all.mapValues { (_, name) -> name.toString() }
            .filterValues { name -> named.any { PhoneEvents.isTag(it, name) } }
    }

    /** ISO 14443-3: an id of 4 bytes that starts with 08 is made up at each tap. */
    private fun changes(id: ByteArray) = id.isEmpty() || (id.size == RANDOM_SIZE && id[0] == RANDOM_START)

    private companion object {
        const val RANDOM_SIZE = 4
        const val RANDOM_START: Byte = 0x08
    }
}

/** Gets the NFC tags that are tapped while the phone is unlocked, hands them to [NfcTags] and closes at once. */
class NfcTagActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = tagId(intent)
        val graph = (application as? OzerApp)?.graph
        if (id != null && graph != null) {
            val app = applicationContext
            graph.appScope.launch {
                val said = when (val tapped = runCatching { graph.nfcTags.tapped(id) }.getOrNull()) {
                    is NfcTags.Tapped.Learned -> app.getString(R.string.nfc_learned, tapped.name)
                    NfcTags.Tapped.Unknown -> app.getString(R.string.nfc_unknown)
                    NfcTags.Tapped.Changing -> app.getString(R.string.nfc_changing)
                    NfcTags.Tapped.Ran, null -> return@launch
                }
                withContext(Dispatchers.Main) { Toast.makeText(app, said, Toast.LENGTH_LONG).show() }
            }
        }
        finish()
    }

    companion object {
        /** Lets tags open this only while an automation waits for one. */
        fun enable(context: Context, on: Boolean) = ReceiverSwitch.set(context, NfcTagActivity::class.java, on)

        /**
         * The id of the tag that the system tells of in [intent], or null. Other apps can open this activity too, since
         * the NFC service is one; that service always sends the tag itself, and an id alone is somebody else's.
         */
        internal fun tagId(intent: Intent?): ByteArray? {
            if (intent == null || intent.action !in ACTIONS) return null
            return IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java)?.id
        }

        private val ACTIONS = setOf(NfcAdapter.ACTION_TECH_DISCOVERED, NfcAdapter.ACTION_TAG_DISCOVERED)
    }
}
