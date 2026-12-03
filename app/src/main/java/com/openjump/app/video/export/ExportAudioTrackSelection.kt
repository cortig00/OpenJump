package com.openjump.app.video.export

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.MappingTrackSelector.MappedTrackInfo
import androidx.media3.exoplayer.trackselection.TrackSelector

/**
 * Política de selección del track de audio de la exportación MP4.
 *
 * La exportación no pide encoder de audio: el audio del origen se muxea tal cual, así que un track
 * solo sirve si el renderer sabe decodificarlo **y** el muxer MP4 sabe escribir su mime. El renderer
 * reconoce el audio por tipo de track, no por soporte del muxer, de modo que la comprobación del
 * muxer es explícita y previa: así un contenedor con audio que Transformer no puede escribir
 * (p. ej. el APAC espacial de un .MOV de iPhone como track #1) nunca llega a fallar en runtime y la
 * secuencia de un solo elemento sigue produciendo un MP4 solo de vídeo.
 */
@OptIn(UnstableApi::class)
object ExportAudioTrackSelection {

    /** Un track de audio concreto tal y como lo expone `MappedTrackInfo`. */
    data class Candidate(
        val rendererIndex: Int,
        val groupIndex: Int,
        val trackIndex: Int,
        /** `Format.sampleMimeType` del track; `null` cuando el extractor no lo declara. */
        val mimeType: String?,
        /** `RendererCapabilities.getFormatSupport(...) == C.FORMAT_HANDLED`. */
        val rendererSupported: Boolean,
    )

    /** Track elegido, ya resuelto a índices de renderer/grupo/track. */
    data class Selection(
        val rendererIndex: Int,
        val groupIndex: Int,
        val trackIndex: Int,
    )

    /**
     * `true` cuando el track se puede exportar sin recomprimir: el renderer lo decodifica y el mime
     * está en la lista de mime types que el muxer MP4 de la app sabe escribir.
     */
    fun isCompatible(candidate: Candidate, muxerSupportedAudioMimeTypes: Collection<String>): Boolean {
        val mimeType = candidate.mimeType ?: return false
        return candidate.rendererSupported && muxerSupportedAudioMimeTypes.contains(mimeType)
    }

    /**
     * Elige el track de audio a exportar.
     *
     * Se conserva [defaultSelection] (lo que habría elegido ExoPlayer por bitrate soportado) siempre
     * que ya sea compatible, para no alterar fuentes que hoy funcionan. Si no lo es, se usa el primer
     * track compatible en orden de contenedor — p. ej. el AAC secundario detrás de un APAC primario.
     * Devuelve `null` cuando ningún track es compatible: la exportación sigue solo con vídeo.
     */
    fun select(
        defaultSelection: Selection?,
        candidates: List<Candidate>,
        muxerSupportedAudioMimeTypes: Collection<String>,
    ): Selection? {
        val compatible = candidates.filter { isCompatible(it, muxerSupportedAudioMimeTypes) }
        if (compatible.isEmpty()) return null
        val preserved = defaultSelection?.let { selection ->
            compatible.firstOrNull { candidate ->
                candidate.rendererIndex == selection.rendererIndex &&
                    candidate.groupIndex == selection.groupIndex &&
                    candidate.trackIndex == selection.trackIndex
            }
        }
        val chosen = preserved ?: compatible.first()
        return Selection(chosen.rendererIndex, chosen.groupIndex, chosen.trackIndex)
    }
}

/**
 * `DefaultTrackSelector` que aplica [ExportAudioTrackSelection] al renderer de audio.
 *
 * Mantiene los mismos parámetros por defecto que aplica `ExoPlayerAssetLoader.Factory` cuando no se
 * le pasa un selector (`forceHighestSupportedBitrate(true)` y
 * `constrainAudioChannelCountToDeviceCapabilities(false)`), de modo que la selección de vídeo no
 * cambia; solo se reescribe la decisión de audio.
 */
@OptIn(UnstableApi::class)
internal class ExportAudioTrackSelector(
    context: Context,
    private val muxerSupportedAudioMimeTypes: Collection<String>,
) : DefaultTrackSelector(context) {

    init {
        setParameters(
            buildUponParameters()
                .setForceHighestSupportedBitrate(true)
                .setConstrainAudioChannelCountToDeviceCapabilities(false)
                .build(),
        )
    }

    override fun selectAudioTrack(
        mappedTrackInfo: MappedTrackInfo,
        rendererFormatSupports: Array<Array<IntArray>>,
        rendererMixedMimeTypeAdaptiveness: IntArray,
        parameters: DefaultTrackSelector.Parameters,
    ): android.util.Pair<ExoTrackSelection.Definition, Int>? {
        val defaultPair = super.selectAudioTrack(
            mappedTrackInfo,
            rendererFormatSupports,
            rendererMixedMimeTypeAdaptiveness,
            parameters,
        )
        val mappedDefault = defaultPair?.let { pair ->
            mapDefaultSelection(
                mappedTrackInfo = mappedTrackInfo,
                rendererIndex = pair.second,
                definition = pair.first,
            )
        }

        val selection = ExportAudioTrackSelection.select(
            defaultSelection = mappedDefault,
            candidates = audioCandidates(mappedTrackInfo, rendererFormatSupports),
            muxerSupportedAudioMimeTypes = muxerSupportedAudioMimeTypes,
        ) ?: return null
        // Compatible source: keep ExoPlayer's own decision untouched.
        if (defaultPair != null && mappedDefault == selection) return defaultPair

        val group = mappedTrackInfo.getTrackGroups(selection.rendererIndex)[selection.groupIndex]
        return android.util.Pair.create(
            ExoTrackSelection.Definition(group, selection.trackIndex),
            selection.rendererIndex,
        )
    }

    private fun mapDefaultSelection(
        mappedTrackInfo: MappedTrackInfo,
        rendererIndex: Int,
        definition: ExoTrackSelection.Definition,
    ): ExportAudioTrackSelection.Selection? {
        val groups = mappedTrackInfo.getTrackGroups(rendererIndex)
        val groupIndex = (0 until groups.length).firstOrNull { groups[it] === definition.group }
            ?: (0 until groups.length).firstOrNull { groups[it] == definition.group }
            ?: return null
        return ExportAudioTrackSelection.Selection(
            rendererIndex = rendererIndex,
            groupIndex = groupIndex,
            trackIndex = definition.tracks.firstOrNull() ?: 0,
        )
    }

    private fun audioCandidates(
        mappedTrackInfo: MappedTrackInfo,
        rendererFormatSupports: Array<Array<IntArray>>,
    ): List<ExportAudioTrackSelection.Candidate> {
        val candidates = mutableListOf<ExportAudioTrackSelection.Candidate>()
        for (rendererIndex in 0 until mappedTrackInfo.rendererCount) {
            if (mappedTrackInfo.getRendererType(rendererIndex) != C.TRACK_TYPE_AUDIO) continue
            val groups = mappedTrackInfo.getTrackGroups(rendererIndex)
            for (groupIndex in 0 until groups.length) {
                val group = groups[groupIndex]
                for (trackIndex in 0 until group.length) {
                    val formatSupport = RendererCapabilities.getFormatSupport(
                        rendererFormatSupports[rendererIndex][groupIndex][trackIndex],
                    )
                    candidates += ExportAudioTrackSelection.Candidate(
                        rendererIndex = rendererIndex,
                        groupIndex = groupIndex,
                        trackIndex = trackIndex,
                        mimeType = group.getFormat(trackIndex).sampleMimeType,
                        rendererSupported = formatSupport == C.FORMAT_HANDLED,
                    )
                }
            }
        }
        return candidates
    }

    /** `TrackSelector.Factory` para `ExoPlayerAssetLoader.Factory`. */
    @OptIn(UnstableApi::class)
    class Factory(
        private val muxerSupportedAudioMimeTypes: Collection<String>,
    ) : TrackSelector.Factory {
        override fun createTrackSelector(context: Context): TrackSelector =
            ExportAudioTrackSelector(context, muxerSupportedAudioMimeTypes)
    }
}
