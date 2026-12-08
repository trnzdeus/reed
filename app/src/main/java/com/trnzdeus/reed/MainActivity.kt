package com.trnzdeus.reed

import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.trnzdeus.reed.library.LibraryBook
import com.trnzdeus.reed.player.PillBook
import com.trnzdeus.reed.ui.cover.CoverTransition
import com.trnzdeus.reed.ui.cover.FlyingCover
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.ReedAudioPlayer
import com.trnzdeus.reed.book.BookRoute
import com.trnzdeus.reed.book.ChaptersPanelContent
import com.trnzdeus.reed.book.Panel
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.navigationBarsPadding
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
import com.trnzdeus.reed.book.Panel
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth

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

                /** Opens a book from its cover in [slot] (the transition starts there). */
                fun openBook(book: LibraryBook, slot: String?) {
                    if (transition.running) return
                    transition.open(book.book, slot) { open(BOOK + book.id) }
                }
                /** Closes the book on top: the cover goes back into its place in the Library. */
                fun closeBook() {
                    val top = stack.last()
                    if (!top.startsWith(BOOK)) return // (while still opening, the transition closes once it has landed)
                    sheet.close()
                    transition.close(top.removePrefix(BOOK)) { back() }
                }

                // The phone's Back gesture/button: a book closes (with the transition); other screens go back one step.
                // On the Library, it leaves the app as usual. Screens add their own first (an open panel or menu).
                // While a book is still opening (its page maybe not added yet), Back waits for it and then closes it.
                BackHandler(enabled = stack.size > 1 || transition.running) {
                    val flying = transition.book
                    when {
                        stack.last().startsWith(BOOK) -> closeBook()
                        transition.running && flying != null -> transition.close(flying.id) { back() }
                        transition.running -> Unit // (close() ignores it when a close is already under way)
                        else -> back()
                    }
                }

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

                // Leaving Reed (home, another app, screen off): a book waiting with "Undo" is removed now, so a phone
                // that closes Reed in the background never leaves it half-removed
                LifecycleEventEffect(Lifecycle.Event.ON_STOP) { app.bookRemoval.commitNow() }

                val top = stack.last()
                val density = LocalDensity.current
                val navBottom = com.trnzdeus.reed.ui.steadyNavBottom() // F2: steady when the bars hide
                CompositionLocalProvider(LocalCoverTransition provides transition) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .onSizeChanged { size ->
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
                                                LibraryPill(ui, player, live, sheet, transition, onOpenBook = { b -> openBook(b, PILL_SLOT) })
                                                // The flying cover, above the pill
                                                FlyingCover()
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
                        // Earphone names (Step 36): over every screen, the first time Bluetooth earphones appear
                        BluetoothPermission(app)
                        // "Match the pulse" (Step 37): over every screen, when asked for
                        PulseCheck(app, player, live)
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

    /**
     * Earphone names (Step 36): the first time Bluetooth earphones appear and Android hides which ones they are (Android
     * 12+ without "Nearby devices"), a dark panel explains why Reed would like to know, then Android asks. "Not now":
     * every Bluetooth device shares one profile. Asked only once; the output is read again after the answer.
     */
    @Composable
    private fun androidx.compose.foundation.layout.BoxScope.BluetoothPermission(app: ReedApplication) {
        val scope = rememberCoroutineScope()
        val output by app.audioOutput.output.collectAsStateWithLifecycle()
        var asking by rememberSaveable { mutableStateOf(false) }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            android.util.Log.i("Timing", "Nearby devices ${if (granted) "allowed" else "not allowed"}")
            app.audioOutput.refresh()
        }
        val needed = output.kind == com.trnzdeus.reed.audio.AudioOutput.Kind.BLUETOOTH &&
            com.trnzdeus.reed.audio.Profiles.hidden(output.address) && Build.VERSION.SDK_INT >= 31 && !app.audioOutput.nearbyDevicesAllowed()
        LaunchedEffect(needed) {
            if (needed && !app.settingsRepository.askedForBluetooth()) asking = true
        }
        Panel(asking, stringResource(R.string.nearby_title), onDismiss = {
            scope.launch { app.settingsRepository.markAskedForBluetooth() }
            asking = false
        }) {
            NearbyDevicesQuestion(
                onContinue = {
                    asking = false
                    scope.launch {
                        app.settingsRepository.markAskedForBluetooth()
                        if (Build.VERSION.SDK_INT >= 31) permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    }
                },
                onNotNow = {
                    asking = false
                    scope.launch { app.settingsRepository.markAskedForBluetooth() }
                },
            )
        }
    }

    /**
     * "Match the pulse" (Step 37): while open, the player plays the click track (the book waits, paused) and the dot
     * pulses from the player's own position of it. Closing it any way (Cancel, Back, the scrim, swiping down, leaving
     * Reed) puts the book's player back exactly as it was. Save stores the value in the output's profile.
     */
    @Composable
    private fun androidx.compose.foundation.layout.BoxScope.PulseCheck(
        app: ReedApplication,
        player: ReedAudioPlayer,
        live: androidx.compose.runtime.State<com.trnzdeus.reed.audio.PlayerState>,
    ) {
        val open by app.pulseCheck.collectAsStateWithLifecycle()
        val timing by remember { com.trnzdeus.reed.book.timingViews(app.audioOutput.output, app.timingStore.profiles()) }
            .collectAsStateWithLifecycle(null)
        val scope = rememberCoroutineScope()
        val toast = remember { com.trnzdeus.reed.ui.ToastState(scope) }
        val close = { app.pulseCheck.value = false }
        DisposableEffect(open) {
            val opened = open // as it was when this ran (reading `open` later gives its new value)
            if (opened) {
                player.followClosely(true)
                player.startPulse()
            }
            onDispose {
                if (opened) {
                    player.stopPulse()
                    player.followClosely(false)
                }
            }
        }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { close() }
        BackHandler(enabled = open, onBack = close)
        val predictor = remember { com.trnzdeus.reed.audio.sync.PositionPredictor() }
        val reduce = com.trnzdeus.reed.ui.rememberReduceMotion()
        val savedWord = stringResource(R.string.pulse_saved)
        Panel(open, stringResource(R.string.pulse_title), onDismiss = close, onSwipeDown = close) {
            val view = timing ?: com.trnzdeus.reed.book.TimingView.SPEAKER
            com.trnzdeus.reed.timing.MatchThePulseContent(
                name = view.name,
                startMs = view.offsetMs,
                extraDelayMs = view.extraDelayMs,
                clock = { now ->
                    val s = live.value
                    if (!s.pulse || !s.isPlaying) null
                    else {
                        predictor.report(s.positionMs, s.positionAtNanos, s.speed, !s.isBuffering)
                        predictor.predict(now)
                    }
                },
                running = live.value.pulse && live.value.isPlaying,
                reduceMotion = reduce,
                onSave = { ms ->
                    scope.launch { app.timingStore.save(view.key, view.name, ms) }
                    android.util.Log.i("Timing", "Match the pulse: saved ${com.trnzdeus.reed.audio.Timing.label(ms)} for ${view.name} (${view.key})")
                    close()
                    toast.show(savedWord, mono = "${view.name} · ${com.trnzdeus.reed.audio.Timing.label(ms)}")
                },
                onCancel = close,
            )
        }
        com.trnzdeus.reed.ui.UndoToast(
            text = toast.current?.text,
            undoLabel = "",
            onUndo = null,
            mono = toast.current?.mono,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = 120.dp)
                .navigationBarsPadding(),
        )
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
    // (Step 42: not a book without audio: it has no pill, so the pill fades out with the Library instead)
    val opening = transition.book?.takeIf { transition.running && it.kind.hasAudio }?.id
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
        modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer {
            // Opening or closing an ebook-only book: the pill fades out and back in with the Library (it has no pill)
            if (transition.withoutPill) alpha = transition.libraryAlpha.value
        },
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
/** The explainer before Android's "Nearby devices" prompt (design v4.5 "Earphone profiles"). */
@Composable
fun NearbyDevicesQuestion(onContinue: () -> Unit, onNotNow: () -> Unit) {
    androidx.compose.foundation.layout.Column(Modifier.testTag(NEARBY_PANEL_TAG)) {
        Text(
            stringResource(R.string.nearby_body),
            color = com.trnzdeus.reed.ui.theme.Cream,
            fontFamily = com.trnzdeus.reed.ui.theme.Literata,
            fontSize = 16.sp,
            lineHeight = 23.sp,
            modifier = Modifier.padding(bottom = 20.dp),
        )
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
        ) {
            com.trnzdeus.reed.ui.PanelTextButton(stringResource(R.string.nearby_not_now), onNotNow)
            com.trnzdeus.reed.ui.CreamButton(stringResource(R.string.nearby_continue), onContinue)
        }
    }
}

const val NEARBY_PANEL_TAG = "nearby-panel"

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
