package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class RoomGeometryEditTest {

    private fun door(id: String, wallIndex: Int, offsetMm: Int, swing: DoorSwing = DoorSwing.INWARD_LEFT) =
        WallElement(
            id = id,
            wallIndex = wallIndex,
            type = WallElementType.DOOR,
            offsetFromStartMm = offsetMm,
            widthMm = 800,
            heightMm = 2000,
            doorSwing = swing
        )

    @Test
    fun lengtheningLShapeArmPastNotchMovesTheOtherEndInstead() {
        // (0,0) (3000,0) (3000,1500) (5000,1500) (5000,4000) (0,4000)
        val room = RoomGeometry.createLShapeRoom("L", 5000, 4000, cutWidthMm = 2000, cutHeightMm = 1500)

        // Growing the 3000 mm top wall to 6000 mm to the right would push the notch wall past
        // the outer wall (crossed polygon). The room must grow to the left instead.
        val updated = RoomGeometry.updateWallLength(room, 0, 6000.0)

        assertEquals(6000.0, RoomGeometry.wallLengthMm(updated, 0), 1e-6)
        assertEquals(Point2D(-3000.0, 0.0), updated.vertices[0])
        assertEquals(Point2D(3000.0, 0.0), updated.vertices[1])
        assertEquals(Point2D(-3000.0, 4000.0), updated.vertices[5])
        // Notch is untouched and the area grew by exactly 3000 x 4000 mm.
        assertEquals(2000.0, RoomGeometry.wallLengthMm(updated, 2), 1e-6)
        assertEquals(
            RoomGeometry.polygonAreaSqM(room.vertices) + 12.0,
            RoomGeometry.polygonAreaSqM(updated.vertices),
            1e-6
        )
    }

    @Test
    fun wallLengthThatWouldCrossThePolygonIsRefused() {
        // U-shape: the bottom of the slot (wall 2) cannot grow in either direction without
        // flipping one of the 1000 mm top walls.
        val room = Room(
            name = "U",
            vertices = listOf(
                Point2D(0.0, 0.0), Point2D(1000.0, 0.0), Point2D(1000.0, 2000.0), Point2D(2000.0, 2000.0),
                Point2D(2000.0, 0.0), Point2D(3000.0, 0.0), Point2D(3000.0, 3000.0), Point2D(0.0, 3000.0)
            )
        )

        assertSame(room, RoomGeometry.updateWallLength(room, 2, 2500.0))

        // A change that still fits is applied.
        val ok = RoomGeometry.updateWallLength(room, 2, 1500.0)
        assertEquals(1500.0, RoomGeometry.wallLengthMm(ok, 2), 1e-6)
        assertEquals(500.0, RoomGeometry.wallLengthMm(ok, 4), 1e-6)
    }

    @Test
    fun unchangedWallLengthReturnsSameRoom() {
        val room = RoomGeometry.createRectangleRoom("A", 4000, 3000)
        assertSame(room, RoomGeometry.updateWallLength(room, 0, 4000.0))
    }

    @Test
    fun cornerLengthSnapMeasuresTheWallThatWasAxisAligned() {
        val verts = RoomGeometry.createRectangleRoom("A", 4000, 3000).vertices
        // Corner 1 dragged up; X aligns with the NEXT corner (4000,3000), so the wall being
        // measured is corner1 -> next and its length is 4030, which snaps to the 4000 wall.
        val snap = RoomGeometry.snapDraggedVertex(verts, 1, Point2D(4020.0, -1030.0))

        assertTrue(snap.snappedRightAngle)
        assertEquals(4000.0, snap.matchedWallLengthMm!!, 1e-6)
        assertEquals(4000.0, snap.point.xMm, 1e-6)
        assertEquals(-1000.0, snap.point.yMm, 1e-6)
        assertEquals(4000.0, RoomGeometry.distanceMm(snap.point, verts[2]), 1e-6)
    }

    @Test
    fun doorSnapWorksForRotatedRoomWithDoorOnFarWall() {
        // Room A at origin, door on its left wall (wall 3 runs (0,3000)->(0,0)), centre (0,1500).
        val roomA = RoomGeometry.createRectangleRoom("A", 4000, 3000)
            .copy(id = "a", wallElements = listOf(door("door-a", 3, 1100)))
        // Room B: door on its RIGHT wall, 3 m away from the room's local origin, centre (3000,1500).
        val doorCentre = Point2D(3000.0, 1500.0)
        val rad = Math.toRadians(15.0)
        val rotX = doorCentre.xMm * cos(rad) - doorCentre.yMm * sin(rad)
        val rotY = doorCentre.xMm * sin(rad) + doorCentre.yMm * cos(rad)
        // B is rotated 15 degrees and its door sits 450 mm left of / 60 mm below door A.
        val roomB = RoomGeometry.createRectangleRoom("B", 3000, 3000).copy(
            id = "b",
            wallElements = listOf(door("door-b", 1, 1100)),
            offsetXMm = -450.0 - rotX,
            offsetYMm = 1560.0 - rotY,
            rotationDeg = 15.0
        )

        val snap = RoomGeometry.snapRoomToApartment(roomB, listOf(roomA))

        assertTrue(snap.snapped)
        val match = snap.doorMatch
        assertNotNull(match)
        assertEquals("door-b", match!!.movingElementId)
        assertEquals("door-a", match.targetElementId)
        assertEquals(1.0, cos(Math.toRadians(snap.rotationDeg!!)), 1e-9)
        // Walls parallel, 400 mm partition between them, door centres dead-on.
        assertEquals(-3400.0, snap.offsetXMm, 1e-4)
        assertEquals(0.0, snap.offsetYMm, 1e-4)
    }

    @Test
    fun elementExtentPointsCoverDoorSwingsAndNiches() {
        val base = RoomGeometry.createRectangleRoom("A", 4000, 3000)

        val outward = base.copy(wallElements = listOf(door("d", 0, 1000, DoorSwing.OUTWARD_LEFT)))
        // Top wall, outward = -Y; reach = 800 leaf + 400 wall thickness.
        assertEquals(
            listOf(Point2D(1000.0, -1200.0), Point2D(1800.0, -1200.0)),
            RoomGeometry.elementExtentPoints(outward.vertices, outward)
        )

        val inward = base.copy(wallElements = listOf(door("d", 0, 1000, DoorSwing.INWARD_RIGHT)))
        assertEquals(
            listOf(Point2D(1000.0, 800.0), Point2D(1800.0, 800.0)),
            RoomGeometry.elementExtentPoints(inward.vertices, inward)
        )

        val sliding = base.copy(wallElements = listOf(door("d", 0, 1000, DoorSwing.SLIDING)))
        assertTrue(RoomGeometry.elementExtentPoints(sliding.vertices, sliding).isEmpty())

        val niche = base.copy(
            wallElements = listOf(
                WallElement(
                    id = "n", wallIndex = 1, type = WallElementType.NICHE,
                    offsetFromStartMm = 500, widthMm = 600, heightMm = 2000, depthMm = 200
                )
            )
        )
        assertEquals(
            listOf(Point2D(4200.0, 500.0), Point2D(4200.0, 1100.0)),
            RoomGeometry.elementExtentPoints(niche.vertices, niche)
        )
    }

    private fun linkedPair(offsetXMm: Double, offsetYMm: Double = 0.0, rotationDeg: Double = 0.0): Apartment {
        // A: door on the right wall, centre (4000,1500). B: door on the left wall, centre local (0,1500).
        val roomA = RoomGeometry.createRectangleRoom("A", 4000, 3000).copy(
            id = "a",
            wallElements = listOf(door("door-a", 1, 1100).copy(linkedElementId = "door-b"))
        )
        val roomB = RoomGeometry.createRectangleRoom("B", 3000, 3000).copy(
            id = "b",
            wallElements = listOf(door("door-b", 3, 1100).copy(linkedElementId = "door-a")),
            offsetXMm = offsetXMm,
            offsetYMm = offsetYMm,
            rotationDeg = rotationDeg
        )
        return Apartment(name = "Byt", rooms = listOf(roomA, roomB))
    }

    private fun links(apartment: Apartment) =
        apartment.rooms.flatMap { it.wallElements }.map { it.linkedElementId }

    @Test
    fun sharedDoorLinkSurvivesWhileDoorsFaceEachOther() {
        val snapped = linkedPair(offsetXMm = 4400.0)
        assertSame(snapped, RoomGeometry.clearSeparatedDoorLinks(snapped))
        // Small measuring inaccuracy is tolerated.
        val slightlyOff = linkedPair(offsetXMm = 4500.0, offsetYMm = 150.0)
        assertSame(slightlyOff, RoomGeometry.clearSeparatedDoorLinks(slightlyOff))
    }

    @Test
    fun draggingRoomAwayUnlinksBothDoors() {
        val pulledApart = RoomGeometry.clearSeparatedDoorLinks(linkedPair(offsetXMm = 6000.0))
        assertEquals(listOf<String?>(null, null), links(pulledApart))

        val slidAlongWall = RoomGeometry.clearSeparatedDoorLinks(linkedPair(offsetXMm = 4400.0, offsetYMm = 900.0))
        assertEquals(listOf<String?>(null, null), links(slidAlongWall))

        val rotated = RoomGeometry.clearSeparatedDoorLinks(
            linkedPair(offsetXMm = 4400.0, offsetYMm = 3000.0, rotationDeg = 270.0)
        )
        assertEquals(listOf<String?>(null, null), links(rotated))
    }

    @Test
    fun movingDoorAlongItsWallUnlinksIt() {
        val apt = linkedPair(offsetXMm = 4400.0)
        val moved = apt.copy(
            rooms = apt.rooms.map { room ->
                if (room.id == "a") room.copy(wallElements = room.wallElements.map { it.copy(offsetFromStartMm = 100) })
                else room
            }
        )
        assertEquals(listOf<String?>(null, null), links(RoomGeometry.clearSeparatedDoorLinks(moved)))
    }
}
