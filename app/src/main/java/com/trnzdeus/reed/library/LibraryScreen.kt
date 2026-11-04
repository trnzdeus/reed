package com.trnzdeus.reed.library

import android.content.Context
import android.content.res.Configuration
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trnzdeus.reed.R
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.FakeLibraryRepository
import com.trnzdeus.reed.ui.theme.ReedTheme

/** File types each picker shows. Android greys out everything else. */
private val EPUB_TYPES = arrayOf("application/epub+zip")
private val AUDIO_TYPES = arrayOf("audio/*")

/**
 * Connects the Library screen to its ViewModel and to Android's file picker.
 */
@Composable
fun LibraryRoute(
    onOpenBook: (bookId: String) -> Unit,
    onListen: (bookId: String) -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.Factory),
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    // The two file pickers. Each gives us back what the user chose (or nothing if they backed out).
    val epubPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.onEpubPicked(uri)
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.onAudioPicked(uris)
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

    // null = still loading the books: show the plain background for that split second
    val loadedBooks = books ?: return
    LibraryScreen(
        books = loadedBooks,
        importState = importState,
        snackbarHostState = snackbarHostState,
        onImportClick = { epubPicker.launch(EPUB_TYPES) },
        onChooseAudio = {
            viewModel.onChooseAudioClicked()
            audioPicker.launch(AUDIO_TYPES)
        },
        onCancelChooseAudio = viewModel::onChooseAudioCancelled,
        onCancelCopy = viewModel::onCancelCopy,
        onBookClick = onOpenBook,
        onListen = onListen,
        bottomBar = bottomBar,
    )
}

/**
 * The Library: a grid of the user's books plus an Import button, and the import dialogs.
 * It only draws what it's given; all decisions happen in [LibraryViewModel].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    books: List<Book>,
    importState: ImportUiState,
    snackbarHostState: SnackbarHostState,
    onImportClick: () -> Unit,
    onChooseAudio: () -> Unit,
    onCancelChooseAudio: () -> Unit,
    onCancelCopy: () -> Unit,
    onBookClick: (bookId: String) -> Unit,
    modifier: Modifier = Modifier,
    onListen: ((bookId: String) -> Unit)? = null,
    bottomBar: @Composable () -> Unit = {},
) {
    // The top bar stays put; it gets a slightly darker shade once the books scroll underneath it
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.library_title),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (importState == ImportUiState.Idle) onImportClick() },
                icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                text = { Text(stringResource(R.string.library_import)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = bottomBar, // the mini player, while a book's audio is loaded
    ) { innerPadding ->
        if (books.isEmpty()) {
            EmptyLibrary(modifier = Modifier.padding(innerPadding))
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 100.dp), // 3 columns on a phone, more on wider screens
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 4.dp,
                    // extra space at the bottom so the Import button never covers the last row
                    bottom = innerPadding.calculateBottomPadding() + 96.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(books, key = { it.id }) { book ->
                    BookCard(book = book, onClick = { onBookClick(book.id) }, onListen = onListen?.let { { it(book.id) } })
                }
            }
        }
    }

    when (importState) {
        is ImportUiState.ChooseAudio -> ChooseAudioDialog(
            title = importState.title,
            author = importState.author,
            onChooseAudio = onChooseAudio,
            onCancel = onCancelChooseAudio,
        )
        is ImportUiState.Copying -> CopyingDialog(state = importState, onCancel = onCancelCopy)
        ImportUiState.Idle, ImportUiState.ReadingEpub, ImportUiState.PickingAudio -> Unit
    }
}

/** Turns a message from the ViewModel into a friendly sentence (from strings.xml). */
private fun LibraryMessage.toText(context: Context): String = when (this) {
    is LibraryMessage.Added -> context.getString(R.string.import_added, title)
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
}

/** Shown when there are no books yet. */
@Composable
private fun EmptyLibrary(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.library_empty_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.library_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ---- Previews (Android Studio only) ----

@Composable
private fun PreviewLibrary(books: List<Book>, importState: ImportUiState = ImportUiState.Idle) {
    ReedTheme {
        LibraryScreen(
            books = books,
            importState = importState,
            snackbarHostState = remember { SnackbarHostState() },
            onImportClick = {}, onChooseAudio = {}, onCancelChooseAudio = {}, onCancelCopy = {}, onBookClick = {},
        )
    }
}

@Preview(name = "Library – light", showBackground = true)
@Preview(name = "Library – dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun LibraryScreenPreview() = PreviewLibrary(FakeLibraryRepository.sampleBooks)

@Preview(name = "Library – empty", showBackground = true)
@Composable
private fun EmptyLibraryPreview() = PreviewLibrary(emptyList())

@Preview(name = "Import – copying", showBackground = true)
@Composable
private fun CopyingPreview() = PreviewLibrary(
    FakeLibraryRepository.sampleBooks,
    ImportUiState.Copying("Dawnshard.m4b", 2, 2, 150L * 1024 * 1024, 387L * 1024 * 1024),
)
