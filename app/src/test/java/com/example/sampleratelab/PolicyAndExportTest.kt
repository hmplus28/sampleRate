package com.example.sampleratelab

import com.example.sampleratelab.core.AttemptResult
import com.example.sampleratelab.core.DeviceInspector
import com.example.sampleratelab.core.DiagnosticResult
import com.example.sampleratelab.core.Conclusion
import com.example.sampleratelab.core.ExperimentConditions
import com.example.sampleratelab.core.ExperimentReport
import com.example.sampleratelab.core.RateSummary
import com.example.sampleratelab.core.SignalQualityAnalyzer
import com.example.sampleratelab.core.Statistics
import com.example.sampleratelab.core.ValidationPolicy
import com.example.sampleratelab.core.Wav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اعتبارسنجی سیاست اعتبارسنجی/طبقه‌بندی و خروجی‌های JSON/CSV (بخش ۱۷).
 */
class PolicyAndExportTest {

    private fun attempt(
        frames: Long = 120_000L,
        declared: Int = 48000,
        seconds: Double = 2.5,
        created: Boolean = true,
        started: Boolean = true,
        ts: Double = 48000.0,
        negReads: Int = 0
    ) = AttemptResult(
        requestedRate = 48000, attemptNo = 1, source = "MIC", channels = 1,
        encoding = "PCM 16-bit", created = created, initError = if (created) null else "ساخت ناموفق",
        declaredRate = declared, minBufferSize = 4096, started = started,
        warmupSeconds = 0.3, measuredSeconds = seconds, framesRead = frames,
        empiricalFs = if (frames > 0 && seconds > 0) frames / seconds else Double.NaN,
        tsAccepted = 24, tsRejected = 0, tsNotes = emptyList(), tsMonotonic = true,
        timestampFs = ts, timestampR2 = 0.9999, endpointFs = ts,
        zeroReads = 0, negativeReads = negReads,
        quality = null, timestampBasisOk = true, valid = false, invalidReasons = emptyList()
    )

    @Test
    fun `valid attempt passes validation`() {
        val a = attempt()
        val reasons = ValidationPolicy.validate(a)
        assertTrue("reasons=$reasons", reasons.isEmpty())
    }

    @Test
    fun `zero frames rejected`() {
        val reasons = ValidationPolicy.validate(attempt(frames = 0, seconds = 2.5))
        assertTrue(reasons.any { it.contains("هیچ فریمی") })
    }

    @Test
    fun `frame coverage under 90 percent flagged as underrun`() {
        // انتظار: 48000×2.5=120000؛ داده 80000 → پوشش 66٪
        val reasons = ValidationPolicy.validate(attempt(frames = 80_000, seconds = 2.5))
        assertTrue(reasons.any { it.contains("underrun") || it.contains("پوشش") })
    }

    @Test
    fun `negative reads flagged`() {
        val reasons = ValidationPolicy.validate(attempt(negReads = 2))
        assertTrue(reasons.any { it.contains("منفی") || it.contains("خواندن") })
    }

    @Test
    fun `creation failure classified and validated`() {
        val a = attempt(created = false, frames = 0, ts = Double.NaN)
        val reasons = ValidationPolicy.validate(a)
        assertTrue(reasons.any { it.contains("ایجاد AudioRecord ناموفق") })
        assertTrue(ValidationPolicy.classifyRate(88200, 0, false).contains("ایجاد ناموفق"))
        assertTrue(ValidationPolicy.classifyRate(48000, 48000, true).contains("پذیرفته‌شده"))
        assertTrue(ValidationPolicy.classifyRate(96000, 48000, true).contains("متفاوت"))
    }

    @Test
    fun `conclusion classification levels`() {
        val tsGood = Statistics.summarize(listOf(48000.0, 48002.0, 47998.0, 48001.0, 47999.0), 48000.0, 48000.0)!!
        val empGood = Statistics.summarize(listOf(48010.0, 48011.0, 48009.0), 48000.0, 48000.0)!!
        val c1 = ValidationPolicy.conclude(tsGood, empGood, 48000)
        assertEquals("HIGH_STREAM_CONFIDENCE", c1.code)
        assertTrue(c1.adcNote.contains("ADC"))

        val tsBad = Statistics.summarize(listOf(48000.0, 49000.0, 47000.0, 48050.0, 47500.0), 48000.0, 48000.0)!!
        val c2 = ValidationPolicy.conclude(tsBad, null, 48000)
        assertEquals("UNSTABLE", c2.code)

        val c3 = ValidationPolicy.conclude(null, null, 0)
        assertEquals("NO_STREAM", c3.code)

        val c4 = ValidationPolicy.conclude(null, empGood, 48000)
        assertEquals("MEDIUM", c4.code)
    }

    @Test
    fun `stability label thresholds`() {
        val s = Statistics.summarize(listOf(48000.0, 48001.0, 47999.0))!!
        assertTrue(ValidationPolicy.stabilityLabel(s).contains("پایدار"))
        // std=1000 → CV=2.08٪ > 0.5٪ → ناپایدار
        val bad = Statistics.summarize(listOf(48000.0, 49000.0, 47000.0))!!
        assertTrue(ValidationPolicy.stabilityLabel(bad).contains("ناپایدار"))
        assertTrue(ValidationPolicy.stabilityLabel(null).contains("بدون مبنای"))
    }

    // ---------- خروجی JSON/CSV ----------

    private fun syntheticReport(): ExperimentReport {
        val device = DeviceInspector.DeviceReport(
            sections = listOf(
                DeviceInspector.Section("دستگاه و سیستم‌عامل", listOf(DeviceInspector.Row("برند", "Xiaomi")))
            ),
            brand = "Xiaomi", model = "Redmi 9T", androidVersion = "10", apiLevel = 29,
            builtinMicCount = 1, activeInputName = "میکروفون داخلی", defaultCaptureRate = 48000,
            declaredInputRates = listOf(48000)
        )
        val conditions = ExperimentConditions(
            startedAtEpochMs = 1_700_000_000_000, finishedAtEpochMs = 1_700_000_060_000,
            appVersionName = "2.0", appVersionCode = 2, audioSource = "MIC", channels = 1,
            encoding = "PCM 16-bit", attemptDurationMs = 2500, warmupMs = 300,
            minValidReps = 5, maxAttemptsPerRate = 8, stabilityCvPct = 0.5,
            ratesTested = listOf(48000), saveWav = true, ambientRms = 0.01,
            activeInputDevice = "میکروفون داخلی", micPermissionGranted = true, cancelled = false
        )
        val good = attempt()
        val bad = attempt(created = false, frames = 0, ts = Double.NaN)
            .let { a -> a.copy(valid = false, invalidReasons = ValidationPolicy.validate(a)) }
        val rate = RateSummary(
            requestedRate = 48000, attempts = listOf(good, bad), validCount = 1, invalidCount = 1,
            declaredRates = listOf(48000),
            tsStats = Statistics.summarize(listOf(48000.0, 48001.0), 48000.0, 48000.0),
            empStats = Statistics.summarize(listOf(47995.0, 48000.0), 48000.0, 48000.0),
            agreementPct = 0.01, stopCriterion = "پایان یافت: ۵ تکرار معتبر",
            rateClass = "پذیرفته‌شده به‌صورت اعلامی", stability = "پایدار"
        )
        val wavInfo = Wav.parse(Wav.buildHeader(48000, 1, 16, 4) + byteArrayOf(1, 2, 3, 4))
        val check = com.example.sampleratelab.core.WavCheckResult(
            fileName = "wav_48000Hz_test.wav", requestedRate = 48000, streamDeclaredRate = 48000,
            streamMeasuredFs = 48000.5, wav = wavInfo, headerVsStreamDeclaredPct = 0.0,
            headerVsStreamMeasuredPct = -0.001, framesConsistentWithStream = true,
            resamplingSuspected = false, note = "هم‌خوان"
        )
        val diag = DiagnosticResult("AudioSource: VOICE_RECOGNITION", "منبع صدا", true, 48000,
            48000.2, 47998.0, true, "نرخ اعلام‌شده 48000Hz")
        return ExperimentReport(
            id = "test_1", device = device, conditions = conditions, rates = listOf(rate),
            wavChecks = listOf(check), diagnostics = listOf(diag),
            elapsedSeconds = 60.0,
            conclusion = Conclusion("HIGH_STREAM_CONFIDENCE", "اطمینان بالا", "توضیح", "ADC نوت")
        )
    }

    @Test
    fun `json export contains all sections`() {
        val root = com.example.sampleratelab.core.ReportStorage.buildJson(syntheticReport())
        assertEquals("Xiaomi Redmi 9T", root.getJSONObject("meta").getString("model"))
        assertEquals("HIGH_STREAM_CONFIDENCE", root.getJSONObject("meta").getString("conclusionCode"))
        val rates = root.getJSONArray("rates")
        assertEquals(1, rates.length())
        val attempts = rates.getJSONObject(0).getJSONArray("attempts")
        assertEquals(2, attempts.length())
        assertTrue(attempts.getJSONObject(1).getJSONArray("invalidReasons").length() > 0)
        assertEquals(1, root.getJSONArray("wavChecks").length())
        assertEquals(48000, root.getJSONArray("wavChecks").getJSONObject(0)
            .getJSONObject("wavHeader").getInt("sampleRate"))
        assertEquals(1, root.getJSONArray("diagnostics").length())
        assertTrue(root.getJSONObject("conditions").getBoolean("micPermissionGranted"))
        assertTrue(root.getJSONArray("rates").getJSONObject(0).getJSONObject("tsStats").has("cvPct"))
    }

    @Test
    fun `csv export row structure matches header`() {
        val csv = com.example.sampleratelab.core.ReportStorage.buildCsv(syntheticReport())
        val lines = csv.trim().lines()
        val header = lines.first { it.startsWith("requestedRate") }.split(",")
        val rows = lines.filter { it.startsWith("48000,") }
        assertEquals(2, rows.size)
        rows.forEach { r -> assertEquals("row=$r", header.size, r.split(",").size) }
        assertTrue(csv.contains("# reportId,test_1"))
    }

    @Test
    fun `quality metrics of known sine`() {
        // سینوس دامنه 0.5 → RMS باید 0.5/sqrt(2) باشد
        val an = SignalQualityAnalyzer(48000, windowMs = 100)
        val n = 48000
        val buf = ShortArray(n)
        for (i in 0 until n) buf[i] = (Math.sin(2 * Math.PI * 440 * i / 48000.0) * 0.5 * 32767).toInt().toShort()
        an.feed(buf)
        val q = an.result()!!
        assertEquals(0.5 / kotlin.math.sqrt(2.0), q.rms, 0.01)
        assertEquals(0.5, q.peak, 0.01)
        assertEquals(0.0, q.clipPct, 1e-9)
        assertEquals(0.0, q.dcOffset, 1e-3)
        // نقاط گذر از صفر ممکن است دقیقاً صفر شوند؛ فقط باید ناچیز باشند
        assertTrue(q.zeroFramesPct < 1.0)
    }

    @Test
    fun `dc offset and clipping detection`() {
        val an = SignalQualityAnalyzer(48000)
        val buf = ShortArray(1000) { 32767 } // همه در اشباع مثبت
        an.feed(buf)
        val q = an.result()!!
        assertEquals(100.0, q.clipPct, 1e-9)
        assertTrue(q.dcOffset > 0.97)
        assertEquals(0.0, q.silencePct, 1e-9)
    }
}
