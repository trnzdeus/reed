package com.trnzdeus.reed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.trnzdeus.reed.library.LibraryRoute
import com.trnzdeus.reed.ui.theme.ReedTheme

/** The one screen Android opens when you tap the Reed icon. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the status bar; Android picks dark or light status bar icons to match the phone's mode.
        enableEdgeToEdge()
        setContent {
            ReedTheme {
                // The Library gets its books and import logic from LibraryViewModel
                // (which uses the app-wide database from ReedApplication).
                LibraryRoute()
            }
        }
    }
}
