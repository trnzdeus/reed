package com.trnzdeus.reed.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.trnzdeus.reed.R

/** Turns "7" into "Chapter 7" (in the phone's language, from strings.xml). */
@Composable
fun rememberChapterNumbering(): (String) -> String {
    val resources = LocalContext.current.resources
    return remember(resources) { { number -> resources.getString(R.string.chapter_numbered, number) } }
}
