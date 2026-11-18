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
    val stationId: Long? = null,
    val notes: String = ""
)

data class ServiceItem(
    val id: Long = 0,
    val serviceId: Long = 0,
    val name: String,
    val cost: Double,
    val typeId: Long? = null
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

data class Expense(
    val id: Long = 0,
    val vehicleId: Long,
    val date: Long,
    val odometer: Double? = null,
    val typeId: Long? = null,
    val category: String,
    val amount: Double,
    val notes: String = ""
)

enum class TypeKind { SERVICE, EXPENSE }

enum class IntervalUnit(val singular: String, val plural: String) {
    DAY("day", "days"), WEEK("week", "weeks"), MONTH("month", "months"), YEAR("year", "years");

    fun label(amount: Int) = if (amount == 1) singular else plural
}

/** A kind of service or expense ("Oil change", "Registration"), with an optional default interval. */
data class ItemType(
    val id: Long = 0,
    val kind: TypeKind,
    val name: String,
    val intervalMiles: Double? = null,
    val intervalAmount: Int? = null,
    val intervalUnit: IntervalUnit? = null,
    val sortOrder: Int = 0
) {
    val hasInterval: Boolean get() = intervalMiles != null || (intervalAmount != null && intervalUnit != null)
}

/**
 * A repeating reminder ("every 5,000 mi or 6 months") counts from when it was last done.
 * A one-time reminder just has a due date and/or due mileage.
 * dueDate / dueOdometer always hold the next due point, so checking is simple.
 */
data class Reminder(
    val id: Long = 0,
    val vehicleId: Long,
    val title: String,
    val typeId: Long? = null,
    val intervalMiles: Double? = null,
    val intervalAmount: Int? = null,
    val intervalUnit: IntervalUnit? = null,
    val lastDoneDate: Long? = null,
    val lastDoneOdometer: Double? = null,
    val dueDate: Long? = null,
    val dueOdometer: Double? = null,
    val notes: String = ""
) {
    val repeats: Boolean
        get() = intervalMiles != null || (intervalAmount != null && intervalUnit != null)
}

data class Document(
    val id: Long = 0,
    val vehicleId: Long,
    val serviceId: Long? = null,
    val expenseId: Long? = null,
    /** File name inside the app's private docs folder. */
    val fileName: String,
    val displayName: String,
    val mimeType: String,
    val addedDate: Long
)

data class Spec(
    val id: Long = 0,
    val vehicleId: Long,
    val section: String,
    val label: String,
    val value: String,
    val sortOrder: Int = 0
)

data class Station(
    val id: Long = 0,
    val name: String,
    val brand: String = "",
    val address: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val osmId: String = ""
)

data class OdometerReading(
    val id: Long = 0,
    val vehicleId: Long,
    val date: Long,
    val odometer: Double
)

object DefaultTypes {
    private var order = 0
    private fun s(name: String, miles: Double? = null, amount: Int? = null, unit: IntervalUnit? = null) =
        ItemType(kind = TypeKind.SERVICE, name = name, intervalMiles = miles, intervalAmount = amount, intervalUnit = unit, sortOrder = order++)

    private fun e(name: String, amount: Int? = null, unit: IntervalUnit? = null) =
        ItemType(kind = TypeKind.EXPENSE, name = name, intervalAmount = amount, intervalUnit = unit, sortOrder = order++)

    val ALL: List<ItemType> = listOf(
        s("Oil change", 5000.0, 6, IntervalUnit.MONTH),
        s("Oil filter"),
        s("Tire rotation", 6000.0),
        s("Air filter", 15000.0),
        s("Cabin air filter", 15000.0, 1, IntervalUnit.YEAR),
        s("Brake fluid", null, 3, IntervalUnit.YEAR),
        s("Coolant", 100000.0, 5, IntervalUnit.YEAR),
        s("Transmission fluid", 60000.0),
        s("Spark plugs", 100000.0),
        s("Wiper blades", null, 1, IntervalUnit.YEAR),
        s("Brake pads"),
        s("Brake rotors"),
        s("Battery"),
        s("Alignment"),
        s("New tires"),
        s("Inspection"),
        s("Differential fluid"),
        s("Transfer case fluid"),
        s("Power steering fluid"),
        e("Registration", 1, IntervalUnit.YEAR),
        e("Insurance"),
        e("Parking"),
        e("Tolls"),
        e("Car wash"),
        e("Accessories"),
        e("Fines"),
        e("Other")
    )
}

/** Fields offered on the specs screen. Anything else goes in as a custom field. */
object SpecFields {
    val SECTIONS: List<Pair<String, List<String>>> = listOf(
        "Engine" to listOf(
            "Engine", "Oil type", "Oil capacity", "Oil filter", "Drain plug / washer",
            "Air filter", "Cabin air filter", "Spark plugs", "Serpentine belt"
        ),
        "Tires & wheels" to listOf(
            "Tire size (front)", "Tire size (rear)", "Tire pressure (front)", "Tire pressure (rear)",
            "Lug nut torque", "Wheel size"
        ),
        "Wipers" to listOf("Driver wiper", "Passenger wiper", "Rear wiper"),
        "Fluids" to listOf(
            "Coolant", "Transmission fluid", "Brake fluid", "Power steering fluid",
            "Differential fluid", "Transfer case fluid", "Fuel type"
        ),
        "Electrical" to listOf("Battery group size", "Headlight bulb", "High beam bulb", "Fog light bulb"),
        "Vehicle" to listOf("Trim", "Drivetrain", "Transmission", "Body style", "Paint code")
    )
    const val CUSTOM_SECTION = "Other"
}
