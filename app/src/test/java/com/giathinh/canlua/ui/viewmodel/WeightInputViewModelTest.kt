package com.giathinh.canlua.ui.viewmodel

import com.giathinh.canlua.R
import com.giathinh.canlua.data.bluetooth.MockScaleClient
import com.giathinh.canlua.data.bluetooth.PairedScaleDevice
import com.giathinh.canlua.data.bluetooth.ScaleCaptureMode
import com.giathinh.canlua.data.bluetooth.ScaleClock
import com.giathinh.canlua.data.bluetooth.ScaleConnectionException
import com.giathinh.canlua.data.bluetooth.ScaleConnectionState
import com.giathinh.canlua.data.bluetooth.ScaleDataSource
import com.giathinh.canlua.data.bluetooth.ScaleReading
import com.giathinh.canlua.data.bluetooth.ScaleReadingStabilizer
import com.giathinh.canlua.data.model.Card
import com.giathinh.canlua.data.model.WeightEntry
import com.giathinh.canlua.domain.CardMutationResult
import com.giathinh.canlua.repository.SettingsRepository
import com.giathinh.canlua.repository.SyncableCardRepository
import com.giathinh.canlua.repository.WeighDefaults
import com.giathinh.canlua.util.TextToSpeechManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

@OptIn(ExperimentalCoroutinesApi::class)
class WeightInputViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val repository = mockk<SyncableCardRepository>(relaxed = true)
    private val ttsManager = mockk<TextToSpeechManager>(relaxed = true)
    private val settingsRepository = mockk<SettingsRepository>(relaxed = true)
    private val scaleDataSource = mockk<ScaleDataSource>(relaxed = true)
    private val mockScaleClient = mockk<MockScaleClient>(relaxed = true)
    private var fakeClockMs = 0L
    private lateinit var scaleStabilizer: ScaleReadingStabilizer

    private val defaultCard = Card(
        id = 1L,
        name = "Thẻ Test",
        date = Date(),
        bagWeight = 1.0,
        impurityWeight = 0.5,
        pricePerKg = 8000.0,
        moisturePercent = 14.5,
        isLocked = false
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeClockMs = 0L
        scaleStabilizer = ScaleReadingStabilizer(clock = ScaleClock { fakeClockMs })
        every { settingsRepository.ttsEnabled } returns flowOf(false)
        every { settingsRepository.isTtsEnabled() } returns false
        every { settingsRepository.weighDefaults } returns flowOf(WeighDefaults())
        every { settingsRepository.getWeighDefaults() } returns WeighDefaults()
        coEvery { repository.getCardById(1L) } returns defaultCard
        every { repository.getCardByIdFlow(1L) } returns flowOf(defaultCard)
        every { repository.getWeightEntriesByCardId(1L) } returns flowOf(emptyList())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): WeightInputViewModel {
        return WeightInputViewModel(
            repository = repository,
            ttsManager = ttsManager,
            settingsRepository = settingsRepository,
            scaleDataSource = scaleDataSource,
            mockScaleClient = mockScaleClient,
            scaleStabilizer = scaleStabilizer
        )
    }

    @Test
    fun `loadCardById updates currentCard reactively`() = runTest(testDispatcher) {
        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.currentCard.collect()
        }
        vm.loadCardById(1L)
        advanceUntilIdle()

        assertEquals(defaultCard, vm.currentCard.value)
        assertEquals(14.5, vm.weightInputState.value.moisturePercent, 0.001)
    }

    @Test
    fun `updateCardBagWeight patches bag weight with recalc`() = runTest(testDispatcher) {
        val vm = createViewModel()
        val transform = slot<(Card) -> Card>()
        coEvery { repository.patchCard(any(), any(), any(), capture(transform)) } returns CardMutationResult.Success(defaultCard)

        vm.updateCardBagWeight(1L, 1.2)
        advanceUntilIdle()

        coVerify { repository.patchCard(1L, any(), true, any()) }
        assertEquals(1.2, transform.captured(defaultCard).bagWeight, 0.001)
    }

    @Test
    fun `updateCardBagMethod sampling normalizes bagWeight and recalcs`() = runTest(testDispatcher) {
        val vm = createViewModel()
        val transform = slot<(Card) -> Card>()
        coEvery { repository.patchCard(any(), any(), any(), capture(transform)) } returns CardMutationResult.Success(defaultCard)

        vm.updateCardBagMethod(1L, isSampling = true, sampleCount = 10, sampleTotalWeight = 11.5)
        advanceUntilIdle()

        coVerify { repository.patchCard(1L, any(), true, any()) }
        val result = transform.captured(defaultCard)
        assertTrue(result.bagMethodIsSampling)
        assertEquals(10, result.bagSampleCount)
        assertEquals(11.5, result.bagSampleTotalWeight, 0.001)
        assertEquals(1.15, result.bagWeight, 0.0001)
    }

    @Test
    fun `updateCardBagMethod non-sampling normalizes bagWeight to 1 over count`() = runTest(testDispatcher) {
        val vm = createViewModel()
        val transform = slot<(Card) -> Card>()
        coEvery { repository.patchCard(any(), any(), any(), capture(transform)) } returns CardMutationResult.Success(defaultCard)

        vm.updateCardBagMethod(1L, isSampling = false, sampleCount = 10, sampleTotalWeight = 999.0)
        advanceUntilIdle()

        val result = transform.captured(defaultCard)
        assertEquals(0.1, result.bagWeight, 0.0001)
        assertEquals(10, result.bagSampleCount)
        assertFalse(result.bagMethodIsSampling)
    }

    @Test
    fun `updateCardImpurityWeight patches impurity with recalc`() = runTest(testDispatcher) {
        val vm = createViewModel()
        val transform = slot<(Card) -> Card>()
        coEvery { repository.patchCard(any(), any(), any(), capture(transform)) } returns CardMutationResult.Success(defaultCard)

        vm.updateCardImpurityWeight(1L, 2.5)
        advanceUntilIdle()

        coVerify { repository.patchCard(1L, any(), true, any()) }
        assertEquals(2.5, transform.captured(defaultCard).impurityWeight, 0.001)
    }

    @Test
    fun `updateCardPricePerKg patches price with recalc`() = runTest(testDispatcher) {
        val vm = createViewModel()
        val transform = slot<(Card) -> Card>()
        coEvery { repository.patchCard(any(), any(), any(), capture(transform)) } returns CardMutationResult.Success(defaultCard)

        vm.updateCardPricePerKg(1L, 8500.0)
        advanceUntilIdle()

        coVerify { repository.patchCard(1L, any(), true, any()) }
        assertEquals(8500.0, transform.captured(defaultCard).pricePerKg, 0.001)
    }

    @Test
    fun `updateCardMoisture patches moisture with recalc`() = runTest(testDispatcher) {
        val vm = createViewModel()
        val transform = slot<(Card) -> Card>()
        coEvery { repository.patchCard(any(), any(), any(), capture(transform)) } returns CardMutationResult.Success(defaultCard)

        vm.updateCardMoisture(1L, 15.0)
        advanceUntilIdle()

        coVerify { repository.patchCard(1L, any(), true, any()) }
        assertEquals(15.0, transform.captured(defaultCard).moisturePercent, 0.001)
    }

    @Test
    fun `toggleCardLock uses explicit setCardLocked command`() = runTest(testDispatcher) {
        val vm = createViewModel()
        coEvery { repository.setCardLocked(any(), any(), any()) } returns CardMutationResult.Success(defaultCard.copy(isLocked = true))

        vm.toggleCardLock(1L)
        advanceUntilIdle()

        coVerify { repository.setCardLocked(1L, defaultCard.revision, true) }
        coVerify(exactly = 0) { repository.updateCardCalculations(1L) }
    }

    @Test
    fun `addWeightEntryDirectly ignores invalid weight`() = runTest(testDispatcher) {
        val vm = createViewModel()

        vm.addWeightEntryDirectly(1L, -5.0)
        vm.addWeightEntryDirectly(1L, 0.0)
        vm.addWeightEntryDirectly(1L, 250.0) // > MAX_BAG_KG
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.addWeightEntryAndRecalc(any(), any()) }
    }

    @Test
    fun `addWeightEntryDirectly calls addWeightEntryAndRecalc for valid weight`() = runTest(testDispatcher) {
        val vm = createViewModel()
        coEvery { repository.addWeightEntryAndRecalc(1L, 50.5) } returns 1

        vm.addWeightEntryDirectly(1L, 50.5)
        advanceUntilIdle()

        coVerify { repository.addWeightEntryAndRecalc(1L, 50.5) }
    }

    @Test
    fun `keypad operations append and remove digits correctly`() {
        val vm = createViewModel()

        vm.appendToWeight("5")
        vm.appendToWeight("0")
        vm.appendToWeight(".")
        vm.appendToWeight("5")
        assertEquals("50.5", vm.weightInputState.value.currentWeight)

        // Cannot append second dot
        vm.appendToWeight(".")
        assertEquals("50.5", vm.weightInputState.value.currentWeight)

        // Can append second decimal digit
        vm.appendToWeight("2")
        assertEquals("50.52", vm.weightInputState.value.currentWeight)

        // Cannot append third decimal digit
        vm.appendToWeight("9")
        assertEquals("50.52", vm.weightInputState.value.currentWeight)

        // Remove last digit
        vm.removeLastDigit()
        assertEquals("50.5", vm.weightInputState.value.currentWeight)

        // Clear
        vm.clearWeightInput()
        assertEquals("", vm.weightInputState.value.currentWeight)
    }

    @Test
    fun `scale connection supports semi-auto manual capture and auto capture without duplicates`() =
        runTest(testDispatcher) {
            val scaleStream = MutableSharedFlow<ScaleReading>()
            val device = PairedScaleDevice(name = "Cân XK3190", address = "AA:BB:CC:DD:EE:FF")
            every { scaleDataSource.connect(device) } returns scaleStream
            coEvery { repository.addWeightEntryAndRecalc(1L, any()) } returns 1

            val vm = createViewModel()
            val capturedEvents = mutableListOf<Double>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.scaleCaptureEvents.collect { capturedEvents.add(it) }
            }
            vm.loadCardById(1L)
            vm.connectToScale(device)
            advanceUntilIdle()
            assertEquals(ScaleConnectionState.Connecting(device.name), vm.weightInputState.value.scaleConnectionState)

            // Semi-auto mode: updates live weight, stabilizes after 3 frames, captures only on manual press
            repeat(3) {
                scaleStream.emit(ScaleReading(52.1, true, "ST,GS,+ 52.10kg"))
            }
            advanceUntilIdle()
            val semiState = vm.weightInputState.value.scaleConnectionState as ScaleConnectionState.Connected
            assertEquals(52.1, semiState.liveWeightKg, 0.001)
            assertTrue(semiState.isStable)
            coVerify(exactly = 0) { repository.addWeightEntryAndRecalc(any(), any()) }

            vm.captureCurrentScaleWeight()
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.addWeightEntryAndRecalc(1L, 52.1) }

            // Switch to Auto-Capture: manual capture locked stabilizer until zero-return (< 2.0 kg)
            vm.setScaleCaptureMode(ScaleCaptureMode.AUTO_CAPTURE)
            repeat(3) {
                scaleStream.emit(ScaleReading(52.1, true, "ST,GS,+ 52.10kg"))
            }
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.addWeightEntryAndRecalc(1L, 52.1) }

            // Zero-return unlocks, then next bag stabilizes (3 frames) and auto-captures once
            scaleStream.emit(ScaleReading(0.0, true, "ST,GS,+  0.00kg"))
            repeat(4) {
                scaleStream.emit(ScaleReading(53.4, true, "ST,GS,+ 53.40kg"))
            }
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.addWeightEntryAndRecalc(1L, 53.4) }
            assertEquals(listOf(52.1, 53.4), capturedEvents)

            vm.disconnectScale()
            assertEquals(ScaleConnectionState.Disconnected, vm.weightInputState.value.scaleConnectionState)
        }

    @Test
    fun `scaleCaptureEvents emits only after repository write succeeds and skips on null`() =
        runTest(testDispatcher) {
            val scaleStream = MutableSharedFlow<ScaleReading>()
            val device = PairedScaleDevice(name = "Cân XK3190", address = "AA:BB:CC:DD:EE:FF")
            val writeGate = CompletableDeferred<Int?>()
            every { scaleDataSource.connect(device) } returns scaleStream
            coEvery { repository.addWeightEntryAndRecalc(1L, 52.1) } coAnswers { writeGate.await() }
            coEvery { repository.addWeightEntryAndRecalc(1L, 48.5) } returns null

            val vm = createViewModel()
            val capturedEvents = mutableListOf<Double>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.scaleCaptureEvents.collect { capturedEvents.add(it) }
            }
            vm.loadCardById(1L)
            vm.connectToScale(device)
            vm.setScaleCaptureMode(ScaleCaptureMode.AUTO_CAPTURE)
            runCurrent()

            repeat(3) {
                scaleStream.emit(ScaleReading(52.1, true, "ST,GS,+ 52.10kg"))
            }
            runCurrent()
            // DB write still suspended -> capture event must NOT have emitted yet
            assertTrue(capturedEvents.isEmpty())

            writeGate.complete(1)
            advanceUntilIdle()
            assertEquals(listOf(52.1), capturedEvents)

            // Zero-return then second bag whose repository write returns null -> no event emitted
            scaleStream.emit(ScaleReading(0.0, true, "ST,GS,+  0.00kg"))
            repeat(3) {
                scaleStream.emit(ScaleReading(48.5, true, "ST,GS,+ 48.50kg"))
            }
            advanceUntilIdle()
            assertEquals(listOf(52.1), capturedEvents)
        }

    @Test
    fun `scale connection surfaces typed error resource when stream fails`() = runTest(testDispatcher) {
        val device = PairedScaleDevice(name = "Cân lỗi", address = "11:22:33:44:55:66")
        every { scaleDataSource.connect(device) } returns flow {
            throw ScaleConnectionException(R.string.scale_error_connection_failed)
        }

        val vm = createViewModel()
        vm.connectToScale(device)
        advanceUntilIdle()

        assertEquals(
            ScaleConnectionState.Error(R.string.scale_error_connection_failed),
            vm.weightInputState.value.scaleConnectionState
        )
    }
}