package com.trnzdeus.reed.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.db.ReedDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsRepositoryTest {

    private val db = ReedDatabase.createInMemory(ApplicationProvider.getApplicationContext())
    private val repository = SettingsRepository(db.readerSettingsDao())

    @After
    fun tearDown() = db.close()

    @Test
    fun defaultsUntilSomethingIsSaved() = runTest {
        assertEquals(ReaderSettings(textSizeSp = 18, theme = null), repository.readerSettings().first())
    }

    @Test
    fun savedSettingsComeBack() = runTest {
        repository.save(ReaderSettings(textSizeSp = 24, theme = ReadingTheme.SEPIA))
        assertEquals(ReaderSettings(24, ReadingTheme.SEPIA), repository.readerSettings().first())

        repository.save(ReaderSettings(textSizeSp = 14, theme = ReadingTheme.NIGHT)) // replaces, never adds a second row
        assertEquals(ReaderSettings(14, ReadingTheme.NIGHT), repository.readerSettings().first())
    }

    @Test
    fun highlightIsFlowUntilChosenAndThenRemembered() = runTest {
        assertEquals(HighlightStyle.FLOW, repository.readerSettings().first().highlight)
        repository.save(ReaderSettings(textSizeSp = 20, theme = ReadingTheme.NIGHT, highlight = HighlightStyle.SENTENCE))
        assertEquals(ReaderSettings(20, ReadingTheme.NIGHT, HighlightStyle.SENTENCE), repository.readerSettings().first())
        repository.save(ReaderSettings(textSizeSp = 20, theme = ReadingTheme.NIGHT, highlight = HighlightStyle.OFF))
        assertEquals(HighlightStyle.OFF, repository.readerSettings().first().highlight)
    }

    @Test
    fun sizeStepsStayWithinRange() {
        assertEquals(20, ReaderSettings(18).withTextSizeStep(+1).textSizeSp)
        assertEquals(28, ReaderSettings(28).withTextSizeStep(+1).textSizeSp)
        assertEquals(14, ReaderSettings(14).withTextSizeStep(-1).textSizeSp)
    }

    @Test
    fun notificationQuestionIsRememberedAndKeptWhenSettingsChange() = runTest {
        assertEquals(false, repository.askedForNotifications())
        repository.markAskedForNotifications()
        assertEquals(true, repository.askedForNotifications())
        // Changing the text size must not forget that we already asked
        repository.save(ReaderSettings(textSizeSp = 22, theme = ReadingTheme.PAPER))
        assertEquals(true, repository.askedForNotifications())
        assertEquals(ReaderSettings(22, ReadingTheme.PAPER), repository.readerSettings().first())
    }

    @Test
    fun importHelpIsShownOnceAndKeptWhenSettingsChange() = runTest {
        assertEquals(false, repository.importHelpSeen())
        repository.markImportHelpSeen()
        assertEquals(true, repository.importHelpSeen())
        repository.save(ReaderSettings(textSizeSp = 16, theme = ReadingTheme.SEPIA))
        assertEquals(true, repository.importHelpSeen())
        assertEquals(false, repository.askedForNotifications()) // the other flag is untouched
    }

    @Test
    fun preparingStartsAutomaticAndSurvivesOtherChanges() = runTest {
        assertEquals(PrepareSettings(PrepareMode.AUTOMATIC, onlyWhileCharging = false, pauseBelow20 = true), repository.preparing().first())
        assertEquals(false, repository.prepareAsked())
        val mine = PrepareSettings(PrepareMode.PICK, onlyWhileCharging = true, pauseBelow20 = false)
        repository.savePreparing(mine)
        repository.markPrepareAsked()
        repository.save(ReaderSettings(textSizeSp = 24, theme = ReadingTheme.NIGHT))
        repository.markImportHelpSeen()
        assertEquals(mine, repository.preparing().first())
        assertEquals(mine, repository.preparingNow())
        assertEquals(true, repository.prepareAsked())
        assertEquals(24, repository.readerSettings().first().textSizeSp)
    }
}
