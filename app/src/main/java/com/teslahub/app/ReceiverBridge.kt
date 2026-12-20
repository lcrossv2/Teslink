package com.teslahub.app

/** Fixed-size control and status messages between the two signed Teslink APKs. */
object ReceiverBridge {
    const val CONTROLLER = "com.teslahub.app"
    const val RECEIVER = "com.teslahub.receiver"
    const val SERVICE = "com.andrerinas.openheadunit.automation.TeslinkReceiverService"
    const val PERMISSION = "com.teslahub.receiver.permission.PROJECTION"
    const val VERSION = 2
    const val START = 1
    const val STATUS = 2
    const val STOP = 3
    const val REPLY = 4
    const val OPEN_VIDEO = 5
    const val CLOSE_VIDEO = 6
    const val TOUCH = 7
    const val MEDIA_KEY = 8
    // The compact app occupies 480 rows of the 720p transport.
    const val COMPACT_VERTICAL_INSET = 120
    data class Insets(val side: Int = 0, val top: Int = 0) {
        // The browser reports encoded video pixels. AA touch starts at the active app's top-left.
        fun touchX(encodedX: Int, width: Int) = (encodedX - side).coerceIn(0, width - 2 * side - 1)
        fun touchY(encodedY: Int, height: Int) = (encodedY - top).coerceIn(0, height - 2 * top - 1)
    }
    const val MAX_ACCESS_UNIT = 2 * 1024 * 1024
    const val MAX_PCM = 256 * 1024

    enum class State {
        CONNECTING, WAITING_FOR_VIDEO, VIDEO, STOPPING, STOPPED, SETUP_REQUIRED, CONNECTION_LOST, SESSION_FAILED
    }
}
