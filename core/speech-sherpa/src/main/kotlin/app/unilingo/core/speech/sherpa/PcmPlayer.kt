package app.unilingo.core.speech.sherpa

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Plays speech at the media volume and lowers other sound meanwhile. Closing it stops at once. */
internal class PcmPlayer(context: Context, private val sampleRate: Int) : AutoCloseable {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()
    private val track: AudioTrack
    private var written = 0

    init {
        val format = AudioFormat.Builder().setSampleRate(
            sampleRate
        ).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build()
        val smallest = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        check(smallest > 0) { "no audio output" }
        track = AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(smallest, sampleRate * Float.SIZE_BYTES / 2)).build()
        audio.requestAudioFocus(focus)
        track.play()
    }

    suspend fun play(samples: FloatArray) {
        var at = 0
        while (at < samples.size) {
            currentCoroutineContext().ensureActive()
            val n = track.write(samples, at, minOf(samples.size - at, sampleRate / STEPS), AudioTrack.WRITE_BLOCKING)
            check(n > 0) { "audio output failed" }
            at += n
            written += n
        }
        // A short pause between sentences.
        written += track.write(FloatArray(sampleRate / STEPS), 0, sampleRate / STEPS, AudioTrack.WRITE_BLOCKING).coerceAtLeast(0)
    }

    /**
     * Waits until everything has been heard. How much is left is worked out before stopping, because Android sets the
     * position back to zero then. [play] ends with a short silence, so a slow output loses no speech.
     */
    suspend fun finish() {
        val left = (written - track.playbackHeadPosition).coerceIn(0, sampleRate * LONGEST_BUFFER_S)
        track.stop()
        delay(left * 1000L / sampleRate + MARGIN_MS)
    }

    override fun close() {
        track.pause()
        track.flush()
        track.release()
        audio.abandonAudioFocusRequest(focus)
    }

    companion object {
        private const val STEPS = 5
        private const val MARGIN_MS = 100L
        private const val LONGEST_BUFFER_S = 3

        fun muted(context: Context) = context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_MUSIC) == 0
    }
}
