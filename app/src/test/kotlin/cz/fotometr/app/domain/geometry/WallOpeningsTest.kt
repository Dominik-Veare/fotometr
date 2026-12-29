package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WallOpeningsTest {

    private fun element(type: WallElementType, offset: Int, width: Int) =
        WallElement(wallIndex = 0, type = type, offsetFromStartMm = offset, widthMm = width, heightMm = 1400)

    private val room = RoomGeometry.createRectangleRoom("Pokoj", 4000, 3000).copy(
        wallElements = listOf(
            element(WallElementType.WINDOW, 2000, 1200),
            element(WallElementType.DOOR, 300, 800),
            element(WallElementType.RADIATOR, 2100, 1000)
        )
    )

    @Test
    fun openingDimensionsAddUpToTheWall() {
        val chain = WallOpenings.dimensionChain(room, 0)
        assertEquals(listOf(300.0, 800.0, 900.0, 1200.0, 800.0), chain.map { it.lengthMm })
        assertEquals(4000.0, chain.sumOf { it.lengthMm }, 1e-9)
        assertTrue(WallOpenings.dimensionChain(room, 1).isEmpty())
    }

    @Test
    fun radiatorFitsUnderAWindowButNotBehindADoor() {
        fun overlaps(type: WallElementType, offset: Int) =
            RoomGeometry.hasWallElementOverlap(room.wallElements.dropLast(1), 0, offset, 1000, type = type)
        assertFalse(overlaps(WallElementType.RADIATOR, 2100))
        assertTrue(overlaps(WallElementType.RADIATOR, 500))
        assertTrue(overlaps(WallElementType.NICHE, 2100))
        assertSame("Nothing is pushed away", room, RoomGeometry.fitWallElementsToWalls(room))
    }
}
