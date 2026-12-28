package io.github.efrul.ozersheli.ui.automations

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.Template
import io.github.efrul.ozersheli.executors.IntentSend
import io.github.efrul.ozersheli.platform.AndroidIntentLauncher
import io.github.efrul.ozersheli.platform.IntentText
import java.io.Serializable

/**
 * An intent as it is written by hand, each part as text: what other automation apps call by the same names, and what the
 * documentation of an app gives. [how] it goes is one of [IntentSend]'s. The form keeps it when the phone is turned.
 */
@Immutable
data class IntentDraft(
    val label: String = "",
    val how: String = IntentSend.SCREEN,
    /** `android.intent.action.VIEW`, or its last word. */
    val action: String = "",
    /** A link, or any other URI. */
    val data: String = "",
    val type: String = "",
    /** The app's package. */
    val app: String = "",
    /** The class in it: a screen, a receiver or a service. */
    val part: String = "",
    val categories: String = "",
    /** The names of the flags, or their number. */
    val flags: String = "",
    val extras: List<Extra> = emptyList(),
) : Serializable {
    /** The types of extras that an intent keeps as text ([IntentText]). */
    enum class Kind(@param:StringRes val label: Int) {
        TEXT(R.string.intent_extra_text),
        INT(R.string.intent_extra_int),
        LONG(R.string.intent_extra_long),
        FLOAT(R.string.intent_extra_float),
        DOUBLE(R.string.intent_extra_double),
        BOOLEAN(R.string.intent_extra_boolean),
    }

    @Immutable
    data class Extra(val name: String = "", val value: String = "", val kind: Kind = Kind.TEXT) : Serializable {
        /** Puts it into [intent]; false when the value is not of its [kind]. */
        internal fun putInto(intent: Intent): Boolean {
            val said = value.trim()
            when (kind) {
                Kind.TEXT -> intent.putExtra(name, value)
                Kind.INT -> intent.putExtra(name, said.toIntOrNull() ?: return false)
                Kind.LONG -> intent.putExtra(name, said.toLongOrNull() ?: return false)
                Kind.FLOAT -> intent.putExtra(name, said.toFloatOrNull() ?: return false)
                Kind.DOUBLE -> intent.putExtra(name, said.toDoubleOrNull() ?: return false)
                Kind.BOOLEAN -> intent.putExtra(name, said.toBoolean())
            }
            return true
        }
    }

    /** What keeps it from being sent, or null: something that does not read as what it should be, or too little. */
    @get:StringRes
    val problem: Int?
        get() = when {
            component == null -> R.string.intent_needs_app
            flagsValue == null -> R.string.intent_bad_flags
            extras.any { it.name.isNotBlank() && !it.putInto(Intent()) } -> R.string.intent_bad_number
            listOf(action, data, part).all(String::isBlank) -> R.string.intent_empty
            else -> null
        }

    /** The class, empty when none is named, or null when its app is missing. */
    private val component: List<ComponentName>?
        get() {
            val name = part.trim()
            return when {
                name.isEmpty() -> emptyList()
                '/' in name -> ComponentName.unflattenFromString(name)?.let(::listOf)
                app.isBlank() -> null
                else -> listOf(ComponentName(app.trim(), if (name.startsWith('.')) app.trim() + name else name))
            }
        }

    private val flagsValue: Int?
        get() = words(flags).fold(0 as Int?) { all, word ->
            val flag =
                AndroidIntentLauncher.flagValue(word) ?: runCatching { java.lang.Long.decode(word).toInt() }.getOrNull()
            if (all == null || flag == null) null else all or flag
        }

    /** The intent that is written, or null while there is a [problem]. */
    fun intent(): Intent? {
        if (problem != null) return null
        val uri = data.trim().ifEmpty { null }?.let(Uri::parse)
        val intent = Intent(
            full(action, ACTION).ifEmpty {
                if (uri !=
                    null
                ) {
                    Intent.ACTION_VIEW
                } else {
                    Intent.ACTION_MAIN
                }
            },
        )
        val mime = type.trim().ifEmpty { null }
        when {
            uri != null && mime != null -> intent.setDataAndType(uri, mime)
            uri != null -> intent.data = uri
            mime != null -> intent.type = mime
        }
        app.trim().ifEmpty { null }?.let(intent::setPackage)
        component?.firstOrNull()?.let(intent::setComponent)
        words(categories).forEach { intent.addCategory(full(it, CATEGORY)) }
        intent.addFlags(flagsValue ?: 0)
        extras.filter { it.name.isNotBlank() }.forEach { it.copy(name = it.name.trim()).putInto(intent) }
        return intent
    }

    /** The step that sends it. [name] is what it is called when no name was written. */
    fun call(name: String): PlanCall? = intent()?.let { intent ->
        PlanCall(
            AppSteps.INTENT,
            mapOf(
                "uri" to AppSteps.text(IntentText.of(intent)),
                AppSteps.HOW to AppSteps.text(how),
                "label" to AppSteps.text(label.trim().ifEmpty { name }),
            ),
        )
    }

    /**
     * This with [text] as its data. A whole intent that was copied from somewhere (`intent:#Intent;…;end`) fills all of
     * the form.
     */
    fun withData(text: String): IntentDraft {
        val whole = text.trim().takeIf { it.startsWith("intent:") && it.endsWith("end") }?.let(IntentText::read)
        return if (whole == null) copy(data = text) else of(whole, label, how)
    }

    companion object {
        private const val ACTION = "android.intent.action."
        private const val CATEGORY = "android.intent.category."

        /** Several words in one field, however they are parted. */
        private fun words(text: String): List<String> = text.split(' ', ',', '|', '\n').filter { it.isNotBlank() }

        /** `VIEW` is short for `android.intent.action.VIEW`, as the documentation writes it. */
        private fun full(name: String, start: String): String = name.trim().let {
            if (it.isEmpty() || '.' in it || it != it.uppercase()) it else start + it
        }

        /** The form of the intent that [call] sends. */
        fun of(call: PlanCall): IntentDraft {
            fun text(name: String) = call.args.text(name)?.let(Template::plain).orEmpty()
            val intent = IntentText.read(text("uri")) ?: return IntentDraft(label = text("label"))
            return of(intent, text("label"), text(AppSteps.HOW).ifEmpty { IntentSend.SCREEN })
        }

        private fun of(intent: Intent, label: String, how: String) = IntentDraft(
            label = label,
            how = how,
            action = intent.action.orEmpty(),
            data = intent.dataString.orEmpty(),
            type = intent.type.orEmpty(),
            app = intent.`package` ?: intent.component?.packageName.orEmpty(),
            part = intent.component?.className.orEmpty(),
            categories = intent.categories.orEmpty().joinToString(" "),
            flags = if (intent.flags == 0) "" else "0x" + Integer.toHexString(intent.flags),
            extras = intent.extras?.let { all ->
                all.keySet().sorted().mapNotNull { name ->
                    @Suppress("DEPRECATION")
                    val value = all.get(name)
                    val kind = when (value) {
                        is String -> Kind.TEXT
                        is Int, is Short, is Byte -> Kind.INT
                        is Long -> Kind.LONG
                        is Float -> Kind.FLOAT
                        is Double -> Kind.DOUBLE
                        is Boolean -> Kind.BOOLEAN
                        else -> null
                    }
                    kind?.let { Extra(name, value.toString(), it) }
                }
            }.orEmpty(),
        )
    }
}
