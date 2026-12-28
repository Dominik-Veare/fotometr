package cz.fotometr.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoHistoryTest {

    @Test
    fun returnsStatesFromNewestAndSkipsUnchanged() {
        val history = UndoHistory<String>()
        history.record("a")
        history.record("b")
        history.record("b")
        history.record("c")

        assertEquals("b", history.undo("c"))
        assertEquals("a", history.undo("b"))
        assertFalse(history.canUndo("a"))
        assertNull(history.undo("a"))
    }

    @Test
    fun keepsOnlyTheLatestStates() {
        val history = UndoHistory<Int>(limit = 2)
        (1..5).forEach(history::record)
        assertEquals(5, history.undo(6))
        assertEquals(4, history.undo(5))
        assertFalse(history.canUndo(4))
        assertTrue(UndoHistory<Int>().apply { record(1) }.canUndo(2))
    }
}
