package com.openjump.app.tracking

/**
 * Shared ARGB palette for live overlays, charts, and exported trajectories.
 *
 * When [colorblindSafe] is enabled, switches red/green status tones to the universal Okabe-Ito
 * palette (sky blue / bright yellow / vermilion), safe across protanopia, deuteranopia, and
 * tritanopia.
 */
object TrackingVisualStyle {
    const val TRACKING_ARGB: Long = 0xFF39E58C
    const val UNCERTAIN_ARGB: Long = 0xFFFFB74D
    const val LOST_ARGB: Long = 0xFFFF5252
    const val NEUTRAL_ARGB: Long = 0xFFFFFFFF
    const val OUTLINE_ARGB: Long = 0xFF000000

    // Okabe-Ito universal colorblind-safe status tones.
    const val COLORBLIND_TRACKING_ARGB: Long = 0xFF56B4E9
    const val COLORBLIND_UNCERTAIN_ARGB: Long = 0xFFF0E442
    const val COLORBLIND_LOST_ARGB: Long = 0xFFD55E00
    const val COLORBLIND_ECCENTRIC_ARGB: Long = 0xFFCC79A7

    /** Global runtime flag synchronized with DisplayPreferencesStore & OpenJumpTheme. */
    @Volatile
    var colorblindSafe: Boolean = false

    fun trackingArgb(colorblind: Boolean = colorblindSafe): Long =
        if (colorblind) COLORBLIND_TRACKING_ARGB else TRACKING_ARGB

    fun uncertainArgb(colorblind: Boolean = colorblindSafe): Long =
        if (colorblind) COLORBLIND_UNCERTAIN_ARGB else UNCERTAIN_ARGB

    fun lostArgb(colorblind: Boolean = colorblindSafe): Long =
        if (colorblind) COLORBLIND_LOST_ARGB else LOST_ARGB

    fun colorFor(status: TrackingStatus?, colorblind: Boolean = colorblindSafe): Long = when (status) {
        TrackingStatus.TRACKING -> trackingArgb(colorblind)
        TrackingStatus.UNCERTAIN -> uncertainArgb(colorblind)
        TrackingStatus.LOST -> lostArgb(colorblind)
        null -> NEUTRAL_ARGB
    }
}
