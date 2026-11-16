package com.trnzdeus.reed.epub

import org.jsoup.nodes.Element

/**
 * Step 41h: decorated first letters drawn as pictures ("drop caps"): "<img alt="W"/>HEN they were gone". The reader puts
 * the letter back in front of the text; here are the clues besides the alt text.
 */
internal object DropCaps {
    private val HINT = Regex("(?i)drop.?cap|initial|letra|lettrine|versal")

    /** A class or file name that says "drop cap" (only used to log one whose letter couldn't be told). */
    fun hinted(parent: Element?, path: String): Boolean =
        parent?.classNames()?.any { HINT.containsMatchIn(it) } == true || HINT.containsMatchIn(path.substringAfterLast('/'))

    /**
     * A letter from a file name that clearly names one: "dropcap-W.png", "initial_t.gif", "letter-a.jpg" (a drop-cap word,
     * then the letter, at the end). A name like "i_264_b.png" (Pride and Prejudice) says nothing: null.
     */
    fun letterFromFileName(path: String): String? {
        val base = path.substringAfterLast('/').substringBeforeLast('.')
        return Regex("(?i)(?:drop.?cap|initial|letter|lettrine|cap)[-_ ]?([a-z])$").find(base)?.groupValues?.get(1)?.uppercase()
    }
}
