package cz.fotometr.app.data

import android.content.Context
import cz.fotometr.app.data.local.FotometrDatabase
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.domain.model.WallElement
import cz.fotometr.app.domain.model.WallElementType
import android.util.Log
import cz.fotometr.app.BuildConfig
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ApartmentRepository(
    internal val database: FotometrDatabase
) {

    private val _storageErrorCount = MutableStateFlow(0)
    /** Incremented whenever a database write fails (e.g. full storage) so the UI can warn the user. */
    val storageErrorCount: StateFlow<Int> = _storageErrorCount.asStateFlow()

    // Without a handler a failed write (SQLiteFullException, disk I/O error...) would crash the app.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1) +
            CoroutineExceptionHandler { _, e ->
                Log.e(TAG, "Database operation failed", e)
                _storageErrorCount.update { it + 1 }
            }
    )

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    private val _apartments = MutableStateFlow<List<Apartment>>(emptyList())
    val apartments: StateFlow<List<Apartment>> = _apartments.asStateFlow()

    private val _displayUnit = MutableStateFlow(DisplayUnit.METERS)
    val displayUnit: StateFlow<DisplayUnit> = _displayUnit.asStateFlow()

    private val _hasSeenWelcome = MutableStateFlow(false)
    val hasSeenWelcome: StateFlow<Boolean> = _hasSeenWelcome.asStateFlow()

    private val _corruptedApartmentsCount = MutableStateFlow(0)
    val corruptedApartmentsCount: StateFlow<Int> = _corruptedApartmentsCount.asStateFlow()

    init {
        ioScope.launch {
            try {
                val loaded = database.loadAllApartments()
                val unit = database.getDisplayUnit()
                val seenWelcome = database.getHasSeenWelcome()
                synchronized(this@ApartmentRepository) {
                    _displayUnit.value = unit
                    _hasSeenWelcome.value = seenWelcome
                    _corruptedApartmentsCount.value = loaded.corruptedCount
                    // The demo project is a development aid only; release builds start empty so it
                    // never eats into the free-tier apartment/room limits.
                    val seedDemo = BuildConfig.DEBUG &&
                        loaded.apartments.isEmpty() && loaded.corruptedCount == 0 && _apartments.value.isEmpty()
                    if (seedDemo) {
                        val seeded = buildTestProject()
                        database.upsertApartment(seeded)
                        _apartments.value = listOf(seeded)
                    } else if (_apartments.value.isEmpty()) {
                        _apartments.value = loaded.apartments
                    }
                }
            } finally {
                // Never leave the UI on an endless spinner, even if the database could not be read.
                _isLoaded.value = true
            }
        }
    }

    fun dismissCorruptedWarning() {
        _corruptedApartmentsCount.value = 0
    }

    fun markWelcomeSeen() {
        _hasSeenWelcome.value = true
        ioScope.launch { database.setHasSeenWelcome(true) }
    }

    fun getApartment(apartmentId: String): Apartment? =
        _apartments.value.firstOrNull { it.id == apartmentId }

    @Synchronized
    fun createApartment(name: String): Apartment {
        val now = System.currentTimeMillis()
        val apartment = Apartment(
            name = name.trim().ifEmpty { "Nový projekt" },
            rooms = emptyList(),
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        _apartments.value = listOf(apartment) + _apartments.value
        ioScope.launch { database.upsertApartment(apartment) }
        return apartment
    }

    /**
     * Creates a ready-to-test project with 3 unconnected rooms (Obývák, Chodba, Ložnice)
     * equipped with doors and windows so the user can test door-to-door snapping immediately.
     */
    @Synchronized
    fun createTestProject(): Apartment {
        val testProject = buildTestProject()
        _apartments.value = listOf(testProject) + _apartments.value
        ioScope.launch { database.upsertApartment(testProject) }
        return testProject
    }

    private fun buildTestProject(): Apartment {
        val now = System.currentTimeMillis()

        val livingRoom = RoomGeometry.createRectangleRoom("Obývák", widthMm = 4500, heightMm = 3800, ceilingHeightMm = 2500)
            .copy(
                offsetXMm = 0.0,
                offsetYMm = 0.0,
                wallElements = listOf(
                    // Top wall window
                    WallElement(
                        wallIndex = 0,
                        type = WallElementType.WINDOW,
                        offsetFromStartMm = 1550,
                        widthMm = 1400,
                        heightMm = 1400,
                        elevationMm = 900
                    ),
                    // Right wall door (to connect to Chodba)
                    WallElement(
                        wallIndex = 1,
                        type = WallElementType.DOOR,
                        offsetFromStartMm = 1500,
                        widthMm = 800,
                        heightMm = 1970,
                        elevationMm = 0,
                        doorSwing = DoorSwing.INWARD_LEFT
                    )
                )
            )

        val hallway = RoomGeometry.createRectangleRoom("Chodba", widthMm = 2200, heightMm = 3800, ceilingHeightMm = 2500)
            .copy(
                offsetXMm = 5400.0,
                offsetYMm = 450.0,
                wallElements = listOf(
                    // Left wall door (to connect to Obývák)
                    WallElement(
                        wallIndex = 3,
                        type = WallElementType.DOOR,
                        offsetFromStartMm = 1500,
                        widthMm = 800,
                        heightMm = 1970,
                        elevationMm = 0,
                        doorSwing = DoorSwing.OUTWARD_RIGHT
                    ),
                    // Right wall door (to connect to Ložnice)
                    WallElement(
                        wallIndex = 1,
                        type = WallElementType.DOOR,
                        offsetFromStartMm = 1500,
                        widthMm = 800,
                        heightMm = 1970,
                        elevationMm = 0,
                        doorSwing = DoorSwing.INWARD_RIGHT
                    )
                )
            )

        val bedroom = RoomGeometry.createRectangleRoom("Ložnice", widthMm = 3600, heightMm = 3400, ceilingHeightMm = 2500)
            .copy(
                offsetXMm = 8500.0,
                offsetYMm = -300.0,
                wallElements = listOf(
                    // Top wall window
                    WallElement(
                        wallIndex = 0,
                        type = WallElementType.WINDOW,
                        offsetFromStartMm = 1200,
                        widthMm = 1200,
                        heightMm = 1400,
                        elevationMm = 900
                    ),
                    // Left wall door (to connect to Chodba)
                    WallElement(
                        wallIndex = 3,
                        type = WallElementType.DOOR,
                        offsetFromStartMm = 1300,
                        widthMm = 800,
                        heightMm = 1970,
                        elevationMm = 0,
                        doorSwing = DoorSwing.INWARD_LEFT
                    )
                )
            )

        return Apartment(
            name = "Zkušební projekt",
            rooms = listOf(livingRoom, hallway, bedroom),
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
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
        _apartments.value = _apartments.value.filterNot { it.id == apartmentId }
        ioScope.launch { database.deleteApartment(apartmentId) }
    }

    @Synchronized
    fun upsertRoom(apartmentId: String, rawRoom: Room) {
        // Last line of defence for every caller (editor, AR scan, manual templates).
        val room = RoomGeometry.fitWallElementsToWalls(rawRoom)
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
        _displayUnit.value = unit
        ioScope.launch { database.setDisplayUnit(unit) }
    }

    private fun updateApartment(apartmentId: String, transform: (Apartment) -> Apartment) {
        val currentList = _apartments.value
        val current = currentList.firstOrNull { it.id == apartmentId } ?: return
        // Deleting or dropping a linked door must not leave its partner pointing at nothing.
        val updated = RoomGeometry.clearDanglingDoorLinks(transform(current))
        _apartments.value = currentList
            .map { if (it.id == apartmentId) updated else it }
            .sortedByDescending { it.updatedAtEpochMs }
        ioScope.launch { database.upsertApartment(updated) }
    }

    companion object {
        private const val TAG = "ApartmentRepository"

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
