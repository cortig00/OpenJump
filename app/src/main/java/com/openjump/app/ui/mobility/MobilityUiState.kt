package com.openjump.app.ui.mobility

import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.data.mobility.parseMobilityInput
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * Helpers puros de la pantalla de movilidad: estado de un campo, lecturas a partir del texto
 * escrito y formato de los valores ya medidos.
 *
 * No hay aquí estado de Compose, ni acceso a disco, ni conversión de unidades: el MVP guarda el
 * número tal y como se midió (cm en la prueba de tobillo y grados en las dos goniometrías), y la UI
 * sólo muestra qué lado está medido. Un campo en blanco es "sin medir" (`null`), nunca `0`.
 */
enum class MobilitySide { LEFT, RIGHT }

/** Estado de un campo de texto: sin medir, con un número utilizable, o con texto no válido. */
sealed interface MobilityFieldState {
    /** Campo vacío: el lado no se midió. No es un cero. */
    data object Blank : MobilityFieldState

    /** Texto ya interpretado por [parseMobilityInput] dentro de la escala de la prueba. */
    data class Valid(val value: Double) : MobilityFieldState

    /** Texto no vacío que no es un número utilizable: el usuario ve el error y no se guarda. */
    data object Invalid : MobilityFieldState
}

/** Interpreta [text] para [test] con el separador decimal de [locale]; en blanco es [MobilityFieldState.Blank]. */
fun mobilityFieldState(text: String, test: MobilityTest, locale: Locale): MobilityFieldState =
    if (text.isBlank()) {
        MobilityFieldState.Blank
    } else {
        parseMobilityInput(text, test, locale)
            ?.let { MobilityFieldState.Valid(it) }
            ?: MobilityFieldState.Invalid
    }

/** Texto (izquierda, derecha) de cada prueba incluida en la rutina. */
fun mobilityInputs(
    left: Map<MobilityTest, String>,
    right: Map<MobilityTest, String>,
): Map<MobilityTest, Pair<String, String>> =
    MobilityTest.entries.associateWith { test -> (left[test] ?: "") to (right[test] ?: "") }

/** Clave de un lado concreto de una prueba (para la omisión explícita). */
fun mobilitySideTag(test: MobilityTest, side: MobilitySide): String = "${test.name}:${side.name}"

/** Lee un conjunto de etiquetas [mobilitySideTag]; las desconocidas se ignoran. */
fun mobilityParseSideTags(tags: String): Set<Pair<MobilityTest, MobilitySide>> {
    val parsed = HashSet<Pair<MobilityTest, MobilitySide>>()
    for (tag in tags.split(',')) {
        if (tag.isBlank()) continue
        val parts = tag.split(':')
        if (parts.size != 2) continue
        val test = MobilityTest.entries.firstOrNull { it.name == parts[0] } ?: continue
        val side = MobilitySide.entries.firstOrNull { it.name == parts[1] } ?: continue
        parsed.add(test to side)
    }
    return parsed
}

/** Serializa el conjunto de lados omitidos en el orden del protocolo (estado estable y guardable). */
fun mobilityEncodeSideTags(omitted: Set<Pair<MobilityTest, MobilitySide>>): String {
    val tags = ArrayList<String>(omitted.size)
    for (test in MobilityTest.entries) {
        for (side in MobilitySide.entries) {
            if (omitted.contains(test to side)) tags.add(mobilitySideTag(test, side))
        }
    }
    return tags.joinToString(",")
}

/**
 * Lados no vacíos pero no interpretables de las pruebas incluidas, en orden de protocolo.
 *
 * Un lado marcado como **No medido** ([omitted]) nunca se valida: la omisión explícita manda sobre
 * cualquier texto que hubiera quedado escrito, de modo que un número ilegible no bloquea un lado que
 * el usuario ha declarado sin medir.
 */
fun mobilityInvalidFields(
    included: Collection<MobilityTest>,
    inputs: Map<MobilityTest, Pair<String, String>>,
    locale: Locale,
    omitted: Set<Pair<MobilityTest, MobilitySide>> = emptySet(),
): List<Pair<MobilityTest, MobilitySide>> {
    val invalid = ArrayList<Pair<MobilityTest, MobilitySide>>()
    for (test in MobilityTest.entries) {
        if (test !in included) continue
        val (leftText, rightText) = inputs[test] ?: ("" to "")
        if (omitted.contains(test to MobilitySide.LEFT)) {
            // Omitido explícitamente: no es un error de texto, es una ausencia declarada.
        } else if (mobilityFieldState(leftText, test, locale) is MobilityFieldState.Invalid) {
            invalid.add(test to MobilitySide.LEFT)
        }
        if (omitted.contains(test to MobilitySide.RIGHT)) {
            // Ídem en el lado derecho.
        } else if (mobilityFieldState(rightText, test, locale) is MobilityFieldState.Invalid) {
            invalid.add(test to MobilitySide.RIGHT)
        }
    }
    return invalid
}

/**
 * Filas que se guardarían para la rutina seleccionada, en el orden del protocolo.
 *
 * Un lado en blanco, no interpretable o marcado como **No medido** queda como `null` (sin medir); no
 * se imputa ni se copia del otro lado. Debe usarse junto a [mobilityCanSave]: un texto no válido no
 * se convierte en medición.
 */
fun mobilityReadings(
    included: Collection<MobilityTest>,
    inputs: Map<MobilityTest, Pair<String, String>>,
    locale: Locale,
    omitted: Set<Pair<MobilityTest, MobilitySide>> = emptySet(),
): List<MobilityReading> = MobilityTest.entries.filter { it in included }.map { test ->
    val (leftText, rightText) = inputs[test] ?: ("" to "")
    MobilityReading(
        test = test,
        left = mobilitySideValue(leftText, test, locale, omitted.contains(test to MobilitySide.LEFT)),
        right = mobilitySideValue(rightText, test, locale, omitted.contains(test to MobilitySide.RIGHT)),
    )
}

/** Valor de un lado: la omisión explícita gana siempre y se traduce en ausencia (`null`). */
private fun mobilitySideValue(
    text: String,
    test: MobilityTest,
    locale: Locale,
    omitted: Boolean,
): Double? = if (omitted) {
    null
} else {
    (mobilityFieldState(text, test, locale) as? MobilityFieldState.Valid)?.value
}

/** `true` si alguna fila de [readings] tiene al menos un lado realmente medido. */
fun mobilityHasMeasurement(readings: List<MobilityReading>): Boolean =
    readings.any { it.left != null || it.right != null }

/**
 * Guarda del formulario: rutina no vacía, ningún texto no válido y al menos un lado medido.
 *
 * Es la misma condición que valida [com.openjump.app.data.mobility.MobilityEvaluation.validate] en
 * el almacén, así que la UI no puede prometer un guardado que el dato rechazaría.
 */
fun mobilityCanSave(
    included: Collection<MobilityTest>,
    inputs: Map<MobilityTest, Pair<String, String>>,
    locale: Locale,
    omitted: Set<Pair<MobilityTest, MobilitySide>> = emptySet(),
): Boolean = included.isNotEmpty() &&
    mobilityInvalidFields(included, inputs, locale, omitted).isEmpty() &&
    mobilityHasMeasurement(mobilityReadings(included, inputs, locale, omitted))

/**
 * Decimales con los que se muestra cada prueba, fijos para toda la app.
 *
 * La cinta métrica del tobillo se anota con una décima (cm); las dos goniometrías, en grados
 * enteros. El número de decimales no depende del valor: `8` y `8,0` son la misma medida y la UI
 * debe mostrarla siempre igual, también en la comparación.
 */
fun mobilityDisplayDecimals(test: MobilityTest): Int = if (test == MobilityTest.ANKLE_LUNGE) 1 else 0

/**
 * Separador entre el número y su unidad: un espacio para la cinta métrica (`8.0 cm`) y ninguno
 * para los grados (`90°`), que se leen pegados al número en toda la app.
 *
 * La unidad llega ya resuelta por la UI (recurso traducido), así que esto es texto puro y se puede
 * probar sin Android. Se usa igual en el resumen, en las lecturas y en la comparación: el espacio
 * nunca se decide en el catálogo de cadenas, que sólo concatena `%1$s%2$s`.
 */
fun mobilityUnitSuffix(test: MobilityTest, unit: String): String =
    if (test == MobilityTest.ANKLE_LUNGE) " $unit" else unit

/**
 * Número medido con EXACTAMENTE [decimals] decimales, redondeo HALF_UP y el separador decimal de
 * [locale], sin agrupación de miles.
 *
 * El cero redondeado se muestra como cero (`0`, `0.0`), nunca como `-0.0`: un residuo por debajo de
 * la precisión mostrada no convierte una medición en negativa.
 */
fun formatMobilityValue(value: Double, locale: Locale, decimals: Int): String {
    val fractionDigits = decimals.coerceAtLeast(0)
    val format = mobilityNumberFormat(locale, fractionDigits)
    if (!value.isFinite()) return format.format(value)
    return format.format(mobilityRounded(BigDecimal.valueOf(value), fractionDigits))
}

/**
 * Diferencia con signo entre dos mediciones de la misma prueba y lado (actual menos anterior).
 *
 * Se resta, se redondea a los mismos [decimals] que se muestran y sólo entonces se decide el signo:
 * un delta que redondea a cero se muestra sin signo (`0` o `0.0`), nunca `-0.0`. Sólo tiene sentido
 * cuando ambos lados se midieron; el llamante no la calcula si falta uno. No hay umbral, norma ni
 * porcentaje: es la resta de lo que el propio usuario anotó.
 */
fun formatMobilityDifference(current: Double, previous: Double, locale: Locale, decimals: Int): String {
    val fractionDigits = decimals.coerceAtLeast(0)
    if (!current.isFinite() || !previous.isFinite()) {
        return formatMobilityValue(current - previous, locale, fractionDigits)
    }
    val delta = mobilityRounded(
        BigDecimal.valueOf(current).subtract(BigDecimal.valueOf(previous)),
        fractionDigits,
    )
    val sign = when (delta.signum()) {
        1 -> "+"
        -1 -> "-"
        else -> ""
    }
    val magnitude = if (delta.signum() == 0) {
        BigDecimal.ZERO.setScale(fractionDigits)
    } else {
        delta.abs()
    }
    return sign + mobilityNumberFormat(locale, fractionDigits).format(magnitude)
}

/** Redondeo decimal exacto (HALF_UP) y cero canónico: nunca `-0.0`. */
private fun mobilityRounded(value: BigDecimal, fractionDigits: Int): BigDecimal =
    value.setScale(fractionDigits, RoundingMode.HALF_UP).let { rounded ->
        if (rounded.signum() == 0) BigDecimal.ZERO.setScale(fractionDigits) else rounded
    }

private data class MobilityFormatKey(val locale: Locale, val fractionDigits: Int)

private val mobilityFormatCache = ThreadLocal.withInitial { HashMap<MobilityFormatKey, NumberFormat>() }

/** Formato de medida: [fractionDigits] fijas, sin agrupar, separadores del locale. */
private fun mobilityNumberFormat(locale: Locale, fractionDigits: Int): NumberFormat =
    mobilityFormatCache.get()!!.getOrPut(MobilityFormatKey(locale, fractionDigits)) {
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = fractionDigits
            maximumFractionDigits = fractionDigits
            isGroupingUsed = false
            roundingMode = RoundingMode.HALF_UP
        }
    }

/** Historial del dueño de más reciente a más antiguo; en empate de instante, por id ascendente. */
fun sortMobilityHistory(evaluations: List<MobilityEvaluation>): List<MobilityEvaluation> =
    evaluations.sortedWith(compareByDescending<MobilityEvaluation> { it.createdAt }.thenBy { it.id })

// ---------------------------------------------------------------------------------------------
// Pasos del borrador: ajuste de pruebas, una prueba por paso y resumen final.
// ---------------------------------------------------------------------------------------------

/** Página 0 del borrador: elegir las pruebas (y congelarlas) antes de medir. */
const val MOBILITY_SETUP_PAGE: Int = 0

/** Número total de páginas: ajuste + una por prueba + resumen. */
fun mobilityPageCount(testCount: Int): Int = testCount.coerceAtLeast(0) + 2

/** Índice de la página de resumen (la última). */
fun mobilitySummaryPage(testCount: Int): Int = testCount.coerceAtLeast(0) + 1

/**
 * Prueba de la página [page], o `null` en el ajuste y en el resumen.
 *
 * `order` es la rutina ya congelada, en el orden del protocolo: una prueba por paso, nunca un
 * formulario largo con las tres a la vez.
 */
fun mobilityPageTest(order: List<MobilityTest>, page: Int): MobilityTest? =
    if (page in 1..order.size) order[page - 1] else null

/**
 * Posición `1 de N` que se anuncia en una página de prueba, o `null` fuera de las páginas de medida.
 */
fun mobilityStepNumber(order: List<MobilityTest>, page: Int): Int? =
    if (page in 1..order.size) page else null

/**
 * Error de validación de la página actual, acotado a su prueba.
 *
 * Es la misma interpretación estricta de [parseMobilityInput] que usará el guardado, pero sólo del
 * paso visible: no se adelanta el error de un paso que el usuario todavía no ha abierto.
 */
fun mobilityStepInvalid(
    order: List<MobilityTest>,
    page: Int,
    inputs: Map<MobilityTest, Pair<String, String>>,
    locale: Locale,
    omitted: Set<Pair<MobilityTest, MobilitySide>> = emptySet(),
): List<Pair<MobilityTest, MobilitySide>> {
    val test = mobilityPageTest(order, page) ?: return emptyList()
    return mobilityInvalidFields(listOf(test), inputs, locale, omitted)
}

/** `true` si se puede avanzar desde la página [page] sin reparar ni imputar nada. */
fun mobilityCanContinue(
    order: List<MobilityTest>,
    page: Int,
    inputs: Map<MobilityTest, Pair<String, String>>,
    locale: Locale,
    omitted: Set<Pair<MobilityTest, MobilitySide>> = emptySet(),
): Boolean = when {
    page == MOBILITY_SETUP_PAGE -> order.isNotEmpty()
    mobilityPageTest(order, page) != null ->
        mobilityStepInvalid(order, page, inputs, locale, omitted).isEmpty()
    else -> false
}

/**
 * Comparación de un lado concreto contra la evaluación anterior más reciente que **sí midió** ese
 * lado de esa prueba.
 *
 * Reglas (sin normas, sin umbrales y sin porcentajes):
 * - sólo el **mismo dueño exacto** y la **misma versión de protocolo**;
 * - estrictamente anterior a [current] en el orden `createdAt` + `id`;
 * - la candidata tiene que tener esa prueba con ese lado medido (`!= null`), así que una rutina
 *   distinta o un lado omitido no se comparan como si valieran cero;
 * - entre varias candidatas gana la más reciente.
 *
 * No exige que la rutina completa coincida: comparar un lado no depende de qué otras pruebas se
 * hicieran ese día. Para la referencia de rutina idéntica se sigue usando `previousMobilityEvaluation`.
 */
fun previousMobilitySideValue(
    current: MobilityEvaluation,
    history: List<MobilityEvaluation>,
    test: MobilityTest,
    side: MobilitySide,
): MobilitySidePoint? {
    var best: MobilitySidePoint? = null
    for (candidate in history) {
        if (candidate.id == current.id) continue
        if (candidate.owner != current.owner) continue
        if (candidate.protocolVersion != current.protocolVersion) continue
        if (!candidate.isOlderThan(current)) continue
        val reading = candidate.readings.firstOrNull { it.test == test } ?: continue
        val value = if (side == MobilitySide.LEFT) reading.left else reading.right
        if (value == null) continue
        if (best == null || candidate.createdAt > best.createdAt ||
            (candidate.createdAt == best.createdAt && candidate.id > best.evaluationId)
        ) {
            best = MobilitySidePoint(candidate.id, candidate.createdAt, value)
        }
    }
    return best
}

/** Punto de comparación: qué evaluación, cuándo y con qué valor medido en un lado concreto. */
data class MobilitySidePoint(
    val evaluationId: String,
    val createdAt: Long,
    val value: Double,
)

/** Comparación de una fila y un lado del detalle: lo actual y lo anterior (cada uno puede faltar). */
data class MobilitySideComparison(
    val test: MobilityTest,
    val side: MobilitySide,
    val current: Double?,
    val previous: MobilitySidePoint?,
)

/** Comparaciones por prueba y lado de [current], en el orden de la rutina guardada. */
fun mobilitySideComparisons(
    current: MobilityEvaluation,
    history: List<MobilityEvaluation>,
): List<MobilitySideComparison> {
    val comparisons = ArrayList<MobilitySideComparison>(current.readings.size * 2)
    for (reading in current.readings) {
        for (side in MobilitySide.entries) {
            comparisons.add(
                MobilitySideComparison(
                    test = reading.test,
                    side = side,
                    current = if (side == MobilitySide.LEFT) reading.left else reading.right,
                    previous = previousMobilitySideValue(current, history, reading.test, side),
                ),
            )
        }
    }
    return comparisons
}

/** Orden estricto `createdAt` + `id`: una evaluación nunca se compara consigo misma ni con una posterior. */
private fun MobilityEvaluation.isOlderThan(other: MobilityEvaluation): Boolean =
    createdAt < other.createdAt || (createdAt == other.createdAt && id < other.id)
