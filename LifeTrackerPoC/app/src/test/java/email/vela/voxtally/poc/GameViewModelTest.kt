package email.vela.voxtally.poc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testStartupWithAvailableAiDefaultsToWithAi() = runTest {
        val fakeAi = object : AiCapabilityChecker {
            override suspend fun checkStatus() = AiCapabilityState(
                status = AiModelStatus.AVAILABLE,
                statusMessage = "Gemini Nano Ready"
            )
            override fun downloadModel() = flowOf<AiCapabilityState>()
        }

        val viewModel = GameViewModel(aiCapabilityChecker = fakeAi)
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(AiModelStatus.AVAILABLE, state.aiCapability.status)
        assertFalse("Should be in With AI mode", state.isDeterministicMode)
        assertFalse("Should not prompt for download", state.showStartupDownloadPrompt)
    }

    @Test
    fun testStartupWithDownloadableAiPromptsAndDefaultsToNoAi() = runTest {
        val fakeAi = object : AiCapabilityChecker {
            override suspend fun checkStatus() = AiCapabilityState(
                status = AiModelStatus.DOWNLOADABLE,
                statusMessage = "Model ready to download"
            )
            override fun downloadModel() = flowOf<AiCapabilityState>()
        }

        val viewModel = GameViewModel(aiCapabilityChecker = fakeAi)
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(AiModelStatus.DOWNLOADABLE, state.aiCapability.status)
        assertTrue("Should default to No AI mode", state.isDeterministicMode)
        assertTrue("Should prompt for download at startup", state.showStartupDownloadPrompt)

        viewModel.processIntent(GameIntent.DismissStartupDownloadPrompt)
        assertFalse(viewModel.state.value.showStartupDownloadPrompt)
    }

    @Test
    fun testStartupWithUnavailableAiDefaultsToNoAiWithoutPrompt() = runTest {
        val fakeAi = object : AiCapabilityChecker {
            override suspend fun checkStatus() = AiCapabilityState(
                status = AiModelStatus.UNAVAILABLE,
                statusMessage = "Hardware unsupported"
            )
            override fun downloadModel() = flowOf<AiCapabilityState>()
        }

        val viewModel = GameViewModel(aiCapabilityChecker = fakeAi)
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(AiModelStatus.UNAVAILABLE, state.aiCapability.status)
        assertTrue("Should default to No AI mode", state.isDeterministicMode)
        assertFalse("Should not prompt for download", state.showStartupDownloadPrompt)
    }

    @Test
    fun testTriggerDownloadCompletesAndPromptsToSwitch() = runTest {
        val fakeAi = object : AiCapabilityChecker {
            override suspend fun checkStatus() = AiCapabilityState(
                status = AiModelStatus.DOWNLOADABLE,
                statusMessage = "Model ready"
            )
            override fun downloadModel() = flow {
                emit(AiCapabilityState(status = AiModelStatus.DOWNLOADING, statusMessage = "Downloading...", downloadProgressBytes = 500L))
                emit(AiCapabilityState(status = AiModelStatus.AVAILABLE, statusMessage = "Download complete"))
            }
        }

        val viewModel = GameViewModel(aiCapabilityChecker = fakeAi)
        advanceUntilIdle()

        assertTrue(viewModel.state.value.showStartupDownloadPrompt)

        viewModel.processIntent(GameIntent.TriggerAiModelDownload)
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(AiModelStatus.AVAILABLE, state.aiCapability.status)
        assertTrue("Should show download complete prompt", state.showDownloadCompletePrompt)

        viewModel.processIntent(GameIntent.SetDeterministicMode(false))
        viewModel.processIntent(GameIntent.DismissDownloadCompletePrompt)

        assertFalse(viewModel.state.value.isDeterministicMode)
        assertFalse(viewModel.state.value.showDownloadCompletePrompt)
    }

    @Test
    fun testNoAiModeExecutesRegexCommandsDirectly() = runTest {
        val fakeAi = object : AiCapabilityChecker {
            override suspend fun checkStatus() = AiCapabilityState(
                status = AiModelStatus.AVAILABLE,
                statusMessage = "Ready"
            )
            override fun downloadModel() = flowOf<AiCapabilityState>()
        }

        val viewModel = GameViewModel(aiCapabilityChecker = fakeAi)
        advanceUntilIdle()

        // Start game
        viewModel.processIntent(GameIntent.StartGame(listOf("Chris", "Sarah"), 40))
        advanceUntilIdle()

        // Explicitly switch to "No AI" mode
        viewModel.processIntent(GameIntent.SetDeterministicMode(true))
        assertTrue(viewModel.state.value.isDeterministicMode)

        // Submit command
        viewModel.processIntent(GameIntent.SubmitTextCommand("Chris takes 5 damage", "Sarah"))
        advanceUntilIdle()

        val chris = viewModel.state.value.players.first { it.name == "Chris" }
        assertEquals(35, chris.life)
        assertTrue(viewModel.state.value.lastLog?.contains("No AI (Regex)") == true)
    }
}
