package com.openjump.app.protocol

/** Stable reasons for visible validation states; UI maps these to localized resources. */
enum class MeasurementValidationIssue {
    SETUP,
    MISSING_EVENTS,
    EVENT_ORDER,
    HORIZONTAL_NOT_STARTED,
    HORIZONTAL_CALIBRATION,
    HORIZONTAL_START,
    HORIZONTAL_LANDING,
    HORIZONTAL_EVENT_ORDER,
    HORIZONTAL_GEOMETRY,
}

/** In-memory analysis state. Final values are persisted only after explicit save. */
data class MeasurementDraft(
    val sessionKey: String,
    val protocolId: ProtocolId,
    /** Authoritative owner snapshot. 0 is retained only for old in-memory tests. */
    val athleteId: Long = 0L,
    /** Nullable for ordinary measurements; when present it is the immutable testing context. */
    val testingSessionId: Long? = null,
    /** Snapshot prevents later profile edits from changing a saved estimate. */
    val athleteAnthropometrics: AthleteAnthropometrics = AthleteAnthropometrics(),
    val setup: ProtocolSetup = ProtocolSetup(),
    val source: VideoSource? = null,
    val videoUri: String? = null,
    val events: Map<EventKey, EventMark> = emptyMap(),
    val horizontalJump: HorizontalJumpDraft? = null,
    /** Optional root note; persistence normalizes it at the repository boundary. */
    val notes: String? = null,
    /**
     * Snapshot of the "mark movement start" preference taken when the session began. It only
     * decides which events the selector asks for; data validation never trusts it.
     */
    val markMovementStart: Boolean = false,
) {
    val definition: ProtocolDefinition
        get() = ProtocolCatalog.find(protocolId)

    /**
     * Events the selector must request under the captured marking mode, in canonical order.
     * With the preference off the optional start is not requested; it is still accepted if marked.
     */
    val markingEvents: List<EventType>
        get() = if (markMovementStart) definition.requiredEvents else definition.mandatoryEvents

    fun nextRequiredEvent(): EventType? =
        markingEvents.firstOrNull { EventKey(it) !in events }

    /** True when a horizontal jump was entered directly from a tape measure/mat without video calibration. */
    val isManualHorizontalDistance: Boolean
        get() = protocolId == ProtocolId.HORIZONTAL &&
            horizontalJump == null &&
            setup.distanceCm?.let { it.isFinite() && it > 0.0 } == true

    fun isComplete(): Boolean = if (protocolId == ProtocolId.HORIZONTAL) {
        isManualHorizontalDistance ||
            (horizontalJump?.stage == HorizontalJumpStage.COMPLETE && horizontalJump.validationError() == null)
    } else {
        definition.mandatoryEvents.all { EventKey(it) in events }
    }

    /** Real marks in canonical order, including an optional start when one was actually marked. */
    fun orderedMarks(): List<EventMark> = definition.requiredEvents.mapNotNull { events[EventKey(it)] }

    fun validationIssue(): MeasurementValidationIssue? {
        if (ProtocolCatalog.validateSetup(definition, setup) != null) {
            return MeasurementValidationIssue.SETUP
        }
        if (protocolId == ProtocolId.HORIZONTAL) {
            if (isManualHorizontalDistance) return null
            val horizontal = horizontalJump ?: return MeasurementValidationIssue.HORIZONTAL_NOT_STARTED
            return horizontal.validationIssue()
        }
        if (!isComplete()) return MeasurementValidationIssue.MISSING_EVENTS
        val pts = orderedMarks().map { it.ptsUs }
        if (pts.zipWithNext().any { (first, second) -> second <= first }) {
            return MeasurementValidationIssue.EVENT_ORDER
        }
        return null
    }

    fun validationError(): String? = when (validationIssue()) {
        null -> null
        MeasurementValidationIssue.SETUP -> ProtocolCatalog.validateSetup(definition, setup)
        MeasurementValidationIssue.MISSING_EVENTS -> "Faltan eventos por marcar."
        MeasurementValidationIssue.EVENT_ORDER -> "Los eventos deben estar en orden temporal."
        MeasurementValidationIssue.HORIZONTAL_NOT_STARTED -> "Falta iniciar la medición horizontal."
        MeasurementValidationIssue.HORIZONTAL_CALIBRATION,
        MeasurementValidationIssue.HORIZONTAL_START,
        MeasurementValidationIssue.HORIZONTAL_LANDING,
        MeasurementValidationIssue.HORIZONTAL_EVENT_ORDER,
        MeasurementValidationIssue.HORIZONTAL_GEOMETRY -> horizontalJump?.validationError()
    }
}
