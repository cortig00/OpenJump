package com.openjump.app.ui.encoder

import com.openjump.app.data.export.EncoderSamplesCsvWriter
import com.openjump.app.encoder.EncoderSample
import com.openjump.app.encoder.MetricPoint
import com.openjump.app.encoder.ObservationKind
import com.openjump.app.tracking.ImagePoint
import com.openjump.app.tracking.TrackingStatus
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Comportamiento JVM de la publicación en caché del CSV de muestras: nombres únicos aunque dos
 * entregas caigan en el mismo milisegundo, ficheros ya cerrados (`.part` → `.csv`) y poda acotada
 * que sólo toca sus propios CSV terminados. Ejercita el mismo método que usa la entrega real
 * ([EncoderSamplesCsvExport.publishShareFile]) sobre un directorio temporal, sin Android.
 */
class EncoderSamplesCsvExportTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val cacheDir: File
        get() = File(temporaryFolder.root, EncoderSamplesCsvExport.CACHE_DIRECTORY)

    private fun sample(
        ordinal: Int,
        frameIndex: Int = ordinal,
        velocityX: Double? = 0.5,
        velocityY: Double? = -1.25,
    ) = EncoderSample(
        ordinal = ordinal,
        frameIndex = frameIndex,
        sourcePtsUs = 1_000_000L + ordinal * 33_333L,
        physicalTimeUs = 1_000_000L + ordinal * 33_333L,
        rawPixelPoint = ImagePoint(120.5, 240.25),
        rawMetricPoint = MetricPoint(0.125, -0.75),
        smoothedMetricPoint = MetricPoint(0.125, -0.75),
        velocityXMps = velocityX,
        velocityYMps = velocityY,
        confidence = 0.9,
        trackingStatus = TrackingStatus.TRACKING,
        observationKind = ObservationKind.MEASURED,
        fitResidualM = 0.0015,
        gapBeforeUs = null,
    )

    private fun expectedCsv(samples: List<EncoderSample>): String =
        StringBuilder().also { EncoderSamplesCsvWriter.write(samples, it) }.toString()

    private fun publishedFiles(): List<File> = cacheDir.listFiles().orEmpty().toList()

    @Test
    fun `two shares in a row get unique names and each keeps its own bytes`() {
        val firstSamples = listOf(sample(ordinal = 0), sample(ordinal = 1))
        val secondSamples = listOf(sample(ordinal = 0, velocityX = -3.5), sample(ordinal = 1), sample(ordinal = 2))

        // Sin espera entre ambas: si el nombre dependiera del reloj, la segunda pisaría a la primera.
        val first = EncoderSamplesCsvExport.publishShareFile(temporaryFolder.root, firstSamples)
        val second = EncoderSamplesCsvExport.publishShareFile(temporaryFolder.root, secondSamples)

        assertNotEquals("Publicación repetida reutilizó el nombre", first.name, second.name)
        assertTrue(first.isFile)
        assertTrue(second.isFile)
        assertTrue(first.name.endsWith(".csv"))
        assertTrue(second.name.endsWith(".csv"))

        // Los bytes del primer CSV siguen intactos tras la segunda publicación (nadie los reescribe).
        assertArrayEquals(
            expectedCsv(firstSamples).toByteArray(Charsets.UTF_8),
            first.readBytes(),
        )
        assertArrayEquals(
            expectedCsv(secondSamples).toByteArray(Charsets.UTF_8),
            second.readBytes(),
        )

        // Nada queda a medio escribir ni en staging cuando la publicación termina.
        assertTrue(publishedFiles().none { it.name.endsWith(".part") })
        assertEquals(2, publishedFiles().size)
    }

    @Test
    fun `invalid input publishes nothing and keeps the previous valid export`() {
        val previous = EncoderSamplesCsvExport.publishShareFile(temporaryFolder.root, listOf(sample(ordinal = 0)))
        assertTrue(previous.isFile)

        // Sesión sin muestras: ni fichero publicado ni cabecera suelta.
        assertThrows(IllegalArgumentException::class.java) {
            EncoderSamplesCsvExport.publishShareFile(temporaryFolder.root, emptyList())
        }
        // Muestra con un número no finito: el preflight del escritor la rechaza.
        assertThrows(IllegalArgumentException::class.java) {
            EncoderSamplesCsvExport.publishShareFile(
                temporaryFolder.root,
                listOf(sample(ordinal = 0, velocityY = Double.NaN)),
            )
        }

        // La entrada inválida tampoco poda la copia válida anterior ni deja restos de staging.
        assertTrue(previous.isFile)
        assertEquals(listOf(previous.name), publishedFiles().map { it.name }.sorted())
    }

    @Test
    fun `pruning keeps only its own capped CSVs and never removes unrelated entries`() {
        assertTrue(cacheDir.mkdirs())
        val otherFlowCsv = File(cacheDir, "other-export.csv").apply { writeText("otro flujo") }
        val inProgressPart = File(cacheDir, "openjump_encoder_samples_stale.part").apply { writeText("sin cerrar") }
        val nestedDirectory = File(cacheDir, "nested").apply { mkdirs() }
        // Copias propias antiguas con marcas de tiempo crecientes para que el orden sea inequívoco.
        val stale = (0 until 4).map { index ->
            File(cacheDir, "openjump_encoder_samples_stale$index.csv").apply {
                writeText("antigua$index")
                setLastModified(1_000L + index)
            }
        }

        val published = EncoderSamplesCsvExport.publishShareFile(temporaryFolder.root, listOf(sample(ordinal = 0)))

        val own = publishedFiles()
            .filter { it.isFile && it.name.startsWith("openjump_encoder_samples_") && it.name.endsWith(".csv") }
        assertEquals(EncoderSamplesCsvExport.MAX_CACHED_FILES, own.size)
        assertTrue(published in own)
        // Se conservan las dos copias propias más recientes y se podan las más antiguas.
        assertFalse(stale[0].exists())
        assertFalse(stale[1].exists())
        assertTrue(stale[2].isFile)
        assertTrue(stale[3].isFile)

        // Ajenos a este producto: otro CSV, un `.part` propio sin cerrar y un directorio.
        assertEquals("otro flujo", otherFlowCsv.readText())
        assertTrue(inProgressPart.isFile)
        assertTrue(nestedDirectory.isDirectory)

        // El fichero recién publicado ocupa una de las plazas de poda y no se borra aunque otro
        // CSV propio tenga una marca de tiempo más reciente.
        val newer = File(cacheDir, "openjump_encoder_samples_newer.csv").apply {
            writeText("más reciente")
            setLastModified(System.currentTimeMillis() + 60_000L)
        }
        EncoderSamplesCsvExport.pruneSharedFiles(cacheDir, 1, published)
        assertTrue(published.isFile)
        assertFalse(newer.isFile)

        // Con `keep = 0` se podan todos los CSV propios y sigue sin tocarse nada más.
        EncoderSamplesCsvExport.pruneSharedFiles(cacheDir, 0)
        assertTrue(own.none { it.exists() })
        assertTrue(otherFlowCsv.isFile)
        assertTrue(inProgressPart.isFile)
        assertTrue(nestedDirectory.isDirectory)
    }
}
