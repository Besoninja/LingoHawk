package app.unilingo.translator

import android.app.Application
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.unilingo.core.designsystem.theme.UnilingoTheme
import app.unilingo.core.domain.TripLanguagesRepository
import app.unilingo.feature.translate.AboutScreen
import app.unilingo.feature.translate.LanguagesScreen
import app.unilingo.feature.translate.SetupScreen
import app.unilingo.feature.translate.TranslateScreen
import app.unilingo.feature.translate.VoicePackScreen
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable

@HiltAndroidApp
class TranslatorApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CleanupWorker.schedule(this)
    }
}

enum class Start { Loading, Setup, Translate }

@HiltViewModel
class MainViewModel @Inject constructor(trip: TripLanguagesRepository) : ViewModel() {
    val start: StateFlow<Start> = trip.languages
        .map { if (it == null) Start.Setup else Start.Translate }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Start.Loading)
}

@Serializable
private data object TranslateRoute

@Serializable
private data object LanguagesRoute

@Serializable
private data object VoicePackRoute

@Serializable
private data object AboutRoute

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The volume keys change how loud translations are read, also before anything plays.
        volumeControlStream = AudioManager.STREAM_MUSIC
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        setContent {
            val start by viewModel.start.collectAsStateWithLifecycle()
            UnilingoTheme {
                Page {
                    when (start) {
                        Start.Loading -> Unit
                        Start.Setup -> SetupScreen()
                        Start.Translate -> {
                            val nav = rememberNavController()
                            NavHost(nav, startDestination = TranslateRoute) {
                                composable<TranslateRoute> {
                                    TranslateScreen(
                                        onLanguages = dropUnlessResumed { nav.navigate(LanguagesRoute) },
                                        onVoicePack = dropUnlessResumed { nav.navigate(VoicePackRoute) }
                                    )
                                }
                                composable<LanguagesRoute> {
                                    LanguagesScreen(
                                        onBack = dropUnlessResumed { nav.popBackStack() },
                                        onVoice = dropUnlessResumed { nav.navigate(VoicePackRoute) },
                                        onAbout = dropUnlessResumed { nav.navigate(AboutRoute) }
                                    )
                                }
                                composable<AboutRoute> { AboutScreen(version, onBack = dropUnlessResumed { nav.popBackStack() }) }
                                composable<VoicePackRoute> { VoicePackScreen(onBack = dropUnlessResumed { nav.popBackStack() }) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Lines and buttons across a whole tablet are hard to read and reach, so the content stays in the middle. */
@Composable
private fun Page(content: @Composable () -> Unit) = Surface(Modifier.fillMaxSize()) {
    Box(contentAlignment = Alignment.TopCenter) { Box(Modifier.widthIn(max = 640.dp).fillMaxHeight()) { content() } }
}
