package com.openjump.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.openjump.app.FeatureFlags
import com.openjump.app.OpenJumpApp
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.openjump.app.R
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.PersonalRecord
import com.openjump.app.data.anthropometricsSnapshotFor
import com.openjump.app.protocol.ProtocolCatalog
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.protocol.ProtocolSetup
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.VideoSource
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.settings.EncoderSettings
import com.openjump.app.settings.ExperienceMode
import com.openjump.app.settings.JumpSettings
import com.openjump.app.angles.AngleEditorDefaults
import com.openjump.app.ui.angles.ANGLE_MULTI_FRAME_SAVE_UI_ENABLED
import com.openjump.app.ui.angles.ANGLES_CAMERA_ROUTE
import com.openjump.app.ui.angles.ANGLES_HELP_ROUTE
import com.openjump.app.ui.angles.ANGLES_INTRO_ROUTE
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.angles.AngleColorPalette
import com.openjump.app.ui.angles.AngleEditorRequest
import com.openjump.app.ui.angles.AngleEditorScreen
import com.openjump.app.ui.angles.AngleEditorViewModel
import com.openjump.app.ui.angles.AngleEntryExerciseContext
import com.openjump.app.ui.angles.AngleEntryHandoffViewModel
import com.openjump.app.ui.angles.AngleSaveCompletion
import com.openjump.app.data.mobility.saveAngleMobility
import com.openjump.app.ui.angles.AnglePlacementTemplate
import com.openjump.app.ui.angles.AngleSaveState
import com.openjump.app.ui.angles.AngleVideoState
import com.openjump.app.ui.angles.AnglesCameraDestination
import com.openjump.app.ui.angles.AnglesHelpDestination
import com.openjump.app.ui.angles.AnglesIntroDestination
import com.openjump.app.ui.angles.angleWorkspaceEligible
import com.openjump.app.ui.athletes.AthletesScreen
import com.openjump.app.ui.athletes.AthletesViewModel
import com.openjump.app.ui.athletes.PersonalRecordsScreen
import com.openjump.app.ui.athletes.ProgressScreen
import com.openjump.app.ui.camera.CameraScreen
import com.openjump.app.ui.components.JumpFlowStep
import com.openjump.app.ui.comparison.ComparisonScreen
import com.openjump.app.ui.encoder.EncoderMethodologyScreen
import com.openjump.app.ui.encoder.EncoderResultScreen
import com.openjump.app.ui.encoder.EncoderSetupScreen
import com.openjump.app.ui.encoder.LiveEncoderScreen
import com.openjump.app.ui.encoder.LoadVelocityProfileScreen
import com.openjump.app.ui.encoder.SavedEncoderResultScreen
import com.openjump.app.ui.fvp.FvpConditionsScreen
import com.openjump.app.ui.fvp.FvpDraftSession
import com.openjump.app.ui.fvp.FvpFlowViewModel
import com.openjump.app.ui.fvp.FvpHistoryScreen
import com.openjump.app.ui.fvp.FvpRecoveryNotice
import com.openjump.app.ui.fvp.FvpResultScreen
import com.openjump.app.ui.fvp.FvpSessionPolicy
import com.openjump.app.ui.fvp.FvpSetupScreen
import com.openjump.app.ui.fvp.fvpFlowStepForRoute
import com.openjump.app.ui.fvp.fvpRecoveryNoticeText
import com.openjump.app.ui.history.AngleHistorySource
import com.openjump.app.ui.history.HistoryScreen
import com.openjump.app.ui.history.HistoryFamily
import com.openjump.app.ui.history.HistoryFilters
import com.openjump.app.ui.history.historyKey
import com.openjump.app.ui.mobility.MobilitySubScreenLaunch
import com.openjump.app.ui.groups.GroupDetailScreen
import com.openjump.app.ui.groups.GroupsScreen
import com.openjump.app.ui.groups.GroupsViewModel
import com.openjump.app.ui.home.HomeScreen
import com.openjump.app.settings.OnboardingCompletion
import com.openjump.app.ui.onboarding.OnboardingScreen
import com.openjump.app.ui.people.TeamHubScreen
import com.openjump.app.ui.jumps.JumpsGuideScreen
import com.openjump.app.ui.jumps.JumpsScreen
import com.openjump.app.ui.mobility.ANGLES_MOBILITY_ROUTE
import com.openjump.app.ui.mobility.ATHLETE_MOBILITY_ROUTE
import com.openjump.app.ui.mobility.MobilityGuideScreen
import com.openjump.app.ui.mobility.MobilityScreen
import com.openjump.app.ui.mobility.athleteMobilityRoute
import com.openjump.app.ui.angles.MOBILITY_GUIDE_ROUTE
import com.openjump.app.ui.angles.mobilityGuideRoute
import com.openjump.app.ui.protocol.ProtocolSetupScreen
import com.openjump.app.ui.protocol.ProtocolGuidanceCatalog
import com.openjump.app.ui.result.ResultScreen
import com.openjump.app.ui.result.bilateralContinuationTarget
import com.openjump.app.ui.result.navigateBilateralFinalSave
import com.openjump.app.ui.result.SavedResultScreen
import com.openjump.app.ui.result.SavedMeasurementDispatch
import com.openjump.app.ui.result.SavedBilateralResultRoute
import com.openjump.app.ui.selector.FrameSelectorScreen
import com.openjump.app.ui.settings.AboutScreen
import com.openjump.app.ui.settings.LicenseScreen
import com.openjump.app.ui.settings.PrivacyPolicyScreen
import com.openjump.app.ui.settings.SettingsScreen
import com.openjump.app.ui.settings.UnitPreferencesScreen
import com.openjump.app.ui.testing.TestingRunnerScreen
import com.openjump.app.ui.testing.TestingScreen
import com.openjump.app.ui.testing.TestingViewModel
import com.openjump.app.data.TestingFamily
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.video.AppSession
import com.openjump.app.video.DemoSampleVideo
import com.openjump.app.video.DemoSampleVideo.EncoderExample
import com.openjump.app.video.SeriesFeedback
import java.util.UUID

/** Ruta de la cámara de Saltos/Encoder (grabación del borrador activo). */
internal const val CAMERA_ROUTE = "camera"
/** Ruta del modo Encoder en vivo (tracking en tiempo real sobre CameraX ImageAnalysis). */
internal const val ENCODER_LIVE_ROUTE = "encoder/live"

internal const val HOME_ROUTE = "home"
private const val HISTORY_ROUTE = "history"
private const val ONBOARDING_ROUTE = "onboarding"
private const val SETTINGS_ROUTE = "settings"
private const val PRIVACY_ROUTE = "privacy"
private const val ABOUT_ROUTE = "settings/about"
private const val LICENSE_ROUTE = "settings/about/license"
private const val UNITS_ROUTE = "settings/units"
private const val PEOPLE_ROUTE = "people"
private const val ATHLETE_RECORDS_ROUTE = "athlete/{athleteId}/records"
private const val ATHLETE_PROGRESS_ROUTE = "athlete/{athleteId}/progress"
private const val JUMPS_ROUTE = "jumps"
private const val JUMPS_GUIDE_ROUTE = "jumps/guide?protocol={protocol}&side={side}"

private fun jumpsGuideRoute(protocol: ProtocolId, side: MeasurementSide?): String =
    "jumps/guide?protocol=${protocol.storageKey}" + (side?.let { "&side=${it.storageKey}" }.orEmpty())
private const val ATHLETES_ROUTE = "athletes"
private const val GROUPS_ROUTE = "groups"
private const val TESTING_ROUTE = "testing"
private const val COMPARISON_ROUTE = "comparison"
private const val COMPARISON_RESULTS_ROUTE = "$COMPARISON_ROUTE/results"
internal const val ENCODER_SETUP_ROUTE = "encoder/setup?exercise={exercise}"

private val HOME_CHILD_BOTTOM_BAR_ROUTES = setOf(
    JUMPS_ROUTE,
    ENCODER_SETUP_ROUTE,
    ANGLES_INTRO_ROUTE,
    ANGLES_MOBILITY_ROUTE,
)

internal fun athleteEditRoute(athleteId: Long): String = "athlete/$athleteId/edit"
internal fun comparisonResultsRoute(): String = COMPARISON_RESULTS_ROUTE
internal fun comparisonRoutes(): List<String> = listOf(COMPARISON_ROUTE, COMPARISON_RESULTS_ROUTE)

// --- Editor manual de angulos -------------------------------------------------------------------

/**
 * Ruta del editor de angulos sobre un video ya elegido. Fuera de `isBottomBarVisible`: es un flujo
 * a pantalla completa con su propia barra superior y su propio boton de salida.
 *
 * La URI del video y el atleta viajan como argumentos de ruta, no por `AppSession`: el editor de
 * angulos abre SU video ([AngleEditorViewModel.open]) y no necesita (ni debe) compartir el borrador
 * de saltos o encoder. La identidad del atleta se fija al elegir el video (atleta seleccionado en
 * ese momento) para que el analisis quede asociado a quien lo inicio.
 */
internal const val ANGLES_EDITOR_ROUTE = "angles/editor?videoUri={videoUri}&athleteId={athleteId}&analysisId={analysisId}"

internal const val ANGLES_VIDEO_URI_ARG = "videoUri"
internal const val ANGLES_ATHLETE_ID_ARG = "athleteId"

/**
 * Id del análisis guardado que se quiere REABRIR en el editor. `0` (valor de un análisis nuevo)
 * significa "no reabrir nada": el editor arranca vacío como hasta ahora.
 */
internal const val ANGLES_ANALYSIS_ID_ARG = "analysisId"

/**
 * Id de la raíz multi-fotograma (`angle_analysis_v2_roots`) que se quiere CONSULTAR.
 *
 * Es un argumento distinto de [ANGLES_ANALYSIS_ID_ARG] a propósito: mismo tipo `Long`, pero tabla
 * distinta, y confundirlos mostraría otro análisis con el mismo número. La ruta V2 tampoco empieza
 * por `angles/saved/` para que ningún patrón legacy pueda capturarla.
 */
internal const val ANGLES_V2_ROOT_ID_ARG = "rootId"

/**
 * Codifica un valor para que viaje como argumento de ruta sin romper el patron de navegacion.
 *
 * Percent-encoding RFC 3986 de todo lo que no sea *unreserved*: `?`, `&`, `#`, `/`, `%`, espacios y
 * no-ASCII quedan escapados y el valor no puede inyectar parametros ni segmentos. Es Kotlin puro
 * (sin `android.net.Uri`) para poder probarlo en JVM; el decodificado lo hace la propia libreria de
 * navegacion al entregar el argumento.
 */
internal fun encodeRouteArgument(value: String): String = buildString {
    for (byte in value.toByteArray(Charsets.UTF_8)) {
        val code = byte.toInt() and 0xFF
        val unreserved = code in 'a'.code..'z'.code ||
            code in 'A'.code..'Z'.code ||
            code in '0'.code..'9'.code ||
            code == '-'.code || code == '.'.code || code == '_'.code || code == '~'.code
        if (unreserved) {
            append(code.toChar())
        } else {
            append('%')
            append(HEX_DIGITS[code shr 4])
            append(HEX_DIGITS[code and 0x0F])
        }
    }
}

/** Destino concreto del editor de angulos para [videoUri] y [athleteId]. */
internal fun anglesEditorRoute(videoUri: String, athleteId: Long, analysisId: Long = 0L): String {
    require(videoUri.isNotBlank()) { "La ruta del editor de angulos exige una URI de video." }
    require(athleteId > 0L) { "La ruta del editor de angulos exige un atleta valido, era $athleteId." }
    require(analysisId >= 0L) { "El analisis a reabrir no puede ser negativo, era $analysisId." }
    // El argumento viaja SIEMPRE (0 = analisis nuevo): la ruta patron lo declara y la navegacion
    // nunca depende de un parametro opcional ausente.
    return "angles/editor?$ANGLES_VIDEO_URI_ARG=${encodeRouteArgument(videoUri)}" +
        "&$ANGLES_ATHLETE_ID_ARG=$athleteId" +
        "&$ANGLES_ANALYSIS_ID_ARG=$analysisId"
}

/**
 * Destino de RECUPERACION: reabre el analisis [analysisId] sobre su propio video y atleta.
 *
 * La raiz guardada es la fuente de la URI y del dueno (son los que validan la compatibilidad del
 * editor); HISTORY nunca inventa un atleta ni abre otro video para el mismo analisis.
 */
internal fun anglesSavedAnalysisRoute(analysisId: Long, videoUri: String, athleteId: Long): String {
    require(analysisId > 0L) { "La recuperacion de angulos exige un analisis guardado, era $analysisId." }
    return anglesEditorRoute(videoUri, athleteId, analysisId)
}

/**
 * Ruta del detalle COMPACTO y de solo lectura de un analisis guardado (familia legacy).
 *
 * Existe para que el resultado siga siendo consultable sin abrir el video: la fila de HISTORY no
 * puede decidir por la URI (una URI presente puede haber perdido su permiso tras restaurar una
 * copia) y `canReopen` ya no bloquea la navegacion. Por el contrato D2 el detalle NO ofrece editar
 * ni reabrir el video: un analisis legacy se consulta y muestra un aviso de imagen no disponible.
 */
internal const val ANGLES_SAVED_DETAIL_ROUTE = "angles/saved/{$ANGLES_ANALYSIS_ID_ARG}"

/**
 * Destino concreto del detalle guardado del analisis [analysisId].
 *
 * SOLO ids de `angle_analyses` (familia legacy). `angle_analysis_v2_roots` tiene su propia secuencia
 * de ids y su `id` puede coincidir numericamente con uno legacy, asi que un identificador de una
 * raiz multi-fotograma no puede construirse con esta ruta: su detalle es otra pantalla.
 */
internal fun anglesSavedDetailRoute(analysisId: Long): String {
    require(analysisId > 0L) { "El detalle de angulos exige un analisis guardado, era $analysisId." }
    return "angles/saved/$analysisId"
}

/**
 * Ruta del detalle de SOLO LECTURA de una raiz multi-fotograma V2.
 *
 * Prefijo propio (`angles/v2/saved/...`): no comparte patron con [ANGLES_SAVED_DETAIL_ROUTE] ni con
 * el editor, asi que un id de `angle_analysis_v2_roots` no puede caer nunca en el detalle legacy
 * (que leeria `angle_analyses`) ni en el editor (que exigiria un video que el formato V2 no guarda).
 * La pantalla consulta imagenes anotadas y datos estructurados sin abrir el video original.
 */
internal const val ANGLES_V2_SAVED_DETAIL_ROUTE = "angles/v2/saved/{$ANGLES_V2_ROOT_ID_ARG}"

/** Destino concreto del detalle V2 de la raiz [rootId] (identidad de tabla `angle_analysis_v2_roots`). */
internal fun anglesV2SavedDetailRoute(rootId: Long): String {
    require(rootId > 0L) { "El detalle V2 de angulos exige una raiz guardada, era $rootId." }
    return "angles/v2/saved/$rootId"
}

private const val HEX_DIGITS = "0123456789ABCDEF"

// F-V-P experimental flow. Routes stay out of `isBottomBarVisible` and `settingsSectionRoutes`.
internal const val FVP_SETUP_ROUTE = "fvp/setup"
internal const val FVP_CONDITIONS_ROUTE = "fvp/conditions"
internal const val FVP_LIVE_RESULT_ROUTE = "fvp/result"
internal const val FVP_HISTORY_ROUTE = "fvp/history"
internal const val FVP_SAVED_RESULT_ROUTE = "fvp/result/{assessmentId}"

internal fun fvpSavedResultRoute(assessmentId: Long): String = "fvp/result/$assessmentId"

/**
 * Destino + politica de pila de UNA transicion del flujo F-V-P, como datos puros.
 *
 * INVARIANTE DE NAVEGACION (P0 A-P0-1): tras guardar con exito la serie, la pila queda SIEMPRE
 * `Home -> fvp/result/{id}`, tanto si se guardo desde el resultado vivo como si se llego por
 * "Editar" (resultado guardado -> conditions -> resultado vivo). El pop va hasta [HOME_ROUTE] y NO
 * es inclusivo porque Home es la raiz del flujo (unica entrada, linea `onFvpSelected`); en cambio
 * `fvp/setup` NO esta en la pila cuando se edita, asi que un `popUpTo(FVP_SETUP_ROUTE)` se ignora y
 * deja `result/{viejo} -> conditions -> result/{nuevo}`, con Back cayendo primero en el borrador
 * caducado y despues en la serie antigua.
 *
 * Se expone como datos para poder verificar la politica (pop/single-top) en tests JVM e
 * instrumentados sin componer el `NavHost` completo de la app.
 */
internal data class FvpNavTarget(
    val route: String,
    val popUpToRoute: String? = null,
    val popUpToInclusive: Boolean = false,
    val launchSingleTop: Boolean = false,
)

/** Home -> `fvp/setup`: `launchSingleTop` evita apilar dos setups con un doble toque. */
internal fun fvpSetupNavTarget(): FvpNavTarget =
    FvpNavTarget(route = FVP_SETUP_ROUTE, launchSingleTop = true)

/**
 * Guardar (resultado vivo o tras editar) -> `fvp/result/{id}`, podando la pila hasta Home.
 *
 * `launchSingleTop` mantiene la operacion idempotente si ese mismo resultado ya estuviera arriba; la
 * entrada nueva es siempre el destino de resultado guardado con el id recien persistido.
 */
internal fun fvpSavedResultNavTarget(assessmentId: Long): FvpNavTarget = FvpNavTarget(
    route = fvpSavedResultRoute(assessmentId),
    popUpToRoute = HOME_ROUTE,
    launchSingleTop = true,
)

/** Unico punto de navegacion del flujo F-V-P: traduce un [FvpNavTarget] a `NavOptions`. */
internal fun NavHostController.navigateFvp(target: FvpNavTarget) {
    navigate(target.route) {
        target.popUpToRoute?.let { route ->
            popUpTo(route) { inclusive = target.popUpToInclusive }
        }
        launchSingleTop = target.launchSingleTop
    }
}

internal fun fvpFlowRoutes(): List<String> = listOf(
    FVP_SETUP_ROUTE,
    FVP_CONDITIONS_ROUTE,
    FVP_LIVE_RESULT_ROUTE,
    FVP_SAVED_RESULT_ROUTE,
    FVP_HISTORY_ROUTE,
)

private data class TopLevelDestination(
    val route: String,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
)

private val topLevelDestinations = listOf(
    TopLevelDestination(HOME_ROUTE, R.string.nav_home, R.drawable.ic_home),
    TopLevelDestination(HISTORY_ROUTE, R.string.nav_history, R.drawable.ic_history),
    TopLevelDestination(PEOPLE_ROUTE, R.string.nav_people_personal, R.drawable.ic_people),
    TopLevelDestination(SETTINGS_ROUTE, R.string.nav_settings, R.drawable.ic_settings),
)

internal fun topLevelRouteOrder(): List<String> = topLevelDestinations.map { it.route }

// Exact settings-section routes. Exact matching only: no prefix that could capture unrelated routes.
private val settingsSectionRoutes = setOf(
    SETTINGS_ROUTE,
    ABOUT_ROUTE,
    PRIVACY_ROUTE,
    LICENSE_ROUTE,
    UNITS_ROUTE,
)

internal fun isSettingsSectionRoute(route: String?): Boolean = route in settingsSectionRoutes

internal fun isBottomBarVisible(route: String?): Boolean =
    route == HOME_ROUTE ||
        route == HISTORY_ROUTE ||
        route == PEOPLE_ROUTE ||
        route == ATHLETE_RECORDS_ROUTE ||
        route == ATHLETE_PROGRESS_ROUTE ||
        route == ATHLETE_MOBILITY_ROUTE ||
        route in HOME_CHILD_BOTTOM_BAR_ROUTES ||
        isSettingsSectionRoute(route)

@StringRes
internal fun peopleLabel(mode: ExperienceMode): Int =
    if (mode == ExperienceMode.PERSONAL) R.string.nav_people_personal else R.string.nav_people_coach

internal fun personalProfileAthleteId(
    activeAthletes: List<AthleteEntity>,
    selectedAthleteId: Long?,
): Long? = activeAthletes.firstOrNull { it.id == selectedAthleteId }?.id

@Composable
fun AppNav() {
    val context = LocalContext.current
    val app = context.applicationContext as OpenJumpApp
    val displayPreferences by app.displayPreferencesStore.state.collectAsStateWithLifecycle()
    val darkTheme = displayPreferences.themeMode.isDark(isSystemInDarkTheme())

    OpenJumpTheme(
        darkTheme = darkTheme,
        dynamicColor = displayPreferences.dynamicColor,
        colorblindMode = displayPreferences.colorblindMode,
    ) {
        CompositionLocalProvider(LocalUnitSystem provides displayPreferences.unitProfile) {
            val navController = rememberNavController()
            OpenJumpNavHost(navController)
        }
    }
}

@Composable
fun OpenJumpNavHost(
    navController: NavHostController,
    /**
     * Gate de producto del guardado multi-fotograma que se propaga al editor de ángulos y a la
     * introducción de Ángulos. Se usa **solo** para calcular la disponibilidad de la acción de
     * guardado y la elegibilidad del workspace del editor, y para la copia introductoria de las
     * rutas de introducción y ayuda; por defecto mantiene el valor compilado del producto
     * ([ANGLE_MULTI_FRAME_SAVE_UI_ENABLED]) y ninguna ruta de la app lo activa ni lo desactiva.
     */
    angleMultiFrameSaveUiEnabled: Boolean = ANGLE_MULTI_FRAME_SAVE_UI_ENABLED,
) {
    val context = LocalContext.current
    val encoderSettings = remember(context) { EncoderSettings(context) }
    // Read at session start only: the preference seeds new drafts and never rewrites existing ones.
    val jumpSettings = remember(context) { JumpSettings(context) }
    val app = context.applicationContext as OpenJumpApp
    SideEffect { AppSession.setVideoOwnershipChangedListener(app::requestVideoUriReconciliation) }
    val mode by app.experienceModeStore.mode.collectAsStateWithLifecycle()
    // Bootstrap independently, then expose null until Room has emitted the active roster.
    val activeAthletesOrNull by produceState<List<AthleteEntity>?>(initialValue = null, key1 = app) {
        var startupGrantSweepCompleted = false
        val bootstrapped = app.athleteRepository.bootstrapIfInstallationEmpty()
        if (bootstrapped != null) {
            // Validates the exact bootstrap ID and preserves any existing valid preference.
            app.selectedAthleteStore.associateBootstrapIfNeeded(app.athleteRepository, bootstrapped.id)
        }
        app.athleteRepository.active().collect { athletes ->
            value = athletes
            if (!startupGrantSweepCompleted) {
                startupGrantSweepCompleted = true
                // Defer the 3-table URI grant sweep past first paint so it does not compete with
                // Home cold-start queries on budget eMMC storage.
                launch {
                    delay(2_500L)
                    app.requestVideoUriReconciliation()
                }
            }
        }
    }
    val activeAthletes = activeAthletesOrNull.orEmpty()
    // Nombres del roster activo por id: la cabecera del resultado identifica el atleta DE LA SERIE
    // (no el seleccionado) y cae al marcador neutro si el nombre no se puede resolver.
    val athleteNamesById = remember(activeAthletes) {
        activeAthletes.associate { it.id to it.displayName }
    }
    val athletesLoading = activeAthletesOrNull == null
    val selectedAthleteId by app.selectedAthleteStore.selectedAthleteId.collectAsStateWithLifecycle()
    val navScope = rememberCoroutineScope()

    var demoLaunchInFlight by remember { mutableStateOf(false) }
    val launchDemoJumpForAthlete: (Long) -> Unit = { athleteId ->
        if (!demoLaunchInFlight) {
            demoLaunchInFlight = true
            navScope.launch {
                try {
                    val uri = try {
                        DemoSampleVideo.ensureCachedUri(context)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    } ?: return@launch
                    AppSession.begin(
                        protocolId = ProtocolId.CMJ,
                        athleteId = athleteId,
                        athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                        markMovementStart = false,
                    )
                    AppSession.attachVideo(uri, VideoSource.IMPORTED)
                    navController.navigate("selector")
                } finally {
                    demoLaunchInFlight = false
                }
            }
        }
    }
    val launchDemoJump: () -> Unit = {
        val targetAthlete = activeAthletes.firstOrNull { it.id == selectedAthleteId }
            ?: activeAthletes.firstOrNull()
        if (targetAthlete != null) launchDemoJumpForAthlete(targetAthlete.id)
    }
    val launchDemoEncoderForAthlete: (Long, EncoderExample) -> Unit = { athleteId, example ->
        if (!demoLaunchInFlight) {
            demoLaunchInFlight = true
            navScope.launch {
                try {
                    val uri = try {
                        DemoSampleVideo.ensureEncoderCachedUri(context, example)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    } ?: return@launch
                    AppSession.beginEncoder(
                        example.setup,
                        DemoSampleVideo.ENCODER_DEMO_PLATE_DIAMETER_CM,
                        athleteId,
                    )
                    AppSession.attachVideo(uri, VideoSource.IMPORTED)
                    navController.navigate("selector")
                } finally {
                    demoLaunchInFlight = false
                }
            }
        }
    }
    val launchDemoEncoder: (EncoderExample) -> Unit = { example ->
        val targetAthlete = activeAthletes.firstOrNull { it.id == selectedAthleteId }
            ?: activeAthletes.firstOrNull()
        if (targetAthlete != null) launchDemoEncoderForAthlete(targetAthlete.id, example)
    }
    // A profile edit emits a new roster object but not new membership. Do not race the
    // profile update with an unnecessary selection resolve.
    val activeAthleteIds = remember(activeAthletesOrNull) { activeAthletesOrNull?.map { it.id } }
    LaunchedEffect(app, activeAthleteIds) {
        if (activeAthleteIds != null) app.selectedAthleteStore.resolve(activeAthleteIds)
    }
    // Keep Home as the actual graph root. First launch never puts the tour on its back stack.
    val completion by app.onboardingPreferencesStore.completion.collectAsStateWithLifecycle()
    if (completion == OnboardingCompletion.PENDING) {
        OnboardingScreen(
            app = app,
            activeAthletes = activeAthletes,
            athletesLoading = athletesLoading,
            selectedAthleteId = selectedAthleteId,
            onClose = app.onboardingPreferencesStore::completeOnboarding,
        )
        return
    }
    val encoderDraft by AppSession.encoderDraft.collectAsStateWithLifecycle()
    val draft by AppSession.draft.collectAsStateWithLifecycle()
    // D6/R2: UNICO dueño del estado recuperable del flujo F-V-P y de su `SavedStateHandle`. Se crea
    // UNA vez por grafo de navegacion -no por destino- y RESTAURA en su `init` SIN BLOQUEAR (A3):
    // publica PENDIENTE de forma sincrona y reconcilia con la verdad persistida en una corrutina
    // acotada. No es una segunda fuente de verdad: envuelve a la sesion (ver FvpFlowViewModel), y es
    // el objetivo de TODA mutacion del flujo (A2): las pantallas reciben ESTE dueño, nunca crean otro.
    // El flag es de compilacion: en release no se crea el dueno del flujo ni se ejecuta su
    // recuperacion, de modo que ocultar la entrada no toca borradores ni datos persistidos.
    val fvpProfileEnabled = FeatureFlags.fvpEnabled
    val fvpFlowViewModel: FvpFlowViewModel? =
        if (fvpProfileEnabled) {
            androidx.lifecycle.viewmodel.compose.viewModel(factory = FvpFlowViewModel.Factory)
        } else {
            null
        }
    val fvpRecoveryNotice: FvpRecoveryNotice =
        fvpFlowViewModel?.recoveryNotice?.collectAsStateWithLifecycle()?.value ?: FvpRecoveryNotice.None
    // A3: reconciliacion EN VUELO. Mientras sea `true`, setup/condiciones/resultado en vivo muestran
    // un cuerpo de carga NO interactivo: no siembran formularios, no declaran caducidad, no calculan
    // ni guardan. Historial y resultado GUARDADO no esperan (leen sus propias filas).
    val fvpReconciliationPending: Boolean =
        fvpFlowViewModel?.reconciliationPending?.collectAsStateWithLifecycle()?.value == true
    val fvpDraft by FvpDraftSession.draft.collectAsStateWithLifecycle()
    // Conservar el estado de texto de Saltos al retroceder a Medicion. Solo se restaura la
    // entrada guardada si sigue siendo la MISMA sesion; una nueva identidad no hereda ediciones.
    var savedFvpConditionsSession by rememberSaveable { mutableStateOf<String?>(null) }
    val videoUri by AppSession.videoUri.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val currentRoute = currentDestination?.route
    // A reselect is a one-off gesture. Returning from a detail must not replay it.
    val historyReselections = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    // Paso visible del flujo F-V-P (metadato del payload de recuperacion) y salida terminal a
    // Home: el payload se limpia para que un borrador descartado no se resucite (D6). Se observa
    // la RUTA y no un boton concreto, de modo que tambien cubre el Back del sistema. Las rutas
    // ajenas al flujo no tocan ni el paso ni el payload.
    LaunchedEffect(currentRoute, fvpProfileEnabled) {
        if (fvpProfileEnabled) {
            fvpFlowStepForRoute(currentRoute)?.let { fvpFlowViewModel?.onStepVisible(it) }
            if (currentRoute == HOME_ROUTE) fvpFlowViewModel?.onLeftFlow()
        }
    }
    // A manual evaluation shares its route with the catalog. Scope its chrome to that
    // entry so opening a guide or switching destinations cannot hide another screen's bar.
    var mobilityEditor by remember { mutableStateOf<NavBackStackEntry?>(null) }
    fun mobilityVisibility(entry: NavBackStackEntry): (Boolean) -> Unit = { visible ->
        if (visible) mobilityEditor = entry else if (mobilityEditor == entry) mobilityEditor = null
    }
    val showNavigationBar = isBottomBarVisible(currentRoute) && mobilityEditor != backStackEntry
    var completedSeriesFeedback by rememberSaveable { mutableStateOf<SeriesFeedback?>(null) }
    var pendingRecords by remember { mutableStateOf<List<PersonalRecord>>(emptyList()) }
    // Monotonic UI timestamp only; not a second video-processing state.
    var recordedVideoStopElapsedMs by remember { mutableStateOf<Long?>(null) }

    Scaffold(
        // Only the immersive camera owns its insets: preview edge-to-edge,
        // floating controls inside safeDrawing. The Angles intake camera reuses that same pattern;
        // every other route stays unchanged.
        contentWindowInsets = if (currentRoute == CAMERA_ROUTE || currentRoute == ANGLES_CAMERA_ROUTE) {
            WindowInsets(0, 0, 0, 0)
        } else {
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        },
        bottomBar = {
            if (showNavigationBar) {
                OpenJumpNavigationBar(
                    currentDestination = currentDestination,
                    currentRoute = currentRoute,
                    mode = mode,
                    onDestinationSelected = { destination ->
                        // Salir de Saltos con el tab Inicio es una salida EXPLÍCITA a Home. El helper
                        // genérico combina `popUpTo(inicio)` + `saveState` con `restoreState`, y en
                        // esa secuencia el toque en Inicio volvía a mostrar Saltos (A0: 2/2). El
                        // resto de tabs conserva su comportamiento sin cambios.
                        if (currentRoute == HISTORY_ROUTE && destination.route == HISTORY_ROUTE) {
                            historyReselections.tryEmit(Unit)
                        } else if (currentRoute in HOME_CHILD_BOTTOM_BAR_ROUTES && destination.route == HOME_ROUTE) {
                            navController.exitHomeChildToHome(currentRoute)
                        } else {
                            navController.navigateTopLevel(destination.route)
                        }
                    },
                )
            }
        },
    ) { appPadding ->
        NavHost(
            navController = navController,
            startDestination = HOME_ROUTE,
            // The root already reserves safeDrawing (including IME). Nested screens
            // must not reserve that same keyboard/navigation space a second time.
            modifier = Modifier.padding(appPadding).consumeWindowInsets(appPadding),
            // Movimiento propio y corto (fundido de opacidad de 160 ms, sin retardo, slide ni
            // escala) para los pares de rutas ordinarios. Si cualquiera de los dos lados toca la
            // cámara de Saltos/Encoder o la de Ángulos, entrada Y salida son `None`, también con
            // Back/pop, porque Navigation-Compose aplica estos mismos callbacks en ambos sentidos.
            // No se afirma liberación física instantánea del hardware de cámara.
            enterTransition = { navEnterTransition() },
            exitTransition = { navExitTransition() },
            popEnterTransition = { navEnterTransition() },
            popExitTransition = { navExitTransition() },
        ) {
            composable(HOME_ROUTE) {
                HomeScreen(
                    seriesFeedback = completedSeriesFeedback,
                    onSeriesFeedbackConsumed = { completedSeriesFeedback = null },
                    recordFeedback = pendingRecords.takeIf { currentRoute == HOME_ROUTE }.orEmpty(),
                    onRecordFeedbackConsumed = { pendingRecords = emptyList() },
                    onJumpsSelected = { navController.navigate(JUMPS_ROUTE) },
                    // Entrada de Ángulos: abre la PREPARACIÓN (atleta + cómo funciona + Grabar
                    // principal / Importar secundario). No abre el selector ni la cámara al entrar:
                    // sólo al pulsar un botón, y sin tocar Saltos/Encoder ni `AppSession`.
                    onAnglesSelected = { navController.navigate(ANGLES_INTRO_ROUTE) },
                    onEncoderSelected = { navController.navigate("encoder/setup") },
                    onHistorySelected = { navController.navigateTopLevel(HISTORY_ROUTE) },
                    onMeasurementSelected = { navController.navigate("measurement/$it") },
                    onEncoderSessionSelected = { navController.navigate("encoder/session/$it") },
                    onAngleAnalysisSelected = { entry ->
                        if (entry.source == AngleHistorySource.LEGACY) {
                            navController.navigate(anglesSavedDetailRoute(entry.id))
                        }
                    },
                    onAngleMultiFrameSelected = { entry ->
                        if (entry.source == AngleHistorySource.MULTI_FRAME) {
                            navController.navigate(anglesV2SavedDetailRoute(entry.id))
                        }
                    },
                    onTryDemoJump = launchDemoJump.takeIf { activeAthletes.isNotEmpty() },
                    onTryDemoEncoder = launchDemoEncoder.takeIf { activeAthletes.isNotEmpty() },
                    athletesLoading = athletesLoading,
                    activeAthletes = activeAthletes,
                    selectedAthleteId = selectedAthleteId,
                    onAthleteSelected = { athleteId ->
                        navScope.launch {
                            app.selectedAthleteStore.select(app.athleteRepository, athleteId)
                        }
                    },
                    onManageAthletes = { navController.navigate(ATHLETES_ROUTE) },
                    onFvpSelected = {
                        if (fvpProfileEnabled) navController.navigateFvp(fvpSetupNavTarget())
                    },
                    fvpProfileEnabled = fvpProfileEnabled,
                )
            }

            composable(JUMPS_ROUTE) {
                val hasAnyJumpsOrNull by remember(app) { app.repository.hasAnyMeasurements() }
                    .collectAsStateWithLifecycle(initialValue = null)
                val showJumpDemoInSetup = hasAnyJumpsOrNull == false
                JumpsScreen(
                    onBack = { navController.popBackStack() },
                    initialProtocol = jumpSettings.lastProtocolId,
                    onProtocolSelected = { jumpSettings.lastProtocolId = it },
                    activeAthletes = activeAthletes,
                    athletesLoading = athletesLoading,
                    selectedAthleteId = selectedAthleteId,
                    onAthleteSelected = { athleteId ->
                        navScope.launch { app.selectedAthleteStore.select(app.athleteRepository, athleteId) }
                    },
                    markMovementStart = jumpSettings.markMovementStart,
                    initialDropHeightCm = jumpSettings.lastDropHeightCm,
                    onTryDemoJump = launchDemoJumpForAthlete.takeIf { showJumpDemoInSetup },
                    onOpenGuide = { protocol, side ->
                        navController.navigate(jumpsGuideRoute(protocol, side))
                    },
                    onManualHorizontalDistance = { distanceMeters, athleteId ->
                        AppSession.beginManualHorizontal(
                            distanceMeters = distanceMeters,
                            athleteId = athleteId,
                            athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                        )
                        navController.navigate("result")
                    },
                    onImport = { protocolId, uri, setup, athleteId, targetAttempts ->
                        if (protocolId == ProtocolId.DROP_JUMP) {
                            setup.dropHeightCm?.let { jumpSettings.lastDropHeightCm = it }
                        }
                        val pendingImport = app.videoUriGrantReconciler.registerOwner(setOf(uri.toString()))
                        try {
                            if (protocolId == ProtocolId.ASYMMETRY) {
                                AppSession.beginBilateral(
                                    targetAttempts = targetAttempts,
                                    athleteId = athleteId,
                                    athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                                    markMovementStart = jumpSettings.markMovementStart,
                                )
                            } else {
                                AppSession.begin(
                                    protocolId,
                                    setup,
                                    athleteId,
                                    athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                                    targetAttempts = targetAttempts,
                                    markMovementStart = jumpSettings.markMovementStart,
                                )
                            }
                            AppSession.attachVideo(uri, VideoSource.IMPORTED)
                            navController.navigate("selector")
                        } finally {
                            pendingImport.close()
                            app.requestVideoUriReconciliation()
                        }
                    },
                    onRecord = { protocolId, setup, athleteId, targetAttempts ->
                        if (protocolId == ProtocolId.DROP_JUMP) {
                            setup.dropHeightCm?.let { jumpSettings.lastDropHeightCm = it }
                        }
                        if (protocolId == ProtocolId.ASYMMETRY) {
                            AppSession.beginBilateral(
                                targetAttempts = targetAttempts,
                                athleteId = athleteId,
                                athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                                markMovementStart = jumpSettings.markMovementStart,
                            )
                        } else {
                            AppSession.begin(
                                protocolId,
                                setup,
                                athleteId,
                                athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                                targetAttempts = targetAttempts,
                                markMovementStart = jumpSettings.markMovementStart,
                            )
                        }
                        navController.navigate(CAMERA_ROUTE)
                    },
                )
            }

            composable(
                route = JUMPS_GUIDE_ROUTE,
                arguments = listOf(
                    navArgument("protocol") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("side") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val initialProtocol = ProtocolId.fromStorageKey(entry.arguments?.getString("protocol"))
                    ?: ProtocolId.CMJ
                val selectedSide = MeasurementSide.fromStorageKey(entry.arguments?.getString("side"))
                JumpsGuideScreen(
                    initialProtocol = initialProtocol,
                    selectedSide = selectedSide,
                    markMovementStart = jumpSettings.markMovementStart,
                    onBack = { navController.popBackStack() },
                )
            }

            // Introducción de Ángulos: dueña del intento (atleta CONGELADO antes de abrir cámara o
            // selector), de la selección local y del único lanzamiento del picker. Vive fuera de la
            // barra inferior y nunca escribe en `AppSession`.
            composable(ANGLES_INTRO_ROUTE) { entry ->
                AnglesIntroDestination(
                    navController = navController,
                    entry = entry,
                    activeAthletes = activeAthletesOrNull,
                    globalSelectedAthleteId = selectedAthleteId,
                    multiFrameEnabled = angleMultiFrameSaveUiEnabled,
                    mobilityStore = app.mobilityEvaluationStore,
                    onMobilitySubScreenChanged = mobilityVisibility(entry),
                    onViewHistory = navController::openMobilityHistory,
                )
            }

            // Evaluación MANUAL de movilidad (3 pruebas medidas a mano, izquierda y derecha). No es
            // parte del editor de vídeo: no abre cámara, no toca `AppSession` ni el selector de
            // fotogramas. El roster y la selección llegan VIVOS desde aquí; la pantalla congela el
            // dueño (id + createdAt) al empezar y lo revalida antes de guardar.
            composable(ANGLES_MOBILITY_ROUTE) { entry ->
                MobilityScreen(
                    activeAthletes = activeAthletesOrNull,
                    selectedAthleteId = selectedAthleteId,
                    store = app.mobilityEvaluationStore,
                    onSubScreenChanged = mobilityVisibility(entry),
                    onViewHistory = navController::openMobilityHistory,
                    onAthleteSelected = { athleteId ->
                        navScope.launch {
                            app.selectedAthleteStore.select(app.athleteRepository, athleteId)
                        }
                    },
                    onOpenGuide = { test ->
                        navController.navigate(mobilityGuideRoute(test))
                    },
                    onBack = { navController.popBackStack() },
                )
            }

            // Misma pantalla desde la FICHA del atleta: el dueño llega fijado, la pantalla bloquea
            // el atleta (sin selector) y limita el historial a ese par exacto `id` + `createdAt`.
            composable(ATHLETE_MOBILITY_ROUTE) { entry ->
                val athleteId = entry.arguments?.getString("athleteId")?.toLongOrNull()
                if (athleteId == null || athleteId <= 0L) {
                    // Ruta incompleta: no se abre nada y se vuelve al origen.
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else {
                    MobilityScreen(
                        activeAthletes = activeAthletesOrNull,
                        selectedAthleteId = selectedAthleteId,
                        store = app.mobilityEvaluationStore,
                        onSubScreenChanged = mobilityVisibility(entry),
                        onViewHistory = navController::openMobilityHistory,
                        initialAthleteId = athleteId,
                        onOpenGuide = { test ->
                            navController.navigate(mobilityGuideRoute(test))
                        },
                        onBack = { navController.popBackStack() },
                    )
                }
            }

            composable(
                route = MOBILITY_GUIDE_ROUTE,
                arguments = listOf(
                    navArgument("test") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val initialTest = entry.arguments?.getString("test")
                    ?.let { raw -> MobilityTest.entries.firstOrNull { it.name == raw } }
                    ?: MobilityTest.ANKLE_LUNGE
                MobilityGuideScreen(
                    initialTest = initialTest,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(ANGLES_HELP_ROUTE) {
                AnglesHelpDestination(
                    navController = navController,
                    multiFrameEnabled = angleMultiFrameSaveUiEnabled,
                )
            }

            // Cámara PROPIA de Ángulos: no es la ruta `camera` (esa exige borrador y lleva al
            // selector de fotogramas). La petición congelada viaja en la ruta y el dueño real es el
            // ViewModel de la entrada de la introducción.
            composable(ANGLES_CAMERA_ROUTE) { entry ->
                AnglesCameraDestination(navController = navController, entry = entry)
            }

            // Editor manual de angulos sobre el video elegido en Home. La ruta solo TRANSPORTA la
            // identidad del video y del atleta: el ViewModel real abre su propio video (lease +
            // grant), persiste por la unica puerta transaccional y se cierra con la entrada de la
            // pila (`onCleared` -> `close`), sin borrar datos del atleta ni del video.
            composable(ANGLES_EDITOR_ROUTE) { entry ->
                val videoUri = entry.arguments?.getString(ANGLES_VIDEO_URI_ARG)
                val athleteId = entry.arguments?.getString(ANGLES_ATHLETE_ID_ARG)?.toLongOrNull()
                // 0 = analisis nuevo. Un id > 0 pide RECUPERAR esa raiz guardada una vez abierto el
                // video (la reapertura necesita indice y player reales, no puede ocurrir antes).
                val analysisId = entry.arguments?.getString(ANGLES_ANALYSIS_ID_ARG)?.toLongOrNull() ?: 0L
                if (videoUri.isNullOrBlank() || athleteId == null || athleteId <= 0L) {
                    // Ruta incompleta: no se abre video, no se escribe y se vuelve al origen.
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else {
                    val introBackStackEntry = remember(entry) {
                        runCatching { navController.getBackStackEntry(ANGLES_INTRO_ROUTE) }.getOrNull()
                    }
                    val introHandoffVm: AngleEntryHandoffViewModel? = if (analysisId == 0L && introBackStackEntry != null) {
                        androidx.lifecycle.viewmodel.compose.viewModel(
                            viewModelStoreOwner = introBackStackEntry,
                            factory = AngleEntryHandoffViewModel.Factory,
                        )
                    } else {
                        null
                    }
                    val launchExerciseContext = remember(introHandoffVm, analysisId) {
                        if (analysisId == 0L) introHandoffVm?.currentExerciseContext() ?: AngleEntryExerciseContext()
                        else AngleEntryExerciseContext()
                    }
                    val initialTemplateKey = rememberSaveable(analysisId) { launchExerciseContext.template.key }
                    val initialMobilityTestName = rememberSaveable(analysisId) { launchExerciseContext.mobilityTest?.name.orEmpty() }
                    val initialTemplate = AnglePlacementTemplate.fromKey(initialTemplateKey)
                    val mobilityContext = initialMobilityTestName.takeIf { it.isNotBlank() }?.let { raw ->
                        MobilityTest.entries.firstOrNull { it.name == raw }
                    }
                    var pendingMobilitySaveLeft by rememberSaveable(analysisId) { mutableStateOf<Double?>(null) }
                    var pendingMobilitySaveRight by rememberSaveable(analysisId) { mutableStateOf<Double?>(null) }

                    val angleDefaults = AngleEditorDefaults(
                        namePrefix = if (initialTemplate != AnglePlacementTemplate.FREE) {
                            stringResource(initialTemplate.titleRes)
                        } else {
                            stringResource(R.string.angle_default_name_prefix)
                        },
                        colorArgb = AngleColorPalette.first(),
                        colorPalette = AngleColorPalette,
                    )
                    // Una clave de sesion UUID por ANALISIS: se genera al entrar y se conserva
                    // (`rememberSaveable`) ante recreacion o muerte de proceso, de modo que un
                    // reintento de guardado siga siendo idempotente en el repositorio.
                    val analysisSessionKey = rememberSaveable { UUID.randomUUID().toString() }
                    val angleEditorViewModel: AngleEditorViewModel =
                        androidx.lifecycle.viewmodel.compose.viewModel(
                            factory = AngleEditorViewModel.factory(angleDefaults),
                        )
                    LaunchedEffect(angleEditorViewModel, videoUri, athleteId, analysisSessionKey) {
                        angleEditorViewModel.open(
                            AngleEditorRequest(
                                uri = videoUri,
                                athleteId = athleteId,
                                sessionKey = analysisSessionKey,
                            ),
                        )
                    }
                    val angleSaveState by angleEditorViewModel.saveState.collectAsStateWithLifecycle()
                    // Recuperacion de un analisis guardado: se intenta UNA vez, cuando el video ya
                    // esta listo (antes no hay frame confirmado que rehidratar). Un rechazo de
                    // compatibilidad deja el editor como analisis nuevo y no navega solo.
                    val angleVideoState by angleEditorViewModel.videoState.collectAsStateWithLifecycle()
                    // `remember` (no `rememberSaveable`) a proposito: al recrear la Activity se
                    // reinicia, y debe hacerlo. Tras una muerte de proceso el ViewModel tambien es
                    // nuevo y la reapertura tiene que ocurrir; tras una recreacion de configuracion
                    // el ViewModel SOBREVIVE y es el quien rechaza la repeticion por IDENTIDAD DE
                    // APERTURA (`openingAnalysisId`), sin releer Room ni pisar la edicion viva. La
                    // identidad persistida vigente (`savedAnalysisId`) puede ser ya otra raiz: la
                    // copia que «guardar como analisis nuevo» adopta tras un conflicto o una
                    // escritura sin verificar. Esta ruta sigue nombrando la de apertura, asi que
                    // reemitirla no puede releer el analisis original ni reemplazar el borrador
                    // pendiente ni los bindings de la copia; el ViewModel compara las dos
                    // identidades por separado. Guardar este booleano en el estado de la entrada
                    // dejaria sin reabrir el caso de muerte de proceso.
                    var angleReopenRequested by remember { mutableStateOf(false) }
                    LaunchedEffect(analysisId, angleVideoState, angleReopenRequested) {
                        if (!angleReopenRequested &&
                            analysisId > 0L &&
                            angleVideoState is AngleVideoState.Ready
                        ) {
                            angleReopenRequested = true
                            angleEditorViewModel.reopen(analysisId)
                        }
                    }
                    // Guardado verificado: la navegacion vuelve al origen (Home) con una pila
                    // coherente. Un conflicto, un borrado o un fallo NO navegan: la edicion sigue
                    // en pantalla con su mensaje.
                    LaunchedEffect(angleSaveState) {
                        if (angleSaveState is AngleSaveState.Saved) navController.popBackStack()
                    }
                    // Guardado multi-fotograma: se observa el estado REAL del ViewModel. La
                    // navegacion al detalle V2 ocurre SOLO cuando la transaccion ya termino y el
                    // `rootId` viene de `angle_analysis_v2_roots` (identidad de la tabla V2, no de
                    // `angle_analyses`). Un rechazo no navega, un id invalido tampoco: la sesion
                    // sigue en pantalla con sus fotogramas y su mensaje de fallo.
                    val multiFrameSaveState by angleEditorViewModel.multiFrameSaveState
                        .collectAsStateWithLifecycle()
                    AngleEditorScreen(
                        viewModel = angleEditorViewModel,
                        onCancel = { navController.popBackStack() },
                        angleMultiFrameSaveUiEnabled = angleMultiFrameSaveUiEnabled,
                        // Elegibilidad del workspace derivada SOLO de la ruta y del gate inyectado:
                        // esta entrada es un análisis NUEVO (`analysisId == 0`), nunca una reapertura.
                        // No se consultan ids guardados/abiertos del ViewModel.
                        workspaceRequested = angleWorkspaceEligible(
                            gateEnabled = angleMultiFrameSaveUiEnabled,
                            routeAnalysisId = analysisId,
                        ),
                        initialTemplate = initialTemplate,
                        mobilityContext = mobilityContext,
                        onConfirmMobilitySave = { left, right ->
                            pendingMobilitySaveLeft = left
                            pendingMobilitySaveRight = right
                        },
                    )
                    AngleSaveCompletion(
                        state = multiFrameSaveState,
                        test = mobilityContext,
                        left = pendingMobilitySaveLeft,
                        right = pendingMobilitySaveRight,
                        saveMobility = { rootId, reading ->
                            app.database.saveAngleMobility(rootId, athleteId, analysisSessionKey, reading)
                        },
                        openAnalysis = { rootId ->
                            navController.navigate(anglesV2SavedDetailRoute(rootId)) {
                                popUpTo(ANGLES_EDITOR_ROUTE) { inclusive = true }
                            }
                        },
                    )
                }
            }

            composable(ANGLES_SAVED_DETAIL_ROUTE) { entry ->
                val analysisId = entry.arguments?.getString(ANGLES_ANALYSIS_ID_ARG)?.toLongOrNull()
                if (analysisId == null || analysisId <= 0L) {
                    // Sin id guardado no hay nada que consultar: no se escribe y se vuelve al origen.
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else {
                    val savedDetailViewModel: com.openjump.app.ui.angles.AngleSavedDetailViewModel =
                        androidx.lifecycle.viewmodel.compose.viewModel(
                            factory = com.openjump.app.ui.angles.AngleSavedDetailViewModel.factory(),
                        )
                    // Solo datos: esta pantalla no abre video, no dibuja geometria y no recrea el
                    // editor. Por el contrato D2 tampoco ofrece editar: un analisis legacy sin
                    // imagen anotada se consulta y no reabre el video original.
                    com.openjump.app.ui.angles.AngleSavedDetailScreen(
                        analysisId = analysisId,
                        viewModel = savedDetailViewModel,
                        onBack = { navController.popBackStack() },
                    )
                }
            }

            composable(ANGLES_V2_SAVED_DETAIL_ROUTE) { entry ->
                val rootId = entry.arguments?.getString(ANGLES_V2_ROOT_ID_ARG)?.toLongOrNull()
                if (rootId == null || rootId <= 0L) {
                    // Sin id de raiz V2 no hay nada que consultar: no se escribe y se vuelve al origen.
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else {
                    val v2DetailViewModel: com.openjump.app.ui.angles.AngleV2SavedDetailViewModel =
                        androidx.lifecycle.viewmodel.compose.viewModel(
                            factory = com.openjump.app.ui.angles.AngleV2SavedDetailViewModel.factory(),
                        )
                    // Solo consulta: todos los fotogramas en orden, su imagen anotada verificada y sus
                    // marcas. No abre video, no edita, no borra y no comparte (eso sera otro slice).
                    com.openjump.app.ui.angles.AngleV2SavedDetailScreen(
                        rootId = rootId,
                        viewModel = v2DetailViewModel,
                        onBack = { navController.popBackStack() },
                    )
                }
            }

            composable("history/evaluation/{ownerId}/{ownerCreatedAt}/{evaluationId}") { entry ->
                val ownerId = entry.arguments?.getString("ownerId")?.toLongOrNull()
                val createdAt = entry.arguments?.getString("ownerCreatedAt")?.toLongOrNull()
                val uuid = entry.arguments?.getString("evaluationId")
                if (ownerId == null || createdAt == null || uuid == null) {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else {
                    // An archived athlete can still be consulted. Repeating requires an active athlete.
                    val roster by remember(app, ownerId, createdAt) {
                        app.athleteRepository.observeById(ownerId).map { athlete ->
                            listOfNotNull(athlete?.takeIf { it.createdAt == createdAt })
                        }
                    }.collectAsStateWithLifecycle(initialValue = null)
                    MobilityScreen(
                        activeAthletes = roster,
                        selectedAthleteId = ownerId,
                        initialAthleteId = ownerId,
                        initialLaunch = MobilitySubScreenLaunch.OpenDetail(uuid),
                        store = app.mobilityEvaluationStore,
                        onExitToParent = { navController.popBackStack() },
                        onBack = { navController.popBackStack() },
                    )
                }
            }

            composable(HISTORY_ROUTE) {
                val ownerId = it.savedStateHandle.get<Long>("historyAthlete")
                val exercise = it.savedStateHandle.get<String>("historyExercise").orEmpty()
                HistoryScreen(
                    scrollToTopRequests = historyReselections,
                    initialFilters = if (ownerId == null) HistoryFilters() else HistoryFilters(
                        athleteId = ownerId, family = HistoryFamily.ANGLE, protocolOrExercise = exercise,
                    ),
                    onBack = if (ownerId == null) null else ({ navController.popBackStack() }),
                    onOpenEvaluation = { evaluation ->
                        val owner = evaluation.owner
                        navController.navigate("history/evaluation/${owner.athleteId}/${owner.athleteCreatedAt}/${evaluation.id}")
                    },
                    coachMode = mode == ExperienceMode.COACH,
                    onMeasurementSelected = { navController.navigate("measurement/$it") },
                    onEncoderSessionSelected = { navController.navigate("encoder/session/$it") },
                    // Una fila legacy abre SU detalle guardado, que consulta la raiz persistida sin
                    // abrir video; editar sobre el video se decide alli. El guard por fuente es
                    // deliberado: `angles/saved/{id}` resuelve ids de `angle_analyses`, asi que un id
                    // de `angle_analysis_v2_roots` (mismo numero, otra tabla) no debe llegar nunca.
                    onAngleAnalysisSelected = { entry ->
                        if (entry.source == AngleHistorySource.LEGACY) {
                            navController.navigate(anglesSavedDetailRoute(entry.id))
                        }
                    },
                    // Identidad diferenciada: el detalle V2 (imagenes anotadas, sin video ni
                    // edicion) tiene su propia ruta y su propio ViewModel. La fila multi-fotograma
                    // NO puede reutilizar la ruta legacy ni su ViewModel: los ids de
                    // `angle_analysis_v2_roots` y `angle_analyses` son secuencias independientes.
                    onAngleMultiFrameSelected = { entry ->
                        if (entry.source == AngleHistorySource.MULTI_FRAME) {
                            navController.navigate(anglesV2SavedDetailRoute(entry.id))
                        }
                    },
                )
            }

            composable(PEOPLE_ROUTE) {
                val personalAthleteId = personalProfileAthleteId(activeAthletes, selectedAthleteId)
                if (mode == ExperienceMode.PERSONAL && personalAthleteId != null) {
                    com.openjump.app.ui.athletes.AthleteProfileScreen(
                        athleteId = personalAthleteId,
                        personalMode = true,
                        onBack = { navController.popBackStack() },
                        onEdit = { navController.navigate(athleteEditRoute(personalAthleteId)) },
                        onMeasurementSelected = { navController.navigate("measurement/$it") },
                        onEncoderSelected = { navController.navigate("encoder/session/$it") },
                        onAngleSelected = { navController.navigate(anglesSavedDetailRoute(it)) },
                        onAngleV2Selected = { navController.navigate(anglesV2SavedDetailRoute(it)) },
                        onRecordsSelected = { navController.navigate("athlete/$personalAthleteId/records") },
                        onProgressSelected = { navController.navigate("athlete/$personalAthleteId/progress") },
                        onMobilitySelected = { navController.navigate(athleteMobilityRoute(personalAthleteId)) },
                        onLoadVelocityProfileSelected = { navController.navigate("encoder/lvp/$personalAthleteId") },
                    )
                } else if (mode == ExperienceMode.PERSONAL) {
                    AthletesScreen(
                        viewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = AthletesViewModel.Factory),
                        onBack = { navController.popBackStack() },
                        onAthleteSelected = { navController.navigate("athlete/$it") },
                        onAthleteEdit = { navController.navigate(athleteEditRoute(it)) },
                        onCompare = { navController.navigate(COMPARISON_ROUTE) },
                    )
                } else {
                    val teamViewModel: com.openjump.app.ui.people.TeamHubViewModel =
                        androidx.lifecycle.viewmodel.compose.viewModel(factory = com.openjump.app.ui.people.TeamHubViewModel.Factory)
                    val teamRecent by teamViewModel.recentActivity.collectAsStateWithLifecycle()
                    val teamAthletesCount by teamViewModel.activeAthletesCount.collectAsStateWithLifecycle()
                    val teamGroupsCount by teamViewModel.activeGroupsCount.collectAsStateWithLifecycle()
                    TeamHubScreen(
                        onAthletes = { navController.navigate(ATHLETES_ROUTE) },
                        onGroups = { navController.navigate(GROUPS_ROUTE) },
                        onTesting = { navController.navigate(TESTING_ROUTE) },
                        onComparison = { navController.navigate(COMPARISON_ROUTE) },
                        mode = mode,
                        onModeSelected = app.experienceModeStore::set,
                        recentActivity = teamRecent,
                        onMeasurementSelected = { navController.navigate("measurement/$it") },
                        onEncoderSelected = { navController.navigate("encoder/session/$it") },
                        activeAthletesCount = teamAthletesCount,
                        activeGroupsCount = teamGroupsCount,
                    )
                }
            }

            composable(ONBOARDING_ROUTE) {
                OnboardingScreen(
                    app = app,
                    activeAthletes = activeAthletes,
                    athletesLoading = athletesLoading,
                    selectedAthleteId = selectedAthleteId,
                    replay = true,
                    onClose = { navController.popBackStack() },
                )
            }

            composable(SETTINGS_ROUTE) {
                SettingsScreen(
                    onPrivacySelected = { navController.navigate(PRIVACY_ROUTE) },
                    onAboutSelected = { navController.navigate(ABOUT_ROUTE) },
                    onUnitsSelected = { navController.navigate(UNITS_ROUTE) },
                    onOnboardingSelected = { navController.navigate(ONBOARDING_ROUTE) },
                    onTryDemoJump = launchDemoJump.takeIf { activeAthletes.isNotEmpty() },
                    onTryDemoEncoder = launchDemoEncoder.takeIf { activeAthletes.isNotEmpty() },
                )
            }

            composable(PRIVACY_ROUTE) {
                PrivacyPolicyScreen(onBack = { navController.popBackStack() })
            }

            composable(ABOUT_ROUTE) {
                AboutScreen(
                    onBack = { navController.popBackStack() },
                    onPrivacySelected = { navController.navigate(PRIVACY_ROUTE) },
                    onLicenseSelected = { navController.navigate(LICENSE_ROUTE) },
                )
            }

            composable(LICENSE_ROUTE) {
                LicenseScreen(onBack = { navController.popBackStack() })
            }

            composable(UNITS_ROUTE) {
                UnitPreferencesScreen(onBack = { navController.popBackStack() })
            }

            composable("$TESTING_ROUTE?groupId={groupId}") { entry ->
                val groupId = entry.arguments?.getString("groupId")?.toLongOrNull()
                TestingScreen(
                    viewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = TestingViewModel.Factory),
                    groupId = groupId,
                    onBack = { navController.popBackStack() },
                    onSessionSelected = { navController.navigate("$TESTING_ROUTE/$it") },
                )
            }

            composable("$TESTING_ROUTE/{sessionId}") { entry ->
                val sessionId = entry.arguments?.getString("sessionId")?.toLongOrNull()
                if (sessionId == null || sessionId <= 0L) {
                    UnknownMeasurement(onBack = { navController.popBackStack() })
                } else {
                    TestingRunnerScreen(
                        sessionId = sessionId,
                        viewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = TestingViewModel.Factory),
                        onBack = { navController.popBackStack() },
                        onMeasure = { session, participant, rosterIds ->
                            if (session.family == TestingFamily.JUMP.name) {
                                ProtocolCatalog.find(session.protocolId)?.let { definition ->
                                    AppSession.begin(
                                        definition.id,
                                        ProtocolSetup(MeasurementSide.fromStorageKey(session.side), session.dropHeightCm),
                                        participant.participant.athleteId,
                                        session.id,
                                        rosterIds,
                                        activeAthletes.anthropometricsSnapshotFor(
                                            participant.participant.athleteId,
                                        ),
                                        markMovementStart = jumpSettings.markMovementStart,
                                    )
                                    navController.navigate(CAMERA_ROUTE)
                                }
                            } else {
                                runCatching {
                                    EncoderExercise.valueOf(requireNotNull(session.exercise))
                                }.getOrNull()?.let { exercise ->
                                    AppSession.beginEncoder(
                                        com.openjump.app.encoder.EncoderSetup(exercise, requireNotNull(session.loadKg)),
                                        session.plateDiameterCm ?: encoderSettings.defaultPlateDiameterCm,
                                        participant.participant.athleteId,
                                        session.id,
                                        rosterIds,
                                    )
                                    navController.navigate(CAMERA_ROUTE)
                                }
                            }
                        },
                    )
                }
            }

            composable(COMPARISON_ROUTE) { entry ->
                val comparisonViewModel: com.openjump.app.ui.comparison.ComparisonViewModel =
                    androidx.lifecycle.viewmodel.compose.viewModel(
                        viewModelStoreOwner = entry,
                        factory = com.openjump.app.ui.comparison.ComparisonViewModel.Factory,
                    )
                ComparisonScreen(
                    viewModel = comparisonViewModel,
                    onBack = { navController.popBackStack() },
                    onCompare = { navController.navigate(COMPARISON_RESULTS_ROUTE) },
                )
            }

            composable(COMPARISON_RESULTS_ROUTE) { entry ->
                val comparisonEntry = remember(entry) { navController.getBackStackEntry(COMPARISON_ROUTE) }
                val comparisonViewModel: com.openjump.app.ui.comparison.ComparisonViewModel =
                    androidx.lifecycle.viewmodel.compose.viewModel(
                        viewModelStoreOwner = comparisonEntry,
                        factory = com.openjump.app.ui.comparison.ComparisonViewModel.Factory,
                    )
                ComparisonScreen(
                    viewModel = comparisonViewModel,
                    results = true,
                    onBack = { navController.popBackStack() },
                    onEdit = { navController.popBackStack() },
                )
            }

            composable(GROUPS_ROUTE) {
                GroupsScreen(
                    viewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = GroupsViewModel.Factory),
                    onBack = { navController.popBackStack() },
                    onGroupSelected = { navController.navigate("group/$it") },
                )
            }

            composable(ATHLETES_ROUTE) {
                AthletesScreen(
                    viewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = AthletesViewModel.Factory),
                    onBack = { navController.popBackStack() },
                    onAthleteSelected = { navController.navigate("athlete/$it") },
                    onAthleteEdit = { navController.navigate(athleteEditRoute(it)) },
                    onCompare = { navController.navigate(COMPARISON_ROUTE) },
                )
            }

            composable("group/{groupId}") { entry ->
                val groupId = entry.arguments?.getString("groupId")?.toLongOrNull()
                if (groupId == null || groupId <= 0L) {
                    UnknownMeasurement(onBack = { navController.popBackStack() })
                } else {
                    GroupDetailScreen(
                        groupId = groupId,
                        viewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = GroupsViewModel.Factory),
                        onBack = { navController.popBackStack() },
                        onAthleteSelected = { navController.navigate("athlete/$it") },
                        onTesting = { navController.navigate("$TESTING_ROUTE?groupId=$it") },
                    )
                }
            }

            composable(ATHLETE_PROGRESS_ROUTE) { entry ->
                val athleteId = entry.arguments?.getString("athleteId")?.toLongOrNull()
                if (athleteId == null || athleteId <= 0L) {
                    UnknownMeasurement(onBack = { navController.popBackStack() })
                } else {
                    ProgressScreen(
                        athleteId = athleteId,
                        onBack = { navController.popBackStack() },
                        onMeasurementSelected = { id, ordinal ->
                            navController.navigate(if (ordinal == null) "measurement/$id" else "measurement/$id/attempt/$ordinal")
                        },
                        onEncoderSelected = { navController.navigate("encoder/session/$it") },
                        onLoadVelocityProfile = { ex -> navController.navigate("encoder/lvp/$athleteId?exercise=${ex.name}") },
                    )
                }
            }

            composable(ATHLETE_RECORDS_ROUTE) { entry ->
                val athleteId = entry.arguments?.getString("athleteId")?.toLongOrNull()
                if (athleteId == null || athleteId <= 0L) {
                    UnknownMeasurement(onBack = { navController.popBackStack() })
                } else {
                    PersonalRecordsScreen(
                        athleteId = athleteId,
                        onBack = { navController.popBackStack() },
                        onMeasurementSelected = { id, ordinal ->
                            navController.navigate(if (ordinal == null) "measurement/$id" else "measurement/$id/attempt/$ordinal")
                        },
                    )
                }
            }

            composable("athlete/{athleteId}/edit") { entry ->
                val athleteId = entry.arguments?.getString("athleteId")?.toLongOrNull()
                if (athleteId == null || athleteId <= 0L) {
                    UnknownMeasurement(onBack = { navController.popBackStack() })
                } else {
                    com.openjump.app.ui.athletes.AthleteEditScreen(
                        athleteId = athleteId,
                        personalMode = mode == ExperienceMode.PERSONAL &&
                            personalProfileAthleteId(activeAthletes, selectedAthleteId) == athleteId,
                        onBack = { navController.popBackStack() },
                        onDeleted = {
                            navScope.launch { app.selectedAthleteStore.resolve(app.athleteRepository) }
                            navController.navigateTopLevel(PEOPLE_ROUTE)
                        },
                    )
                }
            }

            composable("athlete/{athleteId}") { entry ->
                val athleteId = entry.arguments?.getString("athleteId")?.toLongOrNull()
                if (athleteId == null || athleteId <= 0L) {
                    UnknownMeasurement(onBack = { navController.popBackStack() })
                } else {
                    com.openjump.app.ui.athletes.AthleteProfileScreen(
                        athleteId = athleteId,
                        onBack = { navController.popBackStack() },
                        onEdit = { navController.navigate(athleteEditRoute(athleteId)) },
                        onMeasurementSelected = { navController.navigate("measurement/$it") },
                        onEncoderSelected = { navController.navigate("encoder/session/$it") },
                        onAngleSelected = { navController.navigate(anglesSavedDetailRoute(it)) },
                        onAngleV2Selected = { navController.navigate(anglesV2SavedDetailRoute(it)) },
                        onRecordsSelected = { navController.navigate("athlete/$athleteId/records") },
                        onProgressSelected = { navController.navigate("athlete/$athleteId/progress") },
                        onMobilitySelected = { navController.navigate(athleteMobilityRoute(athleteId)) },
                        onLoadVelocityProfileSelected = { navController.navigate("encoder/lvp/$athleteId") },
                    )
                }
            }

            composable(
                route = ENCODER_SETUP_ROUTE,
                arguments = listOf(
                    navArgument("exercise") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val initialExercise = entry.arguments?.getString("exercise")
                    ?.let { raw -> runCatching { EncoderExercise.valueOf(raw) }.getOrNull() }
                val hasAnyEncodersOrNull by remember(app) { app.encoderRepository.hasAnySessions() }
                    .collectAsStateWithLifecycle(initialValue = null)
                val showEncoderDemoInSetup = hasAnyEncodersOrNull == false
                EncoderSetupScreen(
                    onBack = { navController.popBackStack() },
                    onHowItWorks = { navController.navigate("encoder/methodology") },
                    activeAthletes = activeAthletes,
                    athletesLoading = athletesLoading,
                    selectedAthleteId = selectedAthleteId,
                    onAthleteSelected = { athleteId ->
                        navScope.launch { app.selectedAthleteStore.select(app.athleteRepository, athleteId) }
                    },
                    onImport = { uri, setup, athleteId ->
                        AppSession.beginEncoder(setup, encoderSettings.defaultPlateDiameterCm, athleteId)
                        AppSession.attachVideo(uri, VideoSource.IMPORTED)
                        navController.navigate("selector")
                    },
                    onRecord = { setup, athleteId ->
                        AppSession.beginEncoder(setup, encoderSettings.defaultPlateDiameterCm, athleteId)
                        navController.navigate(CAMERA_ROUTE)
                    },
                    onLive = { setup, athleteId ->
                        AppSession.beginEncoder(setup, encoderSettings.defaultPlateDiameterCm, athleteId)
                        navController.navigate(ENCODER_LIVE_ROUTE)
                    },
                    onTryDemoEncoder = if (showEncoderDemoInSetup) {
                        { athleteId -> launchDemoEncoderForAthlete(athleteId, EncoderExample.SQUAT) }
                    } else null,
                    onTryDemoPullUp = { athleteId -> launchDemoEncoderForAthlete(athleteId, EncoderExample.PULL_UP) },
                    onEncoderSessionSelected = { navController.navigate("encoder/session/$it") },
                    initialExercise = initialExercise,
                )
            }

            composable(ENCODER_LIVE_ROUTE) {
                if (!TransientSessionPolicy.canOpenEncoderResult(encoderDraft != null)) {
                    ExpiredSession(onHome = { navController.popBackStack(HOME_ROUTE, false) })
                } else {
                    LiveEncoderScreen(
                        onBack = { navController.popBackStack() },
                        onOpenFullAnalysis = { navController.navigate("encoder/result") },
                    )
                }
            }

            composable(
                route = "encoder/lvp/{athleteId}?exercise={exercise}",
                arguments = listOf(
                    navArgument("exercise") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val athleteId = entry.arguments?.getString("athleteId")?.toLongOrNull()
                val initialExercise = entry.arguments?.getString("exercise")
                    ?.let { raw -> runCatching { EncoderExercise.valueOf(raw) }.getOrNull() }
                if (athleteId == null || athleteId <= 0L) {
                    UnknownMeasurement(onBack = { navController.popBackStack() })
                } else {
                    LoadVelocityProfileScreen(
                        athleteId = athleteId,
                        initialExercise = initialExercise,
                        onBack = { navController.popBackStack() },
                        onEncoderSessionSelected = { navController.navigate("encoder/session/$it") },
                        onRecordNewLoad = { ex -> navController.navigate("encoder/setup?exercise=${ex.name}") },
                    )
                }
            }

            composable("encoder/methodology") {
                EncoderMethodologyScreen(onBack = { navController.popBackStack() })
            }

            composable("protocol/{protocolId}") { entry ->
                val definition = ProtocolCatalog.find(entry.arguments?.getString("protocolId"))
                if (definition == null) {
                    UnknownProtocol(onBack = { navController.popBackStack() })
                } else {
                    val hasAnyJumpsOrNull by remember(app) { app.repository.hasAnyMeasurements() }
                        .collectAsStateWithLifecycle(initialValue = null)
                    val showJumpDemoInSetup = hasAnyJumpsOrNull == false
                    ProtocolSetupScreen(
                        definition = definition,
                        onBack = { navController.popBackStack() },
                        activeAthletes = activeAthletes,
                        athletesLoading = athletesLoading,
                        selectedAthleteId = selectedAthleteId,
                        onAthleteSelected = { athleteId ->
                            navScope.launch { app.selectedAthleteStore.select(app.athleteRepository, athleteId) }
                        },
                        markMovementStart = jumpSettings.markMovementStart,
                        initialDropHeightCm = jumpSettings.lastDropHeightCm,
                        onTryDemoJump = launchDemoJumpForAthlete.takeIf { definition.id == ProtocolId.CMJ && showJumpDemoInSetup },
                        onManualHorizontalDistance = if (definition.id == ProtocolId.HORIZONTAL) {
                            { distanceMeters, athleteId ->
                                AppSession.beginManualHorizontal(
                                    distanceMeters = distanceMeters,
                                    athleteId = athleteId,
                                    athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                                )
                                navController.navigate("result")
                            }
                        } else null,
                        onImport = { uri, setup, athleteId, targetAttempts ->
                            if (definition.id == ProtocolId.DROP_JUMP) {
                                setup.dropHeightCm?.let { jumpSettings.lastDropHeightCm = it }
                            }
                            val pendingImport = app.videoUriGrantReconciler.registerOwner(setOf(uri.toString()))
                            try {
                                if (definition.id == ProtocolId.ASYMMETRY) {
                                    AppSession.beginBilateral(
                                        targetAttempts = targetAttempts,
                                        athleteId = athleteId,
                                        athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                                        markMovementStart = jumpSettings.markMovementStart,
                                    )
                                } else {
                                    AppSession.begin(
                                        definition.id,
                                        setup,
                                        athleteId,
                                        athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                                        targetAttempts = targetAttempts,
                                        markMovementStart = jumpSettings.markMovementStart,
                                    )
                                }
                                AppSession.attachVideo(uri, VideoSource.IMPORTED)
                                navController.navigate("selector")
                            } finally {
                                pendingImport.close()
                                app.requestVideoUriReconciliation()
                            }
                        },
                        onRecord = { setup, athleteId, targetAttempts ->
                            if (definition.id == ProtocolId.DROP_JUMP) {
                                setup.dropHeightCm?.let { jumpSettings.lastDropHeightCm = it }
                            }
                            if (definition.id == ProtocolId.ASYMMETRY) {
                                AppSession.beginBilateral(
                                    targetAttempts = targetAttempts,
                                    athleteId = athleteId,
                                    athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                                    markMovementStart = jumpSettings.markMovementStart,
                                )
                            } else {
                                AppSession.begin(
                                    definition.id,
                                    setup,
                                    athleteId,
                                    athleteAnthropometrics = activeAthletes.anthropometricsSnapshotFor(athleteId),
                                    targetAttempts = targetAttempts,
                                    markMovementStart = jumpSettings.markMovementStart,
                                )
                            }
                            navController.navigate(CAMERA_ROUTE)
                        },
                    )
                }
            }

            composable(CAMERA_ROUTE) {
                if (!TransientSessionPolicy.canOpenCamera(draft != null, encoderDraft != null)) {
                    ExpiredSession(onHome = { navController.popBackStack(HOME_ROUTE, false) })
                } else {
                    val guidance = when {
                        encoderDraft != null -> stringResource(R.string.camera_guidance_encoder)
                        else -> stringResource(
                            ProtocolGuidanceCatalog.forProtocol(requireNotNull(draft).protocolId)?.cameraCue
                                ?: R.string.camera_capture_vertical,
                        )
                    }
                    CameraScreen(
                        onSaved = { uri, stoppedAt ->
                            recordedVideoStopElapsedMs = stoppedAt
                            AppSession.attachVideo(uri, VideoSource.RECORDED)
                            navController.navigate("selector") {
                                popUpTo(CAMERA_ROUTE) { inclusive = true }
                            }
                        },
                        onBack = { navController.popBackStack() },
                        captureGuidance = guidance,
                        jumpFlowStep = if (encoderDraft == null) JumpFlowStep.VIDEO else null,
                        onImportVideo = { uri ->
                            // Alternativa desde el propio error de cámara (F-032): se
                            // registra el grant del vídeo elegido y se sigue al selector
                            // como si se hubiera grabado.
                            val pendingImport = app.videoUriGrantReconciler.registerOwner(setOf(uri.toString()))
                            try {
                                AppSession.attachVideo(uri, VideoSource.IMPORTED)
                                navController.navigate("selector") {
                                    popUpTo(CAMERA_ROUTE) { inclusive = true }
                                }
                            } finally {
                                pendingImport.close()
                                app.requestVideoUriReconciliation()
                            }
                        },
                    )
                }
            }

            composable("selector") {
                if (!TransientSessionPolicy.canOpenSelector(draft != null, encoderDraft != null, videoUri != null)) {
                    ExpiredSession(onHome = { navController.popBackStack(HOME_ROUTE, false) })
                } else {
                    FrameSelectorScreen(
                        recordedVideoStopElapsedMs = recordedVideoStopElapsedMs,
                        recordFeedback = pendingRecords.takeIf { currentRoute == "selector" }.orEmpty(),
                        onRecordFeedbackConsumed = { pendingRecords = emptyList() },
                        onBack = { navController.popBackStack() },
                        onCompute = {
                            navController.navigate(if (encoderDraft != null) "encoder/result" else "result")
                        },
                    )
                }
            }

            composable("encoder/result") {
                if (!TransientSessionPolicy.canOpenEncoderResult(encoderDraft != null)) {
                    ExpiredSession(onHome = { navController.popBackStack(HOME_ROUTE, false) })
                } else {
                    EncoderResultScreen(
                        onHome = {
                            AppSession.reset()
                            navController.popBackStack(HOME_ROUTE, false)
                        },
                        onCorrect = { navController.popBackStack() },
                        onDiscard = {
                            val testingId = AppSession.encoderDraft.value?.testingSessionId
                            AppSession.reset()
                            if (testingId != null) navController.popBackStack("$TESTING_ROUTE/$testingId", false)
                            else navController.popBackStack(HOME_ROUTE, false)
                        },
                        athleteName = encoderDraft?.athleteId?.let(athleteNamesById::get),
                        onSaved = {
                            val testingId = AppSession.encoderDraft.value?.testingSessionId
                            AppSession.reset()
                            if (testingId != null) navController.popBackStack("$TESTING_ROUTE/$testingId", false)
                            else navController.popBackStack(HOME_ROUTE, false)
                        },
                    )
                }
            }

            composable("encoder/session/{sessionId}") { entry ->
                val sessionId = entry.arguments?.getString("sessionId")?.toLongOrNull()
                if (sessionId == null || sessionId <= 0L) {
                    UnknownMeasurement(onBack = { navController.popBackStack() })
                } else {
                    SavedEncoderResultScreen(
                        sessionId = sessionId,
                        onBack = { navController.popBackStack() },
                        onDeleted = { navController.popBackStack() },
                    )
                }
            }

            composable("result") {
                if (!TransientSessionPolicy.canOpenJumpResult(draft != null)) {
                    ExpiredSession(onHome = { navController.popBackStack(HOME_ROUTE, false) })
                } else {
                    ResultScreen(
                        onHome = { navController.popBackStack(HOME_ROUTE, false) },
                        onCorrect = { navController.popBackStack() },
                        onSaved = { records ->
                            if (records.isNotEmpty()) pendingRecords = records
                            val continuation = bilateralContinuationTarget(AppSession.bilateral.value != null)
                            if (continuation != null) {
                                // Per-attempt continuation: no Room id exists yet, the
                                // bilateral session stays open for the next side.
                                navController.popBackStack(continuation, false)
                            } else if (AppSession.prepareNextSeriesAttempt()) {
                                navController.popBackStack("selector", false)
                            } else {
                                val testingId = AppSession.draft.value?.testingSessionId
                                completedSeriesFeedback = if (testingId == null) AppSession.completedSeriesFeedback() else null
                                AppSession.reset()
                                if (testingId != null) navController.popBackStack("$TESTING_ROUTE/$testingId", false)
                                else navController.popBackStack(HOME_ROUTE, false)
                            }
                        },
                        // F-004: final bilateral save lands on the persisted detail.
                        // Reset runs only after the Room commit, on the success path:
                        // failure keeps the session and the retry UI. The shared
                        // production router pops jumps/protocol/selector/result so
                        // Back from the detail lands on Home. No record banner is
                        // queued here: the detail already shows the records and a
                        // lingering pendingRecords would surface stale on next Home.
                        onBilateralSaved = { id, _ ->
                            navController.navigateBilateralFinalSave(id)
                        },
                        athleteName = draft?.athleteId?.let(athleteNamesById::get),
                    )
                }
            }

            composable("measurement/{assessmentId}/attempt/{ordinal}") { entry ->
                val assessmentId = entry.arguments?.getString("assessmentId")?.toLongOrNull()
                val ordinal = entry.arguments?.getString("ordinal")?.toIntOrNull()
                if (assessmentId == null || assessmentId <= 0L || ordinal == null || ordinal < 0) {
                    UnknownMeasurement(onBack = { navController.popBackStack() })
                } else {
                    SavedBilateralResultRoute(
                        assessmentId = assessmentId,
                        attemptOrdinal = ordinal,
                        onBack = { navController.popBackStack() },
                    )
                }
            }

            composable("measurement/{assessmentId}") { entry ->
                val assessmentId = entry.arguments?.getString("assessmentId")?.toLongOrNull()
                if (assessmentId == null || assessmentId <= 0L) {
                    UnknownMeasurement(onBack = { navController.popBackStack() })
                } else {
                    SavedMeasurementDispatch(
                        assessmentId = assessmentId,
                        onBack = { navController.popBackStack() },
                        onDeleted = { navController.popBackStack() },
                        onAttemptSelected = { ordinal -> navController.navigate("measurement/$assessmentId/attempt/$ordinal") },
                    )
                }
            }

            // --- Flujo F-V-P experimental (fuera de la barra inferior) ---------------------------
            // Las rutas siguen registradas para no romper la restauracion de una pila antigua,
            // pero con el flag OFF ninguna compone pantalla ni crea su ViewModel: el guard poda a
            // Home. En debug/demo el comportamiento es el de siempre.

            composable(FVP_SETUP_ROUTE) {
                FvpAccessGate(fvpProfileEnabled, { navController.popBackStack(HOME_ROUTE, false) }) {
                    val flow = requireNotNull(fvpFlowViewModel)
                    // A3: mientras la reconciliacion esta PENDIENTE no se compone el formulario. Sembrar
                    // los campos con una sesion todavia sin adoptar dejaria el paso 1 vacio aunque la
                    // restauracion se completase un instante despues: se muestra carga no interactiva.
                    if (fvpReconciliationPending) {
                        FvpRecoveryPendingBody()
                    } else {
                        FvpSetupScreen(
                            flowViewModel = flow,
                            activeAthletes = activeAthletes,
                            athletesLoading = athletesLoading,
                            selectedAthleteId = selectedAthleteId,
                            onAthleteSelected = { athleteId ->
                                navScope.launch { app.selectedAthleteStore.select(app.athleteRepository, athleteId) }
                            },
                            onBack = { navController.popBackStack() },
                            onContinue = {
                                val sessionKey = FvpDraftSession.draft.value?.sessionKey
                                val restore = sessionKey != null && sessionKey == savedFvpConditionsSession
                                if (!restore) navController.clearBackStack(FVP_CONDITIONS_ROUTE)
                                navController.navigate(FVP_CONDITIONS_ROUTE) { restoreState = restore }
                            },
                            onHistory = { navController.navigate(FVP_HISTORY_ROUTE) },
                        )
                    }
                }
            }

            composable(FVP_CONDITIONS_ROUTE) {
                FvpAccessGate(fvpProfileEnabled, { navController.popBackStack(HOME_ROUTE, false) }) {
                    val flow = requireNotNull(fvpFlowViewModel)
                    // A3: PENDIENTE manda sobre el guard de sesion: sin la reconciliacion resuelta el
                    // borrador aun no esta adoptado, y declarar caducidad aqui seria un veredicto falso
                    // sobre una restauracion en curso. Tampoco se calcula ni se guarda.
                    if (fvpReconciliationPending) {
                        FvpRecoveryPendingBody()
                    } else if (!FvpSessionPolicy.canOpenConditions(fvpDraft != null)) {
                        ExpiredSession(
                            onHome = { navController.popBackStack(HOME_ROUTE, false) },
                            // Un payload que no se pudo recuperar se dice como tal; nunca se inventa un
                            // borrador ni se presenta como una caducidad cualquiera (D6).
                            recoveryMessage = fvpRecoveryNoticeText(fvpRecoveryNotice),
                        )
                    } else {
                        FvpConditionsScreen(
                            flowViewModel = flow,
                            onBack = {
                                if (navController.previousBackStackEntry?.destination?.route == FVP_SETUP_ROUTE) {
                                    savedFvpConditionsSession = FvpDraftSession.draft.value?.sessionKey
                                    navController.popBackStack(FVP_SETUP_ROUTE, inclusive = false, saveState = true)
                                } else {
                                    // Duplicar desde un guardado no tiene Setup detras: vuelve a su
                                    // origen, sin inventar una entrada ni reutilizar otra sesion.
                                    navController.popBackStack()
                                }
                            },
                            onCalculate = { navController.navigate(FVP_LIVE_RESULT_ROUTE) },
                        )
                    }
                }
            }

            composable(FVP_HISTORY_ROUTE) {
                FvpAccessGate(fvpProfileEnabled, { navController.popBackStack(HOME_ROUTE, false) }) {
                    FvpHistoryScreen(
                        athleteId = selectedAthleteId,
                        onBack = { navController.popBackStack() },
                        onOpen = { navController.navigate(fvpSavedResultRoute(it)) },
                        // Nombre del atleta SELECCIONADO solo como contexto de la lista; el resultado
                        // guardado resuelve su propio atleta desde la fila.
                        athleteName = selectedAthleteId?.let { athleteNamesById[it] },
                    )
                }
            }

            composable(FVP_LIVE_RESULT_ROUTE) {
                FvpAccessGate(fvpProfileEnabled, { navController.popBackStack(HOME_ROUTE, false) }) {
                    val flow = requireNotNull(fvpFlowViewModel)
                    // A3: PENDIENTE manda sobre el guard: ni caducidad, ni calculo, ni guardado hasta que
                    // la reconciliacion resuelva.
                    if (fvpReconciliationPending) {
                        FvpRecoveryPendingBody()
                    } else if (!FvpSessionPolicy.canOpenLiveResult(fvpDraft != null)) {
                        ExpiredSession(
                            onHome = { navController.popBackStack(HOME_ROUTE, false) },
                            recoveryMessage = fvpRecoveryNoticeText(fvpRecoveryNotice),
                        )
                    } else {
                        FvpResultScreen(
                            flowViewModel = flow,
                            onBack = { navController.popBackStack() },
                            onExit = {
                                // A2: descarte explicito por el DUEÑO (supersede pendiente + payload).
                                flow.reset()
                                navController.popBackStack(HOME_ROUTE, false)
                            },
                            onEdit = { navController.popBackStack() },
                            // Terminal del flujo: la pila queda Home -> resultado guardado. El pop va a
                            // HOME (presente siempre), nunca a `fvp/setup`, que puede no estar en la pila.
                            onSaved = { id -> navController.navigateFvp(fvpSavedResultNavTarget(id)) },
                            onDeleted = { navController.popBackStack(HOME_ROUTE, false) },
                            // Identidad de la serie (Muse P1-3): atleta del borrador vivo.
                            athleteName = fvpDraft?.athleteId?.let { athleteNamesById[it] },
                            athleteNameById = athleteNamesById,
                        )
                    }
                }
            }

            composable(FVP_SAVED_RESULT_ROUTE) { entry ->
                FvpAccessGate(fvpProfileEnabled, { navController.popBackStack(HOME_ROUTE, false) }) {
                    val flow = requireNotNull(fvpFlowViewModel)
                    val assessmentId = entry.arguments?.getString("assessmentId")?.toLongOrNull()
                    if (assessmentId == null || assessmentId <= 0L) {
                        UnknownMeasurement(onBack = { navController.popBackStack() })
                    } else {
                        FvpResultScreen(
                            assessmentId = assessmentId,
                            // Mismo dueño que en el resto del flujo: "duplicar y editar" de una serie
                            // guardada es una mutacion EXTERNA y debe superseder pendiente/recuperacion.
                            flowViewModel = flow,
                            onBack = { navController.popBackStack() },
                            onExit = { navController.popBackStack() },
                            onEdit = { navController.navigate(FVP_CONDITIONS_ROUTE) },
                            // DEAD CODE conocido: esta rama pasa `onSave = null`, asi que el boton
                            // Guardar no se compone y este lambda nunca se invoca (no se puede quitar
                            // el parametro sin tocar FvpResultScreen). Se mantiene con la MISMA
                            // politica que el resultado vivo para que ambas ramas no diverjan.
                            onSaved = { id -> navController.navigateFvp(fvpSavedResultNavTarget(id)) },
                            onDeleted = { navController.popBackStack() },
                            // El atleta lo resuelve la pantalla desde la PROPIA fila
                            // (`assessment.athleteId`), no desde el atleta seleccionado.
                            athleteNameById = athleteNamesById,
                        )
                    }
                }
            }
        }
    }
}


/**
 * Puerta unica de los destinos F-V-P. Con el flag OFF no compone la pantalla, no toca el
 * ViewModel/borrador y devuelve al usuario a Home. Se mantiene como guard (en vez de eliminar las
 * rutas del grafo) para que una pila restaurada de una version anterior no provoque una excepcion
 * por destino inexistente.
 */
@Composable
private fun FvpAccessGate(
    enabled: Boolean,
    onBlocked: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (enabled) {
        content()
    } else {
        LaunchedEffect(Unit) { onBlocked() }
        Box(Modifier.fillMaxSize())
    }
}

@Composable
private fun OpenJumpNavigationBar(
    currentDestination: NavDestination?,
    currentRoute: String?,
    mode: ExperienceMode,
    onDestinationSelected: (TopLevelDestination) -> Unit,
) {
    NavigationBar(
        modifier = Modifier.testTag("bottom-navigation"),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 0.dp,
    ) {
        topLevelDestinations.forEach { destination ->
            val label = if (destination.route == PEOPLE_ROUTE) peopleLabel(mode) else destination.label
            val selected = currentDestination?.route == destination.route ||
                (currentRoute in HOME_CHILD_BOTTOM_BAR_ROUTES && destination.route == HOME_ROUTE) ||
                (currentRoute in setOf(ATHLETE_RECORDS_ROUTE, ATHLETE_PROGRESS_ROUTE, ATHLETE_MOBILITY_ROUTE) && destination.route == PEOPLE_ROUTE) ||
                (destination.route == SETTINGS_ROUTE && isSettingsSectionRoute(currentRoute))
            NavigationBarItem(
                selected = selected,
                onClick = { onDestinationSelected(destination) },
                modifier = Modifier.testTag("bottom-navigation-item-${destination.route}"),
                icon = {
                    Icon(
                        painter = painterResource(destination.icon),
                        contentDescription = stringResource(label),
                    )
                },
                label = {
                    Text(
                        text = stringResource(label),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = OpenJumpTheme.colors.navigationSelectedContent,
                    selectedTextColor = OpenJumpTheme.colors.navigationSelectedContent,
                    indicatorColor = OpenJumpTheme.colors.navigationSelectedContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

/** A separate entry keeps Back and the user's existing History tab filters intact. */
private fun NavHostController.openMobilityHistory(athleteId: Long, test: MobilityTest?) {
    navigate(HISTORY_ROUTE)
    currentBackStackEntry?.savedStateHandle?.apply {
        set("historyAthlete", athleteId)
        set("historyExercise", test?.historyKey.orEmpty())
    }
}

private fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Salida explícita de Saltos a Home al tocar el tab Inicio.
 *
 * Recupera la entrada de Home que YA está en la pila con `saveState = false`: la subpila de Saltos se
 * descarta en vez de archivarse, así que ningún `restoreState` posterior puede volver a mostrarla.
 * Si se restaura una pila sin Home, se retira solo la ruta hija actual y se abre Inicio.
 */
private fun NavHostController.exitHomeChildToHome(childRoute: String?) {
    if (popBackStack(HOME_ROUTE, inclusive = false, saveState = false)) return
    if (childRoute != null && currentDestination?.route == childRoute) popBackStack()
    navigate(HOME_ROUTE) {
        launchSingleTop = true
        restoreState = false
    }
}

/**
 * Cuerpo de carga NO interactivo del flujo F-V-P mientras el dueño reconcilia un borrador
 * recuperado con la verdad persistida (A3). Reutiliza el copy de carga YA existente y localizado
 * ([R.string.result_loading]) y no ofrece ninguna accion: no hay formulario que sembrar, ni
 * calculo que pedir, ni serie que guardar hasta que la reconciliacion resuelva (y entonces esta
 * ruta compone el destino real, o su explicacion de caducidad si la reconciliacion la descarto).
 */
@Composable
private fun FvpRecoveryPendingBody() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text(
            stringResource(R.string.result_loading),
            modifier = Modifier.padding(top = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExpiredSession(onHome: () -> Unit, recoveryMessage: String? = null) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.session_expired_title),
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            stringResource(R.string.session_expired_body),
            modifier = Modifier.padding(top = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Flujo F-V-P con un payload que NO se pudo recuperar: se dice el motivo real (no hay
        // recuperacion para esa sesion) en vez de dejar solo el mensaje generico de caducidad.
        if (recoveryMessage != null) {
            Text(
                recoveryMessage,
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.error,
            )
        }
        Button(onClick = onHome, modifier = Modifier.padding(top = 16.dp)) {
            Text(stringResource(R.string.session_expired_home))
        }
    }
}

@Composable
private fun UnknownMeasurement(onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.error_invalid_measurement),
            style = MaterialTheme.typography.titleLarge,
        )
        Button(onClick = onBack, modifier = Modifier.padding(top = 16.dp)) {
            Text(stringResource(R.string.common_back))
        }
    }
}

@Composable
private fun UnknownProtocol(onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.error_unknown_protocol),
            style = MaterialTheme.typography.titleLarge,
        )
        Button(onClick = onBack, modifier = Modifier.padding(top = 16.dp)) {
            Text(stringResource(R.string.common_back))
        }
    }
}
