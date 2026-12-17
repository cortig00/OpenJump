package com.openjump.app.ui.jumps

import androidx.compose.ui.geometry.Offset
import com.openjump.app.ui.components.along
import com.openjump.app.ui.components.guideJoint
import com.openjump.app.ui.components.guidePhase
import kotlin.math.PI
import kotlin.math.sin

// Slowed illustrations in drawing units. These are independent of frame selection and scoring.
internal const val CMJ_START_MS = 540f
internal const val CMJ_TAKEOFF_MS = 2280f
internal const val CMJ_APEX_MS = 2900f
internal const val CMJ_CONTACT_MS = 3520f
internal const val DROP_CONTACT_MS = 2240f
internal const val REBOUND_MS = 2730f
internal const val DROP_LANDING_MS = 3850f
internal const val BOX_HEIGHT = 102f
internal const val DROP_X = 142f
internal const val LONG_JUMP_MS = 2080f
internal const val LONG_LANDING_MS = 3650f
internal const val LONG_DISTANCE = 655f

internal data class GuideLeg(
    val hip: Offset,
    val ankle: Offset,
    val footPitch: Float,
    val knee: Offset = guideJoint(hip, ankle, 94f),
)

internal data class JumpPose(
    val hip: Offset,
    val ankle: Offset,
    val toeClearance: Float,
    val footPitch: Float,
    val lean: Float,
    val farLeg: GuideLeg? = null,
) {
    val knee = guideJoint(hip, ankle, 94f)
    val shoulder = hip.along(111f, -90 + lean)
}

private fun Float.ramp(start: Float, end: Float) = ((this - start) / (end - start)).coerceIn(0f, 1f)
private fun parabola(fraction: Float) = 4f * fraction * (1f - fraction)
private fun mix(a: Offset, b: Offset, t: Float) = a + (b - a) * t

// Keep the appropriate end of the sole planted as the ankle rotates.
private fun ankleAt(x: Float, lift: Float, pitch: Float): Offset {
    val pivot = if (pitch < 0f) -12f else 41f
    return Offset(x + pivot, -lift) - Offset.Zero.along(pivot, pitch) - Offset.Zero.along(13.5f, pitch + 90)
}

private fun verticalPose(bend: Float, pitch: Float, lift: Float, x: Float = 0f): JumpPose {
    val ankle = ankleAt(x, lift, pitch)
    return JumpPose(ankle + Offset(-5 - 42 * bend, -187 + 68 * bend), ankle, lift, pitch, 2 + 35 * bend)
}

private fun absorption(t: Float): Float {
    val remaining = 1 - t.ramp(0f, 690f)
    return .77f * (1 - remaining * remaining) * (1 - t.guidePhase(690, 1150))
}

internal fun cmjPose(time: Float, squatStart: Boolean = false, unilateral: Boolean = false): JumpPose {
    val flight = time.ramp(CMJ_TAKEOFF_MS, CMJ_CONTACT_MS)
    val rise = time.ramp(1550f, CMJ_TAKEOFF_MS)
    // The squat jump starts already loaded. No dipping or rocking during the hold.
    val descent = if (squatStart) 1f else time.guidePhase(CMJ_START_MS.toInt(), 1010)
    val bend = descent * (1 - rise * rise) + absorption(time - CMJ_CONTACT_MS)
    val pitch = 26f * time.guidePhase(2050, 230) * (1 - time.guidePhase(3520, 215))
    val pose = verticalPose(bend, pitch, parabola(flight) * if (unilateral) 54f else 72f)
    if (!unilateral) return pose
    // Fold the free leg behind the athlete. Its foot remains clear even at maximum flexion.
    val freeKnee = pose.hip.along(94f, 99f)
    val freeFoot = freeKnee.along(94f, 193f)
    return pose.copy(farLeg = GuideLeg(pose.hip, freeFoot, 56f, freeKnee))
}

internal fun swingAngle(t: Float, horizontal: Boolean): Float = if (horizontal) {
    86 + 68 * t.guidePhase(370, 990) - 198 * t.guidePhase(1370, 850) +
        76 * t.guidePhase(2290, 1150) - 31 * t.guidePhase(3440, 680) + 85 * t.guidePhase(4210, 1280)
} else {
    86 + 68 * t.guidePhase(420, 1080) - 223 * t.guidePhase(1510, 890) +
        161 * t.guidePhase(2660, 1500) - 6 * t.guidePhase(4160, 1080)
}

internal fun dropJumpPose(t: Float): JumpPose {
    if (t < DROP_CONTACT_MS) {
        val step = t.guidePhase(490, 1060)
        val fall = t.ramp(1550f, DROP_CONTACT_MS)
        val down = fall * fall
        val catchUp = t.guidePhase(1550, 690)
        val contactPose = verticalPose(0f, 26f, 0f, DROP_X)
        // The lead foot clears the box while the other foot still supports the athlete.
        // The pelvis moves forward and down throughout the step, never up off the box.
        val hip = mix(Offset(-5 + 77 * step, -BOX_HEIGHT - 200.5f + 20 * step), contactPose.hip, down)
        val reach = t.guidePhase(490, 970)
        val pitch = 26f * step
        val lift = BOX_HEIGHT * (1 - down) + 16 * parabola(reach) + 9 * step * (1 - down)
        val ankle = ankleAt(12 + (DROP_X - 12) * reach, lift, pitch)
        val trailingPitch = 26f * t.guidePhase(1200, 350)
        val trailingLift = BOX_HEIGHT * (1 - down) + 25 * parabola(catchUp)
        val trailingAnkle = ankleAt((DROP_X + 14) * catchUp, trailingLift, trailingPitch)
        val trailingHip = hip + Offset(14 * catchUp, 0f)
        return JumpPose(
            hip, ankle, lift, pitch, 2 + 10 * step * (1 - catchUp),
            GuideLeg(trailingHip, trailingAnkle, trailingPitch),
        )
    }
    val contact = t.ramp(DROP_CONTACT_MS, REBOUND_MS)
    val flex = parabola(contact)
    val flight = t.ramp(REBOUND_MS, DROP_LANDING_MS)
    val pitch = (26 - 23 * flex) * (1 - t.guidePhase(3850, 220))
    return verticalPose(.42f * flex + absorption(t - DROP_LANDING_MS), pitch, 66 * parabola(flight), DROP_X)
}

internal fun horizontalPose(t: Float): JumpPose {
    val load = t.guidePhase(350, 1050)
    val push = t.guidePhase(1400, 680)
    val flight = t.ramp(LONG_JUMP_MS, LONG_LANDING_MS)
    val reach = t.guidePhase(2080, 1570)
    val absorb = t.guidePhase(3650, 540)
    val stand = t.guidePhase(4190, 1340)
    val pitch = 32 * t.guidePhase(1800, 280) - 42 * reach + 10 * t.guidePhase(3650, 200)
    val lift = parabola(flight) * 70
    val takeoff = ankleAt(0f, 0f, 32f) + Offset(67f, -174f)
    val landing = ankleAt(LONG_DISTANCE, 0f, -10f) + Offset(-96f, -146f)
    val ankle: Offset
    val hip: Offset
    if (t < LONG_JUMP_MS) {
        ankle = ankleAt(0f, 0f, pitch)
        hip = ankle + Offset(-5 - 42 * load + 114 * push, -187 + 68 * load - 55 * push)
    } else if (t < LONG_LANDING_MS) {
        // The body travels forward while the feet sweep from behind it to a two-heel landing.
        hip = mix(takeoff, landing, flight) - Offset(0f, lift)
        ankle = hip - mix(Offset(67f, -174f), Offset(-96f, -146f), reach)
    } else {
        ankle = ankleAt(LONG_DISTANCE, 0f, pitch)
        hip = ankle + Offset(-96 + 37 * absorb + 54 * stand, -146 + 38 * absorb - 79 * stand)
    }
    val lean = 2 + 38 * load - 12 * push + 5 * reach + 11 * absorb - 42 * stand
    return JumpPose(hip, ankle, lift, pitch, lean)
}

internal fun repeatedPose(t: Float): JumpPose {
    val active = (t - 500f).coerceIn(0f, 5000f)
    val cycle = active % 500f
    val flex = if (active > 0 && active < 5000) sin(PI * (cycle / 150f).coerceAtMost(1f)).toFloat() else 0f
    val pitch = 20 * t.guidePhase(270, 230) * (1 - t.guidePhase(5500, 260)) - 16 * flex
    return verticalPose(.29f * flex, pitch, 42 * parabola(cycle.ramp(150f, 500f)))
}
