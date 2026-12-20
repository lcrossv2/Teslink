package com.teslahub.app

import com.teslahub.app.DriveActionGate.Action.TESLA
import com.teslahub.app.DriveActionGate.Action.HOTSPOT
import org.junit.Assert.*
import org.junit.Test

class DriveActionGateTest {
    @Test fun lockedSetupFailureMakesOnlyTeslaEligibleAfterConfirmedUnlock() {
        val gate = DriveActionGate()
        assertTrue(gate.claim(HOTSPOT, enabled = true, locked = false, busy = false))
        assertTrue(gate.claim(TESLA, enabled = true, locked = false, busy = false))
        gate.retryAfterSetupFailure(TESLA, locked = true)
        assertTrue(gate.awaitingUnlock)
        assertFalse(gate.claim(TESLA, enabled = true, locked = false, busy = false))
        gate.unlocked()
        assertFalse(gate.claim(HOTSPOT, enabled = true, locked = false, busy = false))
        assertTrue(gate.claim(TESLA, enabled = true, locked = false, busy = false))
        assertFalse(gate.claim(TESLA, enabled = true, locked = false, busy = false))
    }

    @Test fun connectingLockedThenUnlockingAfterTenSecondsRunsEachActionOnce() {
        val session = ConnectionSession()
        val gate = DriveActionGate()
        assertEquals(ConnectionSession.Effect.START, session.update(ConnectionSession.Observation.CONNECTED, 0, 30_000))
        assertFalse(gate.claim(HOTSPOT, enabled = true, locked = true, busy = false))
        assertFalse(gate.claim(TESLA, enabled = true, locked = true, busy = false))
        assertTrue(gate.awaitingUnlock)
        assertEquals(ConnectionSession.Effect.NONE, session.update(ConnectionSession.Observation.CONNECTED, 10_000, 30_000))
        // A random settings/engine event with a transient unlocked result cannot resume it.
        assertFalse(gate.claim(HOTSPOT, enabled = true, locked = false, busy = false))
        gate.unlocked()
        assertTrue(gate.claim(HOTSPOT, enabled = true, locked = false, busy = false))
        assertFalse(gate.claim(TESLA, enabled = true, locked = false, busy = true))
        assertTrue(gate.claim(TESLA, enabled = true, locked = false, busy = false))
        assertFalse(gate.awaitingUnlock)
        gate.unlocked() // Ordinary subsequent unlocks must not reopen Settings/AA.
        assertFalse(gate.claim(HOTSPOT, enabled = true, locked = false, busy = false))
        assertFalse(gate.claim(TESLA, enabled = true, locked = false, busy = false))
    }

    @Test fun disabledActionsDoNotDeferOrStart() {
        for ((enabled, disabled) in listOf(HOTSPOT to TESLA, TESLA to HOTSPOT)) {
            val gate = DriveActionGate()
            assertFalse(gate.claim(disabled, enabled = false, locked = true, busy = false))
            assertFalse(gate.awaitingUnlock)
            assertFalse(gate.claim(enabled, enabled = true, locked = true, busy = false))
            gate.unlocked()
            assertTrue(gate.claim(enabled, enabled = true, locked = false, busy = false))
            assertFalse(gate.claim(disabled, enabled = false, locked = false, busy = false))
        }
    }

    @Test fun lockDuringSettingsDefersOnlyTheInterruptedAction() {
        val gate = DriveActionGate()
        assertTrue(gate.claim(HOTSPOT, true, false, false))
        assertTrue(gate.claim(TESLA, true, false, false))
        gate.deferUntilUnlock(TESLA)
        assertTrue(gate.awaitingUnlock)
        gate.unlocked()
        assertFalse(gate.claim(HOTSPOT, true, false, false))
        assertTrue(gate.claim(TESLA, true, false, false))
    }

    @Test fun busyAssistanceDoesNotConsumeAnAttempt() {
        val gate = DriveActionGate()
        assertFalse(gate.claim(TESLA, true, false, true))
        assertFalse(gate.awaitingUnlock)
        assertTrue(gate.claim(TESLA, true, false, false))
    }
}
