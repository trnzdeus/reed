package com.trnzdeus.reed.listen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.audio.sync.SyncTimeline
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.SettingsRepository
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.TableOfContents
import com.trnzdeus.reed.epub.sentencesOrEmpty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One row of the Listen view: a heading, paragraph, scene break or picture of the chapter, in reading order.
 * [headingIcon]: a picture next to a heading at a chapter's start (a chapter icon), drawn like the Reader draws it.
 */
data class ListenItem(val key: String, val page: Int, val block: Block, val headingIcon: Boolean = false)

/** What the Listen view shows for the audio chapter playing. */
sealed interface ListenContent {
    data object Loading : ListenContent
    /** Credits and other audio with no text. */
    data object NoText : ListenContent
    data object CouldNotOpen : ListenContent

    /**
     * The chapter's text; [timeline] = its sync map (empty while it isn't synced: then it follows at chapter level).
     * [where] says which row and which of its sentences each sentence ID is in.
     */
    class Text(
        val bookId: String,
        val audioChapter: Int,
        val items: List<ListenItem>,
        val timeline: SyncTimeline,
        val where: Map<SentenceId, Pair<Int, Int>>,
    ) : ListenContent
}

/**
 * Loads the Listen view's text: the pages of the audio chapter playing (the same pages the sync uses) and their sync
 * map. Reloads the map when the chapter finishes syncing. Also saves the sentence being spoken as the reading bookmark.
 */
class ListenViewModel(
    private val repository: LibraryRepository,
    private val syncStore: SyncStore,
    settingsRepository: SettingsRepository,
    private val appScope: CoroutineScope,
    private val cacheDir: File,
) : ViewModel() {

    private val _content = MutableStateFlow<ListenContent>(ListenContent.Loading)
    val content: StateFlow<ListenContent> = _content.asStateFlow()

    val settings: StateFlow<ReaderSettings?> = settingsRepository.readerSettings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var loaded: Triple<String, Int, Boolean>? = null // book, audio chapter, synced
    private var job: Job? = null

    /** Shows [audioChapter] of [bookId]. [synced] = its sync has just finished: a change reloads the sync map. */
    fun show(bookId: String, audioChapter: Int, chapter: BookChapter, synced: Boolean) {
        val key = Triple(bookId, audioChapter, synced)
        if (key == loaded) return
        val sameText = loaded?.let { it.first == bookId && it.second == audioChapter } == true
        loaded = key
        job?.cancel()
        job = viewModelScope.launch {
            val first = chapter.epubChapter ?: return@launch run { _content.value = ListenContent.NoText }
            val previous = _content.value as? ListenContent.Text
            if (!sameText || previous == null) _content.value = ListenContent.Loading
            val items = if (sameText && previous != null) previous.items else loadItems(bookId, first)
                ?: return@launch run { _content.value = ListenContent.CouldNotOpen }
            val pages = items.minOf { it.page }..items.maxOf { it.page }
            // The saved map, even while a newer engine re-syncs the chapter (it's reloaded when that's done)
            val timeline = SyncTimeline(syncStore.sentenceStarts(bookId, pages))
            val where = HashMap<SentenceId, Pair<Int, Int>>()
            items.forEachIndexed { row, item -> item.block.sentencesOrEmpty.forEachIndexed { k, s -> where[s.id] = row to k } }
            _content.value = if (items.isEmpty()) ListenContent.NoText else ListenContent.Text(bookId, audioChapter, items, timeline, where)
        }
    }

    /** The rows of the pages an audio chapter starting at page [firstPage] reads (null if the EPUB can't be read). */
    private suspend fun loadItems(bookId: String, firstPage: Int): List<ListenItem>? = withContext(Dispatchers.IO) {
        val epubFile = repository.bookForReading(bookId)?.epubFile?.takeIf(File::exists) ?: return@withContext null
        try {
            EpubFile.open(epubFile).use { epub ->
                val chapters = epub.chapters().toList()
                val toc = epub.tableOfContents().ifEmpty { TableOfContents.fromSpine(chapters) }
                val pages = ChapterText.pagesFor(firstPage, ChapterText.sectionStarts(chapters, toc), chapters.size)
                chapters.filter { it.index in pages }.flatMap { c ->
                    c.blocks.mapIndexed { i, block ->
                        // The same rule as the Reader's
                        val icon = block is Block.Image && i < 4 &&
                            (c.blocks.getOrNull(i - 1) is Block.Heading || c.blocks.getOrNull(i + 1) is Block.Heading)
                        ListenItem("${c.index}:$i", c.index, block, icon)
                    }
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    private var lastSaved: SentenceId? = null
    private var lastSavedAt = 0L

    /**
     * The sentence being spoken, as the shared reading bookmark, with the book's [progress] (0–1; null = unknown, keep
     * the old one). At most every 5 s while listening ([now] = false); [now] = true when leaving, so the latest one is
     * always kept.
     */
    fun saveBookmark(bookId: String, sentence: SentenceId, now: Boolean = false, progress: Float? = null) {
        if (sentence == lastSaved) return
        val time = System.currentTimeMillis()
        if (!now && time - lastSavedAt < 5_000) return
        lastSaved = sentence
        lastSavedAt = time
        appScope.launch { repository.saveReadingPosition(bookId, sentence, progress?.coerceIn(0f, 1f)) }
    }

    private val imageLock = Mutex()

    /** A picture of the book as a file (the same cache the Reader uses). */
    suspend fun imageFile(bookId: String, path: String): File? = withContext(Dispatchers.IO) {
        val target = File(cacheDir, "epub-images/$bookId/$path")
        if (target.exists()) return@withContext target
        imageLock.withLock {
            if (target.exists()) return@withLock target
            val epubFile = repository.bookForReading(bookId)?.epubFile ?: return@withLock null
            try {
                EpubFile.open(epubFile).use { epub ->
                    target.parentFile?.mkdirs()
                    val partial = File(target.path + ".partial")
                    partial.outputStream().use { epub.copyEntry(path, it) }
                    if (partial.renameTo(target)) target else null
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ReedApplication
                ListenViewModel(app.libraryRepository, app.syncStore, app.settingsRepository, app.appScope, app.cacheDir)
            }
        }
    }
}
