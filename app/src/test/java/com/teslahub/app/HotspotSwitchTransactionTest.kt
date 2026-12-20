package com.teslahub.app

import org.junit.Assert.*
import org.junit.Test
import com.teslahub.app.HotspotSwitchTransaction.Decision.*

class HotspotSwitchTransactionTest {
    @Test fun staleEventsAfterClickNeverTurnTheHotspotBackOff() {
        val request = HotspotSwitchTransaction(true)
        assertEquals(CLICK_ONCE, request.observe(false))
        repeat(20) { assertEquals(WAIT, request.observe(false)) }
        assertEquals(COMPLETE, request.observe(true))
        assertTrue(request.startedByThisRequest)
    }
    @Test fun aPreexistingHotspotIsNotClaimedForAutomaticShutdown() {
        val request = HotspotSwitchTransaction(true)
        assertEquals(COMPLETE, request.observe(true))
        assertFalse(request.clicked)
        assertFalse(request.startedByThisRequest)
    }
    @Test fun delayedOffConfirmationDoesNotToggleBackOn() {
        val request = HotspotSwitchTransaction(false)
        assertEquals(CLICK_ONCE, request.observe(true))
        repeat(20) { assertEquals(WAIT, request.observe(true)) }
        assertEquals(COMPLETE, request.observe(false))
        assertFalse(request.startedByThisRequest)
    }
    @Test fun anAlreadyOffHotspotNeedsNoAction() {
        val request = HotspotSwitchTransaction(false)
        assertEquals(COMPLETE, request.observe(false))
        assertFalse(request.clicked)
    }
}
