package com.openjump.app.data.mobility

import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Marca del documento de evaluaciones de movilidad (envoltorio v1). */
internal const val MOBILITY_FILE_FORMAT: String = "openjump.mobility"

/** Versión del envoltorio v1 del documento de evaluaciones de movilidad. */
internal const val MOBILITY_FILE_VERSION: Int = 1

/** Tope de filas: al alcanzarlo se rechaza el guardado; nunca se desaloja una fila existente. */
internal const val MAX_MOBILITY_EVALUATIONS: Int = 2000

/** Tope del documento completo en bytes: se comprueba antes de leer y antes de escribir. */
internal const val MAX_MOBILITY_FILE_BYTES: Long = 4L * 1024L * 1024L

/**
 * Error de este almacén: documento ilegible, versión desconocida, tope alcanzado o colisión de id.
 *
 * Es un [IOException] porque describe un fallo de almacenamiento, no un dato inválido del llamante
 * (eso sigue siendo [IllegalArgumentException] de [MobilityEvaluation.validate]). Nunca se captura
 * para devolver un éxito parcial: sube al llamante tal cual.
 */
class MobilityStoreException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Envoltorio v1 del documento. Sin valores por defecto: un documento al que le falte `format` o
 * `version` **no** se acepta como v1 (no se "repara" un JSON incompleto).
 */
@Serializable
internal data class MobilityEnvelope(
    val format: String,
    val version: Int,
    val evaluations: List<MobilityEvaluation>,
)

/**
 * Formato de fichero anterior a Room 15. En producción [ImportMobilityV1] solo llama a [load]
 * al abrir la base. Los métodos de escritura permiten reproducir los ficheros de origen en pruebas.
 * Las operaciones actuales de la aplicación y sus copias usan las filas de Room.
 *
 * Garantías de la API de fichero original:
 * - **Serialización de acceso.** Todas las operaciones pasan por un [Mutex] y corren en
 *   [Dispatchers.IO]; no hay dos escrituras concurrentes ni una lectura mezclada con una escritura.
 * - **Escritura atómica.** El documento se escribe entero en un temporal del **mismo directorio** y
 *   se publica con `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`. El temporal propio se borra si
 *   el movimiento no llegó a ocurrir; si el sistema no soporta el movimiento atómico se falla, nunca
 *   se degrada a una escritura no atómica. No hay `fsync`: la garantía es de atomicidad del nombre.
 * - **Validación al releer.** Cada fila se valida ([MobilityEvaluation.validate]) y los ids deben ser
 *   únicos; un documento inválido lanza [MobilityStoreException] y se deja **intacto en disco**.
 *   Nunca se "arregla" ni se descarta en silencio.
 * - **Topes.** [MAX_MOBILITY_EVALUATIONS] filas y [MAX_MOBILITY_FILE_BYTES] bytes. Al superarlos se
 *   lanza [MobilityStoreException]; jamás se desaloja una fila existente para hacer sitio.
 * - **Orden.** Las filas se guardan de más reciente a más antigua (`createdAt` descendente y, para
 *   empates, `id` ascendente), así que [history] devuelve lo más reciente primero sin reordenar.
 */
class MobilityEvaluationStore(private val file: File) {

    private val mutex = Mutex()
    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = false
        isLenient = false
        allowSpecialFloatingPointValues = false
        allowTrailingComma = false
        allowComments = false
        prettyPrint = false
    }

    /** Evaluaciones del dueño exacto, la más reciente primero. No incluye las de otros atletas. */
    suspend fun history(owner: MobilityOwner): List<MobilityEvaluation> = withContext(Dispatchers.IO) {
        mutex.withLock { load().evaluations.filter { it.owner == owner } }
    }

    /**
     * Guarda [evaluation] validándola primero.
     *
     * Es **idempotente** por id: volver a guardar el mismo id con el mismo contenido no escribe y no
     * duplica la fila. El mismo id con contenido distinto es una colisión y lanza
     * [MobilityStoreException] sin tocar el documento. Un dato inválido lanza
     * [IllegalArgumentException] antes de leer o escribir nada.
     */
    suspend fun save(evaluation: MobilityEvaluation): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            evaluation.validate()
            val current = load()
            val existing = current.evaluations.firstOrNull { it.id == evaluation.id }
            if (existing != null) {
                if (existing == evaluation) return@withLock
                throw MobilityStoreException(
                    "Mobility evaluation id collision for ${evaluation.id}",
                )
            }
            if (current.evaluations.size >= MAX_MOBILITY_EVALUATIONS) {
                throw MobilityStoreException(
                    "Mobility store is full ($MAX_MOBILITY_EVALUATIONS evaluations)",
                )
            }
            write(current.evaluations + evaluation)
        }
    }

    /**
     * Borra la evaluación [id] **sólo** si pertenece al dueño [owner].
     *
     * Devuelve `true` si la borró y `false` si no había ninguna fila con ese id para ese dueño
     * exacto (id inexistente o de otro atleta), en cuyo caso el documento no se reescribe.
     */
    suspend fun delete(owner: MobilityOwner, id: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = load()
            val remaining = current.evaluations.filterNot { it.id == id && it.owner == owner }
            if (remaining.size == current.evaluations.size) return@withLock false
            write(remaining)
            true
        }
    }

    /**
     * Borra **todas** las evaluaciones del atleta [athleteId], sea cual sea su `createdAt`.
     *
     * Es la limpieza de datos del dueño cuando el atleta se elimina de forma permanente: el dueño
     * exacto del almacén es el par `athleteId` + `athleteCreatedAt`, y un atleta recreado puede
     * compartir el id numérico con otra fecha, así que aquí se filtra **sólo por id** para no dejar
     * filas huérfanas de ninguna generación de ese atleta.
     *
     * Devuelve cuántas filas se borraron. Si no había ninguna, devuelve `0` y **no reescribe** el
     * documento. Un id no positivo es un error del llamante ([IllegalArgumentException]) y un
     * documento ilegible sigue lanzando [MobilityStoreException] sin tocarse en disco.
     */
    suspend fun deleteForAthlete(athleteId: Long): Int = withContext(Dispatchers.IO) {
        require(athleteId > 0L) { "athleteId must be positive: $athleteId" }
        mutex.withLock {
            val current = load()
            val remaining = current.evaluations.filterNot { it.owner.athleteId == athleteId }
            val removed = current.evaluations.size - remaining.size
            if (removed == 0) return@withLock 0
            write(remaining)
            removed
        }
    }

    /** Lee y valida el documento; un fichero ausente es un almacén vacío, no un error. */
    internal fun load(): MobilityEnvelope {
        if (!file.exists()) {
            return MobilityEnvelope(MOBILITY_FILE_FORMAT, MOBILITY_FILE_VERSION, emptyList())
        }
        if (file.length() > MAX_MOBILITY_FILE_BYTES) {
            throw MobilityStoreException("Mobility store exceeds $MAX_MOBILITY_FILE_BYTES bytes")
        }
        val bytes = file.readBytes()
        if (bytes.size.toLong() > MAX_MOBILITY_FILE_BYTES) {
            throw MobilityStoreException("Mobility store exceeds $MAX_MOBILITY_FILE_BYTES bytes")
        }
        val text = String(bytes, StandardCharsets.UTF_8)
        val envelope = try {
            json.decodeFromString(MobilityEnvelope.serializer(), text)
        } catch (error: SerializationException) {
            throw MobilityStoreException("Mobility store is not readable JSON v1", error)
        } catch (error: IllegalArgumentException) {
            throw MobilityStoreException("Mobility store is not readable JSON v1", error)
        }
        if (envelope.format != MOBILITY_FILE_FORMAT) {
            throw MobilityStoreException("Unexpected mobility store format")
        }
        if (envelope.version != MOBILITY_FILE_VERSION) {
            throw MobilityStoreException("Unsupported mobility store version: ${envelope.version}")
        }
        if (envelope.evaluations.size > MAX_MOBILITY_EVALUATIONS) {
            throw MobilityStoreException("Too many legacy mobility evaluations")
        }
        val ids = HashSet<String>(envelope.evaluations.size)
        for (evaluation in envelope.evaluations) {
            if (!ids.add(evaluation.id)) {
                throw MobilityStoreException("Duplicated mobility evaluation id: ${evaluation.id}")
            }
            try {
                evaluation.validate()
            } catch (error: IllegalArgumentException) {
                throw MobilityStoreException("Invalid persisted mobility evaluation", error)
            }
        }
        return envelope
    }

    /** Publica [evaluations] en orden canónico, comprobando el tope de bytes **antes** de escribir. */
    private fun write(evaluations: List<MobilityEvaluation>) {
        val canonical = evaluations.sortedWith(
            compareByDescending<MobilityEvaluation> { it.createdAt }.thenBy { it.id },
        )
        val envelope = MobilityEnvelope(MOBILITY_FILE_FORMAT, MOBILITY_FILE_VERSION, canonical)
        val bytes = json.encodeToString(MobilityEnvelope.serializer(), envelope)
            .toByteArray(StandardCharsets.UTF_8)
        if (bytes.size.toLong() > MAX_MOBILITY_FILE_BYTES) {
            throw MobilityStoreException("Mobility store exceeds $MAX_MOBILITY_FILE_BYTES bytes")
        }
        writeAtomically(bytes)
    }

    /** Temporal propio en el mismo directorio + `ATOMIC_MOVE`; nunca una escritura no atómica. */
    private fun writeAtomically(bytes: ByteArray) {
        val target = file.absoluteFile
        val directory = target.parentFile
            ?: throw MobilityStoreException("Mobility store file has no parent directory")
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw MobilityStoreException("Mobility store directory is not usable")
        }
        val temporary = File(directory, "${target.name}.${UUID.randomUUID()}.tmp")
        try {
            Files.write(temporary.toPath(), bytes)
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (error: AtomicMoveNotSupportedException) {
                throw MobilityStoreException("Atomic move is not supported for the mobility store", error)
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }
}
