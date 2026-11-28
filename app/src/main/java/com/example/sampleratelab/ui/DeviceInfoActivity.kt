package com.example.sampleratelab.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import com.example.sampleratelab.R
import com.example.sampleratelab.core.DeviceInspector
import kotlin.concurrent.thread

/**
 * نمایش کامل اطلاعات دستگاه و قابلیت‌های صوتی (بخش ۲ مأموریت).
 * مقادیر در دسترس نبود با «نامشخص / در دسترس نیست» نشان داده می‌شوند.
 */
class DeviceInfoActivity : Activity() {

    private lateinit var tvInfo: TextView
    private val mainHandler = Handler(Looper.getMainLooper())
    private var infoText: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_device_info)
        tvInfo = findViewById(R.id.tvInfo)
        tvInfo.text = "در حال استخراج اطلاعات…"
        findViewById<Button>(R.id.btnShareInfo).setOnClickListener { share() }

        thread {
            val report = DeviceInspector.collect(this)
            val sb = StringBuilder()
            report.sections.forEach { sec ->
                sb.append("■ ").append(sec.title).append("\n")
                sec.rows.forEach { row -> sb.append("   ").append(row.label).append(": ").append(row.value).append("\n") }
                sb.append("\n")
            }
            sb.append("نکته: فهرست نرخ‌های اعلامی دستگاه ورودی لزوماً به معنی پشتیبانی مستقیم ADC سخت‌افزار از همه آن نرخ‌ها نیست.\n")
            sb.append("نکته: نرخ «پیش‌فرض مسیر ضبط» مقدار انتخابی سیستم صوتی است، نه اندازه‌گیری مستقل.")
            val text = sb.toString()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                infoText = text
                tvInfo.text = text
            }
        }
    }

    private fun share() {
        if (infoText.isBlank()) return
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/plain"
        i.putExtra(Intent.EXTRA_TEXT, infoText)
        startActivity(Intent.createChooser(i, "اشتراک‌گذاری اطلاعات دستگاه"))
    }
}
