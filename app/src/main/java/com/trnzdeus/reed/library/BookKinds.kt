package com.trnzdeus.reed.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import com.trnzdeus.reed.R
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.trnzdeus.reed.data.BookKind
import com.trnzdeus.reed.data.BookPart
import com.trnzdeus.reed.ui.theme.Paper

/**
 * Each book part's icon and words (Step 42). A part added later (a comic's pictures) needs one entry here, and its kind one
 * in [KindWords]: the badge, the Shelf filter and the "Add a book" panel are built from these.
 */
data class PartLook(
    @DrawableRes val icon: Int,
    /** The panel row's name ("Ebook") and file types ("EPUB"), and what TalkBack says for its Choose button. */
    @StringRes val label: Int,
    @StringRes val types: Int,
    @StringRes val choose: Int,
) {
    companion object {
        fun of(part: BookPart): PartLook = when (part) {
            BookPart.TEXT -> PartLook(R.drawable.ic_book_open, R.string.import_ebook, R.string.import_ebook_types, R.string.import_choose_ebook)
            BookPart.AUDIO -> PartLook(R.drawable.ic_headphones, R.string.import_audiobook, R.string.import_audio_types, R.string.import_choose_audiobook)
            BookPart.PAGES -> PartLook(R.drawable.ic_comic, R.string.import_comic, R.string.import_comic_types, R.string.import_choose_comic)
        }
    }
}

/** Each kind's words: TalkBack's name for its badge, the panel's mono label, and the empty Shelf's sentence. */
data class KindWords(@StringRes val name: Int, @StringRes val mono: Int, @StringRes val emptyShelf: Int) {
    companion object {
        fun of(kind: BookKind): KindWords = when (kind) {
            BookKind.EBOOK -> KindWords(R.string.kind_ebook, R.string.kind_ebook_mono, R.string.shelf_empty_ebook)
            BookKind.AUDIOBOOK -> KindWords(R.string.kind_audiobook, R.string.kind_audiobook_mono, R.string.shelf_empty_audiobook)
            BookKind.BOTH -> KindWords(R.string.kind_both, R.string.kind_both_mono, R.string.shelf_empty_both)
            BookKind.COMIC -> KindWords(R.string.kind_comic, R.string.kind_comic_mono, R.string.shelf_empty_comic)
        }
    }
}

/**
 * A book's kind as line icons (Step 42, design.md "More kinds of books"): one per part, 3 dp apart (an open book = Ebook,
 * headphones = Audiobook, both = Ebook + audiobook). No words; whoever shows them names them for TalkBack.
 */
@Composable
fun KindIcons(kind: BookKind, tint: Color, size: Dp = 13.dp, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        BookPart.entries.filter { it in kind.parts }.forEach { part ->
            Icon(painterResource(PartLook.of(part).icon), contentDescription = null, tint = tint, modifier = Modifier.size(size))
        }
    }
}

/** What TalkBack says for a kind: "Ebook", "Audiobook", "Ebook and audiobook". */
@Composable
fun kindName(kind: BookKind): String = stringResource(KindWords.of(kind).name)

/**
 * The kind badge on a cover (shelf and Continue deck): a small dark pill top-right, 6 dp in, holding the kind's cream
 * line icons. Drawn inside the cover's own layer, so it hides with the cover while the cover is flying.
 */
@Composable
fun KindBadge(kind: BookKind, modifier: Modifier = Modifier) {
    val name = kindName(kind)
    Row(
        modifier
            .padding(6.dp)
            .height(22.dp)
            .shadow(3.dp, CircleShape, clip = false, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
            .background(BadgeColor, CircleShape)
            .padding(horizontal = 6.dp)
            .semantics { contentDescription = name; role = Role.Image },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindIcons(kind, tint = Paper)
    }
}

/**
 * #1C1214 at 74% (design: "a light blur": Compose can't blur what's behind on Android 11 and older, so it's a little darker).
 * W9a: KindBadgeContrastTest checks the icons stay legible on any cover, white included (at least 4.5:1).
 */
internal val BadgeColor = Color(0xFF1C1214).copy(alpha = 0.78f)
