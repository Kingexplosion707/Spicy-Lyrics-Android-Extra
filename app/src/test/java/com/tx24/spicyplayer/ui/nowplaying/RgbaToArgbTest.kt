package com.tx24.spicyplayer.ui.nowplaying

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RgbaToArgbTest {
    @Test fun readsTheVideosRgbaBytesAsOpaqueArgb() {
        // Two pixels as glReadPixels leaves them: R G B A, then R G B A; and a spare byte after.
        val bytes = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0xF0.toByte(), 0x80.toByte(), 0x01, 0x00, 0x7F)
        for (order in listOf(ByteOrder.nativeOrder(), ByteOrder.BIG_ENDIAN)) {
            val buffer = ByteBuffer.allocateDirect(bytes.size).order(order)
            buffer.put(bytes)
            val pixels = IntArray(2)
            rgbaToArgb(buffer, pixels)
            assertArrayEquals(intArrayOf(0xFF112233.toInt(), 0xFFF08001.toInt()), pixels)
        }
    }
}
