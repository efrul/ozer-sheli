package io.github.efrul.ozersheli.platform

import android.content.Intent
import java.net.URISyntaxException

/**
 * An intent as the text that a step of a plan keeps (`intent.send`): Android's own intent URI,
 * `intent:#Intent;action=…;end`, which launchers keep shortcuts in too. It holds the action, the data, the type, the
 * categories, the app and its component, the flags, and extras of simple types; an extra of any other type is lost.
 */
object IntentText {
    fun of(intent: Intent): String = intent.toUri(Intent.URI_INTENT_SCHEME)

    /**
     * The intent that [text] says, or null when it says none. A plain link ("https://…", "geo:…") is what opens it.
     * Android leaves out the flags that lend a file of ours to whoever gets the intent, and a selector, which would
     * send it elsewhere than it says, is taken away.
     */
    fun read(text: String): Intent? {
        val said = text.trim().ifEmpty { return null }
        val intent = try {
            Intent.parseUri(said, Intent.URI_INTENT_SCHEME)
        } catch (_: URISyntaxException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        intent.selector = null
        return intent
    }
}
