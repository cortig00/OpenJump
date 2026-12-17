package com.openjump.app.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.R
import com.openjump.app.math.ProtocolCalculator
import com.openjump.app.protocol.EventKey
import com.openjump.app.protocol.EventMark
import com.openjump.app.protocol.EventType
import com.openjump.app.protocol.MeasurementDraft
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.settings.ExperienceMode
import com.openjump.app.settings.JumpTimingUnit
import com.openjump.app.settings.ThemeMode
import com.openjump.app.settings.UnitProfile
import com.openjump.app.data.mobility.MobilityEvaluation
import com.openjump.app.data.mobility.MobilityOwner
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.angles.ANGLES_INTRO_ROUTE
import com.openjump.app.ui.angles.AngleNavigationSandbox
import com.openjump.app.ui.theme.OpenJumpTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regresión REAL de la salida de Saltos con el tab Inicio, sobre el banco aislado
 * ([AngleNavigationSandbox]): `OpenJumpNavHost` completo con su barra inferior real
 * (`bottom-navigation-item-home`), Room con nombre UUID y preferencias del banco. Ningún dato,
 * base ni preferencia del usuario se abre ni se escribe, y no se simula ninguna pantalla del
 * flujo: el toque en el tab, la navegación y el `Back` son los de la app.
 *
 * Qué demuestra (A0 reprodujo «Home → Saltos → tab Inicio sigue mostrando Saltos» 2/2):
 * 1. Inicio → Saltos (baldosa real de Home) → tab Inicio deja Home EN PANTALLA (texto propio de
 *    Home, no de Saltos) sobre la MISMA entrada pública de Home que ya existía antes de abrir
 *    Saltos (identidad de `NavBackStackEntry` comparada por referencia), sin ninguna entrada
 *    componible justo debajo: ni Home duplicado ni Saltos archivado bajo Inicio.
 * 2. El ciclo completo repetido conserva esa misma entrada, y tocar Inicio estando YA en Home no
 *    crea una entrada nueva ni duplica Home.
 * 3. Inicio → Historial → Atrás vuelve a esa MISMA entrada de Home y no reabre Saltos: el `Back`
 *    de la pila real no tiene una entrada de Saltos debajo (en el host de test el Atrás del
 *    sistema terminaría la actividad, así que se comprueba con la MISMA pila a través del pop
 *    real de Historial).
 * 4. Una instalación con el antiguo asistente pendiente puede omitir la guía y abrir Inicio.
 *
 * Sólo se consulta API PÚBLICA de `NavController` (`currentBackStackEntry`, `previousBackStackEntry`
 * y `currentDestination`), leída en el hilo de UI; `currentBackStack` está anotada
 * `@RestrictTo(LIBRARY_GROUP)` y este test NO la usa.
 *
 * Límites declarados: no se ejerce el Atrás del sistema sobre Home (finalizaría la actividad del
 * host); la API pública sólo expone las dos entradas superiores de la pila, así que no se afirma
 * nada sobre entradas archivadas más abajo (tercera y siguientes); no se afirma nada sobre la
 * pantalla de Saltos ni sobre sus pruebas.
 */
@RunWith(AndroidJUnit4::class)
class JumpsHomeNavigationInstrumentedTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext

    private lateinit var sandbox: AngleNavigationSandbox
    private lateinit var app: AngleNavigationSandbox.SandboxedApp

    /** App montada en el grafo; `null` desmonta la composición (una sola `setContent`). */
    private val mountedApp = mutableStateOf<AngleNavigationSandbox.SandboxedApp?>(null)

    @Volatile
    private var navController: NavHostController? = null

    @Before
    fun setUp() {
        sandbox = AngleNavigationSandbox(target)
        app = sandbox.newApp()
    }

    @After
    fun tearDown() {
        // Sólo se desmonta el grafo y se cierran las bases del banco: ningún fichero se borra.
        runCatching { rule.runOnUiThread { mountedApp.value = null } }
        runCatching { rule.waitForIdle() }
        runCatching { sandbox.closeDatabases() }
    }

    // --- 1. Inicio del grafo = Home ---------------------------------------------------------------

    @Test
    fun inicioDesdeSaltosVuelveAlHomeExistenteSinDuplicarNiReabrirSaltos() {
        mountGraph()
        val homeEntry = awaitHomeEntryOnTop()
        assertHomeVisible()

        openJumpsFromHome()
        assertJumpsVisible()

        clickHomeTab()
        awaitRoute(HOME_ROUTE)
        assertHomeVisible()
        assertJumpsGoneFromScreen()
        assertBackOnSameHomeEntry(homeEntry)

        // Segundo ciclo completo: repetir el toque conserva la MISMA entrada y no deja Saltos.
        openJumpsFromHome()
        assertJumpsVisible()
        clickHomeTab()
        awaitRoute(HOME_ROUTE)
        assertHomeVisible()
        assertJumpsGoneFromScreen()
        assertBackOnSameHomeEntry(homeEntry)

        // Tocar Inicio estando YA en Home no crea una entrada nueva ni duplica Home.
        clickHomeTab()
        assertHomeVisible()
        assertBackOnSameHomeEntry(homeEntry)

        // Atrás real (pop de la MISMA pila) desde Historial: vuelve a la MISMA entrada de Home.
        rule.onNodeWithTag(BOTTOM_NAV_HISTORY_TAG).performClick()
        awaitRoute(HISTORY_ROUTE)
        assertTrue(
            "El pop real de Historial debía volver a Home",
            rule.runOnIdle { requireNotNull(navController).popBackStack() },
        )
        awaitRoute(HOME_ROUTE)
        assertHomeVisible()
        assertBackOnSameHomeEntry(homeEntry)
    }

    @Test
    fun bienvenidaConfiguraElPerfilYAbreInicioEnTresPasos() {
        mountGraph(firstRun = true)
        waitForText(target.getString(R.string.onboarding_welcome_title))
        rule.onNodeWithTag("onboarding-next").performClick()
        waitUntilEnabled("onboarding-athlete-name")
        rule.onNodeWithTag("onboarding-athlete-name").performScrollTo().performTextReplacement("Alex")
        rule.onNodeWithTag("onboarding-next").performClick()
        waitForText(target.getString(R.string.onboarding_basics_title))
        assertEquals(2, app.onboardingPreferencesStore.progress)
        rule.onNodeWithTag("unit-preset-metric").assertIsSelected()
        rule.onNodeWithTag("unit-preset-united_states").performScrollTo().performClick()
        rule.onNodeWithTag("unit-preset-custom").performClick()
        waitUntilEnabled("unit-option-s")
        rule.onNodeWithTag("unit-option-s").performScrollTo().performClick()
        rule.onNodeWithContentDescription(target.getString(R.string.video_source_close)).performClick()
        rule.onNodeWithTag("unit-preset-custom").assertIsSelected()
        rule.onNodeWithTag("settings-theme-dark").performScrollTo().performClick()
        rule.onNodeWithTag("settings-theme-dark").assertIsSelected()
        rule.onNodeWithTag("onboarding-next").performClick()
        awaitHomeEntryOnTop()
        waitUntilEnabled("home-try-jump")
        assertEquals(0, app.onboardingPreferencesStore.progress)
        assertEquals("Alex", runBlocking { app.athleteRepository.activeOnce().single().displayName })
        val display = app.displayPreferencesStore.state.value
        assertEquals(UnitProfile.UNITED_STATES.copy(jumpTiming = JumpTimingUnit.SECOND), display.unitProfile)
        assertEquals(ThemeMode.DARK, display.themeMode)
        assertEquals("COMPLETED", app.onboardingPreferencesStore.completion.value.name)
    }

    @Test
    fun cerrarLaGuiaDesdeAjustesConservaLaConfiguracion() {
        mountGraph()
        awaitHomeEntryOnTop()
        rule.onNodeWithTag("bottom-navigation-item-settings").performClick()
        awaitRoute("settings")
        rule.onNodeWithTag("settings-screen-list").performScrollToNode(hasTestTag("settings-welcome"))
        rule.onNodeWithTag("settings-welcome").performScrollTo().performClick()
        waitUntilEnabled("onboarding-skip")
        rule.onNodeWithTag("onboarding-skip").performClick()
        awaitRoute("settings")
        assertEquals("COMPLETED", app.onboardingPreferencesStore.completion.value.name)
    }

    // tools/check_home_jump.py covers the video selector with the actual MainActivity.
    @Test
    fun ajustesCambiaElModoYConservaLosEjemplosDeInicio() {
        mountGraph()
        awaitHomeEntryOnTop()
        rule.onNodeWithTag("bottom-navigation-item-settings").performClick()
        awaitRoute("settings")
        rule.onNodeWithTag("settings-experience-mode").performScrollTo().performClick()
        rule.onNodeWithText(target.getString(R.string.mode_coach)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { app.experienceModeStore.mode.value == ExperienceMode.COACH }
        rule.waitForIdle()
        rule.onNodeWithTag(BOTTOM_NAV_HOME_TAG).performClick()
        awaitHomeEntryOnTop()
        waitUntilEnabled("home-other-examples")
        rule.onNodeWithTag("home-other-examples").performScrollTo().performClick()
        waitUntilEnabled("settings-sample-video-encoder")
        rule.onNodeWithTag("settings-sample-video-pull-up").assertExists()
    }

    @Test
    fun inicioConConfiguracionAntiguaPendienteConservaElPerfilYNoDuplicaInicio() {
        val prefs = app.getSharedPreferences("openjump_settings", Context.MODE_PRIVATE)
        prefs.edit().putString("onboarding_completion", "PENDING").commit()
        val id = runBlocking { app.athleteRepository.create(displayName = "Ada") }
        app.experienceModeStore.set(ExperienceMode.COACH)
        mountGraph(firstRun = true)
        rule.onNodeWithTag("onboarding-skip").performClick()
        waitUntilEnabled("home-try-jump")
        assertEquals(ExperienceMode.COACH, app.experienceModeStore.mode.value)
        assertEquals("Ada", runBlocking { app.athleteRepository.activeById(id) }?.displayName)
        assertEquals(1, runBlocking { app.database.athleteDao().activeCount() })
        val homeEntry = awaitHomeEntryOnTop()
        assertHomeVisible()

        openJumpsFromHome()
        assertJumpsVisible()

        clickHomeTab()
        awaitRoute(HOME_ROUTE)
        assertHomeVisible()
        assertJumpsGoneFromScreen()
        assertBackOnSameHomeEntry(homeEntry)

        rule.onNodeWithTag(BOTTOM_NAV_HISTORY_TAG).performClick()
        awaitRoute(HISTORY_ROUTE)
        assertTrue(
            "El pop real de Historial debía volver a Home",
            rule.runOnIdle { requireNotNull(navController).popBackStack() },
        )
        awaitRoute(HOME_ROUTE)
        assertHomeVisible()
        assertBackOnSameHomeEntry(homeEntry)
    }

    @Test
    fun primerResultadoReemplazaElEjemploSinSalirDeInicio() {
        mountGraph()
        val home = awaitHomeEntryOnTop()
        waitUntilEnabled("home-try-jump")
        runBlocking {
            val athlete = app.athleteRepository.activeOnce().single()
            val takeoff = EventKey(EventType.TAKEOFF)
            val landing = EventKey(EventType.LANDING)
            val jump = MeasurementDraft(
                "first-result", ProtocolId.SJ, athleteId = athlete.id,
                events = mapOf(
                    takeoff to EventMark(takeoff, 700_000L, 1),
                    landing to EventMark(landing, 1_200_000L, 2),
                ),
            )
            app.repository.save(jump, ProtocolCalculator.compute(jump), detectedFps = 60)
        }
        waitForText(target.getString(R.string.home_recent_title))
        rule.onNodeWithTag("home-first-jump").assertDoesNotExist()
        assertBackOnSameHomeEntry(home)
    }

    @Test
    fun historialVuelveArribaConLaFlechaYAlRepetirPestana() {
        mountGraph()
        awaitHomeEntryOnTop()
        waitUntilEnabled("home-athlete")
        runBlocking {
            val athlete = app.athleteRepository.activeOnce().single()
            val now = System.currentTimeMillis()
            repeat(30) { index ->
                app.database.mobilityDao().save(
                    MobilityEvaluation(
                        java.util.UUID.randomUUID().toString(), MobilityOwner(athlete.id, athlete.createdAt),
                        now - index, listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, left = 9.0)),
                    ),
                )
            }
        }
        rule.onNodeWithTag(BOTTOM_NAV_HISTORY_TAG).performClick()
        awaitRoute(HISTORY_ROUTE)
        waitForText(target.getString(R.string.mobility_title) + " · " + target.getString(R.string.fvp_method_manual))
        val entry = rule.runOnIdle { navController?.currentBackStackEntry }
        for (tag in listOf("history-scroll-top", BOTTOM_NAV_HISTORY_TAG)) {
            rule.onNodeWithTag("history-list").performScrollToIndex(16)
            rule.onNodeWithTag("history-scroll-top").assertIsDisplayed()
            rule.onNodeWithTag(tag).performClick()
            rule.onNodeWithTag("history-search").assertIsDisplayed()
            rule.onNodeWithTag("history-scroll-top").assertDoesNotExist()
            assertTrue(rule.runOnIdle { entry === navController?.currentBackStackEntry })
        }
    }

    @Test
    fun movilidadAbreSuHistorialYVuelveAlEjercicio() {
        mountGraph()
        awaitHomeEntryOnTop()
        waitUntilEnabled("home-athlete")
        runBlocking {
            val athlete = app.athleteRepository.activeOnce().single()
            app.database.mobilityDao().save(
                MobilityEvaluation(
                    java.util.UUID.randomUUID().toString(), MobilityOwner(athlete.id, athlete.createdAt),
                    System.currentTimeMillis(), listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, left = 9.0)),
                ),
            )
        }
        rule.onNode(hasText(target.getString(R.string.home_angles_title)) and hasClickAction())
            .performScrollTo().performClick()
        awaitRoute(ANGLES_INTRO_ROUTE)
        waitUntilEnabled("angles-region-ankle")
        rule.onNodeWithTag("angles-region-ankle").performClick()
        waitUntilEnabled("mobility-view-history")
        rule.onNodeWithTag("mobility-view-history").performScrollTo().performClick()
        awaitRoute(HISTORY_ROUTE)
        val label = target.getString(R.string.mobility_title) + " · " + target.getString(R.string.fvp_method_manual)
        waitForText(label)
        rule.onNodeWithTag("history-family-ANGLE").assertIsSelected()
        rule.onNodeWithText(label).performScrollTo().performClick()
        waitForText(target.getString(R.string.mobility_detail_title))
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        awaitRoute(HISTORY_ROUTE)
        waitForText(label)
        rule.onNodeWithTag("history-family-ANGLE").assertIsSelected()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        awaitRoute(ANGLES_INTRO_ROUTE)
        rule.onNodeWithTag("angles-region-ankle").assertIsSelected()
    }

    @Test
    fun elAtletaConservaSuPosicionAlAbrirCadaMedicion() {
        mountGraph()
        awaitHomeEntryOnTop()
        waitUntilEnabled("home-athlete")
        val home = rule.onNodeWithTag("home-athlete").fetchSemanticsNode().boundsInRoot
        val entries = listOf(
            R.string.home_jumps_title to "jumps-athlete-selector",
            R.string.home_angles_title to "angle-intro-athlete",
            R.string.home_encoder_title to "encoder-setup-athlete",
        )
        for ((title, tag) in entries) {
            rule.onNode(hasText(target.getString(title)) and hasClickAction()).performScrollTo().performClick()
            waitUntilEnabled(tag)
            rule.waitForIdle()
            assertEquals(tag, home, rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot)
            rule.onNodeWithTag(tag).performClick()
            waitForText(target.getString(R.string.athlete_selector_search))
            rule.onNodeWithText(target.getString(R.string.common_cancel)).performClick()
            rule.onNodeWithContentDescription(target.getString(R.string.common_back)).performClick()
            awaitHomeEntryOnTop()
        }
    }

    @Test
    fun inicioCambiaDeAtletaSinSalirDeLaPantalla() {
        mountGraph()
        awaitHomeEntryOnTop()
        waitUntilEnabled("home-athlete")
        val second = runBlocking { app.athleteRepository.create(displayName = "Eva") }
        rule.onNodeWithTag("home-athlete").performClick()
        waitForText(target.getString(R.string.athlete_selector_search))
        waitForText("Eva")
        rule.onNodeWithText("Eva").performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { app.selectedAthleteStore.selectedAthleteId.value == second }
        awaitHomeEntryOnTop()
        rule.onNode(hasTestTag("home-athlete") and hasText("Eva")).assertExists()
    }

    @Test
    fun movilidadManualOcultaLaBarraHastaVolverAlCatalogo() {
        mountGraph()
        awaitHomeEntryOnTop()
        waitUntilEnabled("home-athlete")
        rule.onNode(hasText(target.getString(R.string.home_angles_title)) and hasClickAction())
            .performScrollTo().performClick()
        awaitRoute(ANGLES_INTRO_ROUTE)
        waitUntilEnabled("angles-region-ankle")
        rule.onNodeWithTag("angles-region-ankle").performClick()
        waitUntilEnabled("mobility-measure-single")
        rule.onNodeWithTag(BOTTOM_NAV_HOME_TAG).assertExists()
        rule.onNodeWithTag("mobility-measure-single").performScrollTo().performClick()
        waitUntilEnabled("mobility-field-ANKLE_LUNGE-left")
        rule.onNodeWithTag(BOTTOM_NAV_HOME_TAG).assertDoesNotExist()
        rule.onNodeWithTag("mobility-field-ANKLE_LUNGE-left").performScrollTo().performTextReplacement("9")
        rule.onNodeWithTag("mobility-field-ANKLE_LUNGE-right").performScrollTo().performTextReplacement("10")
        waitUntilEnabled("mobility-step-continue")
        rule.onNodeWithTag("mobility-step-continue").performClick()
        waitForText(target.getString(R.string.mobility_detail_title))
        rule.onNodeWithTag(BOTTOM_NAV_HOME_TAG).assertDoesNotExist()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        waitUntilEnabled("mobility-measure-single")
        rule.onNodeWithTag(BOTTOM_NAV_HOME_TAG).assertExists()
    }

    @Test
    fun laPestanaPerfilPermiteEditarElAtletaActivo() {
        mountGraph()
        awaitHomeEntryOnTop()
        waitUntilEnabled("home-athlete")
        val id = runBlocking { app.athleteRepository.activeOnce().single().id }
        rule.onNodeWithTag("bottom-navigation-item-people").performClick()
        awaitRoute("people")
        rule.onNodeWithContentDescription(target.getString(R.string.mode_title)).assertDoesNotExist()
        rule.onNodeWithContentDescription(target.getString(R.string.athlete_edit)).performClick()
        awaitRoute("athlete/{athleteId}/edit")
        assertEquals(id.toString(), rule.runOnIdle { navController?.currentBackStackEntry?.arguments?.getString("athleteId") })
    }

    // --- montaje del grafo ------------------------------------------------------------------------

    /**
     * Monta UNA sola vez un `setContent` reactivo con la app del banco: contexto de UI aislado y
     * dueño de ViewModels con `APPLICATION_KEY` = app aislada, de modo que toda fábrica real del
     * grafo (Home incluida) use la base UUID y las preferencias del banco.
     */
    private fun mountGraph(firstRun: Boolean = false) {
        if (!firstRun) app.onboardingPreferencesStore.completeOnboarding()
        rule.setContent {
            val current = mountedApp.value
            if (current != null) {
                val mountedUiContext = remember(current) { current.newUiContext(rule.activity) }
                val owner = remember(current) { current.newDefaultViewModelOwner(rule.activity) }
                CompositionLocalProvider(
                    LocalContext provides mountedUiContext,
                    LocalViewModelStoreOwner provides owner,
                ) {
                    OpenJumpTheme {
                        val controller = rememberNavController()
                        SideEffect { navController = controller }
                        OpenJumpNavHost(navController = controller)
                    }
                }
            }
        }
        rule.runOnUiThread { mountedApp.value = app }
        rule.waitForIdle()
    }

    // --- acciones reales de la UI -----------------------------------------------------------------

    /** Baldosa REAL de Saltos de Home (su texto es el título de la entrada de Home). */
    private fun openJumpsFromHome() {
        val label = target.getString(R.string.home_jumps_title)
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(hasText(label) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onAllNodes(hasText(label) and hasClickAction()).onFirst().performScrollTo().performClick()
        awaitRoute(JUMPS_ROUTE)
        rule.waitForIdle()
    }

    /** Tab REAL de Inicio de la barra inferior. */
    private fun clickHomeTab() {
        rule.onNodeWithTag(BOTTOM_NAV_HOME_TAG).performClick()
        rule.waitForIdle()
    }

    // --- aserciones de contenido y pila -----------------------------------------------------------

    /** Home REAL en pantalla: el texto que sólo compone Home y que Saltos nunca muestra. */
    private fun assertHomeVisible() {
        waitForText(target.getString(R.string.home_question))
    }

    /** Saltos REAL en pantalla: el CTA principal de grabación no existe en Home ni en la barra inferior. */
    private fun assertJumpsVisible() {
        waitForText(target.getString(R.string.common_record_camera))
    }

    /** Saltos REAL ya no está en pantalla cuando Home vuelve a estar delante. */
    private fun assertJumpsGoneFromScreen() {
        rule.waitUntil(TIMEOUT_MILLIS) {
            !hasNodeWithText(target.getString(R.string.common_record_camera))
        }
        assertFalse(
            "Saltos no puede seguir en pantalla con Home delante",
            hasNodeWithText(target.getString(R.string.common_record_camera)),
        )
    }

    /**
     * La cima de la pila observable por API PÚBLICA (`currentBackStackEntry`) es Home y es
     * EXACTAMENTE la MISMA entrada [expected] que ya existía antes de abrir Saltos, sin ninguna
     * entrada componible justo debajo: ni Home duplicado ni Saltos archivado bajo Inicio. Tocar
     * Inicio estando ya en Home también pasa por aquí, así que cubre que no se apila otra entrada.
     */
    private fun assertBackOnSameHomeEntry(expected: NavBackStackEntry) {
        rule.waitForIdle()
        val current = rule.runOnIdle { navController?.currentBackStackEntry }
        val previous = rule.runOnIdle { navController?.previousBackStackEntry }
        assertEquals(
            "La cima de la pila debía ser Home: current=$current previous=$previous",
            HOME_ROUTE,
            current?.destination?.route,
        )
        assertSame(
            "Inicio debía volver a la MISMA entrada de Home ya existente: current=$current",
            expected,
            current,
        )
        assertFalse(
            "No puede haber otra entrada componible bajo Home (Home duplicado o Saltos " +
                "archivado): previous=$previous",
            previous?.destination is ComposeNavigator.Destination,
        )
    }

    // --- esperas acotadas sobre estado real --------------------------------------------------------

    private fun awaitRoute(route: String, timeoutMillis: Long = TIMEOUT_MILLIS) {
        rule.waitUntil(timeoutMillis) { navController?.currentDestination?.route == route }
        rule.waitForIdle()
    }

    /**
     * Espera a que Home esté en la cima y devuelve esa entrada pública leída en el hilo de UI.
     * Se guarda para comparar por REFERENCIA que entrar y salir de Saltos no sustituye la entrada.
     */
    private fun awaitHomeEntryOnTop(): NavBackStackEntry {
        awaitRoute(HOME_ROUTE)
        val entry = rule.runOnIdle { navController?.currentBackStackEntry }
        val current = requireNotNull(entry) { "Home debía estar en la cima de la pila" }
        assertEquals(
            "La cima de la pila debía ser Home: current=$current previous=" +
                "${rule.runOnIdle { navController?.previousBackStackEntry }}",
            HOME_ROUTE,
            current.destination.route,
        )
        return current
    }

    private fun waitForText(text: String, timeoutMillis: Long = TIMEOUT_MILLIS) {
        rule.waitUntil(timeoutMillis) { hasNodeWithText(text) }
    }

    private fun hasNodeWithText(text: String): Boolean =
        rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun waitUntilEnabled(tag: String, timeoutMillis: Long = TIMEOUT_MILLIS) {
        rule.waitUntil(timeoutMillis) {
            rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() &&
                runCatching { rule.onNodeWithTag(tag).assertIsEnabled() }.isSuccess
        }
    }

    private companion object {
        /**
         * Rutas reales del grafo. `jumps` y `history` son privadas en `AppNav.kt` a propósito; el
         * valor se fija aquí como literal independiente para que el test falle si cambian.
         */
        const val JUMPS_ROUTE = "jumps"
        const val HISTORY_ROUTE = "history"

        const val BOTTOM_NAV_HOME_TAG = "bottom-navigation-item-home"
        const val BOTTOM_NAV_HISTORY_TAG = "bottom-navigation-item-history"

        const val TIMEOUT_MILLIS = 30_000L
    }
}
