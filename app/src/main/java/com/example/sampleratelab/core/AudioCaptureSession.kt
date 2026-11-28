package com.example.sampleratelab.core

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.SystemClock
import java.util.Locale

/**
 * موتور ضبط و اندازه‌گیری: یک «تلاش» کامل روی یک نرخ درخواستی.
 *
 * جریان کار هر تلاش:
 *  1) ساخت AudioRecord با نرخ درخواستی (و ثبت موفقیت/خطای ساخت)
 *  2) بررسی وضعیت INITIALIZED و خواندن نرخ اعلام‌شده (audioRecord.sampleRate)
 *  3) شروع ضبط و تأیید وضعیت RECORDING
 *  4) Warm-up (دور ریخته می‌شود؛ زمان آن جدا ثبت می‌گردد)
 *  5) حلقه اصلی: خواندن بافرها، شمارش فریم‌ها، نمونه‌گیری AudioTimestamp
 *     هر ~۱۰۰ میلی‌ثانیه، تحلیل جریانی کیفیت سیگنال
 *  6) توقف و آزادسازی AudioRecord در تمام مسیرها (finally)
 *
 * نکته مهم: موفقیت INITIALIZED به معنای نرخ سخت‌افزاری ADC نیست؛
 * فقط یعنی مسیر نرم‌افزاری با این نرخ (پس از تبدیل احتمالی) قابل ارائه است.
 */
class AudioCaptureSession(
    private val source: Int = MediaRecorder.AudioSource.MIC,
    private val warmupMs: Long = 300,
    private val durationMs: Long = 2500,
    private val keepAudio: Boolean = false,
    private val cancelled: () -> Boolean = { false }
) {

    var lastAudio: ByteArray? = null
        private set

    /** یک تلاش اندازه‌گیری کامل */
    fun runAttempt(requestedRate: Int, attemptNo: Int, channels: Int = 1): AttemptResult {
        val channelMask = if (channels >= 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        var record: AudioRecord? = null
        var created = false
        var initError: String? = null
        var declaredRate = 0
        var minBufferSize = -1
        var started = false
        var framesRead = 0L
        var zeroReads = 0
        var negativeReads = 0
        var warmupSeconds = 0.0
        var measuredSeconds = 0.0
        var quality: SignalQualityAnalyzer.QualityMetrics? = null
        var tsPairs: List<Pair<Long, Long>> = emptyList()
        var audioChunks: MutableList<ShortArray>? = if (keepAudio) mutableListOf() else null
        var audioFrames = 0L
        val maxKeepFrames = requestedRate.toLong() * 10 // حداکثر ۱۰ ثانیه برای فایل نمونه

        try {
            minBufferSize = AudioRecord.getMinBufferSize(requestedRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            if (minBufferSize <= 0) {
                initError = "AudioRecord.getMinBufferSize مقدار نامعتبر برگرداند ($minBufferSize)"
            } else {
                val bufferBytes = (minBufferSize * 2).coerceIn(4096, 1 shl 21)
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(requestedRate)
                    .setChannelMask(channelMask)
                    .build()
                record = AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .build()
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    initError = "وضعیت AudioRecord پس از ساخت: ${record.state} (STATE_UNINITIALIZED=1)"
                    record.release()
                    record = null
                } else {
                    created = true
                    declaredRate = record.sampleRate
                }
            }
        } catch (t: Throwable) {
            initError = "استثنا هنگام ساخت AudioRecord: ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}"
            try { record?.release() } catch (e: Exception) {}
            record = null
        }

        if (created && record != null) {
            val analyzer = SignalQualityAnalyzer(requestedRate)
            val ts = AudioTimestamp()
            val pairs = ArrayList<Pair<Long, Long>>()
            try {
                record.startRecording()
                started = record.recordingState == AudioRecord.RECORDSTATE_RECORDING

                // ---------- Warm-up ----------
                val wStart = SystemClock.elapsedRealtimeNanos()
                val wBuf = ShortArray(framesPerRead(requestedRate))
                while (SystemClock.elapsedRealtimeNanos() - wStart < warmupMs * 1_000_000L) {
                    if (cancelled()) break
                    val n = record.read(wBuf, 0, wBuf.size, AudioRecord.READ_BLOCKING)
                    if (n > 0) warmupSeconds = (SystemClock.elapsedRealtimeNanos() - wStart) / 1e9
                    else if (n == 0) zeroReads++ else negativeReads++
                }
                if (warmupSeconds == 0.0) {
                    warmupSeconds = (SystemClock.elapsedRealtimeNanos() - wStart) / 1e9
                }

                // ---------- حلقه اصلی اندازه‌گیری ----------
                val buf = ShortArray(framesPerRead(requestedRate))
                val t0 = SystemClock.elapsedRealtimeNanos()
                var lastTsCollect = 0L
                while (SystemClock.elapsedRealtimeNanos() - t0 < durationMs * 1_000_000L) {
                    if (cancelled()) break
                    val n = record.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                    if (n > 0) {
                        framesRead += n
                        analyzer.feed(buf, 0, n)
                        if (audioChunks != null && audioFrames < maxKeepFrames) {
                            audioChunks.add(buf.copyOf(n))
                            audioFrames += n
                        }
                        val now = SystemClock.elapsedRealtimeNanos()
                        if (now - lastTsCollect >= 100_000_000L) {
                            lastTsCollect = now
                            if (record.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                                pairs.add(ts.nanoTime to ts.framePosition)
                            }
                        }
                    } else if (n == 0) {
                        zeroReads++
                    } else {
                        negativeReads++
                        break
                    }
                }
                measuredSeconds = (SystemClock.elapsedRealtimeNanos() - t0) / 1e9
                quality = analyzer.result()
                tsPairs = pairs
            } catch (t: Throwable) {
                initError = "استثنا در ضبط: ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}"
            } finally {
                try {
                    if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
                } catch (e: Exception) {}
                try { record.release() } catch (e: Exception) {}
            }
        }

        // ---------- محاسبات پس از ضبط ----------
        val empiricalFs = if (measuredSeconds > 0 && framesRead > 0) framesRead / measuredSeconds else Double.NaN
        val tsResult = TimestampAnalyzer.analyze(tsPairs, TimestampAnalyzer.Config(declaredRateForGuard = declaredRate))
        val timestampFs = tsResult.regression?.slope ?: Double.NaN
        val timestampR2 = tsResult.regression?.r2 ?: Double.NaN

        if (keepAudio && audioChunks != null && audioFrames > 0) {
            val all = ShortArray(audioFrames.toInt())
            var off = 0
            for (c in audioChunks) { System.arraycopy(c, 0, all, off, c.size); off += c.size }
            lastAudio = Wav.shortsToBytes(all)
        }

        val attempt = AttemptResult(
            requestedRate = requestedRate,
            attemptNo = attemptNo,
            source = sourceName(source),
            channels = channels,
            encoding = "PCM 16-bit",
            created = created,
            initError = initError,
            declaredRate = declaredRate,
            minBufferSize = minBufferSize,
            started = started,
            warmupSeconds = warmupSeconds,
            measuredSeconds = measuredSeconds,
            framesRead = framesRead,
            empiricalFs = empiricalFs,
            tsAccepted = tsResult.acceptedCount,
            tsRejected = tsResult.rejectedCount,
            tsNotes = tsResult.rejectionNotes,
            tsMonotonic = tsResult.monotonic,
            timestampFs = timestampFs,
            timestampR2 = timestampR2,
            endpointFs = tsResult.endpointFs,
            zeroReads = zeroReads,
            negativeReads = negativeReads,
            quality = quality,
            timestampBasisOk = tsResult.acceptedCount >= ValidationPolicy.MIN_TIMESTAMP_PAIRS,
            valid = false,
            invalidReasons = emptyList(),
            tsSeriesT = tsResult.acceptedT,
            tsSeriesF = tsResult.acceptedF
        )
        val reasons = ValidationPolicy.validate(attempt)
        return attempt.copy(valid = reasons.isEmpty(), invalidReasons = reasons)
    }

    /**
     * سنجش سریع سطح صدای محیط (بدون ذخیره) برای راهنمای هوشمند کاربر.
     * این سنجش از تشخیص نرخ نمونه‌برداری کاملاً جدا است؛ سکوت محیط مانع
     * اندازه‌گیری نرخ نیست و فقط برای راهنمایی کاربر گزارش می‌شود.
     */
    fun ambientRms(rate: Int = 48000, ms: Long = 1000): Double {
        var rec: AudioRecord? = null
        return try {
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) return Double.NaN
            rec = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
                )
                .setBufferSizeInBytes((minBuf * 2).coerceIn(4096, 1 shl 20))
                .build()
            if (rec.state != AudioRecord.STATE_INITIALIZED) return Double.NaN
            rec.startRecording()
            val analyzer = SignalQualityAnalyzer(rate)
            val buf = ShortArray(rate / 20)
            val t0 = SystemClock.elapsedRealtimeNanos()
            while (SystemClock.elapsedRealtimeNanos() - t0 < ms * 1_000_000L) {
                val n = rec.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                if (n > 0) analyzer.feed(buf, 0, n)
                if (cancelled()) break
            }
            analyzer.result()?.rms ?: Double.NaN
        } catch (t: Throwable) {
            Double.NaN
        } finally {
            try {
                rec?.let {
                    if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) it.stop()
                    it.release()
                }
            } catch (e: Exception) {}
        }
    }

    private fun framesPerRead(rate: Int): Int = (rate / 50).coerceIn(128, 4096)

    fun sourceName(s: Int): String = when (s) {
        MediaRecorder.AudioSource.MIC -> "MIC"
        MediaRecorder.AudioSource.VOICE_RECOGNITION -> "VOICE_RECOGNITION"
        MediaRecorder.AudioSource.UNPROCESSED -> "UNPROCESSED"
        MediaRecorder.AudioSource.DEFAULT -> "DEFAULT"
        MediaRecorder.AudioSource.CAMCORDER -> "CAMCORDER"
        MediaRecorder.AudioSource.VOICE_COMMUNICATION -> "VOICE_COMMUNICATION"
        else -> "کد $s"
    }
}
