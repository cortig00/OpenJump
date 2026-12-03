package com.openjump.app

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.openjump.app.ui.AppNav
import com.openjump.app.ui.camera.CameraHardwareShutterHost

class MainActivity : AppCompatActivity(), CameraHardwareShutterHost {
    private var shutterKeyHandler: ((KeyEvent) -> Boolean)? = null

    override fun setCameraShutterKeyHandler(handler: ((KeyEvent) -> Boolean)?) {
        shutterKeyHandler = handler
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (shutterKeyHandler?.invoke(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AppNav()
        }
    }
}
