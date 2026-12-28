package cz.fotometr.app.data

import android.content.Context
import cz.fotometr.app.data.local.FotometrDatabase
import cz.fotometr.app.domain.geometry.ApartmentEditing
import cz.fotometr.app.domain.geometry.DoorSnapMatch
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Room
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ApartmentRepository(
    private val database: FotometrDatabase
) {

    private val stored = database.loadApartments()

    private val _apartments = MutableStateFlow(stored.apartments)
    val apartments: StateFlow<List<Apartment>> = _apartments.asStateFlow()

    /** Names of projects that are in the database but could not be read. */
    val unreadableNames: List<String> = stored.unreadableNames

    private val _displayUnit = MutableStateFlow(database.getDisplayUnit())
    val displayUnit: StateFlow<DisplayUnit> = _displayUnit.asStateFlow()

    val isWelcomeSeen: Boolean get() = database.isWelcomeSeen()

    private val history = mutableMapOf<String, UndoHistory<List<Room>>>()

    /** IDs of apartments that have a change to undo. */
    private val _undoable = MutableStateFlow(emptySet<String>())
    val undoable: StateFlow<Set<String>> = _undoable.asStateFlow()

    fun markWelcomeSeen() = database.setWelcomeSeen()

    @Synchronized
    fun createApartment(name: String): Apartment {
        val now = System.currentTimeMillis()
        val apartment = Apartment(
            name = name.trim().ifEmpty { "Nový byt" },
            rooms = emptyList(),
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        save(apartment)
        return apartment
    }

    @Synchronized
    fun renameApartment(apartmentId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        updateApartment(apartmentId) { it.copy(name = trimmed) }
    }

    @Synchronized
    fun deleteApartment(apartmentId: String) {
        database.deleteApartment(apartmentId)
        history.remove(apartmentId)
        _apartments.value = _apartments.value.filterNot { it.id == apartmentId }
        refreshUndoable()
    }

    /** Remembers the current rooms so that [undo] can return to them. */
    @Synchronized
    fun recordUndoPoint(apartmentId: String) {
        val current = find(apartmentId) ?: return
        history.getOrPut(apartmentId) { UndoHistory() }.record(current.rooms)
        refreshUndoable()
    }

    @Synchronized
    fun undo(apartmentId: String) {
        val current = find(apartmentId) ?: return
        val rooms = history[apartmentId]?.undo(current.rooms)
        if (rooms == null) refreshUndoable() else updateApartment(apartmentId) { it.copy(rooms = rooms) }
    }

    @Synchronized
    fun upsertRoom(apartmentId: String, room: Room) {
        updateApartment(apartmentId) { ApartmentEditing.upsertRoom(it, room) }
    }

    @Synchronized
    fun addRoom(apartmentId: String, room: Room) {
        recordUndoPoint(apartmentId)
        upsertRoom(apartmentId, room)
    }

    @Synchronized
    fun deleteRoom(apartmentId: String, roomId: String) {
        recordUndoPoint(apartmentId)
        updateApartment(apartmentId) { ApartmentEditing.removeRoom(it, roomId) }
    }

    @Synchronized
    fun placeRoom(
        apartmentId: String,
        roomId: String,
        offsetXMm: Double,
        offsetYMm: Double,
        rotationDeg: Double,
        doorMatch: DoorSnapMatch? = null
    ) {
        recordUndoPoint(apartmentId)
        updateApartment(apartmentId) {
            ApartmentEditing.placeRoom(it, roomId, offsetXMm, offsetYMm, rotationDeg, doorMatch)
        }
    }

    @Synchronized
    fun linkSharedDoors(apartmentId: String, elementAId: String, elementBId: String) {
        recordUndoPoint(apartmentId)
        updateApartment(apartmentId) { ApartmentEditing.linkDoors(it, elementAId, elementBId) }
    }

    @Synchronized
    fun unlinkSharedDoor(apartmentId: String, elementId: String) {
        recordUndoPoint(apartmentId)
        updateApartment(apartmentId) { ApartmentEditing.unlinkDoor(it, elementId) }
    }

    @Synchronized
    fun setDisplayUnit(unit: DisplayUnit) {
        database.setDisplayUnit(unit)
        _displayUnit.value = unit
    }

    private fun find(apartmentId: String): Apartment? = _apartments.value.firstOrNull { it.id == apartmentId }

    private fun updateApartment(apartmentId: String, transform: (Apartment) -> Apartment) {
        val current = find(apartmentId) ?: return
        val updated = transform(current)
        if (updated != current) save(updated.copy(updatedAtEpochMs = System.currentTimeMillis()))
        refreshUndoable()
    }

    /** The list is ordered by the last change, so the saved project goes first. */
    private fun save(apartment: Apartment) {
        database.upsertApartment(apartment)
        _apartments.value = listOf(apartment) + _apartments.value.filterNot { it.id == apartment.id }
    }

    private fun refreshUndoable() {
        _undoable.value = _apartments.value
            .filter { history[it.id]?.canUndo(it.rooms) == true }
            .mapTo(mutableSetOf()) { it.id }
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
