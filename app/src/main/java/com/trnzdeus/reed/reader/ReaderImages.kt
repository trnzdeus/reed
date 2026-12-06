package com.trnzdeus.reed.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.trnzdeus.reed.epub.Block
import java.io.File

/** Pictures whose longest side is at most this many pixels are treated as small icons. */
private const val ICON_MAX_PX = 400
private val ICON_HEIGHT = 72.dp
/** Pictures right next to a chapter heading (chapter icons) are drawn this tall, whatever their file size. */
private val HEADING_ICON_HEIGHT = 80.dp

/** Is this picture a small icon (drawn small and centred) rather than an illustration (drawn full width)? */
val Block.Image.isIcon: Boolean
    get() {
        val w = widthPx ?: return false
        val h = heightPx ?: return false
        return maxOf(w, h) <= ICON_MAX_PX
    }

/**
 * A picture from the book, in its place in the text.
 * Its exact size is reserved BEFORE the picture loads (from the size read out of the file), so the text never jumps.
 *
 * - Chapter-heading icons ([headingIcon]): centred, 80 dp tall, drawn in the page's ink colours.
 * - Small icons: centred, 72 dp tall, also in ink colours.
 * - Illustrations: as wide as the text, at most 80% of the screen height (narrower then, centred), colours untouched.
 * - Unknown size: a 4:3 box with the picture fitted inside.
 */
@Composable
fun ImageBlock(
    image: Block.Image,
    headingIcon: Boolean,
    loadFile: suspend (path: String) -> File?,
    /** W8: the picture's read lines while its chapter plays (null: a plain picture), and the screen's moment state. */
    moment: com.trnzdeus.reed.book.PictureMoment? = null,
    moments: com.trnzdeus.reed.book.PictureMoments? = null,
    row: Int = -1,
    /** W8: a tap on an illustration (outside its moment: full screen) and a long-press (its small menu). */
    onOpen: ((File) -> Unit)? = null,
    onLongPress: ((atInWindow: androidx.compose.ui.geometry.Offset) -> Unit)? = null,
) {
    var frameInWindow by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val file by produceState<File?>(null, image.path) { value = loadFile(image.path) }
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    // TalkBack: "Picture: <caption>. Words in the picture: <the found words>" when the narrator reads its words (W8)
    val description = moment?.describe(image.alt) ?: image.alt.takeIf { it.isNotBlank() }
    val small = headingIcon || image.isIcon
    // Black ink → the page's text colour, white paper → the page colour: no white box, matches every theme
    val ink = MaterialTheme.colorScheme.onBackground
    val page = MaterialTheme.colorScheme.background
    val inkColors = remember(ink, page) { duotone(dark = ink, light = page) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = if (small) 12.dp else 16.dp)
            // Screen readers read the book's description; pictures without one are treated as decoration
            .clearAndSetSemantics { if (description != null) contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val (width, height) = displaySize(image, headingIcon, maxWidth, screenHeight * 0.8f)
        val picture = @Composable {
            file?.let {
                AsyncImage(
                    model = it,
                    contentDescription = null, // already set on the box above
                    contentScale = ContentScale.Fit,
                    colorFilter = if (small) inkColors else null,
                    modifier = Modifier.size(width, height),
                )
            }
        }
        // W8: taps on illustrations only (icons stay part of the page: a tap there toggles the top bar as before)
        val gestures = if (small || (onOpen == null && onLongPress == null)) Modifier else Modifier
            .onGloballyPositioned { frameInWindow = it.positionInWindow() }
            .pointerInput(moment, moments, file) {
                detectTapGestures(
                    onTap = {
                        if (moment != null && moments != null && moments.activeRow == row) moments.whole = !moments.whole
                        else file?.let { f -> onOpen?.invoke(f) }
                    },
                    onLongPress = { p -> onLongPress?.invoke(frameInWindow + p) },
                )
            }
        if (moment != null && moments != null && !small) {
            com.trnzdeus.reed.book.PictureMomentFrame(moment, row, moments, file, Modifier.size(width, height).clipToBounds().then(gestures)) {
                picture()
            }
        } else {
            Box(Modifier.size(width, height).then(gestures)) { picture() }
        }
    }
}

/** The on-screen size for [image], keeping its shape. */
private fun displaySize(image: Block.Image, headingIcon: Boolean, maxWidth: Dp, maxHeight: Dp): Pair<Dp, Dp> {
    val w = image.widthPx
    val h = image.heightPx
    if (w == null || h == null || w <= 0 || h <= 0) {
        return if (headingIcon) maxWidth to HEADING_ICON_HEIGHT else maxWidth to maxWidth * 0.75f
    }
    val aspect = w.toFloat() / h
    if (headingIcon || image.isIcon) {
        val iconWidth = minOf((if (headingIcon) HEADING_ICON_HEIGHT else ICON_HEIGHT) * aspect, maxWidth)
        return iconWidth to iconWidth / aspect
    }
    var width = maxWidth
    var height = width / aspect
    if (height > maxHeight) {
        height = maxHeight
        width = height * aspect
    }
    return width to height
}

/**
 * Recolours a picture by brightness: black becomes [dark], white becomes [light], greys in between.
 * (Transparent parts stay transparent.) Used for icons, which are usually black line-art on white.
 */
private fun duotone(dark: Color, light: Color): ColorFilter {
    fun row(d: Float, l: Float): FloatArray {
        val k = l - d // how much brighter the "white" end is than the "black" end (colours as 0–1)
        // brightness of the pixel (0–255) × k, plus the dark colour (0–255)
        return floatArrayOf(0.299f * k, 0.587f * k, 0.114f * k, 0f, d * 255f)
    }
    return ColorFilter.colorMatrix(
        ColorMatrix(row(dark.red, light.red) + row(dark.green, light.green) + row(dark.blue, light.blue) + floatArrayOf(0f, 0f, 0f, 1f, 0f)),
    )
}
