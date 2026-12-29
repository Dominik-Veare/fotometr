package cz.fotometr.app.data.backup

import android.content.Context
import android.net.Uri
import cz.fotometr.app.data.ApartmentRepository
import cz.fotometr.app.data.photo.RoomPhotoStore
import cz.fotometr.app.domain.backup.InvalidBackupException
import cz.fotometr.app.domain.backup.ProjectBackup
import cz.fotometr.app.domain.backup.ProjectBackupCodec
import cz.fotometr.app.domain.model.Apartment
import java.io.IOException
import java.util.AbstractMap.SimpleImmutableEntry

/**
 * Writes and reads backup files through Uris from the system file picker. Blocking file I/O:
 * call from `Dispatchers.IO`.
 */
class BackupManager(
    context: Context,
    private val repository: ApartmentRepository,
    private val photoStore: RoomPhotoStore
) {
    private val appContext = context.applicationContext

    /** @throws IOException when the target cannot be written. */
    fun writeBackup(target: Uri, apartments: List<Apartment>) {
        val photos = StoredPhotos(
            apartments
                .flatMap { it.rooms }
                .flatMap { room -> room.photos.map { it.fileName } }
                .distinct()
                .filter { photoStore.file(it).isFile }
        )
        val backup = ProjectBackup(
            exportedAtEpochMs = System.currentTimeMillis(),
            apartments = apartments,
            photos = photos
        )
        val out = appContext.contentResolver.openOutputStream(target, "wt")
            ?: throw IOException("Cannot open backup target")
        // Streamed: the JSON text is never held in memory as a whole.
        out.buffered(STREAM_BUFFER_BYTES).use { stream ->
            ProjectBackupCodec.encodeToStream(backup, stream)
        }
    }

    /**
     * Reads the projects and puts their photos into the store right away. Photos of projects that
     * are not restored in the end are removed at the next start of the app like any unused ones.
     *
     * @throws IOException when the file cannot be read
     * @throws InvalidBackupException when it is not a usable Fotometr backup
     */
    fun readBackup(source: Uri): ProjectBackup {
        val input = appContext.contentResolver.openInputStream(source)
            ?: throw IOException("Cannot open backup source")
        // Streamed: neither the file nor its photos are held in memory, only the projects.
        return input.buffered(STREAM_BUFFER_BYTES).use { stream ->
            ProjectBackupCodec.decodeFromStream(stream, MAX_BACKUP_BYTES, photoStore::writeBase64)
        }
    }

    /** Adds the backup's projects to the app. Returns the number of projects added. */
    fun restore(backup: ProjectBackup, copySuffix: String): Int =
        repository.importApartments(backup.apartments, copySuffix)

    /** Photos by file name, each one read from the disk only when it is being written to the backup. */
    private inner class StoredPhotos(private val fileNames: List<String>) : AbstractMap<String, String>() {
        override val entries: Set<Map.Entry<String, String>> = object : AbstractSet<Map.Entry<String, String>>() {
            override val size: Int = fileNames.size
            override fun iterator(): Iterator<Map.Entry<String, String>> = fileNames.asSequence()
                .map { name -> SimpleImmutableEntry(name, photoStore.readBase64(name).orEmpty()) }
                .iterator()
        }
    }

    companion object {
        private const val MAX_BACKUP_BYTES = 2L * 1024 * 1024 * 1024
        private const val STREAM_BUFFER_BYTES = 64 * 1024
    }
}
