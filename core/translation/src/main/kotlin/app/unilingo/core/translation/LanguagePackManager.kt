package app.unilingo.core.translation

import app.unilingo.core.domain.LanguageModelRepository
import app.unilingo.core.model.LanguageModelInfo
import app.unilingo.core.model.LanguageTag
import app.unilingo.core.model.ModelStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Downloads, lists and removes the translation languages on this phone. A download runs in [scope],
 * so leaving the screen that started it does not stop it.
 */
class LanguagePackManager(
    private val translator: TextTranslator,
    private val models: ModelStore,
    private val scope: CoroutineScope,
    private val wifiOnly: suspend () -> Boolean = { true }
) : LanguageModelRepository {
    private val installedLanguages = MutableStateFlow<Set<LanguageTag>?>(null)
    private val overlay = MutableStateFlow<Map<LanguageTag, ModelStatus>>(emptyMap())
    private val downloads = mutableMapOf<LanguageTag, CompletableDeferred<Unit>>()

    /** Languages on the phone; null until first read. */
    val installed: StateFlow<Set<LanguageTag>?> = installedLanguages.asStateFlow()

    init {
        scope.launch { refresh() }
    }

    override fun models(): Flow<List<LanguageModelInfo>> = combine(installedLanguages.filterNotNull(), overlay) { inst, over ->
        translator.supportedLanguages().map { language ->
            val status = over[language] ?: if (inst.any { it.sameLanguageAs(language) }) ModelStatus.Downloaded else ModelStatus.NotDownloaded
            LanguageModelInfo(language, status, models.approximateSizeBytes(language))
        }
    }

    override suspend fun download(language: LanguageTag, allowMetered: Boolean) {
        try {
            ensure(language, allowMetered)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Recorded as Failed in the list; the user can retry.
        }
    }

    override suspend fun delete(language: LanguageTag) {
        try {
            models.delete(language)
        } finally {
            refresh()
        }
    }

    /** Downloads [language] once, however many callers ask at the same time. Throws on failure. */
    suspend fun ensure(language: LanguageTag, allowMetered: Boolean = false) {
        if (installedLanguages.value?.any { it.sameLanguageAs(language) } == true) return
        var owner = false
        val pending = synchronized(downloads) {
            downloads[language] ?: CompletableDeferred<Unit>().also {
                downloads[language] = it
                owner = true
            }
        }
        if (owner) scope.launch { run(language, allowMetered, pending) }
        pending.await()
    }

    private suspend fun run(language: LanguageTag, allowMetered: Boolean, pending: CompletableDeferred<Unit>) {
        overlay.update { it + (language to ModelStatus.Downloading) }
        try {
            models.download(language, wifiOnly = !allowMetered && wifiOnly())
            refresh()
            overlay.update { it - language }
            pending.complete(Unit)
        } catch (e: CancellationException) {
            overlay.update { it - language }
            pending.cancel(e)
            throw e
        } catch (e: Exception) {
            overlay.update { it + (language to ModelStatus.Failed) }
            pending.completeExceptionally(e)
        } finally {
            synchronized(downloads) { downloads.remove(language) }
        }
    }

    private suspend fun refresh() {
        installedLanguages.value = try {
            models.installed()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            installedLanguages.value ?: emptySet()
        }
    }
}
