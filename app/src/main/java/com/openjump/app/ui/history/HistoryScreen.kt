package com.openjump.app.ui.history

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.protocol.ProtocolCatalog
import com.openjump.app.ui.LocalUnitSystem
import com.openjump.app.ui.MeasurementFormatting
import com.openjump.app.ui.MeasurementQuantity
import com.openjump.app.ui.components.EmptyState
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.currentGuideModel
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.result.JumpResultShareStager
import com.openjump.app.ui.result.ResultShareStudioSheet
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onMeasurementSelected: (Long) -> Unit,
    onEncoderSessionSelected: (Long) -> Unit,
    onAngleAnalysisSelected: (AngleAnalysisHistoryEntry) -> Unit,
    onAngleMultiFrameSelected: (AngleAnalysisHistoryEntry) -> Unit,
    coachMode: Boolean = false,
    initialFilters: HistoryFilters = HistoryFilters(),
    onOpenEvaluation: (MobilityEvaluation) -> Unit = {},
    onBack: (() -> Unit)? = null,
    viewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.factory(initialFilters)),
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // F035 + Ángulos: objetivo pendiente de confirmación (cancelar = null, sin efecto), objetivos
    // con borrado en vuelo y último fallo para reintentar. La lista se conserva hasta que el
    // repositorio confirme el borrado de la raíz.
    val deletingTargets by viewModel.deletingTargets.collectAsStateWithLifecycle()
    val deleteFailedTarget by viewModel.deleteFailedTarget.collectAsStateWithLifecycle()
    // V2: confirmación preparada (cuenta REAL de fotogramas del agregado) y aviso posterior. La
    // prueba exacta no llega a la composición ni se guarda: sólo la tiene el controlador en memoria.
    val v2DeleteConfirmation by viewModel.v2DeleteConfirmation.collectAsStateWithLifecycle()
    val v2DeleteNotice by viewModel.v2DeleteNotice.collectAsStateWithLifecycle()
    val v2DeleteAvailable = viewModel.angleV2DeleteAvailable
    // Se guarda la clave (familia + id) y no un id suelto: sobrevive a la recreación sin poder
    // confundir un análisis con una sesión de otra familia que comparta número.
    var pendingDeleteKey by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingDelete = pendingDeleteKey?.let(HistoryDeleteTarget::fromKey)
    var filterPage by rememberSaveable { mutableStateOf<HistoryFacet?>(null) }
    val focus = LocalFocusManager.current
    val openFilters: (HistoryFacet) -> Unit = {
        focus.clearFocus()
        filterPage = it
    }
    // Identidad EXPLÍCITA del estado de scroll por consulta efectiva (`familia + HistoryQuery`): el
    // mismo filtro conserva la posición al volver de un detalle, al guardar o al borrar, y un cambio
    // real de consulta reinicia el desplazamiento a propósito en vez de reutilizar la posición de
    // otra lista. El valor se guarda/restaura con el estado de la entrada de navegación.
    val listState = rememberSaveable(
        historyScrollStateKey(state.filters),
        saver = LazyListState.Saver,
    ) { LazyListState() }
    var today by remember { mutableStateOf(LocalDate.now()) }
    var zone by remember { mutableStateOf(ZoneId.systemDefault()) }
    val locale = currentAppLocale()
    val unitSystem = LocalUnitSystem.current
    val guideModel = currentGuideModel()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var loadingSharePayload by remember { mutableStateOf(false) }
    var sharePayload by remember { mutableStateOf<HistorySharePayload?>(null) }
    var sharingCard by remember { mutableStateOf(false) }
    var shareError by remember { mutableStateOf(false) }
    val loadErrorText = stringResource(R.string.result_open_error)
    val timeFormat = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val dayFormat = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        zone = ZoneId.systemDefault()
        today = LocalDate.now(zone)
        viewModel.refresh()
    }

    filterPage?.let { page ->
        val athletes by viewModel.athletes.collectAsStateWithLifecycle()
        val groups by viewModel.groups.collectAsStateWithLifecycle()
        HistoryFilterSheet(
            initial = state.filters, start = page, viewModel = viewModel,
            coachMode = coachMode,
            athletes = athletes,
            groups = groups,
            onDismiss = { filterPage = null },
            onApply = { viewModel.setFilters(it); filterPage = null },
        )
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val showScrollToTop by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex >= 4 }
    }
    suspend fun scrollToTop() {
        focus.clearFocus()
        listState.animateScrollToItem(0)
    }
    LaunchedEffect(scrollToTopRequests, listState) {
        scrollToTopRequests.collectLatest { scrollToTop() }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.history_title),
                showBrandLogo = onBack == null,
                onNavigationClick = onBack,
                navigationContentDescription = if (onBack != null) stringResource(R.string.common_back) else null,
                scrollBehavior = scrollBehavior,
                actions = {
                    HistoryFilterButton(state.filters) { openFilters(HistoryFacet.MENU) }
                },
            )
        },
        floatingActionButton = {
            AnimatedVisibility(visible = showScrollToTop, enter = fadeIn(), exit = fadeOut()) {
                SmallFloatingActionButton(
                    onClick = { scope.launch { scrollToTop() } },
                    modifier = Modifier.testTag("history-scroll-top"),
                    shape = CircleShape,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        contentDescription = stringResource(R.string.history_scroll_top),
                        modifier = Modifier.rotate(90f),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding).testTag("history-list"),
            contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            // Keep the viewport fixed. Hiding controls by resizing the app bar can
            // remove the very scroll range that triggered the change on short lists.
            item(key = "history-controls") {
                HistoryControls(state.filters, today, viewModel, coachMode, openFilters)
            }
            if (state.items.isEmpty() && state.loading) {
                // Sin filas y con una lectura en curso: ni «No results» prematuro ni etiqueta antes
                // del retardo visible. El espacio queda vacío hasta que el ViewModel decida.
                if (state.showInitialLoader) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.lg),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                stringResource(R.string.history_loading),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else if (state.error && state.items.isEmpty()) {
                item {
                    EmptyState(stringResource(R.string.history_error_title), stringResource(R.string.history_error_body))
                    Button(
                        // Sin filas no hay nada que paginar: el botón repite la lectura que falló
                        // (primera página del filtro actual), no un append.
                        onClick = viewModel::retry,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.history_retry)) }
                }
            } else if (state.items.isEmpty()) {
                item {
                    if (state.filters.activeCount == 0) {
                        EmptyState(stringResource(R.string.history_empty_title), stringResource(R.string.history_empty_body))
                    } else {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                painterResource(R.drawable.ic_history_search), null, Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            EmptyState(stringResource(R.string.history_no_matches), stringResource(R.string.history_change_filters))
                            if (state.filters.dateFrom != null || state.filters.dateTo != null) {
                                OutlinedButton(onClick = { viewModel.setFilters(state.filters.clear(HistoryFacet.DATE)) }) {
                                    Text(stringResource(R.string.history_extend_period))
                                }
                            }
                            TextButton(onClick = viewModel::clearFilters) { Text(stringResource(R.string.history_clear_filters)) }
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = state.items,
                    key = { _, item ->
                        // La fuente forma parte de la clave: `angle-7` y `angle-v2-7` son filas de
                        // tablas distintas que pueden coexistir en la misma página.
                        item.historyRowKey()
                    },
                    contentType = { _, item -> item::class },
                ) { index, item ->
                    val localTime = Instant.ofEpochMilli(item.dateTime).atZone(zone)
                    val day = localTime.toLocalDate()
                    // Compare adjacent timestamps across page boundaries. Keep one lazy item per result.
                    if (index == 0 || epochDate(state.items[index - 1].dateTime, zone) != day) {
                        Text(
                            text = when (day) {
                                today -> stringResource(R.string.history_today)
                                today.minusDays(1) -> stringResource(R.string.history_yesterday)
                                else -> day.format(dayFormat)
                            },
                            modifier = Modifier.padding(vertical = Spacing.xs).semantics { heading() },
                            style = OpenJumpTypes.SectionTitle,
                        )
                    }
                    val deleteTarget = historyDeleteTarget(item)
                    // La acción V2 sólo se ofrece con prueba + dueño de aplicación cableados; el
                    // objetivo (familia ANGLE_V2 + id) ya lo decidió historyDeleteTarget a partir de
                    // la fuente de la fila y de la generación que observó la página.
                    val v2Entry = (item as? MeasurementHistoryItem.Angle)?.entry
                        ?.takeIf { it.source == AngleHistorySource.MULTI_FRAME && v2DeleteAvailable }
                    HistoryEntryRow(
                        item,
                        onClick = {
                            // Una lista retenida de otra generación de restauración no navega: el id
                            // publicado puede describir ya otra fila. La puerta es en memoria y sólo
                            // bloquea listas realmente obsoletas.
                            if (viewModel.allowRetainedRowAction()) {
                                when (item) {
                                    is MeasurementHistoryItem.Mobility -> onOpenEvaluation(item.evaluation)
                                    is MeasurementHistoryItem.Jump -> onMeasurementSelected(item.id)
                                    is MeasurementHistoryItem.Encoder -> onEncoderSessionSelected(item.id)
                                    // Cada fuente de Ángulos tiene SU destino: el detalle guardado
                                    // legacy lee `angle_analyses` y no puede recibir un id de
                                    // `angle_analysis_v2_roots` (mismo número, otra tabla). La fila V2
                                    // usa un callback distinto y no cae nunca en la ruta legacy.
                                    is MeasurementHistoryItem.Angle -> when (item.entry.source) {
                                        AngleHistorySource.LEGACY -> onAngleAnalysisSelected(item.entry)
                                        AngleHistorySource.MULTI_FRAME -> onAngleMultiFrameSelected(item.entry)
                                    }
                                }
                            }
                        },
                        timestamp = localTime.format(timeFormat),
                        selectedTest = mobilityHistoryTest(state.filters.protocolOrExercise),
                        onOpenEvaluation = { evaluation ->
                            if (viewModel.allowRetainedRowAction()) onOpenEvaluation(evaluation)
                        },
                        showDivider = false,
                        // Dos caminos de borrado, nunca un id suelto: el legacy confirma (familia +
                        // id) a través del ViewModel y la raíz V2 prepara una prueba exacta con la
                        // generación de la fila. Sin esa generación no hay acción que ofrecer.
                        onDelete = when {
                            deleteTarget == null -> null
                            deleteTarget.family == HistoryDeleteFamily.ANGLE_V2 ->
                                v2Entry?.let { entry ->
                                    {
                                        // La prueba V2 sigue llevando el token de su fila; la puerta
                                        // de generación sólo evita abrirla desde una lista obsoleta.
                                        if (viewModel.allowRetainedRowAction()) viewModel.requestV2Delete(entry)
                                    }
                                }
                            else -> ({
                                if (viewModel.prepareLegacyDelete(deleteTarget)) pendingDeleteKey = deleteTarget.key
                            })
                        },
                        deleting = deleteTarget != null &&
                            deleteTarget.family != HistoryDeleteFamily.ANGLE_V2 &&
                            deleteTarget in deletingTargets,
                        onShare = {
                            if (viewModel.allowRetainedRowAction() && !loadingSharePayload && !sharingCard) {
                                loadingSharePayload = true
                                shareError = false
                                scope.launch {
                                    val app = context.applicationContext as? OpenJumpApp
                                    val loaded = if (app != null) {
                                        runCatching {
                                            loadHistorySharePayload(context, app, item, resources, locale, unitSystem, guideModel)
                                        }.onFailure {
                                            if (it is kotlinx.coroutines.CancellationException) throw it
                                        }.getOrNull()
                                    } else {
                                        null
                                    }
                                    loadingSharePayload = false
                                    if (loaded != null) {
                                        sharePayload = loaded
                                    } else {
                                        snackbarHostState.showSnackbar(loadErrorText)
                                    }
                                }
                            }
                        },
                    )
                }
                historyListFooter(
                    state,
                    onLoadMore = viewModel::loadMore,
                    // Reintento de la intención EXACTA que falló (portada o cursor pendiente).
                    onRetry = viewModel::retry,
                )
                // Only extend the tail below the results. The viewport and row positions
                // stay fixed, and the last menu can scroll clear of the floating button.
                if (showScrollToTop) {
                    item(key = "history-scroll-clearance") { Spacer(Modifier.height(56.dp)) }
                }
            }
        }
    }

    // Confirmación explícita del objetivo pendiente; cancelar sólo cierra el diálogo. Un fallo
    // conserva la lista retenida y reintenta el MISMO objetivo (familia incluida).
    HistoryDeleteDialogs(
        pending = pendingDelete,
        failed = deleteFailedTarget,
        onConfirm = { target ->
            pendingDeleteKey = null
            viewModel.confirmLegacyDelete(target)
        },
        onCancelPending = {
            pendingDeleteKey = null
            viewModel.cancelLegacyDelete()
        },
        onRetry = viewModel::retryLegacyDelete,
        onDismissFailure = viewModel::acknowledgeDeleteFailure,
    )

    // Familia V2: confirmación explícita de la prueba preparada y avisos no destructivos. Cancelar no
    // ejecuta nada; un fallo antes del commit se reintenta con la MISMA prueba.
    HistoryV2DeletionDialogs(
        confirmation = v2DeleteConfirmation,
        notice = v2DeleteNotice,
        onConfirm = viewModel::confirmV2Delete,
        onCancel = viewModel::cancelV2Delete,
        onDismissNotice = viewModel::dismissV2DeleteNotice,
        onRetry = viewModel::retryV2Delete,
    )

    val activeShare = sharePayload
    if (activeShare != null) {
        ResultShareStudioSheet(
            cardData = activeShare.cardData,
            videoUri = activeShare.videoUri,
            frameRequests = activeShare.frameRequests,
            sharing = sharingCard,
            shareError = shareError,
            onConfirmShare = { options, photos ->
                sharingCard = true
                shareError = false
                scope.launch {
                    val launched = runCatching {
                        JumpResultShareStager.share(context, activeShare.cardData, activeShare.chooserTitle, options, photos)
                    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(false)
                    sharingCard = false
                    if (launched) sharePayload = null else shareError = true
                }
            },
            onConfirmShareWithData = { finalData, options, photos ->
                sharingCard = true
                shareError = false
                scope.launch {
                    val launched = runCatching {
                        JumpResultShareStager.share(context, finalData, activeShare.chooserTitle, options, photos)
                    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(false)
                    sharingCard = false
                    if (launched) sharePayload = null else shareError = true
                }
            },
            onDismiss = { sharePayload = null },
            photoLoaderKey = activeShare.key,
            reloadPhotoLoaderOnThemeChange = activeShare.reloadPhotoLoaderOnThemeChange,
            photoLoader = activeShare.photoLoader,
            cardDataTransform = activeShare.cardDataTransform,
        )
    }
}

/**
 * Footer for the loaded list. An append-page failure ([HistoryScreenState.error] with
 * retained items) surfaces an inline explanation plus an explicit retry instead of
 * falling back to the ambiguous "load more" button, so a partial list is never
 * presented as complete. No paging refactor: retry reuses the pending cursor.
 *
 * [onRetry] repeats the exact intent that failed. A silent same-filter refresh is not an
 * append: it keeps the rows and the button label untouched while it is in flight.
 */
internal fun LazyListScope.historyListFooter(
    state: HistoryScreenState,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit = onLoadMore,
) {
    if (state.error) {
        item(key = "history-append-error") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    stringResource(R.string.history_error_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    stringResource(R.string.history_error_body),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onRetry,
                    enabled = !state.loading && !state.refreshing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.history_retry))
                }
            }
        }
    } else if (state.canLoadMore) {
        item(key = "history-load-more") {
            Button(
                onClick = onLoadMore,
                enabled = !state.loading && !state.refreshing,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(if (state.loading) stringResource(R.string.history_loading) else stringResource(R.string.history_load_more))
            }
        }
    }
}

@Composable
internal fun HistoryFamily.label() = stringResource(
    when (this) {
        HistoryFamily.ALL -> R.string.history_family_all
        HistoryFamily.JUMP -> R.string.history_family_jump
        HistoryFamily.ENCODER -> R.string.history_family_encoder
        HistoryFamily.ANGLE -> R.string.history_family_angle
    },
)

internal fun historyFilterQuantity(series: String): MeasurementQuantity? {
    if (series.isBlank()) return null
    if (EncoderExercise.entries.any { it.name == series }) return MeasurementQuantity.SPEED_MPS
    return ProtocolCatalog.find(series)?.primaryMetric?.let(MeasurementFormatting::quantity)
}

/**
 * Clave del estado de scroll guardable: la consulta EFECTIVA (`familia + HistoryQuery` ya
 * normalizada por `toQuery()`). Un espacio extra en la búsqueda no crea una identidad nueva; un
 * cambio real de familia, atleta, grupo, serie, fechas o métrica sí, y reinicia el desplazamiento a
 * propósito. Las filas de otra consulta nunca pueden reutilizar la posición de la anterior.
 */
internal fun historyScrollStateKey(filters: HistoryFilters): String =
    "${filters.family.name}|${filters.region}|${filters.method}|${filters.toQuery()}"
