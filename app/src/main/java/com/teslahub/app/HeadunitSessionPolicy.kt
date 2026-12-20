package com.teslahub.app

/** Manual receiver sessions survive car disconnection; a live receiver keeps its server. */
object HeadunitSessionPolicy {
    fun automaticStop(starting: Boolean, startingAutomatic: Boolean, connected: Boolean,
        receiverAutomatic: Boolean, serverAutomatic: Boolean): Boolean {
        if (starting && !startingAutomatic || connected && !receiverAutomatic) return false
        return starting || receiverAutomatic || serverAutomatic
    }
    fun serverCanStop(starting: Boolean, connected: Boolean, serviceRunning: Boolean) =
        !starting && !connected && !serviceRunning
}
