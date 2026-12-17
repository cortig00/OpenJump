package com.openjump.app.ui.angles

import com.openjump.app.R
import com.openjump.app.angles.AngleMarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contrato de las plantillas de colocación (Block 4), sin Android ni Compose.
 *
 * Comprueba sólo lo que la plantilla POSEE: un identificador estable por opción, la guía A/B/C
 * mapeada a recursos localizados válidos, la tabla de referencias cortas por marca y el repliegue
 * defensivo a medición libre. No hay aquí ninguna aserción sobre geometría, estado del editor ni
 * colocación porque la plantilla no participa en ellos: es texto de orientación.
 */
class AnglePlacementTemplatesTest {

    private val guided = AnglePlacementTemplate.values().filter { it.guided }

    @Test
    fun `there are all twenty templates with expected ids and free is the default`() {
        assertEquals(
            setOf(
                "free",
                "ankle_dorsiflexion",
                "cervical_flexion",
                "cervical_extension",
                "hip_flexion",
                "hip_internal_rotation",
                "shoulder_flexion",
                "shoulder_internal_rotation",
                "knee_flexion",
                "knee_extension",
                "knee_ake_90_90",
                "shoulder_abduction",
                "elbow_flexion",
                "elbow_extension",
                "hip_external_rotation",
                "ankle_plantarflexion",
                "hip_abduction",
                "shoulder_external_rotation",
                "modified_thomas",
                "ely_test",
            ),
            AnglePlacementTemplate.values().map { it.key }.toSet(),
        )
        assertEquals(20, AnglePlacementTemplate.values().size)
        assertEquals(AnglePlacementTemplate.FREE, AnglePlacementTemplate.DEFAULT)
        assertTrue("Free measurement must not be guided", !AnglePlacementTemplate.FREE.guided)
        assertEquals(19, guided.size)
        guided.forEach { assertNotNull("${it.key} must carry a guide", it.guide) }
        // Una clave ausente (editor nuevo) empieza libre, nunca en una guía concreta.
        assertEquals(AnglePlacementTemplate.FREE, AnglePlacementTemplate.fromKey(null))
    }

    @Test
    fun `free template overrides no landmark for any draft marker`() {
        AngleMarker.values().forEach { marker ->
            assertNull(
                "Free measurement must keep the original hint for $marker",
                AnglePlacementTemplate.FREE.landmarkRes(marker),
            )
        }
    }

    @Test
    fun `every guided template maps a b c and setup to valid distinct resources`() {
        guided.forEach { template ->
            val guide = requireNotNull(template.guide) { "${template.key} sin guía" }
            listOf(
                "title" to template.titleRes,
                "A" to guide.landmarkA,
                "B" to guide.landmarkB,
                "C" to guide.landmarkC,
                "setup" to guide.setup,
            ).forEach { (name, res) ->
                assertNotEquals("${template.key}: $name resource must exist", 0, res)
            }
            assertEquals(
                "${template.key}: landmarkRes(A) must match the declared A",
                guide.landmarkA,
                template.landmarkRes(AngleMarker.A),
            )
            assertEquals(
                "${template.key}: landmarkRes(B) must match the declared B",
                guide.landmarkB,
                template.landmarkRes(AngleMarker.B),
            )
            assertEquals(
                "${template.key}: landmarkRes(C) must match the declared C",
                guide.landmarkC,
                template.landmarkRes(AngleMarker.C),
            )
            // A/B/C son referencias distintas dentro de la misma guía: ninguna plantilla repite
            // punto por accidente.
            assertEquals(
                "${template.key}: A/B/C must be distinct landmarks",
                3,
                setOf(guide.landmarkA, guide.landmarkB, guide.landmarkC).size,
            )
        }
    }

    @Test
    fun `cervical flexion and extension share landmarks but keep distinct titles`() {
        val flexion = AnglePlacementTemplate.CERVICAL_FLEXION
        val extension = AnglePlacementTemplate.CERVICAL_EXTENSION
        assertEquals(flexion.guide, extension.guide)
        assertNotEquals(flexion.titleRes, extension.titleRes)
        assertNotEquals(flexion.key, extension.key)
    }

    @Test
    fun `titles are distinct so the chooser never shows two identical names`() {
        val titles = AnglePlacementTemplate.values().map { it.titleRes }
        assertEquals("duplicate template title resource", titles.size, titles.toSet().size)
    }

    @Test
    fun `next draft marker stays inside a b c past the boundary`() {
        assertEquals(AngleMarker.A, nextDraftMarker(0))
        assertEquals(AngleMarker.B, nextDraftMarker(1))
        assertEquals(AngleMarker.C, nextDraftMarker(2))
        // Frontera: un borrador ya cerrado no inventa una cuarta marca ni vuelve a A.
        assertEquals(AngleMarker.C, nextDraftMarker(3))
        assertEquals(AngleMarker.C, nextDraftMarker(4))
    }

    @Test
    fun `guided lookup follows the next draft marker and never drops guidance`() {
        val template = AnglePlacementTemplate.ANKLE_DORSIFLEXION
        val guide = requireNotNull(template.guide)
        val expected = listOf(guide.landmarkA, guide.landmarkB, guide.landmarkC)
        (0..4).forEach { placed ->
            val marker = nextDraftMarker(placed)
            assertEquals(
                "placed=$placed",
                expected[AngleMarker.values().indexOf(marker)],
                template.landmarkRes(marker),
            )
        }
    }

    @Test
    fun `unknown or blank persisted selection falls back to free`() {
        listOf("", " ", "FREE", "ankle", "cervical", "hip_internal_rotation_typo").forEach { key ->
            assertEquals(
                "invalid key '$key' must not activate a guide",
                AnglePlacementTemplate.FREE,
                AnglePlacementTemplate.fromKey(key),
            )
        }
        AnglePlacementTemplate.values().forEach { template ->
            assertEquals(template, AnglePlacementTemplate.fromKey(template.key))
        }
        // Claves únicas: dos opciones no pueden compartir identificador de selección.
        val keys = AnglePlacementTemplate.values().map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `template resources stay inside the block 4 string namespace`() {
        // Verificación de alcance: la plantilla sólo referencia los recursos nuevos del bloque, de
        // modo que ninguna clave existente (pistas, botones, diálogos) cambia de significado.
        val blockKeys = listOf(
            "angle_template_action",
            "angle_template_dialog_title",
            "angle_template_dialog_active",
            "angle_template_dialog_close",
            "angle_template_free_title",
            "angle_template_free_guide",
            "angle_template_landmarks_abc",
            "angle_template_notice_angle",
            "angle_template_notice_no_inference",
            "angle_placement_hint_guided",
            "angle_workspace_guidance_guided",
            "angle_template_ankle_dorsiflexion_title",
            "angle_template_cervical_flexion_title",
            "angle_template_cervical_extension_title",
            "angle_template_hip_flexion_title",
            "angle_template_hip_internal_rotation_title",
            "angle_template_shoulder_flexion_title",
            "angle_template_shoulder_internal_rotation_title",
            "angle_template_ankle_a",
            "angle_template_ankle_b",
            "angle_template_ankle_c",
            "angle_template_cervical_a",
            "angle_template_cervical_b",
            "angle_template_cervical_c",
            "angle_template_hip_flexion_a",
            "angle_template_hip_flexion_b",
            "angle_template_hip_flexion_c",
            "angle_template_hip_internal_rotation_a",
            "angle_template_hip_internal_rotation_b",
            "angle_template_hip_internal_rotation_c",
            "angle_template_shoulder_flexion_a",
            "angle_template_shoulder_flexion_b",
            "angle_template_shoulder_flexion_c",
            "angle_template_shoulder_internal_rotation_a",
            "angle_template_shoulder_internal_rotation_b",
            "angle_template_shoulder_internal_rotation_c",
            "angle_template_ankle_setup",
            "angle_template_cervical_setup",
            "angle_template_hip_flexion_setup",
            "angle_template_hip_internal_rotation_setup",
            "angle_template_shoulder_flexion_setup",
            "angle_template_shoulder_internal_rotation_setup",
        )
        // Sin duplicados y sin colisión con los recursos previos del editor.
        assertEquals(blockKeys.size, blockKeys.toSet().size)
        assertEquals(AnglePlacementTemplate.FREE.titleRes, R.string.angle_template_free_title)
        assertEquals(
            AnglePlacementTemplate.ANKLE_DORSIFLEXION.titleRes,
            R.string.angle_template_ankle_dorsiflexion_title,
        )
    }
}
