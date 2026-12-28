package cz.fotometr.app.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import cz.fotometr.app.domain.geometry.RoomEditing
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Stored projects. Names in [unreadableNames] stay in the database but cannot be opened. */
class StoredApartments(val apartments: List<Apartment>, val unreadableNames: List<String>)

class FotometrDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_APARTMENTS (
                $COL_ID TEXT PRIMARY KEY,
                $COL_PAYLOAD TEXT NOT NULL,
                $COL_UPDATED_AT INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TABLE_PREFS (
                $COL_KEY TEXT PRIMARY KEY,
                $COL_VALUE TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Initial schema version 1; add migrations here when bumping DB_VERSION.
    }

    @Synchronized
    fun loadApartments(): StoredApartments {
        val apartments = mutableListOf<Apartment>()
        val unreadableNames = mutableListOf<String>()
        readableDatabase.query(
            TABLE_APARTMENTS,
            arrayOf(COL_PAYLOAD),
            null,
            null,
            null,
            null,
            "$COL_UPDATED_AT DESC"
        ).use { cursor ->
            val payloadIdx = cursor.getColumnIndexOrThrow(COL_PAYLOAD)
            while (cursor.moveToNext()) {
                val payload = cursor.getString(payloadIdx)
                runCatching { withElementsOnWalls(json.decodeFromString<Apartment>(payload)) }
                    .onSuccess { apartments.add(it) }
                    .onFailure { unreadableNames.add(nameFromPayload(payload)) }
            }
        }
        return StoredApartments(apartments, unreadableNames)
    }

    /** Older versions could save an element behind the end of its wall, where it was not visible anywhere. */
    private fun withElementsOnWalls(apartment: Apartment): Apartment =
        apartment.copy(rooms = apartment.rooms.map(RoomEditing::clampElementsToWalls))

    private fun nameFromPayload(payload: String): String =
        runCatching { json.parseToJsonElement(payload).jsonObject["name"]?.jsonPrimitive?.contentOrNull }
            .getOrNull()
            .orEmpty()

    @Synchronized
    fun upsertApartment(apartment: Apartment) {
        val values = ContentValues().apply {
            put(COL_ID, apartment.id)
            put(COL_PAYLOAD, json.encodeToString(apartment))
            put(COL_UPDATED_AT, apartment.updatedAtEpochMs)
        }
        writableDatabase.insertWithOnConflict(
            TABLE_APARTMENTS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    @Synchronized
    fun deleteApartment(id: String) {
        writableDatabase.delete(TABLE_APARTMENTS, "$COL_ID = ?", arrayOf(id))
    }

    fun getDisplayUnit(): DisplayUnit =
        DisplayUnit.entries.firstOrNull { it.name == getPref(PREF_DISPLAY_UNIT) } ?: DisplayUnit.METERS

    fun setDisplayUnit(unit: DisplayUnit) = setPref(PREF_DISPLAY_UNIT, unit.name)

    fun isWelcomeSeen(): Boolean = getPref(PREF_WELCOME_SEEN) != null

    fun setWelcomeSeen() = setPref(PREF_WELCOME_SEEN, "1")

    @Synchronized
    private fun getPref(key: String): String? =
        readableDatabase.query(
            TABLE_PREFS,
            arrayOf(COL_VALUE),
            "$COL_KEY = ?",
            arrayOf(key),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(COL_VALUE)) else null
        }

    @Synchronized
    private fun setPref(key: String, value: String) {
        val values = ContentValues().apply {
            put(COL_KEY, key)
            put(COL_VALUE, value)
        }
        writableDatabase.insertWithOnConflict(
            TABLE_PREFS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    companion object {
        private const val DB_NAME = "fotometr.db"
        private const val DB_VERSION = 1

        private const val TABLE_APARTMENTS = "apartments"
        private const val COL_ID = "id"
        private const val COL_PAYLOAD = "payload"
        private const val COL_UPDATED_AT = "updated_at"

        private const val TABLE_PREFS = "prefs"
        private const val COL_KEY = "key"
        private const val COL_VALUE = "value"
        private const val PREF_DISPLAY_UNIT = "display_unit"
        private const val PREF_WELCOME_SEEN = "welcome_seen"
    }
}
