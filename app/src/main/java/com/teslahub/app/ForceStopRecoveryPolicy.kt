package com.teslahub.app

/** A new, recognized force-stop is required. Old exit records cannot undo a later manual revoke. */
object ForceStopRecoveryPolicy {
    data class Exit(val at: Long, val userRequested: Boolean, val description: String?)
    enum class Decision { OFF, NO_NEW_EXIT, OTHER_EXIT, APPROVAL_REQUIRED, ALREADY_ENABLED, USB_PERMISSION_REQUIRED, RESTORE }

    fun decide(enabled: Boolean, enabledAt: Long, handledAt: Long, exit: Exit?, packageName: String,
        previouslyApproved: Boolean, systemEnabled: Boolean, usbPermission: Boolean): Decision = when {
        !enabled -> Decision.OFF
        exit == null || exit.at <= maxOf(enabledAt, handledAt) -> Decision.NO_NEW_EXIT
        !recognized(exit, packageName) -> Decision.OTHER_EXIT
        !previouslyApproved -> Decision.APPROVAL_REQUIRED
        systemEnabled -> Decision.ALREADY_ENABLED
        !usbPermission -> Decision.USB_PERMISSION_REQUIRED
        else -> Decision.RESTORE
    }

    private fun recognized(exit: Exit, packageName: String): Boolean {
        if (!exit.userRequested) return false
        val description = exit.description?.lowercase() ?: return false
        // Public exit descriptions vary by Android build. The second format was observed
        // in this OPPO's force-stop records. Unknown descriptions stay manual.
        return description.contains("force-stop") || description.contains("force stop") ||
            description.startsWith("stop ${packageName.lowercase()} due to from pid ")
    }
}

/** Preserve every unrelated entry, including ordering, when adding just this app's service. */
object RecoveryServiceList {
    fun contains(raw: String?, full: String, short: String): Boolean = raw.orEmpty().split(':').any { it == full || it == short }

    fun restore(raw: String?, full: String, short: String, globalEnabled: Boolean): String? {
        val entries = raw.orEmpty().split(':').filter { it.isNotBlank() }
        // A global-off state with other configured services needs a human decision:
        // turning it on could also enable those services.
        if (!globalEnabled && entries.any { it != full && it != short }) return null
        if (contains(raw, full, short)) return raw
        return if (raw.isNullOrEmpty()) full else raw + (if (raw.endsWith(':')) "" else ":") + full
    }
}
