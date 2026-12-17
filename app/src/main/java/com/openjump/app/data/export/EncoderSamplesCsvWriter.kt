package com.openjump.app.data.export

import com.openjump.app.encoder.EncoderSample
import java.io.BufferedWriter
import java.io.Writer

/**
 * Escritor CSV de las muestras **almacenadas** de una sesión de encoder.
 *
 * Una fila por muestra guardada, en el orden canónico de `ordinal` ascendente y sin
 * reconstrucción: no se remuestrea, no se reindexa por FPS nominal, no se redecodifica el vídeo y
 * no se redondean decimales. Las muestras `MISSING` también ocupan su fila con los campos
 * derivados vacíos, de modo que el consumidor ve exactamente lo que quedó persistido.
 *
 * Cada celda pasa por [CsvDataExportWriter.cell], el endurecedor común del proyecto: valores
 * `Double` con punto decimal y representación exacta de ida y vuelta, enteros de tiempo como
 * `Long` (sin pasar por `Double`, así que `source_pts_us` conserva los valores por encima de
 * 2^53 y los PTS con signo), nulos como celda vacía. Nunca se rellena con ceros un dato ausente.
 *
 * Sólo se exportan muestras: ni metadatos privados, ni atleta, ni notas, ni el URI del vídeo.
 * `source_pts_us` es el sello de tiempo de origen tal cual se almacenó (en capturas en vivo puede
 * ser el sello de captura, no un PTS del contenedor de vídeo); la cabecera es fija y no se
 * reinterpreta ni se renombra aquí.
 */
object EncoderSamplesCsvWriter {

    /**
     * Cabecera y orden ordinal de columnas. Es un contrato público: consumidores externos dependen
     * del nombre y de la posición exacta de cada columna.
     */
    val header: List<String> = listOf(
        "ordinal",
        "frame_index",
        "source_pts_us",
        "physical_time_us",
        "raw_pixel_x",
        "raw_pixel_y",
        "smoothed_metric_x_m",
        "smoothed_metric_y_m",
        "velocity_x_mps",
        "velocity_y_mps",
        "confidence",
        "tracking_status",
        "observation_kind",
        "fit_residual_m",
        "gap_before_us",
    )

    private const val LINE_SEPARATOR = "\r\n"
    private const val BUFFER_CHARS = 8 * 1024

    /**
     * Escribe cabecera y filas en [out] sin cerrarlo (si es un [Writer] se interpone un buffer
     * propio y se hace `flush`; un [Appendable] se usa tal cual).
     *
     * Antes de emitir nada se comprueba que todos los campos numéricos opcionales sean finitos:
     * con un valor no finito se propaga [IllegalArgumentException] y el destino queda intacto, así
     * que el llamante nunca publica un CSV parcial. Las filas se producen de una en una; esta pieza
     * no retiene el texto completo de la sesión.
     */
    fun write(samples: List<EncoderSample>, out: Appendable) {
        preflight(samples)
        val target = if (out is Writer) BufferedWriter(out, BUFFER_CHARS) else out
        target.append(headerLine()).append(LINE_SEPARATOR)
        for (sample in samples.sortedBy { it.ordinal }) {
            target.append(row(sample)).append(LINE_SEPARATOR)
        }
        if (target is BufferedWriter) target.flush()
    }

    /** Rechaza la sesión completa si algún número opcional no es finito (nunca rellena con ceros). */
    private fun preflight(samples: List<EncoderSample>) {
        for (sample in samples) {
            requireFinite(sample.rawPixelPoint?.x)
            requireFinite(sample.rawPixelPoint?.y)
            requireFinite(sample.smoothedMetricPoint?.x)
            requireFinite(sample.smoothedMetricPoint?.y)
            requireFinite(sample.velocityXMps)
            requireFinite(sample.velocityYMps)
            requireFinite(sample.confidence)
            requireFinite(sample.fitResidualM)
        }
    }

    private fun requireFinite(value: Double?) {
        if (value != null && !value.isFinite()) throw IllegalArgumentException("CSV value must be finite")
    }

    private fun headerLine(): String = header.joinToString(",", transform = CsvDataExportWriter::cell)

    /**
     * Fila de una muestra. El orden de los argumentos es el de [header]: la posición cruda del
     * píxel, las posiciones suavizadas y las velocidades derivadas se mantienen separadas, y los
     * tiempos viajan como enteros exactos.
     */
    private fun row(sample: EncoderSample): String = listOf<Any?>(
        sample.ordinal,
        sample.frameIndex,
        sample.sourcePtsUs,
        sample.physicalTimeUs,
        sample.rawPixelPoint?.x,
        sample.rawPixelPoint?.y,
        sample.smoothedMetricPoint?.x,
        sample.smoothedMetricPoint?.y,
        sample.velocityXMps,
        sample.velocityYMps,
        sample.confidence,
        sample.trackingStatus.name,
        sample.observationKind.name,
        sample.fitResidualM,
        sample.gapBeforeUs,
    ).joinToString(",", transform = CsvDataExportWriter::cell)
}
