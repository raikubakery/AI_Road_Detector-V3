package com.airoad.detector

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

val VEHICLE_LABELS = setOf("car", "truck", "bus", "motorcycle")

fun classColor(label: String): Int = when (label) {
    "person" -> 0xFF4CAF50.toInt()
    "car" -> 0xFF4C6FFF.toInt()
    "truck", "bus" -> 0xFF9C6BFF.toInt()
    "motorcycle" -> 0xFF26C6DA.toInt()
    "bicycle" -> 0xFFC6E03A.toInt()
    "traffic light", "stop sign" -> 0xFFFF5252.toInt()
    else -> android.graphics.Color.HSVToColor(
        floatArrayOf(((label.hashCode() and 0x7fffffff) % 360).toFloat(), 0.8f, 1f)
    )
}

/** Rough distance from box height with a pinhole model (assumes ~66 deg FOV on the long sensor side). */
fun estimateDistanceM(label: String, boxH: Float, frameW: Int, frameH: Int): Float? {
    val realH = when (label) {
        "car" -> 1.5f; "truck", "bus" -> 3.2f; "motorcycle" -> 1.4f
        "bicycle" -> 1.6f; "person" -> 1.7f; else -> return null
    }
    if (boxH < 4f) return null
    val focalPx = max(frameW, frameH) * 0.77f
    return focalPx * realH / boxH
}

fun warningFor(r: FrameResult): Pair<String, Boolean> {
    if (r.frameW <= 0) return "Memulakan pengesanan..." to false
    var vehicle = false
    var pedestrian = false
    for (t in r.tracks) {
        val cx = (t.box.left + t.box.right) / 2f / r.frameW
        if (cx < 0.25f || cx > 0.75f) continue
        val d = estimateDistanceM(t.label, t.box.height(), r.frameW, r.frameH) ?: continue
        if (t.label == "person" && d < 20f) pedestrian = true
        else if (t.label in VEHICLE_LABELS && d < 25f) vehicle = true
    }
    return when {
        pedestrian -> "Amaran, pejalan kaki dikesan di hadapan." to true
        vehicle -> "Amaran, kenderaan dikesan di hadapan." to true
        else -> "Tiada ancaman dikesan di hadapan." to false
    }
}

fun prettyModel(asset: String): String {
    val base = asset.removeSuffix(".onnx")
    val m = Regex("^(yolov8|yolo11|yolo26)([nsmlx])$").find(base) ?: return base
    val family = when (m.groupValues[1]) { "yolo26" -> "YOLO26"; "yolo11" -> "YOLO11"; else -> "YOLOv8" }
    val size = mapOf("n" to "Nano", "s" to "Small", "m" to "Medium", "l" to "Large", "x" to "XLarge")[m.groupValues[2]]
    return "$family${m.groupValues[2]} ($size)"
}

fun familyName(asset: String): String = when {
    asset.startsWith("yolo26") -> "YOLO26"
    asset.startsWith("yolo11") -> "YOLO11"
    asset.startsWith("yolov8") -> "YOLOv8"
    else -> asset.removeSuffix(".onnx")
}

fun formatPlate(p: String): String =
    Regex("[A-Z]+|[0-9]+").findAll(p).joinToString(" ") { it.value }.ifEmpty { p }

val VEHICLE_TYPES = listOf("car" to "Car", "bus" to "Bus", "motorcycle" to "Motorcycle", "scooter" to "Scooter", "lorry" to "Lorry")

fun canonicalVehicle(label: String): String = when (label) { "truck" -> "lorry"; else -> label }

fun vehicleName(v: String): String =
    VEHICLE_TYPES.firstOrNull { it.first == canonicalVehicle(v) }?.second ?: v.replaceFirstChar { it.uppercase() }

fun stateOf(plate: String): String = when (plate.firstOrNull()) {
    'W', 'V' -> "Kuala Lumpur"; 'A' -> "Perak"; 'B' -> "Selangor"; 'C' -> "Pahang"
    'D' -> "Kelantan"; 'J' -> "Johor"; 'K' -> "Kedah"; 'M' -> "Melaka"
    'N' -> "Negeri Sembilan"; 'P' -> "Penang"; 'R' -> "Perlis"; 'T' -> "Terengganu"
    'S' -> "Sabah"; 'Q' -> "Sarawak"; else -> ""
}

fun fmtTime(ms: Long): String =
    SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.ENGLISH).format(Date(ms))

fun fmtDuration(sec: Long): String = "%02d:%02d".format(sec / 60, sec % 60)

fun loadThumb(path: String, sample: Int = 4): ImageBitmap? = runCatching {
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

/** Draws boxes + labels onto a copy of [src] (used for captures and video analysis). */
fun drawAnnotated(src: Bitmap, tracks: List<Track>): Bitmap {
    val out = src.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(out)
    val stroke = max(2f, out.width / 240f)
    val boxPaint = Paint().apply { style = Paint.Style.STROKE; strokeWidth = stroke; isAntiAlias = true }
    val fill = Paint().apply { style = Paint.Style.FILL }
    val text = Paint().apply { color = android.graphics.Color.WHITE; textSize = max(18f, out.width / 40f); isAntiAlias = true }
    for (t in tracks) {
        val c = classColor(t.label)
        boxPaint.color = c; fill.color = c
        canvas.drawRect(t.box, boxPaint)
        val d = estimateDistanceM(t.label, t.box.height(), out.width, out.height)
        val s = "#${t.id} ${t.label} ${(t.score * 100).toInt()}%" + (d?.let { " ~${it.toInt()}m" } ?: "")
        val w = text.measureText(s)
        canvas.drawRect(t.box.left, t.box.top - text.textSize - 6f, t.box.left + w + 10f, t.box.top, fill)
        canvas.drawText(s, t.box.left + 5f, t.box.top - 7f, text)
    }
    return out
}

fun densityOf(tracks: List<Track>): String {
    val n = tracks.count { it.label in VEHICLE_LABELS }
    return when { n >= 7 -> "HEAVY"; n >= 3 -> "MODERATE"; else -> "LIGHT" }
}

fun shortModel(asset: String): String =
    asset.removeSuffix(".onnx").replace("yolov8", "YOLOv8").replace("yolo11", "YOLO11").replace("yolo26", "YOLO26")
