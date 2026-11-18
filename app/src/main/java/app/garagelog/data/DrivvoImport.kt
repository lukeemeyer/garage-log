package app.garagelog.data

import java.time.LocalDate

/**
 * Reads the CSV that Drivvo's "Export to CSV" writes (one vehicle per file).
 *
 * The file has sections such as `##Refuelling`, `##Expense`, `##Service`, `##Reading`.
 * Each section starts with a header row in the app's language, so columns are read by
 * position, matching the order Drivvo writes them in. Values are quoted, dates look like
 * `2024-05-01 08:30:00`, and numbers use a dot for decimals.
 */
object DrivvoImport {

    data class Fill(
        val date: Long,
        val odometer: Double,
        val gallons: Double,
        val total: Double,
        val pricePerGallon: Double,
        val fullTank: Boolean,
        val station: String,
        val notes: String
    )

    data class ServiceVisit(
        val date: Long,
        val odometer: Double,
        val shop: String,
        val notes: String,
        val items: List<Pair<String, Double>>
    )

    data class ExpenseLine(
        val date: Long,
        val odometer: Double?,
        val category: String,
        val amount: Double,
        val notes: String
    )

    data class Reading(val date: Long, val odometer: Double)

    data class Parsed(
        val fills: List<Fill>,
        val services: List<ServiceVisit>,
        val expenses: List<ExpenseLine>,
        val readings: List<Reading>,
        val skippedRows: Int
    ) {
        val isEmpty: Boolean get() = fills.isEmpty() && services.isEmpty() && expenses.isEmpty() && readings.isEmpty()
        override fun toString() = buildList {
            add("${fills.size} fill-ups")
            add("${services.size} services")
            add("${expenses.size} expenses")
            if (readings.isNotEmpty()) add("${readings.size} odometer readings")
        }.joinToString(", ")
    }

    /** Drivvo fills this in when no station was chosen. */
    private val PLACEHOLDER_STATIONS = setOf("gas station", "gas stations", "posto de combustível")

    private val YES = setOf("yes", "y", "sim", "si", "sí", "oui", "ja", "true", "1", "s")

    fun parse(text: String): Parsed {
        val rows = csvRows(text.removePrefix("﻿"))
        val fills = mutableListOf<Fill>()
        val serviceLines = mutableListOf<List<String>>()
        val expenses = mutableListOf<ExpenseLine>()
        val readings = mutableListOf<Reading>()
        var skipped = 0

        var section: String? = null
        var expectHeader = false
        for (row in rows) {
            val first = row.firstOrNull()?.trim().orEmpty()
            if (row.size <= 1 && first.startsWith("##")) {
                section = first.removePrefix("##").trim().lowercase()
                expectHeader = true
                continue
            }
            if (row.all { it.isBlank() }) {
                section = null
                continue
            }
            if (expectHeader) {
                expectHeader = false
                continue
            }
            try {
                when (section) {
                    "refuelling", "refueling" -> fills.add(fillFrom(row))
                    "service" -> serviceLines.add(row)
                    "expense" -> expenses.add(expenseFrom(row))
                    "reading" -> readings.add(Reading(date(row.col(1)), num(row.col(0)) ?: error("no odometer")))
                    else -> Unit // Route, Income and anything else aren't imported.
                }
            } catch (e: Exception) {
                skipped++
            }
        }
        return Parsed(fills, groupServices(serviceLines), expenses, readings, skipped)
    }

    private fun fillFrom(r: List<String>): Fill {
        val odo = num(r.col(0)) ?: error("no odometer")
        // Up to three fuels per fill-up: (price, total, volume, full) at 3..6, 8..11, 13..16.
        var gallons = 0.0
        var total = 0.0
        for (base in intArrayOf(3, 8, 13)) {
            gallons += num(r.col(base + 2)) ?: 0.0
            total += num(r.col(base + 1)) ?: 0.0
        }
        val price1 = num(r.col(3))
        if (total == 0.0 && price1 != null) total = price1 * gallons
        if (gallons <= 0.0) error("no volume")
        val notes = listOf(r.col(27), r.col(25)).filter { it.isNotBlank() }.joinToString(" · ")
        return Fill(
            date = date(r.col(1)),
            odometer = odo,
            gallons = gallons,
            total = total,
            pricePerGallon = if (gallons > 0) total / gallons else (price1 ?: 0.0),
            fullTank = r.col(6).trim().lowercase() in YES,
            station = r.col(23).trim().takeUnless { it.lowercase() in PLACEHOLDER_STATIONS }.orEmpty(),
            notes = notes
        )
    }

    private fun expenseFrom(r: List<String>): ExpenseLine {
        val notes = listOf(r.col(9), r.col(4), r.col(8)).filter { it.isNotBlank() }.joinToString(" · ")
        return ExpenseLine(
            date = date(r.col(1)),
            odometer = num(r.col(0))?.takeIf { it > 0.0 },
            category = r.col(3).trim().ifBlank { "Other" },
            amount = num(r.col(2)) ?: 0.0,
            notes = notes
        )
    }

    /** Drivvo writes one row per line item; rows from the same visit are merged back. */
    private fun groupServices(lines: List<List<String>>): List<ServiceVisit> {
        val visits = LinkedHashMap<String, MutableList<List<String>>>()
        for (r in lines) {
            val key = listOf(r.col(0), r.col(1), r.col(4), r.col(7), r.col(8)).joinToString("\u0001")
            visits.getOrPut(key) { mutableListOf() }.add(r)
        }
        return visits.values.mapNotNull { rows ->
            val r = rows.first()
            val odo = num(r.col(0)) ?: return@mapNotNull null
            val d = runCatching { date(r.col(1)) }.getOrNull() ?: return@mapNotNull null
            ServiceVisit(
                date = d,
                odometer = odo,
                shop = r.col(4).trim(),
                notes = listOf(r.col(8), r.col(7)).filter { it.isNotBlank() }.joinToString(" · "),
                items = rows.map { row -> row.col(3).trim().ifBlank { "Service" } to (num(row.col(2)) ?: 0.0) }
            )
        }
    }

    private fun List<String>.col(i: Int): String = getOrNull(i) ?: ""

    private fun num(s: String): Double? =
        s.trim().replace(" ", "").replace(",", "").takeIf { it.isNotEmpty() }?.toDoubleOrNull()

    private fun date(s: String): Long {
        val t = s.trim()
        if (t.length >= 10 && t[4] == '-' && t[7] == '-') return LocalDate.parse(t.substring(0, 10)).toEpochDay()
        val millis = t.toLongOrNull()
        if (millis != null) return Math.floorDiv(millis, 86_400_000L)
        error("unreadable date: $s")
    }

    /** Splits CSV into rows of fields. Handles quotes, doubled quotes and line breaks inside quotes. */
    fun csvRows(text: String, delimiter: Char = ','): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    delimiter -> {
                        row.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> Unit
                    '\n' -> {
                        row.add(field.toString())
                        field.setLength(0)
                        rows.add(row)
                        row = mutableListOf()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            rows.add(row)
        }
        return rows
    }

    /**
     * Turns parsed rows into Glovebox records for one vehicle. Service and expense names
     * are linked to existing types by name; unknown names become new types.
     */
    fun toRecords(
        parsed: Parsed,
        vehicleId: Long,
        typeIdFor: (TypeKind, String) -> Long
    ): Triple<List<FuelEntry>, List<ServiceRecord>, Pair<List<Expense>, List<OdometerReading>>> {
        val fuel = parsed.fills.map {
            FuelEntry(
                vehicleId = vehicleId,
                date = it.date,
                odometer = it.odometer,
                gallons = it.gallons,
                pricePerGallon = it.pricePerGallon,
                total = it.total,
                fullTank = it.fullTank,
                station = it.station,
                notes = it.notes
            )
        }
        val services = parsed.services.map { v ->
            ServiceRecord(
                vehicleId = vehicleId,
                date = v.date,
                odometer = v.odometer,
                shop = v.shop,
                notes = v.notes,
                items = v.items.map { (name, cost) ->
                    ServiceItem(name = name, cost = cost, typeId = typeIdFor(TypeKind.SERVICE, name))
                }
            )
        }
        val expenses = parsed.expenses.map {
            Expense(
                vehicleId = vehicleId,
                date = it.date,
                odometer = it.odometer,
                typeId = typeIdFor(TypeKind.EXPENSE, it.category),
                category = it.category,
                amount = it.amount,
                notes = it.notes
            )
        }
        val readings = parsed.readings.map { OdometerReading(vehicleId = vehicleId, date = it.date, odometer = it.odometer) }
        return Triple(fuel, services, expenses to readings)
    }
}
