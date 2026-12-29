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

    @Test
    fun freeWidthIsMeasuredOnlyWhereTheLabelIs() {
        // L-shape: 100 wide at the top, 40 wide below y = 50
        val xs = floatArrayOf(0f, 100f, 100f, 40f, 40f, 0f)
        val ys = floatArrayOf(0f, 0f, 50f, 50f, 100f, 100f)
        assertEquals(30f, LabelLayout.freeHalfWidth(xs, ys, 6, 30f, 20f, 40f), 0.01f)
        assertEquals("The notch is in the way", 10f, LabelLayout.freeHalfWidth(xs, ys, 6, 30f, 60f, 80f), 0.01f)
        assertEquals("Crossed by a wall", 0f, LabelLayout.freeHalfWidth(xs, ys, 6, 30f, 90f, 110f), 0.01f)
    }

    @Test
    fun freeWidthFollowsASlantedWall() {
        val xs = floatArrayOf(0f, 100f, 0f)
        val ys = floatArrayOf(0f, 100f, 100f)
        assertEquals(20f, LabelLayout.freeHalfWidth(xs, ys, 3, 20f, 60f, 80f), 0.01f)
        assertEquals(10f, LabelLayout.freeHalfWidth(xs, ys, 3, 50f, 60f, 80f), 0.01f)
    }
}
