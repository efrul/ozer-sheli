package io.github.efrul.ozersheli.platform

import android.Manifest
import android.os.Build

/** What lets the assistant see the photos of the phone, and its videos. Until Android 12 one access is for all files. */
object MediaAccess {
    val PHOTOS: String = since13 { Manifest.permission.READ_MEDIA_IMAGES }
    val VIDEOS: String = since13 { Manifest.permission.READ_MEDIA_VIDEO }

    /** Only some of the photos and the videos were chosen for the app, since Android 14: then neither of the two is given. */
    const val SOME = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"

    private inline fun since13(permission: () -> String): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permission() else PhoneSongs.ACCESS
}
