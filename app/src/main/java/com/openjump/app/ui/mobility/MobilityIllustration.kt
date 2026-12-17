package com.openjump.app.ui.mobility

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.core.graphics.PathParser
import androidx.core.graphics.withSave
import com.openjump.app.angles.AngleMarker
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.ui.components.AthleteIllustration
import com.openjump.app.ui.components.GUIDE_HAIR
import com.openjump.app.ui.components.GUIDE_PANTS
import com.openjump.app.ui.components.GUIDE_PANTS_BACK
import com.openjump.app.ui.components.GUIDE_SHADE
import com.openjump.app.ui.components.GUIDE_SKIN
import com.openjump.app.ui.components.along
import com.openjump.app.ui.components.directionTo
import com.openjump.app.ui.components.guideJoint
import com.openjump.app.ui.components.guidePhase
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

private const val RAD = (Math.PI / 180).toFloat()

/** Coordenadas A/B/C exactas en el lienzo virtual 600×330 para la postura clave de un test. */
internal data class MobilityLandmarkCoords(
    val a: Offset,
    val b: Offset,
    val c: Offset,
    val autoAxisA: Boolean,
)

internal class MobilityIllustration(
    dark: Boolean = true,
    model: GuideAthleteModel = GuideAthleteModel.MALE,
) : AthleteIllustration(dark, model) {

    private val landmarkHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val landmarkFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val landmarkRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val landmarkTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val ankleGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val gaugeSector = Path()
    private val gaugeRect = RectF()
    private val frontFacePath = PathParser.createPathFromPathData(
        "M-17 -12 Q-15 -25 0 -25 Q16 -25 17 -12 L16 4 Q13 18 0 19 Q-13 18 -16 4 Z",
    )
    private val frontHairPath = PathParser.createPathFromPathData(
        if (female) "M-18 0 Q-25 -32 0 -28 Q25 -32 18 0 L13 -12 L6 -13 Q0 -8 -6 -13 L-13 -12 Z"
        else "M-18 0 Q-26 -34 3 -28 L19 -29 Q23 -23 18 -17 Q21 -10 17 0 L13 -12 L7 -15 Q0 -10 -13 -11 Z",
    )
    private val frontTorsoPath = PathParser.createPathFromPathData(
        if (female) "M178 155 L207 149 Q218 159 229 149 L258 155 Q268 169 253 197 L249 251 L252 280 H184 L187 251 L183 197 Q168 169 178 155 Z"
        else "M178 155 L207 149 Q218 159 229 149 L258 155 Q269 169 256 193 L250 251 L253 280 H183 L186 251 L180 193 Q167 169 178 155 Z",
    )
    private val frontSeamPath = PathParser.createPathFromPathData(
        "M250 176 Q235 241 242 279 H253 L250 251 L256 193 Z",
    )
    private val seatedShortsPath = PathParser.createPathFromPathData(
        "M265 165 Q300 159 335 165 L351 188 H249 Z",
    )
    private val slipperPath = PathParser.createPathFromPathData(
        "M-10 -5 Q-8 -14 0 -12 Q9 -13 10 -5 L13 9 Q14 17 0 17 Q-14 17 -13 9 Z",
    )
    private val bareFootPath = PathParser.createPathFromPathData(
        "M-13 1 Q-13 -8 -2 -9 L8 -10 Q23 -6 33 -6 L49 -5 Q57 -5 56 1 Q56 6 50 6 L34 7 Q20 5 7 11 Q-14 17 -13 1 Z",
    )

    fun draw(canvas: Canvas, test: MobilityTest, timeMs: Float, width: Float, height: Float) {
        viewport(canvas, width, height) {
            when (test) {
                MobilityTest.ANKLE_LUNGE -> wall(timeMs)
                MobilityTest.HIP_FLEXION -> supine(timeMs, hipTest = true)
                MobilityTest.SHOULDER_FLEXION -> supine(timeMs, hipTest = false)
                MobilityTest.KNEE_FLEXION -> kneeFlexion(timeMs)
                MobilityTest.KNEE_EXTENSION -> kneeExtension(timeMs, ake = false)
                MobilityTest.KNEE_AKE_90_90 -> kneeExtension(timeMs, ake = true)
                MobilityTest.SHOULDER_ABDUCTION -> shoulderAbduction(timeMs)
                MobilityTest.ELBOW_FLEXION -> elbow(timeMs, flexion = true)
                MobilityTest.ELBOW_EXTENSION -> elbow(timeMs, flexion = false)
                MobilityTest.HIP_INTERNAL_ROTATION -> hipRotationSeated(timeMs, internal = true)
                MobilityTest.HIP_EXTERNAL_ROTATION -> hipRotationSeated(timeMs, internal = false)
                MobilityTest.ANKLE_PLANTARFLEXION -> anklePlantarflexion(timeMs)
                MobilityTest.HIP_ABDUCTION -> hipAbductionSupine(timeMs)
                MobilityTest.SHOULDER_EXTERNAL_ROTATION -> shoulderRotationSupine(timeMs, internal = false)
                MobilityTest.SHOULDER_INTERNAL_ROTATION -> shoulderRotationSupine(timeMs, internal = true)
                MobilityTest.MODIFIED_THOMAS -> modifiedThomas(timeMs)
                MobilityTest.ELY_TEST -> elyTest(timeMs)
            }
        }
    }

    private fun Canvas.wall(t: Float) {
        val f = t.guidePhase(600, 2120)
        val zoom = t.guidePhase(2890, 1140)
        val mark = t.guidePhase(3740, 640)
        scale(1 + .91f * zoom, 1 + .91f * zoom)
        translate(-194 * zoom, -139 * zoom)
        drawRect(422f, 0f, 455f, 274f, color(0xff345953.toInt()))
        line(Offset(422f, 0f), Offset(422f, 274f), 0xff91b9ae.toInt(), 3f)
        line(Offset(79f, 275f), Offset(454f, 275f), 0xff668d84.toInt(), 3f)
        for (y in 12..273 step 17) {
            line(Offset(432f, y.toFloat()), Offset(445f, y - 10f), 0xff49736b.toInt(), 2f)
        }
        val ankle = Offset(351f, 260f)
        val knee = ankle.along(92f, -84 + 35 * f)
        val hip = knee.along(94f, -172 + 3 * f)
        val shoulder = hip.along(91f, -78 + 6 * f)
        val heel = 74 - 23 * f
        val far = Offset(154f, 275f).along(44f, heel + 196)
        val hand = Offset(415f, 104f)
        leg(hip, guideJoint(hip, far, 98f), far, heel, back = true, bare = true)
        leg(hip, knee, ankle, 0f, bare = true)
        torso(hip, shoulder, shoulder.along(34f, -75f), 12f)
        arm(shoulder, guideJoint(shoulder, hand, 65f, 90f), hand, -90f)
        val hint = 1 - t.guidePhase(800, 960)
        line(Offset(375f, 149f), Offset(404f, 149f), mint, 3f, hint)
        arrowTip(Offset(405f, 149f), 0f, hint)
        line(Offset(338f, 274f), Offset(354f, 274f), mint, 5f)
        drawCircle(421f, knee.y, 4f, color(mint, t.guidePhase(2380, 390)))
        // Tape endpoints are the big toe and the wall, not the heel or the ankle.
        line(Offset(393f, 293f), Offset(422f, 293f), gold, 2.4f, mark)
        for (x in listOf(393f, 422f)) {
            line(Offset(x, 275f), Offset(x, 299f), gold, 1.3f, mark)
            drawCircle(x, 293f, 2.4f, color(gold, mark))
        }
        for (i in 1..9) {
            val x = 393 + i * 2.9f
            line(Offset(x, 293f), Offset(x, if (i == 5) 287f else 290f), gold, 1f, mark)
        }
    }

    private fun Canvas.supine(t: Float, hipTest: Boolean) {
        val f = t.guidePhase(630, 2570)
        val hip = Offset(if (hipTest) 304f else 352f, 230f)
        val shoulder = hip - Offset(111f, 0f)
        val ankle = Offset(if (hipTest) 515f else 507f, 244f)
        line(Offset(50f, 267f), Offset(556f, 267f), 0xff355751.toInt(), 3f)
        line(Offset(if (hipTest) 111f else 63f, 261f), Offset(566f, 261f), 0xff6c9e90.toInt(), 7f)
        if (hipTest) {
            leg(hip, Offset(410f, 239f), ankle, -90f, back = true)
        } else {
            leg(hip, guideJoint(hip, ankle, 106f), ankle, 0f)
        }
        torso(hip, shoulder, shoulder + Offset(-44f, 5f), -90f)
        val degrees = if (hipTest) 38 + 73 * f else 4 + 156 * f
        val pivot = if (hipTest) hip else shoulder
        val end = pivot.along(if (hipTest) 107f else 87f, -degrees)
        if (hipTest) {
            arm(shoulder, Offset(258f, 243f), Offset(317f, 244f), 0f, back = true)
            leg(hip, end, end.along(105f, 47 - 34 * f), -5 - 66 * f)
        } else {
            arm(shoulder, end, end.along(76f, -degrees), -degrees)
        }
        val start = t.guidePhase(215, 460)
        val stable = Offset(if (hipTest) 280f else 273f, 256f)
        line(stable, stable + Offset(38f, 0f), mint, 5f, start)
        val hint = 1 - t.guidePhase(870, 920)
        val from = if (hipTest) -46f else -24f
        val to = if (hipTest) -99f else -138f
        at(pivot, 0f) {
            drawArc(-134f, -134f, 134f, 134f, from, to - from, false, color(mint, hint, 2.8f, true))
            arrowTip(Offset.Zero.along(134f, to), to - 90, hint)
            gauge(degrees, end - pivot, hipTest, .63f * start + .37f * t.guidePhase(3480, 660))
        }
    }

    private fun Canvas.gauge(degrees: Float, end: Offset, hipTest: Boolean, opacity: Float) {
        drawArc(-55f, -55f, 55f, 55f, 0f, -degrees, true, color(gold, opacity * .14f))
        drawArc(-55f, -55f, 55f, 55f, 0f, -degrees, false, color(gold, opacity, 2.6f))
        for (tick in 10 until (degrees - 2).toInt() step 10) {
            val angle = -tick.toFloat()
            line(Offset.Zero.along(55f, angle), Offset.Zero.along(if (tick % 30 == 0) 47f else 51f, angle), gold, 1.5f, opacity)
        }
        fun ray(point: Offset, dotted: Boolean = false) {
            line(Offset.Zero, point, if (dark) 0xff654c26.toInt() else 0xfffff1cb.toInt(), 6f, opacity)
            line(Offset.Zero, point, gold, 3.6f, opacity, dotted)
        }
        ray(Offset(88f, 0f), hipTest)
        if (hipTest) ray(Offset(-78f, 0f))
        ray(end)
        drawCircle(end.x, end.y, 4f, color(gold, opacity))
        drawCircle(0f, 0f, 8f, color(gold, opacity))
        drawCircle(0f, 0f, 4f, color(if (dark) 0xff142828.toInt() else 0xfff6fcf9.toInt(), opacity))
    }

    // -------------------------------------------------------------------------
    // 01–14 Prototypes ported to Canvas (lightweight, Male + Female)
    // -------------------------------------------------------------------------

    private fun Canvas.kneeFlexion(t: Float) {
        val u = t.guidePhase(630, 2570)
        val s = t.guidePhase(180, 450)
        val cue = 1f - t.guidePhase(940, 720)
        val hip = Offset(297f, 230f)
        val shoulder = Offset(186f, 230f)
        val thigh = 107f
        val shin = 105f
        val ankleY = 243.5f
        val flex = 132f * u
        val dy = ankleY - hip.y
        val dx = sqrt((thigh * thigh + shin * shin + 2f * thigh * shin * cos(flex * RAD) - dy * dy).coerceAtLeast(0f))
        val ankle = Offset(hip.x + dx, ankleY)
        val femur = hip.directionTo(ankle) - atan2(shin * sin(flex * RAD), thigh + shin * cos(flex * RAD)) / RAD
        val knee = hip.along(thigh, femur)
        val shoeAngle = min(0f, femur + flex - 90f + 16f * u)

        line(Offset(50f, 267f), Offset(556f, 267f), 0xff355751.toInt(), 3f)
        line(Offset(101f, 261f), Offset(566f, 261f), 0xff6c9e90.toInt(), 7f)
        leg(Offset(hip.x + 9f, hip.y), Offset(413f, 237f), Offset(517f, ankleY), -86f, back = true)
        torso(hip, shoulder, Offset(142f, 235f), -90f)
        arm(shoulder, Offset(251f, 243f), Offset(307f, 244f), 0f, back = true)
        leg(hip, knee, ankle, shoeAngle)
        line(Offset(273f, 256f), Offset(311f, 256f), mint, 5f, s)
        line(Offset(ankle.x - 10f, 258f), Offset(ankle.x + 10f, 258f), mint, 4.5f, s)
        line(Offset(495f, 184f), Offset(426f, 184f), mint, 2.9f, cue, dashed = true)
        arrowTip(Offset(424f, 184f), 180f, cue)

        protoGauge(
            base = hip,
            pivot = knee,
            end = ankle,
            start = femur,
            sweep = flex,
            r = 53f,
            t = t,
            alwaysShowExtension = true,
            extensionLength = 76f,
        )
    }

    private fun Canvas.kneeExtension(t: Float, ake: Boolean) {
        val u = t.guidePhase(630, 2570)
        val stillAlpha = t.guidePhase(180, 450)
        val cueAlpha = 1f - t.guidePhase(940, 720)
        val y = if (ake) 262f else 230f
        val hip = Offset(297f, y)
        val shoulder = Offset(186f, y)
        val thigh = 107f
        val shin = 105f
        val sweep = if (ake) 90f - 70f * u else 32f * (1f - u)
        val dy = if (ake) 0f else -6.5f
        val dx = sqrt((thigh * thigh + shin * shin + 2f * thigh * shin * cos(sweep * RAD) - dy * dy).coerceAtLeast(0f))
        val start = if (ake) -90f else atan2(dy, dx) / RAD - atan2(shin * sin(sweep * RAD), thigh + shin * cos(sweep * RAD)) / RAD
        val knee = hip.along(thigh, start)
        val ankle = knee.along(shin, start + sweep)

        val floor = y + 31f
        line(Offset(50f, floor + 6f), Offset(556f, floor + 6f), 0xff355751.toInt(), 3f)
        line(Offset(101f, floor), Offset(566f, floor), 0xff6c9e90.toInt(), 7f)
        leg(Offset(306f, y), Offset(413f, y + 7f), Offset(517f, y + 13.5f), -86f, back = true)
        if (ake) arm(Offset(191f, y - 3f), Offset(254f, y - 24f), Offset(301f, y - 58f), -42f, back = true)
        torso(hip, shoulder, Offset(142f, y + 5f), -90f)
        if (!ake) {
            arm(shoulder, Offset(251f, y + 13f), Offset(307f, y + 14f), 0f, back = true)
            line(Offset(487f, 247.5f), Offset(521f, 247.5f), 0xff5c838a.toInt(), 20f)
            drawCircle(519f, 247.5f, 10f, color(0xff95c9c4.toInt()))
            drawCircle(519f, 247.5f, 6f, color(0xff58858a.toInt()))
            drawCircle(519f, 247.5f, 3f, color(0xffb4dbd9.toInt()))
        }
        leg(hip, knee, ankle, start + sweep - (if (ake) 78f else 90f))
        line(Offset(273f, y + 26f), Offset(311f, y + 26f), mint, 5f, stillAlpha)
        if (ake) {
            arm(shoulder, Offset(248f, 241f), Offset(291f, 205f), -20f)
            line(Offset(265f, 155f), Offset(265f, 184f), mint, 3f, stillAlpha, dashed = true)
            line(Offset(265f, 184f), Offset(277f, 184f), mint, 3f, stillAlpha)
            hintArc(knee, 139f, -12f, -36f, cueAlpha)
        } else {
            line(Offset(490f, 237.5f), Offset(520f, 237.5f), mint, 4f, stillAlpha)
            line(Offset(401f, 124f), Offset(401f, 169f), mint, 2.9f, cueAlpha, dashed = true)
            arrowTip(Offset(401f, 176f), 90f, cueAlpha)
        }

        protoGauge(base = hip, pivot = knee, end = ankle, start = start, sweep = sweep, r = 55f, t = t)
    }

    private fun Canvas.shoulderAbduction(t: Float) {
        val u = t.guidePhase(630, 2570)
        val stillAlpha = t.guidePhase(180, 450)
        val cueAlpha = 1f - t.guidePhase(940, 720)
        val shoulder = Offset(258f, 169f)
        val sweep = -170f * u
        val start = 90f
        val d = start + sweep
        val elbow = shoulder.along(65f, d)
        val wrist = elbow.along(56f, d)

        frontFace()
        if (female) {
            leggings(Offset(200f, 284f), Offset(198f, 391f), Offset(198f, 493f))
            leggings(Offset(236f, 284f), Offset(238f, 391f), Offset(238f, 493f))
        } else {
            limb(Offset(200f, 284f), Offset(198f, 391f), 17f, 11f, GUIDE_SKIN)
            limb(Offset(236f, 284f), Offset(238f, 391f), 17f, 11f, GUIDE_SKIN)
        }
        drawRect(182f, 272f, 254f, 295f, color(GUIDE_PANTS))
        frontTorsoOnly()
        arm(Offset(178f, 169f), Offset(175f, 234f), Offset(174f, 290f), 90f, back = true)
        arm(shoulder, elbow, wrist, d)
        at(wrist, d) {
            limb(Offset(5f, 1f), Offset(13f, -7f), 3.5f, 2.5f, GUIDE_SKIN)
        }
        line(Offset(118f, 160f), Offset(118f, 280f), mint, 3f, stillAlpha, dashed = true)
        line(Offset(109f, 280f), Offset(127f, 280f), mint, 3f, stillAlpha)
        hintArc(shoulder, 162f, 36f, -56f, cueAlpha)

        protoGauge(base = null, pivot = shoulder, end = elbow, start = start, sweep = sweep, r = 51f, t = t)
    }

    private fun Canvas.elbow(t: Float, flexion: Boolean) {
        val u = t.guidePhase(630, 2570)
        val stillAlpha = t.guidePhase(180, 450)
        val cueAlpha = 1f - t.guidePhase(940, 720)
        val shoulder = Offset(242f, 85f)
        val hip = Offset(242f, 196f)
        val elbow = Offset(242f, 150f)
        val sweep = -(if (flexion) 142f * u else 104f * (1f - u))
        val d = 90f + sweep
        val wrist = elbow.along(56f, d)

        val seat = if (dark) 0xff568480.toInt() else 0xff749892.toInt()
        line(Offset(99f, 315f), Offset(497f, 315f), 0xff6c9e90.toInt(), 6f)
        line(Offset(75f, 321f), Offset(451f, 321f), 0xff355751.toInt(), 3f)
        line(Offset(206f, 220f), Offset(192f, 309f), seat, 8f)
        line(Offset(310f, 220f), Offset(322f, 309f), seat, 8f)
        line(Offset(187f, 222f), Offset(324f, 222f), seat, 12f)
        leg(Offset(246f, 196f), Offset(353f, 196f), Offset(361f, 298f), 0f, back = true)
        torso(hip, shoulder, Offset(246f, 41f), 0f)
        leg(hip, Offset(345f, 196f), Offset(343f, 298f), 0f)
        arm(shoulder, elbow, wrist, d)
        at(wrist, d) {
            limb(Offset(4f, 1f), Offset(12f, -7f), 3.5f, 2.5f, GUIDE_SKIN)
        }
        line(Offset(205f, 98f), Offset(205f, 143f), mint, 3f, stillAlpha, dashed = true)
        if (flexion) hintArc(elbow, 113f, 10f, -42f, cueAlpha)
        else hintArc(elbow, 113f, -26f, 40f, cueAlpha)

        protoGauge(base = shoulder, pivot = elbow, end = wrist, start = 90f, sweep = sweep, r = 46f, t = t)
    }

    private fun Canvas.hipRotationSeated(t: Float, internal: Boolean) {
        val u = t.guidePhase(630, 2570)
        val stillAlpha = t.guidePhase(180, 450)
        val cueAlpha = 1f - t.guidePhase(940, 720)
        val knee = Offset(338f, 177f)
        val sweep = (if (internal) -37f else 34f) * u
        val ankle = knee.along(96f, 90f + sweep)
        val c = if (dark) 0xff568480.toInt() else 0xff749892.toInt()

        line(Offset(122f, 310f), Offset(478f, 310f), 0xff6c9e90.toInt(), 6f)
        line(Offset(110f, 316f), Offset(422f, 316f), 0xff355751.toInt(), 3f)
        line(Offset(160f, 197f), Offset(151f, 304f), c, 9f)
        line(Offset(440f, 197f), Offset(449f, 304f), c, 9f)
        line(Offset(158f, 220f), Offset(442f, 220f), c, 6f)
        line(Offset(149f, 195f), Offset(451f, 195f), c, 13f)
        withSave {
            translate(82f, -82f)
            frontTorso()
            arm(Offset(178f, 169f), Offset(161f, 227f), Offset(151f, 267f), 155f, back = true)
            arm(Offset(258f, 169f), Offset(275f, 227f), Offset(285f, 267f), 25f)
        }
        drawPath(seatedShortsPath, color(GUIDE_PANTS))
        line(Offset(265f, 165f), Offset(335f, 165f), 0xff23465c.toInt(), 6f)
        seatedLeg(left = true, knee = Offset(254f, 177f), ankle = Offset(254f, 273f), tilt = 0f)
        seatedLeg(left = false, knee = knee, ankle = ankle, tilt = sweep)

        line(Offset(324f, 150f), Offset(352f, 150f), mint, 4f, stillAlpha)
        line(Offset(291f, 165f), Offset(309f, 165f), mint, 4f, stillAlpha)
        hintArc(knee, 129f, if (internal) 81f else 97f, if (internal) -29f else 22f, cueAlpha)

        protoGauge(base = null, pivot = knee, end = ankle, start = 90f, sweep = sweep, r = 49f, t = t)
    }

    private fun Canvas.anklePlantarflexion(t: Float) {
        val u = t.guidePhase(630, 2570)
        val stillAlpha = t.guidePhase(180, 450)
        val cueAlpha = 1f - t.guidePhase(940, 720)
        val ankle = Offset(430f, 199f)
        val knee = Offset(325f, 199f)
        val hip = Offset(218f, 193f)
        val shoulder = Offset(199f, 84f)
        val sweep = 46f * u
        val start = -90f
        val end = ankle.along(47f, start + sweep)

        bench(81f, 405f, 215f, 304f)
        arm(Offset(192f, 84f), Offset(172f, 148f), Offset(166f, 205f), 177f, back = true)
        torso(hip, shoulder, Offset(196f, 44f), -8f)
        bareLeg(Offset(212f, 193f), Offset(310f, 199f), Offset(408f, 199f), -90f, back = true)
        bareLeg(hip, knee, ankle, start + sweep, back = false)
        arm(shoulder, Offset(177f, 148f), Offset(179f, 205f), 177f)
        line(Offset(305f, 215f), Offset(345f, 215f), mint, 4f, stillAlpha)
        hintArc(ankle, 92f, -76f, 39f, cueAlpha)

        protoGauge(
            base = null,
            pivot = ankle,
            end = end,
            start = start,
            sweep = sweep,
            r = 66f,
            t = t,
            reference = knee,
        )
    }

    private fun Canvas.hipAbductionSupine(t: Float) {
        val u = t.guidePhase(630, 2570)
        val stillAlpha = t.guidePhase(180, 450)
        val cueAlpha = 1f - t.guidePhase(940, 720)
        val hip = Offset(297f, 159f)
        val other = Offset(297f, 117f)
        val sweep = 34f * u
        val knee = hip.along(107f, sweep)
        val ankle = knee.along(105f, sweep)

        drawRoundRect(51f, 25f, 549f, 311f, 19f, 19f, color(if (dark) 0xff254843.toInt() else 0xffd5eae1.toInt()))
        line(Offset(65f, 51f), Offset(65f, 291f), 0xff6c9e90.toInt(), 4f)
        withSave {
            translate(13f, 356f)
            rotate(-90f)
            frontTorso()
            arm(Offset(178f, 169f), Offset(175f, 234f), Offset(174f, 290f), 90f, back = true)
            arm(Offset(258f, 169f), Offset(261f, 234f), Offset(262f, 290f), 90f)
        }
        drawRect(286f, 104f, 307f, 172f, color(GUIDE_PANTS))
        supineTopLeg(other, Offset(404f, 117f), Offset(509f, 117f), -90f, back = true)
        supineTopLeg(hip, knee, ankle, sweep - 90f, back = false)

        line(Offset(280f, 109f), Offset(280f, 167f), mint, 3f, stillAlpha, dashed = true)
        line(Offset(271f, 109f), Offset(289f, 109f), mint, 3f, stillAlpha)
        line(Offset(271f, 167f), Offset(289f, 167f), mint, 3f, stillAlpha)
        hintArc(hip, 159f, 8f, 24f, cueAlpha)

        protoGauge(
            base = null,
            pivot = hip,
            end = knee,
            start = 0f,
            sweep = sweep,
            r = 70f,
            t = t,
            secondary = other,
        )
    }

    private fun Canvas.shoulderRotationSupine(t: Float, internal: Boolean) {
        val u = t.guidePhase(630, 2570)
        val stillAlpha = t.guidePhase(180, 450)
        val cueAlpha = 1f - t.guidePhase(940, 720)
        val elbow = Offset(371f, 203f)
        val start = -90f
        val sweep = (if (internal) 60f else -67f) * u
        val d = start + sweep
        val wrist = elbow.along(78f, d)

        // Top-down setup inset on the left
        drawRoundRect(28f, 55f, 195f, 275f, 19f, 19f, color(if (dark) 0xff294946.toInt() else 0xffd3eae2.toInt()))
        withSave {
            clipRect(28f, 55f, 195f, 275f)
            translate(28f, 55f)
            scale(167f / 235f, 220f / 310f)
            translate(-130f, -68f)
            frontTorso()
            arm(Offset(178f, 169f), Offset(168f, 234f), Offset(178f, 290f), 90f, back = true)
            if (female) {
                leggings(Offset(199f, 284f), Offset(199f, 391f), Offset(199f, 495f), back = true)
                leggings(Offset(237f, 284f), Offset(237f, 391f), Offset(237f, 495f), back = false)
            }
            drawRect(184f, 271f, 252f, 299f, color(GUIDE_PANTS))
            val topElbow = Offset(323f, 169f)
            val side = sin(sweep * RAD)
            val topWrist = Offset(323f, 169f + 56f * side)
            limb(Offset(258f, 169f), topElbow, 11f, 8f, GUIDE_SKIN)
            limb(Offset(258f, 169f), Offset(280f, 169f), if (female) 13f else 15f, if (female) 11f else 13f, 0xff138574.toInt())
            line(Offset(279f, 158f), Offset(279f, 180f), if (female) 0xff6cdebb.toInt() else 0xff40b8a0.toInt(), 3f)
            line(Offset(289f, 144f), Offset(312f, 144f), mint, 3f)
            line(Offset(312f, 144f), Offset(312f, 160f), mint, 3f)
            drawCircle(topElbow.x, topElbow.y, 11f, color(GUIDE_SHADE))
            limb(topElbow, topWrist, 8f, 6f, GUIDE_SKIN)
            limb(topWrist, Offset(323f, 169f + 79f * side), 7f, 5f, GUIDE_SKIN)
            drawCircle(topElbow.x, topElbow.y, 4f, color(mint))
        }

        // Side view
        line(Offset(226f, 251f), Offset(557f, 251f), 0xff355751.toInt(), 3f)
        line(Offset(245f, 244f), Offset(569f, 244f), 0xff6c9e90.toInt(), 7f)
        torso(Offset(490f, 215f), Offset(371f, 214f), Offset(310f, 218f), -90f)
        limb(Offset(490f, 215f), Offset(556f, 216f), 21f, 16f, GUIDE_PANTS)
        line(Offset(499f, 207f), Offset(550f, 213f), if (female) 0xff7998b8.toInt() else 0xff6889ac.toInt(), 3f)
        line(Offset(352f, 228f), Offset(386f, 228f), 0xff719e9c.toInt(), 23f)
        drawCircle(elbow.x, elbow.y, if (female) 16f else 19f, color(0xff138574.toInt()))
        drawCircle(elbow.x, elbow.y, 13f, color(GUIDE_SHADE))
        limb(elbow, wrist, 11f, 7f, GUIDE_SKIN)
        limb(wrist, wrist.along(29f, d), 8f, 5f, GUIDE_SKIN)
        at(wrist, d) {
            limb(Offset(6f, 0f), Offset(16f, -9f), 4f, 3f, GUIDE_SKIN)
        }
        line(Offset(353f, 241f), Offset(390f, 241f), mint, 4f, stillAlpha)
        hintArc(elbow, 132f, if (internal) -78f else -102f, if (internal) 40f else -46f, cueAlpha)

        protoGauge(base = null, pivot = elbow, end = wrist, start = start, sweep = sweep, r = 58f, t = t)
    }

    private fun Canvas.modifiedThomas(t: Float) {
        val u = t.guidePhase(630, 2570)
        val stillAlpha = t.guidePhase(180, 450)
        val cueAlpha = 1f - t.guidePhase(940, 720)
        val hip = Offset(286f, 164f)
        val sweep = -42f + 52f * u
        val knee = hip.along(107f, sweep)
        val ankle = knee.along(105f, 56f + 34f * (sweep + 42f) / 52f)

        bench(70f, 305f, 191f, 307f)
        leg(Offset(280f, 164f), Offset(212f, 82f), Offset(314f, 108f), -66f, back = true)
        torso(hip, Offset(175f, 164f), Offset(131f, 169f), -90f)
        arm(Offset(175f, 164f), Offset(154f, 102f), Offset(206f, 76f), -8f)
        leg(hip, knee, ankle, -1f)
        line(Offset(260f, 190f), Offset(298f, 190f), mint, 5f, stillAlpha)
        hintArc(hip, 151f, -43f, 32f, cueAlpha)

        protoGauge(base = null, pivot = hip, end = knee, start = 0f, sweep = sweep, r = 69f, guide = 118f, t = t)
    }

    private fun Canvas.elyTest(t: Float) {
        val u = t.guidePhase(630, 2570)
        val stillAlpha = t.guidePhase(180, 450)
        val cueAlpha = 1f - t.guidePhase(940, 720)
        val hip = Offset(277f, 213f)
        val knee = Offset(384f, 213f)
        val sweep = -127f * u
        val ankle = knee.along(105f, sweep)

        bench(60f, 461f, 239f, 303f)
        leg(Offset(284f, 214f), Offset(392f, 216f), Offset(497f, 217f), 91f, back = true)
        withSave {
            translate(0f, 426f)
            scale(1f, -1f)
            torso(hip, Offset(166f, 213f), Offset(122f, 211f), -90f)
        }
        arm(Offset(166f, 214f), Offset(231f, 227f), Offset(287f, 228f), 0f, back = true)
        leg(hip, knee, ankle, 90f + sweep)
        line(Offset(264f, 193f), Offset(264f, 253f), 0xff294e53.toInt(), 14f)
        line(Offset(264f, 193f), Offset(264f, 253f), 0xff659893.toInt(), 8f)
        line(Offset(258f, 218f), Offset(270f, 218f), 0xff375d60.toInt(), 7f)
        line(Offset(248f, 190f), Offset(280f, 190f), mint, 4f, stillAlpha)
        hintArc(knee, 141f, -12f, -56f, cueAlpha)

        protoGauge(base = hip, pivot = knee, end = ankle, start = 0f, sweep = sweep, r = 55f, t = t)
    }

    private fun Canvas.bench(x1: Float, x2: Float, y: Float, b: Float) {
        val c = if (dark) 0xff568480.toInt() else 0xff749892.toInt()
        line(Offset(x1 - 25f, b + 5f), Offset(x2 + 37f, b + 5f), 0xff6c9e90.toInt(), 4f)
        line(Offset(x1 + 25f, y + 8f), Offset(x1 + 25f, b), c, 9f)
        line(Offset(x2 - 25f, y + 8f), Offset(x2 - 25f, b), c, 9f)
        line(Offset(x1 + 25f, b - 35f), Offset(x2 - 25f, b - 35f), c, 6f)
        line(Offset(x1, y + 9f), Offset(x2, y + 9f), 0xff355751.toInt(), 18f)
        line(Offset(x1, y + 5f), Offset(x2, y + 5f), 0xff6c9e90.toInt(), 10f)
    }

    private fun Canvas.frontFace() {
        at(Offset(218f, 123f), 0f) {
            line(Offset(0f, 5f), Offset(0f, 38f), GUIDE_SHADE, if (female) 15f else 18f)
            if (female) {
                drawCircle(0f, -35f, 11f, color(GUIDE_HAIR))
                if (dark) drawCircle(0f, -35f, 11f, color(0xff81a5ad.toInt(), width = 1.3f))
                line(Offset(-8f, -29f), Offset(8f, -29f), 0xff64d6bc.toInt(), 3.6f)
            }
            drawCircle(-17f, 0f, 4f, color(GUIDE_SKIN))
            drawCircle(17f, 0f, 4f, color(GUIDE_SKIN))
            drawPath(frontFacePath, color(GUIDE_SKIN))
            drawPath(frontHairPath, color(GUIDE_HAIR))
            if (dark) drawPath(frontHairPath, color(0xff71939f.toInt(), width = 1.3f))
            line(Offset(-9f, -2f), Offset(-7f, -2f), 0xff543a32.toInt(), 1.8f)
            line(Offset(7f, -2f), Offset(9f, -2f), 0xff543a32.toInt(), 1.8f)
            line(Offset(-2f, 9f), Offset(2f, 9f), 0xffbb7659.toInt(), 1.5f)
        }
    }

    private fun Canvas.frontTorsoOnly() {
        drawPath(frontTorsoPath, color(0xff18a38a.toInt()))
        drawPath(frontSeamPath, color(0xff087568.toInt()))
        line(Offset(185f, 281f), Offset(251f, 281f), if (female) 0xff243d5c.toInt() else 0xff23465c.toInt(), if (female) 7f else 6f)
        line(Offset(191f, 236f), Offset(190f, 263f), if (female) 0xffa4f3d9.toInt() else 0xff5ed8b2.toInt(), 3f)
    }

    private fun Canvas.frontTorso() {
        frontFace()
        frontTorsoOnly()
    }

    private fun Canvas.slipper(ankle: Offset, d: Float, back: Boolean) {
        at(ankle, d) {
            drawPath(slipperPath, color(if (back) 0xff97b1af.toInt() else 0xfff2f6ec.toInt()))
            drawPath(slipperPath, color(if (dark) 0xff82a39f.toInt() else 0xff436863.toInt(), width = 1.7f))
            line(Offset(-5f, -2f), Offset(5f, -2f), 0xff398778.toInt(), 2.5f)
            line(Offset(-5f, 3f), Offset(5f, 3f), 0xff398778.toInt(), 2.5f)
            line(Offset(-10f, 13f), Offset(10f, 13f), if (back) 0xff587a7a.toInt() else 0xff53837d.toInt(), 3f)
        }
    }

    private fun Canvas.seatedLeg(left: Boolean, knee: Offset, ankle: Offset, tilt: Float) {
        val hip = Offset(if (left) 276f else 320f, 174f)
        val fabric = if (left) GUIDE_PANTS_BACK else GUIDE_PANTS
        val tone = if (left) GUIDE_SHADE else GUIDE_SKIN
        limb(hip, knee, 19f, 19f, fabric)
        val sx = if (left) -12f else 12f
        val ex = if (left) -16f else 16f
        line(Offset(knee.x + sx, 164f), Offset(knee.x + ex, 182f), if (left) 0xff54738a.toInt() else 0xff6889ac.toInt(), 3f)
        if (female) {
            limb(knee, ankle, 12f, 7f, fabric)
            drawCircle(knee.x, knee.y, 13f, color(fabric))
            line(Offset(knee.x + sx * .9f, knee.y + 10f), Offset(ankle.x + sx * .55f, ankle.y - 12f),
                if (left) 0xff4b6986.toInt() else 0xff7998b8.toInt(), 3f)
            at(ankle, tilt) {
                line(Offset(-7f, -12f), Offset(7f, -12f), if (left) 0xff539989.toInt() else 0xff70dabc.toInt(), 3f)
            }
        } else {
            limb(knee, ankle, 12f, 7f, tone)
            drawCircle(knee.x, knee.y, 13f, color(tone))
        }
        slipper(ankle, tilt, left)
    }

    private fun Canvas.bareLeg(hip: Offset, knee: Offset, ankle: Offset, tilt: Float, back: Boolean) {
        val tone = if (back) GUIDE_SHADE else GUIDE_SKIN
        if (female) {
            leggings(hip, knee, ankle, back)
        } else {
            limb(hip, knee, 17f, 11f, tone)
            limb(knee, ankle, 11f, 7f, tone)
            val thigh = knee - hip
            limb(hip, hip + thigh * .62f, 21f, 16f, if (back) GUIDE_PANTS_BACK else GUIDE_PANTS)
            line(hip.along(4f, hip.directionTo(knee) - 55f), hip + thigh * .52f, if (back) 0xff43627e.toInt() else 0xff6889ac.toInt(), 3f)
        }
        at(ankle, tilt) {
            drawPath(bareFootPath, color(tone))
            line(Offset(47f, -4f), Offset(47f, 0f), if (back) 0xff985f49.toInt() else 0xffd09570.toInt(), 1.8f)
        }
    }

    private fun Canvas.supineTopLeg(hip: Offset, knee: Offset, ankle: Offset, tilt: Float, back: Boolean) {
        val tone = if (back) GUIDE_SHADE else GUIDE_SKIN
        if (female) {
            leggings(hip, knee, ankle, back)
        } else {
            limb(hip, knee, 17f, 11f, tone)
            limb(knee, ankle, 11f, 7f, tone)
            val thigh = knee - hip
            limb(hip, hip + thigh * .62f, 21f, 16f, if (back) GUIDE_PANTS_BACK else GUIDE_PANTS)
            line(hip.along(4f, hip.directionTo(knee) - 55f), hip + thigh * .52f, if (back) 0xff43627e.toInt() else 0xff6889ac.toInt(), 3f)
        }
        slipper(ankle, tilt, back)
    }

    private fun Canvas.hintArc(center: Offset, r: Float, startDeg: Float, turnDeg: Float, opacity: Float) {
        if (opacity <= 0f) return
        val dir = sign(turnDeg)
        val arcSweep = turnDeg - dir * 6f
        drawArc(
            center.x - r, center.y - r, center.x + r, center.y + r,
            startDeg, arcSweep, false, color(mint, opacity, 2.9f, dashed = true),
        )
        arrowTip(center.along(r, startDeg + turnDeg), startDeg + turnDeg + dir * 90f, opacity)
    }

    private fun Canvas.protoGauge(
        base: Offset?,
        pivot: Offset,
        end: Offset,
        start: Float,
        sweep: Float,
        r: Float,
        t: Float,
        reference: Offset? = null,
        guide: Float? = null,
        secondary: Offset? = null,
        alwaysShowExtension: Boolean = false,
        extensionLength: Float = r + 15f,
    ) {
        val show = t.guidePhase(1380, 850)
        if (show <= 0f) return
        val full = t.guidePhase(3180, 760)
        val opacity = show * (.58f + .42f * full)
        val outline = if (dark) 0xff654c26.toInt() else 0xfffff1cb.toInt()
        val centre = if (dark) 0xff142828.toInt() else 0xfff6fcf9.toInt()

        fun ray(point: Offset, dashed: Boolean = false, alphaScale: Float = 1f) {
            val a = opacity * alphaScale
            if (a <= 0f) return
            line(pivot, point, outline, 6f, a, dashed)
            line(pivot, point, gold, 3.3f, a, dashed)
        }

        if (abs(sweep) > .1f) {
            gaugeRect.set(pivot.x - r, pivot.y - r, pivot.x + r, pivot.y + r)
            gaugeSector.rewind()
            gaugeSector.moveTo(pivot.x, pivot.y)
            gaugeSector.arcTo(gaugeRect, start, sweep, false)
            gaugeSector.close()
            drawPath(gaugeSector, color(gold, opacity * .14f))
            drawArc(gaugeRect, start, sweep, false, color(gold, opacity, 2.7f))

            val limit = (abs(sweep) - 3f).toInt()
            var n = 10
            while (n < limit) {
                val deg = start + n * sign(sweep)
                val inner = r - (if (n % 30 == 0) 8f else 4f)
                line(pivot.along(r, deg), pivot.along(inner, deg), gold, 1.5f, opacity)
                n += 10
            }

            if (base == null) {
                ray(pivot.along(guide ?: (r + 35f), start), dashed = true)
            } else {
                val extScale = if (alwaysShowExtension) 1f else (abs(sweep) / 10f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
                ray(pivot.along(extensionLength, start), dashed = true, alphaScale = extScale)
            }
        }

        if (base != null) ray(base)
        if (reference != null) {
            ray(reference)
            drawCircle(reference.x, reference.y, 5.5f, color(gold, opacity))
            drawCircle(reference.x, reference.y, 2.2f, color(centre, opacity))
        }
        if (secondary != null) {
            ray(secondary, dashed = true)
            drawCircle(secondary.x, secondary.y, 5.5f, color(gold, opacity))
            drawCircle(secondary.x, secondary.y, 2.2f, color(centre, opacity))
        }
        ray(end)

        fun pointDot(pt: Offset?, delay: Int, isCenter: Boolean) {
            if (pt == null) return
            val glow = t.guidePhase(delay, 230) * (1f - t.guidePhase(delay + 255, 420))
            if (glow > 0f) drawCircle(pt.x, pt.y, 14f, color(gold, opacity * .24f * glow))
            drawCircle(pt.x, pt.y, if (isCenter) 8f else 5.5f, color(gold, opacity))
            drawCircle(pt.x, pt.y, if (isCenter) 4f else 2.2f, color(centre, opacity))
        }
        pointDot(base, 3170, isCenter = false)
        pointDot(pivot, 3400, isCenter = true)
        pointDot(end, 3630, isCenter = false)
    }

    /**
     * Dibuja la postura clave de [test] en [width]×[height] resaltando con pulso animado el punto
     * [activeMarker] que el usuario debe marcar (o el eje automático A si `autoAxisA` es `true`).
     */
    fun drawLandmarkGuide(
        canvas: Canvas,
        test: MobilityTest,
        activeMarker: AngleMarker,
        pulsePhase: Float,
        width: Float,
        height: Float,
        density: Float,
        compact: Boolean,
    ) {
        val sampleTimeMs = if (test == MobilityTest.ANKLE_LUNGE) 2800f else 3900f
        draw(canvas, test, sampleTimeMs, width, height)
        if (width <= 1f || height <= 1f) return

        val coords = peakLandmarks(test)
        val sx = width / 600f
        val sy = height / 330f
        fun toView(pt: Offset): Offset = Offset(pt.x * sx, pt.y * sy)
        val va = toView(coords.a)
        val vb = toView(coords.b)
        val vc = toView(coords.c)

        if (test == MobilityTest.ANKLE_LUNGE) {
            ankleGuidePaint.color = gold
            ankleGuidePaint.alpha = 220
            ankleGuidePaint.strokeWidth = (if (compact) 2.2f else 3f) * density
            canvas.drawLine(vb.x, vb.y, va.x, va.y, ankleGuidePaint)
            canvas.drawLine(vb.x, vb.y, vc.x, vc.y, ankleGuidePaint)
        }

        val phase = pulsePhase.coerceIn(0f, 1f)
        val activeRadius = (if (compact) 10.5f else 13.5f) * density
        val inactiveRadius = (if (compact) 7.5f else 10.5f) * density
        val rimBg = if (dark) 0xFF0E1A18.toInt() else 0xFFFFFFFF.toInt()
        val activeTextColor = if (dark) 0xFF09221D.toInt() else 0xFFFFFFFF.toInt()
        val inactiveFill = if (dark) 0xD91A2A27.toInt() else 0xE6F2F8F5.toInt()
        val inactiveTextColor = if (dark) 0xFFE6F4EF.toInt() else 0xFF1A312D.toInt()

        fun drawAutoAxisDot(pt: Offset) {
            val r = (if (compact) 3.8f else 5f) * density
            landmarkFillPaint.color = inactiveFill
            landmarkFillPaint.alpha = 215
            canvas.drawCircle(pt.x, pt.y, r, landmarkFillPaint)
            landmarkRimPaint.color = gold
            landmarkRimPaint.alpha = 220
            landmarkRimPaint.strokeWidth = 1.6f * density
            canvas.drawCircle(pt.x, pt.y, r, landmarkRimPaint)
        }

        fun drawTag(marker: AngleMarker, pt: Offset, active: Boolean) {
            if (active) {
                val haloR = activeRadius * (1f + 0.85f * phase)
                landmarkHaloPaint.color = mint
                landmarkHaloPaint.alpha = (0.55f * (1f - phase) * 255f).toInt().coerceIn(0, 255)
                landmarkHaloPaint.strokeWidth = (if (compact) 2.2f else 2.8f) * density
                canvas.drawCircle(pt.x, pt.y, haloR, landmarkHaloPaint)

                landmarkFillPaint.color = mint
                landmarkFillPaint.alpha = 255
                canvas.drawCircle(pt.x, pt.y, activeRadius, landmarkFillPaint)

                landmarkRimPaint.color = rimBg
                landmarkRimPaint.alpha = 255
                landmarkRimPaint.strokeWidth = (if (compact) 1.6f else 2.2f) * density
                canvas.drawCircle(pt.x, pt.y, activeRadius, landmarkRimPaint)

                landmarkTextPaint.color = activeTextColor
                landmarkTextPaint.alpha = 255
                landmarkTextPaint.textSize = (if (compact) 10.5f else 13f) * density
            } else {
                landmarkFillPaint.color = inactiveFill
                landmarkFillPaint.alpha = 215
                canvas.drawCircle(pt.x, pt.y, inactiveRadius, landmarkFillPaint)

                landmarkRimPaint.color = if (dark) 0xFF8DB6A9.toInt() else 0xFF4A7068.toInt()
                landmarkRimPaint.alpha = 210
                landmarkRimPaint.strokeWidth = 1.4f * density
                canvas.drawCircle(pt.x, pt.y, inactiveRadius, landmarkRimPaint)

                landmarkTextPaint.color = inactiveTextColor
                landmarkTextPaint.alpha = 215
                landmarkTextPaint.textSize = (if (compact) 8.2f else 10.5f) * density
            }
            val fm = landmarkTextPaint.fontMetrics
            val baselineY = pt.y - (fm.ascent + fm.descent) / 2f
            canvas.drawText(marker.name, pt.x, baselineY, landmarkTextPaint)
        }

        val entries = listOf(
            AngleMarker.A to va,
            AngleMarker.B to vb,
            AngleMarker.C to vc,
        )
        // Dibujamos inactivos primero y el activo al final para que nunca quede tapado.
        for ((marker, pt) in entries) {
            if (marker == activeMarker) continue
            if (marker == AngleMarker.A && coords.autoAxisA) {
                drawAutoAxisDot(pt)
            } else {
                drawTag(marker, pt, active = false)
            }
        }
        val activePt = when (activeMarker) {
            AngleMarker.A -> va
            AngleMarker.B -> vb
            AngleMarker.C -> vc
        }
        drawTag(activeMarker, activePt, active = true)
    }

    companion object {
        /**
         * Coordenadas clave (A, B, C) en el espacio 600×330 para las 17 pruebas de movilidad,
         * alineadas con [AnglePlacementTemplate] y con los trazados de cada escena.
         */
        fun peakLandmarks(test: MobilityTest): MobilityLandmarkCoords = when (test) {
            MobilityTest.ANKLE_LUNGE -> {
                val ankle = Offset(351f, 260f)
                val fibula = ankle.along(82f, -49f)
                val fifthMeta = Offset(386f, 271f)
                MobilityLandmarkCoords(a = fifthMeta, b = ankle, c = fibula, autoAxisA = false)
            }

            MobilityTest.HIP_FLEXION -> {
                val shoulder = Offset(193f, 230f)
                val hip = Offset(304f, 230f)
                val knee = hip.along(107f, -111f)
                MobilityLandmarkCoords(a = shoulder, b = hip, c = knee, autoAxisA = false)
            }

            MobilityTest.SHOULDER_FLEXION -> {
                val hip = Offset(352f, 230f)
                val shoulder = Offset(241f, 230f)
                val elbow = shoulder.along(87f, -160f)
                MobilityLandmarkCoords(a = hip, b = shoulder, c = elbow, autoAxisA = false)
            }

            MobilityTest.KNEE_FLEXION -> {
                val hip = Offset(297f, 230f)
                val thigh = 107f
                val shin = 105f
                val ankleY = 243.5f
                val flex = 132f
                val dy = ankleY - hip.y
                val dx = sqrt((thigh * thigh + shin * shin + 2f * thigh * shin * cos(flex * RAD) - dy * dy).coerceAtLeast(0f))
                val ankle = Offset(hip.x + dx, ankleY)
                val femur = hip.directionTo(ankle) - atan2(shin * sin(flex * RAD), thigh + shin * cos(flex * RAD)) / RAD
                val knee = hip.along(thigh, femur)
                MobilityLandmarkCoords(a = hip, b = knee, c = ankle, autoAxisA = false)
            }

            MobilityTest.KNEE_EXTENSION -> {
                val hip = Offset(297f, 230f)
                val thigh = 107f
                val shin = 105f
                val dy = -6.5f
                val dx = sqrt(((thigh + shin) * (thigh + shin) - dy * dy).coerceAtLeast(0f))
                val start = atan2(dy, dx) / RAD
                val knee = hip.along(thigh, start)
                val ankle = knee.along(shin, start)
                MobilityLandmarkCoords(a = hip, b = knee, c = ankle, autoAxisA = false)
            }

            MobilityTest.KNEE_AKE_90_90 -> {
                val hip = Offset(297f, 262f)
                val knee = hip.along(107f, -90f)
                val ankle = knee.along(105f, -70f)
                MobilityLandmarkCoords(a = hip, b = knee, c = ankle, autoAxisA = false)
            }

            MobilityTest.SHOULDER_ABDUCTION -> {
                val shoulder = Offset(258f, 169f)
                val elbow = shoulder.along(65f, -80f)
                val verticalDown = shoulder.along(86f, 90f)
                MobilityLandmarkCoords(a = verticalDown, b = shoulder, c = elbow, autoAxisA = true)
            }

            MobilityTest.ELBOW_FLEXION -> {
                val shoulder = Offset(242f, 85f)
                val elbow = Offset(242f, 150f)
                val wrist = elbow.along(56f, -52f)
                MobilityLandmarkCoords(a = shoulder, b = elbow, c = wrist, autoAxisA = false)
            }

            MobilityTest.ELBOW_EXTENSION -> {
                val shoulder = Offset(242f, 85f)
                val elbow = Offset(242f, 150f)
                val wrist = elbow.along(56f, 90f)
                MobilityLandmarkCoords(a = shoulder, b = elbow, c = wrist, autoAxisA = false)
            }

            MobilityTest.HIP_INTERNAL_ROTATION -> {
                val knee = Offset(338f, 177f)
                val ankle = knee.along(96f, 53f)
                val verticalDown = knee.along(84f, 90f)
                MobilityLandmarkCoords(a = verticalDown, b = knee, c = ankle, autoAxisA = true)
            }

            MobilityTest.HIP_EXTERNAL_ROTATION -> {
                val knee = Offset(338f, 177f)
                val ankle = knee.along(96f, 124f)
                val verticalDown = knee.along(84f, 90f)
                MobilityLandmarkCoords(a = verticalDown, b = knee, c = ankle, autoAxisA = true)
            }

            MobilityTest.ANKLE_PLANTARFLEXION -> {
                val ankle = Offset(430f, 199f)
                val fifthMeta = ankle.along(47f, -44f)
                val kneeRef = Offset(325f, 199f)
                MobilityLandmarkCoords(a = fifthMeta, b = ankle, c = kneeRef, autoAxisA = false)
            }

            MobilityTest.HIP_ABDUCTION -> {
                val oppositeHip = Offset(297f, 117f)
                val hip = Offset(297f, 159f)
                val knee = hip.along(107f, 34f)
                MobilityLandmarkCoords(a = oppositeHip, b = hip, c = knee, autoAxisA = false)
            }

            MobilityTest.SHOULDER_EXTERNAL_ROTATION -> {
                val elbow = Offset(371f, 203f)
                val wrist = elbow.along(78f, -157f)
                val verticalUp = elbow.along(93f, -90f)
                MobilityLandmarkCoords(a = verticalUp, b = elbow, c = wrist, autoAxisA = true)
            }

            MobilityTest.SHOULDER_INTERNAL_ROTATION -> {
                val elbow = Offset(371f, 203f)
                val wrist = elbow.along(78f, -30f)
                val verticalUp = elbow.along(93f, -90f)
                MobilityLandmarkCoords(a = verticalUp, b = elbow, c = wrist, autoAxisA = true)
            }

            MobilityTest.MODIFIED_THOMAS -> {
                val hip = Offset(286f, 164f)
                val knee = hip.along(107f, 10f)
                val benchHoriz = hip.along(118f, 0f)
                MobilityLandmarkCoords(a = benchHoriz, b = hip, c = knee, autoAxisA = true)
            }

            MobilityTest.ELY_TEST -> {
                val hip = Offset(277f, 213f)
                val knee = Offset(384f, 213f)
                val ankle = knee.along(105f, -127f)
                MobilityLandmarkCoords(a = hip, b = knee, c = ankle, autoAxisA = false)
            }
        }
    }
}
