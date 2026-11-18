package app.garagelog.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import java.io.File

/**
 * All reads and writes go through here. The data set is small (one person's cars),
 * so queries are simple and synchronous.
 */
class Repository(private val context: Context) {

    private val helper = GarageDb(context)
    private val db: SQLiteDatabase get() = helper.writableDatabase
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Bumped after every write; screens re-read when it changes. */
    val revision = mutableIntStateOf(0)

    fun bump() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            revision.intValue = revision.intValue + 1
        } else {
            mainHandler.post { revision.intValue = revision.intValue + 1 }
        }
    }

    val docsDir: File
        get() = File(context.filesDir, "docs").apply { mkdirs() }

    // ---------------- Vehicles ----------------

    fun vehicles(): List<Vehicle> =
        db.rawQuery("SELECT * FROM vehicles ORDER BY name COLLATE NOCASE", null).mapAll { it.toVehicle() }

    fun vehicle(id: Long): Vehicle? =
        db.rawQuery("SELECT * FROM vehicles WHERE id = ?", arrayOf(id.toString()))
            .mapAll { it.toVehicle() }.firstOrNull()

    fun saveVehicle(v: Vehicle): Long {
        val cv = ContentValues().apply {
            put("name", v.name)
            if (v.year == null) putNull("year") else put("year", v.year)
            put("make", v.make)
            put("model", v.model)
            put("plate", v.plate)
            put("vin", v.vin)
            put("notes", v.notes)
        }
        val id = upsert("vehicles", v.id, cv)
        bump()
        return id
    }

    fun deleteVehicle(id: Long) {
        documentsForVehicle(id).forEach { File(docsDir, it.fileName).delete() }
        db.delete("vehicles", "id = ?", arrayOf(id.toString()))
        bump()
    }

    // ---------------- Fuel ----------------

    fun fuel(vehicleId: Long): List<FuelEntry> =
        db.rawQuery(
            "SELECT * FROM fuel WHERE vehicle_id = ? ORDER BY date DESC, odometer DESC",
            arrayOf(vehicleId.toString())
        ).mapAll { it.toFuel() }

    fun allFuel(): List<FuelEntry> =
        db.rawQuery("SELECT * FROM fuel ORDER BY id", null).mapAll { it.toFuel() }

    fun fuelEntry(id: Long): FuelEntry? =
        db.rawQuery("SELECT * FROM fuel WHERE id = ?", arrayOf(id.toString()))
            .mapAll { it.toFuel() }.firstOrNull()

    fun saveFuel(f: FuelEntry): Long {
        val id = upsert("fuel", f.id, f.toValues())
        bump()
        return id
    }

    fun deleteFuel(id: Long) {
        db.delete("fuel", "id = ?", arrayOf(id.toString()))
        bump()
    }

    // ---------------- Services ----------------

    fun services(vehicleId: Long): List<ServiceRecord> {
        val records = db.rawQuery(
            "SELECT * FROM services WHERE vehicle_id = ? ORDER BY date DESC, odometer DESC",
            arrayOf(vehicleId.toString())
        ).mapAll { it.toService() }
        val items = db.rawQuery(
            "SELECT i.* FROM service_items i JOIN services s ON s.id = i.service_id " +
                "WHERE s.vehicle_id = ? ORDER BY i.id",
            arrayOf(vehicleId.toString())
        ).mapAll { it.toItem() }.groupBy { it.serviceId }
        return records.map { it.copy(items = items[it.id].orEmpty()) }
    }

    fun allServices(): List<ServiceRecord> {
        val records = db.rawQuery("SELECT * FROM services ORDER BY id", null).mapAll { it.toService() }
        val items = db.rawQuery("SELECT * FROM service_items ORDER BY id", null)
            .mapAll { it.toItem() }.groupBy { it.serviceId }
        return records.map { it.copy(items = items[it.id].orEmpty()) }
    }

    fun service(id: Long): ServiceRecord? {
        val record = db.rawQuery("SELECT * FROM services WHERE id = ?", arrayOf(id.toString()))
            .mapAll { it.toService() }.firstOrNull() ?: return null
        val items = db.rawQuery(
            "SELECT * FROM service_items WHERE service_id = ? ORDER BY id",
            arrayOf(id.toString())
        ).mapAll { it.toItem() }
        return record.copy(items = items)
    }

    fun saveService(s: ServiceRecord): Long {
        val d = db
        d.beginTransaction()
        var id = s.id
        try {
            val cv = ContentValues().apply {
                put("vehicle_id", s.vehicleId)
                put("date", s.date)
                put("odometer", s.odometer)
                put("shop", s.shop)
                put("notes", s.notes)
            }
            id = upsert("services", s.id, cv)
            d.delete("service_items", "service_id = ?", arrayOf(id.toString()))
            for (item in s.items) {
                d.insertOrThrow("service_items", null, ContentValues().apply {
                    put("service_id", id)
                    put("name", item.name)
                    put("cost", item.cost)
                })
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
        bump()
        return id
    }

    fun deleteService(id: Long) {
        documentsForService(id).forEach { File(docsDir, it.fileName).delete() }
        db.delete("services", "id = ?", arrayOf(id.toString()))
        bump()
    }

    /** Item names used before, most frequent first, for quick-pick suggestions. */
    fun usedItemNames(): List<String> =
        db.rawQuery(
            "SELECT name, COUNT(*) c FROM service_items GROUP BY name COLLATE NOCASE ORDER BY c DESC LIMIT 20",
            null
        ).mapAll { it.str("name") }

    // ---------------- Reminders ----------------

    fun reminders(vehicleId: Long): List<Reminder> =
        db.rawQuery(
            "SELECT * FROM reminders WHERE vehicle_id = ? ORDER BY id",
            arrayOf(vehicleId.toString())
        ).mapAll { it.toReminder() }

    fun allReminders(): List<Reminder> =
        db.rawQuery("SELECT * FROM reminders ORDER BY id", null).mapAll { it.toReminder() }

    fun reminder(id: Long): Reminder? =
        db.rawQuery("SELECT * FROM reminders WHERE id = ?", arrayOf(id.toString()))
            .mapAll { it.toReminder() }.firstOrNull()

    fun saveReminder(r: Reminder): Long {
        val cv = ContentValues().apply {
            put("vehicle_id", r.vehicleId)
            put("title", r.title)
            if (r.dueDate == null) putNull("due_date") else put("due_date", r.dueDate)
            if (r.dueOdometer == null) putNull("due_odometer") else put("due_odometer", r.dueOdometer)
            if (r.repeatMonths == null) putNull("repeat_months") else put("repeat_months", r.repeatMonths)
            if (r.repeatMiles == null) putNull("repeat_miles") else put("repeat_miles", r.repeatMiles)
            put("notes", r.notes)
        }
        val id = upsert("reminders", r.id, cv)
        bump()
        return id
    }

    fun deleteReminder(id: Long) {
        db.delete("reminders", "id = ?", arrayOf(id.toString()))
        bump()
    }

    // ---------------- Documents ----------------

    fun documentsForVehicle(vehicleId: Long): List<Document> =
        db.rawQuery(
            "SELECT * FROM documents WHERE vehicle_id = ? ORDER BY added_date DESC, id DESC",
            arrayOf(vehicleId.toString())
        ).mapAll { it.toDocument() }

    fun documentsForService(serviceId: Long): List<Document> =
        db.rawQuery(
            "SELECT * FROM documents WHERE service_id = ? ORDER BY id",
            arrayOf(serviceId.toString())
        ).mapAll { it.toDocument() }

    fun allDocuments(): List<Document> =
        db.rawQuery("SELECT * FROM documents ORDER BY id", null).mapAll { it.toDocument() }

    fun addDocument(doc: Document): Long {
        val id = db.insertOrThrow("documents", null, doc.toValues())
        bump()
        return id
    }

    fun deleteDocument(doc: Document) {
        File(docsDir, doc.fileName).delete()
        db.delete("documents", "id = ?", arrayOf(doc.id.toString()))
        bump()
    }

    // ---------------- Odometer ----------------

    /** Highest odometer reading seen in fuel or service records, or null if none. */
    fun currentOdometer(vehicleId: Long): Double? {
        val c = db.rawQuery(
            "SELECT MAX(o) FROM (SELECT odometer o FROM fuel WHERE vehicle_id = ? " +
                "UNION ALL SELECT odometer o FROM services WHERE vehicle_id = ?)",
            arrayOf(vehicleId.toString(), vehicleId.toString())
        )
        return c.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getDouble(0) else null
        }
    }

    // ---------------- Restore support ----------------

    /** Replaces every table's contents in one transaction. Used by backup restore. */
    fun replaceAll(
        vehicles: List<Vehicle>,
        fuel: List<FuelEntry>,
        services: List<ServiceRecord>,
        reminders: List<Reminder>,
        documents: List<Document>
    ) {
        val d = db
        d.beginTransaction()
        try {
            for (t in GarageDb.TABLES_CHILD_FIRST) d.delete(t, null, null)
            d.delete("sqlite_sequence", null, null)
            for (v in vehicles) {
                d.insertOrThrow("vehicles", null, ContentValues().apply {
                    put("id", v.id)
                    put("name", v.name)
                    if (v.year == null) putNull("year") else put("year", v.year)
                    put("make", v.make)
                    put("model", v.model)
                    put("plate", v.plate)
                    put("vin", v.vin)
                    put("notes", v.notes)
                })
            }
            for (s in services) {
                d.insertOrThrow("services", null, ContentValues().apply {
                    put("id", s.id)
                    put("vehicle_id", s.vehicleId)
                    put("date", s.date)
                    put("odometer", s.odometer)
                    put("shop", s.shop)
                    put("notes", s.notes)
                })
                for (item in s.items) {
                    d.insertOrThrow("service_items", null, ContentValues().apply {
                        put("service_id", s.id)
                        put("name", item.name)
                        put("cost", item.cost)
                    })
                }
            }
            for (f in fuel) {
                d.insertOrThrow("fuel", null, f.toValues().apply { put("id", f.id) })
            }
            for (r in reminders) {
                d.insertOrThrow("reminders", null, ContentValues().apply {
                    put("id", r.id)
                    put("vehicle_id", r.vehicleId)
                    put("title", r.title)
                    if (r.dueDate == null) putNull("due_date") else put("due_date", r.dueDate)
                    if (r.dueOdometer == null) putNull("due_odometer") else put("due_odometer", r.dueOdometer)
                    if (r.repeatMonths == null) putNull("repeat_months") else put("repeat_months", r.repeatMonths)
                    if (r.repeatMiles == null) putNull("repeat_miles") else put("repeat_miles", r.repeatMiles)
                    put("notes", r.notes)
                })
            }
            for (doc in documents) {
                d.insertOrThrow("documents", null, doc.toValues().apply { put("id", doc.id) })
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
        bump()
    }

    // ---------------- Internals ----------------

    private fun upsert(table: String, id: Long, cv: ContentValues): Long =
        if (id == 0L) {
            db.insertOrThrow(table, null, cv)
        } else {
            db.update(table, cv, "id = ?", arrayOf(id.toString()))
            id
        }

    private fun FuelEntry.toValues() = ContentValues().apply {
        put("vehicle_id", vehicleId)
        put("date", date)
        put("odometer", odometer)
        put("gallons", gallons)
        put("price", pricePerGallon)
        put("total", total)
        put("full_tank", if (fullTank) 1 else 0)
        put("missed_previous", if (missedPrevious) 1 else 0)
        put("station", station)
        put("notes", notes)
    }

    private fun Document.toValues() = ContentValues().apply {
        put("vehicle_id", vehicleId)
        if (serviceId == null) putNull("service_id") else put("service_id", serviceId)
        put("file_name", fileName)
        put("display_name", displayName)
        put("mime_type", mimeType)
        put("added_date", addedDate)
    }
}

private fun android.database.Cursor.toVehicle() = Vehicle(
    id = long("id"),
    name = str("name"),
    year = intOrNull("year"),
    make = str("make"),
    model = str("model"),
    plate = str("plate"),
    vin = str("vin"),
    notes = str("notes")
)

private fun android.database.Cursor.toFuel() = FuelEntry(
    id = long("id"),
    vehicleId = long("vehicle_id"),
    date = long("date"),
    odometer = dbl("odometer"),
    gallons = dbl("gallons"),
    pricePerGallon = dbl("price"),
    total = dbl("total"),
    fullTank = bool("full_tank"),
    missedPrevious = bool("missed_previous"),
    station = str("station"),
    notes = str("notes")
)

private fun android.database.Cursor.toService() = ServiceRecord(
    id = long("id"),
    vehicleId = long("vehicle_id"),
    date = long("date"),
    odometer = dbl("odometer"),
    shop = str("shop"),
    notes = str("notes")
)

private fun android.database.Cursor.toItem() = ServiceItem(
    id = long("id"),
    serviceId = long("service_id"),
    name = str("name"),
    cost = dbl("cost")
)

private fun android.database.Cursor.toReminder() = Reminder(
    id = long("id"),
    vehicleId = long("vehicle_id"),
    title = str("title"),
    dueDate = longOrNull("due_date"),
    dueOdometer = dblOrNull("due_odometer"),
    repeatMonths = intOrNull("repeat_months"),
    repeatMiles = dblOrNull("repeat_miles"),
    notes = str("notes")
)

private fun android.database.Cursor.toDocument() = Document(
    id = long("id"),
    vehicleId = long("vehicle_id"),
    serviceId = longOrNull("service_id"),
    fileName = str("file_name"),
    displayName = str("display_name"),
    mimeType = str("mime_type"),
    addedDate = long("added_date")
)
