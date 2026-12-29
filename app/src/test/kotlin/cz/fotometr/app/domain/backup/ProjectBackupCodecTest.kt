package cz.fotometr.app.domain.backup

import cz.fotometr.app.domain.geometry.Outlets
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.JobInfo
import cz.fotometr.app.domain.model.RoomPhoto
import cz.fotometr.app.domain.model.WallElementType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ProjectBackupCodecTest {

    private val apartment = Apartment(
        id = "apt",
        name = "Byt 2+kk „U Nádraží“",
        rooms = listOf(
            RoomGeometry.createRectangleRoom("Obývák", 4000, 3000).copy(note = "řádek 1\nřádek 2", photoFileName = "a.jpg")
        )
    )

    private fun reasonOf(text: String): InvalidBackupException.Reason = try {
        ProjectBackupCodec.decode(text)
        fail("Expected InvalidBackupException")
        throw AssertionError()
    } catch (e: InvalidBackupException) {
        e.reason
    }

    @Test
    fun backupSurvivesRoundTrip() {
        val backup = ProjectBackup(exportedAtEpochMs = 123L, apartments = listOf(apartment), photos = mapOf("a.jpg" to "QUJD"))
        assertEquals(backup, ProjectBackupCodec.decode(ProjectBackupCodec.encode(backup)))
    }

    @Test
    fun unknownFieldsFromNewerMinorVersionsAreIgnored() {
        val text = ProjectBackupCodec.encode(ProjectBackup(apartments = listOf(apartment)))
            .replaceFirst("{", "{\"somethingNew\":42,")
        assertEquals(listOf(apartment), ProjectBackupCodec.decode(text).apartments)
    }

    @Test
    fun outletsSurviveAndElementsFromOlderVersionsCountAsOne() {
        val double = Outlets.place(WallElementType.SOCKET, 0, 1000, 300, 2, wallLengthMm = 4000, ceilingHeightMm = 2600)
        val withOutlet = apartment.copy(rooms = apartment.rooms.map { it.copy(wallElements = listOf(double)) })
        val text = ProjectBackupCodec.encode(ProjectBackup(apartments = listOf(withOutlet)))
        assertEquals(listOf(withOutlet), ProjectBackupCodec.decode(text).apartments)

        val older = text.replace(Regex(",\\s*\"count\"\\s*:\\s*2"), "")
        assertFalse(older.contains("\"count\""))
        assertEquals(1, ProjectBackupCodec.decode(older).apartments.single().rooms.single().wallElements.single().count)
    }

    @Test
    fun foreignAndBrokenFilesAreRejected() {
        assertEquals(InvalidBackupException.Reason.NOT_A_BACKUP, reasonOf("%PDF-1.4 not json"))
        assertEquals(InvalidBackupException.Reason.NOT_A_BACKUP, reasonOf(""))
        assertEquals(InvalidBackupException.Reason.NOT_A_BACKUP, reasonOf("{\"format\":\"something-else\",\"apartments\":[]}"))
        assertEquals(InvalidBackupException.Reason.NOT_A_BACKUP, reasonOf("[1,2,3]"))
        assertEquals(
            InvalidBackupException.Reason.NEWER_VERSION,
            reasonOf(ProjectBackupCodec.encode(ProjectBackup(version = 99, apartments = listOf(apartment))))
        )
        assertEquals(InvalidBackupException.Reason.EMPTY, reasonOf(ProjectBackupCodec.encode(ProjectBackup())))
    }

    private fun streamReasonOf(bytes: ByteArray, maxBytes: Long = Long.MAX_VALUE): InvalidBackupException.Reason = try {
        ProjectBackupCodec.decodeFromStream(ByteArrayInputStream(bytes), maxBytes)
        fail("Expected InvalidBackupException")
        throw AssertionError()
    } catch (e: InvalidBackupException) {
        e.reason
    }

    private fun streamBytesOf(backup: ProjectBackup): ByteArray =
        ByteArrayOutputStream().also { ProjectBackupCodec.encodeToStream(backup, it) }.toByteArray()

    @Test
    fun streamOutputIsByteIdenticalToTextOutput() {
        val backup = ProjectBackup(
            exportedAtEpochMs = 123L,
            apartments = listOf(apartment.copy(name = "Byt \"A\" \\ </tag> 😀 \u0001\t\n ž")),
            photos = mapOf("a.jpg" to "QUJD+/=".repeat(40_000))
        )
        assertArrayEquals(ProjectBackupCodec.encode(backup).toByteArray(Charsets.UTF_8), streamBytesOf(backup))
    }

    @Test
    fun backupSurvivesStreamRoundTrip() {
        val backup = ProjectBackup(
            exportedAtEpochMs = 123L,
            apartments = listOf(apartment),
            photos = mapOf("a.jpg" to "QUJD".repeat(100_000))
        )
        assertEquals(backup, ProjectBackupCodec.decodeFromStream(ByteArrayInputStream(streamBytesOf(backup))))
        // Files written by the text encoder (older app versions) read the same way.
        val textBytes = ProjectBackupCodec.encode(backup).toByteArray(Charsets.UTF_8)
        assertEquals(backup, ProjectBackupCodec.decodeFromStream(ByteArrayInputStream(textBytes)))
        val withUnknownField = ProjectBackupCodec.encode(backup).replaceFirst("{", "{\"somethingNew\":42,")
        assertEquals(backup, ProjectBackupCodec.decodeFromStream(ByteArrayInputStream(withUnknownField.toByteArray())))
    }

    @Test
    fun foreignAndBrokenStreamsAreRejected() {
        val notABackup = InvalidBackupException.Reason.NOT_A_BACKUP
        assertEquals(notABackup, streamReasonOf("%PDF-1.4 not json".toByteArray()))
        assertEquals(notABackup, streamReasonOf(ByteArray(0)))
        assertEquals(notABackup, streamReasonOf("{\"format\":\"something-else\",\"apartments\":[]}".toByteArray()))
        assertEquals(notABackup, streamReasonOf("[1,2,3]".toByteArray()))
        assertEquals(notABackup, streamReasonOf(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, -1, -2, 0x7F)))
        val valid = streamBytesOf(ProjectBackup(apartments = listOf(apartment)))
        assertEquals(notABackup, streamReasonOf(valid.copyOf(valid.size / 2)))
        assertEquals(notABackup, streamReasonOf(valid + "garbage".toByteArray()))
        assertEquals(
            InvalidBackupException.Reason.NEWER_VERSION,
            streamReasonOf(streamBytesOf(ProjectBackup(version = 99, apartments = listOf(apartment))))
        )
        assertEquals(InvalidBackupException.Reason.EMPTY, streamReasonOf(streamBytesOf(ProjectBackup())))
    }

    @Test
    fun streamLongerThanTheSizeCapIsRejected() {
        val valid = streamBytesOf(
            ProjectBackup(apartments = listOf(apartment), photos = mapOf("a.jpg" to "QUJD".repeat(50_000)))
        )
        assertEquals(
            listOf(apartment),
            ProjectBackupCodec.decodeFromStream(ByteArrayInputStream(valid), valid.size.toLong()).apartments
        )
        assertEquals(InvalidBackupException.Reason.NOT_A_BACKUP, streamReasonOf(valid, valid.size - 1L))
        assertEquals(InvalidBackupException.Reason.NOT_A_BACKUP, streamReasonOf(valid, 16L))
    }

    @Test
    fun photosCanBeReadOneByOne() {
        val photos = (1..5).associate { "$it.jpg" to "QUJD".repeat(it * 1000) }
        val backup = ProjectBackup(exportedAtEpochMs = 123L, apartments = listOf(apartment), photos = photos)
        fun read(bytes: ByteArray): Pair<ProjectBackup, Map<String, String>> {
            val received = LinkedHashMap<String, String>()
            return ProjectBackupCodec.decodeFromStream(ByteArrayInputStream(bytes)) { name, data -> received[name] = data } to received
        }
        assertEquals(backup.copy(photos = emptyMap()) to photos, read(streamBytesOf(backup)))
        val withUnknownField = ProjectBackupCodec.encode(backup).replaceFirst("{", "{\"somethingNew\":[1,{\"a\":2}],")
        assertEquals(backup.copy(photos = emptyMap()) to photos, read(withUnknownField.toByteArray()))
        assertEquals(backup.copy(photos = emptyMap()) to emptyMap<String, String>(), read(streamBytesOf(backup.copy(photos = emptyMap()))))
    }

    @Test
    fun projectsOfOlderVersionsAreRead() {
        val text = ProjectBackupCodec.encode(ProjectBackup(apartments = listOf(apartment)))
        val old = text
            .replace(Regex(",\"job\":\\{[^}]*\\}"), "")
            .replace(",\"photos\":[]", "")
        assertFalse(old.contains("\"job\"") || old.contains("\"photos\":[]"))
        val read = ProjectBackupCodec.decode(old).apartments.single()
        assertEquals(JobInfo(), read.job)
        assertEquals("a.jpg", read.rooms.first().photoFileName)
        assertEquals(listOf(RoomPhoto("a.jpg")), RoomGeometry.repairStoredApartment(read).rooms.first().photos)
    }
}
