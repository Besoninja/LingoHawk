package app.unilingo.core.translation.mlkit

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.unilingo.core.model.LanguageTag
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Needs a real phone, Wi-Fi and about 3 GB: downloads every language, translates a made-up sentence
 * there and back, and measures the size. It checks that every language works, not how good it is.
 * Run by hand.
 */
@RunWith(AndroidJUnit4::class)
class AllLanguagesTest {
    @Test
    fun everyLanguageDownloadsAndTranslatesBothWays() = runBlocking {
        val store = MlKitModelStore()
        val translator = MlKitTranslator()
        val languages = translator.supportedLanguages() - LanguageTag.English
        assertEquals(58, languages.size)
        val permits = Semaphore(4)
        val downloads = coroutineScope {
            languages.map { l -> async { permits.withPermit { l to runCatching { store.download(l, wifiOnly = true) } } } }.awaitAll()
        }
        val models = File(InstrumentationRegistry.getInstrumentation().targetContext.noBackupFilesDir, "com.google.mlkit.translate.models")
        val problems = downloads.filter { it.second.isFailure }.map { "${it.first}: download ${it.second.exceptionOrNull()}" }.toMutableList()
        for (l in downloads.filter { it.second.isSuccess }.map { it.first }) {
            val result = runCatching {
                val there = translator.translate(SENTENCE, LanguageTag.English, l)
                there to translator.translate(there, l, LanguageTag.English)
            }
            val folder = models.listFiles().orEmpty().firstOrNull { l.toMlKit() in it.name.split('_') }
            val mb = (folder?.walk()?.filter { it.isFile }?.sumOf { it.length() } ?: 0) / 1_000_000
            result.onSuccess { (there, back) ->
                Log.w("ALLLANG", "$l|$mb|$there|$back")
                if (there.isBlank() || back.isBlank() || there == SENTENCE) problems += "$l: '$there' / '$back'"
            }.onFailure { problems += "$l: $it" }
        }
        Log.w("ALLLANG", "PROBLEMS ${problems.size}: $problems")
        assertTrue(problems.toString(), problems.isEmpty())
    }

    private companion object {
        const val SENTENCE = "Where is the train station?"
    }
}
