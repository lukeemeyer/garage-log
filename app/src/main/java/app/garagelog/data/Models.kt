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
    val items: List<ServiceItem> = emptyList(),
    /** The saved shop this was done at, if any; [shop] keeps the name either way. */
    val shopId: Long? = null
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
    val notes: String = "",
    /** How often the phone is notified while this reminder is overdue. */
    val alert: AlertFrequency = AlertFrequency.DAILY
) {
    val repeats: Boolean
        get() = intervalMiles != null || (intervalAmount != null && intervalUnit != null)
}

/**
 * How often an overdue reminder sends a notification. It always shows as overdue in
 * the app either way. [days] is the gap between alerts for the repeating choices.
 */
enum class AlertFrequency(val label: String, val shortLabel: String, val days: Int?) {
    DAILY("Every day", "Alerts daily", 1),
    WEEKLY("Every week", "Alerts weekly", 7),
    MONTHLY("Every month", "Alerts monthly", 30),
    ONCE("Just once", "Alerts once", null),
    NEVER("Never (in the app only)", "No phone alerts", null);

    companion object {
        fun of(name: String?): AlertFrequency = entries.firstOrNull { it.name == name } ?: DAILY
    }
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

/** What a saved place is for: gas stations for fill-ups, shops for services. */
enum class PlaceKind { FUEL, SHOP }

/** A saved place: a gas station, or a shop that does services (see [kind]). */
data class Station(
    val id: Long = 0,
    val name: String,
    val brand: String = "",
    val address: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val osmId: String = "",
    val kind: PlaceKind = PlaceKind.FUEL
)

object Shops {
    /** What the shop picker fills in for work you did yourself. */
    const val DIY = "Did it myself"

    /** Names that mean you did the work yourself; never saved as a shop. Lower case. */
    val DIY_NAMES = setOf("did it myself", "diy", "myself", "self", "me", "done myself", "i did it", "home")

    fun isDiy(name: String) = name.trim().lowercase() in DIY_NAMES
}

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

    private fun e(name: String) = ItemType(kind = TypeKind.EXPENSE, name = name, sortOrder = order++)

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
        e("Registration"),
        e("Insurance"),
        e("Parking"),
        e("Tolls"),
        e("Car wash"),
        e("Accessories"),
        e("Fines"),
        e("Vehicle purchase"),
        e("Other")
    )

    /** What you paid for the vehicle: kept as a record, but not a running cost. */
    fun isPurchase(category: String): Boolean =
        category.trim().lowercase() in setOf("vehicle purchase", "purchase", "car purchase", "purchase price")
}

/** How many decimals each kind of number keeps. Applied on every save and import. */
object Round {
    fun odometer(v: Double): Double = to(v, 1)
    fun gallons(v: Double): Double = to(v, 3)
    fun price(v: Double): Double = to(v, 2)
    fun money(v: Double): Double = to(v, 2)

    fun to(v: Double, decimals: Int): Double =
        if (v.isNaN() || v.isInfinite()) v
        else java.math.BigDecimal.valueOf(v).setScale(decimals, java.math.RoundingMode.HALF_UP).toDouble()
}

/** A fluid with its type and how much it takes; labels are what's stored. */
data class FluidField(val name: String, val typeLabel: String, val capacityLabel: String?)

/** Fields offered on the specs screen. Anything else goes in as a custom field. */
object SpecFields {
    const val FLUIDS_SECTION = "Fluids & capacities"

    val FLUIDS: List<FluidField> = listOf(
        FluidField("Engine oil", "Oil type", "Oil capacity"),
        FluidField("Transmission", "Transmission fluid", "Transmission fluid capacity"),
        FluidField("Coolant", "Coolant", "Coolant capacity"),
        FluidField("Rear differential", "Differential fluid", "Differential fluid capacity"),
        FluidField("Front differential", "Front differential fluid", "Front differential fluid capacity"),
        FluidField("Transfer case", "Transfer case fluid", "Transfer case fluid capacity"),
        FluidField("PTU", "PTU fluid", "PTU fluid capacity"),
        FluidField("Power steering", "Power steering fluid", "Power steering fluid capacity"),
        FluidField("Brake fluid", "Brake fluid", null),
        FluidField("Fuel", "Fuel type", "Fuel tank capacity")
    )

    /** Single-value sections (fluids are handled separately as type + capacity pairs). */
    val SECTIONS: List<Pair<String, List<String>>> = listOf(
        "Engine" to listOf("Engine", "Oil filter", "Drain plug / washer", "Air filter", "Cabin air filter", "Spark plugs", "Serpentine belt"),
        "Tires & wheels" to listOf(
            "Tire size (front)", "Tire size (rear)", "Tire pressure (front)", "Tire pressure (rear)",
            "Lug nut torque", "Wheel size"
        ),
        "Wipers" to listOf("Driver wiper", "Passenger wiper", "Rear wiper"),
        "Electrical" to listOf("Battery group size", "Headlight bulb", "High beam bulb", "Fog light bulb"),
        "Vehicle" to listOf("Trim", "Drivetrain", "Transmission", "Body style", "Paint code")
    )
    const val CUSTOM_SECTION = "Other"

    /** Section order for display. */
    val ORDER: List<String> = listOf("Engine", FLUIDS_SECTION) + SECTIONS.map { it.first }.filter { it != "Engine" } + CUSTOM_SECTION

    /** Every preset label, with the section it's stored under. */
    val ALL_LABELS: Map<String, String> = buildMap {
        SECTIONS.forEach { (section, labels) -> labels.forEach { put(it, section) } }
        FLUIDS.forEach { f ->
            put(f.typeLabel, FLUIDS_SECTION)
            f.capacityLabel?.let { put(it, FLUIDS_SECTION) }
        }
    }
}
