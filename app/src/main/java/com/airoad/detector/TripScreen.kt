package com.airoad.detector

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

private fun eventTitle(type: String) = when (type) {
    "TOO_CLOSE" -> "Too close to vehicle ahead"
    "CLOSE_FOLLOWING" -> "Following too closely"
    "PEDESTRIAN" -> "Pedestrian ahead"
    "HARD_BRAKE" -> "Hard braking"
    else -> type
}

/** Trip: drive score from logged safety events, counting-line totals, event log + CSV, video analysis. */
@Composable
fun TripScreen(m: AppModel) {
    var showVideos by remember { mutableStateOf(false) }
    if (showVideos) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showVideos = false }) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.primary)
                }
                Text("Back to journey", style = MaterialTheme.typography.titleMedium)
            }
            Box(Modifier.weight(1f)) { VideosScreen(m) }
        }
    } else {
        TripContent(m) { showVideos = true }
    }
}

@Composable
private fun TripContent(m: AppModel, onVideos: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val g = m.gps
    val r = m.result
    var exported by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }

    val session = remember(m.store.version) { m.store.events(m.sessionStartMs) }
    val all = remember(m.store.version) { m.store.events(0L) }
    fun n(type: String) = session.count { it.type == type }
    val tooClose = n("TOO_CLOSE"); val follow = n("CLOSE_FOLLOWING"); val ped = n("PEDESTRIAN"); val brake = n("HARD_BRAKE")
    val score = (100 - tooClose * 5 - ped * 3 - brake * 4 - follow * 2).coerceIn(0, 100)
    val verdict = when { score >= 85 -> "Smooth"; score >= 60 -> "Okay"; else -> "Needs care" }
    val scoreColor = when { score >= 85 -> cs.tertiary; score >= 60 -> cs.secondary; else -> Red }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Journey", style = MaterialTheme.typography.titleLarge)

        HudCard(Modifier.fillMaxWidth(), border = scoreColor) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("DRIVE SCORE (this session)", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = cs.onSurfaceVariant)
                    Text("$score", fontSize = 56.sp, color = scoreColor)
                    Text(verdict, color = scoreColor)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Too close: $tooClose", fontSize = 12.sp)
                    Text("Following: $follow", fontSize = 12.sp)
                    Text("Pedestrian: $ped", fontSize = 12.sp)
                    Text("Hard brake: $brake", fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Score starts at 100 and drops for each logged event (max one of each type per 10 s). " +
                    "Distances are camera estimates; treat this as a coaching aid, not a safety certificate.",
                fontSize = 11.sp, color = cs.onSurfaceVariant
            )
        }

        HudCard(Modifier.fillMaxWidth()) {
            Text("This journey", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text("%.2f km • %s • max %d km/h".format(g.tripKm, fmtDuration(g.tripSeconds), g.maxKmh.toInt()))
            Text("Traffic now: ${r.density}", fontSize = 12.sp, color = cs.onSurfaceVariant)
        }

        HudCard(Modifier.fillMaxWidth()) {
            Text("Counting line crossings", style = MaterialTheme.typography.titleSmall)
            Text("↓ = moving down the image (A→B), ↑ = moving up (B→A). Move the line in Live AI settings.", fontSize = 11.sp, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            val labels = (r.lineDown.keys + r.lineUp.keys).distinct()
            if (labels.isEmpty()) Text("No crossings yet.", fontSize = 13.sp)
            labels.forEach { l ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(l, Modifier.weight(1f))
                    Text("↓ ${r.lineDown[l] ?: 0}    ↑ ${r.lineUp[l] ?: 0}", fontFamily = FontFamily.Monospace)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Total volume: ${r.lineDown.values.sum() + r.lineUp.values.sum()} vehicles/objects",
                fontSize = 12.sp, color = cs.primary
            )
        }

        HudCard(Modifier.fillMaxWidth()) {
            Text("Event log (${all.size})", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            if (all.isEmpty()) Text("No events yet. They appear when following distance, pedestrians or hard braking are detected.", fontSize = 12.sp)
            all.take(30).forEach { e ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text(eventTitle(e.type), fontSize = 14.sp, color = if (e.type == "HARD_BRAKE" || e.type == "TOO_CLOSE") Red else cs.secondary)
                    val gps = if (e.lat != null && e.lon != null) " • %.4f, %.4f".format(e.lat, e.lon) else ""
                    Text("${fmtTime(e.timeMs)} • ${e.speedKmh.toInt()} km/h$gps", fontSize = 11.sp, color = cs.onSurfaceVariant)
                    if (e.detail.isNotEmpty()) Text(e.detail, fontSize = 11.sp, color = cs.onSurfaceVariant)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                exported = runCatching {
                    val f = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "roadsense_events_${System.currentTimeMillis()}.csv")
                    val sb = StringBuilder("time,type,detail,speed_kmh,distance_m,lat,lon\n")
                    all.forEach { e ->
                        sb.append("${fmtTime(e.timeMs).replace(",", "")},${e.type},\"${e.detail}\",${e.speedKmh.toInt()},${e.distM.toInt()},${e.lat ?: ""},${e.lon ?: ""}\n")
                    }
                    f.writeText(sb.toString())
                    "Saved: ${f.absolutePath}"
                }.getOrElse { "Export failed: ${it.message}" }
            }, enabled = all.isNotEmpty()) { Text("Export CSV") }
            OutlinedButton(onClick = { confirmClear = true }, enabled = all.isNotEmpty()) { Text("Clear log", color = Red) }
        }
        if (exported.isNotEmpty()) Text(exported, fontSize = 11.sp, color = cs.onSurfaceVariant)

        OutlinedButton(onClick = onVideos, modifier = Modifier.fillMaxWidth()) { Text("Analyse a recorded video") }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear event log?") },
            text = { Text("This deletes all logged safety events (with their GPS positions) from this phone.") },
            confirmButton = { TextButton(onClick = { m.store.clearEvents(); confirmClear = false }) { Text("Clear", color = Red) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}
