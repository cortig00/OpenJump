package com.openjump.app.angles

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot

/** Fórmula clínica usada para convertir el ángulo interior ∠ABC ∈ [0°, 180°] al valor del protocolo. */
enum class AngleReadingFormula {
    /** Lectura directa del ángulo interior ∠ABC en [0°, 180°]. */
    DIRECT,

    /** Ángulo suplementario (180° − ∠ABC), habitual cuando la extensión neutra forma 180°. */
    SUPPLEMENTARY_180,

    /** Desplazamiento desde una postura neutra a 90° hacia ángulos mayores (∠ABC − 90°), referencia fija en A. */
    EXCESS_OVER_90,

    /** Desplazamiento desde una postura neutra a 90° hacia ángulos mayores (∠ABC − 90°), referencia fija en C. */
    EXCESS_OVER_90_FROM_C,

    /** Desplazamiento desde una postura neutra a 90° hacia ángulos menores (90° − ∠ABC). */
    DEFICIT_BELOW_90,

    /**
     * Extensión de rodilla en supino (cadera–rodilla–tobillo): 180° − ∠ABC con signo según la
     * posición de la rodilla respecto a la línea cadera–tobillo (déficit positivo, hiperextensión negativa).
     */
    KNEE_EXTENSION_SIGNED,

    /**
     * Test de Thomas modificado (horizontal de camilla–cadera–rodilla): ángulo respecto a la horizontal
     * hacia los pies, positivo por encima de la camilla y negativo por debajo.
     */
    MODIFIED_THOMAS_SIGNED,
}

/** Cualificador clínico de lectura cuando el ángulo tiene dirección respecto a la postura neutra. */
enum class AngleClinicalQualifier {
    NONE,
    HYPEREXTENSION,
    ABOVE_HORIZONTAL,
    BELOW_HORIZONTAL,
}

/** Resultado clínico derivado de un ángulo interior medido. */
data class AngleClinicalReading(
    val rawInteriorDegrees: Double,
    val displayDegrees: Double,
    val mobilityValue: Double,
    val qualifier: AngleClinicalQualifier = AngleClinicalQualifier.NONE,
)

/** Referencia automática de gravedad/camilla para colocar y mantener el punto A alineado al vértice B. */
enum class AngleAutoAxis {
    NONE,
    VERTICAL_DOWN,
    VERTICAL_UP,
    HORIZONTAL_TOWARD_C,
}

/** Cálculo clínico puro sobre coordenadas en píxeles de presentación (+x derecha, +y abajo). */
object AngleClinicalMath {

    private const val ZERO_SNAP_EPSILON_DEG = 0.05
    private const val COLLINEAR_EPSILON = 1e-6
    private const val MIN_ARM_LENGTH_PX = 24.0
    private const val PREFERRED_MIN_ARM_PX = 36.0

    fun evaluate(
        markers: AngleMarkers,
        rawInteriorDegrees: Double,
        formula: AngleReadingFormula,
    ): AngleClinicalReading {
        if (!rawInteriorDegrees.isFinite()) {
            return AngleClinicalReading(rawInteriorDegrees, 0.0, 0.0)
        }
        val raw = rawInteriorDegrees.coerceIn(0.0, 180.0)
        return when (formula) {
            AngleReadingFormula.DIRECT -> AngleClinicalReading(
                rawInteriorDegrees = raw,
                displayDegrees = raw,
                mobilityValue = raw,
            )

            AngleReadingFormula.SUPPLEMENTARY_180 -> {
                val clinical = (180.0 - raw).coerceIn(0.0, 180.0)
                AngleClinicalReading(
                    rawInteriorDegrees = raw,
                    displayDegrees = clinical,
                    mobilityValue = clinical,
                )
            }

            AngleReadingFormula.EXCESS_OVER_90,
            AngleReadingFormula.EXCESS_OVER_90_FROM_C,
            -> {
                val clinical = (raw - 90.0).coerceIn(0.0, 90.0)
                AngleClinicalReading(
                    rawInteriorDegrees = raw,
                    displayDegrees = clinical,
                    mobilityValue = clinical,
                )
            }

            AngleReadingFormula.DEFICIT_BELOW_90 -> {
                val clinical = (90.0 - raw).coerceIn(0.0, 90.0)
                AngleClinicalReading(
                    rawInteriorDegrees = raw,
                    displayDegrees = clinical,
                    mobilityValue = clinical,
                )
            }

            AngleReadingFormula.KNEE_EXTENSION_SIGNED -> evaluateKneeExtension(markers, raw)

            AngleReadingFormula.MODIFIED_THOMAS_SIGNED -> evaluateModifiedThomas(markers, raw)
        }
    }

    fun evaluate(
        angle: Angle,
        formula: AngleReadingFormula,
    ): AngleClinicalReading? {
        val measured = angle.measurement as? AngleMeasurement.Measured ?: return null
        return evaluate(angle.markers, measured.degrees, formula)
    }

    private fun evaluateKneeExtension(
        markers: AngleMarkers,
        rawInteriorDegrees: Double,
    ): AngleClinicalReading {
        val deficit = (180.0 - rawInteriorDegrees).coerceIn(0.0, 180.0)
        if (deficit <= ZERO_SNAP_EPSILON_DEG) {
            return AngleClinicalReading(rawInteriorDegrees, 0.0, 0.0)
        }
        val a = markers.a
        val b = markers.b
        val c = markers.c
        val dxAC = c.x - a.x
        val dyAC = c.y - a.y
        val isHyperextended = if (abs(dxAC) > abs(dyAC) && abs(dxAC) > COLLINEAR_EPSILON) {
            val t = (b.x - a.x) / dxAC
            if (t in 0.0..1.0) {
                val lineY = a.y + t * dyAC
                b.y > lineY + COLLINEAR_EPSILON
            } else {
                false
            }
        } else {
            false
        }
        return if (isHyperextended) {
            AngleClinicalReading(
                rawInteriorDegrees = rawInteriorDegrees,
                displayDegrees = -deficit,
                mobilityValue = 0.0,
                qualifier = AngleClinicalQualifier.HYPEREXTENSION,
            )
        } else {
            AngleClinicalReading(
                rawInteriorDegrees = rawInteriorDegrees,
                displayDegrees = deficit,
                mobilityValue = deficit,
            )
        }
    }

    private fun evaluateModifiedThomas(
        markers: AngleMarkers,
        rawInteriorDegrees: Double,
    ): AngleClinicalReading {
        val a = markers.a
        val b = markers.b
        val c = markers.c
        val dxAB = a.x - b.x
        val dyAB = a.y - b.y
        val dxCB = c.x - b.x
        val dyCB = c.y - b.y
        val lenAB = hypot(dxAB, dyAB)
        val lenCB = hypot(dxCB, dyCB)
        if (lenAB <= COLLINEAR_EPSILON || lenCB <= COLLINEAR_EPSILON) {
            return AngleClinicalReading(rawInteriorDegrees, rawInteriorDegrees, rawInteriorDegrees)
        }
        // Si A quedó en el lado opuesto a C (p. ej. hacia la cabeza), usamos el rayo reflejado
        // hacia los pies para medir siempre el ángulo agudo respecto a la camilla en el lado del muslo.
        val sameHorizontalSide = (dxAB * dxCB) >= 0.0
        val rx = if (sameHorizontalSide) dxAB else -dxAB
        val ry = if (sameHorizontalSide) dyAB else -dyAB
        val orientedMeasure = AngleGeometry.measure(AnglePoint(b.x + rx, b.y + ry), b, c)
        val mag = ((orientedMeasure as? AngleMeasurement.Measured)?.degrees ?: rawInteriorDegrees)
            .coerceIn(0.0, 180.0)
        if (mag <= ZERO_SNAP_EPSILON_DEG) {
            return AngleClinicalReading(rawInteriorDegrees, 0.0, 0.0)
        }
        val ux = rx / lenAB
        val uy = ry / lenAB
        val vx = dxCB / lenCB
        val vy = dyCB / lenCB
        val cross = ux * vy - uy * vx
        val isBelowHorizontal = when {
            ux > COLLINEAR_EPSILON -> cross > COLLINEAR_EPSILON
            ux < -COLLINEAR_EPSILON -> cross < -COLLINEAR_EPSILON
            else -> c.y > b.y + COLLINEAR_EPSILON
        }
        return if (isBelowHorizontal) {
            AngleClinicalReading(
                rawInteriorDegrees = rawInteriorDegrees,
                displayDegrees = -mag,
                mobilityValue = 0.0,
                qualifier = AngleClinicalQualifier.BELOW_HORIZONTAL,
            )
        } else {
            AngleClinicalReading(
                rawInteriorDegrees = rawInteriorDegrees,
                displayDegrees = mag,
                mobilityValue = mag,
                qualifier = AngleClinicalQualifier.ABOVE_HORIZONTAL,
            )
        }
    }

    /**
     * Calcula el punto A de referencia sobre el eje automático a partir del vértice B (y opcionalmente
     * el extremo distal C), garantizando siempre A != B incluso cerca de los bordes de la imagen.
     */
    fun computeAutoAxisPoint(
        axis: AngleAutoAxis,
        vertexB: AnglePoint,
        referenceC: AnglePoint?,
        imageWidth: Double,
        imageHeight: Double,
    ): AnglePoint? {
        if (axis == AngleAutoAxis.NONE || !vertexB.isFinite) return null
        val safeW = imageWidth.coerceAtLeast(100.0)
        val safeH = imageHeight.coerceAtLeast(100.0)
        val cDist = referenceC?.takeIf { it.isFinite }?.let { hypot(it.x - vertexB.x, it.y - vertexB.y) }
        val armLength = (cDist ?: (minOf(safeW, safeH) * 0.22)).coerceAtLeast(PREFERRED_MIN_ARM_PX)

        return when (axis) {
            AngleAutoAxis.NONE -> null

            AngleAutoAxis.VERTICAL_DOWN -> {
                val maxEdge = safeH - 1.0
                val yCandidate = (vertexB.y + armLength).coerceAtMost(maxEdge)
                val y = if (yCandidate - vertexB.y >= MIN_ARM_LENGTH_PX) yCandidate else vertexB.y + MIN_ARM_LENGTH_PX
                AnglePoint(vertexB.x, y)
            }

            AngleAutoAxis.VERTICAL_UP -> {
                val yCandidate = (vertexB.y - armLength).coerceAtLeast(1.0)
                val y = if (vertexB.y - yCandidate >= MIN_ARM_LENGTH_PX) yCandidate else vertexB.y - MIN_ARM_LENGTH_PX
                AnglePoint(vertexB.x, y)
            }

            AngleAutoAxis.HORIZONTAL_TOWARD_C -> {
                val dir = when {
                    referenceC != null && referenceC.isFinite && abs(referenceC.x - vertexB.x) > 1e-3 ->
                        if (referenceC.x >= vertexB.x) 1.0 else -1.0
                    vertexB.x < safeW * 0.5 -> 1.0
                    else -> -1.0
                }
                val maxEdge = (safeW - 1.0).coerceAtLeast(1.0)
                val xCandidate = (vertexB.x + dir * armLength).coerceIn(1.0, maxEdge)
                val x = if (abs(xCandidate - vertexB.x) >= MIN_ARM_LENGTH_PX) {
                    xCandidate
                } else {
                    vertexB.x + dir * MIN_ARM_LENGTH_PX
                }
                AnglePoint(x, vertexB.y)
            }
        }
    }

    /** `true` si el segmento B→A sigue alineado con el eje automático dentro de [toleranceDegrees]. */
    fun isAlignedWithAutoAxis(
        pointA: AnglePoint,
        vertexB: AnglePoint,
        axis: AngleAutoAxis,
        toleranceDegrees: Double = 1.5,
    ): Boolean {
        if (axis == AngleAutoAxis.NONE || !pointA.isFinite || !vertexB.isFinite) return false
        val dx = pointA.x - vertexB.x
        val dy = pointA.y - vertexB.y
        val len = hypot(dx, dy)
        if (len <= COLLINEAR_EPSILON) return false
        val ux = dx / len
        val uy = dy / len
        val dot = when (axis) {
            AngleAutoAxis.NONE -> return false
            AngleAutoAxis.VERTICAL_DOWN -> uy
            AngleAutoAxis.VERTICAL_UP -> -uy
            AngleAutoAxis.HORIZONTAL_TOWARD_C -> abs(ux)
        }.coerceIn(-1.0, 1.0)
        val deg = Math.toDegrees(acos(dot))
        return deg <= toleranceDegrees
    }
}
