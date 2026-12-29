package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.RoomPhoto
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomGeometrySurveyTest {

    private fun element(type: WallElementType, wallIndex: Int, offset: Int, width: Int, height: Int, elevation: Int = 0) =
        WallElement(
            wallIndex = wallIndex, type = type, offsetFromStartMm = offset,
            widthMm = width, heightMm = height, elevationMm = elevation
        )

    @Test
    fun wallAreaSubtractsDoorsAndWindowsOnly() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000, ceilingHeightMm = 2500).copy(
            wallElements = listOf(
                element(WallElementType.DOOR, 0, 500, 800, 2000),
                element(WallElementType.WINDOW, 1, 500, 1500, 1200, elevation = 900),
                element(WallElementType.RADIATOR, 2, 500, 1000, 600)
            )
        )
        // 14 m x 2.5 m = 35 m2, minus 1.6 m2 door, minus 1.8 m2 window
        assertEquals(35.0 - 1.6 - 1.8, RoomGeometry.wallAreaSqM(room), 1e-9)
    }

    @Test
    fun wallAreaClipsOpeningsToCeiling() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000, ceilingHeightMm = 2000).copy(
            wallElements = listOf(element(WallElementType.WINDOW, 0, 500, 1000, 1500, elevation = 1000))
        )
        // Only 1.0 m of the window is below the 2.0 m ceiling.
        assertEquals(14.0 * 2.0 - 1.0, RoomGeometry.wallAreaSqM(room), 1e-9)
    }

    @Test
    fun apartmentSummaryAddsUpRooms() {
        val a = RoomGeometry.createRectangleRoom("A", 4000, 3000, ceilingHeightMm = 2500)
        val b = RoomGeometry.createRectangleRoom("B", 2000, 2000, ceilingHeightMm = 2500)
        val summary = RoomGeometry.apartmentSummary(Apartment(name = "Byt", rooms = listOf(a, b)))
        assertEquals(2, summary.roomCount)
        assertEquals(16.0, summary.floorAreaSqM, 1e-9)
        assertEquals(22000.0, summary.perimeterMm, 1e-9)
        assertEquals(55.0, summary.wallAreaSqM, 1e-9)

        val empty = RoomGeometry.apartmentSummary(Apartment(name = "Nic"))
        assertEquals(0, empty.roomCount)
        assertEquals(0.0, empty.floorAreaSqM, 0.0)
    }

    @Test
    fun diagonalsOnlyForFourCornerRooms() {
        val rect = RoomGeometry.createRectangleRoom("A", 4000, 3000)
        val (d1, d2) = RoomGeometry.diagonalsMm(rect)!!
        assertEquals(5000.0, d1, 1e-9)
        assertEquals(5000.0, d2, 1e-9)

        val skewed = rect.copy(vertices = rect.vertices.toMutableList().also { it[2] = Point2D(4300.0, 3000.0) })
        val (s1, s2) = RoomGeometry.diagonalsMm(skewed)!!
        assertTrue(s1 > s2 + 100)

        assertNull(RoomGeometry.diagonalsMm(RoomGeometry.createLShapeRoom("L", 5000, 4000, 2000, 1500)))
    }

    @Test
    fun calibrationScalesWholePlanToTheMeasuredWall() {
        val scanned = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(
            wallElements = listOf(element(WallElementType.DOOR, 0, 1000, 800, 2000)),
            interiorElements = listOf(InteriorElement(center = Point2D(2000.0, 1500.0)))
        )
        // Tape says the 4000 mm wall is really 4100 mm: +2.5 % everywhere.
        val fixed = RoomGeometry.calibrateRoomToWall(scanned, 0, 4100.0)!!

        assertEquals(4100.0, RoomGeometry.wallLengthMm(fixed, 0), 1e-6)
        assertEquals(3075.0, RoomGeometry.wallLengthMm(fixed, 1), 1e-6)
        assertEquals(1025, fixed.wallElements.single().offsetFromStartMm)
        assertEquals(820, fixed.wallElements.single().widthMm)
        assertEquals(2000, fixed.wallElements.single().heightMm)
        assertEquals(2050.0, fixed.interiorElements.single().center.xMm, 1e-6)
        assertEquals(1537.5, fixed.interiorElements.single().center.yMm, 1e-6)
        assertEquals(scanned.ceilingHeightMm, fixed.ceilingHeightMm)
    }

    @Test
    fun calibrationRejectsImplausibleOrInvalidInput() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000)
        assertNull(RoomGeometry.calibrateRoomToWall(room, 0, 3000.0)) // -25 %: wrong wall
        assertNull(RoomGeometry.calibrateRoomToWall(room, 0, 0.0))
        assertNull(RoomGeometry.calibrateRoomToWall(room, 9, 4000.0))
        assertSame(room, RoomGeometry.calibrateRoomToWall(room, 0, 4000.0))
    }

    @Test
    fun duplicateRoomIsIndependentOfTheOriginal() {
        val original = RoomGeometry.createRectangleRoom("Pokoj", 4000, 3000).copy(
            wallElements = listOf(
                element(WallElementType.DOOR, 0, 1000, 800, 2000).copy(id = "d", linkedElementId = "other")
            ),
            interiorElements = listOf(InteriorElement(id = "p", center = Point2D(1000.0, 1000.0))),
            note = "okno netěsní",
            photos = listOf(RoomPhoto("photo.jpg"))
        )
        val copy = RoomGeometry.duplicateRoom(original, "Pokoj 2")

        assertEquals("Pokoj 2", copy.name)
        assertNotEquals(original.id, copy.id)
        assertNotEquals("d", copy.wallElements.single().id)
        assertNull(copy.wallElements.single().linkedElementId)
        assertNotEquals("p", copy.interiorElements.single().id)
        assertEquals(emptyList<RoomPhoto>(), copy.photos)
        assertEquals(original.vertices, copy.vertices)
        assertEquals(original.note, copy.note)
        assertEquals(original.wallElements.single().widthMm, copy.wallElements.single().widthMm)
    }

    @Test
    fun photosStayWithTheirWall() {
        val photos = listOf(RoomPhoto("room"), RoomPhoto("w0", 0), RoomPhoto("w1", 1), RoomPhoto("w2", 2), RoomPhoto("w3", 3))
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(photos = photos)

        val split = RoomGeometry.splitWall(room, 1)
        assertEquals(listOf(null, 0, 1, 3, 4), split.photos.map { it.wallIndex })
        assertEquals("The added corner is taken out again", photos, RoomGeometry.removeVertex(split, 2).photos)

        val triangle = RoomGeometry.removeVertex(room, 0)
        assertEquals(3, triangle.vertices.size)
        assertEquals(listOf(null, 2, 0, 1, 2), triangle.photos.map { it.wallIndex })
    }

    @Test
    fun onlyPhotoOfOlderVersionsIsKept() {
        val old = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(photoFileName = "old.jpg")
        fun repaired(room: Room) = RoomGeometry.repairStoredApartment(Apartment(name = "Byt", rooms = listOf(room))).rooms.single()

        assertEquals(listOf(RoomPhoto("old.jpg")), repaired(old).photos)
        assertNull(repaired(old).photoFileName)
        assertEquals(repaired(old), repaired(repaired(old)))
        val both = old.copy(photos = listOf(RoomPhoto("old.jpg", 1), RoomPhoto("new.jpg")))
        assertEquals(both.photos, repaired(both).photos)
    }
}
