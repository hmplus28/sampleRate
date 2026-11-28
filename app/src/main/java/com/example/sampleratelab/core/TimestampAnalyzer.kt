package com.example.sampleratelab.core

/**
 * تحلیل‌گر AudioTimestamp.
 *
 * ورودی: جفت‌های (زمان نانوثانیه، شماره فریم) که در فواصل منظم از
 * AudioRecord.getTimestamp(TIMEBASE_MONOTONIC) خوانده شده‌اند.
 *
 * خروجی: جفت‌های معتبر، فهرست علت‌های رد شدن، نرخ حاصل از رگرسیون خطی،
 * نرخ حاصل از روش دو نقطه‌ای و ضریب تعیین.
 *
 * قواعد اعتبار جفت‌ها:
 *  1) زمان باید اکید اضافه‌رونده باشد (Δt > 0) — تکراری یا عقب‌گرد رد می‌شود.
 *  2) شماره فریم باید نامنقی و غیرکاهشی باشد؛ جفت‌های تکراری (Δf = 0 همراه Δt > 0)
 *     به معنای عدم به‌روزرسانی موقعیت فریم است و رد می‌شود.
 *  3) پرش ناسازگار: اگر نرخ لحظه‌ای بین دو جفت متوالی (Δf/Δt) بیش از
 *     حد مجاز (پیش‌فرض ±۲۰٪ نسبت به نرخ اعلام‌شده مسیر) فاصله داشته باشد،
 *     جفت جدید به‌عنوان پرش مشکوک رد می‌شود تا رگرسیون خراب نشود.
 *  4) جفت اول به‌عنوان مبدأ پذیرفته می‌شود (نرخ لحظه‌ای برای آن تعریف ندارد).
 */
object TimestampAnalyzer {

    data class Result(
        val acceptedT: List<Double>,     // زمان بر حسب ثانیه (نسبت به اولین نمونه معتبر)
        val acceptedF: List<Double>,     // شماره فریم متناظر
        val acceptedCount: Int,
        val rejectedCount: Int,
        val rejectionNotes: List<String>, // خلاصه علل رد شدن (گزارش‌پذیر)
        val regression: SampleRateMath.RegressionResult?,
        val endpointFs: Double,
        val monotonic: Boolean
    )

    data class Config(
        val minIntervalMs: Long = 80L,       // حداقل فاصله مجاز بین دو نمونه‌گیری
        val declaredRateForGuard: Int = 0,   // نرخ اعلام‌شده برای محافظ پرش (0 = بدون محافظ)
        val jumpTolerance: Double = 0.20     // تلورانس ±۲۰٪ برای نرخ لحظه‌ای
    )

    fun analyze(raw: List<Pair<Long, Long>>, cfg: Config = Config()): Result {
        val notes = mutableListOf<String>()
        val acceptedT = ArrayList<Double>(raw.size)
        val acceptedF = ArrayList<Double>(raw.size)
        var rejected = 0
        var lastT = -1L
        var lastF = -1L
        var monotonic = true
        var first = true

        for ((tNs, f) in raw) {
            if (f < 0) {
                rejected++; notes.add("فریم منفی ($f) در t=$tNs")
                continue
            }
            if (tNs <= 0) {
                rejected++; notes.add("زمان نامعتبر ($tNs)")
                continue
            }
            if (!first) {
                val dtNs = tNs - lastT
                val df = f - lastF
                if (dtNs < 0) {
                    rejected++; monotonic = false
                    notes.add("عقب‌گرد زمان (${dtNs / 1_000_000}ms)")
                    continue
                }
                if (dtNs == 0L) {
                    rejected++; notes.add("زمان تکراری در f=$f")
                    continue
                }
                if (dtNs < cfg.minIntervalMs * 1_000_000L) {
                    rejected++; notes.add("فاصله کمتر از حد مجاز (${dtNs / 1_000_000}ms)")
                    continue
                }
                if (df < 0) {
                    rejected++; monotonic = false
                    notes.add("عقب‌گرد فریم ($df)")
                    continue
                }
                if (df == 0L) {
                    rejected++; notes.add("فریم بدون تغییر ($f)")
                    continue
                }
                if (cfg.declaredRateForGuard > 0) {
                    val instRate = df * 1_000_000_000.0 / dtNs
                    val r = cfg.declaredRateForGuard.toDouble()
                    if (instRate < r * (1 - cfg.jumpTolerance) || instRate > r * (1 + cfg.jumpTolerance)) {
                        rejected++
                        notes.add(
                            "پرش مشکوک: نرخ لحظه‌ای ${SampleRateMath.fmt(instRate, 0)}Hz " +
                                "خارج از محدوده مجاز نسبت به نرخ اعلام‌شده ${r}Hz"
                        )
                        continue
                    }
                }
            }
            acceptedT.add(tNs / 1_000_000_000.0)
            acceptedF.add(f.toDouble())
            lastT = tNs
            lastF = f
            first = false
        }

        // نرمال‌سازی زمان نسبت به اولین نقطه معتبر (برای پایداری عددی رگرسیون)
        val t0 = acceptedT.firstOrNull() ?: 0.0
        val tn = acceptedT.map { it - t0 }

        val regression = if (acceptedT.size >= 3) {
            SampleRateMath.linearRegression(tn.toDoubleArray(), acceptedF.toDoubleArray())
        } else null

        val endpoint = if (acceptedT.size >= 2) {
            val a = acceptedF[0].toLong()
            val b = acceptedF.last().toLong()
            val t1 = (t0 * 1_000_000_000.0).toLong()
            val t2 = (acceptedT.last() * 1_000_000_000.0).toLong()
            SampleRateMath.endpointRate(a, t1, b, t2)
        } else Double.NaN

        // خلاصه علل رد شدن
        val summaryNotes = if (notes.size > 6) {
            val distinct = notes.map { it.substringBefore("(").trim() }.groupingBy { it }.eachCount()
            distinct.entries.sortedByDescending { it.value }.take(4)
                .map { "${it.key} ×${it.value}" } + "و ${notes.size - 4} مورد دیگر"
        } else notes

        return Result(
            acceptedT = tn,
            acceptedF = acceptedF,
            acceptedCount = acceptedT.size,
            rejectedCount = rejected,
            rejectionNotes = summaryNotes,
            regression = regression,
            endpointFs = endpoint,
            monotonic = monotonic
        )
    }
}
