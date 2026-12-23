package io.github.efrul.ozersheli.surfaces

import android.content.Context
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat

/**
 * Asks the launcher to put [shortcut] on the home screen; false when it would not ask. One that is there already gets
 * the name and the icon of [shortcut] first: Android asks about it as it knows it, and not as it is given now.
 */
fun Context.pinShortcut(shortcut: ShortcutInfoCompat): Boolean = runCatching {
    if (!ShortcutManagerCompat.isRequestPinShortcutSupported(this)) return false
    ShortcutManagerCompat.updateShortcuts(this, listOf(shortcut))
    ShortcutManagerCompat.requestPinShortcut(this, shortcut, null)
}.getOrDefault(false)
