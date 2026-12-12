package com.airoad.detector

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Accent = Color(0xFFB6F23A)   // lime (YOLO11 in Model Duel)
val Violet = Color(0xFFB388FF)   // YOLOv8 in Model Duel
val Amber = Color(0xFFFFB300)
val Green = Color(0xFF39D98A)
val Red = Color(0xFFFF5252)

private val DarkScheme = darkColorScheme(
    primary = Accent, onPrimary = Color(0xFF1A2600),
    secondary = Amber, tertiary = Green,
    background = Color(0xFF0D0F1A), surface = Color(0xFF0D0F1A),
    surfaceVariant = Color(0xFF171A2B), onSurfaceVariant = Color(0xFFB8C4D6),
    onBackground = Color(0xFFE6EDF7), onSurface = Color(0xFFE6EDF7),
    outline = Color(0xFF2B3050)
)
private val LightScheme = lightColorScheme(
    primary = Color(0xFF4C7A00), secondary = Color(0xFF9A6A00), tertiary = Color(0xFF0B7A4B),
    background = Color(0xFFF4F7FB), surface = Color(0xFFF4F7FB),
    surfaceVariant = Color(0xFFE3EAF4), outline = Color(0xFFB0BED2)
)

@Composable
fun HudTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = when (mode) { 0 -> isSystemInDarkTheme(); 1 -> true; else -> false }
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, content = content)
}

/** Panel: cut-corner surface with a coloured stripe on the left edge. */
@Composable
fun HudCard(
    modifier: Modifier = Modifier,
    border: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = CutCornerShape(topEnd = 18.dp, bottomStart = 18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(border))
            Column(Modifier.weight(1f).padding(14.dp), content = content)
        }
    }
}

/** Filled pill chip (tinted background, bold text). */
@Composable
fun HudChip(text: String, color: Color = MaterialTheme.colorScheme.primary, onClick: (() -> Unit)? = null) {
    val base = if (onClick != null) Modifier.clickable { onClick() } else Modifier
    Surface(
        modifier = base,
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.16f)
    ) {
        Text(
            text, color = color, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
