package app.unilingo.core.speech.sherpa

import android.content.Context
import android.icu.text.MessageFormat
import android.icu.util.ULocale
import android.util.Log
import app.unilingo.core.domain.OwnVoices
import app.unilingo.core.domain.SpeakResult
import app.unilingo.core.domain.SystemVoice
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.domain.VoiceSource
import app.unilingo.core.model.LanguageTag
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Downloads the app's own voices and speaks with them, with sherpa-onnx, on the processor of this phone. */
class SherpaVoices(private val context: Context, private val scope: CoroutineScope) : OwnVoices {
    private class Entry(val voice: OwnVoice, val files: ModelDownload)

    private class Loaded(val voice: OwnVoice, val engine: OfflineTts, val pronouncer: Pronouncer?, val text: SpokenText)

    private val entries = OwnVoice.ALL.map { v ->
        val tokens = if (v.ownTokens) mapOf(TOKENS to asset("${v.language}-tokens.txt").decodeToString()) else emptyMap()
        Entry(v, ModelDownload(context, scope, v.baseUrl, ModelFiles(v.files, tokens), name = v.id, temporaryName = "download-${v.language}"))
    }

    private val mutex = Mutex()
    private var loaded: Loaded? = null

    override val voices: Flow<List<SystemVoice>> = combine(entries.map { e -> e.files.status.onStart<VoicePackStatus?> { emit(null) } }) { states ->
        entries.zip(states) { entry, status -> entry.voice.toSystemVoice(status) }
    }

    /** Until the files have been looked at, [status] is null and the voice counts as unclear. */
    private fun OwnVoice.toSystemVoice(status: VoicePackStatus?) = SystemVoice(
        id = id,
        locale = LanguageTag(locale),
        offline = true,
        installed = status?.let { it == VoicePackStatus.Installed },
        source = VoiceSource.Own,
        bytes = files.sumOf { it.bytes },
        download = status
    )

    private fun entry(voice: SystemVoice) = entries.first { it.voice.id == voice.id }

    override suspend fun download(voice: SystemVoice, allowMetered: Boolean) = entry(voice).files.download(allowMetered)

    override suspend fun cancel(voice: SystemVoice) = entry(voice).files.cancel()

    override suspend fun remove(language: LanguageTag) {
        val entry = entries.firstOrNull { LanguageTag(it.voice.language).sameLanguageAs(language) } ?: return
        mutex.withLock { if (loaded?.voice == entry.voice) unload() }
        entry.files.remove()
    }

    /** Each sentence is spoken as soon as it is ready, while the next one is being made. */
    override suspend fun speak(text: String, voice: SystemVoice): SpeakResult = withContext(Dispatchers.Default) {
        if (PcmPlayer.muted(context)) return@withContext SpeakResult.Muted
        mutex.withLock {
            try {
                val ready = load(entry(voice).voice)
                val sentences = ready.text.sentences(text)
                if (sentences.isEmpty()) return@withLock SpeakResult.Failed
                PcmPlayer(context, ready.engine.sampleRate()).use { player ->
                    coroutineScope {
                        val speech = Channel<FloatArray>(AHEAD)
                        launch {
                            sentences.forEach { speech.send(ready.say(it)) }
                            speech.close()
                        }
                        var heard = false
                        for (samples in speech) {
                            if (samples.isEmpty()) continue
                            player.play(samples)
                            heard = true
                        }
                        if (heard) player.finish()
                        if (heard) SpeakResult.Done else SpeakResult.Failed
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never the text: only what went wrong.
                Log.w(TAG, "not spoken: ${e.javaClass.simpleName}")
                SpeakResult.Failed
            }
        }
    }

    private fun Loaded.say(sentence: String): FloatArray {
        val config = GenerationConfig(sid = voice.speaker)
        val sounds = pronouncer?.sounds(sentence, voice.marks)
        if (sounds != null) {
            if (sounds.isEmpty()) return FloatArray(0)
            config.phonemeCodepoints = arrayOf(sounds.codePoints().toArray())
        }
        val plain = if (sounds == null) sentence.replace('’', '\'').replace('‘', '\'') else ""
        return louder(engine.generateWithConfig(plain, config).samples)
    }

    override fun release() {
        scope.launch(Dispatchers.Default) { mutex.withLock { unload() } }
    }

    private fun unload() {
        loaded?.engine?.release()
        loaded = null
    }

    private fun load(voice: OwnVoice): Loaded {
        loaded?.let { if (it.voice == voice) return it }
        unload()
        val directory = entries.first { it.voice == voice }.files.directory
        fun path(name: String) = File(directory, name).also { check(it.isFile) { "missing $name" } }.path
        val vits = OfflineTtsVitsModelConfig(model = path(voice.model), tokens = path(TOKENS), noiseScale = voice.noise, noiseScaleW = voice.noiseWidth)
        val engine = OfflineTts(null, OfflineTtsConfig(model = OfflineTtsModelConfig(vits = vits, numThreads = THREADS, debug = false, provider = "cpu")))
        val pronouncer = voice.letters?.let { Pronouncer(Lexicon(asset("${voice.language}.txt"))::find, it) }
        val numbers = MessageFormat("{0,spellout}", ULocale(voice.language))
        return Loaded(voice, engine, pronouncer, SpokenText(voice.symbols) { numbers.format(arrayOf<Any>(it)).replace("\u00ad", "") }).also { loaded = it }
    }

    private fun asset(name: String) = context.assets.open("pronunciation/$name").use { it.readBytes() }

    private companion object {
        const val TAG = "OwnVoices"
        const val TOKENS = "tokens.txt"
        const val THREADS = 2
        const val AHEAD = 1
    }
}

/** The voices differ a lot in loudness. */
internal fun louder(samples: FloatArray): FloatArray {
    val peak = samples.maxOfOrNull { kotlin.math.abs(it) } ?: return samples
    if (peak < SILENCE) return samples
    val gain = (TARGET_PEAK / peak).coerceAtMost(MAX_GAIN)
    return FloatArray(samples.size) { samples[it] * gain }
}

private const val SILENCE = 0.001f
private const val TARGET_PEAK = 0.9f
private const val MAX_GAIN = 4f
