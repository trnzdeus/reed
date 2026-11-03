package com.trnzdeus.reed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.trnzdeus.reed.library.LibraryRoute
import com.trnzdeus.reed.reader.ReaderRoute
import com.trnzdeus.reed.ui.theme.ReedTheme

/** The one Android screen ("activity"). Inside it, Reed switches between the Library and the Reader. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the status bar; Android picks dark or light status bar icons to match the phone's mode.
        enableEdgeToEdge()
        setContent {
            ReedTheme {
                // Which book is open (null = show the Library). "Saveable" so it survives rotating the phone.
                var openBookId by rememberSaveable { mutableStateOf<String?>(null) }
                val bookId = openBookId
                if (bookId == null) {
                    LibraryRoute(onOpenBook = { openBookId = it })
                } else {
                    // The phone's Back gesture/button returns to the Library
                    BackHandler { openBookId = null }
                    ReaderRoute(bookId = bookId, onBack = { openBookId = null })
                }
            }
        }
    }
}
