package com.example.sampleratelab.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * نوشتن و خواندن مستقل فایل WAV (RIFF/WAVE).
 *
 * نکته مهم روش‌شناختی: نرخ درج‌شده در هدر WAV صرفاً «برچسب» فایل است.
 * این ماژول هدر را به‌صورت مستقل و کامل تجزیه می‌کند (نه فقط آفست ثابت 24)
 * و سازگاری فیلدها را با محتوای واقعی فایل اعتبارسنجی می‌کند.
 */
object Wav {

    // ---------- ساخت هدر (خالص و قابل تست روی JVM) ----------

    /**
     * ساخت هدر 44 بایتی استاندارد PCM:
     * RIFF | size | WAVE | fmt (16) | AudioFormat=1 | Channels | SampleRate |
     * ByteRate = Rate×BlockAlign | BlockAlign = Ch×Bits/8 | Bits | data | DataSize
     */
    fun buildHeader(sampleRate: Int, channels: Int, bitsPerSample: Int, dataBytes: Int): ByteArray {
        val blockAlign = channels * bitsPerSample / 8
        val byteRate = sampleRate * blockAlign
        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1)              // PCM
        bb.putShort(channels.toShort())
        bb.putInt(sampleRate)
        bb.putInt(byteRate)
        bb.putShort(blockAlign.toShort())
        bb.putShort(bitsPerSample.toShort())
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        return bb.array()
    }

    fun write(file: File, pcm16Mono: ByteArray, sampleRate: Int) {
        file.outputStream().use { out ->
            out.write(buildHeader(sampleRate, 1, 16, pcm16Mono.size))
            out.write(pcm16Mono)
        }
    }

    fun shortsToBytes(samples: ShortArray, offset: Int = 0, length: Int = samples.size): ByteArray {
        val bb = ByteBuffer.allocate(length * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in offset until offset + length) bb.putShort(samples[i])
        return bb.array()
    }

    // ---------- خواندن و اعتبارسنجی هدر ----------

    data class WavInfo(
        val isRiffWave: Boolean,
        val audioFormat: Int,       // 1=PCM، 3=IEEE float، 0xFFFE=WAVE_FORMAT_EXTENSIBLE
        val formatName: String,
        val channels: Int,
        val sampleRate: Int,
        val byteRate: Int,
        val blockAlign: Int,
        val bitsPerSample: Int,
        val dataChunkSize: Int,     // اندازه اعلام‌شده chunk داده در هدر
        val actualDataBytes: Int,   // اندازه واقعی داده موجود در فایل
        val frames: Long,           // تعداد فریم PCM = dataBytes / blockAlign
        val durationSeconds: Double,
        val issues: List<String>,   // فهرست مشکلات ساختاری/سازگاری
        val fileSize: Int
    )

    fun formatName(fmt: Int): String = when (fmt) {
        1 -> "PCM"
        3 -> "IEEE Float"
        6 -> "A-law"
        7 -> "μ-law"
        0xFFFE -> "WAVE_FORMAT_EXTENSIBLE"
        else -> "کد $fmt"
    }

    /**
     * تجزیه کامل هدر با پیمایش chunkها (fmt را از data جدا پیدا می‌کند
     * و برای فایل‌های دارای LIST یا سایر chunkها هم درست کار می‌کند).
     */
    fun read(file: File): WavInfo {
        val bytes = file.readBytes()
        return parse(bytes)
    }

    fun parse(bytes: ByteArray): WavInfo {
        val issues = mutableListOf<String>()
        val size = bytes.size
        fun u16(off: Int) = (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
        fun i32(off: Int) = (bytes[off].toInt() and 0xFF) or
            ((bytes[off + 1].toInt() and 0xFF) shl 8) or
            ((bytes[off + 2].toInt() and 0xFF) shl 16) or
            ((bytes[off + 3].toInt() and 0xFF) shl 24)
        fun tag(off: Int): String =
            if (off + 4 <= size) String(bytes, off, 4, Charsets.US_ASCII) else ""

        if (size < 44 || tag(0) != "RIFF" || tag(8) != "WAVE") {
            return WavInfo(false, 0, "—", 0, 0, 0, 0, 0, 0, 0, 0, 0.0,
                listOf("ساختار RIFF/WAVE معتبر نیست"), size)
        }
        val riffSize = i32(4)
        if (riffSize + 8 != size) {
            issues.add("اندازه RIFF ($riffSize) با اندازه واقعی فایل ($size) هم‌خوان نیست")
        }

        var fmt = -1; var channels = -1; var rate = -1
        var byteRate = -1; var blockAlign = -1; var bits = -1
        var dataSize = -1; var dataOffset = -1
        var off = 12
        while (off + 8 <= size) {
            val id = tag(off)
            val chunkSize = i32(off + 4)
            val body = off + 8
            if (id == "fmt ") {
                if (body + 16 <= size) {
                    fmt = u16(body)
                    channels = u16(body + 2)
                    rate = i32(body + 4)
                    byteRate = i32(body + 8)
                    blockAlign = u16(body + 12)
                    bits = u16(body + 14)
                    if (fmt == 0xFFFE && body + 26 <= size) {
                        // فرمت توسعه‌یافته: دو بایت اول SubFormat همان کد فرمت است
                        fmt = u16(body + 24)
                    }
                }
            } else if (id == "data") {
                dataOffset = body
                dataSize = chunkSize
                // برای فایل‌های با padding فرد
                off = body + chunkSize + (chunkSize % 2)
                continue
            }
            if (chunkSize < 0 || body + chunkSize.toLong() > size) {
                issues.add("chunk ناقص در آفست $off (id=$id, size=$chunkSize)")
                break
            }
            off = body + chunkSize + (chunkSize % 2)
        }

        if (fmt == -1) issues.add("chunk «fmt » یافت نشد")
        if (dataOffset == -1) {
            issues.add("chunk «data» یافت نشد")
            return WavInfo(true, fmt, formatName(fmt), channels, rate, byteRate, blockAlign,
                bits, dataSize, 0, 0, 0.0, issues, size)
        }

        val avail = size - dataOffset
        // برای اندازه فرد data، یک بایت padding مجاز است
        val allowedExtra = if (dataSize % 2 == 1) 1 else 0
        val actualData = minOf(dataSize, avail)
        if (dataSize > avail) {
            issues.add("اندازه اعلام‌شده داده ($dataSize بایت) از محتوای واقعی فایل ($avail بایت) بزرگ‌تر است (فایل ناقص یا برچسب غلط)")
        } else if (avail - dataSize > allowedExtra) {
            issues.add("داده بیش از اندازه اعلام‌شده در فایل موجود است ($avail بایت در برابر $dataSize بایت)")
        }
        if (fmt != -1 && channels > 0 && bits > 0) {
            val expectedAlign = channels * bits / 8
            if (blockAlign != expectedAlign) {
                issues.add("BlockAlign ($blockAlign) با Channels×Bits/8 ($expectedAlign) هم‌خوان نیست")
            }
            val expectedByteRate = rate * expectedAlign
            if (byteRate != expectedByteRate) {
                issues.add("ByteRate ($byteRate) با SampleRate×BlockAlign ($expectedByteRate) هم‌خوان نیست")
            }
            if (blockAlign > 0 && dataSize % blockAlign != 0) {
                issues.add("اندازه داده مضرب صحیح BlockAlign نیست (فریم ناقص)")
            }
        }

        val frames = if (blockAlign > 0) actualData.toLong() / blockAlign else 0L
        val duration = if (rate > 0) frames.toDouble() / rate else Double.NaN

        return WavInfo(
            isRiffWave = true,
            audioFormat = fmt,
            formatName = if (fmt >= 0) formatName(fmt) else "—",
            channels = channels,
            sampleRate = rate,
            byteRate = byteRate,
            blockAlign = blockAlign,
            bitsPerSample = bits,
            dataChunkSize = dataSize,
            actualDataBytes = actualData,
            frames = frames,
            durationSeconds = duration,
            issues = issues,
            fileSize = size
        )
    }
}
