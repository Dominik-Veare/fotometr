package cz.fotometr.app.domain.backup

import cz.fotometr.app.domain.model.Apartment
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Contents of a Fotometr backup file (`*.fotometr`, JSON): whole projects plus their room photos,
 * so a survey can be moved to another phone or kept safe outside the app.
 */
@Serializable
data class ProjectBackup(
    val format: String = FORMAT,
    val version: Int = CURRENT_VERSION,
    val exportedAtEpochMs: Long = 0L,
    val apartments: List<Apartment> = emptyList(),
    /** Room photos as Base64 JPEG, keyed by [cz.fotometr.app.domain.model.RoomPhoto.fileName]. */
    val photos: Map<String, String> = emptyMap()
) {
    companion object {
        const val FORMAT = "fotometr-backup"
        const val CURRENT_VERSION = 1
        const val FILE_EXTENSION = "fotometr"
        const val MIME_TYPE = "application/octet-stream"
    }
}

class InvalidBackupException(val reason: Reason) : Exception(reason.name) {
    enum class Reason { NOT_A_BACKUP, NEWER_VERSION, EMPTY }
}

object ProjectBackupCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(backup: ProjectBackup): String = json.encodeToString(ProjectBackup.serializer(), backup)

    /**
     * Writes [backup] to [output] as UTF-8 JSON - the same bytes as [encode] - without building the
     * whole document in memory. Buffers internally; does not close [output].
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun encodeToStream(backup: ProjectBackup, output: OutputStream) {
        json.encodeToStream(ProjectBackup.serializer(), backup, output)
    }

    /** @throws InvalidBackupException if [text] is not a usable Fotometr backup. */
    fun decode(text: String): ProjectBackup = validate(
        parse { json.decodeFromString(ProjectBackup.serializer(), text) }
    )

    /**
     * Reads a UTF-8 JSON backup from [input] without holding the file's bytes or text in memory.
     * Buffers internally; does not close [input].
     *
     * @param onPhoto receives every photo as soon as it is read; the returned backup then has none,
     * so that a project with hundreds of photos never has to fit into memory
     * @param maxBytes a longer input is rejected as [InvalidBackupException.Reason.NOT_A_BACKUP]
     * @throws InvalidBackupException if [input] is not a usable Fotometr backup
     * @throws java.io.IOException if [input] cannot be read
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun decodeFromStream(
        input: InputStream,
        maxBytes: Long = Long.MAX_VALUE,
        onPhoto: ((fileName: String, base64: String) -> Unit)? = null
    ): ProjectBackup {
        val limited = SizeLimitedInputStream(input, maxBytes)
        val strategy = if (onPhoto == null) ProjectBackup.serializer() else PhotoStreamingReader(onPhoto)
        return validate(parse { json.decodeFromStream(strategy, limited) })
    }

    private class PhotoStreamingReader(onPhoto: (String, String) -> Unit) : DeserializationStrategy<ProjectBackup> {
        private val photos = PhotoEntriesReader(onPhoto)
        override val descriptor: SerialDescriptor = ProjectBackup.serializer().descriptor

        override fun deserialize(decoder: Decoder): ProjectBackup = decoder.decodeStructure(descriptor) {
            var backup = ProjectBackup()
            while (true) {
                val index = decodeElementIndex(descriptor)
                if (index == CompositeDecoder.DECODE_DONE) break
                when (descriptor.getElementName(index)) {
                    "format" -> backup = backup.copy(format = decodeStringElement(descriptor, index))
                    "version" -> backup = backup.copy(version = decodeIntElement(descriptor, index))
                    "exportedAtEpochMs" -> backup = backup.copy(exportedAtEpochMs = decodeLongElement(descriptor, index))
                    "apartments" -> backup = backup.copy(
                        apartments = decodeSerializableElement(descriptor, index, ListSerializer(Apartment.serializer()))
                    )
                    "photos" -> decodeSerializableElement(descriptor, index, photos)
                    else -> throw SerializationException("Unexpected field $index")
                }
            }
            backup
        }
    }

    private class PhotoEntriesReader(private val onPhoto: (String, String) -> Unit) : DeserializationStrategy<Unit> {
        override val descriptor: SerialDescriptor = MapSerializer(String.serializer(), String.serializer()).descriptor

        override fun deserialize(decoder: Decoder) = decoder.decodeStructure(descriptor) {
            while (true) {
                val key = decodeElementIndex(descriptor)
                if (key == CompositeDecoder.DECODE_DONE) break
                val fileName = decodeStringElement(descriptor, key)
                onPhoto(fileName, decodeStringElement(descriptor, decodeElementIndex(descriptor)))
            }
        }
    }

    private inline fun parse(block: () -> ProjectBackup): ProjectBackup = try {
        block()
    } catch (e: SerializationException) {
        throw InvalidBackupException(InvalidBackupException.Reason.NOT_A_BACKUP)
    } catch (e: IllegalArgumentException) {
        throw InvalidBackupException(InvalidBackupException.Reason.NOT_A_BACKUP)
    }

    private fun validate(backup: ProjectBackup): ProjectBackup {
        if (backup.format != ProjectBackup.FORMAT) {
            throw InvalidBackupException(InvalidBackupException.Reason.NOT_A_BACKUP)
        }
        if (backup.version > ProjectBackup.CURRENT_VERSION) {
            throw InvalidBackupException(InvalidBackupException.Reason.NEWER_VERSION)
        }
        if (backup.apartments.isEmpty()) {
            throw InvalidBackupException(InvalidBackupException.Reason.EMPTY)
        }
        return backup
    }

    /** Fails with [InvalidBackupException.Reason.NOT_A_BACKUP] once more than [maxBytes] were read. */
    private class SizeLimitedInputStream(input: InputStream, private val maxBytes: Long) : FilterInputStream(input) {
        private var count = 0L

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) counted(1L)
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val read = super.read(buffer, offset, length)
            if (read > 0) counted(read.toLong())
            return read
        }

        override fun skip(n: Long): Long {
            val skipped = super.skip(n)
            if (skipped > 0) counted(skipped)
            return skipped
        }

        // Mark/reset would make the count wrong.
        override fun markSupported(): Boolean = false

        private fun counted(bytes: Long) {
            count += bytes
            if (count > maxBytes) throw InvalidBackupException(InvalidBackupException.Reason.NOT_A_BACKUP)
        }
    }
}
