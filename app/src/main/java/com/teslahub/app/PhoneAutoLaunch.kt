package com.teslahub.app

import android.app.Activity
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper

/** Android's user-approved companion association; no overlay or accessibility service. */
object PhoneAutoLaunch {
    const val REQUEST = 74
    @Suppress("DEPRECATION")
    fun forget(context: Context, address: String) {
        try { context.getSystemService(CompanionDeviceManager::class.java)?.disassociate(address) }
        catch (_: Exception) { /* a missing old association needs no action */ }
    }

    @Suppress("DEPRECATION")
    fun associated(context: Context): Boolean {
        val address = HubPreferences(context).carAddress ?: return false
        return try {
            context.getSystemService(CompanionDeviceManager::class.java)?.associations
                ?.any { it.equals(address, ignoreCase = true) } == true
        } catch (_: Exception) { false }
    }

    @Suppress("DEPRECATION")
    fun request(activity: Activity, report: (String) -> Unit) {
        if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) {
            report("Companion setup unavailable on this phone; use Start Android Auto"); return
        }
        val address = HubPreferences(activity).carAddress
        if (address == null) { report("Select your paired Tesla first"); return }
        if (associated(activity)) { report("Automatic opening is already allowed for this Tesla"); return }
        val manager = activity.getSystemService(CompanionDeviceManager::class.java)
        if (manager == null) { report("Companion setup unavailable; use Start Android Auto"); return }
        var chooserOpened = false
        fun open(sender: IntentSender) {
            if (chooserOpened || activity.isFinishing || activity.isDestroyed) return
            chooserOpened = true
            try { activity.startIntentSenderForResult(sender, REQUEST, null, 0, 0, 0) }
            catch (e: Exception) { report("Could not open companion setup: ${e.javaClass.simpleName}") }
        }
        try {
            val request = AssociationRequest.Builder()
                .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
                .setSingleDevice(true).build()
            manager.associate(request, object : CompanionDeviceManager.Callback() {
                override fun onDeviceFound(chooserLauncher: IntentSender) = open(chooserLauncher)
                override fun onFailure(error: CharSequence?) { report("Companion setup: ${error ?: "Device unavailable"}. Try beside the parked Tesla.") }
            }, Handler(Looper.getMainLooper()))
            report("Confirm the selected Tesla in Android's companion setup. The car must be nearby; Location Services may need to be on.")
        } catch (e: Exception) { report("Companion setup unavailable: ${e.javaClass.simpleName}") }
    }
}
