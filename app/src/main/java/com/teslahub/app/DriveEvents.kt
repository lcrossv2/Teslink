package com.teslahub.app

import android.content.Context
import android.content.Intent

object DriveEvents {
    const val ACTION = "com.teslahub.app.DRIVE_STATE"
    const val ENGINE = "com.teslahub.app.ENGINE_STATE"
    const val TESLA_LOCKED_SETUP = "teslink_locked_setup"
    fun changed(context: Context) { context.sendBroadcast(Intent(ACTION).setPackage(context.packageName)) }
    fun engineChanged(context: Context, teslaLockedSetup: Boolean = false) {
        AndroidAutoController.receiverChanged(context)
        HotspotController.settingsFinished()
        context.sendBroadcast(Intent(ENGINE).setPackage(context.packageName).putExtra(TESLA_LOCKED_SETUP, teslaLockedSetup))
    }
}
