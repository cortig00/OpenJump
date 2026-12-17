package com.openjump.app.ui.angles

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.core.graphics.withSave
import com.openjump.app.R
import com.openjump.app.angles.AngleGeometry
import com.openjump.app.angles.AngleMeasurement
import com.openjump.app.angles.AnglePoint
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.ui.components.AthleteIllustration
import com.openjump.app.ui.components.GuidePlayer
import com.openjump.app.ui.components.along
import com.openjump.app.ui.components.currentGuideModel
import com.openjump.app.ui.components.directionTo
import com.openjump.app.ui.components.guidePhase
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.theme.OpenJumpTheme
import java.util.Locale

@Composable
internal fun AngleAnimationGuide() {
    val dark = OpenJumpTheme.isDark
    val model = currentGuideModel()
    val resolvedModel = model.resolve("angle-squat")
    val locale = currentAppLocale()
    val illustration = remember(dark, resolvedModel, locale) { AngleGuideIllustration(dark, resolvedModel, locale) }
    GuidePlayer(
        tagPrefix = "angle-guide",
        scene = "squat",
        durationMs = 12000f,
        description = stringResource(R.string.angle_intro_help_vertex),
    ) { time ->
        illustration.draw(drawContext.canvas.nativeCanvas, time, size.width, size.height)
    }
}

/** All screen views use the same pose. The visual model only changes the drawing around the joints. */
internal class AngleGuidePose(val depth: Float) {
    val ankle = Offset.Zero
    val knee = ankle.along(105f, -88f + 28.8f * depth)
    val hip = knee.along(107f, -92f - 89.5f * depth)
    val shoulder = hip.along(111f, -90f + 37.8f * depth)
    val head = shoulder.along(44f, -87f + 15f * depth)
    val armAngle = 85f - 87f * (depth * 1350f).guidePhase(0, 1000)
    val elbow = shoulder.along(65f, armAngle)
    val wrist = elbow.along(56f, armAngle - 5f)
}

internal class AngleGuideIllustration(
    dark: Boolean,
    model: GuideAthleteModel,
    private val locale: Locale,
) : AthleteIllustration(dark, model) {
    private val paper = if (dark) 0xff223c39.toInt() else 0xffffffff.toInt()
    private val outline = if (dark) 0xff122925.toInt() else 0xfffffdf5.toInt()
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        textSize = 23f
        color = if (dark) 0xff0c3229.toInt() else 0xffffffff.toInt()
    }
    private val thumbnails = Array(7) { i ->
        AngleGuidePose((3000f - kotlin.math.abs(3 - i) * 1000f).guidePhase(0, 3000))
    }
    private val plus = Offset(544f, 49f)
    private val save = Offset(544f, 111f)

    fun draw(canvas: Canvas, time: Float, width: Float, height: Float) = viewport(canvas, width, height) {
        if (time < 3880f) {
            recordingScene(time)
        } else {
            val progress = time.guidePhase(4130, 890)
            val zoom = time.guidePhase(4640, 850)
            val scale = .55f + .35f * zoom
            val ankle = Offset(288f + 3f * zoom, 256f - scale * 14f)
            val pose = AngleGuidePose((progress * 1000).guidePhase(0, 1000))
            floor(256f)
            athlete(pose, ankle, scale)
            filmstrip(time, progress)
            toolbar(time)
            if (time > 5600f) {
                val correction = Offset(-11f, 13f) * (1f - time.guidePhase(8180, 750))
                val knee = ankle + pose.knee * scale + correction
                val hip = ankle + pose.hip * scale
                measurement(time, hip, knee, ankle, gold, 5860, 6610, 7410, 1f)
                val drag = time.guidePhase(7960, 180) - time.guidePhase(8950, 200)
                if (drag > 0) drawCircle(knee.x, knee.y, 17f, color(gold, drag, 3f))
                if (time > 9500f) {
                    measurement(time, ankle + pose.shoulder * scale, hip, knee, mint, 9730, 10090, 10440, -1f)
                }
            }
        }
    }

    private fun Canvas.floor(y: Float) {
        line(Offset(52f, y + 6), Offset(528f, y + 6), ground, 2f)
        line(Offset(80f, y), Offset(557f, y), 0xff6c9e90.toInt(), 5f)
    }

    private fun Canvas.athlete(pose: AngleGuidePose, origin: Offset, factor: Float) = at(origin, 0f) {
        scale(factor, factor)
        with(pose) {
            at(Offset(11f, 0f), 0f) { leg(hip, knee, ankle, 0f, back = true) }
            at(Offset(7f, -3f), 0f) { arm(shoulder, elbow, wrist, armAngle - 5f, back = true) }
            torso(hip, shoulder, head, 4f + 12f * depth)
            leg(hip, knee, ankle, 0f)
            arm(shoulder, elbow, wrist, armAngle - 5f)
        }
    }

    private fun Canvas.recordingScene(time: Float) {
        val zoom = time.guidePhase(2460, 1420)
        val pose = AngleGuidePose(time.guidePhase(290, 1220) - time.guidePhase(1820, 1120))
        floor(277f)
        athlete(pose, Offset(162f, 268f), .63f)
        withSave {
            translate(437f - 137f * zoom, 137f + 28f * zoom)
            val factor = .29f + .71f * zoom
            scale(factor, factor)
            translate(-300f, -165f)
            phone(time, 1f - zoom)
            clipRect(0f, 0f, 600f, 330f)
            drawBackdrop()
            floor(256f)
            athlete(pose, Offset(288f, 248.3f), .55f)
            recording(time, 1f - time.guidePhase(3420, 460))
        }
    }

    private fun Canvas.filmstrip(time: Float, progress: Float) {
        drawRoundRect(23f, 268f, 577f, 324f, 22f, 22f, color(paper))
        for (i in thumbnails.indices) {
            val x = 120f + 60f * i
            drawRoundRect(x - 27f, 275f, x + 27f, 317f, 7f, 7f, color(ground, .14f))
            athlete(thumbnails[i], Offset(x, 313f), .091f)
        }
        val x = 120f + 180f * progress
        drawRoundRect(x - 28, 273f, x + 28, 319f, 8f, 8f, color(mint, width = 3f))
        line(Offset(x, 272f), Offset(x, 320f), mint, 2f)
        if (progress > 0f && progress < 1f) {
            line(Offset(48f, 287f), Offset(48f, 305f), mint, 5f)
            line(Offset(59f, 287f), Offset(59f, 305f), mint, 5f)
        } else {
            at(Offset(54f, 296f), 0f) { scale(1.5f, 1.5f); arrowTip(Offset.Zero, 0f, 1f) }
        }
        for (side in -1..1 step 2) {
            val tip = Offset(538f + side * 20, 296f)
            line(tip, tip + Offset(-10f * side, -9f), mint, 4f)
            line(tip, tip + Offset(-10f * side, 9f), mint, 4f)
        }
        val drag = time.guidePhase(3990, 160) - time.guidePhase(5030, 190)
        drawCircle(x, 296f, 12f, color(paper, drag))
        drawCircle(x, 296f, 12f, color(mint, drag, 2.5f))
        drawCircle(x, 296f, 5f, color(mint, drag))
    }

    private fun Canvas.toolbar(time: Float) {
        val adding = time in 5490f..7410f || time in 9360f..10440f
        at(plus, 0f) {
            drawCircle(0f, 0f, 24f, color(if (adding) mint else paper))
            val icon = if (adding) outline else mint
            line(Offset(-10f, 0f), Offset(10f, 0f), icon, 4f)
            line(Offset(0f, -10f), Offset(0f, 10f), icon, 4f)
        }
        at(save, 0f) {
            if (time < 11030f) {
                drawCircle(0f, 0f, 24f, color(paper))
                drawRoundRect(-11f, -11f, 11f, 11f, 3f, 3f, color(mint, if (time < 7410f) .35f else 1f))
                drawRect(-5f, -11f, 5f, -4f, color(paper))
                drawRect(-6f, 2f, 6f, 11f, color(paper))
            } else {
                drawCircle(0f, 0f, 24f, color(mint))
                line(Offset(-11f, 0f), Offset(-3f, 8f), outline, 4f)
                line(Offset(-3f, 8f), Offset(12f, -8f), outline, 4f)
            }
        }
        tap(plus, time, 5490, mint)
        tap(plus, time, 9360, mint)
        tap(save, time, 11030, mint)
    }

    private fun Canvas.tap(point: Offset, time: Float, start: Int, tint: Int) {
        if (time < start - 170 || time > start + 470) return
        val ripple = time.guidePhase(start, 470)
        val press = time.guidePhase(start - 170, 140) - time.guidePhase(start + 20, 125)
        drawCircle(point.x, point.y, 9 + 19 * ripple, color(tint, 1f - ripple, 2.6f))
        drawCircle(point.x, point.y, 12f, color(outline, press))
        drawCircle(point.x, point.y, 6f, color(tint, press))
    }

    private fun Canvas.measurement(
        time: Float, a: Offset, b: Offset, c: Offset, tint: Int,
        first: Int, vertex: Int, last: Int, side: Float,
    ) {
        fun link(from: Offset, to: Offset, start: Int) {
            if (time < start) return
            val end = from + (to - from) * time.guidePhase(start, 160)
            line(from, end, outline, 6f)
            line(from, end, tint, 3.4f)
        }
        fun marker(point: Offset, start: Int) {
            if (time >= start) {
                drawCircle(point.x, point.y, 8f, color(outline))
                drawCircle(point.x, point.y, 6f, color(tint))
                drawCircle(point.x, point.y, 2.5f, color(outline))
            }
            tap(point, time, start, tint)
        }
        link(a, b, vertex)
        // The two angles share the thigh. Keep both strokes readable.
        val shift = if (side < 0f) Offset(0f, -4f) else Offset.Zero
        link(b + shift, c + shift, last)
        if (time >= last + 100) {
            val start = b.directionTo(a)
            val sweep = (b.directionTo(c) - start + 540f) % 360f - 180f
            at(b, 0f) {
                drawArc(-35f, -35f, 35f, 35f, start, sweep, true, color(tint, .2f))
                drawArc(-35f, -35f, 35f, 35f, start, sweep, false, color(outline, width = 6f))
                drawArc(-35f, -35f, 35f, 35f, start, sweep, false, color(tint, width = 3f))
                line(Offset(0f, 0f), Offset(side * 50, -10f), tint, 2.5f)
                val x = side * 91
                drawRoundRect(x - 43, -30f, x + 43, 10f, 13f, 13f, color(tint))
                val measurement = AngleGeometry.measure(a.point(), b.point(), c.point())
                if (measurement is AngleMeasurement.Measured) {
                    drawText(formatAngleSavedDegrees(measurement.degrees, locale) + "°", x, -2f, label)
                }
            }
        }
        marker(a, first)
        marker(b, vertex)
        if (side > 0f) marker(c, last) else tap(c, time, last, tint)
    }

    private fun Offset.point() = AnglePoint(x.toDouble(), y.toDouble())
}
