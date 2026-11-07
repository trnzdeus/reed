package com.trnzdeus.reed.library

import com.trnzdeus.reed.ui.theme.FrauncesTitle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import coil3.compose.AsyncImage
import com.trnzdeus.reed.data.Book
import java.io.File
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.CoverDarkBrown
import com.trnzdeus.reed.ui.theme.CoverOlive
import com.trnzdeus.reed.ui.theme.CoverRed
import com.trnzdeus.reed.ui.theme.CoverSlate
import com.trnzdeus.reed.ui.theme.InkBrown
import com.trnzdeus.reed.ui.theme.Oxblood
import com.trnzdeus.reed.ui.theme.Tan

/** A cover colour plus a text colour that reads well on it. */
private data class CoverStyle(val background: Color, val text: Color)

private val coverStyles = listOf(
    CoverStyle(Oxblood, Cream),
    CoverStyle(CoverSlate, Cream),
    CoverStyle(Tan, InkBrown),
    CoverStyle(CoverOlive, Cream),
    CoverStyle(CoverRed, Cream),
    CoverStyle(CoverDarkBrown, Cream),
)

/** Same book → same colour, every time (based on its id, not its position in the list). */
private fun coverStyleFor(book: Book): CoverStyle =
    coverStyles[Math.floorMod(book.id.hashCode(), coverStyles.size)]

/** The generated cover is designed at this 2:3 size, then scaled (like a picture) to fill whatever slot it's in. */
private val DesignWidth = 120.dp
private val DesignHeight = 180.dp

/** The cover's colours for things drawn over it (the opening transition's labels); null for a real cover picture. */
fun generatedCoverColors(book: Book): Pair<Color, Color>? =
    if (book.coverImagePath != null) null else coverStyleFor(book).let { it.background to it.text }

/**
 * The book's cover: ONE picture, the same at every size (deck card, shelf, pill, full screen in the opening transition).
 * If the EPUB had a cover picture, it's shown; otherwise (or while it loads, or if the file is broken) a simple
 * generated cover: coloured block, darker "spine" strip on the left, title in a bookish serif, author at the bottom.
 * Both are centre-cropped into the slot the same way: the picture by ContentScale.Crop, the generated cover by being
 * laid out once at its 2:3 design size and scaled to fill (so its text never re-flows into a different cover).
 *
 * @param keepShape true = a 2:3 box; false = the caller sets the size (the cover is centre-cropped into it)
 * @param corner the rounded corners (6 dp covers, 5 dp the pill's mini cover, 0 for the full-screen transition)
 * @param withShadow the soft shadow under covers (off for the full-screen transition)
 */
@Composable
fun BookCover(
    book: Book,
    modifier: Modifier = Modifier,
    keepShape: Boolean = true,
    corner: Dp = 6.dp,
    withShadow: Boolean = true,
) {
    val style = coverStyleFor(book)
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .then(if (keepShape) Modifier.aspectRatio(2f / 3f) else Modifier)
            .then(if (withShadow) Modifier.shadow(elevation = 3.dp, shape = shape) else Modifier)
            .clip(shape)
            .background(style.background),
    ) {
        // The generated cover, at its design size, scaled to cover the slot (centre crop)
        Box(
            Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val w = DesignWidth.roundToPx()
                    val h = DesignHeight.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    val boxW = constraints.maxWidth
                    val boxH = constraints.maxHeight
                    val scale = maxOf(boxW / w.toFloat(), boxH / h.toFloat())
                    layout(boxW, boxH) {
                        placeable.placeWithLayer((boxW - w) / 2, (boxH - h) / 2) { scaleX = scale; scaleY = scale }
                    }
                },
        ) {
            // Spine: a slightly darker strip, like the left edge of a real book
            Box(Modifier.width(5.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.18f)))
            Column(Modifier.fillMaxSize().padding(start = 13.dp, end = 8.dp, top = 10.dp, bottom = 8.dp)) {
                Text(
                    text = book.title,
                    color = style.text,
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = FrauncesTitle,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = book.author,
                    color = style.text.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        // The real cover, drawn on top. Until it has loaded (or if it can't be loaded),
        // the generated cover underneath simply stays visible.
        book.coverImagePath?.let { path ->
            AsyncImage(
                model = File(path),
                contentDescription = null, // the card around it describes the book for screen readers
                contentScale = ContentScale.Crop, // centre crop: fill the slot, trimming the edges that don't fit
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
