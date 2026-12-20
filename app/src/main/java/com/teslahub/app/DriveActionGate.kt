package com.teslahub.app

/** Per-connection attempts. A locked phone defers work without consuming its attempt. */
class DriveActionGate {
    enum class Action { HOTSPOT, TESLA }
    private val requested = mutableSetOf<Action>()
    private val deferred = mutableSetOf<Action>()
    val awaitingUnlock: Boolean get() = deferred.isNotEmpty()

    fun reset() { requested.clear(); deferred.clear() }
    fun unlocked() { deferred.clear() }
    fun disconnected() { deferred.clear() }
    fun deferUntilUnlock(action: Action) { requested.remove(action); deferred.add(action) }
    fun retryAfterSetupFailure(action: Action, locked: Boolean) {
        requested.remove(action)
        if (locked) deferred.add(action)
    }

    fun claim(action: Action, enabled: Boolean, locked: Boolean, busy: Boolean, suppressed: Boolean = false): Boolean {
        if (!enabled || suppressed) {
            deferred.remove(action)
            return false
        }
        if (action in requested) return false
        if (locked) { deferred.add(action); return false }
        // Other engine/settings events cannot race ahead of the confirmed unlock event.
        if (action in deferred || busy) return false
        requested.add(action)
        return true
    }
}
