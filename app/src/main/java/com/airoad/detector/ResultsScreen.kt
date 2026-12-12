package com.airoad.detector

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Snapshot detail page: image tabs, one metrics strip, class bars, meta. */
@Composable
fun DetectionResultsScreen(m: AppModel, rec: CaptureRecord, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var tab by remember(rec.id) { mutableIntStateOf(0) }
    val detected = remember(rec.path) { loadThumb(rec.path, 1) }
    val original = remember(rec.origPath) { rec.origPath?.let { loadThumb(it, 1) } }
    val counts = remember(rec.summary) {
        rec.summary.split(",").filter { it.contains(":") }.map {
            val parts = it.split(":")
            parts[0] to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
        }.sortedByDescending { it.second }
    }
    val maxCount = (counts.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
    val aspect = if (rec.width > 0 && rec.height > 0) rec.width.toFloat() / rec.height else 3f / 4f

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = cs.primary) }
            Column {
                Text("Snapshot", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${shortModel(rec.model)} · ${rec.provider.ifEmpty { "CPU" }} · ${rec.width}×${rec.height}",
                    fontSize = 11.sp, color = cs.onSurfaceVariant
                )
            }
        }

        TabRow(selectedTabIndex = tab, containerColor = cs.background) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("With detections") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Original") })
        }

        val img = if (tab == 0) detected else original
        Box(Modifier.fillMaxWidth().aspectRatio(aspect).background(Color.Black)) {
            if (img != null) Image(img, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            else Text("Image not available", color = Color.White, modifier = Modifier.align(Alignment.Center))
        }

        // single metrics strip
        Row(
            Modifier.fillMaxWidth().padding(vertical = 14.dp).height(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Metric("${rec.objects}", "objects", Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(cs.outline))
            Metric("${rec.inferenceMs} ms", "model time", Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(cs.outline))
            Metric("${rec.pipelineMs} ms", "full frame", Modifier.weight(1f))
        }

        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Found in this frame", style = MaterialTheme.typography.titleSmall)
            if (counts.isEmpty()) Text("Nothing detected.", color = cs.onSurfaceVariant, fontSize = 13.sp)
            counts.forEach { (label, n) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.width(110.dp), fontSize = 13.sp)
                    Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(cs.surfaceVariant)) {
                        Box(
                            Modifier.fillMaxHeight().fillMaxWidth(n.toFloat() / maxCount)
                                .clip(RoundedCornerShape(5.dp)).background(Color(classColor(label)))
                        )
                    }
                    Text("  $n", fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(fmtTime(rec.timeMs), fontSize = 12.sp, color = cs.onSurfaceVariant)
            if (rec.lat != null && rec.lon != null) {
                Text("GPS %.4f, %.4f".format(rec.lat, rec.lon), fontSize = 12.sp, color = cs.onSurfaceVariant)
            }
            TextButton(onClick = { m.store.deleteCapture(rec); onBack() }) { Text("Delete snapshot", color = Red) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Metric(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
