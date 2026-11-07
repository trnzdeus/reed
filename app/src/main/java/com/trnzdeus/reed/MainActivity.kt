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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.ReedAudioPlayer
import com.trnzdeus.reed.book.BookRoute
import com.trnzdeus.reed.book.ChaptersPanelContent
import com.trnzdeus.reed.book.Panel
import com.trnzdeus.reed.book.chapterLines
import com.trnzdeus.reed.library.LibraryRoute
import com.trnzdeus.reed.library.LibraryUi
import com.trnzdeus.reed.player.DevLoudnessScreen
import com.trnzdeus.reed.player.PlayerPill
import com.trnzdeus.reed.player.PlayerSheetState
import com.trnzdeus.reed.player.pillActions
import com.trnzdeus.reed.player.rememberChapterNumbering
import com.trnzdeus.reed.player.rememberPlayerSheetState
import com.trnzdeus.reed.ui.theme.ReedTheme
import kotlinx.coroutines.launch

/** The one Android screen ("activity"). Inside it, Reed switches between the Library and a book's Book screen. */
class MainActivity : ComponentActivity() {

    /** Set when Reed is opened from the media notification: show the book playing, with the player open. */
    private val openPlayerRequested = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the status bar; the theme picks dark or light status bar icons
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        val app = application as ReedApplication
        val player = app.audioPlayer
        // The chosen theme (Aa) for the whole app; null until it's loaded / when none is chosen = follow the phone
        val readerSettings = app.settingsRepository.readerSettings()
        setContent {
            val settings by readerSettings.collectAsStateWithLifecycle(initialValue = null)
            ReedTheme(settings?.theme) {
                // The screens you've opened, in order (the last one is showing). "Saveable" so it survives rotation.
                var stack by rememberSaveable { mutableStateOf(listOf(LIBRARY)) }
                fun open(screen: String) {
                    if (stack.last() != screen) stack = stack + screen
                }
                fun back() {
                    if (stack.size > 1) stack = stack.dropLast(1)
                }
                // The phone's Back gesture/button goes back one screen (on the Library, it leaves the app as usual).
                // Screens add their own (a panel or the open player closes first).
                BackHandler(enabled = stack.size > 1) { back() }

                // The player sheet's position is shared by both screens, so the pill stays put when you change screens
                val sheet = rememberPlayerSheetState()
                val live = player.state.collectAsStateWithLifecycle()

                // Opened from the notification → that book, with the player open
                val openPlayer by openPlayerRequested
                LaunchedEffect(openPlayer, live.value.bookId) {
                    val bookId = live.value.bookId
                    if (openPlayer && bookId != null) {
                        open(BOOK + bookId)
                        sheet.open()
                        openPlayerRequested.value = false
                    }
                }

                NotificationPermission(app, playing = live.value.isPlaying)

                val top = stack.last()
                when {
                    top == DEV_LOUDNESS -> DevLoudnessScreen(live.value, onBack = ::back, onPlayFrom = player::playFrom)
                    top.startsWith(BOOK) -> BookRoute(
                        bookId = top.removePrefix(BOOK),
                        player = player,
                        sheet = sheet,
                        onBack = { sheet.close(); back() },
                        onDevLoudness = if (BuildConfig.DEBUG) ({ open(DEV_LOUDNESS) }) else null,
                    )
                    else -> LibraryRoute(
                        onOpenBook = { open(BOOK + it) },
                        overlay = { ui -> LibraryPill(ui, player, live, sheet, onOpenBook = { open(BOOK + it) }) },
                    )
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

    /**
     * The first time something plays (Android 13+), Reed politely explains the playback notification, then Android asks.
     * Playback carries on either way.
     */
    @Composable
    private fun NotificationPermission(app: ReedApplication, playing: Boolean) {
        val scope = rememberCoroutineScope()
        var asking by rememberSaveable { mutableStateOf(false) }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asking = false }
        LaunchedEffect(playing) {
            if (playing && Build.VERSION.SDK_INT >= 33 && !notificationsAllowed() && !app.settingsRepository.askedForNotifications()) {
                asking = true
            }
        }
        if (asking) {
            NotificationQuestion(
                onContinue = {
                    scope.launch { app.settingsRepository.markAskedForNotifications() }
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
                onNotNow = {
                    scope.launch { app.settingsRepository.markAskedForNotifications() }
                    asking = false
                },
            )
        }
    }

    private fun notificationsAllowed(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    companion object {
        /** Extra on the notification's "open Reed" intent. */
        const val EXTRA_OPEN_PLAYER = "com.trnzdeus.reed.OPEN_PLAYER"

        private const val LIBRARY = "library"
        private const val BOOK = "book:"
        private const val DEV_LOUDNESS = "dev:loudness"
    }
}

/**
 * The player pill on the Library: the book playing (or loaded), else the one listened to last. Play works from here;
 * tapping a pill whose book isn't loaded opens that book. Its Chapters chip lists the audio's chapters (audio only here).
 */
@Composable
private fun BoxScope.LibraryPill(
    ui: LibraryUi,
    player: ReedAudioPlayer,
    live: State<PlayerState>,
    sheet: PlayerSheetState,
    onOpenBook: (String) -> Unit,
) {
    val loadedId = live.value.bookId
    val bookId = loadedId?.takeIf { it in ui.pillBooks } ?: ui.lastPlayedId ?: return
    val pillBook = ui.pillBooks[bookId] ?: return
    val loaded = loadedId == bookId
    var chapters by remember { mutableStateOf(false) }
    BackHandler(enabled = chapters || sheet.isOpen) { if (chapters) chapters = false else sheet.close() }
    PlayerPill(
        sheet = sheet,
        live = live,
        book = pillBook,
        loaded = loaded,
        actions = pillActions(
            player,
            onPlay = { if (loaded) player.playPause() else player.load(bookId) },
            onChapters = { if (loaded) chapters = true else onOpenBook(bookId) },
            onTapIdle = { onOpenBook(bookId) },
        ),
        modifier = Modifier.align(Alignment.BottomCenter),
    )
    val numbered = rememberChapterNumbering()
    Panel(chapters, stringResource(R.string.chapters), onDismiss = { chapters = false }) {
        val s = live.value
        val lines = remember(s.chapters, chapters) {
            chapterLines(s.chapters, s.positionMs) { i -> BookChapters.name(s.chapters[i], i, numbered) }
        }
        ChaptersPanelContent(lines) { line ->
            chapters = false
            line.startMs?.let(player::seekToBookPosition)
        }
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
