package com.airoad.detector

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.io.File
import java.util.concurrent.Executors

data class DuelStats(
    val frames: Int = 0,
    val avgMsA: Float = 0f, val avgMsB: Float = 0f,
    val avgCntA: Float = 0f, val avgCntB: Float = 0f,
    val agreementPct: Float = 0f,
    val avgConfA: Float = 0f, val avgConfB: Float = 0f
)

data class DuelResult(
    val detsA: List<Detection> = emptyList(),
    val detsB: List<Detection> = emptyList(),
    val frameW: Int = 0, val frameH: Int = 0,
    val msA: Long = 0, val msB: Long = 0, val fps: Float = 0f,
    val matched: Int = 0, val onlyA: Int = 0, val onlyB: Int = 0,
    val diffs: List<String> = emptyList(),
    val nameA: String = "", val nameB: String = "",
    val stats: DuelStats = DuelStats(),
    val status: String = "Loading models..."
)

/**
 * Runs two detectors (e.g. YOLO11n and YOLOv8n) on the very same camera frame and compares them live.
 * "Agreement" = same class and box IoU > 0.5. It measures how often the models agree,
 * NOT which one is correct: accuracy needs ground-truth labels.
 */
class DuelPipeline(
    private val context: Context,
    private val onResult: (DuelResult) -> Unit
) : ImageAnalysis.Analyzer {

    @Volatile var conf = 0.35f
    @Volatile var iouThreshold = 0.5f
    @Volatile var paused = false

    private val lock = Any()
    private var a: YoloDetector? = null
    private var b: YoloDetector? = null
    private var nameA = ""
    private var nameB = ""
    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor()

    private var frames = 0
    private var sumMsA = 0.0; private var sumMsB = 0.0
    private var sumCntA = 0.0; private var sumCntB = 0.0
    private var sumAgree = 0.0; private var agreeFrames = 0
    private var sumConfA = 0.0; private var nConfA = 0
    private var sumConfB = 0.0; private var nConfB = 0
    private var lastNs = 0L
    private var fps = 0f

    fun load(assetA: String, assetB: String, nnapi: Boolean) {
        post(DuelResult(nameA = assetA, nameB = assetB, status = "Loading both models..."))
        loader.execute {
            try {
                val da = YoloDetector(context, assetA, nnapi)
                val db = YoloDetector(context, assetB, nnapi)
                synchronized(lock) {
                    a?.close(); b?.close()
                    a = da; b = db; nameA = assetA; nameB = assetB
                    resetLocked()
                }
                post(DuelResult(nameA = assetA, nameB = assetB, status = "Ready"))
            } catch (e: Throwable) {
                post(DuelResult(nameA = assetA, nameB = assetB, status = "Model error: ${e.message}"))
            }
        }
    }

    fun reset() = synchronized(lock) { resetLocked() }

    private fun resetLocked() {
        frames = 0; sumMsA = 0.0; sumMsB = 0.0; sumCntA = 0.0; sumCntB = 0.0
        sumAgree = 0.0; agreeFrames = 0; sumConfA = 0.0; nConfA = 0; sumConfB = 0.0; nConfB = 0
        lastNs = 0L; fps = 0f
    }

    fun release() = synchronized(lock) {
        a?.close(); a = null
        b?.close(); b = null
    }

    fun shutdown() { release(); loader.shutdown() }

    override fun analyze(image: ImageProxy) {
        try {
            if (paused) { lastNs = 0L; return }
            val bmp0 = image.toBitmap()
            val rot = image.imageInfo.rotationDegrees
            val bmp = if (rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                Bitmap.createBitmap(bmp0, 0, 0, bmp0.width, bmp0.height, m, true).also { bmp0.recycle() }
            } else bmp0

            val res = synchronized(lock) {
                val da = a; val db = b
                if (da == null || db == null) { bmp.recycle(); return }
                val t0 = System.nanoTime()
                val detsA = da.detect(bmp, conf, iouThreshold)
                val t1 = System.nanoTime()
                val detsB = db.detect(bmp, conf, iouThreshold)
                val t2 = System.nanoTime()
                val msA = (t1 - t0) / 1_000_000
                val msB = (t2 - t1) / 1_000_000

                // greedy matching: same class, IoU > 0.5
                val usedB = HashSet<Int>()
                var matched = 0
                val diffs = ArrayList<String>()
                for (x in detsA) {
                    var best = -1; var bestIou = 0.5f
                    for ((j, y) in detsB.withIndex()) {
                        if (j in usedB || y.label != x.label) continue
                        val o = iou(x.box, y.box)
                        if (o > bestIou) { bestIou = o; best = j }
                    }
                    if (best >= 0) { usedB.add(best); matched++ }
                    else if (diffs.size < 4) diffs.add("${shortModel(nameA)} only: ${x.label} ${(x.score * 100).toInt()}%")
                }
                for ((j, y) in detsB.withIndex()) {
                    if (j !in usedB && diffs.size < 6) diffs.add("${shortModel(nameB)} only: ${y.label} ${(y.score * 100).toInt()}%")
                }
                val onlyA = detsA.size - matched
                val onlyB = detsB.size - matched

                frames++
                sumMsA += msA; sumMsB += msB
                sumCntA += detsA.size; sumCntB += detsB.size
                val union = matched + onlyA + onlyB
                if (union > 0) { sumAgree += matched * 100.0 / union; agreeFrames++ }
                detsA.forEach { sumConfA += it.score; nConfA++ }
                detsB.forEach { sumConfB += it.score; nConfB++ }

                val now = System.nanoTime()
                if (lastNs != 0L) {
                    val inst = 1e9f / (now - lastNs)
                    fps = if (fps == 0f) inst else fps * 0.8f + inst * 0.2f
                }
                lastNs = now

                val stats = DuelStats(
                    frames,
                    (sumMsA / frames).toFloat(), (sumMsB / frames).toFloat(),
                    (sumCntA / frames).toFloat(), (sumCntB / frames).toFloat(),
                    if (agreeFrames > 0) (sumAgree / agreeFrames).toFloat() else 0f,
                    if (nConfA > 0) (sumConfA / nConfA).toFloat() else 0f,
                    if (nConfB > 0) (sumConfB / nConfB).toFloat() else 0f
                )
                DuelResult(detsA, detsB, bmp.width, bmp.height, msA, msB, fps, matched, onlyA, onlyB, diffs, nameA, nameB, stats, "Running")
            }
            bmp.recycle()
            post(res)
        } catch (e: Throwable) {
            post(DuelResult(status = "Frame error: ${e.message}"))
        } finally {
            image.close()
        }
    }

    private fun post(r: DuelResult) = main.post { onResult(r) }
}

/** Writes a one-session comparison summary to the app's external files folder. */
fun exportDuelCsv(ctx: Context, r: DuelResult): String {
    val s = r.stats
    val f = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "model_duel_${System.currentTimeMillis()}.csv")
    f.writeText(
        "metric,${shortModel(r.nameA)},${shortModel(r.nameB)}\n" +
            "frames_compared,${s.frames},${s.frames}\n" +
            "avg_inference_ms,%.1f,%.1f\n".format(s.avgMsA, s.avgMsB) +
            "avg_objects_per_frame,%.2f,%.2f\n".format(s.avgCntA, s.avgCntB) +
            "avg_confidence,%.3f,%.3f\n".format(s.avgConfA, s.avgConfB) +
            "agreement_percent,%.1f,%.1f\n".format(s.agreementPct, s.agreementPct) +
            "note,agreement is not accuracy (no ground truth),\n"
    )
    return f.absolutePath
}
