package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class ApartmentPlacementTest {

    private fun door(id: String, wall: Int, offset: Int, link: String? = null) = WallElement(
        id = id, wallIndex = wall, type = WallElementType.DOOR, offsetFromStartMm = offset,
        widthMm = 800, heightMm = 1970, linkedElementId = link
    )

    private val roomA = RoomGeometry.createRectangleRoom("A", 4000, 3000)
        .copy(id = "a", wallElements = listOf(door("door-a", 1, 1100, "door-b")))
    private val roomB = RoomGeometry.createRectangleRoom("B", 3000, 3000)
        .copy(id = "b", wallElements = listOf(door("door-b", 3, 1100, "door-a")), offsetXMm = 4400.0)
    private val apartment = Apartment(name = "Byt", rooms = listOf(roomA, roomB))

    private fun Apartment.door(id: String) = rooms.flatMap { it.wallElements }.single { it.id == id }

    @Test
    fun undoingTheDeletionPairsTheDoorAgain() {
        val freed = apartment.copy(rooms = listOf(roomA, roomB.copy(wallElements = listOf(door("door-b", 3, 1100)))))
        assertEquals(apartment, ApartmentPlacement.restoreDoorLinks(freed, roomA))
    }

    @Test
    fun scannedOutlineIsPlacedBesideOthers() {
        // A scanned outline does not start at the origin.
        val scanned = roomA.copy(id = "s", vertices = roomA.vertices.map { it.copy(xMm = it.xMm - 900.0, yMm = it.yMm + 70.0) })
        val box = RoomGeometry.boundingBox(RoomGeometry.roomWorldVertices(ApartmentPlacement.besideOthers(apartment, scanned)))
        assertEquals(7800.0, box.minX, 1e-6)
        assertEquals(0.0, box.minY, 1e-6)
    }

    @Test
    fun sharedDoorHasTheSameSizeOnBothSides() {
        val wider = roomA.copy(wallElements = listOf(door("door-a", 1, 1050, "door-b").copy(widthMm = 900, heightMm = 2100)))
        val edited = apartment.copy(rooms = listOf(wider, roomB))
        val partner = ApartmentPlacement.matchSharedDoorSizes(edited, wider).door("door-b")
        assertEquals(900, partner.widthMm)
        assertEquals(2100, partner.heightMm)
        assertEquals("Center stays", 1050, partner.offsetFromStartMm)
    }

    @Test
    fun snappedRoomFollowsTheFingerAwayWithSmallSteps() {
        val plainA = roomA.copy(wallElements = emptyList())
        val plainB = roomB.copy(wallElements = emptyList())
        for (step in listOf(5.0, 20.0, 50.0, 200.0)) {
            val drag = RoomDrag(plainB, listOf(plainA))
            var result = drag.moveBy(0.0, 0.0)
            assertTrue(result.snapped)
            repeat((3000 / step).toInt()) { result = drag.moveBy(step, 0.0) }
            assertEquals("Step $step mm", 7400.0, result.offsetXMm, 1e-6)
        }
    }

    @Test
    fun dragBackSnapsAgain() {
        val drag = RoomDrag(roomB, listOf(roomA))
        repeat(20) { drag.moveBy(50.0, 0.0) }
        var result = drag.moveBy(0.0, 0.0)
        assertEquals(5400.0, result.offsetXMm, 1e-6)
        repeat(18) { result = drag.moveBy(-50.0, 0.0) }
        assertEquals(4400.0, result.offsetXMm, 1e-6)
        assertEquals("door-a", result.doorMatch?.targetElementId)
    }

    @Test
    fun turnedRoomKeepsItsCenter() {
        val box = { room: Room -> RoomGeometry.boundingBox(RoomGeometry.roomWorldVertices(room)) }
        val turned = ApartmentPlacement.turnInPlace(roomA.copy(offsetXMm = 700.0), 90.0)
        assertEquals(box(roomA.copy(offsetXMm = 700.0)).centerX, box(turned).centerX, 1e-6)
        assertEquals(box(roomA).centerY, box(turned).centerY, 1e-6)
        assertEquals(3000.0, box(turned).width, 1e-6)
    }

    @Test
    fun smallTurnsAreIgnoredAndRightAnglesAttract() {
        val turn = RoomTurn(roomA)
        assertEquals(roomA, turn.turnBy(5.0))
        assertEquals(30.0, turn.turnBy(25.0).rotationDeg, 1e-9)
        assertEquals(90.0, turn.turnBy(56.0).rotationDeg, 1e-9)
        assertEquals(0.0, turn.turnBy(-86.0).rotationDeg, 1e-9)
    }

    @Test
    fun draggedRoomStopsAtTheWallOfItsNeighbour() {
        val fixed = RoomGeometry.createRectangleRoom("A", 4000, 3000)
        val moving = RoomGeometry.createRectangleRoom("B", 3000, 3000).copy(offsetXMm = 6000.0)
        val wall = fixed.thicknessForWall(1).toDouble()
        val drag = RoomDrag(moving, listOf(fixed))
        fun at(x: Double) = moving.copy(offsetXMm = x)

        assertFalse("shared wall", drag.isBlocked(at(4000.0 + wall)))
        assertTrue("inside the wall", drag.isBlocked(at(4000.0 + wall / 2)))
        assertTrue("inside the room", drag.isBlocked(at(2000.0)))
        assertFalse("other side", drag.isBlocked(at(-3000.0 - wall)))
    }

    @Test
    fun roomsPlacedTooCloseInAnOldProjectCanBePulledApart() {
        val fixed = RoomGeometry.createRectangleRoom("A", 4000, 3000)
        val moving = RoomGeometry.createRectangleRoom("B", 3000, 3000).copy(offsetXMm = 4050.0)
        val drag = RoomDrag(moving, listOf(fixed))

        assertFalse(drag.isBlocked(moving.copy(offsetXMm = 4100.0)))
        assertTrue(drag.isBlocked(moving.copy(offsetXMm = 2000.0)))
    }

    private fun unlinked() = apartment.copy(
        rooms = listOf(
            roomA.copy(wallElements = listOf(door("door-a", 1, 1100))),
            roomB.copy(wallElements = listOf(door("door-b", 3, 1100), door("other", 1, 500)))
        )
    )

    @Test
    fun oppositeDoorsMakeAPair() {
        val pair = ApartmentPlacement.doorPairs(unlinked()).single()
        assertEquals(listOf("door-a", "door-b"), listOf(pair.first.door.id, pair.second.door.id))
        assertFalse(pair.linked)
        assertTrue(ApartmentPlacement.doorPairs(apartment).single().linked)
    }

    @Test
    fun doorsOfSeparatedRoomsMakeNoPair() {
        val apart = unlinked().let { it.copy(rooms = listOf(it.rooms[0], it.rooms[1].copy(offsetXMm = 9000.0))) }
        assertTrue(ApartmentPlacement.doorPairs(apart).isEmpty())
    }

    @Test
    fun nextNameIsNotUsedYet() {
        val name = { n: Int -> "Room $n" }
        assertEquals("Room 1", ApartmentPlacement.nextFreeName(emptyList(), name = name))
        assertEquals("Room 4", ApartmentPlacement.nextFreeName(listOf("Room 1", "Room 3"), name = name))
    }

    @Test
    fun oneThicknessForAllWalls() {
        val thin = roomA.withWallThickness(150)
        assertEquals(listOf(150, 150, 150, 150), thin.vertices.indices.map(thin::thicknessForWall))
        assertTrue(thin.withWallThickness(Room.DEFAULT_WALL_THICKNESS_MM).wallThicknessMm.isEmpty())
    }
}
