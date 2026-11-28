package com.example.sampleratelab.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * ابزارهای ریاضی هسته اندازه‌گیری نرخ نمونه‌برداری.
 *
 * تمام توابع این فایل «خالص» (Pure) هستند؛ یعنی به هیچ مؤلفه اندرویدی وابسته نیستند
 * و در تست‌های واحد JVM با داده‌های ساختگی معلوم اعتبارسنجی شده‌اند.
 */
object SampleRateMath {

    /** نتیجه رگرسیون خطی FramePosition بر حسب زمان (ثانیه) */
    data class RegressionResult(
        val slope: Double,      // نرخ نمونه‌برداری (فریم بر ثانیه)
        val intercept: Double,  // عرض از مبدأ (فریم در t=0)
        val r2: Double,         // ضریب تعیین؛ 1 = برازش کامل
        val n: Int              // تعداد جفت‌های (زمان، فریم) استفاده‌شده
    )

    /**
     * رگرسیون خطی با روش کمینه‌سازی مربعات (OLS):
     *
     *      Fs = slope = Σ(ti − t̄)(fi − f̄) / Σ(ti − t̄)²
     *
     * با این روش اثر نوسان‌های جزئی زمان‌بندی و پرش‌های کوچک Timestamp
     * در مقایسه با روش دو نقطه‌ای (اختلاف آخرین و اولین نقطه) به‌مراتب کمتر است.
     * R² برای گزارش کیفیت برازش محاسبه می‌شود.
     */
    fun linearRegression(t: DoubleArray, f: DoubleArray): RegressionResult? {
        if (t.size != f.size || t.size < 2) return null
        val n = t.size
        val tBar = t.average()
        val fBar = f.average()
        var sxy = 0.0
        var sxx = 0.0
        for (i in 0 until n) {
            val dt = t[i] - tBar
            sxy += dt * (f[i] - fBar)
            sxx += dt * dt
        }
        if (sxx <= 0.0) return null
        val slope = sxy / sxx
        val intercept = fBar - slope * tBar
        var ssRes = 0.0
        var ssTot = 0.0
        for (i in 0 until n) {
            val pred = slope * t[i] + intercept
            ssRes += (f[i] - pred) * (f[i] - pred)
            ssTot += (f[i] - fBar) * (f[i] - fBar)
        }
        val r2 = if (ssTot > 0.0) 1.0 - ssRes / ssTot else Double.NaN
        return RegressionResult(slope, intercept, r2, n)
    }

    /**
     * روش دو نقطه‌ای (اندپوینت): Fs = (f2 − f1) / ((t2 − t1) / 1e9)
     * ورودی بر حسب نانوثانیه است و خروجی فریم بر ثانیه.
     * این روش فقط به‌عنوان «مقایسه» با رگرسیون گزارش می‌شود، نه مبنای اصلی.
     */
    fun endpointRate(frame1: Long, timeNs1: Long, frame2: Long, timeNs2: Long): Double {
        val dt = (timeNs2 - timeNs1) / 1_000_000_000.0
        if (dt <= 0.0) return Double.NaN
        return (frame2 - frame1) / dt
    }

    /** درصد اختلاف نسبی دو مقدار نسبت به مرجع: 100 * (value − reference) / reference */
    fun deviationPercent(value: Double, reference: Double): Double {
        if (reference.isNaN() || reference == 0.0 || value.isNaN()) return Double.NaN
        return 100.0 * (value - reference) / reference
    }

    /** اختلاف مطلق نسبی (درصد) بین دو اندازه‌گیری */
    fun relativeDifferencePct(a: Double, b: Double): Double {
        if (a.isNaN() || b.isNaN() || (a == 0.0 && b == 0.0)) return Double.NaN
        val mean = (a + b) / 2.0
        if (mean == 0.0) return Double.NaN
        return 100.0 * abs(a - b) / abs(mean)
    }

    /** قالب‌بندی عدد با تعداد اعشار مشخص (Locale.US تا در CSV/PDF نقطه اعشار حفظ شود) */
    fun fmt(v: Double, decimals: Int = 2): String {
        if (v.isNaN() || v.isInfinite()) return "—"
        return String.format(Locale.US, "%.${decimals}f", v)
    }
}

/**
 * آماره‌های توصیفی برای مجموعه‌ای از اندازه‌گیری‌های نرخ.
 *
 * فرض آماری فاصله اطمینان: نمونه‌های اندازه‌گیری تقریباً مستقل و
 * توزیع آن‌ها تقریباً نرمال است؛ برای n کوچک از کوانتایل t-استیودنت
 * (جدول ثابت) و برای n > 30 از تقریب نرمال (1.96) استفاده می‌شود.
 */
object Statistics {

    data class Summary(
        val count: Int,
        val mean: Double,
        val median: Double,
        val min: Double,
        val max: Double,
        val std: Double,        // انحراف معیار نمونه‌ای (مخرج n−1)
        val cvPct: Double,      // ضریب تغییرات = std / mean × 100
        val range: Double,      // دامنه تغییرات = max − min
        val ci95Low: Double,    // کران پایین فاصله اطمینان ۹۵٪
        val ci95High: Double,   // کران بالای فاصله اطمینان ۹۵٪
        val devFromRequestedPct: Double, // درصد اختلاف میانگین با نرخ درخواستی
        val devFromDeclaredPct: Double   // درصد اختلاف میانگین با نرخ اعلام‌شده
    )

    // کوانتایل t(0.975, df) برای df = 1..30 (جدول استاندارد)
    private val T975 = doubleArrayOf(
        12.706, 4.303, 3.182, 2.776, 2.571, 2.447, 2.365, 2.306, 2.262, 2.228,
        2.201, 2.179, 2.160, 2.145, 2.131, 2.120, 2.110, 2.101, 2.093, 2.086,
        2.080, 2.074, 2.069, 2.064, 2.060, 2.056, 2.052, 2.049, 2.045, 2.042
    )

    fun tQuantile975(df: Int): Double =
        if (df < 1) Double.NaN
        else if (df <= 30) T975[df - 1]
        else 1.960

    /**
     * محاسبه آماره‌ها روی مقادیر معتبر.
     * requestedRate و declaredRate ممکن است NaN باشند (در دسترس نیست).
     */
    fun summarize(
        values: List<Double>,
        requestedRate: Double = Double.NaN,
        declaredRate: Double = Double.NaN
    ): Summary? {
        val v = values.filter { !it.isNaN() && !it.isInfinite() }
        if (v.isEmpty()) return null
        val n = v.size
        val mean = v.sum() / n
        val median = median(v)
        val min = v.min()
        val max = v.max()
        val std = if (n > 1) sqrt(v.sumOf { (it - mean) * (it - mean) } / (n - 1)) else 0.0
        val cv = if (mean != 0.0) 100.0 * std / abs(mean) else Double.NaN
        val t = tQuantile975(n - 1)
        val half = if (mean.isFinite()) t * std / sqrt(n.toDouble()) else Double.NaN
        return Summary(
            count = n,
            mean = mean,
            median = median,
            min = min,
            max = max,
            std = std,
            cvPct = cv,
            range = max - min,
            ci95Low = mean - half,
            ci95High = mean + half,
            devFromRequestedPct = SampleRateMath.deviationPercent(mean, requestedRate),
            devFromDeclaredPct = SampleRateMath.deviationPercent(mean, declaredRate)
        )
    }

    fun median(values: List<Double>): Double {
        val s = values.sorted()
        val n = s.size
        return if (n == 0) Double.NaN
        else if (n % 2 == 1) s[n / 2]
        else (s[n / 2 - 1] + s[n / 2]) / 2.0
    }
}
