package com.example.sampleratelab

import com.example.sampleratelab.core.SampleRateMath
import com.example.sampleratelab.core.Statistics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * اعتبارسنجی محاسبات ریاضی و آماری با داده‌های معلوم (بخش ۱۷ مأموریت).
 */
class MathTest {

    @Test
    fun `regression recovers exact rate on perfect synthetic data`() {
        // ۴۸۰۰۰ فریم بر ثانیه کامل بدون نویز
        val n = 11
        val t = DoubleArray(n) { it * 0.1 }
        val f = DoubleArray(n) { 48000.0 * it * 0.1 }
        val r = SampleRateMath.linearRegression(t, f)!!
        assertEquals(48000.0, r.slope, 1e-6)
        assertEquals(1.0, r.r2, 1e-12)
        assertEquals(n, r.n)
    }

    @Test
    fun `regression stays accurate with jitter`() {
        val seed = java.util.Random(42)
        val n = 25
        val t = DoubleArray(n) { it * 0.1 }
        val f = DoubleArray(n) { 48000.0 * it * 0.1 + (seed.nextDouble() - 0.5) * 10.0 }
        val r = SampleRateMath.linearRegression(t, f)!!
        assertTrue("slope=${r.slope}", abs(r.slope - 48000.0) < 48000.0 * 0.0005)
        assertTrue(r.r2 > 0.999)
    }

    @Test
    fun `regression rejects insufficient or degenerate input`() {
        assertEquals(null, SampleRateMath.linearRegression(doubleArrayOf(0.0), doubleArrayOf(1.0)))
        assertEquals(null, SampleRateMath.linearRegression(doubleArrayOf(1.0, 1.0), doubleArrayOf(1.0, 2.0)))
    }

    @Test
    fun `endpoint rate known values`() {
        // 48000 فریم در 1e9 نانوثانیه
        assertEquals(48000.0, SampleRateMath.endpointRate(0, 0, 48000, 1_000_000_000), 1e-6)
        assertEquals(0.0, SampleRateMath.endpointRate(500, 1e9.toLong(), 500, 3e9.toLong()), 1e-9)
        // زمان عقب‌گرد → NaN
        assertTrue(SampleRateMath.endpointRate(0, 1e9.toLong(), 10, 0).isNaN())
    }

    @Test
    fun `deviation and relative difference`() {
        assertEquals(0.5, SampleRateMath.deviationPercent(48240.0, 48000.0), 1e-9)
        assertEquals(-0.5, SampleRateMath.deviationPercent(47760.0, 48000.0), 1e-9)
        val rd = SampleRateMath.relativeDifferencePct(48000.0, 48048.0)
        assertEquals(100.0 * 48.0 / 48024.0, rd, 1e-9)
        assertTrue(SampleRateMath.deviationPercent(1.0, 0.0).isNaN())
    }

    @Test
    fun `statistics on known dataset`() {
        // داده: 48000, 48010, 47990, 48005, 47995 — مقادیر با محاسبه دستی بررسی شده
        val vals = listOf(48000.0, 48010.0, 47990.0, 48005.0, 47995.0)
        val s = Statistics.summarize(vals, 48000.0, 48000.0)!!
        assertEquals(5, s.count)
        assertEquals(48000.0, s.mean, 1e-9)
        assertEquals(48000.0, s.median, 1e-9)
        assertEquals(47990.0, s.min, 1e-9)
        assertEquals(48010.0, s.max, 1e-9)
        assertEquals(20.0, s.range, 1e-9)
        // انحراف معیار نمونه‌ای: sqrt(250/4)
        assertEquals(kotlin.math.sqrt(62.5), s.std, 1e-12)
        assertEquals(100.0 * kotlin.math.sqrt(62.5) / 48000.0, s.cvPct, 1e-12)
        // CI با t(4)=2.776
        val half = 2.776 * kotlin.math.sqrt(62.5) / kotlin.math.sqrt(5.0)
        assertEquals(48000.0 - half, s.ci95Low, 1e-9)
        assertEquals(48000.0 + half, s.ci95High, 1e-9)
        assertEquals(0.0, s.devFromRequestedPct, 1e-12)
        assertEquals(0.0, s.devFromDeclaredPct, 1e-12)
    }

    @Test
    fun `statistics handles odd median and n1`() {
        assertEquals(3.0, Statistics.median(listOf(1.0, 3.0, 5.0)), 1e-12)
        assertEquals(2.5, Statistics.median(listOf(1.0, 2.0, 3.0, 4.0)), 1e-12)
        val one = Statistics.summarize(listOf(44100.0))!!
        assertEquals(44100.0, one.mean, 1e-9)
        assertEquals(0.0, one.std, 1e-12)
        assertTrue(Statistics.summarize(emptyList()) == null)
    }

    @Test
    fun `t quantile table`() {
        assertTrue(Statistics.tQuantile975(0).isNaN())
        assertEquals(12.706, Statistics.tQuantile975(1), 1e-3)
        assertEquals(2.776, Statistics.tQuantile975(4), 1e-3)
        assertEquals(2.042, Statistics.tQuantile975(30), 1e-3)
        assertEquals(1.960, Statistics.tQuantile975(31), 1e-3)
        assertEquals(1.960, Statistics.tQuantile975(100), 1e-3)
    }

    @Test
    fun `formatting uses US locale and dash for NaN`() {
        assertEquals("48000.00", SampleRateMath.fmt(48000.0))
        assertEquals("—", SampleRateMath.fmt(Double.NaN))
    }
}
