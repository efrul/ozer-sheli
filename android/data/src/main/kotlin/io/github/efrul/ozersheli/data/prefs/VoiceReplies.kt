package io.github.efrul.ozersheli.data.prefs

/**
 * "תשובה בקול" (U29, docs/platform/speech.md §8): when an answer to a spoken request is read aloud. It is decided at the
 * moment of the answer, by the audio outputs connected then.
 */
enum class VoiceReplies {
    ALWAYS,

    /** Only while one of the chosen outputs is connected: the car, the headphones, not the phone's own speaker. */
    DEVICES,
    NEVER,
    ;

    /** Whether to speak now, with [chosen] outputs picked and [connected] ones connected (keys as [bluetoothKey]). */
    fun speaks(chosen: Set<String>, connected: Set<String>): Boolean = when (this) {
        ALWAYS -> true
        NEVER -> false
        DEVICES -> connected.any { it in chosen }
    }

    companion object {
        /** Any wired or USB headphones, which have no name of their own to choose them by. */
        const val WIRED = "wired"

        /** A Bluetooth device by its address, which stays the same when it is renamed. */
        fun bluetoothKey(address: String): String = "bt:${address.uppercase()}"
    }
}
