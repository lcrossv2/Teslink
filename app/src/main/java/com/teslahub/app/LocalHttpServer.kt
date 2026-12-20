package com.teslahub.app

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class LocalHttpServer(
    private val readAsset: (String) -> ByteArray,
    private val onExternalConnection: (String) -> Unit = { HubRuntime.recordExternalConnection(it) },
    private val onRequestError: (String) -> Unit = { HubRuntime.lastRequestError = it },
    private val onListenerError: (String) -> Unit = { HubRuntime.serverError = it },
    private val socketFactory: () -> ServerSocket = { ServerSocket() },
    private val port: Int = 8765,
    private val allowClient: (Inet4Address, LocalNetwork.Binding) -> Boolean = LocalNetwork::sameSubnet,
    private val onProjectionReport: (JSONObject) -> Unit = {},
    private val hotspotClient: (Inet4Address) -> Boolean = { false },
    private val openProjection: () -> String? = { null }
) {
    private data class Listener(val binding: LocalNetwork.Binding, val socket: ServerSocket)
    private val listeners = mutableMapOf<String, Listener>()
    private val handlers = ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS, ArrayBlockingQueue(16))
    private val clients = ConcurrentHashMap<Socket, Listener>()
    @Volatile private var closed = false
    @Volatile var lastBindError: String? = null
        private set

    @Synchronized fun reconcile(found: List<LocalNetwork.Binding>) {
        if (closed) return
        lastBindError = null
        val bindings = found.associateBy { it.key }
        for (key in listeners.keys.toList()) {
            val existing = listeners.getValue(key)
            if (bindings[key] != existing.binding || existing.socket.isClosed) {
                listeners.remove(key)?.socket?.close()
                clients.forEach { (client, owner) -> if (owner === existing) client.close() }
            }
        }
        for (binding in found) {
            if (binding.key in listeners) continue
            var socket: ServerSocket? = null
            try {
                socket = socketFactory()
                socket.reuseAddress = true
                socket.bind(java.net.InetSocketAddress(binding.address, port), 8)
                val listener = Listener(binding, socket)
                listeners[binding.key] = listener
                thread(name = "TeslaHub-accept-${binding.key}", isDaemon = true) { acceptLoop(listener) }
            } catch (e: Exception) {
                try { socket?.close() } catch (_: Exception) { }
                listeners.remove(binding.key)
                lastBindError = "Could not bind ${binding.key}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    @Synchronized fun boundAddresses(): List<LocalNetwork.Binding> =
        LocalNetwork.preferredOrder(listeners.values.filter { !it.socket.isClosed }.map { it.binding })

    private fun acceptLoop(listener: Listener) {
        val binding = listener.binding
        val serverSocket = listener.socket
        try {
            while (!closed && !serverSocket.isClosed) {
                val client = serverSocket.accept()
                clients[client] = listener
                try {
                    handlers.execute {
                        try { handle(client, binding) }
                        finally { clients.remove(client) }
                    }
                } catch (_: RejectedExecutionException) {
                    clients.remove(client)
                    client.close()
                }
            }
        } catch (e: Exception) {
            if (!closed && !serverSocket.isClosed) {
                onListenerError("Accept failed on ${binding.key}: ${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            }
        } finally {
            try { serverSocket.close() } catch (_: Exception) { }
            synchronized(this) {
                // An old accept thread must never remove a replacement listener.
                if (listeners[binding.key] === listener) listeners.remove(binding.key)
            }
        }
    }

    private fun handle(client: Socket, binding: LocalNetwork.Binding) {
        client.use { socket ->
            try {
                socket.soTimeout = 5000
                val remote = socket.inetAddress as? Inet4Address
                val fromPhone = remote == binding.address
                if (remote != null && !fromPhone) onExternalConnection(remote.hostAddress ?: "Unknown")
                if (remote == null || !allowClient(remote, binding)) {
                    onRequestError("Rejected client ${remote?.hostAddress ?: "non-IPv4"}: not on an allowed local subnet")
                    respond(socket, 403, "text/plain", "Local subnet only".toByteArray())
                    return
                }
                val input = BufferedInputStream(socket.getInputStream())
                val line = readLine(input) ?: return
                val parts = line.split(' ')
                if (parts.size != 3 || parts[2] != "HTTP/1.1" && parts[2] != "HTTP/1.0") {
                    respond(socket, 400, "text/plain", "Bad request".toByteArray())
                    return
                }
                val method = parts[0]
                val path = parts[1].substringBefore('?')
                val headers = mutableMapOf<String, String>()
                var count = 0
                while (true) {
                    val header = readLine(input) ?: return
                    if (header.isEmpty()) break
                    count++
                    if (count > 32) return
                    val colon = header.indexOf(':')
                    if (colon > 0) headers[header.substring(0, colon).lowercase()] = header.substring(colon + 1).trim()
                }
                val host = headers["host"]?.lowercase()?.substringBefore(':')
                if (host != binding.key && host != "teslahub.local") {
                    onRequestError("Rejected Host header")
                    respond(socket, 403, "text/plain", "Invalid host".toByteArray())
                    return
                }
                if (path.startsWith("/api/projection/")) {
                    val browserOrigin = "http://$host:${socket.localPort}"
                    if (!headers["host"].equals("$host:${socket.localPort}", ignoreCase = true)) {
                        respond(socket, 403, "text/plain", ByteArray(0))
                        return
                    }
                    val cookie = headers["cookie"]
                    val address = remote.hostAddress.orEmpty()
                    fun authorized() = ProjectionVideo.access.permits(cookie, address)
                    when {
                        method == "POST" && path == "/api/projection/open" && headers["origin"] == browserOrigin -> {
                            if (!hotspotClient(remote)) {
                                respond(socket, 403, "text/plain", "Connect this browser to the phone’s Personal Hotspot.".toByteArray())
                            } else {
                                val token = ProjectionVideo.access.open(cookie, address)
                                if (token == null) respond(socket, 409, "text/plain",
                                    "Another browser has access. Select Switch browser in Teslink on the phone.".toByteArray())
                                else {
                                    val problem = openProjection()
                                    respond(socket, if (problem == null) 200 else 503, "text/plain", problem.orEmpty().toByteArray(),
                                        cookie = "teslink_viewer=$token; HttpOnly; SameSite=Strict; Path=/api/projection; Max-Age=7200")
                                }
                            }
                        }
                        method == "GET" && path == "/api/projection/session" ->
                            respond(socket, if (authorized()) 200 else 403, "text/plain", ByteArray(0))
                        method == "POST" && path == "/api/projection/report" && authorized() &&
                            headers["origin"] == browserOrigin -> projectionReport(socket, input, headers)
                        method == "GET" && path == "/api/projection/video" && authorized() &&
                            headers["origin"] == browserOrigin -> {
                            val key = ProjectionWebSocket.acceptKey(headers)
                            if (key == null) respond(socket, 400, "text/plain", ByteArray(0))
                            else {
                                val mode = ProjectionWebSocket.Mode.offered(headers["sec-websocket-protocol"])
                                val margin = ProjectionWebSocket.sideMargin(headers["sec-websocket-protocol"])
                                val mediaCard = headers["sec-websocket-protocol"]?.split(',')?.any { it.trim() == "teslink.media" } == true
                                val viewer = ProjectionVideo.attach(mode, margin, mediaCard) { socket.close() }
                                if (viewer == null) respond(socket, 503, "text/plain", ByteArray(0))
                                else ProjectionWebSocket.serve(socket, input, key, ::authorized, viewer)
                            }
                        }
                        else -> respond(socket, 403, "text/plain", ByteArray(0))
                    }
                    return
                }
                if (method == "GET" && path == "/api/health") {
                    respond(socket, 200, "text/plain; charset=utf-8", ServerHealthCheck.BODY.toByteArray(StandardCharsets.UTF_8))
                    return
                }
                if (method == "GET" && path == "/api/state") {
                    respond(socket, 200, "application/json; charset=utf-8", HubRuntime.stateJson(fromPhone).toString().toByteArray(StandardCharsets.UTF_8))
                    return
                }
                if (path == "/api/tv/session/start" || path == "/api/tv/session/check") {
                    val nonce = headers["x-teslink-probe"].orEmpty()
                    if (method != "POST" || headers["origin"] != "http://$host:${socket.localPort}" ||
                        !nonce.matches(Regex("[0-9a-f]{16}"))) {
                        respond(socket, 403, "text/plain", ByteArray(0))
                        return
                    }
                    val name = "teslink_test_$nonce"
                    val start = path.endsWith("/start")
                    val received = headers["cookie"].orEmpty().split(';').any { it.trim() == "$name=1" }
                    respond(socket, 200, "text/plain", (if (start) "started" else received.toString()).toByteArray(),
                        cookie = "$name=1; HttpOnly; SameSite=Strict; Path=/api/tv/session; Max-Age=${if (start) 30 else 0}")
                    return
                }
                if (method == "POST" && (path == "/api/report" || path == "/api/ping")) {
                    val origin = headers["origin"]
                    if (origin != null && origin != "http://${binding.key}:$port" && origin != "http://teslahub.local:$port") {
                        respond(socket, 403, "text/plain", "Invalid origin".toByteArray())
                        return
                    }
                    if (path == "/api/report") {
                        if (headers["content-type"]?.substringBefore(';') != "application/json") {
                            respond(socket, 415, "text/plain", "JSON required".toByteArray())
                            return
                        }
                        val size = headers["content-length"]?.toIntOrNull()
                        if (size == null || size !in 1..8192) {
                            respond(socket, 413, "text/plain", "Invalid report size".toByteArray())
                            return
                        }
                        val body = ByteArray(size)
                        var offset = 0
                        while (offset < size) {
                            val read = input.read(body, offset, size - offset)
                            if (read < 0) return
                            offset += read
                        }
                        HubRuntime.recordBrowser(JSONObject(String(body, StandardCharsets.UTF_8)), fromPhone)
                    } else HubRuntime.pingBrowser(fromPhone)
                    respond(socket, 200, "application/json; charset=utf-8", "{\"ok\":true}".toByteArray())
                    return
                }
                val files = mapOf(
                    "/" to Pair("web/index.html", "text/html; charset=utf-8"),
                    "/index.html" to Pair("web/index.html", "text/html; charset=utf-8"),
                    "/styles.css" to Pair("web/styles.css", "text/css; charset=utf-8"),
                    "/app.js" to Pair("web/app.js", "application/javascript; charset=utf-8"),
                    "/tv-test/shaka-player.compiled.js" to Pair("web/tv-test/shaka-player.compiled.js", "application/javascript"),
                    "/tv-test/avc.mp4" to Pair("web/tv-test/avc.mp4", "video/mp4"),
                    "/tv-test/hevc.mp4" to Pair("web/tv-test/hevc.mp4", "video/mp4"),
                    "/tv-test/vp9.webm" to Pair("web/tv-test/vp9.webm", "video/webm"),
                    "/tv-test/av1.webm" to Pair("web/tv-test/av1.webm", "video/webm"),
                    "/canvas-player.js" to Pair("web/canvas-player.js", "application/javascript; charset=utf-8"),
                    "/avc-worker.mjs" to Pair("web/avc-worker.mjs", "application/javascript; charset=utf-8"),
                    "/h264bsd/h264bsd.mjs" to Pair("web/h264bsd/h264bsd.mjs", "application/javascript; charset=utf-8"),
                    "/h264bsd/h264bsd.wasm" to Pair("web/h264bsd/h264bsd.wasm", "application/wasm"),
                    "/h264bsd/NOTICE" to Pair("web/h264bsd/NOTICE", "text/plain; charset=utf-8"),
                    "/projection-audio.js" to Pair("web/projection-audio.js", "application/javascript; charset=utf-8"),
                    "/projection.js" to Pair("web/projection.js", "application/javascript; charset=utf-8")
                )
                val file = files[path]
                if (method == "GET" && file != null) {
                    respond(socket, 200, file.second, readAsset(file.first), browserHost = host, decoderWorker = path == "/avc-worker.mjs")
                } else respond(socket, 404, "text/plain", "Not found".toByteArray())
            } catch (e: Exception) {
                if (socket.isClosed) return
                try { respond(socket, 500, "text/plain", "Server error".toByteArray()) } catch (_: Exception) { }
                onRequestError("Request error: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun projectionReport(socket: Socket, input: InputStream, headers: Map<String, String>) {
        val size = headers["content-length"]?.toIntOrNull()
        if (size == null || size !in 1..512 || headers["content-type"]?.substringBefore(';') != "application/json") {
            respond(socket, 400, "text/plain", ByteArray(0))
            return
        }
        val body = ByteArray(size)
        DataInputStream(input).readFully(body)
        val report = try { JSONObject(String(body, StandardCharsets.UTF_8)) }
            catch (_: org.json.JSONException) {
                respond(socket, 400, "text/plain", ByteArray(0))
                return
            }
        onProjectionReport(report)
        respond(socket, 200, "text/plain", ByteArray(0))
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = java.io.ByteArrayOutputStream()
        while (bytes.size() < 8192) {
            val b = input.read()
            if (b < 0) return null
            if (b == 10) return bytes.toString("ISO-8859-1").trimEnd('\r')
            bytes.write(b)
        }
        return null
    }

    private fun respond(socket: Socket, code: Int, contentType: String, body: ByteArray,
        cookie: String? = null, browserHost: String? = null, decoderWorker: Boolean = false) {
        val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"; 413 -> "Payload Too Large"; 415 -> "Unsupported Media Type"; 503 -> "Service Unavailable"; else -> "Internal Server Error" }
        val setCookie = cookie?.let { "Set-Cookie: $it\r\n" }.orEmpty()
        val wsSource = browserHost?.let { " ws://$it:${socket.localPort}" }.orEmpty()
        val wasm = if (decoderWorker) " 'wasm-unsafe-eval'" else ""
        val demos = "https://storage.googleapis.com/shaka-demo-assets/ https://*.c3voc.de https://stream3.camara.gov.br/tv1/"
        val media = if (contentType.startsWith("text/html")) " $demos https://developer.mozilla.org/shared-assets/videos/" else ""
        val tests = if (media.isEmpty()) "" else " $demos https://proxy.uat.widevine.com/proxy https://streaming.media.ccc.de/streams/v2.json"
        val headers = "HTTP/1.1 $code $reason\r\nContent-Type: $contentType\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'self'; script-src 'self'$wasm; style-src 'self'; connect-src 'self'$wsSource$tests; media-src 'self' blob:$media; object-src 'none'; base-uri 'none'; frame-ancestors 'none'\r\n${setCookie}Connection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(headers.toByteArray(StandardCharsets.US_ASCII))
            write(body)
            flush()
        }
    }

    @Synchronized fun close() {
        closed = true
        listeners.values.forEach { try { it.socket.close() } catch (_: Exception) { } }
        listeners.clear()
        clients.keys.forEach { try { it.close() } catch (_: Exception) { } }
        clients.clear()
        handlers.shutdownNow()
        try { handlers.awaitTermination(1, TimeUnit.SECONDS) } catch (_: InterruptedException) { }
    }
}
