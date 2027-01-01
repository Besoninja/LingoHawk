package app.unilingo.translator

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import app.unilingo.core.data.DataStoreArrivalMemory
import app.unilingo.core.data.DataStoreEspeakConsent
import app.unilingo.core.data.DataStoreLanguageUsageRepository
import app.unilingo.core.data.DataStoreOnlineVoiceConsent
import app.unilingo.core.data.DataStoreTripLanguagesRepository
import app.unilingo.core.data.DataStoreVoiceChoices
import app.unilingo.core.domain.AllVoices
import app.unilingo.core.domain.ArrivalMemory
import app.unilingo.core.domain.CountryDetector
import app.unilingo.core.domain.DeviceStatus
import app.unilingo.core.domain.ESPEAK_APP
import app.unilingo.core.domain.EspeakConsent
import app.unilingo.core.domain.LanguageModelRepository
import app.unilingo.core.domain.LanguageUsageRepository
import app.unilingo.core.domain.OnlineVoiceConsent
import app.unilingo.core.domain.OwnVoices
import app.unilingo.core.domain.PacksWithVoices
import app.unilingo.core.domain.PhraseRepository
import app.unilingo.core.domain.SpeechToText
import app.unilingo.core.domain.SpokenOutput
import app.unilingo.core.domain.TripLanguagesRepository
import app.unilingo.core.domain.UnusedLanguageCleaner
import app.unilingo.core.domain.VoiceChoices
import app.unilingo.core.domain.VoicePackRepository
import app.unilingo.core.domain.VoiceRecorder
import app.unilingo.core.speech.sherpa.MicrophoneRecorder
import app.unilingo.core.speech.sherpa.ParakeetVoicePack
import app.unilingo.core.speech.sherpa.SherpaSpeechToText
import app.unilingo.core.speech.sherpa.SherpaVoices
import app.unilingo.core.translation.LanguagePackManager
import app.unilingo.core.translation.ModelStore
import app.unilingo.core.translation.PhraseTranslator
import app.unilingo.core.translation.TextTranslator
import app.unilingo.core.translation.mlkit.MlKitModelStore
import app.unilingo.core.translation.mlkit.MlKitTranslator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

// A damaged file costs the user their settings, not the app: it starts again with the setup screen.
private val Context.settings: DataStore<Preferences> by preferencesDataStore(
    "translator_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

@Module
@InstallIn(SingletonComponent::class)
object TranslatorModule {
    @Provides @Singleton
    fun translator(): TextTranslator = MlKitTranslator()

    @Provides @Singleton
    fun models(): ModelStore = MlKitModelStore()

    @Provides @Singleton
    fun phrases(translator: TextTranslator, models: ModelStore): PhraseRepository = PhraseTranslator(translator, models)

    // Lives as long as the app, so downloads continue when the user leaves a screen.
    @Provides @Singleton
    fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides @Singleton
    fun packs(translator: TextTranslator, models: ModelStore, own: OwnVoices, scope: CoroutineScope): LanguageModelRepository =
        PacksWithVoices(LanguagePackManager(translator, models, scope), own)

    @Provides @Singleton
    fun parakeet(@ApplicationContext context: Context, scope: CoroutineScope) = ParakeetVoicePack(context, scope)

    @Provides
    fun voicePack(pack: ParakeetVoicePack): VoicePackRepository = pack

    @Provides @Singleton
    fun speechToText(pack: ParakeetVoicePack, scope: CoroutineScope): SpeechToText = SherpaSpeechToText({ pack.directory }, scope)

    @Provides @Singleton
    fun ownVoices(@ApplicationContext context: Context, scope: CoroutineScope): OwnVoices = SherpaVoices(context, scope)

    @Provides @Singleton
    fun espeak(@ApplicationContext context: Context): EspeakConsent = DataStoreEspeakConsent(context.settings)

    @Provides @Singleton
    fun spokenOutput(@ApplicationContext context: Context, scope: CoroutineScope, own: OwnVoices, espeak: EspeakConsent): SpokenOutput =
        AllVoices(AndroidSpokenOutput(context, scope), own, AndroidSpokenOutput(context, scope, ESPEAK_APP), espeak)

    @Provides @Singleton
    fun voiceChoices(@ApplicationContext context: Context): VoiceChoices = DataStoreVoiceChoices(context.settings)

    @Provides @Singleton
    fun onlineVoices(@ApplicationContext context: Context): OnlineVoiceConsent = DataStoreOnlineVoiceConsent(context.settings)

    @Provides
    fun recorder(): VoiceRecorder = MicrophoneRecorder()

    @Provides @Singleton
    fun trip(@ApplicationContext context: Context): TripLanguagesRepository = DataStoreTripLanguagesRepository(context.settings)

    @Provides @Singleton
    fun arrivals(@ApplicationContext context: Context): ArrivalMemory = DataStoreArrivalMemory(context.settings)

    @Provides @Singleton
    fun usage(@ApplicationContext context: Context): LanguageUsageRepository = DataStoreLanguageUsageRepository(context.settings)

    @Provides
    fun countries(@ApplicationContext context: Context): CountryDetector = AndroidCountryDetector(context)

    @Provides
    fun cleaner(packs: LanguageModelRepository, usage: LanguageUsageRepository, trip: TripLanguagesRepository) = UnusedLanguageCleaner(packs, usage, trip)

    @Provides @Singleton
    fun device(@ApplicationContext context: Context): DeviceStatus = AndroidDeviceStatus(context)
}
