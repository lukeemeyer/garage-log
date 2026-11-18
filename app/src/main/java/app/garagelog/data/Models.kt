package app.garagelog.data

/** Dates are stored as epoch days (days since 1970-01-01). Distances in miles, volume in gallons. */

data class Vehicle(
    val id: Long = 0,
    val name: String,
    val year: Int? = null,
    val make: String = "",
    val model: String = "",
    val plate: String = "",
    val vin: String = "",
    val notes: String = ""
) {
    val subtitle: String
        get() = listOfNotNull(year?.toString(), make.ifBlank { null }, model.ifBlank { null })
            .joinToString(" ")
}

data class FuelEntry(
    val id: Long = 0,
    val vehicleId: Long,
    val date: Long,
    val odometer: Double,
    val gallons: Double,
    val pricePerGallon: Double,
    val total: Double,
    val fullTank: Boolean = true,
    val missedPrevious: Boolean = false,
    val station: String = "",
    val notes: String = ""
)

data class ServiceItem(
    val id: Long = 0,
    val serviceId: Long = 0,
    val name: String,
    val cost: Double
)

data class ServiceRecord(
    val id: Long = 0,
    val vehicleId: Long,
    val date: Long,
    val odometer: Double,
    val shop: String = "",
    val notes: String = "",
    val items: List<ServiceItem> = emptyList()
) {
    val total: Double
        get() = items.sumOf { it.cost }
}

data class Reminder(
    val id: Long = 0,
    val vehicleId: Long,
    val title: String,
    val dueDate: Long? = null,
    val dueOdometer: Double? = null,
    val repeatMonths: Int? = null,
    val repeatMiles: Double? = null,
    val notes: String = ""
) {
    val repeats: Boolean
        get() = repeatMonths != null || repeatMiles != null
}

data class Document(
    val id: Long = 0,
    val vehicleId: Long,
    val serviceId: Long? = null,
    /** File name inside the app's private docs folder. */
    val fileName: String,
    val displayName: String,
    val mimeType: String,
    val addedDate: Long
)
