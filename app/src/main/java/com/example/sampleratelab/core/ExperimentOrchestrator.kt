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
        /** تعداد دورهای خودکار هر نرخ — اجرا کاملاً بی‌تعامل است (پیش‌فرض ۳) */
        val rounds: Int = 3,
        /** در هر دور حداکثر چند تلاش برای رسیدن به یک مقدار معتبر انجام می‌شود */
        val maxTriesPerRound: Int = 2,
        val attemptDurationMs: Long = 2500,
        val warmupMs: Long = 300,
        val saveWav: Boolean = false,
        val runDiagnostics: Boolean = true,
        val source: Int = MediaRecorder.AudioSource.MIC
    ) {
        companion object {
            fun quick() = Settings(
                rates = listOf(48000),
                rounds = 3,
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
        val repIndex: Int,          // دور فعلی
        val repTarget: Int,         // تعداد کل دورها
        val overallPct: Int,        // درصد کل (بر اساس گام‌های واقعی)
        val elapsedMs: Long,
        val okCount: Int,
        val failCount: Int,
        val timestampStatus: String,
        val recordStatus: String,
        val qualityStatus: String,
        val deviceLine: String? = null  // «برند مدل — اندروید X» پس از شناسایی
    )

    fun run(settings: Settings): ExperimentReport {
        val startedMs = System.currentTimeMillis()
        val t0 = android.os.SystemClock.elapsedRealtime()
        var okCount = 0
        var failCount = 0

        // ---------- گام ۱: شناسایی دستگاه ----------
        emit(ProgressEvent("شناسایی دستگاه", "در حال شناسایی دستگاه صوتی...", null, null, 0, settings.rounds, 1, elapsed(t0), okCount, failCount, "—", "—", "—"))
        val device = DeviceInspector.collect(context)
        val deviceLine = "${device.brand} ${device.model} — اندروید ${device.androidVersion}"
        emit(ProgressEvent("شناسایی دستگاه", "گوشی شناسایی شد: $deviceLine", null, null, 0, settings.rounds, 2, elapsed(t0), okCount, failCount, "—", "—", "—", deviceLine))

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
            emit(ProgressEvent("سنجش محیط", "در حال بررسی قابلیت‌های ورودی و سطح صدای محیط...", null, null, 0, settings.rounds, 3, elapsed(t0), okCount, failCount, "—", "آماده‌سازی میکروفون", "—", deviceLine))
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

        // ---------- گام ۳: آزمایش نرخ‌ها (۳ دور خودکار هر نرخ — بدون تعامل کاربر) ----------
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

            // درصد واقعی: پایه ۵٪ (شناسایی+محیط) + سهم این نرخ از ۸۰٪ حلقه
            fun pctOf(round: Int, tryIdx: Int, roundDone: Boolean): Int {
                val roundFrac = if (roundDone) 1.0
                else (tryIdx - 1).coerceAtLeast(0).toDouble() / settings.maxTriesPerRound.toDouble()
                return (rateBase + rateSpan * ((round - 1).coerceAtLeast(0).toDouble() + roundFrac) / settings.rounds.toDouble())
                    .toInt()
            }

            emit(ProgressEvent("آزمایش نرخ‌ها", "در حال آماده‌سازی میکروفون برای نرخ $rate هرتز", ambientHint, rate, 0, settings.rounds,
                rateBase.toInt(), elapsed(t0), okCount, failCount, "در انتظار", "در انتظار", "در انتظار", deviceLine))

            var round = 0
            while (round < settings.rounds) {
                if (cancelled()) { stopCriterion = "لغو توسط کاربر"; break }
                round++
                var tryIdx = 0
                var validThisRound = false
                while (tryIdx < settings.maxTriesPerRound && !validThisRound && !cancelled()) {
                    tryIdx++
                    emit(ProgressEvent("آزمایش نرخ‌ها", "نرخ $rate هرتز — دور $round از ${settings.rounds}", ambientHint, rate, round, settings.rounds,
                        pctOf(round, tryIdx, false), elapsed(t0), okCount, failCount, "در حال دریافت Timestamp", "در حال ضبط", "در حال تحلیل", deviceLine))

                    val attempt = session.runAttempt(rate, round)
                    attempts.add(attempt)

                    if (attempt.valid) {
                        okCount++
                        validThisRound = true
                        if (attempt.timestampBasisOk && !attempt.timestampFs.isNaN()) validTs.add(attempt.timestampFs)
                        if (!attempt.empiricalFs.isNaN()) validEmp.add(attempt.empiricalFs)
                        if (settings.saveWav && firstValidWithAudio == null && session.lastAudio != null) {
                            firstValidWithAudio = attempt
                        }
                    } else {
                        failCount++
                        if (!attempt.created) creationFailures++
                        if (tryIdx < settings.maxTriesPerRound) {
                            emit(ProgressEvent("آزمایش نرخ‌ها",
                                "تلاش در دور $round نامعتبر بود؛ یک تلاش دیگر در همین دور: ${attempt.invalidReasons.firstOrNull() ?: "دلیل نامشخص"}",
                                ambientHint, rate, round, settings.rounds,
                                pctOf(round, tryIdx, false), elapsed(t0), okCount, failCount, "نامعتبر", "توقف", "ثبت شد", deviceLine))
                        }
                    }
                }
                // اگر AudioRecord اصلاً ساخته نشد، ادامه دادن بی‌فایده است
                if (attempts.isNotEmpty() && attempts.none { it.created } && creationFailures >= 2) {
                    stopCriterion = "ایجاد AudioRecord برای این نرخ $creationFailures بار ناموفق بود — این نرخ در مسیر ورودی پذیرفته نشد"
                    break
                }
                emit(ProgressEvent("آزمایش نرخ‌ها", "دور $round نرخ $rate هرتز تکمیل شد", ambientHint, rate, round, settings.rounds,
                    pctOf(round, 1, true), elapsed(t0), okCount, failCount, "ثبت شد", "توقف", "ثبت شد", deviceLine))
            }
            if (stopCriterion.isEmpty()) {
                stopCriterion = "تکمیل ${round} دور خودکار — ${validTs.size} مقدار معتبر Timestamp و ${validEmp.size} مقدار شمارش نمونه"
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
            emit(ProgressEvent("آزمایش نرخ‌ها", "نرخ $rate هرتز تکمیل شد — $stopCriterion", null, rate, round, settings.rounds,
                (rateBase + rateSpan).toInt(), elapsed(t0), okCount, failCount, "تکمیل", "توقف", "ثبت شد", deviceLine))
        }

        // ---------- گام ۴: آزمایش‌های تشخیصی پیشرفته ----------
        val diagnostics = if (settings.runDiagnostics && !cancelled()) {
            emit(ProgressEvent("تشخیص پیشرفته", "در حال بررسی منبع‌های صدا و فرمت‌ها...", null, null, 0, 1, 88, elapsed(t0), okCount, failCount, "—", "—", "—", deviceLine))
            runDiagnostics()
        } else emptyList()

        // ---------- گام ۵: نتیجه‌گیری و عدد نهایی ----------
        emit(ProgressEvent("نتیجه‌گیری", "در حال تجمیع دورها و ساخت عدد نهایی...", null, null, 0, 1, 93, elapsed(t0), okCount, failCount, "—", "—", "—", deviceLine))
        val chosenSummary = FinalResultResolver.choosePrimary(rateSummaries, device.defaultCaptureRate)
        val primaryTs = chosenSummary?.tsStats
        val primaryEmp = chosenSummary?.empStats
        val primaryDeclared = chosenSummary?.declaredRates?.firstOrNull() ?: 0
        val conclusion = ValidationPolicy.conclude(primaryTs, primaryEmp, primaryDeclared)
        val finalResult = FinalResultResolver.resolve(chosenSummary, device, settings.rounds, conclusion)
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
            minValidReps = settings.rounds,
            maxAttemptsPerRate = settings.rounds * settings.maxTriesPerRound,
            stabilityCvPct = ValidationPolicy.STABLE_CV_PCT,
            ratesTested = settings.rates,
            saveWav = settings.saveWav,
            ambientRms = ambientRms,
            activeInputDevice = activeInput,
            micPermissionGranted = device.sections.flatMap { it.rows }.any { it.label == "مجوز ضبط صدا" && it.value == "دارد" },
            cancelled = cancelled(),
            rounds = settings.rounds
        )

        emit(ProgressEvent("پایان",
            if (finalResult != null) "آزمایش کامل شد — عدد نهایی: ${finalResult.finalRateRounded} هرتز"
            else "آزمایش پایان یافت — هیچ مقدار معتبری برای عدد نهایی به دست نیامد",
            null, null, 0, 1, 100, elapsed(t0), okCount, failCount, "—", "—", "—", deviceLine))

        return ExperimentReport(
            id = reportIdStamp(),
            device = device,
            conditions = conditions,
            rates = rateSummaries,
            wavChecks = wavChecks,
            diagnostics = diagnostics,
            elapsedSeconds = elapsedSec,
            conclusion = conclusion,
            final = finalResult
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
