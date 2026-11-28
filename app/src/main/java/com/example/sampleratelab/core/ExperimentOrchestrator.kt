package com.example.sampleratelab.core

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * هماهنگ‌کننده اجرای خودکار آزمایش‌ها.
 *
 * وظایف:
 *  - اجرای آزمایش روی فهرست نرخ‌ها با تکرارها و معیارهای توقف قابل توضیح
 *  - انتشار رویدادهای پیشرفت برای رابط کاربری (درصد بر اساس گام‌های واقعی)
 *  - اعتبارسنجی هر تلاش، تکرار در صورت ناپایداری، محدودیت حداکثر تلاش
 *  - مقایسه WAV ذخیره‌شده با جریان ضبط (فقط با انتخاب کاربر)
 *  - آزمایش‌های تشخیصی پیشرفته (منبع صدا / کانال / فرمت) در بخش جدا
 *  - تولید نتیجه‌گیری مستند و شواهدمحور
 *
 * هیچ عددی جعل نمی‌شود؛ نتایج نامعتبر جدا نگه داشته می‌شوند و
 * علت هر رد شدن در گزارش ثبت می‌گردد.
 */
class ExperimentOrchestrator(
    private val context: Context,
    private val onProgress: (ProgressEvent) -> Unit,
    private val cancelled: () -> Boolean = { false }
) {

    data class Settings(
        val rates: List<Int> = listOf(8000, 11025, 16000, 22050, 32000, 44100, 48000, 88200, 96000),
        val minValidReps: Int = 5,
        val maxAttemptsPerRate: Int = 8,
        val attemptDurationMs: Long = 2500,
        val warmupMs: Long = 300,
        val saveWav: Boolean = false,
        val runDiagnostics: Boolean = true,
        val source: Int = MediaRecorder.AudioSource.MIC
    ) {
        companion object {
            fun quick() = Settings(
                rates = listOf(48000),
                minValidReps = 3,
                maxAttemptsPerRate = 5,
                attemptDurationMs = 2000,
                warmupMs = 250,
                saveWav = false,
                runDiagnostics = false
            )
        }
    }

    data class ProgressEvent(
        val stage: String,          // نام مرحله کلی
        val message: String,        // پیام فارسی قابل نمایش
        val hint: String?,          // راهنمای هوشمند کاربر (اختیاری)
        val currentRate: Int?,      // نرخ در حال آزمایش
        val repIndex: Int,          // تکرار فعلی
        val repTarget: Int,         // تعداد تکرار معتبر موردنیاز
        val overallPct: Int,        // درصد کل (بر اساس گام‌های واقعی)
        val elapsedMs: Long,
        val okCount: Int,
        val failCount: Int,
        val timestampStatus: String,
        val recordStatus: String,
        val qualityStatus: String
    )

    fun run(settings: Settings): ExperimentReport {
        val startedMs = System.currentTimeMillis()
        val t0 = android.os.SystemClock.elapsedRealtime()
        var okCount = 0
        var failCount = 0

        // ---------- گام ۱: شناسایی دستگاه ----------
        emit(ProgressEvent("شناسایی دستگاه", "در حال شناسایی دستگاه صوتی...", null, null, 0, settings.minValidReps, 1, elapsed(t0), okCount, failCount, "—", "—", "—"))
        val device = DeviceInspector.collect(context)

        val session = AudioCaptureSession(
            source = settings.source,
            warmupMs = settings.warmupMs,
            durationMs = settings.attemptDurationMs,
            keepAudio = settings.saveWav,
            cancelled = cancelled
        )

        // ---------- گام ۲: سنجش محیط (راهنمای کاربر) ----------
        var ambientHint: String? = null
        var ambientRms = Double.NaN
        if (!cancelled()) {
            emit(ProgressEvent("سنجش محیط", "در حال بررسی قابلیت‌های ورودی و سطح صدای محیط...", null, null, 0, settings.minValidReps, 3, elapsed(t0), okCount, failCount, "—", "آماده‌سازی میکروفون", "—"))
            ambientRms = session.ambientRms()
            ambientHint = if (ambientRms.isNaN()) null
            else if (ambientRms < 0.0008) "صدای ورودی بسیار ضعیف است. برای تحلیل کیفیت سیگنال بهتر است در محیطی با صدای معمولی آزمایش کنید؛ با این حال اندازه‌گیری نرخ نمونه‌برداری در سکوت هم معتبر است."
            else if (ambientRms < 0.003) "صدای محیط کم است؛ در صورت امکان صحبت کردن یا صدای طبیعی معمولی به آزمایش کمک می‌کند (اجباری نیست)."
            else null
        }

        val activeInput = device.activeInputName
        if (activeInput.contains("بلوتوث") || activeInput.contains("هدست") || activeInput.contains("USB")) {
            ambientHint = "اتصال $activeInput شناسایی شد. در صورت تمایل به بررسی میکروفون داخلی، آن را قطع کنید."
        }

        // ---------- گام ۳: آزمایش نرخ‌ها ----------
        val rateSummaries = mutableListOf<RateSummary>()
        val wavChecks = mutableListOf<WavCheckResult>()
        val ratesW = 80.0
        ratesLoop@ for ((idx, rate) in settings.rates.withIndex()) {
            if (cancelled()) break
            val attempts = mutableListOf<AttemptResult>()
            val validTs = mutableListOf<Double>()
            val validEmp = mutableListOf<Double>()
            var firstValidWithAudio: AttemptResult? = null
            var creationFailures = 0
            var stopCriterion = ""
            val rateBase = ratesW * idx / settings.rates.size
            val rateSpan = ratesW / settings.rates.size

            emit(ProgressEvent("آزمایش نرخ‌ها", "در حال آماده‌سازی میکروفون برای نرخ $rate هرتز", ambientHint, rate, 0, settings.minValidReps,
                rateBase.toInt(), elapsed(t0), okCount, failCount, "در انتظار", "در انتظار", "در انتظار"))

            var rep = 0
            while (rep < settings.maxAttemptsPerRate) {
                if (cancelled()) { stopCriterion = "لغو توسط کاربر"; break }
                rep++
                emit(ProgressEvent("آزمایش نرخ‌ها", "در حال اندازه‌گیری نرخ $rate هرتز", ambientHint, rate, rep, settings.minValidReps,
                    (rateBase + rateSpan * minOf(validTs.size, settings.minValidReps) / settings.minValidReps.toDouble()).toInt(),
                    elapsed(t0), okCount, failCount, "در حال دریافت Timestamp", "در حال ضبط", "در حال تحلیل"))

                val attempt = session.runAttempt(rate, rep)
                attempts.add(attempt)

                if (attempt.valid) {
                    okCount++
                    if (attempt.timestampBasisOk && !attempt.timestampFs.isNaN()) validTs.add(attempt.timestampFs)
                    if (!attempt.empiricalFs.isNaN()) validEmp.add(attempt.empiricalFs)
                    if (settings.saveWav && firstValidWithAudio == null && session.lastAudio != null) {
                        firstValidWithAudio = attempt
                    }
                } else {
                    failCount++
                    if (!attempt.created) creationFailures++
                }

                // معیارهای توقف (قابل توضیح و نمایش)
                val tsStats = Statistics.summarize(validTs, rate.toDouble(), attempts.lastOrNull()?.declaredRate?.toDouble() ?: Double.NaN)
                if (validTs.size >= settings.minValidReps && tsStats != null && tsStats.cvPct <= ValidationPolicy.STABLE_CV_PCT) {
                    stopCriterion = "پایان یافت: ${validTs.size} تکرار معتبر با پایداری در آستانه (CV=${SampleRateMath.fmt(tsStats.cvPct)}٪ ≤ ${ValidationPolicy.STABLE_CV_PCT}٪)"
                    break
                }
                if (validTs.size >= settings.minValidReps && tsStats != null && rep >= settings.maxAttemptsPerRate) {
                    stopCriterion = "حداکثر تکرارها مصرف شد؛ پایداری به آستانه نرسید (CV=${SampleRateMath.fmt(tsStats.cvPct)}٪)"
                    break
                }
                if (!attempt.created && creationFailures >= 2 && validTs.isEmpty()) {
                    stopCriterion = "ایجاد AudioRecord برای این نرخ $creationFailures بار ناموفق بود — این نرخ در مسیر ورودی پذیرفته نشد"
                    break
                }
                if (cancelled()) { stopCriterion = "لغو توسط کاربر"; break }
            }
            if (stopCriterion.isEmpty()) {
                stopCriterion = if (validTs.size >= settings.minValidReps) "تکرارهای کافی به دست آمد اما پایداری کامل ثبت نشد"
                    else "حداکثر تلاش‌ها انجام شد؛ تکرار معتبر کافی به دست نیامد"
            }

            val declaredRates = attempts.map { it.declaredRate }.filter { it > 0 }.distinct()
            val tsStats = Statistics.summarize(validTs, rate.toDouble(), declaredRates.firstOrNull()?.toDouble() ?: Double.NaN)
            val empStats = Statistics.summarize(validEmp, rate.toDouble(), declaredRates.firstOrNull()?.toDouble() ?: Double.NaN)
            val agreement = if (tsStats != null && empStats != null)
                SampleRateMath.relativeDifferencePct(tsStats.mean, empStats.mean) else Double.NaN
            val primary = attempts.lastOrNull()
            val rateClass = ValidationPolicy.classifyRate(rate, primary?.declaredRate ?: 0, primary?.created ?: false)

            rateSummaries.add(
                RateSummary(
                    requestedRate = rate,
                    attempts = attempts,
                    validCount = attempts.count { a -> a.valid },
                    invalidCount = attempts.count { a -> !a.valid },
                    declaredRates = declaredRates,
                    tsStats = tsStats,
                    empStats = empStats,
                    agreementPct = agreement,
                    stopCriterion = stopCriterion,
                    rateClass = rateClass,
                    stability = ValidationPolicy.stabilityLabel(tsStats)
                )
            )

            // ---------- ذخیره WAV و مقایسه با جریان (فقط با انتخاب کاربر) ----------
            if (settings.saveWav && firstValidWithAudio != null && !cancelled()) {
                val bytes = session.lastAudio
                if (bytes != null) {
                    val dir = ReportStorage.reportsDir(context)
                    val fileName = "wav_${rate}Hz_${reportIdStamp()}.wav"
                    val f = File(dir, fileName)
                    Wav.write(f, bytes, firstValidWithAudio.declaredRate) // هدر با نرخ «اعلام‌شده جریان» نوشته می‌شود
                    wavChecks.add(buildWavCheck(f.name, firstValidWithAudio, Wav.read(f)))
                }
            }
            emit(ProgressEvent("آزمایش نرخ‌ها", "نرخ $rate هرتز تکمیل شد — $stopCriterion", null, rate, rep, settings.minValidReps,
                (rateBase + rateSpan).toInt(), elapsed(t0), okCount, failCount, "تکمیل", "توقف", "ثبت شد"))
        }

        // ---------- گام ۴: آزمایش‌های تشخیصی پیشرفته ----------
        val diagnostics = if (settings.runDiagnostics && !cancelled()) {
            emit(ProgressEvent("تشخیص پیشرفته", "در حال بررسی منبع‌های صدا و فرمت‌ها...", null, null, 0, 1, 85, elapsed(t0), okCount, failCount, "—", "—", "—"))
            runDiagnostics()
        } else emptyList()

        // ---------- گام ۵: نتیجه‌گیری ----------
        emit(ProgressEvent("نتیجه‌گیری", "در حال تولید نتیجه‌گیری مستند...", null, null, 0, 1, 95, elapsed(t0), okCount, failCount, "—", "—", "—"))
        val primaryTs = pickPrimaryStats(rateSummaries)
        val primaryEmp = pickPrimaryStats(rateSummaries, empirical = true)
        val primaryDeclared = rateSummaries.firstOrNull { it.tsStats != null }?.declaredRates?.firstOrNull() ?: 0
        val conclusion = ValidationPolicy.conclude(primaryTs, primaryEmp, primaryDeclared)
        val elapsedSec = elapsed(t0) / 1000.0

        val conditions = ExperimentConditions(
            startedAtEpochMs = startedMs,
            finishedAtEpochMs = System.currentTimeMillis(),
            appVersionName = appVersionName(context),
            appVersionCode = appVersionCode(context),
            audioSource = session.sourceName(settings.source),
            channels = 1,
            encoding = "PCM 16-bit",
            attemptDurationMs = settings.attemptDurationMs,
            warmupMs = settings.warmupMs,
            minValidReps = settings.minValidReps,
            maxAttemptsPerRate = settings.maxAttemptsPerRate,
            stabilityCvPct = ValidationPolicy.STABLE_CV_PCT,
            ratesTested = settings.rates,
            saveWav = settings.saveWav,
            ambientRms = ambientRms,
            activeInputDevice = activeInput,
            micPermissionGranted = device.sections.flatMap { it.rows }.any { it.label == "مجوز ضبط صدا" && it.value == "دارد" },
            cancelled = cancelled()
        )

        emit(ProgressEvent("پایان", "آزمایش کامل شد", null, null, 0, 1, 100, elapsed(t0), okCount, failCount, "—", "—", "—"))

        return ExperimentReport(
            id = reportIdStamp(),
            device = device,
            conditions = conditions,
            rates = rateSummaries,
            wavChecks = wavChecks,
            diagnostics = diagnostics,
            elapsedSeconds = elapsedSec,
            conclusion = conclusion
        )
    }

    // ---------- آزمایش‌های تشخیصی ----------
    private fun runDiagnostics(): List<DiagnosticResult> {
        val out = mutableListOf<DiagnosticResult>()
        val rate = 48000

        // منبع‌های صدا
        val sources = mutableListOf(Pair(MediaRecorder.AudioSource.MIC, "MIC"))
        sources.add(Pair(MediaRecorder.AudioSource.VOICE_RECOGNITION, "VOICE_RECOGNITION"))
        if (Build.VERSION.SDK_INT >= 24) sources.add(Pair(MediaRecorder.AudioSource.UNPROCESSED, "UNPROCESSED"))
        for ((src, name) in sources) {
            if (cancelled()) break
            val s = AudioCaptureSession(source = src, warmupMs = 200, durationMs = 1500, cancelled = cancelled)
            val a = s.runAttempt(rate, 1)
            out.add(
                DiagnosticResult(
                    name = "AudioSource: $name",
                    category = "منبع صدا",
                    created = a.created,
                    declaredRate = a.declaredRate,
                    timestampFs = a.timestampFs,
                    empiricalFs = a.empiricalFs,
                    timestampBasisOk = a.timestampBasisOk,
                    note = if (!a.created) "ایجاد ناموفق: ${a.initError ?: "نامشخص"}"
                    else "نرخ اعلام‌شده ${a.declaredRate}Hz — منبع صدا ممکن است مسیر پردازش متفاوتی را فعال کند"
                )
            )
        }

        // کانال استریو
        if (!cancelled()) {
            val s = AudioCaptureSession(warmupMs = 200, durationMs = 1500, cancelled = cancelled)
            val a = s.runAttempt(rate, 1, channels = 2)
            out.add(
                DiagnosticResult(
                    name = "کانال: Stereo",
                    category = "کانال",
                    created = a.created,
                    declaredRate = a.declaredRate,
                    timestampFs = a.timestampFs,
                    empiricalFs = a.empiricalFs,
                    timestampBasisOk = a.timestampBasisOk,
                    note = if (!a.created) "ایجاد ناموفق: ${a.initError ?: "نامشخص"}"
                    else "نرخ اعلام‌شده ${a.declaredRate}Hz — نرخ فریم بر ثانیه مستقل از تعداد کانال است"
                )
            )
        }

        // فرمت PCM Float (فقط امکان‌سنجی ساخت)
        if (!cancelled()) {
            var created = false
            var declared = 0
            var note: String
            try {
                val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
                if (minBuf <= 0) {
                    note = "getMinBufferSize برای PCM Float مقدار نامعتبر برگرداند — احتمالاً پشتیبانی نمی‌شود"
                } else {
                    val rec = AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.MIC)
                        .setAudioFormat(
                            AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
                        )
                        .setBufferSizeInBytes(minBuf * 2)
                        .build()
                    created = rec.state == AudioRecord.STATE_INITIALIZED
                    if (created) declared = rec.sampleRate
                    note = if (created) "ساخت AudioRecord با PCM Float ممکن است؛ اندازه‌گیری کامل برای این فرمت در این نسخه انجام نمی‌شود"
                        else "ساخت با PCM Float ناموفق بود"
                    try { rec.release() } catch (e: Exception) {}
                }
            } catch (t: Throwable) {
                note = "ایجاد با PCM Float ناموفق: ${t.javaClass.simpleName}"
            }
            out.add(
                DiagnosticResult(
                    name = "فرمت: PCM Float", category = "فرمت",
                    created = created, declaredRate = declared,
                    timestampFs = Double.NaN, empiricalFs = Double.NaN,
                    timestampBasisOk = false, note = note
                )
            )
        }
        return out
    }

    // ---------- ابزارهای کمکی ----------
    private fun emit(e: ProgressEvent) {
        onProgress(e)
    }

    private fun buildWavCheck(fileName: String, attempt: AttemptResult, info: Wav.WavInfo): WavCheckResult {
        val headerRate = info.sampleRate
        val streamDeclared = attempt.declaredRate
        val measured = if (!attempt.timestampFs.isNaN()) attempt.timestampFs else attempt.empiricalFs
        val devHeaderStream = SampleRateMath.deviationPercent(headerRate.toDouble(), streamDeclared.toDouble())
        val devHeaderMeasured = SampleRateMath.deviationPercent(headerRate.toDouble(), measured)
        val durationOk = if (!measured.isNaN() && measured > 0 && info.durationSeconds.isFinite()) {
            SampleRateMath.relativeDifferencePct(info.durationSeconds, attempt.measuredSeconds) < 3.0
        } else false
        val resampling = (devHeaderStream?.let { kotlin.math.abs(it) > 0.5 } == true)
        val note = when {
            kotlin.math.abs(devHeaderStream) < 0.5 && info.issues.isEmpty() ->
                "نرخ هدر با نرخ اعلام‌شده جریان هم‌خوان است و ساختار فایل سالم است؛ شواهدی از تبدیل نرخ هنگام ذخیره دیده نشد."
            kotlin.math.abs(devHeaderStream) >= 0.5 && durationOk ->
                "نرخ هدر با نرخ اعلام‌شده جریان متفاوت است اما مدت محاسبه‌شده فایل با مدت جریان هم‌خوان است؛ احتمال تبدیل واقعی نرخ در مسیر ذخیره یا HAL."
            kotlin.math.abs(devHeaderStream) >= 0.5 && !durationOk ->
                "نرخ هدر متفاوت و مدت فایل نیز با جریان هم‌خوان نیست؛ احتمال برچسب‌گذاری غلط هدر."
            info.issues.isNotEmpty() -> "مشکلات ساختاری فایل: ${info.issues.joinToString(" | ")}"
            else -> "وضعیت نامشخص؛ بررسی دستی توصیه می‌شود."
        }
        return WavCheckResult(
            fileName = fileName,
            requestedRate = attempt.requestedRate,
            streamDeclaredRate = streamDeclared,
            streamMeasuredFs = measured,
            wav = info,
            headerVsStreamDeclaredPct = devHeaderStream,
            headerVsStreamMeasuredPct = devHeaderMeasured,
            framesConsistentWithStream = durationOk,
            resamplingSuspected = resampling,
            note = note
        )
    }

    private fun pickPrimaryStats(rates: List<RateSummary>, empirical: Boolean = false): Statistics.Summary? {
        val byRate = rates.associateBy { it.requestedRate }
        val primary = byRate[48000] ?: rates.firstOrNull { if (empirical) it.empStats != null else it.tsStats != null }
        return if (empirical) primary?.empStats else primary?.tsStats
    }

    private fun elapsed(t0: Long): Long = android.os.SystemClock.elapsedRealtime() - t0

    fun reportIdStamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + "_" +
            Integer.toHexString((Math.random() * 0xFFFF).toInt())

    private fun appVersionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    } catch (e: Exception) { "?" }

    private fun appVersionCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    } catch (e: Exception) { 0L }
}
