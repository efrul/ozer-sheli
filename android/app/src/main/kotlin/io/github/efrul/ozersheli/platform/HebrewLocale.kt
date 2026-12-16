package io.github.efrul.ozersheli.platform

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Hebrew is the app's only UI language in v0.1 (ADR-0011). Activities and the assistant window wrap their context
 * so that library strings (date pickers, accessibility labels) are Hebrew too, whatever the device language.
 */
object HebrewLocale {
    val locale: Locale = Locale.forLanguageTag("he-IL")

    fun wrap(base: Context): Context {
        val current = base.resources.configuration
        if (current.locales.size() > 0 && current.locales[0].language in setOf("he", "iw")) return base
        val hebrew = locale // inside apply {}, `locale` would be Configuration's own deprecated field
        val config = Configuration(current).apply {
            setLocale(hebrew)
            setLayoutDirection(hebrew)
        }
        return base.createConfigurationContext(config)
    }

    /**
     * [text] as a left-to-right island inside Hebrew text (the Unicode isolates LRI…PDI), so that a version such as
     * "0.2.0-beta.1" is not reordered into "beta.1-0.2.0".
     */
    fun ltr(text: String): String = "\u2066$text\u2069"
}
