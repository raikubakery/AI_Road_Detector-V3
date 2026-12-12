package com.airoad.detector

/**
 * Plate formats for Latin-script plates (what the bundled ML Kit model can read).
 * Plates written in Thai, Arabic, Chinese, Japanese, Korean, Cyrillic ... are NOT supported.
 * Several countries share the same letter/digit shape (e.g. Malaysia / Philippines / Brunei); the first enabled
 * country in [PLATE_COUNTRY_LIST] wins and the user can correct the country when fixing a plate.
 */
val PLATE_COUNTRY_LIST: List<Pair<String, String>> = listOf(
    "MY" to "Malaysia",
    "SG" to "Singapore",
    "ID" to "Indonesia",
    "PH" to "Philippines",
    "IN" to "India",
    "VN" to "Vietnam",
    "GB" to "United Kingdom",
    "FR" to "France / Italy",
    "ES" to "Spain",
    "OTHER" to "Other country"
)

val DEFAULT_PLATE_COUNTRIES: Set<String> = PLATE_COUNTRY_LIST.map { it.first }.toSet()

fun plateCountryName(code: String): String =
    PLATE_COUNTRY_LIST.firstOrNull { it.first == code }?.second ?: code

data class PlateMatch(val plate: String, val country: String, val score: Int, val corrections: Int)

private class Fmt(val code: String, val re: Regex, val bonus: Int)

private val FORMATS = listOf(
    Fmt("SG", Regex("^S[A-Z]{2}\\d{1,4}[A-Z]$"), 10),
    Fmt("GB", Regex("^[A-Z]{2}\\d{2}[A-Z]{3}$"), 10),
    Fmt("IN", Regex("^[A-Z]{2}\\d{1,2}[A-Z]{1,3}\\d{4}$"), 10),
    Fmt("VN", Regex("^\\d{2}[A-Z]{1,2}\\d{4,6}$"), 10),
    Fmt("ES", Regex("^\\d{4}[A-Z]{3}$"), 10),
    Fmt("FR", Regex("^[A-Z]{2}\\d{3}[A-Z]{2}$"), 8),
    Fmt("ID", Regex("^[A-Z]{1,2}\\d{1,4}[A-Z]{1,3}$"), 3),
    Fmt("MY", Regex("^[A-Z]{1,3}\\d{1,4}[A-Z]?$"), 0),
    Fmt("PH", Regex("^[A-Z]{3}\\d{3,4}$"), 0)
)

private val GENERIC = Regex("^(?=.*[A-Z])(?=.*[0-9])[A-Z0-9]{4,8}$")
private val TO_LETTER = mapOf('0' to 'O', '1' to 'I', '5' to 'S', '8' to 'B', '2' to 'Z', '6' to 'G')
private val TO_DIGIT = mapOf('O' to '0', 'I' to '1', 'S' to '5', 'B' to '8', 'Z' to '2', 'G' to '6', 'Q' to '0', 'D' to '0')

/** Original string (0 corrections) plus look-alike-corrected versions for "letters + digits + letters" shapes. */
private fun variants(s: String): List<Pair<String, Int>> {
    val out = LinkedHashMap<String, Int>()
    out[s] = 0
    for (p in 1..3) for (d in 1..4) for (suf in 0..3) {
        if (p + d + suf != s.length) continue
        val sb = StringBuilder()
        var changed = 0
        for ((i, c) in s.withIndex()) {
            val n = when {
                i < p -> TO_LETTER[c] ?: c
                i < p + d -> TO_DIGIT[c] ?: c
                else -> TO_LETTER[c] ?: c
            }
            if (n != c) changed++
            sb.append(n)
        }
        val v = sb.toString()
        if (v !in out) out[v] = changed
    }
    return out.map { it.key to it.value }
}

/** [norm] = upper-case letters and digits only. Returns the best format match among the enabled [countries]. */
fun matchPlate(norm: String, countries: Set<String>): PlateMatch? {
    if (norm.length < 4 || norm.length > 9) return null
    var best: PlateMatch? = null
    for ((v, corr) in variants(norm)) {
        for (f in FORMATS) {
            if (f.code !in countries || !f.re.matches(v)) continue
            val score = 100 - 15 * corr + f.bonus
            if (best == null || score > best.score) best = PlateMatch(v, f.code, score, corr)
        }
    }
    if (best != null) return best
    if ("OTHER" in countries && GENERIC.matches(norm)) return PlateMatch(norm, "OTHER", 40, 0)
    return null
}

fun plateRegion(code: String, plate: String): String = when (code) {
    "MY" -> stateOf(plate)
    "ID" -> when {
        plate.startsWith("AB") -> "Yogyakarta"
        plate.startsWith("BK") -> "North Sumatra"
        else -> when (plate.firstOrNull()) {
            'B' -> "Jakarta area"; 'D' -> "Bandung"; 'E' -> "Cirebon"; 'F' -> "Bogor"
            'H' -> "Semarang"; 'L' -> "Surabaya"; 'N' -> "Malang"; 'T' -> "Karawang"
            else -> ""
        }
    }
    else -> ""
}
