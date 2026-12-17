package com.openjump.app.ui.angles

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openjump.app.R
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.mobility.MobilityDao
import com.openjump.app.data.mobility.MobilityRegion
import com.openjump.app.data.mobility.MobilityTest
import com.openjump.app.ui.components.AthleteHeaderChip
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.mobility.MobilityGuideScreen
import com.openjump.app.ui.mobility.MobilityProtocolShowcaseCard
import com.openjump.app.ui.mobility.MobilityRegionChip
import com.openjump.app.ui.mobility.MobilityScreen
import com.openjump.app.ui.mobility.MobilityHistoryLink
import com.openjump.app.ui.mobility.MobilitySubChip
import com.openjump.app.ui.mobility.MobilitySubScreenLaunch
import com.openjump.app.ui.mobility.mobilityRegionName
import com.openjump.app.ui.mobility.mobilityRegionTestChip
import com.openjump.app.ui.mobility.mobilityTestNameRes
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import kotlinx.coroutines.launch

/**
 * Presentational preparation screen for Angles (video-first, image angles only).
 *
 * The screen owns no state, database, media job or permission request: the route supplies the
 * active athletes, the current selection, whether starting is allowed and an optional error copy.
 * Record/import are plain callbacks for the caller's route policy; this file never opens a camera,
 * a picker or an analysis by itself. Navigation, the frozen athlete and the single-flight guard
 * live in the entry owner ([AngleEntryNavigation] + `AngleEntryHandoffViewModel`), which is the
 * authoritative source of truth: the disabled state here is a best-effort UI guard only.
 *
 * The measurement is an angle on the 2D image, so the visible warning states that perspective and
 * camera position affect the result. A valid, non-archived athlete is required: without one the
 * footer stays disabled and explains why instead of inventing a default athlete.
 *
 * [multiFrameEnabled] is the caller's real multi-frame/save gate. When it is OFF the copy must not
 * teach a
 * capture button or several measured frames in one analysis: the generic pause hint and the manual
 * save reminder of the legacy flow are used instead. The screen never flips that gate itself.
 */
private sealed interface AnglesSectionPage {
    val key: String

    data object FreeVideo : AnglesSectionPage {
        override val key: String = "free-video"
    }

    data class Mobility(val test: MobilityTest) : AnglesSectionPage {
        override val key: String = test.name
    }
}

private fun parseMobilityLaunchTag(tag: String?): MobilitySubScreenLaunch? = when {
    tag == null -> null
    tag == "battery" -> MobilitySubScreenLaunch.FullBattery
    tag.startsWith("single:") -> MobilityTest.entries
        .firstOrNull { it.name == tag.removePrefix("single:") }
        ?.let { MobilitySubScreenLaunch.MeasureSingle(it) }
    tag.startsWith("detail:") -> tag.removePrefix("detail:")
        .takeIf { it.isNotEmpty() }
        ?.let { MobilitySubScreenLaunch.OpenDetail(it) }
    else -> null
}

internal fun anglePlacementTemplateForMobility(test: MobilityTest): AnglePlacementTemplate = when (test) {
    MobilityTest.ANKLE_LUNGE -> AnglePlacementTemplate.ANKLE_DORSIFLEXION
    MobilityTest.HIP_FLEXION -> AnglePlacementTemplate.HIP_FLEXION
    MobilityTest.SHOULDER_FLEXION -> AnglePlacementTemplate.SHOULDER_FLEXION
    MobilityTest.KNEE_FLEXION -> AnglePlacementTemplate.KNEE_FLEXION
    MobilityTest.KNEE_EXTENSION -> AnglePlacementTemplate.KNEE_EXTENSION
    MobilityTest.KNEE_AKE_90_90 -> AnglePlacementTemplate.KNEE_AKE_90_90
    MobilityTest.SHOULDER_ABDUCTION -> AnglePlacementTemplate.SHOULDER_ABDUCTION
    MobilityTest.ELBOW_FLEXION -> AnglePlacementTemplate.ELBOW_FLEXION
    MobilityTest.ELBOW_EXTENSION -> AnglePlacementTemplate.ELBOW_EXTENSION
    MobilityTest.HIP_INTERNAL_ROTATION -> AnglePlacementTemplate.HIP_INTERNAL_ROTATION
    MobilityTest.HIP_EXTERNAL_ROTATION -> AnglePlacementTemplate.HIP_EXTERNAL_ROTATION
    MobilityTest.ANKLE_PLANTARFLEXION -> AnglePlacementTemplate.ANKLE_PLANTARFLEXION
    MobilityTest.HIP_ABDUCTION -> AnglePlacementTemplate.HIP_ABDUCTION
    MobilityTest.SHOULDER_EXTERNAL_ROTATION -> AnglePlacementTemplate.SHOULDER_EXTERNAL_ROTATION
    MobilityTest.SHOULDER_INTERNAL_ROTATION -> AnglePlacementTemplate.SHOULDER_INTERNAL_ROTATION
    MobilityTest.MODIFIED_THOMAS -> AnglePlacementTemplate.MODIFIED_THOMAS
    MobilityTest.ELY_TEST -> AnglePlacementTemplate.ELY_TEST
}

internal fun mobilityTestForAnglePlacementTemplate(template: AnglePlacementTemplate): MobilityTest? = when (template) {
    AnglePlacementTemplate.ANKLE_DORSIFLEXION -> MobilityTest.ANKLE_LUNGE
    AnglePlacementTemplate.HIP_FLEXION -> MobilityTest.HIP_FLEXION
    AnglePlacementTemplate.SHOULDER_FLEXION -> MobilityTest.SHOULDER_FLEXION
    AnglePlacementTemplate.KNEE_FLEXION -> MobilityTest.KNEE_FLEXION
    AnglePlacementTemplate.KNEE_EXTENSION -> MobilityTest.KNEE_EXTENSION
    AnglePlacementTemplate.KNEE_AKE_90_90 -> MobilityTest.KNEE_AKE_90_90
    AnglePlacementTemplate.SHOULDER_ABDUCTION -> MobilityTest.SHOULDER_ABDUCTION
    AnglePlacementTemplate.ELBOW_FLEXION -> MobilityTest.ELBOW_FLEXION
    AnglePlacementTemplate.ELBOW_EXTENSION -> MobilityTest.ELBOW_EXTENSION
    AnglePlacementTemplate.HIP_INTERNAL_ROTATION -> MobilityTest.HIP_INTERNAL_ROTATION
    AnglePlacementTemplate.HIP_EXTERNAL_ROTATION -> MobilityTest.HIP_EXTERNAL_ROTATION
    AnglePlacementTemplate.ANKLE_PLANTARFLEXION -> MobilityTest.ANKLE_PLANTARFLEXION
    AnglePlacementTemplate.HIP_ABDUCTION -> MobilityTest.HIP_ABDUCTION
    AnglePlacementTemplate.SHOULDER_EXTERNAL_ROTATION -> MobilityTest.SHOULDER_EXTERNAL_ROTATION
    AnglePlacementTemplate.SHOULDER_INTERNAL_ROTATION -> MobilityTest.SHOULDER_INTERNAL_ROTATION
    AnglePlacementTemplate.MODIFIED_THOMAS -> MobilityTest.MODIFIED_THOMAS
    AnglePlacementTemplate.ELY_TEST -> MobilityTest.ELY_TEST
    AnglePlacementTemplate.FREE,
    AnglePlacementTemplate.CERVICAL_FLEXION,
    AnglePlacementTemplate.CERVICAL_EXTENSION,
    -> null
}

internal fun angleV2MatchesTemplateTitle(
    markNames: List<String>,
    templateTitle: String,
): Boolean {
    val target = templateTitle.trim()
    if (target.isBlank()) return false
    return markNames.any { name ->
        name.trim().startsWith(target, ignoreCase = true)
    }
}

private val TRAILING_ORDINAL_REGEX = Regex("\\s+\\d+$")

internal fun summarizeAngleV2ExerciseLabel(markNames: List<String>): String? = markNames
    .asSequence()
    .map { raw ->
        raw.substringBefore("·")
            .trim()
            .replace(TRAILING_ORDINAL_REGEX, "")
            .trim()
    }
    .firstOrNull { it.isNotBlank() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AngleIntroScreen(
    onBack: () -> Unit,
    onHowItWorks: () -> Unit,
    onRecord: () -> Unit,
    onImport: () -> Unit,
    onAthleteSelected: (Long) -> Unit,
    activeAthletes: List<AthleteEntity> = emptyList(),
    athletesLoading: Boolean = false,
    selectedAthleteId: Long? = null,
    startEnabled: Boolean = false,
    errorMessage: String? = null,
    multiFrameEnabled: Boolean = false,
    mobilityStore: MobilityDao? = null,
    onViewHistory: ((Long, MobilityTest?) -> Unit)? = null,
    onMobilitySubScreenChanged: (Boolean) -> Unit = {},
    onOpenMobilityGuide: ((MobilityTest) -> Unit)? = null,
    onExerciseContextChanged: (AnglePlacementTemplate, MobilityTest?) -> Unit = { _, _ -> },
) {
    val selectedAthlete = activeAthletes.firstOrNull {
        it.id == selectedAthleteId && it.archivedAt == null
    }
    val canStart = startEnabled && !athletesLoading && selectedAthlete != null
    // Legible reason for a disabled footer: external error first, then the local blockers.
    val blockedReason = when {
        errorMessage != null -> errorMessage
        athletesLoading -> stringResource(R.string.athlete_selector_loading)
        selectedAthlete == null -> stringResource(R.string.angle_intro_select_athlete)
        !startEnabled -> stringResource(R.string.angle_intro_start_blocked)
        else -> null
    }

    var selectedSectionKey by rememberSaveable { mutableStateOf(AnglesSectionPage.FreeVideo.key) }
    var activeRegionTestName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedRegion = if (mobilityStore != null) {
        MobilityRegion.entries.firstOrNull { it.name == selectedSectionKey }
    } else {
        null
    }
    val regionChipListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var mobilityLaunchTag by rememberSaveable { mutableStateOf<String?>(null) }
    var showMobilityGuideFor by rememberSaveable { mutableStateOf<String?>(null) }
    var experimentalDialogTest by rememberSaveable { mutableStateOf<String?>(null) }
    val openMobilityGuide: (MobilityTest) -> Unit = { test ->
        if (onOpenMobilityGuide != null) {
            onOpenMobilityGuide(test)
        } else {
            showMobilityGuideFor = test.name
        }
    }

    LaunchedEffect(selectedRegion) {
        if (mobilityStore != null) {
            val idx = if (selectedRegion == null) 0 else MobilityRegion.entries.indexOf(selectedRegion) + 1
            regionChipListState.animateScrollToItem((idx - 1).coerceAtLeast(0))
        }
    }

    val activeLaunch = parseMobilityLaunchTag(mobilityLaunchTag)
    if (activeLaunch != null && mobilityStore != null) {
        MobilityScreen(
            activeAthletes = if (athletesLoading) null else activeAthletes,
            selectedAthleteId = selectedAthleteId,
            store = mobilityStore,
            onAthleteSelected = onAthleteSelected,
            initialLaunch = activeLaunch,
            onSubScreenChanged = onMobilitySubScreenChanged,
            onExitToParent = { mobilityLaunchTag = null },
            onOpenGuide = onOpenMobilityGuide,
            onBack = { mobilityLaunchTag = null },
        )
        return
    }

    val guideTest = showMobilityGuideFor?.let { raw ->
        MobilityTest.entries.firstOrNull { it.name == raw }
    }
    if (guideTest != null) {
        BackHandler { showMobilityGuideFor = null }
        MobilityGuideScreen(
            initialTest = guideTest,
            onBack = { showMobilityGuideFor = null },
        )
        return
    }

    val activePage = if (selectedRegion == null) {
        AnglesSectionPage.FreeVideo
    } else {
        val activeTest = MobilityTest.entries.firstOrNull {
            it.name == activeRegionTestName && it.region == selectedRegion
        } ?: selectedRegion.tests().first()
        AnglesSectionPage.Mobility(activeTest)
    }
    val contextTemplate = when (activePage) {
        AnglesSectionPage.FreeVideo -> AnglePlacementTemplate.FREE
        is AnglesSectionPage.Mobility -> anglePlacementTemplateForMobility(activePage.test)
    }
    val contextMobilityTest = (activePage as? AnglesSectionPage.Mobility)?.test

    LaunchedEffect(contextTemplate, contextMobilityTest) {
        onExerciseContextChanged(contextTemplate, contextMobilityTest)
    }

    Scaffold(
        modifier = Modifier.testTag("angle-intro-root"),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.angle_workspace_title),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
                actions = {
                    AthleteHeaderChip(
                        athletes = activeAthletes,
                        selectedAthleteId = selectedAthleteId,
                        loading = athletesLoading,
                        modifier = Modifier.testTag("angle-intro-athlete"),
                        onAthleteSelected = onAthleteSelected,
                    )
                },
            )
        },
        bottomBar = {
            val stackActions = LocalDensity.current.fontScale >= 1.45f
            val triggerRecord = {
                if (canStart) {
                    onExerciseContextChanged(contextTemplate, contextMobilityTest)
                    onRecord()
                }
            }
            val triggerImport = {
                if (canStart) {
                    onExerciseContextChanged(contextTemplate, contextMobilityTest)
                    onImport()
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth().imePadding()
                    .testTag("angle-intro-footer"),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Column(
                        modifier = Modifier.padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        if (blockedReason != null) {
                            Text(
                                blockedReason,
                                modifier = Modifier.fillMaxWidth().testTag("angle-intro-pending-reason"),
                                style = OpenJumpTypes.Secondary,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (stackActions) {
                            Button(
                                onClick = triggerRecord,
                                enabled = canStart,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .testTag("angle-intro-record"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_videocam),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    stringResource(R.string.angle_intro_record),
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                            OutlinedButton(
                                onClick = triggerImport,
                                enabled = canStart,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .testTag("angle-intro-import"),
                            ) {
                                Text(stringResource(R.string.common_import_video))
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                Button(
                                    onClick = triggerRecord,
                                    enabled = canStart,
                                    contentPadding = PaddingValues(horizontal = Spacing.md),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 56.dp)
                                        .testTag("angle-intro-record"),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_videocam),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.angle_intro_record),
                                        modifier = Modifier.padding(start = 6.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                OutlinedButton(
                                    onClick = triggerImport,
                                    enabled = canStart,
                                    contentPadding = PaddingValues(horizontal = Spacing.md),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 56.dp)
                                        .testTag("angle-intro-import"),
                                ) {
                                    Text(
                                        text = stringResource(R.string.common_import_video),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .testTag("angle-intro-content")
                .padding(top = Spacing.sm, bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (mobilityStore != null) {
                LazyRow(
                    state = regionChipListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("angles-section-chips"),
                    contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    item(key = AnglesSectionPage.FreeVideo.key) {
                        MobilityRegionChip(
                            label = stringResource(R.string.angle_chip_free_video),
                            selected = selectedRegion == null,
                            testTag = "angles-chip-${AnglesSectionPage.FreeVideo.key.lowercase()}",
                            onClick = {
                                selectedSectionKey = AnglesSectionPage.FreeVideo.key
                                activeRegionTestName = null
                            },
                        )
                    }
                    itemsIndexed(MobilityRegion.entries, key = { _, region -> region.name }) { _, region ->
                        MobilityRegionChip(
                            label = mobilityRegionName(region),
                            selected = selectedRegion == region,
                            testTag = "angles-region-${region.name.lowercase()}",
                            onClick = {
                                selectedSectionKey = region.name
                                activeRegionTestName = region.tests().first().name
                            },
                        )
                    }
                }
            }

            if (selectedRegion == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenHorizontal),
                ) {
                    AngleFreeVideoShowcaseCard(
                        multiFrameEnabled = multiFrameEnabled,
                        onHowItWorks = onHowItWorks,
                    )
                }
            } else {
                val regionTests = remember(selectedRegion) { selectedRegion.tests() }
                key(selectedRegion) {
                    val pagerState = rememberPagerState(pageCount = { regionTests.size })
                    val subChipListState = rememberLazyListState()
                    LaunchedEffect(pagerState.currentPage) {
                        activeRegionTestName = regionTests[pagerState.currentPage.coerceIn(regionTests.indices)].name
                    }
                    val useEqualWidthChips = regionTests.size <= 3 && LocalDensity.current.fontScale < 1.15f
                    if (!useEqualWidthChips) {
                        LaunchedEffect(pagerState.settledPage) {
                            subChipListState.animateScrollToItem((pagerState.settledPage - 1).coerceAtLeast(0))
                        }
                    }
                    if (useEqualWidthChips) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.screenHorizontal)
                                .testTag("angles-region-tests"),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            regionTests.forEachIndexed { index, test ->
                                MobilitySubChip(
                                    label = mobilityRegionTestChip(test),
                                    selected = pagerState.currentPage == index,
                                    testTag = "angles-chip-${test.name.lowercase()}",
                                    compact = true,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        coroutineScope.launch { pagerState.animateScrollToPage(index) }
                                    },
                                )
                            }
                        }
                    } else {
                        LazyRow(
                            state = subChipListState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("angles-region-tests"),
                            contentPadding = PaddingValues(horizontal = Spacing.screenHorizontal),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            itemsIndexed(regionTests, key = { _, test -> test.name }) { index, test ->
                                MobilitySubChip(
                                    label = mobilityRegionTestChip(test),
                                    selected = pagerState.currentPage == index,
                                    testTag = "angles-chip-${test.name.lowercase()}",
                                    onClick = {
                                        coroutineScope.launch { pagerState.animateScrollToPage(index) }
                                    },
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
                            .testTag("angles-section-pager"),
                    ) { pageIndex ->
                        val test = regionTests[pageIndex]
                        MobilityProtocolShowcaseCard(
                            test = test,
                            onOpenGuide = { openMobilityGuide(test) },
                            onExperimentalClick = { experimentalDialogTest = test.name },
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                when (activePage) {
                    AnglesSectionPage.FreeVideo -> {
                        AngleIntroNote(
                            title = stringResource(R.string.angle_intro_limit_title),
                            body = stringResource(R.string.angle_intro_limit_body),
                            modifier = Modifier.testTag("angle-intro-limit"),
                        )
                    }

                    is AnglesSectionPage.Mobility -> {
                        val activeTest = activePage.test
                        MobilityQuickActionsRow(
                            enabled = selectedAthlete != null && !athletesLoading,
                            onMeasureSingle = { mobilityLaunchTag = "single:${activeTest.name}" },
                            onFullBattery = { mobilityLaunchTag = "battery" },
                        )

                    }
                }
                if (selectedAthlete != null && !athletesLoading && onViewHistory != null) {
                    MobilityHistoryLink {
                        onViewHistory(selectedAthlete.id, (activePage as? AnglesSectionPage.Mobility)?.test)
                    }
                }
            }
        }
    }

    val experimentalTest = experimentalDialogTest?.let { raw ->
        MobilityTest.entries.firstOrNull { it.name == raw }
    }
    if (experimentalTest != null) {
        val cautionBody = when (experimentalTest) {
            MobilityTest.HIP_ABDUCTION -> stringResource(R.string.mobility_experimental_notice_body) +
                " " + stringResource(R.string.mobility_video_caution_overhead)
            MobilityTest.KNEE_EXTENSION,
            MobilityTest.ELBOW_EXTENSION,
            -> stringResource(R.string.mobility_experimental_notice_body) +
                " " + stringResource(R.string.mobility_video_caution_fine_extension)
            else -> stringResource(R.string.mobility_experimental_notice_body)
        }
        AlertDialog(
            onDismissRequest = { experimentalDialogTest = null },
            title = { Text(stringResource(mobilityTestNameRes(experimentalTest))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(
                        text = stringResource(R.string.mobility_experimental_notice_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = OpenJumpTheme.colors.warning,
                    )
                    Text(
                        text = cautionBody,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { experimentalDialogTest = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.angle_workspace_inspector_close))
                }
            },
        )
    }
}

@Composable
private fun MobilityQuickActionsRow(
    enabled: Boolean,
    onMeasureSingle: () -> Unit,
    onFullBattery: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        OutlinedButton(
            onClick = onMeasureSingle,
            enabled = enabled,
            shape = ShapeTokens.medium,
            contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = 0.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("mobility-measure-single"),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_edit),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.mobility_manual_entry_action),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        OutlinedButton(
            onClick = onFullBattery,
            enabled = enabled,
            shape = ShapeTokens.medium,
            contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = 0.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("mobility-new"),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_ruler),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.mobility_full_battery),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AngleFreeVideoShowcaseCard(
    multiFrameEnabled: Boolean,
    onHowItWorks: () -> Unit,
) {
    val darkMode = OpenJumpTheme.isDark
    val darkModeFilter = remember(darkMode) {
        if (darkMode) ColorFilter.tint(Color(0xFFC6D0CA), BlendMode.Modulate) else null
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("angles-free-video-card"),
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
                    Text(
                        text = stringResource(R.string.angle_intro_limit_title),
                        style = OpenJumpTypes.Label,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.angle_intro_heading),
                        style = OpenJumpTypes.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                        minLines = 2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = onHowItWorks,
                    modifier = Modifier.testTag("angle-intro-help"),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_info),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.angle_intro_help_title),
                        modifier = Modifier.padding(start = Spacing.xs),
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                shape = ShapeTokens.medium,
                color = if (darkMode) Color(0xFF1A201D) else Color.White,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
            ) {
                Image(
                    painter = painterResource(R.drawable.angle_free_video),
                    contentDescription = stringResource(R.string.angle_intro_heading),
                    contentScale = ContentScale.Fit,
                    colorFilter = darkModeFilter,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(Spacing.xs),
                )
            }

            Text(
                text = stringResource(
                    if (multiFrameEnabled) R.string.angle_intro_overview
                    else R.string.home_angles_description,
                ),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Help/methodology screen for Angles. Separate destination with its own back action; it never
 * starts a recording or an import, and it documents the same three steps plus the practical
 * limits (2D image, manual save). No calibration, load, height or formula is introduced.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AngleHowItWorksScreen(
    onBack: () -> Unit,
    multiFrameEnabled: Boolean = false,
) {
    Scaffold(
        modifier = Modifier.testTag("angle-how-it-works-root"),
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.angle_intro_help_title),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.common_back),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .testTag("angle-how-it-works-content")
                .padding(horizontal = Spacing.screenHorizontal)
                .padding(top = Spacing.md, bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            AngleAnimationGuide()
            Text(
                stringResource(R.string.angle_intro_help_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ShapeTokens.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.padding(Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    AngleIntroStep(
                        "1",
                        R.string.angle_intro_step_pick_title,
                        angleIntroPickBody(multiFrameEnabled),
                    )
                    AngleIntroStep(
                        "2",
                        R.string.angle_intro_step_capture_title,
                        stringResource(R.string.angle_intro_step_capture_body),
                    )
                    AngleIntroStep(
                        "3",
                        R.string.angle_intro_step_save_title,
                        angleIntroSaveBody(multiFrameEnabled),
                    )
                }
            }
            Text(
                stringResource(R.string.angle_intro_help_vertex),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (multiFrameEnabled) {
                // Freezing/capturing several frames only exists with the multi-frame gate ON.
                Text(
                    stringResource(R.string.angle_intro_help_safe_capture),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.angle_intro_help_precision),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            // With the gate OFF step 3 already IS the manual-save reminder, so the same paragraph
            // is not repeated; no capture button or multi-frame analysis is taught in that mode.
            AngleIntroNote(
                title = stringResource(R.string.angle_intro_limit_title),
                body = stringResource(R.string.angle_intro_limit_body),
            )
            Text(
                stringResource(R.string.angle_intro_help_tips),
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AngleIntroStep(number: String, titleRes: Int, body: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            modifier = Modifier.size(24.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    number,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(titleRes), style = MaterialTheme.typography.titleSmall)
            Text(
                body,
                style = OpenJumpTypes.Secondary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Step 1 body: with the multi-frame gate ON it teaches the real action (pause, press the localized
 * capture label, measure A-B-C afterwards). With the gate OFF no capture button or several frames
 * are promised: the existing generic pause hint is reused instead.
 */
@Composable
private fun angleIntroPickBody(multiFrameEnabled: Boolean): String = if (multiFrameEnabled) {
    stringResource(
        R.string.angle_intro_step_pick_body,
        stringResource(R.string.angle_workspace_capture),
    )
} else {
    stringResource(R.string.angle_workspace_capture_hint)
}

/**
 * Step 3 body: the multi-frame gate ON saves several measured frames by hand; the gate OFF keeps
 * the legacy single-video copy, whose reminder about the manual save is the precision help.
 */
@Composable
private fun angleIntroSaveBody(multiFrameEnabled: Boolean): String = if (multiFrameEnabled) {
    stringResource(R.string.angle_intro_step_save_body)
} else {
    stringResource(R.string.angle_intro_help_precision)
}

/** Small, visible limitation note; it does not carry the experimental encoder warning. */
@Composable
private fun AngleIntroNote(title: String, body: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ShapeTokens.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                painterResource(R.drawable.ic_info),
                contentDescription = null,
                modifier = Modifier.padding(top = 2.dp).size(18.dp),
                tint = OpenJumpTheme.colors.warning,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = OpenJumpTheme.colors.warning,
                )
                Text(
                    body,
                    style = OpenJumpTypes.Secondary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
