package com.teslahub.app

/** Approval in this app and Android's enabled/bound states are separate facts. */
enum class DriveAssistanceState {
    APPROVAL_REQUIRED, DISABLED, DISCONNECTED, READY, UNKNOWN;
    companion object {
        fun resolve(approved: Boolean, enabledInAndroid: Boolean?, connected: Boolean): DriveAssistanceState = when {
            !approved -> APPROVAL_REQUIRED
            enabledInAndroid == false -> DISABLED
            connected -> READY
            enabledInAndroid == true -> DISCONNECTED
            else -> UNKNOWN
        }
    }
}
