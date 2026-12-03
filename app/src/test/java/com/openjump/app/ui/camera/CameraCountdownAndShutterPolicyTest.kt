package com.openjump.app.ui.camera

import android.view.KeyEvent
import com.openjump.app.camera.JumpCameraState
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraCountdownAndShutterPolicyTest {
    @Test
    fun countdownOptionCyclesOffThreeFiveTenOff() {
        assertEquals(CameraCountdownOption.THREE, CameraCountdownOption.OFF.next())
        assertEquals(CameraCountdownOption.FIVE, CameraCountdownOption.THREE.next())
        assertEquals(CameraCountdownOption.TEN, CameraCountdownOption.FIVE.next())
        assertEquals(CameraCountdownOption.OFF, CameraCountdownOption.TEN.next())
        assertEquals(0, CameraCountdownOption.OFF.seconds)
        assertEquals(3, CameraCountdownOption.THREE.seconds)
        assertEquals(5, CameraCountdownOption.FIVE.seconds)
        assertEquals(10, CameraCountdownOption.TEN.seconds)
    }

    @Test
    fun volumeAndCameraKeysTriggerWhenReadyRecordingOrCountingDown() {
        for (keyCode in listOf(
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_CAMERA,
        )) {
            assertEquals(
                ShutterKeyDecision.TRIGGER_SHUTTER,
                CameraHardwareShutterPolicy.evaluateKeyEvent(
                    keyCode = keyCode,
                    isActionDown = true,
                    repeatCount = 0,
                    state = JumpCameraState.READY,
                    countdownActive = false,
                    dialogOpen = false,
                    permissionsGranted = true,
                    elapsedRealtimeMs = 1_000L,
                    lastTriggerMs = -1L,
                ),
            )
            assertEquals(
                ShutterKeyDecision.TRIGGER_SHUTTER,
                CameraHardwareShutterPolicy.evaluateKeyEvent(
                    keyCode = keyCode,
                    isActionDown = true,
                    repeatCount = 0,
                    state = JumpCameraState.RECORDING,
                    countdownActive = false,
                    dialogOpen = false,
                    permissionsGranted = true,
                    elapsedRealtimeMs = 2_000L,
                    lastTriggerMs = 1_000L,
                ),
            )
            assertEquals(
                ShutterKeyDecision.TRIGGER_SHUTTER,
                CameraHardwareShutterPolicy.evaluateKeyEvent(
                    keyCode = keyCode,
                    isActionDown = true,
                    repeatCount = 0,
                    state = JumpCameraState.READY,
                    countdownActive = true,
                    dialogOpen = false,
                    permissionsGranted = true,
                    elapsedRealtimeMs = 2_000L,
                    lastTriggerMs = 1_000L,
                ),
            )
        }
    }

    @Test
    fun actionUpAndRepeatsAreConsumedWithoutRetriggering() {
        assertEquals(
            ShutterKeyDecision.CONSUME_ONLY,
            CameraHardwareShutterPolicy.evaluateKeyEvent(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                isActionDown = false,
                repeatCount = 0,
                state = JumpCameraState.READY,
                countdownActive = false,
                dialogOpen = false,
                permissionsGranted = true,
                elapsedRealtimeMs = 1_000L,
                lastTriggerMs = -1L,
            ),
        )
        assertEquals(
            ShutterKeyDecision.CONSUME_ONLY,
            CameraHardwareShutterPolicy.evaluateKeyEvent(
                keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
                isActionDown = true,
                repeatCount = 1,
                state = JumpCameraState.READY,
                countdownActive = false,
                dialogOpen = false,
                permissionsGranted = true,
                elapsedRealtimeMs = 1_000L,
                lastTriggerMs = -1L,
            ),
        )
    }

    @Test
    fun rapidDoublePressFromBluetoothRemoteIsDebounced() {
        assertEquals(
            ShutterKeyDecision.CONSUME_ONLY,
            CameraHardwareShutterPolicy.evaluateKeyEvent(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                isActionDown = true,
                repeatCount = 0,
                state = JumpCameraState.RECORDING,
                countdownActive = false,
                dialogOpen = false,
                permissionsGranted = true,
                elapsedRealtimeMs = 1_200L,
                lastTriggerMs = 1_000L,
            ),
        )
        assertEquals(
            ShutterKeyDecision.TRIGGER_SHUTTER,
            CameraHardwareShutterPolicy.evaluateKeyEvent(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                isActionDown = true,
                repeatCount = 0,
                state = JumpCameraState.RECORDING,
                countdownActive = false,
                dialogOpen = false,
                permissionsGranted = true,
                elapsedRealtimeMs = 1_350L,
                lastTriggerMs = 1_000L,
            ),
        )
    }

    @Test
    fun unrelatedKeysDialogsMissingPermissionsAndErrorsPassThrough() {
        assertEquals(
            ShutterKeyDecision.IGNORE_PASS_THROUGH,
            CameraHardwareShutterPolicy.evaluateKeyEvent(
                keyCode = KeyEvent.KEYCODE_BACK,
                isActionDown = true,
                repeatCount = 0,
                state = JumpCameraState.READY,
                countdownActive = false,
                dialogOpen = false,
                permissionsGranted = true,
                elapsedRealtimeMs = 1_000L,
                lastTriggerMs = -1L,
            ),
        )
        assertEquals(
            ShutterKeyDecision.IGNORE_PASS_THROUGH,
            CameraHardwareShutterPolicy.evaluateKeyEvent(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                isActionDown = true,
                repeatCount = 0,
                state = JumpCameraState.READY,
                countdownActive = false,
                dialogOpen = true,
                permissionsGranted = true,
                elapsedRealtimeMs = 1_000L,
                lastTriggerMs = -1L,
            ),
        )
        assertEquals(
            ShutterKeyDecision.IGNORE_PASS_THROUGH,
            CameraHardwareShutterPolicy.evaluateKeyEvent(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                isActionDown = true,
                repeatCount = 0,
                state = JumpCameraState.READY,
                countdownActive = false,
                dialogOpen = false,
                permissionsGranted = false,
                elapsedRealtimeMs = 1_000L,
                lastTriggerMs = -1L,
            ),
        )
        assertEquals(
            ShutterKeyDecision.IGNORE_PASS_THROUGH,
            CameraHardwareShutterPolicy.evaluateKeyEvent(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                isActionDown = true,
                repeatCount = 0,
                state = JumpCameraState.ERROR,
                countdownActive = false,
                dialogOpen = false,
                permissionsGranted = true,
                elapsedRealtimeMs = 1_000L,
                lastTriggerMs = -1L,
            ),
        )
        assertEquals(
            ShutterKeyDecision.CONSUME_ONLY,
            CameraHardwareShutterPolicy.evaluateKeyEvent(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                isActionDown = true,
                repeatCount = 0,
                state = JumpCameraState.FINALIZING,
                countdownActive = false,
                dialogOpen = false,
                permissionsGranted = true,
                elapsedRealtimeMs = 1_000L,
                lastTriggerMs = -1L,
            ),
        )
    }
}
