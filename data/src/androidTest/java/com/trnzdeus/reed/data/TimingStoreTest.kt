package com.trnzdeus.reed.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.db.ReedDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The Timing offsets: one per kind of output, kept within ±400 ms in 10 ms steps; a kind never set is simply absent (0). */
@RunWith(AndroidJUnit4::class)
class TimingStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var store: TimingStore

    @Before
    fun setUp() {
        db = ReedDatabase.createInMemory(context)
        store = TimingStore(db.outputOffsetDao())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun eachKindOfOutputKeepsItsOwnOffset() = runTest {
        assertEquals(emptyMap<String, Int>(), store.offsets().first())
        store.save("bluetooth", 200)
        store.save("speaker", -30)
        store.save("bluetooth", 180) // changed again: replaces
        assertEquals(mapOf("bluetooth" to 180, "speaker" to -30), store.offsets().first())
    }

    @Test
    fun valuesStayInRangeAndOnTenMillisecondSteps() = runTest {
        store.save("wired", 1234)
        store.save("speaker", -987)
        store.save("bluetooth", 44)
        assertEquals(mapOf("wired" to 400, "speaker" to -400, "bluetooth" to 40), store.offsets().first())
    }
}
