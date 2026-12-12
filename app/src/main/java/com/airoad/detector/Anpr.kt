package com.airoad.detector

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max

/**
 * Multi-plate, multi-country number plate reader (Latin alphabet only).
 *  1. Per vehicle: the YOLO tracker supplies vehicle crops (up to 3 per frame); each is read separately.
 *  2. Whole frame: about every 1.5 s the full frame is read too, which finds plates on vehicles YOLO missed,
 *     and several plates at once. A plate inside a tracked vehicle is attached to it.
 *  3. Text lines must look like a plate (wide box) and fit an enabled country format; common OCR look-alikes
 *     (O/0, I/1, S/5, B/8 ...) are corrected when the format demands it.
 * Confidence is a heuristic from repeated agreeing reads and the number of fixes, NOT an OCR probability.
 */
class Anpr(private val store: Store) {

    @Volatile var enabled = false
    @Volatile var countries: Set<String> = DEFAULT_PLATE_COUNTRIES

    private class TrackState {
        val reads = HashMap<String, Int>()
        val country = HashMap<String, String>()
        val corr = HashMap<String, Int>()
        var dbId = -1L
        var done = false
        var lastTryMs = 0L
    }

    private class Cand(val match: PlateMatch, val box: Rect?)

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val exec = Executors.newFixedThreadPool(2)
    private val pending = AtomicInteger(0)
    private val states = HashMap<Int, TrackState>()
    @Volatile private var lastFullMs = 0L

    private fun stateFor(key: Int): TrackState = synchronized(states) {
        if (states.size > 400) states.clear()
        states.getOrPut(key) { TrackState() }
    }

    fun wantsOcr(track: Track, now: Long): Boolean {
        if (!enabled || pending.get() >= 5) return false
        val st = synchronized(states) { states[track.id] }
        return st == null || (!st.done && now - st.lastTryMs > 300)
    }

    fun wantsFullFrame(now: Long): Boolean = enabled && pending.get() < 2 && now - lastFullMs > 1500

    /** [crop] is owned by this class from now on. */
    fun submitVehicle(crop: Bitmap, track: Track, lat: Double?, lon: Double?, now: Long) {
        if (pending.get() >= 5) { crop.recycle(); return }
        val st = stateFor(track.id)
        st.lastTryMs = now
        pending.incrementAndGet()
        exec.execute {
            var lower: Bitmap? = null
            var scaled: Bitmap? = null
            try {
                val top = (crop.height * 0.25f).toInt()
                lower = Bitmap.createBitmap(crop, 0, top, crop.width, crop.height - top)
                val k = (480f / lower.width).coerceIn(1f, 3f)
                val img = if (k > 1.05f) {
                    Bitmap.createScaledBitmap(lower, (lower.width * k).toInt(), (lower.height * k).toInt(), true).also { scaled = it }
                } else lower
                val text = Tasks.await(recognizer.process(InputImage.fromBitmap(img, 0)))
                val best = extract(text).maxByOrNull { it.match.score }
                if (best != null) record(best.match, st, track.label, crop, lat, lon, now)
            } catch (_: Throwable) {
            } finally {
                scaled?.recycle()
                lower?.recycle()
                crop.recycle()
                pending.decrementAndGet()
            }
        }
    }

    /** [frame] is owned by this class from now on. */
    fun submitFrame(frame: Bitmap, tracks: List<Track>, lat: Double?, lon: Double?, now: Long) {
        if (pending.get() >= 2) { frame.recycle(); return }
        lastFullMs = now
        pending.incrementAndGet()
        exec.execute {
            try {
                val text = Tasks.await(recognizer.process(InputImage.fromBitmap(frame, 0)))
                val seen = HashSet<String>()
                for (c in extract(text).sortedByDescending { it.match.score }) {
                    if (!seen.add(c.match.plate)) continue
                    val bb = c.box
                    val owner = if (bb != null) {
                        tracks.firstOrNull { it.label in VEHICLE_LABELS && it.box.contains(bb.exactCenterX(), bb.exactCenterY()) }
                    } else null
                    val key = owner?.id ?: (-(c.match.plate.hashCode() and 0x7fffffff) - 1)
                    val st = stateFor(key)
                    val thumb = if (owner != null) cropRect(frame, owner.box.left.toInt(), owner.box.top.toInt(), owner.box.right.toInt(), owner.box.bottom.toInt())
                    else if (bb != null) cropRect(frame, bb.left - bb.width(), bb.top - bb.height() * 2, bb.right + bb.width(), bb.bottom + bb.height() * 2)
                    else null
                    if (thumb != null) {
                        record(c.match, st, owner?.label ?: "vehicle", thumb, lat, lon, now)
                        thumb.recycle()
                    }
                }
            } catch (_: Throwable) {
            } finally {
                frame.recycle()
                pending.decrementAndGet()
            }
        }
    }

    private fun cropRect(src: Bitmap, l: Int, t: Int, r: Int, b: Int): Bitmap? {
        val x = l.coerceIn(0, src.width - 1)
        val y = t.coerceIn(0, src.height - 1)
        val w = (r.coerceIn(0, src.width) - x)
        val h = (b.coerceIn(0, src.height) - y)
        if (w < 20 || h < 20) return null
        return Bitmap.createBitmap(src, x, y, w, h)
    }

    private fun norm(s: String) = s.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    private fun extract(text: Text): List<Cand> {
        val out = ArrayList<Cand>()
        val set = countries
        val lines = text.textBlocks.flatMap { it.lines }
        val comp = lines.map { norm(it.text) }
        for ((i, ln) in lines.withIndex()) {
            val bb = ln.boundingBox
            val ar = if (bb != null && bb.height() > 0) bb.width().toFloat() / bb.height() else 3f
            if (ar in 1.3f..9f) matchPlate(comp[i], set)?.let { out.add(Cand(it, bb)) }
        }
        // two-line plates (motorcycles, some countries): join stacked lines
        for (i in 0 until lines.size - 1) {
            val a = lines[i].boundingBox ?: continue
            val b = lines[i + 1].boundingBox ?: continue
            if (abs(a.centerX() - b.centerX()) < max(a.width(), b.width()) * 0.6f && b.top >= a.top) {
                matchPlate(comp[i] + comp[i + 1], set)?.let {
                    val u = Rect(a); u.union(b)
                    out.add(Cand(it, u))
                }
            }
        }
        return out
    }

    private fun record(m: PlateMatch, st: TrackState, vehicle: String, thumb: Bitmap, lat: Double?, lon: Double?, now: Long) {
        synchronized(st) {
            st.reads[m.plate] = (st.reads[m.plate] ?: 0) + 1
            st.country[m.plate] = m.country
            st.corr[m.plate] = minOf(st.corr[m.plate] ?: 9, m.corrections)
            val best = st.reads.maxByOrNull { it.value } ?: return
            val total = st.reads.values.sum()
            var conf = 40 + 15 * best.value - 10 * (total - best.value) - 8 * (st.corr[best.key] ?: 0)
            val country = st.country[best.key] ?: ""
            if (country == "OTHER") conf -= 15
            conf = conf.coerceIn(20, 95)

            if (st.dbId < 0) {
                val recent = store.recentPlateId(best.key, now - 120_000)
                if (recent != null) {
                    st.dbId = recent
                    store.updatePlate(recent, best.key, conf, true, country)
                } else {
                    st.dbId = store.insertPlate(best.key, conf, canonicalVehicle(vehicle), now, lat, lon, saveThumb(thumb, now, best.key), country)
                }
            } else {
                store.updatePlate(st.dbId, best.key, conf, false, country)
            }
            if (best.value >= 3 || (best.value >= 2 && conf >= 80)) st.done = true
        }
    }

    private fun saveThumb(crop: Bitmap, now: Long, plate: String): String? = try {
        val f = File(store.imageDir("plates"), "plate_${now}_${plate}.jpg")
        val w = 360
        val scaled = if (crop.width > w) Bitmap.createScaledBitmap(crop, w, (crop.height * w / crop.width.toFloat()).toInt().coerceAtLeast(1), true) else crop
        FileOutputStream(f).use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (scaled !== crop) scaled.recycle()
        f.absolutePath
    } catch (_: Throwable) { null }
}
