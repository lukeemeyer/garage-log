package app.garagelog.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Schema history:
 *  v1 — vehicles, fuel, services, service_items, reminders, documents
 *  v2 — item types (service + expense), expenses, specs, stations, odometer readings,
 *       interval-based reminders.
 *  v3 — reminders are for services only (expense categories lose their intervals).
 *  v4 — numbers rounded to the decimals the app keeps; "Vehicle purchase" category.
 *  v5 — saved places get a kind (gas station or service shop); services link to a shop.
 *  v6 — each reminder says how often it notifies while overdue (default every day).
 *  A fresh install runs v1 then every upgrade step, so a new database and an upgraded
 *  one always end up identical.
 */
class GarageDb(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        Schema.V1.forEach { db.execSQL(it) }
        onUpgrade(db, 1, VERSION)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            Schema.V2.forEach { db.execSQL(it) }
            for (t in DefaultTypes.ALL) {
                db.execSQL(
                    "INSERT INTO item_types (kind, name, interval_miles, interval_amount, interval_unit, sort_order) " +
                        "VALUES (?, ?, ?, ?, ?, ?)",
                    arrayOf<Any?>(t.kind.name, t.name, t.intervalMiles, t.intervalAmount, t.intervalUnit?.name, t.sortOrder)
                )
            }
            Schema.V2_LINK.forEach { db.execSQL(it) }
        }
        if (oldVersion < 3) {
            Schema.V3.forEach { db.execSQL(it) }
        }
        if (oldVersion < 4) {
            Schema.V4.forEach { db.execSQL(it) }
        }
        if (oldVersion < 5) {
            Schema.V5.forEach { db.execSQL(it) }
            Schema.SHOPS_FROM_NAMES.forEach { db.execSQL(it) }
        }
        if (oldVersion < 6) {
            Schema.V6.forEach { db.execSQL(it) }
        }
    }

    companion object {
        const val NAME = "garage.db"
        const val VERSION = 6

        /** Child tables first, so deletes never trip a foreign key. */
        val TABLES_CHILD_FIRST = listOf(
            "documents", "service_items", "reminders", "fuel", "services", "expenses",
            "specs", "odometer_readings", "vehicles", "stations", "item_types"
        )
    }
}

/** Plain SQL, kept separate so it can be tested outside Android. */
object Schema {
    val V1 = listOf(
        """CREATE TABLE vehicles (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            year INTEGER,
            make TEXT NOT NULL DEFAULT '',
            model TEXT NOT NULL DEFAULT '',
            plate TEXT NOT NULL DEFAULT '',
            vin TEXT NOT NULL DEFAULT '',
            notes TEXT NOT NULL DEFAULT ''
        )""",
        """CREATE TABLE fuel (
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
        )""",
        """CREATE TABLE services (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
            date INTEGER NOT NULL,
            odometer REAL NOT NULL,
            shop TEXT NOT NULL DEFAULT '',
            notes TEXT NOT NULL DEFAULT ''
        )""",
        """CREATE TABLE service_items (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            service_id INTEGER NOT NULL REFERENCES services(id) ON DELETE CASCADE,
            name TEXT NOT NULL,
            cost REAL NOT NULL
        )""",
        """CREATE TABLE reminders (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
            title TEXT NOT NULL,
            due_date INTEGER,
            due_odometer REAL,
            repeat_months INTEGER,
            repeat_miles REAL,
            notes TEXT NOT NULL DEFAULT ''
        )""",
        """CREATE TABLE documents (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
            service_id INTEGER REFERENCES services(id) ON DELETE CASCADE,
            file_name TEXT NOT NULL,
            display_name TEXT NOT NULL,
            mime_type TEXT NOT NULL,
            added_date INTEGER NOT NULL
        )""",
        "CREATE INDEX idx_fuel_vehicle ON fuel(vehicle_id)",
        "CREATE INDEX idx_services_vehicle ON services(vehicle_id)",
        "CREATE INDEX idx_items_service ON service_items(service_id)",
        "CREATE INDEX idx_reminders_vehicle ON reminders(vehicle_id)",
        "CREATE INDEX idx_documents_vehicle ON documents(vehicle_id)"
    )

    val V2 = listOf(
        """CREATE TABLE item_types (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            kind TEXT NOT NULL,
            name TEXT NOT NULL,
            interval_miles REAL,
            interval_amount INTEGER,
            interval_unit TEXT,
            sort_order INTEGER NOT NULL DEFAULT 0
        )""",
        """CREATE TABLE expenses (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
            date INTEGER NOT NULL,
            odometer REAL,
            type_id INTEGER,
            category TEXT NOT NULL,
            amount REAL NOT NULL,
            notes TEXT NOT NULL DEFAULT ''
        )""",
        """CREATE TABLE specs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
            section TEXT NOT NULL,
            label TEXT NOT NULL,
            value TEXT NOT NULL,
            sort_order INTEGER NOT NULL DEFAULT 0
        )""",
        """CREATE TABLE stations (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            brand TEXT NOT NULL DEFAULT '',
            address TEXT NOT NULL DEFAULT '',
            latitude REAL,
            longitude REAL,
            osm_id TEXT NOT NULL DEFAULT ''
        )""",
        """CREATE TABLE odometer_readings (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            vehicle_id INTEGER NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
            date INTEGER NOT NULL,
            odometer REAL NOT NULL
        )""",
        "ALTER TABLE fuel ADD COLUMN station_id INTEGER",
        "ALTER TABLE service_items ADD COLUMN type_id INTEGER",
        "ALTER TABLE reminders ADD COLUMN type_id INTEGER",
        "ALTER TABLE reminders ADD COLUMN interval_amount INTEGER",
        "ALTER TABLE reminders ADD COLUMN interval_unit TEXT",
        "ALTER TABLE reminders ADD COLUMN last_done_date INTEGER",
        "ALTER TABLE reminders ADD COLUMN last_done_odometer REAL",
        "ALTER TABLE documents ADD COLUMN expense_id INTEGER REFERENCES expenses(id) ON DELETE CASCADE",
        "CREATE INDEX idx_expenses_vehicle ON expenses(vehicle_id)",
        "CREATE INDEX idx_specs_vehicle ON specs(vehicle_id)",
        "CREATE INDEX idx_readings_vehicle ON odometer_readings(vehicle_id)",
        // v1 repeat-by-months becomes a month interval.
        "UPDATE reminders SET interval_amount = repeat_months, interval_unit = 'MONTH' WHERE repeat_months IS NOT NULL"
    )

    val V3 = listOf(
        "DELETE FROM reminders WHERE type_id IN (SELECT id FROM item_types WHERE kind = 'EXPENSE')",
        "UPDATE item_types SET interval_miles = NULL, interval_amount = NULL, interval_unit = NULL WHERE kind = 'EXPENSE'"
    )

    /**
     * Fewer decimals (price 2, gallons 3, odometer 1, money 2), Drivvo's "Gas Station"
     * placeholder cleared, and a "Vehicle purchase" category that isn't a running cost.
     */
    val V4 = listOf(
        "UPDATE fuel SET odometer = round(odometer, 1), gallons = round(gallons, 3), price = round(price, 2), total = round(total, 2)",
        "UPDATE services SET odometer = round(odometer, 1)",
        "UPDATE service_items SET cost = round(cost, 2)",
        "UPDATE expenses SET amount = round(amount, 2), odometer = round(odometer, 1) WHERE odometer IS NOT NULL",
        "UPDATE expenses SET amount = round(amount, 2) WHERE odometer IS NULL",
        "UPDATE odometer_readings SET odometer = round(odometer, 1)",
        "UPDATE reminders SET due_odometer = round(due_odometer, 1) WHERE due_odometer IS NOT NULL",
        "UPDATE reminders SET last_done_odometer = round(last_done_odometer, 1) WHERE last_done_odometer IS NOT NULL",
        "UPDATE fuel SET station = '' WHERE station_id IS NULL AND lower(trim(station)) IN ('gas station', 'gas stations')",
        """INSERT INTO item_types (kind, name, sort_order)
            SELECT 'EXPENSE', 'Vehicle purchase', COALESCE((SELECT MAX(sort_order) FROM item_types), 0) + 1
            WHERE NOT EXISTS (SELECT 1 FROM item_types WHERE kind = 'EXPENSE'
                AND lower(trim(name)) IN ('vehicle purchase', 'purchase', 'car purchase', 'purchase price'))"""
    )

    /** Saved places become gas stations or shops; services remember which shop. */
    val V5 = listOf(
        "ALTER TABLE stations ADD COLUMN kind TEXT NOT NULL DEFAULT 'FUEL'",
        "ALTER TABLE services ADD COLUMN shop_id INTEGER"
    )

    /** How often each reminder notifies while overdue (AlertFrequency name). */
    val V6 = listOf(
        "ALTER TABLE reminders ADD COLUMN alert TEXT NOT NULL DEFAULT 'DAILY'"
    )

    private val DIY_SQL =Shops.DIY_NAMES.joinToString(", ") { "'$it'" }

    /**
     * Shop names already typed on services become saved shops (one per name, ignoring
     * case and "Did it myself"), and those services are linked to them.
     */
    val SHOPS_FROM_NAMES = listOf(
        """INSERT INTO stations (name, kind)
            SELECT MIN(trim(s.shop)), 'SHOP' FROM services s
            WHERE s.shop_id IS NULL AND trim(s.shop) <> '' AND lower(trim(s.shop)) NOT IN ($DIY_SQL)
              AND NOT EXISTS (SELECT 1 FROM stations st WHERE st.kind = 'SHOP' AND lower(st.name) = lower(trim(s.shop)))
            GROUP BY lower(trim(s.shop))""",
        """UPDATE services SET shop_id = (
            SELECT MIN(st.id) FROM stations st WHERE st.kind = 'SHOP' AND lower(st.name) = lower(trim(services.shop))
        ) WHERE shop_id IS NULL AND trim(shop) <> ''"""
    )

    /** Runs after the default types are seeded: links existing records to types by name. */
    val V2_LINK = listOf(
        """UPDATE service_items SET type_id = (
            SELECT t.id FROM item_types t WHERE t.kind = 'SERVICE' AND lower(t.name) = lower(trim(service_items.name))
        )""",
        """UPDATE reminders SET type_id = (
            SELECT t.id FROM item_types t WHERE lower(t.name) = lower(trim(reminders.title)) ORDER BY t.kind DESC LIMIT 1
        )"""
    )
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
