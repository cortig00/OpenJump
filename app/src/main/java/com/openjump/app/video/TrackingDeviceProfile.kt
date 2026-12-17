package com.openjump.app.video

import android.app.ActivityManager
import android.content.Context

/**
 * Selects an adaptive tracking resolution based on device hardware tier so budget/older Android
 * phones process video Encoder sets significantly faster without sacrificing sub-pixel KLT accuracy.
 */
object TrackingDeviceProfile {

    const val LOW_TIER_MAX_DIMENSION = 480
    const val STANDARD_MAX_DIMENSION = 640
    const val BUDGET_TOTAL_RAM_BYTES = 4_500_000_000L

    /** Pure policy (JVM-testable). */
    fun recommendedTrackingDimension(
        isLowRamDevice: Boolean,
        availableProcessors: Int,
        memoryClassMb: Int,
        totalMemBytes: Long = Long.MAX_VALUE,
    ): Int = if (
        isLowRamDevice ||
        availableProcessors <= 4 ||
        memoryClassMb <= 192 ||
        totalMemBytes in 1L..BUDGET_TOTAL_RAM_BYTES
    ) {
        LOW_TIER_MAX_DIMENSION
    } else {
        STANDARD_MAX_DIMENSION
    }

    fun recommendedTrackingDimension(context: Context): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice ?: false
        val memoryClass = am?.memoryClass ?: 256
        val totalMem = am?.let {
            runCatching {
                val info = ActivityManager.MemoryInfo()
                it.getMemoryInfo(info)
                info.totalMem
            }.getOrDefault(Long.MAX_VALUE)
        } ?: Long.MAX_VALUE
        val cpus = Runtime.getRuntime().availableProcessors()
        return recommendedTrackingDimension(
            isLowRamDevice = isLowRam,
            availableProcessors = cpus,
            memoryClassMb = memoryClass,
            totalMemBytes = totalMem,
        )
    }
}
