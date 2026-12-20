// SPDX-License-Identifier: AGPL-3.0-or-later
package com.andrerinas.openheadunit.automation

import android.os.ParcelFileDescriptor
import com.teslahub.app.ReceiverBridge
import java.io.Closeable
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal class EncodedVideoWriter(val id: Int, private val pipe: ParcelFileDescriptor) : Closeable {
    private data class Unit(val timestamp: Long, val width: Int, val height: Int, val bytes: ByteArray)
    private val queue = ArrayBlockingQueue<Unit>(16)
    private val closed = AtomicBoolean()
    private val worker = thread(name = "Teslink encoded stream", isDaemon = true) {
        try {
            DataOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(pipe).buffered()).use { stream ->
                while (!closed.get()) {
                    val unit = queue.take()
                    stream.writeLong(unit.timestamp)
                    stream.writeShort(unit.width)
                    stream.writeShort(unit.height)
                    stream.writeInt(unit.bytes.size)
                    stream.write(unit.bytes)
                    stream.flush()
                }
            }
        } catch (_: IOException) { }
        catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        finally {
            closed.set(true)
            queue.clear()
        }
    }

    fun offer(data: ByteArray, offset: Int, size: Int, timestamp: Long, width: Int, height: Int) {
        if (closed.get()) return
        if (width == 0 && queue.remainingCapacity() <= 6) return
        if (size !in 1..ReceiverBridge.MAX_ACCESS_UNIT || queue.remainingCapacity() == 0 ||
            !queue.offer(Unit(timestamp, width, height, data.copyOfRange(offset, offset + size)))) close()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        worker.interrupt()
        try { pipe.close() } catch (_: IOException) { }
        queue.clear()
    }
}
