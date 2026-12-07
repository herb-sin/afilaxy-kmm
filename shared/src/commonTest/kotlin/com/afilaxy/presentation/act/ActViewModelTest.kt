package com.afilaxy.presentation.act

import com.afilaxy.data.fake.FakeActRepository
import com.afilaxy.data.fake.FakeAuthRepository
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
class ActViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var actRepository: FakeActRepository

    private val user = User(uid = "u1", email = "t@example.com", name = "T", fcmToken = null, isHelper = false)

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        actRepository = FakeActRepository()
    }

    private fun viewModel(loggedIn: Boolean = true) =
        ActViewModel(actRepository, FakeAuthRepository(currentUser = if (loggedIn) user else null))

    private fun ActViewModel.submit() = submitTest(
        activityImpairment = 4, shortnessOfBreath = 4, nighttimeSymptoms = 5,
        rescueMedicationUse = 4, selfRatedControl = 4,
        oralSteroidCourse4w = false, emergencyVisit4w = false
    )

    @Test
    fun submitSavesAndShowsResult() = runTest(testDispatcher) {
        val vm = viewModel()
        vm.submit()
        advanceUntilIdle()

        assertTrue(vm.state.value.isSubmitted)
        assertEquals(21, vm.state.value.latestResult?.score)
        assertFalse(vm.state.value.savedOffline)
        assertEquals(1, actRepository.getSavedCount())
    }

    @Test
    fun noServerAnswerShowsResultAsSavedOffline() = runTest(testDispatcher) {
        actRepository.hangOnSave = true
        val vm = viewModel()
        vm.submit()
        advanceUntilIdle()

        assertFalse(vm.state.value.isLoading)
        assertTrue(vm.state.value.isSubmitted)
        assertTrue(vm.state.value.savedOffline)
        assertNull(vm.state.value.error)
    }

    @Test
    fun saveFailureShowsError() = runTest(testDispatcher) {
        actRepository.saveResult = Result.failure(IllegalStateException("PERMISSION_DENIED"))
        val vm = viewModel()
        vm.submit()
        advanceUntilIdle()

        assertFalse(vm.state.value.isSubmitted)
        assertFalse(vm.state.value.isLoading)
        assertNotNull(vm.state.value.error)
    }

    @Test
    fun missingSessionShowsErrorInsteadOfDoingNothing() = runTest(testDispatcher) {
        val vm = viewModel(loggedIn = false)
        vm.submit()
        advanceUntilIdle()

        assertNotNull(vm.state.value.error)
        assertEquals(0, actRepository.getSavedCount())
    }
}
