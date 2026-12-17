package com.openjump.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.openjump.app.OpenJumpApp
import com.openjump.app.data.EncoderRepository
import com.openjump.app.data.HistoryQuery
import com.openjump.app.data.JumpRepository
import com.openjump.app.data.angles.observeAngleHistoryAtomically
import com.openjump.app.ui.history.AngleAnalysisHistoryEntry
import com.openjump.app.ui.history.AngleHistorySource
import com.openjump.app.ui.history.MeasurementHistoryItem
import com.openjump.app.ui.history.mergeMeasurementHistory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repository: JumpRepository,
    encoderRepository: EncoderRepository,
    private val angleRecentReader: (suspend () -> List<AngleAnalysisHistoryEntry>)? = null,
) : ViewModel() {

    private val recentAngles = MutableStateFlow<List<AngleAnalysisHistoryEntry>?>(null)
    private var refreshJob: Job? = null

    init {
        refresh()
    }

    /** Global recent activity feed shared by the Home surface (Jumps + Encoder + Angles). */
    // null keeps the demo out of view until all three sources have reported.
    val recentActivity: StateFlow<List<MeasurementHistoryItem>?> = combine(
        repository.recentFive(),
        encoderRepository.recentFive(),
        recentAngles,
    ) { jumps, encoderSessions, angles ->
        if (angles == null && jumps.isEmpty() && encoderSessions.isEmpty()) return@combine null
        mergeMeasurementHistory(
            jumps = jumps,
            encoderSessions = encoderSessions,
            limit = RECENT_ACTIVITY_LIMIT,
            angleAnalyses = angles.orEmpty(),
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    fun refresh() {
        // Coalesce back-to-back startup/ON_RESUME calls so cold start doesn't launch duplicate angle queries.
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            val loaded = runCatching {
                withContext(Dispatchers.IO) {
                    angleRecentReader?.invoke() ?: loadRecentAngles(repository)
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull() ?: recentAngles.value.orEmpty()
            recentAngles.value = loaded
        }
    }

    companion object {
        private const val RECENT_ACTIVITY_LIMIT = 3
        private const val RECENT_ANGLES_FETCH_LIMIT = 5

        private suspend fun loadRecentAngles(repository: JumpRepository): List<AngleAnalysisHistoryEntry> =
            coroutineScope {
                val query = HistoryQuery()
                val legacyDeferred = async {
                    repository.angleHistoryPage(query, null, RECENT_ANGLES_FETCH_LIMIT).map {
                        AngleAnalysisHistoryEntry(
                            id = it.id,
                            dateTime = it.dateTime,
                            athleteId = it.athleteId,
                            athleteName = it.athleteName,
                            markCount = it.markCount,
                            videoUri = it.videoUri,
                            firstMarkName = it.firstMarkName,
                        )
                    }
                }
                val multiFrameDeferred = async {
                    observeAngleHistoryAtomically {
                        repository.angleV2HistoryPage(query, null, RECENT_ANGLES_FETCH_LIMIT)
                    }.let { observation ->
                        observation.value.map {
                            AngleAnalysisHistoryEntry(
                                id = it.id,
                                dateTime = it.dateTime,
                                athleteId = it.athleteId,
                                athleteName = it.athleteName,
                                markCount = it.markCount,
                                videoUri = null,
                                source = AngleHistorySource.MULTI_FRAME,
                                restoreToken = observation.restoreToken,
                                firstMarkName = it.firstMarkName,
                            )
                        }
                    }
                }
                legacyDeferred.await() + multiFrameDeferred.await()
            }

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app =
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as OpenJumpApp
                HomeViewModel(app.repository, app.encoderRepository)
            }
        }
    }
}
