package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApartmentEditingTest {

    private fun door(id: String, wall: Int, offset: Int, link: String? = null) = WallElement(
        id = id, wallIndex = wall, type = WallElementType.DOOR, offsetFromStartMm = offset,
        widthMm = 800, heightMm = 1970, linkedElementId = link
    )

    private val roomA = RoomGeometry.createRectangleRoom("A", 4000, 3000)
        .copy(id = "a", wallElements = listOf(door("door-a", 1, 1100, "door-b")))
    private val roomB = RoomGeometry.createRectangleRoom("B", 3000, 3000)
        .copy(id = "b", wallElements = listOf(door("door-b", 3, 1100, "door-a")), offsetXMm = 4150.0)
    private val apartment = Apartment(name = "Byt", rooms = listOf(roomA, roomB))

    private fun Apartment.door(id: String) = rooms.flatMap { it.wallElements }.single { it.id == id }

    @Test
    fun deletingOneSideOfSharedDoorFreesTheOther() {
        val edited = ApartmentEditing.upsertRoom(apartment, roomA.copy(wallElements = emptyList()))
        assertNull(edited.door("door-b").linkedElementId)
        assertNull(ApartmentEditing.removeRoom(apartment, "a").door("door-b").linkedElementId)
    }

    @Test
    fun undoingTheDeletionPairsTheDoorAgain() {
        val deleted = ApartmentEditing.upsertRoom(apartment, roomA.copy(wallElements = emptyList()))
        assertEquals(apartment, ApartmentEditing.upsertRoom(deleted, roomA))
    }

    @Test
    fun newRoomGetsFreeNameAndPlaceBesideOthers() {
        val named = apartment.copy(rooms = listOf(roomA.copy(name = "Místnost 3"), roomB))
        assertEquals("Místnost 4", ApartmentEditing.nextRoomName(named))

        // A scanned outline does not start at the origin.
        val scanned = roomA.copy(id = "s", vertices = roomA.vertices.map { it.copy(xMm = it.xMm - 900.0, yMm = it.yMm + 70.0) })
        val box = RoomGeometry.boundingBox(RoomGeometry.roomWorldVertices(ApartmentEditing.besideOthers(apartment, scanned)))
        assertEquals(7300.0, box.minX, 1e-6)
        assertEquals(0.0, box.minY, 1e-6)
    }

    @Test
    fun sharedDoorHasTheSameSizeOnBothSides() {
        val wider = roomA.copy(wallElements = listOf(door("door-a", 1, 1050, "door-b").copy(widthMm = 900, heightMm = 2100)))
        val partner = ApartmentEditing.upsertRoom(apartment, wider).door("door-b")
        assertEquals(900, partner.widthMm)
        assertEquals(2100, partner.heightMm)
        assertEquals("Center stays", 1050, partner.offsetFromStartMm)
    }

    @Test
    fun movingRoomsApartEndsSharedDoor() {
        val near = ApartmentEditing.placeRoom(apartment, "b", 4200.0, 100.0, 0.0)
        assertEquals("door-a", near.door("door-b").linkedElementId)

        val far = ApartmentEditing.placeRoom(apartment, "b", 6000.0, 0.0, 0.0)
        assertNull(far.door("door-a").linkedElementId)
        assertNull(far.door("door-b").linkedElementId)
    }

    @Test
    fun doorsPairedByHandStayPairedWhenRoomsWereNeverTogether() {
        val apart = apartment.copy(rooms = listOf(roomA, roomB.copy(offsetXMm = 9000.0)))
        val moved = ApartmentEditing.placeRoom(apart, "b", 9500.0, 0.0, 0.0)
        assertEquals("door-b", moved.door("door-a").linkedElementId)
    }

    @Test
    fun linkingReleasesFormerPartners() {
        val third = RoomGeometry.createRectangleRoom("C", 2000, 2000).copy(id = "c", wallElements = listOf(door("door-c", 0, 500)))
        val linked = ApartmentEditing.linkDoors(apartment.copy(rooms = apartment.rooms + third), "door-c", "door-a")
        assertEquals("door-c", linked.door("door-a").linkedElementId)
        assertEquals("door-a", linked.door("door-c").linkedElementId)
        assertNull(linked.door("door-b").linkedElementId)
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
            assertEquals("Step $step mm", 7150.0, result.offsetXMm, 1e-6)
        }
    }

    @Test
    fun dragBackSnapsAgain() {
        val drag = RoomDrag(roomB, listOf(roomA))
        repeat(20) { drag.moveBy(50.0, 0.0) }
        var result = drag.moveBy(0.0, 0.0)
        assertEquals(5150.0, result.offsetXMm, 1e-6)
        repeat(18) { result = drag.moveBy(-50.0, 0.0) }
        assertEquals(4150.0, result.offsetXMm, 1e-6)
        assertEquals("door-a", result.doorMatch?.targetElementId)
    }

    @Test
    fun turnedRoomKeepsItsCenter() {
        val box = { room: cz.fotometr.app.domain.model.Room -> RoomGeometry.boundingBox(RoomGeometry.roomWorldVertices(room)) }
        val turned = ApartmentEditing.turnInPlace(roomA.copy(offsetXMm = 700.0), 90.0)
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
}
