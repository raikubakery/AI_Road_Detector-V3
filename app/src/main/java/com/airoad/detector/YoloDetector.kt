package com.airoad.detector

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Detection(val classId: Int, val label: String, val score: Float, val box: RectF)

/**
 * Runs an Ultralytics-exported ONNX model.
 *  - YOLOv8 / YOLO11: raw output [1, 4+nc, N] -> decoded here + NMS.
 *  - YOLO26: NMS-free output [1, 300, 6] -> read directly (raw [1, 4+nc, N] exports also work).
 */
class YoloDetector(context: Context, val modelAsset: String, useNnapi: Boolean = false) : AutoCloseable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String
    val inputSize: Int
    val labels: List<String>
    private val roadOnly: Boolean
    val provider: String

    init {
        val bytes = context.assets.open(modelAsset).use { it.readBytes() }
        var created: OrtSession? = null
        var prov = "CPU"
        if (useNnapi) {
            try {
                val o = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4); addNnapi() }
                created = env.createSession(bytes, o)
                prov = "NNAPI"
            } catch (_: Throwable) { created = null }
        }
        if (created == null) {
            created = env.createSession(bytes, OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) })
        }
        session = created!!
        provider = prov
        inputName = session.inputNames.first()
        val shape = (session.inputInfo[inputName]!!.info as TensorInfo).shape
        inputSize = if (shape.size >= 4 && shape[2] > 0) shape[2].toInt() else 640

        val custom = runCatching {
            context.assets.open(modelAsset.removeSuffix(".onnx") + ".txt").bufferedReader()
                .readLines().map { it.trim() }.filter { it.isNotEmpty() }
        }.getOrNull()
        labels = custom ?: COCO_LABELS
        roadOnly = custom == null
    }

    fun detect(src: Bitmap, confThreshold: Float, iouThreshold: Float): List<Detection> {
        val s = inputSize
        val scale = min(s.toFloat() / src.width, s.toFloat() / src.height)
        val nw = max(1, (src.width * scale).roundToInt())
        val nh = max(1, (src.height * scale).roundToInt())
        val padX = (s - nw) / 2
        val padY = (s - nh) / 2

        // Letterbox to s x s with grey padding, then convert to CHW float RGB.
        val resized = Bitmap.createScaledBitmap(src, nw, nh, true)
        val boxed = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        Canvas(boxed).apply {
            drawColor(Color.rgb(114, 114, 114))
            drawBitmap(resized, padX.toFloat(), padY.toFloat(), null)
        }
        val pixels = IntArray(s * s)
        boxed.getPixels(pixels, 0, s, 0, 0, s, s)
        if (resized !== src) resized.recycle()
        boxed.recycle()

        val plane = s * s
        val buf = ByteBuffer.allocateDirect(4 * 3 * plane).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val arr = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = pixels[i]
            arr[i] = ((p shr 16) and 0xFF) / 255f
            arr[plane + i] = ((p shr 8) and 0xFF) / 255f
            arr[2 * plane + i] = (p and 0xFF) / 255f
        }
        buf.put(arr)
        buf.rewind()

        val tensor = OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, s.toLong(), s.toLong()))
        val candidates = ArrayList<Detection>()
        var endToEnd = false
        tensor.use {
            session.run(mapOf(inputName to tensor)).use { result ->
                @Suppress("UNCHECKED_CAST")
                val out = (result[0].value as Array<Array<FloatArray>>)[0]
                val rows = out.size
                val cols = out[0].size
                if (cols == 6 && rows != 6) {
                    // NMS-free end-to-end output (YOLO26): [300, 6] = x1, y1, x2, y2, score, class
                    endToEnd = true
                    for (i in 0 until rows) {
                        val r = out[i]
                        val score = r[4]
                        if (score < confThreshold) continue
                        val cls = r[5].toInt()
                        val label = labels.getOrElse(cls) { "class_$cls" }
                        if (roadOnly && label !in ROAD_LABELS) continue
                        // some exports give normalised 0..1 coordinates
                        val k = if (max(r[2], r[3]) <= 1.5f) s.toFloat() else 1f
                        val l = ((r[0] * k - padX) / scale).coerceIn(0f, src.width.toFloat())
                        val t = ((r[1] * k - padY) / scale).coerceIn(0f, src.height.toFloat())
                        val rr = ((r[2] * k - padX) / scale).coerceIn(0f, src.width.toFloat())
                        val b = ((r[3] * k - padY) / scale).coerceIn(0f, src.height.toFloat())
                        if (rr - l < 2f || b - t < 2f) continue
                        candidates.add(Detection(cls, label, score, RectF(l, t, rr, b)))
                    }
                    return@use
                }
                val transposed = rows > cols            // [N, 4+nc] layout (YOLOv8 / YOLO11)
                val attrs = min(rows, cols)
                val count = max(rows, cols)
                val nc = attrs - 4
                for (i in 0 until count) {
                    fun v(c: Int) = if (transposed) out[i][c] else out[c][i]
                    var best = -1
                    var bestScore = 0f
                    for (c in 0 until nc) {
                        val sc = v(4 + c)
                        if (sc > bestScore) { bestScore = sc; best = c }
                    }
                    if (best < 0 || bestScore < confThreshold) continue
                    val label = labels.getOrElse(best) { "class_$best" }
                    if (roadOnly && label !in ROAD_LABELS) continue
                    val cx = v(0); val cy = v(1); val w = v(2); val h = v(3)
                    val l = ((cx - w / 2 - padX) / scale).coerceIn(0f, src.width.toFloat())
                    val t = ((cy - h / 2 - padY) / scale).coerceIn(0f, src.height.toFloat())
                    val r = ((cx + w / 2 - padX) / scale).coerceIn(0f, src.width.toFloat())
                    val b = ((cy + h / 2 - padY) / scale).coerceIn(0f, src.height.toFloat())
                    if (r - l < 2f || b - t < 2f) continue
                    candidates.add(Detection(best, label, bestScore, RectF(l, t, r, b)))
                }
            }
        }
        return if (endToEnd) candidates.sortedByDescending { it.score } else nms(candidates, iouThreshold)
    }

    private fun nms(dets: List<Detection>, iouThreshold: Float): List<Detection> {
        val sorted = dets.sortedByDescending { it.score }
        val keep = ArrayList<Detection>()
        for (d in sorted) {
            if (keep.none { it.classId == d.classId && iou(it.box, d.box) > iouThreshold }) keep.add(d)
        }
        return keep
    }

    override fun close() {
        runCatching { session.close() }
    }
}

fun iou(a: RectF, b: RectF): Float {
    val il = max(a.left, b.left); val it = max(a.top, b.top)
    val ir = min(a.right, b.right); val ib = min(a.bottom, b.bottom)
    val inter = max(0f, ir - il) * max(0f, ib - it)
    val union = a.width() * a.height() + b.width() * b.height() - inter
    return if (union <= 0f) 0f else inter / union
}
