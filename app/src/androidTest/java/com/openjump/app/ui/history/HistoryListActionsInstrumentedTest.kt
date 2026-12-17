package com.openjump.app.ui.history

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.openjump.app.R
import com.openjump.app.data.RecentEncoderSession
import com.openjump.app.data.RecentMeasurement
import com.openjump.app.ui.theme.OpenJumpTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Consolidated instrumented tests for history list row deletion actions (empty encoder rows)
 * and append-page error/retry footer behavior.
 */
@RunWith(AndroidJUnit4::class)
class HistoryListActionsInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val deleteLabel get() = context.getString(R.string.result_delete_action)
    private val moreLabel get() = context.getString(R.string.encoder_reference_more_options)

    private fun emptySession(id: Long = 1L) = RecentEncoderSession(
        id = id,
        dateTime = 1_000L,
        exercise = "BENCH_PRESS",
        loadKg = 60.0,
        validRepetitions = 0,
        bestMcv = null,
    )

    private fun retainedJumpItems() = listOf(
        MeasurementHistoryItem.Jump(
            RecentMeasurement(
                id = 1L,
                dateTime = 1_000L,
                protocolId = "CMJ",
                primaryMetricKey = "HEIGHT_CM",
                primaryMetricValue = 42.0,
                primaryMetricUnit = "CENTIMETER",
                side = null,
            ),
        ),
    )

    // --- Empty encoder row deletion -------------------------------------------------------------

    @Test
    fun emptyEncoderRowOffersDeleteInOptionsMenu() {
        var deletes = 0
        compose.setContent {
            OpenJumpTheme {
                HistoryEntryRow(
                    item = MeasurementHistoryItem.Encoder(emptySession()),
                    onClick = {},
                    onDelete = { deletes++ },
                )
            }
        }
        compose.onNodeWithText(deleteLabel).assertDoesNotExist()
        compose.onNodeWithContentDescription(moreLabel).assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithText(deleteLabel).assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(1, deletes)
    }

    @Test
    fun deletingEncoderRowDisablesDeleteButton() {
        compose.setContent {
            OpenJumpTheme {
                HistoryEntryRow(
                    item = MeasurementHistoryItem.Encoder(emptySession()),
                    onClick = {},
                    onDelete = {},
                    deleting = true,
                )
            }
        }
        compose.onNodeWithContentDescription(moreLabel).assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText(deleteLabel).assertDoesNotExist()
    }

    @Test
    fun nonEmptyEncoderAndJumpRowsOfferNoDelete() {
        compose.setContent {
            OpenJumpTheme {
                HistoryEntryRow(
                    item = MeasurementHistoryItem.Encoder(emptySession(id = 2L).copy(validRepetitions = 3, bestMcv = 0.71)),
                    onClick = {},
                    onDelete = null,
                )
            }
        }
        compose.onNodeWithContentDescription(moreLabel).assertDoesNotExist()
        compose.onNodeWithText(deleteLabel).assertDoesNotExist()
    }

    @Test
    fun jumpRowOffersNoDelete() {
        compose.setContent {
            OpenJumpTheme {
                HistoryEntryRow(item = retainedJumpItems().single(), onClick = {}, onDelete = null)
            }
        }
        compose.onNodeWithContentDescription(moreLabel).assertDoesNotExist()
        compose.onNodeWithText(deleteLabel).assertDoesNotExist()
    }

    // --- Append error footer --------------------------------------------------------------------

    private fun setFooterContent(state: HistoryScreenState, onLoadMore: () -> Unit) {
        compose.setContent {
            OpenJumpTheme {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(state.items, key = { it.id }) { item -> Text("entry-${item.id}") }
                    historyListFooter(state, onLoadMore = onLoadMore)
                }
            }
        }
    }

    @Test
    fun appendErrorKeepsItemsAndShowsRetryInsteadOfLoadMore() {
        var retries = 0
        setFooterContent(
            state = HistoryScreenState(items = retainedJumpItems(), loading = false, error = true, canLoadMore = true),
            onLoadMore = { retries++ },
        )
        compose.onNodeWithText("entry-1").assertExists()
        compose.onNodeWithText(context.getString(R.string.history_error_title)).assertExists()
        compose.onNodeWithText(context.getString(R.string.history_error_body)).assertExists()
        compose.onNodeWithText(context.getString(R.string.history_load_more)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.history_retry)).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun retryDisabledWhileReloadInFlight() {
        setFooterContent(
            state = HistoryScreenState(items = retainedJumpItems(), loading = true, error = true, canLoadMore = true),
            onLoadMore = {},
        )
        compose.onNodeWithText("entry-1").assertExists()
        compose.onNodeWithText(context.getString(R.string.history_retry)).assertIsNotEnabled()
    }

    @Test
    fun noErrorKeepsPlainLoadMoreWithoutErrorCopy() {
        var loads = 0
        setFooterContent(
            state = HistoryScreenState(items = retainedJumpItems(), loading = false, error = false, canLoadMore = true),
            onLoadMore = { loads++ },
        )
        compose.onNodeWithText(context.getString(R.string.history_load_more)).assertIsEnabled().performClick()
        compose.onNodeWithText(context.getString(R.string.history_error_title)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, loads) }
    }
}
