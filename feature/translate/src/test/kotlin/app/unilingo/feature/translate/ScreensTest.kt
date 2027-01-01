package app.unilingo.feature.translate

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import app.unilingo.core.designsystem.component.filterLanguages
import app.unilingo.core.designsystem.component.sortedByName
import app.unilingo.core.designsystem.theme.UnilingoTheme
import app.unilingo.core.domain.DownloadPlan
import app.unilingo.core.domain.NetworkState
import app.unilingo.core.domain.SpeakResult
import app.unilingo.core.domain.SpeechEngine
import app.unilingo.core.domain.SpokenSupport
import app.unilingo.core.domain.SystemVoice
import app.unilingo.core.domain.VoicePackFailure
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.domain.VoiceSource
import app.unilingo.core.model.LanguageModelInfo
import app.unilingo.core.model.LanguageTag
import app.unilingo.core.model.ModelStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// The oldest version the app runs on, the phone's, and newer.
@Config(sdk = [30, 34, 35])
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(
        result: TranslationResult = TranslationResult.None,
        download: DownloadPrompt? = null,
        text: String = "",
        actions: TranslateActions = TranslateActions()
    ) =
        compose.setContent { UnilingoTheme { TranslateContent(TranslateUiState(EN, DE, listOf(EN, DE, FR), result, download), text, actions) } }

    private fun prompt(free: Long = 10_000 * MB, network: NetworkState = NetworkState.Unmetered) =
        DownloadPrompt(DownloadPlan(listOf(DE), 45 * MB, free), network, DownloadStatus.Ready)

    @Test
    fun theOriginalAndTheWarningAreShownWithTheTranslation() {
        show(TranslationResult.Done("Where is it?", "Wo ist es?", EN, DE), text = "Where is it?")
        compose.onNodeWithText("Original (English)").performScrollTo().assertIsDisplayed()
        assertEquals(2, compose.onAllNodesWithText("Where is it?").fetchSemanticsNodes().size)
        compose.onNodeWithText("Machine translation (German)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Wo ist es?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("allergies", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theDownloadPromptNamesTheLanguage() {
        var asked = 0
        show(download = prompt(), actions = TranslateActions(onDownload = { asked++ }))
        compose.onNodeWithText("Download German to translate").assertIsDisplayed()
        compose.onNodeWithText("Download").performScrollTo().assertIsEnabled().performClick()
        assertEquals(1, asked)
    }

    @Test
    fun tooLittleStorageDisablesTheDownload() {
        show(download = prompt(free = 50 * MB))
        compose.onNodeWithText("Not enough free storage", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Download").assertIsNotEnabled()
    }

    @Test
    fun beingOfflineDisablesTheDownload() {
        show(download = prompt(network = NetworkState.Offline))
        compose.onNodeWithText("You're offline", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Download").assertIsNotEnabled()
    }

    @Test
    fun mobileDataIsNamedOnTheButton() {
        show(download = prompt(network = NetworkState.Metered))
        compose.onNodeWithText("Download using mobile data").performScrollTo().assertIsEnabled()
    }

    @Test
    fun setupNeedsBothLanguages() {
        var saved: Any? = null
        compose.setContent { UnilingoTheme { SetupContent(listOf(EN, DE, FR), EN, null, {}, { a, b -> saved = a to b }) } }
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        compose.onNodeWithText("I want to translate to").performClick()
        compose.onNodeWithText("German").performClick()
        compose.onNodeWithText("Continue").assertIsEnabled().performClick()
        assertEquals(EN to DE, saved)
    }

    private fun voice(status: VoicePackStatus, language: LanguageTag = EN, phoneSupported: Boolean = true) {
        val pack = FakeVoicePack(status).pack
        compose.setContent {
            UnilingoTheme { VoiceBarContent(language, VoiceUiState(pack, phoneSupported, status), microphoneDenied = false, {}, {}, {}) }
        }
    }

    @Test
    fun aLanguageWithoutVoiceInputSaysSo() {
        voice(VoicePackStatus.Installed, language = FR)
        compose.onNodeWithText("Voice input isn't available in French. You can type instead.").assertIsDisplayed()
    }

    @Test
    fun aLanguageWithManyMistakesSaysSo() {
        voice(VoicePackStatus.Installed, language = DE)
        compose.onNodeWithText("Voice input makes more mistakes in German. Check the text before you use it.").assertIsDisplayed()
    }

    @Test
    fun aPhoneThatCannotRunItSaysSo() {
        voice(VoicePackStatus.NotInstalled, phoneSupported = false)
        compose.onNodeWithText("This phone can't run voice input. You can type instead.").assertIsDisplayed()
    }

    @Test
    fun speakingIsOfferedWithThePackAndOptionalWithoutIt() {
        voice(VoicePackStatus.Installed)
        compose.onNodeWithText("Speak English").assertIsEnabled()
    }

    @Test
    fun theVoicePackShowsItsSizesBeforeTheDownload() {
        val pack = FakeVoicePack(VoicePackStatus.NotInstalled).pack
        compose.setContent {
            UnilingoTheme {
                VoicePackContent(VoicePackUiState(pack, true, VoicePackStatus.NotInstalled, 10_000 * MB, NetworkState.Unmetered), {}, {}, {}, {})
            }
        }
        compose.onNodeWithText("Download: 671 MB. It is kept on this phone.").assertIsDisplayed()
        compose.onNodeWithText("Download voice pack").assertIsEnabled()
        compose.onNodeWithText("This is optional", substring = true).assertIsDisplayed()
    }

    private fun spoken(state: SpokenUiState, actions: SpokenActions = SpokenActions()) =
        compose.setContent { UnilingoTheme { SpokenBarContent(DE, state, actions) } }

    private fun voices(vararg voices: SystemVoice, internet: NetworkState = NetworkState.Unmetered, download: VoiceDownload? = null) =
        SpokenUiState(SpeechEngine.Ready(voices.toList()), internet, downloads = listOfNotNull(download).associateBy { DE })

    private val germanVoice = SystemVoice("de-1", LanguageTag("de-DE"), offline = true, installed = true)
    private val missingVoice = germanVoice.copy(id = "de-4", installed = false)
    private val onlineVoice = germanVoice.copy(id = "de-3", offline = false)

    private val speechButtons =
        listOf("Play in German", "Download German voice", "Speak online", "Try again", "Open voice settings", "Choose a voice", "Download", "Stop")

    /** The one message, if any, and exactly these buttons. */
    private fun shows(message: String?, vararg buttons: String) {
        if (message != null) compose.onNodeWithText(message).assertIsDisplayed()
        for (button in speechButtons) {
            if (button in buttons) compose.onNodeWithText(button).assertIsEnabled() else compose.onNodeWithText(button).assertDoesNotExist()
        }
    }

    @Test
    fun anInstalledVoiceNeedsNoMessage() {
        spoken(voices(germanVoice, onlineVoice))
        shows(null, "Play in German")
        compose.onNodeWithText("voice", substring = true).assertDoesNotExist()
    }

    @Test
    fun anInstalledVoicePlaysOffline() {
        spoken(voices(germanVoice, internet = NetworkState.Offline))
        shows(null, "Play in German")
        compose.onNodeWithText("offline", substring = true).assertDoesNotExist()
    }

    @Test
    fun aMissingVoiceIsOfferedForDownload() {
        var asked = 0
        spoken(voices(missingVoice), SpokenActions(onGetVoice = { asked++ }))
        shows("The German voice isn't downloaded yet.", "Download German voice")
        compose.onNodeWithText("Download German voice").performClick()
        assertEquals(1, asked)
    }

    @Test
    fun aMissingVoiceOffline() {
        spoken(voices(missingVoice, internet = NetworkState.Offline))
        shows("You're offline. Connect to the internet to download the German voice.")
    }

    @Test
    fun aMissingVoiceWithAnOnlineOne() {
        spoken(voices(missingVoice, onlineVoice))
        shows(
            "The German voice isn't downloaded yet. You can download it for offline use or use an online voice.",
            "Download German voice",
            "Speak online"
        )
    }

    @Test
    fun aMissingVoiceWithAnOnlineOneOffline() {
        spoken(voices(missingVoice, onlineVoice, internet = NetworkState.Offline))
        shows("You're offline. Connect to the internet to download the German voice or use an online voice.")
    }

    @Test
    fun onlyAnOnlineVoice() {
        var asked = 0
        spoken(voices(onlineVoice), SpokenActions(onSpeakOnline = { asked++ }))
        shows("The German voice is only available while you're online.", "Speak online")
        compose.onNodeWithText("Speak online").performClick()
        assertEquals(1, asked)
    }

    @Test
    fun onlyAnOnlineVoiceOffline() {
        spoken(voices(onlineVoice, internet = NetworkState.Offline))
        shows("The German voice is only available while you're online. You're offline right now.")
    }

    @Test
    fun aLanguageWithoutAnyVoiceSaysSo() {
        spoken(voices(germanVoice.copy(locale = LanguageTag("fr-FR"))))
        shows("There's no German voice yet. You can show the text on the screen instead.")
    }

    @Test
    fun theEngineIsStillStarting() {
        spoken(SpokenUiState())
        shows("Checking voice availability…")
    }

    @Test
    fun anEngineFailureIsNotAMissingLanguage() {
        var asked = 0
        spoken(SpokenUiState(SpeechEngine.Failed), SpokenActions(onRetry = { asked++ }))
        shows("We couldn't check whether a German voice is available.", "Try again")
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, asked)
    }

    @Test
    fun aRunningDownloadHasNoButtons() {
        spoken(voices(missingVoice, onlineVoice, download = VoiceDownload.Running))
        shows("Downloading German voice…")
    }

    @Test
    fun aFailedDownloadCanBeTriedAgainOrDoneInTheSettings() {
        spoken(voices(missingVoice, download = VoiceDownload.Failed), SpokenActions(onVoiceSettings = {}))
        shows("The German voice didn't finish downloading.", "Try again", "Open voice settings")
    }

    @Test
    fun withoutASettingsScreenOnlyTryAgainIsLeft() {
        spoken(voices(missingVoice, download = VoiceDownload.Failed))
        shows("The German voice didn't finish downloading.", "Try again")
    }

    @Test
    fun aFailedDownloadOfflineSaysOffline() {
        spoken(voices(missingVoice, internet = NetworkState.Offline, download = VoiceDownload.Failed), SpokenActions(onVoiceSettings = {}))
        shows("You're offline. Connect to the internet to download the German voice.")
    }

    @Test
    fun aVoiceThatArrivedLateCanBePlayed() {
        spoken(voices(germanVoice, download = VoiceDownload.Failed))
        shows(null, "Play in German")
    }

    @Test
    fun theDownloadOfAnotherLanguageIsNotShown() {
        spoken(voices(missingVoice).copy(downloads = mapOf(FR to VoiceDownload.Running, EN to VoiceDownload.Failed)))
        shows("The German voice isn't downloaded yet.", "Download German voice")
    }

    @Test
    fun anUnreachableOnlineVoiceIsNotCalledOffline() {
        spoken(voices(onlineVoice).copy(problem = SpeakResult.Network))
        compose.onNodeWithText("The online voice couldn't be reached. Try again.").assertIsDisplayed()
        shows("The German voice is only available while you're online.", "Speak online")
    }

    @Test
    fun whileSpeakingOnlineItCanBeStopped() {
        spoken(voices(onlineVoice).copy(speaking = true))
        shows(null, "Stop")
    }

    @Test
    fun onlineSpeechIsExplainedWithTwoWaysOut() {
        val answers = mutableListOf<String>()
        compose.setContent { UnilingoTheme { OnlineVoiceDialog({ answers += "continue" }, { answers += "cancel" }) } }
        compose.onNodeWithText(
            "Online speech may send your translated text to your phone's speech engine provider. Offline voices do not require this."
        ).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(listOf("cancel", "continue"), answers)
    }

    @Test
    fun onlineVoicesCanBeSwitchedOffOnTheLanguagesScreen() {
        val asked = mutableListOf<Boolean>()
        compose.setContent {
            UnilingoTheme {
                LanguagesContent(LanguagesUiState(), {}, {}, {}, {}, {}, {}, {}, onlineVoices = true, onOnlineVoices = { asked += it })
            }
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Use online voices"))
        compose.onNodeWithText("Use online voices").assertIsOn().performClick()
        assertEquals(listOf(false), asked)
    }

    @Test
    fun voicesAreNumberedAndPlayWhenTapped() {
        var chosen: SystemVoice? = null
        spoken(voices(germanVoice, germanVoice.copy(id = "de-2"), onlineVoice), SpokenActions(onChoose = { chosen = it }))
        compose.onNodeWithText("Choose a voice").performClick()
        compose.onNodeWithText("Voice 1").assertIsSelected()
        compose.onNodeWithText("Voice 3").assertDoesNotExist()
        compose.onNodeWithText("Voice 2").performClick()
        assertEquals("de-2", chosen?.id)
    }

    @Test
    fun oneVoiceLeavesNothingToChoose() {
        spoken(voices(germanVoice, germanVoice.copy(id = "de-DE-language")))
        compose.onNodeWithText("Choose a voice").assertDoesNotExist()
    }

    private val ownVoice = missingVoice.copy(id = "own", source = VoiceSource.Own, bytes = 76_000_000)

    private fun hasButton(text: String) = compose.onNodeWithText(text).assertHasClickAction()

    @Test
    fun theAppsOwnVoiceShowsItsSizeFirst() {
        spoken(voices(ownVoice.copy(download = VoicePackStatus.NotInstalled)))
        compose.onNodeWithText("The German voice isn't downloaded yet. Download: 76 MB. It is kept on this phone.").assertIsDisplayed()
        hasButton("Download German voice")
    }

    @Test
    fun theAppsOwnVoiceShowsItsProgressAndCanBeStopped() {
        var stopped = 0
        val running = ownVoice.copy(download = VoicePackStatus.Downloading(38_000_000, waiting = false))
        spoken(voices(running), SpokenActions(onCancelDownload = { stopped++ }))
        compose.onNodeWithText("Downloading: 38 of 76 MB").assertIsDisplayed()
        compose.onNodeWithText("Download German voice").assertDoesNotExist()
        hasButton("Cancel download").performClick()
        assertEquals(1, stopped)
    }

    @Test
    fun aFailedDownloadOfTheAppsOwnVoiceCanBeTriedAgain() {
        spoken(voices(ownVoice.copy(download = VoicePackStatus.Failed(VoicePackFailure.Download))), SpokenActions(onVoiceSettings = {}))
        compose.onNodeWithText("The German voice didn't finish downloading.").assertIsDisplayed()
        hasButton("Try again")
        // Those settings belong to Google's speech app and would not help.
        compose.onNodeWithText("Open voice settings").assertDoesNotExist()
    }

    private val georgian = LanguageTag("ka")

    private fun georgian(espeak: SpeechEngine, allowed: Boolean, internet: NetworkState = NetworkState.Unmetered, actions: SpokenActions = SpokenActions()) =
        compose.setContent {
            val engine = SpeechEngine.Combined(SpeechEngine.Ready(listOf(germanVoice)), emptyList(), espeak, allowed)
            UnilingoTheme { SpokenBarContent(georgian, SpokenUiState(engine, internet), actions) }
        }

    @Test
    fun espeakIsExplainedBeforeItIsFetched() {
        var asked = 0
        georgian(SpeechEngine.Missing, allowed = false, actions = SpokenActions(onGetEspeak = { asked++ }))
        compose.onNodeWithText("The free app eSpeak NG can read Georgian aloud.", substring = true).assertIsDisplayed()
        hasButton("Get eSpeak NG").performClick()
        assertEquals(1, asked)
    }

    @Test
    fun espeakIsNotOfferedOffline() {
        georgian(SpeechEngine.Missing, allowed = false, internet = NetworkState.Offline)
        compose.onNodeWithText("You're offline. Connect to the internet to download the Georgian voice.").assertIsDisplayed()
        compose.onNodeWithText("Get eSpeak NG").assertDoesNotExist()
    }

    private val robot = SystemVoice("ka", georgian, offline = true, installed = true, source = VoiceSource.Espeak)

    @Test
    fun anInstalledEspeakStillNeedsPermission() {
        georgian(SpeechEngine.Ready(listOf(robot)), allowed = false)
        compose.onNodeWithText("It receives only the text it reads.", substring = true).assertIsDisplayed()
        hasButton("Use eSpeak NG")
        compose.onNodeWithText("Play in Georgian").assertDoesNotExist()
    }

    @Test
    fun espeakWithoutItsVoicesMustBeOpenedOnce() {
        georgian(SpeechEngine.Failed, allowed = true)
        hasButton("Open eSpeak NG once to finish setting it up")
    }

    @Test
    fun espeakIsNamedWhereItSpeaks() {
        georgian(SpeechEngine.Ready(listOf(robot)), allowed = true)
        hasButton("Play in Georgian")
        compose.onNodeWithText("eSpeak NG · Robotic voice").assertIsDisplayed()
    }

    @Test
    fun theLanguageListTellsWhatCanBeReadAloud() {
        val state = LanguagesUiState(available = listOf("de", "ka", "gl").map { LanguageModelInfo(LanguageTag(it), ModelStatus.NotDownloaded, 45 * MB) })
        val engine = SpeechEngine.Combined(SpeechEngine.Ready(listOf(germanVoice)), emptyList(), SpeechEngine.Missing, espeakAllowed = false)
        compose.setContent { UnilingoTheme { LanguagesContent(state, {}, {}, {}, {}, {}, {}, {}, engine = engine) } }
        for ((name, label) in listOf("German" to " · Reading aloud", "Georgian" to " · Reading aloud · Robotic voice", "Galician" to " · Text only")) {
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(name))
            compose.onNode(hasText(name) and hasText(label, substring = true)).assertExists()
        }
    }

    @Test
    fun withoutGooglesSpeechAppItIsOffered() {
        var opened = 0
        spoken(SpokenUiState(SpeechEngine.Missing), SpokenActions(onGetApp = { opened++ }))
        shows("Reading aloud needs Google's free speech app from the Play Store.", "Download")
        compose.onNodeWithText("Download").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun theMeaningCheckIsAButtonThatThenShowsTheResult() {
        val done = TranslationResult.Done("Where is it?", "Wo ist es?", EN, DE)
        var asked = 0
        compose.setContent {
            UnilingoTheme { TranslateContent(TranslateUiState(EN, DE, result = done), "Where is it?", TranslateActions(onCheck = { asked++ })) }
        }
        compose.onNodeWithText("Check the meaning in English").performScrollTo().performClick()
        assertEquals(1, asked)
    }

    @Test
    fun theCheckedMeaningIsShownBelowTheTranslation() {
        val done = TranslationResult.Done("Where is it?", "Wo ist es?", EN, DE)
        compose.setContent {
            UnilingoTheme {
                TranslateContent(TranslateUiState(EN, DE, result = done, check = MeaningCheck(done, "Where's it?")), "Where is it?", TranslateActions())
            }
        }
        compose.onNodeWithText("Translated back to English").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Where's it?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Wo ist es?").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun setupSuggestsTheCountrysLanguageButLetsTheUserDecide() {
        compose.setContent { UnilingoTheme { SetupContent(listOf(EN, DE, FR), EN, Arrival("DE", DE), {}, { _, _ -> }) } }
        compose.onNodeWithText("You seem to be in Germany. Translate to German?").assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        compose.onNodeWithText("Use German").performClick()
        compose.onNodeWithText("Continue").assertIsEnabled()
    }

    @Test
    fun theLocationIsExplainedBeforeAndroidAsks() {
        compose.setContent { UnilingoTheme { LookUpDialogs(LookUp.NeedsLocation, {}, {}, {}, {}) } }
        compose.onNodeWithText("sends a rounded position (about 10 km) to Google", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Use location once").assertIsEnabled()
    }

    private fun trip(
        readiness: TripReadiness,
        speech: SpokenUiState = SpokenUiState(internet = NetworkState.Unmetered),
        onDownload: () -> Unit = {
        }
    ) = compose.setContent { UnilingoTheme { TripCard(readiness, onDownload, {}, speech, SpokenActions()) } }

    @Test
    fun aTripWithEverythingOnThePhoneIsReady() {
        trip(TripReadiness(EN, DE, null, false, VoiceReadiness.Ready, SpokenSupport.Ready, NetworkState.Offline))
        compose.onNodeWithText("Ready for German without internet").assertIsDisplayed()
    }

    @Test
    fun aTripIsNotReadyWhileTheVoiceIsUnknown() {
        trip(TripReadiness(EN, DE, null, false, VoiceReadiness.Ready, SpokenSupport.Unknown, NetworkState.Offline))
        compose.onNodeWithText("Ready for German without internet").assertDoesNotExist()
        compose.onNodeWithText("We couldn't check whether a German voice is available.").assertIsDisplayed()
    }

    @Test
    fun aTripTellsWhyTheVoiceCannotBeFetchedOffline() {
        trip(TripReadiness(EN, DE, null, false, VoiceReadiness.Ready, SpokenSupport.NeedsDownload, NetworkState.Offline), SpokenUiState())
        compose.onNodeWithText("You're offline. Connect to the internet to download the German voice.").assertIsDisplayed()
    }

    @Test
    fun aTripShowsWhatIsStillMissing() {
        var asked = 0
        val plan = DownloadPlan(listOf(DE), 45 * MB, 10_000 * MB)
        trip(TripReadiness(EN, DE, plan, false, VoiceReadiness.Available, SpokenSupport.Unavailable, NetworkState.Unmetered)) { asked++ }
        compose.onNodeWithText("Get ready for German").assertIsDisplayed()
        compose.onNodeWithText("Not available for German").assertIsDisplayed()
        compose.onNodeWithText("Download").performClick()
        assertEquals(1, asked)
    }

    @Test
    fun aboutShowsThePrivacyTextAndOpensLicences() {
        compose.setContent { UnilingoTheme { AboutScreen("1.0", onBack = {}) } }
        compose.onNodeWithText("Version 1.0").assertIsDisplayed()
        compose.onNodeWithText("What you type or say stays on this phone", substring = true).assertIsDisplayed()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("LingoHawk"))
        compose.onNodeWithText("LingoHawk").performClick()
        compose.onNodeWithText("GNU GENERAL PUBLIC LICENSE", substring = true).assertIsDisplayed()
    }

    @Test
    fun aboutLinksToThePrivacyPolicyAndTheSource() {
        val opened = mutableListOf<String>()
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        compose.setContent { CompositionLocalProvider(LocalUriHandler provides browser) { UnilingoTheme { AboutScreen("1.0", onBack = {}) } } }
        listOf("besoninja.github.io/LingoHawk/privacy.html", "github.com/Besoninja/LingoHawk").forEach {
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(it))
            compose.onNodeWithText(it).performClick()
        }
        assertEquals(listOf("https://besoninja.github.io/LingoHawk/privacy.html", "https://github.com/Besoninja/LingoHawk"), opened)
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl")
    fun theScreensWorkRightToLeft() {
        val ar = LanguageTag("ar")
        compose.setContent {
            UnilingoTheme { TranslateContent(TranslateUiState(EN, ar, result = TranslationResult.Done("Hello", "مرحبا", EN, ar)), "Hello", TranslateActions()) }
        }
        compose.onNodeWithText("مرحبا").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun theInterfaceFollowsThePhonesLanguage() {
        show(TranslationResult.Done("Where is it?", "Wo ist es?", EN, DE), text = "Where is it?")
        compose.onNodeWithText("Maschinelle Übersetzung (Deutsch)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Bedeutung prüfen (Englisch)").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "cs-rCZ")
    fun languagesAreSortedAndFoundTheLocalWay() {
        val names = listOf("cs", "en", "de", "da").map(::LanguageTag)
        val czech = java.util.Locale.forLanguageTag("cs")
        // Angličtina, čeština, dánština, němčina: by character code, Č would come last.
        assertEquals(listOf("en", "cs", "da", "de"), names.sortedByName(czech).map { it.value })
        assertEquals(listOf(LanguageTag("cs")), filterLanguages("cestina", names, czech))
        assertEquals(listOf(LanguageTag("cs")), filterLanguages("czech", names, czech))
    }
}
