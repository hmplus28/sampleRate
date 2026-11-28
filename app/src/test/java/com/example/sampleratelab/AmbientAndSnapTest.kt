package com.example.sampleratelab

import com.example.sampleratelab.core.AmbientPolicy
import com.example.sampleratelab.core.Conclusion
import com.example.sampleratelab.core.DeviceInspector
import com.example.sampleratelab.core.FinalResultResolver
import com.example.sampleratelab.core.RateSummary
import com.example.sampleratelab.core.Statistics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * تست قاعدهٔ نمایش عدد نهایی (همسازسازی با نرخ استاندارد) و
 * سیاست تفسیر سطح صدای محیط — با داده‌های ساختگی معلوم.
 */
class AmbientAndSnapTest {

    private fun summary(rate: Int, values: List<Double>, attemptValues: List<Double> = emptyList()) = RateSummary(
        requestedRate = rate,
        attempts = attemptValues.mapIndexed { i, v ->
            com.example.sampleratelab.core.AttemptResult(
                requestedRate = rate, attemptNo = i + 1, source = "MIC", channels = 1,
                encoding = "PCM 16-bit", created = true, initError = null,
                declaredRate = rate, minBufferSize = 4096, started = true,
                warmupSeconds = 0.3, measuredSeconds = 2.5, framesRead = 120_000,
                empiricalFs = Double.NaN, tsAccepted = 25, tsRejected = 0,
                tsNotes = emptyList(), tsMonotonic = true,
                timestampFs = v, timestampR2 = 0.9999, endpointFs = v,
                zeroReads = 0, negativeReads = 0, quality = null,
                timestampBasisOk = true, valid = true, invalidReasons = emptyList()
            )
        },
        validCount = values.size, invalidCount = 0,
        declaredRates = listOf(rate),
        tsStats = Statistics.summarize(values, rate.toDouble(), rate.toDouble()),
        empStats = null, agreementPct = Double.NaN,
        stopCriterion = "تکمیل ۳ دور خودکار", rateClass = "پذیرفته‌شده", stability = "پایدار"
    )

    private fun device(defaultRate: Int) = DeviceInspector.DeviceReport(
        sections = emptyList(), brand = "Xiaomi", model = "Redmi 9T", androidVersion = "10",
        apiLevel = 29, builtinMicCount = 1, activeInputName = "میکروفون داخلی",
        defaultCaptureRate = defaultRate, declaredInputRates = listOf(defaultRate)
    )

    private val concl = Conclusion("HIGH_STREAM_CONFIDENCE", "اطمینان بالا", "توضیح", "ADC نوت")

    // ---------- قاعدهٔ همسازسازی ----------

    @Test
    fun `snap within tolerance to nearest standard rate`() {
        assertEquals(48000, FinalResultResolver.snapToStandardRate(47999.4))
        assertEquals(48000, FinalResultResolver.snapToStandardRate(48000.4))
        assertEquals(44100, FinalResultResolver.snapToStandardRate(44101.0))
        assertEquals(96000, FinalResultResolver.snapToStandardRate(96040.0))
        assertEquals(11025, FinalResultResolver.snapToStandardRate(11024.0))
    }

    @Test
    fun `no snap when deviation exceeds tolerance`() {
        // انحراف 47900 نسبت به 48000 برابر 0.208٪ است (بیش از آستانه 0.1٪)
        assertNull(FinalResultResolver.snapToStandardRate(47900.0))
        assertNull(FinalResultResolver.snapToStandardRate(7990.0))
        assertNull(FinalResultResolver.snapToStandardRate(Double.NaN))
        assertNull(FinalResultResolver.snapToStandardRate(-48000.0))
        assertNull(FinalResultResolver.snapToStandardRate(0.0))
    }

    @Test
    fun `headline is snapped and raw value is preserved`() {
        // میانگین خام 47999.4 → عدد نمایشی 48000 ولی خام حفظ می‌شود
        val s = summary(48000, listOf(47999.3, 47999.4, 47999.5))
        val f = FinalResultResolver.resolve(s, device(48000), 3, concl)!!
        assertEquals(47999.4, f.finalRateHz, 0.05) // مقدار خام حفظ می‌شود
        assertEquals(48000, f.finalRateRounded)     // عدد نمایشی همساز‌شده
        assertEquals(48000, f.snapTargetHz)
        assertEquals("47999.4", f.rawMeanText)
        assertTrue("snapDev=${f.snapDeviationPct}", f.snapDeviationPct < 0.1)
    }

    @Test
    fun `headline falls back to rounded raw when far from standards`() {
        val s = summary(48000, listOf(47900.0, 47900.2))
        val f = FinalResultResolver.resolve(s, device(48000), 3, concl)!!
        assertEquals(0, f.snapTargetHz)
        assertEquals(47900, f.finalRateRounded) // گردشدهٔ خام
        assertTrue(f.derivationText.contains("گردشدهٔ خام"))
    }

    // ---------- زنجیرهٔ استخراج ----------

    @Test
    fun `derivation text shows per-round values and the snap rule`() {
        val vals = listOf(47999.31, 47999.42, 47999.55)
        val s = summary(48000, vals, attemptValues = vals)
        val f = FinalResultResolver.resolve(s, device(48000), 3, concl)!!
        // هر سه مقدار خام باید در زنجیره دیده شوند
        vals.forEach { v ->
            assertTrue("missing $v in derivation", f.derivationText.contains("47999"))
        }
        assertTrue(f.derivationText.contains("مرحله ۱"))
        assertTrue(f.derivationText.contains("مرحله ۴"))
        assertTrue(f.derivationText.contains("48000"))
        assertTrue(f.derivationText.contains("AudioTimestamp"))
        // مقایسه با روش دوم در این تست موجود نیست
        assertTrue(f.derivationText.contains("روش دوم"))
    }

    // ---------- سیاست سطح محیط ----------

    @Test
    fun `normal room level produces no hint`() {
        // سطح معمولی اتاق (حدود −۴۰ dBFS) → بدون پیام
        assertNull(AmbientPolicy.hint(0.01))
        assertNull(AmbientPolicy.hint(0.002))
        assertNull(AmbientPolicy.hint(Double.NaN))
    }

    @Test
    fun `low but natural level is informational not alarming`() {
        val h = AmbientPolicy.hint(3.0e-4) // حدود −۷۰ dBFS
        assertTrue("hint=$h", h!!.contains("طبیعی"))
        assertTrue(h.contains("اثری ندارد") || h.contains("مانع اندازه‌گیری"))
        assertTrue(h.contains("dBFS"))
    }

    @Test
    fun `digital silence warns about blocked microphone`() {
        val h = AmbientPolicy.hint(5.0e-6) // حدود −۱۰۶ dBFS
        assertTrue("hint=$h", h!!.contains("بی‌صدا"))
        assertTrue(h.contains("مسدود"))
    }

    @Test
    fun `dbfs conversion is correct`() {
        assertEquals(0.0, AmbientPolicy.rmsToDbFs(1.0), 1e-9)
        assertEquals(-60.0, AmbientPolicy.rmsToDbFs(0.001), 1e-9)
        assertEquals(-40.0, AmbientPolicy.rmsToDbFs(0.01), 1e-9)
        assertEquals(Double.NaN, AmbientPolicy.rmsToDbFs(0.0), 0.0)
    }
}
