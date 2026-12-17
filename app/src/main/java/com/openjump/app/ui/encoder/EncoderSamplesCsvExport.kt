package com.openjump.app.ui.encoder

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.openjump.app.R
import com.openjump.app.data.export.EncoderSamplesCsvWriter
import com.openjump.app.encoder.EncoderSample
import com.openjump.app.ui.settings.runDataExportOperation
import com.openjump.app.ui.theme.Spacing
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sólo se exporta lo que está almacenado: sin muestras no hay entrada de menú ni reconstrucción.
 */
internal fun hasExportableSamples(samples: List<EncoderSample>): Boolean = samples.isNotEmpty()

/**
 * Entrega del CSV de muestras del encoder: flujo directo al destino, caché privada acotada y
 * diálogo común.
 *
 * Se exporta **sólo** el CSV, escrito muestra a muestra sobre el `Writer` de destino: ni el vídeo,
 * ni la base de datos, ni la raíz de la caché. La sesión nunca se materializa como `String` ni como
 * `ByteArray` completa. El `FileProvider` no declara rutas ajenas y cada `Intent` concede lectura
 * de una única URI ya cerrada y publicada.
 */
object EncoderSamplesCsvExport {
    /** Tipo de contenido del documento y del `Intent`: siempre `text/csv`. */
    const val MIME_TYPE: String = "text/csv"

    /**
     * Subdirectorio propio bajo `cacheDir` publicado en `@xml/file_paths` (una sola `cache-path`).
     * Es el único directorio de caché que este flujo expone; el resto no tiene ruta declarada.
     */
    const val CACHE_DIRECTORY: String = "shared-encoder-samples"

    /** Nombre sugerido en el selector SAF: genérico y sin datos personales ni del atleta. */
    const val SUGGESTED_FILE_NAME: String = "openjump_encoder_samples.csv"

    /** Copias conservadas en caché; al publicar una nueva se podan las más antiguas de este flujo. */
    const val MAX_CACHED_FILES: Int = 3

    private const val SHARE_FILE_PREFIX = "openjump_encoder_samples_"
    private const val SHARE_FILE_SUFFIX = ".csv"
    private const val STAGING_SUFFIX = ".part"
    private const val BUFFER_CHARS = 8 * 1024

    /** Serializa publicación y poda: dos entregas simultáneas no compiten por el mismo límite. */
    private val publishLock = Any()

    /**
     * Escribe cabecera y filas del CSV directamente en [out], sin retener la sesión completa.
     *
     * Sin muestras no se emite **nada** (ni siquiera la cabecera) y se propaga
     * [IllegalArgumentException] antes de tocar el destino; una muestra con números no finitos
     * falla igual dentro del preflight del escritor y deja el destino intacto.
     */
    internal fun writeCsv(samples: List<EncoderSample>, out: Appendable) {
        require(samples.isNotEmpty()) { "There are no stored samples to export." }
        EncoderSamplesCsvWriter.write(samples, out)
    }

    /**
     * Escribe el CSV en el documento SAF elegido mediante un único [runDataExportOperation].
     *
     * Ese envoltorio cierra el flujo y, ante cualquier fallo (validación, E/S o cancelación),
     * solicita **un solo** borrado de mejor esfuerzo del documento y propaga el error. Si el
     * proveedor rechaza el borrado puede quedar un documento vacío o parcial en la ubicación que
     * eligió el usuario; lo que este flujo nunca hace es publicar ni compartir su URI. La
     * cancelación se propaga tal cual.
     */
    suspend fun saveToDocument(context: Context, samples: List<EncoderSample>, uri: Uri): Boolean =
        try {
            withContext(Dispatchers.IO) {
                runDataExportOperation(
                    openOutputStream = { context.contentResolver.openOutputStream(uri) },
                    write = { writer -> writeCsv(samples, writer) },
                    delete = { context.contentResolver.delete(uri, null, null) },
                )
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }

    /** Publica el CSV en la caché acotada y abre el selector de compartir explícito. */
    suspend fun share(context: Context, samples: List<EncoderSample>, chooserTitle: String): Boolean =
        try {
            val file = withContext(Dispatchers.IO) { publishShareFile(context.cacheDir, samples) }
            launchChooser(context, file, chooserTitle)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }

    /**
     * Publica un CSV **nuevo** bajo `cacheRoot/<CACHE_DIRECTORY>` y devuelve el fichero ya cerrado.
     *
     * El texto se escribe muestra a muestra, en UTF-8 y con buffer, sobre un `.part` creado con
     * [File.createTempFile]: el nombre aleatorio garantiza nombres distintos aunque dos entregas
     * caigan en el mismo milisegundo y ninguna URI puede apuntar a un fichero a medio escribir. El
     * `.part` se cierra, se renombra a su `.csv` definitivo y sólo entonces se podan las copias
     * anteriores (excluyendo el fichero recién publicado). Si la validación, la escritura o el
     * renombrado fallan, el `.part` se borra y las copias anteriores válidas no se tocan.
     */
    internal fun publishShareFile(cacheRoot: File, samples: List<EncoderSample>): File =
        synchronized(publishLock) {
            val dir = cacheDirectory(cacheRoot)
            val staging = File.createTempFile(SHARE_FILE_PREFIX, STAGING_SUFFIX, dir)
            val target = File(dir, staging.name.removeSuffix(STAGING_SUFFIX) + SHARE_FILE_SUFFIX)
            try {
                staging.bufferedWriter(Charsets.UTF_8, BUFFER_CHARS).use { writeCsv(samples, it) }
                if (!staging.renameTo(target)) throw IOException("Cannot publish the encoder samples file.")
                // La poda va después de publicar y excluye el fichero nuevo: un fallo previo no
                // borra copias válidas y el recién publicado nunca puede podarse a sí mismo.
                pruneSharedFiles(dir, MAX_CACHED_FILES, target)
                target
            } finally {
                if (staging.exists()) staging.delete()
            }
        }

    private fun cacheDirectory(cacheRoot: File): File {
        val dir = File(cacheRoot, CACHE_DIRECTORY)
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
            throw IOException("Cannot create the encoder samples cache directory.")
        }
        return dir
    }

    /**
     * Conserva los [keep] CSV publicados más recientes de **este producto** y borra el resto.
     *
     * Sólo considera ficheros regulares terminados en `.csv` con el prefijo propio: los `.part` en
     * curso, los ficheros de otros flujos y los directorios nunca se tocan. [keepFile] (el fichero
     * recién publicado) ocupa una de las [keep] plazas y no se borra aunque las marcas de tiempo
     * empaten.
     */
    internal fun pruneSharedFiles(dir: File, keep: Int, keepFile: File? = null) {
        require(keep >= 0) { "keep must not be negative" }
        val others = dir.listFiles().orEmpty()
            .filter {
                it.isFile && it.name.startsWith(SHARE_FILE_PREFIX) && it.name.endsWith(SHARE_FILE_SUFFIX)
            }
            .filter { keepFile == null || it.name != keepFile.name }
            .sortedByDescending { it.lastModified() }
        val slots = if (keepFile == null) keep else (keep - 1).coerceAtLeast(0)
        others.drop(slots).forEach { it.delete() }
    }

    /**
     * `ACTION_SEND` de un único CSV con permiso de lectura para esa URI (también en `ClipData`) y
     * selector del sistema. Sin permiso de vídeo ni de almacenamiento.
     */
    fun launchChooser(context: Context, file: File, chooserTitle: String): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, chooserTitle, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, chooserTitle).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }
}

/**
 * Diálogo común de exportación de muestras para el resultado nuevo y el guardado.
 *
 * Recibe las muestras de la sesión en pantalla (recién analizada o ya guardada) y no depende de
 * `AppSession` ni serializa las muestras en el estado guardado: sólo el indicador de acción
 * pendiente sobrevive a la recreación de la actividad. Así el mismo mensaje sirve para ambos casos
 * sin afirmar que la sesión ya esté guardada.
 *
 * Sólo se abre por gesto explícito del usuario. `Guardar archivo` usa `CreateDocument("text/csv")`
 * y `Compartir` abre el selector del sistema; mientras hay una operación en curso o una selección
 * pendiente los botones y el descarte se deshabilitan (sin acciones duplicadas) y cualquier fallo
 * se muestra sin publicar datos parciales. Una respuesta obsoleta del selector (sin acción
 * pendiente) se descarta sin escribir nada.
 */
@Composable
internal fun EncoderSamplesCsvExportDialog(
    samples: List<EncoderSample>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chooserTitle = stringResource(R.string.encoder_samples_export_action)
    // Se guarda en el estado de instancia: si el sistema recrea la actividad con el selector SAF
    // delante, la respuesta sigue correspondiendo a una acción que el usuario pidió. Sin acción
    // pendiente la respuesta se descarta (fail-closed ante resultados obsoletos).
    var pendingSave by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    // Con una selección pendiente o trabajo en curso no se aceptan más acciones ni se cierra el
    // diálogo: ninguna acción se puede duplicar ni quedar a medias. Se consulta como función, no
    // como `val`: el callback del selector SAF puede ejecutarse con una composición anterior y
    // debe leer el estado vivo (`busy`/`pendingSave`), no una copia obsoleta. Si leyera un `val`
    // capturado, al volver del selector seguiría viendo `blocked = true` y no escribiría nada.
    fun isBlocked(): Boolean = busy || pendingSave

    // Sólo para `enabled`: se recalcula en cada recomposición.
    val blocked = isBlocked()

    fun startExport(block: suspend () -> Boolean) {
        if (isBlocked()) return
        busy = true
        failed = false
        try {
            scope.launch {
                val exported = try {
                    block()
                } catch (cancelled: CancellationException) {
                    // La pantalla se va: se limpia el indicador y la cancelación se propaga.
                    busy = false
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                busy = false
                if (exported) onDismiss() else failed = true
            }
        } catch (_: Exception) {
            // Un scope ya cerrado no puede lanzar la exportación: se informa sin bloquear el diálogo.
            busy = false
            pendingSave = false
            failed = true
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(EncoderSamplesCsvExport.MIME_TYPE),
    ) { uri ->
        // Respuesta obsoleta (sin acción pendiente) o documento cancelado: no se escribe nada.
        if (!pendingSave) return@rememberLauncherForActivityResult
        pendingSave = false
        if (uri == null || busy) return@rememberLauncherForActivityResult
        // La validación de muestras vacías ocurre dentro de la escritura, antes de emitir filas:
        // un documento elegido sin muestras se intenta borrar en lugar de quedar visible y vacío.
        startExport { EncoderSamplesCsvExport.saveToDocument(context, samples, uri) }
    }

    AlertDialog(
        onDismissRequest = { if (!isBlocked()) onDismiss() },
        modifier = Modifier.testTag("encoder-samples-export-dialog"),
        title = { Text(stringResource(R.string.encoder_samples_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(stringResource(R.string.encoder_samples_export_message))
                if (failed) {
                    Text(
                        text = stringResource(R.string.encoder_samples_export_error),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (busy) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.encoder_samples_export_working))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (!isBlocked()) {
                        failed = false
                        // Se marca antes de lanzar: un doble toque no abre dos selectores y la
                        // respuesta sólo se acepta si corresponde a esta acción.
                        pendingSave = true
                        try {
                            saveLauncher.launch(EncoderSamplesCsvExport.SUGGESTED_FILE_NAME)
                        } catch (_: Exception) {
                            pendingSave = false
                            failed = true
                        }
                    }
                },
                enabled = !blocked,
                modifier = Modifier.testTag("encoder-samples-export-save"),
            ) {
                Text(stringResource(R.string.encoder_samples_export_save))
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        startExport { EncoderSamplesCsvExport.share(context, samples, chooserTitle) }
                    },
                    enabled = !blocked,
                    modifier = Modifier.testTag("encoder-samples-export-share"),
                ) {
                    Text(stringResource(R.string.encoder_samples_export_share))
                }
                TextButton(
                    onClick = { if (!isBlocked()) onDismiss() },
                    enabled = !blocked,
                    modifier = Modifier.testTag("encoder-samples-export-cancel"),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        },
    )
}
