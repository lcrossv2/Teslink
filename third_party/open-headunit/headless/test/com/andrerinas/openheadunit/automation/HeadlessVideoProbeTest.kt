package com.andrerinas.openheadunit.automation

import org.junit.Assert.*
import org.junit.Test

class HeadlessVideoProbeTest {
    @Test fun parameterSetsCountAsUnitsButOnlyPictureUnitsCountAsFrames() {
        val probe = HeadlessVideoProbe()
        probe.record(byteArrayOf(0, 0, 0, 1, 0x67, 11, 0, 0, 1, 0x68, 22), 0, 11, 50, false, false)
        assertTrue(probe.snapshot().hasSps)
        assertTrue(probe.snapshot().hasPps)
        assertEquals(1L, probe.snapshot().units)
        assertEquals(0L, probe.snapshot().frames)
        assertEquals(-1L, probe.snapshot().lastFrameMillis)
    }

    @Test fun countsTheAccessUnitOnceAndTracksLockAndDisplayState() {
        val probe = HeadlessVideoProbe()
        val payload = byteArrayOf(99, 0, 0, 1, 0x65, 99, 0, 0, 0, 1, 0x65, 12)
        probe.record(payload, 1, payload.size - 1, 100, true, true)
        probe.record(byteArrayOf(0, 0, 1, 0x41, 55), 0, 5, 200, true, false)
        val evidence = probe.snapshot()
        assertEquals(2L, evidence.frames)
        assertEquals(1L, evidence.keyframes)
        assertEquals(2L, evidence.lockedFrames)
        assertEquals(1L, evidence.displayOffFrames)
        assertEquals(1L, evidence.lockedDisplayOffFrames)
        assertEquals(200L, evidence.lastFrameMillis)
    }

    @Test fun ignoresBytesOutsideTheAssemblerPayload() {
        val probe = HeadlessVideoProbe()
        val payload = byteArrayOf(0, 0, 1, 0x65, 99, 0, 0, 1)
        probe.record(payload, 4, 4, 5, false, false)
        probe.record(payload, 4, 20, 5, false, false)
        assertEquals(0L, probe.snapshot().units)
        assertEquals(0L, probe.snapshot().frames)
    }
}
