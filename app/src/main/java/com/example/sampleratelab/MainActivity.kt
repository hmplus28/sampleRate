package com.example.sampleratelab

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.AudioTimestamp
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var output: TextView
    private lateinit var startButton: Button
    private val requestCode = 41
    private val durationSeconds = 10

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        val title = TextView(this).apply {
            text = "آزمایش نرخ نمونه‌برداری میکروفون\nXiaomi Redmi 9T"
            textSize = 21f
            gravity = Gravity.CENTER
        }
        startButton = Button(this).apply {
            text = "شروع آزمایش ۱۰ ثانیه‌ای"
            setOnClickListener { checkPermissionAndRun() }
        }
        output = TextView(this).apply {
            textSize = 15f
            text = "گوشی را در محیط آرام قرار دهید و سپس آزمایش را شروع کنید."
        }
        layout.addView(title)
        layout.addView(startButton)
        layout.addView(output)
        val scroll = ScrollView(this).apply { addView(layout) }
        setContentView(scroll)
    }

    private fun checkPermissionAndRun() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), requestCode)
            return
        }
        runMeasurement()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == this.requestCode &&
            grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) runMeasurement()
        else output.text = "مجوز میکروفون داده نشد؛ آزمایش انجام نشد."
    }

    private fun runMeasurement() {
        startButton.isEnabled = false
        output.text = "در حال ضبط و اندازه‌گیری... لطفاً تا پایان آزمایش صبر کنید."
        thread {
            val result = try {
                measure()
            } catch (e: Exception) {
                "خطا در آزمایش: ${e.javaClass.simpleName}: ${e.message}"
            }
            runOnUiThread {
                output.text = result
                startButton.isEnabled = true
            }
        }
    }

    private fun measure(): String {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            // عمداً sample rate را تعیین نمی‌کنیم؛ سیستم صوتی دستگاه مقدار پیش‌فرض مسیر را انتخاب می‌کند.
            .build()

        val recorder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(format)
            .build()

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("AudioRecord مقداردهی اولیه نشد.")
        }

        val configuredRate = recorder.sampleRate
        val samples = ArrayList<Short>(configuredRate * durationSeconds)
        val buffer = ShortArray(4096)
        val timestamp = AudioTimestamp()
        var firstFrame = -1L
        var firstTimeNs = -1L
        var lastFrame = -1L
        var lastTimeNs = -1L
        var timestampCount = 0

        val wallStart = SystemClock.elapsedRealtimeNanos()
        recorder.startRecording()
        try {
            while (SystemClock.elapsedRealtimeNanos() - wallStart < durationSeconds * 1_000_000_000L) {
                val n = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (n > 0) {
                    for (i in 0 until n) samples.add(buffer[i])
                    if (recorder.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                        if (firstFrame < 0) {
                            firstFrame = timestamp.framePosition
                            firstTimeNs = timestamp.nanoTime
                        }
                        lastFrame = timestamp.framePosition
                        lastTimeNs = timestamp.nanoTime
                        timestampCount++
                    }
                } else if (n < 0) {
                    throw IllegalStateException("AudioRecord.read خطا داد: $n")
                }
            }
        } finally {
            try { recorder.stop() } catch (_: Exception) {}
            recorder.release()
        }

        val wallEnd = SystemClock.elapsedRealtimeNanos()
        val elapsedSec = (wallEnd - wallStart) / 1_000_000_000.0
        val sampleCount = samples.size
        val framesPerSecondByWall = sampleCount / elapsedSec
        val timestampRate = if (firstFrame >= 0 && lastFrame > firstFrame && lastTimeNs > firstTimeNs) {
            (lastFrame - firstFrame) * 1_000_000_000.0 / (lastTimeNs - firstTimeNs)
        } else Double.NaN

        val wav = File(getExternalFilesDir(null), "redmi9t_mic_test.wav")
        writeWav(wav, samples, configuredRate)
        val wavHeaderRate = readWavSampleRate(wav)

        return buildString {
            appendLine("گزارش آزمایش نرخ نمونه‌برداری")
            appendLine("دستگاه: Xiaomi Redmi 9T")
            appendLine("منبع ورودی: میکروفون داخلی (MIC)")
            appendLine("فرمت: PCM 16-bit / Mono")
            appendLine("مدت زمان آزمایش: ${String.format(Locale.US, "%.3f", elapsedSec)} s")
            appendLine()
            appendLine("1) مسیر دریافت صوت (AudioRecord)")
            appendLine("نرخ اعلام‌شده توسط AudioRecord: $configuredRate Hz")
            appendLine("تعداد نمونه‌های دریافت‌شده: $sampleCount")
            appendLine("نرخ تجربی با زمان ساعت یکنواخت: ${String.format(Locale.US, "%.2f", framesPerSecondByWall)} Hz")
            appendLine("نرخ محاسبه‌شده از AudioTimestamp: ${
                if (timestampRate.isNaN()) "در دسترس نبود" else String.format(Locale.US, "%.2f Hz", timestampRate)
            }")
            appendLine("تعداد به‌روزرسانی‌های Timestamp: $timestampCount")
            appendLine()
            appendLine("2) فایل WAV ذخیره‌شده")
            appendLine("Sample Rate درج‌شده در هدر WAV: $wavHeaderRate Hz")
            appendLine("تعداد نمونه‌های PCM در فایل: $sampleCount")
            appendLine("مسیر فایل: ${wav.absolutePath}")
            appendLine()
            appendLine("نکته علمی: نرخ هدر WAV مقدار برچسب‌گذاری‌شده فایل است؛ به‌تنهایی اندازه‌گیری مستقل نرخ سخت‌افزار ADC محسوب نمی‌شود.")
            appendLine("برای مقایسه اصلی، نرخ AudioTimestamp و نرخ اعلام‌شده AudioRecord را بررسی کنید.")
            appendLine("آزمایش را حداقل ۳ بار تکرار و میانگین نتایج را گزارش کنید.")
        }
    }

    private fun writeWav(file: File, data: List<Short>, sampleRate: Int) {
        val dataBytes = data.size * 2
        FileOutputStream(file).use { out ->
            fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
            fun writeInt(v: Int) {
                out.write(v and 0xff); out.write((v shr 8) and 0xff)
                out.write((v shr 16) and 0xff); out.write((v shr 24) and 0xff)
            }
            fun writeShort(v: Int) {
                out.write(v and 0xff); out.write((v shr 8) and 0xff)
            }
            writeAscii("RIFF"); writeInt(36 + dataBytes); writeAscii("WAVE")
            writeAscii("fmt "); writeInt(16); writeShort(1); writeShort(1)
            writeInt(sampleRate); writeInt(sampleRate * 2); writeShort(2); writeShort(16)
            writeAscii("data"); writeInt(dataBytes)
            data.forEach { writeShort(it.toInt()) }
        }
    }

    private fun readWavSampleRate(file: File): Int {
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(24)
            val b = ByteArray(4); raf.readFully(b)
            return (b[0].toInt() and 0xff) or
                ((b[1].toInt() and 0xff) shl 8) or
                ((b[2].toInt() and 0xff) shl 16) or
                ((b[3].toInt() and 0xff) shl 24)
        }
    }
}
