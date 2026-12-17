package com.openjump.app.ui.jumps

import android.graphics.Canvas
import android.graphics.Path
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.core.graphics.withSave
import com.openjump.app.R
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.settings.GuideAthleteModel
import com.openjump.app.ui.components.AthleteIllustration
import com.openjump.app.ui.components.GuideMarker
import com.openjump.app.ui.components.GuidePlayer
import com.openjump.app.ui.components.currentGuideModel
import com.openjump.app.ui.components.along
import com.openjump.app.ui.components.guideJoint
import com.openjump.app.ui.components.guidePhase
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.Spacing

internal object JumpGuidePalette {
    fun startColor(dark: Boolean): Color = if (dark) Color(0xFF7CC8FF) else Color(0xFF0B5D8C)
    fun takeoffColor(dark: Boolean): Color = if (dark) Color(0xFF71ECCC) else Color(0xFF006B5A)
    fun landingColor(dark: Boolean): Color = if (dark) Color(0xFFFFD277) else Color(0xFF935900)
}

@Composable
internal fun JumpAnimationGuide(
    protocol: ProtocolId,
    selectedSide: MeasurementSide?,
    description: String,
    markMovementStart: Boolean = false,
) {
    val dark = OpenJumpTheme.isDark
    val tag = protocol.storageKey.lowercase() + "-guide"
    // This preview never changes the side of a recorded attempt.
    var side by rememberSaveable(selectedSide) { mutableStateOf(selectedSide ?: MeasurementSide.LEFT) }
    val markers = jumpGuideMarkers(protocol, dark, markMovementStart)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (protocol == ProtocolId.ASYMMETRY || protocol == ProtocolId.UNILATERAL) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                MeasurementSide.entries.forEach { leg ->
                    val label = stringResource(
                        if (leg == MeasurementSide.LEFT) R.string.protocol_side_left else R.string.protocol_side_right,
                    )
                    if (protocol == ProtocolId.UNILATERAL) {
                        FilterChip(
                            selected = leg == side,
                            onClick = { side = leg },
                            label = { Text(label) },
                            modifier = Modifier.testTag("unilateral-preview-${leg.storageKey}"),
                        )
                    } else {
                        Text(label, Modifier.weight(1f), textAlign = TextAlign.Center)
                    }
                }
            }
        }
        key(protocol, side, markMovementStart) {
            val model = currentGuideModel()
            val resolvedModel = model.resolve(protocol.storageKey)
            val illustration = remember(dark, protocol, side, markMovementStart, resolvedModel) {
                JumpGuideIllustration(dark, protocol, side, markMovementStart, resolvedModel)
            }
            GuidePlayer(
                tagPrefix = tag,
                scene = protocol.storageKey,
                reducedMotionFrameMs = when (protocol) {
                    ProtocolId.SJ -> 900f
                    ProtocolId.DROP_JUMP -> DROP_CONTACT_MS
                    ProtocolId.HORIZONTAL -> 4800f
                    ProtocolId.REPEATED_10_5 -> 2825f
                    else -> CMJ_APEX_MS
                },
                description = description,
                markers = markers,
            ) { time ->
                illustration.draw(drawContext.canvas.nativeCanvas, time, size.width, size.height)
            }
        }
    }
}

@Composable
private fun jumpGuideMarkers(
    protocol: ProtocolId,
    dark: Boolean,
    markMovementStart: Boolean,
): List<GuideMarker> = when (protocol) {
    ProtocolId.CMJ,
    ProtocolId.ABALAKOV,
    ProtocolId.UNILATERAL,
    ProtocolId.ASYMMETRY -> verticalJumpMarkers(dark, includeStart = markMovementStart)
    ProtocolId.SJ -> verticalJumpMarkers(dark, includeStart = false)
    ProtocolId.DROP_JUMP -> dropJumpMarkers(dark)
    ProtocolId.HORIZONTAL -> horizontalJumpMarkers(dark)
    ProtocolId.REPEATED_10_5 -> emptyList()
}

@Composable
private fun verticalJumpMarkers(dark: Boolean, includeStart: Boolean): List<GuideMarker> = buildList {
    if (includeStart) {
        val startTitle = stringResource(R.string.event_movement_start)
        add(
            GuideMarker(
                id = "start",
                timeMs = CMJ_START_MS,
                shortLabel = stringResource(R.string.event_short_movement_start),
                calloutLabel = stringResource(R.string.selector_mark_event, startTitle),
                hint = stringResource(R.string.selector_hint_movement_start),
                accent = JumpGuidePalette.startColor(dark),
                windowStartMs = 460f,
                windowEndMs = 1150f,
            ),
        )
    }
    val takeoffTitle = stringResource(R.string.event_takeoff)
    add(
        GuideMarker(
            id = "takeoff",
            timeMs = CMJ_TAKEOFF_MS,
            shortLabel = takeoffTitle,
            calloutLabel = stringResource(R.string.selector_mark_event, takeoffTitle),
            hint = stringResource(R.string.selector_hint_takeoff),
            accent = JumpGuidePalette.takeoffColor(dark),
            windowStartMs = 2160f,
            windowEndMs = 2820f,
        ),
    )
    val landingTitle = stringResource(R.string.event_landing)
    add(
        GuideMarker(
            id = "landing",
            timeMs = CMJ_CONTACT_MS,
            shortLabel = landingTitle,
            calloutLabel = stringResource(R.string.selector_mark_event, landingTitle),
            hint = stringResource(R.string.selector_hint_landing),
            accent = JumpGuidePalette.landingColor(dark),
            windowStartMs = 3420f,
            windowEndMs = 4200f,
        ),
    )
}

@Composable
private fun dropJumpMarkers(dark: Boolean): List<GuideMarker> {
    val initialTitle = stringResource(R.string.event_initial_contact)
    val takeoffTitle = stringResource(R.string.event_takeoff)
    val landingTitle = stringResource(R.string.event_landing)
    return listOf(
        GuideMarker(
            id = "initial_contact",
            timeMs = DROP_CONTACT_MS,
            shortLabel = initialTitle,
            calloutLabel = stringResource(R.string.selector_mark_event, initialTitle),
            hint = stringResource(R.string.selector_hint_initial_contact),
            accent = JumpGuidePalette.startColor(dark),
            windowStartMs = 2100f,
            windowEndMs = 2670f,
        ),
        GuideMarker(
            id = "takeoff",
            timeMs = REBOUND_MS,
            shortLabel = takeoffTitle,
            calloutLabel = stringResource(R.string.selector_mark_event, takeoffTitle),
            hint = stringResource(R.string.selector_hint_takeoff),
            accent = JumpGuidePalette.takeoffColor(dark),
            windowStartMs = 2680f,
            windowEndMs = 3320f,
        ),
        GuideMarker(
            id = "landing",
            timeMs = DROP_LANDING_MS,
            shortLabel = landingTitle,
            calloutLabel = stringResource(R.string.selector_mark_event, landingTitle),
            hint = stringResource(R.string.selector_hint_landing),
            accent = JumpGuidePalette.landingColor(dark),
            windowStartMs = 3740f,
            windowEndMs = 4500f,
        ),
    )
}

@Composable
private fun horizontalJumpMarkers(dark: Boolean): List<GuideMarker> {
    val takeoffTitle = stringResource(R.string.event_takeoff)
    val landingTitle = stringResource(R.string.event_landing)
    return listOf(
        GuideMarker(
            id = "takeoff",
            timeMs = LONG_JUMP_MS,
            shortLabel = takeoffTitle,
            calloutLabel = stringResource(R.string.selector_mark_event, takeoffTitle),
            hint = stringResource(R.string.protocol_instruction_horizontal_start),
            accent = JumpGuidePalette.takeoffColor(dark),
            windowStartMs = 1940f,
            windowEndMs = 2640f,
        ),
        GuideMarker(
            id = "landing",
            timeMs = LONG_LANDING_MS,
            shortLabel = landingTitle,
            calloutLabel = stringResource(R.string.selector_mark_event, landingTitle),
            hint = stringResource(R.string.protocol_instruction_horizontal_heel),
            accent = JumpGuidePalette.landingColor(dark),
            windowStartMs = 3540f,
            windowEndMs = 4400f,
        ),
    )
}

/** The guide and the welcome editor share the same articulated athlete. */
internal abstract class JumpIllustration(
    dark: Boolean,
    protected val protocol: ProtocolId,
    model: GuideAthleteModel,
) : AthleteIllustration(dark, model) {
    private fun Canvas.swing(shoulder: Offset, direction: Float, back: Boolean) {
        val elbow = shoulder.along(62f, direction)
        val wrist = elbow.along(56f, direction - 14)
        arm(shoulder, elbow, wrist, direction - 16, back)
    }

    protected fun Canvas.athlete(pose: JumpPose, origin: Offset, scale: Float, time: Float, mirror: Boolean = false) {
        at(origin, 0f) {
            scale(if (mirror) -scale else scale, scale)
            val freeArms = protocol == ProtocolId.ABALAKOV || protocol == ProtocolId.HORIZONTAL
            val armAngle = swingAngle(time, horizontal = protocol == ProtocolId.HORIZONTAL)
            val shadow = 66 - pose.toeClearance * .31f
            val center = pose.ankle.x + 10f
            if (protocol != ProtocolId.DROP_JUMP || time >= DROP_CONTACT_MS) {
                drawOval(center - shadow, -4f, center + shadow, 6f, color(ground, .4f))
            }
            val far = Offset(14f, 0f)
            if (freeArms) swing(pose.shoulder + far, armAngle + 4f, back = true)
            val other = pose.farLeg
            if (other != null) {
                leg(other.hip, other.knee, other.ankle, other.footPitch, back = true)
            } else {
                leg(pose.hip + far, pose.knee + far, pose.ankle + far, pose.footPitch, back = true)
            }
            leg(pose.hip, pose.knee, pose.ankle, pose.footPitch)
            val head = pose.shoulder.along(35f, -80 + pose.lean * .45f)
            torso(pose.hip, pose.shoulder, head, pose.lean * .4f)
            if (freeArms) {
                swing(pose.shoulder, armAngle, back = false)
            } else {
                val wrist = pose.hip.along(17f, -90 + pose.lean)
                arm(pose.shoulder, guideJoint(pose.shoulder, wrist, 61f, bend = 90f), wrist, 61f + pose.lean)
            }
        }
    }
}

internal class JumpGuideIllustration(
    dark: Boolean,
    protocol: ProtocolId,
    private val side: MeasurementSide = MeasurementSide.LEFT,
    private val markMovementStart: Boolean = false,
    model: GuideAthleteModel = GuideAthleteModel.MALE,
) : JumpIllustration(dark, protocol, model) {
    private val startAccent = if (dark) 0xff7cc8ff.toInt() else 0xff0b5d8c.toInt()
    private val lens = Offset(465f, 187f)
    private val lensClip = Path().apply { addCircle(lens.x, lens.y, 85f, Path.Direction.CW) }

    fun draw(canvas: Canvas, time: Float, width: Float, height: Float) = viewport(canvas, width, height) {
        when (protocol) {
            ProtocolId.HORIZONTAL -> horizontal(time)
            ProtocolId.DROP_JUMP -> drop(time)
            ProtocolId.ASYMMETRY -> comparison(time)
            ProtocolId.SJ -> vertical(time, cmjPose(time, squatStart = true))
            ProtocolId.UNILATERAL -> vertical(time, cmjPose(time, unilateral = true))
            ProtocolId.REPEATED_10_5 -> vertical(time, repeatedPose(time))
            ProtocolId.ABALAKOV, ProtocolId.CMJ -> vertical(time, cmjPose(time))
        }
    }

    /** Compact CMJ for Home. Reuses the guide pose without the contact lens or annotations. */
    fun drawPreview(canvas: Canvas, time: Float, width: Float, height: Float) {
        canvas.withSave {
            translate(width * .5f, height * .95f)
            val factor = minOf(width / 218f, height / 506f)
            scale(factor, factor)
            line(Offset(-95f, 0f), Offset(95f, 0f), ground, 4f)
            athlete(cmjPose(time), Offset.Zero, 1f, time)
        }
    }

    private fun Canvas.vertical(t: Float, pose: JumpPose) {
        val floor = Offset(215f, 294f)
        val size = if (protocol == ProtocolId.ABALAKOV) .51f else .6f
        val mirror = protocol == ProtocolId.UNILATERAL && side == MeasurementSide.LEFT
        line(Offset(76f, floor.y), Offset(354f, floor.y), ground, 3f)
        contactLens(pose, time = t, mirror = mirror)
        athlete(pose, floor, size, t, mirror)
        if (markMovementStart && protocol in setOf(ProtocolId.CMJ, ProtocolId.ABALAKOV, ProtocolId.UNILATERAL)) {
            pulseProgress(t, CMJ_START_MS)?.let { p ->
                val hipOffsetX = if (mirror) -pose.hip.x else pose.hip.x
                val hipPoint = Offset(floor.x + hipOffsetX * size, floor.y + pose.hip.y * size)
                drawPulseRipple(hipPoint, p, startAccent, baseRadius = 10f, radiusSpan = 26f, strokeWidth = 3f)
                drawCircle(hipPoint.x, hipPoint.y, 5f, color(startAccent, 1f - p * 0.4f))
            }
        }
        when {
            protocol == ProtocolId.REPEATED_10_5 -> {
                for (i in 0 until 10) {
                    val done = t >= 1000 + i * 500
                    drawCircle(356f + i * 23, 54f, 6f, if (done) color(mint) else color(ground, width = 2f))
                }
            }
            protocol == ProtocolId.SJ && t <= 1550f -> {
                drawArc(78f, 148f, 124f, 194f, -90f, 360f * (1 - t / 1550f), false, color(mint, width = 3f))
                for (x in listOf(96f, 106f)) line(Offset(x, 164f), Offset(x, 178f), mint, 4f)
            }
            else -> {
                val down = t < 1550 || t in CMJ_APEX_MS..4210f
                val cue = t.guidePhase(400, 180) * (1 - t.guidePhase(4180, 240))
                val tip = Offset(94f, floor.y + pose.hip.y * size)
                line(tip + Offset(0f, if (down) -55f else 55f), tip, mint, 4f, cue)
                arrowTip(tip, if (down) 90f else -90f, cue)
            }
        }
    }

    private fun Canvas.comparison(t: Float) {
        val pose = cmjPose(t, unilateral = true)
        line(Offset(300f, 22f), Offset(300f, 310f), ground, 1.5f, .55f, dashed = true)
        val startPulse = if (markMovementStart) pulseProgress(t, CMJ_START_MS) else null
        val takeoffPulse = pulseProgress(t, CMJ_TAKEOFF_MS)
        val landingPulse = pulseProgress(t, CMJ_CONTACT_MS)
        for (x in listOf(150f, 450f)) {
            val left = x < 300f
            val floor = Offset(x, 294f)
            line(floor - Offset(112f, 0f), floor + Offset(112f, 0f), ground, 3f)
            athlete(pose, floor, .6f, t, mirror = left)
            startPulse?.let { p ->
                val hipOffsetX = if (left) -pose.hip.x else pose.hip.x
                val hipPoint = Offset(floor.x + hipOffsetX * .6f, floor.y + pose.hip.y * .6f)
                drawPulseRipple(hipPoint, p, startAccent, baseRadius = 9f, radiusSpan = 24f, strokeWidth = 2.8f)
                drawCircle(hipPoint.x, hipPoint.y, 4.5f, color(startAccent, 1f - p * 0.4f))
            }
            val point = floor + Offset(if (left) -24.6f else 24.6f, 0f)
            if (pose.toeClearance > 0) {
                line(point, point - Offset(0f, pose.toeClearance * .6f), mint, 3f, dashed = true)
            } else {
                line(floor - Offset(25f, 0f), floor + Offset(25f, 0f), gold, 4f)
            }
            takeoffPulse?.let { p ->
                drawPulseRipple(point, p, mint, baseRadius = 6f, radiusSpan = 24f, strokeWidth = 2.6f)
            }
            landingPulse?.let { p ->
                drawPulseRipple(point, p, gold, baseRadius = 6f, radiusSpan = 24f, strokeWidth = 2.6f)
            }
        }
    }

    private fun Canvas.drop(t: Float) {
        val pose = dropJumpPose(t)
        val x = 132f
        val y = 294f
        val size = .56f
        val top = y - BOX_HEIGHT * size
        val edge = x + 57 * size
        drawRoundRect(52f, top, edge, y, 4f, 4f, color(ground, .36f))
        line(Offset(52f, top), Offset(edge, top), ground, 4f)
        line(Offset(42f, y), Offset(355f, y), ground, 3f)
        val lift = t.guidePhase(490, 1060)
        val opacity = 1 - t.guidePhase(1540, 280)
        val tip = Offset(edge + 137f, top - 54 + 35 * lift)
        line(tip - Offset(28f, 28f), tip, mint, 3.5f, opacity)
        arrowTip(tip, 45f, opacity)
        // Pan from the box edge to the landing area before contact. Keep the floor fixed
        // throughout both contacts and the entire rebound.
        val insetX = 12 + (DROP_X - 12) * t.guidePhase(490, 970)
        val insetY = BOX_HEIGHT * (1 - t.guidePhase(1010, 1100))
        contactLens(pose, originX = insetX, elevation = insetY, time = t)
        athlete(pose, Offset(x, y), size, t)
    }

    private fun Canvas.horizontal(t: Float) {
        val pose = horizontalPose(t)
        val size = .56f
        val start = Offset(90f, 266f)
        val takeoff = start + Offset(55f * size, 0f)
        val heel = start + Offset((LONG_DISTANCE - 12) * size, 0f)
        line(Offset(30f, start.y), Offset(565f, start.y), ground, 3f)
        line(takeoff, takeoff - Offset(0f, 15f), mint, 4f)
        athlete(pose, start, size, t)
        val cue = 1 - t.guidePhase(1710, 450)
        line(Offset(200f, 160f), Offset(275f, 124f), mint, 4f, cue)
        arrowTip(Offset(275f, 124f), -26f, cue)
        if (t >= LONG_LANDING_MS) {
            val measurement = t.guidePhase(3650, 440)
            val tick = Offset(0f, 34f)
            line(takeoff, takeoff + tick, gold, 2.5f, measurement)
            line(heel, heel + tick, gold, 2.5f, measurement)
            line(takeoff + tick, heel + tick, gold, 3f, measurement)
            drawCircle(heel.x, heel.y, 5f, color(gold))
        }
        pulseProgress(t, LONG_JUMP_MS)?.let { p ->
            drawPulseRipple(takeoff, p, mint, baseRadius = 6f, radiusSpan = 24f, strokeWidth = 2.8f)
        }
        pulseProgress(t, LONG_LANDING_MS)?.let { p ->
            drawPulseRipple(heel, p, gold, baseRadius = 6f, radiusSpan = 24f, strokeWidth = 2.8f)
        }
    }

    private fun pulseProgress(time: Float, centerMs: Float, durationMs: Float = 440f): Float? =
        ((time - (centerMs - 40f)) / durationMs).takeIf { it in 0f..1f }

    private fun Canvas.drawPulseRipple(
        center: Offset,
        pulse: Float,
        accent: Int,
        baseRadius: Float = 6f,
        radiusSpan: Float = 28f,
        strokeWidth: Float = 2.8f,
    ) {
        drawCircle(
            center.x,
            center.y,
            baseRadius + radiusSpan * pulse,
            color(accent, (1f - pulse) * 0.92f, width = strokeWidth),
        )
    }

    private fun Canvas.contactLens(
        pose: JumpPose,
        originX: Float = 0f,
        elevation: Float = 0f,
        time: Float = 0f,
        mirror: Boolean = false,
    ) {
        val link = when {
            mirror -> Offset(241f, 300f)
            protocol == ProtocolId.DROP_JUMP -> Offset(185f + originX * .56f, 271f - elevation * .56f)
            else -> Offset(266f, 271f)
        }
        val usesVerticalEvents = protocol in setOf(
            ProtocolId.CMJ,
            ProtocolId.SJ,
            ProtocolId.ABALAKOV,
            ProtocolId.UNILATERAL,
        )
        val drop = protocol == ProtocolId.DROP_JUMP
        val ringColor = when {
            usesVerticalEvents && time in 2160f..2820f -> mint
            usesVerticalEvents && time in 3420f..4200f -> gold
            drop && time in 2100f..2670f -> startAccent
            drop && time in 2680f..3320f -> mint
            drop && time in 3740f..4500f -> gold
            else -> null
        }
        line(link, Offset(389f, 221f), ground, 2f, .8f, dashed = true)
        withSave {
            clipPath(lensClip)
            drawColor(if (dark) 0xff0f211f.toInt() else 0xfffbfdfb.toInt())
            translate(lens.x + if (mirror) 17f else -17f, lens.y + 56f)
            scale(if (mirror) -1.08f else 1.08f, 1.08f)
            translate(-originX, elevation)
            line(Offset(-72f, 0f), Offset(originX + 106f, 0f), ground, 2f)
            if (drop) {
                drawRect(-72f, -BOX_HEIGHT, 57f, 0f, color(ground, .36f))
                line(Offset(-72f, -BOX_HEIGHT), Offset(57f, -BOX_HEIGHT), ground, 3f)
                val trailing = pose.farLeg
                if (trailing != null) {
                    leg(trailing.hip, trailing.knee, trailing.ankle, trailing.footPitch, back = true)
                } else {
                    val far = Offset(14f, 0f)
                    leg(pose.hip + far, pose.knee + far, pose.ankle + far, pose.footPitch, back = true)
                }
            }
            leg(pose.hip, pose.knee, pose.ankle, pose.footPitch)
            val toe = Offset(originX + 41, -pose.toeClearance)
            if (pose.toeClearance == 0f || (drop && originX == 12f)) {
                line(toe - Offset(13f, 0f), toe + Offset(2f, 0f), gold, 4f)
            } else if (elevation == 0f) {
                line(Offset(toe.x, 0f), toe, mint, 2.6f, dashed = true)
                drawCircle(toe.x, 0f, 3.2f, color(mint))
            }
            if (usesVerticalEvents) {
                pulseProgress(time, CMJ_TAKEOFF_MS)?.let { drawPulseRipple(Offset(toe.x, 0f), it, mint) }
                pulseProgress(time, CMJ_CONTACT_MS)?.let { drawPulseRipple(Offset(toe.x, 0f), it, gold) }
            } else if (drop) {
                pulseProgress(time, DROP_CONTACT_MS)?.let { drawPulseRipple(Offset(toe.x, 0f), it, startAccent) }
                pulseProgress(time, REBOUND_MS)?.let { drawPulseRipple(Offset(toe.x, 0f), it, mint) }
                pulseProgress(time, DROP_LANDING_MS)?.let { drawPulseRipple(Offset(toe.x, 0f), it, gold) }
            }
        }
        drawCircle(
            lens.x,
            lens.y,
            85f,
            color(ringColor ?: ground, width = if (ringColor != null) 3.5f else 2.5f),
        )
    }
}
