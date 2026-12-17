package com.openjump.app.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.R
import com.openjump.app.data.AthleteRepository
import com.openjump.app.data.JumpDatabase
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.video.VideoSourceInfo
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Consolidated instrumented UI tests for shared Compose components:
 * [ProtocolFeedbackBanner], [VideoPreparationOverlay], [DiscardConfirmDialog],
 * [AthleteAvatarPickerDialog], and [VideoSourceInfoRowContent].
 */
@RunWith(AndroidJUnit4::class)
class SharedComponentsInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val appContext: Context get() = ApplicationProvider.getApplicationContext()
    private val locale get() = context.resources.configuration.locales[0]

    // --- ProtocolFeedbackBanner -----------------------------------------------------------------

    @Test
    fun protocolFeedbackBannerAnnouncesMilestoneAndOmitsAbsentEvent() {
        compose.setContent {
            OpenJumpTheme {
                ProtocolFeedbackBanner(
                    text = "Left complete · next: right",
                    accessibilityText = "Left leg complete. Now mark the right leg.",
                    level = ProtocolFeedbackLevel.MILESTONE,
                )
            }
        }
        compose.onNodeWithContentDescription("Left leg complete. Now mark the right leg.").assertExists()
        compose.onAllNodesWithContentDescription("Left leg complete. Now mark the right leg.").assertCountEquals(1)
        compose.onAllNodesWithText("✓").assertCountEquals(0)
    }

    @Test
    fun protocolFeedbackBannerAbsentEventHasNoSemantics() {
        compose.setContent {
            OpenJumpTheme {
                ProtocolFeedbackBanner(text = null, accessibilityText = null, level = ProtocolFeedbackLevel.ATTEMPT)
            }
        }
        compose.onAllNodesWithContentDescription("").assertCountEquals(0)
    }

    // --- VideoPreparationOverlay ----------------------------------------------------------------

    @Test
    fun videoPreparationOverlayFastCompletionNeverDisplaysFeedback() {
        val title = context.getString(R.string.selector_video_loading)
        val active = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OpenJumpTheme { Box(Modifier.fillMaxSize()) { VideoPreparationOverlay(active.value) } }
        }
        compose.mainClock.advanceTimeBy(400L)
        compose.onNodeWithText(title).assertDoesNotExist()
        compose.runOnIdle { active.value = false }
        compose.mainClock.advanceTimeBy(1_000L)
        compose.onNodeWithText(title).assertDoesNotExist()
    }

    @Test
    fun videoPreparationOverlayImmediateHandoffShowsFeedback() {
        val title = context.getString(R.string.selector_video_loading)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OpenJumpTheme {
                Box(Modifier.fillMaxSize()) { VideoPreparationOverlay(active = true, delayMillis = 0L) }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText(title).assertIsDisplayed()
    }

    @Test
    fun videoPreparationOverlayLongPreparationAnnouncesAndHidesInBothThemes() {
        val title = context.getString(R.string.selector_video_loading)
        val active = mutableStateOf(true)
        val dark = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OpenJumpTheme(darkTheme = dark.value) {
                Box(Modifier.fillMaxSize()) { VideoPreparationOverlay(active.value) }
            }
        }
        compose.mainClock.advanceTimeBy(400L)
        compose.onNodeWithText(title).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(500L)
        compose.onNodeWithText(title).assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText(context.getString(R.string.video_preparing_long_hint)).assertIsDisplayed()
        compose.runOnIdle { dark.value = true }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.runOnIdle { active.value = false }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText(title).assertDoesNotExist()
    }

    // --- DiscardConfirmDialog -------------------------------------------------------------------

    @Test
    fun discardDialogShowsActionsMeetsTouchTargetsAndFiresCallbacks() {
        var confirms = 0
        var dismisses = 0
        compose.setContent {
            OpenJumpTheme {
                DiscardConfirmDialog(
                    title = "Title",
                    body = "Body",
                    onConfirm = { confirms++ },
                    onDismiss = { dismisses++ },
                )
            }
        }
        compose.onNodeWithText("Title").assertIsDisplayed()
        compose.onNodeWithText("Body").assertIsDisplayed()
        val discard = compose.onNodeWithText(context.getString(R.string.common_discard))
        val cancel = compose.onNodeWithText(context.getString(R.string.common_cancel))
        discard.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        cancel.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        cancel.performClick()
        assertEquals(0, confirms)
        assertEquals(1, dismisses)
        discard.performClick()
        assertEquals(1, confirms)
        assertEquals(1, dismisses)
    }

    @Test
    fun discardDialogUsesCustomLabels() {
        compose.setContent {
            OpenJumpTheme {
                DiscardConfirmDialog(
                    title = "Title",
                    body = "Body",
                    onConfirm = {},
                    onDismiss = {},
                    confirmLabel = "Yes, lose it",
                    dismissLabel = "Keep working",
                )
            }
        }
        compose.onNodeWithText("Yes, lose it").assertIsDisplayed()
        compose.onNodeWithText("Keep working").assertIsDisplayed()
        compose.onAllNodesWithText(context.getString(R.string.common_discard)).assertCountEquals(0)
    }

    // --- AthleteAvatarPickerDialog & Avatar Catalog ---------------------------------------------

    @Test
    fun avatarPickerBrandOrderSelectionAndRetiredFallback() {
        var chosen: String? = null
        compose.setContent {
            OpenJumpTheme {
                AthleteAvatarPickerDialog("Atleta 1", "avatar_frog_jump", {}, { chosen = it })
            }
        }
        compose.onNodeWithText(appContext.getString(R.string.athlete_avatar_group_openjump)).assertExists()
        compose.onNodeWithTag("avatar-picker-grid").performScrollToIndex(13)
        compose.onNodeWithText(appContext.getString(R.string.athlete_avatar_group_athletes)).assertIsDisplayed()
        compose.onNodeWithTag("avatar-picker-grid").performScrollToIndex(0)
        compose.onNodeWithContentDescription(appContext.getString(R.string.athlete_avatar_option, 2)).performClick()
        compose.onNodeWithText(appContext.getString(R.string.common_confirm)).performClick()
        assertEquals("avatar_frog_hero", chosen)
    }

    @Test
    fun avatarPickerConfirmingRetiredAvatarChoosesReplacement() {
        var chosen: String? = null
        compose.setContent {
            OpenJumpTheme {
                AthleteAvatarPickerDialog("Atleta 1", "avatar_gymnast", {}, { chosen = it })
            }
        }
        compose.onNodeWithText(appContext.getString(R.string.common_confirm)).performClick()
        assertEquals("avatar_mobility", chosen)
    }

    @Test fun avatarPickerEveryOptionSelectableInLightMode() = browseAllAvatars(dark = false)
    @Test fun avatarPickerEveryOptionSelectableInDarkMode() = browseAllAvatars(dark = true)

    private fun browseAllAvatars(dark: Boolean) {
        var chosen: String? = null
        compose.setContent {
            OpenJumpTheme(darkTheme = dark) {
                AthleteAvatarPickerDialog("Avatar test", "avatar_frog_jump", {}, { chosen = it })
            }
        }
        compose.waitForIdle()
        var gridIndex = 0
        var ordinal = 1
        AthleteAvatarCatalog.groups.forEachIndexed { groupIndex, group ->
            compose.onNodeWithTag("avatar-picker-grid").performScrollToIndex(gridIndex++)
            compose.onNodeWithText(appContext.getString(group.titleRes)).assertIsDisplayed()
            group.options.forEach { option ->
                compose.onNodeWithTag("avatar-picker-grid").performScrollToIndex(gridIndex++)
                compose.onNodeWithContentDescription(appContext.getString(R.string.athlete_avatar_option, ordinal++))
                    .assertIsDisplayed().performClick().assertIsSelected()
                assertEquals(option, AthleteAvatarCatalog.find(option.key))
            }
            if (groupIndex == 0) gridIndex++
        }
        compose.onNodeWithText(appContext.getString(R.string.common_confirm)).performClick()
        assertEquals("avatar_sculptor", chosen)
    }

    @Test
    fun avatarResourcesDecodeBoundedAndSurviveRoomReopen() = runBlocking {
        AthleteAvatarCatalog.options.forEach { option ->
            val bitmap = BitmapFactory.decodeResource(appContext.resources, option.drawableRes)
            assertNotNull(option.key, bitmap)
            assertTrue(option.key, bitmap.width in 192..256 && bitmap.height == bitmap.width)
            assertTrue(option.key, bitmap.allocationByteCount <= 256 * 256 * 4)
            bitmap.recycle()
            assertEquals(option.key, appContext.resources.getResourceEntryName(option.drawableRes))
        }

        val name = "avatar-persistence-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(appContext, JumpDatabase::class.java, name).build()
        var database = open()
        try {
            val repository = AthleteRepository(database.athleteDao())
            val keys = AthleteAvatarCatalog.options.map { it.key } +
                listOf("avatar_img02_r1_c1", "avatar_gymnast", null, "unknown-avatar")
            val ids = keys.mapIndexed { index, key -> repository.create("Avatar $index", avatarKey = key) }
            database.close()
            database = open()
            val reopened = AthleteRepository(database.athleteDao())
            ids.zip(keys).forEach { (id, key) ->
                assertEquals(key, reopened.byId(id)!!.avatarKey)
                assertEquals(AthleteAvatarCatalog.find(key), AthleteAvatarCatalog.find(reopened.byId(id)!!.avatarKey))
            }
        } finally {
            database.close()
            appContext.deleteDatabase(name)
        }
    }

    // --- VideoSourceInfoRowContent --------------------------------------------------------------

    private fun fullVideoInfo() = VideoSourceInfo(
        videoUri = "content://test/clip",
        encodedWidth = 1280,
        encodedHeight = 720,
        durationUs = 40_000L,
        playbackDurationUs = 40_000L,
        frameCount = 5,
        ptsFramesPerSecond = 119.8,
        nominalFrameRate = 120.0,
        metadataCaptureFrameRate = null,
        codecMimeType = "video/avc",
        declaredAverageBitrateBps = 10_000_000,
        medianDeltaUs = 8_347L,
        gapThresholdUs = 16_694L,
        gapCount = 0,
        largestGapUs = 8_347L,
        sizeBytes = 12_300_000L,
        sizeMegabytesDecimal = 12.3,
    )

    private fun setVideoInfoContent(
        info: VideoSourceInfo,
        isSizeLoading: Boolean = false,
        dark: Boolean = false,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                OpenJumpTheme(darkTheme = dark) {
                    VideoSourceInfoRowContent(info = info, isSizeLoading = isSizeLoading)
                }
            }
        }
    }

    @Test
    fun videoSourceInfoSummarySheetGeometryAndCloseWork() {
        setVideoInfoContent(fullVideoInfo())
        val effective = VideoSourceInfoFormat.effectiveFps(locale, 119.8)
        val nominal = VideoSourceInfoFormat.nominalFps(locale, 120.0)
        compose.onNodeWithTag("video-source-summary").assertIsDisplayed()
        compose.onNodeWithTag("video-source-summary").assertTextContains("720p", substring = true)
        compose.onNodeWithTag("video-source-summary").assertTextContains(effective, substring = true)
        compose.onNodeWithText("720×1280").assertDoesNotExist()
        compose.onNodeWithTag("video-source-details-button").assertIsDisplayed().performClick()
        compose.onNodeWithTag("video-source-sheet").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.video_source_effective_fps)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.video_source_nominal_fps)).assertIsDisplayed()
        compose.onNodeWithText(nominal, substring = true).assertExists()
        compose.onNodeWithText("1280×720", substring = true).assertExists()
        compose.onNodeWithText(context.getString(R.string.video_source_close)).performScrollTo().performClick()
        compose.onNodeWithTag("video-source-sheet").assertDoesNotExist()
    }

    @Test
    fun videoSourceInfoUnknownCodecPortraitAndVfrGapsRenderProperly() {
        setVideoInfoContent(fullVideoInfo().copy(codecMimeType = "video/x-raw", sizeBytes = null, sizeMegabytesDecimal = null))
        compose.onNodeWithTag("video-source-summary").assertTextContains(VideoSourceInfoFormat.UNKNOWN, substring = true)
        compose.onNodeWithTag("video-source-details-button").performClick()
        compose.onNodeWithTag("video-source-sheet").assertIsDisplayed()
        compose.onNodeWithText("video/x-raw").assertDoesNotExist()
        compose.onAllNodesWithText(VideoSourceInfoFormat.UNKNOWN).assertCountEquals(2)
    }

    @Test
    fun videoSourceInfoPortraitKeepsGeometryWithoutSwap() {
        setVideoInfoContent(fullVideoInfo().copy(encodedWidth = 720, encodedHeight = 1280))
        compose.onNodeWithTag("video-source-summary").assertTextContains("720×1280", substring = true)
    }

    @Test
    fun videoSourceInfoVfrGapsAndLoadingDarkLargeFontStayUsable() {
        setVideoInfoContent(fullVideoInfo().copy(gapCount = 2, largestGapUs = 100_000L), isSizeLoading = true, dark = true, fontScale = 1.5f)
        compose.onNodeWithTag("video-source-summary").assertIsDisplayed()
        compose.onNodeWithTag("video-source-summary").assertTextContains(VideoSourceInfoFormat.LOADING, substring = true)
        compose.onNodeWithTag("video-source-details-button").assertIsDisplayed().performClick()
        compose.onNodeWithTag("video-source-sheet").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.video_source_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.video_source_gaps)).assertIsDisplayed()
        val expectedGaps = context.getString(
            R.string.video_source_gaps_value,
            2,
            VideoSourceInfoFormat.gapLargestMs(locale, 100_000L),
        )
        compose.onNodeWithText(expectedGaps).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.video_source_close)).performScrollTo().performClick()
        compose.onNodeWithTag("video-source-sheet").assertDoesNotExist()
    }
}
