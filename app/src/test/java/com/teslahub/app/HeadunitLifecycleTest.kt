package com.teslahub.app

import com.teslahub.app.HeadunitMenuTransaction.Decision.*
import org.junit.Assert.*
import org.junit.Test

class HeadunitLifecycleTest {
    @Test fun staleMenuCannotCauseASecondStartOrFalseConfirmation() {
        val r = HeadunitMenuTransaction(true)
        assertEquals(CLICK_ONCE, r.observe(true, false, false))
        repeat(10) { assertEquals(WAIT, r.observe(true, false, false)) }
        assertEquals(WAIT, r.observe(false, true, false))
        assertEquals(COMPLETE, r.observe(false, true, true))
        assertTrue(r.startedByThisRequest)
    }
    @Test fun preexistingServerIsNotClaimed() {
        val r = HeadunitMenuTransaction(true)
        assertEquals(COMPLETE, r.observe(false, true, false))
        assertFalse(r.clicked); assertFalse(r.startedByThisRequest)
    }
    @Test fun stopIsConfirmedOnlyFromReopenedMenu() {
        val r = HeadunitMenuTransaction(false)
        assertEquals(CLICK_ONCE, r.observe(false, true, false))
        assertEquals(WAIT, r.observe(true, false, false))
        assertEquals(COMPLETE, r.observe(true, false, true))
    }
    @Test fun unknownOrAmbiguousMenuCannotChangeAnything() {
        val r = HeadunitMenuTransaction(true)
        assertEquals(INVALID, r.observe(false, false, false))
        assertEquals(INVALID, r.observe(true, true, false))
        assertFalse(r.clicked)
    }
    @Test fun aManualSessionAndManualStartupSurviveDisconnect() {
        assertFalse(HeadunitSessionPolicy.automaticStop(false, false, true, false, true))
        assertFalse(HeadunitSessionPolicy.automaticStop(true, false, false, false, true))
        assertTrue(HeadunitSessionPolicy.automaticStop(true, true, false, false, false))
        assertTrue(HeadunitSessionPolicy.automaticStop(false, false, true, true, true))
    }
    @Test fun gracefulReceiverShutdownMustFinishBeforeServerStops() {
        assertFalse(HeadunitSessionPolicy.serverCanStop(true, false, false))
        assertFalse(HeadunitSessionPolicy.serverCanStop(false, true, true))
        assertFalse(HeadunitSessionPolicy.serverCanStop(false, false, true))
        assertTrue(HeadunitSessionPolicy.serverCanStop(false, false, false))
    }
}
