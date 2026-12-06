package cz.fotometr.app.data

import android.content.Context
import cz.fotometr.app.data.local.FotometrDatabase
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Room
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ApartmentRepository(
    private val database: FotometrDatabase
) {

    private val _apartments = MutableStateFlow(database.getAllApartments())
    val apartments: StateFlow<List<Apartment>> = _apartments.asStateFlow()

    private val _displayUnit = MutableStateFlow(database.getDisplayUnit())
    val displayUnit: StateFlow<DisplayUnit> = _displayUnit.asStateFlow()

    fun getApartment(apartmentId: String): Apartment? =
        _apartments.value.firstOrNull { it.id == apartmentId }

    @Synchronized
    fun createApartment(name: String): Apartment {
        val now = System.currentTimeMillis()
        val apartment = Apartment(
            name = name.trim().ifEmpty { "Nový byt" },
            rooms = emptyList(),
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        database.upsertApartment(apartment)
        refreshApartments()
        return apartment
    }

    @Synchronized
    fun renameApartment(apartmentId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        updateApartment(apartmentId) { apt ->
            apt.copy(name = trimmed, updatedAtEpochMs = System.currentTimeMillis())
        }
    }

    @Synchronized
    fun deleteApartment(apartmentId: String) {
        database.deleteApartment(apartmentId)
        refreshApartments()
    }

    @Synchronized
    fun upsertRoom(apartmentId: String, room: Room) {
        updateApartment(apartmentId) { apt ->
            val exists = apt.rooms.any { it.id == room.id }
            val updatedRooms = if (exists) {
                apt.rooms.map { if (it.id == room.id) room else it }
            } else {
                apt.rooms + room
            }
            apt.copy(rooms = updatedRooms, updatedAtEpochMs = System.currentTimeMillis())
        }
    }

    @Synchronized
    fun deleteRoom(apartmentId: String, roomId: String) {
        updateApartment(apartmentId) { apt ->
            val removedElemIds = apt.rooms
                .firstOrNull { it.id == roomId }
                ?.wallElements
                ?.map { it.id }
                ?.toSet()
                .orEmpty()

            val updatedRooms = apt.rooms
                .filterNot { it.id == roomId }
                .map { room ->
                    if (removedElemIds.isEmpty()) {
                        room
                    } else {
                        room.copy(
                            wallElements = room.wallElements.map { elem ->
                                if (elem.linkedElementId in removedElemIds) {
                                    elem.copy(linkedElementId = null)
                                } else {
                                    elem
                                }
                            }
                        )
                    }
                }
            apt.copy(rooms = updatedRooms, updatedAtEpochMs = System.currentTimeMillis())
        }
    }

    @Synchronized
    fun updateRoomTransform(
        apartmentId: String,
        roomId: String,
        offsetXMm: Double,
        offsetYMm: Double,
        rotationDeg: Double
    ) {
        updateApartment(apartmentId) { apt ->
            val updatedRooms = apt.rooms.map { room ->
                if (room.id == roomId) {
                    room.copy(
                        offsetXMm = offsetXMm,
                        offsetYMm = offsetYMm,
                        rotationDeg = rotationDeg
                    )
                } else {
                    room
                }
            }
            apt.copy(rooms = updatedRooms, updatedAtEpochMs = System.currentTimeMillis())
        }
    }

    @Synchronized
    fun linkSharedDoors(
        apartmentId: String,
        roomAId: String,
        elemAId: String,
        roomBId: String,
        elemBId: String
    ) {
        if (roomAId == roomBId && elemAId == elemBId) return
        updateApartment(apartmentId) { apt ->
            val updatedRooms = apt.rooms.map { room ->
                val updatedElements = room.wallElements.map { elem ->
                    when {
                        room.id == roomAId && elem.id == elemAId ->
                            elem.copy(linkedElementId = elemBId)
                        room.id == roomBId && elem.id == elemBId ->
                            elem.copy(linkedElementId = elemAId)
                        elem.linkedElementId == elemAId || elem.linkedElementId == elemBId ->
                            elem.copy(linkedElementId = null)
                        else -> elem
                    }
                }
                room.copy(wallElements = updatedElements)
            }
            apt.copy(rooms = updatedRooms, updatedAtEpochMs = System.currentTimeMillis())
        }
    }

    @Synchronized
    fun unlinkSharedDoor(apartmentId: String, roomId: String, elemId: String) {
        updateApartment(apartmentId) { apt ->
            val partnerId = apt.rooms
                .firstOrNull { it.id == roomId }
                ?.wallElements
                ?.firstOrNull { it.id == elemId }
                ?.linkedElementId

            val updatedRooms = apt.rooms.map { room ->
                val updatedElements = room.wallElements.map { elem ->
                    when {
                        room.id == roomId && elem.id == elemId ->
                            elem.copy(linkedElementId = null)
                        partnerId != null && elem.id == partnerId ->
                            elem.copy(linkedElementId = null)
                        elem.linkedElementId == elemId ->
                            elem.copy(linkedElementId = null)
                        else -> elem
                    }
                }
                room.copy(wallElements = updatedElements)
            }
            apt.copy(rooms = updatedRooms, updatedAtEpochMs = System.currentTimeMillis())
        }
    }

    @Synchronized
    fun setDisplayUnit(unit: DisplayUnit) {
        database.setDisplayUnit(unit)
        _displayUnit.value = unit
    }

    private fun updateApartment(apartmentId: String, transform: (Apartment) -> Apartment) {
        val current = database.getApartment(apartmentId) ?: return
        val updated = transform(current)
        database.upsertApartment(updated)
        refreshApartments()
    }

    private fun refreshApartments() {
        _apartments.value = database.getAllApartments()
    }

    companion object {
        @Volatile
        private var instance: ApartmentRepository? = null

        fun getInstance(context: Context): ApartmentRepository =
            instance ?: synchronized(this) {
                instance ?: ApartmentRepository(FotometrDatabase(context.applicationContext)).also {
                    instance = it
                }
            }
    }
}
