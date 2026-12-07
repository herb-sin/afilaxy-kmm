package com.afilaxy.presentation.checkin

import com.afilaxy.data.fake.FakeAuthRepository
import com.afilaxy.data.fake.FakeCheckInRepository
import com.afilaxy.data.fake.FakeHealthRepository
import com.afilaxy.domain.model.DailyMedication
import com.afilaxy.domain.model.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CheckInViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var checkInRepository: FakeCheckInRepository

    private val user = User(uid = "u1", email = "t@example.com", name = "T", fcmToken = null, isHelper = false)

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        checkInRepository = FakeCheckInRepository()
    }

    private fun viewModel(loggedIn: Boolean = true) = CheckInViewModel(
        checkInRepository,
        FakeAuthRepository(currentUser = if (loggedIn) user else null),
        FakeHealthRepository()
    )

    private fun CheckInViewModel.submitEvening() = submitEveningCheckIn(
        selfCareGood = true, rescueInhalerUses = 0,
        daytimeBreathingEase = true, activityAsPlanned = true,
        dailyMedication = DailyMedication.TAKEN
    )

    @Test
    fun eveningSubmitSavesAndMarksSubmitted() = runTest(testDispatcher) {
        val vm = viewModel()
        vm.submitEvening()
        advanceUntilIdle()

        assertTrue(vm.state.value.isSubmitted)
        assertFalse(vm.state.value.isSubmitting)
        assertNull(vm.state.value.error)
        assertEquals(1, checkInRepository.getSavedCount())
    }

    @Test
    fun saveFailureShowsErrorAndKeepsForm() = runTest(testDispatcher) {
        checkInRepository.saveResult = Result.failure(IllegalStateException("PERMISSION_DENIED"))
        val vm = viewModel()
        vm.submitEvening()
        advanceUntilIdle()

        assertFalse(vm.state.value.isSubmitted)
        assertFalse(vm.state.value.isSubmitting)
        assertNotNull(vm.state.value.error)
    }

    @Test
    fun missingSessionShowsErrorInsteadOfDoingNothing() = runTest(testDispatcher) {
        val vm = viewModel(loggedIn = false)
        vm.submitEvening()
        advanceUntilIdle()

        assertNotNull(vm.state.value.error)
        assertFalse(vm.state.value.isSubmitted)
        assertEquals(0, checkInRepository.getSavedCount())
    }

    @Test
    fun noServerAnswerCompletesAsSavedOffline() = runTest(testDispatcher) {
        // Sem conexão o Firestore guarda a gravação no aparelho: a tela conclui e avisa.
        checkInRepository.hangOnSave = true
        val vm = viewModel()
        vm.submitEvening()
        advanceUntilIdle()

        assertFalse(vm.state.value.isSubmitting)
        assertTrue(vm.state.value.isSubmitted)
        assertTrue(vm.state.value.savedOffline)
        assertNull(vm.state.value.error)
    }

    @Test
    fun onlineSaveIsNotMarkedOffline() = runTest(testDispatcher) {
        val vm = viewModel()
        vm.submitEvening()
        advanceUntilIdle()

        assertFalse(vm.state.value.savedOffline)
    }

    @Test
    fun clearErrorRemovesMessage() = runTest(testDispatcher) {
        val vm = viewModel(loggedIn = false)
        vm.submitEvening()
        vm.clearError()

        assertNull(vm.state.value.error)
    }
}
