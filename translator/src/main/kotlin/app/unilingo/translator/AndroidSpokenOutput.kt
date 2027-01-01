package app.unilingo.translator

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import app.unilingo.core.domain.GOOGLE_SPEECH_APP
import app.unilingo.core.domain.SpeakResult
import app.unilingo.core.domain.SpeechEngine
import app.unilingo.core.domain.SpokenOutput
import app.unilingo.core.domain.SystemVoice
import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Speaks with one speech [app] and no other. Its fields are used from the main thread only.
 */
class AndroidSpokenOutput(private val context: Context, private val scope: CoroutineScope, private val app: String = GOOGLE_SPEECH_APP) : SpokenOutput {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val current = MutableStateFlow<SpeechEngine>(SpeechEngine.Checking)
    private var tts: TextToSpeech? = null
    private var connecting: Job? = null
    private val reading = Mutex()

    /** The speech app announces new or removed voices. Anyone could send this, and all it does is look again. */
    private val voicesChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            scope.launch { refresh() }
        }
    }

    /** Visible screens using the engine. While one replaces another there are two, in either order. */
    private var users = 0

    /** Makes the names of utterances unique, so a stopped one cannot end the next. */
    private var spoken = 0

    override val engine: Flow<SpeechEngine> = current

    override fun connect() {
        if (users++ == 0) {
            val filter = IntentFilter(TextToSpeech.Engine.ACTION_TTS_DATA_INSTALLED)
            ContextCompat.registerReceiver(context, voicesChanged, filter, ContextCompat.RECEIVER_EXPORTED)
        }
        open()
    }

    private fun open() {
        release()
        // Voices already known stay on the screen while they are read again.
        if (current.value !is SpeechEngine.Ready) current.value = SpeechEngine.Checking
        connecting = scope.launch(Dispatchers.Main) {
            // Asked for an app that is missing, Android would quietly connect to another one.
            if (!installed()) {
                current.value = SpeechEngine.Missing
                return@launch
            }
            val ready = CompletableDeferred<Boolean>()
            val opened = TextToSpeech(context, { ready.complete(it == TextToSpeech.SUCCESS) }, app)
            tts = opened
            // An engine that never answers must not leave the screen waiting forever.
            val answered = withTimeoutOrNull(ENGINE_TIMEOUT_MS) { ready.await() } == true
            if (answered) update(opened) else current.value = SpeechEngine.Failed
        }
    }

    private fun installed() =
        context.packageManager.resolveService(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE).setPackage(app), 0) != null

    override fun disconnect() {
        if (users == 0) return
        if (--users > 0) return
        context.unregisterReceiver(voicesChanged)
        release()
    }

    private fun release() {
        connecting?.cancel()
        tts?.shutdown()
        tts = null
    }

    override suspend fun refresh() = withContext(Dispatchers.Main) {
        if (users == 0) return@withContext
        if (connecting?.isActive != true) {
            val connected = tts
            if (connected != null && current.value is SpeechEngine.Ready) {
                update(connected)
                return@withContext
            }
            open()
        }
        connecting?.join()
        Unit
    }

    /** One at a time, so that an older answer cannot replace a newer one. */
    private suspend fun update(connected: TextToSpeech) = reading.withLock {
        val voices = withContext(Dispatchers.Default) { voicesOf(connected).map { it.toSystemVoice() } }
        // An engine that works has voices. None at all means that it could not tell.
        if (tts === connected) current.value = if (voices.isEmpty()) SpeechEngine.Failed else SpeechEngine.Ready(voices)
    }

    /** Setting a voice that is not installed makes the engine download it (`KEY_FEATURE_NOT_INSTALLED`). */
    override suspend fun requestDownload(voice: SystemVoice, allowMetered: Boolean): Boolean = withContext(Dispatchers.Main) {
        connecting?.join()
        val connected = tts ?: return@withContext false
        withContext(Dispatchers.Default) {
            val found = voicesOf(connected).firstOrNull { it.name == voice.id && !it.isNetworkConnectionRequired }
            found != null && runCatching { connected.setVoice(found) }.getOrNull() == TextToSpeech.SUCCESS
        }
    }

    override suspend fun speak(text: String, voice: SystemVoice, onlineAllowed: Boolean): SpeakResult = withContext(Dispatchers.Main) {
        connecting?.join()
        val tts = tts ?: return@withContext SpeakResult.Failed
        val refused = withContext(Dispatchers.Default) { prepare(tts, voice, onlineAllowed) }
        if (refused != null) return@withContext refused
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) return@withContext SpeakResult.Muted

        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        tts.setAudioAttributes(attributes)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()
        val parts = text.chunked(TextToSpeech.getMaxSpeechInputLength())
        val finished = CompletableDeferred<SpeakResult>()
        val name = "${++spoken}-"
        tts.setOnUtteranceProgressListener(Listener(name, last = name + parts.lastIndex, finished))
        audio.requestAudioFocus(focus)
        try {
            parts.forEachIndexed { i, part ->
                val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                if (tts.speak(part, mode, null, name + i) != TextToSpeech.SUCCESS) return@withContext SpeakResult.Failed
            }
            finished.await()
        } finally {
            if (!finished.isCompleted) tts.stop()
            audio.abandonAudioFocusRequest(focus)
        }
    }

    /**
     * Selects exactly [voice], or says why not. The voice is looked up again, because a voice that is still being
     * downloaded may be replaced by another one without a word, and one that has turned into an online voice
     * would send the text away.
     */
    private fun prepare(tts: TextToSpeech, voice: SystemVoice, onlineAllowed: Boolean): SpeakResult? {
        val found = voicesOf(tts).firstOrNull { it.name == voice.id } ?: return SpeakResult.Failed
        val now = found.toSystemVoice()
        return when {
            now.offline != voice.offline || now.locale != voice.locale -> SpeakResult.Failed
            !now.offline && !onlineAllowed -> SpeakResult.Failed
            now.offline && now.installed != true -> SpeakResult.NotInstalled
            runCatching { tts.setVoice(found) }.getOrNull() != TextToSpeech.SUCCESS -> SpeakResult.Failed
            runCatching { tts.voice }.getOrNull()?.name != voice.id -> SpeakResult.Failed
            else -> null
        }
    }

    /** Android returns null, or on some phones throws, when the engine has a problem. */
    private fun voicesOf(tts: TextToSpeech): List<Voice> = runCatching { tts.voices }.getOrNull().orEmpty().filterNotNull()

    private fun Voice.toSystemVoice() = SystemVoice(
        id = name,
        locale = LanguageTag(locale.toLanguageTag()),
        offline = !isNetworkConnectionRequired,
        installed = features?.let { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it },
        quality = quality
    )

    private companion object {
        const val ENGINE_TIMEOUT_MS = 10_000L
    }

    private class Listener(private val name: String, private val last: String, private val finished: CompletableDeferred<SpeakResult>) :
        UtteranceProgressListener() {
        override fun onStart(id: String?) = Unit

        override fun onDone(id: String?) {
            if (id == last) finished.complete(SpeakResult.Done)
        }

        override fun onStop(id: String?, interrupted: Boolean) = end(id, SpeakResult.Done)

        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) = end(id, SpeakResult.Failed)

        override fun onError(id: String?, errorCode: Int) = end(
            id,
            when (errorCode) {
                TextToSpeech.ERROR_NOT_INSTALLED_YET -> SpeakResult.NotInstalled
                TextToSpeech.ERROR_NETWORK, TextToSpeech.ERROR_NETWORK_TIMEOUT -> SpeakResult.Network
                // ERROR_SERVICE, ERROR_SYNTHESIS, ERROR_OUTPUT, ERROR_INVALID_REQUEST: nothing the user could tell apart.
                else -> SpeakResult.Failed
            }
        )

        private fun end(id: String?, result: SpeakResult) {
            if (id?.startsWith(name) == true) finished.complete(result)
        }
    }
}
