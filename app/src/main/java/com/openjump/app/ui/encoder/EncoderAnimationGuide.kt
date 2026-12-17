package com.openjump.app.ui.encoder

import android.graphics.Canvas
import android.graphics.Path
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave
import com.openjump.app.R
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.ui.components.AthleteIllustration
import com.openjump.app.ui.components.GuidePlayer
import com.openjump.app.ui.components.currentGuideModel
import com.openjump.app.ui.components.along
import com.openjump.app.ui.components.guideJoint
import com.openjump.app.ui.components.guidePhase
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.Spacing

@Composable
internal fun EncoderAnimationGuide() {
    val dark = OpenJumpTheme.isDark
    var method by rememberSaveable { mutableStateOf(EncoderGuideMethod.PLATE) }
    val model = currentGuideModel()
    val resolvedModel = model.resolve(method.name)
    val illustration = remember(dark, method, resolvedModel) { EncoderIllustration(dark, method, resolvedModel) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 440.dp).fillMaxWidth()
                .height(IntrinsicSize.Min).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            for (option in EncoderGuideMethod.entries) {
                val selected = option == method
                Surface(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        Modifier.selectable(selected, role = Role.Tab) { method = option }
                            .testTag("encoder-guide-select-${option.scene}")
                            .heightIn(min = 48.dp).padding(Spacing.sm),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(option.title),
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        // Switching examples starts a new player without changing the athlete's actual calibration.
        key(method) {
            GuidePlayer(
                tagPrefix = "encoder-guide",
                scene = method.scene,
                durationMs = 12000f,
                description = stringResource(method.description),
            ) { time ->
                illustration.draw(drawContext.canvas.nativeCanvas, time, size.width, size.height)
            }
        }
        for (step in EncoderGuideStep.entries) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                ComposeCanvas(Modifier.size(24.dp)) {
                    illustration.drawKey(drawContext.canvas.nativeCanvas, step, size.width)
                }
                val instruction = stringResource(if (method == EncoderGuideMethod.PLATE) step.plate else step.distance)
                Text(
                    remember(instruction) { AnnotatedString.fromHtml(instruction) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

internal enum class EncoderGuideMethod(val scene: String, val title: Int, val description: Int) {
    PLATE("squat", R.string.encoder_reference_method_plate, R.string.encoder_guide_description),
    DISTANCE("pullup", R.string.encoder_reference_method_distance, R.string.encoder_guide_ab_description),
}

internal enum class EncoderGuideStep(val plate: Int, val distance: Int) {
    CAMERA(R.string.encoder_guide_camera, R.string.encoder_guide_ab_camera),
    SCALE(R.string.encoder_guide_scale, R.string.encoder_guide_ab_scale),
    TARGET(R.string.encoder_guide_target, R.string.encoder_guide_ab_target),
}

private const val RADIUS = 39f
private const val START = 7000
private const val HALF = 1500
private const val SAMPLES = 120

/** A single illustrative repetition. The graph samples the very same target path as the reticle. */
internal class EncoderIllustration(
    dark: Boolean,
    method: EncoderGuideMethod = EncoderGuideMethod.PLATE,
    model: GuideAthleteModel = GuideAthleteModel.MALE,
) : AthleteIllustration(dark, model) {
    private val pullUp = if (method == EncoderGuideMethod.DISTANCE) PullUpIllustration(dark, model) else null
    private val blue = if (dark) 0xff79beff.toInt() else 0xff1865b9.toInt()
    private val steel = 0xff465e75.toInt()
    private val rim = 0xff1a2c3c.toInt()
    private val silver = 0xffb3c9d6.toInt()
    private val screen = if (dark) 0xff153331.toInt() else 0xffe6f4f0.toInt()
    private val ankle = Offset(0f, -13.5f)
    private fun depth(time: Float) = time.guidePhase(START, HALF) - time.guidePhase(START + HALF, HALF)
    private fun hip(bend: Float) = Offset(-3f - 51f * bend, -200f + 63f * bend)
    private fun lean(bend: Float) = 6f + 32f * bend
    private fun shoulder(bend: Float) = hip(bend).along(111f, -90f + lean(bend))
    private fun bar(bend: Float) = shoulder(bend) - Offset(9f, 5f)
    private fun target(bend: Float) = pullUp?.buckle(bend) ?: bar(bend)
    private val start = target(0f)
    private val turn = target(1f)
    private val trace = Path()
    private val velocity = FloatArray(SAMPLES + 1) { index ->
        // Screen y points down. Central differences give upward speed on the positive half-axis.
        val t = START + index * (2f * HALF / SAMPLES)
        if (index == 0 || index == SAMPLES) 0f else (target(depth(t - 1)).y - target(depth(t + 1)).y) / 2f
    }

    fun drawKey(canvas: Canvas, step: EncoderGuideStep, size: Float) = canvas.withSave {
        translate(size / 2, size / 2)
        scale(size / 100, size / 100)
        when (step) {
            EncoderGuideStep.CAMERA -> {
                drawRoundRect(-43f, -37f, 43f, 13f, 9f, 9f, color(ground, width = 8f))
                drawCircle(0f, -12f, 11f, color(ground))
                for (x in listOf(-22f, 22f)) line(Offset(0f, 14f), Offset(x, 41f), ground, 8f)
            }
            EncoderGuideStep.SCALE -> {
                if (pullUp == null) {
                    drawCircle(0f, 0f, RADIUS, color(gold, width = 8f))
                } else {
                    drawCircle(-35f, 0f, 11f, color(gold))
                    drawCircle(35f, 0f, 11f, color(gold))
                }
                line(Offset(-35f, 0f), Offset(35f, 0f), gold, 8f)
            }
            EncoderGuideStep.TARGET -> reticle(39f, 1f, 9f)
        }
    }

    fun draw(canvas: Canvas, time: Float, width: Float, height: Float) = viewport(canvas, width, height) {
        val enter = time.guidePhase(1650, 1000)
        val zoom = time.guidePhase(2650, 700) - time.guidePhase(5950, 950)
        val split = time.guidePhase(5950, 950)
        val bend = depth(time)
        val scale = if (pullUp == null) .72f + 2.06f * zoom else .6f + 4.6f * zoom
        val initialY = if (pullUp == null) 300f + start.y * .72f else 44f + start.y * .6f
        val center = Offset(300f - 124f * split, initialY + (165f - initialY) * zoom)
        val origin = center - start * scale
        val current = target(bend)

        // Look through the back of the phone, so its screen shows exactly the required side view.
        withSave {
            translate(300f, 125f + 40f * enter)
            val phoneScale = .56f + .44f * enter
            scale(phoneScale, phoneScale)
            translate(-300f, -165f)
            if (enter < 1f) phone(time, 1f - enter)
            clipRect(0f, 0f, 600f, 330f)
            drawRect(0f, 0f, 600f, 330f, color(screen, 1f - enter))
            if (pullUp == null) {
                line(Offset(42f, origin.y), Offset(558f - 287f * split, origin.y), ground, 2f, .55f)
            }
            at(origin, 0f) {
                scale(scale, scale)
                if (pullUp != null) {
                    pullUp.draw(this, current, time)
                } else {
                    athlete(bend)
                    at(current, 0f) {
                        plate()
                        calibration(time)
                    }
                }
                val lock = time.guidePhase(5100, 500)
                if (lock > 0) at(current, 0f) {
                    if (pullUp == null) {
                        reticle(62f - 18f * lock, lock, 2f + 3f * split)
                    } else {
                        reticle(26f - 13f * lock + 10f * split, lock, 1.4f + 3.6f * split)
                    }
                }
            }
            if (enter < 1f) recording(time, 1f - enter)
        }
        if (split > 0f) {
            travel(center, origin + current * scale, origin + turn * scale, time)
            graph(time, split)
        }
    }

    private fun Canvas.athlete(bend: Float) {
        val hip = hip(bend)
        val shoulder = shoulder(bend)
        val lean = lean(bend)
        val head = shoulder.along(39f, -71f + lean * .49f)
        val farFoot = ankle + Offset(16f, 0f)
        leg(hip, guideJoint(hip, farFoot, 94f), farFoot, 0f, back = true)
        leg(hip, guideJoint(hip, ankle, 94f), ankle, 0f)
        torso(hip, shoulder, head, lean * .4f)
        val elbow = shoulder.along(64f, 114f + lean * .35f)
        arm(shoulder, elbow, bar(bend) + Offset(-10f, 13f), -55f)
    }

    private fun Canvas.plate() {
        drawCircle(0f, 0f, RADIUS, color(rim))
        drawCircle(0f, 0f, 37f, color(silver, .72f, 1.4f))
        drawCircle(0f, 0f, 32f, color(steel))
        drawCircle(0f, 0f, 16f, color(rim))
        for (i in 0..2) {
            drawArc(-24f, -24f, 24f, 24f, 120f * i + 2f, 56f, false, color(rim, width = 6f))
        }
        drawCircle(0f, 0f, 10f, color(silver))
        drawCircle(0f, 0f, 7f, color(steel))
        drawCircle(0f, 0f, 4f, color(rim))
    }

    private fun Canvas.calibration(time: Float) {
        val arc = time.guidePhase(3250, 650)
        val fade = 1f - time.guidePhase(4875, 400)
        if (arc == 0f || fade == 0f) return
        val amber = 0xffffce64.toInt()
        drawArc(-RADIUS, -RADIUS, RADIUS, RADIUS, -90f, 360f * arc, false, color(gold, fade, 4f))
        drawArc(-RADIUS, -RADIUS, RADIUS, RADIUS, -90f, 360f * arc, false, color(amber, fade, 2.4f))
        val span = RADIUS * time.guidePhase(3825, 400)
        if (span > 0) {
            line(Offset(-span, 0f), Offset(span, 0f), amber, 2f, fade)
            for (x in listOf(-span, span)) {
                drawCircle(x, 0f, 4f, color(gold, fade))
                drawCircle(x, 0f, 3f, color(amber, fade))
            }
        }
    }

    private fun Canvas.reticle(r: Float, alpha: Float, stroke: Float) {
        val green = 0xff54f5b0.toInt()
        for (i in 0..3) {
            rotate(90f)
            for (end in listOf(Offset(.5f * r, r), Offset(r, .5f * r))) {
                val corner = Offset(r, r)
                line(corner, end, 0xff004638.toInt(), stroke * 1.65f, alpha)
                line(corner, end, green, stroke, alpha)
            }
        }
        drawCircle(0f, 0f, stroke * 1.4f, color(rim, alpha))
        drawCircle(0f, 0f, stroke, color(green, alpha))
    }

    private fun Canvas.travel(initial: Offset, point: Offset, peak: Offset, time: Float) {
        val x = 81f
        val complete = time >= START + HALF
        val end = if (complete) peak else point
        val start = Offset(x, initial.y)
        val stop = Offset(x, end.y)
        line(start, initial - Offset(39f, 0f), blue, 2f, .65f, dashed = true)
        line(start, stop, blue, 4f)
        if (complete) line(stop, peak - Offset(39f, 0f), blue, 2f, .65f, dashed = true)
        for (y in listOf(start.y, stop.y)) line(Offset(x - 9f, y), Offset(x + 9f, y), blue, 4f)
        line(Offset(x, point.y), point - Offset(39f, 0f), blue, 2f, .65f, dashed = true)
        drawCircle(x, point.y, 8f, color(blue))
    }

    private fun Canvas.graph(time: Float, alpha: Float) {
        val left = 321f
        val baseline = 166f
        drawRoundRect(294f, 62f, 568f, 271f, 20f, 20f, color(blue, .07f * alpha))
        for (i in -1..1) {
            val y = baseline + i * 68f
            line(Offset(left, y), Offset(542f, y), ground, 2f, alpha * if (i == 0) .65f else .24f, i != 0)
        }
        line(Offset(left, 87f), Offset(left, 245f), ground, 2f, alpha * .65f)
        val progress = ((time - START) / (2 * HALF)).coerceIn(0f, 1f)
        val sample = SAMPLES * progress
        val last = sample.toInt()
        val x = left + 220f * progress
        val v = velocity[last] + (velocity[(last + 1).coerceAtMost(SAMPLES)] - velocity[last]) * (sample - last)
        val gain = if (pullUp == null) 760f else 600f
        val y = baseline - gain * v
        trace.rewind()
        trace.moveTo(left, baseline)
        for (i in 1..last) trace.lineTo(left + 220f * i / SAMPLES, baseline - gain * velocity[i])
        trace.lineTo(x, y)
        drawPath(trace, color(blue, alpha, 5f))
        trace.lineTo(x, baseline)
        trace.close()
        drawPath(trace, color(blue, .13f * alpha))
        drawCircle(x, y, 7f, color(blue, alpha))
    }
}
