package io.github.efrul.ozersheli.data.prefs

/**
 * "תשובה בקול" (U29, docs/platform/speech.md §8): when an answer is read aloud. It is decided at the moment of the
 * answer, by how the request came and by the audio outputs connected then.
 */
enum class VoiceReplies {
    /** Every answer, to a typed request too. */
    ALWAYS,

    /** The answers of a spoken conversation. */
    SPOKEN,

    /** As [SPOKEN], and only while one of the chosen outputs is connected: the car, the headphones, not the speaker. */
    DEVICES,
    NEVER,
    ;

    /**
     * Whether to speak now: the conversation is a [spoken] one, [chosen] outputs were picked and [connected] ones are
     * connected (keys as [bluetoothKey]).
     */
    fun speaks(spoken: Boolean, chosen: Set<String> = emptySet(), connected: Set<String> = emptySet()): Boolean =
        when (this) {
            ALWAYS -> true
            SPOKEN -> spoken
            DEVICES -> spoken && connected.any { it in chosen }
            NEVER -> false
        }

    companion object {
        /** Any wired or USB headphones, which have no name of their own to choose them by. */
        const val WIRED = "wired"

        /** A Bluetooth device by its address, which stays the same when it is renamed. */
        fun bluetoothKey(address: String): String = "bt:${address.uppercase()}"
    }
}
