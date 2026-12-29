package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import kotlin.math.abs

/** Placing rooms in the apartment and keeping both sides of a shared door the same. */
object ApartmentPlacement {

    /** Puts a new room to the right of the others. */
    fun besideOthers(apartment: Apartment, room: Room): Room {
        if (apartment.rooms.isEmpty()) return room
        val box = RoomGeometry.apartmentBoundingBox(apartment)
        val own = RoomGeometry.boundingBox(room.vertices)
        return room.copy(
            offsetXMm = box.maxX + Room.DEFAULT_WALL_THICKNESS_MM - own.minX,
            offsetYMm = box.minY - own.minY
        )
    }

    /** Turns a room around its own center, so it does not jump away from its place. */
    fun turnInPlace(room: Room, rotationDeg: Double): Room {
        val box = RoomGeometry.boundingBox(room.vertices)
        val center = Point2D(box.centerX, box.centerY)
        val turned = room.copy(rotationDeg = ((rotationDeg % 360.0) + 360.0) % 360.0)
        val before = RoomGeometry.roomLocalToWorld(center, room)
        val after = RoomGeometry.roomLocalToWorld(center, turned)
        return turned.copy(
            offsetXMm = room.offsetXMm + before.xMm - after.xMm,
            offsetYMm = room.offsetYMm + before.yMm - after.yMm
        )
    }

    /** Undoing the deletion of a shared door in the room editor pairs it with its free partner again. */
    fun restoreDoorLinks(apartment: Apartment, restored: Room): Apartment {
        val ownerOfPartner = restored.wallElements.filter { it.linkedElementId != null }.associate { it.linkedElementId to it.id }
        if (ownerOfPartner.isEmpty()) return apartment
        return mapElements(apartment) { elem ->
            val owner = ownerOfPartner[elem.id]
            if (elem.linkedElementId == null && owner != null) elem.copy(linkedElementId = owner) else elem
        }
    }

    /** A shared door is one physical door, so its size follows the room that was edited last. */
    fun matchSharedDoorSizes(apartment: Apartment, edited: Room): Apartment {
        val doors = edited.wallElements.filter { it.linkedElementId != null }.associateBy { it.id }
        if (doors.isEmpty()) return apartment
        return apartment.copy(
            rooms = apartment.rooms.map { room ->
                if (room.id == edited.id) return@map room
                val elements = room.wallElements.map { elem ->
                    val door = doors[elem.linkedElementId]
                    if (door == null || door.widthMm == elem.widthMm && door.heightMm == elem.heightMm) {
                        elem
                    } else {
                        elem.copy(
                            widthMm = door.widthMm,
                            heightMm = door.heightMm,
                            offsetFromStartMm = elem.offsetFromStartMm + (elem.widthMm - door.widthMm) / 2
                        )
                    }
                }
                if (elements == room.wallElements) room else RoomGeometry.fitWallElementsToWalls(room.copy(wallElements = elements))
            }
        )
    }

    private fun mapElements(apartment: Apartment, transform: (WallElement) -> WallElement): Apartment = apartment.copy(
        rooms = apartment.rooms.map { room ->
            val elements = room.wallElements.map(transform)
            if (elements == room.wallElements) room else room.copy(wallElements = elements)
        }
    )
}

/**
 * One finger drag of a room. It follows the finger position without snapping and snaps only the
 * displayed result, so a snapped room comes loose as soon as the finger moves far enough.
 */
class RoomDrag(val room: Room, private val otherRooms: List<Room>) {

    /** Rooms placed closer than a wall allows, for example in an older project. They must not hold this one. */
    private val tooCloseFromStart = otherRooms.filter { RoomGeometry.roomReachesIntoWalls(room, it) }.map { it.id }.toSet()

    private var fingerX = room.offsetXMm
    private var fingerY = room.offsetYMm

    fun moveBy(dxMm: Double, dyMm: Double): SnapResult {
        fingerX += dxMm
        fingerY += dyMm
        return RoomGeometry.snapRoomToApartment(room.copy(offsetXMm = fingerX, offsetYMm = fingerY), otherRooms)
    }

    /** Whether [placed], the dragged room at a new place, would stand inside another room or its walls. */
    fun isBlocked(placed: Room): Boolean = otherRooms.any {
        if (it.id in tooCloseFromStart) RoomGeometry.roomsOverlap(placed, it) else RoomGeometry.roomReachesIntoWalls(placed, it)
    }
}

/** Two-finger turning of a room. Small unwanted turns are ignored and right angles attract. */
class RoomTurn(private val room: Room) {

    private var turnedDeg = 0.0

    fun turnBy(deltaDeg: Double): Room {
        turnedDeg += deltaDeg
        if (abs(turnedDeg) < DEAD_ZONE_DEG) return room
        val raw = room.rotationDeg + turnedDeg
        val rightAngle = Math.round(raw / 90.0) * 90.0
        val target = if (abs(raw - rightAngle) <= ATTRACTION_DEG) rightAngle else Math.round(raw).toDouble()
        return ApartmentPlacement.turnInPlace(room, target)
    }

    private companion object {
        const val DEAD_ZONE_DEG = 8.0
        const val ATTRACTION_DEG = 6.0
    }
}
