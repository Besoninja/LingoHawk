package app.unilingo.core.translation.mlkit

import app.unilingo.core.model.LanguageTag
import app.unilingo.core.translation.LanguageGuess
import app.unilingo.core.translation.LanguageIdentifier
import app.unilingo.core.translation.ModelStore
import app.unilingo.core.translation.TextTranslator
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/*
 * ML Kit engines. Text is processed on the device only. ML Kit itself reports usage data to Google
 * (identified languages, configured language pairs, input and output sizes, timing, device and app
 * details, per-installation identifier; never the text), see
 * https://developers.google.com/ml-kit/android-data-disclosure.
 */

/** ML Kit language codes as tags, e.g. "th", "zh". */
internal fun LanguageTag.toMlKit(): String? = TranslateLanguage.fromLanguageTag(value) ?: TranslateLanguage.fromLanguageTag(base)

class MlKitLanguageIdentifier : LanguageIdentifier {
    // A low threshold returns several candidates; TranslationPolicy applies the real threshold.
    // Created only after the log floor is in place (NativeLogFloor).
    private val client by lazy {
        LanguageIdentification.getClient(LanguageIdentificationOptions.Builder().setConfidenceThreshold(0.05f).build())
    }

    override suspend fun identify(text: String): List<LanguageGuess> {
        requireLogFloor()
        return client.identifyPossibleLanguages(text).await()
            .filter { it.languageTag != UNDETERMINED }
            .map { LanguageGuess(LanguageTag(it.languageTag), it.confidence) }
            .sortedByDescending { it.confidence }
    }

    private companion object {
        const val UNDETERMINED = "und"
    }
}

class MlKitTranslator : TextTranslator {
    override val provider = "mlkit"

    // ML Kit does not expose model versions; the SDK version stands in so an upgrade invalidates the cache.
    override val modelVersion = "translate-17.0.3"

    private val languages = TranslateLanguage.getAllLanguages().map(::LanguageTag).sortedBy { it.value }

    // Translator clients hold native resources: keep a few, close the least recently used.
    private val clients = object : LinkedHashMap<Pair<String, String>, Translator>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, Translator>): Boolean =
            (size > MAX_CLIENTS).also { if (it) eldest.value.close() }
    }

    override fun supportedLanguages(): List<LanguageTag> = languages

    override suspend fun translate(text: String, source: LanguageTag, target: LanguageTag): String {
        requireLogFloor()
        val from = requireNotNull(source.toMlKit()) { "unsupported source" }
        val to = requireNotNull(target.toMlKit()) { "unsupported target" }
        val client = synchronized(clients) {
            clients.getOrPut(from to to) {
                Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
            }
        }
        return client.translate(text).await()
    }

    private companion object {
        const val MAX_CLIENTS = 4
    }
}

class MlKitModelStore : ModelStore {
    private val manager = RemoteModelManager.getInstance()

    override suspend fun installed(): Set<LanguageTag> =
        manager.getDownloadedModels(TranslateRemoteModel::class.java).await().mapTo(HashSet()) { LanguageTag(it.language) }

    // ML Kit needs a model for each side of the pair; it pivots through English internally.
    override fun requiredFor(source: LanguageTag, target: LanguageTag): Set<LanguageTag> = setOf(source, target)

    override suspend fun download(language: LanguageTag, wifiOnly: Boolean) {
        val conditions = DownloadConditions.Builder().apply { if (wifiOnly) requireWifi() }.build()
        manager.download(model(language), conditions).await()
    }

    override suspend fun delete(language: LanguageTag) {
        manager.deleteDownloadedModel(model(language)).await()
    }

    /**
     * Storage used once installed, measured on a Nokia X30 for all languages (AllLanguagesTest): 39 to
     * 48 MB, except for the three listed.
     * Every model is a pair with English, so English itself adds nothing.
     */
    override fun approximateSizeBytes(language: LanguageTag): Long = when (language.base) {
        "en" -> 0
        "ja" -> 63_000_000
        "ko", "ur" -> 52_000_000
        else -> 45_000_000
    }

    private fun model(language: LanguageTag) =
        TranslateRemoteModel.Builder(requireNotNull(language.toMlKit()) { "unsupported language" }).build()
}

internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
