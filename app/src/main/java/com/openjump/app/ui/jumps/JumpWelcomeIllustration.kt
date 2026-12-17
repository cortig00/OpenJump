package com.openjump.app.ui.jumps

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.core.graphics.withSave
import com.openjump.app.math.JumpMath
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.settings.UnitProfile
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.components.guidePhase
import java.util.Locale

/** CMJ welcome sequence. The animation clock is independent of the source video's timestamps. */
internal class JumpWelcomeIllustration(
    dark: Boolean,
    model: GuideAthleteModel,
    locale: Locale,
) : JumpIllustration(dark, ProtocolId.CMJ, model) {
    companion object {
        const val END_MS = 15_200f
        // demo_cmj_sample.mp4 at 60 fps: first airborne frame and first contact on return.
        private const val TAKEOFF_FRAME = 50
        private const val LANDING_FRAME = 79
        private const val TOE_OFF = CMJ_TAKEOFF_MS + (CMJ_CONTACT_MS - CMJ_TAKEOFF_MS) / 30f
        private const val FIRST_MARK = 6300
        private const val SECOND_MARK = 9950
        private const val FLOOR = 244f
        private const val SCALE = .49f
    }

    private val paper = if (dark) 0xff213d3b.toInt() else 0xfffafffd.toInt()
    private val ink = if (dark) 0xffedfff9.toInt() else 0xff132e2b.toInt()
    private val lens = Path().apply { addCircle(431f, 129f, 89f, Path.Direction.CW) }
    private val type = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val result = JumpMath.computeFlight(TAKEOFF_FRAME * 1_000_000L / 60, LANDING_FRAME * 1_000_000L / 60)
    private val metric = MeasurementFormatting.format(
        result.heightCm, MeasurementQuantity.SHORT_LENGTH_CM, UnitProfile.METRIC, locale, decimals = 1,
    )
    private val imperial = MeasurementFormatting.format(
        result.heightM, MeasurementQuantity.DISTANCE_M, UnitProfile.UNITED_STATES, locale, decimals = 2,
    )
    private val frames = floatArrayOf(1450f, 2020f, TOE_OFF, 2590f, CMJ_APEX_MS, 3210f, CMJ_CONTACT_MS, 3950f, 4480f)
    private val thumbnails = frames.map { cmjPose(it) }

    fun draw(canvas: Canvas, time: Float, width: Float, height: Float) = viewport(canvas, width, height) {
        val zoom = time.guidePhase(3400, 1300)
        if (zoom < 1f) {
            val pose = cmjPose(time)
            line(Offset(36f, 295f), Offset(555f, 295f), ground, 3f)
            athlete(pose, Offset(161f, 295f), .58f, time)
            withSave {
                translate(437f - 137f * zoom, 137f + 28f * zoom)
                val factor = .29f + .71f * zoom
                scale(factor, factor)
                translate(-300f, -165f)
                phone(time, 1f - zoom)
                clipRect(0f, 0f, 600f, 330f)
                drawBackdrop()
                scene(pose, time, 0f)
                recording(time, 1f - time.guidePhase(4100, 600))
            }
        } else {
            // Scrub backwards to takeoff, play through flight, then revisit the apex for the result.
            val scrub = time.guidePhase(4700, 1150)
            val flight = time.guidePhase(7310, 2100)
            val finish = time.guidePhase(11_140, 950)
            val source = 4700f + (TOE_OFF - 4700f) * scrub +
                (CMJ_CONTACT_MS - TOE_OFF) * flight + (CMJ_APEX_MS - CMJ_CONTACT_MS) * finish
            val pose = cmjPose(source)
            val split = time.guidePhase(4700, 810)
            scene(pose, source, split)
            val focus = split * (1f - finish)
            if (focus > 0f) {
                val accent = if (flight < .5f) mint else gold
                footDetail(pose, focus, accent, time)
            }
            filmstrip(time, source, finish)
            if (finish > 0f) heightCard(finish, pose)
        }
    }

    private fun Canvas.scene(pose: JumpPose, source: Float, split: Float) {
        line(Offset(55f, FLOOR), Offset(545f - 245f * split, FLOOR), ground, 3f)
        athlete(pose, Offset(300f - 136f * split, FLOOR), SCALE, source)
    }

    private fun Canvas.footDetail(pose: JumpPose, progress: Float, accent: Int, time: Float) {
        val toe = Offset(184f, FLOOR - pose.toeClearance * SCALE)
        line(toe, Offset(365f, 184f), ground, 2f, progress, dashed = true)
        withSave {
            translate(431f, 129f)
            scale(progress, progress)
            translate(-431f, -129f)
            withSave {
                clipPath(lens)
                drawColor(paper)
                translate(400f, 179f)
                scale(1.34f, 1.34f)
                line(Offset(-60f, 0f), Offset(95f, 0f), ground, 2f)
                leg(pose.hip, pose.knee, pose.ankle, pose.footPitch)
                val lift = pose.toeClearance
                if (lift > 0f) {
                    line(Offset(41f, 0f), Offset(41f, -lift), accent, 2.2f, dashed = true)
                }
                line(Offset(28f, 0f), Offset(54f, 0f), accent, 3.8f)
            }
            drawCircle(431f, 129f, 89f, color(accent, width = 4f))
            val up = accent == mint
            val tip = Offset(365f, if (up) 92f else 157f)
            val d = if (up) 1f else -1f
            line(tip, tip + Offset(0f, 32f * d), accent, 4f)
            for (side in -1..1 step 2) line(tip, tip + Offset(8f * side, 9f * d), accent, 4f)
            val pulse = time.guidePhase(if (up) FIRST_MARK else SECOND_MARK, 650)
            drawCircle(455f, 179f, 5f + pulse * 26f, color(accent, 1f - pulse, 3f))
        }
    }

    private fun Canvas.filmstrip(time: Float, source: Float, finish: Float) {
        val enter = time.guidePhase(4700, 450)
        withSave {
            translate(0f, (1f - enter) * 70f)
            drawRoundRect(22f, 263f, 578f, 325f, 16f, 16f, color(paper))
            for (i in frames.indices) {
                val x = 60f + 60f * i
                drawRoundRect(x - 27f, 272f, x + 27f, 318f, 6f, 6f, color(ground, .13f))
                athlete(thumbnails[i], Offset(x, 314f), .086f, frames[i])
            }
            val i = frames.indexOfLast { it <= source }.coerceIn(0, frames.lastIndex - 1)
            val fraction = ((source - frames[i]) / (frames[i + 1] - frames[i])).coerceIn(0f, 1f)
            val x = 60f + 60f * (i + fraction)
            val second = time.guidePhase(SECOND_MARK, 350)
            line(Offset(180f, 268f), Offset(420f, 268f), mint, 4f, second)
            val cursor = if (source < CMJ_APEX_MS) mint else gold
            drawRoundRect(x - 27f, 271f, x + 27f, 319f, 6f, 6f, color(cursor, 1f - finish, 3.5f))
            marker(180f, time, FIRST_MARK, mint)
            marker(420f, time, SECOND_MARK, gold)
        }
    }

    private fun Canvas.marker(x: Float, time: Float, start: Int, accent: Int) {
        val tap = time.guidePhase(start - 370, 340) - time.guidePhase(start, 260)
        drawCircle(x, 295f, 13f, color(paper, tap))
        drawCircle(x, 295f, 7f, color(accent, tap))
        val mark = time.guidePhase(start, 250)
        if (mark == 0f) return
        drawRoundRect(x - 27f, 271f, x + 27f, 319f, 6f, 6f, color(accent, mark, 4f))
        drawCircle(x, 268f, 13f * mark, color(accent))
        line(Offset(x - 6, 268f), Offset(x - 1, 273f), paper, 3f, mark)
        line(Offset(x - 1, 273f), Offset(x + 6, 264f), paper, 3f, mark)
    }

    private fun Canvas.heightCard(progress: Float, pose: JumpPose) {
        val low = Offset(244f, FLOOR)
        val high = low - Offset(0f, pose.toeClearance * SCALE)
        line(low, high, mint, 4f, progress)
        val cap = Offset(9f, 0f)
        line(low - cap, low + cap, mint, 4f, progress)
        line(high - cap, high + cap, mint, 4f, progress)
        line(high, high - Offset(54f, 0f), mint, 2f, progress, dashed = true)
        withSave {
            translate(0f, (1f - progress) * 15f)
            drawRoundRect(295f, 49f, 558f, 212f, 24f, 24f, color(paper, progress))
            drawRoundRect(295f, 49f, 558f, 212f, 24f, 24f, color(mint, .36f * progress, 2f))
            line(Offset(353f, 139f), Offset(500f, 139f), ground, 2f, progress * .45f)
            type.color = mint
            type.alpha = (255 * progress).toInt()
            type.textSize = 48f
            drawText(metric, 426f, 117f, type)
            type.color = ink
            type.alpha = (255 * progress).toInt()
            type.textSize = 35f
            drawText(imperial, 426f, 184f, type)
        }
    }
}
