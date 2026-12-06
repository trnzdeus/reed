package com.trnzdeus.reed.library

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.trnzdeus.reed.ui.DarkMenu
import com.trnzdeus.reed.ui.MenuAction
import androidx.compose.ui.geometry.Offset
import com.trnzdeus.reed.ui.cover.LocalCoverTransition
import android.content.Context
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.composed
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import com.trnzdeus.reed.data.BookPart
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import com.trnzdeus.reed.data.PrepareSettings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trnzdeus.reed.R
import com.trnzdeus.reed.data.BookKind
import com.trnzdeus.reed.ui.ReedGlyph
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.FrauncesDisplay
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.Oxblood
import com.trnzdeus.reed.ui.theme.ReedText
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** File types each picker shows. Android greys out everything else. */
private val EPUB_TYPES = arrayOf("application/epub+zip")
private val AUDIO_TYPES = arrayOf("audio/*")
/**
 * Step 48: a comic is a CBZ or pictures. Many file managers call a .cbz "application/octet-stream" or plain zip, so those
 * are offered too and Reed checks the file itself (its first bytes decide: CBZ, CBR, CB7, CBT, PDF or a picture).
 */
private val COMIC_TYPES = arrayOf(
    "application/vnd.comicbook+zip", "application/x-cbz", "application/zip", "application/x-zip-compressed",
    "application/octet-stream", "image/*", "application/vnd.comicbook-rar", "application/x-cbr", "application/x-rar-compressed",
    "application/x-7z-compressed", "application/x-cb7", "application/x-tar", "application/x-cbt", "application/pdf",
    "application/x-rar", "application/vnd.rar", "application/x-gtar", // Step 49: more names phones give RAR and tar
)

/** Side padding of the whole page (docs/design.md: screen edge padding 22 dp). */
private val Edge = 22.dp

/**
 * Connects the Library screen to its ViewModel and to Android's file picker.
 */
@Composable
fun LibraryRoute(
    /** Open a book from the cover in [slot] (the opening transition starts there). */
    onOpenBook: (book: LibraryBook, slot: String) -> Unit,
    /** Drawn over the Library (the player pill), given what the Library shows. */
    overlay: @Composable BoxScope.(LibraryUi) -> Unit,
    viewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.Factory),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val removeAsk by viewModel.removeAsk.collectAsStateWithLifecycle()
    val pendingRemoval by viewModel.pendingRemoval.collectAsStateWithLifecycle()
    val askPrepare by viewModel.askPrepare.collectAsStateWithLifecycle()
    val preparing by viewModel.preparing.collectAsStateWithLifecycle()
    val earphones by viewModel.earphones.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    // The two file pickers. Each gives us back what the user chose (or nothing if they backed out).
    val epubPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.onEpubPicked(uri)
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.onAudioPicked(uris)
    }
    val comicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.onComicPicked(com.trnzdeus.reed.data.importing.ComicPick.Files(uris))
    }
    val comicFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        viewModel.onComicPicked(tree?.let { com.trnzdeus.reed.data.importing.ComicPick.Folder(it) })
    }
    val justAdded by viewModel.justAdded.collectAsStateWithLifecycle()
    val importActions = remember(viewModel) {
        ImportActions(
            onChoose = { part ->
                when (part) {
                    BookPart.TEXT -> epubPicker.launch(EPUB_TYPES)
                    BookPart.AUDIO -> audioPicker.launch(AUDIO_TYPES)
                    BookPart.PAGES -> comicPicker.launch(COMIC_TYPES)
                }
            },
            onRemove = { part ->
                when (part) {
                    BookPart.TEXT -> viewModel.onRemoveEbook()
                    BookPart.AUDIO -> viewModel.onRemoveAudio()
                    BookPart.PAGES -> viewModel.onRemoveComic()
                }
            },
            onChooseComicFiles = { comicPicker.launch(COMIC_TYPES) },
            onChooseComicFolder = { comicFolderPicker.launch(null) },
            onAdd = viewModel::onAdd,
            onClose = viewModel::onAddClosed,
            onHelpShown = viewModel::onImportHelpSeen,
        )
    }

    // Show each message from the ViewModel in the snackbar, one after another
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val isProblem = message !is LibraryMessage.Added && message !is LibraryMessage.Cancelled
            snackbarHostState.showSnackbar(
                message = message.toText(context),
                withDismissAction = isProblem,
                duration = if (isProblem) SnackbarDuration.Long else SnackbarDuration.Short,
            )
        }
    }

    // W10: Settings → Sync reports; Export on Android 8–9 goes through Android's own Save picker
    val syncReportRows by viewModel.syncReportRows.collectAsStateWithLifecycle()
    val reportMessage by viewModel.reportMessage.collectAsStateWithLifecycle()
    val reportWords = ReportWords(
        deleted = stringResource(R.string.sync_reports_deleted),
        exported = stringResource(R.string.sync_reports_exported),
        exportFailed = stringResource(R.string.sync_reports_export_failed),
    )
    val reportActions = remember(viewModel, reportWords) { viewModel.reportActions(reportWords) }
    val savePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> viewModel.onExportPicked(uri, reportWords) }
    val exportName by viewModel.exportPicker.collectAsStateWithLifecycle()
    LaunchedEffect(exportName) { exportName?.let { runCatching { savePicker.launch(it) } } }

    // null = still loading the books: show the plain background for that split second
    val loaded = ui ?: return
    LibraryScreen(
        ui = loaded,
        importState = importState,
        snackbarHostState = snackbarHostState,
        onImportClick = viewModel::onImportClick,
        importActions = importActions,
        onCancelCopy = viewModel::onCancelCopy,
        onOpenBook = onOpenBook,
        onFilter = viewModel::onFilter,
        onDeckBringForward = viewModel::onDeckCardTapped,
        onDeckSwiped = viewModel::onDeckSwiped,
        removeAsk = removeAsk,
        pendingRemoval = pendingRemoval,
        onRemove = viewModel::onRemoveAsked,
        onRemoveConfirmed = viewModel::onRemoveConfirmed,
        onRemoveCancelled = viewModel::onRemoveCancelled,
        onUndoRemove = viewModel::onUndoRemove,
        onKindFilter = viewModel::onKindFilter,
        justAdded = justAdded,
        onJustAddedShown = viewModel::onJustAddedShown,
        askPrepare = askPrepare,
        preparing = preparing,
        onPrepareAnswered = viewModel::onPrepareAnswered,
        onPreparingChanged = viewModel::onPreparingChanged,
        earphones = earphones,
        onRemoveEarphones = viewModel::removeEarphones,
        onCheckTiming = viewModel::checkTiming,
        syncReports = syncReportRows,
        syncReportsMessage = reportMessage,
        syncReportActions = reportActions,
        overlay = { overlay(loaded) },
    )
}

/**
 * The Library (docs/design.md "Library", the prototype's screenshots 02 / 03 / 16): glyph and date, the Import pill, the
 * two-tone title, filter chips, the Continue deck and the Shelf. It only draws what it's given ([LibraryUi]).
 */
@Composable
fun LibraryScreen(
    ui: LibraryUi,
    importState: ImportUiState,
    snackbarHostState: SnackbarHostState,
    onImportClick: () -> Unit,
    onCancelCopy: () -> Unit,
    onOpenBook: (book: LibraryBook, slot: String) -> Unit,
    onFilter: (ShelfFilter) -> Unit,
    onDeckBringForward: (bookId: String) -> Unit,
    onDeckSwiped: () -> Unit,
    modifier: Modifier = Modifier,
    /** "Remove <title>?" being asked, and the book waiting to be removed (Undo shown). */
    removeAsk: RemoveAsk? = null,
    pendingRemoval: BookRemoval.Pending? = null,
    /** "Remove" chosen in a book's long-press menu. */
    onRemove: (LibraryBook) -> Unit = {},
    onRemoveConfirmed: () -> Unit = {},
    onRemoveCancelled: () -> Unit = {},
    onUndoRemove: () -> Unit = {},
    /** The "Add a book" panel's buttons (Step 42). */
    importActions: ImportActions = ImportActions(),
    /** The Shelf's kind filter (Step 42). */
    onKindFilter: (KindFilter) -> Unit = {},
    /** The book just added: its shelf tile fades and rises in once (Step 42). */
    justAdded: String? = null,
    onJustAddedShown: () -> Unit = {},
    /** The book just imported, while "How should Reed prepare your books?" is asked (Step 31); and the settings. */
    askPrepare: String? = null,
    preparing: PrepareSettings = PrepareSettings(),
    onPrepareAnswered: (PrepareSettings) -> Unit = {},
    onPreparingChanged: (PrepareSettings) -> Unit = {},
    /** Settings → Earphones (Step 36): the earphone profiles, and × on one. */
    earphones: List<EarphoneRow> = emptyList(),
    onRemoveEarphones: (key: String) -> Unit = {},
    onCheckTiming: () -> Unit = {},
    /** W10: Settings → Sync reports and the books' detailed logging switches (null: hidden). */
    syncReports: List<SyncReportRow>? = null,
    syncReportsMessage: Pair<String, Boolean>? = null,
    syncReportActions: LibrarySyncReportActions = LibrarySyncReportActions(),
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    // A long-pressed book: its menu, at the card's or tile's centre
    var menuFor by remember { mutableStateOf<Pair<LibraryBook, Offset>?>(null) }
    val onLongPressBook: (LibraryBook, Offset) -> Unit = { book, at -> menuFor = book to at }
    // The shelf fades in when the filter changes (180 ms, as in the prototype)
    val shelfAlpha = remember { Animatable(1f) }
    val firstFilter = remember { ui.filter }
    val firstKind = remember { ui.kindFilter }
    LaunchedEffect(ui.filter, ui.kindFilter) {
        if (ui.filter == firstFilter && ui.kindFilter == firstKind && shelfAlpha.value == 1f) return@LaunchedEffect // opening the screen: no fade
        shelfAlpha.snapTo(0f)
        shelfAlpha.animateTo(1f, tween(180))
    }

    Box(modifier.fillMaxSize()) {
    // While a book opens or closes, the Library (not the player pill over it) fades and steps back behind the cover
    val transition = LocalCoverTransition.current
    Scaffold(
        modifier = Modifier.graphicsLayer {
            if (transition != null) {
                alpha = transition.libraryAlpha.value
                scaleX = transition.libraryScale.value
                scaleY = transition.libraryScale.value
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
        // (the snackbar is drawn at the end, above the panels: see below)
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // Room at the bottom so the last row can scroll clear of the player pill
            contentPadding = PaddingValues(top = inner.calculateTopPadding() + 12.dp, bottom = inner.calculateBottomPadding() + 120.dp),
        ) {
            item(key = "top") { TopRow(onImportClick, onSettings = { settingsOpen = true }, Modifier.padding(horizontal = Edge)) }
            item(key = "title") { TwoToneTitle(Modifier.padding(start = Edge, end = Edge, top = 26.dp, bottom = 18.dp)) }
            if (ui.isEmpty) {
                item(key = "empty") { EmptyShelf(onImportClick) }
                return@LazyColumn
            }
            item(key = "chips") { FilterChips(ui.filter, ui.counts, onFilter) }
            if (ui.deck.isNotEmpty()) {
                item(key = "continue") {
                    SectionLabel(
                        stringResource(R.string.library_continue),
                        pluralStringResource(R.plurals.library_in_progress, ui.deck.size, ui.deck.size),
                    )
                }
                item(key = "deck") {
                    ContinueDeck(
                        deck = ui.deck,
                        colors = ui.deckColors,
                        onOpen = onOpenBook,
                        onBringForward = onDeckBringForward,
                        onSwiped = onDeckSwiped,
                        onLongPress = onLongPressBook,
                        modifier = Modifier.padding(start = Edge, end = Edge, top = 4.dp),
                    )
                }
            }
            item(key = "shelf") { ShelfLabel(ui.shelfCount, ui.kindFilter, onKindFilter) }
            if (ui.shelfRows.isEmpty()) item(key = "shelf-empty") { ShelfEmpty(ui.kindFilter, Modifier.graphicsLayer { alpha = shelfAlpha.value }) }
            ui.shelfRows.forEachIndexed { index, row ->
                item(key = "row:" + row.first().id) {
                    Row(
                        Modifier
                            .padding(start = Edge, end = Edge, top = if (index == 0) 0.dp else 22.dp)
                            .graphicsLayer { alpha = shelfAlpha.value },
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        row.forEach { book ->
                            val rise = if (book.id == justAdded) Modifier.justAdded(onJustAddedShown) else Modifier
                            ShelfTile(book, onOpenBook, Modifier.weight(1f).then(rise), onLongPress = onLongPressBook)
                        }
                        repeat(LibraryViewModel.SHELF_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }

    overlay()

    // Removing a book: its menu, "Remove <title>?", then "Removed <title> · Undo" above the pill
    UndoRemoveBar(pendingRemoval, onUndoRemove)
    menuFor?.let { (book, at) ->
        val logging = syncReportActions.logging(book.id)
        val actions = listOfNotNull(
            // W10: detailed sync logging for this book (ebook + audiobook books only)
            logging?.let { on ->
                MenuAction(stringResource(if (on) R.string.library_logging_on else R.string.library_logging_off)) { syncReportActions.setLogging(book.id, !on) }
            },
            MenuAction(stringResource(R.string.menu_remove)) { onRemove(book) },
        )
        DarkMenu(at, actions, onDismiss = { menuFor = null })
    }
    RemovePanel(removeAsk, onRemove = onRemoveConfirmed, onCancel = onRemoveCancelled)

    // "+ Import": add an ebook, an audiobook (Step 42b) or both (Step 42)
    AddBookPanel(state = importState as? ImportUiState.Adding, actions = importActions)
    // After an import's last step, asked once; and Settings (the glyph circle)
    AskPreparePanel(askPrepare, preparing, onDone = onPrepareAnswered)
    SettingsPanel(settingsOpen, preparing, onChange = onPreparingChanged, onDismiss = { settingsOpen = false },
        earphones = earphones, onRemoveEarphones = onRemoveEarphones,
        onCheckTiming = { settingsOpen = false; onCheckTiming() },
        syncReports = syncReports, syncReportsMessage = syncReportsMessage,
        syncReportsActions = SyncReportsActions(
            onOpen = { row ->
                settingsOpen = false
                syncReportActions.onOpen(row) { book -> onOpenBook(book, com.trnzdeus.reed.ui.cover.shelfSlot(book.id)) }
            },
            onFixed = syncReportActions.onFixed,
            onLogging = syncReportActions.onLogging,
            onDelete = syncReportActions.onDelete,
            onUndoDelete = syncReportActions.onUndoDelete,
            onExport = syncReportActions.onExport,
        ))

    // Messages, above the player pill AND above the panels (Step 49): a problem found while "Add a book" is open ("This
    // comic is password-protected…", "already in your Library") used to show behind the panel, where nobody saw it
    SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp))
    }

    when (importState) {
        is ImportUiState.Copying -> CopyingDialog(state = importState, onCancel = onCancelCopy)
        is ImportUiState.Adding, ImportUiState.Idle -> Unit
    }
}

/** The glyph in a dark circle, the date in three mono lines, and the Import pill on the right. */
@Composable
private fun TopRow(onImportClick: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        // The glyph circle opens Settings (Step 31); 44 dp drawn, 48 dp to touch
        val settings = stringResource(R.string.settings_open)
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onSettings)
                .semantics { contentDescription = settings },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(44.dp).background(DarkSurface, CircleShape), contentAlignment = Alignment.Center) {
                ReedGlyph(Modifier.width(30.dp).height(17.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        DateLabel(Modifier.weight(1f))
        ImportPill(onImportClick)
    }
}

/** "SATURDAY / 07 NOV / LIBRARY" in mono; the date line in ink. */
@Composable
private fun DateLabel(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (weekday, date) = remember {
        val today = LocalDate.now()
        val locale = Locale.getDefault()
        today.dayOfWeek.getDisplayName(TextStyle.FULL, locale).uppercase(locale) to
            "%02d %s".format(today.dayOfMonth, today.month.getDisplayName(TextStyle.SHORT, locale).uppercase(locale).trimEnd('.'))
    }
    val style = ReedText.mono.copy(fontSize = 10.5.sp, lineHeight = (10.5 * 1.5).sp, fontWeight = FontWeight.Normal)
    Column(modifier) {
        Text(weekday, style = style, color = colors.onSurfaceVariant)
        Text(date, style = style.copy(fontWeight = FontWeight.Medium), color = colors.onBackground)
        Text(stringResource(R.string.library_date_label).uppercase(), style = style, color = colors.onSurfaceVariant)
    }
}

/** The dark "+ Import" pill (the same in every theme); it gives a little when pressed. */
@Composable
private fun ImportPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, tween(250), label = "press")
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .heightIn(min = 48.dp)
            .background(DarkSurface, CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp).background(Oxblood, CircleShape), contentAlignment = Alignment.Center) {
            Text("+", color = Cream, fontFamily = Manrope, fontSize = 15.sp, lineHeight = 15.sp)
        }
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.library_import), color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

/** "Your" in ink, "Library" lighter underneath, in Fraunces 46 sp. */
@Composable
private fun TwoToneTitle(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val style = androidx.compose.ui.text.TextStyle(
        fontFamily = FrauncesDisplay,
        fontWeight = FontWeight.Medium,
        fontSize = 46.sp,
        lineHeight = (46 * 0.98).sp,
        letterSpacing = (-0.025).em,
    )
    Column(modifier.semantics(mergeDescendants = true) { heading() }) {
        Text(stringResource(R.string.library_title_your), style = style, color = colors.onBackground)
        Text(stringResource(R.string.library_title_library), style = style, color = colors.onSurfaceVariant.copy(alpha = 0.7f))
    }
}

/** All · Reading · Finished · To start, each with a count; the chosen one is ink-filled. Scrolls sideways if needed. */
@Composable
private fun FilterChips(selected: ShelfFilter, counts: Map<ShelfFilter, Int>, onFilter: (ShelfFilter) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Edge),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ShelfFilter.entries.forEach { filter ->
            val label = stringResource(
                when (filter) {
                    ShelfFilter.ALL -> R.string.library_filter_all
                    ShelfFilter.READING -> R.string.library_filter_reading
                    ShelfFilter.FINISHED -> R.string.library_filter_finished
                    ShelfFilter.TO_START -> R.string.library_filter_to_start
                },
            )
            Chip(label, counts[filter] ?: 0, filter == selected) { onFilter(filter) }
        }
    }
}

@Composable
private fun Chip(label: String, count: Int, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val night = colors.background.luminance() < 0.2f
    val fade = tween<Color>(300)
    val fill by animateColorAsState(if (on) colors.onBackground else Color.Transparent, fade, label = "fill")
    val textColor by animateColorAsState(if (on) colors.background else colors.onSurfaceVariant, fade, label = "text")
    val border by animateColorAsState(if (on) colors.onBackground else colors.onBackground.copy(alpha = 0.18f), fade, label = "border")
    val badgeFill by animateColorAsState(
        when {
            !on -> colors.onBackground.copy(alpha = 0.10f)
            night -> Oxblood
            else -> colors.primary
        },
        fade, label = "badge",
    )
    val badgeText by animateColorAsState(
        when {
            !on -> colors.onBackground
            night -> Cream
            else -> colors.background
        },
        fade, label = "badgeText",
    )
    Row(
        Modifier
            .heightIn(min = 40.dp)
            .background(fill, CircleShape)
            .border(1.dp, border, CircleShape)
            .selectable(selected = on, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(label, color = textColor, fontFamily = Manrope, fontWeight = FontWeight.Medium, fontSize = 13.sp)
        Text(
            text = count.toString(),
            color = badgeText,
            style = ReedText.mono.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.em),
            modifier = Modifier.background(badgeFill, CircleShape).padding(horizontal = 7.dp, vertical = 1.dp),
        )
    }
}

/** "CONTINUE ··· 3 IN PROGRESS" */
@Composable
private fun SectionLabel(left: String, right: String) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(start = Edge, end = Edge, top = 30.dp, bottom = 12.dp)) {
        Text(left.uppercase(), color = color, style = ReedText.mono, modifier = Modifier.weight(1f).semantics { heading() })
        Text(right.uppercase(), color = color, style = ReedText.mono)
    }
}

/**
 * "SHELF · 7" and, on the right, the kind filter (Step 42; comics Step 48): All · book · headphones · both · comic, on a
 * faint ink track; the chosen one ink-filled. Segments are 36 dp tall in 48 dp touch targets, with thin 1 dp dividers
 * (ink at 22%, 10 dp in from top and bottom) between neighbours, hidden on both sides of the chosen one (Terry, 24 Nov).
 */
@Composable
private fun ShelfLabel(count: Int, kind: KindFilter, onKind: (KindFilter) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = Edge, end = Edge, top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${stringResource(R.string.library_shelf).uppercase()} · $count",
            color = colors.onSurfaceVariant, style = ReedText.mono,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        val filterName = stringResource(R.string.kind_filter)
        Row(
            Modifier.background(colors.onBackground.copy(alpha = 0.07f), CircleShape).padding(horizontal = 3.dp)
                .semantics { contentDescription = filterName },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val entries = KindFilter.entries
            entries.forEachIndexed { i, k ->
                if (i > 0) SegmentDivider(hidden = k == kind || entries[i - 1] == kind)
                KindSegment(k, k == kind) { onKind(k) }
            }
        }
    }
}

/** The 2 dp gap between two segments, with its 1 dp line (36 dp segment − 10 dp top and bottom = 16 dp tall). */
@Composable
private fun SegmentDivider(hidden: Boolean) {
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (hidden) 0f else 1f, tween(200), label = "divider")
    Box(Modifier.width(2.dp).height(36.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(1.dp).height(16.dp).graphicsLayer { this.alpha = alpha }.background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f)))
    }
}

@Composable
private fun KindSegment(kind: KindFilter, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (on) colors.onBackground else Color.Transparent, tween(300), label = "kindFill")
    val tint by animateColorAsState(if (on) colors.background else colors.onSurfaceVariant, tween(300), label = "kindTint")
    val name = when (kind) {
        KindFilter.All -> stringResource(R.string.kind_filter_all_books)
        is KindFilter.Only -> kindName(kind.kind)
    }
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .selectable(selected = on, role = Role.Tab, onClick = onClick, interactionSource = null, indication = null)
            .semantics { contentDescription = name }
            .testTag(KIND_FILTER_TAG + kind.key),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.height(36.dp).widthIn(min = 38.dp).background(fill, CircleShape).padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (kind) {
                KindFilter.All -> Text(stringResource(R.string.kind_filter_all), color = tint, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                is KindFilter.Only -> KindIcons(kind.kind, tint, size = 16.dp)
            }
        }
    }
}

/** Nothing on the shelf for these filters: one plain sentence. */
@Composable
private fun ShelfEmpty(kind: KindFilter, modifier: Modifier = Modifier) {
    val text = stringResource(
        when (kind) {
            KindFilter.All -> R.string.shelf_empty_filter
            is KindFilter.Only -> KindWords.of(kind.kind).emptyShelf
        },
    )
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = Manrope, fontSize = 13.sp, lineHeight = 19.sp,
        modifier = modifier.padding(start = Edge + 4.dp, end = Edge, top = 12.dp, bottom = 6.dp))
}

/** The book just added: its tile fades in and rises 12 dp, once (design: "fades and rises 12 dp"). */
private fun Modifier.justAdded(onDone: () -> Unit): Modifier = composed {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        shown.animateTo(1f, tween(520, easing = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f)))
        onDone()
    }
    val rise = with(LocalDensity.current) { 12.dp.toPx() }
    graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * rise }
}

/** The kind filter's segments, for tests: this + the [KindFilter]'s key ("ALL", "EBOOK"…). */
const val KIND_FILTER_TAG = "kind-filter-"

/** No books at all: the faded logo, a line of text and the Import pill. */
@Composable
private fun EmptyShelf(onImportClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ReedGlyph(Modifier.width(160.dp).height(88.dp), alpha = 0.3f)
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.library_empty_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.library_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        ImportPill(onImportClick)
    }
}

/** Turns a message from the ViewModel into a friendly sentence (from strings.xml). */
private fun LibraryMessage.toText(context: Context): String = when (this) {
    is LibraryMessage.Added -> context.getString(
        when (kind) {
            BookKind.EBOOK -> R.string.import_added_ready
            BookKind.AUDIOBOOK -> R.string.import_added_listen
            BookKind.BOTH -> R.string.import_added_preparing
            BookKind.COMIC -> R.string.import_added_ready
        },
    )
    is LibraryMessage.NoPictures ->
        if (name != null) context.getString(R.string.import_no_pictures, name) else context.getString(R.string.import_no_pictures_unnamed)
    LibraryMessage.Cancelled -> context.getString(R.string.import_cancelled)
    is LibraryMessage.NotAnEpub -> context.getString(R.string.import_not_an_epub, fileName)
    is LibraryMessage.Protected -> context.getString(R.string.import_protected, fileName)
    is LibraryMessage.AlreadyInLibrary -> context.getString(R.string.import_already_in_library, title)
    is LibraryMessage.UnsupportedAudio -> context.getString(R.string.import_unsupported_audio, fileName)
    is LibraryMessage.NotEnoughSpace -> context.getString(
        R.string.import_not_enough_space,
        Formatter.formatShortFileSize(context, neededBytes),
        Formatter.formatShortFileSize(context, availableBytes),
    )
    is LibraryMessage.Failed ->
        if (fileName != null) context.getString(R.string.import_failed_file, fileName)
        else context.getString(R.string.import_failed)
    is LibraryMessage.ComicCantOpen -> context.getString(
        when (problem) {
            com.trnzdeus.reed.data.importing.ComicProblem.PROTECTED -> R.string.comic_cant_protected
            com.trnzdeus.reed.data.importing.ComicProblem.SPLIT -> R.string.comic_cant_split
            com.trnzdeus.reed.data.importing.ComicProblem.DAMAGED -> R.string.comic_cant_damaged
            com.trnzdeus.reed.data.importing.ComicProblem.TOO_BIG -> R.string.comic_cant_too_big
            com.trnzdeus.reed.data.importing.ComicProblem.NOT_A_COMIC -> R.string.comic_cant_unknown
            com.trnzdeus.reed.data.importing.ComicProblem.NO_PAGES -> R.string.comic_cant_no_pages
        },
    )
}
