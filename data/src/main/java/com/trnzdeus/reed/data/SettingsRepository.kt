package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.ReaderSettingsDao
import com.trnzdeus.reed.data.db.ReaderSettingsEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The Reader's look. Paper and Sepia are light; Night is dark. */
enum class ReadingTheme { PAPER, SEPIA, NIGHT }

/** The listening highlight: the "eye flow" sweep, the current sentence's tint only, or none (the page still follows). */
enum class HighlightStyle { FLOW, SENTENCE, OFF }

/**
 * @param textSizeSp body text size; one of [TEXT_SIZES]
 * @param theme the chosen reading theme, or null = follow the phone (Paper when light, Night when dark)
 * @param highlight how the narrator's place is shown while listening
 */
data class ReaderSettings(
    val textSizeSp: Int = DEFAULT_TEXT_SIZE,
    val theme: ReadingTheme? = null,
    val highlight: HighlightStyle = HighlightStyle.FLOW,
) {
    companion object {
        val TEXT_SIZES = listOf(14, 16, 18, 20, 22, 24, 26, 28)
        const val DEFAULT_TEXT_SIZE = 18
    }

    /** One size step bigger (or smaller), staying within [TEXT_SIZES]. */
    fun withTextSizeStep(step: Int): ReaderSettings {
        val i = TEXT_SIZES.indexOf(textSizeSp).takeIf { it >= 0 } ?: TEXT_SIZES.indexOf(DEFAULT_TEXT_SIZE)
        return copy(textSizeSp = TEXT_SIZES[(i + step).coerceIn(0, TEXT_SIZES.lastIndex)])
    }
}

/**
 * How Reed prepares books (Step 31): [defaultMode] for new books, and the two battery switches, which only hold back
 * preparing in the background (never the chapter you're in or the next one).
 */
data class PrepareSettings(
    val defaultMode: PrepareMode = PrepareMode.AUTOMATIC,
    val onlyWhileCharging: Boolean = false,
    val pauseBelow20: Boolean = true,
)

/** Where the app's settings are kept (the Room database). */
class SettingsRepository internal constructor(private val dao: ReaderSettingsDao) {

    fun readerSettings(): Flow<ReaderSettings> = dao.observe().map { row ->
        if (row == null) ReaderSettings()
        else ReaderSettings(
            textSizeSp = row.textSizeSp.takeIf { it in ReaderSettings.TEXT_SIZES } ?: ReaderSettings.DEFAULT_TEXT_SIZE,
            theme = row.theme?.let { name -> ReadingTheme.entries.firstOrNull { it.name == name } },
            highlight = HighlightStyle.entries.firstOrNull { it.name == row.highlightStyle } ?: HighlightStyle.FLOW,
        )
    }

    suspend fun save(settings: ReaderSettings) {
        // Copy the row so the other things kept in it (asked for notifications, import help seen, preparing) stay as they are
        val row = dao.get() ?: ReaderSettingsEntity(textSizeSp = settings.textSizeSp, theme = null)
        dao.save(row.copy(textSizeSp = settings.textSizeSp, theme = settings.theme?.name, highlightStyle = settings.highlight.name))
    }

    /** How books are prepared (the defaults until saved). */
    fun preparing(): Flow<PrepareSettings> = dao.observe().map { row -> row?.toPrepare() ?: PrepareSettings() }

    suspend fun preparingNow(): PrepareSettings = dao.get()?.toPrepare() ?: PrepareSettings()

    suspend fun savePreparing(settings: PrepareSettings) {
        val row = dao.get() ?: ReaderSettingsEntity(textSizeSp = ReaderSettings.DEFAULT_TEXT_SIZE, theme = null)
        dao.save(
            row.copy(
                prepareMode = settings.defaultMode.name,
                onlyWhileCharging = settings.onlyWhileCharging,
                pauseBelow20 = settings.pauseBelow20,
            ),
        )
    }

    /** Has the "How should Reed prepare your books?" panel been answered? (It's asked once.) */
    suspend fun prepareAsked(): Boolean = dao.get()?.prepareAsked ?: false

    suspend fun markPrepareAsked() {
        val row = dao.get() ?: ReaderSettingsEntity(textSizeSp = ReaderSettings.DEFAULT_TEXT_SIZE, theme = null)
        dao.save(row.copy(prepareAsked = true))
    }

    private fun ReaderSettingsEntity.toPrepare() = PrepareSettings(
        defaultMode = PrepareMode.entries.firstOrNull { it.name == prepareMode } ?: PrepareMode.AUTOMATIC,
        onlyWhileCharging = onlyWhileCharging,
        pauseBelow20 = pauseBelow20,
    )

    /** Has Reed already asked for the notification permission? (It asks only once.) */
    suspend fun askedForNotifications(): Boolean = dao.get()?.askedNotifications ?: false

    /** True once Reed has asked for "Nearby devices" (Step 36), so it never asks again by itself. */
    suspend fun askedForBluetooth(): Boolean = dao.get()?.askedBluetooth ?: false

    /** [asked] false: the developer screen's "ask again". */
    suspend fun markAskedForBluetooth(asked: Boolean = true) {
        val row = dao.get() ?: ReaderSettingsEntity(textSizeSp = ReaderSettings.DEFAULT_TEXT_SIZE, theme = null)
        dao.save(row.copy(askedBluetooth = asked))
    }

    suspend fun markAskedForNotifications() {
        val row = dao.get() ?: ReaderSettingsEntity(textSizeSp = ReaderSettings.DEFAULT_TEXT_SIZE, theme = null)
        dao.save(row.copy(askedNotifications = true))
    }

    /** Has the "Which files work" import help been shown? (It opens by itself the first time only.) */
    suspend fun importHelpSeen(): Boolean = dao.get()?.importHelpSeen ?: false

    suspend fun markImportHelpSeen() {
        val row = dao.get() ?: ReaderSettingsEntity(textSizeSp = ReaderSettings.DEFAULT_TEXT_SIZE, theme = null)
        dao.save(row.copy(importHelpSeen = true))
    }
}
