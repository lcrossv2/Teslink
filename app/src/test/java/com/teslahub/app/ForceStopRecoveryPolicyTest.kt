package com.teslahub.app

import com.teslahub.app.ForceStopRecoveryPolicy.Decision.*
import org.junit.Assert.*
import org.junit.Test

class ForceStopRecoveryPolicyTest {
    private val pkg = "com.teslahub.app"
    private val full = "$pkg/$pkg.HotspotAccessibilityService"
    private val short = "$pkg/.HotspotAccessibilityService"
    private val stopped = ForceStopRecoveryPolicy.Exit(200, true, "stop $pkg due to from pid 19926")
    private fun decision(enabled: Boolean = true, enabledAt: Long = 100, handledAt: Long = 100,
        exit: ForceStopRecoveryPolicy.Exit? = stopped, prior: Boolean = true, system: Boolean = false, usb: Boolean = true) =
        ForceStopRecoveryPolicy.decide(enabled, enabledAt, handledAt, exit, pkg, prior, system, usb)

    @Test fun powerfulUsbPermissionAloneCannotOptTheUserIn() {
        assertEquals(OFF, decision(enabled = false))
    }
    @Test fun initialAndroidApprovalCannotBeReplacedByRecovery() {
        assertEquals(APPROVAL_REQUIRED, decision(prior = false))
    }
    @Test fun missingOrRevokedUsbGrantRequiresManualRecovery() {
        assertEquals(USB_PERMISSION_REQUIRED, decision(usb = false))
    }
    @Test fun newRecognizedForceStopWithBothApprovalsCanRecover() {
        assertEquals(RESTORE, decision())
        assertEquals(RESTORE, decision(exit = stopped.copy(description = "force-stop requested")))
    }
    @Test fun packageUpdatesCrashesAndRecentsRemovalAreNotRecoveryTriggers() {
        assertEquals(OTHER_EXIT, decision(exit = stopped.copy(userRequested = false)))
        assertEquals(OTHER_EXIT, decision(exit = stopped.copy(description = "remove task")))
        assertEquals(OTHER_EXIT, decision(exit = stopped.copy(description = "user request after error")))
    }
    @Test fun consumedForceStopCannotUndoLaterManualPermissionChanges() {
        assertEquals(NO_NEW_EXIT, decision(handledAt = 200))
        assertEquals(NO_NEW_EXIT, decision(handledAt = 300))
        assertEquals(NO_NEW_EXIT, decision(enabledAt = 200))
    }
    @Test fun missingOrUnknownExitInformationNeverTriggersAWritableRecovery() {
        assertEquals(NO_NEW_EXIT, decision(exit = null))
        assertEquals(OTHER_EXIT, decision(exit = stopped.copy(description = null)))
        assertEquals(OTHER_EXIT, decision(exit = stopped.copy(description = "vendor-specific unknown reason")))
    }
    @Test fun enabledServiceDoesNotNeedSettingsWrites() {
        assertEquals(ALREADY_ENABLED, decision(system = true, usb = false))
    }
    @Test fun addingOwnServicePreservesEveryOtherEntryAndItsOrder() {
        val other = "org.reader/.ReaderService:org.example/org.example.Service:"
        assertEquals(other + full, RecoveryServiceList.restore(other, full, short, true))
        assertEquals(full, RecoveryServiceList.restore(null, full, short, false))
    }
    @Test fun ownShortAndFullComponentNamesAreNeverDuplicated() {
        val withShort = "org.reader/.ReaderService:$short"
        assertEquals(withShort, RecoveryServiceList.restore(withShort, full, short, true))
        assertEquals(full, RecoveryServiceList.restore(full, full, short, true))
        assertTrue(RecoveryServiceList.contains(short, full, short))
    }
    @Test fun globalOffWithOtherConfiguredServicesRequiresAHumanDecision() {
        assertNull(RecoveryServiceList.restore("org.reader/.ReaderService", full, short, false))
        assertNull(RecoveryServiceList.restore("$full:org.reader/.ReaderService", full, short, false))
        assertEquals(short, RecoveryServiceList.restore(short, full, short, false))
    }
}
