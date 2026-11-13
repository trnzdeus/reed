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

/**
 * The earphone profiles: one Timing offset per output, kept within ±400 ms in 10 ms steps; an output never set has no
 * profile (0); removing one makes it start from 0 again; the speaker and wired can't be removed.
 */
@RunWith(AndroidJUnit4::class)
class TimingStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var store: TimingStore
    private var clock = 1_000L

    @Before
    fun setUp() {
        db = ReedDatabase.createInMemory(context)
        store = TimingStore(db.outputProfileDao()) { clock }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun all() = store.profiles().first().associateBy { it.key }

    @Test
    fun eachOutputKeepsItsOwnOffsetAndName() = runTest {
        assertEquals(emptyMap<String, OutputProfile>(), all())
        store.save("bt:AA", "Galaxy Buds3", 200)
        store.save("speaker", "Phone speaker", -30)
        store.save("bt:AA", null, 180) // changed again: replaces the value, keeps the name
        assertEquals(OutputProfile("bt:AA", "Galaxy Buds3", 180, 0), all()["bt:AA"])
        assertEquals(-30, all()["speaker"]!!.offsetMs)
    }

    @Test
    fun valuesStayInRangeAndOnTenMillisecondSteps() = runTest {
        store.save("wired", "Wired", 1234)
        store.save("speaker", "Phone speaker", -987)
        store.save("bluetooth", "Bluetooth", 44)
        assertEquals(mapOf("wired" to 400, "speaker" to -400, "bluetooth" to 40), all().mapValues { it.value.offsetMs })
    }

    @Test
    fun usingAProfileRemembersWhenWithoutChangingItsValue() = runTest {
        store.markUsed("bt:BB", "Sim Buds B") // new: created at 0
        assertEquals(OutputProfile("bt:BB", "Sim Buds B", 0, 1_000), all()["bt:BB"])
        store.save("bt:BB", "Sim Buds B", 120)
        clock = 5_000
        store.markUsed("bt:BB", "Sim Buds B")
        assertEquals(OutputProfile("bt:BB", "Sim Buds B", 120, 5_000), all()["bt:BB"])
    }

    @Test
    fun removingAProfileStartsItFromZeroButNotTheSpeakerOrWired() = runTest {
        store.save("bt:BB", "Sim Buds B", 120)
        store.save("speaker", "Phone speaker", 30)
        store.save("wired", "Wired", 20)
        store.remove("bt:BB")
        store.remove("speaker")
        store.remove("wired")
        assertEquals(setOf("speaker", "wired"), all().keys)
        store.markUsed("bt:BB", "Sim Buds B")
        assertEquals(0, all()["bt:BB"]!!.offsetMs)
    }
}
