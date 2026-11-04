package com.trnzdeus.reed

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trnzdeus.reed.library.LibraryRoute
import com.trnzdeus.reed.player.MiniPlayer
import com.trnzdeus.reed.player.PlayerRoute
import com.trnzdeus.reed.reader.ReaderRoute
import com.trnzdeus.reed.ui.theme.ReedTheme
import kotlinx.coroutines.launch

/** The one Android screen ("activity"). Inside it, Reed switches between the Library, the Reader and the Player. */
class MainActivity : ComponentActivity() {

    /** Set when Reed is opened from the media notification: show the Player. */
    private val openPlayerRequested = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the status bar; Android picks dark or light status bar icons to match the phone's mode.
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        val app = application as ReedApplication
        val player = app.audioPlayer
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

                // Opened from the notification → Player
                val openPlayer by openPlayerRequested
                LaunchedEffect(openPlayer) {
                    if (openPlayer) {
                        open(PLAYER)
                        openPlayerRequested.value = false
                    }
                }

                val playerState by player.state.collectAsStateWithLifecycle()
                val miniPlayer: @Composable () -> Unit = {
                    if (playerState.isLoaded) MiniPlayer(playerState, onPlayPause = player::playPause, onOpen = { open(PLAYER) })
                }

                // Pressing Listen: the first time (Android 13+), politely ask about notifications, then play either way
                val scope = rememberCoroutineScope()
                var askingFor by rememberSaveable { mutableStateOf<String?>(null) } // the book waiting for the answer
                fun play(bookId: String) {
                    player.load(bookId)
                    open(PLAYER)
                }
                val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    askingFor?.let(::play) // allowed or not: playback starts
                    askingFor = null
                }
                fun listen(bookId: String) {
                    scope.launch {
                        val shouldAsk = Build.VERSION.SDK_INT >= 33 && !notificationsAllowed() &&
                            !app.settingsRepository.askedForNotifications()
                        if (shouldAsk) askingFor = bookId else play(bookId)
                    }
                }
                askingFor?.let { bookId ->
                    NotificationQuestion(
                        onContinue = {
                            scope.launch { app.settingsRepository.markAskedForNotifications() }
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        onNotNow = {
                            scope.launch { app.settingsRepository.markAskedForNotifications() }
                            askingFor = null
                            play(bookId)
                        },
                    )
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

    /** Reed was already open and the notification was tapped (launchMode="singleTop"). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) openPlayerRequested.value = true
    }

    private fun notificationsAllowed(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    companion object {
        /** Extra on the notification's "open Reed" intent. */
        const val EXTRA_OPEN_PLAYER = "com.trnzdeus.reed.OPEN_PLAYER"

        private const val LIBRARY = "library"
        private const val READER = "reader:"
        private const val PLAYER = "player"
    }
}

/** Reed's own short explanation, shown once before Android's permission prompt. */
@Composable
private fun NotificationQuestion(onContinue: () -> Unit, onNotNow: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNotNow,
        title = { Text(stringResource(R.string.notifications_ask_title)) },
        text = { Text(stringResource(R.string.notifications_ask_body)) },
        confirmButton = { TextButton(onClick = onContinue) { Text(stringResource(R.string.notifications_ask_continue)) } },
        dismissButton = { TextButton(onClick = onNotNow) { Text(stringResource(R.string.notifications_ask_not_now)) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}
