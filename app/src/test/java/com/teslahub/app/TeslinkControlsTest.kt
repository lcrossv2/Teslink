package com.teslahub.app

import com.teslahub.app.ConnectionSession.Effect
import com.teslahub.app.ConnectionSession.Observation
import com.teslahub.app.DriveActionGate.Action
import com.teslahub.app.HotspotAssistance.State
import com.teslahub.app.NetworkControl.Owner
import com.teslahub.app.NetworkControl.TeslaModeAction
import org.junit.Assert.*
import org.junit.Test

class TeslinkControlsTest {
    @Test fun oneProjectionButtonCoversTheReceiverAndBrowserServer() {
        assertEquals(TeslaModeAction.START, TeslaModeAction.resolve(false, false, false, false))
        assertEquals(TeslaModeAction.STOP, TeslaModeAction.resolve(true, false, true, true))
        assertEquals(TeslaModeAction.STOP, TeslaModeAction.resolve(false, false, true, false))
        assertEquals(TeslaModeAction.STOP, TeslaModeAction.resolve(false, false, true, true))
        assertEquals(TeslaModeAction.STOP, TeslaModeAction.resolve(true, false, false, false))
        assertEquals(TeslaModeAction.STOPPING, TeslaModeAction.resolve(true, true, false, true))
        assertEquals(TeslaModeAction.STOP, TeslaModeAction.resolve(false, false, false, true))
    }

    @Test fun manualStopSurvivesUnlockAndSettingsRefreshForOnlyThatAction() {
        for (stopped in Action.entries) {
            val other = Action.entries.single { it != stopped }
            val gate = DriveActionGate()
            gate.claim(stopped, true, true, false)
            assertFalse(gate.claim(stopped, true, false, false, suppressed = true))
            assertFalse(gate.awaitingUnlock)
            gate.unlocked()
            gate.reset()
            assertFalse(gate.claim(stopped, true, false, false, suppressed = true))
            assertTrue(gate.claim(other, true, false, false))
            assertTrue(gate.claim(stopped, true, false, false, suppressed = false))
        }
    }

    @Test fun lockedHotspotDoesNotDelayTheBrowserLauncher() {
        val gate = DriveActionGate()
        assertFalse(gate.claim(Action.HOTSPOT, true, true, false))
        assertTrue(gate.claim(Action.TESLA, true, false, false))
        gate.unlocked()
        assertTrue(gate.claim(Action.HOTSPOT, true, false, false))
        assertFalse(gate.claim(Action.TESLA, true, false, false))
    }

    @Test fun manualServerSurvivesAutomaticStartsAndDisconnectCleanup() {
        val manual = Owner.onStart(null, automatic = false)
        assertEquals(Owner.MANUAL, Owner.onStart(manual, automatic = true))
        assertFalse(Owner.mayStop(manual, automaticOnly = true))
        val automatic = Owner.onStart(null, automatic = true)
        assertTrue(Owner.mayStop(automatic, automaticOnly = true))
        assertEquals(Owner.MANUAL, Owner.onStart(automatic, automatic = false))
        assertTrue(Owner.mayStop(manual, automaticOnly = false))
    }

    @Test fun restoredMonitorUsesOriginalDeadlineAndReconnectCanCancelIt() {
        val session = ConnectionSession()
        session.update(Observation.CONNECTED, 0, 60_000)
        session.update(Observation.DISCONNECTED, 2_000, 60_000)
        val restored = ConnectionSession(session.active, session.disconnectedAt)
        assertEquals(10, restored.remainingSeconds(52_000, 60_000))
        assertEquals(Effect.NONE, restored.update(Observation.CONNECTED, 57_000, 60_000))
        assertNull(restored.remainingSeconds(62_000, 60_000))
        val expired = ConnectionSession(session.active, session.disconnectedAt)
        assertEquals(Effect.STOP, expired.update(Observation.DISCONNECTED, 62_000, 60_000))
        assertEquals(Effect.NONE, expired.update(Observation.DISCONNECTED, 63_000, 60_000))
    }

    @Test fun hotspotUsesObservedTetheringAndKeepsUnavailableDataUnknown() {
        assertEquals(State.UNKNOWN, HotspotAssistance.classify(null))
        assertEquals(State.UNKNOWN, HotspotAssistance.classify(listOf("vendor42")))
        assertEquals(State.OFF, HotspotAssistance.classify(emptyList()))
        assertEquals(State.OFF, HotspotAssistance.classify(listOf("rndis0", "bt-pan")))
        assertEquals(State.ON, HotspotAssistance.classify(listOf("rndis0", "swlan0")))
        assertEquals(State.ON, HotspotAssistance.classify(listOf("wlan1")))
    }
}
