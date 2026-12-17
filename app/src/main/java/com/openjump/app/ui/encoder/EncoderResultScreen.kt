package com.openjump.app.ui.encoder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import kotlin.math.abs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openjump.app.R
import com.openjump.app.encoder.EncoderAnalysis
import com.openjump.app.encoder.EncoderAnalysisWarnings
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.encoder.EncoderMetric
import com.openjump.app.encoder.EncoderMetricKey
import com.openjump.app.encoder.EncoderMetricUnit
import com.openjump.app.encoder.EncoderRepetition
import com.openjump.app.encoder.EncoderResultDerivedMetrics
import com.openjump.app.encoder.EncoderSeriesKind
import com.openjump.app.encoder.MetricValidity
import com.openjump.app.encoder.RepetitionQuality
import com.openjump.app.protocol.VideoSource
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.StatusPill
import com.openjump.app.ui.components.WeightRulerPreset
import com.openjump.app.ui.components.WeightRulerSheet
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import com.openjump.app.video.VideoFrameIndex
import com.openjump.app.video.VideoFrameIndexer
import com.openjump.app.video.EncoderPlaybackCoordinator
import com.openjump.app.ui.explanationResource
import com.openjump.app.ui.titleResource
import com.openjump.app.ui.result.JumpResultShareCardData
import com.openjump.app.ui.result.JumpResultShareMetric
import com.openjump.app.ui.result.JumpResultShareStager
import com.openjump.app.ui.result.ResultNoteDialog
import com.openjump.app.ui.result.ResultShareStudioSheet
import com.openjump.app.ui.result.ShareCardRepetitionBar
import com.openjump.app.ui.result.buildEncoderVideoExportSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EncoderResultScreen(
    onHome: () -> Unit,
    onCorrect: () -> Unit,
    onDiscard: () -> Unit,
    onSaved: (() -> Unit)? = null,
    athleteName: String? = null,
    viewModel: EncoderResultViewModel = viewModel(factory = EncoderResultViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showShareStudio by rememberSaveable { mutableStateOf(false) }
    var sharingCard by rememberSaveable { mutableStateOf(false) }
    var shareError by rememberSaveable { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSamplesExport by rememberSaveable { mutableStateOf(false) }
    val shareScope = rememberCoroutineScope()
    val context = LocalContext.current
    val contentState = state as? EncoderResultState.Content
    Scaffold(
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.encoder_result_title),
                onNavigationClick = onCorrect,
                navigationContentDescription = stringResource(R.string.result_correct),
                actions = {
                    if (contentState != null) {
                        IconButton(
                            onClick = {
                                shareError = false
                                showShareStudio = true
                            },
                            enabled = !sharingCard && !contentState.saving,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_angle_share),
                                contentDescription = stringResource(R.string.result_share_action),
                            )
                        }
                        if (hasExportableSamples(contentState.analysis.samples)) {
                            Box {
                                IconButton(
                                    onClick = { showOverflowMenu = true },
                                    enabled = !contentState.saving,
                                    modifier = Modifier.testTag("encoder-result-more-actions"),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_more_vert),
                                        contentDescription = stringResource(R.string.encoder_reference_more_options),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.encoder_samples_export_action)) },
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_export),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        },
                                        enabled = !contentState.saving,
                                        modifier = Modifier.testTag("encoder-result-export-samples"),
                                        onClick = {
                                            showOverflowMenu = false
                                            showSamplesExport = true
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        when (val current = state) {
            EncoderResultState.Loading -> Loading(Modifier.padding(padding))
            is EncoderResultState.Error -> Problem(
                stringResource(R.string.encoder_result_error_body),
                viewModel::analyze,
                Modifier.padding(padding),
            )
            is EncoderResultState.Content -> EncoderResultContent(
                analysis = current.analysis,
                saveError = current.saveError,
                onCorrect = onCorrect,
                onDiscard = onDiscard,
                onSave = {
                    viewModel.save {
                        if (onSaved != null) onSaved()
                        else {
                            com.openjump.app.video.AppSession.reset()
                            onHome()
                        }
                    }
                },
                saving = current.saving,
                saved = current.savedId != null,
                derived = current.derived,
                onLoadChange = viewModel::setLoad,
                loadEditEnabled = current.canEditLoad(),
                noteDraft = current.noteDraft,
                onNoteChange = viewModel::editNote,
                onRemoveRepetition = if (!current.saving && current.savedId == null) {
                    viewModel::removeRepetition
                } else null,
                onHome = onHome,
                videoUri = current.videoUri,
                videoIndex = current.videoIndex,
                modifier = Modifier.padding(padding),
            )
        }
    }
    if (showShareStudio && contentState != null) {
        val shareDateTime = remember(showShareStudio) { System.currentTimeMillis() }
        EncoderShareStudioHost(
            analysis = contentState.analysis,
            videoUri = contentState.videoUri,
            videoIndex = contentState.videoIndex,
            athleteName = athleteName,
            dateTime = shareDateTime,
            sharing = sharingCard,
            shareError = shareError,
            onShare = { cardData, chooserTitle, options, photos ->
                sharingCard = true
                shareError = false
                shareScope.launch {
                    val launched = runCatching {
                        JumpResultShareStager.share(context, cardData, chooserTitle, options, photos)
                    }.getOrDefault(false)
                    sharingCard = false
                    if (launched) showShareStudio = false else shareError = true
                }
            },
            onDismiss = { showShareStudio = false },
        )
    }

    if (showSamplesExport && contentState != null) {
        EncoderSamplesCsvExportDialog(
            samples = contentState.analysis.samples,
            onDismiss = { showSamplesExport = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedEncoderResultScreen(
    sessionId: Long,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    viewModel: SavedEncoderResultViewModel = viewModel(factory = SavedEncoderResultViewModel.factory(sessionId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val deleting by viewModel.deleting.collectAsStateWithLifecycle()
    val deleteFailed by viewModel.deleteFailed.collectAsStateWithLifecycle()
    val noteState by viewModel.noteState.collectAsStateWithLifecycle()
    val derived by viewModel.derived.collectAsStateWithLifecycle()
    val loadBusy by viewModel.loadBusy.collectAsStateWithLifecycle()
    val repetitionsBusy by viewModel.repetitionsBusy.collectAsStateWithLifecycle()
    val actionError by viewModel.actionError.collectAsStateWithLifecycle()
    var editNote by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showMetricsHelp by remember { mutableStateOf(false) }
    var showShareStudio by rememberSaveable { mutableStateOf(false) }
    var sharingCard by rememberSaveable { mutableStateOf(false) }
    var shareError by rememberSaveable { mutableStateOf(false) }
    var showSamplesExport by rememberSaveable { mutableStateOf(false) }
    val shareScope = rememberCoroutineScope()
    val context = LocalContext.current
    val savedContent = state as? SavedEncoderState.Content
    Scaffold(
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.encoder_saved_title),
                onNavigationClick = { if (!noteState.saving && !repetitionsBusy) onBack() },
                navigationContentDescription = stringResource(R.string.common_back),
                actions = {
                    if (savedContent != null) {
                        IconButton(
                            onClick = {
                                shareError = false
                                showShareStudio = true
                            },
                            enabled = !deleting && !noteState.saving && !sharingCard && !loadBusy && !repetitionsBusy,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_angle_share),
                                contentDescription = stringResource(R.string.result_share_action),
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                enabled = !deleting && !noteState.saving && !loadBusy && !repetitionsBusy,
                                modifier = Modifier.testTag("encoder-saved-more-actions"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_more_vert),
                                    contentDescription = stringResource(R.string.encoder_reference_more_options),
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                            ) {
                                if (hasExportableSamples(savedContent.stored.analysis.samples)) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.encoder_samples_export_action)) },
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_export),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        },
                                        enabled = !deleting && !noteState.saving && !sharingCard && !loadBusy && !repetitionsBusy,
                                        modifier = Modifier.testTag("encoder-saved-export-samples"),
                                        onClick = {
                                            showOverflowMenu = false
                                            showSamplesExport = true
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.encoder_understand_metrics)) },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_info),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showMetricsHelp = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(R.string.result_delete_action),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_delete_outline),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        confirmDelete = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        when (val current = state) {
            SavedEncoderState.Loading -> Loading(Modifier.padding(padding))
            SavedEncoderState.Missing -> Problem(
                message = stringResource(R.string.encoder_session_missing),
                action = onBack,
                modifier = Modifier.padding(padding),
                actionLabel = stringResource(R.string.common_back),
            )
            is SavedEncoderState.Error -> Problem(
                stringResource(R.string.encoder_result_error_body),
                viewModel::load,
                Modifier.padding(padding),
            )
            is SavedEncoderState.Content -> EncoderResultContent(
                analysis = current.stored.analysis,
                persistedContext = PersistedEncoderContext(
                    athleteName = current.stored.athleteName,
                    dateTime = current.stored.dateTime,
                    source = current.stored.source,
                ),
                videoUri = current.stored.videoUri,
                noteDraft = current.stored.notes,
                noteEnabled = !deleting && !noteState.saving && !loadBusy && !repetitionsBusy,
                derived = derived,
                onLoadChange = viewModel::editLoad,
                loadEditEnabled = viewModel.canEditLoad(),
                loadBusy = loadBusy,
                onRemoveRepetition = if (viewModel.canEditRepetitions()) {
                    { ordinal -> viewModel.removeRepetition(ordinal) }
                } else null,
                onNoteEdit = { editNote = true },
                onNoteDelete = { editNote = true },
                modifier = Modifier.padding(padding),
            )
        }
    }

    if (showMetricsHelp) EncoderMetricsHelpSheet(onDismiss = { showMetricsHelp = false })

    if (showShareStudio && savedContent != null) {
        EncoderShareStudioHost(
            analysis = savedContent.stored.analysis,
            videoUri = savedContent.stored.videoUri,
            athleteName = savedContent.stored.athleteName,
            dateTime = savedContent.stored.dateTime,
            sharing = sharingCard,
            shareError = shareError,
            onShare = { cardData, chooserTitle, options, photos ->
                sharingCard = true
                shareError = false
                shareScope.launch {
                    val launched = runCatching {
                        JumpResultShareStager.share(context, cardData, chooserTitle, options, photos)
                    }.getOrDefault(false)
                    sharingCard = false
                    if (launched) showShareStudio = false else shareError = true
                }
            },
            onDismiss = { showShareStudio = false },
        )
    }

    if (showSamplesExport && savedContent != null) {
        EncoderSamplesCsvExportDialog(
            samples = savedContent.stored.analysis.samples,
            onDismiss = { showSamplesExport = false },
        )
    }

    if (editNote) {
        ResultNoteDialog(
            state = noteState,
            onDraftChange = viewModel::editNote,
            onSave = { viewModel.saveNote { editNote = false } },
            onDelete = if ((state as? SavedEncoderState.Content)?.stored?.notes != null) {{ viewModel.deleteNote { editNote = false } }} else null,
            onRetry = viewModel::retryNote,
            onDismiss = { editNote = false },
        )
    }

    if (actionError != null) {
        AlertDialog(
            onDismissRequest = viewModel::acknowledgeActionError,
            title = { Text(stringResource(R.string.encoder_save_error_title)) },
            text = { Text(stringResource(R.string.encoder_save_error_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.acknowledgeActionError()
                    },
                ) {
                    Text(stringResource(R.string.video_source_close))
                }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.result_delete_title)) },
            text = { Text(stringResource(R.string.result_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete(onDeleted)
                    },
                ) {
                    Text(
                        stringResource(R.string.result_delete_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (deleteFailed) {
        AlertDialog(
            onDismissRequest = viewModel::acknowledgeDeleteFailure,
            title = { Text(stringResource(R.string.result_delete_title)) },
            text = { Text(stringResource(R.string.result_delete_error)) },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(onDeleted) }) {
                    Text(stringResource(R.string.common_retry))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::acknowledgeDeleteFailure) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

data class PersistedEncoderContext(
    val athleteName: String?,
    val dateTime: Long,
    val source: VideoSource,
)

private data class EncoderDeleteConfirmation(
    val ordinal: Int,
    val onConfirm: () -> Unit,
)

private data class EncoderConfirmation(
    val title: Int,
    val message: Int,
    val confirm: Int,
    val onConfirm: () -> Unit,
) {
    companion object {
        fun SAVE_ANYWAY(onConfirm: () -> Unit) = EncoderConfirmation(
            R.string.encoder_save_anyway_title,
            R.string.encoder_save_anyway_message,
            R.string.encoder_save_anyway_confirm,
            onConfirm,
        )

        fun DISCARD(onConfirm: () -> Unit) = EncoderConfirmation(
            R.string.encoder_discard_title,
            R.string.encoder_discard_message,
            R.string.encoder_discard_confirm,
            onConfirm,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EncoderResultContent(
    analysis: EncoderAnalysis,
    modifier: Modifier = Modifier,
    persistedContext: PersistedEncoderContext? = null,
    saveError: String? = null,
    onCorrect: (() -> Unit)? = null,
    onDiscard: (() -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    saving: Boolean = false,
    saved: Boolean = false,
    /** Instant power / estimated 1RM for the current load (never recomputed by the screen). */
    derived: EncoderResultDerivedMetrics = EncoderResultDerivedMetrics(),
    onHome: (() -> Unit)? = null,
    videoUri: String? = null,
    videoIndex: VideoFrameIndex? = null,
    noteDraft: String? = "",
    noteEnabled: Boolean = true,
    onNoteChange: ((String) -> Unit)? = null,
    onNoteEdit: (() -> Unit)? = null,
    onNoteDelete: (() -> Unit)? = null,
    onRemoveRepetition: ((Int) -> Unit)? = null,
    /** Load-only correction callback; shared by the fresh and the saved result screens. */
    onLoadChange: ((Double) -> Unit)? = null,
    loadEditEnabled: Boolean = false,
    loadBusy: Boolean = false,
    onPlaybackPlayerLifecycleChanged: ((Boolean) -> Unit)? = null,
) {
    var uiState by rememberSaveable(stateSaver = EncoderResultUiState.StateSaver) {
        mutableStateOf(EncoderResultUiState.initial(analysis.repetitions))
    }
    LaunchedEffect(analysis.repetitions) {
        uiState = uiState.reconcile(analysis.repetitions)
    }
    var showMetricsHelp by remember { mutableStateOf(false) }
    val helpDescription = stringResource(R.string.encoder_understand_metrics)
    var detailsExpanded by rememberSaveable { mutableStateOf(false) }
    var trajectoryExpanded by rememberSaveable { mutableStateOf(false) }
    var analysisSeriesKind by rememberSaveable { mutableStateOf(EncoderSeriesKind.POSITION) }
    var notesExpanded by rememberSaveable { mutableStateOf(false) }
    var warningsExpanded by rememberSaveable { mutableStateOf(false) }
    var technicalExpanded by rememberSaveable { mutableStateOf(false) }
    var contextExpanded by rememberSaveable { mutableStateOf(false) }
    var showSaveErrorDetails by remember { mutableStateOf(false) }
    var showLoadRuler by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<EncoderConfirmation?>(null) }
    var deleteConfirmation by remember { mutableStateOf<EncoderDeleteConfirmation?>(null) }
    val selected = uiState.selectedOrdinal?.let { ordinal ->
        analysis.repetitions.firstOrNull { it.ordinal == ordinal }
    }
    val hasNoValidRepetitions = analysis.validRepetitions.isEmpty()
    val insights = remember(analysis) { EncoderSummaryInsights.summarize(analysis) }
    val remainingWarnings = remember(analysis.warnings) {
        analysis.warnings.filterNot(::isCriticalEncoderWarning)
    }
    val showSaveAction = onSave != null && !saved
    var videoVisit by remember(analysis) { mutableIntStateOf(0) }
    val playbackCoordinator = remember(analysis, videoVisit) { EncoderPlaybackCoordinator() }
    var videoIntentState by remember(analysis) { mutableStateOf(EncoderResultVideoIntentState()) }
    // Pre-index and retain the VideoFrameIndex across tab switches so entering Video on saved
    // sessions is instant and never flashes "Preparing video…" repeatedly.
    val preloadContext = LocalContext.current
    val preloadApp = remember(preloadContext.applicationContext) {
        preloadContext.applicationContext as? com.openjump.app.OpenJumpApp
    }
    var retainedVideoIndex by remember(videoUri, videoIndex) { mutableStateOf(videoIndex) }
    LaunchedEffect(videoUri, videoIndex) {
        if (retainedVideoIndex != null) return@LaunchedEffect
        val uriText = videoUri?.trim()
        if (uriText.isNullOrEmpty()) return@LaunchedEffect
        val lease = preloadApp?.videoUriGrantReconciler?.registerOwner(setOf(uriText))
        try {
            val preloaded = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = android.net.Uri.parse(uriText)
                    check(!uri.scheme.isNullOrBlank()) { "invalid video URI" }
                    VideoFrameIndexer.indexFromUri(preloadContext, uri)
                }.getOrElse { error ->
                    if (error is CancellationException) throw error
                    null
                }
            }
            if (preloaded != null && retainedVideoIndex == null) {
                retainedVideoIndex = preloaded
            }
        } finally {
            lease?.close()
            if (lease != null) preloadApp.requestVideoUriReconciliation()
        }
    }
    val summaryScrollState = rememberLazyListState()
    val repetitionsScrollState = rememberLazyListState()
    val analysisScrollState = rememberLazyListState()
    val analysisSelectorState = rememberLazyListState()
    val videoScrollState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = uiState.view.ordinal,
        pageCount = { EncoderResultView.entries.size },
    )

    fun enterVideo(targetRepetition: EncoderRepetition? = selected) {
        videoIntentState = videoIntentState.enterVideo(targetRepetition, analysis.samples)
        if (uiState.view != EncoderResultView.VIDEO) videoVisit++
        uiState = targetRepetition?.let { uiState.showSelectedInVideo(analysis.repetitions, it.ordinal) }
            ?: uiState.show(EncoderResultView.VIDEO)
    }

    fun changeSelectedRepetition(ordinal: Int, next: EncoderResultUiState) {
        uiState = next
        videoIntentState = videoIntentState.selectRepetition(ordinal)
    }

    // Keep HorizontalPager and uiState.view synchronized without mid-flight races or stuck offsets.
    var programmaticTargetPage by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(uiState.view) {
        val target = uiState.view.ordinal
        val needsMove = pagerState.currentPage != target || pagerState.currentPageOffsetFraction != 0f
        if (needsMove) {
            programmaticTargetPage = target
            try {
                if (abs(pagerState.currentPage - target) == 1) {
                    pagerState.animateScrollToPage(target)
                } else {
                    // Non-adjacent tab jumps snap directly so intermediate tabs and Video don't flash mid-slide.
                    pagerState.scrollToPage(target)
                }
            } finally {
                if (programmaticTargetPage == target) {
                    programmaticTargetPage = null
                }
            }
        }
    }
    LaunchedEffect(pagerState, analysis, insights) {
        snapshotFlow { pagerState.settledPage to pagerState.isScrollInProgress }
            .collect { (settled, scrolling) ->
                if (scrolling) return@collect
                val pendingTarget = programmaticTargetPage
                if (pendingTarget != null && settled != pendingTarget) return@collect
                val settledView = EncoderResultView.entries.getOrElse(settled) { EncoderResultView.SUMMARY }
                if (settledView != uiState.view) {
                    val liveSelected = uiState.selectedOrdinal?.let { ordinal ->
                        analysis.repetitions.firstOrNull { it.ordinal == ordinal }
                    }
                    if (settledView == EncoderResultView.VIDEO) {
                        enterVideo(liveSelected)
                    } else {
                        val returningToList = settledView == EncoderResultView.REPETITIONS &&
                            uiState.view == EncoderResultView.ANALYSIS
                        uiState = uiState.show(settledView)
                        if (returningToList) {
                            val index = analysis.repetitions.indexOfFirst { it.ordinal == liveSelected?.ordinal }
                            val headerOffset = if (insights.hasValidRepetitions) 1 else 0
                            if (index >= 0) repetitionsScrollState.scrollToItem(index + headerOffset)
                        }
                    }
                }
            }
    }

    LaunchedEffect(playbackCoordinator, uiState.view, selected?.ordinal) {
        if (uiState.view == EncoderResultView.VIDEO && selected != null && videoIntentState.pending == null) {
            videoIntentState = videoIntentState.enterVideo(selected, analysis.samples)
        }
    }
    LaunchedEffect(
        uiState.view,
        selected?.ordinal,
        videoIntentState.pending,
        playbackCoordinator,
    ) {
        if (uiState.view != EncoderResultView.VIDEO) return@LaunchedEffect
        playbackCoordinator.stateFlow.collect { playbackState ->
            val (remaining, intent) = videoIntentState.dispatchWhenReady(
                selectedOrdinal = selected?.ordinal,
                playerAvailable = playbackState.availability == com.openjump.app.video.EncoderPlaybackAvailability.AVAILABLE,
                requestOutstanding = playbackState.pendingSeek != null || playbackState.inFlightSeek != null,
            )
            if (intent != null) {
                playbackCoordinator.requestSeek(intent.sourcePtsUs)
                videoIntentState = remaining
            } else if (remaining != videoIntentState) {
                videoIntentState = remaining
            }
        }
    }

    LaunchedEffect(uiState.view, selected?.ordinal, analysis.repetitions) {
        if (uiState.view == EncoderResultView.ANALYSIS) {
            val index = analysis.repetitions.indexOfFirst { it.ordinal == selected?.ordinal }
            if (index >= 0) analysisSelectorState.animateScrollToItem(index)
        }
    }

    deleteConfirmation?.let { action ->
        val deleteTitle = stringResource(R.string.encoder_delete_repetition_title, action.ordinal + 1)
        val deleteMessage = stringResource(R.string.encoder_delete_repetition_message, action.ordinal + 1)
        val deleteConfirmLabel = stringResource(R.string.encoder_delete_repetition_confirm)
        val cancelLabel = stringResource(R.string.common_cancel)
        AlertDialog(
            onDismissRequest = { deleteConfirmation = null },
            title = { Text(deleteTitle) },
            text = { Text(deleteMessage) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteConfirmation = null
                        action.onConfirm()
                    },
                ) {
                    Text(
                        deleteConfirmLabel,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmation = null }) {
                    Text(cancelLabel)
                }
            },
        )
    }
    confirmation?.let { action ->
        val confirmTitle = stringResource(action.title)
        val confirmMessage = stringResource(action.message)
        val confirmButtonLabel = stringResource(action.confirm)
        val cancelLabel = stringResource(R.string.common_cancel)
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(confirmTitle) },
            text = { Text(confirmMessage) },
            confirmButton = {
                TextButton(onClick = { confirmation = null; action.onConfirm() }) {
                    Text(confirmButtonLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmation = null }) {
                    Text(cancelLabel)
                }
            },
        )
    }
    if (showMetricsHelp) EncoderMetricsHelpSheet(onDismiss = { showMetricsHelp = false })
    if (showLoadRuler && onLoadChange != null) {
        WeightRulerSheet(
            title = stringResource(
                if (analysis.setup.exercise == EncoderExercise.PULL_UP) {
                    R.string.encoder_added_load
                } else {
                    R.string.encoder_total_load
                },
            ),
            initialCanonicalKg = analysis.setup.loadKg,
            unitProfile = LocalUnitSystem.current,
            preset = WeightRulerPreset.BARBELL_LOAD,
            onDismiss = { showLoadRuler = false },
            onConfirmCanonicalKg = { canonicalKg ->
                showLoadRuler = false
                onLoadChange.invoke(canonicalKg)
            },
        )
    }
    if (showSaveErrorDetails && saveError != null) {
        val saveErrorTitle = stringResource(R.string.encoder_save_error_title)
        val cancelLabel = stringResource(R.string.common_cancel)
        AlertDialog(
            onDismissRequest = { showSaveErrorDetails = false },
            title = { Text(saveErrorTitle) },
            text = { Text(saveError) },
            confirmButton = {
                TextButton(onClick = { showSaveErrorDetails = false }) {
                    Text(cancelLabel)
                }
            },
        )
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWideLayout = maxWidth >= 600.dp
        val rowFontScale = LocalDensity.current.fontScale
        val useScrollableTabs = maxWidth < 340.dp || rowFontScale > 1.3f
        val rowInnerWidth = (maxWidth - (Spacing.screenHorizontal * 2) - (Spacing.md * 2)).coerceAtLeast(0.dp)
        val useFlowRowMetrics = rowInnerWidth < 300.dp || (rowFontScale >= 1.3f && rowInnerWidth < 400.dp)
        val flowRowMetricWidth = (rowInnerWidth - Spacing.sm) / 2
        val videoHeightCap = (maxHeight - 210.dp).coerceAtLeast(180.dp)
        Column(Modifier.fillMaxSize()) {
        val renderTabs: @Composable () -> Unit = {
            EncoderResultView.entries.forEach { view ->
                Tab(
                    modifier = Modifier.testTag("encoder-tab-${view.name.lowercase()}"),
                    selected = uiState.view == view,
                    onClick = {
                        if (view == EncoderResultView.VIDEO) {
                            if (uiState.view != EncoderResultView.VIDEO) enterVideo()
                        } else {
                            val returningToList = view == EncoderResultView.REPETITIONS &&
                                uiState.view == EncoderResultView.ANALYSIS
                            uiState = uiState.show(view)
                            if (returningToList) {
                                val index = analysis.repetitions.indexOfFirst { it.ordinal == selected?.ordinal }
                                val headerOffset = if (insights.hasValidRepetitions) 1 else 0
                                if (index >= 0) coroutineScope.launch {
                                    // Make the shared selection visible, including after changing R in Analysis.
                                    repetitionsScrollState.scrollToItem(index + headerOffset)
                                }
                            }
                        }
                    },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = {
                        Text(
                            stringResource(view.titleResource()),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        if (useScrollableTabs) {
            PrimaryScrollableTabRow(
                selectedTabIndex = uiState.view.ordinal,
                edgePadding = Spacing.screenHorizontal,
                tabs = renderTabs,
            )
        } else {
            PrimaryTabRow(
                selectedTabIndex = uiState.view.ordinal,
                tabs = renderTabs,
            )
        }
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { page ->
        val pageView = EncoderResultView.entries.getOrElse(page) { EncoderResultView.SUMMARY }
        val pageScrollState = when (pageView) {
            EncoderResultView.SUMMARY -> summaryScrollState
            EncoderResultView.REPETITIONS -> repetitionsScrollState
            EncoderResultView.ANALYSIS -> analysisScrollState
            EncoderResultView.VIDEO -> videoScrollState
        }
        val activeTagModifier = if (pageView == uiState.view) {
            Modifier.testTag("encoder-result-content")
        } else {
            Modifier
        }
        Column(modifier = Modifier.fillMaxSize()) {
            if (pageView == EncoderResultView.ANALYSIS && selected != null) {
                EncoderAnalysisRepetitionSelector(
                    repetitions = analysis.repetitions,
                    selectedOrdinal = selected.ordinal,
                    state = analysisSelectorState,
                    onSelect = { ordinal ->
                        changeSelectedRepetition(
                            ordinal,
                            uiState.selectFromAnalysis(analysis.repetitions, ordinal),
                        )
                    },
                )
            }
            LazyColumn(
                state = pageScrollState,
                modifier = Modifier.weight(1f).fillMaxWidth().then(activeTagModifier),
                contentPadding = PaddingValues(
                    horizontal = Spacing.screenHorizontal,
                    vertical = Spacing.md,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
            when (pageView) {
                EncoderResultView.SUMMARY -> {
                    item {
                        EncoderResultHeading(
                            analysis = analysis,
                            persistedContext = persistedContext,
                            onHelp = { showMetricsHelp = true },
                            helpDescription = helpDescription,
                            loadEditEnabled = loadEditEnabled && !loadBusy,
                            onEditLoad = onLoadChange?.let { { showLoadRuler = true } },
                        )
                    }
                    if (isWideLayout && analysis.repetitions.isNotEmpty() && !hasNoValidRepetitions) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(Modifier.weight(1f)) {
                                    EncoderSetSummary(analysis, derived, insights)
                                }
                                Box(Modifier.weight(1.05f)) {
                                    EncoderMcvChart(
                                        analysis = analysis,
                                        modifier = Modifier.testTag("encoder-summary-mcv-chart"),
                                        onInspectRepetition = { ordinal ->
                                            changeSelectedRepetition(
                                                ordinal,
                                                uiState.selectFromList(analysis.repetitions, ordinal),
                                            )
                                            coroutineScope.launch { analysisScrollState.scrollToItem(0) }
                                        },
                                        onInspectVideo = if (!videoUri.isNullOrBlank()) {
                                            { ordinal ->
                                                enterVideo(analysis.repetitions.firstOrNull { it.ordinal == ordinal })
                                            }
                                        } else null,
                                    )
                                }
                            }
                        }
                    } else {
                        item { EncoderSetSummary(analysis, derived, insights) }
                    }
                    if (hasNoValidRepetitions) {
                        item {
                            EncoderInfoNote(
                                stringResource(R.string.encoder_correct_no_valid_title),
                                stringResource(R.string.encoder_warning_no_valid_repetitions),
                                modifier = Modifier.testTag("encoder-critical-no-valid"),
                                warning = true,
                            )
                        }
                    }
                    if (!analysis.timingDecision.isReliable) {
                        item {
                            EncoderInfoNote(
                                stringResource(R.string.encoder_review_session),
                                stringResource(R.string.encoder_warning_unreliable_timeline),
                                modifier = Modifier.testTag("encoder-critical-timeline"),
                                warning = true,
                            )
                        }
                    }
                    if (analysis.warnings.any { it == EncoderAnalysisWarnings.TRACKING_LOST }) {
                        item {
                            EncoderInfoNote(
                                stringResource(R.string.encoder_review_session),
                                stringResource(R.string.encoder_warning_tracking_lost),
                                modifier = Modifier.testTag("encoder-critical-tracking-lost"),
                                warning = true,
                            )
                        }
                    }
                    if (analysis.warnings.any { it == EncoderAnalysisWarnings.NO_REPETITIONS }) {
                        item {
                            EncoderInfoNote(
                                stringResource(R.string.encoder_review_session),
                                stringResource(R.string.encoder_warning_no_repetitions),
                                modifier = Modifier.testTag("encoder-critical-no-repetitions"),
                                warning = true,
                            )
                        }
                    }
                    if (hasNoValidRepetitions && onCorrect != null) {
                        item {
                            Column(
                                modifier = Modifier.testTag("encoder-correct-before-chart"),
                                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                Button(onClick = onCorrect, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.encoder_correct_results))
                                }
                                if (onDiscard != null) {
                                    TextButton(
                                        onClick = {
                                            confirmation = EncoderConfirmation.DISCARD { onDiscard.invoke() }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) { Text(stringResource(R.string.encoder_discard_and_return)) }
                                }
                            }
                        }
                    }
                    if (analysis.repetitions.isNotEmpty() && (!isWideLayout || hasNoValidRepetitions)) {
                        item {
                            EncoderMcvChart(
                                analysis = analysis,
                                modifier = Modifier.testTag("encoder-summary-mcv-chart"),
                                onInspectRepetition = { ordinal ->
                                    changeSelectedRepetition(
                                        ordinal,
                                        uiState.selectFromList(analysis.repetitions, ordinal),
                                    )
                                    coroutineScope.launch { analysisScrollState.scrollToItem(0) }
                                },
                                onInspectVideo = if (!videoUri.isNullOrBlank()) {
                                    { ordinal ->
                                        enterVideo(analysis.repetitions.firstOrNull { it.ordinal == ordinal })
                                    }
                                } else null,
                            )
                        }
                    }
                    // Notes prioritized ahead of technical telemetry.
                    item {
                        if (onNoteEdit != null && onNoteChange == null) {
                            SavedNotesQuickCard(
                                note = noteDraft,
                                enabled = noteEnabled && !saving && !saved,
                                onEdit = onNoteEdit,
                            )
                        } else {
                            EncoderDisclosure(
                                title = stringResource(R.string.encoder_result_notes),
                                preview = noteDraft?.takeIf(String::isNotBlank),
                                expanded = notesExpanded,
                                onToggle = { notesExpanded = !notesExpanded },
                                testTag = "encoder-disclosure-notes",
                            ) {
                                com.openjump.app.ui.result.ResultNotesSection(
                                    note = noteDraft,
                                    onNoteChange = onNoteChange,
                                    enabled = noteEnabled && !saving && !saved,
                                    onEdit = onNoteEdit,
                                    onDelete = onNoteDelete,
                                )
                            }
                        }
                    }
                    if (remainingWarnings.isNotEmpty()) {
                        item {
                            EncoderDisclosure(
                                title = stringResource(R.string.encoder_result_warnings, remainingWarnings.size),
                                expanded = warningsExpanded,
                                onToggle = { warningsExpanded = !warningsExpanded },
                                testTag = "encoder-disclosure-warnings",
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                    remainingWarnings.forEach { warning ->
                                        EncoderInfoNote(
                                            stringResource(R.string.encoder_review_session),
                                            localizedEncoderWarning(warning),
                                            warning = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item {
                        EncoderTechnicalDetails(
                            analysis = analysis,
                            expanded = technicalExpanded,
                            onToggle = { technicalExpanded = !technicalExpanded },
                        )
                    }
                    persistedContext?.let { context ->
                        item {
                            EncoderDisclosure(
                                title = stringResource(R.string.encoder_result_context),
                                expanded = contextExpanded,
                                onToggle = { contextExpanded = !contextExpanded },
                                testTag = "encoder-disclosure-context",
                            ) { PersistedEncoderContextCard(context) }
                        }
                    }
                    if (onHome != null) {
                        item {
                            OutlinedButton(onClick = onHome, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.result_back_home))
                            }
                        }
                    }
                }

                EncoderResultView.REPETITIONS -> {
                    if (analysis.repetitions.isEmpty()) {
                        item { Text(stringResource(R.string.encoder_warning_no_repetitions)) }
                    } else {
                        if (insights.hasValidRepetitions) {
                            item { EncoderRepetitionsSummaryStrip(insights) }
                        }
                        itemsIndexed(analysis.repetitions, key = { _, repetition -> "rep-${repetition.ordinal}" }) { _, repetition ->
                            RepetitionRow(
                                analysis = analysis,
                                repetition = repetition,
                                bestMcvMps = insights.bestMcvMps,
                                bodyWeightKg = derived.bodyWeightKg,
                                selected = repetition.ordinal == selected?.ordinal,
                                isBest = isCanonicalBestMcv(repetition, analysis.bestMcv),
                                useFlowMetrics = useFlowRowMetrics,
                                flowMetricWidth = flowRowMetricWidth,
                                onClick = {
                                    changeSelectedRepetition(
                                        repetition.ordinal,
                                        uiState.selectFromList(analysis.repetitions, repetition.ordinal),
                                    )
                                    coroutineScope.launch { analysisScrollState.scrollToItem(0) }
                                },
                                onDeleteClick = if (onRemoveRepetition != null && !saving && !saved) {
                                    {
                                        deleteConfirmation = EncoderDeleteConfirmation(
                                            ordinal = repetition.ordinal,
                                            onConfirm = {
                                                uiState = uiState.afterRemoval(analysis.repetitions, repetition.ordinal)
                                                videoIntentState = videoIntentState.clearForRemoval()
                                                onRemoveRepetition(repetition.ordinal)
                                            },
                                        )
                                    }
                                } else null,
                                modifier = Modifier.testTag("encoder-repetition-row-${repetition.ordinal + 1}"),
                            )
                        }
                    }
                }

                EncoderResultView.ANALYSIS -> {
                    if (selected == null) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.encoder_result_tab_analysis),
                                    modifier = Modifier.weight(1f).semantics { heading() },
                                    style = OpenJumpTypes.SectionTitle,
                                )
                                IconButton(
                                    onClick = { showMetricsHelp = true },
                                    modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).semantics {
                                        contentDescription = helpDescription
                                    }.testTag("encoder-analysis-help"),
                                ) { Icon(painterResource(R.drawable.ic_info), contentDescription = null) }
                            }
                        }
                        item { Text(stringResource(R.string.encoder_warning_no_repetitions)) }
                        item { EncoderTrajectoryChart(analysis, null) }
                    } else {
                        val repetition = selected
                        val tempo = EncoderSummaryInsights.tempoFor(repetition)
                        item {
                            SelectedRepetitionAnalysisHeader(
                                analysis = analysis,
                                repetition = repetition,
                                bestMcvMps = insights.bestMcvMps,
                                bodyWeightKg = derived.bodyWeightKg,
                                isBest = isCanonicalBestMcv(repetition, analysis.bestMcv),
                                onHelp = { showMetricsHelp = true },
                                helpDescription = helpDescription,
                            )
                        }
                        if (tempo.hasAnyPhase) {
                            item(key = "tempo-${repetition.ordinal}") {
                                RepetitionTempoCard(tempo)
                            }
                        }
                        item(key = "time-series-${repetition.ordinal}") {
                            EncoderTimeCharts(
                                analysis = analysis,
                                repetition = repetition,
                                coordinator = playbackCoordinator,
                                selectedKind = analysisSeriesKind,
                                onSelectedKindChange = { analysisSeriesKind = it },
                                onPointSelected = { sourcePtsUs ->
                                    videoIntentState = videoIntentState.explorePoint(repetition.ordinal, sourcePtsUs)
                                },
                            )
                        }
                        item {
                            EncoderDisclosure(
                                title = stringResource(R.string.encoder_result_analysis_trajectory),
                                expanded = trajectoryExpanded,
                                onToggle = { trajectoryExpanded = !trajectoryExpanded },
                                testTag = "encoder-disclosure-trajectory",
                            ) {
                                EncoderTrajectoryChart(
                                    analysis,
                                    repetition,
                                    modifier = Modifier.testTag("encoder-trajectory-plot"),
                                    embedded = true,
                                )
                            }
                        }
                        item {
                            EncoderDisclosure(
                                title = stringResource(R.string.encoder_result_analysis_details),
                                expanded = detailsExpanded,
                                onToggle = { detailsExpanded = !detailsExpanded },
                                testTag = "encoder-show-details",
                            ) {
                                SelectedRepetitionDetails(repetition)
                            }
                        }
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                FilledTonalButton(
                                    onClick = {
                                        videoIntentState = videoIntentState.selectRepetition(repetition.ordinal)
                                        enterVideo()
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_videocam),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(Spacing.sm))
                                    Text(stringResource(R.string.encoder_view_in_video))
                                }
                                if (onRemoveRepetition != null && !saving && !saved) {
                                    TextButton(
                                        onClick = {
                                            deleteConfirmation = EncoderDeleteConfirmation(
                                                ordinal = repetition.ordinal,
                                                onConfirm = {
                                                    uiState = uiState.afterRemoval(analysis.repetitions, repetition.ordinal)
                                                    videoIntentState = videoIntentState.clearForRemoval()
                                                    onRemoveRepetition(repetition.ordinal)
                                                },
                                            )
                                        },
                                        enabled = !saving && !saved,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("encoder-delete-repetition"),
                                    ) {
                                        Text(
                                            stringResource(R.string.encoder_delete_repetition_action, repetition.ordinal + 1),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                EncoderResultView.VIDEO -> {
                    selected?.let { repetition ->
                        val selectedIdx = analysis.repetitions.indexOfFirst { it.ordinal == repetition.ordinal }
                        val prevRep = analysis.repetitions.getOrNull(selectedIdx - 1)
                        val nextRep = analysis.repetitions.getOrNull(selectedIdx + 1)
                        item {
                            ActiveVideoRepCard(
                                repetition = repetition,
                                bestMcvMps = insights.bestMcvMps,
                                isBest = isCanonicalBestMcv(repetition, analysis.bestMcv),
                                onPrevious = prevRep?.let { prev ->
                                    {
                                        changeSelectedRepetition(
                                            prev.ordinal,
                                            uiState.selectFromVideo(analysis.repetitions, prev.ordinal),
                                        )
                                        videoIntentState = videoIntentState.selectVideoRail(prev, analysis.samples)
                                    }
                                },
                                onNext = nextRep?.let { next ->
                                    {
                                        changeSelectedRepetition(
                                            next.ordinal,
                                            uiState.selectFromVideo(analysis.repetitions, next.ordinal),
                                        )
                                        videoIntentState = videoIntentState.selectVideoRail(next, analysis.samples)
                                    }
                                },
                            )
                        }
                    }
                    item {
                        EncoderTrajectoryVideo(
                            analysis = analysis,
                            videoUri = videoUri,
                            knownIndex = retainedVideoIndex,
                            onIndexReady = { retainedVideoIndex = it },
                            coordinator = playbackCoordinator,
                            selectedOrdinal = selected?.ordinal,
                            onRepetitionSelected = { ordinal ->
                                val repetition = analysis.repetitions.firstOrNull { it.ordinal == ordinal }
                                if (repetition != null) {
                                    changeSelectedRepetition(
                                        ordinal,
                                        uiState.selectFromVideo(analysis.repetitions, ordinal),
                                    )
                                    videoIntentState = videoIntentState.selectVideoRail(repetition, analysis.samples)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            videoHeightCap = videoHeightCap,
                            onPlaybackPlayerLifecycleChanged = onPlaybackPlayerLifecycleChanged,
                        )
                    }
                }
            }
            }
        }
        }
        if (showSaveAction) {
            Surface(
                modifier = Modifier.fillMaxWidth().testTag("encoder-save-footer"),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier.padding(
                        horizontal = Spacing.screenHorizontal,
                        vertical = Spacing.sm,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (saveError != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.encoder_save_error_title),
                                modifier = Modifier.weight(1f),
                                style = OpenJumpTypes.Secondary,
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(
                                onClick = { showSaveErrorDetails = true },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("encoder-save-error-details"),
                            ) { Text(stringResource(R.string.encoder_save_error_details)) }
                        }
                    }
                    EncoderSaveAction(
                        onSave = requireNotNull(onSave),
                        saving = saving,
                        saved = saved,
                        saveAnyway = hasNoValidRepetitions,
                        onSaveAnyway = {
                            confirmation = EncoderConfirmation.SAVE_ANYWAY(requireNotNull(onSave))
                        },
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun EncoderResultHeading(
    analysis: EncoderAnalysis,
    persistedContext: PersistedEncoderContext?,
    onHelp: () -> Unit,
    helpDescription: String,
    loadEditEnabled: Boolean = false,
    onEditLoad: (() -> Unit)? = null,
) {
    val locale = currentAppLocale()
    val load = MeasurementFormatting.format(
        analysis.setup.loadKg,
        MeasurementQuantity.MASS_KG,
        LocalUnitSystem.current,
        locale,
    )
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(analysis.setup.exercise.titleResource()),
                    modifier = Modifier.semantics { heading() },
                    style = OpenJumpTypes.ScreenTitle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                persistedContext?.let { ctx ->
                    val athlete = ctx.athleteName ?: stringResource(R.string.athlete_unassigned)
                    Text(
                        text = "$athlete · ${Formatting.dateTimeToText(ctx.dateTime, locale)}",
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onEditLoad != null) {
                val editDescription = stringResource(R.string.encoder_total_load)
                Surface(
                    onClick = onEditLoad,
                    enabled = loadEditEnabled,
                    shape = ShapeTokens.full,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics {
                            contentDescription = editDescription
                            stateDescription = load
                        }
                        .testTag("encoder-edit-load"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = load,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            maxLines = 1,
                        )
                        Icon(
                            painterResource(R.drawable.ic_edit),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            } else {
                Surface(
                    shape = ShapeTokens.full,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = load,
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
            IconButton(
                onClick = onHelp,
                modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).semantics {
                    contentDescription = helpDescription
                }.testTag("encoder-summary-help"),
            ) { Icon(painterResource(R.drawable.ic_info), contentDescription = null) }
        }
    }
}

@Composable
private fun EncoderTechnicalDetails(
    analysis: EncoderAnalysis,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val load = MeasurementFormatting.format(
        analysis.setup.loadKg,
        MeasurementQuantity.MASS_KG,
        LocalUnitSystem.current,
        currentAppLocale(),
    )
    EncoderDisclosure(
        title = stringResource(R.string.encoder_result_technical_details),
        expanded = expanded,
        onToggle = onToggle,
        testTag = "encoder-disclosure-technical",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(
                if (analysis.effectiveFps == null) {
                    stringResource(R.string.encoder_load_unreliable_time, load)
                } else {
                    stringResource(R.string.encoder_load_fps, load, analysis.effectiveFps)
                },
                modifier = Modifier.testTag("encoder-technical-fps"),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // F010/F037: real analysis version, never invented. Collapsed with FPS/load.
            Text(
                stringResource(R.string.encoder_technical_version, technicalAnalysisVersion(analysis)),
                modifier = Modifier.testTag("encoder-technical-version"),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Measured QualityReason aggregates: one count per non-valid rep, once per
            // distinct reason in its set. Counts can overlap; labels reuse grounded
            // QualityReason titles. Empty means no classified reasons, not a diagnosis.
            val reasonCounts = remember(analysis.repetitions) {
                aggregateNonValidReasonCounts(analysis.repetitions)
            }
            if (reasonCounts.isEmpty()) {
                Text(
                    stringResource(R.string.encoder_technical_no_reasons),
                    modifier = Modifier.testTag("encoder-technical-no-reasons"),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    stringResource(R.string.encoder_technical_reasons_header),
                    modifier = Modifier.testTag("encoder-technical-reasons-header"),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                reasonCounts.toSortedMap(compareBy { it.name }).forEach { (reason, count) ->
                    Text(
                        stringResource(
                            R.string.encoder_technical_reason_count,
                            stringResource(reason.titleResource()),
                            count,
                        ),
                        modifier = Modifier.testTag("encoder-technical-reason-${reason.name.lowercase(Locale.ROOT)}"),
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    stringResource(R.string.encoder_technical_reasons_overlap),
                    modifier = Modifier.testTag("encoder-technical-reasons-note"),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal fun isCanonicalBestMcv(repetition: EncoderRepetition, canonicalBest: Double?): Boolean {
    val metric = repetition.metric(EncoderMetricKey.MCV)
    return canonicalBest != null &&
        repetition.quality == RepetitionQuality.VALID &&
        metric?.validity != MetricValidity.INVALID &&
        metric?.value == canonicalBest
}

@Composable
private fun EncoderAnalysisRepetitionSelector(
    repetitions: List<EncoderRepetition>,
    selectedOrdinal: Int,
    state: androidx.compose.foundation.lazy.LazyListState,
    onSelect: (Int) -> Unit,
) {
    val selectedIndex = repetitions.indexOfFirst { it.ordinal == selectedOrdinal }
    val previousDescription = stringResource(R.string.encoder_result_previous_repetition)
    val nextDescription = stringResource(R.string.encoder_result_next_repetition)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs)
            .testTag("encoder-analysis-selector"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        IconButton(
            onClick = { repetitions.getOrNull(selectedIndex - 1)?.let { onSelect(it.ordinal) } },
            enabled = selectedIndex > 0,
            modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                .semantics { contentDescription = previousDescription }
                .testTag("encoder-analysis-previous"),
        ) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = null) }
        LazyRow(
            state = state,
            modifier = Modifier.weight(1f).testTag("encoder-analysis-repetition-chips"),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            contentPadding = PaddingValues(horizontal = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(repetitions, key = { _, repetition -> "analysis-chip-${repetition.ordinal}" }) { _, repetition ->
                val selected = repetition.ordinal == selectedOrdinal
                val chipDescription = stringResource(R.string.encoder_result_select_repetition, repetition.ordinal + 1)
                FilterChip(
                    selected = selected,
                    onClick = { onSelect(repetition.ordinal) },
                    colors = encoderSelectionColors(),
                    border = null,
                    leadingIcon = if (selected) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else null,
                    label = { Text(stringResource(R.string.encoder_repetition_short, repetition.ordinal + 1), maxLines = 1) },
                    modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                        .semantics { contentDescription = chipDescription }
                        .testTag("encoder-analysis-chip-${repetition.ordinal + 1}"),
                )
            }
        }
        IconButton(
            onClick = { repetitions.getOrNull(selectedIndex + 1)?.let { onSelect(it.ordinal) } },
            enabled = selectedIndex >= 0 && selectedIndex < repetitions.lastIndex,
            modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                .semantics { contentDescription = nextDescription }
                .testTag("encoder-analysis-next"),
        ) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = null, modifier = Modifier.rotate(180f)) }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SelectedRepetitionAnalysisHeader(
    analysis: EncoderAnalysis,
    repetition: EncoderRepetition,
    bestMcvMps: Double?,
    bodyWeightKg: Double?,
    isBest: Boolean,
    onHelp: () -> Unit,
    helpDescription: String,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val lossPercent = EncoderSummaryInsights.repVelocityLossPercent(repetition, bestMcvMps)
    val repPowerW = EncoderSummaryInsights.repMeanPowerWatts(analysis, repetition, bodyWeightKg)
    Column(
        modifier = Modifier.fillMaxWidth().testTag("encoder-analysis-header"),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isBest) Icon(
                    painterResource(R.drawable.ic_trophy),
                    contentDescription = stringResource(R.string.encoder_chart_best_marker),
                    tint = OpenJumpTheme.colors.positive,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    stringResource(R.string.encoder_repetition, repetition.ordinal + 1),
                    modifier = Modifier.semantics { heading() },
                    style = OpenJumpTypes.SectionTitle,
                )
            }
            if (isBest) {
                StatusPill(
                    text = stringResource(R.string.encoder_chart_best_marker),
                    containerColor = OpenJumpTheme.colors.positiveContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                )
            } else if (lossPercent != null && lossPercent > 0.05) {
                VelocityLossBadge(lossPercent = lossPercent)
            } else {
                QualityPill(repetition.quality)
            }
            IconButton(
                onClick = onHelp,
                modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).semantics {
                    contentDescription = helpDescription
                }.testTag("encoder-analysis-help"),
            ) { Icon(painterResource(R.drawable.ic_info), contentDescription = null) }
        }
        if (repetition.reasons.isNotEmpty()) {
            Text(
                repetition.reasons.map { stringResource(it.titleResource()) }.joinToString(" · "),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RepetitionQualityExplanation(repetition)
        }
        // Single unified tonal strip keeps KPIs compact so the curve stays above the fold.
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ShapeTokens.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                    .testTag("encoder-analysis-metrics"),
            ) {
                val containerWidth = maxWidth
                val useFlow = containerWidth < 330.dp || (LocalDensity.current.fontScale >= 1.3f && containerWidth < 440.dp)
                val metrics = listOf(
                    Triple(R.string.encoder_metric_mcv_short, R.string.encoder_metric_mcv, repetition.metric(EncoderMetricKey.MCV)),
                    Triple(R.string.encoder_metric_peak_velocity_short, R.string.encoder_metric_peak_velocity, repetition.metric(EncoderMetricKey.PEAK_VELOCITY)),
                    Triple(R.string.encoder_metric_rom_short, R.string.encoder_metric_rom, repetition.metric(EncoderMetricKey.ROM)),
                )
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    if (useFlow) {
                        val metricWidth = (containerWidth - Spacing.sm) / 2
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            metrics.forEachIndexed { index, (short, full, metric) ->
                                CompactMetric(
                                    stringResource(short),
                                    stringResource(full),
                                    metric,
                                    Modifier.width(metricWidth).testTag("encoder-analysis-metric-$index"),
                                    MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            metrics.forEachIndexed { index, (short, full, metric) ->
                                CompactMetric(
                                    stringResource(short),
                                    stringResource(full),
                                    metric,
                                    Modifier.weight(1f).testTag("encoder-analysis-metric-$index"),
                                    MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    if (repPowerW != null) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.encoder_live_power_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = MeasurementFormatting.format(repPowerW, MeasurementQuantity.POWER_W, unitSystem, locale),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RepetitionTempoCard(
    tempo: RepetitionTempoSnapshot,
    modifier: Modifier = Modifier,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val eccentricColor = OpenJumpTheme.colors.warning
    val pauseColor = MaterialTheme.colorScheme.outline
    val concentricColor = OpenJumpTheme.colors.positive

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("encoder-repetition-tempo-card"),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.encoder_tempo_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = MeasurementFormatting.format(tempo.totalSec, MeasurementQuantity.DURATION_S, unitSystem, locale),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(ShapeTokens.full)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (tempo.eccentricFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(tempo.eccentricFraction)
                            .fillMaxHeight()
                            .background(eccentricColor),
                    )
                }
                if (tempo.pauseFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(tempo.pauseFraction)
                            .fillMaxHeight()
                            .background(pauseColor),
                    )
                }
                if (tempo.concentricFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(tempo.concentricFraction)
                            .fillMaxHeight()
                            .background(concentricColor),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                tempo.eccentricSec?.let { sec ->
                    TempoPhaseCell(
                        dotColor = eccentricColor,
                        label = stringResource(R.string.encoder_tempo_eccentric_short),
                        value = MeasurementFormatting.format(sec, MeasurementQuantity.DURATION_S, unitSystem, locale),
                        modifier = Modifier.weight(1f),
                    )
                }
                tempo.pauseSec?.let { sec ->
                    TempoPhaseCell(
                        dotColor = pauseColor,
                        label = stringResource(R.string.encoder_tempo_pause_short),
                        value = MeasurementFormatting.format(sec, MeasurementQuantity.DURATION_S, unitSystem, locale),
                        modifier = Modifier.weight(1f),
                    )
                }
                tempo.concentricSec?.let { sec ->
                    TempoPhaseCell(
                        dotColor = concentricColor,
                        label = stringResource(R.string.encoder_tempo_concentric_short),
                        value = MeasurementFormatting.format(sec, MeasurementQuantity.DURATION_S, unitSystem, locale),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun TempoPhaseCell(
    dotColor: Color,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(dotColor, CircleShape),
        )
        Text(
            text = "$label $value",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ActiveVideoRepCard(
    repetition: EncoderRepetition,
    bestMcvMps: Double?,
    isBest: Boolean,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val mcv = repetition.metric(EncoderMetricKey.MCV)?.takeIf { it.validity != MetricValidity.INVALID }?.value
    val peak = repetition.metric(EncoderMetricKey.PEAK_VELOCITY)?.takeIf { it.validity != MetricValidity.INVALID }?.value
    val rom = repetition.metric(EncoderMetricKey.ROM)?.takeIf { it.validity != MetricValidity.INVALID }?.value
    val loss = EncoderSummaryInsights.repVelocityLossPercent(repetition, bestMcvMps)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("encoder-video-active-rep-card"),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xs, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { onPrevious?.invoke() },
                enabled = onPrevious != null,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.encoder_result_previous_repetition),
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        if (isBest) {
                            Icon(
                                painterResource(R.drawable.ic_trophy),
                                contentDescription = stringResource(R.string.encoder_chart_best_marker),
                                tint = OpenJumpTheme.colors.positive,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = stringResource(R.string.encoder_repetition, repetition.ordinal + 1),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    when {
                        isBest -> StatusPill(
                            text = stringResource(R.string.encoder_chart_best_marker),
                            containerColor = OpenJumpTheme.colors.positiveContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        )
                        loss != null && loss > 0.05 -> VelocityLossBadge(lossPercent = loss)
                        else -> QualityPill(repetition.quality)
                    }
                }
                val metricParts = buildList {
                    mcv?.let {
                        add(
                            "${stringResource(R.string.encoder_metric_mcv_short)} " +
                                MeasurementFormatting.format(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale),
                        )
                    }
                    peak?.let {
                        add(
                            "${stringResource(R.string.encoder_metric_peak_velocity_short)} " +
                                MeasurementFormatting.format(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale),
                        )
                    }
                    rom?.let {
                        add(
                            "${stringResource(R.string.encoder_metric_rom_short)} " +
                                MeasurementFormatting.format(it, MeasurementQuantity.DISPLACEMENT_M, unitSystem, locale),
                        )
                    }
                }
                if (metricParts.isNotEmpty()) {
                    Text(
                        text = metricParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = { onNext?.invoke() },
                enabled = onNext != null,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.encoder_result_next_repetition),
                    modifier = Modifier.size(18.dp).rotate(180f),
                )
            }
        }
    }
}

@Composable
private fun SavedNotesQuickCard(
    note: String?,
    enabled: Boolean,
    onEdit: () -> Unit,
) {
    val hasNote = !note.isNullOrBlank()
    Surface(
        onClick = onEdit,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("encoder-disclosure-notes"),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.encoder_result_notes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (hasNote) note else stringResource(R.string.encoder_notes_add_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_edit),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private fun EncoderResultView.titleResource(): Int = when (this) {
    EncoderResultView.SUMMARY -> R.string.encoder_result_tab_summary
    EncoderResultView.REPETITIONS -> R.string.encoder_repetitions
    EncoderResultView.ANALYSIS -> R.string.encoder_result_tab_analysis
    EncoderResultView.VIDEO -> R.string.encoder_result_tab_video
}

@Composable
private fun EncoderSaveAction(
    onSave: () -> Unit,
    saving: Boolean,
    saved: Boolean,
    saveAnyway: Boolean,
    onSaveAnyway: () -> Unit,
) {
    if (saveAnyway) {
        OutlinedButton(
            onClick = onSaveAnyway,
            enabled = !saving && !saved,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(stringResource(when {
                saved -> R.string.encoder_session_saved
                saving -> R.string.common_saving
                else -> R.string.encoder_save_anyway
            }))
        }
    } else Button(
        onClick = onSave,
        enabled = !saving && !saved,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(
            stringResource(
                when {
                    saved -> R.string.encoder_session_saved
                    saving -> R.string.common_saving
                    else -> R.string.encoder_save_session
                },
            ),
        )
    }
}

@Composable
private fun PersistedEncoderContextCard(context: PersistedEncoderContext) {
    val locale = currentAppLocale()
    val athlete = context.athleteName ?: stringResource(R.string.athlete_unassigned)
    val source = when (context.source) {
        VideoSource.IMPORTED -> stringResource(R.string.source_imported)
        VideoSource.RECORDED -> stringResource(R.string.source_recorded)
        VideoSource.UNKNOWN -> stringResource(R.string.source_unknown)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text(
            stringResource(
                R.string.encoder_saved_context,
                athlete,
                Formatting.dateTimeToText(context.dateTime, locale),
                source,
            ),
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
            style = OpenJumpTypes.Secondary,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun EncoderSetSummary(
    analysis: EncoderAnalysis,
    derived: EncoderResultDerivedMetrics,
    insights: EncoderSetInsights,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val speedUnit = MeasurementFormatting.unit(MeasurementQuantity.SPEED_MPS, unitSystem)
    val powerUnit = MeasurementFormatting.unit(MeasurementQuantity.POWER_W, unitSystem)
    val massUnit = MeasurementFormatting.unit(MeasurementQuantity.MASS_KG, unitSystem)
    val durationUnit = MeasurementFormatting.unit(MeasurementQuantity.DURATION_S, unitSystem)
    val uncertainNumbers = uncertainRepetitionNumbers(analysis.repetitions)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        // 1. Clean Hero card (pure tonal hierarchy, zero crowded pills next to the giant metric)
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("encoder-result-summary-hero"),
            shape = ShapeTokens.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier.padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(
                    stringResource(R.string.encoder_best_mcv),
                    style = OpenJumpTypes.MetricLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val publishedBestMcv = insights.bestMcvMps
                if (publishedBestMcv == null) {
                    // Sin repeticiones válidas no se pinta un guion gigante que compita con
                    // las cifras: un único estado vacío en texto secundario. Ver F-019.
                    Text(
                        stringResource(R.string.common_no_valid_reps),
                        style = OpenJumpTypes.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    MetricValueWithUnit(
                        value = MeasurementFormatting.formatValue(
                            publishedBestMcv,
                            MeasurementQuantity.SPEED_MPS,
                            unitSystem,
                            locale,
                        ),
                        unit = speedUnit.symbol,
                        hero = true,
                    )
                    if (insights.setVelocityLossPercent != null || insights.rirEstimate != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            insights.setVelocityLossPercent?.let { loss ->
                                VelocityLossBadge(lossPercent = loss)
                            }
                            insights.rirEstimate?.let { rir ->
                                val rirText = if (rir.cappedPlus) {
                                    stringResource(R.string.encoder_summary_rir_plus, rir.rirCount)
                                } else {
                                    stringResource(R.string.encoder_summary_rir_exact, rir.rirCount)
                                }
                                StatusPill(
                                    text = rirText,
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // Clean, noise-free repetition summary (only surfaces uncertain/invalid when > 0)
                val validSummary = pluralStringResource(
                    R.plurals.history_valid_repetitions,
                    insights.validCount,
                    insights.validCount,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        text = validSummary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (insights.uncertainCount > 0) {
                        Text(
                            text = "· ${insights.uncertainCount} ${stringResource(R.string.encoder_chart_uncertain_marker).lowercase(locale)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = OpenJumpTheme.colors.warning,
                        )
                    }
                    if (insights.invalidCount > 0) {
                        Text(
                            text = "· ${insights.invalidCount} ${stringResource(R.string.encoder_chart_invalid_marker).lowercase(locale)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                if (uncertainNumbers.isNotEmpty()) {
                    Text(
                        stringResource(
                            if (uncertainNumbers.size == 1) R.string.encoder_uncertain_repetition_notice
                            else R.string.encoder_uncertain_repetitions_notice,
                            uncertainNumbers.joinToString(", ") { String.format(locale, "%d", it) },
                        ),
                        modifier = Modifier.testTag("encoder-uncertain-repetitions-notice"),
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 2. Smart, fontScale-adaptive KPI grid (never wastes a whole card on an empty 1RM dash)
        val rangeSubtitle = if (
            insights.validCount >= 2 &&
            insights.firstValidMcvMps != null &&
            insights.lastValidMcvMps != null
        ) {
            MeasurementFormatting.formatValue(insights.firstValidMcvMps, MeasurementQuantity.SPEED_MPS, unitSystem, locale) +
                " → " +
                MeasurementFormatting.formatValue(insights.lastValidMcvMps, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
        } else {
            null
        }
        val romSubtitle = insights.meanRomM?.let { rom ->
            stringResource(R.string.encoder_metric_rom_short) + " " +
                MeasurementFormatting.format(rom, MeasurementQuantity.DISPLACEMENT_M, unitSystem, locale)
        }
        val peakPowerSubtitle = derived.power?.peakPowerWatts?.let { peakW ->
            stringResource(R.string.encoder_summary_peak_power_hint) + " " +
                MeasurementFormatting.format(peakW, MeasurementQuantity.POWER_W, unitSystem, locale)
        }
        val oneRmLabel = stringResource(
            if (analysis.setup.exercise == EncoderExercise.PULL_UP) R.string.lvp_estimated_1rm_pull_up
            else R.string.lvp_estimated_1rm,
        )
        val hasEstimated1Rm = derived.estimated1RmKg != null

        val kpiCard1: @Composable (Modifier) -> Unit = { mod ->
            EncoderSummaryKpiCard(
                label = stringResource(R.string.encoder_summary_mean_mcv),
                value = insights.meanMcvMps?.let {
                    MeasurementFormatting.formatValue(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                },
                unit = insights.meanMcvMps?.let { speedUnit.symbol },
                subtitle = rangeSubtitle,
                modifier = mod.testTag("encoder-summary-mean-mcv"),
            )
        }
        val kpiCard2: @Composable (Modifier) -> Unit = { mod ->
            EncoderSummaryKpiCard(
                label = stringResource(R.string.encoder_summary_best_peak_velocity),
                value = insights.bestPeakVelocityMps?.let {
                    MeasurementFormatting.formatValue(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                },
                unit = insights.bestPeakVelocityMps?.let { speedUnit.symbol },
                subtitle = romSubtitle,
                modifier = mod.testTag("encoder-summary-peak-velocity"),
            )
        }
        val kpiCard3: @Composable (Modifier) -> Unit = { mod ->
            EncoderSummaryKpiCard(
                label = stringResource(R.string.encoder_live_power_label),
                value = derived.power?.meanPowerWatts?.let {
                    MeasurementFormatting.formatValue(it, MeasurementQuantity.POWER_W, unitSystem, locale)
                },
                unit = derived.power?.let { powerUnit.symbol },
                subtitle = peakPowerSubtitle,
                modifier = mod.testTag("encoder-summary-power"),
            )
        }
        val kpiCard4: @Composable (Modifier) -> Unit = { mod ->
            if (hasEstimated1Rm) {
                EncoderSummaryKpiCard(
                    label = oneRmLabel,
                    value = MeasurementFormatting.formatValue(
                        derived.estimated1RmKg,
                        MeasurementQuantity.MASS_KG,
                        unitSystem,
                        locale,
                    ),
                    unit = massUnit.symbol,
                    modifier = mod.testTag("encoder-summary-estimated-1rm"),
                )
            } else {
                EncoderSummaryKpiCard(
                    label = stringResource(R.string.encoder_summary_mean_concentric),
                    value = insights.meanConcentricTimeSec?.let {
                        MeasurementFormatting.formatValue(it, MeasurementQuantity.DURATION_S, unitSystem, locale)
                    },
                    unit = insights.meanConcentricTimeSec?.let { durationUnit.symbol },
                    subtitle = romSubtitle,
                    modifier = mod.testTag("encoder-summary-mean-concentric"),
                )
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val singleColumn = maxWidth < 330.dp || LocalDensity.current.fontScale >= 1.3f
            if (singleColumn) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    kpiCard1(Modifier.fillMaxWidth())
                    kpiCard2(Modifier.fillMaxWidth())
                    kpiCard3(Modifier.fillMaxWidth())
                    kpiCard4(Modifier.fillMaxWidth())
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        kpiCard1(Modifier.weight(1f))
                        kpiCard2(Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        kpiCard3(Modifier.weight(1f))
                        kpiCard4(Modifier.weight(1f))
                    }
                }
            }
        }

        // Compact 1-line 1RM hint when unavailable (keeps testTag contract without wasting a KPI quadrant)
        if (!hasEstimated1Rm) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("encoder-summary-estimated-1rm"),
                shape = ShapeTokens.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.md, vertical = Spacing.xs),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = oneRmLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (insights.hasValidRepetitions) {
                            stringResource(R.string.encoder_summary_1rm_needs_loads)
                        } else {
                            "—"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun EncoderSummaryKpiCard(
    label: String,
    value: String?,
    unit: String?,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.heightIn(min = 92.dp),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = OpenJumpTypes.MetricLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            MetricValueWithUnit(
                value = value ?: "—",
                unit = value?.let { unit },
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun VelocityLossBadge(
    lossPercent: Double,
    modifier: Modifier = Modifier,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val colors = OpenJumpTheme.colors
    val (container, content) = when (classifyVelocityLoss(lossPercent)) {
        VelocityLossSeverity.LOW -> colors.positiveContainer to MaterialTheme.colorScheme.onSurface
        VelocityLossSeverity.MODERATE -> colors.warningContainer to MaterialTheme.colorScheme.onSurface
        VelocityLossSeverity.HIGH -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    val formatted = "−" + MeasurementFormatting.formatValue(
        lossPercent,
        MeasurementQuantity.PERCENT,
        unitSystem,
        locale,
    ) + "%"
    StatusPill(
        text = formatted,
        containerColor = container,
        contentColor = content,
        modifier = modifier,
    )
}

@Composable
private fun EncoderRepetitionsSummaryStrip(insights: EncoderSetInsights) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("encoder-repetitions-summary-strip"),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            RepSummaryStripCell(
                label = stringResource(R.string.encoder_chart_best_marker),
                value = insights.bestMcvMps?.let {
                    MeasurementFormatting.format(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                } ?: "—",
                valueColor = OpenJumpTheme.colors.positive,
                modifier = Modifier.weight(1f),
            )
            RepSummaryStripCell(
                label = stringResource(R.string.encoder_summary_mean_mcv_short),
                value = insights.meanMcvMps?.let {
                    MeasurementFormatting.format(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
                } ?: "—",
                valueColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            RepSummaryStripCell(
                label = stringResource(R.string.encoder_summary_loss_short),
                value = insights.setVelocityLossPercent?.let { loss ->
                    "−" + MeasurementFormatting.formatValue(loss, MeasurementQuantity.PERCENT, unitSystem, locale) + "%"
                } ?: "—",
                valueColor = insights.setVelocityLossPercent?.let { loss ->
                    when (classifyVelocityLoss(loss)) {
                        VelocityLossSeverity.LOW -> OpenJumpTheme.colors.positive
                        VelocityLossSeverity.MODERATE -> OpenJumpTheme.colors.warning
                        VelocityLossSeverity.HIGH -> MaterialTheme.colorScheme.error
                    }
                } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RepSummaryStripCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MetricValueWithUnit(
    value: String,
    unit: String?,
    hero: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (hero) {
            Text(
                text = value,
                style = OpenJumpTypes.MetricHero.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 44.sp, stepSize = 2.sp),
                modifier = Modifier.weight(1f, fill = false),
            )
        } else {
            Text(
                text = value,
                style = OpenJumpTypes.MetricValue.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 15.sp, maxFontSize = 24.sp, stepSize = 1.sp),
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        unit?.let {
            Text(
                it,
                modifier = Modifier.padding(bottom = if (hero) Spacing.xs else 2.dp),
                style = OpenJumpTypes.MetricUnit,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun EncoderDisclosure(
    title: String,
    preview: String? = null,
    expanded: Boolean,
    onToggle: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit,
) {
    val stateText = stringResource(
        if (expanded) R.string.encoder_result_disclosure_collapse else R.string.encoder_result_disclosure_expand,
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onToggle, role = Role.Button)
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                    .testTag(testTag)
                    .semantics { stateDescription = stateText },
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    preview?.let {
                        Text(
                            it,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.rotate(if (expanded) 90f else 0f),
                )
            }
            if (expanded) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Spacing.md),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                )
                Box(modifier = Modifier.padding(Spacing.md)) {
                    content()
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RepetitionRow(
    analysis: EncoderAnalysis,
    repetition: EncoderRepetition,
    bestMcvMps: Double?,
    bodyWeightKg: Double?,
    selected: Boolean,
    isBest: Boolean,
    useFlowMetrics: Boolean,
    flowMetricWidth: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onDeleteClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val contentColor = MaterialTheme.colorScheme.onSurface
    val mcvMetric = repetition.metric(EncoderMetricKey.MCV)
    val peakMetric = repetition.metric(EncoderMetricKey.PEAK_VELOCITY)
    val romMetric = repetition.metric(EncoderMetricKey.ROM)
    val concTimeMetric = repetition.metric(EncoderMetricKey.CONCENTRIC_TIME)
    val mcvVal = mcvMetric?.takeIf { it.validity != MetricValidity.INVALID }?.value
    val lossPercent = EncoderSummaryInsights.repVelocityLossPercent(repetition, bestMcvMps)
    val repPowerW = EncoderSummaryInsights.repMeanPowerWatts(analysis, repetition, bodyWeightKg)

    val mcvDescription = metricAccessibleDescription(
        stringResource(R.string.encoder_metric_mcv),
        mcvMetric,
    )
    val peakDescription = metricAccessibleDescription(
        stringResource(R.string.encoder_metric_peak_velocity),
        peakMetric,
    )
    val romDescription = metricAccessibleDescription(
        stringResource(R.string.encoder_metric_rom),
        romMetric,
    )
    val rowDescription = listOfNotNull(
        stringResource(R.string.encoder_repetition, repetition.ordinal + 1),
        stringResource(R.string.encoder_chart_best_marker).takeIf { isBest },
        stringResource(repetition.quality.titleResource()),
        mcvDescription,
        peakDescription,
        romDescription,
    ).joinToString(". ")
    val selectedDescription = stringResource(
        if (selected) R.string.encoder_result_repetition_selected else R.string.encoder_result_repetition_select,
    )

    val barFraction = if (
        repetition.quality != RepetitionQuality.INVALID &&
        mcvVal != null &&
        bestMcvMps != null &&
        bestMcvMps > 0.0
    ) {
        (mcvVal / bestMcvMps).toFloat().coerceIn(0.08f, 1f)
    } else {
        0f
    }
    val barColor = when {
        repetition.quality == RepetitionQuality.INVALID -> MaterialTheme.colorScheme.error
        repetition.quality == RepetitionQuality.UNCERTAIN -> OpenJumpTheme.colors.warning
        isBest -> OpenJumpTheme.colors.positive
        lossPercent != null -> when (classifyVelocityLoss(lossPercent)) {
            VelocityLossSeverity.LOW -> MaterialTheme.colorScheme.primary
            VelocityLossSeverity.MODERATE -> OpenJumpTheme.colors.warning
            VelocityLossSeverity.HIGH -> MaterialTheme.colorScheme.error
        }
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.RadioButton,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = rowDescription
                stateDescription = selectedDescription
            },
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
        } else {
            null
        },
        shape = ShapeTokens.large,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(32.dp),
                    shape = CircleShape,
                    color = when {
                        isBest -> OpenJumpTheme.colors.positiveContainer
                        repetition.quality == RepetitionQuality.INVALID -> MaterialTheme.colorScheme.errorContainer
                        repetition.quality == RepetitionQuality.UNCERTAIN -> OpenJumpTheme.colors.warningContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isBest) {
                            Icon(
                                painterResource(R.drawable.ic_trophy),
                                contentDescription = stringResource(R.string.encoder_chart_best_marker),
                                tint = OpenJumpTheme.colors.positive,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            Text(
                                text = "${repetition.ordinal + 1}",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = contentColor,
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.encoder_repetition, repetition.ordinal + 1),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (repetition.quality != RepetitionQuality.VALID) {
                        Text(
                            text = stringResource(repetition.quality.titleResource()),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (repetition.quality == RepetitionQuality.INVALID) {
                                MaterialTheme.colorScheme.error
                            } else {
                                OpenJumpTheme.colors.warning
                            },
                        )
                    }
                }
                when {
                    isBest -> StatusPill(
                        text = stringResource(R.string.encoder_chart_best_marker),
                        containerColor = OpenJumpTheme.colors.positiveContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    )
                    lossPercent != null && lossPercent > 0.05 -> VelocityLossBadge(lossPercent = lossPercent)
                    repetition.quality != RepetitionQuality.VALID -> QualityPill(repetition.quality)
                }
                if (onDeleteClick != null) {
                    IconButton(
                        onClick = onDeleteClick,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("encoder-repetition-delete-${repetition.ordinal + 1}"),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_delete_outline),
                            contentDescription = stringResource(R.string.encoder_delete_repetition_action, repetition.ordinal + 1),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            if (barFraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(ShapeTokens.full)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(barFraction)
                            .fillMaxHeight()
                            .clip(ShapeTokens.full)
                            .background(barColor),
                    )
                }
            }

            if (repetition.quality != RepetitionQuality.VALID && repetition.reasons.isNotEmpty()) {
                Text(
                    repetition.reasons.map { stringResource(it.titleResource()) }.joinToString(" · "),
                    style = OpenJumpTypes.Secondary,
                    color = contentColor.copy(alpha = 0.80f),
                )
            }

            Box(Modifier.fillMaxWidth().testTag("encoder-metric-layout-${repetition.ordinal + 1}")) {
                if (useFlowMetrics) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        CompactMetric(stringResource(R.string.encoder_metric_mcv_short), stringResource(R.string.encoder_metric_mcv), mcvMetric, Modifier.width(flowMetricWidth), contentColor)
                        CompactMetric(stringResource(R.string.encoder_metric_peak_velocity_short), stringResource(R.string.encoder_metric_peak_velocity), peakMetric, Modifier.width(flowMetricWidth), contentColor)
                        CompactMetric(stringResource(R.string.encoder_metric_rom_short), stringResource(R.string.encoder_metric_rom), romMetric, Modifier.width(flowMetricWidth), contentColor)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalAlignment = Alignment.Top,
                    ) {
                        CompactMetric(stringResource(R.string.encoder_metric_mcv_short), stringResource(R.string.encoder_metric_mcv), mcvMetric, Modifier.weight(1f), contentColor)
                        CompactMetric(stringResource(R.string.encoder_metric_peak_velocity_short), stringResource(R.string.encoder_metric_peak_velocity), peakMetric, Modifier.weight(1f), contentColor)
                        CompactMetric(stringResource(R.string.encoder_metric_rom_short), stringResource(R.string.encoder_metric_rom), romMetric, Modifier.weight(1f), contentColor)
                    }
                }
            }

            val extraParts = buildList {
                concTimeMetric?.takeIf { it.validity != MetricValidity.INVALID }?.value?.let { sec ->
                    add(
                        "${stringResource(R.string.encoder_tempo_concentric_short)} " +
                            MeasurementFormatting.format(sec, MeasurementQuantity.DURATION_S, unitSystem, locale),
                    )
                }
                repPowerW?.let { watts ->
                    add(
                        "${stringResource(R.string.encoder_summary_power_short)} " +
                            MeasurementFormatting.format(watts, MeasurementQuantity.POWER_W, unitSystem, locale),
                    )
                }
            }
            if (extraParts.isNotEmpty()) {
                Text(
                    text = extraParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CompactMetric(
    shortLabel: String,
    fullLabel: String,
    metric: EncoderMetric?,
    modifier: Modifier = Modifier,
    contentColor: Color,
) {
    val formatted = formatMetricParts(metric)
    val lowConfidenceText = if (formatted.lowConfidence) {
        stringResource(R.string.encoder_low_confidence_suffix).trim(' ', '·')
    } else null
    val metricDescription = listOfNotNull(
        fullLabel,
        formatted.value,
        formatted.unit?.removeSuffix("†"),
        lowConfidenceText,
    ).joinToString(", ")
    Column(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = metricDescription
        },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            shortLabel,
            style = OpenJumpTypes.MetricLabel,
            color = contentColor.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                formatted.value,
                style = OpenJumpTypes.Timestamp.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = if (metric?.validity == MetricValidity.INVALID) {
                    contentColor.copy(alpha = 0.72f)
                } else {
                    contentColor
                },
                maxLines = 1,
            )
            formatted.unit?.let {
                Text(
                    it,
                    modifier = Modifier.padding(bottom = 1.dp),
                    style = OpenJumpTypes.MetricUnit,
                    color = contentColor.copy(alpha = 0.72f),
                    maxLines = 1,
                )
            }
        }
        lowConfidenceText?.let {
            Text(
                it,
                style = OpenJumpTypes.MetricUnit,
                color = contentColor.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SelectedRepetitionDetails(repetition: EncoderRepetition) {
    Column(modifier = Modifier.fillMaxWidth()) {
        repetition.metrics.forEachIndexed { index, metric ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = Spacing.sm),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
            }
            MetricDetailRow(metric)
        }
    }
}

@Composable
private fun MetricDetailRow(metric: EncoderMetric) {
    val formatted = formatMetricParts(metric)
    val label = stringResource(metric.key.titleResource())
    val lowConfidenceText = if (formatted.lowConfidence) {
        stringResource(R.string.encoder_low_confidence_suffix).trim(' ', '·')
    } else null
    val description = listOfNotNull(
        label,
        formatted.value,
        formatted.unit?.removeSuffix("†"),
        lowConfidenceText,
    ).joinToString(", ")
    Row(
        modifier = Modifier.fillMaxWidth().testTag("encoder-metric-detail-${metric.key.name.lowercase()}")
            .semantics(mergeDescendants = true) {
                contentDescription = description
            },
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = OpenJumpTypes.Body,
        )
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    formatted.value,
                    style = OpenJumpTypes.Timestamp.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = if (metric.validity == MetricValidity.INVALID) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                formatted.unit?.let {
                    Text(
                        it,
                        modifier = Modifier.padding(bottom = 1.dp),
                        style = OpenJumpTypes.MetricUnit,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            lowConfidenceText?.let {
                Text(
                    it,
                    style = OpenJumpTypes.MetricUnit,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RepetitionQualityExplanation(
    repetition: EncoderRepetition,
    modifier: Modifier = Modifier,
) {
    if (repetition.reasons.isEmpty()) return
    val colors = OpenJumpTheme.colors
    val containerColor = when (repetition.quality) {
        RepetitionQuality.UNCERTAIN -> colors.warningContainer.copy(alpha = 0.45f)
        RepetitionQuality.INVALID -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        RepetitionQuality.VALID -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val textColor = when (repetition.quality) {
        RepetitionQuality.UNCERTAIN -> MaterialTheme.colorScheme.onSurface
        RepetitionQuality.INVALID -> MaterialTheme.colorScheme.onErrorContainer
        RepetitionQuality.VALID -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("encoder-repetition-explanation-${repetition.ordinal + 1}"),
        shape = ShapeTokens.medium,
        color = containerColor,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            repetition.reasons.forEach { reason ->
                Text(
                    stringResource(reason.explanationResource()),
                    style = OpenJumpTypes.Secondary,
                    color = textColor,
                )
            }
            if (repetition.quality == RepetitionQuality.UNCERTAIN) {
                Text(
                    stringResource(R.string.encoder_uncertain_excluded_hint),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun QualityPill(quality: RepetitionQuality) {
    val colors = OpenJumpTheme.colors
    val (containerColor, contentColor) = when (quality) {
        RepetitionQuality.VALID -> colors.positiveContainer to MaterialTheme.colorScheme.onSurface
        RepetitionQuality.UNCERTAIN -> colors.warningContainer to MaterialTheme.colorScheme.onSurface
        RepetitionQuality.INVALID -> MaterialTheme.colorScheme.errorContainer to
            MaterialTheme.colorScheme.onErrorContainer
    }
    StatusPill(
        text = stringResource(quality.titleResource()),
        containerColor = containerColor,
        contentColor = contentColor,
    )
}

private data class FormattedMetric(
    val value: String,
    val unit: String?,
    val lowConfidence: Boolean = false,
)

@Composable
private fun metricAccessibleDescription(label: String, metric: EncoderMetric?): String {
    val formatted = formatMetricParts(metric)
    val confidence = if (formatted.lowConfidence) {
        stringResource(R.string.encoder_low_confidence_suffix).trim(' ', '·')
    } else null
    return listOfNotNull(label, formatted.value, formatted.unit?.removeSuffix("†"), confidence).joinToString(", ")
}

@Composable
private fun formatMetricParts(metric: EncoderMetric?): FormattedMetric {
    if (metric == null || metric.validity == MetricValidity.INVALID || metric.value == null) {
        return FormattedMetric(stringResource(R.string.encoder_unreliable), null)
    }
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val quantity = MeasurementFormatting.quantity(metric.unit)
    val displayUnit = MeasurementFormatting.unit(quantity, unitSystem)
    val lowConfidence = metric.validity == MetricValidity.LOW_CONFIDENCE
    return FormattedMetric(
        value = MeasurementFormatting.formatValue(
            metric.value,
            quantity,
            unitSystem,
            locale,
        ),
        unit = displayUnit.symbol + if (lowConfidence) "†" else "",
        lowConfidence = lowConfidence,
    )
}

@Composable
private fun localizedEncoderWarning(warning: String): String = stringResource(
    when (warning) {
        EncoderAnalysisWarnings.UNRELIABLE_TIMELINE ->
            R.string.encoder_warning_unreliable_timeline
        EncoderAnalysisWarnings.TRACKING_LOST -> R.string.encoder_warning_tracking_lost
        EncoderAnalysisWarnings.NO_REPETITIONS -> R.string.encoder_warning_no_repetitions
        EncoderAnalysisWarnings.NO_VALID_REPETITIONS ->
            R.string.encoder_warning_no_valid_repetitions
        else -> R.string.encoder_warning_generic
    },
)

private fun isCriticalEncoderWarning(warning: String): Boolean = warning == EncoderAnalysisWarnings.UNRELIABLE_TIMELINE ||
    warning == EncoderAnalysisWarnings.TRACKING_LOST ||
    warning == EncoderAnalysisWarnings.NO_REPETITIONS ||
    warning == EncoderAnalysisWarnings.NO_VALID_REPETITIONS

@Composable
private fun Loading(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text(
            stringResource(R.string.encoder_processing_trajectory),
            modifier = Modifier.padding(top = Spacing.md),
        )
    }
}

@Composable
private fun Problem(
    message: String,
    action: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
) {
    Column(
        modifier.fillMaxSize().padding(Spacing.xl),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.encoder_result_error), style = MaterialTheme.typography.headlineMedium)
        Text(message, modifier = Modifier.padding(vertical = Spacing.md))
        Button(onClick = action, modifier = Modifier.fillMaxWidth()) {
            Text(actionLabel ?: stringResource(R.string.common_retry))
        }
    }
}

@Composable
private fun EncoderShareStudioHost(
    analysis: EncoderAnalysis,
    videoUri: String?,
    videoIndex: VideoFrameIndex? = null,
    athleteName: String?,
    dateTime: Long,
    sharing: Boolean,
    shareError: Boolean,
    onShare: (
        JumpResultShareCardData,
        String,
        com.openjump.app.ui.result.ShareCardOptions,
        List<com.openjump.app.ui.result.ShareCardPhotoFrame>,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val unitSystem = LocalUnitSystem.current
    val locale = currentAppLocale()
    val exerciseTitle = stringResource(analysis.setup.exercise.titleResource())
    val loadLabel = MeasurementFormatting.format(
        analysis.setup.loadKg,
        MeasurementQuantity.MASS_KG,
        unitSystem,
        locale,
    )
    val validReps = analysis.validRepetitions
    val repsLabel = pluralStringResource(
        R.plurals.history_valid_repetitions,
        validReps.size,
        validReps.size,
    )
    val methodLabel = stringResource(R.string.history_encoder_context, loadLabel, repsLabel)
    val primaryLabel = stringResource(R.string.encoder_metric_mcv)
    val primaryValue = analysis.bestMcv?.let {
        MeasurementFormatting.format(it, MeasurementQuantity.SPEED_MPS, unitSystem, locale)
    } ?: stringResource(R.string.common_value_unavailable)

    val peakVelocityLabel = stringResource(R.string.encoder_metric_peak_velocity_short)
    val romLabel = stringResource(R.string.encoder_metric_rom_short)
    val velocityLossLabel = stringResource(EncoderMetricKey.VELOCITY_LOSS.titleResource())
    val concentricTimeLabel = stringResource(R.string.encoder_metric_concentric_time)
    val secondaryMetrics = remember(
        analysis,
        unitSystem,
        locale,
        peakVelocityLabel,
        romLabel,
        velocityLossLabel,
        concentricTimeLabel,
    ) {
        buildList {
            validReps.mapNotNull { it.metric(EncoderMetricKey.PEAK_VELOCITY)?.value }.maxOrNull()?.let { pv ->
                add(
                    JumpResultShareMetric(
                        label = peakVelocityLabel,
                        value = MeasurementFormatting.format(pv, MeasurementQuantity.SPEED_MPS, unitSystem, locale),
                    ),
                )
            }
            val vloss = validReps.lastOrNull()?.metric(EncoderMetricKey.VELOCITY_LOSS)
            if (vloss != null && vloss.validity != MetricValidity.INVALID && validReps.size >= 2) {
                add(
                    JumpResultShareMetric(
                        label = velocityLossLabel,
                        value = String.format(locale, "%.1f %%", vloss.value),
                    ),
                )
            }
            validReps.mapNotNull { it.metric(EncoderMetricKey.ROM)?.value }.average().takeIf { it.isFinite() }?.let { avgRom ->
                add(
                    JumpResultShareMetric(
                        label = romLabel,
                        value = MeasurementFormatting.format(avgRom, MeasurementQuantity.DISPLACEMENT_M, unitSystem, locale),
                    ),
                )
            }
            validReps.firstOrNull()?.metric(EncoderMetricKey.CONCENTRIC_TIME)?.value?.let { ct ->
                add(
                    JumpResultShareMetric(
                        label = concentricTimeLabel,
                        value = String.format(locale, "%.2f s", ct),
                    ),
                )
            }
        }
    }

    val chooserTitle = stringResource(R.string.result_share_chooser_title)
    val footerLabel = stringResource(R.string.result_share_footer)
    val speedUnitSymbol = unitSystem.speed.id
    val repChartTitle = stringResource(R.string.share_studio_rep_chart_title, speedUnitSymbol)
    val repChartLegendBest = stringResource(R.string.share_studio_chart_legend_best)
    val repChartLegendFatigue = stringResource(R.string.share_studio_chart_legend_fatigue, 25)
    val repetitionBars = remember(validReps, unitSystem, locale) {
        validReps.mapNotNull { rep ->
            val mcv = rep.metric(EncoderMetricKey.MCV)?.value ?: return@mapNotNull null
            val displayNum = MeasurementFormatting.toDisplay(mcv, MeasurementQuantity.SPEED_MPS, unitSystem)
            ShareCardRepetitionBar(
                repNumber = rep.ordinal + 1,
                value = displayNum,
                displayValue = String.format(locale, "%.2f", displayNum),
            )
        }
    }
    val baseCardData = remember(
        exerciseTitle,
        methodLabel,
        primaryLabel,
        primaryValue,
        secondaryMetrics,
        dateTime,
        athleteName,
        footerLabel,
        repChartTitle,
        repChartLegendBest,
        repChartLegendFatigue,
        repetitionBars,
    ) {
        JumpResultShareCardData(
            protocolTitle = exerciseTitle,
            methodLabel = methodLabel,
            primaryLabel = primaryLabel,
            primaryValue = primaryValue,
            secondaryMetrics = secondaryMetrics,
            dateLabel = Formatting.dateTimeToText(dateTime),
            athleteName = athleteName,
            footerLabel = footerLabel,
            repetitionChartTitle = repChartTitle,
            repetitionBars = repetitionBars,
            repetitionChartLegendBest = repChartLegendBest,
            repetitionChartLegendFatigue = repChartLegendFatigue,
        )
    }

    val repPrefix = stringResource(R.string.video_hud_rep_prefix)
    val videoExportSource by androidx.compose.runtime.produceState<com.openjump.app.ui.result.VideoExportSource?>(
        initialValue = null,
        videoUri,
        videoIndex,
        baseCardData,
        analysis,
        unitSystem,
        locale,
        repPrefix,
        peakVelocityLabel,
        velocityLossLabel,
        romLabel,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            buildEncoderVideoExportSource(
                videoUri = videoUri,
                videoIndex = videoIndex,
                cardData = baseCardData,
                analysis = analysis,
                unitSystem = unitSystem,
                locale = locale,
                repPrefix = repPrefix,
                peakVelocityLabel = peakVelocityLabel,
                velocityLossLabel = velocityLossLabel,
                romLabel = romLabel,
            )
        }
    }

    ResultShareStudioSheet(
        cardData = baseCardData,
        videoUri = null,
        frameRequests = emptyList(),
        sharing = sharing,
        shareError = shareError,
        onConfirmShare = { options, photos -> onShare(baseCardData, chooserTitle, options, photos) },
        onDismiss = onDismiss,
        videoExportSource = videoExportSource,
    )
}
