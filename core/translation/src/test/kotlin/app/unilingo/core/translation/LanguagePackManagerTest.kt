package app.unilingo.core.translation

import app.unilingo.core.model.LanguageTag
import app.unilingo.core.model.ModelStatus
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LanguagePackManagerTest {
    private val store = FakeModelStore(setOf(EN))

    private fun TestScope.manager() = LanguagePackManager(FakeTranslator(), store, backgroundScope)

    private suspend fun LanguagePackManager.status(language: LanguageTag) = models().first().single { it.language == language }.status

    @Test
    fun `leaving the screen does not stop a download`() = runTest {
        val packs = manager()
        store.downloadGate = CompletableDeferred()
        val screen = launch { packs.download(TH) }
        testScheduler.runCurrent()
        assertEquals(ModelStatus.Downloading, packs.status(TH))
        screen.cancel()
        testScheduler.runCurrent()
        assertEquals(ModelStatus.Downloading, packs.status(TH))
        store.downloadGate!!.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(ModelStatus.Downloaded, packs.status(TH))
    }

    @Test
    fun `Wi-Fi only unless the user agreed to mobile data`() = runTest {
        val packs = manager()
        packs.download(TH)
        packs.download(JA, allowMetered = true)
        assertEquals(listOf(TH to true, JA to false), store.downloads)
    }

    @Test
    fun `a failed download is marked and can be tried again`() = runTest {
        val packs = manager()
        store.failDownload = IOException("offline")
        packs.download(TH)
        assertEquals(ModelStatus.Failed, packs.status(TH))
        store.failDownload = null
        packs.download(TH)
        assertEquals(ModelStatus.Downloaded, packs.status(TH))
    }

    @Test
    fun `typed text keeps links and emoji`() = runTest {
        val phrases = PhraseTranslator(FakeTranslator(), store)
        assertEquals("[en>th]See https://example.invalid 🙂", phrases.translate("See https://example.invalid 🙂", EN, TH))
        advanceUntilIdle()
    }
}
