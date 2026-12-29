package cz.fotometr.app.data.backup

import android.net.Uri
import cz.fotometr.app.data.ApartmentRepository
import cz.fotometr.app.data.local.FotometrDatabase
import cz.fotometr.app.data.photo.RoomPhotoStore
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.RoomPhoto
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupManagerTest {

    private val context = RuntimeEnvironment.getApplication()
    private val repository = ApartmentRepository(FotometrDatabase(context))
    private val photoStore = RoomPhotoStore(context)
    private val manager = BackupManager(context, repository, photoStore)

    private fun storePhoto(name: String): ByteArray {
        val bytes = name.repeat(500).toByteArray()
        photoStore.file(name).apply { parentFile?.mkdirs() }.writeBytes(bytes)
        return bytes
    }

    @Test
    fun everyPhotoOfARoomIsRestored() {
        val names = listOf("room.jpg", "wall.jpg", "lost.jpg")
        val contents = names.take(2).associateWith(::storePhoto)
        val id = repository.createApartment("Byt").id
        repository.upsertRoom(
            id,
            RoomGeometry.createRectangleRoom("Kuchyně", 4000, 3000).copy(
                photos = listOf(RoomPhoto(names[0]), RoomPhoto(names[1], 2), RoomPhoto(names[2]))
            )
        )
        val saved = repository.apartments.value.single { it.id == id }
        val target = Uri.fromFile(File(context.cacheDir, "backup.fotometr"))
        manager.writeBackup(target, listOf(saved))

        repository.deleteApartment(id)
        names.forEach { photoStore.file(it).delete() }
        assertEquals(1, manager.restore(manager.readBackup(target), " (obnoveno)"))

        assertEquals(saved.rooms, repository.apartments.value.single { it.id == id }.rooms)
        for ((name, bytes) in contents) assertArrayEquals(bytes, photoStore.file(name).readBytes())
        assertFalse(photoStore.file("lost.jpg").exists())
    }

    @Test
    fun onlyOldUnusedPhotosAreRemoved() {
        listOf("used.jpg", "unused.jpg", "fresh.jpg").forEach(::storePhoto)
        val twoDaysAgo = System.currentTimeMillis() - 2 * 24 * 60 * 60 * 1000L
        listOf("used.jpg", "unused.jpg").forEach { photoStore.file(it).setLastModified(twoDaysAgo) }

        photoStore.deleteOrphans(setOf("used.jpg"))

        assertTrue(photoStore.file("used.jpg").exists())
        assertFalse(photoStore.file("unused.jpg").exists())
        assertTrue("It may be just coming from the camera", photoStore.file("fresh.jpg").exists())
    }
}
