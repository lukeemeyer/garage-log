package app.garagelog.data

import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Spreadsheet-friendly export: a .zip of CSV files, one per kind of record. */
object CsvExport {

    /** Blocking: call off the main thread. Returns the number of rows written. */
    fun write(repo: Repository, out: OutputStream): Int {
        val s = repo.snapshot()
        val vehicleName = s.vehicles.associate { it.id to it.name }
        val typeName = s.types.associate { it.id to it.name }
        var rows = 0

        val files = linkedMapOf<String, List<List<Any?>>>()
        files["vehicles.csv"] = listOf(listOf("Name", "Year", "Make", "Model", "Plate", "VIN", "Notes")) +
            s.vehicles.map { listOf(it.name, it.year, it.make, it.model, it.plate, it.vin, it.notes) }
        files["fuel.csv"] = listOf(
            listOf("Vehicle", "Date", "Odometer (mi)", "Gallons", "Price per gallon", "Total", "Full tank", "Missed previous", "Station", "Notes")
        ) + s.fuel.sortedWith(compareBy({ it.vehicleId }, { it.date })).map {
            listOf(vehicleName[it.vehicleId], day(it.date), it.odometer, it.gallons, it.pricePerGallon, it.total,
                yn(it.fullTank), yn(it.missedPrevious), it.station, it.notes)
        }
        files["services.csv"] = listOf(
            listOf("Vehicle", "Date", "Odometer (mi)", "Shop", "Item", "Type", "Cost", "Notes")
        ) + s.services.sortedWith(compareBy({ it.vehicleId }, { it.date })).flatMap { sv ->
            sv.items.map { item ->
                listOf(vehicleName[sv.vehicleId], day(sv.date), sv.odometer, sv.shop, item.name,
                    item.typeId?.let { typeName[it] }, item.cost, sv.notes)
            }
        }
        files["expenses.csv"] = listOf(
            listOf("Vehicle", "Date", "Odometer (mi)", "Category", "Amount", "Notes")
        ) + s.expenses.sortedWith(compareBy({ it.vehicleId }, { it.date })).map {
            listOf(vehicleName[it.vehicleId], day(it.date), it.odometer, it.category, it.amount, it.notes)
        }
        files["odometer.csv"] = listOf(listOf("Vehicle", "Date", "Odometer (mi)")) +
            s.readings.sortedWith(compareBy({ it.vehicleId }, { it.date })).map {
                listOf(vehicleName[it.vehicleId], day(it.date), it.odometer)
            }
        files["specs.csv"] = listOf(listOf("Vehicle", "Section", "Field", "Value")) +
            s.specs.map { listOf(vehicleName[it.vehicleId], it.section, it.label, it.value) }

        ZipOutputStream(out.buffered()).use { zip ->
            for ((name, table) in files) {
                zip.putNextEntry(ZipEntry(name))
                val text = buildString {
                    append('﻿') // lets Excel detect UTF-8
                    for (row in table) {
                        append(row.joinToString(",") { cell(it) })
                        append("\r\n")
                    }
                }
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                rows += table.size - 1
            }
        }
        return rows
    }

    private fun day(epochDay: Long) = LocalDate.ofEpochDay(epochDay).toString()
    private fun yn(b: Boolean) = if (b) "Yes" else "No"

    private fun cell(v: Any?): String {
        val s = when (v) {
            null -> ""
            is Double -> if (v == Math.floor(v) && !v.isInfinite() && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString()
            else -> v.toString()
        }
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }
}
