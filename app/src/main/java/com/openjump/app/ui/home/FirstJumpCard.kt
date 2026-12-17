package com.openjump.app.ui.home

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.openjump.app.R
import com.openjump.app.protocol.ProtocolId
import com.openjump.app.ui.components.currentGuideModel
import com.openjump.app.ui.jumps.CMJ_APEX_MS
import com.openjump.app.ui.jumps.JumpGuideIllustration
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing

@Composable
internal fun FirstJumpCard(onTryJump: () -> Unit, onMoreExamples: (() -> Unit)?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("home-first-jump"),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = ShapeTokens.large,
        ) {
            BoxWithConstraints(Modifier.padding(Spacing.md)) {
                val stacked = maxWidth < 252.dp || LocalDensity.current.fontScale > 1.3f
                val previewWidth = (maxWidth * 0.30f).coerceIn(72.dp, 120.dp)
                if (stacked) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        JumpPreview(Modifier.width(88.dp).height(126.dp))
                        JumpPrompt(onTryJump)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        JumpPreview(Modifier.width(previewWidth).height(154.dp))
                        JumpPrompt(onTryJump)
                    }
                }
            }
        }
        if (onMoreExamples != null) {
            TextButton(onClick = onMoreExamples, modifier = Modifier.testTag("home-other-examples")) {
                Text(stringResource(R.string.home_other_examples))
            }
        }
    }
}

@Composable
private fun JumpPrompt(onTryJump: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(stringResource(R.string.home_example_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.home_example_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onTryJump,
            modifier = Modifier.heightIn(min = 48.dp).testTag("home-try-jump"),
        ) {
            Text(stringResource(R.string.home_example_jump))
        }
    }
}

@Composable
private fun JumpPreview(modifier: Modifier) {
    val dark = OpenJumpTheme.isDark
    val model = currentGuideModel().resolve(ProtocolId.CMJ.storageKey)
    val illustration = remember(dark, model) { JumpGuideIllustration(dark, ProtocolId.CMJ, model = model) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var played by rememberSaveable { mutableStateOf(false) }
    val time = remember { Animatable(if (played || !ValueAnimator.areAnimatorsEnabled()) CMJ_APEX_MS else 0f) }
    LaunchedEffect(lifecycle) {
        if (played || !ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!played) {
                val end = 5400f
                time.animateTo(end, tween(((end - time.value) / 2.4f).toInt(), easing = LinearEasing))
                played = true
            }
        }
    }
    Canvas(modifier) {
        illustration.drawPreview(drawContext.canvas.nativeCanvas, time.value, size.width, size.height)
    }
}
