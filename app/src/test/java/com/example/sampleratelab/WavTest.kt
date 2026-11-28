package com.example.sampleratelab

import com.example.sampleratelab.core.Wav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * اعتبارسنجی نوشتن/خواندن و تشخیص هدر خراب WAV (بخش ۱۷).
 */
class WavTest {

    private fun sineBytes(frames: Int, rate: Int = 48000): ByteArray {
        val bb = java.nio.ByteBuffer.allocate(frames * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val v = (Math.sin(2 * Math.PI * 440.0 * i / rate) * 12000).toInt()
            bb.putShort(v.toShort())
        }
        return bb.array()
    }

    @Test
    fun `header fields at standard offsets`() {
        val h = Wav.buildHeader(48000, 1, 16, 96000)
        assertEquals(44, h.size)
        assertEquals("RIFF", String(h, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(h, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(h, 12, 4, Charsets.US_ASCII))
        // sample rate در آفست 24
        val rate = (h[24].toInt() and 0xFF) or ((h[25].toInt() and 0xFF) shl 8) or
            ((h[26].toInt() and 0xFF) shl 16) or ((h[27].toInt() and 0xFF) shl 24)
        assertEquals(48000, rate)
        // blockAlign = 2، bits = 16
        assertEquals(2, (h[32].toInt() and 0xFF) or ((h[33].toInt() and 0xFF) shl 8))
        assertEquals(16, (h[34].toInt() and 0xFF) or ((h[35].toInt() and 0xFF) shl 8))
        assertEquals("data", String(h, 36, 4, Charsets.US_ASCII))
    }

    @Test
    fun `write and read roundtrip`() {
        val f = File.createTempFile("test", ".wav")
        try {
            Wav.write(f, sineBytes(48000), 48000)
            val info = Wav.read(f)
            assertTrue(info.isRiffWave)
            assertEquals("PCM", info.formatName)
            assertEquals(1, info.channels)
            assertEquals(48000, info.sampleRate)
            assertEquals(96000, info.byteRate)
            assertEquals(2, info.blockAlign)
            assertEquals(16, info.bitsPerSample)
            assertEquals(96000, info.dataChunkSize)
            assertEquals(96000, info.actualDataBytes)
            assertEquals(48000L, info.frames)
            assertEquals(1.0, info.durationSeconds, 1e-12)
            assertTrue(info.issues.isEmpty())
        } finally { f.delete() }
    }

    @Test
    fun `truncated file detected and frames computed from actual data`() {
        val f = File.createTempFile("trunc", ".wav")
        try {
            Wav.write(f, sineBytes(48000), 48000)
            val full = f.readBytes()
            f.writeBytes(full.copyOf(1000))
            val info = Wav.read(f)
            assertTrue(info.issues.any { it.contains("بزرگ‌تر") || it.contains("ناقص") || it.contains("محتوای واقعی") })
            // 1000 - 44 = 956 بایت واقعی → 478 فریم
            assertEquals(478L, info.frames)
            assertEquals(478.0 / 48000.0, info.durationSeconds, 1e-12)
        } finally { f.delete() }
    }

    @Test
    fun `non riff file rejected`() {
        val info = Wav.parse("NOTRIFF-xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx".toByteArray())
        assertFalse(info.isRiffWave)
        assertTrue(info.issues.isNotEmpty())
    }

    @Test
    fun `byteRate mismatch detected`() {
        val h = Wav.buildHeader(48000, 1, 16, 100)
        // خراب کردن ByteRate در آفست 28
        h[28] = 0x39; h[29] = 0x30 // 12345 little endian
        val bytes = h + ByteArray(100)
        val info = Wav.parse(bytes)
        assertTrue(info.issues.any { it.contains("ByteRate") })
    }

    @Test
    fun `data size mismatch detected`() {
        val h = Wav.buildHeader(48000, 1, 16, 200) // هدر می‌گوید 200 بایت
        val bytes = h + ByteArray(100)             // اما فقط 100 بایت هست
        val info = Wav.parse(bytes)
        assertTrue(info.issues.any { it.contains("بزرگ‌تر") || it.contains("محتوای واقعی") })
        assertEquals(100, info.actualDataBytes)
        assertEquals(50L, info.frames)
    }

    @Test
    fun `odd data size tolerated with padding`() {
        // اندازه فرد data → پیمایش chunk باید pad حساب کند
        val h = Wav.buildHeader(8000, 1, 16, 5)
        val bytes = h + byteArrayOf(1, 2, 3, 4, 5, 0)
        val info = Wav.parse(bytes)
        assertTrue(info.isRiffWave)
        assertEquals(2L, info.frames) // 5 بایت / blockAlign 2 → 2 فریم
    }

    @Test
    fun `duration math for several rates`() {
        for (rate in intArrayOf(8000, 11025, 22050, 44100, 48000)) {
            val f = File.createTempFile("d$rate", ".wav")
            try {
                Wav.write(f, sineBytes(rate), rate) // یک ثانیه
                val info = Wav.read(f)
                assertEquals(1.0, info.durationSeconds, 1e-9)
                assertEquals(rate.toLong(), info.frames)
            } finally { f.delete() }
        }
    }
}
