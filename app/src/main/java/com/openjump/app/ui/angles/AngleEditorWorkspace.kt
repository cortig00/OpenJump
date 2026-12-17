package com.openjump.app.ui.angles

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import com.openjump.app.R
import com.openjump.app.angles.Angle
import com.openjump.app.angles.AngleAutoAxis
import com.openjump.app.angles.AngleClinicalMath
import com.openjump.app.angles.AngleClinicalQualifier
import com.openjump.app.angles.AngleClinicalReading
import com.openjump.app.angles.AngleDiscardConfirmation
import com.openjump.app.angles.AngleEditorState
import com.openjump.app.angles.AngleFrameConfirmation
import com.openjump.app.angles.AngleFrameId
import com.openjump.app.angles.AngleId
import com.openjump.app.angles.AngleMarker
import com.openjump.app.angles.AngleMeasurement
import com.openjump.app.angles.AnglePoint
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.Formatting
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.mobility.formatMobilityValue
import com.openjump.app.ui.mobility.mobilityTestNameRes
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.selector.AnalysisVideoSurface
import com.openjump.app.ui.selector.CropAlignment
import com.openjump.app.ui.selector.CropViewportState
import com.openjump.app.ui.selector.FloatingVideoTransportOverlay
import com.openjump.app.ui.selector.ImmersiveBackButton
import com.openjump.app.ui.selector.MIN_CROP_ZOOM
import com.openjump.app.ui.selector.SportsTimeline
import com.openjump.app.ui.selector.TimelineMarker
import com.openjump.app.ui.selector.ViewportSize
import com.openjump.app.ui.selector.VideoCoordinateMapper
import com.openjump.app.ui.selector.VideoScaleMode
import com.openjump.app.ui.selector.ViewerTransportMode
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import java.text.NumberFormat

internal const val ANGLE_WORKSPACE_TAG = "angle-workspace"
internal const val ANGLE_WORKSPACE_VIDEO_TAG = "angle-workspace-video"
internal const val ANGLE_WORKSPACE_VIDEO_TILE_TAG = "angle-workspace-video-tile"
internal const val ANGLE_WORKSPACE_CAPTURE_TAG = "angle-workspace-capture"
internal const val ANGLE_WORKSPACE_SAVE_TAG = "angle-workspace-save"
internal const val ANGLE_WORKSPACE_ADD_ANGLE_TAG = "angle-workspace-add-angle"
internal const val ANGLE_WORKSPACE_TIMELINE_TAG = "angle-workspace-timeline"
internal const val ANGLE_WORKSPACE_REMOVE_FRAME_TAG = "angle-workspace-remove-frame"
internal const val ANGLE_WORKSPACE_REMOVE_CONFIRM_TAG = "angle-workspace-remove-confirm"
internal const val ANGLE_WORKSPACE_REMOVE_CANCEL_TAG = "angle-workspace-remove-cancel"
internal const val ANGLE_WORKSPACE_GUIDANCE_TAG = "angle-workspace-guidance"
internal const val ANGLE_WORKSPACE_PRECISION_TAG = "angle-workspace-precision"
internal const val ANGLE_WORKSPACE_FULLSCREEN_TAG = "angle-workspace-fullscreen"
internal const val ANGLE_WORKSPACE_EXIT_FULLSCREEN_TAG = "angle-workspace-exit-fullscreen"
internal const val ANGLE_WORKSPACE_OVERFLOW_TAG = "angle-workspace-overflow"
internal const val ANGLE_WORKSPACE_REMOVE_MENU_TAG = "angle-workspace-remove-menu"
internal const val ANGLE_WORKSPACE_SOURCE_ZOOM_IN_TAG = "angle-workspace-source-zoom-in"
internal const val ANGLE_WORKSPACE_SOURCE_ZOOM_OUT_TAG = "angle-workspace-source-zoom-out"
internal const val ANGLE_WORKSPACE_SOURCE_ZOOM_RESET_TAG = "angle-workspace-source-zoom-reset"

/**
 * Workspace vídeo-primero del editor de ángulos (rama nueva del gate V2, análisis **nuevo**).
 *
 * Funcionalidad de este slice: el vídeo grande con su transporte y su timeline de PTS reales, la
 * preparación perezosa una sola vez de la copia sellada, la captura del fotograma pausado mediante
 * el ViewModel, el lienzo congelado con la guía A/B/C, un único guardado para todos los fotogramas y
 * la guarda de cierre compartida con el editor legacy.
 *
 * El transporte y el timeline viven **solo** dentro del vídeo en directo: una foto congelada no
 * reproduce, no avanza ni busca. La fase del lienzo se deriva del editor canónico con
 * [angleWorkspaceInteractionMode] y el callback del toque la vuelve a evaluar con el estado que el
 * ViewModel tiene en ese instante, de modo que el cuarto toque de una terna nunca coloca otro A.
 *
 * Incluye ya el **inspector de alta precisión** ([AngleWorkspaceInspector]): el botón «Precisión»
 * de la foto congelada y la acción personalizada del Canvas abren el MISMO panel modal, sin panel
 * permanente que le quite sitio al vídeo.
 *
 * Deliberadamente **no** incluye lo que queda para S4: miniaturas con encuadre/crop/pinch, zoom,
 * vista apaisada ni orientación. Tampoco crea player, indexador ni almacén: todo el estado y todos
 * los guards son los del [AngleEditorViewModel] existente. La selección de fotograma es la de la
 * sesión ([AngleMultiFrameSessionState.activeFrameId]); esta pantalla no mantiene una segunda
 * autoridad local de vídeo/fotograma.
 *
 * @param onCloseRequest salida ya guardada por la política de cierre del llamante (diálogo incluido).
 *   El workspace solo la invoca cuando no hay un guardado en vuelo.
 * @param windowHost puerto de ventana inyectable. En producción se resuelve el de la Activity real;
 *   los tests de layout pasan un fake explícito (ComponentActivity no tiene `configChanges`).
 */
@Composable
internal fun AngleEditorWorkspace(
    viewModel: AngleEditorViewModel,
    onCloseRequest: () -> Unit,
    modifier: Modifier = Modifier,
    windowHost: AngleWorkspaceWindowHost? = null,
    /** Guía de colocación activa (solo texto de orientación). No participa en la colocación. */
    placementTemplate: AnglePlacementTemplate = AnglePlacementTemplate.DEFAULT,
    onPlacementTemplateChange: (AnglePlacementTemplate) -> Unit = {},
    mobilityContext: MobilityTest? = null,
    onConfirmMobilitySave: ((leftDegrees: Double?, rightDegrees: Double?) -> Unit)? = null,
) {
    val videoState by viewModel.videoState.collectAsStateWithLifecycle()
    val multiFrame by viewModel.multiFrameState.collectAsStateWithLifecycle()
    val saveState by viewModel.multiFrameSaveState.collectAsStateWithLifecycle()
    val timelineMapper by viewModel.timelineMapper.collectAsStateWithLifecycle()
    val displayState by viewModel.displayState.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()
    val videoGeometry by viewModel.videoGeometry.collectAsStateWithLifecycle()
    val videoFrameIndex by viewModel.videoFrameIndex.collectAsStateWithLifecycle()
    val videoUri by viewModel.videoUri.collectAsStateWithLifecycle()

    val videoReady = videoState is AngleVideoState.Ready
    val saving = saveState is AngleMultiFrameSaveState.Saving
    // Preparación perezosa UNA vez al quedar el vídeo listo. Un fallo se queda visible con su
    // reintento explícito: nunca se reintenta en bucle ni se captura nada por detrás.
    var prepareRequested by remember(viewModel) { mutableStateOf(false) }
    LaunchedEffect(videoReady) {
        if (videoReady && !prepareRequested) {
            prepareRequested = true
            viewModel.openMultiFrameSession()
        }
    }
    // Única guarda de atrás de esta rama: se instala al final del estado local (abajo), con la
    // precedencia guardado > modal > fullscreen > salida del llamante.

    val session = (multiFrame as? AngleMultiFrameState.Ready)?.state
    val activeFrameId = session?.activeFrameId
    val active = activeFrameId?.let { session.frame(it) }
    val editorState: AngleEditorState? = active?.editor
    // Confirmación REAL del frame base dibujado (ancla+generación, en pausa) que valida el preview
    // local del arrastre; nunca se inventa un frame ni un ancla distinta.
    val frameConfirmation = remember(active?.anchor, session?.generation) {
        val anchor = active?.anchor ?: return@remember null
        val generation = session.generation
        AngleFrameConfirmation(frame = anchor, generation = generation, paused = true)
    }
    val draftPoints = editorState?.draft?.points.orEmpty()
    var notice by remember(viewModel) { mutableStateOf<AngleMultiFrameNotice?>(null) }
    // Intención explícita de «Otro ángulo». La fase de dibujo se deriva de ella y del editor real;
    // no es un modo recordado que pueda quedarse en PLACEMENT tras completar una terna.
    var addingAngle by remember(activeFrameId) { mutableStateOf(false) }
    // Última instantánea que una operación aceptada devolvió. El puente del ViewModel publica en un
    // colector: si un toque llega antes de esa réplica, esta instantánea es más reciente y evita
    // que el cuarto toque se evalúe contra una terna aún incompleta.
    var lastAppliedSession by remember(activeFrameId) {
        mutableStateOf<AngleMultiFrameSessionState?>(null)
    }
    // Fotograma cuya eliminación se ha pedido: la confirmación se resuelve en un diálogo real y,
    // si se cancela, no se toca la sesión (cero cambios).
    var removeRequested by remember(activeFrameId) { mutableStateOf<AngleFrameId?>(null) }
    // Inspector de alta precisión: panel modal con cursor accesible y la lista real de ángulos.
    // Vive en composición, no en el ViewModel: no es un segundo estado del editor.
    var inspectorVisible by remember(activeFrameId) { mutableStateOf(false) }
    // Fullscreen local del workspace: oculta chrome, NO cambia instante/puntos/guardado. Al salir
    // (botón ≥48dp o Atrás) se vuelve al workspace normal sin pérdida.
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var overflowOpen by remember(activeFrameId) { mutableStateOf(false) }
    var comparisonOpen by remember(activeFrameId) { mutableStateOf(false) }
    val guideMobilityTest = mobilityContext ?: mobilityTestForAnglePlacementTemplate(placementTemplate)
    var landmarkPipEnabled by rememberSaveable { mutableStateOf(true) }
    var landmarkGuideSheetOpen by rememberSaveable { mutableStateOf(false) }
    val activeGuideMarker = activeGuideMarkerForPlacement(placementTemplate, draftPoints.size)
    var chipMenuAngleId by remember(activeFrameId) { mutableStateOf<AngleId?>(null) }
    var quickRenameAngle by remember(activeFrameId) { mutableStateOf<Angle?>(null) }
    var quickColorAngle by remember(activeFrameId) { mutableStateOf<Angle?>(null) }
    var quickDeleteAngle by remember(activeFrameId) { mutableStateOf<Angle?>(null) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    // Ocupación de gestos del workspace: preview de edición sin confirmar y latch multitáctil de
    // encuadre. Inhibe OTRAS acciones (guardar, medir, seleccionar fotograma, abrir inspector),
    // nunca el canvas/arena que crean ese estado ni sus propios callbacks de movimiento.
    var overlayPreviewActive by remember(activeFrameId) { mutableStateOf(false) }
    var viewportGestureActive by remember(activeFrameId) { mutableStateOf(false) }
    // Getter de estado VIVO: las lambdas (Save/Medir/seleccionar/abrir inspector) se recomponen
    // antes que este ámbito, así que un `val` capturado se queda obsoleto hasta la recomposición y
    // dejaba ejecutar acciones con un preview pendiente. La función lee los dos `MutableState` en el
    // instante del callback; `enabled` puede seguir usando el valor de composición.
    fun workspaceGestureBusyNow(): Boolean = overlayPreviewActive || viewportGestureActive
    val workspaceGestureBusy = workspaceGestureBusyNow()
    // Encuadre real hoisted FUERA de las ramas responsive: fuente (vídeo) y por FrameId (fotos).
    // Cambiar de miniatura no pierde el encuadre de las demás; la captura nueva copia el de la
    // fuente y FrameAlreadyTracked nunca lo sobrescribe.
    //
    // Clave del encuadre de la FUENTE: la instancia del ViewModel, que atiende exactamente un vídeo
    // (una segunda apertura con otro uri responde AlreadyOpen). NO se usa el `sourceIdentity` de la
    // sesión: la sesión nace después (Opening→Ready) y ese cambio borraba el zoom que el usuario
    // acababa de hacer durante «Preparando» sobre el MISMO vídeo.
    var sourceCrop by remember(viewModel) {
        mutableStateOf(angleWorkspaceResetCrop)
    }
    // Encuadre por fotograma: clave la ÉPOCA real de la sesión (fuente + generación), no solo el id.
    // Dos renders distintos pueden reutilizar el mismo id y no deben compartir encuadre.
    var cropsByFrame by remember(session?.sourceIdentity, session?.generation) {
        mutableStateOf(emptyMap<AngleFrameId, CropViewportState>())
    }
    val crops = AngleWorkspaceCrops(sourceCrop, cropsByFrame)
    val activeCrop = crops.forFrame(activeFrameId)
    fun updateCrop(next: CropViewportState) {
        if (activeFrameId == null) {
            sourceCrop = next
        } else {
            cropsByFrame = cropsByFrame + (activeFrameId to next)
        }
    }
    // Única guarda de atrás de esta rama. Precedencia real S4a: guardado en vuelo > diálogo/modal >
    // fullscreen > salida del llamante (que conserva su diálogo de descarte y las recomprobaciones
    // frescas). No se instala un segundo BackHandler en ninguna rama.
    BackHandler {
        when {
            saving -> Unit
            quickDeleteAngle != null -> quickDeleteAngle = null
            quickColorAngle != null -> quickColorAngle = null
            quickRenameAngle != null -> quickRenameAngle = null
            removeRequested != null -> removeRequested = null
            landmarkGuideSheetOpen -> landmarkGuideSheetOpen = false
            inspectorVisible -> inspectorVisible = false
            fullscreen -> fullscreen = false
            else -> onCloseRequest()
        }
    }
    // Época del fotograma DIBUJADO en la etapa: id + fuente + generación del render que lo
    // contiene. Dos sesiones pueden reutilizar el mismo id, así que las claves del lease incluyen
    // la época: al cambiar, el estado arranca vacío (no se dibuja el lease anterior) y el efecto
    // readquiere. `version`/`leaseCount` no sirven de clave: no identifican píxeles.
    val stageSourceIdentity = session?.sourceIdentity
    val stageGeneration = session?.generation
    var lease by remember(activeFrameId, stageSourceIdentity, stageGeneration) {
        mutableStateOf<AngleMultiFrameBitmapLease?>(null)
    }
    val activeCanEdit = active?.canEdit == true
    DisposableEffect(activeFrameId, activeCanEdit, stageSourceIdentity, stageGeneration) {
        // La instancia EXACTA adquirida por este efecto es la que se cierra en su onDispose; la
        // variable de estado solo se usa para pintar y nunca decide qué lease se libera.
        var acquired: AngleMultiFrameBitmapLease? = null
        if (activeFrameId != null && activeCanEdit) {
            when (val result = viewModel.acquireMultiFrameBitmap(activeFrameId)) {
                is AngleMultiFrameBitmapResult.Granted -> {
                    acquired = result.lease
                    lease = result.lease
                }

                is AngleMultiFrameBitmapResult.Rejected -> {
                    lease = null
                    notice = angleMultiFrameNotice(result.rejection)
                }
            }
        } else {
            // Sin fotograma editable no se conserva ningún bitmap retenido (no se copia nada).
            lease = null
        }
        onDispose {
            if (lease === acquired) lease = null
            acquired?.close()
        }
    }
    val openLease = lease?.takeIf { it.isOpen }
    val imageGeometry = openLease?.imageGeometry
    val mapper = remember(imageGeometry, viewport, activeCrop) {
        angleWorkspaceMapper(imageGeometry, viewport.width, viewport.height, activeCrop)
    }
    // Mapper de la fuente EN DIRECTO: mismo encuadre/escala que el resto, sin player ni índice
    // nuevos. Sin zoom aplicado es exactamente FIT 1x.
    val sourceMapper = remember(videoGeometry, viewport, sourceCrop) {
        angleWorkspaceMapper(videoGeometry, viewport.width, viewport.height, sourceCrop)
    }
    // Plataforma real por defecto; fake explícito solo en tests de layout (sin fingir rotación).
    val context = LocalContext.current
    // Geometría de la MEDIA (ya postrotación), no de la ventana: foto congelada si hay fotograma
    // activo, vídeo en directo si no. Es la que decide si el fullscreen debe pedir landscape.
    // Durante lease pendiente/no disponible se conserva la geometría verificada de LA MISMA fuente
    // (vídeo que el VM abrió una única vez): evita que el fullscreen caiga a FOLLOW_USER en
    // horizontal y rebote a LANDSCAPE al llegar el lease. Nunca se arrastra geometría vieja de
    // otra época/fuente.
    val presentationGeometry = if (activeFrameId == null) videoGeometry else imageGeometry
        ?: videoGeometry
    val resolvedWindowHost = remember(context, windowHost) {
        windowHost ?: angleWorkspaceWindowHost(context)
    }
    val windowLease = remember(resolvedWindowHost) {
        resolvedWindowHost?.let { AngleWorkspacePresentationLease(it) }
    }
    // Adquirir SOLO en RESUMED (no por entrar en composición durante una transición) y respetar
    // la orientación del usuario; fullscreen con media horizontal pide USER_LANDSCAPE explícito.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        windowLease?.onResumed(fullscreen, presentationGeometry)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        windowLease?.onPaused()
    }
    LaunchedEffect(windowLease, fullscreen, presentationGeometry) {
        windowLease?.update(fullscreen, presentationGeometry)
    }
    DisposableEffect(windowLease) {
        onDispose { windowLease?.dispose() }
    }

    /** Instantánea más reciente entre la que publicó el puente y la que devolvió la última acción. */
    fun freshestSession(): AngleMultiFrameSessionState? = freshestMultiFrameSession(
        published = viewModel.multiFrameState.value,
        applied = lastAppliedSession,
    )

    fun applied(result: AngleMultiFrameResult, frameId: AngleFrameId?): Boolean = when (result) {
        is AngleMultiFrameResult.Applied -> {
            notice = null
            lastAppliedSession = result.state
            // Fase reevaluada con el estado canónico recién aplicado: terna completa ⇒ EDIT (y se
            // retira la intención de añadir); A/B pendientes ⇒ sigue PLACEMENT y no se descarta nada.
            val fresh = frameId?.let { result.state.frame(it)?.editor }
            if (angleWorkspaceInteractionMode(fresh, addingAngle = false) == AngleOverlayMode.EDIT) {
                addingAngle = false
            }
            true
        }

        is AngleMultiFrameResult.Rejected -> {
            notice = angleMultiFrameNotice(result.rejection)
            false
        }
    }

    fun report(result: AngleMultiFrameResult) {
        when (result) {
            is AngleMultiFrameResult.Applied -> notice = null
            is AngleMultiFrameResult.Rejected -> notice = angleMultiFrameNotice(result.rejection)
        }
    }

    var showMobilityAssignSheet by remember { mutableStateOf(false) }

    /**
     * Captura del fotograma pausado, compartida por el botón del workspace y el overlay fullscreen.
     * Al aplicar una captura NUEVA copia el encuadre normalizado de la fuente; si el fotograma ya
     * existía (FrameAlreadyTracked) solo se selecciona y NUNCA se sobrescribe su encuadre.
     */
    fun requestSave() {
        if (saving || workspaceGestureBusyNow()) return
        val supportsBilateralSync = mobilityContext?.isAngular == true
        val measured = if (supportsBilateralSync && onConfirmMobilitySave != null) {
            extractMobilityVideoAngles(viewModel.multiFrameState.value, mobilityContext)
        } else {
            emptyList()
        }
        if (supportsBilateralSync && onConfirmMobilitySave != null && measured.isNotEmpty()) {
            showMobilityAssignSheet = true
        } else {
            viewModel.saveMultiFrame()
        }
    }

    LaunchedEffect(placementTemplate) {
        viewModel.setActivePlacementSemantics(placementTemplate.readingFormula, placementTemplate.autoAxis)
    }

    fun placePointWithAutoAxis(target: AngleFrameId, point: AnglePoint): Boolean {
        val autoAxis = placementTemplate.autoAxis
        if (autoAxis == AngleAutoAxis.NONE) {
            return applied(viewModel.placeMultiFramePoint(target, point), target)
        }
        val freshItem = freshestSession()?.frame(target) ?: return false
        val draftPoints = freshItem.editor.draft.points
        val geom = imageGeometry ?: videoGeometry
        val width = (geom?.width ?: 1000).toDouble()
        val height = (geom?.height ?: 1000).toDouble()
        return when (draftPoints.size) {
            0 -> {
                val autoA = AngleClinicalMath.computeAutoAxisPoint(autoAxis, point, null, width, height)
                    ?: return applied(viewModel.placeMultiFramePoint(target, point), target)
                if (!applied(viewModel.placeMultiFramePoint(target, autoA), target)) return false
                applied(viewModel.placeMultiFramePoint(target, point), target)
            }
            2 -> {
                val vertexB = draftPoints[1]
                if (AngleClinicalMath.isAlignedWithAutoAxis(draftPoints[0], vertexB, autoAxis)) {
                    val exactA = AngleClinicalMath.computeAutoAxisPoint(autoAxis, vertexB, point, width, height)
                    if (exactA != null) {
                        applied(viewModel.moveMultiFrameDraftMarker(target, AngleMarker.A, exactA), target)
                    }
                }
                applied(viewModel.placeMultiFramePoint(target, point), target)
            }
            else -> applied(viewModel.placeMultiFramePoint(target, point), target)
        }
    }

    fun moveMarkerWithAutoAxis(
        target: AngleFrameId,
        angleId: AngleId,
        marker: AngleMarker,
        point: AnglePoint,
    ): Boolean {
        val autoAxis = placementTemplate.autoAxis
        val oldAngle = if (autoAxis != AngleAutoAxis.NONE && (marker == AngleMarker.B || marker == AngleMarker.C)) {
            freshestSession()?.frame(target)?.editor?.angles?.firstOrNull { it.id == angleId }
        } else {
            null
        }
        val wasAligned = oldAngle != null &&
            AngleClinicalMath.isAlignedWithAutoAxis(oldAngle.markers.a, oldAngle.markers.b, autoAxis)
        val ok = applied(viewModel.moveMultiFrameMarker(target, angleId, marker, point), target)
        if (ok && wasAligned) {
            val updated = freshestSession()?.frame(target)?.editor?.angles?.firstOrNull { it.id == angleId }
            if (updated != null) {
                val geom = imageGeometry ?: videoGeometry
                val width = (geom?.width ?: 1000).toDouble()
                val height = (geom?.height ?: 1000).toDouble()
                val newA = AngleClinicalMath.computeAutoAxisPoint(
                    axis = autoAxis,
                    vertexB = updated.markers.b,
                    referenceC = updated.markers.c,
                    imageWidth = width,
                    imageHeight = height,
                )
                if (newA != null) {
                    applied(viewModel.moveMultiFrameMarker(target, angleId, AngleMarker.A, newA), target)
                }
            }
        }
        return ok
    }

    fun moveDraftMarkerWithAutoAxis(
        target: AngleFrameId,
        marker: AngleMarker,
        point: AnglePoint,
    ): Boolean {
        val autoAxis = placementTemplate.autoAxis
        val oldDraft = if (autoAxis != AngleAutoAxis.NONE && marker == AngleMarker.B) {
            freshestSession()?.frame(target)?.editor?.draft?.points.orEmpty()
        } else {
            emptyList()
        }
        val wasAligned = oldDraft.size >= 2 &&
            AngleClinicalMath.isAlignedWithAutoAxis(oldDraft[0], oldDraft[1], autoAxis)
        val ok = applied(viewModel.moveMultiFrameDraftMarker(target, marker, point), target)
        if (ok && wasAligned) {
            val geom = imageGeometry ?: videoGeometry
            val newA = AngleClinicalMath.computeAutoAxisPoint(
                axis = autoAxis,
                vertexB = point,
                referenceC = null,
                imageWidth = (geom?.width ?: 1000).toDouble(),
                imageHeight = (geom?.height ?: 1000).toDouble(),
            )
            if (newA != null) {
                applied(viewModel.moveMultiFrameDraftMarker(target, AngleMarker.A, newA), target)
            }
        }
        return ok
    }

    fun openPrecision() {
        if (!saving && !workspaceGestureBusyNow()) inspectorVisible = true
    }

    fun performCapture() {
        // La captura es SIEMPRE de la fuente en directo. Si entre el toque y el callback la sesión
        // fresca ya congeló un fotograma (activeFrameId != null), esta escena ya no es la fuente y
        // la captura se descarta en vez de capturar a ciegas.
        // Un preview/encuadre ajeno en curso también la bloquea (live): no se captura con geometría
        // provisional en pantalla. La propia arena/capa nunca llaman aquí, así que no se bloquean.
        if (workspaceGestureBusyNow()) return
        val published = viewModel.multiFrameState.value
        if (published is AngleMultiFrameState.Ready && published.state.activeFrameId != null) return
        notice = null
        when (val result = viewModel.captureMultiFrame()) {
            is AngleMultiFrameResult.Applied -> {
                notice = null
                val newFrameId = result.state.activeFrameId
                if (newFrameId != null) {
                    cropsByFrame = angleWorkspaceRegisterCapture(
                        crops = AngleWorkspaceCrops(sourceCrop, cropsByFrame),
                        frameId = newFrameId,
                        alreadyTracked = false,
                    ).byFrame
                }
            }

            is AngleMultiFrameResult.Rejected -> {
                val rejection = result.rejection
                if (rejection is AngleMultiFrameRejection.FrameAlreadyTracked) {
                    // Mismo fotograma ya congelado: se selecciona el EXISTENTE sin recapturar, sin
                    // tocar sus ángulos y sin sobrescribir su encuadre previo.
                    report(viewModel.selectMultiFrame(rejection.frameId))
                } else {
                    notice = angleMultiFrameNotice(rejection)
                }
            }
        }
    }

    val saveAvailability = angleMultiFrameSaveAvailability(
        // El llamante solo monta esta rama con el gate V2 inyectado activo; el ViewModel vuelve a
        // aplicar sus guards, así que este `true` no habilita ninguna escritura por sí mismo.
        gateEnabled = true,
        multiFrame = multiFrame,
        saveState = saveState,
    )
    val saveStatus = angleMultiFrameSaveStatusNotice(saveState)
    // Grados como el editor legacy: formato del locale actual de la app con UN decimal, nunca
    // `Double.toString` (17 dígitos) ni un Locale forzado.
    val locale = currentAppLocale()
    val numberFormat = remember(locale) {
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }
    }
    val degreesFormat = stringResource(R.string.angle_degrees_value)
    val formatDegrees: (Double) -> String = { degrees ->
        degreesFormat.format(numberFormat.format(degrees))
    }
    val formatAngleLabel: (Angle, Double) -> String = { angle, rawDegrees ->
        val formula = placementTemplate.readingFormula
        val reading = AngleClinicalMath.evaluate(angle.markers, rawDegrees, formula)
        formatClinicalDegrees(reading, formula, numberFormat, degreesFormat)
    }
    val timeline = timelineMapper
    val overlayMode = angleWorkspaceInteractionMode(editorState, addingAngle)
    var pendingCaptureAfterPause by remember(viewModel) { mutableStateOf(false) }
    val isScrubbing = displayState.mode == ViewerTransportMode.SCRUBBING
    LaunchedEffect(
        pendingCaptureAfterPause,
        displayState.canMark,
        isScrubbing,
        activeFrameId,
        saving,
    ) {
        if (activeFrameId != null || saving || isScrubbing) {
            pendingCaptureAfterPause = false
        } else if (pendingCaptureAfterPause && displayState.canMark) {
            pendingCaptureAfterPause = false
            performCapture()
        }
    }
    fun requestCapture() {
        if (workspaceGestureBusyNow()) return
        if (displayState.canMark) {
            pendingCaptureAfterPause = false
            performCapture()
        } else if (displayState.isPlaying) {
            pendingCaptureAfterPause = true
            viewModel.pausePlayback()
        }
    }
    val captureEnabled = videoReady && (displayState.canMark || displayState.isPlaying) &&
        session != null && session.capturingFrame == null && active?.isCapturing != true && !saving
    val captureHint = when {
        saving -> null
        !videoReady -> null
        !displayState.canMark && !displayState.isPlaying && !pendingCaptureAfterPause ->
            stringResource(R.string.angle_workspace_capture_hint)
        else -> null
    }
    // Estado honesto del vídeo: un fallo o un cierre no se quedan en «preparando» para siempre.
    val videoMessageRes: Int? = when (val current = videoState) {
        AngleVideoState.Idle, AngleVideoState.Opening -> R.string.angle_video_preparing
        AngleVideoState.AlreadyOpen -> R.string.angle_video_already_open
        AngleVideoState.Closed -> R.string.angle_video_closed
        is AngleVideoState.Unavailable -> when (current.reason) {
            AngleVideoUnavailableReason.URI_UNAVAILABLE -> R.string.angle_video_uri_unavailable
            AngleVideoUnavailableReason.INDEX_FAILED -> R.string.angle_video_index_failed
        }

        is AngleVideoState.Ready -> null
    }
    val videoFailed = videoState is AngleVideoState.Unavailable ||
        videoState is AngleVideoState.Closed || videoState is AngleVideoState.AlreadyOpen
    val frames = session?.frames.orEmpty()
    val framesExist = frames.isNotEmpty()
    val otherMeasuredFrames = frames.filter { !it.isActive && it.editor.angles.isNotEmpty() }
    val comparisonAngle = editorState?.angles?.firstOrNull { it.id == editorState.selectedAngleId }
        ?: editorState?.angles?.singleOrNull()
    val sessionCaptureFailure = active?.captureFailure
    val capturingFrame = session?.capturingFrame

    // Identidad del fotograma que esta composición está DIBUJANDO: id + fuente/generación de la
    // sesión + fotograma del lease abierto. Cualquier acción de geometría se valida contra ella.
    val renderedBinding = remember(
        activeFrameId,
        session?.sourceIdentity,
        session?.generation,
        openLease,
    ) {
        angleRenderedFrameBinding(
            activeFrameId = activeFrameId,
            sourceIdentity = session?.sourceIdentity,
            generation = session?.generation,
            leaseFrameId = openLease?.frameId,
            leaseOpen = openLease?.isOpen == true,
        )
    }

    /**
     * Fotograma al que se puede aplicar una acción de geometría AHORA mismo, o `null` para
     * ignorarla. El estado fresco se compara con el dibujado: si cambió el fotograma, la fuente o la
     * generación, nunca se redirige la acción a otro fotograma.
     *
     * El lease se **relee en el callback** (`isOpen`, `frameId`) en lugar de fiarse del `Boolean`
     * recordado en la composición: entre el toque y su callback el lease pudo cerrarse, y entonces el
     * mapper que produjo el punto ya no corresponde a ningún píxel vivo.
     */
    fun geometryTarget(): AngleFrameId? {
        val liveLease = lease?.takeIf { it.isOpen } ?: return null
        val drawn = angleRenderedFrameBinding(
            activeFrameId = activeFrameId,
            sourceIdentity = session?.sourceIdentity,
            generation = session?.generation,
            leaseFrameId = liveLease.frameId,
            leaseOpen = true,
        ) ?: return null
        if (drawn != renderedBinding) return null
        return angleFrameActionTarget(
            rendered = drawn,
            fresh = angleFreshFrameBinding(freshestSession(), drawn.frameId),
        )
    }

    val floatingTopStartActions: @Composable BoxScope.() -> Unit = {
        if (!fullscreen) {
            val fullscreenDesc = stringResource(R.string.angle_workspace_fullscreen)
            val landmarkGuideDesc = stringResource(R.string.angle_landmark_guide_expand)
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(Spacing.sm)
                    .zIndex(3f),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ImmersiveBackButton(
                    onClick = { if (!saving) onCloseRequest() },
                    contentDescriptionText = stringResource(R.string.angle_workspace_close),
                )
                Surface(
                    onClick = { fullscreen = true },
                    shape = CircleShape,
                    color = Color(0xFF141916).copy(alpha = 0.84f),
                    contentColor = Color.White,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = fullscreenDesc }
                        .testTag(ANGLE_WORKSPACE_FULLSCREEN_TAG),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_angle_expand),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (activeFrameId == null && guideMobilityTest != null) {
                    Surface(
                        onClick = { if (!saving && !workspaceGestureBusyNow()) landmarkGuideSheetOpen = true },
                        enabled = !saving && !workspaceGestureBusy,
                        shape = CircleShape,
                        color = Color(0xFF141916).copy(alpha = 0.84f),
                        contentColor = Color.White,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = landmarkGuideDesc }
                            .testTag("angle-live-landmark-guide"),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_info),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    Box(modifier = modifier.testTag(ANGLE_WORKSPACE_TAG)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (!fullscreen) Modifier.statusBarsPadding() else Modifier),
        ) {
            // Plan derivado de constraints REALES; en fullscreen la media ocupa todo el espacio.
            BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val plan = angleWorkspaceLayoutPlan(
                    widthDp = maxWidth.value.toInt(),
                    heightDp = maxHeight.value.toInt(),
                    framesExist = framesExist,
                    fullscreen = fullscreen,
                    fontScale = LocalDensity.current.fontScale,
                )
                val mediaStage: @Composable (Modifier) -> Unit = { stageModifier ->
            // --- vídeo protagonista con SU transporte y SU timeline en dock dedicado debajo -----
                if (activeFrameId == null) {
                    Column(
                        modifier = stageModifier.background(Color.Black),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clipToBounds()
                                .onSizeChanged { viewport = it }
                                .testTag(ANGLE_WORKSPACE_VIDEO_TAG),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                val videoSurface: @Composable () -> Unit = {
                                    AnalysisVideoSurface(
                                        player = player,
                                        coordinateMapper = sourceMapper,
                                        scaleMode = VideoScaleMode.FIT,
                                        onRefreshFrame = { viewModel.viewer.refreshCurrentFrame() },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                if (videoReady && !saving) {
                                    AngleWorkspaceFramingArena(
                                        mapperProvider = { sourceMapper },
                                        interactionKey = viewModel,
                                        enabled = true,
                                        allowSingleFingerPan = sourceCrop.zoom > MIN_CROP_ZOOM + 1e-3,
                                        onFramingGesture = { centroid, zoomChange, panDx, panDy ->
                                            sourceMapper?.let { current ->
                                                updateCrop(
                                                    current.stateAfterGesture(centroid, zoomChange, panDx, panDy),
                                                )
                                            }
                                        },
                                        onBusyChanged = { viewportGestureActive = it },
                                        content = { videoSurface() },
                                    )
                                } else {
                                    videoSurface()
                                }
                            }
                            if (!videoReady && !videoFailed) {
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .background(Color.Black.copy(alpha = 0.65f), ShapeTokens.medium)
                                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(28.dp),
                                        strokeWidth = 3.dp,
                                        color = Color.White,
                                    )
                                    Text(
                                        text = stringResource(R.string.angle_video_preparing),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White,
                                    )
                                }
                            }
                            val liveZoomActive = sourceCrop.zoom > MIN_CROP_ZOOM + 1e-3 ||
                                sourceCrop.alignment != CropAlignment.Centered
                            floatingTopStartActions()
                            if (fullscreen) {
                                if (liveZoomActive) {
                                    AngleCompactZoomResetPill(
                                        zoom = sourceCrop.zoom,
                                        onReset = { updateCrop(angleWorkspaceResetCrop) },
                                        enabled = !saving,
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .padding(Spacing.sm),
                                    )
                                }
                            } else if (liveZoomActive) {
                                AngleCompactZoomResetPill(
                                    zoom = sourceCrop.zoom,
                                    onReset = { updateCrop(angleWorkspaceResetCrop) },
                                    enabled = !saving,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(Spacing.sm)
                                        .zIndex(3f),
                                )
                            }
                        }
                        // Dedicated dark dock below the video so athletes' feet/ankles stay 100% unobstructed.
                        val markerAccent = MaterialTheme.colorScheme.primary
                        val capturedMarkers = remember(frames, markerAccent) {
                            frames.mapIndexed { idx, frame ->
                                TimelineMarker(
                                    ptsUs = frame.anchor.sourcePtsUs,
                                    label = "#${idx + 1}",
                                    color = if (frame.hasCompleteMeasurement) markerAccent else Color.White,
                                )
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (fullscreen) Modifier.navigationBarsPadding() else Modifier)
                                .background(Color(0xFF101311))
                                .padding(top = Spacing.xs, bottom = Spacing.xs),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            FloatingVideoTransportOverlay(
                                isPlaying = displayState.isPlaying,
                                enabled = videoReady && !saving,
                                onPreviousFrame = {
                                    pendingCaptureAfterPause = false
                                    viewModel.stepFrames(-1)
                                },
                                onTogglePlayback = {
                                    pendingCaptureAfterPause = false
                                    viewModel.togglePlayback()
                                },
                                onNextFrame = {
                                    pendingCaptureAfterPause = false
                                    viewModel.stepFrames(1)
                                },
                                fps = videoFrameIndex?.detectedFps?.takeIf { it > 0 }?.toDouble(),
                                onStepFrames = { delta ->
                                    pendingCaptureAfterPause = false
                                    viewModel.stepFrames(delta)
                                },
                                jumpPrecision = true,
                            )
                            if (timeline != null) {
                                SportsTimeline(
                                    mapper = timeline,
                                    selectedIndex = displayState.renderedIndex
                                        ?: displayState.requestedIndex,
                                    enabled = videoReady && !saving,
                                    markers = capturedMarkers,
                                    onPreviewFrame = {},
                                    onScrubStart = {
                                        pendingCaptureAfterPause = false
                                        viewModel.beginScrubbing()
                                    },
                                    onScrubToFrame = { index -> viewModel.scrubToFrame(index) },
                                    onScrubEnd = { viewModel.endScrubbing() },
                                    selectedTimeLabel = displayState.renderedPtsUs
                                        ?.let { Formatting.usToClockMs(it) } ?: "--",
                                    showDragTooltip = true,
                                    darkSurface = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Spacing.screenHorizontal)
                                        .testTag(ANGLE_WORKSPACE_TIMELINE_TAG),
                                )
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = stageModifier
                            .background(Color.Black)
                            .clipToBounds()
                            .onSizeChanged { viewport = it }
                            .testTag(ANGLE_WORKSPACE_VIDEO_TAG),
                        contentAlignment = Alignment.Center,
                    ) {
                    // La foto congelada + su capa de edición viven DENTRO de la arena: el detector
                    // de dos dedos es el padre (pase Initial) y el overlay recibe los toques de un
                    // dedo en Main. Los botones/HUD siguen siendo hermanos fuera.
                    val frozenCanvas: @Composable () -> Unit = {
                    AngleFrozenCanvas(
                        lease = openLease,
                        frameIndex = active?.anchor?.frameIndex,
                        placeholder = when {
                            active == null -> AngleFrozenCanvasPlaceholder.NoActiveFrame
                            openLease != null -> AngleFrozenCanvasPlaceholder.None
                            active.isCapturing -> AngleFrozenCanvasPlaceholder.Capturing
                            else -> AngleFrozenCanvasPlaceholder.ImagePending
                        },
                        editor = editorState,
                        mapper = mapper,
                        mode = overlayMode,
                        enabled = activeCanEdit && !saving,
                        showsGeometry = editorState != null &&
                            (editorState.anchor == null ||
                                editorState.showsGeometryAt(active.anchor)),
                        accessibilityDescription = editorState?.let {
                            angleOverlayDescription(
                                editor = it,
                                selectedAngle = it.selectedAngleId?.let { id ->
                                    it.angles.firstOrNull { angle -> angle.id == id }
                                },
                                formatDegrees = formatDegrees,
                                formatAngleLabel = formatAngleLabel,
                            )
                        },
                        formatDegrees = formatDegrees,
                        // Acción personalizada del Canvas: abre EXACTAMENTE el mismo inspector que
                        // el botón «Precisión», sin depender de encontrar el botón.
                        accessibleControlsLabel = stringResource(R.string.angle_workspace_precision),
                        onAccessibleControlsRequested = {
                            if (!saving && !workspaceGestureBusyNow()) inspectorVisible = true
                        },
                        framingDescription = stringResource(R.string.angle_framing_hint),
                        onFramingGesture = { _, _, _, _ -> },
                        onSelectAngle = { angleId ->
                            geometryTarget()?.let {
                                val result = viewModel.selectMultiFrameAngle(it, angleId)
                                // Selección Applied limpia SOLO la intención de «Otro ángulo»;
                                // el borrador A/B se conserva para poder volver a él.
                                if (result is AngleMultiFrameResult.Applied) addingAngle = false
                                report(result)
                            }
                        },
                        onPlacePoint = { point: AnglePoint ->
                            // El punto viene calculado con el mapper del fotograma DIBUJADO: solo se
                            // aplica si el binding sigue siendo el mismo y el editor fresco aún
                            // acepta colocación. Nunca se redirige a otro fotograma.
                            val target = geometryTarget()
                            val freshItem = target?.let { freshestSession()?.frame(it) }
                            if (target != null && freshItem != null && !saving &&
                                angleWorkspaceAcceptsPlacement(freshItem.editor, addingAngle)
                            ) {
                                placePointWithAutoAxis(target, point)
                            }
                        },
                        onMoveMarker = { angleId, marker: AngleMarker, point ->
                            geometryTarget()?.let {
                                moveMarkerWithAutoAxis(it, angleId, marker, point)
                            }
                        },
                        onMoveDraftMarker = { marker, point ->
                            geometryTarget()?.let {
                                moveDraftMarkerWithAutoAxis(it, marker, point)
                            }
                        },
                        // Identidad del gesto y transacción local: la capa pública no conoce el
                        // binding interno, solo esta clave estable (fuente+generación+frame).
                        interactionKey = renderedBinding,
                        deferredGestureCommit = activeCanEdit && !saving,
                        previewConfirmation = frameConfirmation,
                        onPreviewActiveChanged = { overlayPreviewActive = it },
                        // Solo el workspace opta al latch multitáctil de colocación: un pinch en la
                        // foto nunca deja un punto A/B/C extra. El visor legacy mantiene su API.
                        abortPlacementOnMultitouch = true,
                        formatAngleLabel = formatAngleLabel,
                        readingFormula = placementTemplate.readingFormula,
                        autoAxis = placementTemplate.autoAxis,
                    )
                    }
                    if (activeCanEdit && !saving) {
                        // Arena CONTENEDORA del contenido: la foto+overlay son sus hijos reales y
                        // los HUD/botones del workspace quedan hermanos fuera de este Box.
                        AngleWorkspaceFramingArena(
                            mapperProvider = { mapper },
                            interactionKey = renderedBinding,
                            enabled = true,
                            onFramingGesture = { centroid, zoomChange, panDx, panDy ->
                                mapper?.let { current ->
                                    updateCrop(
                                        current.stateAfterGesture(centroid, zoomChange, panDx, panDy),
                                    )
                                }
                            },
                            onBusyChanged = { viewportGestureActive = it },
                            content = { frozenCanvas() },
                        )
                    } else {
                        frozenCanvas()
                    }
                    floatingTopStartActions()
                    val activeZoomActive = activeCrop.zoom > MIN_CROP_ZOOM + 1e-3 ||
                        activeCrop.alignment != CropAlignment.Centered
                    if (activeCanEdit && openLease != null && activeZoomActive) {
                        AngleCompactZoomResetPill(
                            zoom = activeCrop.zoom,
                            onReset = { updateCrop(angleWorkspaceResetCrop) },
                            enabled = !saving,
                            modifier = Modifier
                                .align(if (fullscreen) Alignment.CenterEnd else Alignment.TopEnd)
                                .padding(Spacing.sm)
                                .zIndex(3f),
                        )
                    }
                    if (guideMobilityTest != null &&
                        activeCanEdit &&
                        openLease != null &&
                        overlayMode == AngleOverlayMode.PLACEMENT &&
                        landmarkPipEnabled
                    ) {
                        val viewportWidthDp = with(LocalDensity.current) { viewport.width.toDp() }
                        val pipWidth = if (viewportWidthDp > 0.dp && viewportWidthDp < 360.dp) 132.dp else 152.dp
                        AngleLandmarkGuidePip(
                            test = guideMobilityTest,
                            template = placementTemplate,
                            activeMarker = activeGuideMarker,
                            onExpand = { if (!saving && !workspaceGestureBusyNow()) landmarkGuideSheetOpen = true },
                            onCollapse = { landmarkPipEnabled = false },
                            width = pipWidth,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .then(if (fullscreen) Modifier.navigationBarsPadding() else Modifier)
                                .padding(
                                    start = Spacing.sm,
                                    bottom = if (fullscreen) 76.dp else Spacing.sm,
                                )
                                .zIndex(3f),
                        )
                    }
                }
                    }
                }
                // La tira solo aparece cuando YA existe un fotograma: la primera visita no gasta
                // altura en una tira de solo Vídeo. En fullscreen no se muestra.
                val filmstripStage: @Composable () -> Unit = {
                    if (plan.showFilmstrip) {
            // --- tira de fotogramas: baldosa de vídeo + miniaturas con píxeles reales -----------
            AngleFrameFilmstrip(
                viewModel = viewModel,
                session = session,
                activeFrameId = activeFrameId,
                enabled = !saving && !workspaceGestureBusy,
                angleSummary = { frame ->
                    frame.editor.angles.firstOrNull()?.let { angle ->
                        (angle.measurement as? AngleMeasurement.Measured)?.degrees?.let { deg ->
                            formatAngleLabel(angle, deg)
                        }
                    }
                },
                onSelectVideo = {
                    if (!saving && !workspaceGestureBusyNow()) {
                        viewModel.pausePlayback()
                        report(viewModel.clearMultiFrameSelection())
                    }
                },
                onSelectFrame = { frameId ->
                    if (!saving && !workspaceGestureBusyNow()) {
                        // Pausa por el puerto existente antes de mostrar la foto y sin borrar nada.
                        viewModel.pausePlayback()
                        report(viewModel.selectMultiFrame(frameId))
                    }
                },
            )
                    }
                }
                // Controles: en apaisado van al panel lateral scrollable; en portrait, debajo.
                val controlsStage: @Composable (Modifier) -> Unit = { controlsModifier ->
                    Column(
                        modifier = controlsModifier,
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
            val frameAngles = editorState?.angles.orEmpty()
            // Guía de colocación A/B/C visible ARRIBA (junto a la foto), con deshacer del último
            // punto sin tener que abrir el inspector modal.
            if (activeFrameId != null && overlayMode == AngleOverlayMode.PLACEMENT) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = angleWorkspaceGuidanceText(placementTemplate, draftPoints.size),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = if (guideMobilityTest != null) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(ANGLE_WORKSPACE_GUIDANCE_TAG),
                    )
                    if (guideMobilityTest != null) {
                        if (!landmarkPipEnabled) {
                            TextButton(
                                onClick = { landmarkPipEnabled = true },
                                enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                                modifier = Modifier
                                    .heightIn(min = Spacing.xxxl)
                                    .testTag("angle-landmark-guide-toggle"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_info),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(R.string.angle_landmark_guide_show),
                                    modifier = Modifier.padding(start = 4.dp),
                                    maxLines = 1,
                                )
                            }
                        } else {
                            IconButton(
                                onClick = { if (!saving && !workspaceGestureBusyNow()) landmarkGuideSheetOpen = true },
                                enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                                modifier = Modifier
                                    .size(Spacing.xxxl)
                                    .testTag("angle-landmark-guide-toggle"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_info),
                                    contentDescription = stringResource(R.string.angle_landmark_guide_expand),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    if (draftPoints.isNotEmpty() || addingAngle) {
                        TextButton(
                            onClick = {
                                if (draftPoints.isEmpty()) {
                                    addingAngle = false
                                } else {
                                    geometryTarget()?.let { target ->
                                        val clearsEntireDraft = (placementTemplate.autoAxis != AngleAutoAxis.NONE && draftPoints.size <= 2) ||
                                            draftPoints.size == 1
                                        val result = if (clearsEntireDraft) {
                                            viewModel.cancelMultiFrameDraft(target)
                                        } else {
                                            viewModel.undoMultiFrameDraftPoint(target)
                                        }
                                        if (applied(result, target) && clearsEntireDraft && frameAngles.isNotEmpty()) {
                                            addingAngle = false
                                        }
                                    }
                                }
                            },
                            enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                            modifier = Modifier.heightIn(min = Spacing.xxxl),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_undo),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.selector_event_undo),
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    }
                }
            }
            if (overlayMode == AngleOverlayMode.PLACEMENT &&
                placementTemplate.autoAxis == AngleAutoAxis.NONE &&
                draftPoints.size == 2 &&
                mapper != null
            ) {
                AngleReferenceActions(
                    mapper = mapper,
                    points = draftPoints,
                    others = otherMeasuredFrames,
                    enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                ) { point ->
                    val target = geometryTarget()
                    val fresh = target?.let { freshestSession()?.frame(it) }
                    if (target != null && fresh != null && !saving && !workspaceGestureBusyNow() &&
                        fresh.editor.draft.points == draftPoints &&
                        angleWorkspaceAcceptsPlacement(fresh.editor, addingAngle)
                    ) {
                        applied(viewModel.placeMultiFramePoint(target, point), target)
                    }
                }
            }
            // Resultado prominente cuando hay un único ángulo medido, o tira de chips si hay varios.
            if (activeFrameId != null && frameAngles.isNotEmpty()) {
                if (frameAngles.size == 1) {
                    val angle = frameAngles.single()
                    val degrees = (angle.measurement as? AngleMeasurement.Measured)?.degrees
                    val formattedDegrees = degrees?.let { formatAngleLabel(angle, it) }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.screenHorizontal),
                    ) {
                        Surface(
                            onClick = { chipMenuAngleId = angle.id },
                            enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                            shape = ShapeTokens.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Spacing.md, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .background(
                                                Color(angle.colorArgb).copy(alpha = if (angle.visible) 1f else 0.35f),
                                                CircleShape,
                                            ),
                                    )
                                    if (formattedDegrees != null) {
                                        Text(
                                            text = formattedDegrees,
                                            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    Text(
                                        text = buildString {
                                            append(angle.name)
                                            if (!angle.visible) {
                                                append(" (")
                                                append(stringResource(R.string.angle_hidden))
                                                append(")")
                                            }
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        painter = painterResource(R.drawable.ic_more_vert),
                                        contentDescription = stringResource(R.string.angle_workspace_more_actions),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                if (mobilityContext != null) {
                                    val templateTitle = stringResource(
                                        anglePlacementTemplateForMobility(mobilityContext).titleRes,
                                    )
                                    val leftLabel = stringResource(R.string.mobility_field_left)
                                    val rightLabel = stringResource(R.string.mobility_field_right)
                                    val isLeft = hasSideHintToken(angle.name, LEFT_SIDE_HINTS) &&
                                        !hasSideHintToken(angle.name, RIGHT_SIDE_HINTS)
                                    val isRight = hasSideHintToken(angle.name, RIGHT_SIDE_HINTS) &&
                                        !hasSideHintToken(angle.name, LEFT_SIDE_HINTS)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                    ) {
                                        MobilityInlineSidePill(
                                            label = leftLabel,
                                            selected = isLeft,
                                            enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                geometryTarget()?.let { target ->
                                                    report(
                                                        viewModel.renameMultiFrameAngle(
                                                            target,
                                                            angle.id,
                                                            "$templateTitle · $leftLabel",
                                                        ),
                                                    )
                                                }
                                            },
                                        )
                                        MobilityInlineSidePill(
                                            label = rightLabel,
                                            selected = isRight,
                                            enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                geometryTarget()?.let { target ->
                                                    report(
                                                        viewModel.renameMultiFrameAngle(
                                                            target,
                                                            angle.id,
                                                            "$templateTitle · $rightLabel",
                                                        ),
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        AngleQuickActionsDropdownMenu(
                            angle = angle,
                            expanded = chipMenuAngleId == angle.id,
                            onDismissRequest = { chipMenuAngleId = null },
                            onRename = { quickRenameAngle = angle },
                            onColor = { quickColorAngle = angle },
                            onToggleVisible = {
                                geometryTarget()?.let { target ->
                                    report(viewModel.setMultiFrameAngleVisible(target, angle.id, !angle.visible))
                                }
                            },
                            onDelete = { quickDeleteAngle = angle },
                        )
                    }
                } else {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        items(frameAngles, key = { it.id.value }) { angle ->
                            val isSelected = angle.id == editorState?.selectedAngleId
                            val degrees = (angle.measurement as? AngleMeasurement.Measured)?.degrees
                            Box {
                                FilterChip(
                                    selected = isSelected,
                                    enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                                    onClick = {
                                        if (isSelected) {
                                            chipMenuAngleId = angle.id
                                        } else {
                                            geometryTarget()?.let { target ->
                                                val result = viewModel.selectMultiFrameAngle(target, angle.id)
                                                if (result is AngleMultiFrameResult.Applied) addingAngle = false
                                                report(result)
                                            }
                                        }
                                    },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .background(
                                                    Color(angle.colorArgb).copy(alpha = if (angle.visible) 1f else 0.35f),
                                                    CircleShape,
                                                ),
                                        )
                                    },
                                    trailingIcon = if (isSelected) {
                                        {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_more_vert),
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    } else null,
                                    label = {
                                        Text(
                                            text = buildString {
                                                append(angle.name)
                                                if (degrees != null) {
                                                    append(" · ")
                                                    append(formatAngleLabel(angle, degrees))
                                                }
                                                if (!angle.visible) {
                                                    append(" (")
                                                    append(stringResource(R.string.angle_hidden))
                                                    append(")")
                                                }
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                                AngleQuickActionsDropdownMenu(
                                    angle = angle,
                                    expanded = chipMenuAngleId == angle.id,
                                    onDismissRequest = { chipMenuAngleId = null },
                                    onRename = { quickRenameAngle = angle },
                                    onColor = { quickColorAngle = angle },
                                    onToggleVisible = {
                                        geometryTarget()?.let { target ->
                                            report(viewModel.setMultiFrameAngleVisible(target, angle.id, !angle.visible))
                                        }
                                    },
                                    onDelete = { quickDeleteAngle = angle },
                                )
                            }
                        }
                    }
                }
            }
            // --- acciones: footer único junto al pulgar -------------------------------------------
            val saveEnabled = saveAvailability == AngleMultiFrameSaveAvailability.Ready && !workspaceGestureBusy
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (activeFrameId != null) {
                    val moreActionsLabel = stringResource(R.string.angle_workspace_more_actions)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { requestSave() },
                            enabled = saveEnabled,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .testTag(ANGLE_WORKSPACE_SAVE_TAG),
                        ) {
                            if (saving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(Spacing.xs))
                            }
                            Text(
                                text = stringResource(
                                    if (saving) R.string.common_saving else R.string.angle_workspace_save,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (guideMobilityTest == null) {
                            FilterChip(
                                selected = addingAngle,
                                onClick = {
                                    if (!saving && !workspaceGestureBusyNow()) {
                                        addingAngle = !addingAngle
                                    }
                                },
                                enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(ANGLE_WORKSPACE_ADD_ANGLE_TAG),
                                label = {
                                    Text(
                                        stringResource(R.string.angle_workspace_add_angle),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { overflowOpen = true },
                                enabled = !saving && !workspaceGestureBusy,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag(ANGLE_WORKSPACE_OVERFLOW_TAG)
                                    .semantics {
                                        contentDescription = moreActionsLabel
                                    },
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_more_vert),
                                    contentDescription = null,
                                )
                            }
                            DropdownMenu(
                                expanded = overflowOpen,
                                onDismissRequest = { overflowOpen = false },
                            ) {
                                if (guideMobilityTest != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.angle_workspace_add_angle)) },
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_ruler),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        },
                                        onClick = {
                                            overflowOpen = false
                                            if (!saving && !workspaceGestureBusyNow()) {
                                                addingAngle = !addingAngle
                                            }
                                        },
                                        enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                                        modifier = Modifier.testTag(ANGLE_WORKSPACE_ADD_ANGLE_TAG),
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.angle_workspace_precision)) },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_edit),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    onClick = {
                                        overflowOpen = false
                                        openPrecision()
                                    },
                                    enabled = activeCanEdit && !saving && openLease != null && !workspaceGestureBusy,
                                    modifier = Modifier.testTag(ANGLE_WORKSPACE_PRECISION_TAG),
                                )
                                if (otherMeasuredFrames.isNotEmpty() && comparisonAngle != null) {
                                    DropdownMenuItem(
                                        modifier = Modifier.testTag("angle-compare-action"),
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_compare),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        },
                                        text = { Text(stringResource(R.string.angle_ref_compare)) },
                                        onClick = {
                                            overflowOpen = false
                                            comparisonOpen = true
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(R.string.angle_workspace_remove_frame),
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
                                        removeRequested = activeFrameId
                                        overflowOpen = false
                                    },
                                    enabled = !saving,
                                    modifier = Modifier.testTag(
                                        ANGLE_WORKSPACE_REMOVE_FRAME_TAG,
                                    ),
                                )
                            }
                            if (comparisonOpen && active != null && comparisonAngle != null) {
                                AngleComparisonDialog(
                                    frame = active,
                                    selected = comparisonAngle,
                                    others = otherMeasuredFrames,
                                    format = formatDegrees,
                                    readingFormula = placementTemplate.readingFormula,
                                    formatAngleLabel = formatAngleLabel,
                                ) {
                                    comparisonOpen = false
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { requestCapture() },
                            enabled = captureEnabled && !workspaceGestureBusy,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .testTag(ANGLE_WORKSPACE_CAPTURE_TAG),
                        ) {
                            Text(
                                text = stringResource(R.string.angle_workspace_capture),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (framesExist) {
                            FilledTonalButton(
                                onClick = { requestSave() },
                                enabled = saveEnabled,
                                contentPadding = PaddingValues(horizontal = Spacing.md, vertical = 0.dp),
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag(ANGLE_WORKSPACE_SAVE_TAG),
                            ) {
                                if (saving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(Modifier.width(Spacing.xs))
                                }
                                Text(
                                    text = stringResource(if (saving) R.string.common_saving else R.string.common_save),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
            // --- estado visible (vídeo, preparación, captura, fase, guardado) -------------------
            val hasPrimaryStatus = videoFailed ||
                multiFrame is AngleMultiFrameState.Unavailable ||
                sessionCaptureFailure != null ||
                capturingFrame != null ||
                notice != null ||
                captureHint != null
            val showOpeningStatus = (multiFrame is AngleMultiFrameState.Opening ||
                multiFrame is AngleMultiFrameState.NotOpened) && videoReady
            val blockedReason = if (!hasPrimaryStatus && framesExist &&
                saveAvailability is AngleMultiFrameSaveAvailability.Blocked
            ) {
                saveAvailability.reason
            } else {
                null
            }
            val visibleSaveStatus = if (!hasPrimaryStatus) saveStatus else null
            val showNoFrames = !hasPrimaryStatus && session != null && session.frames.isEmpty()
            val hasVisibleStatus = hasPrimaryStatus || showOpeningStatus ||
                blockedReason != null || visibleSaveStatus != null || showNoFrames
            if (hasVisibleStatus) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    if (videoFailed) {
                        videoMessageRes?.let { res ->
                            Text(
                                text = stringResource(res),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        TextButton(
                            onClick = { if (!saving) onCloseRequest() },
                            modifier = Modifier.heightIn(min = Spacing.xxxl),
                        ) {
                            Text(stringResource(R.string.angle_multi_frame_back))
                        }
                    }
                    when (val current = multiFrame) {
                        is AngleMultiFrameState.Unavailable -> {
                            val specific = specificUnavailableMessageRes(current.reason)
                            Text(
                                text = specific?.let { stringResource(it) }
                                    ?: stringResource(R.string.angle_workspace_prepare_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                TextButton(
                                    onClick = {
                                        prepareRequested = true
                                        viewModel.openMultiFrameSession()
                                    },
                                    modifier = Modifier.heightIn(min = Spacing.xxxl),
                                ) {
                                    Text(stringResource(R.string.angle_workspace_retry))
                                }
                                TextButton(
                                    onClick = { if (!saving) onCloseRequest() },
                                    modifier = Modifier.heightIn(min = Spacing.xxxl),
                                ) {
                                    Text(stringResource(R.string.angle_multi_frame_back))
                                }
                            }
                        }

                        AngleMultiFrameState.Opening, AngleMultiFrameState.NotOpened -> {
                            // Sin vídeo listo ya hay un mensaje de vídeo (o de fallo); no se repite
                            // «preparando» en dos sitios ni se quedó preparando tras un fallo.
                            if (videoReady) {
                                Text(
                                    text = stringResource(R.string.angle_workspace_preparing),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        else -> Unit
                    }
                    captureHint?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    sessionCaptureFailure?.let { failure ->
                        val typed = angleMultiFrameCaptureFailureNotice(failure.reason)
                        Text(
                            text = stringResource(typed.messageRes, *typed.args.toTypedArray()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(
                            onClick = {
                                report(viewModel.retryMultiFrameCapture(activeFrameId))
                            },
                            enabled = !saving,
                            modifier = Modifier.heightIn(min = Spacing.xxxl),
                        ) {
                            Text(stringResource(R.string.angle_multi_frame_retry_capture))
                        }
                    }
                    capturingFrame?.let { capturing ->
                        Text(
                            text = stringResource(
                                R.string.angle_multi_frame_frame_label,
                                capturing.anchor.frameIndex + 1,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(
                            onClick = { report(viewModel.cancelMultiFrameCapture(capturing.frameId)) },
                            enabled = !saving,
                            modifier = Modifier.heightIn(min = Spacing.xxxl),
                        ) {
                            Text(stringResource(R.string.angle_multi_frame_cancel_capture))
                        }
                    }
                    notice?.let { current ->
                        Text(
                            text = stringResource(current.messageRes, *current.args.toTypedArray()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (blockedReason != null) {
                        Text(
                            text = stringResource(blockedReason.messageRes, *blockedReason.args.toTypedArray()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (visibleSaveStatus != null) {
                        Text(
                            text = stringResource(visibleSaveStatus.messageRes, *visibleSaveStatus.args.toTypedArray()),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else if (showNoFrames) {
                        Text(
                            text = stringResource(R.string.angle_workspace_no_frames),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
                    }
                }
                AngleWorkspaceResponsiveLayout(
                    plan = plan,
                    modifier = Modifier.fillMaxSize(),
                    media = mediaStage,
                    filmstrip = filmstripStage,
                    controls = controlsStage,
                ) {
                    // Fullscreen: TODO el viewport para la media y chrome superpuesto SIN solapar
                    // el transporte/timeline del vídeo (en vídeo vivo Medir va arriba a la derecha;
                    // en foto congelada Guardar y Precisión van abajo con navigationBarsPadding).
                    Box(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .statusBarsPadding()
                                .padding(Spacing.sm),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                color = Color(0xFF141916).copy(alpha = 0.84f),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                            ) {
                                IconButton(
                                    onClick = { fullscreen = false },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag(ANGLE_WORKSPACE_EXIT_FULLSCREEN_TAG),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_angle_collapse),
                                        contentDescription = stringResource(R.string.angle_workspace_exit_fullscreen),
                                        tint = Color.White,
                                    )
                                }
                            }
                            if (activeFrameId == null && guideMobilityTest != null) {
                                val landmarkGuideDesc = stringResource(R.string.angle_landmark_guide_expand)
                                Surface(
                                    onClick = { if (!saving && !workspaceGestureBusyNow()) landmarkGuideSheetOpen = true },
                                    enabled = !saving && !workspaceGestureBusy,
                                    color = Color(0xFF141916).copy(alpha = 0.84f),
                                    contentColor = Color.White,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .semantics { contentDescription = landmarkGuideDesc }
                                        .testTag("angle-live-landmark-guide"),
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_info),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (activeFrameId == null) {
                            Button(
                                onClick = { requestCapture() },
                                enabled = captureEnabled && !workspaceGestureBusy,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .statusBarsPadding()
                                    .padding(Spacing.sm)
                                    .heightIn(min = Spacing.xxxl),
                            ) {
                                Text(
                                    stringResource(R.string.angle_workspace_capture),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else {
                            val fsGuidance = if (activeCanEdit && openLease != null && overlayMode == AngleOverlayMode.PLACEMENT) {
                                angleWorkspaceGuidanceText(placementTemplate, draftPoints.size)
                            } else null
                            if (fsGuidance != null) {
                                Surface(
                                    color = Color(0xFF141916).copy(alpha = 0.84f),
                                    contentColor = Color.White,
                                    shape = CircleShape,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .statusBarsPadding()
                                        .padding(top = Spacing.sm, start = 64.dp, end = 64.dp)
                                        .then(
                                            if (guideMobilityTest != null) {
                                                Modifier.clickable {
                                                    if (!saving && !workspaceGestureBusyNow()) {
                                                        if (!landmarkPipEnabled) {
                                                            landmarkPipEnabled = true
                                                        } else {
                                                            landmarkGuideSheetOpen = true
                                                        }
                                                    }
                                                }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                ) {
                                    Text(
                                        text = fsGuidance,
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .navigationBarsPadding()
                                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(
                                    onClick = { requestSave() },
                                    enabled = saveAvailability ==
                                        AngleMultiFrameSaveAvailability.Ready && !workspaceGestureBusy,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = Spacing.xxxl)
                                        .testTag(ANGLE_WORKSPACE_SAVE_TAG),
                                ) {
                                    if (saving) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                        Spacer(Modifier.width(Spacing.xs))
                                    }
                                    Text(
                                        stringResource(
                                            if (saving) R.string.common_saving else R.string.angle_workspace_save,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (guideMobilityTest == null) {
                                    TextButton(
                                        onClick = {
                                            if (!saving && !workspaceGestureBusyNow()) addingAngle = !addingAngle
                                        },
                                        enabled = activeCanEdit && !saving && !workspaceGestureBusy,
                                        modifier = Modifier.heightIn(min = Spacing.xxxl),
                                    ) {
                                        Text(
                                            stringResource(R.string.angle_workspace_add_angle),
                                            color = if (addingAngle) MaterialTheme.colorScheme.primary else Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = { openPrecision() },
                                    enabled = activeCanEdit && !saving && openLease != null &&
                                        !workspaceGestureBusy,
                                    modifier = Modifier.heightIn(min = Spacing.xxxl),
                                ) {
                                    Text(
                                        stringResource(R.string.angle_workspace_inspector_angles),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Diálogo real de eliminación: cancelar no cambia nada; confirmar usa la guarda de la sesión.
    removeRequested?.let { requested ->
        val requiresConfirmation = viewModel.multiFrameRequiresConfirmation(requested)
        AlertDialog(
            onDismissRequest = { removeRequested = null },
            title = { Text(stringResource(R.string.angle_workspace_remove_frame)) },
            text = {
                Text(
                    stringResource(R.string.angle_workspace_remove_confirm),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        report(
                            viewModel.removeMultiFrame(
                                requested,
                                if (requiresConfirmation) {
                                    AngleDiscardConfirmation.CONFIRMED
                                } else {
                                    AngleDiscardConfirmation.NOT_CONFIRMED
                                },
                            ),
                        )
                        removeRequested = null
                    },
                    modifier = Modifier.testTag(ANGLE_WORKSPACE_REMOVE_CONFIRM_TAG),
                ) {
                    Text(
                        stringResource(R.string.common_discard),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { removeRequested = null },
                    modifier = Modifier.testTag(ANGLE_WORKSPACE_REMOVE_CANCEL_TAG),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (inspectorVisible) {
        // Identidad del fotograma DIBUJADO: si cambia, cursor y marca elegida arrancan de cero.
        val stageFrameKey = listOf(
            activeFrameId?.value?.toString(),
            session?.sourceIdentity,
            session?.generation?.toString(),
        ).joinToString("|")
        AngleWorkspaceInspector(
            editor = editorState,
            geometry = imageGeometry,
            crop = activeCrop,
            onZoomIn = { updateCrop(angleWorkspaceNextCrop(activeCrop, zoomIn = true)) },
            onZoomOut = { updateCrop(angleWorkspaceNextCrop(activeCrop, zoomIn = false)) },
            onResetCrop = { updateCrop(angleWorkspaceResetCrop) },
            frameKey = stageFrameKey,
            placementIntent = addingAngle,
            enabled = activeCanEdit && !saving,
            formatDegrees = formatDegrees,
            formatAngleLabel = formatAngleLabel,
            autoAxis = placementTemplate.autoAxis,
            onDismiss = {
                // Salir del inspector no descarta el borrador ni deselecciona nada.
                inspectorVisible = false
            },
            onStartAnotherAngle = { if (!saving) addingAngle = true },
            onSelectAngle = { angleId ->
                geometryTarget()?.let {
                    val result = viewModel.selectMultiFrameAngle(it, angleId)
                    if (result is AngleMultiFrameResult.Applied) addingAngle = false
                    report(result)
                }
            },
            onPlacePoint = { point: AnglePoint ->
                // Mismas guardas que el toque del lienzo: fotograma dibujado == fresco, sin guardar
                // y fase que aún acepta colocación. Un rechazo devuelve `false` y no avanza nada.
                val target = geometryTarget()
                val freshItem = target?.let { freshestSession()?.frame(it) }
                if (target != null && freshItem != null && !saving &&
                    angleWorkspaceAcceptsPlacement(freshItem.editor, addingAngle)
                ) {
                    placePointWithAutoAxis(target, point)
                } else {
                    false
                }
            },
            onMoveMarker = { angleId, marker, point ->
                geometryTarget()?.let {
                    moveMarkerWithAutoAxis(it, angleId, marker, point)
                } ?: false
            },
            onMoveDraftMarker = { marker, point ->
                geometryTarget()?.let {
                    moveDraftMarkerWithAutoAxis(it, marker, point)
                } ?: false
            },
            onCancelDraft = {
                geometryTarget()?.let {
                    applied(viewModel.cancelMultiFrameDraft(it), it)
                } ?: false
            },
            onRename = { angleId, name ->
                geometryTarget()?.let {
                    applied(viewModel.renameMultiFrameAngle(it, angleId, name), it)
                } ?: false
            },
            onSetColor = { angleId, colorArgb ->
                geometryTarget()?.let {
                    applied(viewModel.setMultiFrameAngleColor(it, angleId, colorArgb), it)
                } ?: false
            },
            onSetVisible = { angleId, visible ->
                geometryTarget()?.let {
                    applied(viewModel.setMultiFrameAngleVisible(it, angleId, visible), it)
                } ?: false
            },
            onDelete = { angleId ->
                geometryTarget()?.let {
                    applied(viewModel.deleteMultiFrameAngle(it, angleId), it)
                } ?: false
            },
        )
    }

    quickRenameAngle?.let { angle ->
        RenameAngleDialog(
            angle = angle,
            onDismiss = { quickRenameAngle = null },
            onConfirm = { name ->
                geometryTarget()?.let { target ->
                    if (applied(viewModel.renameMultiFrameAngle(target, angle.id, name), target)) {
                        quickRenameAngle = null
                    }
                }
            },
        )
    }

    quickColorAngle?.let { angle ->
        AngleColorDialog(
            angle = angle,
            onDismiss = { quickColorAngle = null },
            onConfirm = { colorArgb ->
                geometryTarget()?.let { target ->
                    if (applied(viewModel.setMultiFrameAngleColor(target, angle.id, colorArgb), target)) {
                        quickColorAngle = null
                    }
                }
            },
        )
    }

    quickDeleteAngle?.let { angle ->
        AlertDialog(
            onDismissRequest = { quickDeleteAngle = null },
            title = { Text(stringResource(R.string.angle_delete_title)) },
            text = { Text(stringResource(R.string.angle_delete_body, angle.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        geometryTarget()?.let { target ->
                            report(viewModel.deleteMultiFrameAngle(target, angle.id))
                        }
                        quickDeleteAngle = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(R.string.angle_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { quickDeleteAngle = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    if (landmarkGuideSheetOpen && guideMobilityTest != null) {
        AngleLandmarkGuideSheet(
            test = guideMobilityTest,
            template = placementTemplate,
            activeMarker = activeGuideMarker,
            pipEnabled = landmarkPipEnabled,
            onPipEnabledChange = { landmarkPipEnabled = it },
            onDismiss = { landmarkGuideSheetOpen = false },
        )
    }

    if (showMobilityAssignSheet && mobilityContext != null && onConfirmMobilitySave != null) {
        val measuredAngles = remember(multiFrame, mobilityContext) {
            extractMobilityVideoAngles(multiFrame, mobilityContext)
        }
        val templateTitle = stringResource(anglePlacementTemplateForMobility(mobilityContext).titleRes)
        val leftLabel = stringResource(R.string.mobility_field_left)
        val rightLabel = stringResource(R.string.mobility_field_right)
        if (measuredAngles.isNotEmpty()) {
            MobilityVideoSaveSheet(
                test = mobilityContext,
                angles = measuredAngles,
                onDismiss = { showMobilityAssignSheet = false },
                onMeasureOtherSide = {
                    showMobilityAssignSheet = false
                    viewModel.pausePlayback()
                    report(viewModel.clearMultiFrameSelection())
                },
                onConfirm = { leftAngle, rightAngle ->
                    showMobilityAssignSheet = false
                    leftAngle?.let { selected ->
                        resolveMobilitySideLabelRename(selected.name, templateTitle, leftLabel, rightLabel)?.let { renamed ->
                            viewModel.renameMultiFrameAngle(selected.frameId, selected.angleId, renamed)
                        }
                    }
                    if (rightAngle != null && rightAngle != leftAngle) {
                        resolveMobilitySideLabelRename(rightAngle.name, templateTitle, rightLabel, leftLabel)?.let { renamed ->
                            viewModel.renameMultiFrameAngle(rightAngle.frameId, rightAngle.angleId, renamed)
                        }
                    }
                    onConfirmMobilitySave(leftAngle?.degrees, rightAngle?.degrees)
                    viewModel.saveMultiFrame()
                },
            )
        }
    }
}

internal data class MobilityVideoMeasuredAngle(
    val frameId: AngleFrameId,
    val angleId: AngleId,
    val frameOrdinal: Int,
    val name: String,
    val degrees: Double,
    val displayDegrees: Double = degrees,
    val qualifier: AngleClinicalQualifier = AngleClinicalQualifier.NONE,
)

internal fun extractMobilityVideoAngles(
    state: AngleMultiFrameState,
    test: MobilityTest? = null,
): List<MobilityVideoMeasuredAngle> {
    val ready = state as? AngleMultiFrameState.Ready ?: return emptyList()
    val formula = test?.let { anglePlacementTemplateForMobility(it).readingFormula }
        ?: com.openjump.app.angles.AngleReadingFormula.DIRECT
    val result = ArrayList<MobilityVideoMeasuredAngle>()
    ready.state.frames.forEachIndexed { index, frame ->
        frame.editor.angles.forEach { angle ->
            val measured = angle.measurement as? AngleMeasurement.Measured ?: return@forEach
            if (measured.degrees.isFinite() && measured.degrees in 0.0..180.0) {
                val clinical = AngleClinicalMath.evaluate(angle.markers, measured.degrees, formula)
                result.add(
                    MobilityVideoMeasuredAngle(
                        frameId = frame.frame.id,
                        angleId = angle.id,
                        frameOrdinal = index + 1,
                        name = angle.name,
                        degrees = clinical.mobilityValue,
                        displayDegrees = clinical.displayDegrees,
                        qualifier = clinical.qualifier,
                    ),
                )
            }
        }
    }
    return result
}

private val LEFT_SIDE_HINTS = listOf("izquierda", "izquierdo", "izq", "izda", "left", "gauche", "links", "sinistra", "esquerda", "esq")
private val RIGHT_SIDE_HINTS = listOf("derecha", "derecho", "der", "dcha", "right", "droite", "rechts", "destra", "direita", "dir")
private val TOKEN_SPLIT_REGEX = Regex("[^\\p{L}\\p{N}]+")

private fun hasSideHintToken(name: String, hints: List<String>): Boolean {
    val tokens = name.lowercase().split(TOKEN_SPLIT_REGEX).filter { it.isNotEmpty() }
    return tokens.any { token -> hints.any { hint -> token == hint || token.startsWith(hint) } }
}

internal fun inferInitialMobilitySideIndices(angles: List<MobilityVideoMeasuredAngle>): Pair<Int?, Int?> {
    if (angles.isEmpty()) return null to null
    if (angles.size == 1) {
        val isRight = hasSideHintToken(angles[0].name, RIGHT_SIDE_HINTS) &&
            !hasSideHintToken(angles[0].name, LEFT_SIDE_HINTS)
        return if (isRight) null to 0 else 0 to null
    }
    val leftHintIdx = angles.indexOfFirst {
        hasSideHintToken(it.name, LEFT_SIDE_HINTS) && !hasSideHintToken(it.name, RIGHT_SIDE_HINTS)
    }.takeIf { it >= 0 }
    val rightHintIdx = angles.indexOfFirst { candidate ->
        angles.indexOf(candidate) != leftHintIdx &&
            hasSideHintToken(candidate.name, RIGHT_SIDE_HINTS) &&
            !hasSideHintToken(candidate.name, LEFT_SIDE_HINTS)
    }.takeIf { it >= 0 }

    return when {
        leftHintIdx != null && rightHintIdx != null -> leftHintIdx to rightHintIdx
        leftHintIdx != null -> leftHintIdx to angles.indices.firstOrNull { it != leftHintIdx }
        rightHintIdx != null -> angles.indices.firstOrNull { it != rightHintIdx } to rightHintIdx
        else -> 0 to 1
    }
}

internal fun applyMobilitySideLabelIfDefault(
    currentName: String,
    templateTitle: String,
    sideLabel: String,
): String? {
    val nameTrimmed = currentName.trim()
    val templateTrimmed = templateTitle.trim()
    val sideTrimmed = sideLabel.trim()
    if (templateTrimmed.isBlank() || sideTrimmed.isBlank() || nameTrimmed.contains("·")) return null
    val defaultTemplatePattern = Regex("^${Regex.escape(templateTrimmed)}(\\s+\\d+)?$", RegexOption.IGNORE_CASE)
    val genericAnglePattern = Regex("^(Ángulo|Angulo|Angle)(\\s+\\d+)?$", RegexOption.IGNORE_CASE)
    return if (defaultTemplatePattern.matches(nameTrimmed) || genericAnglePattern.matches(nameTrimmed)) {
        "$templateTrimmed · $sideTrimmed"
    } else {
        null
    }
}

internal fun resolveMobilitySideLabelRename(
    currentName: String,
    templateTitle: String,
    sideLabel: String,
    otherSideLabel: String,
): String? {
    applyMobilitySideLabelIfDefault(currentName, templateTitle, sideLabel)?.let { return it }
    val nameTrimmed = currentName.trim()
    val templateTrimmed = templateTitle.trim()
    val sideTrimmed = sideLabel.trim()
    val otherTrimmed = otherSideLabel.trim()
    if (templateTrimmed.isBlank() || sideTrimmed.isBlank() || otherTrimmed.isBlank()) return null
    val otherAuto = "$templateTrimmed · $otherTrimmed"
    return if (nameTrimmed.equals(otherAuto, ignoreCase = true)) {
        "$templateTrimmed · $sideTrimmed"
    } else {
        null
    }
}

@Composable
private fun MobilityInlineSidePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = ShapeTokens.small,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            },
        ),
        modifier = modifier.heightIn(min = 40.dp),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobilityVideoSaveSheet(
    test: MobilityTest,
    angles: List<MobilityVideoMeasuredAngle>,
    onDismiss: () -> Unit,
    onConfirm: (left: MobilityVideoMeasuredAngle?, right: MobilityVideoMeasuredAngle?) -> Unit,
    onMeasureOtherSide: (() -> Unit)? = null,
) {
    val locale = currentAppLocale()
    val leftLabel = stringResource(R.string.mobility_field_left)
    val rightLabel = stringResource(R.string.mobility_field_right)
    val unitSuffix = stringResource(R.string.mobility_unit_degrees)
    val formula = anglePlacementTemplateForMobility(test).readingFormula
    val numberFormat = remember(locale) {
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }
    }
    val degreesFormat = stringResource(R.string.angle_degrees_value)
    fun formatCandidate(item: MobilityVideoMeasuredAngle): String = formatClinicalDegrees(
        reading = AngleClinicalReading(
            rawInteriorDegrees = item.degrees,
            displayDegrees = item.displayDegrees,
            mobilityValue = item.degrees,
            qualifier = item.qualifier,
        ),
        formula = formula,
        numberFormat = numberFormat,
        degreesFormat = degreesFormat,
    )
    val initialSides = remember(angles) { inferInitialMobilitySideIndices(angles) }

    // Mode 0 = Left only, 1 = Right only, 2 = Video only (when single angle)
    var singleAssignment by rememberSaveable(angles.size, initialSides) {
        mutableStateOf(if (initialSides.second != null && initialSides.first == null) 1 else 0)
    }
    var leftIndex by rememberSaveable(angles.size, initialSides) { mutableStateOf(initialSides.first) }
    var rightIndex by rememberSaveable(angles.size, initialSides) { mutableStateOf(initialSides.second) }
    var editingSide by rememberSaveable(angles.size) { mutableStateOf(0) }
    var videoOnly by rememberSaveable(angles.size) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        contentWindowInsets = { WindowInsets.navigationBars },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(mobilityTestNameRes(test)),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.mobility_video_assign_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.mobility_video_assign_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (angles.size == 1) {
                val angle = angles.first()
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeTokens.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Row(
                        modifier = Modifier.padding(Spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = angle.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.angle_multi_frame_frame_label, angle.frameOrdinal),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = formatCandidate(angle),
                            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    FilterChip(
                        selected = singleAssignment == 0,
                        onClick = { singleAssignment = 0 },
                        label = { Text(leftLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.weight(1f),
                    )
                    FilterChip(
                        selected = singleAssignment == 1,
                        onClick = { singleAssignment = 1 },
                        label = { Text(rightLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.weight(1f),
                    )
                    FilterChip(
                        selected = singleAssignment == 2,
                        onClick = { singleAssignment = 2 },
                        label = {
                            Text(
                                stringResource(R.string.mobility_video_only_option),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                val leftAngle = leftIndex?.let { angles.getOrNull(it) }
                val rightAngle = rightIndex?.let { angles.getOrNull(it) }
                val deltaDeg = if (leftAngle != null && rightAngle != null) {
                    kotlin.math.abs(leftAngle.displayDegrees - rightAngle.displayDegrees)
                } else {
                    null
                }
                val canPickMulti = angles.size >= 3 && !videoOnly

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (canPickMulti) Modifier.clickable { editingSide = 0 }
                                else Modifier,
                            ),
                        shape = ShapeTokens.medium,
                        color = if (videoOnly) {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        border = if (canPickMulti && editingSide == 0) {
                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        },
                    ) {
                        Column(
                            modifier = Modifier.padding(Spacing.md),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = leftLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (canPickMulti && editingSide == 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Text(
                                text = leftAngle?.let(::formatCandidate) ?: "—",
                                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = if (videoOnly || leftAngle == null) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                            Text(
                                text = leftAngle?.let {
                                    stringResource(R.string.angle_multi_frame_frame_label, it.frameOrdinal)
                                } ?: "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (canPickMulti) Modifier.clickable { editingSide = 1 }
                                else Modifier,
                            ),
                        shape = ShapeTokens.medium,
                        color = if (videoOnly) {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        border = if (canPickMulti && editingSide == 1) {
                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        },
                    ) {
                        Column(
                            modifier = Modifier.padding(Spacing.md),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = rightLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (canPickMulti && editingSide == 1) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Text(
                                text = rightAngle?.let(::formatCandidate) ?: "—",
                                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = if (videoOnly || rightAngle == null) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                            Text(
                                text = rightAngle?.let {
                                    stringResource(R.string.angle_multi_frame_frame_label, it.frameOrdinal)
                                } ?: "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (canPickMulti) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        itemsIndexed(angles) { idx, candidate ->
                            val isAssignedToEditingSide = if (editingSide == 0) leftIndex == idx else rightIndex == idx
                            FilterChip(
                                selected = isAssignedToEditingSide,
                                onClick = {
                                    if (editingSide == 0) {
                                        leftIndex = if (leftIndex == idx) null else idx
                                        if (rightIndex == idx && leftIndex == idx) rightIndex = null
                                    } else {
                                        rightIndex = if (rightIndex == idx) null else idx
                                        if (leftIndex == idx && rightIndex == idx) leftIndex = null
                                    }
                                },
                                label = {
                                    Text(
                                        "#${candidate.frameOrdinal} · ${formatCandidate(candidate)}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    )
                                },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        onClick = {
                            val prevLeft = leftIndex
                            leftIndex = rightIndex
                            rightIndex = prevLeft
                        },
                        enabled = !videoOnly && (leftIndex != null || rightIndex != null),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.mobility_video_swap_sides),
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        if (!videoOnly && deltaDeg != null) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = "Δ ${formatMobilityValue(deltaDeg, locale, 1)}$unitSuffix",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                        FilterChip(
                            selected = videoOnly,
                            onClick = { videoOnly = !videoOnly },
                            label = { Text(stringResource(R.string.mobility_video_only_option)) },
                        )
                    }
                }
            }

            val selectedForNotes = if (angles.size == 1) {
                val single = angles.first()
                when (singleAssignment) {
                    0, 1 -> listOf(single)
                    else -> emptyList()
                }
            } else if (videoOnly) {
                emptyList()
            } else {
                listOfNotNull(
                    leftIndex?.let { angles.getOrNull(it) },
                    rightIndex?.let { angles.getOrNull(it) },
                )
            }
            val qualifierNoteRes = when {
                selectedForNotes.any { it.qualifier == AngleClinicalQualifier.HYPEREXTENSION } ->
                    R.string.angle_clinical_knee_hyperextension_note
                selectedForNotes.any { it.qualifier == AngleClinicalQualifier.BELOW_HORIZONTAL } ->
                    R.string.angle_clinical_thomas_below_note
                selectedForNotes.any { it.qualifier == AngleClinicalQualifier.ABOVE_HORIZONTAL } ->
                    R.string.angle_clinical_thomas_above_note
                else -> null
            }
            if (qualifierNoteRes != null) {
                Text(
                    text = stringResource(qualifierNoteRes),
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Button(
                onClick = {
                    val (l, r) = if (angles.size == 1) {
                        val single = angles.first()
                        when (singleAssignment) {
                            0 -> single to null
                            1 -> null to single
                            else -> null to null
                        }
                    } else if (videoOnly) {
                        null to null
                    } else {
                        leftIndex?.let { angles.getOrNull(it) } to rightIndex?.let { angles.getOrNull(it) }
                    }
                    onConfirm(l, r)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("mobility-video-save-confirm"),
            ) {
                Text(stringResource(R.string.angle_workspace_save))
            }
            if (angles.size == 1 && onMeasureOtherSide != null) {
                OutlinedButton(
                    onClick = onMeasureOtherSide,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("mobility-video-measure-other-side"),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_videocam),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.mobility_video_measure_other_side))
                }
            }
        }
    }
}


@Composable
private fun AngleQuickActionsDropdownMenu(
    angle: Angle,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onRename: () -> Unit,
    onColor: () -> Unit,
    onToggleVisible: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.angle_rename)) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_edit),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = {
                onDismissRequest()
                onRename()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.angle_color)) },
            leadingIcon = {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .background(Color(angle.colorArgb), CircleShape),
                )
            },
            onClick = {
                onDismissRequest()
                onColor()
            },
        )
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        if (angle.visible) R.string.angle_hide else R.string.angle_show,
                        angle.name,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            onClick = {
                onDismissRequest()
                onToggleVisible()
            },
        )
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(R.string.angle_delete),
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
                onDismissRequest()
                onDelete()
            },
        )
    }
}

@Composable
private fun AngleCompactZoomResetPill(
    zoom: Double,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val zoomResetDesc = stringResource(R.string.angle_workspace_zoom_reset)
    val appLocale = currentAppLocale()
    val zoomFormatter = remember(appLocale) {
        NumberFormat.getNumberInstance(appLocale).apply { maximumFractionDigits = 1 }
    }
    val zoomText = stringResource(
        R.string.angle_workspace_zoom_value,
        zoomFormatter.format(zoom),
    )
    Surface(
        onClick = onReset,
        enabled = enabled,
        shape = CircleShape,
        color = Color(0xFF141916).copy(alpha = 0.84f),
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = zoomResetDesc }
            .testTag(ANGLE_WORKSPACE_SOURCE_ZOOM_RESET_TAG),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = zoomText,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                painter = painterResource(R.drawable.ic_refresh),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Controles reales de encuadre (vídeo y foto congelada): iconos compactos de zoom ±, valor
 * actual y reset 1× con objetivos ≥48dp y etiquetas accesibles localizadas.
 */
@Composable
internal fun AngleSourceZoomControls(
    zoom: Double,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    resetEnabled: Boolean = true,
    vertical: Boolean = false,
) {
    val enabledContent = Color.White
    val disabledContent = Color.White.copy(alpha = 0.42f)
    val zoomedIn = zoom > MIN_CROP_ZOOM + 1e-3
    val canZoomOut = enabled && zoom > MIN_CROP_ZOOM
    val canZoomIn = enabled && zoom < com.openjump.app.ui.selector.MAX_CROP_ZOOM
    val canReset = enabled && resetEnabled
    val zoomOutDesc = stringResource(R.string.angle_workspace_zoom_out)
    val zoomInDesc = stringResource(R.string.angle_workspace_zoom_in)
    val zoomResetDesc = stringResource(R.string.angle_workspace_zoom_reset)
    val appLocale = currentAppLocale()
    val zoomFormatter = remember(appLocale) {
        NumberFormat.getNumberInstance(appLocale).apply { maximumFractionDigits = 1 }
    }
    val zoomText = stringResource(
        R.string.angle_workspace_zoom_value,
        zoomFormatter.format(zoom),
    )
    val accentColor = MaterialTheme.colorScheme.primary
    val containerModifier = modifier
        .background(Color(0xFF141916).copy(alpha = 0.84f), if (vertical) ShapeTokens.large else CircleShape)
        .border(1.dp, Color.White.copy(alpha = 0.28f), if (vertical) ShapeTokens.large else CircleShape)
        .padding(
            horizontal = if (vertical) 2.dp else Spacing.xs,
            vertical = if (vertical) Spacing.xs else 0.dp,
        )
    val zoomInButton: @Composable () -> Unit = {
        IconButton(
            onClick = onZoomIn,
            enabled = canZoomIn,
            modifier = Modifier
                .size(48.dp)
                .testTag(ANGLE_WORKSPACE_SOURCE_ZOOM_IN_TAG),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_angle_zoom_in),
                contentDescription = zoomInDesc,
                tint = if (canZoomIn) enabledContent else disabledContent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
    val zoomLabel: @Composable () -> Unit = {
        Text(
            text = zoomText,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = when {
                !enabled -> disabledContent
                zoomedIn -> accentColor
                else -> Color.White
            },
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
    val zoomOutButton: @Composable () -> Unit = {
        IconButton(
            onClick = onZoomOut,
            enabled = canZoomOut,
            modifier = Modifier
                .size(48.dp)
                .testTag(ANGLE_WORKSPACE_SOURCE_ZOOM_OUT_TAG),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_angle_zoom_out),
                contentDescription = zoomOutDesc,
                tint = if (canZoomOut) enabledContent else disabledContent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
    val resetButton: @Composable () -> Unit = {
        IconButton(
            onClick = onReset,
            enabled = canReset,
            modifier = Modifier
                .size(48.dp)
                .testTag(ANGLE_WORKSPACE_SOURCE_ZOOM_RESET_TAG),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_refresh),
                contentDescription = zoomResetDesc,
                tint = if (canReset) enabledContent else disabledContent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
    if (vertical) {
        Column(
            modifier = containerModifier,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            zoomInButton()
            zoomLabel()
            zoomOutButton()
            resetButton()
        }
    } else {
        Row(
            modifier = containerModifier,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            zoomOutButton()
            zoomLabel()
            zoomInButton()
            resetButton()
        }
    }
}
