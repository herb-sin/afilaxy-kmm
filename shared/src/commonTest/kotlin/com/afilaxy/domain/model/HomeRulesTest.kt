package com.afilaxy.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeRulesTest {

    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    @Test
    fun checkInWindows() {
        assertNull(HomeRules.checkInTypeFor(hour = 4, morningDone = false, eveningDone = false))
        assertEquals(CheckInType.MORNING, HomeRules.checkInTypeFor(5, morningDone = false, eveningDone = false))
        assertEquals(CheckInType.MORNING, HomeRules.checkInTypeFor(13, morningDone = false, eveningDone = false))
        assertNull(HomeRules.checkInTypeFor(14, morningDone = false, eveningDone = false))
        assertNull(HomeRules.checkInTypeFor(17, morningDone = false, eveningDone = false))
        assertEquals(CheckInType.EVENING, HomeRules.checkInTypeFor(18, morningDone = false, eveningDone = false))
        assertEquals(CheckInType.EVENING, HomeRules.checkInTypeFor(23, morningDone = false, eveningDone = false))
    }

    @Test
    fun answeredCheckInIsNotOffered() {
        assertNull(HomeRules.checkInTypeFor(8, morningDone = true, eveningDone = false))
        assertNull(HomeRules.checkInTypeFor(20, morningDone = false, eveningDone = true))
    }

    @Test
    fun actDueAfter28DaysOrNever() {
        assertTrue(HomeRules.isActDue(lastActTimestamp = null, nowMs = now))
        assertFalse(HomeRules.isActDue(now - 27 * day, now))
        assertTrue(HomeRules.isActDue(now - 28 * day, now))
    }

    @Test
    fun npsWaitsSevenDaysAfterFirstAndLastRequest() {
        assertFalse(HomeRules.isNpsEligible(now, firstEmergencyAt = null, lastEmergencyAt = null, alreadyShown = false))
        assertFalse(HomeRules.isNpsEligible(now, now - 6 * day, null, alreadyShown = false))
        assertTrue(HomeRules.isNpsEligible(now, now - 7 * day, null, alreadyShown = false))
        // Pedido recente bloqueia, mesmo com o primeiro antigo
        assertFalse(HomeRules.isNpsEligible(now, now - 30 * day, now - 2 * day, alreadyShown = false))
        assertTrue(HomeRules.isNpsEligible(now, now - 30 * day, now - 8 * day, alreadyShown = false))
        assertFalse(HomeRules.isNpsEligible(now, now - 30 * day, now - 8 * day, alreadyShown = true))
    }
}
