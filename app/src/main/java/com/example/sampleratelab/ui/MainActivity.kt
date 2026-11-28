package com.example.sampleratelab.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import com.example.sampleratelab.R
import com.example.sampleratelab.core.DeviceInspector
import kotlin.concurrent.thread

/**
 * صفحه اصلی: نمایش خلاصه دستگاه، وضعیت میکروفون و ورودی فعال،
 * و دکمه‌های اجرای آزمایش جامع/سریع، گزارش‌ها و اطلاعات دستگاه.
 */
class MainActivity : Activity() {

    private val permRequest = 41
    private lateinit var tvDevice: TextView
    private lateinit var tvMic: TextView
    private lateinit var tvInput: TextView
    private lateinit var tvDefaultRate: TextView
    private lateinit var tvVersion: TextView
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tvDevice = findViewById(R.id.tvDevice)
        tvMic = findViewById(R.id.tvMic)
        tvInput = findViewById(R.id.tvInput)
        tvDefaultRate = findViewById(R.id.tvDefaultRate)
        tvVersion = findViewById(R.id.tvVersion)

        findViewById<Button>(R.id.btnFull).setOnClickListener { checkPermThenRun("full") }
        findViewById<Button>(R.id.btnQuick).setOnClickListener { checkPermThenRun("quick") }
        findViewById<Button>(R.id.btnReports).setOnClickListener {
            startActivity(Intent(this, ReportsActivity::class.java))
        }
        findViewById<Button>(R.id.btnDeviceInfo).setOnClickListener {
            startActivity(Intent(this, DeviceInfoActivity::class.java))
        }

        try {
            val pi = packageManager.getPackageInfo(packageName, 0)
            tvVersion.text = "نسخه ${pi.versionName} — تحلیل‌ها کاملاً محلی انجام می‌شود و هیچ داده‌ای ارسال نمی‌شود"
        } catch (e: Exception) { }
    }

    override fun onResume() {
        super.onResume()
        refreshSummary()
    }

    private fun refreshSummary() {
        tvDevice.text = "دستگاه: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        tvMic.text = getString(R.string.mic_status_label) + if (granted) "دارد" else "ندارد (برای شروع، مجوز درخواست می‌شود)"
        tvInput.text = getString(R.string.input_device_label) + "در حال بررسی…"
        tvDefaultRate.text = ""
        thread {
            val report = DeviceInspector.collect(this)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                tvInput.text = getString(R.string.input_device_label) + report.activeInputName
                tvDefaultRate.text =
                    if (report.defaultCaptureRate > 0) "نرخ پیش‌فرض مسیر ضبط: ${report.defaultCaptureRate} Hz"
                    else "نرخ پیش‌فرض مسیر ضبط: ${getString(R.string.info_not_available)}"
            }
        }
    }

    private fun checkPermThenRun(mode: String) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), permRequest)
            return
        }
        goRun(mode)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permRequest) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                goRun("full")
            } else {
                Toast.makeText(this, R.string.permission_denied, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun goRun(mode: String) {
        val i = Intent(this, ExperimentActivity::class.java)
        i.putExtra("mode", mode)
        startActivity(i)
    }
}
