package com.airoad.detector

data class Safety(
    val level: Int = 0,                       // 0 ok, 1 caution, 2 danger
    val msgMs: String = "Tiada ancaman dikesan di hadapan.",
    val msgEn: String = "No threat detected ahead.",
    val gapSec: Float? = null,                // time gap to the vehicle ahead (distance / own speed)
    val nearestM: Float? = null
)

/**
 * Following-distance and collision-risk estimate:
 *  - distance to the lead vehicle (box-height estimate) and your GPS speed give a time gap (2-second rule)
 *  - change in estimated distance over time gives a closing speed and a time-to-collision
 *  - pedestrians in your lane, and hard braking (GPS speed drop), are logged as events
 * All numbers are rough estimates; this is a driving aid for experimentation, not a certified safety system.
 */
class SafetyEngine(private val store: Store, private val speaker: Speaker) {

    private class Hist(var d: Float, var t: Long, var closing: Float, var sm: Float)

    private val hist = HashMap<Int, Hist>()
    private val lastEvent = HashMap<String, Long>()
    private var prevSpeed = 0f
    private var prevSpeedT = 0L

    fun evaluate(
        tracks: List<Track>, fw: Int, fh: Int, speedKmh: Float, now: Long, lat: Double?, lon: Double?
    ): Safety {
        if (hist.size > 120) hist.clear()
        val v = speedKmh / 3.6f
        var leadD = Float.MAX_VALUE
        var leadTtc = Float.MAX_VALUE
        var pedD = Float.MAX_VALUE

        for (t in tracks) {
            val cx = (t.box.left + t.box.right) / 2f / fw
            val d = estimateDistanceM(t.label, t.box.height(), fw, fh) ?: continue
            val h = hist.getOrPut(t.id) { Hist(d, now, 0f, d) }
            h.sm = h.sm * 0.7f + d * 0.3f
            val dt = now - h.t
            if (dt >= 500) {
                h.closing = ((h.d - h.sm) / (dt / 1000f)).coerceIn(-30f, 60f)
                h.d = h.sm
                h.t = now
            }
            if (t.label == "person") {
                if (cx in 0.25f..0.75f && h.sm < pedD) pedD = h.sm
            } else if (t.label in VEHICLE_LABELS && cx in 0.3f..0.7f && h.sm < leadD) {
                leadD = h.sm
                leadTtc = if (h.closing > 1f) h.sm / h.closing else Float.MAX_VALUE
            }
        }

        val haveLead = leadD < Float.MAX_VALUE
        val gap = if (haveLead && v > 2f) leadD / v else null
        val nearest = when {
            haveLead -> leadD
            pedD < Float.MAX_VALUE -> pedD
            else -> null
        }

        var level = 0
        var ms = "Tiada ancaman dikesan di hadapan."
        var en = "No threat detected ahead."
        if (pedD < 10f) {
            level = 2
            ms = "Awas! Pejalan kaki di hadapan."
            en = "Watch out! Pedestrian ahead."
            log("PEDESTRIAN", "pedestrian ~${pedD.toInt()} m ahead", now, lat, lon, speedKmh, pedD)
        } else if (haveLead && (leadTtc < 2f || (gap != null && gap < 1f) || (leadD < 6f && v > 2f))) {
            level = 2
            ms = "Awas! Terlalu dekat dengan kenderaan di hadapan."
            en = "Warning! Too close to the vehicle ahead."
            log("TOO_CLOSE", "lead ~${leadD.toInt()} m, gap ${gap?.let { "%.1f".format(it) } ?: "-"} s", now, lat, lon, speedKmh, leadD)
        } else if (haveLead && ((gap != null && gap < 2f) || leadTtc < 4f)) {
            level = 1
            ms = "Jaga jarak. Kenderaan di hadapan terlalu hampir."
            en = "Keep your distance. Vehicle ahead is close."
            log("CLOSE_FOLLOWING", "lead ~${leadD.toInt()} m, gap ${gap?.let { "%.1f".format(it) } ?: "-"} s", now, lat, lon, speedKmh, leadD)
        } else if (haveLead && leadD < 25f) {
            ms = "Kenderaan dikesan di hadapan (~${leadD.toInt()} m)."
            en = "Vehicle ahead (~${leadD.toInt()} m)."
        }

        if (prevSpeedT == 0L) {
            prevSpeed = speedKmh; prevSpeedT = now
        } else if (now - prevSpeedT >= 1000) {
            val drop = prevSpeed - speedKmh
            if (drop >= 15f) log("HARD_BRAKE", "speed dropped ${drop.toInt()} km/h in 1 s", now, lat, lon, speedKmh, 0f)
            prevSpeed = speedKmh; prevSpeedT = now
        }

        if (level >= 1) speaker.say(ms, en, level, now)
        return Safety(level, ms, en, gap, nearest)
    }

    private fun log(type: String, detail: String, now: Long, lat: Double?, lon: Double?, speed: Float, dist: Float) {
        val last = lastEvent[type] ?: 0L
        if (now - last < 10_000) return
        lastEvent[type] = now
        runCatching { store.insertEvent(type, detail, now, lat, lon, speed, dist) }
    }
}
