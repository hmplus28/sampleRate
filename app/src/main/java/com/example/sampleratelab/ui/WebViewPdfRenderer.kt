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
 */
class WebViewPdfRenderer(private val activity: Activity) {

    private val mainHandler = Handler(Looper.getMainLooper())

    /** رندر HTML به PDF؛ callback روی main thread فراخوانی می‌شود. */
    fun render(html: String, outFile: File, onDone: (Boolean, String?) -> Unit) {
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
                    doRender(view, outFile, onDone, content)
                }, 450)
            }
        }
        content.addView(webView, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    }

    private fun doRender(view: WebView, outFile: File, onDone: (Boolean, String?) -> Unit, content: ViewGroup) {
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
            val doc = PdfDocument()
            for (i in 0 until pages) {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
                val canvas = page.canvas
                canvas.save()
                canvas.scale(1f / pxPerPt, 1f / pxPerPt)
                // جابه‌جایی و برش در فضای محتوا: صفحه i فقط پیکسل‌های [i*pageHpx, (i+1)*pageHpx) را می‌بیند
                canvas.translate(0f, -(i * pageHpx).toFloat())
                canvas.clipRect(0f, (i * pageHpx).toFloat(), pageWpx.toFloat(), ((i + 1) * pageHpx).toFloat())
                view.draw(canvas)
                canvas.restore()
                doc.finishPage(page)
            }
            FileOutputStream(outFile).use { doc.writeTo(it) }
            doc.close()
            onDone(true, null)
        } catch (t: Throwable) {
            onDone(false, "${t.javaClass.simpleName}: ${t.message ?: "خطای ناشناخته"}")
        } finally {
            safeRemove(content, view)
        }
    }

    private fun safeRemove(content: ViewGroup, webView: WebView) {
        try {
            content.removeView(webView)
            webView.destroy()
        } catch (e: Exception) { /* ignore */ }
    }
}
