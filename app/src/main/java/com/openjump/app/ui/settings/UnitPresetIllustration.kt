package com.openjump.app.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openjump.app.settings.UnitPreset

@Composable
internal fun UnitPresetIllustration(preset: UnitPreset) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val x = center.x
            val y = center.y
            val u = 1.dp.toPx()
            if (preset == UnitPreset.CUSTOM) {
                for ((index, position) in listOf(-10, 12, -3).withIndex()) {
                    val lineY = y + (index - 1) * 15 * u
                    drawLine(colors.onSurfaceVariant, Offset(x - 25 * u, lineY), Offset(x + 25 * u, lineY), 3 * u, StrokeCap.Round)
                    drawCircle(colors.primary, 6 * u, Offset(x + position * u, lineY))
                    drawCircle(colors.onPrimary, 2.5f * u, Offset(x + position * u, lineY))
                }
            } else {
                drawRoundRect(
                    colors.onSurfaceVariant, Offset(x - 13 * u, y - 22 * u),
                    Size(26 * u, 22 * u), CornerRadius(8 * u), style = Stroke(5 * u),
                )
                drawRoundRect(
                    colors.primary, Offset(x - 24 * u, y - 12 * u),
                    Size(48 * u, 29 * u), CornerRadius(11 * u),
                )
                val base = y + 26 * u
                drawLine(colors.onSurfaceVariant, Offset(x - 27 * u, base), Offset(x + 27 * u, base), 1.5f * u)
                for (i in -6..6) {
                    val tick = x + i * 4.5f * u
                    drawLine(
                        colors.onSurfaceVariant, Offset(tick, base),
                        Offset(tick, base - (if (i % 3 == 0) 5 else 3) * u), 1.5f * u,
                    )
                }
            }
        }
        if (preset != UnitPreset.CUSTOM) {
            Text(
                if (preset == UnitPreset.METRIC) "20 kg" else "45 lb",
                modifier = Modifier.width(42.dp).offset(y = 2.dp),
                color = colors.onPrimary,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 13.sp),
            )
        }
    }
}
