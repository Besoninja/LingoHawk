package app.unilingo.core.domain

import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow

/*
 * Ports for offline voice input (Version 1, step 2). It is optional: nothing else may depend on the
 * voice pack being there. Speech is processed in memory on the phone and never stored or sent.
 */

/** One download that covers all [languages]. In [weak] ones it makes noticeably more mistakes. */
data class VoicePack(val languages: List<LanguageTag>, val bytes: Long, val weak: Set<LanguageTag> = emptySet()) {
    val requiredFreeBytes: Long get() = bytes + DownloadPlan.MARGIN_BYTES

    fun isWeakIn(language: LanguageTag) = weak.any { it.sameLanguageAs(language) }

    fun covers(language: LanguageTag) = languages.any { it.sameLanguageAs(language) }
}

sealed interface VoicePackStatus {
    data object NotInstalled : VoicePackStatus

    /** [waiting] means the system paused it, for example until there is Wi-Fi again. */
    data class Downloading(val bytes: Long, val waiting: Boolean) : VoicePackStatus

    /** Making sure the files are complete and unchanged; takes a few seconds. */
    data object Checking : VoicePackStatus

    data object Installed : VoicePackStatus

    data class Failed(val reason: VoicePackFailure) : VoicePackStatus
}

enum class VoicePackFailure { Download, Storage, Damaged }

interface VoicePackRepository {
    val pack: VoicePack

    /** False on phones that cannot run the model (processor type or memory). */
    val phoneSupported: Boolean

    val status: Flow<VoicePackStatus>

    /** Over Wi-Fi only, unless [allowMetered] says the user agreed to mobile data now. */
    suspend fun download(allowMetered: Boolean)

    suspend fun cancel()

    suspend fun remove()
}

interface VoiceRecorder {
    /** Records 16 kHz mono until [stop] completes or a length limit is reached. The microphone is freed on cancellation. */
    suspend fun record(stop: CompletableDeferred<Unit>): FloatArray
}

interface SpeechToText {
    /** Loads the model ahead of time; it takes several seconds. */
    suspend fun prepare()

    /** The spoken text, or blank if nothing was understood. The language is recognised from the speech. */
    suspend fun transcribe(samples: FloatArray): String

    /** Frees the model's memory (about 1 GB) once a running transcription is done. */
    fun release()
}
