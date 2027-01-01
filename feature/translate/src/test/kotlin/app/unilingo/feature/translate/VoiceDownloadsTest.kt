package app.unilingo.feature.translate

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import app.unilingo.core.domain.GOOGLE_SPEECH_APP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class VoiceDownloadsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val screen = Robolectric.buildActivity(Activity::class.java).get()

    @Before fun setUp() = shadowOf(app).checkActivities(true)

    private fun screenOf(id: String, filter: IntentFilter) {
        val install = ComponentName(id, "$id.Main")
        shadowOf(app.packageManager).addActivityIfNotPresent(install)
        shadowOf(app.packageManager).addIntentFilterForActivity(install, filter.apply { addCategory("android.intent.category.DEFAULT") })
    }

    private fun speechApp(id: String) = screenOf(id, IntentFilter(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))

    private fun playStore() = screenOf("com.android.vending", IntentFilter(Intent.ACTION_VIEW).apply { addDataScheme("market") })

    private fun opened() = shadowOf(app).nextStartedActivity

    @Test
    fun googlesListIsOpenedAndNeverTheMakers() {
        speechApp("com.example.maker")
        speechApp(GOOGLE_SPEECH_APP)
        playStore()
        assertTrue(openVoiceDownloads(screen))
        assertEquals(GOOGLE_SPEECH_APP, opened().`package`)
    }

    @Test
    fun withoutGooglesAppItsStorePageIsOpened() {
        speechApp("com.example.maker")
        playStore()
        assertTrue(openVoiceDownloads(screen))
        val store = opened()
        assertEquals("com.android.vending", store.`package`)
        assertEquals("market://details?id=$GOOGLE_SPEECH_APP", store.dataString)
    }

    @Test
    fun aPhoneWithoutGoogleSaysSo() {
        speechApp("com.example.maker")
        assertFalse(openVoiceDownloads(screen))
        assertNull(opened())
    }

    @Test
    fun voiceSettingsAreOfferedOnlyIfGooglesAppHasThem() {
        speechApp("com.example.maker")
        playStore()
        assertFalse(hasVoiceSettings(screen))
        assertFalse(openVoiceSettings(screen))
        assertNull(opened())
        speechApp(GOOGLE_SPEECH_APP)
        assertTrue(hasVoiceSettings(screen))
        assertTrue(openVoiceSettings(screen))
        assertEquals(GOOGLE_SPEECH_APP, opened().`package`)
    }
}
