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
                SpeechEvent.Speaking, is SpeechEvent.Partial -> if (mic == Mic.WAITING) mic = Mic.OPEN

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

    override fun started() = give(Chime.START, VibrationEffect.createWaveform(ONE_PULSE, -1))

    override fun ended() = give(Chime.END, VibrationEffect.createWaveform(TWO_PULSES, -1))

    private fun give(chime: ShortArray, pulse: VibrationEffect) {
        scope.launch {
            val on = settings()
            if (on.listeningSound && audible()) play(chime)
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
 * The two chimes, as 16-bit samples: two short notes, up at the start and down at the end, quiet and without an edge.
 * They are computed, so the app carries no sound files.
 */
internal object Chime {
    const val RATE = 44_100

    val START: ShortArray by lazy { notes(E5, A5) }
    val END: ShortArray by lazy { notes(A5, E5) }

    private const val E5 = 659.26
    private const val A5 = 880.0

    /** Silence before the first note: an idle Bluetooth link or amplifier swallows what it gets while it wakes up. */
    private const val LEAD_MS = 80
    private const val NOTE_MS = 80
    private const val TAIL_MS = 40
    private const val PEAK = 0.22

    private fun samples(millis: Int) = RATE * millis / 1000

    private fun notes(vararg frequencies: Double): ShortArray {
        val lead = samples(LEAD_MS)
        val note = samples(NOTE_MS)
        val out = ShortArray(lead + note * frequencies.size + samples(TAIL_MS))
        frequencies.forEachIndexed { index, frequency ->
            for (i in 0 until note) {
                // Half a sine from silence to silence over each note, so nothing clicks.
                val envelope = sin(PI * i / note)
                val wave = sin(2 * PI * frequency * i / RATE)
                out[lead + index * note + i] = (wave * envelope * PEAK * Short.MAX_VALUE).roundToInt().toShort()
            }
        }
        return out
    }
}
