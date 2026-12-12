package com.airoad.detector

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun VideosScreen(m: AppModel) {
    val v = m.video
    var picked by remember { mutableStateOf<Uri?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) picked = uri }
    val cs = MaterialTheme.colorScheme

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Video Analysis", style = MaterialTheme.typography.titleLarge)
        Text(
            "Analyse a recorded dashcam video with ${prettyModel(m.selected)}. One frame every 0.5 s is detected and tracked on this phone; results are saved as CSV.",
            fontSize = 13.sp, color = cs.onSurfaceVariant
        )
        HudCard(Modifier.fillMaxWidth()) {
            Text(picked?.lastPathSegment ?: "No video selected", fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { launcher.launch("video/*") }, enabled = !v.running) { Text("Choose video") }
                if (!v.running) {
                    Button(
                        onClick = { picked?.let { v.start(it, m.selected, m.conf, m.iou, m.nnapi) } },
                        enabled = picked != null && m.selected.isNotEmpty()
                    ) { Text("Analyse") }
                } else {
                    Button(onClick = { v.cancel() }) { Text("Stop") }
                }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(progress = { v.progress }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Text(v.status, fontSize = 12.sp, color = cs.primary)
        }

        v.preview?.let { bmp ->
            Image(
                bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            )
        }

        if (v.counts.isNotEmpty()) {
            HudCard(Modifier.fillMaxWidth()) {
                Text("Unique objects counted", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                v.counts.entries.sortedByDescending { it.value }.forEach { (label, n) ->
                    Text("$label: $n", fontSize = 14.sp)
                }
            }
        }
        if (v.csvPath.isNotEmpty()) {
            Text("CSV saved to:\n${v.csvPath}", fontSize = 11.sp, color = cs.onSurfaceVariant)
        }
    }
}
