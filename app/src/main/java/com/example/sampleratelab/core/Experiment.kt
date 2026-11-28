package com.example.sampleratelab.core

/**
 * مدل‌های داده آزمایش و سیاست اعتبارسنجی/طبقه‌بندی.
 *
 * مهم‌ترین اصل: چهار مفهوم زیر همیشه جدا نگه داشته می‌شوند:
 *  A) نرخ درخواستی (Requested)      — پارامتر ورودی AudioRecord
 *  B) نرخ جریان ضبط (Capture Stream) — آنچه واقعاً به اپ تحویل شده است
 *     (اعلام AudioRecord + اندازه‌گیری مستقل Timestamp + شمارش نمونه)
 *  C) نرخ فایل WAV                  — مقدار خوانده‌شده از هدر فایل
 *  D) نرخ خام ADC                   — از API استاندارد قابل تعیین نیست و
 *     در هیچ‌جای گزارش با موارد بالا یکی گرفته نمی‌شود.
 */

/** نتیجه یک تلاش (یک بار ضبط) روی یک نرخ مشخص */
data class AttemptResult(
    val requestedRate: Int,
    val attemptNo: Int,
    val source: String,
    val channels: Int,
    val encoding: String,
    val created: Boolean,
    val initError: String?,
    val declaredRate: Int,
    val minBufferSize: Int,
    val started: Boolean,
    val warmupSeconds: Double,
    val measuredSeconds: Double,
    val framesRead: Long,
    val empiricalFs: Double,
    val tsAccepted: Int,
    val tsRejected: Int,
    val tsNotes: List<String>,
    val tsMonotonic: Boolean,
    val timestampFs: Double,
    val timestampR2: Double,
    val endpointFs: Double,
    val zeroReads: Int,
    val negativeReads: Int,
    val quality: SignalQualityAnalyzer.QualityMetrics?,
    val timestampBasisOk: Boolean,
    val valid: Boolean,
    val invalidReasons: List<String>,
    /** سری زمانی جفت‌های Timestamp معتبر برای رسم نمودار پایداری (ثانیه نسبی، فریم) */
    val tsSeriesT: List<Double> = emptyList(),
    val tsSeriesF: List<Double> = emptyList()
)

/** خلاصه آماری و طبقه‌بندی یک نرخ پس از چند تکرار */
data class RateSummary(
    val requestedRate: Int,
    val attempts: List<AttemptResult>,
    val validCount: Int,
    val invalidCount: Int,
    val declaredRates: List<Int>,
    val tsStats: Statistics.Summary?,
    val empStats: Statistics.Summary?,
    val agreementPct: Double,      // اختلاف نسبی میانگین دو روش
    val stopCriterion: String,
    val rateClass: String,
    val stability: String
)

/** شرایط اجرای آزمایش (برای تکرارپذیری گزارش) */
data class ExperimentConditions(
    val startedAtEpochMs: Long,
    val finishedAtEpochMs: Long,
    val appVersionName: String,
    val appVersionCode: Long,
    val audioSource: String,
    val channels: Int,
    val encoding: String,
    val attemptDurationMs: Long,
    val warmupMs: Long,
    val minValidReps: Int,
    val maxAttemptsPerRate: Int,
    val stabilityCvPct: Double,
    val ratesTested: List<Int>,
    val saveWav: Boolean,
    val ambientRms: Double,
    val activeInputDevice: String,
    val micPermissionGranted: Boolean,
    val cancelled: Boolean,
    /** تعداد دورهای خودکار هر نرخ (پیش‌فرض ۳ — بدون تعامل کاربر) */
    val rounds: Int = 3
)

/** نتیجه مقایسه فایل WAV ذخیره‌شده با جریان ضبط */
data class WavCheckResult(
    val fileName: String,
    val requestedRate: Int,
    val streamDeclaredRate: Int,
    val streamMeasuredFs: Double,
    val wav: Wav.WavInfo,
    val headerVsStreamDeclaredPct: Double,
    val headerVsStreamMeasuredPct: Double,
    val framesConsistentWithStream: Boolean,
    val resamplingSuspected: Boolean,
    val note: String
)

/** نتیجه‌گیری نهایی — فقط بر اساس شواهد معتبر */
data class Conclusion(
    val code: String,   // HIGH_STREAM_CONFIDENCE / MEDIUM / UNSTABLE / INSUFFICIENT / NO_STREAM
    val label: String,  // عنوان کوتاه فارسی
    val text: String,   // توضیح کامل فارسی
    val adcNote: String
)

/** نتیجه یک آزمایش تشخیصی پیشرفته (منبع صدا / کانال / فرمت) */
data class DiagnosticResult(
    val name: String,
    val category: String,   // "منبع صدا" / "کانال" / "فرمت"
    val created: Boolean,
    val declaredRate: Int,
    val timestampFs: Double,
    val empiricalFs: Double,
    val timestampBasisOk: Boolean,
    val note: String
)

/** گزارش کامل یک اجرای آزمایش */
data class ExperimentReport(
    val id: String,
    val device: DeviceInspector.DeviceReport,
    val conditions: ExperimentConditions,
    val rates: List<RateSummary>,
    val wavChecks: List<WavCheckResult>,
    val diagnostics: List<DiagnosticResult>,
    val elapsedSeconds: Double,
    val conclusion: Conclusion,
    /** عدد نهایی نمایشی از تجمیع دورهای خودکار (null = هیچ مقدار معتبری نبود) */
    val final: FinalResult? = null
)

/**
 * عدد نهایی نمایشی — حاصل تجمیع ۳ دور خودکار.
 * این کلاس فقط «نمایش» را ساختار می‌دهد؛ هر عدد از آماره‌های واقعی می‌آید
 * و مبنا و سطح اطمینان صراحتاً همراه آن ذخیره می‌شود.
 */
data class FinalResult(
    val roundsCompleted: Int,       // تعداد دورهای خودکار اجرا‌شده
    val primaryRate: Int,           // نرخ مرجع انتخاب‌شده (مثلاً نرخ پیش‌فرض دستگاه)
    val finalRateHz: Double,        // عدد نهایی (میانگین مقادیر معتبر دورها)
    val finalRateRounded: Int,      // عدد نهایی گردشده به هرتز صحیح برای نمایش
    val valueCount: Int,            // تعداد مقادیر معتبر شرکت‌کننده در میانگین
    val empMeanHz: Double,          // میانگین روش شمارش مستقل (برای مقایسه؛ NaN = موجود نیست)
    val agreementPct: Double,       // اختلاف نسبی دو روش (NaN = موجود نیست)
    val cvPct: Double,              // پراکندگی دورها (CV)
    val confidenceCode: String,     // کد نتیجه‌گیری (HIGH_STREAM_CONFIDENCE و...)
    val confidenceLabel: String,    // برچسب فارسی سطح اطمینان
    val basisText: String,          // مبنای شفاف انتخاب این عدد
    val deviceLine: String          // «Xiaomi Redmi 9T — Android 10 (API 29)»
)

/**
 * انتخاب نرخ مرجع و ساخت عدد نهایی از تجمیع دورها — توابع خالص و قابل تست.
 *
 * قاعده انتخاب نرخ مرجع (به ترتیب):
 *  ۱. نرخی که برابر نرخ پیش‌فرض مسیر ضبط دستگاه است (نرخ «خودِ» دستگاه)
 *  ۲. نرخ ۴۸۰۰۰ هرتز
 *  ۳. نرخی با بیشترین تعداد مقدار معتبر و کمترین پراکندگی
 */
object FinalResultResolver {

    fun choosePrimary(rates: List<RateSummary>, defaultCaptureRate: Int): RateSummary? {
        val candidates = rates.filter { it.tsStats != null || it.empStats != null }
        if (candidates.isEmpty()) return null
        val byRate = candidates.associateBy { it.requestedRate }
        return byRate[defaultCaptureRate]
            ?: byRate[48000]
            ?: candidates.sortedWith(
                compareByDescending<RateSummary> { it.validCount }
                    .thenBy { it.tsStats?.cvPct ?: it.empStats?.cvPct ?: Double.MAX_VALUE }
            ).first()
    }

    fun resolve(
        chosen: RateSummary?,
        device: DeviceInspector.DeviceReport,
        rounds: Int,
        conclusion: Conclusion
    ): FinalResult? {
        chosen ?: return null
        val ts = chosen.tsStats
        val emp = chosen.empStats
        if (ts == null && emp == null) return null
        val mean = ts?.mean ?: emp!!.mean
        val cv = ts?.cvPct ?: emp!!.cvPct
        val basis = buildString {
            append("میانگین ")
            append(ts?.count ?: emp!!.count)
            append(" مقدار معتبر از ")
            append(rounds)
            append(" دور اندازه‌گیری خودکار برای نرخ درخواستی ")
            append(chosen.requestedRate)
            append(" هرتز (")
            append(if (ts != null) "مبنای رگرسیون AudioTimestamp" else "مبنای شمارش مستقل نمونه‌ها")
            if (device.defaultCaptureRate == chosen.requestedRate) {
                append(" — برابر نرخ پیش‌فرض مسیر ضبط این دستگاه")
            }
            append(")")
        }
        return FinalResult(
            roundsCompleted = rounds,
            primaryRate = chosen.requestedRate,
            finalRateHz = mean,
            finalRateRounded = Math.round(mean).toInt(),
            valueCount = ts?.count ?: emp!!.count,
            empMeanHz = emp?.mean ?: Double.NaN,
            agreementPct = chosen.agreementPct,
            cvPct = cv,
            confidenceCode = conclusion.code,
            confidenceLabel = conclusion.label,
            basisText = basis,
            deviceLine = "${device.brand} ${device.model} — Android ${device.androidVersion} (API ${device.apiLevel})"
        )
    }
}

/**
 * سیاست اعتبارسنجی هر تلاش و طبقه‌بندی نتیجه.
 * همه آستانه‌ها ثابت و مستند هستند تا در گزارش قابل استناد باشند.
 */
object ValidationPolicy {

    /** حداقل جفت‌های Timestamp معتبر برای پذیرش مبنای Timestamp */
    const val MIN_TIMESTAMP_PAIRS = 10

    /** حداقل پوشش فریم نسبت به (نرخ اعلام‌شده × مدت) — زیر آن احتمال underrun */
    const val MIN_FRAME_COVERAGE = 0.90

    /** آستانه ضریب تغییرات (درصد) برای اعلام پایداری نتایج یک نرخ */
    const val STABLE_CV_PCT = 0.5

    /** آستانه اختلاف مجاز بین دو روش (درصد) برای اطمینان بالا */
    const val AGREEMENT_HIGH_PCT = 1.0

    /** آستانه اختلاف مجاز بین دو روش برای اطمینان متوسط */
    const val AGREEMENT_MEDIUM_PCT = 3.0

    /** آستانه اختلاف نرخ اندازه‌گیری‌شده با نرخ اعلام‌شده که نتیجه را مشکوک می‌کند */
    const val SUSPICIOUS_DECLARED_DIFF_PCT = 5.0

    /**
     * اعتبارسنجی یک تلاش؛ فهرست دلایل نامعتبر بودن را برمی‌گرداند
     * (فهرست خالی = معتبر).
     */
    fun validate(a: AttemptResult): List<String> {
        val reasons = mutableListOf<String>()
        if (!a.created) reasons.add("ایجاد AudioRecord ناموفق بود${a.initError?.let { ": $it" } ?: ""}")
        if (!a.started) reasons.add("شروع ضبط آغاز نشد یا وضعیت RECORDING تأیید نشد")
        if (a.framesRead <= 0L) reasons.add("هیچ فریمی دریافت نشد")
        if (a.negativeReads > 0) reasons.add("خطای خواندن AudioRecord (${a.negativeReads} مورد مقدار منفی)")
        val expected = a.declaredRate.toDouble() * a.measuredSeconds
        if (a.declaredRate > 0 && expected > 0 && a.framesRead < MIN_FRAME_COVERAGE * expected) {
            val coverage = 100.0 * a.framesRead / expected
            reasons.add(
                "پوشش فریم ${SampleRateMath.fmt(coverage, 1)}٪ از مقدار مورد انتظار؛ احتمال underrun یا گم‌شدن داده"
            )
        }
        if (a.measuredSeconds < 0.5) reasons.add("مدت اندازه‌گیری بیش از حد کوتاه (${a.measuredSeconds}s)")
        if (a.timestampFs.isNaN() && a.empiricalFs.isNaN()) {
            reasons.add("هیچ‌یک از روش‌های اندازه‌گیری مقدار معتبر تولید نکردند")
        }
        return reasons
    }

    /** طبقه‌بندی نرخ یک مسیر نسبت به درخواست — صرفاً توصیف وضعیت، نه اثبات نرخ ADC */
    fun classifyRate(requested: Int, declared: Int, created: Boolean): String = when {
        !created -> "ایجاد ناموفق — احتمالاً این نرخ در مسیر ورودی این دستگاه پذیرفته نمی‌شود"
        declared == requested -> "پذیرفته‌شده به‌صورت اعلامی (نرخ اعلام‌شده برابر درخواست)"
        declared > 0 -> "نرخ توافق‌شده متفاوت از درخواستی ($declared به‌جای $requested) — احتمال تبدیل نرخ در HAL/DSP یا انتخاب نزدیک‌ترین نرخ پشتیبانی‌شده"
        else -> "نرخ اعلام‌شده در دسترس نیست"
    }

    /** وضعیت پایداری نتایج یک نرخ */
    fun stabilityLabel(tsStats: Statistics.Summary?): String = when {
        tsStats == null -> "بدون مبنای Timestamp معتبر"
        tsStats.cvPct <= STABLE_CV_PCT -> "پایدار (CV=${SampleRateMath.fmt(tsStats.cvPct)}٪)"
        else -> "ناپایدار (CV=${SampleRateMath.fmt(tsStats.cvPct)}٪ > ${STABLE_CV_PCT}٪)"
    }

    /**
     * نتیجه‌گیری نهایی آزمایش.
     * هیچ‌گاه نرخ ADC را اعلام نمی‌کند؛ فقط سطح اطمینان درباره نرخ جریان ضبط.
     */
    fun conclude(
        tsStats: Statistics.Summary?,
        empStats: Statistics.Summary?,
        declaredRate: Int
    ): Conclusion {
        val adc = "نرخ خام ADC میکروفون از طریق APIهای استاندارد اندروید مستقیماً قابل مشاهده نیست؛ " +
            "زیرساخت صوتی (Audio HAL / DSP) ممکن است تبدیل نرخ انجام داده باشد. " +
            "بنابراین نتایج این آزمایش، نرخ جریان تحویل‌شده به اپلیکیشن را توصیف می‌کند و " +
            "به‌تنهایی شاهدی برای نرخ سخت‌افزاری ADC نیست."
        val agreement = if (tsStats != null && empStats != null) {
            SampleRateMath.relativeDifferencePct(tsStats.mean, empStats.mean)
        } else Double.NaN

        return when {
            tsStats == null && empStats == null -> Conclusion(
                "NO_STREAM", "داده کافی برای نتیجه‌گیری وجود ندارد",
                "هیچ اندازه‌گیری معتبری از هیچ روشی به دست نیامد؛ نتیجه‌گیری درباره نرخ جریان ضبط ممکن نیست.",
                adc
            )
            tsStats == null -> Conclusion(
                "MEDIUM", "نرخ جریان با اطمینان متوسط (فقط شمارش نمونه)",
                "مبنای AudioTimestamp کافی نبود؛ تنها روش شمارش نمونه نتیجه داد. " +
                    "میانگین نرخ تجربی ${SampleRateMath.fmt(empStats!!.mean, 1)}Hz با CV=${SampleRateMath.fmt(empStats.cvPct)}٪.",
                adc
            )
            tsStats.cvPct <= STABLE_CV_PCT &&
                (agreement.isNaN() || agreement <= AGREEMENT_HIGH_PCT) -> {
                val susp = if (declaredRate > 0 &&
                    SampleRateMath.relativeDifferencePct(tsStats.mean, declaredRate.toDouble()) > SUSPICIOUS_DECLARED_DIFF_PCT
                ) " با این حال اختلاف با نرخ اعلام‌شده سیستم بیش از آستانه است و نتیجه «مشوک» علامت‌گذاری می‌شود." else ""
                Conclusion(
                    "HIGH_STREAM_CONFIDENCE", "نرخ جریان ضبط با اطمینان بالا اندازه‌گیری شد",
                    "رگرسیون AudioTimestamp و شمارش نمونه در محدوده توافق هستند " +
                        "(اختلاف روش‌ها ${SampleRateMath.fmt(agreement)}٪، CV=${SampleRateMath.fmt(tsStats.cvPct)}٪). " +
                        "میانگین نرخ جریان تحویلی حدود ${SampleRateMath.fmt(tsStats.mean, 1)}Hz.$susp",
                    adc
                )
            }
            tsStats.cvPct <= 1.5 && (agreement.isNaN() || agreement <= AGREEMENT_MEDIUM_PCT) -> Conclusion(
                "MEDIUM", "نرخ جریان ضبط با اطمینان متوسط اندازه‌گیری شد",
                "پراکندگی نتایج در محدوده قابل قبول اما بیش از آستانه اطمینان بالا است " +
                    "(CV=${SampleRateMath.fmt(tsStats.cvPct)}٪، اختلاف روش‌ها ${SampleRateMath.fmt(agreement)}٪).",
                adc
            )
            else -> Conclusion(
                "UNSTABLE", "نتایج ناپایدار هستند",
                "پراکندگی اندازه‌گیری‌ها یا اختلاف روش‌ها بیش از آستانه است " +
                    "(CV=${if (tsStats != null) SampleRateMath.fmt(tsStats.cvPct) else "—"}٪، " +
                    "اختلاف روش‌ها ${SampleRateMath.fmt(agreement)}٪). یافته‌ها باید با تکرار آزمایش در شرایط بهتر تأیید شوند.",
                adc
            )
        }
    }
}
