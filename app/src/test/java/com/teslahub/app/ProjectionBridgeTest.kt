package com.teslahub.app

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class ProjectionBridgeTest {
    private val config = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0xe0.toByte(), 0x1f,
        0, 0, 1, 0x68, 0x22)
    private val idr = byteArrayOf(0, 0, 1, 0x65, 0x11)
    private val predicted = byteArrayOf(0, 0, 0, 1, 0x41, 0x22)

    @Test fun fmp4KeepsMicrosecondTimingAndOriginalNalPayload() {
        val muxer = AvcFragmentMuxer()
        assertTrue(muxer.accept(config, -1, 1280, 720).isEmpty())
        assertTrue(muxer.accept(predicted, 2_000_000, 1280, 720).isEmpty())
        val init = muxer.accept(idr, 2_030_000, 1280, 720).single() as AvcFragmentMuxer.Segment.Init
        assertEquals("video/mp4; codecs=\"avc1.42E01F\"", init.mime)
        assertEquals(1280, init.width)
        assertTrue(String(init.bytes, Charsets.ISO_8859_1).contains("avcC"))
        val keyframe = muxer.accept(predicted, 2_062_000, 1280, 720).single() as AvcFragmentMuxer.Segment.Media
        val delta = muxer.accept(predicted, 2_096_000, 1280, 720).single() as AvcFragmentMuxer.Segment.Media
        assertEquals(0L, keyframe.keyframeTimeUs)
        assertNull(delta.keyframeTimeUs)
        val first = keyframe.bytes
        val second = delta.bytes
        val firstText = String(first, Charsets.ISO_8859_1)
        val secondText = String(second, Charsets.ISO_8859_1)
        assertEquals(0L, ByteBuffer.wrap(first).getLong(firstText.indexOf("tfdt") + 8))
        assertEquals(32_000L, ByteBuffer.wrap(second).getLong(secondText.indexOf("tfdt") + 8))
        assertEquals(34_000, ByteBuffer.wrap(second).getInt(secondText.indexOf("trun") + 16))
        assertArrayEquals(byteArrayOf(0, 0, 0, 2, 0x65, 0x11), first.takeLast(6).toByteArray())
    }

    @Test fun discontinuousSourceWaitsForAnotherIdr() {
        val muxer = AvcFragmentMuxer()
        muxer.accept(config, -1, 1280, 720)
        assertTrue(muxer.accept(idr, 100, 1280, 720).single() is AvcFragmentMuxer.Segment.Init)
        assertTrue(muxer.accept(predicted, 100, 1280, 720).isEmpty())
        assertTrue(muxer.accept(predicted, 33_300, 1280, 720).isEmpty())
        assertTrue(muxer.accept(idr, 66_600, 1280, 720).single() is AvcFragmentMuxer.Segment.Init)
    }

    @Test fun oneBrowserCanOpenAndRenewWithoutStealingAnActiveSession() {
        var now = 1_000L
        val access = ProjectionAccess { now }
        val token = checkNotNull(access.open(null, "client"))
        val cookie = "other=value; teslink_viewer=$token"
        assertTrue(access.permits(cookie, "client"))
        assertNull(access.open(null, "different"))
        assertNull(access.open(null, "client"))
        assertNull(access.open(cookie, "different"))
        now += 7_000_000L
        assertEquals(token, access.open(cookie, "client"))
        now += 300_000L
        assertTrue(access.permits(cookie, "client"))
        now += 7_200_000L
        assertFalse(access.permits(cookie, "client"))
        assertNotNull(access.open(null, "different"))
    }

    @Test fun switchingBrowsersRevokesTheOldCookie() {
        val access = ProjectionAccess { 0L }
        val old = access.open(null, "first")
        access.forget()
        assertFalse(access.permits("teslink_viewer=$old", "first"))
        assertNotNull(access.open(null, "second"))
    }

    @Test fun websocketRequiresVersionThirteenAValidKeyAndUpgradeHeaders() {
        val headers = mapOf("upgrade" to "websocket", "connection" to "keep-alive, Upgrade",
            "sec-websocket-version" to "13", "sec-websocket-key" to "dGhlIHNhbXBsZSBub25jZQ==")
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", ProjectionWebSocket.acceptKey(headers))
        assertNull(ProjectionWebSocket.acceptKey(headers - "connection"))
        assertNull(ProjectionWebSocket.acceptKey(headers + ("sec-websocket-version" to "12")))
        assertNull(ProjectionWebSocket.acceptKey(headers + ("sec-websocket-key" to "x")))
    }

    @Test fun compactViewportAcceptsOnlyBoundedPixelAlignedInsets() {
        val protocol = "teslink.frames.v1"
        assertEquals(256, ProjectionWebSocket.sideMargin("$protocol, teslink.compact.256"))
        for (invalid in listOf("-4", "1", "324", "x.128")) {
            assertEquals(0, ProjectionWebSocket.sideMargin("$protocol, teslink.compact.$invalid"))
        }
        assertEquals(0, ProjectionWebSocket.sideMargin(protocol))
    }

    @Test fun androidAutoTouchCoordinatesStartAtTheVisibleContentsOrigin() {
        val compact = ReceiverBridge.Insets(176, 0)
        assertEquals(336, compact.touchX(512, 1280)) // Waze icon in the 773 × 601 Tesla viewport.
        assertEquals(669, compact.touchY(669, 720))
        assertEquals(0, compact.touchX(175, 1280))
        assertEquals(927, compact.touchX(1104, 1280))
        val stacked = ReceiverBridge.Insets(256, 120)
        assertEquals(240, stacked.touchY(360, 720))
        assertEquals(479, stacked.touchY(600, 720))
        assertEquals(512, ReceiverBridge.Insets().touchX(512, 1280))
        assertEquals(669, ReceiverBridge.Insets().touchY(669, 720))
    }
}
