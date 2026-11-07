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
import androidx.compose.ui.unit.dp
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

private val CoverShape = RoundedCornerShape(6.dp)

/**
 * The book's cover. If the EPUB had a cover picture, it's shown; otherwise (or while it loads, or if the
 * file is broken) a simple generated cover: coloured block, darker "spine" strip on the left,
 * title in a bookish serif font, author at the bottom.
 */
@Composable
fun BookCover(book: Book, modifier: Modifier = Modifier, showText: Boolean = true, keepShape: Boolean = true) {
    val style = coverStyleFor(book)
    Box(
        modifier = modifier
            .then(if (keepShape) Modifier.aspectRatio(2f / 3f) else Modifier) // false: the caller sets the size (deck cards)
            .shadow(elevation = 3.dp, shape = CoverShape)
            .clip(CoverShape)
            .background(style.background),
    ) {
        // Spine: a slightly darker strip, like the left edge of a real book
        Box(
            modifier = Modifier
                .width(5.dp)
                .fillMaxHeight()
                .background(Color.Black.copy(alpha = 0.18f)),
        )
        // (Tiny covers, like the mini player's, skip the text: it wouldn't fit)
        if (showText) Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 13.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
        ) {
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
        // The real cover, drawn on top. Until it has loaded (or if it can't be loaded),
        // the generated cover underneath simply stays visible.
        book.coverImagePath?.let { path ->
            AsyncImage(
                model = File(path),
                contentDescription = null, // the whole card already has a description for screen readers
                contentScale = ContentScale.Crop, // fill the 2:3 shape, trimming edges if the picture is wider/taller
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
