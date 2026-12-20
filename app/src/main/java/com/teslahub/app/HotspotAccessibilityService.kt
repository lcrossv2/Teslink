package com.teslahub.app

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Separate, bounded, opt-in tasks; no screen reads while idle. Component name stays stable. */
class HotspotAccessibilityService : AccessibilityService() {
    private data class Request(val enable: Boolean, val automatic: Boolean, val done: (String?) -> Unit,
        var navigated: Boolean = false, val switch: HotspotSwitchTransaction = HotspotSwitchTransaction(enable))
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Request? = null
    private val headunit = HeadunitSettingsTask(this)
    val busy: Boolean get() = pending != null || headunit.busy
    private val timeout = Runnable { advance(); if (pending != null) finish("Hotspot switch could not be confirmed; use phone Settings") }
    override fun onServiceConnected() {
        super.onServiceConnected()
        HotspotController.service = this; DriveEvents.changed(this)
        DriveAssistance.lifecycle(this, true, "Android connected the service")
        HubRuntime.hotspotDetail = "Drive assistance connected"
        // An explicit permission grant can retry a previously blocked hotspot action.
        NetworkControl.settingsChanged(this)
        AndroidAutoController.retryServerCleanup(this)
    }
    override fun onInterrupt() { finish("Settings assistance interrupted"); headunit.disconnect() }
    override fun onUnbind(intent: Intent?): Boolean {
        if (HotspotController.service === this) HotspotController.service = null
        DriveAssistance.lifecycle(this, false, "Android unbound the service")
        headunit.disconnect()
        finish("Hotspot assistance disconnected", returnToHub = false)
        DriveEvents.changed(this)
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        DriveAssistance.lifecycle(this, false, "Android destroyed the service")
        if (HotspotController.service === this) HotspotController.service = null
        headunit.disconnect()
        finish("Hotspot assistance disconnected", returnToHub = false)
        if (HotspotController.service === this) HotspotController.service = null
        handler.removeCallbacksAndMessages(null); super.onDestroy()
    }
    internal fun request(enable: Boolean, automatic: Boolean, done: (String?) -> Unit) {
        if (busy) { done("A Settings change is already in progress"); return }
        pending = Request(enable, automatic, done)
        HubRuntime.hotspotDetail = if (enable) "Turning hotspot on…" else "Turning hotspot off…"
        DriveEvents.changed(this)
        handler.postDelayed(timeout, 12_000)
        try { startActivity(HotspotAssistance.settingsIntent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { finish("Open phone Settings to change the hotspot"); return }
        handler.postDelayed({ advance() }, 300)
    }
    internal fun cancelAutomaticStart() {
        val request = pending ?: return
        if (request.automatic && request.enable && !request.switch.clicked) finish("Hotspot start cancelled", returnToHub = false)
        // Once clicked, observe the result and preserve ownership so shutdown can undo it.
    }
    internal fun requestHeadunit(on: Boolean, automatic: Boolean, done: (String?) -> Unit) {
        if (busy) { done("A Settings change is already in progress"); return }
        headunit.request(on, automatic, done)
    }
    internal fun cancelHeadunitStart() { headunit.cancelStart() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (headunit.busy && event?.packageName?.toString() == HeadunitSettingsTask.PACKAGE) {
            headunit.advance(); return
        }
        if (pending == null || event?.packageName?.toString() !in SETTINGS_PACKAGES) return
        advance()
    }
    private fun advance() {
        val request = pending ?: return
        val prefs = HubPreferences(this)
        if (!prefs.hotspotAutomationApproved) { finish("Hotspot assistance disabled"); return }
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) { finish("Unlock the phone to change its hotspot"); return }
        if (request.automatic && request.enable && !request.switch.clicked &&
            (!prefs.automationEnabled || !prefs.autoHotspotEnabled || !HubRuntime.carConnected || prefs.suppressed(DriveActionGate.Action.HOTSPOT))) {
            finish("Hotspot start cancelled", returnToHub = false); return
        }
        if (request.automatic && !request.enable && !request.switch.clicked && prefs.automationEnabled &&
            prefs.autoHotspotEnabled && HubRuntime.carConnected && !prefs.suppressed(DriveActionGate.Action.HOTSPOT)) {
            finish("Tesla reconnected · hotspot kept on", returnToHub = false); return
        }
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() !in SETTINGS_PACKAGES) return
        // Xiaomi HyperOS: the Portuguese hotspot page was verified from its settings layout.
        // Unknown layouts stay manual; never select a global checkbox or use screen coordinates.
        if (root.packageName.toString() == "com.android.settings") {
            val match = HyperOsHotspotLayout.find(root, Build.MANUFACTURER.orEmpty(), AndroidNodeAccess) ?: return
            applySwitch(request, prefs, match.row, match.checked)
            return
        }
        // Preserve the original OPPO/ColorOS layout and navigation unchanged.
        if (root.packageName.toString() != "com.oplus.wirelesssettings") return
        val titles = root.findAccessibilityNodeInfosByViewId("android:id/title")
        val title = titles.singleOrNull { it.text?.toString() in HOTSPOT_LABELS } ?: return
        val row = clickableParent(title) ?: return
        val controls = row.findAccessibilityNodeInfosByViewId("com.oplus.wirelesssettings:id/switchWidget")
        val target = controls.singleOrNull()
        if (target == null) {
            if (!request.navigated && titles.none { it.text?.toString() in HOTSPOT_SETTINGS_LABELS }) {
                request.navigated = true
                if (!row.performAction(AccessibilityNodeInfo.ACTION_CLICK)) finish("Personal Hotspot settings did not open")
            }
            return
        }
        if (titles.none { it.text?.toString() in HOTSPOT_SETTINGS_LABELS }) return
        // The main switch must share the clickable Personal Hotspot row, not the
        // similarly named auto-off preference, USB/Bluetooth/Ethernet switches.
        applySwitch(request, prefs, row, target.isChecked)
    }
    private fun applySwitch(request: Request, prefs: HubPreferences, row: AccessibilityNodeInfo, checked: Boolean) {
        val decision = request.switch.observe(checked)
        if (decision == HotspotSwitchTransaction.Decision.COMPLETE) {
            if (request.automatic && request.switch.startedByThisRequest) prefs.automaticHotspotOwned = true
            if (!request.enable || !request.automatic) prefs.automaticHotspotOwned = false
            finish(null); return
        }
        if (decision == HotspotSwitchTransaction.Decision.WAIT) return
        if (!row.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { finish("Hotspot switch could not be changed"); return }
        handler.postDelayed({ advance() }, 800)
    }
    private fun clickableParent(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cursor: AccessibilityNodeInfo? = node
        repeat(6) {
            val current = cursor ?: return null
            if (current.isClickable && current.isEnabled) return current
            cursor = current.parent
        }
        return null
    }
    private fun finish(error: String?, returnToHub: Boolean = true) {
        val request = pending ?: return
        pending = null; handler.removeCallbacksAndMessages(null)
        HubRuntime.hotspotDetail = error ?: if (request.enable) {
            if (request.switch.initiallyOn == true && !HubPreferences(this).automaticHotspotOwned) "Hotspot was already on · kept under your control" else "Hotspot is on"
        } else "Hotspot is off"
        if (returnToHub) try {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) { /* notification still reports the result */ }
        DriveEvents.changed(this); request.done(error); DriveEvents.engineChanged(this)
        val prefs = HubPreferences(this)
        if (error == null && request.enable && request.automatic && (!prefs.automationEnabled || !prefs.autoHotspotEnabled))
            HotspotController.stopAutomatic(this)
    }
    private object AndroidNodeAccess : HyperOsHotspotLayout.Access<AccessibilityNodeInfo> {
        override fun info(node: AccessibilityNodeInfo) = HyperOsHotspotLayout.Info(
            node.packageName?.toString(), node.viewIdResourceName, node.className?.toString(), node.text?.toString(),
            node.isEnabled, node.isClickable, node.isCheckable, node.isChecked
        )
        override fun parent(node: AccessibilityNodeInfo): AccessibilityNodeInfo? = node.parent
        override fun findById(node: AccessibilityNodeInfo, id: String): List<AccessibilityNodeInfo> =
            node.findAccessibilityNodeInfosByViewId(id)
    }
    companion object {
        private val SETTINGS_PACKAGES = setOf("com.android.settings", "com.oplus.wirelesssettings")
        private val HOTSPOT_LABELS = setOf("Hotspot pessoal", "Personal hotspot", "Personal Hotspot")
        private val HOTSPOT_SETTINGS_LABELS = setOf("Definições do hotspot", "Hotspot settings", "Hotspot Settings")
    }
}
