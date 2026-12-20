package com.teslahub.app

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread

/** RFC 6455 upgrade and bounded client messages for the local projection endpoint. */
internal object ProjectionWebSocket {
    // Per-side padding inside the 1280x720 transport. Android Auto lays out its UI in the center.
    fun sideMargin(header: String?): Int = header?.split(',')?.map { it.trim() }
        ?.firstOrNull { it.startsWith("teslink.compact.") || it.startsWith("teslink.margin.") }
        ?.removePrefix("teslink.compact.")?.removePrefix("teslink.margin.")?.toIntOrNull()
        ?.takeIf { it in 0..320 && it % 4 == 0 } ?: 0
    enum class Mode(val protocol: String?) {
        LEGACY(null), CANVAS("teslink.frames.v1"), MP4("teslink.mp4.v1");

        companion object {
            fun offered(header: String?) = header?.split(',')?.firstNotNullOfOrNull { offer ->
                entries.firstOrNull { it.protocol == offer.trim() }
            } ?: LEGACY
        }
    }
    fun acceptKey(headers: Map<String, String>): String? {
        if (!headers["upgrade"].equals("websocket", ignoreCase = true) ||
            headers["connection"]?.split(',')?.none { it.trim().equals("upgrade", ignoreCase = true) } != false ||
            headers["sec-websocket-version"] != "13") return null
        val key = headers["sec-websocket-key"] ?: return null
        if (key.length != 24) return null
        try {
            if (Base64.getDecoder().decode(key).size != 16) return null
        } catch (_: IllegalArgumentException) { return null }
        val challenge = (key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII)
        return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(challenge))
    }

    fun serve(socket: Socket, input: InputStream, acceptKey: String, authorized: () -> Boolean,
        viewer: ProjectionVideo.Viewer) {
        viewer.use {
            socket.soTimeout = 12_000
            socket.tcpNoDelay = true
            val output = DataOutputStream(socket.getOutputStream().buffered())
            output.writeBytes("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $acceptKey\r\n")
            viewer.mode.protocol?.let { output.writeBytes("Sec-WebSocket-Protocol: $it\r\n") }
            output.writeBytes("\r\n")
            output.flush()
            thread(name = "Teslink browser input", isDaemon = true) { readInput(DataInputStream(input), viewer, authorized) }
            var lastPing = System.nanoTime()
            var lastMargin = 0
            var lastMedia = ""
            while (!viewer.isClosed && authorized()) {
                val segment = viewer.next()
                if (!authorized()) break
                val margin = viewer.appliedMargin
                if (viewer.mode != Mode.LEGACY && margin != lastMargin) {
                    frame(output, 1, "margin $margin".toByteArray())
                    lastMargin = margin
                }
                val media = viewer.media
                if (viewer.mode != Mode.LEGACY && margin > 0 && media != lastMedia) {
                    frame(output, 1, "media $media".toByteArray())
                    lastMedia = media
                }
                val now = System.nanoTime()
                if (now - lastPing >= 4_000_000_000L) {
                    frame(output, 9, ByteArray(0))
                    lastPing = now
                }
                when (segment) {
                    null -> Unit
                    is AvcFragmentMuxer.Segment.Init -> {
                        frame(output, 1, "${segment.width} ${segment.height} ${segment.mime}".toByteArray())
                        frame(output, 2, segment.bytes)
                    }
                    is AvcFragmentMuxer.Segment.Media -> {
                        if (viewer.mode != Mode.CANVAS) segment.keyframeTimeUs?.let { frame(output, 1, "idr $it".toByteArray()) }
                        frame(output, 2, segment.bytes)
                    }
                    is AvcFragmentMuxer.Segment.Audio -> frame(output, 2, segment.bytes)
                }
            }
        }
    }

    private fun frame(output: DataOutputStream, opcode: Int, payload: ByteArray) {
        output.writeByte(0x80 or opcode)
        when {
            payload.size < 126 -> output.writeByte(payload.size)
            payload.size <= 0xffff -> { output.writeByte(126); output.writeShort(payload.size) }
            else -> { output.writeByte(127); output.writeLong(payload.size.toLong()) }
        }
        output.write(payload)
        output.flush()
    }

    private fun readInput(input: DataInputStream, viewer: ProjectionVideo.Viewer, authorized: () -> Boolean) {
        var pressed = false
        var x = 0
        var y = 0
        var window = System.nanoTime()
        var count = 0
        var lastMediaKey = window - 200_000_000L
        try {
            while (!viewer.isClosed) {
                val first = input.readUnsignedByte()
                val lengthByte = input.readUnsignedByte()
                val opcode = first and 15
                if (first and 0xf0 != 0x80 || lengthByte and 0x80 == 0 || opcode !in setOf(2, 8, 10)) break
                val length = lengthByte and 0x7f
                if (length > 125 || opcode == 2 && length != 5 && length != 2) break
                val mask = ByteArray(4)
                input.readFully(mask)
                val data = ByteArray(length)
                input.readFully(data)
                if (opcode == 8) break
                if (opcode != 2) continue
                if (!authorized()) break
                val now = System.nanoTime()
                if (now - window >= 1_000_000_000L) { count = 0; window = now }
                if (++count > 120) break
                for (i in data.indices) data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
                val action = data[0].toInt()
                if (length == 2) {
                    val button = data[1].toInt()
                    if (action == 4 && viewer.appliedMargin > 0 && button in 0..2 && now - lastMediaKey >= 200_000_000L) {
                        lastMediaKey = now
                        TeslaReceiverClient.sendMediaKey(viewer.id, button)
                    }
                    continue
                }
                if (action !in 0..3 || action == 0 && pressed || action != 0 && !pressed) continue
                pressed = action == 0 || action == 2
                x = ((data[1].toInt() and 255) shl 8) or (data[2].toInt() and 255)
                y = ((data[3].toInt() and 255) shl 8) or (data[4].toInt() and 255)
                TeslaReceiverClient.sendTouch(viewer.id, action, x, y)
            }
        } catch (_: IOException) { }
        finally {
            if (pressed) TeslaReceiverClient.sendTouch(viewer.id, 3, x, y)
            viewer.close()
        }
    }
}
