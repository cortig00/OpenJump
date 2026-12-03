package com.openjump.app.ui.result

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.openjump.app.OpenJumpApp
import com.openjump.app.data.AthleteEvolutionPoint
import com.openjump.app.data.JumpRepository
import com.openjump.app.data.PersonalRecord
import com.openjump.app.math.ProtocolCalculator
import com.openjump.app.protocol.MeasurementDraft
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.MetricUnit
import com.openjump.app.protocol.MetricValue
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.protocol.ProtocolResult
import com.openjump.app.video.VideoFrameIndex
import com.openjump.app.video.launchWithLease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

sealed interface SaveState {
    data object Idle : SaveState
    data object Saving : SaveState
    data object Saved : SaveState
    data class Error(val message: String) : SaveState
}

data class LiveResultPresentation(
    val result: ProtocolResult,
    val uiModel: ResultUiModel,
)

/**
 * Contextual comparison of a fresh jump result against the athlete's persisted history for
 * the same protocol (and side on unilateral jumps).
 */
data class JumpResultBenchmark(
    val currentValue: Double,
    val unit: MetricUnit,
    val previousBestValue: Double,
    val previousLastValue: Double?,
    val isNewRecord: Boolean,
    val deltaFromBest: Double,
    val percentOfBest: Int,
    val deltaFromLast: Double?,
)

internal fun computeJumpResultBenchmark(
    currentValue: Double,
    unit: MetricUnit,
    history: List<AthleteEvolutionPoint>,
): JumpResultBenchmark? {
    if (!currentValue.isFinite() || currentValue <= 0.0) return null
    val compatible = history.filter { it.unit == unit.storageKey && it.value.isFinite() && it.value > 0.0 }
    if (compatible.isEmpty()) return null
    val previousBest = compatible.maxOf { it.value }
    val previousLast = compatible.last().value
    val deltaBest = currentValue - previousBest
    val isNewRecord = deltaBest > 1e-6
    val percentOfBest = ((currentValue / previousBest) * 100.0).roundToInt().coerceAtLeast(1)
    return JumpResultBenchmark(
        currentValue = currentValue,
        unit = unit,
        previousBestValue = previousBest,
        previousLastValue = previousLast,
        isNewRecord = isNewRecord,
        deltaFromBest = deltaBest,
        percentOfBest = percentOfBest,
        deltaFromLast = currentValue - previousLast,
    )
}

class ResultViewModel internal constructor(
    private val repository: JumpRepository,
    private val grants: com.openjump.app.video.VideoUriGrantReconciler,
    private val requestReconcile: () -> Unit,
) : ViewModel() {
    private var retainedUri: String? = null
    private var draftLease: com.openjump.app.video.VideoUriGrantReconciler.Lease? = null

    private val _saveState = MutableStateFlow<SaveState>(SaveState.Idle)
    val saveState: StateFlow<SaveState> = _saveState.asStateFlow()

    private val _benchmark = MutableStateFlow<JumpResultBenchmark?>(null)
    val benchmark: StateFlow<JumpResultBenchmark?> = _benchmark.asStateFlow()
    private var benchmarkKey: String? = null
    private var benchmarkJob: Job? = null

    fun loadBenchmark(
        athleteId: Long,
        protocolId: ProtocolId,
        side: MeasurementSide?,
        currentMetric: MetricValue,
    ) {
        if (athleteId <= 0L || protocolId == ProtocolId.ASYMMETRY) {
            _benchmark.value = null
            return
        }
        val key = "$athleteId:${protocolId.storageKey}:${side?.storageKey}:${currentMetric.unit.storageKey}:${currentMetric.value}"
        if (benchmarkKey == key) return
        benchmarkKey = key
        benchmarkJob?.cancel()
        benchmarkJob = viewModelScope.launch {
            val computed = runCatching {
                val points = withContext(Dispatchers.IO) {
                    repository.athleteJumpEvolution(athleteId, protocolId.storageKey, side?.storageKey)
                }
                computeJumpResultBenchmark(currentMetric.value, currentMetric.unit, points)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            if (benchmarkKey == key) {
                _benchmark.value = computed
            }
        }
    }

    fun presentLive(draft: MeasurementDraft, detectedFps: Int): LiveResultPresentation {
        if (retainedUri != draft.videoUri) {
            draftLease?.close()
            retainedUri = draft.videoUri
            draftLease = draft.videoUri?.let { grants.registerOwner(setOf(it)) }
        }
        val result = ProtocolCalculator.compute(draft)
        return LiveResultPresentation(result, ResultPresenter.presentLive(draft, result, detectedFps))
    }

    fun save(
        draft: MeasurementDraft,
        result: ProtocolResult,
        detectedFps: Int,
        frameIndex: VideoFrameIndex? = null,
        onSaved: (List<PersonalRecord>) -> Unit,
    ) {
        if (_saveState.value == SaveState.Saving || _saveState.value == SaveState.Saved) return
        _saveState.value = SaveState.Saving
        // Synchronous lease closes reset-before-Room-commit; live UI keeps its separate lease on failure.
        val saveLease = draft.videoUri?.let { grants.registerOwner(setOf(it)) }
        viewModelScope.launchWithLease(saveLease, onCompletion = requestReconcile) {
            try {
                val id = repository.save(draft, result, detectedFps, frameIndex = frameIndex)
                // A failed optional PR query must never turn a successful save into a retry.
                val records = runCatching { repository.recordsWonBy(draft.athleteId, id) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                    .getOrDefault(emptyList())
                _saveState.value = SaveState.Saved
                onSaved(records)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _saveState.value = SaveState.Error(
                    error.message ?: "Unable to save measurement.",
                )
            }
        }
    }

    override fun onCleared() {
        draftLease?.close()
        requestReconcile()
        super.onCleared()
    }

    fun clearError() {
        if (_saveState.value is SaveState.Error) _saveState.value = SaveState.Idle
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as OpenJumpApp
                ResultViewModel(app.repository, app.videoUriGrantReconciler, app::requestVideoUriReconciliation)
            }
        }
    }
}
