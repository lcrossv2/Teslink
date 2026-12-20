package com.teslahub.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.*
import androidx.core.content.ContextCompat

class MainActivity : Activity() {
    private enum class Page { HOME, SETTINGS, HOTSPOT, PHONE, TESLA }
    private lateinit var prefs: HubPreferences
    private lateinit var shell: PremiumUi.Shell
    private lateinit var pages: Map<Page, LinearLayout>
    private var currentPage = Page.HOME
    private var detailBackPage = Page.SETTINGS
    private lateinit var status: TextView
    private lateinit var statusIcon: OutlineIcon
    private lateinit var carName: TextView
    private lateinit var hint: TextView
    private lateinit var carImage: ImageView
    private lateinit var paintSummary: TextView
    private lateinit var automatic: Switch
    private lateinit var assistanceCard: LinearLayout
    private lateinit var assistanceDetail: TextView
    private lateinit var hotspotStatus: TextView
    private lateinit var hotspotQuick: Button
    private lateinit var hotspotDetail: TextView
    private lateinit var hotspotOn: Button
    private lateinit var hotspotOff: Button
    private val hotspotToggles = mutableListOf<Switch>()
    private val aaStatuses = mutableListOf<TextView>()
    private val manualButtons = mutableListOf<Button>()
    private lateinit var teslaStatus: TextView
    private lateinit var serverDetail: TextView
    private lateinit var routeDetail: TextView
    private lateinit var addressDetail: TextView
    private lateinit var heartbeatDetail: TextView
    private lateinit var projectionDetail: TextView
    private val projectionButtons = mutableListOf<Button>()
    private val teslaToggles = mutableListOf<Switch>()
    private lateinit var routeButton: Button
    private var pendingManualRoute = false
    private var serverStartError: String? = null
    private var hotspotObserver: AutoCloseable? = null
    private var assistanceObserver: AutoCloseable? = null
    private var updating = false
    private var theme = ""
    private val handler = Handler(Looper.getMainLooper())
    private val countdown = Runnable { render() }
    private val events = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { render() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        DriveUi.installTheme(this)
        super.onCreate(savedInstanceState)
        pendingManualRoute = savedInstanceState?.getBoolean("manualRoute") == true
        prefs = HubPreferences(this).apply { publish() }; theme = prefs.theme
        shell = PremiumUi.shell(this, ::selectTab)
        pages = mapOf(Page.HOME to home(), Page.SETTINGS to settings(), Page.HOTSPOT to hotspotSettings(),
            Page.PHONE to phoneSettings(), Page.TESLA to teslaSettings())
        val initial = savedInstanceState?.getString("page")?.let { runCatching { Page.valueOf(it) }.getOrNull() }
            ?: if (intent.getStringExtra("screen_tab") == "SETTINGS") Page.SETTINGS else Page.HOME
        showPage(initial)
        detailBackPage = savedInstanceState?.getString("detailBack")?.let { runCatching { Page.valueOf(it) }.getOrNull() } ?: Page.SETTINGS
        if (savedInstanceState == null && intent.getStringExtra("screen_tab") == PremiumUi.Tab.DIAGNOSTICS.name) diagnostics()
        handleRepairIntent(intent)
    }

    private fun selectTab(tab: PremiumUi.Tab) {
        when (tab) {
            PremiumUi.Tab.HOME -> showPage(Page.HOME)
            PremiumUi.Tab.SETTINGS -> showPage(Page.SETTINGS)
            PremiumUi.Tab.DIAGNOSTICS -> diagnostics()
        }
    }

    private fun showPage(page: Page) {
        if (page in listOf(Page.HOTSPOT, Page.PHONE, Page.TESLA) && currentPage in listOf(Page.HOME, Page.SETTINGS))
            detailBackPage = currentPage
        currentPage = page
        shell.show(pages.getValue(page), if (page == Page.HOME) PremiumUi.Tab.HOME else PremiumUi.Tab.SETTINGS)
        render()
    }

    override fun onBackPressed() {
        when (currentPage) {
            Page.HOME -> super.onBackPressed()
            Page.SETTINGS -> showPage(Page.HOME)
            else -> showPage(detailBackPage)
        }
    }

    private fun diagnostics() { startActivity(Intent(this, ReceiverActivity::class.java).putExtra("diagnostics_tab", true)) }
    private fun receiverSetup() { startActivity(Intent(this, ReceiverActivity::class.java)) }
    private fun preferences(section: String = "") {
        startActivity(Intent(this, ConnectionSettingsActivity::class.java).putExtra("section", section))
    }

    private fun appearance() = VehicleAppearance.show(this, prefs) {
        VehicleAppearance.display(carImage, it, true)
        paintSummary.text = it.label
    }

    private fun layoutPolicy() = PremiumLayout(resources.configuration.screenWidthDp, resources.configuration.fontScale)

    private fun home(): LinearLayout {
        val p = DriveUi.colors(this)
        val root = PremiumUi.page(this)
        val title = DriveUi.row(this)
        title.addView(DriveUi.text(this, "Teslink", 27f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(PremiumUi.iconButton(this, "settings", "Settings") { showPage(Page.SETTINGS) }, LinearLayout.LayoutParams(DriveUi.dp(this, 48), DriveUi.dp(this, 48)))
        root.addView(title)
        val connection = DriveUi.row(this)
        statusIcon = PremiumUi.icon(this, "dot", p.inactive)
        connection.addView(statusIcon, LinearLayout.LayoutParams(DriveUi.dp(this, 16), DriveUi.dp(this, 16)).apply { rightMargin = DriveUi.dp(this@MainActivity, 5) })
        status = DriveUi.text(this, "", 13f, p.muted)
        connection.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(connection)
        hint = DriveUi.text(this, "", 12f, p.muted); root.addView(hint)
        DriveUi.gap(this, root, 10)

        // Match the reference with the name at the upper left and the car anchored lower right.
        // On narrow screens and at large font scales, stack rather than overlap the content.
        val name = DriveUi.column(this)
        carName = DriveUi.text(this, "", 26f, bold = true)
        name.addView(carName)
        name.addView(DriveUi.text(this, "Model 3", 15f, p.muted))
        carImage = VehicleAppearance.image(this, p.bg).apply {
            isClickable = true; isFocusable = true
            setOnClickListener { appearance() }
        }
        root.addView(VehicleAppearance.showcase(this, name, carImage, layoutPolicy().overlaidVehicle && p.dark), LinearLayout.LayoutParams(-1, -2))
        val auto = homeCard(root)
        val autoRow = DriveUi.row(this)
        autoRow.addView(PremiumUi.icon(this, "link"), LinearLayout.LayoutParams(DriveUi.dp(this, 26), DriveUi.dp(this, 26)).apply { rightMargin = DriveUi.dp(this@MainActivity, 12) })
        autoRow.addView(DriveUi.text(this, "Auto-connect", 16f), LinearLayout.LayoutParams(0, -2, 1f))
        automatic = DriveUi.toggle(this, "Connect automatically to selected Tesla", prefs.automationEnabled) { checked ->
            if (!updating) {
                if (checked) startActivity(Intent(this, ConnectionSettingsActivity::class.java).putExtra("enable_monitor", true).putExtra("section", "connection"))
                else NetworkControl.disableAutomation(this)
                render()
            }
        }
        autoRow.addView(automatic); auto.addView(autoRow)

        assistanceCard = homeCard(root)
        assistanceCard.addView(DriveUi.text(this, "Drive assistance needs attention", 16f, p.warning, true))
        assistanceDetail = DriveUi.text(this, "", 13f, p.muted); assistanceCard.addView(assistanceDetail)
        DriveUi.gap(this, assistanceCard, 6)
        assistanceCard.addView(DriveUi.button(this, "Restore Drive assistance", true) { DriveAssistance.repair(this) })

        DriveUi.gap(this, root, 3)
        root.addView(DriveUi.text(this, "Controls", 21f, bold = true))
        DriveUi.gap(this, root, 9)
        val hotspot = homeCard(root)
        val (hotRow, hotStatus) = PremiumUi.controlHeader(this, hotspot, "Mobile Hotspot", "wifi") { showPage(Page.HOTSPOT) }
        hotspotStatus = hotStatus
        hotspotQuick = DriveUi.button(this, "Start", true) {
            when (HotspotAssistance.state(this)) {
                HotspotAssistance.State.ON -> HotspotController.manual(this, false)
                HotspotAssistance.State.OFF -> HotspotController.manual(this, true)
                HotspotAssistance.State.UNKNOWN -> showPage(Page.HOTSPOT)
            }
            render()
        }
        quickButton(hotspot, hotRow, hotspotQuick)
        PremiumUi.divider(this, hotspot)
        hotspotToggles += autoSwitch(hotspot, prefs.autoHotspotEnabled, "Auto-start", "Mobile Hotspot", ::changeHotspotAuto)

        val phone = homeCard(root)
        val (phoneRow, phoneStatus) = PremiumUi.controlHeader(this, phone, "Android Auto · Phone", "phone") { showPage(Page.PHONE) }
        aaStatuses += phoneStatus
        val phoneButton = DriveUi.button(this, "Start", true) { togglePhone() }
        manualButtons += phoneButton
        quickButton(phone, phoneRow, phoneButton)

        val tesla = homeCard(root)
        teslaStatus = PremiumUi.controlHeader(this, tesla, "Android Auto · Tesla", "display") { showPage(Page.TESLA) }.second
        DriveUi.gap(this, tesla, 7)
        teslaControls(tesla, compact = true)
        PremiumUi.divider(this, tesla)
        teslaToggles += autoSwitch(tesla, prefs.autoTeslaAndroidAutoEnabled, "Auto-start", "Android Auto · Tesla", ::changeTeslaAuto)
        DriveUi.gap(this, root, 5)
        val help = homeCard(root)
        val helpRow = DriveUi.row(this).apply {
            minimumHeight = DriveUi.dp(this@MainActivity, 48)
            isClickable = true; isFocusable = true
            contentDescription = "Help & diagnostics"
            setOnClickListener { diagnostics() }
        }
        helpRow.addView(PremiumUi.icon(this, "help"), LinearLayout.LayoutParams(DriveUi.dp(this, 24), DriveUi.dp(this, 24)).apply { rightMargin = DriveUi.dp(this@MainActivity, 12) })
        helpRow.addView(DriveUi.text(this, "Help & diagnostics", 16f), LinearLayout.LayoutParams(0, -2, 1f))
        helpRow.addView(PremiumUi.icon(this, "chevron"), LinearLayout.LayoutParams(DriveUi.dp(this, 22), DriveUi.dp(this, 22)))
        help.addView(helpRow)
        return root
    }

    private fun homeCard(parent: LinearLayout) = DriveUi.card(this, parent).apply {
        setPadding(DriveUi.dp(this@MainActivity, 13), DriveUi.dp(this@MainActivity, 4), DriveUi.dp(this@MainActivity, 13), DriveUi.dp(this@MainActivity, 4))
    }

    private fun quickButton(card: LinearLayout, row: LinearLayout, button: Button) {
        DriveUi.buttonStyle(button, primary = true, compact = true)
        if (!layoutPolicy().inlineQuickActions) {
            DriveUi.gap(this, card, 4)
            card.addView(button, LinearLayout.LayoutParams(-1, -2))
        } else {
            row.addView(button, row.childCount - 1, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = DriveUi.dp(this@MainActivity, 6) })
        }
    }

    private fun settings(): LinearLayout {
        val root = PremiumUi.page(this)
        PremiumUi.title(this, root, "Settings")
        val vehicle = DriveUi.card(this, root)
        vehicle.addView(DriveUi.text(this, "Vehicle & Appearance", 18f, bold = true))
        val row = DriveUi.setting(this, vehicle, "Vehicle appearance", prefs.vehiclePaint.label) { appearance() }
        paintSummary = (row.getChildAt(0) as LinearLayout).getChildAt(1) as TextView
        DriveUi.setting(this, vehicle, "Theme", prefs.theme.replaceFirstChar { it.uppercase() }) { preferences("appearance") }
        val connection = DriveUi.card(this, root)
        DriveUi.setting(this, connection, "Bluetooth & Connection", "Paired Tesla, automation and disconnect delay") { preferences("connection") }
        DriveUi.setting(this, DriveUi.card(this, root), "Mobile Hotspot", "Auto-start, phone hotspot and assistance") { showPage(Page.HOTSPOT) }
        DriveUi.setting(this, DriveUi.card(this, root), "Android Auto · Phone", "Receiver, display and manual setup") { showPage(Page.PHONE) }
        DriveUi.setting(this, DriveUi.card(this, root), "Android Auto · Tesla", "Browser server, projection and local route") { showPage(Page.TESLA) }
        return root
    }

    private fun detailsPage(title: String): LinearLayout = PremiumUi.page(this).also {
        PremiumUi.title(this, it, title) { showPage(detailBackPage) }
    }

    private fun hotspotSettings(): LinearLayout {
        val root = detailsPage("Mobile Hotspot")
        val card = DriveUi.card(this, root)
        hotspotDetail = PremiumUi.controlHeader(this, card, "Hotspot status", "wifi").second
        DriveUi.gap(this, card, 8)
        hotspotOn = DriveUi.button(this, "Start hotspot", true) { HotspotController.manual(this, true); render() }
        hotspotOff = DriveUi.button(this, "Stop hotspot") { HotspotController.manual(this, false); render() }
        card.addView(hotspotOn); card.addView(hotspotOff)
        PremiumUi.divider(this, card)
        hotspotToggles += autoSwitch(card, prefs.autoHotspotEnabled, "Auto-start on Tesla Bluetooth", "Mobile Hotspot", ::changeHotspotAuto)
        val options = DriveUi.card(this, root)
        DriveUi.setting(this, options, "Set up hotspot assistance", "Optional Settings-only Accessibility assistance") { HotspotController.setup(this) }
        DriveUi.setting(this, options, "Phone hotspot settings", "Open Android tethering settings") { startActivity(HotspotAssistance.settingsIntent(this)) }
        return root
    }

    private fun phoneSettings(): LinearLayout {
        val root = detailsPage("Android Auto · Phone")
        val card = DriveUi.card(this, root)
        aaStatuses += PremiumUi.controlHeader(this, card, "Phone receiver", "phone").second
        DriveUi.gap(this, card, 8)
        val start = DriveUi.button(this, "Start", true) { togglePhone() }
        manualButtons += start; card.addView(start)
        val options = DriveUi.card(this, root)
        DriveUi.setting(this, options, "Android Auto setup", "Receiver notice, headunit server assistance and support") { receiverSetup() }
        DriveUi.setting(this, options, "Manual server options", "Manage the headunit server manually") { DriveAssistance.manualServer(this) }
        DriveUi.setting(this, options, "Display preferences", "Resolution, frame rate, control size and screen awake") { preferences("phone") }
        return root
    }

    private fun teslaSettings(): LinearLayout {
        val root = detailsPage("Android Auto · Tesla")
        val card = DriveUi.card(this, root)
        val muted = DriveUi.colors(this).muted
        serverDetail = DriveUi.text(this, "", 15f, muted); card.addView(serverDetail)
        DriveUi.gap(this, card, 4)
        routeDetail = DriveUi.text(this, "", 14f, muted); card.addView(routeDetail)
        addressDetail = DriveUi.text(this, "", 14f, muted); card.addView(addressDetail)
        DriveUi.gap(this, card, 4)
        heartbeatDetail = DriveUi.text(this, "", 14f, muted); card.addView(heartbeatDetail)
        projectionDetail = DriveUi.text(this, "", 14f, muted); card.addView(projectionDetail)
        DriveUi.gap(this, card, 12)
        teslaControls(card)
        PremiumUi.divider(this, card)
        teslaToggles += autoSwitch(card, prefs.autoTeslaAndroidAutoEnabled, "Auto-start on Tesla Bluetooth", "Android Auto · Tesla", ::changeTeslaAuto)
        val options = DriveUi.card(this, root)
        options.addView(DriveUi.button(this, "Switch browser") {
            ProjectionVideo.forgetBrowser()
            Toast.makeText(this, "Tap Android Auto in the browser you want to use.", Toast.LENGTH_LONG).show()
        })
        DriveUi.gap(this, options, 6)
        routeButton = DriveUi.button(this, "Set up Tesla browser address") { prepareRoute() }
        options.addView(routeButton)
        DriveUi.setting(this, options, "Browser audio & Bluetooth", "Audio output and phone media source") { preferences("tesla") }
        DriveUi.setting(this, options, "Android Auto setup", "Receiver notice, headunit server assistance and support") { receiverSetup() }
        DriveUi.setting(this, options, "Manual server options", "Manage the headunit server manually") { DriveAssistance.manualServer(this) }
        return root
    }

    private fun teslaControls(card: LinearLayout, compact: Boolean = false) {
        val projection = DriveUi.button(this, "Start projection", true) { toggleProjection() }
        if (compact) DriveUi.buttonStyle(projection, primary = true, compact = true)
        projectionButtons += projection
        card.addView(projection, LinearLayout.LayoutParams(-1, -2))
    }

    private fun autoSwitch(card: LinearLayout, checked: Boolean, label: String, feature: String, change: (Boolean) -> Unit): Switch {
        val row = DriveUi.row(this)
        row.addView(DriveUi.text(this, label, 14f), LinearLayout.LayoutParams(0, -2, 1f))
        val toggle = DriveUi.toggle(this, "$feature auto-start on Tesla Bluetooth", checked) { if (!updating) change(it) }
        row.addView(toggle); card.addView(row)
        return toggle
    }

    private fun changeHotspotAuto(enabled: Boolean) {
        prefs.autoHotspotEnabled = enabled
        if (!enabled) {
            HotspotController.cancelAutomaticStart()
            HotspotController.stopAutomatic(this)
        }
        updateMonitoring(enabled)
    }

    private fun changeTeslaAuto(enabled: Boolean) {
        prefs.autoTeslaAndroidAutoEnabled = enabled
        if (!enabled) {
            NetworkControl.stopTeslaMode(this, automaticOnly = true)
        }
        updateMonitoring(enabled)
    }

    private fun togglePhone() {
        if (AndroidAutoController.phoneActive()) AndroidAutoController.stopPhoneReceiver(this)
        else AndroidAutoController.startPhoneReceiver(this)
        render()
    }

    private fun toggleProjection() {
        when (NetworkControl.teslaModeAction()) {
            NetworkControl.TeslaModeAction.START -> {
                val problem = NetworkControl.startTeslaMode(this, automatic = false)
                serverStartError = if (launcherActive()) null else problem
                problem?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
            }
            NetworkControl.TeslaModeAction.STOP -> {
                serverStartError = null
                pendingManualRoute = false
                if (HubRuntime.carConnected || HubRuntime.shutdownAtElapsedMillis != null)
                    prefs.suppress(DriveActionGate.Action.TESLA)
                NetworkControl.stopTeslaMode(this)
            }
            NetworkControl.TeslaModeAction.STOPPING -> Unit
        }
        render()
    }

    private fun updateMonitoring(enabled: Boolean) {
        if (enabled && !prefs.automationEnabled) {
            startActivity(Intent(this, ConnectionSettingsActivity::class.java).putExtra("enable_monitor", true).putExtra("section", "connection"))
        } else NetworkControl.settingsChanged(this)
        render()
    }

    private fun launcherActive() = NetworkControl.launcherOwner != null || HubRuntime.serviceRunning || HubRuntime.localRouteRunning

    private fun prepareRoute() {
        if (HubRuntime.localRouteRunning) return
        try {
            if (NetworkDiagnostics.read(this).vpnActive) {
                Toast.makeText(this, "Another VPN is active. Disconnect it first to use the Tesla address.", Toast.LENGTH_LONG).show()
                return
            }
            val consent = VpnService.prepare(this)
            val owner = NetworkControl.launcherOwner
            if (consent != null) {
                pendingManualRoute = owner != null
                startActivityForResult(consent, 74)
            } else if (owner != null) NetworkControl.startLauncher(this, owner == NetworkControl.Owner.AUTOMATIC)
            else Toast.makeText(this, "Local route approved. Start projection when ready.", Toast.LENGTH_LONG).show()
        } catch (_: RuntimeException) {
            Toast.makeText(this, "Android could not open local VPN setup", Toast.LENGTH_LONG).show()
        }
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("manualRoute", pendingManualRoute)
        outState.putString("page", currentPage.name)
        outState.putString("detailBack", detailBackPage.name)
        super.onSaveInstanceState(outState)
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == 74) {
            val owner = NetworkControl.launcherOwner
            if (result == RESULT_OK && pendingManualRoute && owner != null)
                NetworkControl.startLauncher(this, owner == NetworkControl.Owner.AUTOMATIC)
            pendingManualRoute = false
            render()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("screen_tab")?.let { value -> PremiumUi.Tab.entries.firstOrNull { it.name == value }?.let(::selectTab) }
        handleRepairIntent(intent)
    }
    private fun handleRepairIntent(intent: Intent) {
        if (intent.getBooleanExtra(DriveAssistance.REPAIR, false)) {
            intent.removeExtra(DriveAssistance.REPAIR)
            window.decorView.post { if (!isFinishing && !isDestroyed) DriveAssistance.repair(this) }
        }
    }
    private fun render() {
        if (!::pages.isInitialized) return
        val name = vehicleDisplayName(prefs.savedVehicleName)
        if (carName.text.toString() != name) carName.text = name
        VehicleAppearance.display(carImage, prefs.vehiclePaint)
        paintSummary.text = prefs.vehiclePaint.label
        handler.removeCallbacks(countdown)
        val state = AndroidAutoController.stateJson()
        val attention = DriveAssistance.needed(this)
        assistanceCard.visibility = if (attention) View.VISIBLE else View.GONE
        assistanceDetail.text = "${DriveAssistance.neededDetail(this).orEmpty()}\nHotspot and managed server changes need this helper. Bluetooth monitoring can remain connected while these actions are blocked."
        val remaining = HubRuntime.shutdownAtElapsedMillis?.let { ((it - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0) + 999) / 1000 }
        updating = true
        automatic.isChecked = prefs.automationEnabled
        hotspotToggles.forEach { it.isChecked = prefs.autoHotspotEnabled }
        teslaToggles.forEach { it.isChecked = prefs.autoTeslaAndroidAutoEnabled }
        updating = false
        val (monitorLabel, monitorTone) = when {
            !prefs.automationEnabled -> "Monitoring paused" to StatusTone.INACTIVE
            HubRuntime.waitingForUnlock -> "Tesla connected · waiting for unlock" to StatusTone.WAITING
            HubRuntime.carConnected && attention -> "Tesla connected · action required" to StatusTone.WAITING
            HubRuntime.carConnected -> "Tesla connected" to StatusTone.ACTIVE
            !prefs.autoTeslaAndroidAutoEnabled && !prefs.autoHotspotEnabled -> "Actions disabled" to StatusTone.INACTIVE
            HubRuntime.automationMonitorRunning -> "Waiting for your Tesla" to StatusTone.WAITING
            else -> "Monitoring needs attention" to StatusTone.ERROR
        }
        PremiumUi.status(status, monitorLabel, monitorTone)
        statusIcon.glyph = if (monitorLabel == "Monitoring paused") "pause" else "dot"
        statusIcon.tint = if (monitorTone == StatusTone.INACTIVE) DriveUi.colors(this).inactive else PremiumUi.statusColor(this, monitorTone)
        statusIcon.invalidate()
        val notice = remaining?.let { "Ending the automatic session in ${it}s" }
            ?: (if (HubRuntime.waitingForUnlock) "Unlock your phone to continue the enabled actions." else null)
            ?: HubRuntime.automationLastError ?: if (prefs.carAddress == null) "Choose your Tesla in Settings" else null
        hint.text = notice.orEmpty()
        hint.setTextColor(PremiumUi.statusColor(this, if (notice != null && notice == HubRuntime.automationLastError) StatusTone.ERROR else StatusTone.INACTIVE))
        hint.visibility = if (notice == null) View.GONE else View.VISIBLE

        val phoneActive = AndroidAutoController.phoneActive()
        val teslaActive = AndroidAutoController.teslaActive()
        val phoneSession = state.optJSONObject("session")
        val phoneUnavailable = state.optString("androidAutoVersion") == "Not installed"
        val phoneSetupRequired = phoneSession?.has("setupAccepted") == true && !phoneSession.optBoolean("setupAccepted")
        val phoneLabel = when {
            phoneActive && state.optString("label") == "Ready to start" -> "Closing receiver"
            phoneUnavailable && state.optString("label") == "Ready to start" -> "Android Auto not installed"
            phoneSetupRequired && state.optString("label") == "Ready to start" -> "Setup required"
            state.optString("label") == "Ready to start" -> "Ready"
            else -> state.optString("label")
        }
        val height = phoneSession?.optInt("announcedHeight", 0)?.takeIf { it > 0 } ?: prefs.resolution
        val fps = phoneSession?.optInt("announcedFps", 0)?.takeIf { it > 0 } ?: prefs.fps
        val phoneTone = when {
            state.optBoolean("videoDecodedOnPhone") -> StatusTone.ACTIVE
            !state.optBoolean("receiverInstalled") || !state.isNull("error") || phoneUnavailable -> StatusTone.ERROR
            phoneActive || phoneSetupRequired -> StatusTone.WAITING
            else -> StatusTone.INACTIVE
        }
        aaStatuses.forEach {
            PremiumUi.status(it, "$phoneLabel · ${height}p · $fps FPS" +
                if (teslaActive && !phoneActive) "\nStop Tesla projection first" else "", phoneTone)
        }
        manualButtons.forEach {
            it.text = if (phoneActive) "Stop" else "Start"
            DriveUi.buttonStyle(it, primary = !phoneActive, compact = it === manualButtons.first())
            PremiumUi.available(it, phoneActive || !teslaActive)
        }

        val hotspotState = HotspotAssistance.state(this)
        val lastHotspotAction = HubRuntime.hotspotDetail
        val lastHotspotError = lastHotspotAction.takeIf {
            it.contains("could not", ignoreCase = true) || it.contains("did not open", ignoreCase = true) ||
                it.contains("interrupted", ignoreCase = true) || it.contains("assistance disconnected", ignoreCase = true) ||
                it.startsWith("Open phone Settings") || it == "Hotspot assistance disabled"
        }
        val hotspotTone = when {
            HotspotController.busy -> StatusTone.WAITING
            lastHotspotError != null -> StatusTone.ERROR
            hotspotState == HotspotAssistance.State.ON -> StatusTone.ACTIVE
            hotspotState == HotspotAssistance.State.UNKNOWN -> StatusTone.WAITING
            else -> StatusTone.INACTIVE
        }
        val hotLabel = when {
            HotspotController.busy -> "${hotspotState.label} · ${if (lastHotspotAction.startsWith("Turning hotspot")) lastHotspotAction else "Settings assistance busy"}"
            lastHotspotError != null -> "${hotspotState.label}\nLast action: $lastHotspotError"
            hotspotState == HotspotAssistance.State.UNKNOWN -> "Unknown · check Settings"
            else -> hotspotState.label
        }
        PremiumUi.status(hotspotStatus, hotLabel, hotspotTone)
        PremiumUi.status(hotspotDetail, "Status: ${hotspotState.label}\n${lastHotspotError ?: HotspotController.label(this)}", hotspotTone)
        hotspotQuick.text = when (hotspotState) {
            HotspotAssistance.State.ON -> "Stop"
            HotspotAssistance.State.OFF -> "Start"
            HotspotAssistance.State.UNKNOWN -> "Manage"
        }
        PremiumUi.available(hotspotQuick, !HotspotController.busy)
        DriveUi.buttonStyle(hotspotQuick, primary = hotspotState != HotspotAssistance.State.ON, compact = true)
        hotspotOn.visibility = if (hotspotState == HotspotAssistance.State.ON) View.GONE else View.VISIBLE
        hotspotOff.visibility = if (hotspotState == HotspotAssistance.State.OFF) View.GONE else View.VISIBLE
        PremiumUi.available(hotspotOn, !HotspotController.busy)
        PremiumUi.available(hotspotOff, !HotspotController.busy)

        val active = launcherActive()
        if (active) serverStartError = null
        val server = if (HubRuntime.serviceRunning) HubRuntime.serverError else if (NetworkControl.launcherOwner != null) "Starting" else serverStartError ?: "Stopped"
        val serverTone = when {
            server == "Running" -> StatusTone.ACTIVE
            server == "Stopped" -> StatusTone.INACTIVE
            server == "Starting" || server == "Checking local interfaces" || server.startsWith("No private") -> StatusTone.WAITING
            else -> StatusTone.ERROR
        }
        val route = NetworkControl.routeProblem ?: HubRuntime.localRouteStatus
        val browserConnected = active && HubRuntime.browserConnected()
        val routeTone = when {
            route.contains("check passed") -> StatusTone.ACTIVE
            route.startsWith("Stopped") || route.startsWith("Not started") -> StatusTone.INACTIVE
            route.startsWith("Starting") || route.startsWith("Approve") || route.startsWith("Another VPN") -> StatusTone.WAITING
            else -> StatusTone.ERROR
        }
        val fallback = HubRuntime.addresses.firstOrNull()?.let { "\nLAN address: ${it.url}" }.orEmpty()
        val projection = AndroidAutoController.teslaLabel()
        val receiverState = TeslaReceiverClient.diagnostics().optString("state")
        val projectionTone = when {
            projection.startsWith("Preparing") -> StatusTone.WAITING
            receiverState == "STOPPING" -> StatusTone.WAITING
            receiverState in listOf("SESSION_FAILED", "CONNECTION_LOST", "SETUP_REQUIRED") -> StatusTone.ERROR
            receiverState == "VIDEO" && teslaActive -> StatusTone.ACTIVE
            teslaActive -> StatusTone.WAITING
            projection != "Tesla projection stopped" -> StatusTone.ERROR
            else -> StatusTone.INACTIVE
        }
        val teslaTone = if (serverTone == StatusTone.ERROR || projectionTone == StatusTone.ERROR) StatusTone.ERROR
            else if (serverTone == StatusTone.WAITING || projectionTone == StatusTone.WAITING) StatusTone.WAITING
            else if (serverTone == StatusTone.ACTIVE || projectionTone == StatusTone.ACTIVE) StatusTone.ACTIVE else StatusTone.INACTIVE
        val projectionSummary = if (projectionTone == StatusTone.INACTIVE) " · Projection stopped" else "\n$projection"
        PremiumUi.status(teslaStatus, "Server: $server$projectionSummary" + if (phoneActive && !teslaActive) "\nStop Phone Mode first" else "", teslaTone)
        PremiumUi.status(serverDetail, "Browser server: $server", serverTone)
        PremiumUi.status(routeDetail, "Local route: $route", routeTone)
        addressDetail.text = "Tesla browser address: ${LocalRoutePolicy.binding.url}$fallback"
        PremiumUi.status(heartbeatDetail, "Browser heartbeat: ${if (browserConnected) "Connected" else "No recent heartbeat"}",
            if (browserConnected) StatusTone.ACTIVE else if (active) StatusTone.WAITING else StatusTone.INACTIVE)
        PremiumUi.status(projectionDetail, "Android Auto session: $projection", projectionTone)
        val projectionAction = NetworkControl.teslaModeAction()
        projectionButtons.forEach {
            it.text = projectionAction.label
            PremiumUi.available(it, projectionAction == NetworkControl.TeslaModeAction.STOP ||
                projectionAction == NetworkControl.TeslaModeAction.START && !phoneActive)
        }
        routeButton.visibility = if (HubRuntime.localRouteRunning) View.GONE else View.VISIBLE
        // Preserve the existing visibility-bound heartbeat / countdown refresh policy.
        if (remaining != null || active || state.optBoolean("starting"))
            handler.postDelayed(countdown, if (remaining != null) 1000 else 3000)
    }
    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(this, events, IntentFilter(DriveEvents.ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        hotspotObserver = HotspotAssistance.observe(this) { render() }
        assistanceObserver = DriveAssistance.observe(this) { render() }
        ForceStopRecovery.onForeground(this)
        if (prefs.automationEnabled && !HubRuntime.automationMonitorRunning && TeslaBluetoothMonitor.hasPermission(this)) NetworkControl.resumeMonitoring(this)
        render()
    }
    override fun onResume() {
        super.onResume()
        if (::prefs.isInitialized && theme != prefs.theme) recreate() else render()
    }
    override fun onStop() {
        hotspotObserver?.close()
        hotspotObserver = null
        assistanceObserver?.close()
        assistanceObserver = null
        unregisterReceiver(events)
        handler.removeCallbacksAndMessages(null)
        super.onStop()
    }
}
