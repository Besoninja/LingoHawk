package app.unilingo.core.domain

import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** The voices the app downloads and speaks with by itself. The text never leaves the app. */
interface OwnVoices {
    /** Always all of them; [SystemVoice.installed] and [SystemVoice.download] say what is on the phone. */
    val voices: Flow<List<SystemVoice>>

    suspend fun download(voice: SystemVoice, allowMetered: Boolean)

    suspend fun cancel(voice: SystemVoice)

    suspend fun remove(language: LanguageTag)

    suspend fun speak(text: String, voice: SystemVoice): SpeakResult

    /** Frees the memory of the voice used last. */
    fun release()
}

/** Google's speech app, the app's own voices and eSpeak NG as one. Each voice is spoken by its own source. */
class AllVoices(
    private val google: SpokenOutput,
    private val own: OwnVoices,
    private val espeak: SpokenOutput,
    private val consent: EspeakConsent
) : SpokenOutput {
    override val engine: Flow<SpeechEngine> = combine(google.engine, own.voices, espeak.engine, consent.given) { google, own, espeak, allowed ->
        SpeechEngine.Combined(google, own, espeak.from(VoiceSource.Espeak), allowed)
    }

    override fun connect() {
        google.connect()
        espeak.connect()
    }

    override fun disconnect() {
        google.disconnect()
        espeak.disconnect()
        own.release()
    }

    override suspend fun refresh() = coroutineScope {
        val other = async { espeak.refresh() }
        google.refresh()
        other.await()
    }

    override suspend fun requestDownload(voice: SystemVoice, allowMetered: Boolean): Boolean = when (voice.source) {
        VoiceSource.Google -> google.requestDownload(voice, allowMetered)
        VoiceSource.Own -> {
            own.download(voice, allowMetered)
            true
        }
        VoiceSource.Espeak -> false
    }

    override suspend fun cancelDownload(voice: SystemVoice) {
        if (voice.source == VoiceSource.Own) own.cancel(voice)
    }

    override suspend fun speak(text: String, voice: SystemVoice, onlineAllowed: Boolean): SpeakResult = when (voice.source) {
        VoiceSource.Google -> google.speak(text, voice, onlineAllowed)
        VoiceSource.Own -> own.speak(text, voice)
        // Asked again here, so that no other mistake can hand it the text. It has no online voices.
        VoiceSource.Espeak -> if (consent.given.first()) espeak.speak(text, voice, onlineAllowed = false) else SpeakResult.Failed
    }

    private fun SpeechEngine.from(source: VoiceSource) =
        if (this is SpeechEngine.Ready) SpeechEngine.Ready(voices.map { it.copy(source = source) }) else this
}

/** Removing a language also removes the app's own voice for it. */
class PacksWithVoices(private val packs: LanguageModelRepository, private val own: OwnVoices) : LanguageModelRepository by packs {
    override suspend fun delete(language: LanguageTag) {
        packs.delete(language)
        own.remove(language)
    }
}
