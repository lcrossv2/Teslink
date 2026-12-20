package com.teslahub.app

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.DataInputStream

class VehiclePaintTest {
    @Test fun missingOrUnrecognisedPreferenceUsesStealthGrey() {
        assertEquals(VehiclePaint.STEALTH_GREY, VehiclePaint.fromKey(null))
        assertEquals(VehiclePaint.STEALTH_GREY, VehiclePaint.fromKey(""))
        assertEquals(VehiclePaint.STEALTH_GREY, VehiclePaint.fromKey("old_unknown_paint"))
    }

    @Test fun allSixSavedKeysRoundTripWithoutUsingDisplayName() {
        val paints = VehiclePaint.entries
        assertEquals(6, paints.size)
        assertEquals(6, paints.map { it.key }.toSet().size)
        for (paint in paints) {
            assertEquals(paint, VehiclePaint.fromKey(paint.key))
            assertEquals("vehicles/${paint.key}.jpg", paint.asset)
        }
    }

    @Test fun bundledRendersHaveJpegHeadersAndSameSize() {
        val assetRoot = File("src/main/assets")
        assertTrue("Vehicle image directory missing", assetRoot.isDirectory)
        val dimensions = VehiclePaint.entries.map { paint ->
            val file = File(assetRoot, paint.asset)
            assertTrue("Missing ${paint.asset}", file.isFile)
            assertTrue("Unexpectedly large image: ${file.length()}", file.length() in 1..150_000)
            jpegDimensions(file)
        }.toSet()
        assertEquals(1, dimensions.size)
        assertTrue(dimensions.single().first >= 600)
    }
    private fun jpegDimensions(file: File): Pair<Int, Int> {
        DataInputStream(file.inputStream().buffered()).use { input ->
            assertEquals(0xFFD8, input.readUnsignedShort())
            while (true) {
                assertEquals(0xFF, input.readUnsignedByte())
                var marker = input.readUnsignedByte()
                while (marker == 0xFF) marker = input.readUnsignedByte()
                val length = input.readUnsignedShort()
                if (marker in listOf(0xC0, 0xC1, 0xC2)) {
                    input.readUnsignedByte()
                    val height = input.readUnsignedShort()
                    val width = input.readUnsignedShort()
                    return width to height
                }
                check(marker != 0xDA && length >= 2) { "JPEG dimensions missing" }
                input.skipBytes(length - 2)
            }
        }
    }
}
