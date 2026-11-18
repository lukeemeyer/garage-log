package app.garagelog.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class GarageDb(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE vehicles (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                year INTEGER,
                make TEXT NOT NULL DEFAULT '',
                model TEXT NOT NULL DEFAULT '',
                plate TEXT NOT NULL DEFAULT '',
                vin TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE fuel (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
                date INTEGER NOT NULL,
                odometer REAL NOT NULL,
                gallons REAL NOT NULL,
                price REAL NOT NULL,
                total REAL NOT NULL,
                full_tank INTEGER NOT NULL DEFAULT 1,
                missed_previous INTEGER NOT NULL DEFAULT 0,
                station TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE services (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
                date INTEGER NOT NULL,
                odometer REAL NOT NULL,
                shop TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE service_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                service_id INTEGER NOT NULL REFERENCES services(id) ON DELETE CASCADE,
                name TEXT NOT NULL,
                cost REAL NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE reminders (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
                title TEXT NOT NULL,
                due_date INTEGER,
                due_odometer REAL,
                repeat_months INTEGER,
                repeat_miles REAL,
                notes TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE documents (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
                service_id INTEGER REFERENCES services(id) ON DELETE CASCADE,
                file_name TEXT NOT NULL,
                display_name TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                added_date INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_fuel_vehicle ON fuel(vehicle_id)")
        db.execSQL("CREATE INDEX idx_services_vehicle ON services(vehicle_id)")
        db.execSQL("CREATE INDEX idx_items_service ON service_items(service_id)")
        db.execSQL("CREATE INDEX idx_reminders_vehicle ON reminders(vehicle_id)")
        db.execSQL("CREATE INDEX idx_documents_vehicle ON documents(vehicle_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 is the first schema. Future schema changes go here as ALTER TABLE steps.
    }

    companion object {
        const val NAME = "garage.db"
        const val VERSION = 1

        /** Child tables first, so deletes never trip a foreign key. */
        val TABLES_CHILD_FIRST = listOf(
            "documents", "service_items", "reminders", "fuel", "services", "vehicles"
        )
    }
}

// ---- Cursor helpers ----

internal fun Cursor.str(col: String): String {
    val i = getColumnIndexOrThrow(col)
    return if (isNull(i)) "" else getString(i)
}

internal fun Cursor.long(col: String): Long = getLong(getColumnIndexOrThrow(col))

internal fun Cursor.longOrNull(col: String): Long? {
    val i = getColumnIndexOrThrow(col)
    return if (isNull(i)) null else getLong(i)
}

internal fun Cursor.int(col: String): Int = getInt(getColumnIndexOrThrow(col))

internal fun Cursor.intOrNull(col: String): Int? {
    val i = getColumnIndexOrThrow(col)
    return if (isNull(i)) null else getInt(i)
}

internal fun Cursor.dbl(col: String): Double = getDouble(getColumnIndexOrThrow(col))

internal fun Cursor.dblOrNull(col: String): Double? {
    val i = getColumnIndexOrThrow(col)
    return if (isNull(i)) null else getDouble(i)
}

internal fun Cursor.bool(col: String): Boolean = getInt(getColumnIndexOrThrow(col)) != 0

internal inline fun <T> Cursor.mapAll(block: (Cursor) -> T): List<T> {
    val out = ArrayList<T>(count.coerceAtLeast(0))
    use {
        while (moveToNext()) out.add(block(this))
    }
    return out
}
