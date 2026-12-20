package com.teslahub.app

/** A menu command is never toggled twice, even when Accessibility delivers stale events. */
class HeadunitMenuTransaction(val desiredOn: Boolean) {
    enum class Decision { COMPLETE, CLICK_ONCE, WAIT, INVALID }
    var initiallyOn: Boolean? = null
        private set
    var clicked = false
        private set
    val startedByThisRequest get() = desiredOn && initiallyOn == false && clicked
    fun observe(startPresent: Boolean, stopPresent: Boolean, freshMenu: Boolean): Decision {
        if (startPresent == stopPresent) return Decision.INVALID
        val on = stopPresent
        if (initiallyOn == null) initiallyOn = on
        if (clicked && !freshMenu) return Decision.WAIT
        if (on == desiredOn) return Decision.COMPLETE
        if (clicked) return Decision.WAIT
        clicked = true
        return Decision.CLICK_ONCE
    }
}
