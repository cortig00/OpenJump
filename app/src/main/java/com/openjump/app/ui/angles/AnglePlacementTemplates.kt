package com.openjump.app.ui.angles

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.angles.AngleAutoAxis
import com.openjump.app.angles.AngleClinicalQualifier
import com.openjump.app.angles.AngleClinicalReading
import com.openjump.app.angles.AngleMarker
import com.openjump.app.angles.AngleReadingFormula
import com.openjump.app.ui.theme.Spacing
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * Guía A/B/C de una plantilla de colocación.
 *
 * Las tres marcas son recursos localizados independientes para poder reutilizar la misma referencia
 * anatómica entre plantillas que la comparten (flexión y extensión cervical usan los mismos puntos)
 * sin duplicar texto ni inventar variantes. B es siempre el vértice.
 */
internal data class AnglePlacementGuide(
    @StringRes val landmarkA: Int,
    @StringRes val landmarkB: Int,
    @StringRes val landmarkC: Int,
    /** Encuadre y límites de uso de la guía (cámara, referencia neutra, qué no se infiere). */
    @StringRes val setup: Int,
)

/**
 * Plantilla de guía de colocación del editor de ángulos.
 *
 * Es **solo texto de orientación**: no coloca puntos, no mueve marcas, no cambia nombres, ids,
 * ancla, confirmaciones, visibilidad, selección ni el guardado. La selección es efímera (estado de
 * presentación de la pantalla) y no se persiste en ningún modelo ni se guarda con el análisis.
 *
 * [FREE] es el valor por defecto y conserva exactamente la pista de colocación previa.
 */
internal enum class AnglePlacementTemplate(
    val key: String,
    @StringRes val titleRes: Int,
    val guide: AnglePlacementGuide?,
    val readingFormula: AngleReadingFormula = AngleReadingFormula.DIRECT,
    val autoAxis: AngleAutoAxis = AngleAutoAxis.NONE,
) {
    FREE(
        key = "free",
        titleRes = R.string.angle_template_free_title,
        guide = null,
    ),
    ANKLE_DORSIFLEXION(
        key = "ankle_dorsiflexion",
        titleRes = R.string.angle_template_ankle_dorsiflexion_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_ankle_a,
            landmarkB = R.string.angle_template_ankle_b,
            landmarkC = R.string.angle_template_ankle_c,
            setup = R.string.angle_template_ankle_setup,
        ),
        readingFormula = AngleReadingFormula.DEFICIT_BELOW_90,
    ),
    CERVICAL_FLEXION(
        key = "cervical_flexion",
        titleRes = R.string.angle_template_cervical_flexion_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_cervical_a,
            landmarkB = R.string.angle_template_cervical_b,
            landmarkC = R.string.angle_template_cervical_c,
            setup = R.string.angle_template_cervical_setup,
        ),
    ),
    CERVICAL_EXTENSION(
        key = "cervical_extension",
        titleRes = R.string.angle_template_cervical_extension_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_cervical_a,
            landmarkB = R.string.angle_template_cervical_b,
            landmarkC = R.string.angle_template_cervical_c,
            setup = R.string.angle_template_cervical_setup,
        ),
    ),
    HIP_FLEXION(
        key = "hip_flexion",
        titleRes = R.string.angle_template_hip_flexion_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_hip_flexion_a,
            landmarkB = R.string.angle_template_hip_flexion_b,
            landmarkC = R.string.angle_template_hip_flexion_c,
            setup = R.string.angle_template_hip_flexion_setup,
        ),
        readingFormula = AngleReadingFormula.SUPPLEMENTARY_180,
    ),
    HIP_INTERNAL_ROTATION(
        key = "hip_internal_rotation",
        titleRes = R.string.angle_template_hip_internal_rotation_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_hip_internal_rotation_a,
            landmarkB = R.string.angle_template_hip_internal_rotation_b,
            landmarkC = R.string.angle_template_hip_internal_rotation_c,
            setup = R.string.angle_template_hip_internal_rotation_setup,
        ),
        autoAxis = AngleAutoAxis.VERTICAL_DOWN,
    ),
    SHOULDER_FLEXION(
        key = "shoulder_flexion",
        titleRes = R.string.angle_template_shoulder_flexion_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_shoulder_flexion_a,
            landmarkB = R.string.angle_template_shoulder_flexion_b,
            landmarkC = R.string.angle_template_shoulder_flexion_c,
            setup = R.string.angle_template_shoulder_flexion_setup,
        ),
    ),
    SHOULDER_INTERNAL_ROTATION(
        key = "shoulder_internal_rotation",
        titleRes = R.string.angle_template_shoulder_internal_rotation_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_shoulder_internal_rotation_a,
            landmarkB = R.string.angle_template_shoulder_internal_rotation_b,
            landmarkC = R.string.angle_template_shoulder_internal_rotation_c,
            setup = R.string.angle_template_shoulder_internal_rotation_setup,
        ),
        autoAxis = AngleAutoAxis.VERTICAL_UP,
    ),
    KNEE_FLEXION(
        key = "knee_flexion",
        titleRes = R.string.angle_template_knee_flexion_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_knee_a,
            landmarkB = R.string.angle_template_knee_b,
            landmarkC = R.string.angle_template_knee_c,
            setup = R.string.angle_template_knee_flexion_setup,
        ),
        readingFormula = AngleReadingFormula.SUPPLEMENTARY_180,
    ),
    KNEE_EXTENSION(
        key = "knee_extension",
        titleRes = R.string.angle_template_knee_extension_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_knee_a,
            landmarkB = R.string.angle_template_knee_b,
            landmarkC = R.string.angle_template_knee_c,
            setup = R.string.angle_template_knee_extension_setup,
        ),
        readingFormula = AngleReadingFormula.KNEE_EXTENSION_SIGNED,
    ),
    KNEE_AKE_90_90(
        key = "knee_ake_90_90",
        titleRes = R.string.angle_template_knee_ake_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_knee_a,
            landmarkB = R.string.angle_template_knee_b,
            landmarkC = R.string.angle_template_knee_c,
            setup = R.string.angle_template_knee_ake_setup,
        ),
        readingFormula = AngleReadingFormula.SUPPLEMENTARY_180,
    ),
    SHOULDER_ABDUCTION(
        key = "shoulder_abduction",
        titleRes = R.string.angle_template_shoulder_abduction_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_shoulder_abduction_a,
            landmarkB = R.string.angle_template_shoulder_abduction_b,
            landmarkC = R.string.angle_template_shoulder_abduction_c,
            setup = R.string.angle_template_shoulder_abduction_setup,
        ),
        autoAxis = AngleAutoAxis.VERTICAL_DOWN,
    ),
    ELBOW_FLEXION(
        key = "elbow_flexion",
        titleRes = R.string.angle_template_elbow_flexion_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_elbow_a,
            landmarkB = R.string.angle_template_elbow_b,
            landmarkC = R.string.angle_template_elbow_c,
            setup = R.string.angle_template_elbow_flexion_setup,
        ),
        readingFormula = AngleReadingFormula.SUPPLEMENTARY_180,
    ),
    ELBOW_EXTENSION(
        key = "elbow_extension",
        titleRes = R.string.angle_template_elbow_extension_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_elbow_a,
            landmarkB = R.string.angle_template_elbow_b,
            landmarkC = R.string.angle_template_elbow_c,
            setup = R.string.angle_template_elbow_extension_setup,
        ),
        readingFormula = AngleReadingFormula.SUPPLEMENTARY_180,
    ),
    HIP_EXTERNAL_ROTATION(
        key = "hip_external_rotation",
        titleRes = R.string.angle_template_hip_external_rotation_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_hip_internal_rotation_a,
            landmarkB = R.string.angle_template_hip_internal_rotation_b,
            landmarkC = R.string.angle_template_hip_internal_rotation_c,
            setup = R.string.angle_template_hip_external_rotation_setup,
        ),
        autoAxis = AngleAutoAxis.VERTICAL_DOWN,
    ),
    ANKLE_PLANTARFLEXION(
        key = "ankle_plantarflexion",
        titleRes = R.string.angle_template_ankle_plantarflexion_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_ankle_a,
            landmarkB = R.string.angle_template_ankle_b,
            landmarkC = R.string.angle_template_ankle_c,
            setup = R.string.angle_template_ankle_plantarflexion_setup,
        ),
        readingFormula = AngleReadingFormula.EXCESS_OVER_90_FROM_C,
    ),
    HIP_ABDUCTION(
        key = "hip_abduction",
        titleRes = R.string.angle_template_hip_abduction_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_hip_abduction_a,
            landmarkB = R.string.angle_template_hip_abduction_b,
            landmarkC = R.string.angle_template_hip_abduction_c,
            setup = R.string.angle_template_hip_abduction_setup,
        ),
        readingFormula = AngleReadingFormula.EXCESS_OVER_90,
    ),
    SHOULDER_EXTERNAL_ROTATION(
        key = "shoulder_external_rotation",
        titleRes = R.string.angle_template_shoulder_external_rotation_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_shoulder_internal_rotation_a,
            landmarkB = R.string.angle_template_shoulder_internal_rotation_b,
            landmarkC = R.string.angle_template_shoulder_internal_rotation_c,
            setup = R.string.angle_template_shoulder_external_rotation_setup,
        ),
        autoAxis = AngleAutoAxis.VERTICAL_UP,
    ),
    MODIFIED_THOMAS(
        key = "modified_thomas",
        titleRes = R.string.angle_template_modified_thomas_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_modified_thomas_a,
            landmarkB = R.string.angle_template_modified_thomas_b,
            landmarkC = R.string.angle_template_modified_thomas_c,
            setup = R.string.angle_template_modified_thomas_setup,
        ),
        readingFormula = AngleReadingFormula.MODIFIED_THOMAS_SIGNED,
        autoAxis = AngleAutoAxis.HORIZONTAL_TOWARD_C,
    ),
    ELY_TEST(
        key = "ely_test",
        titleRes = R.string.angle_template_ely_test_title,
        guide = AnglePlacementGuide(
            landmarkA = R.string.angle_template_knee_a,
            landmarkB = R.string.angle_template_knee_b,
            landmarkC = R.string.angle_template_knee_c,
            setup = R.string.angle_template_ely_test_setup,
        ),
        readingFormula = AngleReadingFormula.SUPPLEMENTARY_180,
    ),
    ;

    /** `true` cuando la plantilla aporta una guía A/B/C; `false` para [FREE]. */
    val guided: Boolean get() = guide != null

    /** Recurso de la referencia corta que corresponde a [marker], o `null` en [FREE]. */
    @StringRes
    fun landmarkRes(marker: AngleMarker): Int? {
        val current = guide ?: return null
        return when (marker) {
            AngleMarker.A -> current.landmarkA
            AngleMarker.B -> current.landmarkB
            AngleMarker.C -> current.landmarkC
        }
    }

    companion object {
        /** Plantilla por defecto de una entrada nueva al editor: medición libre. */
        val DEFAULT: AnglePlacementTemplate = FREE

        /**
         * Resuelve una clave recordada de forma defensiva: una clave desconocida o ausente **nunca**
         * activa una guía por accidente, siempre vuelve a [FREE].
         */
        fun fromKey(key: String?): AnglePlacementTemplate =
            values().firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** Etiqueta de prueba estable de la acción que abre el selector de plantillas. */
internal const val ANGLE_PLACEMENT_TEMPLATE_ACTION_TAG = "angle-placement-template-action"

/** Etiqueta de prueba estable del selector de plantillas. */
internal const val ANGLE_PLACEMENT_TEMPLATE_DIALOG_TAG = "angle-placement-template-dialog"

/** Etiqueta de prueba estable del cierre del selector (el texto está localizado). */
internal const val ANGLE_PLACEMENT_TEMPLATE_CLOSE_TAG = "angle-placement-template-close"

/** Etiqueta de prueba estable de la entrada al selector dentro de un menú de desbordamiento. */
internal const val ANGLE_PLACEMENT_TEMPLATE_MENU_TAG = "angle-placement-template-menu"

/** Etiqueta de prueba estable de la opción [key] del selector. */
internal fun anglePlacementTemplateOptionTag(key: String): String =
    "angle-placement-template-option-$key"

/** Marca que debe resaltarse en la guía visual para el borrador actual. */
internal fun activeGuideMarkerForPlacement(
    template: AnglePlacementTemplate,
    draftPointCount: Int,
): AngleMarker = if (template.autoAxis != AngleAutoAxis.NONE && draftPointCount == 0) {
    AngleMarker.B
} else {
    nextDraftMarker(draftPointCount)
}

/**
 * Pista de colocación del editor: conserva **exactamente** la pista anterior en [FREE] y, cuando hay
 * guía, añade solo la referencia corta del siguiente punto ([nextDraftMarker]).
 */
@Composable
internal fun anglePlacementHintText(
    template: AnglePlacementTemplate,
    draftPointCount: Int,
): String {
    val activeGuide = template.guide
    if (template.autoAxis != AngleAutoAxis.NONE && activeGuide != null && draftPointCount == 0) {
        return stringResource(
            R.string.angle_workspace_guidance_auto_axis_b,
            stringResource(activeGuide.landmarkB),
        )
    }
    val marker = nextDraftMarker(draftPointCount)
    val position = (draftPointCount + 1).coerceAtMost(3)
    val landmark = template.landmarkRes(marker)
    return if (landmark == null) {
        stringResource(R.string.angle_placement_hint, marker.name, position)
    } else {
        stringResource(
            R.string.angle_placement_hint_guided,
            marker.name,
            position,
            stringResource(landmark),
        )
    }
}

/** Equivalente de [anglePlacementHintText] para la guía visible del workspace sobre la foto. */
@Composable
internal fun angleWorkspaceGuidanceText(
    template: AnglePlacementTemplate,
    draftPointCount: Int,
): String {
    val activeGuide = template.guide
    if (template.autoAxis != AngleAutoAxis.NONE && activeGuide != null && draftPointCount == 0) {
        return stringResource(
            R.string.angle_workspace_guidance_auto_axis_b,
            stringResource(activeGuide.landmarkB),
        )
    }
    val marker = nextDraftMarker(draftPointCount)
    val landmark = template.landmarkRes(marker)
    return if (landmark == null) {
        stringResource(R.string.angle_workspace_guidance, marker.name)
    } else {
        stringResource(
            R.string.angle_workspace_guidance_guided,
            marker.name,
            stringResource(landmark),
        )
    }
}

/** Formatea grados clínicos con signo explícito cuando el protocolo distingue dirección. */
internal fun formatClinicalDegrees(
    reading: AngleClinicalReading,
    formula: AngleReadingFormula,
    numberFormat: NumberFormat,
    degreesFormat: String,
): String {
    val formattedAbs = numberFormat.format(abs(reading.displayDegrees))
    val base = degreesFormat.format(formattedAbs)
    return when {
        formula == AngleReadingFormula.MODIFIED_THOMAS_SIGNED &&
            reading.qualifier == AngleClinicalQualifier.ABOVE_HORIZONTAL -> "+$base"
        formula == AngleReadingFormula.MODIFIED_THOMAS_SIGNED &&
            reading.qualifier == AngleClinicalQualifier.BELOW_HORIZONTAL -> "−$base"
        formula == AngleReadingFormula.KNEE_EXTENSION_SIGNED &&
            reading.qualifier == AngleClinicalQualifier.HYPEREXTENSION -> "−$base"
        else -> degreesFormat.format(numberFormat.format(reading.displayDegrees))
    }
}

/** Resuelve la plantilla correspondiente al nombre de una marca guardada (título más largo primero). */
internal fun resolveTemplateForMarkName(
    markName: String,
    titleToTemplate: List<Pair<String, AnglePlacementTemplate>>,
): AnglePlacementTemplate? {
    val normalized = markName.trim()
    if (normalized.isBlank()) return null
    val base = normalized.substringBefore("·").trim()
    return titleToTemplate
        .asSequence()
        .filter { (title, template) -> template != AnglePlacementTemplate.FREE && title.isNotBlank() }
        .sortedByDescending { (title, _) -> title.length }
        .firstOrNull { (title, _) ->
            base.equals(title.trim(), ignoreCase = true) ||
                normalized.startsWith(title.trim(), ignoreCase = true)
        }
        ?.second
}

/** Resuelve y memoriza los títulos localizados de las plantillas de ángulos para [locale]. */
@Composable
internal fun rememberAngleTemplateTitles(locale: Locale): List<Pair<String, AnglePlacementTemplate>> {
    val configuration = LocalConfiguration.current
    val resources = LocalContext.current.resources
    return remember(locale, configuration, resources) {
        angleTemplateTitles(resources)
    }
}

internal fun angleTemplateTitles(resources: android.content.res.Resources): List<Pair<String, AnglePlacementTemplate>> =
    AnglePlacementTemplate.values().map { template ->
        resources.getString(template.titleRes) to template
    }

/**
 * Acción de barra superior que abre el selector de plantillas (editores sin menú de desbordamiento).
 *
 * Usa el icono accesible ya existente y anuncia la plantilla activa en el estado semántico. El
 * diálogo vive en este composable porque solo hay una acción por superficie: no hay dos estados ni
 * un segundo `BackHandler` (cerrar el diálogo nunca descarta el borrador).
 */
@Composable
internal fun AnglePlacementTemplateAction(
    template: AnglePlacementTemplate,
    onTemplateChange: (AnglePlacementTemplate) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val actionLabel = stringResource(R.string.angle_template_action)
    val activeLabel = stringResource(
        R.string.angle_template_dialog_active,
        stringResource(template.titleRes),
    )
    IconButton(
        onClick = { open = true },
        modifier = modifier
            .size(Spacing.xxxl)
            .testTag(ANGLE_PLACEMENT_TEMPLATE_ACTION_TAG)
            .semantics {
                contentDescription = actionLabel
                stateDescription = activeLabel
            },
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_ruler),
            contentDescription = null,
        )
    }
    if (open) {
        AnglePlacementTemplateDialog(
            template = template,
            onTemplateChange = onTemplateChange,
            onDismiss = { open = false },
        )
    }
}

/**
 * Selector ligero de plantillas de colocación.
 *
 * Muestra la plantilla activa y **solo su** guía A/B/C completa (con encuadre y límites) en una
 * columna desplazable; las demás opciones son sus nombres cortos. Elegir otra opción vuelve arriba
 * para que el detalle recién activado quede a la vista: sin ese desplazamiento se podía marcar una
 * fila de más abajo y no ver cómo cambió la guía. El desplazamiento solo ocurre tras una elección
 * explícita distinta de la activa, nunca al componer ni al abrir.
 *
 * Solo devuelve la elección: no coloca puntos ni toca el borrador, y cerrarlo no descarta nada.
 * Cada opción es una fila seleccionable de 48dp como mínimo con estado accesible.
 */
@Composable
internal fun AnglePlacementTemplateDialog(
    template: AnglePlacementTemplate,
    onTemplateChange: (AnglePlacementTemplate) -> Unit,
    onDismiss: () -> Unit,
) {
    // Estado de desplazamiento del detalle (el botón de cierre vive fuera y siempre se alcanza).
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(ANGLE_PLACEMENT_TEMPLATE_DIALOG_TAG),
        title = { Text(stringResource(R.string.angle_template_dialog_title)) },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = Spacing.xxxl)
                    .testTag(ANGLE_PLACEMENT_TEMPLATE_CLOSE_TAG),
            ) {
                Text(stringResource(R.string.angle_template_dialog_close))
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(scrollState),
            ) {
                Text(
                    text = stringResource(
                        R.string.angle_template_dialog_active,
                        stringResource(template.titleRes),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = Spacing.sm),
                )
                // Solo la guía ACTIVA se despliega: la lista de opciones son ocho nombres cortos y el
                // detalle no se multiplica por siete. Los límites 2D van junto a esa misma guía.
                val activeGuide = template.guide
                if (activeGuide == null) {
                    Text(
                        text = stringResource(R.string.angle_template_free_guide),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = stringResource(
                            R.string.angle_template_landmarks_abc,
                            stringResource(activeGuide.landmarkA),
                            stringResource(activeGuide.landmarkB),
                            stringResource(activeGuide.landmarkC),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(activeGuide.setup),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (template.readingFormula == AngleReadingFormula.DIRECT && template.autoAxis == AngleAutoAxis.NONE) {
                    Text(
                        text = stringResource(R.string.angle_template_notice_angle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.xs),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.mobility_experimental_notice_body),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.xs),
                    )
                }
                Spacer(modifier = Modifier.height(Spacing.sm))
                AnglePlacementTemplate.values().forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = Spacing.xxxl)
                            .selectable(
                                selected = option == template,
                                role = Role.RadioButton,
                                onClick = {
                                    if (option != template) {
                                        onTemplateChange(option)
                                        // La guía activa está ARRIBA: tras marcar una opción de
                                        // más abajo se vuelve a ella para que el detalle
                                        // actualizado quede a la vista. Nunca se desplaza al
                                        // componer, al abrir ni al re-marcar la activa.
                                        scope.launch { scrollState.animateScrollTo(0) }
                                    }
                                },
                            )
                            .testTag(anglePlacementTemplateOptionTag(option.key))
                            .padding(vertical = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == template, onClick = null)
                        Text(
                            text = stringResource(option.titleRes),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = Spacing.sm),
                        )
                    }
                }
                if (template.readingFormula == AngleReadingFormula.DIRECT && template.autoAxis == AngleAutoAxis.NONE) {
                    Text(
                        text = stringResource(R.string.angle_template_notice_no_inference),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.sm),
                    )
                }
            }
        },
    )
}
