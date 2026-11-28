package com.example.sampleratelab.util

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Provider سبک اشتراک‌گذاری فایل‌ها (جایگزین FileProvider بدون وابستگی).
 *
 * فقط فایل‌های زیر مسیر اختصاصی برنامه (getExternalFilesDir) را با URI
 * و اجازه موقت خواندن در اختیار اپ‌های دیگر می‌گذارد؛ هیچ فایل خصوصی
 * دیگری قابل دسترسی نیست و مسیرهای شامل «..» رد می‌شوند.
 *
 * قالب URI: content://com.example.sampleratelab.files/reports/<id>/report.pdf
 */
class ShareProvider : ContentProvider() {

    private fun baseDir(): File {
        val ctx = context ?: return File("/nonexistent")
        return ctx.getExternalFilesDir(null) ?: ctx.filesDir
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val rel = uri.path?.trimStart('/') ?: return null
        if (mode != "r") return null
        val base = baseDir().canonicalFile
        val target = File(base, rel)
        val canonical = target.canonicalFile
        if (!canonical.path.startsWith(base.path + File.separator)) return null
        if (!canonical.exists() || !canonical.isFile) return null
        return ParcelFileDescriptor.open(canonical, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun onCreate(): Boolean = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = when {
        uri.path?.endsWith(".pdf") == true -> "application/pdf"
        uri.path?.endsWith(".json") == true -> "application/json"
        uri.path?.endsWith(".csv") == true -> "text/csv"
        uri.path?.endsWith(".wav") == true -> "audio/wav"
        else -> "application/octet-stream"
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
