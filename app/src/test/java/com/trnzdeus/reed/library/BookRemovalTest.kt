package com.trnzdeus.reed.library

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Remove" with Undo: nothing is deleted until the Undo time is up, and Undo within it deletes nothing at all. */
@OptIn(ExperimentalCoroutinesApi::class)
class BookRemovalTest {

    private val removed = mutableListOf<String>()

    private fun TestScope.removal() = BookRemoval(backgroundScope) { removed += it }

    @Test
    fun undoInTimeDeletesNothing() = runTest {
        val r = removal()
        r.request("b1", "Salt and Starlight")
        assertEquals(setOf("b1"), r.hidden.value)
        assertEquals("Salt and Starlight", r.pending.value?.title)
        advanceTimeBy(4_900)
        r.undo()
        advanceTimeBy(10_000)
        runCurrent()
        assertTrue("nothing deleted", removed.isEmpty())
        assertTrue("shown again", r.hidden.value.isEmpty())
        assertNull(r.pending.value)
    }

    @Test
    fun afterTheUndoTimeItIsDeletedOnce() = runTest {
        val r = removal()
        r.request("b1", "Salt and Starlight")
        advanceTimeBy(4_900)
        runCurrent()
        assertTrue("not yet", removed.isEmpty())
        advanceTimeBy(200)
        runCurrent()
        assertEquals(listOf("b1"), removed)
        assertNull("Undo has gone", r.pending.value)
        assertEquals("and the book stays hidden", setOf("b1"), r.hidden.value)
        r.undo() // too late: does nothing
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(listOf("b1"), removed)
    }

    @Test
    fun removingASecondBookRemovesTheFirstAtOnce() = runTest {
        val r = removal()
        r.request("b1", "One")
        advanceTimeBy(1_000)
        r.request("b2", "Two")
        runCurrent()
        assertEquals(listOf("b1"), removed)
        assertEquals("Two", r.pending.value?.title)
        assertEquals(setOf("b1", "b2"), r.hidden.value)
        advanceTimeBy(5_100)
        runCurrent()
        assertEquals(listOf("b1", "b2"), removed)
    }

    @Test
    fun leavingTheAppRemovesItAtOnce() = runTest {
        val r = removal()
        r.request("b1", "One")
        r.commitNow()
        runCurrent()
        assertEquals(listOf("b1"), removed)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals("only once", listOf("b1"), removed)
    }
}
