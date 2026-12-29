package cz.fotometr.app.domain.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LabelLayoutTest {

    @Test
    fun freeLabelsStayWhereTheyAre() {
        val labels = listOf(LabelBox(0f, 0f, 80f, 26f), LabelBox(200f, 0f, 80f, 26f))
        assertEquals(labels, LabelLayout.arrange(labels))
    }

    @Test
    fun overlappingLabelsAreMovedApart() {
        val labels = List(6) { LabelBox(it * 10f, it * 5f, 90f, 26f, outX = if (it % 2 == 0) 1f else 0f, outY = if (it % 2 == 0) 0f else -1f) }
        val occupied = listOf(LabelBox(0f, 60f, 120f, 40f))
        val placed = LabelLayout.arrange(labels, occupied, gap = 4f)

        assertEquals("The first label has priority", labels[0], placed[0])
        for (i in placed.indices) {
            for (j in i + 1 until placed.size) assertFalse("$i and $j overlap", placed[i].overlaps(placed[j]))
            assertFalse("$i covers the room name", placed[i].overlaps(occupied[0]))
        }
    }
}
