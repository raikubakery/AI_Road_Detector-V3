package com.airoad.detector

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Glass = Color(0xB30D0F1A)

/** Home screen: full-bleed camera with floating glass widgets and a single control dock. */
@Composable
fun DriveScreen(m: AppModel, onMenu: () -> Unit) {
    val r = m.result
    val sf = r.safety
    val g = m.gps
    val cs = MaterialTheme.colorScheme

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraView(m, Modifier.fillMaxSize())

        Column(Modifier.fillMaxSize().padding(10.dp)) {
            // ---- top row: menu, speed, model/perf ----
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                RoundAction("☰", onMenu)
                Spacer(Modifier.width(8.dp))
                Surface(shape = RoundedCornerShape(18.dp), color = Glass) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.Bottom) {
                        Text("${g.speedKmh.toInt()}", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Spacer(Modifier.width(4.dp))
                        Text("km/h", fontSize = 12.sp, color = Color(0xFFB8C0D8), modifier = Modifier.padding(bottom = 6.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HudChip(shortModel(m.selected) + " · " + r.provider.ifEmpty { "..." })
                    HudChip("${"%.0f".format(r.fps)} FPS · ${r.inferenceMs} ms", cs.tertiary)
                    HudChip(if (g.locked) "GPS ${g.heading}" else "GPS searching", if (g.locked) cs.tertiary else cs.secondary)
                }
            }

            Spacer(Modifier.height(8.dp))

            // ---- safety strip ----
            val stripColor = when (sf.level) { 2 -> Red; 1 -> Amber; else -> Color(0xFF202642) }
            val stripText = if (sf.level == 0) Color.White else Color(0xFF14161F)
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = stripColor.copy(alpha = if (sf.level == 0) 0.75f else 0.95f)) {
                Text(
                    (if (m.malay) sf.msgMs else sf.msgEn),
                    color = stripText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
            if (r.status != "Running" && r.status != "Ready") {
                Spacer(Modifier.height(6.dp))
                HudChip(r.status, cs.secondary)
            }

            Spacer(Modifier.weight(1f))

            // ---- bottom dock ----
            Surface(shape = RoundedCornerShape(28.dp), color = Glass) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    val perClass = r.tracks.groupingBy { it.label }.eachCount()
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (perClass.isEmpty()) HudChip("scene clear", Color(0xFFB8C0D8))
                        perClass.forEach { (label, n) -> HudChip("$label ×$n", Color(classColor(label))) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        HudChip("TRAFFIC ${r.density}")
                        HudChip(
                            "GAP " + (sf.gapSec?.let { "%.1fs".format(it) } ?: "--"),
                            if (sf.gapSec != null && sf.gapSec < 2f) Amber else cs.tertiary
                        )
                        HudChip("LINE ↓${r.lineDown.values.sum()} ↑${r.lineUp.values.sum()}")
                        HudChip(if (m.voice) "VOICE ON" else "VOICE OFF", if (m.voice) cs.primary else Color(0xFFB8C0D8)) { m.voice = !m.voice }
                        HudChip(if (m.malay) "BM" else "EN") { m.malay = !m.malay }
                        HudChip(if (m.dim) "DIM ON" else "DIM") { m.dim = !m.dim }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        RoundAction(if (m.running) "❚❚" else "▶") { m.running = !m.running }
                        Box(
                            Modifier.size(76.dp).border(4.dp, Color.White, CircleShape).padding(8.dp)
                                .clip(CircleShape).background(cs.primary).clickable { m.pipeline.captureRequested = true },
                            contentAlignment = Alignment.Center
                        ) { Text("SNAP", color = Color(0xFF1A2600), fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        RoundAction(if (m.front) "REAR" else "FLIP") { m.front = !m.front }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundAction(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(Color(0x99202642)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { Text(label, color = Color.White, fontSize = if (label.length > 2) 10.sp else 18.sp, fontWeight = FontWeight.Bold) }
}
