package com.teslahub.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.os.Handler
import android.os.Looper
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** Manual routing feasibility test. No remote gateway, default route, DNS override, or media capture. */
class LocalRouteService : VpnService() {
    private val active = AtomicBoolean(false)
    private val stateLock = Any()
    private val handler = Handler(Looper.getMainLooper())
    private val generation = AtomicLong()
    private var tunnel: ParcelFileDescriptor? = null
    private var server: LocalHttpServer? = null
    private var worker: Thread? = null
    private val packets = AtomicLong()

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("teslahub_route", "Teslink local route test", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == NetworkControl.STOP_LOCAL_ROUTE) {
            // A new Start may arrive before Android delivers the queued Stop.
            if (NetworkControl.launcherOwner != null) return START_NOT_STICKY
            release()
            HubRuntime.localRouteStatus = "Stopped"
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(87652, Notification.Builder(this, "teslahub_route")
            .setContentTitle("Teslink local route test")
            .setContentText("Experimental local address; no remote VPN server")
            .setSmallIcon(R.drawable.ic_notification).setOngoing(true).build())
        if (NetworkControl.launcherOwner == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        HubRuntime.localRouteAutomatic = NetworkControl.launcherOwner == NetworkControl.Owner.AUTOMATIC
        if (active.compareAndSet(false, true)) {
            HubRuntime.localRouteRunning = true
            packets.set(0)
            HubRuntime.localRoutePackets = 0L
            HubRuntime.localRouteLastPacket = "None"
            HubRuntime.localRouteMonitorError = null
            HubRuntime.localRouteStatus = "Starting local address test"
            val session = generation.incrementAndGet()
            worker = thread(name = "TeslaHub-local-route", isDaemon = true) { runRoute(session) }
        }
        return START_NOT_STICKY
    }

    private fun runRoute(session: Long) {
        try {
            check(!NetworkDiagnostics.read(this).vpnActive) { "Another VPN is active. Disconnect it before starting the local route." }
            check(prepare(this) == null) { "Approve Android's VPN permission in Teslink first" }
            check(NetworkInterface.getByInetAddress(LocalRoutePolicy.binding.address) == null) {
                "The local test address is already in use on another interface"
            }
            val descriptor = Builder()
                .setSession("Teslink local address test")
                .addAddress(LocalRoutePolicy.ADDRESS, 32)
                .addRoute(LocalRoutePolicy.ADDRESS, 32)
                .addAllowedApplication(packageName)
                .allowFamily(OsConstants.AF_INET6)
                .setMtu(1500).setBlocking(false)
                .setConfigureIntent(android.app.PendingIntent.getActivity(this, 0,
                    Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE))
                .establish() ?: error("Android did not create the local VPN interface")
            synchronized(stateLock) {
                if (!isCurrent(session)) { descriptor.close(); return }
                tunnel = descriptor
            }
            // The server uses kernel TCP delivery to an assigned link-local address.
            // TUN can still emit IPv6 interface control packets; count and classify them,
            // without treating them as proof of IPv4 HTTP traffic or storing payloads.
            thread(name = "TeslaHub-route-packets", isDaemon = true) {
                try {
                    val pollFd = StructPollfd().apply {
                        fd = descriptor.fileDescriptor
                        events = OsConstants.POLLIN.toShort()
                    }
                    val buffer = ByteArray(1600)
                    while (isCurrent(descriptor)) {
                        try {
                            if (Os.poll(arrayOf(pollFd), 1000) == 0) continue
                            if (!isCurrent(descriptor)) break
                            check((pollFd.revents.toInt() and
                                (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL)) == 0) {
                                "TUN interface became unavailable"
                            }
                            val count = Os.read(pollFd.fd, buffer, 0, buffer.size)
                            check(count > 0) { "TUN closed unexpectedly" }
                            HubRuntime.localRoutePackets = packets.incrementAndGet()
                            HubRuntime.localRouteLastPacket = LocalRoutePolicy.packetSummary(buffer, count)
                        } catch (e: ErrnoException) {
                            if (e.errno != OsConstants.EAGAIN && e.errno != OsConstants.EINTR) throw e
                        }
                    }
                } catch (e: Exception) {
                    handler.post {
                        if (isCurrent(session) && isCurrent(descriptor)) {
                            val message = "${e.javaClass.simpleName}: ${e.message.orEmpty().take(150)}"
                            HubRuntime.localRouteMonitorError = message
                            HubRuntime.localRouteStatus = "Local route failed: $message"
                            release()
                            stopSelf()
                        }
                    }
                }
            }
            val localServer = LocalHttpServer(
                readAsset = { path -> assets.open(path).use { it.readBytes() } },
                onListenerError = { message -> HubRuntime.localRouteStatus = message },
                allowClient = { remote, _ -> LocalRoutePolicy.permits(remote, LocalNetwork.discover()) },
                onProjectionReport = { BrowserProjectionEvidence.record(this, it) },
                hotspotClient = { HotspotAssistance.serves(this, it) },
                openProjection = { AndroidAutoController.openFromBrowser(this) }
            )
            synchronized(stateLock) {
                if (!isCurrent(session)) { localServer.close(); return }
                server = localServer
            }
            while (isCurrent(session)) {
                localServer.reconcile(listOf(LocalRoutePolicy.binding))
                val bound = localServer.boundAddresses().isNotEmpty()
                val result = if (bound) ServerHealthCheck.check(LocalRoutePolicy.binding) else null
                synchronized(stateLock) {
                    if (!isCurrent(session)) return
                    HubRuntime.localRouteUrl = if (bound) LocalRoutePolicy.binding.url else null
                    HubRuntime.localRouteStatus = when {
                        !bound -> localServer.lastBindError ?: "Local address listener unavailable"
                        result?.passed == true -> "Listening on the Tesla address · phone HTTP check passed"
                        else -> "Phone check failed: ${result?.detail ?: "Unknown"}"
                    }
                }
                Thread.sleep(5000)
            }
        } catch (e: Exception) {
            // Stopping interrupts the old worker. Its delayed failure must never release
            // a newly started tunnel on the same still-bound service instance.
            handler.post {
                if (isCurrent(session)) {
                    HubRuntime.localRouteStatus = "Local route failed: ${e.javaClass.simpleName}: ${e.message.orEmpty().take(200)}"
                    release()
                    stopSelf()
                }
            }
        }
    }

    private fun isCurrent(session: Long): Boolean = active.get() && generation.get() == session

    private fun isCurrent(descriptor: ParcelFileDescriptor): Boolean = synchronized(stateLock) {
        active.get() && tunnel === descriptor
    }

    private fun release() {
        active.set(false)
        generation.incrementAndGet()
        worker?.interrupt()
        synchronized(stateLock) {
            server?.close()
            server = null
            try { tunnel?.close() } catch (_: Exception) { }
            tunnel = null
            HubRuntime.localRouteUrl = null
            HubRuntime.localRouteRunning = false
            HubRuntime.localRouteAutomatic = false
        }
    }

    override fun onRevoke() {
        HubRuntime.localRouteStatus = "Android revoked local VPN permission"
        release()
        stopSelf()
    }

    override fun onDestroy() {
        release()
        if (!HubRuntime.localRouteStatus.startsWith("Local route failed") &&
            !HubRuntime.localRouteStatus.startsWith("Android revoked")) {
            HubRuntime.localRouteStatus = "Stopped"
        }
        super.onDestroy()
    }
}
