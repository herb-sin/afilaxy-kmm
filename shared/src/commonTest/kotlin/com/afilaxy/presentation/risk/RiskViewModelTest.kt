package com.afilaxy.presentation.risk

import com.afilaxy.data.fake.FakeAuthRepository
import com.afilaxy.data.fake.FakeEnvironmentalRepository
import com.afilaxy.domain.model.RiskScore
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RiskViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val user = User(uid = "u1", email = "t@example.com", name = "T", fcmToken = null, isHelper = false)

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    private fun viewModel(environment: FakeEnvironmentalRepository, loggedIn: Boolean = true) =
        RiskViewModel(environment, FakeAuthRepository(currentUser = if (loggedIn) user else null))

    @Test
    fun successShowsScoreAndStopsLoading() = runTest(testDispatcher) {
        val vm = viewModel(FakeEnvironmentalRepository())
        vm.loadRiskScore(-9.6, -35.7)
        advanceUntilIdle()

        assertEquals(42, vm.state.value.riskScore?.score)
        assertFalse(vm.state.value.isLoading)
        assertNull(vm.state.value.error)
    }

    @Test
    fun incompleteScoreKeepsMissingDataForTheWarning() = runTest(testDispatcher) {
        val partial = RiskScore(
            score = 15, level = "LOW", factors = emptyList(), recommendations = emptyList(),
            missingData = listOf("clima e qualidade do ar")
        )
        val vm = viewModel(FakeEnvironmentalRepository(riskResult = Result.success(partial)))
        vm.loadRiskScore(-9.6, -35.7)
        advanceUntilIdle()

        assertTrue(vm.state.value.riskScore?.isIncomplete == true)
    }

    @Test
    fun failureShowsErrorAndStopsLoading() = runTest(testDispatcher) {
        val vm = viewModel(FakeEnvironmentalRepository(riskResult = Result.failure(IllegalStateException("sem rede"))))
        vm.loadRiskScore(-9.6, -35.7)
        advanceUntilIdle()

        assertNull(vm.state.value.riskScore)
        assertFalse(vm.state.value.isLoading)
        assertEquals("sem rede", vm.state.value.error)
    }

    @Test
    fun withoutSessionNothingIsCalculated() = runTest(testDispatcher) {
        val environment = FakeEnvironmentalRepository()
        val vm = viewModel(environment, loggedIn = false)
        vm.loadRiskScore(-9.6, -35.7)
        advanceUntilIdle()

        assertEquals(0, environment.riskCalls)
        assertNull(vm.state.value.riskScore)
    }
}
