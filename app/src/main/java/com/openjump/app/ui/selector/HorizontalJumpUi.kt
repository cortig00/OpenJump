package com.openjump.app.ui.selector

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.protocol.HorizontalJumpDraft
import com.openjump.app.protocol.HorizontalJumpStage
import com.openjump.app.settings.HorizontalDistanceUnit
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.UnitAwareNumericInputState
import com.openjump.app.ui.components.InfoBanner
import com.openjump.app.ui.currentAppLocale
import kotlin.math.abs
import kotlin.math.hypot

@Composable
fun HorizontalJumpOverlay(
    mapper: VideoCoordinateMapper,
    draft: HorizontalJumpDraft,
    enabled: Boolean,
    onPoint: (ImagePoint) -> Unit,
    modifier: Modifier = Modifier,
    onMoveStart: ((ImagePoint) -> Unit)? = null,
    onMoveLanding: ((ImagePoint) -> Unit)? = null,
) {
    val distance = remember(draft) { runCatching(draft::distanceMeters).getOrNull() }
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val hitRadiusPx = with(density) { 36.dp.toPx() }
    val formattedDistance = distance?.let {
        MeasurementFormatting.format(it, MeasurementQuantity.DISTANCE_M, unitSystem, locale)
    }
    val description = stringResource(
        R.string.horizontal_overlay_description,
        (if (draft.startPoint != null) stringResource(R.string.horizontal_start_marked) else "") +
            (if (draft.landingHeel != null) stringResource(R.string.horizontal_heel_marked) else "") +
            (formattedDistance?.let { stringResource(R.string.horizontal_distance_description, it) } ?: ""),
    )

    // 0 = takeoff start, 1 = landing heel
    var draggingHandle by remember { mutableStateOf<Int?>(null) }
    val latestMapper by rememberUpdatedState(mapper)
    val latestDraft by rememberUpdatedState(draft)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnPoint by rememberUpdatedState(onPoint)
    val latestOnMoveStart by rememberUpdatedState(onMoveStart)
    val latestOnMoveLanding by rememberUpdatedState(onMoveLanding)

    Box(modifier.semantics { contentDescription = description }) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        if (!latestEnabled) return@awaitEachGesture
                        val cur = latestDraft
                        val startView = cur.startPoint?.point?.let(latestMapper::videoToView)
                        val heelView = cur.landingHeel?.point?.let(latestMapper::videoToView)
                        val distStart = if (latestOnMoveStart != null && startView != null) {
                            hypot(down.position.x - startView.x, down.position.y - startView.y)
                        } else null
                        val distHeel = if (latestOnMoveLanding != null && heelView != null) {
                            hypot(down.position.x - heelView.x, down.position.y - heelView.y)
                        } else null
                        val grabbedHandle = when {
                            distHeel != null && distHeel <= hitRadiusPx && (distStart == null || distHeel <= distStart) -> 1
                            distStart != null && distStart <= hitRadiusPx -> 0
                            else -> null
                        }

                        var dragged = false
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.any { it.isConsumed } || event.changes.count { it.pressed } > 1) {
                                draggingHandle = null
                                return@awaitEachGesture
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (!dragged &&
                                    latestDraft.stage in setOf(
                                        HorizontalJumpStage.START_POINT,
                                        HorizontalJumpStage.LANDING_HEEL,
                                    )
                                ) {
                                    latestMapper.viewToVideo(
                                        ImagePoint(down.position.x.toDouble(), down.position.y.toDouble()),
                                    )?.let(latestOnPoint)
                                }
                                draggingHandle = null
                                return@awaitEachGesture
                            }
                            if (grabbedHandle != null) {
                                if (!dragged && (change.position - down.position).getDistance() >= viewConfiguration.touchSlop) {
                                    dragged = true
                                    draggingHandle = grabbedHandle
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                if (dragged) {
                                    change.consume()
                                    latestMapper.clampedViewToVideo(change.position)?.let { videoPt ->
                                        if (grabbedHandle == 0) latestOnMoveStart?.invoke(videoPt)
                                        else latestOnMoveLanding?.invoke(videoPt)
                                    }
                                }
                            }
                        }
                        draggingHandle = null
                    }
                },
        ) {
            val calibration = draft.calibration ?: return@Canvas
            val a = mapper.videoToView(calibration.pointA).toOffset()
            val b = mapper.videoToView(calibration.pointB).toOffset()
            drawLine(
                color = Color(0xFF64B5F6).copy(alpha = 0.78f),
                start = a,
                end = b,
                strokeWidth = 3f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
            )

            val startVideo = draft.startPoint?.point
            val heelVideo = draft.landingHeel?.point
            val start = startVideo?.let(mapper::videoToView)?.toOffset()
            val heel = heelVideo?.let(mapper::videoToView)?.toOffset()

            if (startVideo != null && heelVideo != null && start != null && heel != null) {
                val axisX = calibration.pointB.x - calibration.pointA.x
                val axisY = calibration.pointB.y - calibration.pointA.y
                val axisLength = hypot(axisX, axisY)
                if (axisLength > 0.0) {
                    val unitX = axisX / axisLength
                    val unitY = axisY / axisLength
                    val projectionPixels =
                        (heelVideo.x - startVideo.x) * unitX + (heelVideo.y - startVideo.y) * unitY
                    val projectedVideo = ImagePoint(
                        startVideo.x + projectionPixels * unitX,
                        startVideo.y + projectionPixels * unitY,
                    )
                    val projected = mapper.videoToView(projectedVideo).toOffset()
                    drawLine(Color.White.copy(alpha = 0.55f), start, heel, strokeWidth = 2f)
                    drawLine(Color.Black.copy(alpha = 0.55f), start, projected, strokeWidth = 8f, cap = StrokeCap.Round)
                    drawLine(Color(0xFFFFD54F), start, projected, strokeWidth = 4.5f, cap = StrokeCap.Round)
                    drawLine(
                        Color.White.copy(alpha = 0.8f),
                        heel,
                        projected,
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                    )
                    drawCircle(Color.Black.copy(alpha = 0.7f), 7f, projected)
                    drawCircle(Color(0xFFFFD54F), 4.5f, projected)
                }
            }

            if (start != null) {
                drawHollowPrecisionReticle(
                    center = start,
                    color = Color(com.openjump.app.tracking.TrackingVisualStyle.uncertainArgb()),
                    activeDrag = draggingHandle == 0,
                )
            }
            if (heel != null) {
                drawHollowPrecisionReticle(
                    center = heel,
                    color = Color(com.openjump.app.tracking.TrackingVisualStyle.trackingArgb()),
                    activeDrag = draggingHandle == 1,
                )
            }
        }
        formattedDistance?.let {
            Text(
                text = it,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .background(Color.Black.copy(alpha = 0.78f), MaterialTheme.shapes.small)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HorizontalJumpControls(
    draft: HorizontalJumpDraft,
    seriesPresentation: SeriesPresentation,
    markingEnabled: Boolean,
    onConfirmCalibration: (Double) -> Unit,
    onRecalibrate: () -> Unit,
    onClearStart: () -> Unit,
    onClearLanding: () -> Unit,
    onJumpToStart: () -> Unit,
    onJumpToLanding: () -> Unit,
    onCompute: () -> Unit,
    modifier: Modifier = Modifier,
    showInlineComputeButton: Boolean = true,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val quantity = MeasurementQuantity.DISTANCE_M
    val displayUnit = MeasurementFormatting.unit(quantity, unitSystem)
    val defaultLengthM = 1.0
    val defaultLengthText = MeasurementFormatting.formatInputValue(
        defaultLengthM,
        quantity,
        unitSystem,
        locale,
    )
    var lengthInput by rememberSaveable(stateSaver = UnitAwareNumericInputState.Saver) {
        mutableStateOf(UnitAwareNumericInputState.initial(defaultLengthText, unitSystem, defaultLengthM))
    }
    LaunchedEffect(unitSystem) {
        lengthInput = UnitAwareNumericInputState.rebase(lengthInput, unitSystem, quantity, locale)
    }
    var calibrationError by remember { mutableStateOf<String?>(null) }
    val invalidCalibrationText = stringResource(R.string.horizontal_issue_invalid)
    val lengthText = lengthInput.text
    val length = UnitAwareNumericInputState.canonical(lengthInput, quantity, locale, unitSystem)
    val lengthInvalid = UnitAwareNumericInputState.hasInvalidCurrentValue(lengthInput, quantity, locale)
    val validationIssue = draft.validationIssue()
    val step = when (draft.stage) {
        HorizontalJumpStage.CALIBRATION -> 1
        HorizontalJumpStage.START_POINT -> 2
        HorizontalJumpStage.LANDING_HEEL, HorizontalJumpStage.COMPLETE -> 3
    }
    val referencePresetsM = remember(unitSystem) {
        if (unitSystem.horizontalDistance == HorizontalDistanceUnit.FOOT) {
            listOf(3.0 * 0.3048, 6.0 * 0.3048, 10.0 * 0.3048)
        } else {
            listOf(1.0, 2.0, 3.0)
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = com.openjump.app.ui.theme.ShapeTokens.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.horizontal_step, step), fontWeight = FontWeight.SemiBold)
            when (draft.stage) {
                HorizontalJumpStage.CALIBRATION -> {
                    Text(
                        when {
                            draft.calibrationPointA == null -> stringResource(R.string.horizontal_touch_a)
                            draft.calibrationPointB == null -> stringResource(R.string.horizontal_touch_b)
                            else -> stringResource(R.string.horizontal_enter_length)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        referencePresetsM.forEach { presetM ->
                            val selected = length != null && abs(length - presetM) < 0.015
                            val chipLabel = MeasurementFormatting.format(
                                presetM,
                                quantity,
                                unitSystem,
                                locale,
                                decimals = 0,
                            )
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val formatted = MeasurementFormatting.formatInputValue(
                                        presetM,
                                        quantity,
                                        unitSystem,
                                        locale,
                                    )
                                    lengthInput = UnitAwareNumericInputState.initial(formatted, unitSystem, presetM)
                                    calibrationError = null
                                },
                                label = { Text(chipLabel) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    val confirmEnabled = markingEnabled &&
                        draft.calibrationPointA != null &&
                        draft.calibrationPointB != null &&
                        length != null &&
                        length > 0.0
                    val confirmAction = {
                        try {
                            onConfirmCalibration(requireNotNull(length))
                        } catch (_: Exception) {
                            calibrationError = invalidCalibrationText
                        }
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val stackCalibration = maxWidth < 340.dp || LocalDensity.current.fontScale > 1.2f
                        if (stackCalibration) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = lengthText,
                                    onValueChange = {
                                        lengthInput = UnitAwareNumericInputState.edited(it, unitSystem, quantity, locale)
                                        calibrationError = null
                                    },
                                    label = { Text(stringResource(R.string.horizontal_reference)) },
                                    suffix = { Text(displayUnit.symbol) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth(),
                                    isError = lengthInput.requiresReview || lengthInvalid,
                                    supportingText = when {
                                        lengthInput.requiresReview -> { { Text(stringResource(R.string.unit_input_review_required)) } }
                                        lengthInvalid -> { { Text(stringResource(R.string.unit_input_invalid)) } }
                                        else -> null
                                    },
                                )
                                Button(
                                    onClick = confirmAction,
                                    enabled = confirmEnabled,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(R.string.common_confirm)) }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedTextField(
                                    value = lengthText,
                                    onValueChange = {
                                        lengthInput = UnitAwareNumericInputState.edited(it, unitSystem, quantity, locale)
                                        calibrationError = null
                                    },
                                    label = { Text(stringResource(R.string.horizontal_reference)) },
                                    suffix = { Text(displayUnit.symbol) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f),
                                    isError = lengthInput.requiresReview || lengthInvalid,
                                    supportingText = when {
                                        lengthInput.requiresReview -> { { Text(stringResource(R.string.unit_input_review_required)) } }
                                        lengthInvalid -> { { Text(stringResource(R.string.unit_input_invalid)) } }
                                        else -> null
                                    },
                                )
                                Button(
                                    onClick = confirmAction,
                                    enabled = confirmEnabled,
                                ) { Text(stringResource(R.string.common_confirm)) }
                            }
                        }
                    }
                    calibrationError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }

                HorizontalJumpStage.START_POINT -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.horizontal_touch_start),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onRecalibrate) { Text(stringResource(R.string.horizontal_recalibrate)) }
                    }
                }

                HorizontalJumpStage.LANDING_HEEL -> {
                    Text(
                        stringResource(R.string.horizontal_touch_heel),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(onClick = onClearStart) { Text(stringResource(R.string.horizontal_change_start)) }
                        TextButton(onClick = onRecalibrate) { Text(stringResource(R.string.horizontal_recalibrate)) }
                    }
                }

                HorizontalJumpStage.COMPLETE -> {
                    val distance = runCatching(draft::distanceMeters).getOrNull()
                    val flightMs = draft.flightTimeMsOrNull()
                    val meanVel = draft.meanHorizontalVelocityMpsOrNull()
                    Text(
                        distance?.let {
                            stringResource(
                                R.string.horizontal_projected_distance,
                                MeasurementFormatting.format(it, quantity, unitSystem, locale),
                            )
                        }
                            ?: stringResource(R.string.horizontal_issue_invalid),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (flightMs != null && meanVel != null) {
                        val flightText = MeasurementFormatting.format(
                            flightMs,
                            MeasurementQuantity.DURATION_MS,
                            unitSystem,
                            locale,
                            decimals = 0,
                        )
                        val velText = MeasurementFormatting.format(
                            meanVel,
                            MeasurementQuantity.SPEED_MPS,
                            unitSystem,
                            locale,
                            decimals = 2,
                        )
                        Text(
                            stringResource(R.string.horizontal_kinematics_preview, flightText, velText),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (draft.isReferenceShortWarning()) {
                        InfoBanner(
                            title = stringResource(R.string.horizontal_short_reference_title),
                            body = stringResource(R.string.horizontal_short_reference_body),
                            warning = true,
                        )
                    }
                    if (showInlineComputeButton) {
                        Button(
                            onClick = onCompute,
                            enabled = validationIssue == null,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(
                                    seriesPresentation.computeResource,
                                    *seriesPresentation.computeArgs.toTypedArray(),
                                ),
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = false,
                            onClick = onJumpToStart,
                            label = { Text(stringResource(R.string.horizontal_go_start)) },
                            modifier = Modifier.weight(1f),
                        )
                        FilterChip(
                            selected = false,
                            onClick = onJumpToLanding,
                            label = { Text(stringResource(R.string.horizontal_go_landing)) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        TextButton(onClick = onClearStart) {
                            Text(stringResource(R.string.horizontal_change_start))
                        }
                        TextButton(onClick = onClearLanding) {
                            Text(stringResource(R.string.horizontal_change_heel))
                        }
                        TextButton(onClick = onRecalibrate) {
                            Text(stringResource(R.string.horizontal_recalibrate))
                        }
                    }
                }
            }
        }
    }
}

private fun ImagePoint.toOffset(): Offset = Offset(x.toFloat(), y.toFloat())
