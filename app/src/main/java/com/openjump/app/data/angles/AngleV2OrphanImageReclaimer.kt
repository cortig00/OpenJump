package com.openjump.app.data.angles

import com.openjump.app.data.AngleAnalysisV2Dao
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Recolector seguro de imágenes V2 huérfanas (sin fila en `angle_analysis_v2_frames`), p. ej.
 * tras borrar permanentemente un atleta, descartar V2 en un restore o fallar un guardado tras
 * publicar el PNG. Corre siempre bajo [coordinationMutex] para no cruzarse con guardados ni backups.
 */
internal class AngleV2OrphanImageReclaimer(
    private val dao: AngleAnalysisV2Dao,
    private val imageStore: PrivateAngleImageStore,
    private val coordinationMutex: Mutex = AngleMediaCoordination.mutex,
) {
    suspend fun reclaimOrphans(): Int = coordinationMutex.withLock {
        val referenced = dao.allReferencedImageKeys().toHashSet()
        var reclaimed = 0
        for (key in imageStore.listCanonicalImageKeys()) {
            if (key !in referenced && imageStore.reclaimUnreferencedOrphanKey(key)) {
                reclaimed++
            }
        }
        reclaimed
    }
}
