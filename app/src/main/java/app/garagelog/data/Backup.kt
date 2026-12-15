package app.garagelog.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backup file = a .zip holding data.json (every record, plain readable JSON)
 * plus docs/<file> for each attached document.
 */
object Backup {

    private const val FORMAT = "glovebox"
    private val ACCEPTED_FORMATS = setOf("glovebox", "garagelog")
    private const val FORMAT_VERSION = 3
    private const val DATA_ENTRY = "data.json"
    private const val DOCS_PREFIX = "docs/"

    data class Summary(
        val vehicles: Int,
        val fuel: Int,
        val services: Int,
        val expenses: Int,
        val reminders: Int,
        val documents: Int
    ) {
        override fun toString() =
            "$vehicles vehicles, $fuel fill-ups, $services services, $expenses expenses, " +
                "$reminders reminders, $documents documents"
    }

    private fun Snapshot.summary() =
        Summary(vehicles.size, fuel.size, services.size, expenses.size, reminders.size, documents.size)

    /** Blocking: call off the main thread. */
    fun write(repo: Repository, out: OutputStream): Summary {
        val s = repo.snapshot()
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("formatVersion", FORMAT_VERSION)
        root.put("exportedAt", Instant.now().toString())
        root.put("vehicles", JSONArray().apply { s.vehicles.forEach { put(it.toJson()) } })
        root.put("fuel", JSONArray().apply { s.fuel.forEach { put(it.toJson()) } })
        root.put("services", JSONArray().apply { s.services.forEach { put(it.toJson()) } })
        root.put("expenses", JSONArray().apply { s.expenses.forEach { put(it.toJson()) } })
        root.put("reminders", JSONArray().apply { s.reminders.forEach { put(it.toJson()) } })
        root.put("documents", JSONArray().apply { s.documents.forEach { put(it.toJson()) } })
        root.put("types", JSONArray().apply { s.types.forEach { put(it.toJson()) } })
        root.put("specs", JSONArray().apply { s.specs.forEach { put(it.toJson()) } })
        root.put("stations", JSONArray().apply { s.stations.forEach { put(it.toJson()) } })
        root.put("odometerReadings", JSONArray().apply { s.readings.forEach { put(it.toJson()) } })

        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(DATA_ENTRY))
            zip.write(root.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (doc in s.documents) {
                val f = File(repo.docsDir, doc.fileName)
                if (!f.exists()) continue
                zip.putNextEntry(ZipEntry(DOCS_PREFIX + doc.fileName))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return s.summary()
    }

    /**
     * Blocking: call off the main thread. Replaces everything in the app with the
     * backup's contents. Nothing is changed unless the whole file reads cleanly.
     * Reads backups from Garage Log 1.0 too.
     */
    fun restore(repo: Repository, input: InputStream, cacheDir: File): Summary {
        val staging = File(cacheDir, "restore_staging").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            var json: String? = null
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    when {
                        entry.isDirectory -> Unit
                        name == DATA_ENTRY -> json = zip.readBytes().toString(Charsets.UTF_8)
                        name.startsWith(DOCS_PREFIX) -> {
                            val fileName = name.removePrefix(DOCS_PREFIX)
                            // Refuse anything that tries to escape the docs folder.
                            if (fileName.isNotBlank() && !fileName.contains('/') &&
                                !fileName.contains('\\') && !fileName.contains("..")
                            ) {
                                File(staging, fileName).outputStream().use { zip.copyTo(it) }
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            val text = json ?: throw IllegalArgumentException("This isn't a Glovebox backup (no data.json inside).")
            val root = JSONObject(text)
            if (root.optString("format") !in ACCEPTED_FORMATS) {
                throw IllegalArgumentException("This isn't a Glovebox backup.")
            }
            val version = root.optInt("formatVersion", 1)
            if (version > FORMAT_VERSION) {
                throw IllegalArgumentException("This backup was made by a newer version of Glovebox.")
            }

            val snapshot = Snapshot(
                vehicles = root.optJSONArray("vehicles").objects().map { it.toVehicle() },
                fuel = root.optJSONArray("fuel").objects().map { it.toFuel() },
                services = root.optJSONArray("services").objects().map { it.toService() },
                expenses = root.optJSONArray("expenses").objects().map { it.toExpense() },
                reminders = root.optJSONArray("reminders").objects().map { it.toReminder() },
                documents = root.optJSONArray("documents").objects().map { it.toDocument() }
                    .filter { File(staging, it.fileName).exists() },
                types = root.optJSONArray("types").objects().map { it.toType() },
                specs = root.optJSONArray("specs").objects().map { it.toSpec() },
                stations = root.optJSONArray("stations").objects().map { it.toStation() },
                readings = root.optJSONArray("odometerReadings").objects().map { it.toReading() }
            )

            repo.replaceAll(snapshot)
            if (version < 2) repo.relinkTypesByName()
            if (version < 3) repo.linkShopsByName()

            // Swap the document files only after the database restore succeeded.
            val docsDir = repo.docsDir
            docsDir.listFiles()?.forEach { it.delete() }
            staging.listFiles()?.forEach { f -> f.copyTo(File(docsDir, f.name), overwrite = true) }

            return snapshot.summary()
        } finally {
            staging.deleteRecursively()
        }
    }

    // ---------------- JSON helpers ----------------

    internal fun JSONArray?.objects(): List<JSONObject> {
        if (this == null) return emptyList()
        return (0 until length()).map { getJSONObject(it) }
    }

    private fun JSONObject.longOrNull(key: String): Long? = if (isNull(key)) null else getLong(key)
    private fun JSONObject.intOrNull(key: String): Int? = if (isNull(key)) null else getInt(key)
    private fun JSONObject.doubleOrNull(key: String): Double? = if (isNull(key)) null else getDouble(key)
    private fun JSONObject.dayOrNull(key: String): Long? =
        if (isNull(key)) null else LocalDate.parse(getString(key)).toEpochDay()
    private fun JSONObject.day(key: String): Long = LocalDate.parse(getString(key)).toEpochDay()
    private fun dayText(epochDay: Long?): Any = epochDay?.let { LocalDate.ofEpochDay(it).toString() } ?: JSONObject.NULL
    private fun unit(s: String?): IntervalUnit? = IntervalUnit.values().firstOrNull { it.name == s }

    // ---------------- Mapping ----------------

    private fun Vehicle.toJson() = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("year", year ?: JSONObject.NULL)
        put("make", make)
        put("model", model)
        put("plate", plate)
        put("vin", vin)
        put("notes", notes)
    }

    private fun JSONObject.toVehicle() = Vehicle(
        id = getLong("id"),
        name = getString("name"),
        year = intOrNull("year"),
        make = optString("make", ""),
        model = optString("model", ""),
        plate = optString("plate", ""),
        vin = optString("vin", ""),
        notes = optString("notes", "")
    )

    private fun FuelEntry.toJson() = JSONObject().apply {
        put("id", id)
        put("vehicleId", vehicleId)
        put("date", dayText(date))
        put("odometer", odometer)
        put("gallons", gallons)
        put("pricePerGallon", pricePerGallon)
        put("total", total)
        put("fullTank", fullTank)
        put("missedPrevious", missedPrevious)
        put("station", station)
        put("stationId", stationId ?: JSONObject.NULL)
        put("notes", notes)
    }

    private fun JSONObject.toFuel() = FuelEntry(
        id = getLong("id"),
        vehicleId = getLong("vehicleId"),
        date = day("date"),
        odometer = getDouble("odometer"),
        gallons = getDouble("gallons"),
        pricePerGallon = getDouble("pricePerGallon"),
        total = getDouble("total"),
        fullTank = optBoolean("fullTank", true),
        missedPrevious = optBoolean("missedPrevious", false),
        station = optString("station", ""),
        stationId = longOrNull("stationId"),
        notes = optString("notes", "")
    )

    private fun ServiceRecord.toJson() = JSONObject().apply {
        put("id", id)
        put("vehicleId", vehicleId)
        put("date", dayText(date))
        put("odometer", odometer)
        put("shop", shop)
        put("shopId", shopId ?: JSONObject.NULL)
        put("notes", notes)
        put("items", JSONArray().apply {
            items.forEach { item ->
                put(JSONObject().apply {
                    put("name", item.name)
                    put("cost", item.cost)
                    put("typeId", item.typeId ?: JSONObject.NULL)
                })
            }
        })
    }

    private fun JSONObject.toService() = ServiceRecord(
        id = getLong("id"),
        vehicleId = getLong("vehicleId"),
        date = day("date"),
        odometer = getDouble("odometer"),
        shop = optString("shop", ""),
        notes = optString("notes", ""),
        items = optJSONArray("items").objects().map {
            ServiceItem(name = it.getString("name"), cost = it.optDouble("cost", 0.0), typeId = it.longOrNull("typeId"))
        },
        shopId = longOrNull("shopId")
    )

    private fun Expense.toJson() = JSONObject().apply {
        put("id", id)
        put("vehicleId", vehicleId)
        put("date", dayText(date))
        put("odometer", odometer ?: JSONObject.NULL)
        put("typeId", typeId ?: JSONObject.NULL)
        put("category", category)
        put("amount", amount)
        put("notes", notes)
    }

    private fun JSONObject.toExpense() = Expense(
        id = getLong("id"),
        vehicleId = getLong("vehicleId"),
        date = day("date"),
        odometer = doubleOrNull("odometer"),
        typeId = longOrNull("typeId"),
        category = getString("category"),
        amount = getDouble("amount"),
        notes = optString("notes", "")
    )

    private fun Reminder.toJson() = JSONObject().apply {
        put("id", id)
        put("vehicleId", vehicleId)
        put("title", title)
        put("typeId", typeId ?: JSONObject.NULL)
        put("intervalMiles", intervalMiles ?: JSONObject.NULL)
        put("intervalAmount", intervalAmount ?: JSONObject.NULL)
        put("intervalUnit", intervalUnit?.name ?: JSONObject.NULL)
        put("lastDoneDate", dayText(lastDoneDate))
        put("lastDoneOdometer", lastDoneOdometer ?: JSONObject.NULL)
        put("dueDate", dayText(dueDate))
        put("dueOdometer", dueOdometer ?: JSONObject.NULL)
        put("notes", notes)
        put("alert", alert.name)
    }

    private fun JSONObject.toReminder(): Reminder {
        // Version 1 stored "repeatMonths" and "repeatMiles".
        val legacyMonths = intOrNull("repeatMonths")
        return Reminder(
            id = getLong("id"),
            vehicleId = getLong("vehicleId"),
            title = getString("title"),
            typeId = longOrNull("typeId"),
            intervalMiles = doubleOrNull("intervalMiles") ?: doubleOrNull("repeatMiles"),
            intervalAmount = intOrNull("intervalAmount") ?: legacyMonths,
            intervalUnit = unit(optString("intervalUnit", "")) ?: if (legacyMonths != null) IntervalUnit.MONTH else null,
            lastDoneDate = dayOrNull("lastDoneDate"),
            lastDoneOdometer = doubleOrNull("lastDoneOdometer"),
            dueDate = dayOrNull("dueDate"),
            dueOdometer = doubleOrNull("dueOdometer"),
            notes = optString("notes", ""),
            // Optional: older backups don't have it (every day, as before).
            alert = AlertFrequency.of(optString("alert", ""))
        )
    }

    private fun Document.toJson() = JSONObject().apply {
        put("id", id)
        put("vehicleId", vehicleId)
        put("serviceId", serviceId ?: JSONObject.NULL)
        put("expenseId", expenseId ?: JSONObject.NULL)
        put("fileName", fileName)
        put("displayName", displayName)
        put("mimeType", mimeType)
        put("addedDate", dayText(addedDate))
    }

    private fun JSONObject.toDocument() = Document(
        id = getLong("id"),
        vehicleId = getLong("vehicleId"),
        serviceId = longOrNull("serviceId"),
        expenseId = longOrNull("expenseId"),
        fileName = getString("fileName"),
        displayName = optString("displayName", getString("fileName")),
        mimeType = optString("mimeType", "application/octet-stream"),
        addedDate = day("addedDate")
    )

    private fun ItemType.toJson() = JSONObject().apply {
        put("id", id)
        put("kind", kind.name)
        put("name", name)
        put("intervalMiles", intervalMiles ?: JSONObject.NULL)
        put("intervalAmount", intervalAmount ?: JSONObject.NULL)
        put("intervalUnit", intervalUnit?.name ?: JSONObject.NULL)
        put("sortOrder", sortOrder)
    }

    private fun JSONObject.toType() = ItemType(
        id = getLong("id"),
        kind = if (optString("kind") == TypeKind.EXPENSE.name) TypeKind.EXPENSE else TypeKind.SERVICE,
        name = getString("name"),
        intervalMiles = doubleOrNull("intervalMiles"),
        intervalAmount = intOrNull("intervalAmount"),
        intervalUnit = unit(optString("intervalUnit", "")),
        sortOrder = optInt("sortOrder", 0)
    )

    private fun Spec.toJson() = JSONObject().apply {
        put("id", id)
        put("vehicleId", vehicleId)
        put("section", section)
        put("label", label)
        put("value", value)
        put("sortOrder", sortOrder)
    }

    private fun JSONObject.toSpec() = Spec(
        id = getLong("id"),
        vehicleId = getLong("vehicleId"),
        section = optString("section", SpecFields.CUSTOM_SECTION),
        label = getString("label"),
        value = getString("value"),
        sortOrder = optInt("sortOrder", 0)
    )

    private fun Station.toJson() = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("brand", brand)
        put("address", address)
        put("latitude", latitude ?: JSONObject.NULL)
        put("longitude", longitude ?: JSONObject.NULL)
        put("osmId", osmId)
        put("kind", kind.name)
    }

    private fun JSONObject.toStation() = Station(
        id = getLong("id"),
        name = getString("name"),
        brand = optString("brand", ""),
        address = optString("address", ""),
        latitude = doubleOrNull("latitude"),
        longitude = doubleOrNull("longitude"),
        osmId = optString("osmId", ""),
        kind = PlaceKind.entries.firstOrNull { it.name == optString("kind") } ?: PlaceKind.FUEL
    )

    private fun OdometerReading.toJson() = JSONObject().apply {
        put("id", id)
        put("vehicleId", vehicleId)
        put("date", dayText(date))
        put("odometer", odometer)
    }

    private fun JSONObject.toReading() = OdometerReading(
        id = getLong("id"),
        vehicleId = getLong("vehicleId"),
        date = day("date"),
        odometer = getDouble("odometer")
    )
}
