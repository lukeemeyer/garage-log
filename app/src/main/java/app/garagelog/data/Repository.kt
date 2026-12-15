package app.garagelog.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import java.io.File
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Everything in the app at once; used by backups, restore and import. */
data class Snapshot(
    val vehicles: List<Vehicle>,
    val fuel: List<FuelEntry>,
    val services: List<ServiceRecord>,
    val expenses: List<Expense>,
    val reminders: List<Reminder>,
    val documents: List<Document>,
    val types: List<ItemType>,
    val specs: List<Spec>,
    val stations: List<Station>,
    val readings: List<OdometerReading>
)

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

    private fun q(sql: String, vararg args: Any): Cursor =
        db.rawQuery(sql, args.map { it.toString() }.toTypedArray())

    private inline fun <T> tx(block: (SQLiteDatabase) -> T): T {
        val d = db
        d.beginTransaction()
        try {
            val result = block(d)
            d.setTransactionSuccessful()
            return result
        } finally {
            d.endTransaction()
        }
    }

    // ---------------- Vehicles ----------------

    fun vehicles(): List<Vehicle> = q("SELECT * FROM vehicles ORDER BY name COLLATE NOCASE").mapAll { it.toVehicle() }

    fun vehicle(id: Long): Vehicle? = q("SELECT * FROM vehicles WHERE id = ?", id).mapAll { it.toVehicle() }.firstOrNull()

    fun saveVehicle(v: Vehicle): Long {
        val id = upsert("vehicles", v.id, v.toValues())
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
        q("SELECT * FROM fuel WHERE vehicle_id = ? ORDER BY date DESC, odometer DESC", vehicleId).mapAll { it.toFuel() }

    fun allFuel(): List<FuelEntry> = q("SELECT * FROM fuel ORDER BY id").mapAll { it.toFuel() }

    fun fuelEntry(id: Long): FuelEntry? = q("SELECT * FROM fuel WHERE id = ?", id).mapAll { it.toFuel() }.firstOrNull()

    fun saveFuel(f: FuelEntry): Long {
        val id = upsert("fuel", f.id, f.toValues())
        fillMissingReminderOdometers(f.vehicleId)
        bump()
        return id
    }

    fun deleteFuel(id: Long) {
        db.delete("fuel", "id = ?", arrayOf(id.toString()))
        bump()
    }

    // ---------------- Services ----------------

    fun services(vehicleId: Long): List<ServiceRecord> {
        val records = q(
            "SELECT * FROM services WHERE vehicle_id = ? ORDER BY date DESC, odometer DESC", vehicleId
        ).mapAll { it.toService() }
        val items = q(
            "SELECT i.* FROM service_items i JOIN services s ON s.id = i.service_id WHERE s.vehicle_id = ? ORDER BY i.id",
            vehicleId
        ).mapAll { it.toItem() }.groupBy { it.serviceId }
        return records.map { it.copy(items = items[it.id].orEmpty()) }
    }

    fun allServices(): List<ServiceRecord> {
        val records = q("SELECT * FROM services ORDER BY id").mapAll { it.toService() }
        val items = q("SELECT * FROM service_items ORDER BY id").mapAll { it.toItem() }.groupBy { it.serviceId }
        return records.map { it.copy(items = items[it.id].orEmpty()) }
    }

    fun service(id: Long): ServiceRecord? {
        val record = q("SELECT * FROM services WHERE id = ?", id).mapAll { it.toService() }.firstOrNull() ?: return null
        val items = q("SELECT * FROM service_items WHERE service_id = ? ORDER BY id", id).mapAll { it.toItem() }
        return record.copy(items = items)
    }

    /** Saves the visit and its line items, then resets any reminders for the work done. */
    fun saveService(s: ServiceRecord): Long {
        val serviceTypes = types(TypeKind.SERVICE)
        val items = s.items.map { item ->
            item.copy(typeId = item.typeId ?: serviceTypes.firstOrNull { it.name.equals(item.name.trim(), ignoreCase = true) }?.id)
        }
        val record = s.copy(shopId = s.shopId?.takeIf { station(it) != null } ?: shopIdFor(s.shop))
        val id = tx { d ->
            val newId = upsert("services", s.id, record.toValues())
            d.delete("service_items", "service_id = ?", arrayOf(newId.toString()))
            for (item in items) d.insertOrThrow("service_items", null, item.toValues(newId))
            newId
        }
        items.mapNotNull { it.typeId }.distinct().forEach { completeRemindersFor(s.vehicleId, it, s.date, s.odometer) }
        fillMissingReminderOdometers(s.vehicleId)
        bump()
        return id
    }

    fun deleteService(id: Long) {
        documentsForService(id).forEach { File(docsDir, it.fileName).delete() }
        db.delete("services", "id = ?", arrayOf(id.toString()))
        bump()
    }

    /** Item names typed before that aren't service types, most used first. */
    fun usedItemNames(): List<String> =
        q("SELECT name, COUNT(*) c FROM service_items GROUP BY name COLLATE NOCASE ORDER BY c DESC LIMIT 20")
            .mapAll { it.str("name") }

    // ---------------- Expenses ----------------

    fun expenses(vehicleId: Long): List<Expense> =
        q("SELECT * FROM expenses WHERE vehicle_id = ? ORDER BY date DESC, id DESC", vehicleId).mapAll { it.toExpense() }

    fun allExpenses(): List<Expense> = q("SELECT * FROM expenses ORDER BY id").mapAll { it.toExpense() }

    fun expense(id: Long): Expense? = q("SELECT * FROM expenses WHERE id = ?", id).mapAll { it.toExpense() }.firstOrNull()

    fun saveExpense(e: Expense): Long {
        val typeId = e.typeId ?: types(TypeKind.EXPENSE).firstOrNull { it.name.equals(e.category.trim(), ignoreCase = true) }?.id
        val fixed = e.copy(typeId = typeId)
        val id = upsert("expenses", e.id, fixed.toValues())
        fillMissingReminderOdometers(e.vehicleId)
        bump()
        return id
    }

    fun deleteExpense(id: Long) {
        documentsForExpense(id).forEach { File(docsDir, it.fileName).delete() }
        db.delete("expenses", "id = ?", arrayOf(id.toString()))
        bump()
    }

    // ---------------- Types ----------------

    fun types(kind: TypeKind): List<ItemType> =
        q("SELECT * FROM item_types WHERE kind = ? ORDER BY sort_order, name COLLATE NOCASE", kind.name).mapAll { it.toType() }

    fun allTypes(): List<ItemType> = q("SELECT * FROM item_types ORDER BY id").mapAll { it.toType() }

    fun type(id: Long): ItemType? = q("SELECT * FROM item_types WHERE id = ?", id).mapAll { it.toType() }.firstOrNull()

    fun saveType(t: ItemType): Long {
        val order = if (t.id == 0L) {
            q("SELECT COALESCE(MAX(sort_order), 0) + 1 FROM item_types").use { if (it.moveToFirst()) it.getInt(0) else 0 }
        } else {
            t.sortOrder
        }
        val id = upsert("item_types", t.id, t.copy(sortOrder = order).toValues())
        bump()
        return id
    }

    /** Past records keep their names; they just stop being linked to the type. */
    fun deleteType(id: Long) {
        tx { d ->
            val args = arrayOf(id.toString())
            d.execSQL("UPDATE service_items SET type_id = NULL WHERE type_id = ?", args)
            d.execSQL("UPDATE expenses SET type_id = NULL WHERE type_id = ?", args)
            d.execSQL("UPDATE reminders SET type_id = NULL WHERE type_id = ?", args)
            d.delete("item_types", "id = ?", args)
        }
        bump()
    }

    // ---------------- Reminders ----------------

    fun reminders(vehicleId: Long): List<Reminder> =
        q("SELECT * FROM reminders WHERE vehicle_id = ? ORDER BY id", vehicleId).mapAll { it.toReminder() }

    fun allReminders(): List<Reminder> = q("SELECT * FROM reminders ORDER BY id").mapAll { it.toReminder() }

    fun reminder(id: Long): Reminder? = q("SELECT * FROM reminders WHERE id = ?", id).mapAll { it.toReminder() }.firstOrNull()

    fun saveReminder(r: Reminder): Long {
        val id = upsert("reminders", r.id, r.toValues())
        bump()
        return id
    }

    fun deleteReminder(id: Long) {
        db.delete("reminders", "id = ?", arrayOf(id.toString()))
        bump()
    }

    /**
     * When work of a given type is logged, every reminder for that type on this vehicle
     * counts from the new date and mileage (unless a later one is already recorded).
     * One-time reminders for that type are cleared.
     */
    private fun completeRemindersFor(vehicleId: Long, typeId: Long, date: Long, odometer: Double?) {
        val matching = q("SELECT * FROM reminders WHERE vehicle_id = ? AND type_id = ?", vehicleId, typeId)
            .mapAll { it.toReminder() }
        for (r in matching) {
            val last = r.lastDoneDate
            if (last != null && last > date) continue
            val next = completeReminder(r, date, odometer)
            if (next == null) {
                db.delete("reminders", "id = ?", arrayOf(r.id.toString()))
            } else {
                upsert("reminders", r.id, next.toValues())
            }
        }
    }

    /**
     * Adds a reminder for each type that has a default interval and no reminder yet on
     * this vehicle. Each counts from the last time that work was logged, or from today.
     */
    fun addDefaultReminders(vehicleId: Long): Int {
        val existing = reminders(vehicleId).mapNotNull { it.typeId }.toSet()
        val last = lastDoneByType(vehicleId)
        val odo = currentOdometer(vehicleId)
        var added = 0
        tx {
            for (t in types(TypeKind.SERVICE).filter { it.hasInterval && it.id !in existing }) {
                val base = Reminder(
                    vehicleId = vehicleId,
                    title = t.name,
                    typeId = t.id,
                    intervalMiles = t.intervalMiles,
                    intervalAmount = t.intervalAmount,
                    intervalUnit = t.intervalUnit
                )
                val done = last[t.id]
                val r = withLastDone(base, done?.date ?: today(), done?.odometer?.takeIf { it >= 0 } ?: odo)
                upsert("reminders", 0, r.toValues())
                added++
            }
        }
        bump()
        return added
    }

    /**
     * Mileage-based reminders made before any odometer was recorded (e.g. on a brand-new
     * vehicle) count from the first odometer reading that shows up.
     */
    private fun fillMissingReminderOdometers(vehicleId: Long) {
        val odo = currentOdometer(vehicleId) ?: return
        for (r in reminders(vehicleId)) {
            val miles = r.intervalMiles ?: continue
            if (r.lastDoneOdometer != null || r.dueOdometer != null) continue
            upsert("reminders", r.id, r.copy(lastDoneOdometer = odo, dueOdometer = odo + miles).toValues())
        }
    }

    /** After importing history, move repeating reminders up to the latest logged work. */
    fun refreshRemindersFromHistory(vehicleId: Long) {
        val last = lastDoneByType(vehicleId)
        tx {
            for (r in reminders(vehicleId)) {
                val typeId = r.typeId ?: continue
                val p = last[typeId] ?: continue
                val prev = r.lastDoneDate
                if (!r.repeats || (prev != null && prev >= p.date)) continue
                upsert("reminders", r.id, withLastDone(r, p.date, p.odometer.takeIf { it >= 0 }).toValues())
            }
        }
        bump()
    }

    // ---------------- Documents ----------------

    fun documentsForVehicle(vehicleId: Long): List<Document> =
        q("SELECT * FROM documents WHERE vehicle_id = ? ORDER BY added_date DESC, id DESC", vehicleId).mapAll { it.toDocument() }

    fun documentsForService(serviceId: Long): List<Document> =
        q("SELECT * FROM documents WHERE service_id = ? ORDER BY id", serviceId).mapAll { it.toDocument() }

    fun documentsForExpense(expenseId: Long): List<Document> =
        q("SELECT * FROM documents WHERE expense_id = ? ORDER BY id", expenseId).mapAll { it.toDocument() }

    fun allDocuments(): List<Document> = q("SELECT * FROM documents ORDER BY id").mapAll { it.toDocument() }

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

    // ---------------- Specs ----------------

    fun specs(vehicleId: Long): List<Spec> =
        q("SELECT * FROM specs WHERE vehicle_id = ? ORDER BY sort_order, id", vehicleId).mapAll { it.toSpec() }

    fun allSpecs(): List<Spec> = q("SELECT * FROM specs ORDER BY id").mapAll { it.toSpec() }

    /** Replaces this vehicle's specs. Blank values are dropped. */
    fun saveSpecs(vehicleId: Long, specs: List<Spec>) {
        tx { d ->
            d.delete("specs", "vehicle_id = ?", arrayOf(vehicleId.toString()))
            specs.filter { it.value.isNotBlank() && it.label.isNotBlank() }.forEachIndexed { i, s ->
                d.insertOrThrow("specs", null, s.copy(vehicleId = vehicleId, sortOrder = i).toValues())
            }
        }
        bump()
    }

    /** Fills in only the specs that are still empty (used by the VIN lookup). */
    fun mergeSpecs(vehicleId: Long, found: List<Spec>) {
        val current = specs(vehicleId)
        val have = current.map { it.label.lowercase() }.toSet()
        val added = found.filter { it.label.lowercase() !in have && it.value.isNotBlank() }
        if (added.isNotEmpty()) saveSpecs(vehicleId, current + added)
    }

    // ---------------- Stations and shops ----------------

    /** Saved gas stations, or saved service shops with [PlaceKind.SHOP]. */
    fun stations(kind: PlaceKind = PlaceKind.FUEL): List<Station> =
        q("SELECT * FROM stations WHERE kind = ? ORDER BY name COLLATE NOCASE", kind.name).mapAll { it.toStation() }

    fun allStations(): List<Station> = q("SELECT * FROM stations ORDER BY id").mapAll { it.toStation() }

    fun station(id: Long): Station? = q("SELECT * FROM stations WHERE id = ?", id).mapAll { it.toStation() }.firstOrNull()

    /**
     * Saves a station or shop, reusing a saved one of the same kind with the same map id,
     * or the same name nearby. A shop typed by hand (no location) reuses a saved shop
     * of that name; one picked on the map fills in a hand-typed one's location.
     */
    fun saveStation(s: Station): Long {
        if (s.id == 0L) {
            val same = stations(s.kind)
            val dup = same.firstOrNull { s.osmId.isNotBlank() && it.osmId == s.osmId }
                ?: same.firstOrNull { other ->
                    other.name.equals(s.name, ignoreCase = true) && distanceTo(other, s.latitude, s.longitude)?.let { it < 75.0 } == true
                }
                ?: same.takeIf { s.kind == PlaceKind.SHOP }?.firstOrNull { other ->
                    other.name.equals(s.name.trim(), ignoreCase = true) && (s.latitude == null || other.latitude == null)
                }
            if (dup != null) {
                if (s.latitude == null && dup.latitude != null) return dup.id
                upsert("stations", dup.id, s.copy(id = dup.id).toValues())
                bump()
                return dup.id
            }
        }
        val id = upsert("stations", s.id, s.toValues())
        bump()
        return id
    }

    fun deleteStation(id: Long) {
        db.execSQL("UPDATE fuel SET station_id = NULL WHERE station_id = ?", arrayOf(id.toString()))
        db.execSQL("UPDATE services SET shop_id = NULL WHERE shop_id = ?", arrayOf(id.toString()))
        db.delete("stations", "id = ?", arrayOf(id.toString()))
        bump()
    }

    /**
     * The saved shop for a name typed on a service, saving it as a new shop if needed.
     * Null for a blank name or "Did it myself".
     */
    fun shopIdFor(name: String): Long? {
        val n = name.trim()
        if (n.isBlank() || Shops.isDiy(n)) return null
        return stations(PlaceKind.SHOP).firstOrNull { it.name.equals(n, ignoreCase = true) }?.id
            ?: saveStation(Station(name = n, kind = PlaceKind.SHOP))
    }

    /** Turns shop names on services into saved shops and links them (old backups). */
    fun linkShopsByName() {
        tx { d -> Schema.SHOPS_FROM_NAMES.forEach { d.execSQL(it) } }
        bump()
    }

    /** Closest saved gas station within [maxMeters], with its distance. */
    fun nearestStation(lat: Double, lon: Double, maxMeters: Double): Pair<Station, Double>? =
        stations(PlaceKind.FUEL).mapNotNull { s -> distanceTo(s, lat, lon)?.let { s to it } }
            .filter { it.second <= maxMeters }
            .minByOrNull { it.second }

    // ---------------- Odometer readings ----------------

    fun readings(vehicleId: Long): List<OdometerReading> =
        q("SELECT * FROM odometer_readings WHERE vehicle_id = ? ORDER BY date DESC, id DESC", vehicleId).mapAll { it.toReading() }

    fun allReadings(): List<OdometerReading> = q("SELECT * FROM odometer_readings ORDER BY id").mapAll { it.toReading() }

    fun addReading(r: OdometerReading): Long {
        val id = db.insertOrThrow("odometer_readings", null, r.toValues())
        fillMissingReminderOdometers(r.vehicleId)
        bump()
        return id
    }

    fun deleteReading(id: Long) {
        db.delete("odometer_readings", "id = ?", arrayOf(id.toString()))
        bump()
    }

    // ---------------- Odometer ----------------

    /** Highest odometer reading in any record for the vehicle, or null if none. */
    fun currentOdometer(vehicleId: Long): Double? =
        q(
            "SELECT MAX(o) FROM (" +
                "SELECT odometer o FROM fuel WHERE vehicle_id = ?1 " +
                "UNION ALL SELECT odometer o FROM services WHERE vehicle_id = ?1 " +
                "UNION ALL SELECT odometer o FROM expenses WHERE vehicle_id = ?1 AND odometer IS NOT NULL " +
                "UNION ALL SELECT odometer o FROM odometer_readings WHERE vehicle_id = ?1)",
            vehicleId
        ).use { if (it.moveToFirst() && !it.isNull(0)) it.getDouble(0) else null }

    /** Every dated odometer value for the vehicle, except the record being edited. */
    fun odometerPoints(vehicleId: Long, excludeTable: String? = null, excludeId: Long = 0): List<OdoPoint> {
        val out = mutableListOf<OdoPoint>()
        for (table in listOf("fuel", "services", "expenses", "odometer_readings")) {
            q("SELECT id, date, odometer FROM $table WHERE vehicle_id = ? AND odometer IS NOT NULL", vehicleId).use { c ->
                while (c.moveToNext()) {
                    if (table == excludeTable && c.getLong(0) == excludeId) continue
                    out.add(OdoPoint(c.getLong(1), c.getDouble(2)))
                }
            }
        }
        return out
    }

    /** When each type of work or expense was last logged for this vehicle. */
    fun lastDoneByType(vehicleId: Long): Map<Long, OdoPoint> {
        val out = HashMap<Long, OdoPoint>()
        fun offer(typeId: Long, p: OdoPoint) {
            val cur = out[typeId]
            if (cur == null || p.date > cur.date || (p.date == cur.date && p.odometer > cur.odometer)) out[typeId] = p
        }
        q(
            "SELECT i.type_id, s.date, s.odometer FROM service_items i JOIN services s ON s.id = i.service_id " +
                "WHERE s.vehicle_id = ? AND i.type_id IS NOT NULL",
            vehicleId
        ).use { c -> while (c.moveToNext()) offer(c.getLong(0), OdoPoint(c.getLong(1), c.getDouble(2))) }
        q(
            "SELECT type_id, date, odometer FROM expenses WHERE vehicle_id = ? AND type_id IS NOT NULL",
            vehicleId
        ).use { c ->
            while (c.moveToNext()) offer(c.getLong(0), OdoPoint(c.getLong(1), if (c.isNull(2)) -1.0 else c.getDouble(2)))
        }
        return out
    }

    // ---------------- Snapshot / restore ----------------

    fun snapshot() = Snapshot(
        vehicles = vehicles(),
        fuel = allFuel(),
        services = allServices(),
        expenses = allExpenses(),
        reminders = allReminders(),
        documents = allDocuments(),
        types = allTypes(),
        specs = allSpecs(),
        stations = allStations(),
        readings = allReadings()
    )

    /** Replaces every table's contents in one transaction. Used by backup restore. */
    fun replaceAll(s: Snapshot) {
        tx { d ->
            for (t in GarageDb.TABLES_CHILD_FIRST) d.delete(t, null, null)
            d.delete("sqlite_sequence", null, null)
            val types = s.types.ifEmpty { DefaultTypes.ALL.mapIndexed { i, t -> t.copy(id = (i + 1).toLong()) } }
            for (t in types) d.insertOrThrow("item_types", null, t.toValues().withId(t.id))
            for (st in s.stations) d.insertOrThrow("stations", null, st.toValues().withId(st.id))
            for (v in s.vehicles) d.insertOrThrow("vehicles", null, v.toValues().withId(v.id))
            for (sv in s.services) {
                d.insertOrThrow("services", null, sv.toValues().withId(sv.id))
                for (item in sv.items) d.insertOrThrow("service_items", null, item.toValues(sv.id))
            }
            for (e in s.expenses) d.insertOrThrow("expenses", null, e.toValues().withId(e.id))
            for (f in s.fuel) d.insertOrThrow("fuel", null, f.toValues().withId(f.id))
            for (r in s.reminders) d.insertOrThrow("reminders", null, r.toValues().withId(r.id))
            for (doc in s.documents) d.insertOrThrow("documents", null, doc.toValues().withId(doc.id))
            for (sp in s.specs) d.insertOrThrow("specs", null, sp.toValues().withId(sp.id))
            for (rd in s.readings) d.insertOrThrow("odometer_readings", null, rd.toValues().withId(rd.id))
        }
        bump()
    }

    /** Links service items and reminders to types by matching names (old backups). */
    fun relinkTypesByName() {
        tx { d -> Schema.V2_LINK.forEach { d.execSQL(it) } }
        bump()
    }

    data class ImportResult(val added: Int, val duplicates: Int)

    /**
     * Adds records in bulk (Drivvo import); ids are assigned fresh. Records already in the
     * app (same vehicle, date and odometer, or same date, category and amount for an
     * expense without one) are skipped, so importing the same file twice is harmless.
     */
    fun importRecords(fuel: List<FuelEntry>, services: List<ServiceRecord>, expenses: List<Expense>, readings: List<OdometerReading>): ImportResult {
        var added = 0
        var dupes = 0
        val vehicleIds = (fuel.map { it.vehicleId } + services.map { it.vehicleId } +
            expenses.map { it.vehicleId } + readings.map { it.vehicleId }).distinct()
        tx { d ->
            val haveFuel = HashSet<String>()
            val haveService = HashSet<String>()
            val haveExpense = HashSet<String>()
            val haveReading = HashSet<String>()
            for (v in vehicleIds) {
                this@Repository.fuel(v).forEach { haveFuel.add(odoKey(v, it.date, it.odometer)) }
                this@Repository.services(v).forEach { haveService.add(odoKey(v, it.date, it.odometer)) }
                this@Repository.expenses(v).forEach { haveExpense.add(expenseKey(it)) }
                this@Repository.readings(v).forEach { haveReading.add(odoKey(v, it.date, it.odometer)) }
            }
            for (f in fuel) {
                if (!haveFuel.add(odoKey(f.vehicleId, f.date, f.odometer))) { dupes++; continue }
                d.insertOrThrow("fuel", null, f.toValues()); added++
            }
            for (s in services) {
                if (!haveService.add(odoKey(s.vehicleId, s.date, s.odometer))) { dupes++; continue }
                val sid = d.insertOrThrow("services", null, s.copy(shopId = s.shopId ?: shopIdFor(s.shop)).toValues())
                for (item in s.items) d.insertOrThrow("service_items", null, item.toValues(sid))
                added++
            }
            for (e in expenses) {
                if (!haveExpense.add(expenseKey(e))) { dupes++; continue }
                d.insertOrThrow("expenses", null, e.toValues()); added++
            }
            for (r in readings) {
                if (!haveReading.add(odoKey(r.vehicleId, r.date, r.odometer))) { dupes++; continue }
                d.insertOrThrow("odometer_readings", null, r.toValues()); added++
            }
        }
        vehicleIds.forEach { fillMissingReminderOdometers(it) }
        bump()
        return ImportResult(added, dupes)
    }

    private fun odoKey(vehicleId: Long, date: Long, odometer: Double) = "$vehicleId|$date|${Round.odometer(odometer)}"

    private fun expenseKey(e: Expense) =
        "${e.vehicleId}|${e.date}|${e.odometer?.let { Round.odometer(it) }}|${e.category.trim().lowercase()}|${Round.money(e.amount)}"

    // ---------------- Internals ----------------

    private fun upsert(table: String, id: Long, cv: ContentValues): Long =
        if (id == 0L) {
            db.insertOrThrow(table, null, cv)
        } else {
            db.update(table, cv, "id = ?", arrayOf(id.toString()))
            id
        }

    private fun ContentValues.withId(id: Long): ContentValues = apply { put("id", id) }

    private fun ContentValues.putOrNull(key: String, value: Any?) {
        when (value) {
            null -> putNull(key)
            is Long -> put(key, value)
            is Int -> put(key, value)
            is Double -> put(key, value)
            is String -> put(key, value)
            is Boolean -> put(key, if (value) 1 else 0)
            else -> put(key, value.toString())
        }
    }

    private fun Vehicle.toValues() = ContentValues().apply {
        put("name", name)
        putOrNull("year", year)
        put("make", make)
        put("model", model)
        put("plate", plate)
        put("vin", vin)
        put("notes", notes)
    }

    private fun FuelEntry.toValues() = ContentValues().apply {
        put("vehicle_id", vehicleId)
        put("date", date)
        put("odometer", Round.odometer(odometer))
        put("gallons", Round.gallons(gallons))
        put("price", Round.price(pricePerGallon))
        put("total", Round.money(total))
        put("full_tank", if (fullTank) 1 else 0)
        put("missed_previous", if (missedPrevious) 1 else 0)
        put("station", station)
        putOrNull("station_id", stationId)
        put("notes", notes)
    }

    private fun ServiceRecord.toValues() = ContentValues().apply {
        put("vehicle_id", vehicleId)
        put("date", date)
        put("odometer", Round.odometer(odometer))
        put("shop", shop)
        putOrNull("shop_id", shopId)
        put("notes", notes)
    }

    private fun ServiceItem.toValues(serviceId: Long) = ContentValues().apply {
        put("service_id", serviceId)
        put("name", name)
        put("cost", Round.money(cost))
        putOrNull("type_id", typeId)
    }

    private fun Expense.toValues() = ContentValues().apply {
        put("vehicle_id", vehicleId)
        put("date", date)
        putOrNull("odometer", odometer?.let { Round.odometer(it) })
        putOrNull("type_id", typeId)
        put("category", category)
        put("amount", Round.money(amount))
        put("notes", notes)
    }

    private fun ItemType.toValues() = ContentValues().apply {
        put("kind", kind.name)
        put("name", name)
        putOrNull("interval_miles", intervalMiles)
        putOrNull("interval_amount", intervalAmount)
        putOrNull("interval_unit", intervalUnit?.name)
        put("sort_order", sortOrder)
    }

    private fun Reminder.toValues() = ContentValues().apply {
        put("vehicle_id", vehicleId)
        put("title", title)
        putOrNull("type_id", typeId)
        putOrNull("repeat_miles", intervalMiles)
        putOrNull("interval_amount", intervalAmount)
        putOrNull("interval_unit", intervalUnit?.name)
        putOrNull("last_done_date", lastDoneDate)
        putOrNull("last_done_odometer", lastDoneOdometer?.let { Round.odometer(it) })
        putOrNull("due_date", dueDate)
        putOrNull("due_odometer", dueOdometer?.let { Round.odometer(it) })
        put("notes", notes)
        put("alert", alert.name)
    }

    private fun Document.toValues() = ContentValues().apply {
        put("vehicle_id", vehicleId)
        putOrNull("service_id", serviceId)
        putOrNull("expense_id", expenseId)
        put("file_name", fileName)
        put("display_name", displayName)
        put("mime_type", mimeType)
        put("added_date", addedDate)
    }

    private fun Spec.toValues() = ContentValues().apply {
        put("vehicle_id", vehicleId)
        put("section", section)
        put("label", label)
        put("value", value)
        put("sort_order", sortOrder)
    }

    private fun Station.toValues() = ContentValues().apply {
        put("name", name)
        put("brand", brand)
        put("address", address)
        putOrNull("latitude", latitude)
        putOrNull("longitude", longitude)
        put("osm_id", osmId)
        put("kind", kind.name)
    }

    private fun OdometerReading.toValues() = ContentValues().apply {
        put("vehicle_id", vehicleId)
        put("date", date)
        put("odometer", Round.odometer(odometer))
    }
}

/** Distance in meters (haversine), or null if the station has no location. */
fun distanceTo(s: Station, lat: Double?, lon: Double?): Double? {
    val sLat = s.latitude ?: return null
    val sLon = s.longitude ?: return null
    if (lat == null || lon == null) return null
    return distanceMeters(sLat, sLon, lat, lon)
}

fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
    return r * 2 * atan2(sqrt(a), sqrt(1 - a))
}

private fun Cursor.toVehicle() = Vehicle(
    id = long("id"),
    name = str("name"),
    year = intOrNull("year"),
    make = str("make"),
    model = str("model"),
    plate = str("plate"),
    vin = str("vin"),
    notes = str("notes")
)

private fun Cursor.toFuel() = FuelEntry(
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
    stationId = longOrNull("station_id"),
    notes = str("notes")
)

private fun Cursor.toService() = ServiceRecord(
    id = long("id"),
    vehicleId = long("vehicle_id"),
    date = long("date"),
    odometer = dbl("odometer"),
    shop = str("shop"),
    notes = str("notes"),
    shopId = longOrNull("shop_id")
)

private fun Cursor.toItem() = ServiceItem(
    id = long("id"),
    serviceId = long("service_id"),
    name = str("name"),
    cost = dbl("cost"),
    typeId = longOrNull("type_id")
)

private fun Cursor.toExpense() = Expense(
    id = long("id"),
    vehicleId = long("vehicle_id"),
    date = long("date"),
    odometer = dblOrNull("odometer"),
    typeId = longOrNull("type_id"),
    category = str("category"),
    amount = dbl("amount"),
    notes = str("notes")
)

private fun unitOf(s: String): IntervalUnit? = IntervalUnit.values().firstOrNull { it.name == s }

private fun Cursor.toType() = ItemType(
    id = long("id"),
    kind = if (str("kind") == TypeKind.EXPENSE.name) TypeKind.EXPENSE else TypeKind.SERVICE,
    name = str("name"),
    intervalMiles = dblOrNull("interval_miles"),
    intervalAmount = intOrNull("interval_amount"),
    intervalUnit = unitOf(str("interval_unit")),
    sortOrder = int("sort_order")
)

private fun Cursor.toReminder() = Reminder(
    id = long("id"),
    vehicleId = long("vehicle_id"),
    title = str("title"),
    typeId = longOrNull("type_id"),
    intervalMiles = dblOrNull("repeat_miles"),
    intervalAmount = intOrNull("interval_amount"),
    intervalUnit = unitOf(str("interval_unit")),
    lastDoneDate = longOrNull("last_done_date"),
    lastDoneOdometer = dblOrNull("last_done_odometer"),
    dueDate = longOrNull("due_date"),
    dueOdometer = dblOrNull("due_odometer"),
    notes = str("notes"),
    alert = AlertFrequency.of(str("alert"))
)

private fun Cursor.toDocument() = Document(
    id = long("id"),
    vehicleId = long("vehicle_id"),
    serviceId = longOrNull("service_id"),
    expenseId = longOrNull("expense_id"),
    fileName = str("file_name"),
    displayName = str("display_name"),
    mimeType = str("mime_type"),
    addedDate = long("added_date")
)

private fun Cursor.toSpec() = Spec(
    id = long("id"),
    vehicleId = long("vehicle_id"),
    section = str("section"),
    label = str("label"),
    value = str("value"),
    sortOrder = int("sort_order")
)

private fun Cursor.toStation() = Station(
    id = long("id"),
    name = str("name"),
    brand = str("brand"),
    address = str("address"),
    latitude = dblOrNull("latitude"),
    longitude = dblOrNull("longitude"),
    osmId = str("osm_id"),
    kind = placeKind(str("kind"))
)

private fun placeKind(s: String) = PlaceKind.entries.firstOrNull { it.name == s } ?: PlaceKind.FUEL

private fun Cursor.toReading() = OdometerReading(
    id = long("id"),
    vehicleId = long("vehicle_id"),
    date = long("date"),
    odometer = dbl("odometer")
)
