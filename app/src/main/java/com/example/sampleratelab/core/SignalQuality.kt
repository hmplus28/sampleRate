package com.example.sampleratelab.core

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * تحلیل کیفیت سیگنال ورودی PCM (16-bit) به‌صورت جریانی (Streaming).
 *
 * داده‌ها به‌صورت Short با نرمال‌سازی به بازه [−1, +1] تحلیل می‌شوند
 * (تقسیم بر 32768). تمام محاسبات در یک پاس روی بافرها انجام می‌شود
 * تا نیازی به نگهداری کل صدا در حافظه نباشد.
 *
 * شاخص‌ها و روش محاسبه هرکدام:
 *  - RMS = √(Σx²/N)                    : سطح مؤثر صدا
 *  - Peak = max|x|                     : بیشینه دامنه
 *  - Clipping% = N(|x| ≥ 0.9999) / N   : درصد نمونه‌های بریده (اشباع)
 *  - DC Offset = mean(x)               : بایاس DC (باید نزدیک صفر باشد)
 *  - Silence% = N(|x| < 0.01) / N      : درصد نمونه‌های زیر آستانه سکوت (≈ −40dBFS)
 *  - ZeroFrames% = N(x = 0) / N        : درصد فریم‌های دقیقاً صفر
 *  - تغییرات سطح: RMS هر پنجره ۲۰۰ میلی‌ثانیه و نسبت تغییرات آن
 *
 * محدودیت‌ها:
 *  - SNR قطعی میکروفون بدون منبع صوت مرجع و کالیبراسیون قابل اندازه‌گیری نیست؛
 *    در اینجا فقط «نسبت سطح فعال به سطح سکوت» به‌صورت تخمینی و مشروط گزارش می‌شود.
 *  - آستانه سکوت 0.01 دلخواه و متناسب با محیط است؛ مقدار مطلق نیست.
 */
class SignalQualityAnalyzer(
    private val sampleRate: Int,
    private val silenceThreshold: Double = 0.01,
    private val clipThreshold: Double = 32766.0 / 32768.0,
    private val windowMs: Long = 200
) {
    data class QualityMetrics(
        val rms: Double,
        val peak: Double,
        val clipPct: Double,
        val dcOffset: Double,
        val silencePct: Double,
        val zeroFramesPct: Double,
        val frames: Long,
        val windowRms: List<Double>,       // RMS هر پنجره زمانی
        val levelVariationPct: Double,     // 100 × (بیشینه − کمینه) / بیشینه RMS پنجره‌ها
        val quietToActiveRatioDb: Double   // تخمین: 20log10(RMS پنجره فعال / RMS پنجره ساکت)
    )

    private var sum = 0.0
    private var sumSq = 0.0
    private var peak = 0.0
    private var clipCount = 0L
    private var silenceCount = 0L
    private var zeroCount = 0L
    private var frames = 0L
    private val windowRms = ArrayList<Double>()
    private var winSumSq = 0.0
    private var winCount = 0L
    private val winSize = maxOf(1L, sampleRate.toLong() * windowMs / 1000L)

    fun feed(buffer: ShortArray, offset: Int = 0, length: Int = buffer.size) {
        for (i in offset until offset + length) {
            val x = buffer[i] / 32768.0
            val ax = abs(x)
            sum += x
            sumSq += x * x
            if (ax > peak) peak = ax
            if (ax >= clipThreshold) clipCount++
            if (ax < silenceThreshold) silenceCount++
            if (buffer[i].toInt() == 0) zeroCount++
            frames++
            winSumSq += x * x
            winCount++
            if (winCount >= winSize) {
                windowRms.add(sqrt(winSumSq / winCount))
                winSumSq = 0.0
                winCount = 0
            }
        }
    }

    fun result(): QualityMetrics? {
        if (frames == 0L) return null
        val n = frames.toDouble()
        val rms = sqrt(sumSq / n)
        val winOk = windowRms.filter { it > 0.0 }
        val levelVar = if (winOk.size >= 2 && winOk.max() > 0.0) {
            100.0 * (winOk.max() - winOk.min()) / winOk.max()
        } else Double.NaN
        // نسبت سطح فعال به ساکت: پنجره‌های بالای 10مک درصدیل در برابر 10مک درصدیل پایین
        val qDb = if (winOk.size >= 5) {
            val sorted = winOk.sorted()
            val k = maxOf(1, sorted.size / 10)
            val quiet = sorted.take(k).average()
            val active = sorted.takeLast(k).average()
            if (quiet > 0.0 && active > 0.0) 20.0 * kotlin.math.log10(active / quiet) else Double.NaN
        } else Double.NaN
        return QualityMetrics(
            rms = rms,
            peak = peak,
            clipPct = 100.0 * clipCount / n,
            dcOffset = sum / n,
            silencePct = 100.0 * silenceCount / n,
            zeroFramesPct = 100.0 * zeroCount / n,
            frames = frames,
            windowRms = windowRms.toList(),
            levelVariationPct = levelVar,
            quietToActiveRatioDb = qDb
        )
    }
}
