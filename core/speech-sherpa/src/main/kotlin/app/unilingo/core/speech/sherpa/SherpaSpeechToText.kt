package app.unilingo.core.speech.sherpa

import app.unilingo.core.domain.SpeechToText
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Runs the Parakeet model from [directory] with sherpa-onnx, on the processor of this phone. */
class SherpaSpeechToText(private val directory: () -> File, private val scope: CoroutineScope) : SpeechToText {
    private val mutex = Mutex()
    private var recognizer: OfflineRecognizer? = null

    override suspend fun prepare() = withContext(Dispatchers.Default) {
        mutex.withLock { load() }
        Unit
    }

    override suspend fun transcribe(samples: FloatArray): String = withContext(Dispatchers.Default) {
        mutex.withLock {
            val engine = load()
            val stream = engine.createStream()
            try {
                stream.acceptWaveform(samples, SAMPLE_RATE)
                engine.decode(stream)
                engine.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        }
    }

    override fun release() {
        scope.launch(Dispatchers.Default) {
            mutex.withLock {
                recognizer?.release()
                recognizer = null
            }
        }
    }

    private fun load(): OfflineRecognizer = recognizer ?: run {
        fun path(name: String) = File(directory(), name).also { check(it.isFile) { "missing $name" } }.path
        OfflineRecognizer(
            null,
            OfflineRecognizerConfig().apply {
                featConfig = FeatureConfig(SAMPLE_RATE, 80, 0f)
                modelConfig = OfflineModelConfig().apply {
                    transducer = OfflineTransducerModelConfig().apply {
                        encoder = path("encoder.int8.onnx")
                        decoder = path("decoder.int8.onnx")
                        joiner = path("joiner.int8.onnx")
                    }
                    tokens = path("tokens.txt")
                    modelType = "nemo_transducer"
                    numThreads = THREADS
                    provider = "cpu"
                    debug = false
                }
                decodingMethod = "greedy_search"
            }
        ).also { recognizer = it }
    }

    internal companion object {
        const val SAMPLE_RATE = 16_000
        private const val THREADS = 4
    }
}
