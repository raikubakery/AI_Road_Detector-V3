package com.airoad.detector

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Model Duel: YOLO11 vs YOLOv8 on the same live frame. */
@Composable
fun DuelScreen(m: AppModel) {
    val a = m.duelA
    val b = m.duelB
    if (a == null || b == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("Model Duel needs both a yolo11*.onnx and a yolov8*.onnx model in the app.\nBuild with the GitHub Action (it exports both).")
        }
    } else {
        DuelContent(m, a, b)
    }
}

@Composable
private fun DuelContent(m: AppModel, a: String, b: String) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val r = m.duelResult
    val s = r.stats
    var paused by remember { mutableStateOf(false) }
    var exported by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { m.duel.load(a, b, m.nnapi) }
    LaunchedEffect(paused) { m.duel.paused = paused }
    DisposableEffect(Unit) { onDispose { m.duel.release() } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Model Duel", style = MaterialTheme.typography.titleLarge)
        Text(
            "Both models read the same camera frame. Solid lime boxes = ${shortModel(a)}, dashed violet = ${shortModel(b)}.",
            fontSize = 13.sp, color = cs.onSurfaceVariant
        )

        Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black)) {
            CameraView(m, Modifier.fillMaxSize(), analyzer = m.duel, overlay = { DuelOverlay(m.duelResult) })
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HudChip("PAIR FPS ${"%.1f".format(r.fps)}", cs.tertiary)
            HudChip("MATCHED ${r.matched}")
            HudChip("ONLY ${shortModel(a)} ${r.onlyA}", Accent)
            HudChip("ONLY ${shortModel(b)} ${r.onlyB}", Violet)
        }
        if (r.status != "Running" && r.status != "Ready") HudChip(r.status, cs.secondary)

        HudCard(Modifier.fillMaxWidth()) {
            Text("Session comparison (${s.frames} frames)", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            DuelRow("", shortModel(a), shortModel(b), header = true)
            DuelRow("Latency (ms)", "%.0f".format(s.avgMsA), "%.0f".format(s.avgMsB))
            DuelRow("Objects / frame", "%.1f".format(s.avgCntA), "%.1f".format(s.avgCntB))
            DuelRow("Avg confidence", "%.0f%%".format(s.avgConfA * 100), "%.0f%%".format(s.avgConfB * 100))
            DuelRow("Agreement", "%.0f%%".format(s.agreementPct), "%.0f%%".format(s.agreementPct))
            Spacer(Modifier.height(6.dp))
            Text(
                "Agreement = same class and box overlap above 0.5. It shows how often the models agree, " +
                    "not which one is right: accuracy, precision, recall and mAP need ground-truth labels.",
                fontSize = 11.sp, color = cs.onSurfaceVariant
            )
        }

        if (r.diffs.isNotEmpty()) {
            HudCard(Modifier.fillMaxWidth()) {
                Text("Disagreements in this frame", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                r.diffs.forEach { Text(it, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { paused = !paused }) { Text(if (paused) "Resume" else "Pause") }
            OutlinedButton(onClick = { m.duel.reset() }) { Text("Reset stats") }
            OutlinedButton(onClick = { exported = runCatching { exportDuelCsv(ctx, m.duelResult) }.getOrElse { "Export failed: ${it.message}" } }) {
                Text("Export CSV")
            }
        }
        if (exported.isNotEmpty()) Text("Saved: $exported", fontSize = 11.sp, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun DuelRow(label: String, va: String, vb: String, header: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, Modifier.weight(1.4f), fontSize = 13.sp)
        Text(va, Modifier.weight(1f), fontSize = 13.sp, color = Accent, fontFamily = FontFamily.Monospace)
        Text(vb, Modifier.weight(1f), fontSize = 13.sp, color = Violet, fontFamily = FontFamily.Monospace)
    }
}
