package com.airoad.detector

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsScreen(m: AppModel) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HudCard(Modifier.fillMaxWidth()) {
            Text("Detection model", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                m.models.forEach { name ->
                    FilterChip(selected = name == m.selected, onClick = { m.selected = name }, label = { Text(shortModel(name)) })
                }
            }
            Text(prettyModel(m.selected), fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }

        HudCard(Modifier.fillMaxWidth()) {
            Text("Thresholds", style = MaterialTheme.typography.titleSmall)
            Text("Confidence ${"%.2f".format(m.conf)}", fontSize = 12.sp)
            Slider(value = m.conf, onValueChange = { m.conf = it }, valueRange = 0.1f..0.9f)
            Text("IoU (overlap merge) ${"%.2f".format(m.iou)}", fontSize = 12.sp)
            Slider(value = m.iou, onValueChange = { m.iou = it }, valueRange = 0.1f..0.9f)
            Text("Counting line position ${(m.lineFraction * 100).toInt()}% from top", fontSize = 12.sp)
            Slider(value = m.lineFraction, onValueChange = { m.lineFraction = it }, valueRange = 0.2f..0.9f)
        }

        HudCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Try NNAPI (GPU / NPU)", style = MaterialTheme.typography.titleSmall)
                    Text("Falls back to CPU if unsupported. Compare FPS on your phone.", fontSize = 11.sp, color = cs.onSurfaceVariant)
                }
                Switch(checked = m.nnapi, onCheckedChange = { m.nnapi = it })
            }
        }

        HudCard(Modifier.fillMaxWidth()) {
            Text("Plate countries", style = MaterialTheme.typography.titleSmall)
            Text(
                "Plates are matched against the countries ticked here (Latin-letter plates only; Thai, Arabic, " +
                    "Chinese, Japanese ... scripts cannot be read). If a shape fits several countries, the first " +
                    "one in this list wins, and you can correct it with Fix. \"Other country\" accepts any " +
                    "4-8 character letter+number plate (less certain).",
                fontSize = 11.sp, color = cs.onSurfaceVariant
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PLATE_COUNTRY_LIST.forEach { (code, name) ->
                    val on = code in m.plateCountries
                    FilterChip(
                        selected = on,
                        onClick = {
                            val next = if (on) m.plateCountries - code else m.plateCountries + code
                            if (next.isNotEmpty()) m.plateCountries = next
                        },
                        label = { Text(name) }
                    )
                }
            }
        }

        HudCard(Modifier.fillMaxWidth()) {
            Text("Alerts", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Spoken alerts", Modifier.weight(1f))
                Switch(checked = m.voice, onCheckedChange = { m.voice = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Language: ${if (m.malay) "Bahasa Malaysia" else "English"}", Modifier.weight(1f))
                Switch(checked = m.malay, onCheckedChange = { m.malay = it })
            }
        }

        HudCard(Modifier.fillMaxWidth()) {
            Text("Appearance", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                listOf("Auto", "Dark", "Light").forEachIndexed { i, label ->
                    FilterChip(selected = m.themeMode == i, onClick = { m.themeMode = i }, label = { Text(label) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Text("Dim screen (night driving)", Modifier.weight(1f))
                Switch(checked = m.dim, onCheckedChange = { m.dim = it })
            }
        }
    }
}
