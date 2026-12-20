// SPDX-License-Identifier: AGPL-3.0-or-later
package com.andrerinas.openheadunit.automation

/** Counts encoded picture units and Annex B parameter sets without retaining their contents. */
internal class HeadlessVideoProbe {
    data class Snapshot(
        val units: Long, val frames: Long, val keyframes: Long, val hasSps: Boolean, val hasPps: Boolean,
        val lastFrameMillis: Long, val lockedFrames: Long, val displayOffFrames: Long, val lockedDisplayOffFrames: Long
    )

    private var units = 0L
    private var frames = 0L
    private var keyframes = 0L
    private var hasSps = false
    private var hasPps = false
    private var lastFrameMillis = -1L
    private var lockedFrames = 0L
    private var displayOffFrames = 0L
    private var lockedDisplayOffFrames = 0L

    @Synchronized
    fun record(data: ByteArray, offset: Int, size: Int, now: Long, locked: Boolean, displayOff: Boolean) {
        if (offset < 0 || size < 4 || offset > data.size - size) return
        val end = offset + size
        var cursor = offset
        var found = false
        var hasPicture = false
        var hasIdr = false
        while (cursor + 3 < end) {
            if (data[cursor] == 0.toByte() && data[cursor + 1] == 0.toByte() && data[cursor + 2] == 1.toByte()) {
                found = true
                when (data[cursor + 3].toInt() and 0x1f) {
                    1, 2 -> hasPicture = true
                    5 -> { hasPicture = true; hasIdr = true }
                    7 -> hasSps = true
                    8 -> hasPps = true
                }
                cursor += 4
            } else cursor++
        }
        if (found) units++
        if (hasPicture) {
            frames++
            if (hasIdr) keyframes++
            if (locked) lockedFrames++
            if (displayOff) displayOffFrames++
            if (locked && displayOff) lockedDisplayOffFrames++
            lastFrameMillis = now
        }
    }

    @Synchronized
    fun snapshot() = Snapshot(units, frames, keyframes, hasSps, hasPps, lastFrameMillis, lockedFrames, displayOffFrames, lockedDisplayOffFrames)
}
