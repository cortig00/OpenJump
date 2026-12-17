package com.openjump.app.ui.encoder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.openjump.app.OpenJumpApp
import com.openjump.app.data.AthleteEncoderRecord
import com.openjump.app.data.EncoderRepository
import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.EncoderAnalyzer
import com.openjump.app.encoder.EncoderResultDerivedMetrics
import com.openjump.app.encoder.EncoderResultLoadMetrics
import com.openjump.app.encoder.StoredEncoderSession
import com.openjump.app.video.AppSession
import com.openjump.app.protocol.NoteNormalizer
import com.openjump.app.ui.result.ResultNotesAction
import com.openjump.app.ui.result.ResultNotesReducer
import com.openjump.app.ui.result.ResultNotesState
import com.openjump.app.video.VideoFrameIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import com.openjump.app.video.launchWithLease
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface EncoderResultState {
    data object Loading : EncoderResultState
    data class Content(
        val analysis: EncoderAnalysis,
        /** Immutable live-video inputs paired with this analysis snapshot. */
        val videoUri: String? = null,
        val videoIndex: VideoFrameIndex? = null,
        val noteDraft: String = "",
        val saving: Boolean = false,
        val savedId: Long? = null,
        val saveError: String? = null,
        /** Immutable testing context: when present the protocol fixes the load, so no edit is offered. */
        val testingSessionId: Long? = null,
        /** Instant power / estimated 1RM for the current load; never triggers a reanalysis. */
        val derived: EncoderResultDerivedMetrics = EncoderResultDerivedMetrics(),
    ) : EncoderResultState
    data class Error(val message: String) : EncoderResultState
}

class EncoderResultViewModel internal constructor(
    private val repository: EncoderRepository,
    private val grants: com.openjump.app.video.VideoUriGrantReconciler,
    private val requestReconcile: () -> Unit,
) : ViewModel() {
    /** Snapshot paired with the analysis; never reread the mutable session during save. */
    private var analyzedDraft: com.openjump.app.encoder.EncoderDraft? = null
    private var analyzedDraftLease: com.openjump.app.video.VideoUriGrantReconciler.Lease? = null
    private var analyzedFrameIndex: VideoFrameIndex? = null
    /** Athlete context cached once per analysis so a load edit only recomputes pure arithmetic. */
    private var athleteRecords: List<AthleteEncoderRecord> = emptyList()
    private var athleteBodyWeightKg: Double? = null
    private val _state = MutableStateFlow<EncoderResultState>(EncoderResultState.Loading)
    val state: StateFlow<EncoderResultState> = _state.asStateFlow()

    init { analyze() }

    fun analyze() {
        _state.value = EncoderResultState.Loading
        viewModelScope.launch {
            try {
                val draft = checkNotNull(AppSession.encoderDraft.value) { "No hay una sesión de encoder activa." }
                val timing = checkNotNull(draft.timingDecision) { "Confirma la cronología del vídeo." }
                val frameIndex = AppSession.frameIndex.value
                if (draft.videoUri != null) {
                    checkNotNull(frameIndex) { "No hay índice de vídeo." }
                }
                if (analyzedDraft?.videoUri != draft.videoUri) {
                    analyzedDraftLease?.close()
                    analyzedDraftLease = draft.videoUri?.let { grants.registerOwner(setOf(it)) }
                }
                analyzedDraft = draft.copy(tracking = draft.tracking.toList())
                analyzedFrameIndex = frameIndex
                val calibration = checkNotNull(draft.calibration) { "Completa la calibración A/B." }
                check(draft.tracking.isNotEmpty()) { "Selecciona y procesa un objetivo." }
                val precomputedLive = if (draft.videoUri == null) AppSession.encoderAnalysis.value else null
                val analysis = precomputedLive ?: withContext(Dispatchers.Default) {
                    EncoderAnalyzer.analyze(draft.setup, timing, calibration, draft.tracking)
                }
                AppSession.setEncoderAnalysis(analysis)
                athleteRecords = draft.athleteId.takeIf { it > 0L }?.let { athleteId ->
                    runCatching { repository.athleteEncoderCandidates(athleteId).first() }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrDefault(emptyList())
                } ?: emptyList()
                athleteBodyWeightKg = draft.athleteId.takeIf { it > 0L }?.let { athleteId ->
                    runCatching { repository.athleteBodyWeightKg(athleteId) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                }
                _state.value = EncoderResultState.Content(
                    analysis = analysis,
                    videoUri = draft.videoUri,
                    videoIndex = frameIndex,
                    noteDraft = draft.notes.orEmpty(),
                    testingSessionId = draft.testingSessionId,
                    derived = deriveResultMetrics(analysis, analysis.setup.loadKg),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.value = EncoderResultState.Error(error.message ?: "No se pudo analizar la trayectoria.")
            }
        }
    }

    fun save(onSaved: () -> Unit = {}) {
        val content = _state.value as? EncoderResultState.Content ?: return
        if (content.saving || content.savedId != null) return
        val draft = analyzedDraft?.copy(notes = content.noteDraft) ?: return
        val index = analyzedFrameIndex
        if (draft.videoUri != null && index == null) return
        _state.value = content.copy(saving = true, saveError = null)
        // Acquire before coroutine dispatch/withContext(IO): AppSession may reset before Room commits.
        val saveLease = draft.videoUri?.let { grants.registerOwner(setOf(it)) }
        viewModelScope.launchWithLease(saveLease, onCompletion = requestReconcile) {
            try {
                val id = withContext(Dispatchers.IO) { repository.save(draft, content.analysis, index) }
                _state.value = content.copy(savedId = id, saving = false, saveError = null)
                onSaved()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Keep the rendered analysis and its exact inputs. A retry must only call save()
                // again, never rerun the potentially expensive analysis pipeline.
                val message = error.message ?: "No se pudo guardar la sesión."
                val current = _state.value as? EncoderResultState.Content ?: content
                _state.value = current.withSaveError(message)
            }
        }
    }

    override fun onCleared() {
        analyzedDraftLease?.close()
        requestReconcile()
        super.onCleared()
    }

    private fun deriveResultMetrics(analysis: EncoderAnalysis, loadKg: Double) =
        EncoderResultLoadMetrics.estimate(
            analysis = analysis,
            loadKg = loadKg,
            bodyWeightKg = athleteBodyWeightKg,
            athleteRecords = athleteRecords,
            sessionId = null,
            dateTime = System.currentTimeMillis(),
        )

    /**
     * Load-only correction before saving. Copies the declared load into the analysed draft and the
     * live session snapshot for the same sessionKey: samples, repetitions, notes and the rendered
     * analysis are reused, and no tracking or analysis pass is started.
     */
    fun setLoad(loadKg: Double) {
        val content = _state.value as? EncoderResultState.Content ?: return
        if (!content.canEditLoad()) return
        val draft = analyzedDraft ?: return
        if (draft.testingSessionId != null) return
        if (!EncoderResultLoadMetrics.isValidLoad(loadKg)) return
        if (content.analysis.setup.loadKg == loadKg) return
        val updatedAnalysis = EncoderResultLoadMetrics.withLoad(content.analysis, loadKg)
        analyzedDraft = draft.copy(setup = draft.setup.copy(loadKg = loadKg))
        AppSession.updateEncoderLoad(draft.sessionKey, loadKg)
        _state.value = content.copy(
            analysis = updatedAnalysis,
            derived = deriveResultMetrics(updatedAnalysis, loadKg),
            saveError = null,
        )
    }

    fun removeRepetition(ordinal: Int) {
        val content = _state.value as? EncoderResultState.Content ?: return
        if (!content.canRemoveRepetition(ordinal)) return
        val corrected = EncoderAnalyzer.removeRepetition(content.analysis, ordinal)
        AppSession.setEncoderAnalysis(corrected)
        _state.value = content.copy(
            analysis = corrected,
            derived = deriveResultMetrics(corrected, corrected.setup.loadKg),
            saveError = null,
        )
    }

    fun editNote(value: String) {
        val content = _state.value as? EncoderResultState.Content ?: return
        val valueLimited = value.take(NoteNormalizer.MAX_LENGTH)
        analyzedDraft = analyzedDraft?.copy(notes = valueLimited)
        AppSession.updateEncoderNote(valueLimited)
        _state.value = content.copy(noteDraft = valueLimited, saveError = null)
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as OpenJumpApp
                EncoderResultViewModel(app.encoderRepository, app.videoUriGrantReconciler, app::requestVideoUriReconciliation)
            }
        }
    }
}

internal fun EncoderResultState.Content.withSaveError(message: String): EncoderResultState.Content =
    copy(saving = false, saveError = message)

/** A load edit never competes with a save: it is disabled while saving and after the id exists. */
internal fun EncoderResultState.Content.canEditLoad(): Boolean =
    !saving && savedId == null && testingSessionId == null

/**
 * Saved sessions can only be re-loaded when they are not protocol-linked, and never while a delete,
 * a note write, a repetition write or another load correction is in flight, so concurrent Room
 * writes cannot interleave.
 */
internal fun canEditEncoderLoad(
    testingSessionId: Long?,
    deleting: Boolean,
    notesSaving: Boolean,
    loadBusy: Boolean,
    repetitionsBusy: Boolean = false,
): Boolean = testingSessionId == null && !deleting && !notesSaving && !loadBusy && !repetitionsBusy

internal fun EncoderResultState.Content.canRemoveRepetition(ordinal: Int): Boolean =
    !saving && savedId == null && analysis.repetitions.any { it.ordinal == ordinal }

/** Selects the successor after removal, or the previous repetition when removing the last one. */
internal fun selectionAfterRemoval(repetitions: List<com.openjump.app.encoder.EncoderRepetition>, ordinal: Int): Int? {
    val removedIndex = repetitions.indexOfFirst { it.ordinal == ordinal }
    if (removedIndex < 0) return null
    return if (repetitions.getOrNull(removedIndex + 1) != null) {
        removedIndex
    } else {
        repetitions.getOrNull(removedIndex - 1)?.let { removedIndex - 1 }
    }
}

sealed interface SavedEncoderState {
    data object Loading : SavedEncoderState
    data class Content(val stored: StoredEncoderSession) : SavedEncoderState
    data object Missing : SavedEncoderState
    data class Error(val message: String) : SavedEncoderState
}

/** Which persisted edit failed. The screen renders the localized wording, never the exception. */
enum class SavedEncoderActionError { LOAD, REPETITIONS }

class SavedEncoderResultViewModel(
    private val sessionId: Long,
    private val repository: EncoderRepository,
    private val retainVideoUri: (String) -> AutoCloseable? = { null },
    private val requestReconcile: () -> Unit = {},
) : ViewModel() {
    private var storedVideoLease: AutoCloseable? = null
    private val _state = MutableStateFlow<SavedEncoderState>(SavedEncoderState.Loading)
    val state: StateFlow<SavedEncoderState> = _state.asStateFlow()
    private val _noteState = MutableStateFlow(ResultNotesState())
    val noteState: StateFlow<ResultNotesState> = _noteState.asStateFlow()
    private val _deleting = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = _deleting.asStateFlow()
    private val _deleteFailed = MutableStateFlow(false)
    val deleteFailed: StateFlow<Boolean> = _deleteFailed.asStateFlow()
    private val _derived = MutableStateFlow(EncoderResultDerivedMetrics())
    val derived: StateFlow<EncoderResultDerivedMetrics> = _derived.asStateFlow()
    private val _loadBusy = MutableStateFlow(false)
    val loadBusy: StateFlow<Boolean> = _loadBusy.asStateFlow()
    private val _repetitionsBusy = MutableStateFlow(false)
    val repetitionsBusy: StateFlow<Boolean> = _repetitionsBusy.asStateFlow()
    private val _actionError = MutableStateFlow<SavedEncoderActionError?>(null)
    val actionError: StateFlow<SavedEncoderActionError?> = _actionError.asStateFlow()
    /** Athlete context cached once per load so a load edit only runs pure arithmetic. */
    private var athleteRecords: List<AthleteEncoderRecord> = emptyList()
    private var athleteBodyWeightKg: Double? = null

    init { load() }

    fun load() {
        _state.value = SavedEncoderState.Loading
        viewModelScope.launch {
            try {
                val stored = withContext(Dispatchers.IO) { repository.sessionById(sessionId) }
                // Own the saved URI before publishing Content; delete-triggered reconciliation can
                // run before the navigation callback removes this result from composition.
                val nextLease = stored?.videoUri?.let(retainVideoUri)
                storedVideoLease?.close()
                storedVideoLease = nextLease
                if (stored != null) {
                    val athleteId = stored.athleteId?.takeIf { it > 0L }
                    athleteRecords = athleteId?.let { id ->
                        runCatching { repository.athleteEncoderCandidates(id).first() }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrDefault(emptyList())
                    } ?: emptyList()
                    athleteBodyWeightKg = athleteId?.let { id ->
                        runCatching { repository.athleteBodyWeightKg(id) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull()
                    }
                }
                _state.value = stored?.let { SavedEncoderState.Content(it) }?.also {
                    _noteState.value = ResultNotesState.fromSaved(it.stored.notes)
                    _derived.value = deriveResultMetrics(it.stored)
                } ?: SavedEncoderState.Missing
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.value = SavedEncoderState.Error(error.message ?: "No se pudo abrir la sesión.")
            }
        }
    }

    private fun deriveResultMetrics(stored: StoredEncoderSession) =
        EncoderResultLoadMetrics.estimate(
            analysis = stored.analysis,
            loadKg = stored.analysis.setup.loadKg,
            bodyWeightKg = athleteBodyWeightKg,
            athleteRecords = athleteRecords,
            sessionId = stored.id,
            dateTime = stored.dateTime,
        )

    /** True while this saved session accepts a load correction. */
    fun canEditLoad(): Boolean = canEditEncoderLoad(
        testingSessionId = (_state.value as? SavedEncoderState.Content)?.stored?.testingSessionId,
        deleting = _deleting.value,
        notesSaving = _noteState.value.saving,
        loadBusy = _loadBusy.value,
        repetitionsBusy = _repetitionsBusy.value,
    )

    /**
     * True while this saved session accepts a repetition removal. Unlike the load correction, a
     * testing-linked session still allows it: the fixed protocol defines the load, not the number of
     * repetitions that were actually performed.
     */
    fun canEditRepetitions(): Boolean {
        val content = _state.value as? SavedEncoderState.Content ?: return false
        return content.stored.analysis.repetitions.isNotEmpty() &&
            !_deleting.value && !_loadBusy.value && !_repetitionsBusy.value && !_noteState.value.saving
    }

    /**
     * Load-only correction of a persisted session. Only `encoder_sessions.loadKg` is written, so
     * athlete, protocol link, notes and every kinematic row keep their identity; Room invalidates
     * the athlete history/LVP flows and the estimated 1RM is recomputed here without reanalysis.
     */
    fun editLoad(loadKg: Double) {
        val content = _state.value as? SavedEncoderState.Content ?: return
        if (!canEditLoad()) return
        if (!EncoderResultLoadMetrics.isValidLoad(loadKg)) return
        if (content.stored.analysis.setup.loadKg == loadKg) return
        _loadBusy.value = true
        _actionError.value = null
        viewModelScope.launch {
            try {
                check(withContext(Dispatchers.IO) { repository.updateLoad(sessionId, loadKg) }) {
                    "La sesión no admite corrección de carga."
                }
                // Re-read before publishing so a note write that finished meanwhile is preserved.
                val latest = (_state.value as? SavedEncoderState.Content)?.stored ?: content.stored
                val updatedAnalysis = EncoderResultLoadMetrics.withLoad(latest.analysis, loadKg)
                val updated = latest.copy(analysis = updatedAnalysis)
                _state.value = SavedEncoderState.Content(updated)
                _derived.value = deriveResultMetrics(updated)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // The screen shows the localized generic wording; the exception is not user-facing.
                _actionError.value = SavedEncoderActionError.LOAD
            } finally {
                _loadBusy.value = false
            }
        }
    }

    fun acknowledgeActionError() {
        _actionError.value = null
    }

    /**
     * Removes one persisted repetition and its metrics. The analysis is corrected by
     * [EncoderAnalyzer.removeRepetition] (the same pure pass the active result uses) and a single
     * Room transaction replaces only the repetition tree plus the derived summary columns; the
     * session keeps its identity, load, notes, athlete, protocol and media/sample rows. A failure
     * keeps the rendered analysis on screen and only reports a localized error.
     */
    fun removeRepetition(ordinal: Int) {
        val content = _state.value as? SavedEncoderState.Content ?: return
        if (!canEditRepetitions()) return
        if (content.stored.analysis.repetitions.none { it.ordinal == ordinal }) return
        val corrected = EncoderAnalyzer.removeRepetition(content.stored.analysis, ordinal)
        _repetitionsBusy.value = true
        _actionError.value = null
        viewModelScope.launch {
            try {
                check(withContext(Dispatchers.IO) { repository.replaceRepetitions(sessionId, corrected) })
                // Re-read so a note/context change that landed meanwhile is not clobbered and the
                // screen shows exactly what Room committed.
                val latest = withContext(Dispatchers.IO) {
                    repository.sessionByIdReusingSamples(sessionId, content.stored.analysis.samples)
                }
                if (latest == null) {
                    _state.value = SavedEncoderState.Missing
                } else {
                    _state.value = SavedEncoderState.Content(latest)
                    _derived.value = deriveResultMetrics(latest)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _actionError.value = SavedEncoderActionError.REPETITIONS
            } finally {
                _repetitionsBusy.value = false
            }
        }
    }

    fun editNote(value: String) {
        _noteState.value = ResultNotesReducer.edit(_noteState.value, value)
    }

    fun saveNote(onSaved: () -> Unit = {}) {
        if (_state.value !is SavedEncoderState.Content) return
        val request = NoteNormalizer.normalize(_noteState.value.draft.take(NoteNormalizer.MAX_LENGTH))
        if (_noteState.value.saving || _loadBusy.value || _repetitionsBusy.value || _deleting.value) return
        _noteState.value = ResultNotesReducer.saveRequested(_noteState.value)
        viewModelScope.launch {
            try {
                check(withContext(Dispatchers.IO) { repository.updateNotes(sessionId, request) })
                _noteState.value = ResultNotesReducer.saveSucceeded(_noteState.value, request)
                // Merge into the latest Content: a repetition/load edit may have landed meanwhile.
                (_state.value as? SavedEncoderState.Content)?.let { current ->
                    _state.value = SavedEncoderState.Content(current.stored.copy(notes = request))
                }
                onSaved()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _noteState.value = ResultNotesReducer.saveFailed(_noteState.value, error.message ?: "No se pudo guardar la nota.")
            }
        }
    }

    fun deleteNote(onDeleted: () -> Unit = {}) {
        if (_noteState.value.saving || _loadBusy.value || _repetitionsBusy.value || _deleting.value) return
        _noteState.value = ResultNotesReducer.deleteRequested(_noteState.value)
        viewModelScope.launch {
            try {
                check(withContext(Dispatchers.IO) { repository.updateNotes(sessionId, null) })
                _noteState.value = ResultNotesReducer.deleteSucceeded(_noteState.value)
                (_state.value as? SavedEncoderState.Content)?.let { current ->
                    _state.value = SavedEncoderState.Content(current.stored.copy(notes = null))
                }
                onDeleted()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _noteState.value = ResultNotesReducer.deleteFailed(_noteState.value, error.message ?: "No se pudo eliminar la nota.")
            }
        }
    }

    fun retryNote() {
        when (_noteState.value.pendingAction) {
            ResultNotesAction.SAVE -> saveNote()
            ResultNotesAction.DELETE -> deleteNote()
            null -> Unit
        }
    }

    fun delete(onDeleted: () -> Unit) {
        if (_deleting.value || _loadBusy.value || _repetitionsBusy.value) return
        _deleting.value = true
        _deleteFailed.value = false
        viewModelScope.launch {
            val deleted = runCatching {
                withContext(Dispatchers.IO) { repository.deleteSession(sessionId) }
            }.onFailure { if (it is CancellationException) throw it }.getOrDefault(false)
            _deleting.value = false
            if (deleted) onDeleted() else _deleteFailed.value = true
        }
    }

    override fun onCleared() {
        storedVideoLease?.close()
        storedVideoLease = null
        requestReconcile()
        super.onCleared()
    }

    fun acknowledgeDeleteFailure() {
        _deleteFailed.value = false
    }

    companion object {
        fun factory(sessionId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as OpenJumpApp
                SavedEncoderResultViewModel(
                    sessionId,
                    app.encoderRepository,
                    retainVideoUri = { uri -> app.videoUriGrantReconciler.registerOwner(setOf(uri)) },
                    requestReconcile = app::requestVideoUriReconciliation,
                )
            }
        }
    }
}
