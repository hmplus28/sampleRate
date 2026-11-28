package com.example.sampleratelab.ui

import android.app.Activity
import android.graphics.pdf.PdfDocument
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.max

/**
 * تبدیل HTML فارسی (RTL) به فایل PDF صفحات A4 با استفاده از WebView + PdfDocument.
 *
 * چرا این روش؟ متن فارسی با شکل‌دهی صحیح حروف و پشتیبانی کامل RTL توسط
 * موتور متن سیستم اندروید رندر می‌شود؛ جدول‌ها و نمودارهای SVG نیز
 * بدون کتابخانه جانبی پشتیبانی می‌شوند.
 *
 * جزئیات فنی:
 *  - عرض محتوای WebView دقیقاً برابر عرض صفحه A4 بر حسب پیکسل با چگالی صفحه نمایش
 *    گرفته می‌شود، سپس هر صفحه با مقیاس 1/pxPerPt روی بوم PdfDocument کشیده می‌شود.
 *  - WebView روی لایه نرم (SOFTWARE) و خارج از دید رندر می‌شود تا draw به Canvas
 *    همیشه کامل و صحیح انجام شود.
 *
 *  مهم برای پاسخ‌گویی UI:
 *  - ترسیم صفحات «صفحه‌به‌صفحه» و به‌صورت غیرهمزمان (هر صفحه در یک post جدا از
 *    Main Looper) انجام می‌شود تا بین صفحات، رابط کاربری فرصت رفرش داشته باشد و
 *    برنامه هنگ نکند (مشکل نسخه‌های قبلی که همهٔ صفحات در یک فریم کشیده می‌شدند).
 *  - پیشرفت تولید با onProgress(done, total) به فراخواننده گزارش می‌شود.
 */
class WebViewPdfRenderer(private val activity: Activity) {

    private val mainHandler = Handler(Looper.getMainLooper())

    /** رندر HTML به PDF؛ onProgress(done,total) و onDone روی main thread صدا زده می‌شوند. */
    fun render(
        html: String,
        outFile: File,
        onProgress: (Int, Int) -> Unit,
        onDone: (Boolean, String?) -> Unit
    ) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val webView = WebView(activity)
        webView.settings.javaScriptEnabled = false
        webView.settings.defaultTextEncodingName = "utf-8"
        webView.settings.loadWithOverviewMode = false
        webView.settings.useWideViewPort = false
        webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        webView.visibility = View.VISIBLE
        webView.translationX = -20000f // خارج از دید ولی قابل draw

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                // کمی تأخیر تا فونت‌ها و layout کاملاً settle شوند
                mainHandler.postDelayed({
                    if (activity.isFinishing || activity.isDestroyed) {
                        safeRemove(content, webView)
                        onDone(false, "فعالیت در حال بستن است؛ PDF تولید نشد")
                        return@postDelayed
                    }
                    doRender(view, outFile, onProgress, onDone, content)
                }, 450)
            }
        }
        content.addView(webView, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    }

    /** حالت موقت رندر برای اجرای صفحه‌به‌صفحهٔ غیرهمزمان */
    private inner class RenderState(
        val view: WebView,
        val outFile: File,
        val content: ViewGroup,
        val onProgress: (Int, Int) -> Unit,
        val onDone: (Boolean, String?) -> Unit,
        val doc: PdfDocument,
        val pages: Int,
        val pageHpx: Int,
        val pageWpx: Int,
        val pxPerPt: Float
    ) {
        var finished = false
    }

    private fun doRender(
        view: WebView,
        outFile: File,
        onProgress: (Int, Int) -> Unit,
        onDone: (Boolean, String?) -> Unit,
        content: ViewGroup
    ) {
        var state: RenderState? = null
        try {
            val d = activity.resources.displayMetrics.density
            val pxPerPt = max(0.75f, d / 72f)
            val pageWpx = (595f * pxPerPt).toInt()
            val pageHpx = (842f * pxPerPt).toInt()

            view.measure(
                View.MeasureSpec.makeMeasureSpec(pageWpx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val contentH = max(view.measuredHeight, pageHpx)
            view.layout(0, 0, pageWpx, contentH)

            val pages = ceil(contentH.toDouble() / pageHpx).toInt().coerceIn(1, 200)
            state = RenderState(view, outFile, content, onProgress, onDone,
                PdfDocument(), pages, pageHpx, pageWpx, pxPerPt)
            onProgress(0, pages)
            drawPage(state, 0)
        } catch (t: Throwable) {
            state?.doc?.close()
            safeRemove(content, view)
            onDone(false, "${t.javaClass.simpleName}: ${t.message ?: "خطای ناشناخته"}")
        }
    }

    /** ترسیم یک صفحه و سپس واگذاری Main Looper به UI قبل از صفحهٔ بعد */
    private fun drawPage(s: RenderState, i: Int) {
        if (s.finished) return
        try {
            if (activity.isFinishing || activity.isDestroyed) {
                s.finished = true
                s.doc.close()
                safeRemove(s.content, s.view)
                s.onDone(false, "فعالیت در حال بستن است؛ PDF ناقص ماند")
                return
            }
            val page = s.doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            val canvas = page.canvas
            canvas.save()
            canvas.scale(1f / s.pxPerPt, 1f / s.pxPerPt)
            // جابه‌جایی و برش در فضای محتوا: صفحه i فقط پیکسل‌های [i*pageHpx, (i+1)*pageHpx) را می‌بیند
            canvas.translate(0f, -(i * s.pageHpx).toFloat())
            canvas.clipRect(0f, (i * s.pageHpx).toFloat(), s.pageWpx.toFloat(), ((i + 1) * s.pageHpx).toFloat())
            s.view.draw(canvas)
            canvas.restore()
            s.doc.finishPage(page)

            s.onProgress(i + 1, s.pages)

            if (i + 1 < s.pages) {
                mainHandler.post { drawPage(s, i + 1) }
            } else {
                s.finished = true
                FileOutputStream(s.outFile).use { s.doc.writeTo(it) }
                s.doc.close()
                safeRemove(s.content, s.view)
                s.onDone(true, null)
            }
        } catch (t: Throwable) {
            if (!s.finished) {
                s.finished = true
                try { s.doc.close() } catch (_: Exception) {}
                safeRemove(s.content, s.view)
                s.onDone(false, "${t.javaClass.simpleName}: ${t.message ?: "خطای ناشناخته"}")
            }
        }
    }

    private fun safeRemove(content: ViewGroup, webView: WebView) {
        try {
            content.removeView(webView)
            webView.destroy()
        } catch (e: Exception) { /* ignore */ }
    }
}
