package io.github.efrul.ozersheli.stt

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import io.github.efrul.ozersheli.data.prefs.AssistantSettings
import io.github.efrul.ozersheli.tts.AssistantAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The sign that listening started or ended, for whoever does not look at the screen (docs/platform/speech.md §4.1, the
 * use review, U9).
 */
interface ListeningCue {
    fun started()

    fun ended()
}

/**
 * A microphone that gives a [cue] when it opens and when it closes: at the engine's first sign that it hears, and once
 * at its end, whoever ends it. A listening that never began, such as one without a speech engine, gives neither.
 */
class CuedSpeech(private val speech: SpeechPort, private val cue: ListeningCue) : SpeechPort {
    private enum class Mic { CLOSED, WAITING, OPEN }

    private var mic = Mic.CLOSED

    override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
        close()
        mic = Mic.WAITING
        speech.start(biasing) { event ->
            when (event) {
                // Not every engine says that it is ready; the first level it reports is of an open microphone.
                SpeechEvent.Ready, is SpeechEvent.Level -> if (mic == Mic.WAITING) {
                    mic = Mic.OPEN
                    cue.started()
                }

                // Already speaking, so a sound now would only be in the way.
                SpeechEvent.Speaking, is SpeechEvent.Partial, is SpeechEvent.Piece -> if (mic ==
                    Mic.WAITING
                ) {
                    mic = Mic.OPEN
                }

                SpeechEvent.Ended, is SpeechEvent.Final, is SpeechEvent.Error -> close()
            }
            onEvent(event)
        }
    }

    override fun stop() = speech.stop()

    override fun cancel() {
        speech.cancel()
        close()
    }

    override fun release() {
        speech.release()
        close()
    }

    private fun close() {
        val was = mic
        mic = Mic.CLOSED
        if (was == Mic.OPEN) cue.ended()
    }
}

/**
 * A soft chime and a vibration, each by its switch in [settings]: rising and one pulse at the start, falling and two
 * pulses at the end. The chime goes where the assistant's voice goes ([AssistantAudio]), headphones too. With the phone
 * on silent or on vibrate only the vibration is left.
 */
class AndroidListeningCue(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: suspend () -> AssistantSettings,
) : ListeningCue {
    private val handler = Handler(Looper.getMainLooper())

    override fun started() = give({ Chime.START }, VibrationEffect.createWaveform(ONE_PULSE, -1))

    override fun ended() = give({ Chime.END }, VibrationEffect.createWaveform(TWO_PULSES, -1))

    /** The first time a [chime] is needed it is computed, in the [scope] and not in the way of the screen. */
    private fun give(chime: () -> ShortArray, pulse: VibrationEffect) {
        scope.launch {
            val on = settings()
            if (on.listeningSound && audible()) play(chime())
            if (on.listeningVibration) vibrate(pulse)
        }
    }

    private fun audible(): Boolean =
        context.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL

    private fun play(samples: ShortArray) {
        val bytes = ByteBuffer.allocateDirect(samples.size * Short.SIZE_BYTES).order(ByteOrder.nativeOrder())
        bytes.asShortBuffer().put(samples)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(AssistantAudio.SIGN)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(Chime.RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(bytes.capacity())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        } catch (_: UnsupportedOperationException) {
            // The phone is out of audio tracks: the chime is missed, and the listening goes on.
            return
        }
        track.write(bytes, bytes.capacity(), AudioTrack.WRITE_BLOCKING)
        if (track.state == AudioTrack.STATE_INITIALIZED) track.play()
        handler.postDelayed({ track.release() }, samples.size * 1000L / Chime.RATE + RELEASE_AFTER_MS)
    }

    private fun vibrate(effect: VibrationEffect) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        if (!vibrator.hasVibrator()) return
        // Android's usage for "a voice prompt": it is not muted with the touch vibrations of the system.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val prompt = VibrationAttributes.USAGE_COMMUNICATION_REQUEST
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(prompt))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, AssistantAudio.SIGN)
        }
    }

    private companion object {
        /** Pauses and pulses in turn, in milliseconds: long enough to feel with the small motor of a cheap phone. */
        val ONE_PULSE = longArrayOf(0, 40)
        val TWO_PULSES = longArrayOf(0, 40, 90, 40)

        /** Bluetooth headphones play late. */
        const val RELEASE_AFTER_MS = 500L
    }
}

/**
 * The two chimes, as 16-bit samples: two notes of a soft mallet on wood, going up at the start, and down and quieter at
 * the end. Each is loudest as it is struck and fades away, the second over the first; a note that holds is a beep.
 * They are computed, so the app carries no sound files.
 */
internal object Chime {
    const val RATE = 44_100

    val START: ShortArray by lazy { chime(C5, G5, START_PEAK) }
    val END: ShortArray by lazy { chime(G5, C5, END_PEAK) }

    /** A fifth apart, and low enough to be soft, but not for the speaker of a small phone. */
    private const val C5 = 523.25
    private const val G5 = 783.99

    private const val START_PEAK = 0.22
    private const val END_PEAK = 0.14

    /** Silence before the first note: an idle Bluetooth link or amplifier swallows what it gets while it wakes up. */
    private const val LEAD_MS = 80
    private const val SECOND_NOTE_MS = 90

    /** Short, as whoever hears the start begins to talk. */
    private const val SOUND_MS = 300
    private const val FADE_MS = 60

    /** In seconds. The mallet is soft, so a note takes a moment to rise and nothing clicks. */
    private const val ATTACK = 0.010
    private const val DECAY = 0.065

    /** The overtones make it wood and not a test tone. They are quiet, and gone long before the note itself. */
    private val PARTIALS = listOf(
        Partial(multiple = 1, loudness = 1.0, decay = DECAY),
        Partial(multiple = 2, loudness = 0.16, decay = DECAY / 2),
        Partial(multiple = 4, loudness = 0.05, decay = DECAY / 5),
    )

    private class Partial(val multiple: Int, val loudness: Double, val decay: Double)

    private fun samples(millis: Int) = RATE * millis / 1000

    private fun chime(first: Double, second: Double, peak: Double): ShortArray {
        val sound = DoubleArray(samples(SOUND_MS))
        for ((frequency, from) in listOf(first to 0, second to samples(SECOND_NOTE_MS))) {
            for (i in from until sound.size) sound[i] += note(frequency, (i - from).toDouble() / RATE)
        }
        val loudest = sound.maxOf { abs(it) }
        val lead = samples(LEAD_MS)
        val fade = samples(FADE_MS).toDouble()
        val out = ShortArray(lead + sound.size)
        for (i in sound.indices) {
            val value = sound[i] / loudest * ease((sound.lastIndex - i) / fade) * peak
            out[lead + i] = (value * Short.MAX_VALUE).roundToInt().toShort()
        }
        return out
    }

    /** A note of [frequency], [time] seconds after it was struck. */
    private fun note(frequency: Double, time: Double): Double = ease(time / ATTACK) * PARTIALS.sumOf {
        it.loudness * exp(-time / it.decay) * sin(2 * PI * frequency * it.multiple * time)
    }

    /** From silence at 0 to all of it at 1, with no edge at either. */
    private fun ease(part: Double): Double = if (part >= 1) 1.0 else (1 - cos(PI * part)) / 2
}
