package com.example.sampleratelab.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * ذخیره‌سازی و مدیریت گزارش‌ها.
 *
 * هر گزارش یک پوشه با شناسه یکتا دارد:
 *   reports/<id>/report.json   — تمام داده ساختاریافته (برای بازتولید و بررسی مستقل)
 *   reports/<id>/results.csv   — نتایج خام تک‌تک تلاش‌ها
 *   reports/<id>/report.pdf    — گزارش PDF فارسی (در صورت تولید)
 *   فایل‌های نمونه WAV         — در صورت فعال بودن ذخیره، در همین پوشه
 *
 * داده‌های خام به‌اندازه کافی ذخیره می‌شوند تا محاسبات مستقلاً قابل بازبینی باشد.
 */
object ReportStorage {

    /** تبدیل مقادیر غیرمتناهی به null در JSON (JSON اعداد NaN/Infinity را نمی‌پذیرد) */
    private fun d(v: Double): Any = if (v.isNaN() || v.isInfinite()) JSONObject.NULL else v

    data class ReportMeta(
        val id: String,
        val createdAt: String,
        val model: String,
        val appVersion: String,
        val conclusionLabel: String,
        val quick: Boolean
    )

    fun reportsDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(base, "reports")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun reportDir(context: Context, id: String): File {
        val d = File(reportsDir(context), id)
        if (!d.exists()) d.mkdirs()
        return d
    }

    fun saveReport(context: Context, report: ExperimentReport, pdfBytes: ByteArray? = null): File {
        val dir = reportDir(context, report.id)
        val json = buildJson(report)
        val f = File(dir, "report.json")
        f.writeText(json.toString(2))
        val csv = File(dir, "results.csv")
        csv.writeText(buildCsv(report))
        if (pdfBytes != null) File(dir, "report.pdf").writeBytes(pdfBytes)
        return dir
    }

    fun listReports(context: Context): List<ReportMeta> {
        val out = mutableListOf<ReportMeta>()
        val dirs = reportsDir(context).listFiles { f -> f.isDirectory } ?: return out
        for (d in dirs.sortedByDescending { it.name }) {
            val jf = File(d, "report.json")
            if (!jf.exists()) continue
            try {
                val j = JSONObject(jf.readText())
                val meta = j.getJSONObject("meta")
                out.add(
                    ReportMeta(
                        id = meta.optString("id", d.name),
                        createdAt = meta.optString("createdAt", "—"),
                        model = meta.optString("model", "—"),
                        appVersion = meta.optString("appVersion", "—"),
                        conclusionLabel = meta.optString("conclusionLabel", "—"),
                        quick = meta.optBoolean("quick", false)
                    )
                )
            } catch (e: Exception) { /* گزارش خراب — نادیده گرفته می‌شود */ }
        }
        return out
    }

    fun deleteReport(context: Context, id: String): Boolean {
        val d = File(reportsDir(context), id)
        return d.exists() && d.deleteRecursively()
    }

    fun readJson(context: Context, id: String): JSONObject? = try {
        JSONObject(File(reportDir(context, id), "report.json").readText())
    } catch (e: Exception) { null }

    // ---------- JSON ----------

    fun buildJson(report: ExperimentReport): JSONObject {
        val root = JSONObject()
        val meta = JSONObject()
            .put("id", report.id)
            .put("createdAt", formatEpoch(report.conditions.startedAtEpochMs))
            .put("model", "${report.device.brand} ${report.device.model}")
            .put("appVersion", report.conditions.appVersionName)
            .put("conclusionCode", report.conclusion.code)
            .put("conclusionLabel", report.conclusion.label)
            .put("quick", report.conditions.ratesTested.size == 1)
        report.final?.let { meta.put("finalRateHz", it.finalRateRounded) }
        root.put("meta", meta)

        val dev = JSONObject()
        dev.put("sections", JSONArray().apply {
            report.device.sections.forEach { s ->
                put(JSONObject().put("title", s.title).put(
                    "rows", JSONArray().apply { s.rows.forEach { put(JSONObject().put("label", it.label).put("value", it.value)) } }
                ))
            }
        })
        root.put("device", dev)

        root.put("conditions", JSONObject()
            .put("startedAt", formatEpoch(report.conditions.startedAtEpochMs))
            .put("finishedAt", formatEpoch(report.conditions.finishedAtEpochMs))
            .put("appVersionName", report.conditions.appVersionName)
            .put("appVersionCode", report.conditions.appVersionCode)
            .put("audioSource", report.conditions.audioSource)
            .put("channels", report.conditions.channels)
            .put("encoding", report.conditions.encoding)
            .put("attemptDurationMs", report.conditions.attemptDurationMs)
            .put("warmupMs", report.conditions.warmupMs)
            .put("minValidReps", report.conditions.minValidReps)
            .put("maxAttemptsPerRate", report.conditions.maxAttemptsPerRate)
            .put("stabilityCvPct", report.conditions.stabilityCvPct)
            .put("ratesTested", JSONArray(report.conditions.ratesTested))
            .put("saveWav", report.conditions.saveWav)
            .put("ambientRms", d(report.conditions.ambientRms))
            .put("activeInputDevice", report.conditions.activeInputDevice)
            .put("micPermissionGranted", report.conditions.micPermissionGranted)
            .put("cancelled", report.conditions.cancelled)
            .put("rounds", report.conditions.rounds)
        )

        report.final?.let { f ->
            root.put("final", JSONObject()
                .put("roundsCompleted", f.roundsCompleted)
                .put("primaryRate", f.primaryRate)
                .put("finalRateHzRaw", d(f.finalRateHz))
                .put("finalRateRounded", f.finalRateRounded)
                .put("snapTargetHz", f.snapTargetHz)
                .put("snapDeviationPct", d(f.snapDeviationPct))
                .put("perRoundValues", JSONArray(f.perRoundValues.map { SampleRateMath.fmt(it, 3) }))
                .put("derivationText", f.derivationText)
                .put("valueCount", f.valueCount)
                .put("empMeanHz", d(f.empMeanHz))
                .put("agreementPct", d(f.agreementPct))
                .put("cvPct", d(f.cvPct))
                .put("confidenceCode", f.confidenceCode)
                .put("confidenceLabel", f.confidenceLabel)
                .put("basisText", f.basisText)
                .put("deviceLine", f.deviceLine)
            )
        }

        root.put("rates", JSONArray().apply {
            report.rates.forEach { r ->
                put(JSONObject()
                    .put("requestedRate", r.requestedRate)
                    .put("declaredRates", JSONArray(r.declaredRates))
                    .put("validCount", r.validCount)
                    .put("invalidCount", r.invalidCount)
                    .put("stopCriterion", r.stopCriterion)
                    .put("rateClass", r.rateClass)
                    .put("stability", r.stability)
                    .put("agreementPct", d(r.agreementPct))
                    .put("tsStats", statsJson(r.tsStats))
                    .put("empStats", statsJson(r.empStats))
                    .put("attempts", JSONArray().apply { r.attempts.forEach { put(attemptJson(it)) } })
                )
            }
        })

        root.put("wavChecks", JSONArray().apply {
            report.wavChecks.forEach { w ->
                put(JSONObject()
                    .put("fileName", w.fileName)
                    .put("requestedRate", w.requestedRate)
                    .put("streamDeclaredRate", w.streamDeclaredRate)
                    .put("streamMeasuredFs", d(w.streamMeasuredFs))
                    .put("headerVsStreamDeclaredPct", d(w.headerVsStreamDeclaredPct))
                    .put("headerVsStreamMeasuredPct", d(w.headerVsStreamMeasuredPct))
                    .put("framesConsistentWithStream", w.framesConsistentWithStream)
                    .put("resamplingSuspected", w.resamplingSuspected)
                    .put("note", w.note)
                    .put("wavHeader", JSONObject()
                        .put("isRiffWave", w.wav.isRiffWave)
                        .put("audioFormat", w.wav.formatName)
                        .put("channels", w.wav.channels)
                        .put("sampleRate", w.wav.sampleRate)
                        .put("byteRate", w.wav.byteRate)
                        .put("blockAlign", w.wav.blockAlign)
                        .put("bitsPerSample", w.wav.bitsPerSample)
                        .put("dataChunkSize", w.wav.dataChunkSize)
                        .put("actualDataBytes", w.wav.actualDataBytes)
                        .put("frames", w.wav.frames)
                        .put("durationSeconds", d(w.wav.durationSeconds))
                        .put("issues", JSONArray(w.wav.issues))
                    )
                )
            }
        })

        root.put("diagnostics", JSONArray().apply {
            report.diagnostics.forEach { dg ->
                put(JSONObject()
                    .put("name", dg.name)
                    .put("category", dg.category)
                    .put("created", dg.created)
                    .put("declaredRate", dg.declaredRate)
                    .put("timestampFs", d(dg.timestampFs))
                    .put("empiricalFs", d(dg.empiricalFs))
                    .put("timestampBasisOk", dg.timestampBasisOk)
                    .put("note", dg.note)
                )
            }
        })

        root.put("conclusion", JSONObject()
            .put("code", report.conclusion.code)
            .put("label", report.conclusion.label)
            .put("text", report.conclusion.text)
            .put("adcNote", report.conclusion.adcNote)
        )
        root.put("elapsedSeconds", report.elapsedSeconds)
        return root
    }

    private fun statsJson(s: Statistics.Summary?): JSONObject? {
        if (s == null) return null
        return JSONObject()
            .put("count", s.count)
            .put("mean", d(s.mean))
            .put("median", d(s.median))
            .put("min", d(s.min))
            .put("max", d(s.max))
            .put("std", d(s.std))
            .put("cvPct", d(s.cvPct))
            .put("range", d(s.range))
            .put("ci95Low", d(s.ci95Low))
            .put("ci95High", d(s.ci95High))
            .put("devFromRequestedPct", d(s.devFromRequestedPct))
            .put("devFromDeclaredPct", d(s.devFromDeclaredPct))
    }

    private fun attemptJson(a: AttemptResult): JSONObject = JSONObject()
        .put("attemptNo", a.attemptNo)
        .put("source", a.source)
        .put("channels", a.channels)
        .put("encoding", a.encoding)
        .put("created", a.created)
        .put("initError", a.initError)
        .put("declaredRate", a.declaredRate)
        .put("minBufferSize", a.minBufferSize)
        .put("started", a.started)
        .put("warmupSeconds", d(a.warmupSeconds))
        .put("measuredSeconds", d(a.measuredSeconds))
        .put("framesRead", a.framesRead)
        .put("empiricalFs", d(a.empiricalFs))
        .put("tsAccepted", a.tsAccepted)
        .put("tsRejected", a.tsRejected)
        .put("tsNotes", JSONArray(a.tsNotes))
        .put("tsMonotonic", a.tsMonotonic)
        .put("timestampFs", d(a.timestampFs))
        .put("timestampR2", d(a.timestampR2))
        .put("endpointFs", d(a.endpointFs))
        .put("zeroReads", a.zeroReads)
        .put("negativeReads", a.negativeReads)
        .put("timestampBasisOk", a.timestampBasisOk)
        .put("valid", a.valid)
        .put("invalidReasons", JSONArray(a.invalidReasons))
        .put("tsSeriesT", JSONArray(a.tsSeriesT))
        .put("tsSeriesF", JSONArray(a.tsSeriesF))
        .let { o ->
            a.quality?.let { q ->
                o.put("quality", JSONObject()
                    .put("rms", d(q.rms))
                    .put("peak", d(q.peak))
                    .put("clipPct", d(q.clipPct))
                    .put("dcOffset", d(q.dcOffset))
                    .put("silencePct", d(q.silencePct))
                    .put("zeroFramesPct", d(q.zeroFramesPct))
                    .put("levelVariationPct", d(q.levelVariationPct))
                    .put("quietToActiveRatioDb", d(q.quietToActiveRatioDb))
                )
            }
            o
        }

    // ---------- CSV ----------

    private val CSV_HEADER = listOf(
        "requestedRate", "attemptNo", "source", "channels", "created", "declaredRate",
        "started", "warmupSeconds", "measuredSeconds", "framesRead",
        "empiricalFs", "tsAccepted", "tsRejected", "timestampFs", "timestampR2",
        "endpointFs", "zeroReads", "negativeReads", "timestampBasisOk",
        "rms", "peak", "clipPct", "dcOffset", "silencePct", "zeroFramesPct", "levelVariationPct",
        "valid", "invalidReasons", "rateClass"
    )

    fun buildCsv(report: ExperimentReport): String {
        val sb = StringBuilder()
        sb.appendLine("# Sample Rate Lab — raw attempts")
        sb.appendLine("# reportId,${report.id}")
        sb.appendLine("# device,${report.device.brand} ${report.device.model}")
        sb.appendLine("# rounds,${report.conditions.rounds}")
        report.final?.let {
            sb.appendLine("# finalRateHz,${it.finalRateRounded}")
            sb.appendLine("# finalRateHzRaw,${SampleRateMath.fmt(it.finalRateHz, 2)}")
            if (it.snapTargetHz > 0) sb.appendLine("# snapTargetHz,${it.snapTargetHz}")
        }
        sb.appendLine(CSV_HEADER.joinToString(","))
        for (r in report.rates) {
            for (a in r.attempts) {
                val row = mutableListOf(
                    r.requestedRate.toString(),
                    a.attemptNo.toString(),
                    a.source,
                    a.channels.toString(),
                    a.created.toString(),
                    a.declaredRate.toString(),
                    a.started.toString(),
                    SampleRateMath.fmt(a.warmupSeconds, 3),
                    SampleRateMath.fmt(a.measuredSeconds, 3),
                    a.framesRead.toString(),
                    SampleRateMath.fmt(a.empiricalFs, 2),
                    a.tsAccepted.toString(),
                    a.tsRejected.toString(),
                    SampleRateMath.fmt(a.timestampFs, 2),
                    SampleRateMath.fmt(a.timestampR2, 5),
                    SampleRateMath.fmt(a.endpointFs, 2),
                    a.zeroReads.toString(),
                    a.negativeReads.toString(),
                    a.timestampBasisOk.toString(),
                    SampleRateMath.fmt(a.quality?.rms ?: Double.NaN, 6),
                    SampleRateMath.fmt(a.quality?.peak ?: Double.NaN, 4),
                    SampleRateMath.fmt(a.quality?.clipPct ?: Double.NaN, 3),
                    SampleRateMath.fmt(a.quality?.dcOffset ?: Double.NaN, 6),
                    SampleRateMath.fmt(a.quality?.silencePct ?: Double.NaN, 2),
                    SampleRateMath.fmt(a.quality?.zeroFramesPct ?: Double.NaN, 2),
                    SampleRateMath.fmt(a.quality?.levelVariationPct ?: Double.NaN, 1),
                    a.valid.toString(),
                    a.invalidReasons.joinToString("; ").replace(",", "،"),
                    r.rateClass.replace(",", "،")
                )
                sb.appendLine(row.joinToString(","))
            }
        }
        return sb.toString()
    }

    fun formatEpoch(ms: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(ms))
}
