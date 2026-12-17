package com.openjump.app.ui.mobility

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.data.ANGLE_ANALYSIS_V2_FORMAT
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.mobility.DEFAULT_MOBILITY_ROUTINE
import com.openjump.app.data.mobility.MAX_MOBILITY_NOTES
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityDao
import com.openjump.app.data.mobility.MobilityOwner
import com.openjump.app.data.mobility.MobilityRegion
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.data.mobility.angleMobilityId
import com.openjump.app.data.mobility.previousMobilityEvaluation
import com.openjump.app.ui.angles.AngleV2AnalysisImagePanel
import com.openjump.app.ui.angles.AngleV2FrameSelector
import com.openjump.app.ui.angles.AngleV2SavedDetailContent
import com.openjump.app.ui.angles.AngleV2SavedDetailState
import com.openjump.app.ui.angles.AngleV2SavedImage
import com.openjump.app.ui.angles.angleTemplateTitles
import com.openjump.app.ui.angles.angleV2SavedDetailState
import com.openjump.app.ui.angles.angleV2SavedImage
import com.openjump.app.ui.angles.imageRequest
import com.openjump.app.ui.angles.loadAngleV2SharePhotos
import com.openjump.app.ui.angles.primaryClinicalSummary
import com.openjump.app.ui.components.AthleteHeaderChip
import com.openjump.app.ui.components.TopBarInfoButton
import com.openjump.app.ui.components.GuidePlayer
import com.openjump.app.ui.components.currentGuideModel
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.result.JumpResultShareStager
import com.openjump.app.ui.result.ResultShareStudioSheet
import com.openjump.app.ui.selector.PlayPauseIcon
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ruta de la evaluación de movilidad manual desde Ángulos. Vive fuera del editor de vídeo. */
internal const val ANGLES_MOBILITY_ROUTE: String = "angles/mobility"

/** Ruta POR ATLETA: el dueño llega fijado y la pantalla no permite cambiarlo. */
internal const val ATHLETE_MOBILITY_ROUTE: String = "athlete/{athleteId}/mobility"

/** Destino concreto del perfil: la evaluación queda atada al atleta de esa ficha. */
internal fun athleteMobilityRoute(athleteId: Long): String = "athlete/$athleteId/mobility"

private const val MODE_HOME = "home"
private const val MODE_COMPOSE = "compose"
private const val MODE_DETAIL = "detail"

private const val TEST_TAG_PREFIX = "mobility"

internal sealed interface MobilitySubScreenLaunch {
    data class MeasureSingle(val test: MobilityTest) : MobilitySubScreenLaunch
    data object FullBattery : MobilitySubScreenLaunch
    data class OpenDetail(val evaluationId: String) : MobilitySubScreenLaunch
}
/** Estado del historial del atleta elegido: nunca se pinta una lista vacía como si fuera un error. */
private sealed interface MobilityHistoryUi {
    data object Loading : MobilityHistoryUi
    data object Failed : MobilityHistoryUi
    data object Empty : MobilityHistoryUi
    data class Loaded(val items: List<MobilityEvaluation>) : MobilityHistoryUi
}

/**
 * Evaluación de movilidad manual: tres pruebas bilaterales medidas a mano con cinta métrica o
 * goniómetro, sin cámara, sin normas y sin percentiles.
 *
 * Dos entradas usan la misma pantalla:
 * - desde Ángulos, con el roster vivo y el selector visible ([initialAthleteId] `null`);
 * - desde la ficha de un atleta, con [initialAthleteId] fijado: el atleta queda BLOQUEADO y el
 *   historial se limita a ese dueño exacto. En esa ruta no se puede cambiar de atleta.
 *
 * El atleta se congela al empezar el borrador (par exacto `id` + `createdAt`) y se vuelve a comprobar
 * contra el roster vivo justo antes de guardar. La rutina se elige UNA vez en el paso de ajuste: al
 * pasar a medir queda sellada, y cambiarla exige reiniciar el borrador con confirmación. Los pasos
 * muestran una sola prueba cada uno; un lado en blanco o marcado como **No medido** se guarda como
 * ausencia (`null`), nunca como `0`.
 *
 * `activeAthletes == null` significa "el roster todavía no llegó": la pantalla no inventa un atleta.
 */
@Composable
internal fun MobilityScreen(
    activeAthletes: List<AthleteEntity>?,
    selectedAthleteId: Long?,
    store: MobilityDao,
    onAthleteSelected: (Long) -> Unit = {},
    initialAthleteId: Long? = null,
    embedded: Boolean = false,
    infoTrigger: Int = 0,
    initialLaunch: MobilitySubScreenLaunch? = null,
    onViewHistory: ((Long, MobilityTest?) -> Unit)? = null,
    onExitToParent: (() -> Unit)? = null,
    onSubScreenChanged: (Boolean) -> Unit = {},
    onOpenGuide: ((MobilityTest) -> Unit)? = null,
    onBack: () -> Unit,
) {
    val locale = currentAppLocale()
    val scope = rememberCoroutineScope()
    val athletes = activeAthletes.orEmpty()
    val loading = activeAthletes == null
    // Un atleta fijado por ruta no se puede cambiar: ni selector, ni selección global.
    val lockedAthleteId = initialAthleteId?.takeIf { it > 0L }
    // Snapshot siempre actual del roster: la comprobación final de dueño no usa un roster viejo.
    val liveAthletes by rememberUpdatedState(activeAthletes)

    var mode by rememberSaveable { mutableStateOf(MODE_HOME) }
    var ownerAthleteId by rememberSaveable { mutableStateOf(lockedAthleteId ?: selectedAthleteId ?: 0L) }
    var detailId by rememberSaveable { mutableStateOf("") }
    var draftId by rememberSaveable { mutableStateOf("") }
    var draftCreatedAt by rememberSaveable { mutableStateOf(0L) }
    var draftOwnerId by rememberSaveable { mutableStateOf(0L) }
    var draftOwnerCreatedAt by rememberSaveable { mutableStateOf(0L) }
    var includedTags by rememberSaveable { mutableStateOf(DEFAULT_MOBILITY_ROUTINE.joinToString(",") { it.name }) }
    var routineSealed by rememberSaveable { mutableStateOf(false) }
    var guideExpanded by rememberSaveable { mutableStateOf(true) }
    var pageIndex by rememberSaveable { mutableStateOf(MOBILITY_SETUP_PAGE) }
    var omittedTags by rememberSaveable { mutableStateOf("") }
    var leftInputs by rememberSaveable(stateSaver = mobilityFieldMapSaver) { mutableStateOf(emptyMap()) }
    var rightInputs by rememberSaveable(stateSaver = mobilityFieldMapSaver) { mutableStateOf(emptyMap()) }
    var notes by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmChangeTests by remember { mutableStateOf(false) }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }
    var showDetailMenu by remember { mutableStateOf(false) }
    var showShareStudio by rememberSaveable { mutableStateOf(false) }
    var sharingCard by rememberSaveable { mutableStateOf(false) }
    var shareError by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val resources = LocalResources.current
    val guideModel = currentGuideModel()
    var selectedRegionName by rememberSaveable { mutableStateOf(MobilityRegion.ANKLE.name) }
    val selectedRegion = MobilityRegion.entries.firstOrNull { it.name == selectedRegionName } ?: MobilityRegion.ANKLE
    var activeTestName by rememberSaveable { mutableStateOf(MobilityTest.ANKLE_LUNGE.name) }
    val activeTest = MobilityTest.entries.firstOrNull { it.name == activeTestName && it.region == selectedRegion }
        ?: selectedRegion.tests().first()
    var showProtocolGuide by rememberSaveable { mutableStateOf(false) }
    val triggerOpenGuide: (MobilityTest) -> Unit = { test ->
        if (onOpenGuide != null) onOpenGuide(test) else showProtocolGuide = true
    }
    var historyTick by remember { mutableStateOf(0) }
    val launchKey = when (initialLaunch) {
        is MobilitySubScreenLaunch.MeasureSingle -> "single:${initialLaunch.test.name}"
        MobilitySubScreenLaunch.FullBattery -> "battery"
        is MobilitySubScreenLaunch.OpenDetail -> "detail:${initialLaunch.evaluationId}"
        null -> null
    }
    var launchApplied by rememberSaveable(launchKey) { mutableStateOf(false) }

    LaunchedEffect(infoTrigger) {
        if (infoTrigger > 0) triggerOpenGuide(activeTest)
    }

    val currentOnSubScreenChanged by rememberUpdatedState(onSubScreenChanged)
    LaunchedEffect(mode, initialLaunch) {
        currentOnSubScreenChanged(initialLaunch != null || mode != MODE_HOME)
    }
    DisposableEffect(Unit) {
        onDispose { currentOnSubScreenChanged(false) }
    }

    // En la ruta de perfil el dueño es SIEMPRE el atleta de la ficha, aunque la selección global
    // cambie mientras la pantalla está abierta: no hay forma de guardar bajo otro atleta.
    LaunchedEffect(lockedAthleteId) {
        if (lockedAthleteId != null) ownerAthleteId = lockedAthleteId
    }
    val ownerAthlete = athletes.firstOrNull {
        it.id == ownerAthleteId && (it.archivedAt == null || initialLaunch is MobilitySubScreenLaunch.OpenDetail)
    }
    val owner = ownerAthlete?.let { MobilityOwner(it.id, it.createdAt) }
    // El historial pertenece a un dueño EXACTO (id + `createdAt`): al cambiar `owner` nace un estado
    // nuevo ya vacío, así que no se pinta ni un fotograma del historial del atleta anterior. Una
    // carga en vuelo del dueño viejo escribe en el estado ya huérfano, nunca en el visible.
    var history by remember(owner) {
        mutableStateOf<MobilityHistoryUi>(
            if (owner == null) MobilityHistoryUi.Empty else MobilityHistoryUi.Loading,
        )
    }
    val draftAthlete = athletes.firstOrNull {
        it.id == draftOwnerId && it.createdAt == draftOwnerCreatedAt && it.archivedAt == null
    }

    // Preselección inicial del atleta actual SÓLO en la ruta libre y SÓLO si es un atleta activo
    // real; nunca retargetea un borrador en curso ni la ruta bloqueada del perfil.
    LaunchedEffect(activeAthletes, selectedAthleteId, mode, lockedAthleteId) {
        if (lockedAthleteId != null) return@LaunchedEffect
        val roster = activeAthletes ?: return@LaunchedEffect
        val activeIds = roster.filter { it.archivedAt == null }.map { it.id }.toSet()
        val current = selectedAthleteId?.takeIf { it in activeIds }
        if (mode == MODE_HOME) {
            if (current != null && (ownerAthleteId == 0L || ownerAthleteId !in activeIds)) {
                ownerAthleteId = current
            } else if (current == null && ownerAthleteId !in activeIds) {
                ownerAthleteId = 0L
            }
        }
    }

    // Recarga del MISMO dueño tras guardar o borrar: `historyTick` sólo mueve el contador; el dueño
    // de la lista lo sigue fijando `owner`, y un dueño distinto ya trae su estado vacío.
    val needsHistory = mode != MODE_HOME
    LaunchedEffect(owner, historyTick, needsHistory) {
        if (!needsHistory) return@LaunchedEffect
        if (owner == null) {
            history = MobilityHistoryUi.Empty
            return@LaunchedEffect
        }
        history = MobilityHistoryUi.Loading
        history = try {
            MobilityHistoryUi.Loaded(sortMobilityHistory(store.history(owner)))
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            MobilityHistoryUi.Failed
        }
    }

    val included: Set<MobilityTest> = remember(includedTags) {
        includedTags.split(',')
            .mapNotNull { tag -> MobilityTest.entries.firstOrNull { it.name == tag } }
            .toSet()
    }
    // Orden de protocolo SIEMPRE: la rutina guardada, el paso actual y el resumen comparten orden.
    val routineOrder: List<MobilityTest> = MobilityTest.entries.filter { it in included }
    val omitted = remember(omittedTags) { mobilityParseSideTags(omittedTags) }
    val inputs = mobilityInputs(leftInputs, rightInputs)
    val invalidFields = mobilityInvalidFields(included, inputs, locale, omitted)
    val stepInvalid = mobilityStepInvalid(routineOrder, pageIndex, inputs, locale, omitted)
    val hasDraftInput = (leftInputs.values + rightInputs.values + notes).any { it.isNotBlank() } ||
        omitted.isNotEmpty()
    val summaryPage = mobilitySummaryPage(routineOrder.size)

    // Textos que también usan las acciones: resueltos en composición, no dentro de la corrutina.
    val routineRequiredText = stringResource(R.string.mobility_routine_required)
    val fieldInvalidText = stringResource(R.string.mobility_field_invalid)
    val measurementRequiredText = stringResource(R.string.mobility_measurement_required)
    val saveErrorText = stringResource(R.string.mobility_save_error)
    val athleteUnavailableText = stringResource(R.string.mobility_athlete_unavailable)
    val deleteFailedText = stringResource(R.string.mobility_delete_failed)
    val backText = stringResource(R.string.common_back)

    fun resetReadings() {
        omittedTags = ""
        leftInputs = emptyMap()
        rightInputs = emptyMap()
        notes = ""
        routineSealed = false
        pageIndex = MOBILITY_SETUP_PAGE
    }

    fun clearDraft() {
        draftId = ""
        draftCreatedAt = 0L
        draftOwnerId = 0L
        draftOwnerCreatedAt = 0L
        includedTags = DEFAULT_MOBILITY_ROUTINE.joinToString(",") { it.name }
        resetReadings()
    }

    /**
     * Empieza un borrador con la rutina YA elegida y la congela. [sealed] `true` salta
     * directamente a la primera prueba; `false` empieza en el ajuste de pruebas.
     */
    fun beginDraft(
        tests: List<MobilityTest>,
        athlete: AthleteEntity,
        sealed: Boolean,
        expandGuide: Boolean = true,
    ) {
        clearDraft()
        // Id y instante fijos del borrador: un reintento del guardado no crea otra evaluación.
        draftId = UUID.randomUUID().toString()
        draftCreatedAt = System.currentTimeMillis()
        draftOwnerId = athlete.id
        draftOwnerCreatedAt = athlete.createdAt
        includedTags = tests.joinToString(",") { it.name }
        routineSealed = sealed
        guideExpanded = expandGuide
        pageIndex = if (sealed && tests.isNotEmpty()) 1 else MOBILITY_SETUP_PAGE
        message = null
        mode = MODE_COMPOSE
    }

    fun setOmitted(test: MobilityTest, side: MobilitySide, omittedSide: Boolean) {
        val next = if (omittedSide) omitted + (test to side) else omitted - (test to side)
        omittedTags = mobilityEncodeSideTags(next)
        // La omisión explícita manda: al marcarla se retira el texto, así no queda un valor oculto.
        if (omittedSide) {
            if (side == MobilitySide.LEFT) {
                leftInputs = leftInputs - test
            } else {
                rightInputs = rightInputs - test
            }
        }
        message = null
    }

    fun saveDraft() {
        if (busy) return
        if (draftId.isEmpty() || draftCreatedAt <= 0L) return
        message = null
        if (included.isEmpty()) {
            message = routineRequiredText
            pageIndex = MOBILITY_SETUP_PAGE
            return
        }
        if (invalidFields.isNotEmpty()) {
            // Vuelve al primer paso con un campo ilegible en lugar de guardar una lectura parcial.
            message = fieldInvalidText
            val firstInvalid = invalidFields.first().first
            pageIndex = routineOrder.indexOf(firstInvalid).takeIf { it >= 0 }?.plus(1) ?: pageIndex
            return
        }
        val readings = mobilityReadings(included, inputs, locale, omitted)
        if (!mobilityHasMeasurement(readings)) {
            message = measurementRequiredText
            return
        }
        // Dueño congelado en el borrador: ni la selección global ni el selector pueden cambiarlo.
        val frozenOwner = MobilityOwner(draftOwnerId, draftOwnerCreatedAt)
        val evaluation = MobilityEvaluation(
            id = draftId,
            owner = frozenOwner,
            createdAt = draftCreatedAt,
            readings = readings,
            notes = notes.trim().take(MAX_MOBILITY_NOTES),
        )
        busy = true
        scope.launch {
            try {
                // Verificación final contra el roster VIVO justo antes de escribir: mismo id, mismo
                // `createdAt` y todavía activo. Si no, no se guarda nada y el borrador sigue intacto.
                val live = liveAthletes?.firstOrNull {
                    it.id == evaluation.owner.athleteId &&
                        it.createdAt == evaluation.owner.athleteCreatedAt &&
                        it.archivedAt == null
                }
                if (live == null) {
                    message = athleteUnavailableText
                    return@launch
                }
                store.save(evaluation)
                detailId = evaluation.id
                historyTick++
                mode = MODE_DETAIL
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                // El documento no se tocó (escritura atómica): el borrador se queda como estaba.
                message = saveErrorText
            } finally {
                busy = false
            }
        }
    }

    fun deleteEvaluation(evaluation: MobilityEvaluation) {
        confirmDeleteId = null
        if (busy) return
        busy = true
        scope.launch {
            try {
                // Borrado acotado al dueño exacto de la fila: el almacén no borra nada de otro atleta.
                store.delete(evaluation.owner, evaluation.id)
                detailId = ""
                clearDraft()
                message = null
                historyTick++
                if (onExitToParent != null) {
                    onExitToParent()
                } else {
                    mode = MODE_HOME
                }
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                message = deleteFailedText
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(initialLaunch, activeAthletes, selectedAthleteId, lockedAthleteId) {
        val launch = initialLaunch ?: return@LaunchedEffect
        if (launchApplied) return@LaunchedEffect
        when (launch) {
            is MobilitySubScreenLaunch.OpenDetail -> {
                detailId = launch.evaluationId
                message = null
                mode = MODE_DETAIL
                launchApplied = true
            }
            is MobilitySubScreenLaunch.MeasureSingle -> {
                val roster = activeAthletes ?: return@LaunchedEffect
                val targetId = lockedAthleteId ?: selectedAthleteId
                val athlete = roster.firstOrNull { it.id == targetId && it.archivedAt == null }
                if (athlete == null) {
                    onExitToParent?.invoke()
                } else {
                    ownerAthleteId = athlete.id
                    beginDraft(listOf(launch.test), athlete, sealed = true, expandGuide = false)
                }
                launchApplied = true
            }
            is MobilitySubScreenLaunch.FullBattery -> {
                val roster = activeAthletes ?: return@LaunchedEffect
                val targetId = lockedAthleteId ?: selectedAthleteId
                val athlete = roster.firstOrNull { it.id == targetId && it.archivedAt == null }
                if (athlete == null) {
                    onExitToParent?.invoke()
                } else {
                    ownerAthleteId = athlete.id
                    beginDraft(DEFAULT_MOBILITY_ROUTINE, athlete, sealed = false, expandGuide = true)
                }
                launchApplied = true
            }
        }
    }

    val exitSubScreenToParent: () -> Unit = {
        if (onExitToParent != null) {
            onExitToParent()
        } else {
            mode = MODE_HOME
        }
    }

    val isSingleTestQuickMode = routineSealed && routineOrder.size == 1 && pageIndex == 1

    // Ruta ÚNICA de salida para la barra superior y para el Back del sistema: no hay dos
    // consumidores del mismo gesto. Cada paso atrás conserva los valores; sólo abandonar el borrador
    // con datos pide confirmación, y sólo el inicio sale al llamante sin preguntar.
    val goBack: () -> Unit = {
        if (!busy) {
            when {
                confirmDeleteId != null -> confirmDeleteId = null
                confirmChangeTests -> confirmChangeTests = false
                confirmDiscard -> confirmDiscard = false
                mode == MODE_COMPOSE -> when {
                    // Flujo rápido de 1 prueba o página de ajuste: salir vuelve al inicio sin pasar
                    // por la pantalla de selección múltiple.
                    pageIndex > MOBILITY_SETUP_PAGE && !isSingleTestQuickMode -> pageIndex--
                    hasDraftInput -> confirmDiscard = true
                    else -> {
                        clearDraft()
                        message = null
                        exitSubScreenToParent()
                    }
                }
                mode == MODE_DETAIL -> {
                    detailId = ""
                    message = null
                    exitSubScreenToParent()
                }
                else -> onBack()
            }
        }
    }

    // Back del sistema: mientras la pantalla tenga algo que resolver (borrador, detalle,
    // confirmaciones o escritura en curso) se intercepta y se delega en `goBack`; en el inicio sin
    // nada pendiente se deja el pop normal del Navigator.
    BackHandler(
        enabled = busy || mode != MODE_HOME || confirmDiscard || confirmChangeTests ||
            confirmDeleteId != null,
    ) {
        goBack()
    }

    if (initialLaunch != null && mode == MODE_HOME) {
        Box(Modifier.fillMaxSize())
        return
    }

    // Una posición de scroll por paso: cada paso empieza arriba y nunca hereda el desplazamiento del
    // anterior. Se recrea al cambiar de modo o de página, también al volver del resumen a una prueba.
    val scrollState = remember(mode, pageIndex) { ScrollState(0) }
    val loadedItems = (history as? MobilityHistoryUi.Loaded)?.items.orEmpty()
    val detailItem = if (mode == MODE_DETAIL) loadedItems.firstOrNull { it.id == detailId } else null
    val linkedAngleContent by produceState<AngleV2SavedDetailContent?>(
        initialValue = null,
        detailItem?.id,
        detailItem?.createdAt,
        detailItem?.owner?.athleteId,
    ) {
        val item = detailItem
        val app = context.applicationContext as? OpenJumpApp
        value = if (item == null || app == null) {
            null
        } else {
            runCatching {
                withContext(Dispatchers.IO) {
                    val match = store.videoKeys(listOf(item.createdAt), ANGLE_ANALYSIS_V2_FORMAT)
                        .firstOrNull {
                            angleMobilityId(it.sessionKey) == item.id && it.athleteId == item.owner.athleteId
                        } ?: return@withContext null
                    val aggregate = app.database.angleAnalysisV2Dao().aggregateByRootId(match.rootId)
                    (angleV2SavedDetailState(aggregate) as? AngleV2SavedDetailState.Loaded)?.content
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        }
    }

    if (showProtocolGuide) {
        BackHandler { showProtocolGuide = false }
        MobilityGuideScreen(
            initialTest = activeTest,
            onBack = { showProtocolGuide = false },
        )
        return
    }

    Scaffold(
        modifier = Modifier.testTag("$TEST_TAG_PREFIX-root"),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (!(embedded && mode == MODE_HOME)) {
                OpenJumpTopAppBar(
                    title = stringResource(
                        when {
                            mode == MODE_COMPOSE && isSingleTestQuickMode ->
                                mobilityTestNameRes(routineOrder.first())
                            mode == MODE_COMPOSE -> R.string.mobility_new_evaluation
                            mode == MODE_DETAIL -> R.string.mobility_detail_title
                            else -> R.string.mobility_title
                        },
                    ),
                    onNavigationClick = goBack,
                    navigationContentDescription = backText,
                    actions = {
                        if (mode == MODE_HOME && !embedded) {
                            TopBarInfoButton(
                                onClick = { triggerOpenGuide(activeTest) },
                                modifier = Modifier.testTag("$TEST_TAG_PREFIX-info"),
                                contentDescription = stringResource(R.string.encoder_how_it_works),
                            )
                        }
                        if (mode == MODE_HOME && !embedded && lockedAthleteId == null) {
                            AthleteHeaderChip(
                                athletes = athletes,
                                selectedAthleteId = ownerAthleteId,
                                loading = loading,
                                modifier = Modifier.testTag("$TEST_TAG_PREFIX-athlete"),
                                onAthleteSelected = { athleteId ->
                                    ownerAthleteId = athleteId
                                    message = null
                                    onAthleteSelected(athleteId)
                                },
                            )
                        }
                        if (mode == MODE_DETAIL && detailItem != null) {
                            IconButton(
                                onClick = {
                                    shareError = false
                                    showShareStudio = true
                                },
                                enabled = !busy && !sharingCard,
                                modifier = Modifier.size(48.dp).testTag("$TEST_TAG_PREFIX-detail-share"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_angle_share),
                                    contentDescription = stringResource(R.string.result_share_action),
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { showDetailMenu = true },
                                    enabled = !busy,
                                    modifier = Modifier.size(48.dp).testTag("$TEST_TAG_PREFIX-detail-menu"),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_more_vert),
                                        contentDescription = stringResource(R.string.encoder_reference_more_options),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showDetailMenu,
                                    onDismissRequest = { showDetailMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(R.string.mobility_delete),
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_delete_outline),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        modifier = Modifier.testTag("$TEST_TAG_PREFIX-delete"),
                                        onClick = {
                                            showDetailMenu = false
                                            confirmDeleteId = detailItem.id
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .let { base ->
                        if (mode == MODE_HOME) {
                            base.padding(top = Spacing.sm, bottom = Spacing.lg)
                        } else {
                            base
                                .padding(horizontal = Spacing.screenHorizontal)
                                .padding(top = Spacing.md, bottom = Spacing.xl)
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                when (mode) {
                    MODE_COMPOSE -> MobilityComposeContent(
                        guideExpanded = guideExpanded,
                        onToggleGuide = { guideExpanded = !guideExpanded },
                        athleteAvailable = draftAthlete != null,
                        athleteName = draftAthlete?.displayName.orEmpty(),
                        unavailableText = athleteUnavailableText,
                        routineOrder = routineOrder,
                        included = included,
                        routineSealed = routineSealed,
                        pageIndex = pageIndex,
                        summaryPage = summaryPage,
                        isSingleTestQuickMode = isSingleTestQuickMode,
                        inputs = inputs,
                        omitted = omitted,
                        stepInvalid = stepInvalid,
                        fieldInvalidText = fieldInvalidText,
                        routineRequiredText = routineRequiredText,
                        notes = notes,
                        message = message,
                        historyItems = loadedItems,
                        locale = locale,
                        onToggleTest = { test ->
                            if (!routineSealed) {
                                val next = if (test in included) included - test else included + test
                                includedTags = MobilityTest.entries.filter { it in next }
                                    .joinToString(",") { it.name }
                                message = null
                            }
                        },
                        onToggleRegion = { region, select ->
                            if (!routineSealed) {
                                val regionTests = region.tests().toSet()
                                val next = if (select) included + regionTests else included - regionTests
                                includedTags = MobilityTest.entries.filter { it in next }
                                    .joinToString(",") { it.name }
                                message = null
                            }
                        },
                        onFieldChange = { test, side, text ->
                            val sanitized = text.take(8)
                            if (side == MobilitySide.LEFT) {
                                leftInputs = leftInputs + (test to sanitized)
                            } else {
                                rightInputs = rightInputs + (test to sanitized)
                            }
                            message = null
                        },
                        onOmittedChange = ::setOmitted,
                        onNotesChange = { notes = it.take(MAX_MOBILITY_NOTES) },
                        onEditPage = { page -> pageIndex = page },
                        onChangeTests = { confirmChangeTests = true },
                        onDiscardUnavailable = {
                            clearDraft()
                            message = null
                            exitSubScreenToParent()
                        },
                    )

                    MODE_DETAIL -> {
                        if (detailItem == null) {
                            if (loading || history is MobilityHistoryUi.Loading) {
                                Text(
                                    stringResource(R.string.mobility_history_loading),
                                    style = OpenJumpTypes.Secondary,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    stringResource(if (history is MobilityHistoryUi.Failed) R.string.mobility_history_error else R.string.mobility_history_empty),
                                    modifier = Modifier.testTag("$TEST_TAG_PREFIX-detail-missing"),
                                    style = OpenJumpTypes.Secondary,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            MobilityDetailContent(
                                evaluation = detailItem,
                                historyItems = loadedItems,
                                message = message,
                                locale = locale,
                                linkedAngleContent = linkedAngleContent,
                            )
                        }
                    }

                    else -> MobilityHomeContent(
                        loading = loading,
                        locked = lockedAthleteId != null,
                        ownerAthlete = ownerAthlete,
                        ownerMissingText = stringResource(R.string.mobility_choose_athlete),
                        selectedRegion = selectedRegion,
                        activeTest = activeTest,
                        busy = busy,
                        message = message,
                        onSelectRegion = { region ->
                            selectedRegionName = region.name
                            activeTestName = region.tests().first().name
                        },
                        onActiveTestChanged = { activeTestName = it.name },
                        onOpenGuide = { triggerOpenGuide(activeTest) },
                        onViewHistory = onViewHistory,
                    )
                }
            }

            // Acción inferior PERSISTENTE de cada modo: evita que los botones queden escondidos
            // dentro del scroll y mantiene consistencia visual con Saltos, Encoder y Ángulos.
            when {
                mode == MODE_COMPOSE -> MobilityComposeActions(
                    pageIndex = pageIndex,
                    summaryPage = summaryPage,
                    isSingleTestQuickMode = isSingleTestQuickMode,
                    canContinue = if (pageIndex == summaryPage || isSingleTestQuickMode) {
                        mobilityCanSave(included, inputs, locale, omitted)
                    } else {
                        mobilityCanContinue(routineOrder, pageIndex, inputs, locale, omitted)
                    },
                    busy = busy,
                    athleteAvailable = draftAthlete != null,
                    onBack = goBack,
                    onContinue = {
                        if (isSingleTestQuickMode || pageIndex >= summaryPage) {
                            saveDraft()
                        } else {
                            if (pageIndex == MOBILITY_SETUP_PAGE && included.isNotEmpty()) {
                                routineSealed = true
                            }
                            pageIndex++
                        }
                    },
                )

                mode == MODE_DETAIL && detailItem != null -> {
                    val repeatAthlete = athletes.firstOrNull {
                        it.id == detailItem.owner.athleteId &&
                            it.createdAt == detailItem.owner.athleteCreatedAt &&
                            it.archivedAt == null
                    }
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                            ) {
                                Button(
                                    onClick = {
                                        repeatAthlete?.let {
                                            val repeatTests = detailItem.readings.map { r -> r.test }
                                            beginDraft(
                                                repeatTests,
                                                it,
                                                sealed = true,
                                                expandGuide = repeatTests.size > 1,
                                            )
                                        }
                                    },
                                    enabled = repeatAthlete != null && !busy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("$TEST_TAG_PREFIX-repeat"),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_refresh),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.mobility_repeat_evaluation),
                                        modifier = Modifier.padding(start = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                mode == MODE_HOME -> MobilityHomeActions(
                    activeTest = activeTest,
                    ownerAthlete = ownerAthlete,
                    busy = busy,
                    onMeasureSingle = { athlete ->
                        ownerAthleteId = athlete.id
                        beginDraft(listOf(activeTest), athlete, sealed = true, expandGuide = false)
                    },
                    onFullBattery = { athlete ->
                        ownerAthleteId = athlete.id
                        beginDraft(DEFAULT_MOBILITY_ROUTINE, athlete, sealed = false, expandGuide = true)
                    },
                )
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.mobility_discard_title)) },
            text = { Text(stringResource(R.string.mobility_discard_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        clearDraft()
                        message = null
                        exitSubScreenToParent()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag("$TEST_TAG_PREFIX-discard-confirm"),
                ) {
                    Text(stringResource(R.string.common_discard))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDiscard = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (confirmChangeTests) {
        AlertDialog(
            onDismissRequest = { confirmChangeTests = false },
            title = { Text(stringResource(R.string.mobility_change_tests_title)) },
            text = { Text(stringResource(R.string.mobility_change_tests_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmChangeTests = false
                        // Cambiar de rutina reinicia el borrador: no se arrastra ningún valor de la
                        // rutina anterior a una prueba que ahora significa otra cosa.
                        resetReadings()
                        message = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag("$TEST_TAG_PREFIX-change-tests-confirm"),
                ) {
                    Text(stringResource(R.string.mobility_change_tests_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmChangeTests = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (showShareStudio && mode == MODE_DETAIL && detailItem != null) {
        val singleReading = detailItem.readings.singleOrNull()
        val linkedFrames = linkedAngleContent?.takeIf { it.frames.isNotEmpty() }
        val baseCardData = remember(detailItem, ownerAthlete?.displayName, resources, locale) {
            buildMobilityShareCardData(detailItem, ownerAthlete?.displayName, resources, locale)
        }
        val chooserTitle = stringResource(R.string.result_share_dialog_title)
        val app = context.applicationContext as? OpenJumpApp
        ResultShareStudioSheet(
            cardData = baseCardData,
            videoUri = null,
            frameRequests = emptyList(),
            sharing = sharingCard,
            shareError = shareError,
            onConfirmShare = { options, photos ->
                sharingCard = true
                shareError = false
                scope.launch {
                    val launched = runCatching {
                        JumpResultShareStager.share(context, baseCardData, chooserTitle, options, photos)
                    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(false)
                    sharingCard = false
                    if (launched) showShareStudio = false else shareError = true
                }
            },
            onDismiss = { showShareStudio = false },
            photoLoaderKey = if (linkedFrames != null) "linked-${linkedFrames.rootId}" else detailItem.id,
            reloadPhotoLoaderOnThemeChange = linkedFrames == null,
            photoLoader = when {
                linkedFrames != null && app != null -> {
                    {
                        withContext(Dispatchers.IO) {
                            loadAngleV2SharePhotos(linkedFrames, resources, locale) { frame ->
                                angleV2SavedImage(app.readVerifiedAngleImageBytes(frame.imageKey, frame.integrity), frame)
                            }
                        }
                    }
                }
                singleReading != null -> {
                    { light ->
                        listOf(
                            renderMobilityShareIllustration(
                                test = singleReading.test,
                                lightTheme = light,
                                guideModel = guideModel,
                                label = resources.getString(mobilityTestNameRes(singleReading.test)),
                            ),
                        )
                    }
                }
                else -> null
            },
        )
    }

    val pendingDelete = confirmDeleteId
        ?.let { id -> (history as? MobilityHistoryUi.Loaded)?.items?.firstOrNull { it.id == id } }
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteId = null },
            title = { Text(stringResource(R.string.mobility_delete_title)) },
            text = { Text(stringResource(R.string.mobility_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = { deleteEvaluation(pendingDelete) },
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag("$TEST_TAG_PREFIX-delete-confirm"),
                ) {
                    Text(
                        stringResource(R.string.mobility_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDeleteId = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun MobilityHomeContent(
    loading: Boolean,
    locked: Boolean,
    ownerAthlete: AthleteEntity?,
    ownerMissingText: String,
    selectedRegion: MobilityRegion,
    activeTest: MobilityTest,
    busy: Boolean,
    message: String?,
    onSelectRegion: (MobilityRegion) -> Unit,
    onActiveTestChanged: (MobilityTest) -> Unit,
    onOpenGuide: () -> Unit,
    onViewHistory: ((Long, MobilityTest?) -> Unit)?,
) {
    if (locked || (ownerAthlete == null && !loading)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            if (locked && ownerAthlete != null) {
                // Ruta de perfil: el atleta de la ficha es el único dueño posible y no se ofrece cambiarlo.
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.testTag("$TEST_TAG_PREFIX-locked-athlete"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_people),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            stringResource(R.string.mobility_athlete_locked, ownerAthlete.displayName),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            } else if (!loading) {
                Text(
                    ownerMissingText,
                    modifier = Modifier.testTag("$TEST_TAG_PREFIX-athlete-missing"),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    val regionListState = rememberLazyListState()
    LaunchedEffect(selectedRegion) {
        val index = MobilityRegion.entries.indexOf(selectedRegion)
        regionListState.animateScrollToItem((index - 1).coerceAtLeast(0))
    }

    LazyRow(
        state = regionListState,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("$TEST_TAG_PREFIX-region-chips"),
        contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        itemsIndexed(MobilityRegion.entries, key = { _, region -> region.name }) { _, region ->
            MobilityRegionChip(
                label = mobilityRegionName(region),
                selected = region == selectedRegion,
                testTag = "$TEST_TAG_PREFIX-region-${region.name.lowercase()}",
                onClick = { onSelectRegion(region) },
            )
        }
    }

    val regionTests = remember(selectedRegion) { selectedRegion.tests() }
    val scope = rememberCoroutineScope()

    key(selectedRegion) {
        val pagerState = rememberPagerState(pageCount = { regionTests.size })
        val chipListState = rememberLazyListState()
        LaunchedEffect(pagerState.currentPage) {
            onActiveTestChanged(regionTests[pagerState.currentPage.coerceIn(regionTests.indices)])
        }
        val useEqualWidthChips = regionTests.size <= 3 && LocalDensity.current.fontScale < 1.15f
        if (!useEqualWidthChips) {
            LaunchedEffect(pagerState.settledPage) {
                chipListState.animateScrollToItem((pagerState.settledPage - 1).coerceAtLeast(0))
            }
        }
        if (useEqualWidthChips) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal)
                    .testTag("$TEST_TAG_PREFIX-protocol-chips"),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                regionTests.forEachIndexed { index, test ->
                    MobilitySubChip(
                        label = mobilityRegionTestChip(test),
                        selected = pagerState.currentPage == index,
                        testTag = "$TEST_TAG_PREFIX-chip-${test.name.lowercase()}",
                        compact = true,
                        modifier = Modifier.weight(1f),
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                    )
                }
            }
        } else {
            LazyRow(
                state = chipListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("$TEST_TAG_PREFIX-protocol-chips"),
                contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                itemsIndexed(regionTests, key = { _, test -> test.name }) { index, test ->
                    MobilitySubChip(
                        label = mobilityRegionTestChip(test),
                        selected = pagerState.currentPage == index,
                        testTag = "$TEST_TAG_PREFIX-chip-${test.name.lowercase()}",
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                    )
                }
            }
        }

        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
            pageSpacing = Spacing.sm,
            verticalAlignment = Alignment.Top,
            key = { regionTests[it].name },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("$TEST_TAG_PREFIX-protocol-pager"),
        ) { pageIndex ->
            val pageTest = regionTests[pageIndex]
            MobilityProtocolShowcaseCard(
                test = pageTest,
                onOpenGuide = onOpenGuide,
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (message != null) {
            Text(
                message,
                modifier = Modifier.testTag("$TEST_TAG_PREFIX-message"),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (ownerAthlete != null && !busy && onViewHistory != null) {
            MobilityHistoryLink { onViewHistory(ownerAthlete.id, activeTest) }
        }
    }
}

@Composable
internal fun MobilityHistoryLink(onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("mobility-view-history"),
    ) {
        Icon(painterResource(R.drawable.ic_history), null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Spacing.sm))
        Text(stringResource(R.string.home_view_history))
    }
}

@Composable
internal fun MobilityRegionChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Surface(
        shape = ShapeTokens.small,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(ShapeTokens.small)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .testTag(testTag),
    ) {
        Box(
            modifier = Modifier.padding(
                horizontal = if (compact) Spacing.xs else Spacing.md,
                vertical = Spacing.xs,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = (if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge).copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                softWrap = false,
                overflow = if (compact) TextOverflow.Ellipsis else TextOverflow.Clip,
            )
        }
    }
}

@Composable
internal fun MobilitySubChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Surface(
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            },
        ),
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(CircleShape)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .testTag(testTag),
    ) {
        Box(
            modifier = Modifier.padding(
                horizontal = if (compact) Spacing.xs else Spacing.sm,
                vertical = 6.dp,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                softWrap = false,
                overflow = if (compact) TextOverflow.Ellipsis else TextOverflow.Clip,
            )
        }
    }
}

@Composable
internal fun MobilityProtocolShowcaseCard(
    test: MobilityTest,
    onOpenGuide: () -> Unit,
    onExperimentalClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("$TEST_TAG_PREFIX-card-${test.name.lowercase()}"),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Text(
                            text = "${mobilityEquipmentLabel(test)} · ${mobilityUnitLabel(test)}",
                            style = OpenJumpTypes.Label,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier
                                .testTag("mobility-experimental-badge")
                                .then(
                                    if (onExperimentalClick != null) {
                                        Modifier
                                            .clip(CircleShape)
                                            .clickable(onClick = onExperimentalClick)
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.mobility_experimental_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1,
                                )
                                if (onExperimentalClick != null) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_info),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.size(11.dp),
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = mobilityTestName(test),
                        style = OpenJumpTypes.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        minLines = 2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = onOpenGuide,
                    modifier = Modifier.testTag("$TEST_TAG_PREFIX-open-guide-${test.name.lowercase()}"),
                ) {
                    PlayPauseIcon(isPlaying = false)
                    Text(
                        stringResource(R.string.visual_guide_show),
                        modifier = Modifier.padding(start = Spacing.xs),
                    )
                }
            }

            MobilityShowcaseIllustration(
                test = test,
                contentDescription = mobilityTestName(test),
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = mobilityGuide(test),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MobilityShowcaseIllustration(
    test: MobilityTest,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val darkMode = OpenJumpTheme.isDark
    val model = currentGuideModel()
    val resolvedModel = model.resolve(test.name)
    val illustration = remember(darkMode, resolvedModel) { MobilityIllustration(darkMode, resolvedModel) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(160.dp),
        shape = ShapeTokens.medium,
        color = if (darkMode) Color(0xFF142828) else Color(0xFFF6FCF9),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics { this.contentDescription = contentDescription },
        ) {
            illustration.draw(drawContext.canvas.nativeCanvas, test, 6000f, size.width, size.height)
        }
    }
}

@Composable
internal fun MobilityHomeActions(
    activeTest: MobilityTest,
    ownerAthlete: AthleteEntity?,
    busy: Boolean,
    onMeasureSingle: (AthleteEntity) -> Unit,
    onFullBattery: (AthleteEntity) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Button(
                        onClick = { ownerAthlete?.let(onMeasureSingle) },
                        enabled = ownerAthlete != null && !busy,
                        modifier = Modifier
                            .weight(1.15f)
                            .heightIn(min = 52.dp)
                            .testTag("$TEST_TAG_PREFIX-measure-single"),
                    ) {
                        Text(
                            text = stringResource(R.string.mobility_measure_test, mobilityShortName(activeTest)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { ownerAthlete?.let(onFullBattery) },
                        enabled = ownerAthlete != null && !busy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("$TEST_TAG_PREFIX-new"),
                    ) {
                        Text(
                            text = stringResource(R.string.mobility_full_battery),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MobilityGuideScreen(
    initialTest: MobilityTest,
    onBack: () -> Unit,
) {
    var activeName by rememberSaveable(initialTest) { mutableStateOf(initialTest.name) }
    val activeTest = MobilityTest.entries.firstOrNull { it.name == activeName } ?: MobilityTest.ANKLE_LUNGE
    val activeRegion = activeTest.region
    val regionTests = remember(activeRegion) { activeRegion.tests() }
    val regionChipsState = rememberLazyListState(
        initialFirstVisibleItemIndex = (MobilityRegion.entries.indexOf(activeRegion) - 1).coerceAtLeast(0),
    )
    val testChipsState = rememberLazyListState(
        initialFirstVisibleItemIndex = (regionTests.indexOf(activeTest) - 1).coerceAtLeast(0),
    )
    val guideScrollState = rememberScrollState()
    LaunchedEffect(activeTest) {
        regionChipsState.animateScrollToItem((MobilityRegion.entries.indexOf(activeRegion) - 1).coerceAtLeast(0))
        testChipsState.animateScrollToItem((regionTests.indexOf(activeTest) - 1).coerceAtLeast(0))
        guideScrollState.scrollTo(0)
    }

    Scaffold(
        modifier = Modifier.testTag("mobility-guide-root"),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.protocol_full_guide),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            LazyRow(
                state = regionChipsState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.sm, bottom = Spacing.xs),
                contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                itemsIndexed(MobilityRegion.entries, key = { _, region -> region.name }) { _, region ->
                    MobilityRegionChip(
                        label = mobilityRegionName(region),
                        selected = region == activeRegion,
                        testTag = "$TEST_TAG_PREFIX-sheet-region-${region.name.lowercase()}",
                        onClick = { activeName = region.tests().first().name },
                    )
                }
            }
            LazyRow(
                state = testChipsState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = Spacing.sm),
                contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                itemsIndexed(regionTests, key = { _, test -> test.name }) { _, test ->
                    MobilitySubChip(
                        label = mobilityRegionTestChip(test),
                        selected = test == activeTest,
                        testTag = "$TEST_TAG_PREFIX-sheet-chip-${test.name.lowercase()}",
                        onClick = { activeName = test.name },
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(guideScrollState)
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${mobilityEquipmentLabel(activeTest)} · ${mobilityUnitLabel(activeTest)}",
                        style = OpenJumpTypes.Label,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = mobilityTestName(activeTest),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                key(activeTest) {
                    val dark = OpenJumpTheme.isDark
                    val model = currentGuideModel()
                    val resolvedModel = model.resolve(activeTest.name)
                    val illustration = remember(dark, resolvedModel) { MobilityIllustration(dark, resolvedModel) }
                    GuidePlayer(
                        tagPrefix = "mobility-sheet-guide",
                        scene = activeTest.name,
                        description = mobilityTestName(activeTest),
                    ) { position ->
                        illustration.draw(drawContext.canvas.nativeCanvas, activeTest, position, size.width, size.height)
                    }
                }
                MobilityGuideSectionCard(
                    titleRes = R.string.protocol_guide_execution,
                    iconRes = R.drawable.ic_ruler,
                    body = mobilityGuide(activeTest),
                )
                MobilityGuideSectionCard(
                    titleRes = R.string.protocol_guide_marking,
                    iconRes = R.drawable.ic_angles,
                    body = stringResource(mobilityAlignmentTipRes(activeTest)),
                )
                MobilityGuideSectionCard(
                    titleRes = R.string.protocol_guide_limits,
                    iconRes = R.drawable.ic_info,
                    body = stringResource(R.string.mobility_compare_same_setup),
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeTokens.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.padding(Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text(
                            text = stringResource(R.string.mobility_intro_note),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        MobilityLocalOnlyNote()
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
            }
        }
    }
}

@Composable
private fun MobilityGuideSectionCard(
    titleRes: Int,
    iconRes: Int,
    body: String,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Text(
                text = body,
                style = OpenJumpTypes.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Barra inferior del borrador: en flujo rápido guarda en 1 paso; en batería avanza por pasos. */
@Composable
private fun MobilityComposeActions(
    pageIndex: Int,
    summaryPage: Int,
    isSingleTestQuickMode: Boolean,
    canContinue: Boolean,
    busy: Boolean,
    athleteAvailable: Boolean,
    onBack: () -> Unit,
    onContinue: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                OutlinedButton(
                    onClick = onBack,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .testTag("$TEST_TAG_PREFIX-step-back"),
                ) {
                    Text(
                        stringResource(
                            if (pageIndex == MOBILITY_SETUP_PAGE || isSingleTestQuickMode) R.string.common_cancel
                            else R.string.mobility_back_step,
                        ),
                    )
                }
                Button(
                    onClick = onContinue,
                    enabled = !busy && athleteAvailable && canContinue,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .testTag("$TEST_TAG_PREFIX-step-continue"),
                ) {
                    Text(
                        stringResource(
                            when {
                                !isSingleTestQuickMode && pageIndex < summaryPage -> R.string.mobility_continue
                                busy -> R.string.mobility_saving
                                else -> R.string.mobility_save
                            },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun MobilityComposeContent(
    guideExpanded: Boolean,
    onToggleGuide: () -> Unit,
    athleteAvailable: Boolean,
    athleteName: String,
    unavailableText: String,
    routineOrder: List<MobilityTest>,
    included: Set<MobilityTest>,
    routineSealed: Boolean,
    pageIndex: Int,
    summaryPage: Int,
    isSingleTestQuickMode: Boolean,
    inputs: Map<MobilityTest, Pair<String, String>>,
    omitted: Set<Pair<MobilityTest, MobilitySide>>,
    stepInvalid: List<Pair<MobilityTest, MobilitySide>>,
    fieldInvalidText: String,
    routineRequiredText: String,
    notes: String,
    message: String?,
    historyItems: List<MobilityEvaluation>,
    locale: Locale,
    onToggleTest: (MobilityTest) -> Unit,
    onToggleRegion: (MobilityRegion, Boolean) -> Unit,
    onFieldChange: (MobilityTest, MobilitySide, String) -> Unit,
    onOmittedChange: (MobilityTest, MobilitySide, Boolean) -> Unit,
    onNotesChange: (String) -> Unit,
    onEditPage: (Int) -> Unit,
    onChangeTests: () -> Unit,
    onDiscardUnavailable: () -> Unit,
) {
    val totalSegments = (summaryPage + 1).coerceAtLeast(2)
    if (athleteAvailable) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.testTag("$TEST_TAG_PREFIX-locked-athlete"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_people),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(R.string.mobility_athlete_locked, athleteName),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (!isSingleTestQuickMode) {
                Text(
                    text = when {
                        pageIndex == MOBILITY_SETUP_PAGE -> "${included.size}/${MobilityTest.entries.size}"
                        pageIndex in 1..routineOrder.size -> stringResource(
                            R.string.mobility_step_progress,
                            mobilityStepNumber(routineOrder, pageIndex) ?: pageIndex,
                            routineOrder.size,
                        )
                        else -> stringResource(R.string.mobility_summary_title)
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        // El dueño congelado ya no está activo: se dice y se ofrece descartar, sin retargetear nada.
        Text(
            unavailableText,
            modifier = Modifier.testTag("$TEST_TAG_PREFIX-athlete-unavailable"),
            style = OpenJumpTypes.Secondary,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(
            onClick = onDiscardUnavailable,
            modifier = Modifier.heightIn(min = 48.dp)
                .testTag("$TEST_TAG_PREFIX-discard-unavailable"),
        ) {
            Text(stringResource(R.string.common_discard))
        }
    }

    if (!isSingleTestQuickMode) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (segment in 0 until totalSegments) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(
                            if (segment <= pageIndex) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                        ),
                )
            }
        }
    }

    when {
        pageIndex == MOBILITY_SETUP_PAGE -> {
            // Paso de ajuste: la ÚNICA página donde la rutina se puede cambiar.
            Text(
                stringResource(R.string.mobility_setup_title),
                style = OpenJumpTypes.SectionTitle,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.mobility_routine_helper),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (region in MobilityRegion.entries) {
                val regionTests = region.tests()
                val selectedInRegion = regionTests.count { it in included }
                val allRegionSelected = selectedInRegion == regionTests.size
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Text(
                            text = mobilityRegionName(region),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "$selectedInRegion/${regionTests.size}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = { onToggleRegion(region, !allRegionSelected) },
                        enabled = !routineSealed,
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .testTag("$TEST_TAG_PREFIX-region-toggle-${region.name.lowercase()}"),
                    ) {
                        Text(
                            stringResource(
                                if (allRegionSelected) R.string.mobility_region_toggle_clear else R.string.mobility_region_toggle_select,
                            ),
                        )
                    }
                }
                for (test in regionTests) {
                    MobilityRoutineRow(
                        test = test,
                        selected = test in included,
                        enabled = !routineSealed,
                        onToggle = { onToggleTest(test) },
                    )
                }
            }
            if (included.isEmpty()) {
                Text(
                    routineRequiredText,
                    modifier = Modifier.testTag("$TEST_TAG_PREFIX-routine-required"),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (routineSealed) {
                // La rutina está sellada: para tocarla hay que reiniciar el borrador con confirmación.
                Text(
                    stringResource(R.string.mobility_setup_locked),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = onChangeTests,
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag("$TEST_TAG_PREFIX-change-tests"),
                ) {
                    Text(stringResource(R.string.mobility_change_tests))
                }
            }
        }

        pageIndex in 1..routineOrder.size -> {
            val test = routineOrder[pageIndex - 1]
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(
                    mobilityTestName(test),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        mobilityEquipmentLabel(test),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            MobilityVisualGuide(
                test = test,
                step = stringResource(
                    R.string.mobility_step_progress,
                    mobilityStepNumber(routineOrder, pageIndex) ?: pageIndex,
                    routineOrder.size,
                ),
                expanded = guideExpanded,
                onToggle = onToggleGuide,
                instructions = mobilityGuide(test),
            )
            val previousReading = remember(test, historyItems) {
                historyItems.asSequence()
                    .mapNotNull { eval ->
                        eval.readings.firstOrNull { it.test == test }?.let { reading ->
                            if (reading.left != null || reading.right != null) eval.createdAt to reading else null
                        }
                    }
                    .firstOrNull()
            }
            if (previousReading != null) {
                val (prevDate, prev) = previousReading
                val unit = mobilityUnitLabel(test)
                val decimals = mobilityDisplayDecimals(test)
                val suffix = mobilityUnitSuffix(test, unit)
                val prevLeft = prev.left?.let { "${formatMobilityValue(it, locale, decimals)}$suffix" } ?: "—"
                val prevRight = prev.right?.let { "${formatMobilityValue(it, locale, decimals)}$suffix" } ?: "—"
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeTokens.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_history),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${mobilityDateLabel(prevDate, locale)}:  $prevLeft  ·  $prevRight",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val unit = mobilityUnitLabel(test)
            val (leftText, rightText) = inputs[test] ?: ("" to "")
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                MobilitySideInput(
                    side = MobilitySide.LEFT,
                    unit = unit,
                    value = leftText,
                    omitted = omitted.contains(test to MobilitySide.LEFT),
                    invalid = stepInvalid.contains(test to MobilitySide.LEFT),
                    invalidText = fieldInvalidText,
                    testTag = "$TEST_TAG_PREFIX-field-${test.name}-left",
                    modifier = Modifier.weight(1f),
                    onValueChange = { onFieldChange(test, MobilitySide.LEFT, it) },
                    onOmittedChange = { onOmittedChange(test, MobilitySide.LEFT, it) },
                )
                MobilitySideInput(
                    side = MobilitySide.RIGHT,
                    unit = unit,
                    value = rightText,
                    omitted = omitted.contains(test to MobilitySide.RIGHT),
                    invalid = stepInvalid.contains(test to MobilitySide.RIGHT),
                    invalidText = fieldInvalidText,
                    testTag = "$TEST_TAG_PREFIX-field-${test.name}-right",
                    modifier = Modifier.weight(1f),
                    onValueChange = { onFieldChange(test, MobilitySide.RIGHT, it) },
                    onOmittedChange = { onOmittedChange(test, MobilitySide.RIGHT, it) },
                )
            }
            if (isSingleTestQuickMode) {
                Text(
                    stringResource(R.string.mobility_notes_label),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = Spacing.xs).semantics { heading() },
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = onNotesChange,
                    modifier = Modifier.fillMaxWidth().testTag("$TEST_TAG_PREFIX-notes"),
                    minLines = 2,
                    maxLines = 4,
                    supportingText = { Text(stringResource(R.string.mobility_notes_helper)) },
                )
            }
        }

        else -> {
            // Resumen final: qué pruebas, qué lados y qué se omitió explícitamente, con vuelta a
            // editar cualquier paso antes de guardar.
            Text(
                stringResource(R.string.mobility_summary_title),
                style = OpenJumpTypes.SectionTitle,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.mobility_summary_helper),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val leftLabel = stringResource(R.string.mobility_field_left)
            val rightLabel = stringResource(R.string.mobility_field_right)
            for ((index, test) in routineOrder.withIndex()) {
                val (leftText, rightText) = inputs[test] ?: ("" to "")
                val leftOmitted = omitted.contains(test to MobilitySide.LEFT)
                val rightOmitted = omitted.contains(test to MobilitySide.RIGHT)
                val leftValue = if (leftOmitted) null else {
                    (mobilityFieldState(leftText, test, locale) as? MobilityFieldState.Valid)?.value
                }
                val rightValue = if (rightOmitted) null else {
                    (mobilityFieldState(rightText, test, locale) as? MobilityFieldState.Valid)?.value
                }
                val unit = mobilityUnitLabel(test)
                val decimals = mobilityDisplayDecimals(test)
                val suffix = mobilityUnitSuffix(test, unit)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeTokens.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.padding(Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            Text(
                                mobilityTestName(test),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (leftValue != null && rightValue != null) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Text(
                                        text = "Δ ${formatMobilityValue(abs(leftValue - rightValue), locale, decimals)}$suffix",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            TextButton(
                                onClick = { onEditPage(index + 1) },
                                modifier = Modifier.heightIn(min = 40.dp)
                                    .testTag("$TEST_TAG_PREFIX-summary-edit-${test.name}"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_edit),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    stringResource(R.string.mobility_summary_edit),
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            MobilitySummaryTile(
                                test = test,
                                label = leftLabel,
                                value = leftValue,
                                testTag = "$TEST_TAG_PREFIX-summary-${test.name}-left",
                                modifier = Modifier.weight(1f),
                            )
                            MobilitySummaryTile(
                                test = test,
                                label = rightLabel,
                                value = rightValue,
                                testTag = "$TEST_TAG_PREFIX-summary-${test.name}-right",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            TextButton(
                onClick = onChangeTests,
                modifier = Modifier.heightIn(min = 48.dp)
                    .testTag("$TEST_TAG_PREFIX-change-tests"),
            ) {
                Text(stringResource(R.string.mobility_change_tests))
            }
            Text(
                stringResource(R.string.mobility_notes_label),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            OutlinedTextField(
                value = notes,
                onValueChange = onNotesChange,
                modifier = Modifier.fillMaxWidth().testTag("$TEST_TAG_PREFIX-notes"),
                minLines = 2,
                maxLines = 4,
                supportingText = { Text(stringResource(R.string.mobility_notes_helper)) },
            )
        }
    }
    if (message != null) {
        Text(
            message,
            modifier = Modifier.testTag("$TEST_TAG_PREFIX-message"),
            style = OpenJumpTypes.Secondary,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun MobilityRoutineRow(
    test: MobilityTest,
    selected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .toggleable(
                    value = selected,
                    enabled = enabled,
                    role = Role.Checkbox,
                    onValueChange = { onToggle() },
                )
                .testTag("$TEST_TAG_PREFIX-test-${test.name}")
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            // La fila entera es el control: el checkbox no es un segundo objetivo pulsable.
            Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    mobilityTestName(test),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    mobilityEquipmentLabel(test),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = mobilityUnitLabel(test),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/** Un lado del paso actual: número con unidad + control explícito de "No medido". */
@Composable
private fun MobilitySideInput(
    side: MobilitySide,
    unit: String,
    value: String,
    omitted: Boolean,
    invalid: Boolean,
    invalidText: String,
    testTag: String,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit,
    onOmittedChange: (Boolean) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val sideLabel = stringResource(
        if (side == MobilitySide.LEFT) R.string.mobility_field_left else R.string.mobility_field_right,
    )
    val notMeasuredLabel = stringResource(R.string.mobility_toggle_not_measured)
    val measuredLabel = stringResource(R.string.mobility_toggle_measured)
    val excludedHelperText = stringResource(R.string.mobility_side_excluded_helper)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics { contentDescription = "$sideLabel, $unit" }
                .testTag(testTag),
            // La etiqueta flotante lleva lado y unidad en una sola pieza: la unidad sigue visible
            // con el campo vacío o sin foco y no se dibuja dos veces (sin sufijo).
            label = { Text("$sideLabel ($unit)") },
            singleLine = true,
            enabled = !omitted,
            isError = invalid && !omitted,
            supportingText = if (omitted || invalid) {
                {
                    Text(if (omitted) excludedHelperText else invalidText)
                }
            } else null,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = if (side == MobilitySide.LEFT) ImeAction.Next else ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onNext = { focusManager.moveFocus(FocusDirection.Next) },
                onDone = { focusManager.clearFocus() },
            ),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ShapeTokens.small,
            color = if (omitted) {
                MaterialTheme.colorScheme.surfaceContainerHighest
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            border = BorderStroke(
                width = 1.dp,
                color = if (omitted) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                },
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = omitted,
                        role = Role.Checkbox,
                        onValueChange = onOmittedChange,
                    )
                    .semantics {
                        // El estado se anuncia con palabras: no depende sólo del color ni del tick.
                        stateDescription = if (omitted) notMeasuredLabel else measuredLabel
                    }
                    .testTag("$testTag-omitted")
                    .padding(horizontal = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Checkbox(checked = omitted, onCheckedChange = null)
                Text(
                    notMeasuredLabel,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MobilitySummaryTile(
    test: MobilityTest,
    label: String,
    value: Double?,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = ShapeTokens.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (value == null) {
                    stringResource(R.string.mobility_not_measured)
                } else {
                    formatMobilityValue(value, currentAppLocale(), mobilityDisplayDecimals(test)) +
                        mobilityUnitSuffix(test, mobilityUnitLabel(test))
                },
                modifier = Modifier.testTag(testTag),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = if (value == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@Composable
private fun MobilityDetailContent(
    evaluation: MobilityEvaluation,
    historyItems: List<MobilityEvaluation>,
    message: String?,
    locale: Locale,
    linkedAngleContent: AngleV2SavedDetailContent? = null,
) {
    val previousSameRoutine = previousMobilityEvaluation(evaluation, historyItems)
    val comparisonsByTest = remember(evaluation, historyItems) {
        mobilitySideComparisons(evaluation, historyItems).groupBy { it.test }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_calendar),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        mobilityDateLabel(evaluation.createdAt, locale),
                        modifier = Modifier.testTag("$TEST_TAG_PREFIX-detail-date"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        pluralStringResource(
                            R.plurals.mobility_tests_count,
                            evaluation.readings.size,
                            evaluation.readings.size,
                        ),
                        style = OpenJumpTypes.Secondary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (previousSameRoutine == null) {
                Text(
                    stringResource(R.string.mobility_compare_none),
                    modifier = Modifier.testTag("$TEST_TAG_PREFIX-compare-none"),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    stringResource(
                        R.string.mobility_compare_routine_reference,
                        mobilityDateLabel(previousSameRoutine.createdAt, locale),
                    ),
                    modifier = Modifier.testTag("$TEST_TAG_PREFIX-compare-previous"),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (evaluation.notes.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeTokens.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            stringResource(R.string.mobility_detail_notes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            evaluation.notes,
                            modifier = Modifier.testTag("$TEST_TAG_PREFIX-detail-notes"),
                            style = OpenJumpTypes.Body,
                        )
                    }
                }
            }
        }
    }

    if (linkedAngleContent != null && linkedAngleContent.frames.isNotEmpty()) {
        MobilityLinkedVideoFramesSection(
            content = linkedAngleContent,
            locale = locale,
        )
    }

    val leftLabel = stringResource(R.string.mobility_field_left)
    val rightLabel = stringResource(R.string.mobility_field_right)
    for (reading in evaluation.readings) {
        val test = reading.test
        val unit = mobilityUnitLabel(test)
        val decimals = mobilityDisplayDecimals(test)
        val suffix = mobilityUnitSuffix(test, unit)
        val comparisons = comparisonsByTest[test].orEmpty().associateBy { it.side }
        val bilateralDelta = mobilityBilateralDelta(reading.left, reading.right, locale, decimals, suffix)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ShapeTokens.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        ) {
            Column(
                modifier = Modifier.padding(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            mobilityTestName(test),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            mobilityEquipmentLabel(test),
                            style = OpenJumpTypes.Secondary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (bilateralDelta != null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = bilateralDelta,
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    MobilityDetailSideCard(
                        test = test,
                        sideLabel = leftLabel,
                        value = reading.left,
                        comparison = comparisons[MobilitySide.LEFT],
                        locale = locale,
                        valueTestTag = "$TEST_TAG_PREFIX-detail-${test.name}-left",
                        compareTestTag = "$TEST_TAG_PREFIX-compare-${test.name}-left",
                        modifier = Modifier.weight(1f),
                    )
                    MobilityDetailSideCard(
                        test = test,
                        sideLabel = rightLabel,
                        value = reading.right,
                        comparison = comparisons[MobilitySide.RIGHT],
                        locale = locale,
                        valueTestTag = "$TEST_TAG_PREFIX-detail-${test.name}-right",
                        compareTestTag = "$TEST_TAG_PREFIX-compare-${test.name}-right",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (message != null) {
        Text(
            message,
            modifier = Modifier.testTag("$TEST_TAG_PREFIX-message"),
            style = OpenJumpTypes.Secondary,
            color = MaterialTheme.colorScheme.error,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_info),
            contentDescription = null,
            modifier = Modifier.padding(top = 2.dp).size(15.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.mobility_compare_same_setup),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MobilityLinkedVideoFramesSection(
    content: AngleV2SavedDetailContent,
    locale: Locale,
) {
    val frames = content.frames
    if (frames.isEmpty()) return
    val context = LocalContext.current
    val resources = LocalResources.current
    var selectedFrameId by rememberSaveable(content.rootId) { mutableStateOf(frames.first().frameId) }
    val selected = frames.firstOrNull { it.frameId == selectedFrameId } ?: frames.first()
    val request = remember(content.rootId, selected) { selected.imageRequest(content.rootId) }
    val degreesFormat = stringResource(R.string.angle_degrees_value)
    val templateTitles = remember(locale, resources) { angleTemplateTitles(resources) }
    val numberFormat = remember(locale) {
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }
    }
    val frameSummaries = remember(frames, templateTitles, numberFormat, degreesFormat) {
        frames.associate { frame ->
            frame.frameId to frame.primaryClinicalSummary(templateTitles, numberFormat, degreesFormat)
        }
    }
    val selectedImage by produceState<AngleV2SavedImage>(
        initialValue = AngleV2SavedImage.Loading,
        key1 = request,
    ) {
        val app = context.applicationContext as? OpenJumpApp
        value = if (app == null) {
            AngleV2SavedImage.Unreadable
        } else {
            withContext(Dispatchers.IO) {
                angleV2SavedImage(app.readVerifiedAngleImageBytes(selected.imageKey, selected.integrity), selected)
            }
        }
    }
    if (frames.size > 1) {
        AngleV2FrameSelector(
            frames = frames,
            selected = selected,
            frameSummaries = frameSummaries,
            onSelect = { selectedFrameId = it },
        )
    }
    AngleV2AnalysisImagePanel(
        frame = selected,
        request = request,
        image = selectedImage,
        shareEnabled = false,
        onShare = {},
        showShareAction = false,
    )
}

@Composable
private fun MobilityDetailSideCard(
    test: MobilityTest,
    sideLabel: String,
    value: Double?,
    comparison: MobilitySideComparison?,
    locale: Locale,
    valueTestTag: String,
    compareTestTag: String,
    modifier: Modifier = Modifier,
) {
    val unit = mobilityUnitLabel(test)
    val decimals = mobilityDisplayDecimals(test)
    val suffix = mobilityUnitSuffix(test, unit)
    Surface(
        modifier = modifier,
        shape = ShapeTokens.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = sideLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (value == null) {
                    stringResource(R.string.mobility_not_measured)
                } else {
                    formatMobilityValue(value, locale, decimals) + suffix
                },
                modifier = Modifier.testTag(valueTestTag),
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = if (value == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            val prev = comparison?.previous
            when {
                value == null -> {
                    Text(
                        text = if (prev == null) {
                            stringResource(R.string.mobility_compare_side_omitted)
                        } else {
                            stringResource(R.string.mobility_compare_side_omitted) + " (" +
                                formatMobilityValue(prev.value, locale, decimals) + suffix + ")"
                        },
                        modifier = Modifier.testTag(compareTestTag),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                prev == null -> {
                    Text(
                        text = stringResource(R.string.mobility_compare_side_none),
                        modifier = Modifier.testTag(compareTestTag),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    val deltaText = formatMobilityDifference(value, prev.value, locale, decimals) + suffix
                    val improved = value > prev.value + 1e-6
                    val declined = value < prev.value - 1e-6
                    val badgeBg = when {
                        improved -> OpenJumpTheme.colors.positiveContainer
                        declined -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                    val badgeFg = when {
                        improved -> OpenJumpTheme.colors.positive
                        declined -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        shape = CircleShape,
                        color = badgeBg,
                        modifier = Modifier.testTag(compareTestTag),
                    ) {
                        Text(
                            text = deltaText,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.mobility_compare_side_previous,
                            formatMobilityValue(prev.value, locale, decimals),
                            suffix,
                            mobilityDateLabel(prev.createdAt, locale),
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MobilityLocalOnlyNote(
    title: String = stringResource(R.string.mobility_local_title),
    body: String = stringResource(R.string.mobility_local_body),
    warning: Boolean = true,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Icon(
                    painterResource(R.drawable.ic_info),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (warning) {
                        OpenJumpTheme.colors.warning
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (warning) {
                        OpenJumpTheme.colors.warning
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
            Text(body, style = OpenJumpTypes.Secondary, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun mobilityRegionName(region: MobilityRegion): String = stringResource(mobilityRegionRes(region))

internal fun mobilityRegionRes(region: MobilityRegion): Int = when (region) {
        MobilityRegion.ANKLE -> R.string.mobility_region_ankle
        MobilityRegion.KNEE -> R.string.mobility_region_knee
        MobilityRegion.HIP -> R.string.mobility_region_hip
        MobilityRegion.SHOULDER -> R.string.mobility_region_shoulder
        MobilityRegion.ELBOW -> R.string.mobility_region_elbow
    }

@Composable
internal fun mobilityRegionTestChip(test: MobilityTest): String = stringResource(
    when (test) {
        MobilityTest.ANKLE_LUNGE -> R.string.mobility_subchip_ankle_lunge
        MobilityTest.ANKLE_PLANTARFLEXION -> R.string.mobility_subchip_ankle_plantarflexion
        MobilityTest.KNEE_FLEXION -> R.string.mobility_subchip_knee_flexion
        MobilityTest.KNEE_EXTENSION -> R.string.mobility_subchip_knee_extension
        MobilityTest.KNEE_AKE_90_90 -> R.string.mobility_subchip_knee_ake
        MobilityTest.ELY_TEST -> R.string.mobility_subchip_ely
        MobilityTest.HIP_FLEXION -> R.string.mobility_subchip_hip_flexion
        MobilityTest.HIP_INTERNAL_ROTATION -> R.string.mobility_subchip_hip_internal_rotation
        MobilityTest.HIP_EXTERNAL_ROTATION -> R.string.mobility_subchip_hip_external_rotation
        MobilityTest.HIP_ABDUCTION -> R.string.mobility_subchip_hip_abduction
        MobilityTest.MODIFIED_THOMAS -> R.string.mobility_subchip_modified_thomas
        MobilityTest.SHOULDER_FLEXION -> R.string.mobility_subchip_shoulder_flexion
        MobilityTest.SHOULDER_ABDUCTION -> R.string.mobility_subchip_shoulder_abduction
        MobilityTest.SHOULDER_INTERNAL_ROTATION -> R.string.mobility_subchip_shoulder_internal_rotation
        MobilityTest.SHOULDER_EXTERNAL_ROTATION -> R.string.mobility_subchip_shoulder_external_rotation
        MobilityTest.ELBOW_FLEXION -> R.string.mobility_subchip_elbow_flexion
        MobilityTest.ELBOW_EXTENSION -> R.string.mobility_subchip_elbow_extension
    },
)

@Composable
private fun mobilityTestName(test: MobilityTest): String = stringResource(mobilityTestNameRes(test))

internal fun mobilityTestNameRes(test: MobilityTest): Int = when (test) {
    MobilityTest.ANKLE_LUNGE -> R.string.mobility_test_ankle_name
    MobilityTest.HIP_FLEXION -> R.string.mobility_test_hip_name
    MobilityTest.SHOULDER_FLEXION -> R.string.mobility_test_shoulder_name
    MobilityTest.KNEE_FLEXION -> R.string.mobility_test_knee_flexion_name
    MobilityTest.KNEE_EXTENSION -> R.string.mobility_test_knee_extension_name
    MobilityTest.KNEE_AKE_90_90 -> R.string.mobility_test_knee_ake_name
    MobilityTest.SHOULDER_ABDUCTION -> R.string.mobility_test_shoulder_abduction_name
    MobilityTest.ELBOW_FLEXION -> R.string.mobility_test_elbow_flexion_name
    MobilityTest.ELBOW_EXTENSION -> R.string.mobility_test_elbow_extension_name
    MobilityTest.HIP_INTERNAL_ROTATION -> R.string.mobility_test_hip_internal_rotation_name
    MobilityTest.HIP_EXTERNAL_ROTATION -> R.string.mobility_test_hip_external_rotation_name
    MobilityTest.ANKLE_PLANTARFLEXION -> R.string.mobility_test_ankle_plantarflexion_name
    MobilityTest.HIP_ABDUCTION -> R.string.mobility_test_hip_abduction_name
    MobilityTest.SHOULDER_EXTERNAL_ROTATION -> R.string.mobility_test_shoulder_external_rotation_name
    MobilityTest.SHOULDER_INTERNAL_ROTATION -> R.string.mobility_test_shoulder_internal_rotation_name
    MobilityTest.MODIFIED_THOMAS -> R.string.mobility_test_modified_thomas_name
    MobilityTest.ELY_TEST -> R.string.mobility_test_ely_name
}

@Composable
internal fun mobilityShortName(test: MobilityTest): String = stringResource(
    when (test) {
        MobilityTest.ANKLE_LUNGE -> R.string.mobility_chip_ankle
        MobilityTest.HIP_FLEXION -> R.string.mobility_chip_hip
        MobilityTest.SHOULDER_FLEXION -> R.string.mobility_chip_shoulder
        MobilityTest.KNEE_FLEXION -> R.string.mobility_chip_knee_flexion
        MobilityTest.KNEE_EXTENSION -> R.string.mobility_chip_knee_extension
        MobilityTest.KNEE_AKE_90_90 -> R.string.mobility_chip_knee_ake
        MobilityTest.SHOULDER_ABDUCTION -> R.string.mobility_chip_shoulder_abduction
        MobilityTest.ELBOW_FLEXION -> R.string.mobility_chip_elbow_flexion
        MobilityTest.ELBOW_EXTENSION -> R.string.mobility_chip_elbow_extension
        MobilityTest.HIP_INTERNAL_ROTATION -> R.string.mobility_chip_hip_internal_rotation
        MobilityTest.HIP_EXTERNAL_ROTATION -> R.string.mobility_chip_hip_external_rotation
        MobilityTest.ANKLE_PLANTARFLEXION -> R.string.mobility_chip_ankle_plantarflexion
        MobilityTest.HIP_ABDUCTION -> R.string.mobility_chip_hip_abduction
        MobilityTest.SHOULDER_EXTERNAL_ROTATION -> R.string.mobility_chip_shoulder_external_rotation
        MobilityTest.SHOULDER_INTERNAL_ROTATION -> R.string.mobility_chip_shoulder_internal_rotation
        MobilityTest.MODIFIED_THOMAS -> R.string.mobility_chip_modified_thomas
        MobilityTest.ELY_TEST -> R.string.mobility_chip_ely
    },
)

internal fun mobilityAlignmentTipRes(test: MobilityTest): Int = when (test) {
    MobilityTest.ANKLE_LUNGE -> R.string.mobility_ankle_tip
    MobilityTest.HIP_FLEXION -> R.string.mobility_hip_tip
    MobilityTest.SHOULDER_FLEXION -> R.string.mobility_shoulder_tip
    MobilityTest.KNEE_FLEXION -> R.string.mobility_knee_flexion_tip
    MobilityTest.KNEE_EXTENSION -> R.string.mobility_knee_extension_tip
    MobilityTest.KNEE_AKE_90_90 -> R.string.mobility_knee_ake_tip
    MobilityTest.SHOULDER_ABDUCTION -> R.string.mobility_shoulder_abduction_tip
    MobilityTest.ELBOW_FLEXION -> R.string.mobility_elbow_flexion_tip
    MobilityTest.ELBOW_EXTENSION -> R.string.mobility_elbow_extension_tip
    MobilityTest.HIP_INTERNAL_ROTATION -> R.string.mobility_hip_internal_rotation_tip
    MobilityTest.HIP_EXTERNAL_ROTATION -> R.string.mobility_hip_external_rotation_tip
    MobilityTest.ANKLE_PLANTARFLEXION -> R.string.mobility_ankle_plantarflexion_tip
    MobilityTest.HIP_ABDUCTION -> R.string.mobility_hip_abduction_tip
    MobilityTest.SHOULDER_EXTERNAL_ROTATION -> R.string.mobility_shoulder_external_rotation_tip
    MobilityTest.SHOULDER_INTERNAL_ROTATION -> R.string.mobility_shoulder_internal_rotation_tip
    MobilityTest.MODIFIED_THOMAS -> R.string.mobility_modified_thomas_tip
    MobilityTest.ELY_TEST -> R.string.mobility_ely_tip
}

private val mobilityFieldMapSaver = listSaver<Map<MobilityTest, String>, String>(
    save = { map -> map.entries.flatMap { listOf(it.key.name, it.value) } },
    restore = { flat ->
        buildMap {
            var index = 0
            while (index + 1 < flat.size) {
                val test = MobilityTest.entries.firstOrNull { it.name == flat[index] }
                if (test != null) put(test, flat[index + 1])
                index += 2
            }
        }
    },
)

internal fun mobilityBilateralDelta(
    left: Double?,
    right: Double?,
    locale: Locale,
    decimals: Int,
    suffix: String,
): String? = if (left != null && right != null) {
    "Δ ${formatMobilityValue(abs(left - right), locale, decimals)}$suffix"
} else {
    null
}

@Composable
private fun mobilityGuide(test: MobilityTest): String = stringResource(
    when (test) {
        MobilityTest.ANKLE_LUNGE -> R.string.mobility_test_ankle_guide
        MobilityTest.HIP_FLEXION -> R.string.mobility_test_hip_guide
        MobilityTest.SHOULDER_FLEXION -> R.string.mobility_test_shoulder_guide
        MobilityTest.KNEE_FLEXION -> R.string.mobility_test_knee_flexion_guide
        MobilityTest.KNEE_EXTENSION -> R.string.mobility_test_knee_extension_guide
        MobilityTest.KNEE_AKE_90_90 -> R.string.mobility_test_knee_ake_guide
        MobilityTest.SHOULDER_ABDUCTION -> R.string.mobility_test_shoulder_abduction_guide
        MobilityTest.ELBOW_FLEXION -> R.string.mobility_test_elbow_flexion_guide
        MobilityTest.ELBOW_EXTENSION -> R.string.mobility_test_elbow_extension_guide
        MobilityTest.HIP_INTERNAL_ROTATION -> R.string.mobility_test_hip_internal_rotation_guide
        MobilityTest.HIP_EXTERNAL_ROTATION -> R.string.mobility_test_hip_external_rotation_guide
        MobilityTest.ANKLE_PLANTARFLEXION -> R.string.mobility_test_ankle_plantarflexion_guide
        MobilityTest.HIP_ABDUCTION -> R.string.mobility_test_hip_abduction_guide
        MobilityTest.SHOULDER_EXTERNAL_ROTATION -> R.string.mobility_test_shoulder_external_rotation_guide
        MobilityTest.SHOULDER_INTERNAL_ROTATION -> R.string.mobility_test_shoulder_internal_rotation_guide
        MobilityTest.MODIFIED_THOMAS -> R.string.mobility_test_modified_thomas_guide
        MobilityTest.ELY_TEST -> R.string.mobility_test_ely_guide
    },
)

internal fun mobilityEquipmentRes(test: MobilityTest): Int =
    if (test == MobilityTest.ANKLE_LUNGE) {
        R.string.mobility_equipment_tape
    } else {
        R.string.mobility_equipment_goniometer
    }

@Composable
internal fun mobilityEquipmentLabel(test: MobilityTest): String = stringResource(mobilityEquipmentRes(test))

internal fun mobilityUnitRes(test: MobilityTest): Int =
    if (test == MobilityTest.ANKLE_LUNGE) R.string.mobility_unit_cm else R.string.mobility_unit_degrees

@Composable
internal fun mobilityUnitLabel(test: MobilityTest): String = stringResource(mobilityUnitRes(test))

private val mobilityDateFormatterCache = ConcurrentHashMap<Pair<Locale, ZoneId>, DateTimeFormatter>()

/** Fecha local del instante guardado; una fecha ilegible se declara en vez de inventarse. */
internal fun formatMobilityDate(
    createdAt: Long,
    locale: Locale,
    zone: ZoneId = ZoneId.systemDefault(),
): String = runCatching {
    val formatter = mobilityDateFormatterCache.getOrPut(locale to zone) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(locale)
            .withZone(zone)
    }
    formatter.format(Instant.ofEpochMilli(createdAt))
}.getOrNull().orEmpty()

@Composable
internal fun mobilityDateLabel(createdAt: Long, locale: Locale): String {
    val formatted = formatMobilityDate(createdAt, locale)
    return if (formatted.isBlank()) stringResource(R.string.mobility_date_unknown) else formatted
}
