package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import kotlin.math.abs
import kotlin.math.max

/** Edits that concern more than one room. They keep shared doors paired consistently on both sides. */
object ApartmentEditing {

    private const val DOOR_GAP_TOLERANCE_MM = 300.0

    /** Default name of the next room, never one that is already used. */
    fun nextRoomName(apartment: Apartment): String {
        val used = apartment.rooms.map { it.name }
        return generateSequence(apartment.rooms.size + 1) { it + 1 }.map { "Místnost $it" }.first { it !in used }
    }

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

    fun upsertRoom(apartment: Apartment, room: Room): Apartment {
        val exists = apartment.rooms.any { it.id == room.id }
        val rooms = if (exists) apartment.rooms.map { if (it.id == room.id) room else it } else apartment.rooms + room
        val relinked = restoreDoorLinks(apartment.copy(rooms = rooms), room)
        return matchSharedDoorSizes(repairDoorLinks(relinked), room)
    }

    fun removeRoom(apartment: Apartment, roomId: String): Apartment =
        repairDoorLinks(apartment.copy(rooms = apartment.rooms.filterNot { it.id == roomId }))

    /** Places a room. A shared door stops being shared when the move pulls its two sides apart. */
    fun placeRoom(
        apartment: Apartment,
        roomId: String,
        offsetXMm: Double,
        offsetYMm: Double,
        rotationDeg: Double,
        doorMatch: DoorSnapMatch? = null
    ): Apartment {
        val before = apartment.rooms.firstOrNull { it.id == roomId } ?: return apartment
        val after = before.copy(offsetXMm = offsetXMm, offsetYMm = offsetYMm, rotationDeg = rotationDeg)
        val separated = before.wallElements.filter { door ->
            val (otherRoom, otherDoor) = partnerOf(apartment, door) ?: return@filter false
            doorsMeet(before, door, otherRoom, otherDoor) && !doorsMeet(after, door, otherRoom, otherDoor)
        }
        var result = apartment.copy(rooms = apartment.rooms.map { if (it.id == roomId) after else it })
        separated.forEach { result = unlinkDoor(result, it.id) }
        if (doorMatch != null) result = linkDoors(result, doorMatch.movingElementId, doorMatch.targetElementId)
        return result
    }

    fun linkDoors(apartment: Apartment, elementAId: String, elementBId: String): Apartment {
        if (elementAId == elementBId) return apartment
        return mapElements(apartment) { elem ->
            when {
                elem.id == elementAId -> elem.withLink(elementBId)
                elem.id == elementBId -> elem.withLink(elementAId)
                elem.linkedElementId == elementAId || elem.linkedElementId == elementBId -> elem.withLink(null)
                else -> elem
            }
        }
    }

    fun unlinkDoor(apartment: Apartment, elementId: String): Apartment {
        val partnerId = apartment.rooms.flatMap { it.wallElements }.firstOrNull { it.id == elementId }?.linkedElementId
        return mapElements(apartment) { elem ->
            if (elem.id == elementId || elem.id == partnerId || elem.linkedElementId == elementId) elem.withLink(null) else elem
        }
    }

    /** Removes links to doors that do not exist any more or are not paired back. */
    fun repairDoorLinks(apartment: Apartment): Apartment {
        val elements = apartment.rooms.flatMap { it.wallElements }.associateBy { it.id }
        return mapElements(apartment) { elem ->
            val partner = elem.linkedElementId?.let { elements[it] }
            val valid = elem.type == WallElementType.DOOR &&
                partner?.type == WallElementType.DOOR &&
                partner.linkedElementId == elem.id
            if (elem.linkedElementId == null || valid) elem else elem.withLink(null)
        }
    }

    /** True when two doors face each other across one partition wall. */
    fun doorsMeet(roomA: Room, doorA: WallElement, roomB: Room, doorB: WallElement): Boolean {
        val a = doorInWorld(roomA, doorA) ?: return false
        val b = doorInWorld(roomB, doorB) ?: return false
        if (a.outward.xMm * b.outward.xMm + a.outward.yMm * b.outward.yMm > -0.95) return false
        val dx = b.center.xMm - a.center.xMm
        val dy = b.center.yMm - a.center.yMm
        val gap = dx * a.outward.xMm + dy * a.outward.yMm
        val shift = abs(dx * -a.outward.yMm + dy * a.outward.xMm)
        val partition = max(roomA.thicknessForWall(doorA.wallIndex), roomB.thicknessForWall(doorB.wallIndex))
        return abs(gap - partition) <= DOOR_GAP_TOLERANCE_MM && shift <= max(doorA.widthMm, doorB.widthMm) / 2.0
    }

    /** Undoing the deletion of a shared door in the room editor pairs it with its free partner again. */
    private fun restoreDoorLinks(apartment: Apartment, restored: Room): Apartment {
        val ownerOfPartner = restored.wallElements.filter { it.linkedElementId != null }.associate { it.linkedElementId to it.id }
        if (ownerOfPartner.isEmpty()) return apartment
        return mapElements(apartment) { elem ->
            val owner = ownerOfPartner[elem.id]
            if (elem.linkedElementId == null && owner != null) elem.withLink(owner) else elem
        }
    }

    /** A shared door is one physical door, so its size follows the room that was edited last. */
    private fun matchSharedDoorSizes(apartment: Apartment, edited: Room): Apartment {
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
                if (elements == room.wallElements) room else RoomEditing.clampElementsToWalls(room.copy(wallElements = elements))
            }
        )
    }

    private fun partnerOf(apartment: Apartment, door: WallElement): Pair<Room, WallElement>? {
        val partnerId = door.linkedElementId ?: return null
        for (room in apartment.rooms) {
            room.wallElements.firstOrNull { it.id == partnerId }?.let { return room to it }
        }
        return null
    }

    private class DoorInWorld(val center: Point2D, val outward: Point2D)

    private fun doorInWorld(room: Room, door: WallElement): DoorInWorld? {
        val vertices = RoomGeometry.roomWorldVertices(room)
        if (door.wallIndex !in vertices.indices) return null
        val a = vertices[door.wallIndex]
        val b = vertices[(door.wallIndex + 1) % vertices.size]
        val length = RoomGeometry.distanceMm(a, b)
        if (length < 1.0) return null
        val t = (door.offsetFromStartMm + door.widthMm / 2.0) / length
        return DoorInWorld(
            center = Point2D(a.xMm + (b.xMm - a.xMm) * t, a.yMm + (b.yMm - a.yMm) * t),
            outward = RoomGeometry.outwardNormal(vertices, door.wallIndex)
        )
    }

    private fun mapElements(apartment: Apartment, transform: (WallElement) -> WallElement): Apartment = apartment.copy(
        rooms = apartment.rooms.map { room ->
            val elements = room.wallElements.map(transform)
            if (elements == room.wallElements) room else room.copy(wallElements = elements)
        }
    )

    private fun WallElement.withLink(id: String?): WallElement =
        if (linkedElementId == id) this else copy(linkedElementId = id)
}

/**
 * One finger drag of a room. It follows the finger position without snapping and snaps only the
 * displayed result, so a snapped room comes loose as soon as the finger moves far enough.
 */
class RoomDrag(private val room: Room, private val otherRooms: List<Room>) {

    private var fingerX = room.offsetXMm
    private var fingerY = room.offsetYMm

    fun moveBy(dxMm: Double, dyMm: Double): SnapResult {
        fingerX += dxMm
        fingerY += dyMm
        return RoomGeometry.snapRoomToApartment(room.copy(offsetXMm = fingerX, offsetYMm = fingerY), otherRooms)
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
        return ApartmentEditing.turnInPlace(room, target)
    }

    private companion object {
        const val DEAD_ZONE_DEG = 8.0
        const val ATTRACTION_DEG = 6.0
    }
}
