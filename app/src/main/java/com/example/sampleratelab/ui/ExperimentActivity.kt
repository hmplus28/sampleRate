package com.example.sampleratelab.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.example.sampleratelab.R
import com.example.sampleratelab.core.ExperimentOrchestrator
import com.example.sampleratelab.core.PdfReport
import com.example.sampleratelab.core.ReportStorage
import com.example.sampleratelab.core.SampleRateMath
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * صفحه اجرای آزمایش: نمایش پیشرفت واقعی (بر اساس گام‌ها)، وضعیت ضبط و
 * Timestamp و کیفیت داده، راهنمای هوشمند کاربر، امکان توقف دستی، و
 * تولید خودکار گزارش PDF/JSON/CSV پس از پایان.
 */
class ExperimentActivity : Activity() {

    private val permRequest = 42
    private lateinit var tvStage: TextView
    private lateinit var tvPctBig: TextView
    private lateinit var pb: ProgressBar
    private lateinit var tvPct: TextView
    private lateinit var tvDevice: TextView
    private lateinit var tvDetail: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvHint: TextView
    private lateinit var tvPdf: TextView
    private lateinit var heroCard: View
    private lateinit var tvResultModel: TextView
    private lateinit var tvResultRate: TextView
    private lateinit var tvResultMeta: TextView
    private lateinit var tvLog: TextView
    private lateinit var btnCancel: Button
    private lateinit var btnGoReports: Button

    @Volatile private var cancelled = false
    @Volatile private var finished = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val logSb = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_experiment)
        tvStage = findViewById(R.id.tvStage)
        tvPctBig = findViewById(R.id.tvPctBig)
        pb = findViewById(R.id.pb)
        tvPct = findViewById(R.id.tvPct)
        tvDevice = findViewById(R.id.tvDevice)
        tvDetail = findViewById(R.id.tvDetail)
        tvStatus = findViewById(R.id.tvStatus)
        tvHint = findViewById(R.id.tvHint)
        tvPdf = findViewById(R.id.tvPdf)
        heroCard = findViewById(R.id.heroCard)
        tvResultModel = findViewById(R.id.tvResultModel)
        tvResultRate = findViewById(R.id.tvResultRate)
        tvResultMeta = findViewById(R.id.tvResultMeta)
        tvLog = findViewById(R.id.tvLog)
        btnCancel = findViewById(R.id.btnCancel)
        btnGoReports = findViewById(R.id.btnGoReports)

        btnCancel.setOnClickListener {
            cancelled = true
            btnCancel.isEnabled = false
            tvStage.text = getString(R.string.canceling)
            appendLog("درخواست توقف ثبت شد؛ پس از پایان امن ضبط، نتایج معتبر ذخیره می‌شود.")
        }
        btnGoReports.setOnClickListener {
            startActivity(Intent(this, ReportsActivity::class.java))
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), permRequest)
        } else {
            start()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permRequest) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) start()
            else {
                tvStage.text = getString(R.string.permission_denied)
                btnCancel.visibility = View.GONE
            }
        }
    }

    private fun start() {
        val mode = intent.getStringExtra("mode") ?: "full"
        val settings = if (mode == "quick") ExperimentOrchestrator.Settings.quick()
        else ExperimentOrchestrator.Settings()
        appendLog(
            if (mode == "quick") "شروع آزمایش سریع: نرخ ۴۸۰۰۰ هرتز × ${settings.rounds} دور خودکار"
            else "شروع آزمایش جامع: ${settings.rates.size} نرخ × ${settings.rounds} دور خودکار — بدون نیاز به هیچ تعامل دیگری"
        )
        tvHint.text = getString(R.string.hint_move)
        tvHint.visibility = View.VISIBLE
        appendLog(getString(R.string.recording_active))

        val orchestrator = ExperimentOrchestrator(this, { ev -> mainHandler.post { onProgress(ev) } }, { cancelled })
        thread(name = "experiment") {
            val report = try {
                orchestrator.run(settings)
            } catch (t: Throwable) {
                mainHandler.post {
                    tvStage.text = "خطا در اجرای آزمایش: ${t.javaClass.simpleName}"
                    appendLog("خطا: ${t.message ?: ""}")
                    btnCancel.visibility = View.GONE
                }
                return@thread
            }
            // ذخیره JSON/CSV بلافاصله (نتیجه ناقص ولی معتبر هم ذخیره می‌شود)
            val dir = ReportStorage.saveReport(this, report)
            // ساخت HTML گزارش روی نخ پس‌زمینه (سنگین است؛ نباید main thread را بند بیاورد)
            val html = try {
                PdfReport.buildHtml(report)
            } catch (t: Throwable) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    tvPdf.visibility = View.VISIBLE
                    tvPdf.text = "ساخت گزارش PDF ناموفق بود: ${t.javaClass.simpleName} — نتایج JSON/CSV ذخیره شده‌اند"
                }
                null
            }
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                finished = true
                btnCancel.visibility = View.GONE
                btnGoReports.visibility = View.VISIBLE
                appendLog("نتایج در ${dir.name} ذخیره شد.")
                appendLog("نتیجه‌گیری: ${report.conclusion.label}")
                tvStage.text = getString(R.string.app_name) + " — پایان آزمایش"
                // کارت نتیجه نهایی (بولد و هایلایت)
                val fin = report.final
                if (fin != null) {
                    tvResultModel.text = fin.deviceLine
                    tvResultRate.text = getString(R.string.result_rate_fmt, faNum(fin.finalRateRounded))
                    // خط شفافیت: مقدار خام + قاعدهٔ نمایش
                    val rawLine = if (fin.snapTargetHz > 0)
                        "مقدار خام میانگین دورها: ${fin.rawMeanText} هرتز — همساز با نرخ استاندارد ${fin.snapTargetHz} (انحراف ${SampleRateMath.fmt(fin.snapDeviationPct, 4)}٪)"
                    else
                        "مقدار خام میانگین دورها: ${fin.rawMeanText} هرتز (در آستانهٔ ۰٫۱٪ نرخ استانداردی نبود)"
                    val agreementPart = if (fin.agreementPct.isNaN()) ""
                        else " — اختلاف دو روش: ${SampleRateMath.fmt(fin.agreementPct, 2)}٪"
                    tvResultMeta.text = rawLine + "\n" +
                        "میانگین ${faNum(fin.valueCount)} مقدار معتبر از ${faNum(fin.roundsCompleted)} دور خودکار — " +
                        "وضعیت: ${fin.confidenceLabel}$agreementPart\n" + getString(R.string.result_adc_note)
                    heroCard.visibility = View.VISIBLE
                    appendLog(getString(R.string.result_rate_fmt, fin.finalRateRounded.toString()))
                    // زنجیرهٔ کامل استخراج عدد نهایی در گزارش متنی صفحه
                    if (fin.derivationText.isNotBlank()) appendLog("زنجیرهٔ استخراج عدد نهایی:\n" + fin.derivationText)
                } else {
                    appendLog("عدد نهایی موجود نیست: هیچ اندازه‌گیری معتبری ثبت نشد.")
                }
                // تولید PDF در پس‌زمینه با نمایش مرحله‌به‌مرحلهٔ پیشرفت
                if (html != null) {
                    tvPdf.visibility = View.VISIBLE
                    tvPdf.text = getString(R.string.pdf_preparing)
                    appendLog(getString(R.string.pdf_preparing))
                    val pdfFile = File(dir, "report.pdf")
                    WebViewPdfRenderer(this).render(
                        html,
                        pdfFile,
                        onProgress = { done, total ->
                            // روی main thread صدا زده می‌شود
                            tvPdf.text = getString(R.string.pdf_page_fmt, faNum(done), faNum(total))
                        }
                    ) { ok, err ->
                        if (isFinishing || isDestroyed) return@render
                        if (ok) {
                            tvPdf.text = getString(R.string.pdf_done_with_path, pdfFile.name)
                            appendLog(getString(R.string.done_pdf))
                            Toast.makeText(this, getString(R.string.done_pdf), Toast.LENGTH_SHORT).show()
                        } else {
                            tvPdf.text = getString(R.string.done_no_pdf, err ?: "")
                            appendLog(getString(R.string.done_no_pdf, err ?: ""))
                        }
                    }
                }
            }
        }
    }

    private fun onProgress(ev: ExperimentOrchestrator.ProgressEvent) {
        if (isFinishing || isDestroyed) return
        tvStage.text = ev.stage
        pb.progress = ev.overallPct
        // درصد پیشرفت بزرگ و واقعی (بر اساس گام‌های انجام‌شده)
        tvPctBig.text = faNum(ev.overallPct) + "٪"
        tvPct.text = "پیشرفت کل: ${ev.overallPct}٪ — ${SampleRateMath.fmt(ev.elapsedMs / 1000.0, 1)} ثانیه سپری شده"
        // شناسایی خودکار گوشی — بولد و هایلایت‌شده
        if (!ev.deviceLine.isNullOrBlank()) {
            tvDevice.text = getString(R.string.device_identified_line, ev.deviceLine)
            tvDevice.visibility = View.VISIBLE
        }
        val ratePart = ev.currentRate?.let { "نرخ در حال آزمایش: ${it} هرتز — " } ?: ""
        val repPart = if (ev.repIndex > 0) getString(R.string.round_progress_fmt, ev.repIndex, ev.repTarget) else ""
        tvDetail.text = "$ratePart$repPart\nموفق: ${ev.okCount} — ناموفق: ${ev.failCount}\n${ev.message}"
        tvStatus.text = "Timestamp: ${ev.timestampStatus}\nضبط: ${ev.recordStatus}\nکیفیت داده: ${ev.qualityStatus}"
        if (!ev.hint.isNullOrBlank()) {
            tvHint.text = ev.hint
            tvHint.visibility = View.VISIBLE
            appendLog(ev.hint)
        }
        appendLog(ev.message)
    }

    /** تبدیل ارقام لاتین به فارسی برای نمایش */
    private fun faNum(v: Int): String = faNum(v.toString())

    private fun faNum(s: String): String {
        val fa = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
        return s.map { if (it in '0'..'9') fa[it - '0'] else it }.joinToString("")
    }

    private fun appendLog(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        logSb.append("[").append(ts).append("] ").append(msg).append("\n")
        tvLog.text = logSb.toString()
    }

    override fun onDestroy() {
        super.onDestroy()
        cancelled = true // توقف امن ضبط در صورت خروج از صفحه (بخش ۱۳ سند مأموریت)
    }
}
