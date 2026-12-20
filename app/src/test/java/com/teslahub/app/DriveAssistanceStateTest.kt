package com.teslahub.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DriveAssistanceStateTest {
    @Test fun appApprovalDoesNotImplyAndroidPermission() {
        assertEquals(DriveAssistanceState.DISABLED, DriveAssistanceState.resolve(true, false, false))
    }
    @Test fun enabledButUnboundHasASeparateRecoveryState() {
        assertEquals(DriveAssistanceState.DISCONNECTED, DriveAssistanceState.resolve(true, true, false))
    }
    @Test fun aStaleServiceReferenceCannotHideRevokedPermission() {
        assertEquals(DriveAssistanceState.DISABLED, DriveAssistanceState.resolve(true, false, true))
    }
    @Test fun systemPermissionDoesNotGrantTheOtherTaskConsent() {
        assertEquals(DriveAssistanceState.APPROVAL_REQUIRED, DriveAssistanceState.resolve(false, true, true))
    }
    @Test fun liveConnectionAndConsentAreReady() {
        assertEquals(DriveAssistanceState.READY, DriveAssistanceState.resolve(true, true, true))
    }
    @Test fun aFailedStateReadIsNotReportedAsDisabled() {
        assertEquals(DriveAssistanceState.UNKNOWN, DriveAssistanceState.resolve(true, null, false))
    }
}
