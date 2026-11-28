package com.example.sampleratelab

import com.example.sampleratelab.core.TimestampAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اعتبارسنجی تحلیل‌گر AudioTimestamp با داده‌های ساختگی معلوم (بخش ۱۷).
 */
class TimestampAnalyzerTest {

    private fun perfectPairs(rate: Double = 48000.0, count: Int = 11, stepMs: Long = 100): List<Pair<Long, Long>> {
        val out = mutableListOf<Pair<Long, Long>>()
        val base = 1_000_000_000L // مبدأ واقع‌نمایانه (CLOCK_MONOTONIC هرگز 0 نیست)
        for (i in 0 until count) {
            val tNs = base + i * stepMs * 1_000_000L
            out.add(tNs to Math.round(rate * i * stepMs / 1000.0).toLong())
        }
        return out
    }

    @Test
    fun `perfect pairs accepted and regression exact`() {
        val r = TimestampAnalyzer.analyze(perfectPairs())
        assertEquals(11, r.acceptedCount)
        assertEquals(0, r.rejectedCount)
        val slope = r.regression!!.slope
        assertTrue("slope=$slope", Math.abs(slope - 48000.0) < 1e-3)
        assertTrue(Math.abs(r.endpointFs - 48000.0) < 1e-3)
        assertTrue(r.monotonic)
    }

    @Test
    fun `duplicate timestamps rejected with note`() {
        val pairs = perfectPairs().toMutableList()
        pairs.add(3, pairs[3]) // تکرار کامل
        val r = TimestampAnalyzer.analyze(pairs)
        assertEquals(11, r.acceptedCount)
        assertTrue(r.rejectedCount >= 1)
        assertTrue(r.rejectionNotes.any { it.contains("تکراری") })
    }

    @Test
    fun `backward frame rejected and monotonic false`() {
        val pairs = perfectPairs().toMutableList()
        // فریم پنجم باید کمتر از فریم چهارم شود (19200) تا عقب‌گرد رخ دهد
        pairs[5] = (pairs[5].first) to (pairs[4].second - 500)
        val r = TimestampAnalyzer.analyze(pairs)
        assertFalse(r.monotonic)
        assertTrue(r.rejectionNotes.any { it.contains("عقب‌گرد فریم") })
    }

    @Test
    fun `implausible jump rejected when guard enabled`() {
        val pairs = perfectPairs().toMutableList()
        // پرش دو برابری فریم در یک گام → نرخ لحظه‌ای ۹۶۰۰۰
        pairs[6] = (pairs[6].first) to (pairs[5].second + (pairs[6].second - pairs[5].second) * 2)
        val r = TimestampAnalyzer.analyze(pairs, TimestampAnalyzer.Config(declaredRateForGuard = 48000))
        assertTrue(r.rejectionNotes.any { it.contains("پرش") })
        val slope = r.regression!!.slope
        assertTrue("slope=$slope", Math.abs(slope - 48000.0) < 5.0)
    }

    @Test
    fun `too-close samples rejected by min interval`() {
        val pairs = perfectPairs(stepMs = 50) // 50ms < 80ms حد مجاز
        val r = TimestampAnalyzer.analyze(pairs)
        assertTrue(r.acceptedCount < pairs.size)
        assertTrue(r.rejectionNotes.any { it.contains("فاصله") || it.contains("حد مجاز") })
    }

    @Test
    fun `fewer than 3 points yields no regression but endpoint ok`() {
        val r = TimestampAnalyzer.analyze(perfectPairs(count = 2))
        assertEquals(2, r.acceptedCount)
        assertEquals(null, r.regression)
        assertTrue(!r.endpointFs.isNaN())
    }

    @Test
    fun `time normalization keeps regression accurate`() {
        // جفت‌ها با زمان بزرگ مطلق (شبیه CLOCK_MONOTONIC واقعی)
        val t0 = 123_456_000_000_000L
        val pairs = perfectPairs().map { (t, f) -> (t + t0) to f }
        val r = TimestampAnalyzer.analyze(pairs)
        assertTrue(Math.abs(r.regression!!.slope - 48000.0) < 1e-3)
    }

    @Test
    fun `zero timestamp is rejected as invalid`() {
        val pairs = perfectPairs().toMutableList()
        pairs[0] = 0L to 0L
        val r = TimestampAnalyzer.analyze(pairs)
        assertTrue(r.rejectionNotes.any { it.contains("زمان نامعتبر") })
    }
}
