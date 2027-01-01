package app.unilingo.feature.translate

import app.unilingo.core.domain.NetworkState
import app.unilingo.core.domain.SpeechToText
import app.unilingo.core.domain.VoicePack
import app.unilingo.core.domain.VoicePackRepository
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.domain.VoiceRecorder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FakeVoicePack(initial: VoicePackStatus, override val phoneSupported: Boolean = true) : VoicePackRepository {
    override val pack = VoicePack(listOf(EN, DE), bytes = 671 * MB, weak = setOf(DE))
    override val status = MutableStateFlow(initial)
    val downloads = mutableListOf<Boolean>()

    override suspend fun download(allowMetered: Boolean) {
        downloads += allowMetered
    }

    override suspend fun cancel() {
        status.value = VoicePackStatus.NotInstalled
    }

    override suspend fun remove() {
        status.value = VoicePackStatus.NotInstalled
    }
}

class FakeRecorder(private val samples: FloatArray = FloatArray(16)) : VoiceRecorder {
    var recording = false

    override suspend fun record(stop: CompletableDeferred<Unit>): FloatArray {
        recording = true
        try {
            stop.await()
        } finally {
            recording = false
        }
        return samples
    }
}

class FakeSpeech(var text: String = "Where is the station?") : SpeechToText {
    var failing = false
    var released = 0
    var transcribed = 0

    override suspend fun prepare() = check(!failing) { "model" }

    override suspend fun transcribe(samples: FloatArray): String {
        check(!failing) { "model" }
        transcribed++
        return text
    }

    override fun release() {
        released++
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceTest {
    private val recorder = FakeRecorder()
    private val speech = FakeSpeech()

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(status: VoicePackStatus = VoicePackStatus.Installed) = VoiceViewModel(FakeVoicePack(status), recorder, speech)

    @Test
    fun speechBecomesTextOnceTheUserIsDone() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.start()
        advanceUntilIdle()
        assertEquals(VoicePhase.Listening, vm.state.value.phase)
        vm.stop()
        advanceUntilIdle()
        assertEquals("Where is the station?", vm.state.value.heard)
        assertEquals(VoicePhase.Idle, vm.state.value.phase)
        vm.heardTaken()
        advanceUntilIdle()
        assertNull(vm.state.value.heard)
    }

    @Test
    fun nothingIsRecordedWithoutThePack() = runTest {
        val vm = viewModel(VoicePackStatus.NotInstalled)
        advanceUntilIdle()
        vm.start()
        advanceUntilIdle()
        assertFalse(recorder.recording)
    }

    @Test
    fun leavingTheScreenFreesTheMicrophoneAndMemoryAndDropsTheRecording() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.start()
        advanceUntilIdle()
        assertTrue(recorder.recording)
        vm.left()
        advanceUntilIdle()
        assertFalse(recorder.recording)
        assertEquals(1, speech.released)
        assertEquals(0, speech.transcribed)
        assertEquals(VoicePhase.Idle, vm.state.value.phase)
    }

    @Test
    fun silenceAndEngineFailuresAreExplained() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        speech.text = " "
        vm.start()
        vm.stop()
        advanceUntilIdle()
        assertEquals(VoiceProblem.NothingHeard, vm.state.value.problem)
        speech.failing = true
        vm.start()
        vm.stop()
        advanceUntilIdle()
        assertEquals(VoiceProblem.Failed, vm.state.value.problem)
    }

    @Test
    fun thePackIsNeverDownloadedWithoutRoomOrOverMobileDataUnasked() = runTest {
        val packs = FakeVoicePack(VoicePackStatus.NotInstalled)
        // Enough for the files, but it would leave the phone full.
        val device = FakeDevice(free = 700 * MB)
        val vm = VoicePackViewModel(packs, device, speech)
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        assertFalse(vm.state.value.fits)
        vm.download()
        advanceUntilIdle()
        assertTrue(packs.downloads.isEmpty())
        device.free = 800 * MB
        vm.download()
        advanceUntilIdle()
        device.network.value = NetworkState.Metered
        advanceUntilIdle()
        vm.download()
        advanceUntilIdle()
        assertEquals(listOf(false, true), packs.downloads)
    }
}
