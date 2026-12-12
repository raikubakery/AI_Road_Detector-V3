package com.airoad.detector

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.Executors

/** Single shared state holder for all tabs. */
class AppModel(private val ctx: Context) {
    val store = Store(ctx)
    val gps = GpsTracker(ctx)
    val speaker = Speaker(ctx)
    val engine = SafetyEngine(store, speaker)
    val anpr = Anpr(store)
    val video = VideoAnalyzer(ctx)
    val sessionStartMs = System.currentTimeMillis()

    val models: List<String> = (ctx.assets.list("") ?: emptyArray()).filter { it.endsWith(".onnx") }.sorted()
    val duelA: String? = models.firstOrNull { it.startsWith("yolo11") }
    val duelB: String? = models.firstOrNull { it.startsWith("yolov8") }

    var selected by mutableStateOf(
        models.firstOrNull { it.startsWith("yolo11") } ?: models.firstOrNull { it.startsWith("yolov8") } ?: models.firstOrNull() ?: ""
    )
    var conf by mutableFloatStateOf(0.35f)
    var iou by mutableFloatStateOf(0.5f)
    var nnapi by mutableStateOf(false)
    var running by mutableStateOf(true)
    var front by mutableStateOf(false)
    var dim by mutableStateOf(false)
    var themeMode by mutableIntStateOf(0)
    var scanningPlates by mutableStateOf(false)
    var voice by mutableStateOf(false)
    var malay by mutableStateOf(true)
    var lineFraction by mutableFloatStateOf(0.6f)
    var plateCountries by mutableStateOf(DEFAULT_PLATE_COUNTRIES)
    var result by mutableStateOf(FrameResult())
    var duelResult by mutableStateOf(DuelResult())
    var openCapture by mutableStateOf<CaptureRecord?>(null)

    val analysisExecutor = Executors.newSingleThreadExecutor()
    val pipeline = Pipeline(
        ctx, store, gps, anpr, engine,
        onResult = { result = it },
        onMessage = { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show() },
        onCaptured = { id -> openCapture = store.captureById(id) }
    )
    val duel = DuelPipeline(ctx) { duelResult = it }

    fun applySettings() {
        pipeline.conf = conf
        pipeline.iouThreshold = iou
        pipeline.paused = !running
        pipeline.lineFraction = lineFraction
        duel.conf = conf
        duel.iouThreshold = iou
        anpr.enabled = scanningPlates
        anpr.countries = plateCountries
        speaker.enabled = voice
        speaker.malay = malay
    }

    fun reload() {
        if (selected.isNotEmpty()) pipeline.load(selected, nnapi)
    }

    fun shutdown() {
        gps.stop()
        pipeline.shutdown()
        duel.shutdown()
        speaker.shutdown()
        analysisExecutor.shutdown()
    }
}
