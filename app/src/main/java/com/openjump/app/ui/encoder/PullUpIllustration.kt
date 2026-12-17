package com.openjump.app.ui.encoder

import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.core.graphics.PathParser
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.ui.components.AthleteIllustration
import com.openjump.app.ui.components.guideJoint
import com.openjump.app.ui.components.guidePhase

/** Front view. Origin at the fixed bar, both scale marks and the buckle on the flat belt panel. */
internal class PullUpIllustration(dark: Boolean, model: GuideAthleteModel) : AthleteIllustration(dark, model) {
    private val skin = 0xffefae81.toInt()
    private val shade = 0xffba795b.toInt()
    private val ink = 0xff1a2c3c.toInt()
    private val metal = 0xffbfced9.toInt()
    private val steel = 0xff536c83.toInt()
    private val jade = 0xff18a38a.toInt()
    private val seam = 0xff087568.toInt()
    private val white = 0xfff2f6ec.toInt()
    private val jersey = PathParser.createPathFromPathData(
        "M-39 -110 Q-45 -96 -39 -74 L-30 -29 L-33 2 H33 L30 -29 L39 -74 Q45 -96 39 -110 " +
            "L13 -116 Q0 -99 -13 -116 Z",
    )
    private val hair = PathParser.createPathFromPathData(
        if (female) "M-19 -135 Q-26 -166 0 -162 Q26 -166 19 -135 L13 -149 Q5 -148 0 -153 Q-6 -148 -14 -149Z"
        else "M-19 -137 Q-25 -166 -4 -161 Q8 -160 19 -164 Q24 -155 18 -151 L19 -137 " +
            "L14 -149 Q-4 -145 -14 -150 Z",
    )

    fun buckle(lift: Float) = Offset(0f, 224f - 108f * lift)

    fun draw(canvas: Canvas, target: Offset, time: Float) = with(canvas) {
        at(target, 0f) {
            for (side in -1..1 step 2) {
                at(Offset.Zero, 0f) {
                    scale(side.toFloat(), 1f)
                    legAndShoe()
                    val shoulder = Offset(38f, -98f)
                    val wrist = Offset(83f, 14f - target.y)
                    val elbow = guideJoint(shoulder, wrist, 60.4f, bend = 90f)
                    arm(shoulder, elbow, wrist, -90f)
                }
            }
            headAndShirt()
            beltAndWeight()
            calibration(time)
        }
        // The chin clears the bar while the hands remain anchored to it.
        line(Offset(-144f, 0f), Offset(144f, 0f), ink, 13f)
        line(Offset(-144f, -2f), Offset(144f, -2f), steel, 8f)
        line(Offset(-144f, -4f), Offset(144f, -4f), metal, 2f)
        for (i in -1..1 step 2) {
            val x = i * 83f
            drawRoundRect(x - 10f, -10f, x + 10f, 5f, 5f, 5f, color(skin))
            for (finger in -1..1) {
                val dx = x + finger * 5f
                line(Offset(dx, -8f), Offset(dx, 0f), shade, 1.4f)
            }
            drawRoundRect(i * 140f - 4f, -9f, i * 140f + 4f, 9f, 2f, 2f, color(ground))
        }
    }

    private fun Canvas.legAndShoe() {
        val hip = Offset(18f, 17f)
        val knee = Offset(30f, 107f)
        val ankle = Offset(19f, 196f)
        if (female) {
            leggings(hip, knee, ankle)
        } else {
            limb(hip, knee, 17f, 11f, skin)
            limb(knee, ankle, 11f, 7f, skin)
            limb(hip, Offset(25f, 71f), 19f, 16f, 0xff435f87.toInt())
            line(Offset(31f, 24f), Offset(37f, 70f), 0xff7799ba.toInt(), 3f)
        }
        at(ankle, -12f) {
            drawRoundRect(-10f, -5f, 10f, 21f, 8f, 8f, color(white))
            drawRoundRect(-10f, -5f, 10f, 21f, 8f, 8f, color(steel, width = 2f))
            line(Offset(-6f, 5f), Offset(6f, 5f), seam, 3f)
        }
    }

    private fun Canvas.headAndShirt() {
        drawRoundRect(-32f, 0f, 32f, 39f, 9f, 9f, color(0xff435f87.toInt()))
        line(Offset(0f, -127f), Offset(0f, -105f), shade, 22f)
        drawPath(jersey, color(jade))
        for (side in -1..1 step 2) {
            line(Offset(33f * side, -83f), Offset(24f * side, -15f), seam, 6f)
            line(Offset(19f * side, -110f), Offset(35f * side, -105f), 0xff5ed8b2.toInt(), 3f)
            drawCircle(18f * side, -135f, 4f, color(skin))
        }
        drawRoundRect(-18f, -155f, 18f, -119f, 15f, 15f, color(skin))
        if (female) {
            drawCircle(0f, -168f, 12f, color(ink))
            if (dark) drawCircle(0f, -168f, 12f, color(steel, width = 1.5f))
            line(Offset(-9f, -162f), Offset(9f, -162f), 0xff64d6bc.toInt(), 4f)
        }
        drawPath(hair, color(ink))
        if (dark) drawPath(hair, color(steel, width = 1.5f))
        drawCircle(-7f, -137f, 1.8f, color(ink))
        drawCircle(7f, -137f, 1.8f, color(ink))
        line(Offset(-3f, -126f), Offset(3f, -126f), shade, 1.5f)
    }

    private fun Canvas.beltAndWeight() {
        drawRoundRect(-36f, -13f, 36f, 13f, 4f, 4f, color(ink))
        drawRoundRect(-33f, -10f, 33f, 10f, 3f, 3f, color(steel))
        for (side in -1..1 step 2) {
            val pin = Offset(25f * side, 0f)
            drawRoundRect(pin.x - 4f, -10f, pin.x + 4f, 10f, 1f, 1f, color(ink))
            drawCircle(pin.x, 0f, 2.8f, color(white))
            val anchor = Offset(pin.x, 12f)
            val hook = Offset(0f, 73f)
            line(anchor, hook, ink, 5f)
            line(anchor, hook, metal, 3f, dashed = true)
            drawCircle(anchor.x, anchor.y, 3f, color(metal, width = 2f))
        }
        drawRoundRect(-10f, -7.5f, 10f, 7.5f, 2f, 2f, color(metal))
        drawRoundRect(-8f, -5.5f, 8f, 5.5f, 1f, 1f, color(ink))
        drawCircle(0f, 0f, 3f, color(white))
        drawCircle(0f, 73f, 8f, color(ink, width = 5f))
        drawRoundRect(-15f, 78f, 15f, 112f, 8f, 8f, color(ink))
        drawRoundRect(-15f, 78f, 15f, 112f, 8f, 8f, color(steel, width = 2f))
        line(Offset(-8f, 86f), Offset(-8f, 103f), steel, 3f)
    }

    private fun Canvas.calibration(time: Float) {
        val first = time.guidePhase(3280, 250)
        val second = time.guidePhase(3920, 250)
        val alpha = 1f - time.guidePhase(4850, 400)
        if (first == 0f || alpha == 0f) return
        val amber = 0xffffce64.toInt()
        val left = Offset(-25f, 0f)
        val right = Offset(25f, 0f)
        val end = left + (right - left) * time.guidePhase(3600, 480)
        line(left, end, amber, 1.4f, alpha)
        fun mark(point: Offset, progress: Float) {
            if (progress == 0f) return
            drawCircle(point.x, 0f, 4f, color(ink, alpha * progress))
            drawCircle(point.x, 0f, 3.2f, color(amber, alpha * progress))
            drawCircle(point.x, 0f, 10f - 6f * progress, color(amber, alpha * (1f - progress), 1.2f))
        }
        mark(left, first)
        mark(right, second)
    }
}
