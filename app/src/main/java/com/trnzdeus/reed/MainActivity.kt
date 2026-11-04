package com.trnzdeus.reed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trnzdeus.reed.library.LibraryRoute
import com.trnzdeus.reed.player.MiniPlayer
import com.trnzdeus.reed.player.PlayerRoute
import com.trnzdeus.reed.reader.ReaderRoute
import com.trnzdeus.reed.ui.theme.ReedTheme

/** The one Android screen ("activity"). Inside it, Reed switches between the Library, the Reader and the Player. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the status bar; Android picks dark or light status bar icons to match the phone's mode.
        enableEdgeToEdge()
        val player = (application as ReedApplication).audioPlayer
        setContent {
            ReedTheme {
                // The screens you've opened, in order (the last one is showing). "Saveable" so it survives rotation.
                var stack by rememberSaveable { mutableStateOf(listOf(LIBRARY)) }
                fun open(screen: String) {
                    if (stack.last() != screen) stack = stack + screen
                }
                fun back() {
                    if (stack.size > 1) stack = stack.dropLast(1)
                }
                // The phone's Back gesture/button goes back one screen (on the Library, it leaves the app as usual)
                BackHandler(enabled = stack.size > 1) { back() }

                val playerState by player.state.collectAsStateWithLifecycle()
                val miniPlayer: @Composable () -> Unit = {
                    if (playerState.isLoaded) MiniPlayer(playerState, onPlayPause = player::playPause, onOpen = { open(PLAYER) })
                }
                fun listen(bookId: String) {
                    player.load(bookId)
                    open(PLAYER)
                }

                val top = stack.last()
                when {
                    top == PLAYER -> PlayerRoute(player, onClose = ::back)
                    top.startsWith(READER) -> {
                        val bookId = top.removePrefix(READER)
                        ReaderRoute(bookId = bookId, onBack = ::back, onListen = { listen(bookId) }, bottomBar = miniPlayer)
                    }
                    else -> LibraryRoute(onOpenBook = { open(READER + it) }, onListen = ::listen, bottomBar = miniPlayer)
                }
            }
        }
    }

    private companion object {
        const val LIBRARY = "library"
        const val READER = "reader:"
        const val PLAYER = "player"
    }
}
