package app.garagelog.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backup file = a .zip holding data.json (every record, plain readable JSON)
 * plus docs/<file> for each attached document.
 */
object Backup {

    private const val FORMAT = "garagelog"
    private const val FORMAT_VERSION = 1
    private const val DATA_ENTRY = "data.json"
    private const val DOCS_PREFIX = "docs/"

    data class Summary(val vehicles: Int, val fuel: Int, val services: Int, val reminders: Int, val documents: Int) {
        override fun toString() =
            "$vehicles vehicles, $fuel fill-ups, $services services, $reminders reminders, $documents documents"
    }

    /** Blocking: call off the main thread. */
    fun write(repo: Repository, out: OutputStream): Summary {
        val vehicles = repo.vehicles()
        val fuel = repo.allFuel()
        val services = repo.allServices()
        val reminders = repo.allReminders()
        val documents = repo.allDocuments()

        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("formatVersion", FORMAT_VERSION)
        root.put("exportedAt", Instant.now().toString())
        root.put("vehicles", JSONArray().apply { vehicles.forEach { put(it.toJson()) } })
        root.put("fuel", JSONArray().apply { fuel.forEach { put(it.toJson()) } })
        root.put("services", JSONArray().apply { services.forEach { put(it.toJson()) } })
        root.put("reminders", JSONArray().apply { reminders.forEach { put(it.toJson()) } })
        root.put("documents", JSONArray().apply { documents.forEach { put(it.toJson()) } })

        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(DATA_ENTRY))
            zip.write(root.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (doc in documents) {
                val f = File(repo.docsDir, doc.fileName)
                if (!f.exists()) continue
                zip.putNextEntry(ZipEntry(DOCS_PREFIX + doc.fileName))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return Summary(vehicles.size, fuel.size, services.size, reminders.size, documents.size)
    }

    /**
     * Blocking: call off the main thread. Replaces everything in the app with the
     * backup's contents. Nothing is changed unless the whole file reads cleanly.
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
            val text = json ?: throw IllegalArgumentException("This isn't a Garage Log backup (no data.json inside).")
            val root = JSONObject(text)
            if (root.optString("format") != FORMAT) {
                throw IllegalArgumentException("This isn't a Garage Log backup.")
            }
            if (root.optInt("formatVersion", 0) > FORMAT_VERSION) {
                throw IllegalArgumentException("This backup was made by a newer version of Garage Log.")
            }

            val vehicles = root.optJSONArray("vehicles").objects().map { it.toVehicle() }
            val fuel = root.optJSONArray("fuel").objects().map { it.toFuel() }
            val services = root.optJSONArray("services").objects().map { it.toService() }
            val reminders = root.optJSONArray("reminders").objects().map { it.toReminder() }
            val documents = root.optJSONArray("documents").objects().map { it.toDocument() }
                .filter { File(staging, it.fileName).exists() }

            repo.replaceAll(vehicles, fuel, services, reminders, documents)

            // Swap the document files only after the database restore succeeded.
            val docsDir = repo.docsDir
            docsDir.listFiles()?.forEach { it.delete() }
            staging.listFiles()?.forEach { f -> f.copyTo(File(docsDir, f.name), overwrite = true) }

            return Summary(vehicles.size, fuel.size, services.size, reminders.size, documents.size)
        } finally {
            staging.deleteRecursively()
        }
    }

    // ---------------- JSON mapping ----------------

    private fun JSONArray?.objects(): List<JSONObject> {
        if (this == null) return emptyList()
        return (0 until length()).map { getJSONObject(it) }
    }

    private fun JSONObject.longOrNull(key: String): Long? = if (isNull(key)) null else getLong(key)
    private fun JSONObject.intOrNull(key: String): Int? = if (isNull(key)) null else getInt(key)
    private fun JSONObject.doubleOrNull(key: String): Double? = if (isNull(key)) null else getDouble(key)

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
        put("date", java.time.LocalDate.ofEpochDay(date).toString())
        put("odometer", odometer)
        put("gallons", gallons)
        put("pricePerGallon", pricePerGallon)
        put("total", total)
        put("fullTank", fullTank)
        put("missedPrevious", missedPrevious)
        put("station", station)
        put("notes", notes)
    }

    private fun JSONObject.toFuel() = FuelEntry(
        id = getLong("id"),
        vehicleId = getLong("vehicleId"),
        date = java.time.LocalDate.parse(getString("date")).toEpochDay(),
        odometer = getDouble("odometer"),
        gallons = getDouble("gallons"),
        pricePerGallon = getDouble("pricePerGallon"),
        total = getDouble("total"),
        fullTank = optBoolean("fullTank", true),
        missedPrevious = optBoolean("missedPrevious", false),
        station = optString("station", ""),
        notes = optString("notes", "")
    )

    private fun ServiceRecord.toJson() = JSONObject().apply {
        put("id", id)
        put("vehicleId", vehicleId)
        put("date", java.time.LocalDate.ofEpochDay(date).toString())
        put("odometer", odometer)
        put("shop", shop)
        put("notes", notes)
        put("items", JSONArray().apply {
            items.forEach { item ->
                put(JSONObject().apply {
                    put("name", item.name)
                    put("cost", item.cost)
                })
            }
        })
    }

    private fun JSONObject.toService() = ServiceRecord(
        id = getLong("id"),
        vehicleId = getLong("vehicleId"),
        date = java.time.LocalDate.parse(getString("date")).toEpochDay(),
        odometer = getDouble("odometer"),
        shop = optString("shop", ""),
        notes = optString("notes", ""),
        items = optJSONArray("items").objects().map {
            ServiceItem(name = it.getString("name"), cost = it.optDouble("cost", 0.0))
        }
    )

    private fun Reminder.toJson() = JSONObject().apply {
        put("id", id)
        put("vehicleId", vehicleId)
        put("title", title)
        put("dueDate", dueDate?.let { java.time.LocalDate.ofEpochDay(it).toString() } ?: JSONObject.NULL)
        put("dueOdometer", dueOdometer ?: JSONObject.NULL)
        put("repeatMonths", repeatMonths ?: JSONObject.NULL)
        put("repeatMiles", repeatMiles ?: JSONObject.NULL)
        put("notes", notes)
    }

    private fun JSONObject.toReminder() = Reminder(
        id = getLong("id"),
        vehicleId = getLong("vehicleId"),
        title = getString("title"),
        dueDate = if (isNull("dueDate")) null else java.time.LocalDate.parse(getString("dueDate")).toEpochDay(),
        dueOdometer = doubleOrNull("dueOdometer"),
        repeatMonths = intOrNull("repeatMonths"),
        repeatMiles = doubleOrNull("repeatMiles"),
        notes = optString("notes", "")
    )

    private fun Document.toJson() = JSONObject().apply {
        put("id", id)
        put("vehicleId", vehicleId)
        put("serviceId", serviceId ?: JSONObject.NULL)
        put("fileName", fileName)
        put("displayName", displayName)
        put("mimeType", mimeType)
        put("addedDate", java.time.LocalDate.ofEpochDay(addedDate).toString())
    }

    private fun JSONObject.toDocument() = Document(
        id = getLong("id"),
        vehicleId = getLong("vehicleId"),
        serviceId = longOrNull("serviceId"),
        fileName = getString("fileName"),
        displayName = optString("displayName", getString("fileName")),
        mimeType = optString("mimeType", "application/octet-stream"),
        addedDate = java.time.LocalDate.parse(getString("addedDate")).toEpochDay()
    )
}
