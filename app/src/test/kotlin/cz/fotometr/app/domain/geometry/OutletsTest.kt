package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutletsTest {

    private fun socket(center: Int, height: Int = 300, count: Int = 1, type: WallElementType = WallElementType.SOCKET) =
        Outlets.place(type, 0, center, height, count, wallLengthMm = 4000, ceilingHeightMm = 2600)

    private fun element(type: WallElementType, offset: Int, width: Int, elevation: Int, height: Int) =
        WallElement(wallIndex = 0, type = type, offsetFromStartMm = offset, widthMm = width, heightMm = height, elevationMm = elevation)

    @Test
    fun placedOutletKeepsTheAimedCentre() {
        val triple = socket(center = 1500, height = 1100, count = 3)
        assertEquals(1500, triple.centerOffsetMm)
        assertEquals(1100, triple.centerHeightMm)
        assertEquals(220, triple.widthMm)
        assertEquals(3, triple.count)
    }

    @Test
    fun outletNextToACornerStaysOnTheWall() {
        assertEquals(0, socket(center = 10).offsetFromStartMm)
        val last = socket(center = 3995, height = 5, count = 2)
        assertEquals(4000, last.offsetFromStartMm + last.widthMm)
        assertEquals(0, last.elevationMm)
    }

    @Test
    fun aimedHeightSnapsToHeightsUsedForTheSameKind() {
        val used = listOf(socket(500, height = 320), socket(900, height = 1050, type = WallElementType.SWITCH))
        assertEquals(320, Outlets.snapHeightMm(WallElementType.SOCKET, 347, used))
        assertEquals(370, Outlets.snapHeightMm(WallElementType.SOCKET, 366, used))
        assertEquals(1070, Outlets.snapHeightMm(WallElementType.SOCKET, 1072, used))
    }

    @Test
    fun usedHeightsAreOfferedFirst() {
        assertEquals(listOf(420, 300, 1100), Outlets.heightsMm(WallElementType.SOCKET, listOf(socket(500, height = 420))))
    }

    @Test
    fun closeSymbolsGoBehindEachOther() {
        val a = socket(1000)
        val b = socket(1040, height = 1100)
        val c = socket(2000)
        assertEquals(mapOf(a.id to 0, b.id to 1, c.id to 0), Outlets.symbolRows(listOf(c, a, b), spacingMm = 150.0))
    }

    @Test
    fun outletFitsAboveARadiatorAndUnderAWindowButNotIntoADoor() {
        val existing = listOf(
            element(WallElementType.WINDOW, 1000, 1200, 900, 1400),
            element(WallElementType.RADIATOR, 1000, 1200, 100, 600),
            element(WallElementType.DOOR, 3000, 800, 0, 1970),
            socket(400)
        )
        assertFalse(RoomGeometry.hasWallElementOverlap(existing, socket(1500, height = 300)))
        assertTrue(RoomGeometry.hasWallElementOverlap(existing, socket(1500, height = 1200)))
        assertTrue(RoomGeometry.hasWallElementOverlap(existing, socket(3300, height = 300)))
        assertFalse(RoomGeometry.hasWallElementOverlap(existing, socket(400, height = 1100)))
        assertTrue(RoomGeometry.hasWallElementOverlap(existing, socket(430, height = 330)))
    }

    @Test
    fun scalingARoomMovesOutletsButKeepsTheirSize() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(wallElements = listOf(socket(2000, count = 2)))
        val scaled = RoomGeometry.scaleRoom(room, 1.1).wallElements.single()
        assertEquals(2200, scaled.centerOffsetMm)
        assertEquals(150, scaled.widthMm)
    }

    @Test
    fun everyOutletHasASignInsideItsCircle() {
        for (type in Outlets.TYPES) {
            val glyph = OutletGlyph.of(type)
            for (line in glyph.lines) for (i in line.indices step 2) assertTrue(type.name, line[i] * line[i] + line[i + 1] * line[i + 1] < 1f)
        }
    }
}
