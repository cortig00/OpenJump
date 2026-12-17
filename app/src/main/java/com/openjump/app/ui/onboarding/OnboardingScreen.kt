package com.openjump.app.ui.onboarding

import android.animation.ValueAnimator
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openjump.app.OpenJumpApp
import com.openjump.app.R
import com.openjump.app.data.AthleteEntity
import com.openjump.app.data.DEFAULT_ATHLETE_NAME
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.settings.DisplayPreferences
import com.openjump.app.settings.ExperienceMode
import com.openjump.app.settings.DisplayPreferencesStore
import com.openjump.app.settings.UnitPreset
import com.openjump.app.ui.angles.AngleGuideIllustration
import com.openjump.app.ui.components.AthleteAvatar
import com.openjump.app.ui.components.AthleteAvatarPickerDialog
import com.openjump.app.ui.components.AthleteSelector
import com.openjump.app.ui.components.OpenJumpTopAppBar
import com.openjump.app.ui.components.currentGuideModel
import com.openjump.app.ui.currentAppLocale
import com.openjump.app.ui.encoder.EncoderIllustration
import com.openjump.app.ui.jumps.JumpWelcomeIllustration
import com.openjump.app.ui.settings.CustomUnitsSheet
import com.openjump.app.ui.settings.SportsPreview
import com.openjump.app.ui.settings.ThemeChoices
import com.openjump.app.ui.settings.UnitPresetChoices
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing
import kotlinx.coroutines.launch

private enum class Step { WELCOME, PROFILE, BASICS }

@Composable
internal fun OnboardingScreen(
    app: OpenJumpApp,
    activeAthletes: List<AthleteEntity>,
    athletesLoading: Boolean,
    selectedAthleteId: Long?,
    replay: Boolean = false,
    onClose: () -> Unit,
) {
    val store = app.onboardingPreferencesStore
    var step by rememberSaveable {
        mutableStateOf(if (replay) Step.WELCOME else Step.entries.getOrNull(store.progress) ?: Step.WELCOME)
    }
    fun goTo(next: Step) {
        step = next
        if (!replay) store.progress = next.ordinal
    }
    var athleteName by rememberSaveable { mutableStateOf("") }
    var avatarKey by rememberSaveable { mutableStateOf<String?>(null) }
    var targetAthleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var initializedProfile by rememberSaveable { mutableStateOf(false) }
    var createdAthleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showAvatarPicker by remember { mutableStateOf(false) }
    var savingAthlete by remember { mutableStateOf(false) }
    var profileError by remember { mutableStateOf(false) }
    var nameError by remember { mutableStateOf(false) }

    val mode by app.experienceModeStore.mode.collectAsStateWithLifecycle()
    val displayPreferences by app.displayPreferencesStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    // Hide only the bootstrap name. A blank prompt must never rename another profile.
    val defaultProfile = activeAthletes.singleOrNull()?.takeIf { it.displayName == DEFAULT_ATHLETE_NAME }
    val canUseDefault = activeAthletes.isEmpty() || (defaultProfile != null && targetAthleteId == defaultProfile.id)
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(step, athletesLoading, activeAthletes, selectedAthleteId) {
        if (step == Step.PROFILE && !athletesLoading && !initializedProfile) {
            val target = activeAthletes.firstOrNull { it.id == selectedAthleteId && it.archivedAt == null }
                ?: activeAthletes.singleOrNull()
            targetAthleteId = target?.id
            athleteName = target?.takeUnless { it.id == defaultProfile?.id }?.displayName.orEmpty()
            avatarKey = target?.avatarKey
            initializedProfile = true
        }
    }


    fun back() {
        if (savingAthlete) return
        if (step == Step.WELCOME) onClose() else goTo(Step.entries[step.ordinal - 1])
    }
    BackHandler(enabled = replay || step != Step.WELCOME) { back() }

    fun selectProfile(athlete: AthleteEntity) {
        targetAthleteId = athlete.id
        athleteName = athlete.displayName
        avatarKey = athlete.avatarKey
        createdAthleteId = null
        profileError = false
        nameError = false
    }

    fun saveAthleteAndContinue() {
        if (savingAthlete || athletesLoading || !initializedProfile) return
        val cleanName = athleteName.trim().ifEmpty { if (canUseDefault) DEFAULT_ATHLETE_NAME else "" }
        if (cleanName.isEmpty()) {
            nameError = true
            return
        }
        savingAthlete = true
        profileError = false
        nameError = false
        scope.launch {
            try {
                val repository = app.athleteRepository
                val priorId = targetAthleteId ?: createdAthleteId
                val athleteId = if (priorId != null) {
                    val existing = repository.activeById(priorId)
                        ?: throw IllegalStateException("The selected athlete is no longer active.")
                    val edited = existing.copy(displayName = cleanName, avatarKey = avatarKey)
                    if (edited != existing && !repository.update(edited)) {
                        throw IllegalStateException("The athlete profile could not be updated.")
                    }
                    existing.id
                } else {
                    if (athletesLoading || activeAthletes.isNotEmpty()) {
                        throw IllegalStateException("Select an active athlete before continuing.")
                    }
                    val newId = repository.create(displayName = cleanName)
                    createdAthleteId = newId
                    val created = repository.activeById(newId)
                        ?: throw IllegalStateException("The new athlete could not be loaded.")
                    if (created.avatarKey != avatarKey &&
                        !repository.update(created.copy(displayName = cleanName, avatarKey = avatarKey))
                    ) {
                        throw IllegalStateException("The athlete profile could not be updated.")
                    }
                    newId
                }
                if (!app.selectedAthleteStore.select(repository, athleteId)) {
                    throw IllegalStateException("The athlete could not be selected.")
                }
                targetAthleteId = athleteId
                createdAthleteId = null
                goTo(Step.BASICS)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                profileError = true
            } finally {
                savingAthlete = false
            }
        }
    }

    if (showAvatarPicker) {
        AthleteAvatarPickerDialog(
            displayName = athleteName.ifBlank { if (canUseDefault) DEFAULT_ATHLETE_NAME else "" },
            selectedKey = avatarKey,
            onDismiss = { showAvatarPicker = false },
            onConfirm = {
                if (avatarKey != it) {
                    avatarKey = it
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                showAvatarPicker = false
            },
        )
    }

    Scaffold(
        topBar = {
            OpenJumpTopAppBar(
                title = stringResource(R.string.app_name),
                showBrandLogo = true,
                onNavigationClick = null,
                navigationContentDescription = stringResource(R.string.common_back),
                actions = {
                    TextButton(
                        onClick = onClose,
                        enabled = !savingAthlete,
                        modifier = Modifier.testTag("onboarding-skip"),
                    ) { Text(stringResource(if (replay) R.string.video_source_close else R.string.onboarding_skip)) }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val content = Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = Spacing.screenHorizontal)
            if (!imeVisible) {
                Row(
                    modifier = content.padding(vertical = Spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Step.entries.forEach { item ->
                        Surface(
                            modifier = Modifier.weight(1f).height(5.dp),
                            shape = ShapeTokens.full,
                            color = if (item <= step) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {}
                    }
                    Text(
                        stringResource(R.string.onboarding_step, step.ordinal + 1, Step.entries.size),
                        style = OpenJumpTypes.Label,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Crossfade(
                targetState = step,
                modifier = Modifier.weight(1f).widthIn(max = 600.dp).fillMaxWidth(),
                animationSpec = tween(180),
                label = "welcome-page",
            ) { page ->
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.lg),
                ) {
                    when (page) {
                        Step.WELCOME -> WelcomeStep()
                        Step.PROFILE -> {
                            AthleteStep(
                                mode = mode,
                                canUseDefault = canUseDefault,
                                athletes = activeAthletes,
                                athletesLoading = athletesLoading || !initializedProfile,
                                selectedAthleteId = targetAthleteId ?: selectedAthleteId,
                                name = athleteName,
                                avatarKey = avatarKey,
                                nameError = nameError,
                                profileError = profileError,
                                saving = savingAthlete,
                                onAthleteSelected = { id -> activeAthletes.firstOrNull { it.id == id }?.let(::selectProfile) },
                                onNameChanged = { athleteName = it; nameError = false; profileError = false },
                                onChooseAvatar = { showAvatarPicker = true },
                                onDone = ::saveAthleteAndContinue,
                            )
                            ModeStep(mode, app.experienceModeStore::set)
                        }
                        Step.BASICS -> BasicsStep(
                            preferences = displayPreferences,
                            store = app.displayPreferencesStore,
                        )
                    }
                }
            }
            Row(
                modifier = content.padding(vertical = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (step != Step.WELCOME) {
                    TextButton(onClick = ::back, enabled = !savingAthlete, modifier = Modifier.testTag("onboarding-previous")) {
                        Text(stringResource(R.string.common_back))
                    }
                }
                val keyboard = LocalSoftwareKeyboardController.current
                Button(
                    onClick = {
                        keyboard?.hide()
                        when (step) {
                            Step.WELCOME -> goTo(Step.PROFILE)
                            Step.PROFILE -> saveAthleteAndContinue()
                            Step.BASICS -> onClose()
                        }
                    },
                    enabled = step != Step.PROFILE || (!athletesLoading && initializedProfile && !savingAthlete),
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("onboarding-next"),
                ) {
                    Text(stringResource(when {
                        savingAthlete -> R.string.onboarding_saving
                        step == Step.BASICS -> if (replay) R.string.video_source_close else R.string.onboarding_finish_start
                        else -> R.string.onboarding_next
                    }))
                }
            }
        }
    }
}

private enum class Tool(val title: Int, val body: Int, val icon: Int, val end: Float, val still: Float) {
    JUMP(R.string.home_jumps_title, R.string.home_jumps_description, R.drawable.ic_jumps, JumpWelcomeIllustration.END_MS, JumpWelcomeIllustration.END_MS),
    ENCODER(R.string.home_encoder_title, R.string.home_encoder_description, R.drawable.ic_encoder, 11400f, 8650f),
    ANGLES(R.string.home_angles_title, R.string.home_angles_description, R.drawable.ic_angles, 11200f, 9600f),
}

@Composable
private fun WelcomeStep() {
    var selected by rememberSaveable { mutableStateOf(Tool.JUMP) }
    var replay by remember { mutableStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(stringResource(R.string.onboarding_welcome_title), style = OpenJumpTypes.ScreenTitle)
        Text(stringResource(R.string.onboarding_welcome_body), style = OpenJumpTypes.Body, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Crossfade(
        targetState = selected,
        modifier = Modifier.widthIn(max = 396.dp).fillMaxWidth().aspectRatio(600f / 330f).clip(ShapeTokens.large),
        animationSpec = tween(160),
        label = "tool-preview",
    ) { tool ->
        key(replay) { Preview(tool) }
    }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Tool.entries.forEach { tool ->
            ChoiceRow(
                title = stringResource(tool.title),
                description = stringResource(tool.body),
                selected = tool == selected,
                onClick = { if (selected == tool) replay++ else selected = tool },
                icon = tool.icon,
            )
        }
    }
}

@Composable
private fun Preview(tool: Tool) {
    val dark = OpenJumpTheme.isDark
    val model = currentGuideModel()
    val locale = currentAppLocale()
    val draw: (android.graphics.Canvas, Float, Float, Float) -> Unit = remember(tool, dark, model, locale) {
        when (tool) {
            Tool.JUMP -> JumpWelcomeIllustration(dark, model.resolve(ProtocolId.CMJ.storageKey), locale)::draw
            Tool.ANGLES -> AngleGuideIllustration(dark, model.resolve("angle-squat"), locale)::draw
            Tool.ENCODER -> EncoderIllustration(dark, model = model.resolve("PLATE"))::draw
        }
    }
    val time = remember(tool) { Animatable(if (ValueAnimator.areAnimatorsEnabled()) 0f else tool.still) }
    LaunchedEffect(tool) {
        if (ValueAnimator.areAnimatorsEnabled()) {
            time.animateTo(tool.end, tween((tool.end / 2.4f).toInt(), easing = LinearEasing))
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        draw(drawContext.canvas.nativeCanvas, time.value, size.width, size.height)
    }
}

@Composable
private fun ModeStep(selected: ExperienceMode, onSelected: (ExperienceMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(stringResource(R.string.onboarding_mode_prompt), style = OpenJumpTypes.SectionTitle)
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
            val stacked = maxWidth < 290.dp || LocalDensity.current.fontScale > 1.3f
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ExperienceMode.entries.forEach { mode ->
                        ModeCard(mode, selected == mode, onSelected, Modifier.fillMaxWidth())
                    }
                }
            } else {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    ExperienceMode.entries.forEach { mode ->
                        ModeCard(mode, selected == mode, onSelected, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeCard(
    mode: ExperienceMode,
    selected: Boolean,
    onSelected: (ExperienceMode) -> Unit,
    modifier: Modifier,
) {
    val personal = mode == ExperienceMode.PERSONAL
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.testTag("onboarding-mode-${mode.name}"),
        shape = ShapeTokens.large,
        color = if (selected) scheme.primaryContainer.copy(alpha = .46f) else scheme.surfaceContainerLow,
        border = if (selected) BorderStroke(2.dp, scheme.primary) else BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Box(
            Modifier.selectable(selected = selected, role = Role.RadioButton) { onSelected(mode) }
                .padding(Spacing.md),
        ) {
            if (selected) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.align(Alignment.TopEnd).size(20.dp)
                        .background(scheme.primary, CircleShape).padding(3.dp),
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Image(
                    painterResource(if (personal) R.drawable.avatar_frog_jump else R.drawable.avatar_frog_coach),
                    contentDescription = null,
                    modifier = Modifier.size(72.dp).clip(CircleShape),
                )
                Text(
                    stringResource(if (personal) R.string.mode_personal else R.string.mode_coach),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(
                        if (personal) R.string.onboarding_mode_personal_body else R.string.onboarding_mode_coach_body,
                    ),
                    style = OpenJumpTypes.Secondary,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun EditableAvatar(name: String, avatarKey: String?, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val changeLabel = stringResource(R.string.athlete_avatar_change)
    val scale = remember { Animatable(if (ValueAnimator.areAnimatorsEnabled()) .86f else 1f) }
    LaunchedEffect(avatarKey) {
        if (ValueAnimator.areAnimatorsEnabled()) {
            scale.snapTo(.86f)
            scale.animateTo(1f, spring(dampingRatio = .62f, stiffness = 360f))
        } else {
            scale.snapTo(1f)
        }
    }
    Box(
        modifier = Modifier.size(124.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(ShapeTokens.large)
            .background(scheme.primaryContainer, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = changeLabel }
            .testTag("onboarding-avatar"),
        contentAlignment = Alignment.Center,
    ) {
        AthleteAvatar(name, avatarKey, size = 112.dp)
        Icon(
            painterResource(R.drawable.ic_edit),
            contentDescription = null,
            tint = scheme.onPrimary,
            modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                .size(36.dp).background(scheme.surface, CircleShape).padding(3.dp)
                .background(scheme.primary, CircleShape).padding(6.dp),
        )
    }
}

@Composable
private fun AthleteStep(
    mode: ExperienceMode,
    canUseDefault: Boolean,
    athletes: List<AthleteEntity>,
    athletesLoading: Boolean,
    selectedAthleteId: Long?,
    name: String,
    avatarKey: String?,
    nameError: Boolean,
    profileError: Boolean,
    saving: Boolean,
    onAthleteSelected: (Long) -> Unit,
    onNameChanged: (String) -> Unit,
    onChooseAvatar: () -> Unit,
    onDone: () -> Unit,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val prompt = stringResource(
        when {
            athletes.size > 1 -> R.string.athlete_name
            mode == ExperienceMode.COACH -> R.string.onboarding_first_athlete
            else -> R.string.onboarding_your_name
        },
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Text(
            stringResource(R.string.onboarding_profile_title),
            style = OpenJumpTypes.ScreenTitle,
            modifier = Modifier.fillMaxWidth(),
        )
        if (athletesLoading) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator()
                Text(stringResource(R.string.athlete_selector_loading), style = OpenJumpTypes.Secondary)
            }
        } else if (athletes.count { it.archivedAt == null } > 1) {
            AthleteSelector(
                athletes = athletes,
                selectedAthleteId = selectedAthleteId,
                onAthleteSelected = onAthleteSelected,
                loading = false,
            )
        }
        if (!athletesLoading) {
            EditableAvatar(
                name = name.ifBlank { if (canUseDefault) DEFAULT_ATHLETE_NAME else "" },
                avatarKey = avatarKey,
                enabled = !saving,
                onClick = {
                    keyboardController?.hide()
                    onChooseAvatar()
                },
            )
        }
        OutlinedTextField(
            value = name,
            onValueChange = onNameChanged,
            modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth()
                .semantics { contentDescription = prompt }
                .testTag("onboarding-athlete-name"),
            enabled = !saving && !athletesLoading,
            singleLine = true,
            shape = ShapeTokens.large,
            textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
            placeholder = { Text(prompt, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
            isError = nameError,
            supportingText = if (nameError) {
                { Text(stringResource(R.string.onboarding_name_required)) }
            } else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                keyboardController?.hide()
                onDone()
            }),
        )
        if (profileError) {
            Text(
                stringResource(R.string.onboarding_profile_error),
                color = MaterialTheme.colorScheme.error,
                style = OpenJumpTypes.Secondary,
            )
        }
    }
}

@Composable
private fun BasicsStep(preferences: DisplayPreferences, store: DisplayPreferencesStore) {
    var showCustomUnits by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(stringResource(R.string.onboarding_basics_title), style = OpenJumpTypes.ScreenTitle)
        Text(stringResource(R.string.onboarding_basics_body), style = OpenJumpTypes.Body, color = MaterialTheme.colorScheme.onSurfaceVariant)
        UnitPresetChoices(preferences) { profile ->
            if (profile != null) store.setUnitProfile(profile)
            showCustomUnits = profile == null || profile.preset() == UnitPreset.CUSTOM
        }
        SportsPreview(preferences.unitProfile)
        ThemeChoices(
            selectedTheme = preferences.themeMode,
            dynamicColor = preferences.dynamicColor,
            colorblindMode = preferences.colorblindMode,
            onSelectTheme = store::setThemeMode,
        )
    }
    if (showCustomUnits) {
        CustomUnitsSheet(
            profile = preferences.unitProfile,
            onChange = store::updateUnitProfile,
            onDismiss = { showCustomUnits = false },
        )
    }
}

@Composable
private fun ChoiceRow(title: String, description: String?, selected: Boolean, onClick: () -> Unit, @DrawableRes icon: Int? = null) {
    val selectionDescription = stringResource(if (selected) R.string.settings_units_selected else R.string.settings_units_not_selected)
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = if (description == null) 56.dp else 72.dp).selectable(
            selected = selected,
            role = Role.RadioButton,
            onClick = onClick,
        ).semantics { stateDescription = selectionDescription },
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = ShapeTokens.medium,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = ShapeTokens.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Icon(
                        painter = painterResource(icon),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(Spacing.sm),
                    )
                }
            } else RadioButton(selected = selected, onClick = null)
            Column(
                modifier = Modifier.weight(1f).padding(start = Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                description?.let {
                    Text(it, style = OpenJumpTypes.Secondary, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (icon != null) RadioButton(selected = selected, onClick = null)
        }
    }
}
