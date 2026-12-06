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
        val photos = apartments
            .flatMap { it.rooms }
            .mapNotNull { it.photoFileName }
            .distinct()
            .mapNotNull { name -> photoStore.readBase64(name)?.let { name to it } }
            .toMap()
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
     * @throws IOException when the file cannot be read
     * @throws InvalidBackupException when it is not a usable Fotometr backup
     */
    fun readBackup(source: Uri): ProjectBackup {
        val input = appContext.contentResolver.openInputStream(source)
            ?: throw IOException("Cannot open backup source")
        // Streamed: neither the file's bytes nor its text are held in memory, only the result.
        return input.buffered(STREAM_BUFFER_BYTES).use { stream ->
            ProjectBackupCodec.decodeFromStream(stream, MAX_BACKUP_BYTES.toLong())
        }
    }

    /** Adds the backup's projects and photos to the app. Returns the number of projects added. */
    fun restore(backup: ProjectBackup, copySuffix: String): Int {
        backup.photos.forEach { (name, data) -> photoStore.writeBase64(name, data) }
        return repository.importApartments(backup.apartments, copySuffix)
    }

    companion object {
        private const val MAX_BACKUP_BYTES = 64 * 1024 * 1024
        private const val STREAM_BUFFER_BYTES = 64 * 1024
    }
}
