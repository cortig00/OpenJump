package com.openjump.app.ui.angles

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.angles.AngleAutoAxis
import com.openjump.app.angles.AngleMarker
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.components.currentGuideModel
import com.openjump.app.ui.mobility.MobilityIllustration
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing

private val GUIDE_GLASS_BG = Color(0xE8141916)
private val GUIDE_ACCENT_MINT = Color(0xFF71ECCC)
private val GUIDE_ACCENT_INK = Color(0xFF09221D)

@Composable
private fun rememberLandmarkPulsePhaseState(): State<Float> {
    if (!ValueAnimator.areAnimatorsEnabled()) {
        return remember { mutableFloatStateOf(0.25f) }
    }
    val transition = rememberInfiniteTransition(label = "landmark-pulse")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "landmark-pulse-phase",
    )
}

@Composable
private fun stepBadgeText(template: AnglePlacementTemplate, activeMarker: AngleMarker): String {
    val autoAxis = template.autoAxis != AngleAutoAxis.NONE
    val total = if (autoAxis) 2 else 3
    val step = if (autoAxis) {
        if (activeMarker == AngleMarker.B) 1 else 2
    } else {
        when (activeMarker) {
            AngleMarker.A -> 1
            AngleMarker.B -> 2
            AngleMarker.C -> 3
        }
    }
    return "${activeMarker.name} · $step/$total"
}

/**
 * Miniatura flotante en vivo sobre el fotograma congelado que ilumina automáticamente A → B → C
 * (o B → C en pruebas con eje automático) usando los modelos masculino/femenino de Ajustes.
 */
@Composable
internal fun AngleLandmarkGuidePip(
    test: MobilityTest,
    template: AnglePlacementTemplate,
    activeMarker: AngleMarker,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 152.dp,
) {
    val resolvedModel = currentGuideModel().resolve(test.name)
    val illustration = remember(resolvedModel) {
        MobilityIllustration(dark = true, model = resolvedModel)
    }
    val pulsePhaseState = rememberLandmarkPulsePhaseState()
    val density = LocalDensity.current.density
    val landmarkName = template.landmarkRes(activeMarker)?.let { stringResource(it) }.orEmpty()
    val expandDesc = stringResource(R.string.angle_landmark_guide_expand)
    val hideDesc = stringResource(R.string.angle_landmark_guide_hide)

    Surface(
        modifier = modifier
            .width(width)
            .testTag("angle-landmark-pip")
            .semantics { contentDescription = "$expandDesc: $landmarkName" },
        shape = ShapeTokens.large,
        color = GUIDE_GLASS_BG,
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onExpand),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(600f / 330f),
                ) {
                    illustration.drawLandmarkGuide(
                        canvas = drawContext.canvas.nativeCanvas,
                        test = test,
                        activeMarker = activeMarker,
                        pulsePhase = pulsePhaseState.value,
                        width = size.width,
                        height = size.height,
                        density = density,
                        compact = true,
                    )
                }

                // Pastilla de paso activa arriba a la izquierda.
                Surface(
                    shape = CircleShape,
                    color = GUIDE_ACCENT_MINT,
                    contentColor = GUIDE_ACCENT_INK,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                ) {
                    Text(
                        text = stepBadgeText(template, activeMarker),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }

                // Botón de plegado discreto arriba a la derecha con zona táctil propia.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onCollapse)
                        .testTag("angle-landmark-pip-close")
                        .semantics { contentDescription = hideDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onExpand)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = landmarkName,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_angle_expand),
                    contentDescription = null,
                    tint = GUIDE_ACCENT_MINT,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

/**
 * Hoja modal ampliada para revisar A, B y C en detalle sobre el modelo de guía activo
 * (masculino/femenino/mixto) y controlar si se muestra la miniatura flotante durante la marca.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AngleLandmarkGuideSheet(
    test: MobilityTest,
    template: AnglePlacementTemplate,
    activeMarker: AngleMarker,
    pipEnabled: Boolean,
    onPipEnabledChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val autoAxis = template.autoAxis != AngleAutoAxis.NONE
    var inspectedMarker by rememberSaveable(test.name, activeMarker) {
        mutableStateOf(
            if (autoAxis && activeMarker == AngleMarker.A) AngleMarker.B else activeMarker,
        )
    }
    val dark = OpenJumpTheme.isDark
    val resolvedModel = currentGuideModel().resolve(test.name)
    val illustration = remember(dark, resolvedModel) {
        MobilityIllustration(dark = dark, model = resolvedModel)
    }
    val pulsePhaseState = rememberLandmarkPulsePhaseState()
    val density = LocalDensity.current.density
    val activeGuide = template.guide

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("angle-landmark-guide-sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Text(
                            text = stringResource(R.string.angle_landmark_guide_sheet_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.mobility_experimental_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = stringResource(template.titleRes),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.angle_template_dialog_close),
                    )
                }
            }

            // Chips de selección A / B / C (en eje automático B y C + chip informativo de A).
            val selectableMarkers = if (autoAxis) {
                listOf(AngleMarker.B, AngleMarker.C)
            } else {
                listOf(AngleMarker.A, AngleMarker.B, AngleMarker.C)
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                selectableMarkers.forEach { marker ->
                    val landmarkShort = template.landmarkRes(marker)?.let { stringResource(it) }.orEmpty()
                    FilterChip(
                        selected = inspectedMarker == marker,
                        onClick = { inspectedMarker = marker },
                        modifier = Modifier.testTag("angle-landmark-sheet-chip-${marker.name.lowercase()}"),
                        label = {
                            Text(
                                text = "${marker.name} · $landmarkShort",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
                if (autoAxis) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = stringResource(R.string.angle_landmark_guide_auto_axis_chip),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ShapeTokens.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(600f / 330f),
                ) {
                    illustration.drawLandmarkGuide(
                        canvas = drawContext.canvas.nativeCanvas,
                        test = test,
                        activeMarker = inspectedMarker,
                        pulsePhase = pulsePhaseState.value,
                        width = size.width,
                        height = size.height,
                        density = density,
                        compact = false,
                    )
                }
            }

            val inspectedLandmark = template.landmarkRes(inspectedMarker)?.let { stringResource(it) }.orEmpty()
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ShapeTokens.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier.padding(Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        text = "${inspectedMarker.name}: $inspectedLandmark",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (activeGuide != null) {
                        Text(
                            text = stringResource(activeGuide.setup),
                            style = OpenJumpTypes.Secondary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = ShapeTokens.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPipEnabledChange(!pipEnabled) }
                        .padding(horizontal = Spacing.md, vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.angle_landmark_guide_pip_toggle),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = pipEnabled,
                        onCheckedChange = onPipEnabledChange,
                        modifier = Modifier.testTag("angle-landmark-pip-switch"),
                    )
                }
            }
        }
    }
}
