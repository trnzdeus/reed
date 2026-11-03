package com.trnzdeus.reed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.library.LibraryScreen
import com.trnzdeus.reed.ui.theme.ReedTheme

/** The one screen Android opens when you tap the Reed icon. */
class MainActivity : ComponentActivity() {

    // Where books come from: the app-wide Room database (see ReedApplication).
    // The Library screen itself doesn't know or care; it just gets a list of books.
    private val libraryRepository: LibraryRepository
        get() = (application as ReedApplication).libraryRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the status bar; Android picks dark or light status bar icons to match the phone's mode.
        enableEdgeToEdge()
        setContent {
            ReedTheme {
                val booksFlow = remember { libraryRepository.books() }
                // null = "not loaded yet". We wait for the first list instead of starting with an empty one,
                // so "No books yet" never flashes up for a moment at launch.
                val books by booksFlow.collectAsState(initial = null)
                books?.let { LibraryScreen(books = it) }
            }
        }
    }
}
