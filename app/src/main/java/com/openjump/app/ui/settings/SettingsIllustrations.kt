package com.openjump.app.ui.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.encoder.pullUpExampleHint
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.video.DemoSampleVideo
import com.openjump.app.video.DemoSampleVideo.EncoderExample

@Composable
internal fun SampleVideosSheet(
    onTryDemoJump: (() -> Unit)?,
    onTryDemoEncoder: ((EncoderExample) -> Unit)?,
    onDismiss: () -> Unit,
) {
    SettingsPreviewSheet(stringResource(R.string.settings_sample_videos_title), "settings-samples", onDismiss) {
        if (onTryDemoJump != null) {
            SampleCard(
                R.drawable.demo_cmj_preview, "jump",
                stringResource(R.string.home_jumps_title) + " · " + stringResource(R.string.protocol_cmj_title),
                stringResource(R.string.protocol_cmj_description),
            ) {
                onDismiss()
                onTryDemoJump()
            }
        }
        if (onTryDemoEncoder != null) {
            val diameter = MeasurementFormatting.format(
                DemoSampleVideo.ENCODER_DEMO_PLATE_DIAMETER_CM, MeasurementQuantity.SHORT_LENGTH_CM,
                LocalUnitSystem.current, currentAppLocale(),
            )
            SampleCard(
                R.drawable.demo_encoder_squat_preview, "encoder",
                stringResource(R.string.exercise_squat), stringResource(R.string.selector_plate_diameter) + " · " + diameter,
            ) {
                onDismiss()
                onTryDemoEncoder(EncoderExample.SQUAT)
            }
            SampleCard(
                R.drawable.demo_encoder_pullup_preview, "pull-up",
                stringResource(R.string.exercise_pull_up) + " · A–B", pullUpExampleHint(),
            ) {
                onDismiss()
                onTryDemoEncoder(EncoderExample.PULL_UP)
            }
        }
    }
}

@Composable
private fun SampleCard(@DrawableRes photo: Int, key: String, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("settings-sample-video-$key"),
        shape = ShapeTokens.medium,
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .5f)),
        onClick = onClick,
    ) {
        Row(Modifier.padding(Spacing.sm), horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically) {
            Box {
                Image(painterResource(photo), null, Modifier.size(72.dp, 128.dp).clip(ShapeTokens.small))
                Icon(painterResource(R.drawable.ic_play), null, tint = colors.onPrimary,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(28.dp)
                        .background(colors.primary, CircleShape).padding(3.dp))
            }
            Column(Modifier.weight(1f).padding(end = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = OpenJumpTypes.Secondary, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun PlateDiameterCard(value: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().testTag("settings-plate-diameter").clickable(role = Role.Button, onClick = onClick)
        .padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Canvas(Modifier.size(84.dp)) {
            val radius = size.minDimension / 2
            val rim = colors.onPrimaryContainer
            drawCircle(colors.primaryContainer)
            drawCircle(rim, radius * .96f, style = Stroke(radius * .06f))
            drawCircle(rim.copy(alpha = .32f), radius * .77f, style = Stroke(radius * .035f))
            drawCircle(rim, radius * .24f)
            drawCircle(colors.surface, radius * .12f)
            val direction = Offset(.7071f, -.7071f)
            for (sign in listOf(-1f, 1f)) {
                val tip = center + direction * (radius * .9f * sign)
                drawLine(rim, center + direction * (radius * .24f * sign), tip, 2.dp.toPx())
                for (offset in listOf(Offset(0f, .2f), Offset(-.2f, 0f))) {
                    drawLine(rim, tip, tip + offset * (radius * sign), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(R.string.settings_plate_short_title), style = MaterialTheme.typography.titleMedium)
            Text(value, style = MaterialTheme.typography.headlineSmall, color = colors.primary)
        }
        Icon(painterResource(R.drawable.ic_edit), null, tint = colors.onSurfaceVariant)
    }
}

/** Side and front views on a common 32-unit grid, with the implement in the accent colour. */
@Composable
internal fun ExerciseIcon(exercise: EncoderExercise) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.size(44.dp).background(colors.surfaceContainerHigh, ShapeTokens.small).padding(5.dp)) {
        scale(size.width / 32f, Offset.Zero) {
            fun head(x: Int, y: Int) = drawCircle(colors.onSurface, 2.7f, Offset(x.toFloat(), y.toFloat()))
            fun line(vararg points: Int, equipment: Boolean = false) {
                for (i in 2 until points.size step 2) {
                    drawLine(if (equipment) colors.primary else colors.onSurface,
                        Offset(points[i-2].toFloat(), points[i-1].toFloat()),
                        Offset(points[i].toFloat(), points[i+1].toFloat()), 2.6f, StrokeCap.Round)
                }
            }
            fun bar(y: Int) {
                line(2, y, 30, y, equipment = true)
                for (x in listOf(4, 28)) line(x, y-2, x, y+2, equipment = true)
            }
            when (exercise) {
                EncoderExercise.BENCH_PRESS -> {
                    head(5, 15)
                    line(10, 16, 24, 16, 27, 26)
                    line(11, 16, 11, 6)
                    line(3, 20, 20, 20, equipment = true)
                    line(7, 20, 7, 26, equipment = true)
                    drawCircle(colors.primary, 4f, Offset(11f, 6f))
                }
                EncoderExercise.SQUAT -> {
                    head(20, 6)
                    line(16, 11, 10, 20, 22, 18, 19, 28, 24, 28)
                    line(16, 11, 20, 15)
                    drawCircle(colors.primary, 4f, Offset(14f, 10f))
                }
                EncoderExercise.DEADLIFT -> {
                    head(24, 9)
                    line(20, 13, 8, 17, 15, 21, 12, 28, 16, 28)
                    line(20, 13, 20, 25)
                    drawCircle(colors.primary, 4.5f, Offset(20f, 25f))
                }
                EncoderExercise.PULL_UP -> {
                    head(16, 8)
                    line(8, 3, 10, 12, 22, 12, 24, 3)
                    line(16, 12, 16, 21, 12, 28)
                    line(16, 21, 19, 28)
                    line(3, 3, 29, 3, equipment = true)
                }
                EncoderExercise.CLEAN, EncoderExercise.SNATCH -> {
                    val overhead = exercise == EncoderExercise.SNATCH
                    head(16, if (overhead) 10 else 5)
                    val shoulders = if (overhead) 14 else 10
                    line(16, shoulders, 16, 21)
                    line(9, 29, 11, 21, 21, 21, 23, 29)
                    if (overhead) line(7, 4, 12, 14, 20, 14, 25, 4)
                    else line(10, 10, 7, 15, 13, 10, 19, 10, 25, 15, 22, 10)
                    bar(if (overhead) 4 else 10)
                }
            }
        }
    }
}
