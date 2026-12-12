package com.airoad.detector

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Runs detection + tracking over a recorded video, one frame every [stepMs]. */
class VideoAnalyzer(private val ctx: Context) {

    var running by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var status by mutableStateOf("Pick a video to analyse")
        private set
    var preview by mutableStateOf<Bitmap?>(null)
        private set
    var counts by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    var csvPath by mutableStateOf("")
        private set

    @Volatile private var cancel = false
    private val main = Handler(Looper.getMainLooper())
    private val stepMs = 500L

    fun cancel() { cancel = true }

    fun start(uri: Uri, asset: String, conf: Float, iou: Float, nnapi: Boolean) {
        if (running) return
        cancel = false
        running = true; progress = 0f; counts = emptyMap(); csvPath = ""; preview = null
        status = "Loading ${prettyModel(asset)}..."
        Thread {
            val retriever = MediaMetadataRetriever()
            var detector: YoloDetector? = null
            try {
                retriever.setDataSource(ctx, uri)
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (durMs <= 0) throw IllegalStateException("Cannot read video duration")
                detector = YoloDetector(ctx, asset, nnapi)
                val tracker = Tracker()
                val csv = StringBuilder("time_s,track_id,label,confidence,x1,y1,x2,y2\n")
                var frames = 0
                var totalMs = 0L
                var t = 0L
                while (t < durMs && !cancel) {
                    val frame = retriever.getFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                    if (frame != null) {
                        val t0 = System.nanoTime()
                        val dets = detector.detect(frame, conf, iou)
                        totalMs += (System.nanoTime() - t0) / 1_000_000
                        frames++
                        val tracks = tracker.update(dets, t)
                        for (tr in tracks) {
                            csv.append("%.1f,%d,%s,%.3f,%.0f,%.0f,%.0f,%.0f\n".format(
                                t / 1000f, tr.id, tr.label, tr.score, tr.box.left, tr.box.top, tr.box.right, tr.box.bottom))
                        }
                        val ann = drawAnnotated(frame, tracks)
                        val small = Bitmap.createScaledBitmap(ann, 480, (ann.height * 480f / ann.width).toInt().coerceAtLeast(1), true)
                        if (small !== ann) ann.recycle()
                        frame.recycle()
                        val snapshot = LinkedHashMap(tracker.counts)
                        val pr = t.toFloat() / durMs
                        val avg = totalMs / frames
                        main.post {
                            preview = small; counts = snapshot; progress = pr
                            status = "Frame $frames • avg $avg ms/frame"
                        }
                    }
                    t += stepMs
                }
                val out = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "video_analysis_${System.currentTimeMillis()}.csv")
                out.writeText(csv.toString())
                val msg = if (cancel) "Stopped" else "Done"
                main.post { csvPath = out.absolutePath; progress = if (cancel) progress else 1f; status = "$msg • $frames frames analysed" }
            } catch (e: Throwable) {
                main.post { status = "Error: ${e.message}" }
            } finally {
                detector?.close()
                runCatching { retriever.release() }
                main.post { running = false }
            }
        }.start()
    }
}
