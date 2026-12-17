package com.openjump.app.ui.protocol

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.openjump.app.R
import com.openjump.app.protocol.MeasurementSide
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.ui.jumps.JumpProtocolGuideContent
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JumpProtocolGuideSheet(
    protocolId: ProtocolId,
    guidance: ProtocolGuidance,
    selectedSide: MeasurementSide? = null,
    markMovementStart: Boolean = false,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        contentWindowInsets = { WindowInsets.navigationBars },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f),
        ) {
            Text(
                stringResource(R.string.protocol_full_guide),
                modifier = Modifier
                    .padding(horizontal = Spacing.screenHorizontal)
                    .padding(bottom = Spacing.sm)
                    .semantics { heading() },
                style = OpenJumpTypes.ScreenTitle,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.md),
            ) {
                JumpProtocolGuideContent(
                    protocolId = protocolId,
                    guidance = guidance,
                    selectedSide = selectedSide,
                    markMovementStart = markMovementStart,
                )
                Spacer(Modifier.height(Spacing.sm))
            }
        }
    }
}
