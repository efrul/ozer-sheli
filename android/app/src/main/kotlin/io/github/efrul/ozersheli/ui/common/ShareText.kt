package io.github.efrul.ozersheli.ui.common

import android.content.Context
import android.content.Intent

/** Opens the system's sheet of apps that take [text]. */
internal fun Context.shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.trim())
    startActivity(Intent.createChooser(send, null))
}
