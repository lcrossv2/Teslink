package com.teslahub.app

/** An OEM may deliver several stale switch events after one click. Never click twice. */
class HotspotSwitchTransaction(val desiredOn: Boolean) {
    enum class Decision { COMPLETE, CLICK_ONCE, WAIT }
    var initiallyOn: Boolean? = null
        private set
    var clicked: Boolean = false
        private set
    val startedByThisRequest: Boolean get() = desiredOn && initiallyOn == false && clicked
    fun observe(on: Boolean): Decision {
        if (initiallyOn == null) initiallyOn = on
        if (on == desiredOn) return Decision.COMPLETE
        if (clicked) return Decision.WAIT
        clicked = true
        return Decision.CLICK_ONCE
    }
}
