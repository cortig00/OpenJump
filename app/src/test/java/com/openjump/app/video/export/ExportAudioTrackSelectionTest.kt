package com.openjump.app.video.export

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.DefaultMuxer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportAudioTrackSelectionTest {

    /**
     * Allowlist real del muxer MP4 in-app (Media3 1.9.4), consultada en runtime para no duplicarla.
     * Si Media3 cambia la lista, estas pruebas lo detectan.
     */
    private val muxerAudioMimeTypes: List<String> =
        DefaultMuxer.Factory().getSupportedSampleMimeTypes(C.TRACK_TYPE_AUDIO)

    /** Modela el audio espacial de un .MOV de iPhone: el mime real no lo escribe el muxer MP4. */
    private val apacMimeType = "audio/apac"

    private fun candidate(
        trackIndex: Int,
        mimeType: String?,
        rendererSupported: Boolean = true,
        groupIndex: Int = 0,
        rendererIndex: Int = 0,
    ) = ExportAudioTrackSelection.Candidate(
        rendererIndex = rendererIndex,
        groupIndex = groupIndex,
        trackIndex = trackIndex,
        mimeType = mimeType,
        rendererSupported = rendererSupported,
    )

    private fun selection(trackIndex: Int) = ExportAudioTrackSelection.Selection(
        rendererIndex = 0,
        groupIndex = 0,
        trackIndex = trackIndex,
    )

    @Test
    fun `selects the only AAC track`() {
        assertEquals(
            selection(0),
            ExportAudioTrackSelection.select(
                defaultSelection = null,
                candidates = listOf(candidate(0, MimeTypes.AUDIO_AAC)),
                muxerSupportedAudioMimeTypes = muxerAudioMimeTypes,
            ),
        )
    }

    @Test
    fun `skips incompatible APAC primary and selects AAC secondary`() {
        val candidates = listOf(
            candidate(0, apacMimeType),
            candidate(1, MimeTypes.AUDIO_AAC),
        )
        assertEquals(
            selection(1),
            ExportAudioTrackSelection.select(null, candidates, muxerAudioMimeTypes),
        )
    }

    @Test
    fun `keeps video-only when the only audio track is APAC`() {
        assertNull(
            ExportAudioTrackSelection.select(
                defaultSelection = null,
                candidates = listOf(candidate(0, apacMimeType)),
                muxerSupportedAudioMimeTypes = muxerAudioMimeTypes,
            ),
        )
    }

    @Test
    fun `keeps video-only when the source has no audio tracks`() {
        assertNull(ExportAudioTrackSelection.select(null, emptyList(), muxerAudioMimeTypes))
    }

    @Test
    fun `preserves an already compatible default selection`() {
        // Dos AAC válidos: se respeta el que ExoPlayer eligió por bitrate en vez de forzar el primero.
        val candidates = listOf(
            candidate(0, MimeTypes.AUDIO_AAC),
            candidate(1, MimeTypes.AUDIO_AAC),
        )
        assertEquals(
            selection(1),
            ExportAudioTrackSelection.select(selection(1), candidates, muxerAudioMimeTypes),
        )
    }

    @Test
    fun `replaces an incompatible default selection with the first compatible track`() {
        val candidates = listOf(
            candidate(0, apacMimeType),
            candidate(1, MimeTypes.AUDIO_AAC),
            candidate(2, MimeTypes.AUDIO_AAC),
        )
        assertEquals(
            selection(1),
            ExportAudioTrackSelection.select(selection(0), candidates, muxerAudioMimeTypes),
        )
    }

    @Test
    fun `ignores muxable tracks the renderer cannot decode`() {
        val candidates = listOf(
            candidate(0, MimeTypes.AUDIO_OPUS, rendererSupported = false),
            candidate(1, MimeTypes.AUDIO_AAC),
        )
        assertEquals(
            selection(1),
            ExportAudioTrackSelection.select(null, candidates, muxerAudioMimeTypes),
        )
        assertNull(
            ExportAudioTrackSelection.select(
                null,
                listOf(candidate(0, MimeTypes.AUDIO_OPUS, rendererSupported = false)),
                muxerAudioMimeTypes,
            ),
        )
    }

    @Test
    fun `ignores audio tracks without a declared mime type`() {
        assertNull(
            ExportAudioTrackSelection.select(
                null,
                listOf(candidate(0, mimeType = null)),
                muxerAudioMimeTypes,
            ),
        )
    }

    @Test
    fun `media3 mp4 muxer keeps AAC but not ALAC or APAC`() {
        // Premisa de los fixtures instrumentados: ALAC lo reconoce Media3 pero el muxer MP4 in-app
        // no lo escribe, así que el export debe ignorarlo igual que el APAC.
        assertTrue(muxerAudioMimeTypes.contains(MimeTypes.AUDIO_AAC))
        assertFalse(muxerAudioMimeTypes.contains(MimeTypes.AUDIO_ALAC))
        assertFalse(muxerAudioMimeTypes.contains(apacMimeType))
    }

    @Test
    fun `picks AAC behind ALAC using the real mp4 muxer allowlist`() {
        val candidates = listOf(
            candidate(0, MimeTypes.AUDIO_ALAC),
            candidate(1, MimeTypes.AUDIO_AAC),
        )
        assertEquals(
            selection(1),
            ExportAudioTrackSelection.select(null, candidates, muxerAudioMimeTypes),
        )
        assertNull(
            ExportAudioTrackSelection.select(
                null,
                listOf(candidate(0, MimeTypes.AUDIO_ALAC)),
                muxerAudioMimeTypes,
            ),
        )
    }
}
