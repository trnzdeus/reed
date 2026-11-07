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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.trnzdeus.reed.library.BookStatus
import com.trnzdeus.reed.library.LibraryBook
import com.trnzdeus.reed.player.PillBook
import com.trnzdeus.reed.ui.BookTitles
import com.trnzdeus.reed.ui.ChapterTitles
import com.trnzdeus.reed.ui.cover.CoverTransition
import com.trnzdeus.reed.ui.cover.HeroLabels
import com.trnzdeus.reed.ui.cover.HeroLayer
import com.trnzdeus.reed.ui.cover.LocalCoverTransition
import com.trnzdeus.reed.ui.cover.LocalHeroHost
import com.trnzdeus.reed.ui.cover.PILL_SLOT
import com.trnzdeus.reed.ui.cover.rememberCoverTransition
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
                // The player sheet's position is shared by both screens, so the pill stays put when you change screens
                val sheet = rememberPlayerSheetState()
                val live = player.state.collectAsStateWithLifecycle()
                // The open/close transition (one cover through a window) and each screen's saved state (the Library comes
                // back at the same scroll position, so the cover is exactly where it was)
                val transition = rememberCoverTransition()
                val saved = rememberSaveableStateHolder()
                val numbered = rememberChapterNumbering()
                val resources = LocalContext.current.resources

                /** Opens a book from its cover in [slot] (the transition starts there). */
                fun openBook(book: LibraryBook, slot: String?) {
                    if (transition.running) return
                    transition.open(book.book, slot, heroLabels(book, numbered, resources)) { open(BOOK + book.id) }
                }
                /** Closes the book on top: the cover goes back into its place in the Library. */
                fun closeBook() {
                    val top = stack.last()
                    if (!top.startsWith(BOOK) || transition.running) return
                    sheet.close()
                    transition.close(top.removePrefix(BOOK)) { back() }
                }

                // The phone's Back gesture/button: a book closes (with the transition); other screens go back one step.
                // On the Library, it leaves the app as usual. Screens add their own (a panel or the open player first).
                BackHandler(enabled = stack.size > 1) { if (stack.last().startsWith(BOOK)) closeBook() else back() }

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
                val density = LocalDensity.current
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                CompositionLocalProvider(LocalCoverTransition provides transition) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .onSizeChanged { size ->
                                transition.screen = size.toSize()
                                // Where the pill's mini cover sits if it hasn't been measured yet (24 dp in, above the
                                // navigation bar), for the end of the opening
                                with(density) {
                                    val coverTop = size.height - (navBottom + 96.dp).toPx() + 13.dp.toPx()
                                    transition.pillFallback = Rect(24.dp.toPx(), coverTop, 64.dp.toPx(), coverTop + 60.dp.toPx())
                                }
                            },
                    ) {
                        if (top == DEV_LOUDNESS) {
                            DevLoudnessScreen(live.value, onBack = ::back, onPlayFrom = player::playFrom)
                        } else {
                            // While a book opens or closes, the Library stays drawn under it
                            val bookRoute = top.takeIf { it.startsWith(BOOK) } ?: transition.keepBook?.let { BOOK + it }
                            if (top == LIBRARY || transition.keepLibrary) {
                                saved.SaveableStateProvider(LIBRARY) {
                                    // The Library draws the transition's cover only while no book screen is over it
                                    CompositionLocalProvider(LocalHeroHost provides (bookRoute == null)) {
                                        LibraryRoute(
                                            onOpenBook = ::openBook,
                                            overlay = { ui ->
                                                HeroLayer()
                                                LibraryPill(ui, player, live, sheet, transition, onOpenBook = { b -> openBook(b, PILL_SLOT) })
                                            },
                                        )
                                    }
                                }
                            }
                            if (bookRoute != null) {
                                key(bookRoute) {
                                    BookRoute(
                                        bookId = bookRoute.removePrefix(BOOK),
                                        player = player,
                                        sheet = sheet,
                                        onBack = ::closeBook,
                                        onDevLoudness = if (BuildConfig.DEBUG) ({ open(DEV_LOUDNESS) }) else null,
                                    )
                                }
                            }
                        }
                    }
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
    transition: CoverTransition,
    onOpenBook: (LibraryBook) -> Unit,
) {
    val loadedId = live.value.bookId
    // While a book opens, the pill already shows it (so nothing swaps when the book's own pill takes over)
    val opening = transition.book?.id?.takeIf { transition.running }
    val bookId = opening ?: loadedId?.takeIf { it in ui.pillBooks } ?: ui.lastPlayedId ?: return
    val all = remember(ui) { (ui.deck + ui.shelfRows.flatten()).associateBy { it.id } }
    val pillBook = ui.pillBooks[bookId] ?: all[bookId]?.let { PillBook(it.book, null, null, it.percent, it.progress) } ?: return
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
            onChapters = { if (loaded) chapters = true else all[bookId]?.let(onOpenBook) },
            onTapIdle = { all[bookId]?.let(onOpenBook) },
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

/** The words that decode in over the cover while [book] opens (chapter, its name, the place, the %). */
private fun heroLabels(book: LibraryBook, numbered: (String) -> String, res: android.content.res.Resources): HeroLabels {
    val number = book.chapterNumber
    return if (number == null) HeroLabels(
        line1 = res.getString(R.string.hero_cover),
        line2 = BookTitles.split(book.book.title).title.uppercase(),
        line3 = book.book.author.uppercase(),
        percent = book.percent,
        footer = res.getString(if (book.status == BookStatus.NEW) R.string.hero_start else R.string.hero_resume),
    ) else HeroLabels(
        line1 = res.getString(R.string.hero_chapter, number),
        line2 = (book.chapterTitle?.let { ChapterTitles.display(it, numbered) } ?: numbered("$number")).uppercase(),
        line3 = book.place?.let { if (book.synced) res.getString(R.string.hero_synced, it) else it }.orEmpty(),
        percent = book.percent,
        footer = res.getString(R.string.hero_resume),
    )
}
