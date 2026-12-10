package com.example.homepet

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.homepet.keyboard.InsetsKeyboardReporter
import com.example.homepet.ui.MimoApp

/** Hosts the Compose UI. The overlay (PetService/PetView) is untouched. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        InsetsKeyboardReporter.attach(this)      // fallback keyboard source while Mimo's own screen is in front
        setContent { MimoApp() }
    }

    override fun onStop() {
        InsetsKeyboardReporter.detach()
        super.onStop()
    }
}
