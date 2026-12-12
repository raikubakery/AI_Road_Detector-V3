package com.airoad.detector

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File

data class PlateRecord(
    val id: Long, val plate: String, val confidence: Int, val vehicle: String,
    val timeMs: Long, val lat: Double?, val lon: Double?, val imagePath: String?, val country: String = ""
) { val uncertain: Boolean get() = confidence < 70 }

data class CaptureRecord(
    val id: Long, val path: String, val timeMs: Long, val lat: Double?, val lon: Double?,
    val model: String, val objects: Int,
    val origPath: String?, val inferenceMs: Long, val pipelineMs: Long,
    val width: Int, val height: Int, val provider: String, val summary: String
)

data class EventRecord(
    val id: Long, val type: String, val detail: String, val timeMs: Long,
    val lat: Double?, val lon: Double?, val speedKmh: Float, val distM: Float
)

/** Local SQLite storage. Nothing leaves the device. */
class Store(private val ctx: Context) : SQLiteOpenHelper(ctx, "roadguard.db", null, 4) {

    /** Bumped on every write so Compose screens can reload. */
    var version by mutableIntStateOf(0)
        private set

    private val main = Handler(Looper.getMainLooper())
    private fun bump() { main.post { version++ } }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS events(id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT, detail TEXT, time INTEGER, lat REAL, lon REAL, speed REAL, dist REAL)")
        db.execSQL("CREATE TABLE plates(id INTEGER PRIMARY KEY AUTOINCREMENT, plate TEXT, conf INTEGER, vehicle TEXT, time INTEGER, lat REAL, lon REAL, image TEXT, country TEXT DEFAULT '')")
        db.execSQL("CREATE TABLE captures(id INTEGER PRIMARY KEY AUTOINCREMENT, path TEXT, time INTEGER, lat REAL, lon REAL, model TEXT, objects INTEGER, orig TEXT, inf INTEGER DEFAULT 0, pipe INTEGER DEFAULT 0, w INTEGER DEFAULT 0, h INTEGER DEFAULT 0, provider TEXT DEFAULT '', summary TEXT DEFAULT '')")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 4) runCatching { db.execSQL("ALTER TABLE plates ADD COLUMN country TEXT DEFAULT ''") }
        if (oldVersion < 3) db.execSQL("CREATE TABLE IF NOT EXISTS events(id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT, detail TEXT, time INTEGER, lat REAL, lon REAL, speed REAL, dist REAL)")
        if (oldVersion < 2) {
            listOf(
                "orig TEXT", "inf INTEGER DEFAULT 0", "pipe INTEGER DEFAULT 0", "w INTEGER DEFAULT 0",
                "h INTEGER DEFAULT 0", "provider TEXT DEFAULT ''", "summary TEXT DEFAULT ''"
            ).forEach { col -> runCatching { db.execSQL("ALTER TABLE captures ADD COLUMN $col") } }
        }
    }

    fun insertPlate(
        plate: String, conf: Int, vehicle: String, timeMs: Long, lat: Double?, lon: Double?, image: String?, country: String
    ): Long {
        val cv = ContentValues().apply {
            put("plate", plate); put("conf", conf); put("vehicle", vehicle); put("time", timeMs)
            put("lat", lat); put("lon", lon); put("image", image); put("country", country)
        }
        val id = writableDatabase.insert("plates", null, cv)
        bump()
        return id
    }

    /** OCR update. Rows the user already fixed (conf = 100) are never overwritten. */
    fun updatePlate(id: Long, plate: String, conf: Int, keepMaxConf: Boolean, country: String) {
        val sql = if (keepMaxConf) "UPDATE plates SET plate=?, country=?, conf=MAX(conf, ?) WHERE id=? AND conf<100"
        else "UPDATE plates SET plate=?, country=?, conf=? WHERE id=? AND conf<100"
        writableDatabase.execSQL(sql, arrayOf<Any?>(plate, country, conf, id))
        bump()
    }

    /** User correction: plate text, vehicle type and country; marks the row as verified. */
    fun updatePlateEdit(id: Long, plate: String, vehicle: String, country: String) {
        writableDatabase.execSQL(
            "UPDATE plates SET plate=?, vehicle=?, country=?, conf=100 WHERE id=?",
            arrayOf<Any?>(plate, vehicle, country, id)
        )
        bump()
    }

    fun recentPlateId(plate: String, sinceMs: Long): Long? {
        readableDatabase.rawQuery(
            "SELECT id FROM plates WHERE plate=? AND time>=? ORDER BY time DESC LIMIT 1",
            arrayOf(plate, sinceMs.toString())
        ).use { c -> return if (c.moveToFirst()) c.getLong(0) else null }
    }

    fun plates(): List<PlateRecord> {
        val out = ArrayList<PlateRecord>()
        readableDatabase.rawQuery("SELECT id,plate,conf,vehicle,time,lat,lon,image,country FROM plates ORDER BY time DESC", null).use { c ->
            while (c.moveToNext()) {
                out.add(PlateRecord(
                    c.getLong(0), c.getString(1), c.getInt(2), c.getString(3), c.getLong(4),
                    if (c.isNull(5)) null else c.getDouble(5), if (c.isNull(6)) null else c.getDouble(6),
                    if (c.isNull(7)) null else c.getString(7), c.getString(8) ?: ""
                ))
            }
        }
        return out
    }

    fun deletePlate(id: Long) {
        plates().firstOrNull { it.id == id }?.imagePath?.let { runCatching { File(it).delete() } }
        writableDatabase.delete("plates", "id=?", arrayOf(id.toString()))
        bump()
    }

    fun deleteAllPlates() {
        plates().forEach { p -> p.imagePath?.let { runCatching { File(it).delete() } } }
        writableDatabase.delete("plates", null, null)
        bump()
    }

    fun insertCapture(
        path: String, orig: String?, timeMs: Long, lat: Double?, lon: Double?, model: String, objects: Int,
        inferenceMs: Long, pipelineMs: Long, w: Int, h: Int, provider: String, summary: String
    ): Long {
        val cv = ContentValues().apply {
            put("path", path); put("orig", orig); put("time", timeMs); put("lat", lat); put("lon", lon)
            put("model", model); put("objects", objects); put("inf", inferenceMs); put("pipe", pipelineMs)
            put("w", w); put("h", h); put("provider", provider); put("summary", summary)
        }
        val id = writableDatabase.insert("captures", null, cv)
        bump()
        return id
    }

    private val captureCols = "id,path,time,lat,lon,model,objects,orig,inf,pipe,w,h,provider,summary"

    private fun readCapture(c: android.database.Cursor) = CaptureRecord(
        c.getLong(0), c.getString(1), c.getLong(2),
        if (c.isNull(3)) null else c.getDouble(3), if (c.isNull(4)) null else c.getDouble(4),
        c.getString(5) ?: "", c.getInt(6),
        if (c.isNull(7)) null else c.getString(7), c.getLong(8), c.getLong(9),
        c.getInt(10), c.getInt(11), c.getString(12) ?: "", c.getString(13) ?: ""
    )

    fun captures(): List<CaptureRecord> {
        val out = ArrayList<CaptureRecord>()
        readableDatabase.rawQuery("SELECT $captureCols FROM captures ORDER BY time DESC", null).use { c ->
            while (c.moveToNext()) out.add(readCapture(c))
        }
        return out
    }

    fun captureById(id: Long): CaptureRecord? {
        readableDatabase.rawQuery("SELECT $captureCols FROM captures WHERE id=?", arrayOf(id.toString())).use { c ->
            return if (c.moveToFirst()) readCapture(c) else null
        }
    }

    fun deleteCapture(rec: CaptureRecord) {
        runCatching { File(rec.path).delete() }
        rec.origPath?.let { runCatching { File(it).delete() } }
        writableDatabase.delete("captures", "id=?", arrayOf(rec.id.toString()))
        bump()
    }

    fun insertEvent(type: String, detail: String, timeMs: Long, lat: Double?, lon: Double?, speedKmh: Float, distM: Float) {
        val cv = ContentValues().apply {
            put("type", type); put("detail", detail); put("time", timeMs); put("lat", lat); put("lon", lon)
            put("speed", speedKmh.toDouble()); put("dist", distM.toDouble())
        }
        writableDatabase.insert("events", null, cv)
        bump()
    }

    fun events(sinceMs: Long): List<EventRecord> {
        val out = ArrayList<EventRecord>()
        readableDatabase.rawQuery(
            "SELECT id,type,detail,time,lat,lon,speed,dist FROM events WHERE time>=? ORDER BY time DESC LIMIT 500",
            arrayOf(sinceMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(EventRecord(
                    c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getLong(3),
                    if (c.isNull(4)) null else c.getDouble(4), if (c.isNull(5)) null else c.getDouble(5),
                    c.getDouble(6).toFloat(), c.getDouble(7).toFloat()
                ))
            }
        }
        return out
    }

    fun clearEvents() {
        writableDatabase.delete("events", null, null)
        bump()
    }

    fun imageDir(name: String): File = File(ctx.filesDir, name).apply { mkdirs() }
}
