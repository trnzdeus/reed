package com.trnzdeus.reed.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import com.trnzdeus.reed.data.BookPart
import com.trnzdeus.reed.ui.theme.FrauncesTitle
import com.trnzdeus.reed.ui.theme.PanelKey
import com.trnzdeus.reed.ui.theme.PanelLine
import com.trnzdeus.reed.ui.theme.PanelTrack
import com.trnzdeus.reed.ui.theme.ReedText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.book.Panel
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.Manrope

/** The tag of the "?" button that opens the import help (for tests). */
const val IMPORT_HELP_TAG = "import-help"
/** A part's row in the panel, for tests: this + the part's name ("TEXT", "AUDIO"). */
const val IMPORT_ROW_TAG = "import-row-"
const val IMPORT_ADD_TAG = "import-add"

/** What the "Add a book" panel can ask for (Step 42). The screen opens Android's file pickers for the two Choose buttons. */
class ImportActions(
    /** Choose / Remove on a part's row (the screen opens that part's file picker). */
    val onChoose: (BookPart) -> Unit = {},
    val onRemove: (BookPart) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onClose: () -> Unit = {},
    val onHelpShown: () -> Unit = {},
    /** The Comic row's menu (Step 48): pick files (a CBZ or several pictures) or a folder. */
    val onChooseComicFiles: () -> Unit = {},
    val onChooseComicFolder: () -> Unit = {},
)

/**
 * "Add a book" (Step 42, design.md "More kinds of books"; replaces the old two import steps): an Ebook row and an
 * Audiobook row, each with Choose (Android's file picker) and, once picked, its file and Remove; a "?" for "Which files
 * work"; a plain note; the kind that would be added and "Add to Library" (an ebook alone or both: audiobook-only books
 * come in Step 42b). Back or a tap outside closes it (the help first, if it's open).
 */
@Composable
fun BoxScope.AddBookPanel(state: ImportUiState.Adding?, actions: ImportActions) {
    // Keeps the last state while the panel slides away
    var last by remember { mutableStateOf<ImportUiState.Adding?>(null) }
    if (state != null) last = state
    var help by remember { mutableStateOf(false) }
    LaunchedEffect(state == null) { if (state == null) help = false }
    val shown = last ?: return
    BackHandler(enabled = state != null) { if (help) help = false else actions.onClose() }
    val title = stringResource(if (help) R.string.import_help_title else R.string.import_add_title)
    Panel(visible = state != null, title = title, onDismiss = { if (help) help = false else actions.onClose() }, showTitle = false) {
        Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Cream, fontFamily = FrauncesTitle, fontWeight = FontWeight.Medium, fontSize = 22.sp, modifier = Modifier.weight(1f))
            if (!help) HelpButton {
                help = true
                actions.onHelpShown()
            }
        }
        if (help) ImportHelp(onDone = { help = false }) else AddBookContent(shown, actions)
    }
}

@Composable
private fun AddBookContent(state: ImportUiState.Adding, actions: ImportActions) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // One row per part a book can have (Step 42: the ebook and the audiobook; a later kind's part gets its own row)
    // The Comic row's Choose opens a small menu (Step 48, Terry: Android has separate pickers for files and for folders)
    var comicMenu by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    BookPart.entries.forEachIndexed { i, part ->
        val look = PartLook.of(part)
        if (i > 0) Spacer(Modifier.height(10.dp))
        val soon = state.comicSoon.takeIf { part == BookPart.PAGES && !state.has(part) && !state.reading(part) }
        PickRow(
            icon = look.icon,
            label = stringResource(look.label),
            detail = when {
                state.reading(part) -> stringResource(R.string.import_checking)
                state.has(part) -> pickedDetail(context, state, part)
                soon != null -> stringResource(R.string.import_comic_soon, soon)
                else -> stringResource(look.types)
            },
            picked = state.has(part),
            busy = state.reading(part),
            chooseLabel = stringResource(look.choose),
            onChoose = { at -> if (part == BookPart.PAGES) comicMenu = at else actions.onChoose(part) },
            onRemove = { actions.onRemove(part) },
            dimmed = state.dimmed(part),
            modifier = Modifier.testTag(IMPORT_ROW_TAG + part.name),
        )
    }
    comicMenu?.let { at ->
        com.trnzdeus.reed.ui.DarkMenu(
            at,
            listOf(
                com.trnzdeus.reed.ui.MenuAction(stringResource(R.string.import_comic_files), actions.onChooseComicFiles),
                com.trnzdeus.reed.ui.MenuAction(stringResource(R.string.import_comic_folder), actions.onChooseComicFolder),
            ),
            onDismiss = { comicMenu = null },
            overDarkPanel = true,
        )
    }
    Text(
        stringResource(if (state.comic != null) R.string.import_note_comic else R.string.import_note),
        color = PanelSecondary, fontFamily = Manrope, fontSize = 13.sp, lineHeight = 19.sp,
        modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 14.dp, bottom = 18.dp),
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val kind = state.kind
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (kind != null) {
                KindIcons(kind, tint = Cream.copy(alpha = 0.85f), size = 14.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(KindWords.of(kind).mono).uppercase(),
                    color = Cream.copy(alpha = 0.85f), style = ReedText.mono.copy(fontSize = 10.5.sp),
                )
            }
        }
        CreamPill(stringResource(R.string.import_add_button), actions.onAdd, enabled = state.canAdd, modifier = Modifier.testTag(IMPORT_ADD_TAG))
    }
}

/** What a picked part's row says: the EPUB's file name; the audio's "12 files · 6 h 12 m" or its one file's name. */
private fun pickedDetail(context: android.content.Context, state: ImportUiState.Adding, part: BookPart): String = when (part) {
    BookPart.TEXT -> state.ebook?.fileName.orEmpty()
    BookPart.AUDIO -> state.audio?.let { audioDetail(context, it) }.orEmpty()
    BookPart.PAGES -> state.comic?.let { context.getString(R.string.import_comic_pages, it.label, it.pages) }.orEmpty()
}

/** "12 files · 6 h 12 m", or the one file's name. */
internal fun audioDetail(context: android.content.Context, audio: PickedAudio): String {
    if (audio.count == 1) return audio.firstName
    val minutes = audio.totalMs?.let { (it + 30_000) / 60_000 } ?: return context.getString(R.string.import_audio_files_no_length, audio.count)
    val length = if (minutes >= 60) context.getString(R.string.import_hours_minutes, (minutes / 60).toInt(), (minutes % 60).toInt())
        else context.getString(R.string.import_minutes, minutes.toInt())
    return context.getString(R.string.import_audio_files, audio.count, length)
}

/**
 * One row of the panel: an icon in a disc, the half's name, a mono line (the file types, or once picked the file), and
 * Choose / Remove. Picked: a cream outline.
 */
@Composable
private fun PickRow(
    icon: Int,
    label: String,
    detail: String,
    picked: Boolean,
    busy: Boolean,
    chooseLabel: String,
    onChoose: (androidx.compose.ui.geometry.Offset) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    /** Dimmed (40%) while the other kind is picked; Choose still works and switches (design.md "Comics"). */
    dimmed: Boolean = false,
) {
    val shape = RoundedCornerShape(18.dp)
    var buttonAt by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Row(
        modifier
            .graphicsLayer { alpha = if (dimmed) 0.4f else 1f }
            .fillMaxWidth()
            .clip(shape)
            .background(PanelTrack)
            .then(if (picked) Modifier.border(1.5.dp, Cream, shape) else Modifier)
            .semantics(mergeDescendants = false) { }
            .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).background(Color(0xFF3A2529), CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = Cream, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(label, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(
                if (picked) detail else detail.uppercase(),
                color = if (picked) Cream else PanelKey,
                style = if (picked) ReedText.mono.copy(fontSize = 11.5.sp, letterSpacing = 0.02.em) else ReedText.mono.copy(fontSize = 10.sp),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        val action = if (picked) stringResource(R.string.import_remove) else stringResource(R.string.import_choose)
        Box(
            Modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .onGloballyPositioned { buttonAt = it.boundsInWindow().center }
                .clickable(enabled = !busy, role = Role.Button, onClick = if (picked) onRemove else ({ onChoose(buttonAt) }))
                .semantics { contentDescription = if (picked) "$action $label: $detail" else chooseLabel }
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.height(40.dp).border(1.dp, PanelLine, CircleShape).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Text(action, color = if (picked) PanelSecondary else Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}

/** "Which files work": five short rules, then "Got it". */
@Composable
private fun ImportHelp(onDone: () -> Unit) {
    val points = listOf(
        R.string.import_help_same_book, R.string.import_help_unabridged, R.string.import_help_drm_free,
        R.string.import_help_parts, R.string.import_help_omnibus, R.string.import_help_comics,
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        points.forEach { point ->
            Row {
                Box(Modifier.padding(top = 9.dp, end = 12.dp).size(5.dp).background(Cream, CircleShape))
                Text(stringResource(point), color = PanelSecondary, fontFamily = Manrope, fontSize = 15.sp, lineHeight = 22.sp)
            }
        }
    }
    Spacer(Modifier.height(22.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        CreamPill(stringResource(R.string.import_help_done), onDone)
    }
}

/** A small "?" in a thin cream ring; the touch target is 48 dp. */
@Composable
private fun HelpButton(onClick: () -> Unit) {
    val label = stringResource(R.string.import_help_open)
    Box(
        Modifier
            .size(48.dp)
            .testTag(IMPORT_HELP_TAG)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(28.dp).border(1.5.dp, PanelSecondary, CircleShape), contentAlignment = Alignment.Center) {
            Text("?", color = Cream, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun CreamPill(label: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 48.dp).graphicsLayer { alpha = if (enabled) 1f else 0.35f }.clip(CircleShape).background(Cream)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = DarkSurface, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}
