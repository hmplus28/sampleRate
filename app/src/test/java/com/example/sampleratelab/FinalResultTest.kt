package com.example.sampleratelab

import com.example.sampleratelab.core.Conclusion
import com.example.sampleratelab.core.DeviceInspector
import com.example.sampleratelab.core.ExperimentReport
import com.example.sampleratelab.core.FinalResultResolver
import com.example.sampleratelab.core.RateSummary
import com.example.sampleratelab.core.Statistics
import com.example.sampleratelab.core.ReportStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اعتبارسنجی منطق «عدد نهایی» از تجمیع ۳ دور خودکار (بخش ۱۷ سند مأموریت:
 * تست با داده ساختگی معلوم، نه فقط کامپایل).
 */
class FinalResultTest {

    private fun summary(rate: Int, values: List<Double>) = RateSummary(
        requestedRate = rate, attempts = emptyList(), validCount = values.size, invalidCount = 0,
        declaredRates = listOf(rate),
        tsStats = Statistics.summarize(values, rate.toDouble(), rate.toDouble()),
        empStats = null, agreementPct = Double.NaN,
        stopCriterion = "تکمیل ۳ دور خودکار", rateClass = "پذیرفته‌شده", stability = "پایدار"
    )

    private fun empSummary(rate: Int, values: List<Double>) = RateSummary(
        requestedRate = rate, attempts = emptyList(), validCount = values.size, invalidCount = 0,
        declaredRates = listOf(rate),
        tsStats = null,
        empStats = Statistics.summarize(values, rate.toDouble(), rate.toDouble()),
        agreementPct = Double.NaN,
        stopCriterion = "", rateClass = "", stability = ""
    )

    private fun emptySummary(rate: Int) = RateSummary(
        requestedRate = rate, attempts = emptyList(), validCount = 0, invalidCount = 3,
        declaredRates = emptyList(), tsStats = null, empStats = null,
        agreementPct = Double.NaN, stopCriterion = "", rateClass = "", stability = ""
    )

    private fun device(defaultRate: Int) = DeviceInspector.DeviceReport(
        sections = emptyList(), brand = "Xiaomi", model = "Redmi 9T", androidVersion = "10",
        apiLevel = 29, builtinMicCount = 1, activeInputName = "میکروفون داخلی",
        defaultCaptureRate = defaultRate, declaredInputRates = listOf(defaultRate)
    )

    private val concl = Conclusion("HIGH_STREAM_CONFIDENCE", "اطمینان بالا", "توضیح", "ADC نوت")

    @Test
    fun `final result combines three rounds at default rate`() {
        // سه دور: 48000، 48001، 47999 → میانگین دقیقاً 48000
        val rates = listOf(
            summary(44100, listOf(44100.0, 44100.5)),
            summary(48000, listOf(48000.0, 48001.0, 47999.0))
        )
        val chosen = FinalResultResolver.choosePrimary(rates, 48000)
        val f = FinalResultResolver.resolve(chosen, device(48000), 3, concl)!!
        assertEquals(48000, f.primaryRate)
        assertEquals(48000, f.finalRateRounded)
        assertEquals(3, f.valueCount)
        assertEquals(48000.0, f.finalRateHz, 1e-9)
        assertTrue("basis=${f.basisText}", f.basisText.contains("3 دور"))
        assertTrue("basis=${f.basisText}", f.basisText.contains("نرخ پیش‌فرض"))
        assertTrue("device=${f.deviceLine}", f.deviceLine.contains("Xiaomi Redmi 9T"))
        assertTrue(f.deviceLine.contains("API 29"))
    }

    @Test
    fun `prefers device default capture rate over 48000`() {
        val rates = listOf(
            summary(44100, listOf(44100.2, 44100.0, 44099.8)),
            summary(48000, listOf(48000.0, 48001.0, 47999.0))
        )
        val chosen = FinalResultResolver.choosePrimary(rates, 44100)
        val f = FinalResultResolver.resolve(chosen, device(44100), 3, concl)!!
        assertEquals(44100, f.primaryRate)
        assertEquals(44100, f.finalRateRounded)
    }

    @Test
    fun `rounding of near rate to nearest hz`() {
        // میانگین 47999.7 باید به 48000 گرد شود
        val rates = listOf(summary(48000, listOf(47999.5, 47999.9, 47999.7)))
        val f = FinalResultResolver.resolve(rates[0], device(0), 3, concl)!!
        assertEquals(48000, f.finalRateRounded)
    }

    @Test
    fun `fallback to best evidence when default and 48000 missing`() {
        // فقط 16000 و 22050 دارای آمار؛ باید نرخی با بیشترین مقدار معتبر انتخاب شود
        val rates = listOf(
            emptySummary(8000),
            summary(16000, listOf(16000.1)),
            summary(22050, listOf(22050.0, 22050.2, 22050.1))
        )
        val chosen = FinalResultResolver.choosePrimary(rates, 0)
        assertEquals(22050, chosen!!.requestedRate)
        val f = FinalResultResolver.resolve(chosen, device(0), 3, concl)!!
        assertEquals(22050, f.finalRateRounded)
    }

    @Test
    fun `null when no valid measurement exists`() {
        val rates = listOf(emptySummary(8000), emptySummary(48000))
        val chosen = FinalResultResolver.choosePrimary(rates, 48000)
        assertNull(chosen)
        assertNull(FinalResultResolver.resolve(null, device(48000), 3, concl))
    }

    @Test
    fun `empirical-only fallback works`() {
        val rates = listOf(empSummary(48000, listOf(48000.4, 48000.2, 48000.0)))
        val f = FinalResultResolver.resolve(rates[0], device(48000), 3, concl)!!
        assertEquals(48000, f.finalRateRounded)
        assertEquals(3, f.valueCount)
        assertTrue(f.basisText.contains("شمارش مستقل"))
    }

    @Test
    fun `json export contains final block and rounds`() {
        val rates = listOf(summary(48000, listOf(48000.0, 48001.0, 47999.0)))
        val chosen = FinalResultResolver.choosePrimary(rates, 48000)
        val f = FinalResultResolver.resolve(chosen, device(48000), 3, concl)!!
        val rep = syntheticMinimalReport(f)
        val root = ReportStorage.buildJson(rep)
        assertEquals(3, root.getJSONObject("conditions").getInt("rounds"))
        assertEquals(48000, root.getJSONObject("final").getInt("finalRateRounded"))
        assertEquals(48000, root.getJSONObject("meta").getInt("finalRateHz"))
        assertEquals("HIGH_STREAM_CONFIDENCE", root.getJSONObject("final").getString("confidenceCode"))
        val csv = ReportStorage.buildCsv(rep)
        assertTrue(csv.contains("# rounds,3"))
        assertTrue(csv.contains("# finalRateHz,48000"))
    }

    private fun syntheticMinimalReport(f: com.example.sampleratelab.core.FinalResult): ExperimentReport {
        val conditions = com.example.sampleratelab.core.ExperimentConditions(
            startedAtEpochMs = 1_700_000_000_000, finishedAtEpochMs = 1_700_000_060_000,
            appVersionName = "2.1", appVersionCode = 3, audioSource = "MIC", channels = 1,
            encoding = "PCM 16-bit", attemptDurationMs = 2500, warmupMs = 300,
            minValidReps = 3, maxAttemptsPerRate = 6, stabilityCvPct = 0.5,
            ratesTested = listOf(48000), saveWav = false, ambientRms = 0.01,
            activeInputDevice = "میکروفون داخلی", micPermissionGranted = true,
            cancelled = false, rounds = 3
        )
        return ExperimentReport(
            id = "final_test", device = device(48000), conditions = conditions,
            rates = listOf(summary(48000, listOf(48000.0, 48001.0, 47999.0))),
            wavChecks = emptyList(), diagnostics = emptyList(),
            elapsedSeconds = 60.0, conclusion = concl, final = f
        )
    }
}
