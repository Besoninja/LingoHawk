package app.unilingo.core.speech.sherpa

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import app.unilingo.core.domain.VoiceRecorder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Records into memory only. The caller has asked for the microphone permission. */
class MicrophoneRecorder : VoiceRecorder {
    @SuppressLint("MissingPermission")
    override suspend fun record(stop: CompletableDeferred<Unit>): FloatArray = withContext(Dispatchers.IO) {
        val rate = SherpaSpeechToText.SAMPLE_RATE
        val format = AudioFormat.ENCODING_PCM_16BIT
        val size = maxOf(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, format), rate)
        val microphone = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, format, size)
        try {
            microphone.startRecording()
            check(microphone.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "microphone in use" }
            val samples = FloatArray(rate * MAX_SECONDS)
            val buffer = ShortArray(rate / 10)
            var length = 0
            while (!stop.isCompleted && length < samples.size) {
                ensureActive()
                val n = microphone.read(buffer, 0, minOf(buffer.size, samples.size - length))
                check(n >= 0) { "microphone error $n" }
                for (i in 0 until n) samples[length++] = buffer[i] / 32768f
            }
            samples.copyOf(length)
        } finally {
            microphone.release()
        }
    }

    private companion object {
        /** Longer than anyone says in one go; also bounds memory and waiting time. */
        const val MAX_SECONDS = 30
    }
}
