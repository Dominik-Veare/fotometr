package cz.fotometr.app.data

import cz.fotometr.app.data.local.FotometrDatabase
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.JobInfo
import cz.fotometr.app.domain.model.Room
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ApartmentRepositoryUndoTest {

    private val repository = ApartmentRepository(FotometrDatabase(RuntimeEnvironment.getApplication()))
    private val id = repository.createApartment("Flat").id
    private val kitchen = RoomGeometry.createRectangleRoom("Kitchen", 4000, 3000)
    private val bath = RoomGeometry.createRectangleRoom("Bath", 2000, 2000)

    private val apartment: Apartment get() = repository.apartments.value.single { it.id == id }
    private val editedRoomId: String? get() = repository.undoStates.value[id]?.editedRoomId
    private fun room(id: String): Room? = apartment.rooms.firstOrNull { it.id == id }

    @Test
    fun editsOfARoomCanBeTakenBackLater() {
        repository.upsertRoom(id, kitchen)
        repository.upsertRoom(id, bath)
        repository.upsertRoom(id, kitchen.copy(ceilingHeightMm = 2600))
        repository.upsertRoom(id, kitchen.copy(ceilingHeightMm = 2700))
        assertEquals(kitchen.id, editedRoomId)

        repository.undo(id)
        assertEquals(2600, room(kitchen.id)?.ceilingHeightMm)
        repository.undo(id)
        assertEquals(2500, room(kitchen.id)?.ceilingHeightMm)
        assertNull("The next step adds a room, so it does not belong to the room editor", editedRoomId)

        repository.undo(id)
        assertNull(room(bath.id))
        repository.undo(id)
        assertEquals(emptyList<Room>(), apartment.rooms)
        assertNull(repository.undoStates.value[id])
    }

    @Test
    fun savingAnUnchangedRoomIsNoStep() {
        repository.upsertRoom(id, kitchen)
        repository.upsertRoom(id, apartment.rooms.single())
        assertEquals(1, repository.undoStates.value[id]?.depth)
    }

    @Test
    fun deletedProjectComesBack() {
        repository.upsertRoom(id, kitchen)
        val before = apartment
        repository.deleteApartment(id)
        repository.restoreApartment(before)
        repository.restoreApartment(before)
        assertEquals(before, apartment)
    }

    @Test
    fun undoOfThePlanKeepsTheProjectDetails() {
        val job = JobInfo(client = "Jana", address = "Dlouhá 12", dateEpochDay = 20_000, note = "2. patro")
        repository.upsertRoom(id, kitchen)
        repository.updateDetails(id, "  Byt Jana ", job)
        assertEquals("Details are no step of the plan", 1, repository.undoStates.value[id]?.depth)

        repository.undo(id)
        assertEquals(emptyList<Room>(), apartment.rooms)
        assertEquals("Byt Jana", apartment.name)
        assertEquals(job, apartment.job)

        repository.updateDetails(id, "  ", job)
        assertEquals("Byt Jana", apartment.name)
    }
}
