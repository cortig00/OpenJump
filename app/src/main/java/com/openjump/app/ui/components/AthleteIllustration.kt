package com.openjump.app.ui.components

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.ui.geometry.Offset
import androidx.core.graphics.PathParser
import androidx.core.graphics.withSave
import com.openjump.app.settings.GuideAthleteModel
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal const val GUIDE_SKIN = 0xffefae81.toInt()
internal const val GUIDE_SHADE = 0xffba795b.toInt()
internal const val GUIDE_PANTS = 0xff435f87.toInt()
internal const val GUIDE_PANTS_BACK = 0xff324861.toInt()
internal const val GUIDE_HAIR = 0xff203446.toInt()
private const val INK = 0xff142828.toInt()
private const val RAD = (Math.PI / 180).toFloat()

internal fun Offset.along(length: Float, degrees: Float) =
    this + Offset(cos(degrees * RAD), sin(degrees * RAD)) * length

internal fun Offset.directionTo(other: Offset) = atan2(other.y - y, other.x - x) / RAD

// Intersection of two equal-length segments with their ends fixed at the hip/foot or shoulder/hand.
internal fun guideJoint(a: Offset, b: Offset, length: Float, bend: Float = -90f): Offset {
    val height = sqrt((length * length - (a - b).getDistanceSquared() / 4f).coerceAtLeast(0f))
    return ((a + b) / 2f).along(height, a.directionTo(b) + bend)
}

internal fun Float.guidePhase(start: Int, duration: Int): Float {
    val t = ((this - start) / duration).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/** Side view in a 600 × 330 viewport. The example angles are only poses, never a target or a reading. */
internal abstract class AthleteIllustration(protected val dark: Boolean, model: GuideAthleteModel) {
    protected val female = model == GuideAthleteModel.FEMALE
    protected val mint = if (dark) 0xff71eccc.toInt() else 0xff006b5a.toInt()
    protected val gold = if (dark) 0xffffd277.toInt() else 0xff935900.toInt()
    protected val ground = if (dark) 0xff8db6a9.toInt() else 0xff4a7068.toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val background = Paint().apply {
        shader = RadialGradient(
            288f, 165f, 365f,
            if (dark) 0xff204341.toInt() else 0xfff6fcf9.toInt(),
            if (dark) INK else 0xffdcece6.toInt(),
            Shader.TileMode.CLAMP,
        )
    }
    private val segment = Path()
    private val dash = DashPathEffect(floatArrayOf(5f, 6f), 0f)
    private val face = PathParser.createPathFromPathData(
        "M-16 -5 Q-16 -24 2 -23 Q17 -23 18 -5 L22 2 L18 3 Q18 18 11 18 L-1 16 L-12 9Z",
    )
    private val hair = PathParser.createPathFromPathData(
        if (female) "M-10 14 Q-27 4 -19 -15 Q-16 -29 4 -26 Q19 -23 18 -10 Q13 -11 9 -16 Q6 -8 -4 -4 L-5 5Z"
        else "M-11 13 Q-27 4 -19 -15 Q-16 -27 4 -27 L19 -28 Q24 -19 17 -14 L4 -10 L0 0 L-7 1Z",
    )
    private val foot = PathParser.createPathFromPathData(
        "M-8 -5 Q-16 7 -10 13 Q-7 15 0 14 Q9 11 18 13 L37 14 Q43 14 42 10 Q42 6 36 6 L28 5 Q15 3 6 -6 Z",
    )
    private val shoe = PathParser.createPathFromPathData("M-11 -7 L6 -9 Q10 -1 21 0 L36 3 Q43 3 42 13 L-13 13 Q-16 5 -11 -7Z")
    private val jersey = PathParser.createPathFromPathData(
        if (female) "M3 -22 Q38 -13 86 -23 Q132 -28 129 1 Q126 27 91 25 Q55 13 3 22Z"
        else "M4 -23 Q36 -18 83 -27 Q133 -29 130 1 Q129 21 111 25 Q40 17 2 23 Z",
    )
    private val stripe = PathParser.createPathFromPathData(
        if (female) "M6 9 Q58 4 116 11 Q107 23 90 25 Q56 13 3 22Z"
        else "M5 8 Q57 16 111 8 L120 21 Q75 20 4 22Z",
    )

    protected fun viewport(canvas: Canvas, width: Float, height: Float, draw: Canvas.() -> Unit) {
        canvas.withSave {
            scale(width / 600f, height / 330f)
            clipRect(0f, 0f, 600f, 330f)
            drawBackdrop()
            draw()
        }
    }

    protected fun Canvas.drawBackdrop() = drawRect(0f, 0f, 600f, 330f, background)

    protected fun Canvas.phone(time: Float, alpha: Float) {
        val steel = 0xff465e75.toInt()
        val rim = 0xff1a2c3c.toInt()
        val silver = 0xffb3c9d6.toInt()
        val joint = Offset(300f, 360f)
        for (i in -1..1) {
            val end = Offset(300f + i * 104f, 487f - i * i * 16f)
            line(joint, end, steel, 13f)
            line(joint, joint + (end - joint) * .55f, rim, 19f)
            drawCircle(end.x, end.y, 10f, color(ground))
        }
        drawRoundRect(253f, 320f, 347f, 367f, 14f, 14f, color(steel))
        drawRoundRect(-25f, -18f, 625f, 348f, 32f, 32f, color(rim))
        drawRoundRect(-24f, -17f, 624f, 347f, 32f, 32f, color(silver, .6f, 3f))
        drawRoundRect(380f, -23f, 454f, -17f, 3f, 3f, color(steel))
        val pulse = time.guidePhase(0, 500) - time.guidePhase(700, 500)
        drawCircle(300f, 351f, 5f, color(mint, alpha * pulse))
    }

    protected fun Canvas.recording(time: Float, alpha: Float) {
        at(Offset(300f, 165f), 0f) {
            for (i in 0..3) {
                val x = if (i % 2 == 0) -265f else 265f
                val y = if (i < 2) -134f else 134f
                line(Offset(x, y), Offset(x * .87f, y), ground, 5f, alpha)
                line(Offset(x, y), Offset(x, y * .75f), ground, 5f, alpha)
            }
        }
        val red = 0xffed554f.toInt()
        drawCircle(72f, 68f, 13f, color(red, alpha))
        val pulse = (time % 1000) / 1000
        drawCircle(72f, 68f, 15f + 14f * pulse, color(red, alpha * (1f - pulse), 4f))
    }

    protected fun color(value: Int, opacity: Float = 1f, width: Float = 0f, dashed: Boolean = false): Paint {
        paint.color = value
        paint.alpha = (opacity * 255).toInt()
        paint.style = if (width > 0) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth = width
        paint.pathEffect = if (dashed) dash else null
        return paint
    }

    protected fun Canvas.line(a: Offset, b: Offset, c: Int, width: Float, opacity: Float = 1f, dashed: Boolean = false) =
        drawLine(a.x, a.y, b.x, b.y, color(c, opacity, width, dashed))

    protected inline fun Canvas.at(origin: Offset, degrees: Float, block: Canvas.() -> Unit) = withSave {
        translate(origin.x, origin.y)
        rotate(degrees)
        block()
    }

    protected fun Canvas.limb(a: Offset, b: Offset, r: Float, end: Float, c: Int) = at(a, a.directionTo(b)) {
        val d = (b - a).getDistance()
        segment.rewind()
        segment.moveTo(0f, -r)
        segment.quadTo(d * .4f, -r - 1, d, -end)
        segment.arcTo(d - end, -end, d + end, end, -90f, 180f, false)
        segment.quadTo(d * .5f, r + 1, 0f, r)
        segment.arcTo(-r, -r, r, r, 90f, 180f, false)
        drawPath(segment, color(c))
    }

    protected fun Canvas.torso(hip: Offset, shoulder: Offset, head: Offset, tilt: Float) {
        headAndNeck(head, tilt)
        shirt(hip, shoulder)
    }

    protected fun Canvas.headAndNeck(head: Offset, tilt: Float) {
        at(head, tilt) {
            line(Offset(-3f, 4f), Offset(-3f, 27f), GUIDE_SHADE, if (female) 14f else 16f)
            if (female) {
                // In supine poses keep the bun clear of the mat.
                val x = if (tilt == -90f) -10f else -23f
                drawCircle(x, -21f, 12f, color(GUIDE_HAIR))
                if (dark) drawCircle(x, -21f, 12f, color(0xff81a5ad.toInt(), width = 1.4f))
                line(Offset(x - 2, -11f), Offset(x + 9, -25f), 0xff64d6bc.toInt(), 4f)
            }
            drawPath(face, color(GUIDE_SKIN))
            drawPath(hair, color(GUIDE_HAIR))
            if (dark) drawPath(hair, color(0xff71939f.toInt(), width = 1.4f))
            drawCircle(-4f, 2f, 4f, color(0xffe09971.toInt()))
            if (female) drawCircle(-4f, 5f, 1.7f, color(0xfffff2b0.toInt()))
            drawCircle(13f, -4f, 1.5f, color(0xff543a32.toInt()))
        }
    }

    protected fun Canvas.shirt(hip: Offset, shoulder: Offset) {
        at(hip, hip.directionTo(shoulder)) {
            scale((shoulder - hip).getDistance() / 111f, 1f)
            drawPath(jersey, color(0xff18a38a.toInt()))
            drawPath(stripe, color(0xff087568.toInt()))
            if (female) {
                line(Offset(12f, -15f), Offset(39f, -13f), 0xffa4f3d9.toInt(), 3f)
                line(Offset(5f, -20f), Offset(5f, 20f), 0xff243d5c.toInt(), 8f)
            } else {
                line(Offset(12f, -16f), Offset(42f, -17f), 0xff5ed8b2.toInt(), 3f)
                line(Offset(2f, -20f), Offset(2f, 21f), 0xff23465c.toInt(), 6f)
            }
        }
    }

    protected fun Canvas.leggings(hip: Offset, knee: Offset, ankle: Offset, back: Boolean = false) {
        val fabric = if (back) GUIDE_PANTS_BACK else GUIDE_PANTS
        limb(hip, knee, 20f, 10f, fabric)
        limb(knee, ankle, 10f, 6.6f, fabric)
        line(hip.along(7f, hip.directionTo(knee) - 55f), hip + (knee - hip) * .71f,
            if (back) 0xff4b6986.toInt() else 0xff7998b8.toInt(), 3f)
        at(ankle, ankle.directionTo(knee)) {
            line(Offset(11f, -6f), Offset(11f, 6f), if (back) 0xff539989.toInt() else 0xff70dabc.toInt(), 3f)
        }
    }

    protected fun Canvas.leg(hip: Offset, knee: Offset, ankle: Offset, tilt: Float, back: Boolean = false, bare: Boolean = false) {
        val skin = if (back) GUIDE_SHADE else GUIDE_SKIN
        if (female) {
            leggings(hip, knee, ankle, back)
        } else {
            limb(hip, knee, 17f, 11f, skin)
            limb(knee, ankle, 11f, 7f, skin)
            val thigh = knee - hip
            limb(hip, hip + thigh * .62f, 21f, 16f, if (back) GUIDE_PANTS_BACK else GUIDE_PANTS)
            line(hip.along(4f, hip.directionTo(knee) - 55), hip + thigh * .52f, 0xff6889ac.toInt(), 3f)
        }
        at(ankle, tilt) {
            if (bare) {
                drawPath(foot, color(skin))
                line(Offset(31f, 8f), Offset(33f, 8f), 0xffce885d.toInt(), 1.7f)
            } else {
                drawPath(shoe, color(if (back) 0xff829d9d.toInt() else 0xfff2f6ec.toInt()))
                if (!dark) drawPath(shoe, color(0xff3f6461.toInt(), width = 2f))
                line(Offset(-12f, 12f), Offset(41f, 12f), if (dark) 0xff92baa8.toInt() else ground, 3f)
                line(Offset(7f, 3f), Offset(14f, 2f), 0xff388478.toInt(), 3f)
            }
        }
    }

    protected fun Canvas.arm(shoulder: Offset, elbow: Offset, wrist: Offset, tilt: Float, back: Boolean = false) {
        val skin = if (back) GUIDE_SHADE else GUIDE_SKIN
        limb(shoulder, elbow, if (female) 9.5f else 11f, if (female) 7f else 8f, skin)
        limb(elbow, wrist, if (female) 7f else 8f, if (female) 4.5f else 5f, skin)
        limb(wrist, wrist.along(23f, tilt), 6f, 4f, skin)
        val sleeve = if (female) .23f else .34f
        val radius = if (female) 13f else 15f
        limb(shoulder, shoulder + (elbow - shoulder) * sleeve, radius, radius - 2f,
            if (back) 0xff13665c.toInt() else 0xff138574.toInt())
        at(shoulder, shoulder.directionTo(elbow)) {
            val x = if (female) 14f else 21f
            line(Offset(x, -11f), Offset(x, 11f), if (female) 0xff6cdebb.toInt() else 0xff40b8a0.toInt(), 3f)
        }
    }

    protected fun Canvas.arrowTip(tip: Offset, direction: Float, opacity: Float) = at(tip, direction) {
        segment.rewind()
        segment.moveTo(6f, 0f)
        segment.lineTo(-7f, 6f)
        segment.lineTo(-7f, -6f)
        drawPath(segment, color(mint, opacity))
    }

}
