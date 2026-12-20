package com.teslahub.app

import android.app.KeyguardManager
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

/** Only the qualified Android Auto Settings page and its exact server menu commands. */
internal class HeadunitSettingsTask(private val service: HotspotAccessibilityService) {
    private data class Request(val on: Boolean, val automatic: Boolean, val done: (String?) -> Unit,
        val transaction: HeadunitMenuTransaction = HeadunitMenuTransaction(on),
        val deadline: Long = SystemClock.elapsedRealtime() + 20_000,
        var menuOpened: Boolean = false, var menuClosedAfterClick: Boolean = false,
        var confirmationOpened: Boolean = false, var cancelled: Boolean = false)
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Request? = null
    val busy get() = pending != null
    private val tick = object : Runnable {
        override fun run() {
            advance()
            if (pending != null) handler.postDelayed(this, 250)
        }
    }
    fun request(on: Boolean, automatic: Boolean, done: (String?) -> Unit) {
        if (busy) { done("Android Auto settings action already in progress"); return }
        pending = Request(on, automatic, done)
        HeadunitServerController.detail = if (on) "Starting headunit server…" else "Stopping headunit server…"
        DriveEvents.changed(service)
        try { service.startActivity(Intent(Intent.ACTION_APPLICATION_PREFERENCES)
            .setPackage(PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { finish("Open Android Auto settings to change its headunit server"); return }
        handler.postDelayed(tick, 300)
    }
    fun cancelStart() {
        val r = pending ?: return
        if (!r.on) return
        r.cancelled = true
        if (!r.transaction.clicked) finish("Headunit server start cancelled")
        // A command already accepted is observed once, then the controller cleans it up.
    }
    fun disconnect() { finish("Drive assistance disconnected; check Android Auto's server manually", false) }
    fun advance() {
        val r = pending ?: return
        val prefs = HubPreferences(service)
        if (!prefs.headunitAssistanceApproved) { finish("Android Auto settings assistance is disabled"); return }
        if (service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) { finish("Unlock the phone to change the headunit server"); return }
        if (r.on && r.automatic && (!prefs.automationEnabled || !prefs.autoTeslaAndroidAutoEnabled || !HubRuntime.carConnected)) {
            r.cancelled = true
            if (!r.transaction.clicked) { finish("Headunit server start cancelled"); return }
        }
        if (SystemClock.elapsedRealtime() >= r.deadline) {
            finish("Headunit server not confirmed; check Android Auto's developer menu"); return
        }
        val root = service.rootInActiveWindow ?: return
        if (root.packageName?.toString() != PACKAGE) return
        val starts = exactText(root, START)
        val stops = exactText(root, STOP)
        val menuPresent = starts.isNotEmpty() || stops.isNotEmpty()
        if (menuPresent && r.menuOpened) {
            if (starts.size > 1 || stops.size > 1) { finish("Android Auto server menu is ambiguous"); return }
            val decision = r.transaction.observe(starts.isNotEmpty(), stops.isNotEmpty(), r.confirmationOpened)
            when (decision) {
                HeadunitMenuTransaction.Decision.INVALID -> finish("Android Auto server menu is not recognized")
                HeadunitMenuTransaction.Decision.WAIT -> Unit
                HeadunitMenuTransaction.Decision.COMPLETE -> {
                    if (!r.on) { prefs.headunitServerOwned = false; prefs.headunitServerAutomatic = false }
                    android.util.Log.i("TeslaHubHeadunit", "Menu confirmed server ${if (r.on) "on" else "off"}; owned=${prefs.headunitServerOwned}")
                    finish(if (r.cancelled) "Headunit server start cancelled" else null)
                }
                HeadunitMenuTransaction.Decision.CLICK_ONCE -> {
                    val command = if (r.on) starts.single() else stops.single()
                    if (clickableParent(command)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) != true) {
                        finish("Android Auto server command was not accepted"); return
                    }
                    android.util.Log.i("TeslaHubHeadunit", "Accepted ${if (r.on) "start" else "stop"} menu command")
                    // Retain cleanup responsibility even if interruption prevents confirmation.
                    if (r.transaction.startedByThisRequest) {
                        prefs.headunitServerOwned = true; prefs.headunitServerAutomatic = r.automatic
                    }
                }
            }
            return
        }
        // Never navigate any Android Auto page other than its settings landing page.
        if (exactText(root, PAGE_MARKERS).size < 2) return
        if (r.transaction.clicked) r.menuClosedAfterClick = true
        if (!r.menuOpened || r.menuClosedAfterClick && !r.confirmationOpened) {
            val buttons = nodes(root).filter { it.contentDescription?.toString() in MORE }
            val button = buttons.singleOrNull() ?: return
            if (clickableParent(button)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) != true) {
                finish("Android Auto settings menu could not be opened"); return
            }
            if (r.menuOpened) r.confirmationOpened = true
            r.menuOpened = true
        }
    }
    private fun finish(error: String?, returnToHub: Boolean = true) {
        val r = pending ?: return
        pending = null; handler.removeCallbacksAndMessages(null)
        HeadunitServerController.detail = error ?: if (r.on) {
            if (HubPreferences(service).headunitServerOwned) "Headunit server on · managed for this session"
            else "Headunit server was already on · kept under your control"
        } else "Headunit server off"
        if (error != null) android.util.Log.w("TeslaHubHeadunit", error)
        if (returnToHub) try {
            service.startActivity(Intent(service, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) { }
        r.done(error); DriveEvents.changed(service); DriveEvents.engineChanged(service)
    }
    private fun nodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val result = ArrayList<AccessibilityNodeInfo>(); val todo = java.util.ArrayDeque<AccessibilityNodeInfo>()
        todo.add(root)
        while (todo.isNotEmpty() && result.size < 400) {
            val node = todo.removeFirst(); result.add(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let(todo::addLast)
        }
        return result
    }
    private fun exactText(root: AccessibilityNodeInfo, labels: Set<String>) = nodes(root).filter { it.text?.toString() in labels }
    private fun clickableParent(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        repeat(5) { val n = current ?: return null
            if (n.isClickable && n.isEnabled) return n
            current = n.parent
        }
        return null
    }
    companion object {
        const val PACKAGE = "com.google.android.projection.gearhead"
        private val START = setOf("Iniciar serv. unid. principal", "Iniciar serv. unidade principal", "Iniciar servidor da unidade principal", "Start headunit server", "Start head unit server")
        private val STOP = setOf("Parar serv. unidade principal", "Parar servidor da unidade principal", "Stop headunit server", "Stop head unit server")
        private val MORE = setOf("Mais opções", "More options")
        private val PAGE_MARKERS = setOf("Associar veículo", "Ajuda para estabelecer ligação", "Inicie o Android Auto automaticamente", "Personalize o Launcher",
            "Connect a car", "Connection help", "Start Android Auto automatically", "Customize launcher")
    }
}
