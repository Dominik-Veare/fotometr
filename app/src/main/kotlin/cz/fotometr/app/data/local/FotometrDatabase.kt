package cz.fotometr.app.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class LoadApartmentsResult(
    val apartments: List<Apartment>,
    val corruptedCount: Int
)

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
    fun loadAllApartments(): LoadApartmentsResult {
        val result = mutableListOf<Apartment>()
        var corruptedCount = 0
        readableDatabase.query(
            TABLE_APARTMENTS,
            arrayOf(COL_ID, COL_PAYLOAD),
            null,
            null,
            null,
            null,
            "$COL_UPDATED_AT DESC"
        ).use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(COL_ID)
            val payloadIdx = cursor.getColumnIndexOrThrow(COL_PAYLOAD)
            while (cursor.moveToNext()) {
                val rowId = cursor.getString(idIdx)
                val payload = cursor.getString(payloadIdx)
                runCatching { json.decodeFromString<Apartment>(payload) }
                    .onSuccess { result.add(it) }
                    .onFailure { err ->
                        corruptedCount++
                        Log.e(TAG, "Failed to deserialize apartment row '$rowId'", err)
                    }
            }
        }
        return LoadApartmentsResult(result, corruptedCount)
    }

    @Synchronized
    fun getAllApartments(): List<Apartment> = loadAllApartments().apartments

    @Synchronized
    fun getApartment(id: String): Apartment? {
        readableDatabase.query(
            TABLE_APARTMENTS,
            arrayOf(COL_PAYLOAD),
            "$COL_ID = ?",
            arrayOf(id),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val payload = cursor.getString(cursor.getColumnIndexOrThrow(COL_PAYLOAD))
                return runCatching { json.decodeFromString<Apartment>(payload) }.getOrNull()
            }
        }
        return null
    }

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

    @Synchronized
    fun getDisplayUnit(): DisplayUnit {
        readableDatabase.query(
            TABLE_PREFS,
            arrayOf(COL_VALUE),
            "$COL_KEY = ?",
            arrayOf(PREF_DISPLAY_UNIT),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val raw = cursor.getString(cursor.getColumnIndexOrThrow(COL_VALUE))
                return runCatching { DisplayUnit.valueOf(raw) }.getOrDefault(DisplayUnit.METERS)
            }
        }
        return DisplayUnit.METERS
    }

    @Synchronized
    fun setDisplayUnit(unit: DisplayUnit) {
        val values = ContentValues().apply {
            put(COL_KEY, PREF_DISPLAY_UNIT)
            put(COL_VALUE, unit.name)
        }
        writableDatabase.insertWithOnConflict(
            TABLE_PREFS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    @Synchronized
    fun getFreeExportsUsed(): Int {
        readableDatabase.query(
            TABLE_PREFS,
            arrayOf(COL_VALUE),
            "$COL_KEY = ?",
            arrayOf(PREF_FREE_EXPORTS_USED),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getString(cursor.getColumnIndexOrThrow(COL_VALUE)).toIntOrNull()?.coerceAtLeast(0) ?: 0
            }
        }
        return 0
    }

    @Synchronized
    fun setFreeExportsUsed(count: Int) {
        val safeCount = count.coerceAtLeast(0)
        val values = ContentValues().apply {
            put(COL_KEY, PREF_FREE_EXPORTS_USED)
            put(COL_VALUE, safeCount.toString())
        }
        writableDatabase.insertWithOnConflict(
            TABLE_PREFS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    @Synchronized
    fun getHasSeenWelcome(): Boolean {
        readableDatabase.query(
            TABLE_PREFS,
            arrayOf(COL_VALUE),
            "$COL_KEY = ?",
            arrayOf(PREF_HAS_SEEN_WELCOME),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getString(cursor.getColumnIndexOrThrow(COL_VALUE)) == "true"
            }
        }
        return false
    }

    @Synchronized
    fun setHasSeenWelcome(seen: Boolean) {
        val values = ContentValues().apply {
            put(COL_KEY, PREF_HAS_SEEN_WELCOME)
            put(COL_VALUE, seen.toString())
        }
        writableDatabase.insertWithOnConflict(
            TABLE_PREFS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    companion object {
        private const val TAG = "FotometrDatabase"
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
        private const val PREF_FREE_EXPORTS_USED = "free_exports_used"
        private const val PREF_HAS_SEEN_WELCOME = "has_seen_welcome"
    }
}
