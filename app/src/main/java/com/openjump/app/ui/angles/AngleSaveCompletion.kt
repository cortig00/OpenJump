package com.openjump.app.ui.angles

import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.openjump.app.R
import com.openjump.app.data.mobility.MobilityReading
import com.openjump.app.data.mobility.MobilityTest
import kotlinx.coroutines.CancellationException

/** The angular analysis is already durable. Only retry the optional mobility write. */
@Composable
internal fun AngleSaveCompletion(
    state: AngleMultiFrameSaveState,
    test: MobilityTest?,
    left: Double?,
    right: Double?,
    saveMobility: suspend (Long, MobilityReading) -> Unit,
    openAnalysis: (Long) -> Unit,
) {
    // Restore the pending decision even if the recreated editor has not reopened its video.
    var pendingRoot by rememberSaveable { mutableStateOf<Long?>(null) }
    val rootId = pendingRoot ?: when (state) {
        is AngleMultiFrameSaveState.Saved -> state.rootId
        is AngleMultiFrameSaveState.AlreadySaved -> state.rootId
        else -> null
    } ?: return
    if (rootId <= 0L) return

    var failed by rememberSaveable(rootId) { mutableStateOf(false) }
    BackHandler(enabled = !failed) { /* Wait for the write before leaving the editor. */ }
    LaunchedEffect(rootId, failed) {
        if (failed) return@LaunchedEffect
        if (test?.isAngular == true &&
            (left != null || right != null)
        ) {
            pendingRoot = rootId
            try {
                saveMobility(rootId, MobilityReading(test = test, left = left, right = right))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
                return@LaunchedEffect
            }
        }
        openAnalysis(rootId)
    }

    if (failed) {
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text(stringResource(R.string.angle_saved_title)) },
            text = { Text(stringResource(R.string.mobility_video_save_error)) },
            confirmButton = {
                TextButton(onClick = { failed = false }, modifier = Modifier.testTag("mobility-save-retry")) {
                    Text(stringResource(R.string.common_retry))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { openAnalysis(rootId) },
                    modifier = Modifier.testTag("mobility-save-open-analysis"),
                ) {
                    Text(stringResource(R.string.mobility_video_open_analysis))
                }
            },
        )
    }
}
