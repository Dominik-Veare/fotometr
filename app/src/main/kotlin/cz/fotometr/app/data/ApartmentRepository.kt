package cz.fotometr.app.data

import android.content.Context
import cz.fotometr.app.data.local.FotometrDatabase
import cz.fotometr.app.domain.geometry.ApartmentPlacement
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.JobInfo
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

/** [editedRoomId] is the room whose inside the last change edited, null for any other change. */
data class UndoState(val depth: Int, val editedRoomId: String?)

class ApartmentRepository(
    private val database: FotometrDatabase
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

    // ---- Write queue: latest state wins ---------------------------------------------------
    // Dragging a room produces an update per pointer event. Writing each one would queue
    // hundreds of full-apartment JSON writes; instead only the newest state per apartment is
    // kept and a single drain job writes it. Nothing is delayed: the first write starts at once.
    private val pendingLock = Any()
    private val pendingWrites = LinkedHashMap<String, Apartment?>() // null = delete
    private var drainRunning = false

    private fun persist(apartment: Apartment) = enqueueWrite(apartment.id, apartment)

    private fun persistDelete(apartmentId: String) = enqueueWrite(apartmentId, null)

    private fun enqueueWrite(apartmentId: String, apartment: Apartment?) {
        synchronized(pendingLock) {
            pendingWrites[apartmentId] = apartment
            if (drainRunning) return
            drainRunning = true
        }
        ioScope.launch { drainWrites() }
    }

    private fun drainWrites() {
        while (true) {
            val (id, apartment) = synchronized(pendingLock) {
                val iterator = pendingWrites.entries.iterator()
                if (!iterator.hasNext()) {
                    drainRunning = false
                    return
                }
                val entry = iterator.next()
                iterator.remove()
                entry.key to entry.value
            }
            try {
                if (apartment == null) database.deleteApartment(id) else database.upsertApartment(apartment)
            } catch (e: Exception) {
                // Keep draining: one failed write must not block every later save.
                Log.e(TAG, "Database write failed", e)
                _storageErrorCount.update { it + 1 }
            }
        }
    }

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
                    // The demo project is a development aid only; release builds start empty.
                    val seedDemo = BuildConfig.DEBUG &&
                        loaded.apartments.isEmpty() && loaded.corruptedCount == 0 && _apartments.value.isEmpty()
                    if (seedDemo) {
                        val seeded = buildTestProject()
                        database.upsertApartment(seeded)
                        _apartments.value = listOf(seeded)
                    } else if (_apartments.value.isEmpty()) {
                        _apartments.value = loaded.apartments.map(RoomGeometry::repairStoredApartment)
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
            name = name.trim().ifEmpty { "Project" },
            rooms = emptyList(),
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        _apartments.value = listOf(apartment) + _apartments.value
        persist(apartment)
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
        persist(testProject)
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

    // ---- Undo for the apartment canvas (in memory only) ----------------------------------

    /** The apartment before a change. [editedRoomId] is set when only the inside of that room was edited. */
    private class UndoStep(val before: Apartment, val editedRoomId: String?)

    private val undoStacks = HashMap<String, ArrayDeque<UndoStep>>()
    private val _undoStates = MutableStateFlow<Map<String, UndoState>>(emptyMap())
    /** What [undo] would take back, per apartment id. Apartments without any step are missing. */
    val undoStates: StateFlow<Map<String, UndoState>> = _undoStates.asStateFlow()
    private var lastTransformRoomId: String? = null
    private var lastTransformAtMs = 0L

    private fun publishUndoStates() {
        _undoStates.value = undoStacks.filterValues { it.isNotEmpty() }.mapValues { UndoState(it.value.size, it.value.last().editedRoomId) }
    }

    private fun pushUndo(apartmentId: String, editedRoomId: String? = null) {
        val current = _apartments.value.firstOrNull { it.id == apartmentId } ?: return
        val stack = undoStacks.getOrPut(apartmentId) { ArrayDeque() }
        if (stack.lastOrNull()?.before == current) return
        stack.addLast(UndoStep(current, editedRoomId))
        while (stack.size > MAX_UNDO_STEPS) stack.removeFirst()
        publishUndoStates()
    }

    private fun clearUndo(apartmentId: String) {
        if (undoStacks.remove(apartmentId) != null) publishUndoStates()
        lastTransformRoomId = null
    }

    /** Takes back the last change of the apartment: of its layout, its doors or the inside of a room. */
    @Synchronized
    fun undo(apartmentId: String): Boolean {
        val stack = undoStacks[apartmentId] ?: return false
        val snapshot = stack.removeLastOrNull()?.before ?: return false
        val current = _apartments.value.firstOrNull { it.id == apartmentId } ?: return false
        publishUndoStates()
        lastTransformRoomId = null
        // The name and the job details are not part of the plan and stay as they are.
        val restored = snapshot.copy(name = current.name, job = current.job, updatedAtEpochMs = System.currentTimeMillis())
        _apartments.value = _apartments.value
            .map { if (it.id == apartmentId) restored else it }
            .sortedByDescending { it.updatedAtEpochMs }
        persist(restored)
        return true
    }

    /** Adds an independent copy of the room next to the apartment and returns it. */
    @Synchronized
    fun duplicateRoom(apartmentId: String, roomId: String, copyName: String): Room? {
        val apt = _apartments.value.firstOrNull { it.id == apartmentId } ?: return null
        val source = apt.rooms.firstOrNull { it.id == roomId } ?: return null
        val box = RoomGeometry.apartmentBoundingBox(apt)
        val ownBox = RoomGeometry.boundingBox(RoomGeometry.roomWorldVertices(source))
        val copy = RoomGeometry.duplicateRoom(source, copyName).copy(
            offsetXMm = source.offsetXMm + (box.maxX - ownBox.minX) + Room.DEFAULT_WALL_THICKNESS_MM * 2,
            offsetYMm = source.offsetYMm
        )
        pushUndo(apartmentId)
        updateApartment(apartmentId) { current ->
            current.copy(rooms = current.rooms + copy, updatedAtEpochMs = System.currentTimeMillis())
        }
        return copy
    }

    /**
     * Adds apartments from a backup file. An apartment whose id already exists here is added as
     * a separate copy (never overwrites current work), unless it is identical. Returns how many
     * apartments were added.
     */
    @Synchronized
    fun importApartments(imported: List<Apartment>, copySuffix: String): Int {
        val existing = _apartments.value
        val toAdd = ArrayList<Apartment>()
        for (apartment in imported) {
            val clash = existing.firstOrNull { it.id == apartment.id }
            val cleaned = RoomGeometry.repairStoredApartment(apartment)
            when {
                clash == null -> toAdd.add(cleaned)
                clash.copy(updatedAtEpochMs = 0, createdAtEpochMs = 0) ==
                    cleaned.copy(updatedAtEpochMs = 0, createdAtEpochMs = 0) -> Unit
                else -> toAdd.add(
                    cleaned.copy(id = java.util.UUID.randomUUID().toString(), name = cleaned.name + copySuffix)
                )
            }
        }
        if (toAdd.isEmpty()) return 0
        _apartments.value = (toAdd + existing).sortedByDescending { it.updatedAtEpochMs }
        toAdd.forEach { persist(it) }
        return toAdd.size
    }

    @Synchronized
    fun updateDetails(apartmentId: String, name: String, job: JobInfo) {
        updateApartment(apartmentId) { apt ->
            apt.copy(name = name.trim().ifEmpty { apt.name }, job = job, updatedAtEpochMs = System.currentTimeMillis())
        }
    }

    @Synchronized
    fun deleteApartment(apartmentId: String) {
        clearUndo(apartmentId)
        _apartments.value = _apartments.value.filterNot { it.id == apartmentId }
        persistDelete(apartmentId)
    }

    /** Brings back an apartment that [deleteApartment] has just removed. */
    @Synchronized
    fun restoreApartment(apartment: Apartment) {
        if (_apartments.value.any { it.id == apartment.id }) return
        _apartments.value = (_apartments.value + apartment).sortedByDescending { it.updatedAtEpochMs }
        persist(apartment)
    }

    @Synchronized
    fun upsertRoom(apartmentId: String, rawRoom: Room) {
        // Last line of defence for every caller (editor, AR scan, manual templates).
        val room = RoomGeometry.fitWallElementsToWalls(rawRoom)
        val saved = _apartments.value.firstOrNull { it.id == apartmentId }?.rooms?.firstOrNull { it.id == room.id }
        if (saved == room) return
        pushUndo(apartmentId, editedRoomId = saved?.id)
        lastTransformRoomId = null
        updateApartment(apartmentId) { apt ->
            val exists = apt.rooms.any { it.id == room.id }
            val updatedRooms = if (exists) {
                apt.rooms.map { if (it.id == room.id) room else it }
            } else {
                apt.rooms + room
            }
            val relinked = ApartmentPlacement.restoreDoorLinks(apt.copy(rooms = updatedRooms), room)
            // A door that stopped being shared must not resize its former partner.
            ApartmentPlacement.matchSharedDoorSizes(RoomGeometry.clearDanglingDoorLinks(relinked), room)
                .copy(updatedAtEpochMs = System.currentTimeMillis())
        }
    }

    @Synchronized
    fun deleteRoom(apartmentId: String, roomId: String) {
        pushUndo(apartmentId)
        lastTransformRoomId = null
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
        // One drag sends an update per frame: only the first one of a gesture is an undo step.
        val now = System.currentTimeMillis()
        if (lastTransformRoomId != roomId || now - lastTransformAtMs > UNDO_GESTURE_GAP_MS) {
            pushUndo(apartmentId)
        }
        lastTransformRoomId = roomId
        lastTransformAtMs = now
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
    ): Boolean {
        if (roomAId == roomBId) return false
        // Only doors that really meet across one wall can be one shared door; otherwise the
        // plan would hide a door that is somewhere else entirely.
        val apt = _apartments.value.firstOrNull { it.id == apartmentId } ?: return false
        val roomA = apt.rooms.firstOrNull { it.id == roomAId } ?: return false
        val roomB = apt.rooms.firstOrNull { it.id == roomBId } ?: return false
        val doorA = roomA.wallElements.firstOrNull { it.id == elemAId } ?: return false
        val doorB = roomB.wallElements.firstOrNull { it.id == elemBId } ?: return false
        if (!RoomGeometry.areDoorsFacing(roomA, doorA, roomB, doorB)) return false
        // Linking right after a drag belongs to that drag's undo step.
        if (System.currentTimeMillis() - lastTransformAtMs > UNDO_GESTURE_GAP_MS) pushUndo(apartmentId)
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
        return true
    }

    @Synchronized
    fun unlinkSharedDoor(apartmentId: String, roomId: String, elemId: String) {
        pushUndo(apartmentId)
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
        // Deleting or dropping a linked door must not leave its partner pointing at nothing, and
        // moving a room or a door away must not leave two doors "shared" that no longer meet.
        val updated = RoomGeometry.clearSeparatedDoorLinks(
            RoomGeometry.clearDanglingDoorLinks(transform(current))
        )
        _apartments.value = currentList
            .map { if (it.id == apartmentId) updated else it }
            .sortedByDescending { it.updatedAtEpochMs }
        persist(updated)
    }

    companion object {
        private const val TAG = "ApartmentRepository"
        private const val MAX_UNDO_STEPS = 50
        private const val UNDO_GESTURE_GAP_MS = 600L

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
