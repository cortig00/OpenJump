package com.openjump.app.data.mobility

import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.Serializable

/** Versión del protocolo de medición que describe cada evaluación persistida. */
private const val PROTOCOL_V1 = 1
const val MOBILITY_PROTOCOL_VERSION: Int = PROTOCOL_V1

/** Tope de longitud de las notas libres de una evaluación ([MobilityEvaluation.notes]). */
const val MAX_MOBILITY_NOTES: Int = 400

/** Agrupación anatómica para navegar y filtrar las pruebas de movilidad. */
enum class MobilityRegion {
    ANKLE,
    KNEE,
    HIP,
    SHOULDER,
    ELBOW;

    fun tests(): List<MobilityTest> = MobilityTest.entries.filter { it.region == this }
}

/**
 * Prueba bilateral de movilidad del MVP y su escala **declarada**.
 *
 * La escala es un presupuesto de forma, no una norma ni un baremo: no hay aquí percentiles, ni
 * valores de referencia por edad, sexo o deporte. [maxValue] sólo acota qué número puede guardarse
 * (`0..50` cm en la prueba de tobillo contra pared y `0..180` grados en las dos goniometrías).
 *
 * Las pruebas son **bilaterales** (lado izquierdo y derecho) y se miden siempre con el mismo
 * material y la misma posición; por eso la evaluación guarda un valor por lado y no un agregado.
 * Si un lado no se midió, se guarda `null`; jamás se imputa ni se copia del otro lado.
 */
@Serializable
enum class MobilityTest(val maxValue: Double, val region: MobilityRegion) {
    /**
     * ANKLE_LUNGE: rodilla al frente hacia la pared, pie apoyado y talón en el suelo, cinta métrica
     * entre el dedo del pie y la pared en cm. Es una **distancia** con protocolo de medida
     * (Chisholm et al., PMC3484905): un número mayor significa más desplazamiento de la tibia.
     */
    ANKLE_LUNGE(50.0, MobilityRegion.ANKLE),

    /**
     * HIP_FLEXION: flexión activa de cadera en supino, rodilla doblada, goniómetro en grados y
     * pelvis estable. Protocolo local exploratorio, pendiente de validación.
     */
    HIP_FLEXION(180.0, MobilityRegion.HIP),

    /**
     * SHOULDER_FLEXION: flexión activa de hombro en supino, goniómetro en grados, codo recto y
     * tronco/costillas estables. Protocolo local exploratorio, pendiente de validación.
     */
    SHOULDER_FLEXION(180.0, MobilityRegion.SHOULDER),

    KNEE_FLEXION(180.0, MobilityRegion.KNEE),
    KNEE_EXTENSION(180.0, MobilityRegion.KNEE),
    KNEE_AKE_90_90(180.0, MobilityRegion.KNEE),
    SHOULDER_ABDUCTION(180.0, MobilityRegion.SHOULDER),
    ELBOW_FLEXION(180.0, MobilityRegion.ELBOW),
    ELBOW_EXTENSION(180.0, MobilityRegion.ELBOW),
    HIP_INTERNAL_ROTATION(180.0, MobilityRegion.HIP),
    HIP_EXTERNAL_ROTATION(180.0, MobilityRegion.HIP),
    ANKLE_PLANTARFLEXION(180.0, MobilityRegion.ANKLE),
    HIP_ABDUCTION(180.0, MobilityRegion.HIP),
    SHOULDER_EXTERNAL_ROTATION(180.0, MobilityRegion.SHOULDER),
    SHOULDER_INTERNAL_ROTATION(180.0, MobilityRegion.SHOULDER),
    MODIFIED_THOMAS(180.0, MobilityRegion.HIP),
    ELY_TEST(180.0, MobilityRegion.KNEE);

    val isAngular: Boolean get() = this != ANKLE_LUNGE

    /**
     * Sólo acepta un número **finito** dentro de `0..[maxValue]`.
     *
     * `0.0` es una medición explícita y válida: el cero es un valor medido, no una ausencia. La
     * ausencia se representa con `null` en [MobilityReading], nunca con el cero.
     */
    fun accepts(value: Double): Boolean = value.isFinite() && value >= 0.0 && value <= maxValue
}

/** Rutina inicial por defecto para evaluaciones completas (el usuario puede activar el resto de los 17 tests). */
val DEFAULT_MOBILITY_ROUTINE: List<MobilityTest> = listOf(
    MobilityTest.ANKLE_LUNGE,
    MobilityTest.HIP_FLEXION,
    MobilityTest.SHOULDER_FLEXION,
)

/**
 * Dueño de una evaluación: el **par exacto** que identifica al atleta.
 *
 * `athleteId` solo no basta (un id puede reutilizarse tras un borrado o una restauración), y el
 * nombre no sirve como identidad porque se puede editar: por eso no se copia ningún nombre ni dato
 * descriptivo. Una evaluación pertenece a un dueño sólo si ambos campos coinciden; dos atletas con
 * el mismo id y distinto `athleteCreatedAt` son dueños distintos.
 */
@Serializable
data class MobilityOwner(val athleteId: Long, val athleteCreatedAt: Long)

/**
 * Una fila de la rutina bilateral: qué prueba se hizo y qué se midió en cada lado.
 *
 * - `left` y `right` son independientes: se admite una medición unilateral (`right = null`).
 * - Ambos `null` es una **fila de plan**: la prueba estaba prevista en la rutina y no se midió. No
 *   es un cero ni un valor imputado, y por sí sola no basta para guardar una evaluación.
 * - `0.0` es una medición real y se distingue de `null` en la serialización (`explicitNulls`).
 */
@Serializable
data class MobilityReading(
    val test: MobilityTest,
    val left: Double? = null,
    val right: Double? = null,
)

/**
 * Evaluación de movilidad de un atleta en un instante: la rutina completa con sus mediciones.
 *
 * Contrato de forma (lo comprueba [validate], que no repara ni rellena nada):
 * - [id] es un UUID canónico estable de la evaluación (minúsculas, con guiones): es la clave de
 *   idempotencia del guardado y no se regenera al reescribir la misma evaluación;
 * - [owner] identifica al atleta por el par exacto ([MobilityOwner]);
 * - [createdAt] es un instante positivo en milisegundos UTC;
 * - [readings] conserva el **orden de la rutina** y no admite una prueba repetida; debe contener al
 *   menos una medición real (un lado no `null` y dentro de rango);
 * - [notes] es texto libre acotado a [MAX_MOBILITY_NOTES];
 * - [protocolVersion] es la versión del protocolo con el que se midió (hoy [MOBILITY_PROTOCOL_VERSION]).
 */
@Serializable
data class MobilityEvaluation(
    val id: String,
    val owner: MobilityOwner,
    val createdAt: Long,
    val readings: List<MobilityReading>,
    val notes: String = "",
    // El documento v1 podía omitir este campo. Su significado debe permanecer fijo.
    val protocolVersion: Int = PROTOCOL_V1,
) {
    /**
     * Valida la evaluación completa **sin repararla**: o la devuelve tal cual, o lanza
     * [IllegalArgumentException] en la primera violación.
     *
     * No ordena [readings], no rellena lados ausentes y no toca [notes]: cualquier valor que entre
     * es exactamente el que se va a persistir. Se invoca al guardar y al releer del disco, de modo
     * que una fila inválida nunca se presenta como medición válida.
     */
    fun validate(): MobilityEvaluation {
        require(isCanonicalMobilityId(id)) {
            "Mobility evaluation id must be a canonical lowercase UUID"
        }
        require(owner.athleteId > 0) { "Mobility owner athleteId must be positive" }
        require(owner.athleteCreatedAt > 0) { "Mobility owner athleteCreatedAt must be positive" }
        require(createdAt > 0) { "Mobility evaluation createdAt must be positive" }
        require(protocolVersion == PROTOCOL_V1) {
            "Unsupported mobility protocol version: $protocolVersion"
        }
        val seenTests = HashSet<MobilityTest>(readings.size)
        var measuredSides = 0
        for (reading in readings) {
            require(seenTests.add(reading.test)) { "Duplicated mobility test: ${reading.test}" }
            reading.left?.let { value ->
                require(reading.test.accepts(value)) {
                    "Mobility ${reading.test} left value out of range: $value"
                }
                measuredSides++
            }
            reading.right?.let { value ->
                require(reading.test.accepts(value)) {
                    "Mobility ${reading.test} right value out of range: $value"
                }
                measuredSides++
            }
        }
        require(measuredSides > 0) {
            "Mobility evaluation must contain at least one measured side"
        }
        require(notes.length <= MAX_MOBILITY_NOTES) {
            "Mobility notes exceed $MAX_MOBILITY_NOTES characters"
        }
        return this
    }
}

/** `true` sólo para un UUID canónico en minúsculas con guiones (la forma de [UUID.toString]). */
internal fun isCanonicalMobilityId(id: String): Boolean {
    if (id.length != 36) return false
    val parsed = runCatching { UUID.fromString(id) }.getOrNull() ?: return false
    return parsed.toString() == id
}

/**
 * Evaluación anterior comparable de [current], o `null` si no hay ninguna.
 *
 * "Anterior" es **estrictamente** anterior en el tiempo y del **mismo** dueño exacto, la misma
 * versión de protocolo y la **misma rutina** (el conjunto de pruebas seleccionadas coincide; un
 * lado ausente no se imputa ni se compara como si se hubiera medido). No se compara ningún valor:
 * esta función sólo elige la fila y nunca calcula diferencias.
 *
 * Cuando hay varias candidatas con el mismo [MobilityEvaluation.createdAt] gana el [MobilityEvaluation.id]
 * mayor, de modo que el resultado es determinista e independiente del orden de [history].
 */
fun previousMobilityEvaluation(
    current: MobilityEvaluation,
    history: List<MobilityEvaluation>,
): MobilityEvaluation? {
    val currentTests = current.selectedTests()
    var best: MobilityEvaluation? = null
    for (candidate in history) {
        if (candidate.owner != current.owner) continue
        if (candidate.protocolVersion != current.protocolVersion) continue
        if (candidate.createdAt >= current.createdAt) continue
        if (candidate.selectedTests() != currentTests) continue
        val previousBest = best
        if (previousBest == null || compareMobilityRecency(candidate, previousBest) > 0) {
            best = candidate
        }
    }
    return best
}

/** Conjunto de pruebas seleccionadas (sin orden y sin mirar qué lados se midieron). */
private fun MobilityEvaluation.selectedTests(): Set<MobilityTest> {
    val tests = HashSet<MobilityTest>(readings.size)
    for (reading in readings) tests.add(reading.test)
    return tests
}

/** Orden de recencia: `createdAt` y, para empates, `id`. */
private fun compareMobilityRecency(
    left: MobilityEvaluation,
    right: MobilityEvaluation,
): Int {
    val byTime = left.createdAt.compareTo(right.createdAt)
    return if (byTime != 0) byTime else left.id.compareTo(right.id)
}

/**
 * Lee una medición escrita a mano en un campo de texto para [test], o `null` si no es utilizable.
 *
 * Es un análisis **decimal estricto y completo**: el texto entero debe ser dígitos ASCII con, como
 * mucho, el separador decimal de [locale] (`12`, `12.5` en `Locale.US`, `12,5` en `Locale.GERMANY`).
 * Se rechaza cualquier otra cosa —agrupaciones de miles (`1.234`, `1,234`), exponentes (`1e2`),
 * `NaN`/`Infinity`, ceros a la izquierda de otro formato numérico, dígitos no ASCII (`٣`), signos
 * (`-3`, `+3`), separador sin dígitos antes o después (`12.`, `.5`, `12..5`)— y un texto en blanco.
 *
 * El resultado además debe ser finito y estar en la escala de la prueba ([MobilityTest.accepts]);
 * fuera de rango devuelve `null` en lugar de recortar. `0` devuelve `0.0`, que es una medición
 * válida y **no** equivale a "sin medir" (eso es `null`). No se usa la configuración regional por
 * defecto del dispositivo: sólo se interpreta el separador de [locale].
 */
fun parseMobilityInput(text: String, test: MobilityTest, locale: Locale): Double? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
    var digits = 0
    var separators = 0
    var digitsAfterSeparator = 0
    for (character in trimmed) {
        when {
            character in '0'..'9' -> {
                digits++
                if (separators > 0) digitsAfterSeparator++
            }

            character == separator -> {
                separators++
                if (separators > 1 || digits == 0) return null
            }

            else -> return null
        }
    }
    if (digits == 0) return null
    if (separators == 1 && digitsAfterSeparator == 0) return null
    val normalized = if (separator == '.') trimmed else trimmed.replace(separator, '.')
    val value = normalized.toDoubleOrNull() ?: return null
    if (!value.isFinite()) return null
    return if (test.accepts(value)) value else null
}
