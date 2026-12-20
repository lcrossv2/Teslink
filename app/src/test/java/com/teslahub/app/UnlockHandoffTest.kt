package com.teslahub.app

import com.teslahub.app.UnlockHandoff.Result.*
import org.junit.Assert.*
import org.junit.Test

class UnlockHandoffTest {
    @Test fun waitsForKeyguardToSettleThenDeliversOnce() {
        val handoff = UnlockHandoff()
        assertEquals(IDLE, handoff.check(0, true))
        handoff.signal(10_000)
        assertEquals(WAIT, handoff.check(10_250, true))
        assertEquals(WAIT, handoff.check(10_500, true))
        assertEquals(DELIVER, handoff.check(10_750, false))
        assertFalse(handoff.pending)
        assertEquals(IDLE, handoff.check(11_000, false))
    }

    @Test fun alreadyUnlockedDeliversAfterFirstSettlingCheck() {
        val handoff = UnlockHandoff()
        handoff.signal(0)
        assertEquals(DELIVER, handoff.check(250, false))
        assertEquals(IDLE, handoff.check(500, false))
    }

    @Test fun duplicateSignalsDoNotExtendTimeoutOrCreateIdlePolling() {
        val handoff = UnlockHandoff()
        handoff.signal(0)
        handoff.signal(4_000)
        assertEquals(WAIT, handoff.check(4_750, true))
        assertEquals(TIMEOUT, handoff.check(5_000, true))
        assertFalse(handoff.pending)
        assertEquals(IDLE, handoff.check(5_250, true))
        handoff.signal(20_000)
        assertEquals(DELIVER, handoff.check(20_250, false))
    }
}
