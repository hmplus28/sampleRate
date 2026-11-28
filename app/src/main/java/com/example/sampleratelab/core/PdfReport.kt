package com.example.sampleratelab.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * سازنده گزارش PDF فارسی (RTL) با چیدمان حرفه‌ای.
 *
 * روش کار: HTML فارسی با استایل و نمودارهای SVG ساخته می‌شود و سپس
 * WebViewPdfRenderer همان HTML را به صفحات A4 رندر می‌کند. مزیت این روش
 * این است که متن فارسی، شکل‌دهی حروف و جدول‌ها با موتور متن سیستم
 * (پشتیبانی کامل RTL) رندر می‌شوند.
 *
 * بخش‌های گزارش مطابق استاندارد آزمایشگاه:
 *  ۱) مشخصات دستگاه  ۲) شرایط آزمایش  ۳) نتایج هر آزمایش
 *  ۴) تحلیل آماری    ۵) مقایسه WAV و جریان  ۶) تحلیل علمی  ۷) نتیجه‌گیری
 */
object PdfReport {

    private const val C_PRIMARY = "#1a5fb4"
    private const val C_ORANGE = "#e66100"
    private const val C_GREEN = "#26a269"
    private const val C_RED = "#c01c28"
    private const val C_GRAY = "#6e6c70"

    fun buildHtml(report: ExperimentReport): String {
        val sb = StringBuilder()
        sb.append(htmlHead())
        sb.append(header(report))
        sb.append(sectionDevice(report))
        sb.append(sectionConditions(report))
        sb.append(sectionCharts(report))
        sb.append(sectionResults(report))
        sb.append(sectionStats(report))
        sb.append(sectionWav(report))
        sb.append(sectionDiagnostics(report))
        sb.append(sectionScience(report))
        sb.append(sectionConclusion(report))
        sb.append(footer(report))
        sb.append("</body></html>")
        return sb.toString()
    }

    // ---------------- ساختار HTML ----------------

    private fun htmlHead(): String = """
<!DOCTYPE html><html dir="rtl" lang="fa"><head><meta charset="utf-8"/>
<style>
  body { font-family: 'Vazirmatn','Vazir','Noto Naskh Arabic','Droid Arabic Naskh',sans-serif;
         direction: rtl; margin: 28px 26px; color:#242428; font-size: 12.5px; line-height: 1.75; }
  h1 { font-size: 21px; color: $C_PRIMARY; margin: 0 0 4px 0; }
  h2 { font-size: 16px; color: #ffffff; background: $C_PRIMARY; padding: 7px 14px;
       border-radius: 6px; margin: 26px 0 10px 0; }
  h3 { font-size: 13.5px; color: $C_PRIMARY; margin: 14px 0 6px 0; }
  table { width: 100%; border-collapse: collapse; margin: 8px 0 14px 0; font-size: 11.5px; }
  th { background: #eef3fa; color: #17314f; border: 1px solid #b9cbe2; padding: 5px 7px; text-align: right; }
  td { border: 1px solid #ccd6e4; padding: 4px 7px; text-align: right; }
  tr:nth-child(even) td { background: #f7f9fc; }
  .sub { color:#555; font-size: 11px; }
  .meta { border:1px solid #cfd8e3; background:#f4f7fb; border-radius:8px; padding:12px 16px; }
  .meta table { margin: 0; }
  .note { background:#fff8e6; border:1px solid #e4c97a; border-radius:6px; padding:8px 12px; font-size:11.5px; }
  .warn { background:#fdeeee; border:1px solid #e3a7a7; border-radius:6px; padding:8px 12px; font-size:11.5px; }
  .ok   { background:#eaf7ef; border:1px solid #9fd9b4; border-radius:6px; padding:10px 14px; }
  .box  { border:1px solid #ccd6e4; border-radius:6px; padding:10px 14px; background:#fbfcfe; }
  .svgwrap { text-align:center; margin: 10px 0 16px 0; }
  .small { font-size: 10.5px; color:#666; }
  .kv td { width: 50%; }
  .invalid td { color:#8a1f1f; background:#fdf3f3 !important; }
  .secnum { display:inline-block; background:$C_ORANGE; color:#fff; border-radius:4px;
            padding:1px 8px; margin-left:8px; font-size:12px; }
</style></head><body>
"""

    private fun header(r: ExperimentReport): String {
        val hero = r.final?.let { f ->
            val agreementPart = if (f.agreementPct.isNaN()) "" else " · اختلاف دو روش: ${SampleRateMath.fmt(f.agreementPct, 2)}٪"
            val cvPart = if (f.cvPct.isNaN()) "" else " · CV: ${SampleRateMath.fmt(f.cvPct, 2)}٪"
            val rawPart = if (f.snapTargetHz > 0)
                "مقدار خام میانگین دورها: ${f.rawMeanText} هرتز — با قاعدهٔ همسازسازی (انحراف ${SampleRateMath.fmt(f.snapDeviationPct, 4)}٪ ≤ ۰٫۱٪) به نرخ استاندارد ${f.snapTargetHz} نمایش داده می‌شود"
            else
                "مقدار خام میانگین دورها: ${f.rawMeanText} هرتز — در آستانهٔ ۰٫۱٪ هیچ نرخ استانداردی نبود و گردشدهٔ خام نمایش داده می‌شود"
            """
<div style="background:linear-gradient(90deg,#1a5fb4,#123e7c); color:#ffffff; border-radius:10px; padding:14px 18px; margin:10px 0 14px 0;">
  <div style="font-size:11px; opacity:.92;">نتیجهٔ نهایی — گوشی شما</div>
  <div style="font-size:16px; font-weight:800; margin-top:3px;">${esc(f.deviceLine)}</div>
  <div style="font-size:23px; font-weight:900; margin-top:5px;">نرخ نمونه‌برداری اندازه‌گیری‌شده: ${f.finalRateRounded} هرتز</div>
  <div style="font-size:11px; opacity:.92; margin-top:5px;">${esc(rawPart)}<br/>میانگین ${f.valueCount} مقدار معتبر از ${f.roundsCompleted} دور اندازه‌گیری خودکار$agreementPart$cvPart · وضعیت: ${esc(f.confidenceLabel)}<br/>این عدد نرخ جریان تحویل‌شده به برنامه است؛ نرخ خام ADC از APIهای استاندارد قابل مشاهده نیست. جزئیات کامل محاسبه در بخش «زنجیرهٔ استخراج عدد نهایی» آمده است.</div>
</div>
"""
        } ?: ""
        return """
<div style="border-bottom:3px solid $C_PRIMARY; padding-bottom:10px; margin-bottom:14px;">
  <h1>گزارش آزمایشگاه نرخ نمونه‌برداری مسیر ضبط صوت</h1>
  <div class="sub">Sample Rate Lab — اندازه‌گیری نرخ جریان صوتی تحویل‌شده به اپلیکیشن در اندروید</div>
</div>
<div class="meta"><table>
  <tr><td>دستگاه</td><td><b>${esc(r.device.brand)} ${esc(r.device.model)}</b> — Android ${esc(r.device.androidVersion)} (API ${r.device.apiLevel})</td></tr>
  <tr><td>تاریخ آزمایش</td><td>${esc(ReportStorage.formatEpoch(r.conditions.startedAtEpochMs))}</td></tr>
  <tr><td>شناسه گزارش</td><td>${esc(r.id)}</td></tr>
  <tr><td>نسخه برنامه</td><td>${esc(r.conditions.appVersionName)} (کد ${r.conditions.appVersionCode})</td></tr>
  <tr><td>مدت کل آزمایش</td><td>${SampleRateMath.fmt(r.elapsedSeconds, 1)} ثانیه</td></tr>
  <tr><td>دستگاه ورودی فعال</td><td>${esc(r.conditions.activeInputDevice)}</td></tr>
</table></div>
$hero
"""
    }

    private fun sectionDevice(r: ExperimentReport): String {
        val sb = StringBuilder()
        sb.append("<h2><span class='secnum'>۱</span> مشخصات دستگاه و سیستم</h2>")
        r.device.sections.forEach { s ->
            sb.append("<h3>${esc(s.title)}</h3><table>")
            s.rows.forEach {
                sb.append("<tr><td>${esc(it.label)}</td><td>${esc(it.value)}</td></tr>")
            }
            sb.append("</table>")
        }
        return sb.toString()
    }

    private fun sectionConditions(r: ExperimentReport): String {
        val c = r.conditions
        val dbFs = AmbientPolicy.rmsToDbFs(c.ambientRms)
        val ambient = if (c.ambientRms.isNaN()) "نامشخص / در دسترس نیست"
        else SampleRateMath.fmt(c.ambientRms, 5) + " (RMS نرمال‌شده ≈ " + SampleRateMath.fmt(dbFs, 1) + " dBFS)"
        val ambTxt = if (c.ambientRms.isNaN()) "" else " — ${AmbientPolicy.levelLabel(c.ambientRms)}"
        return """
<h2><span class='secnum'>۲</span> شرایط آزمایش</h2>
<table class="kv">
  <tr><td>منبع صدا (AudioSource)</td><td>${esc(c.audioSource)}</td></tr>
  <tr><td>فرمت ضبط</td><td>${esc(c.encoding)} — ${c.channels} کانال</td></tr>
  <tr><td>مدت هر تلاش / Warm-up</td><td>${c.attemptDurationMs} ms / ${c.warmupMs} ms</td></tr>
  <tr><td>دورهای خودکار هر نرخ / حداکثر تلاش هر نرخ</td><td>${c.rounds} دور / ${c.maxAttemptsPerRate} تلاش</td></tr>
  <tr><td>آستانه پایداری (CV)</td><td>${ValidationPolicy.STABLE_CV_PCT}٪</td></tr>
  <tr><td>نرخ‌های آزمایش‌شده</td><td>${c.ratesTested.joinToString("، ")} Hz</td></tr>
  <tr><td>سطح صدای محیط</td><td>$ambient$ambTxt</td></tr>
  <tr><td>مجوز میکروفون</td><td>${if (c.micPermissionGranted) "دارد" else "ندارد"}</td></tr>
  <tr><td>ذخیره فایل WAV</td><td>${if (c.saveWav) "فعال (با انتخاب کاربر)" else "غیرفعال"}</td></tr>
  <tr><td>وضعیت پایان</td><td>${if (c.cancelled) "لغو‌شده توسط کاربر (گزارش ناقص ولی معتبر)" else "کامل"}</td></tr>
</table>
"""
    }

    private fun sectionCharts(r: ExperimentReport): String {
        val sb = StringBuilder()
        sb.append("<h2><span class='secnum'>نمودارها</span> مقایسه و پایداری</h2>")

        // نمودار ۱: مقایسه نرخ درخواستی / اعلام‌شده / Timestamp / تجربی
        val labels = mutableListOf<String>()
        val sReq = mutableListOf<Double?>(); val sDec = mutableListOf<Double?>()
        val sTs = mutableListOf<Double?>(); val sEmp = mutableListOf<Double?>()
        r.rates.forEach { rr ->
            labels.add(rr.requestedRate.toString())
            sReq.add(rr.requestedRate.toDouble())
            sDec.add(rr.declaredRates.maxOrNull()?.toDouble())
            sTs.add(rr.tsStats?.mean)
            sEmp.add(rr.empStats?.mean)
        }
        if (labels.isNotEmpty()) {
            sb.append("<div class='svgwrap'>").append(
                svgGroupedBars(
                    labels,
                    listOf(
                        "نرخ درخواستی" to sReq,
                        "نرخ اعلام‌شده AudioRecord" to sDec,
                        "میانگین Timestamp" to sTs,
                        "میانگین شمارش نمونه" to sEmp
                    ),
                    listOf(C_PRIMARY, C_ORANGE, C_GREEN, C_GRAY)
                )
            ).append("<div class='small'>نمودار ۱ — مقایسه نرخ درخواستی، نرخ اعلام‌شده، میانگین نرخ Timestamp و میانگین نرخ شمارش نمونه (هرتز)</div></div>")
        }

        // نمودار ۲: نرخ در تکرارهای مختلف (نرخ اصلی 48000 یا اولین نرخ دارای آمار)
        val primary = r.rates.firstOrNull { it.tsStats != null }
        if (primary != null) {
            val xs = primary.attempts.map { it.attemptNo.toDouble() }
            val tsPts = primary.attempts.map { if (it.timestampFs.isNaN()) null else it.timestampFs }
            val empPts = primary.attempts.map { if (it.empiricalFs.isNaN()) null else it.empiricalFs }
            sb.append("<div class='svgwrap'>").append(
                svgLineChart(
                    xs,
                    listOf("نرخ Timestamp" to tsPts, "نرخ شمارش نمونه" to empPts),
                    listOf(C_GREEN, C_ORANGE),
                    primary.requestedRate
                )
            ).append("<div class='small'>نمودار ۲ — تغییرات نرخ اندازه‌گیری‌شده در تکرارهای مختلف برای نرخ ${primary.requestedRate} هرتز</div></div>")
        }

        // نمودار ۳: پایداری Timestamp در طول آزمایش (نرخ لحظه‌ای)
        val attempt = primary?.attempts?.firstOrNull { it.tsSeriesT.size >= 3 }
        if (attempt != null) {
            val t = attempt.tsSeriesT
            val f = attempt.tsSeriesF
            val xs = ArrayList<Double>()
            val ys = ArrayList<Double?>()
            for (i in 1 until t.size) {
                val dt = t[i] - t[i - 1]
                if (dt > 0) {
                    xs.add(t[i])
                    ys.add((f[i] - f[i - 1]) / dt)
                }
            }
            if (xs.isNotEmpty()) {
                sb.append("<div class='svgwrap'>").append(
                    svgLineChart(xs, listOf("نرخ لحظه‌ای (Δf/Δt)" to ys), listOf(C_PRIMARY), attempt.requestedRate, "زمان (ثانیه)")
                ).append("<div class='small'>نمودار ۳ — پایداری Timestamp در طول تلاش معتبر اول برای نرخ ${attempt.requestedRate} هرتز (تلاش شماره ${attempt.attemptNo})</div></div>")
            }
        }
        return sb.toString()
    }

    private fun sectionResults(r: ExperimentReport): String {
        val sb = StringBuilder()
        sb.append("<h2><span class='secnum'>۳</span> نتایج هر آزمایش</h2>")
        r.rates.forEach { rr ->
            sb.append("<h3>نرخ درخواستی ${rr.requestedRate} هرتز</h3>")
            sb.append("<table><tr><th>تلاش</th><th>نرخ اعلام‌شده</th><th>فریم‌ها</th><th>مدت (s)</th><th>نرخ Timestamp</th><th>R²</th><th>نرخ تجربی</th><th>اندپوینت</th><th>جفت‌های TS</th><th>اعتبار</th></tr>")
            rr.attempts.forEach { a ->
                val cls = if (!a.valid) " class='invalid'" else ""
                val reason = if (a.invalidReasons.isEmpty()) "معتبر" else esc(a.invalidReasons.joinToString(" ؛ "))
                sb.append("<tr$cls><td>${a.attemptNo}</td><td>${if (a.declaredRate > 0) a.declaredRate else "—"}</td><td>${a.framesRead}</td><td>${SampleRateMath.fmt(a.measuredSeconds, 2)}</td><td>${SampleRateMath.fmt(a.timestampFs, 1)}</td><td>${SampleRateMath.fmt(a.timestampR2, 4)}</td><td>${SampleRateMath.fmt(a.empiricalFs, 1)}</td><td>${SampleRateMath.fmt(a.endpointFs, 1)}</td><td>${a.tsAccepted}/${a.tsAccepted + a.tsRejected}</td><td>$reason</td></tr>")
            }
            sb.append("</table>")
            sb.append("<div class='box'><b>طبقه‌بندی:</b> ${esc(rr.rateClass)}<br/><b>پایداری:</b> ${esc(rr.stability)}<br/><b>معیار توقف:</b> ${esc(rr.stopCriterion)}</div>")
        }
        return sb.toString()
    }

    private fun sectionStats(r: ExperimentReport): String {
        val sb = StringBuilder()
        sb.append("<h2><span class='secnum'>۴</span> تحلیل آماری (مبنای رگرسیون AudioTimestamp)</h2>")
        sb.append("<table><tr><th>نرخ</th><th>n معتبر</th><th>میانگین</th><th>میانه</th><th>کمینه</th><th>بیشینه</th><th>انحراف معیار</th><th>CV٪</th><th>دامنه</th><th>CI ۹۵٪</th><th>اختلاف با درخواستی٪</th><th>اختلاف با اعلامی٪</th></tr>")
        r.rates.forEach { rr ->
            val s = rr.tsStats ?: return@forEach
            sb.append("<tr><td>${rr.requestedRate}</td><td>${s.count}</td><td>${SampleRateMath.fmt(s.mean, 2)}</td><td>${SampleRateMath.fmt(s.median, 2)}</td><td>${SampleRateMath.fmt(s.min, 2)}</td><td>${SampleRateMath.fmt(s.max, 2)}</td><td>${SampleRateMath.fmt(s.std, 3)}</td><td>${SampleRateMath.fmt(s.cvPct, 3)}</td><td>${SampleRateMath.fmt(s.range, 2)}</td><td>[${SampleRateMath.fmt(s.ci95Low, 2)} , ${SampleRateMath.fmt(s.ci95High, 2)}]</td><td>${SampleRateMath.fmt(s.devFromRequestedPct, 3)}</td><td>${SampleRateMath.fmt(s.devFromDeclaredPct, 3)}</td></tr>")
        }
        sb.append("</table>")
        val emp = r.rates.firstOrNull { it.empStats != null }?.empStats
        if (emp != null) {
            sb.append("<div class='box'><b>یادآوری:</b> آماره‌های بخش ۴ بر اساس نرخ حاصل از رگرسیون AudioTimestamp هستند. آماره‌های روش شمارش نمونه در فایل results.csv و JSON کامل موجود است؛ دو روش ماهیت اندازه‌گیری متفاوتی دارند و بدون دلیل میانگین‌گیری کورکورانه بین آن‌ها انجام نمی‌شود.</div>")
        }
        return sb.toString()
    }

    private fun sectionWav(r: ExperimentReport): String {
        if (r.wavChecks.isEmpty()) {
            return "<h2><span class='secnum'>۵</span> مقایسه فایل WAV و جریان ضبط</h2><div class='box'>در این اجرا ذخیره فایل WAV فعال نشده بود یا تلاش معتبری برای ذخیره وجود نداشت؛ مقایسه انجام نشد.</div>"
        }
        val sb = StringBuilder()
        sb.append("<h2><span class='secnum'>۵</span> مقایسه فایل WAV و جریان ضبط</h2>")
        sb.append("<div class='note'>نرخ هدر WAV به‌صورت مستقل از خود فایل خوانده و اعتبارسنجی شده است (RIFF، fmt، data و سازگاری اندازه‌ها)، نه از مقدار تنظیم‌شده در برنامه.</div>")
        r.wavChecks.forEach { w ->
            sb.append("<h3>${esc(w.fileName)} (نرخ درخواستی ${w.requestedRate} Hz)</h3><table>")
            sb.append("<tr><td>فرمت / کانال / عمق بیت</td><td>${esc(w.wav.formatName)} / ${w.wav.channels} / ${w.wav.bitsPerSample} bit</td></tr>")
            sb.append("<tr><td>نرخ هدر WAV</td><td>${w.wav.sampleRate} Hz</td></tr>")
            sb.append("<tr><td>ByteRate / BlockAlign</td><td>${w.wav.byteRate} / ${w.wav.blockAlign}</td></tr>")
            sb.append("<tr><td>Data Chunk اعلام‌شده / واقعی</td><td>${w.wav.dataChunkSize} / ${w.wav.actualDataBytes} بایت</td></tr>")
            sb.append("<tr><td>تعداد فریم / مدت فایل</td><td>${w.wav.frames} فریم / ${SampleRateMath.fmt(w.wav.durationSeconds, 3)} ثانیه</td></tr>")
            sb.append("<tr><td>نرخ اعلام‌شده جریان ضبط</td><td>${w.streamDeclaredRate} Hz</td></tr>")
            sb.append("<tr><td>نرخ اندازه‌گیری‌شده جریان</td><td>${SampleRateMath.fmt(w.streamMeasuredFs, 1)} Hz</td></tr>")
            sb.append("<tr><td>اختلاف هدر با جریان اعلامی / اندازه‌گیری‌شده</td><td>${SampleRateMath.fmt(w.headerVsStreamDeclaredPct, 3)}٪ / ${SampleRateMath.fmt(w.headerVsStreamMeasuredPct, 3)}٪</td></tr>")
            sb.append("<tr><td>سازگاری مدت فایل با جریان</td><td>${if (w.framesConsistentWithStream) "بله" else "خیر"}</td></tr>")
            sb.append("<tr><td>سایر مشکلات هدر</td><td>${if (w.wav.issues.isEmpty()) "موردی یافت نشد" else esc(w.wav.issues.joinToString(" ؛ "))}</td></tr>")
            sb.append("</table><div class='box'>${esc(w.note)}</div>")
        }
        return sb.toString()
    }

    private fun sectionDiagnostics(r: ExperimentReport): String {
        if (r.diagnostics.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("<h2><span class='secnum'>+</span> آزمایش‌های تشخیصی پیشرفته</h2>")
        sb.append("<table><tr><th>آزمایش</th><th>دسته</th><th>ساخت</th><th>نرخ اعلامی</th><th>نرخ Timestamp</th><th>نرخ تجربی</th><th>توضیح</th></tr>")
        r.diagnostics.forEach { d ->
            sb.append("<tr><td>${esc(d.name)}</td><td>${esc(d.category)}</td><td>${if (d.created) "بله" else "خیر"}</td><td>${if (d.declaredRate > 0) d.declaredRate else "—"}</td><td>${SampleRateMath.fmt(d.timestampFs, 1)}</td><td>${SampleRateMath.fmt(d.empiricalFs, 1)}</td><td>${esc(d.note)}</td></tr>")
        }
        sb.append("</table>")
        sb.append("<div class='note'>نتایج این بخش جدا از آزمایش اصلی نگهداری می‌شود و در آماره‌های بخش ۴ دخالت داده نمی‌شود.</div>")
        return sb.toString()
    }

    private fun sectionScience(r: ExperimentReport): String {
        val resampling = r.wavChecks.any { it.resamplingSuspected }
        return """
<h2><span class='secnum'>۶</span> تحلیل علمی — چه چیزی اندازه‌گیری شده است؟</h2>
<div class="box">
<p><b>۱. آنچه مستقیماً اندازه‌گیری شده:</b> نرخ جریان صوتی تحویل‌شده به اپلیکیشن (Capture Stream) با دو روش مستقل: رگرسیون خطی AudioTimestamp و شمارش فریم‌ها نسبت به زمان ساعت سیستم.</p>
<p><b>۲. آنچه از تنظیمات سیستم خوانده شده:</b> نرخ اعلام‌شده AudioRecord.sampleRate — این مقدار پیکربندی مسیر ضبط است، نه اندازه‌گیری مستقل.</p>
<p><b>۳. آنچه از هدر فایل استخراج شده:</b> نرخ و ساختار فایل WAV که به‌صورت مستقل از خود فایل خوانده و اعتبارسنجی شده است.</p>
<p><b>۴. Resampling:</b> ${if (resampling) "شواهدی از تفاوت نرخ هدر با نرخ جریان یافت شد؛ جزئیات در بخش ۵ آمده است." else "در فایل‌های ذخیره‌شده این اجرا، شواهدی از تفاوت نرخ هدر با نرخ جریان دیده نشد. نکته مهم: اگر سیستم صوتی به‌صورت داخلی برای مسیر ضبط تبدیل نرخ انجام داده باشد، این آزمایش آن را به‌طور مستقیم مشاهده نمی‌کند."}</p>
<p><b>۵. نرخ خام ADC:</b> نرخ نمونه‌برداری خام ADC میکروفون از APIهای استاندارد اندروید قابل مشاهده نیست. Audio HAL و DSP ممکن است با نرخ دیگری نمونه‌برداری کرده و نتیجه را تبدیل کنند؛ بنابراین در این گزارش هیچ ادعایی درباره نرخ ADC مطرح نمی‌شود.</p>
<p><b>۶. محدودیت‌های روش:</b></p>
<ul>
  <li>AudioTimestamp زمان‌بندی مسیر capture را گزارش می‌کند و کیفیت آن به پیاده‌سازی سازنده دستگاه وابسته است؛ جفت‌های نامعتبر/پرشی فیلتر شده و تعدادشان در گزارش آمده است.</li>
  <li>نرخ تجربی شمارش نمونه به زمان‌بندی حلقه خواندن وابسته است و در صورت blocking-read طولانی، متأثر می‌شود؛ به همین دلیل مقایسه دو روش گزارش می‌شود.</li>
  <li>مدت هر تلاش کوتاه است (چند ثانیه)؛ انحراف کوتاه‌مدت کلاک صوتی در آماره‌ها دیده می‌شود اما دقت بسیار ریز (کمتر از ۰.۰۱٪) تضمین نمی‌شود.</li>
  <li>پذیرفته‌شدن یک نرخ توسط AudioRecord به معنی پشتیبانی مستقیم سخت‌افزار از آن نرخ نیست؛ ممکن است HAL/DSP تبدیل نرخ انجام داده باشند.</li>
  <li>فهرست نرخ‌های اعلامی AudioDeviceInfo لزوماً پشتیبانی واقعی ADC از همه آن‌ها را اثبات نمی‌کند.</li>
</ul>
</div>
"""
    }

    private fun sectionConclusion(r: ExperimentReport): String {
        val c = r.conclusion
        val cls = when (c.code) {
            "HIGH_STREAM_CONFIDENCE" -> "ok"
            "UNSTABLE", "NO_STREAM" -> "warn"
            else -> "note"
        }
        // زنجیرهٔ استخراج عدد نهایی — چطور از دورهای خام به عدد نمایشی رسیدیم
        val derivation = r.final?.derivationText?.takeIf { it.isNotBlank() }?.let { d ->
            """
<h2><span class='secnum'>۸</span> زنجیرهٔ استخراج عدد نهایی — چطور این عدد به دست آمد؟</h2>
<div class="box" style="font-size:12px; line-height:1.9;">
${d.split("\n").joinToString("<br/>") { esc(it) }}
</div>
<div class="note">هدف این بخش این است که هر عدد نمایش‌داده‌شده قابل ردیابی باشد: از مقادیر خام هر دور، تا میانگین و آماره‌ها، تا قاعدهٔ نمایش عدد نهایی. هیچ عددی بدون ذکر مبدأ گزارش نمی‌شود.</div>
"""
        } ?: ""
        val conclusionBlock = """
<h2><span class='secnum'>۷</span> نتیجه‌گیری</h2>
<div class="$cls">
  <p><b>وضعیت: ${esc(c.label)}</b></p>
  <p>${esc(c.text)}</p>
  <p class="small">${esc(c.adcNote)}</p>
</div>
"""
        return conclusionBlock + derivation
    }

    private fun footer(r: ExperimentReport): String = """
<div class="small" style="margin-top:22px; border-top:1px solid #ccc; padding-top:8px;">
Sample Rate Lab v${esc(r.conditions.appVersionName)} — شناسه ${esc(r.id)} — تولیدشده روی ${esc(r.device.brand)} ${esc(r.device.model)} —
تمام محاسبات به‌صورت محلی روی دستگاه انجام شده و هیچ داده‌ای ارسال نشده است.
</div>
"""

    // ---------------- نمودارهای SVG ----------------

    private fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** نمودار میله‌ای گروهی برای مقایسه نرخ‌ها */
    private fun svgGroupedBars(
        labels: List<String>,
        series: List<Pair<String, List<Double?>>>,
        colors: List<String>
    ): String {
        val w = 740.0; val h = 330.0
        val mL = 64.0; val mR = 12.0; val mT = 18.0; val mB = 46.0
        val plotW = w - mL - mR; val plotH = h - mT - mB
        val vals = series.flatMap { it.second }.filterNotNull().filter { !it.isNaN() && it > 0 }
        val maxY = (vals.maxOrNull() ?: 1.0) * 1.08
        if (maxY <= 0) return ""
        val nGroups = labels.size
        val gw = plotW / max(1, nGroups)
        val barW = gw / max(1, series.size) * 0.72
        val sb = StringBuilder()
        sb.append("<svg xmlns='http://www.w3.org/2000/svg' width='$w' height='$h' viewBox='0 0 $w $h'>")
        sb.append("<rect x='0' y='0' width='$w' height='$h' fill='white'/>")
        // خطوط شبکه
        for (i in 0..4) {
            val yv = maxY * i / 4.0
            val y = mT + plotH - plotH * i / 4.0
            sb.append("<line x1='$mL' y1='$y' x2='${w - mR}' y2='$y' stroke='#e2e6ec' stroke-width='1'/>")
            sb.append("<text x='${mL - 6}' y='${y + 4}' font-size='9' fill='$C_GRAY' text-anchor='end'>${fmtInt(yv)}</text>")
        }
        // میله‌ها
        labels.forEachIndexed { gi, label ->
            val gx = mL + gw * gi
            series.forEachIndexed { si, s ->
                val v = s.second.getOrNull(gi)
                if (v != null && !v.isNaN() && v > 0) {
                    val bh = plotH * v / maxY
                    val x = gx + (gw - barW * series.size) / 2 + si * barW
                    val y = mT + plotH - bh
                    sb.append("<rect x='${fmt(x)}' y='${fmt(y)}' width='${fmt(barW * 0.9)}' height='${fmt(bh)}' fill='${colors[si]}' rx='1.5'/>")
                }
            }
            sb.append("<text x='${fmt(gx + gw / 2)}' y='${h - mB + 14}' font-size='9.5' fill='#333' text-anchor='middle'>$label</text>")
        }
        // محورها
        sb.append("<line x1='$mL' y1='$mT' x2='$mL' y2='${mT + plotH}' stroke='#999'/>")
        sb.append("<line x1='$mL' y1='${mT + plotH}' x2='${w - mR}' y2='${mT + plotH}' stroke='#999'/>")
        // legend
        var lx = mL
        series.forEachIndexed { si, s ->
            sb.append("<rect x='$lx' y='${h - 16}' width='10' height='10' fill='${colors[si]}' rx='2'/>")
            val lw = s.first.length * 6.2 + 26
            sb.append("<text x='${lx + 14}' y='${h - 6}' font-size='10' fill='#333'>${esc(s.first)}</text>")
            lx += lw
        }
        sb.append("</svg>")
        return sb.toString()
    }

    /** نمودار خطی/نقطه‌ای برای تکرارها و پایداری */
    private fun svgLineChart(
        xs: List<Double>,
        series: List<Pair<String, List<Double?>>>,
        colors: List<String>,
        referenceRate: Int?,
        xLabel: String = "تکرار"
    ): String {
        val w = 740.0; val h = 300.0
        val mL = 64.0; val mR = 12.0; val mT = 16.0; val mB = 42.0
        val plotW = w - mL - mR; val plotH = h - mT - mB
        val ys = series.flatMap { it.second }.filterNotNull().filter { !it.isNaN() }
        if (xs.isEmpty() || ys.isEmpty()) return ""
        val minX = xs.min(); val maxX = xs.max()
        var minY = ys.min(); var maxY = ys.max()
        // درج نرخ مرجع در بازه برای مقایسه بصری
        referenceRate?.let {
            if (it > 0) { minY = minOf(minY, it.toDouble()); maxY = maxOf(maxY, it.toDouble()) }
        }
        val span = max(1.0, maxY - minY) * 1.15
        val base = minY - span * 0.075
        fun px(v: Double) = mL + if (maxX > minX) plotW * (v - minX) / (maxX - minX) else plotW / 2
        fun py(v: Double) = mT + plotH - plotH * ((v - base) / span)
        val sb = StringBuilder()
        sb.append("<svg xmlns='http://www.w3.org/2000/svg' width='$w' height='$h' viewBox='0 0 $w $h'>")
        sb.append("<rect x='0' y='0' width='$w' height='$h' fill='white'/>")
        for (i in 0..4) {
            val yv = base + span * i / 4.0
            val y = py(yv)
            sb.append("<line x1='$mL' y1='$y' x2='${w - mR}' y2='$y' stroke='#e2e6ec'/>")
            sb.append("<text x='${mL - 6}' y='${y + 4}' font-size='9' fill='$C_GRAY' text-anchor='end'>${fmtInt(yv)}</text>")
        }
        // نرخ مرجع (خط‌چین)
        referenceRate?.let { rr ->
            if (rr > 0) {
                val y = py(rr.toDouble())
                sb.append("<line x1='$mL' y1='$y' x2='${w - mR}' y2='$y' stroke='$C_RED' stroke-dasharray='6,4' stroke-width='1.2'/>")
                sb.append("<text x='${w - mR - 4}' y='${y - 4}' font-size='9' fill='$C_RED' text-anchor='end'>درخواستی ${rr}</text>")
            }
        }
        series.forEachIndexed { si, s ->
            var prevX: Double? = null; var prevY: Double? = null
            s.second.forEachIndexed { pi, v ->
                if (v != null && !v.isNaN()) {
                    val x = px(xs[pi]); val y = py(v)
                    prevX?.let { pxx -> prevY?.let { pyy ->
                        sb.append("<line x1='${fmt(pxx)}' y1='${fmt(pyy)}' x2='${fmt(x)}' y2='${fmt(y)}' stroke='${colors[si]}' stroke-width='1.6'/>")
                    } }
                    sb.append("<circle cx='${fmt(x)}' cy='${fmt(y)}' r='3' fill='${colors[si]}'/>")
                    prevX = x; prevY = y
                } else { prevX = null; prevY = null }
            }
        }
        sb.append("<line x1='$mL' y1='$mT' x2='$mL' y2='${mT + plotH}' stroke='#999'/>")
        sb.append("<line x1='$mL' y1='${mT + plotH}' x2='${w - mR}' y2='${mT + plotH}' stroke='#999'/>")
        sb.append("<text x='${mL + plotW / 2}' y='${h - 4}' font-size='10' fill='#333' text-anchor='middle'>${esc(xLabel)}</text>")
        var lx = mL
        series.forEachIndexed { si, s ->
            sb.append("<rect x='$lx' y='${h - 30}' width='10' height='10' fill='${colors[si]}' rx='2'/>")
            val lw = s.first.length * 6.2 + 26
            sb.append("<text x='${lx + 14}' y='${h - 20}' font-size='10' fill='#333'>${esc(s.first)}</text>")
            lx += lw
        }
        sb.append("</svg>")
        return sb.toString()
    }

    private fun fmt(v: Double): String = String.format(Locale.US, "%.1f", v)
    private fun fmtInt(v: Double): String = String.format(Locale.US, "%.0f", v)
}
