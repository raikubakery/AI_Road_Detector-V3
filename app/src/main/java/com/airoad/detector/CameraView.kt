package com.airoad.detector

import android.graphics.Paint
import android.util.Size as CamSize
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlin.math.max

/** Camera preview (centre-cropped) with an overlay on top. Binds the given analyzer while on screen. */
@Composable
fun CameraView(
    model: AppModel,
    modifier: Modifier = Modifier,
    analyzer: ImageAnalysis.Analyzer = model.pipeline,
    overlay: @Composable () -> Unit = { DetectionOverlay(model.result, model.dim) }
) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(model.front, owner, analyzer, model.scanningPlates) {
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3).build()
                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val hi = model.scanningPlates
                val selector4x3 = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            if (hi) CamSize(1280, 960) else CamSize(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    ).build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(selector4x3)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build().also { it.setAnalyzer(model.analysisExecutor, analyzer) }
                val selector = if (model.front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(owner, selector, preview, analysis)
            } catch (e: Exception) {
                model.result = FrameResult(status = "Camera error: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { runCatching { future.get().unbindAll() } }
    }

    Box(modifier.clipToBounds()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        overlay()
    }
}

@Composable
fun DetectionOverlay(result: FrameResult, dim: Boolean) {
    val text = remember {
        Paint().apply { textSize = 30f; isAntiAlias = true; color = android.graphics.Color.WHITE }
    }
    val bg = remember { Paint().apply { style = Paint.Style.FILL } }
    Canvas(Modifier.fillMaxSize()) {
        if (result.frameW <= 0 || result.frameH <= 0) return@Canvas
        // Same centre-crop mapping as PreviewView.FILL_CENTER
        val scale = max(size.width / result.frameW, size.height / result.frameH)
        val dx = (size.width - result.frameW * scale) / 2f
        val dy = (size.height - result.frameH * scale) / 2f
        val alpha = if (dim) 120 else 255

        // virtual counting line
        val ly = result.lineFraction * result.frameH * scale + dy
        drawLine(
            Color.White.copy(alpha = if (dim) 0.4f else 0.85f), Offset(0f, ly), Offset(size.width, ly),
            strokeWidth = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))
        )

        for (t in result.tracks) {
            val argb = (classColor(t.label) and 0x00FFFFFF) or (alpha shl 24)
            val c = Color(argb)
            val l = t.box.left * scale + dx
            val tp = t.box.top * scale + dy
            val w = t.box.width() * scale
            val h = t.box.height() * scale
            drawRect(c.copy(alpha = 0.22f), Offset(l, tp), Size(w, h), style = Stroke(width = 2f))
            cornerBrackets(c, l, tp, w, h)
            val d = estimateDistanceM(t.label, t.box.height(), result.frameW, result.frameH)
            val label = "${t.label} ${(t.score * 100).toInt()}%" + (d?.let { " · ${it.toInt()}m" } ?: "") + "  #${t.id}"
            val tw = text.measureText(label)
            bg.color = argb
            text.alpha = alpha
            drawContext.canvas.nativeCanvas.apply {
                drawRoundRect(l + 6f, tp + 6f, l + 6f + tw + 16f, tp + 6f + 38f, 14f, 14f, bg)
                drawText(label, l + 14f, tp + 6f + 28f, text)
            }
        }
    }
}

private fun DrawScope.cornerBrackets(c: Color, l: Float, t: Float, w: Float, h: Float) {
    val len = (minOf(w, h) * 0.24f).coerceIn(14f, 60f)
    val sw = 6f
    // top-left, top-right, bottom-left, bottom-right
    drawLine(c, Offset(l, t), Offset(l + len, t), sw); drawLine(c, Offset(l, t), Offset(l, t + len), sw)
    drawLine(c, Offset(l + w, t), Offset(l + w - len, t), sw); drawLine(c, Offset(l + w, t), Offset(l + w, t + len), sw)
    drawLine(c, Offset(l, t + h), Offset(l + len, t + h), sw); drawLine(c, Offset(l, t + h), Offset(l, t + h - len), sw)
    drawLine(c, Offset(l + w, t + h), Offset(l + w - len, t + h), sw); drawLine(c, Offset(l + w, t + h), Offset(l + w, t + h - len), sw)
}

/** Model Duel overlay: model A solid lime, model B dashed violet. */
@Composable
fun DuelOverlay(r: DuelResult) {
    val text = remember {
        Paint().apply { textSize = 26f; isAntiAlias = true; color = android.graphics.Color.WHITE }
    }
    val bg = remember { Paint().apply { style = Paint.Style.FILL } }
    Canvas(Modifier.fillMaxSize()) {
        if (r.frameW <= 0 || r.frameH <= 0) return@Canvas
        val scale = max(size.width / r.frameW, size.height / r.frameH)
        val dx = (size.width - r.frameW * scale) / 2f
        val dy = (size.height - r.frameH * scale) / 2f
        val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
        for (x in r.detsA) {
            val l = x.box.left * scale + dx; val t = x.box.top * scale + dy
            drawRect(Accent, Offset(l, t), Size(x.box.width() * scale, x.box.height() * scale), style = Stroke(width = 5f))
            val s = "${x.label} ${(x.score * 100).toInt()}%"
            bg.color = android.graphics.Color.rgb(182, 242, 58); text.color = android.graphics.Color.BLACK
            drawContext.canvas.nativeCanvas.apply {
                drawRect(l, t - 32f, l + text.measureText(s) + 10f, t, bg); drawText(s, l + 5f, t - 8f, text)
            }
        }
        for (y in r.detsB) {
            val l = y.box.left * scale + dx; val t = y.box.top * scale + dy
            val w = y.box.width() * scale; val h = y.box.height() * scale
            drawRect(Violet, Offset(l, t), Size(w, h), style = Stroke(width = 3f, pathEffect = dash))
            val s = "${y.label} ${(y.score * 100).toInt()}%"
            bg.color = android.graphics.Color.rgb(179, 136, 255); text.color = android.graphics.Color.BLACK
            drawContext.canvas.nativeCanvas.apply {
                drawRect(l, t + h, l + text.measureText(s) + 10f, t + h + 32f, bg); drawText(s, l + 5f, t + h + 24f, text)
            }
        }
    }
}
