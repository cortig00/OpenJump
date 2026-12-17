package com.openjump.app.settings

import android.content.Context
import android.content.SharedPreferences
import com.openjump.app.protocol.ProtocolAvailability
import com.openjump.app.protocol.ProtocolCatalog
import com.openjump.app.protocol.ProtocolId

/**
 * Persistent jump-analysis preferences. They only seed new sessions: an active draft keeps its
 * own snapshot and saved measurements always use the data they stored.
 */
class JumpSettings internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE))

    /**
     * Whether the selector asks for the optional movement start on CMJ, Abalakov and unilateral.
     * A missing or wrongly typed value reads as [DEFAULT_MARK_MOVEMENT_START] without crashing.
     */
    var markMovementStart: Boolean
        get() = if (!prefs.contains(KEY_MARK_MOVEMENT_START)) {
            DEFAULT_MARK_MOVEMENT_START
        } else {
            try {
                prefs.getBoolean(KEY_MARK_MOVEMENT_START, DEFAULT_MARK_MOVEMENT_START)
            } catch (_: ClassCastException) {
                DEFAULT_MARK_MOVEMENT_START
            }
        }
        set(value) {
            prefs.edit().putBoolean(KEY_MARK_MOVEMENT_START, value).apply()
        }

    /**
     * Last jump protocol chosen in the Jumps hub. Defaults to [DEFAULT_LAST_PROTOCOL] and falls
     * back safely if the stored key is absent, corrupt, or no longer available.
     */
    var lastProtocolId: ProtocolId
        get() = decodeLastProtocolId(
            if (!prefs.contains(KEY_LAST_PROTOCOL_ID)) null
            else try { prefs.getString(KEY_LAST_PROTOCOL_ID, null) } catch (_: ClassCastException) { null },
        )
        set(value) {
            prefs.edit().putString(KEY_LAST_PROTOCOL_ID, value.storageKey).apply()
        }

    /**
     * Last box drop height (cm) used for Drop Jump setup so multi-attempt sessions do not force
     * re-entering the same box height every attempt.
     */
    var lastDropHeightCm: Double?
        get() = decodeLastDropHeightCm(
            if (!prefs.contains(KEY_LAST_DROP_HEIGHT_CM)) {
                null
            } else {
                try {
                    prefs.getString(KEY_LAST_DROP_HEIGHT_CM, null)
                } catch (_: ClassCastException) {
                    try {
                        prefs.getFloat(KEY_LAST_DROP_HEIGHT_CM, Float.NaN)
                    } catch (_: ClassCastException) {
                        null
                    }
                }
            },
        )
        set(value) {
            val editor = prefs.edit()
            if (value != null && value.isFinite() && value in MIN_DROP_HEIGHT_CM..MAX_DROP_HEIGHT_CM) {
                editor.putString(KEY_LAST_DROP_HEIGHT_CM, value.toString())
            } else {
                editor.remove(KEY_LAST_DROP_HEIGHT_CM)
            }
            editor.apply()
        }

    companion object {
        /** Explicit product default: a new install marks only takeoff and landing. */
        const val DEFAULT_MARK_MOVEMENT_START = false
        val DEFAULT_LAST_PROTOCOL: ProtocolId = ProtocolId.CMJ
        internal const val PREFERENCES_NAME = "openjump_settings"
        internal const val KEY_MARK_MOVEMENT_START = "jump_mark_movement_start"
        internal const val KEY_LAST_PROTOCOL_ID = "jump_last_protocol_id"
        internal const val KEY_LAST_DROP_HEIGHT_CM = "jump_last_drop_height_cm"
        private const val MIN_DROP_HEIGHT_CM = 1.0
        private const val MAX_DROP_HEIGHT_CM = 200.0

        internal fun decodeMarkMovementStart(value: Any?): Boolean =
            value as? Boolean ?: DEFAULT_MARK_MOVEMENT_START

        internal fun decodeLastProtocolId(value: Any?): ProtocolId {
            val raw = value as? String ?: return DEFAULT_LAST_PROTOCOL
            val definition = ProtocolCatalog.find(raw) ?: return DEFAULT_LAST_PROTOCOL
            return if (definition.availability == ProtocolAvailability.AVAILABLE) {
                definition.id
            } else {
                DEFAULT_LAST_PROTOCOL
            }
        }

        internal fun decodeLastDropHeightCm(value: Any?): Double? {
            val parsed = when (value) {
                is Number -> value.toDouble()
                is String -> value.trim().toDoubleOrNull()
                else -> null
            } ?: return null
            return parsed.takeIf { it.isFinite() && it in MIN_DROP_HEIGHT_CM..MAX_DROP_HEIGHT_CM }
        }
    }
}
