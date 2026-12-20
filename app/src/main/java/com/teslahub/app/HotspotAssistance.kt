package com.teslahub.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.core.content.ContextCompat

object HotspotAssistance {
    // The SDK's public TetheringManager API is API 36; older normal
    // apps cannot control internet-sharing tethering with its privileged system APIs.
    // LocalOnlyHotspot provides no upstream internet and does not meet this project's needs.
    fun settingsIntent(context: Context): Intent {
        val direct = Intent("android.settings.TETHER_SETTINGS")
        return if (direct.resolveActivity(context.packageManager) != null) direct
        else Intent(Settings.ACTION_WIRELESS_SETTINGS)
    }

    private const val STATE_CHANGED = "android.net.conn.TETHER_STATE_CHANGED"

    enum class State(val label: String) {
        ON("On"), OFF("Off"), UNKNOWN("Unknown · check Personal Hotspot in Settings")
    }

    fun observe(context: Context, changed: () -> Unit): AutoCloseable {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == STATE_CHANGED) changed()
            }
        }
        // The protected broadcast can originate in the separate Network Stack process.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        return AutoCloseable { context.unregisterReceiver(receiver) }
    }

    // Android's tethering broadcast lists only active internet-sharing interfaces
    // in tetherArray. A station Wi-Fi link or a local-only AP is insufficient.
    fun state(context: Context): State = try {
        val snapshot = context.registerReceiver(null, IntentFilter(STATE_CHANGED))
        classify(snapshot?.getStringArrayListExtra("tetherArray"))
    } catch (_: RuntimeException) { State.UNKNOWN }

    internal fun classify(active: List<String>?): State = when {
        active == null -> State.UNKNOWN
        active.any { it.matches(Regex("(wlan|swlan|ap|softap|wifi)[0-9]+")) } -> State.ON
        active.all { it.startsWith("rndis") || it.startsWith("usb") || it.startsWith("bt-pan") || it.startsWith("bnep") || it.startsWith("eth") } -> State.OFF
        else -> State.UNKNOWN
    }

    fun serves(context: Context, address: java.net.Inet4Address): Boolean {
        val active = try {
            context.registerReceiver(null, IntentFilter(STATE_CHANGED))?.getStringArrayListExtra("tetherArray")
        } catch (_: RuntimeException) { null } ?: return false
        return LocalNetwork.discover().any { link ->
            link.interfaceName in active && classify(listOf(link.interfaceName)) == State.ON &&
                link.address != address && LocalNetwork.sameSubnet(address, link)
        }
    }
}
