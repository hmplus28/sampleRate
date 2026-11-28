package com.example.sampleratelab.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.util.Locale

/**
 * استخراج خودکار مشخصات دستگاه و قابلیت‌های صوتی از APIهای استاندارد.
 *
 * اصل مهم: هر مقداری که با API در دسترس نباشد با عبارت
 * «نامشخص / در دسترس نیست» پر می‌شود؛ هیچ مقداری حدس زده نمی‌شود.
 * فهرست نرخ‌های اعلامی دستگاه ورودی، لزوماً به معنی پشتیبانی مستقیم
 * ADC سخت‌افزار از همه آن نرخ‌ها نیست و در گزارش با همین توضیح می‌آید.
 */
object DeviceInspector {

    data class Row(val label: String, val value: String)
    data class Section(val title: String, val rows: List<Row>)
    data class DeviceReport(
        val sections: List<Section>,
        val brand: String,
        val model: String,
        val androidVersion: String,
        val apiLevel: Int,
        val builtinMicCount: Int,
        val activeInputName: String,
        val defaultCaptureRate: Int,
        val declaredInputRates: List<Int>
    )

    const val NA = "نامشخص / در دسترس نیست"

    fun collect(context: Context): DeviceReport {
        val pm = context.packageManager
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager

        val micPermission = try {
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) { false }

        // ---- دستگاه‌های ورودی (API 23+) ----
        val inputs: List<AudioDeviceInfo> = try {
            am?.getDevices(android.media.AudioManager.GET_DEVICES_INPUTS)?.toList() ?: emptyList()
        } catch (e: Exception) { emptyList() }
        val builtinMicCount = inputs.count { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }

        // دستگاه ورودی فعال: اولویت با میکروفون داخلی؛ در غیر این صورت اولین ورودی
        val activeInput = inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            ?: inputs.firstOrNull()
        val activeInputName = activeInput?.let { deviceName(it) } ?: NA

        // نرخ‌های اعلامی دستگاه ورودی فعال
        val declaredRates = activeInput?.sampleRates?.filter { it > 0 }?.distinct() ?: emptyList()

        // ---- نرخ پیش‌فرض مسیر ضبط (بدون تعیین نرخ) ----
        val defaultRate = probeDefaultCaptureRate()

        // ---- قابلیت‌ها ----
        fun has(f: String) = try { pm.hasSystemFeature(f) } catch (e: Exception) { false }
        val lowLatency = has(PackageManager.FEATURE_AUDIO_LOW_LATENCY)
        val proAudio = has(PackageManager.FEATURE_AUDIO_PRO)
        val micFeature = has(PackageManager.FEATURE_MICROPHONE)
        val usbHost = has(PackageManager.FEATURE_USB_HOST)

        // ---- sections ----
        val soc = if (Build.VERSION.SDK_INT >= 31) {
            listOfNotNull(
                Build.SOC_MANUFACTURER?.takeIf { it.isNotBlank() }?.let { "سازنده SoC" to it },
                Build.SOC_MODEL?.takeIf { it.isNotBlank() }?.let { "مدل SoC" to it }
            ).map { (l, v) -> Row(l, v) }
        } else emptyList()
        val socRefl = listOfNotNull(
            systemProp("ro.soc.model")?.let { "مدل SoC (خاص سازنده)" to it },
            systemProp("ro.board.platform")?.let { "پلتفرم برد (ro.board.platform)" to it }
        ).map { (l, v) -> Row(l, v) }

        val s1 = Section("دستگاه و سیستم‌عامل", listOf(
            Row("برند", Build.BRAND ?: NA),
            Row("سازنده", Build.MANUFACTURER ?: NA),
            Row("مدل", Build.MODEL ?: NA),
            Row("Device", Build.DEVICE ?: NA),
            Row("Product", Build.PRODUCT ?: NA),
            Row("Hardware", Build.HARDWARE ?: NA),
            Row("Board", Build.BOARD ?: NA),
            Row("نسخه اندروید", Build.VERSION.RELEASE ?: NA),
            Row("API Level", Build.VERSION.SDK_INT.toString()),
            Row("Build نمایشی", Build.DISPLAY ?: NA),
            Row("Incremental", Build.VERSION.INCREMENTAL ?: NA),
            Row("وصله امنیتی", if (Build.VERSION.SDK_INT >= 23) (Build.VERSION.SECURITY_PATCH ?: NA) else NA),
            Row("Fingerprint", Build.FINGERPRINT ?: NA),
            Row("معماری پردازنده", Build.SUPPORTED_ABIS?.joinToString(", ") ?: NA)
        ) + soc + socRefl + listOf(
            Row("نسخه کرنل", System.getProperty("os.version") ?: NA)
        ))

        val s2 = Section("میکروفون و وضعیت ضبط", listOf(
            Row("مجوز ضبط صدا", if (micPermission) "دارد" else "ندارد"),
            Row("قابلیت میکروفون", if (micFeature) "دارد" else "ندارد"),
            Row("تعداد میکروفون داخلی", if (builtinMicCount > 0) builtinMicCount.toString() else NA),
            Row("دستگاه ورودی فعال", activeInputName),
            Row("وضعیت Bluetooth SCO", am?.isBluetoothScoOn?.toString() ?: NA),
            Row("نرخ پیش‌فرض مسیر ضبط (بدون تعیین نرخ)", if (defaultRate > 0) "$defaultRate Hz" else NA)
        ))

        val s3rows = if (inputs.isEmpty()) listOf(Row("دستگاه ورودی", NA)) else
            inputs.map { dev ->
                val r = dev.sampleRates?.filter { it > 0 }?.distinct()
                val ch = dev.channelCounts?.filter { it > 0 }?.distinct()
                val enc = dev.encodings?.filter { it != AudioFormat.ENCODING_INVALID }?.map { encodingName(it) }
                Row(
                    deviceName(dev),
                    "نرخ‌ها: ${r?.joinToString(", ") ?: "—"} | کانال‌ها: ${ch?.joinToString(", ") ?: "—"} | فرمت‌ها: ${enc?.joinToString(", ") ?: "—"}"
                )
            }
        val s3 = Section("دستگاه‌های ورودی شناسایی‌شده", s3rows)

        val s4 = Section("قابلیت‌های سیستم صوتی", listOf(
            Row("Low Latency Audio", if (lowLatency) "دارد" else "ندارد"),
            Row("Pro Audio", if (proAudio) "دارد" else "ندارد"),
            Row("USB Host", if (usbHost) "دارد" else "ندارد"),
            Row("نرخ‌های اعلامی دستگاه ورودی فعال",
                if (declaredRates.isNotEmpty()) declaredRates.joinToString(", ") + " Hz" else NA),
            Row("توضیح", "نرخ‌های بالا از AudioDeviceInfo خوانده شده‌اند و لزوماً به معنی پشتیبانی مستقیم ADC سخت‌افزار از همه آن‌ها نیست.")
        ))

        val recordingNow = if (Build.VERSION.SDK_INT >= 24) {
            try {
                am?.activeRecordingConfigurations?.size ?: 0
            } catch (e: Exception) { -1 }
        } else -1
        val s5 = Section("وضعیت لحظه‌ای", listOf(
            Row("تعداد کانفیگ‌های ضبط فعال",
                if (recordingNow >= 0) recordingNow.toString() else NA)
        ))

        return DeviceReport(
            sections = listOf(s1, s2, s3, s4, s5),
            brand = Build.BRAND ?: NA,
            model = Build.MODEL ?: NA,
            androidVersion = Build.VERSION.RELEASE ?: NA,
            apiLevel = Build.VERSION.SDK_INT,
            builtinMicCount = builtinMicCount,
            activeInputName = activeInputName,
            defaultCaptureRate = defaultRate,
            declaredInputRates = declaredRates
        )
    }

    fun deviceName(dev: AudioDeviceInfo): String {
        val product = dev.productName?.toString()?.takeIf { it.isNotBlank() } ?: ""
        return "${typeName(dev.type)}${if (product.isNotBlank()) " ($product)" else ""}${if (dev.address?.isNotBlank() == true) " [${dev.address}]" else ""}"
    }

    fun typeName(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "میکروفون داخلی"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "بلوتوث (SCO/مکالمه)"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "بلوتوث (A2DP)"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "هدست سیمی"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "هدفون سیمی"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB"
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB (Accessory)"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "هدست USB"
        AudioDeviceInfo.TYPE_TELEPHONY -> "خط تلفنی"
        AudioDeviceInfo.TYPE_FM_TUNER -> "گیرنده FM"
        AudioDeviceInfo.TYPE_LINE_ANALOG -> "ورودی خط آنالوگ"
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> "ورودی خط دیجیتال"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_DOCK -> "داک"
        AudioDeviceInfo.TYPE_BUS -> "گذرگاه (Bus)"
        AudioDeviceInfo.TYPE_AUX_LINE -> "خط AUX"
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> "Remote Submix"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "هدست BLE"
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "اسپیکر BLE"
        else -> "نوع ${type}"
    }

    fun encodingName(e: Int): String = when (e) {
        AudioFormat.ENCODING_PCM_16BIT -> "PCM 16-bit"
        AudioFormat.ENCODING_PCM_8BIT -> "PCM 8-bit"
        AudioFormat.ENCODING_PCM_FLOAT -> "PCM Float"
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24-bit"
        AudioFormat.ENCODING_PCM_32BIT -> "PCM 32-bit"
        else -> "کد $e"
    }

    /**
     * کاوش نرخ پیش‌فرض: AudioRecord بدون تعیین نرخ ساخته می‌شود تا
     * نرخ پیش‌فرض انتخابی سیستم صوتی این دستگاه مشخص شود.
     * این مقدار هم «اعلام سیستم» است، نه اندازه‌گیری مستقل.
     */
    fun probeDefaultCaptureRate(): Int {
        var rec: AudioRecord? = null
        return try {
            val fmt = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build() // نرخ عمداً تنظیم نمی‌شود
            val minBuf = AudioRecord.getMinBufferSize(48000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            rec = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(fmt)
                .setBufferSizeInBytes(if (minBuf > 0) minBuf * 2 else 8192)
                .build()
            if (rec.state == AudioRecord.STATE_INITIALIZED) rec.sampleRate else 0
        } catch (e: Exception) { 0 } finally {
            try { rec?.release() } catch (e: Exception) {}
        }
    }

    private fun systemProp(key: String): String? = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java)
        (m.invoke(null, key) as? String)?.takeIf { it.isNotBlank() }
    } catch (e: Throwable) { null }

    fun nowMs(): Long = SystemClock.elapsedRealtime()
}
