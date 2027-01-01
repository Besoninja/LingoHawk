package app.unilingo.core.domain

import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.flow.Flow

/*
 * Reading translations aloud. Google's voices come first. Where Google has none, the app has a voice of its own
 * to download, or suggests the separate eSpeak NG app. Offline voices come first. An online voice sends
 * the text to the speech app's provider, so it is used only after the user has agreed and asked for it.
 */

/**
 * Google's speech app. It is separate from the app and receives the text it reads aloud.
 */
const val GOOGLE_SPEECH_APP = "com.google.android.tts"

/**
 * eSpeak NG as packaged by Yannick Plassiard: free, offline, no advertising, declares that it collects nothing.
 * It stays a separate app because its licence (GPL) does not allow combining it with ML Kit.
 */
const val ESPEAK_APP = "eu.appsuite.espeakng"

/** Languages without a Google voice or one of our own, which eSpeak NG can read. Tried on a phone. */
val ESPEAK_LANGUAGES = listOf("be", "eo", "ht", "ka", "mk").map(::LanguageTag)

enum class VoiceSource { Google, Own, Espeak }

/**
 * A voice of the speech app. [locale] includes the region, such as `de-DE`. [installed] is null if the speech
 * app did not say, which must not be taken for a yes.
 */
data class SystemVoice(
    val id: String,
    val locale: LanguageTag,
    val offline: Boolean,
    val installed: Boolean?,
    val quality: Int = 0,
    val source: VoiceSource = VoiceSource.Google,
    /** Size and progress of the download, for the app's own voices only. */
    val bytes: Long = 0,
    val download: VoicePackStatus? = null
)

/** The ids of the voices the user has picked, by language. */
interface VoiceChoices {
    val chosen: Flow<Map<LanguageTag, String>>

    suspend fun choose(language: LanguageTag, voiceId: String)
}

/** Whether the user has agreed that text may leave the phone to be spoken. Off until then. */
interface OnlineVoiceConsent {
    val given: Flow<Boolean>

    suspend fun set(given: Boolean)
}

/** Whether the user has agreed that eSpeak NG gets the text it reads aloud. Off until then. */
interface EspeakConsent {
    val given: Flow<Boolean>

    suspend fun set(given: Boolean)
}

sealed interface SpeechEngine {
    /** Connecting, or reading the voices for the first time. */
    data object Checking : SpeechEngine

    /** The speech app is not on the phone, or switched off. */
    data object Missing : SpeechEngine

    /** The speech app is there but did not answer, or not usefully. Says nothing about any language. */
    data object Failed : SpeechEngine

    data class Ready(val voices: List<SystemVoice>) : SpeechEngine

    /** Google's speech app, the app's [own] voices and eSpeak NG. One that fails does not affect the others. */
    data class Combined(val google: SpeechEngine, val own: List<SystemVoice>, val espeak: SpeechEngine, val espeakAllowed: Boolean) : SpeechEngine
}

/** Every voice that may be used. Another source never appears in a language that Google speaks offline. */
val SpeechEngine.voices: List<SystemVoice>
    get() = when (this) {
        is SpeechEngine.Ready -> voices
        is SpeechEngine.Combined -> {
            val others = own + if (espeakAllowed) espeak.voices.filter { v -> ESPEAK_LANGUAGES.any(v::speaks) } else emptyList()
            google.voices + others.filter { o -> google.voices.none { it.offline && it.speaks(o.locale) } }
        }
        else -> emptyList()
    }

/** What reading a language aloud takes. An installed offline voice always wins. */
enum class SpokenSupport {
    Checking,

    /** It could not be found out. Never shown as "not available". */
    Unknown,

    /** The speech app is missing. */
    NeedsApp,

    /** An offline voice is on the phone. */
    Ready,

    /** The speech app offers an offline voice that is not on the phone yet. */
    NeedsDownload,

    /** As [NeedsDownload], and there is an online voice too. */
    NeedsDownloadOrOnline,

    OnlineOnly,

    /** eSpeak NG can read it, but is not on the phone. */
    GetEspeak,

    /** eSpeak NG is on the phone, and the user has not agreed to it yet. */
    AllowEspeak,

    /** eSpeak NG has no voices before it has been opened once. */
    OpenEspeak,

    /** There is no voice for the language. */
    Unavailable;

    val canDownload get() = this == NeedsDownload || this == NeedsDownloadOrOnline
}

enum class SpeakResult {
    Done,
    Muted,
    Failed,

    /** The voice's data is not (completely) on the phone. */
    NotInstalled,

    /** The speech app could not reach its online service. The phone itself may well be online. */
    Network
}

interface SpokenOutput {
    val engine: Flow<SpeechEngine>

    /** Connects to the speech app and reads its voices. */
    fun connect()

    /** Stops and lets go of the speech app. */
    fun disconnect()

    /** Reads the voices again, connecting again first if that failed before. Returns when [engine] is up to date. */
    suspend fun refresh()

    /**
     * Asks for the offline [voice]. True means only that it was accepted; see [refresh]. Google's speech app decides
     * for itself which networks it uses; [allowMetered] is for the app's own voices.
     */
    suspend fun requestDownload(voice: SystemVoice, allowMetered: Boolean = false): Boolean

    /** Only the app's own voices can be stopped. */
    suspend fun cancelDownload(voice: SystemVoice) = Unit

    /**
     * Returns when everything has been spoken. Cancelling stops the voice. Without [onlineAllowed], a voice that
     * needs the network is refused.
     */
    suspend fun speak(text: String, voice: SystemVoice, onlineAllowed: Boolean = false): SpeakResult
}

fun spokenSupport(language: LanguageTag, engine: SpeechEngine): SpokenSupport = when (engine) {
    SpeechEngine.Checking -> SpokenSupport.Checking
    SpeechEngine.Missing -> SpokenSupport.NeedsApp
    SpeechEngine.Failed -> SpokenSupport.Unknown
    is SpeechEngine.Combined -> when {
        // Also while Google's speech app is missing or broken.
        engine.voices.any { it.source != VoiceSource.Google && it.speaks(language) } -> spokenSupport(language, SpeechEngine.Ready(engine.voices))
        ESPEAK_LANGUAGES.none {
            it.sameLanguageAs(language)
        } ||
            engine.google.voices.any { it.offline && it.speaks(language) } -> spokenSupport(language, engine.google)
        engine.espeak == SpeechEngine.Missing -> SpokenSupport.GetEspeak
        !engine.espeakAllowed -> SpokenSupport.AllowEspeak
        engine.espeak == SpeechEngine.Checking -> SpokenSupport.Checking
        engine.espeak == SpeechEngine.Failed -> SpokenSupport.OpenEspeak
        else -> SpokenSupport.Unavailable
    }
    is SpeechEngine.Ready -> {
        val (offline, online) = engine.voices.filter { it.speaks(language) }.partition { it.offline }
        when {
            offline.any { it.installed == true } -> SpokenSupport.Ready
            offline.any { it.installed == false } -> if (online.isEmpty()) SpokenSupport.NeedsDownload else SpokenSupport.NeedsDownloadOrOnline
            // There may be an offline voice after all, so nobody is sent online for lack of an answer.
            offline.isNotEmpty() -> SpokenSupport.Unknown
            online.isNotEmpty() -> SpokenSupport.OnlineOnly
            else -> SpokenSupport.Unavailable
        }
    }
}

/** The installed offline voice to use: the user's choice, or the best one. */
fun bestVoice(language: LanguageTag, phoneLocale: LanguageTag, voices: List<SystemVoice>, chosen: String? = null): SystemVoice? {
    val installed = voices.filter { it.offline && it.installed == true }
    return installed.firstOrNull { it.id == chosen && it.speaks(language) } ?: best(language, phoneLocale, installed)
}

/** The offline voice to fetch when none is installed. */
fun voiceToDownload(language: LanguageTag, phoneLocale: LanguageTag, voices: List<SystemVoice>): SystemVoice? =
    best(language, phoneLocale, voices.filter { it.offline && it.installed == false })

/** The app's own voice for [language], on the phone or not. Null where another source speaks it. */
fun ownVoice(language: LanguageTag, voices: List<SystemVoice>): SystemVoice? = voices.firstOrNull { it.source == VoiceSource.Own && it.speaks(language) }

/** The voice for "Speak online". Never used unless the user asks for it. */
fun onlineVoice(language: LanguageTag, phoneLocale: LanguageTag, voices: List<SystemVoice>): SystemVoice? =
    best(language, phoneLocale, voices.filter { !it.offline })

/** The offline voices to pick from, always in the same order, so that a voice keeps its number. */
fun voicesToPick(language: LanguageTag, voices: List<SystemVoice>): List<SystemVoice> = voices
    .filter { it.offline && it.speaks(language) }
    .withoutAliases()
    .sortedWith(compareBy<SystemVoice> { it.locale.value.lowercase() }.thenBy { it.id })

/** An exact match first, then the phone's own region, then the language's home region, then quality. */
private fun best(language: LanguageTag, phoneLocale: LanguageTag, voices: List<SystemVoice>): SystemVoice? {
    val home = HOME_REGIONS[language.base] ?: "${language.base}-${language.base.uppercase()}"
    return voices.filter { it.speaks(language) }.withoutAliases().maxWithOrNull(
        compareBy<SystemVoice> { it.locale.value.equals(language.value, ignoreCase = true) }
            .thenBy { it.locale.value.equals(phoneLocale.value, ignoreCase = true) }
            .thenBy { it.locale.value.equals(home, ignoreCase = true) }
            .thenBy { it.quality }
            .thenByDescending { it.id }
    )
}

/** Google lists one voice per region twice, the second time under a general name such as `de-DE-language`. */
private fun List<SystemVoice>.withoutAliases() = filter { voice ->
    !voice.id.endsWith("-language") || none { it.locale == voice.locale && !it.id.endsWith("-language") }
}

fun SystemVoice.speaks(language: LanguageTag) = currentLanguageCode(locale.base) == currentLanguageCode(language.base)

/** Where the region is not simply the language code in capitals. */
private val HOME_REGIONS = mapOf("en" to "en-GB", "zh" to "zh-CN", "sv" to "sv-SE", "da" to "da-DK", "cs" to "cs-CZ", "el" to "el-GR", "ar" to "ar-EG")
