package com.example.sampleratelab.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.sampleratelab.R
import com.example.sampleratelab.core.ReportStorage
import java.io.File

/**
 * فهرست گزارش‌های ذخیره‌شده با امکان باز کردن PDF، اشتراک‌گذاری داده‌های خام
 * (JSON/CSV) و حذف (بخش ۱۶ مأموریت: امکان حذف سوابق).
 */
class ReportsActivity : Activity() {

    private lateinit var llReports: LinearLayout
    private lateinit var tvEmpty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reports)
        llReports = findViewById(R.id.llReports)
        tvEmpty = findViewById(R.id.tvEmpty)
    }

    override fun onResume() {
        super.onResume()
        renderList()
    }

    private fun renderList() {
        llReports.removeAllViews()
        val reports = ReportStorage.listReports(this)
        tvEmpty.visibility = if (reports.isEmpty()) View.VISIBLE else View.GONE
        for (meta in reports) {
            llReports.addView(buildCard(meta))
        }
    }

    private fun buildCard(meta: ReportStorage.ReportMeta): View {
        val ctx = this
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = getDrawableCompat(R.drawable.bg_card)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, dp(12)) }
        }

        val title = TextView(ctx).apply {
            text = "${meta.createdAt} — ${meta.model}"
            textSize = 15f
            setTextColor(getColorCompat(R.color.text_primary))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val sub = TextView(ctx).apply {
            text = (if (meta.quick) "آزمایش سریع — " else "آزمایش جامع — ") + meta.conclusionLabel + " — نسخه " + meta.appVersion
            textSize = 12.5f
            setTextColor(getColorCompat(R.color.text_secondary))
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val dir = ReportStorage.reportDir(ctx, meta.id)
        val pdfFile = File(dir, "report.pdf")

        val btnOpen = smallButton(getString(R.string.open_pdf), R.drawable.btn_primary, "#FFFFFF")
        btnOpen.setOnClickListener {
            if (pdfFile.exists()) openOrSharePdf(pdfFile, meta.id) else
                Toast.makeText(ctx, "PDF تولید نشده است؛ داده‌ها قابل اشتراک‌گذاری هستند.", Toast.LENGTH_SHORT).show()
        }
        val btnData = smallButton(getString(R.string.share_data), R.drawable.btn_secondary, null)
        btnData.setOnClickListener { shareData(meta.id, pdfFile.exists()) }
        val btnDelete = smallButton(getString(R.string.delete), R.drawable.btn_danger, "#FFFFFF")
        btnDelete.setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle(getString(R.string.delete))
                .setMessage(getString(R.string.delete_confirm))
                .setPositiveButton(getString(R.string.delete)) { _, _ ->
                    ReportStorage.deleteReport(ctx, meta.id)
                    Toast.makeText(ctx, getString(R.string.deleted), Toast.LENGTH_SHORT).show()
                    renderList()
                }
                .setNegativeButton("انصراف", null)
                .show()
        }
        row.addView(btnOpen); row.addView(btnData); row.addView(btnDelete)

        card.addView(title)
        card.addView(sub)
        card.addView(row)
        return card
    }

    private fun smallButton(label: String, bgRes: Int, textColor: String?): Button {
        val b = Button(this)
        b.text = label
        b.background = getDrawableCompat(bgRes)
        b.stateListAnimator = null
        b.setTextColor(if (textColor != null) android.graphics.Color.parseColor(textColor) else getColorCompat(R.color.primary_dark))
        b.textSize = 13f
        b.isAllCaps = false
        b.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)).apply {
            setMargins(dp(4), dp(8), dp(4), 0)
        }
        b.setPadding(dp(14), 0, dp(14), 0)
        return b
    }

    private fun providerUri(id: String, fileName: String): Uri =
        Uri.parse("content://${packageName}.files/reports/$id/$fileName")

    private fun openOrSharePdf(pdfFile: File, id: String) {
        val uri = providerUri(id, "report.pdf")
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(view)
        } catch (e: Exception) {
            // نمایشگر PDF یافت نشد → اشتراک‌گذاری
            val share = Intent(Intent.ACTION_SEND)
                .setType("application/pdf")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try {
                startActivity(Intent.createChooser(share, "گزارش PDF"))
            } catch (e2: Exception) {
                Toast.makeText(this, getString(R.string.no_pdf_viewer), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun shareData(id: String, withPdf: Boolean) {
        val uris = ArrayList<Uri>()
        val jsonFile = File(ReportStorage.reportDir(this, id), "report.json")
        if (jsonFile.exists()) uris.add(providerUri(id, "report.json"))
        val csvFile = File(ReportStorage.reportDir(this, id), "results.csv")
        if (csvFile.exists()) uris.add(providerUri(id, "results.csv"))
        if (withPdf) uris.add(providerUri(id, "report.pdf"))
        if (uris.isEmpty()) {
            Toast.makeText(this, "فایل داده‌ای یافت نشد", Toast.LENGTH_SHORT).show()
            return
        }
        val i = Intent(Intent.ACTION_SEND_MULTIPLE)
        i.type = "*/*"
        i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(i, "اشتراک‌گذاری داده‌های آزمایش"))
        } catch (e: Exception) {
            Toast.makeText(this, "هیچ برنامه‌ای برای اشتراک‌گذاری یافت نشد", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun getDrawableCompat(res: Int): android.graphics.drawable.Drawable? =
        getDrawable(res)
    private fun getColorCompat(res: Int): Int = getColor(res)
}
