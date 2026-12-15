package app.garagelog.data

import java.time.LocalDate

/** One full-tank-to-full-tank segment. */
data class MpgPoint(
    val fuelId: Long,
    val date: Long,
    val odometer: Double,
    val miles: Double,
    val gallons: Double
) {
    val mpg: Double get() = miles / gallons
}

data class VehicleStats(
    /** Highest odometer on any record, whatever the date range. */
    val currentOdometer: Double?,
    /** Miles between the first and last odometer logged in the range. */
    val milesTracked: Double?,
    val fuelCost: Double,
    val serviceCost: Double,
    /** Expenses without the vehicle purchase. */
    val expenseCost: Double,
    /** What the vehicle cost to buy, if logged as a "Vehicle purchase" expense. */
    val purchaseCost: Double,
    val gallons: Double,
    val fillUps: Int,
    val serviceCount: Int,
    val expenseCount: Int,
    val averageMpg: Double?,
    val lastMpg: Double?,
    /** Running costs per mile: fuel, service and expenses, not the purchase. */
    val costPerMile: Double?,
    val mpgPoints: List<MpgPoint>
) {
    /** Running costs (everything except the purchase). */
    val totalCost: Double get() = fuelCost + serviceCost + expenseCost
    val totalWithPurchase: Double get() = totalCost + purchaseCost
}

/**
 * Full-to-full method: MPG is only known when a fill-up fills the tank and the
 * previous full fill-up is known. Partial fills in between add their gallons to the
 * segment. A fill-up marked "missed previous" breaks the chain.
 */
fun computeMpg(fills: List<FuelEntry>): List<MpgPoint> {
    val sorted = fills.sortedWith(compareBy<FuelEntry>({ it.odometer }, { it.date }))
    val out = mutableListOf<MpgPoint>()
    var lastFull: FuelEntry? = null
    var segmentGallons = 0.0
    var segmentValid = true
    for (f in sorted) {
        if (f.missedPrevious) segmentValid = false
        if (lastFull != null) segmentGallons += f.gallons
        if (f.fullTank) {
            val prev = lastFull
            if (prev != null && segmentValid && segmentGallons > 0.0) {
                val miles = f.odometer - prev.odometer
                if (miles > 0.0) out.add(MpgPoint(f.id, f.date, f.odometer, miles, segmentGallons))
            }
            lastFull = f
            segmentGallons = 0.0
            segmentValid = true
        }
    }
    return out
}

fun computeStats(
    fills: List<FuelEntry>,
    services: List<ServiceRecord>,
    expenses: List<Expense> = emptyList(),
    readings: List<OdometerReading> = emptyList(),
    range: DayRange = DayRange.ALL
): VehicleStats {
    // MPG needs every fill-up so tanks that started before the range still count.
    val points = computeMpg(fills).filter { it.date in range }
    val allOdometers = fills.map { it.odometer } + services.map { it.odometer } +
        expenses.mapNotNull { it.odometer } + readings.map { it.odometer }
    val f = fills.filter { it.date in range }
    val s = services.filter { it.date in range }
    val e = expenses.filter { it.date in range }
    val rd = readings.filter { it.date in range }
    val odometers = f.map { it.odometer } + s.map { it.odometer } + e.mapNotNull { it.odometer } + rd.map { it.odometer }
    val maxOdo = odometers.maxOrNull()
    val minOdo = odometers.minOrNull()
    val milesTracked = if (maxOdo != null && minOdo != null && maxOdo > minOdo) maxOdo - minOdo else null
    val fuelCost = f.sumOf { it.total }
    val serviceCost = s.sumOf { it.total }
    val (purchases, running) = e.partition { DefaultTypes.isPurchase(it.category) }
    val expenseCost = running.sumOf { it.amount }
    val segMiles = points.sumOf { it.miles }
    val segGallons = points.sumOf { it.gallons }
    return VehicleStats(
        currentOdometer = allOdometers.maxOrNull(),
        milesTracked = milesTracked,
        fuelCost = fuelCost,
        serviceCost = serviceCost,
        expenseCost = expenseCost,
        purchaseCost = purchases.sumOf { it.amount },
        gallons = f.sumOf { it.gallons },
        fillUps = f.size,
        serviceCount = s.size,
        expenseCount = e.size,
        averageMpg = if (segGallons > 0.0) segMiles / segGallons else null,
        lastMpg = points.lastOrNull()?.mpg,
        costPerMile = if (milesTracked != null) (fuelCost + serviceCost + expenseCost) / milesTracked else null,
        mpgPoints = points
    )
}

// ---------------- Detail pages ----------------

/** One month of spending, with the miles driven that month when they can be worked out. */
data class MonthTotals(
    val year: Int,
    val month: Int,
    val fuel: Double,
    val service: Double,
    val expenses: Double,
    val purchase: Double,
    val miles: Double?
) {
    val running: Double get() = fuel + service + expenses
    val costPerMile: Double? get() = miles?.takeIf { it > 0.0 }?.let { running / it }
}

/** Every month from the first to the last record in the range, oldest first. */
fun monthlyTotals(
    fills: List<FuelEntry>,
    services: List<ServiceRecord>,
    expenses: List<Expense>,
    readings: List<OdometerReading>,
    range: DayRange = DayRange.ALL
): List<MonthTotals> {
    fun key(day: Long): Int = LocalDate.ofEpochDay(day).let { it.year * 12 + (it.monthValue - 1) }
    val f = fills.filter { it.date in range }
    val s = services.filter { it.date in range }
    val e = expenses.filter { it.date in range }
    val keys = (f.map { key(it.date) } + s.map { key(it.date) } + e.map { key(it.date) } +
        readings.filter { it.date in range }.map { key(it.date) })
    if (keys.isEmpty()) return emptyList()
    // A fixed range (like a year) shows every month in it; an open one spans the records.
    val first = range.start?.let { key(it) } ?: keys.min()
    val last = range.end?.let { minOf(key(it), maxOf(keys.max(), key(today()))) } ?: keys.max()

    val points = (fills.map { OdoPoint(it.date, it.odometer) } + services.map { OdoPoint(it.date, it.odometer) } +
        expenses.mapNotNull { x -> x.odometer?.let { OdoPoint(x.date, it) } } + readings.map { OdoPoint(it.date, it.odometer) })
    val maxByMonth = points.groupBy { key(it.date) }.mapValues { (_, v) -> v.maxOf { it.odometer } }

    val fuelBy = f.groupBy { key(it.date) }.mapValues { (_, v) -> v.sumOf { it.total } }
    val serviceBy = s.groupBy { key(it.date) }.mapValues { (_, v) -> v.sumOf { it.total } }
    val (purch, run) = e.partition { DefaultTypes.isPurchase(it.category) }
    val expBy = run.groupBy { key(it.date) }.mapValues { (_, v) -> v.sumOf { it.amount } }
    val purchBy = purch.groupBy { key(it.date) }.mapValues { (_, v) -> v.sumOf { it.amount } }

    return (first..last).map { k ->
        val end = maxByMonth[k]
        val before = maxByMonth.filterKeys { it < k }.maxByOrNull { it.key }?.value
        val miles = if (end != null && before != null && end >= before) end - before else null
        MonthTotals(
            year = k / 12,
            month = k % 12 + 1,
            fuel = fuelBy[k] ?: 0.0,
            service = serviceBy[k] ?: 0.0,
            expenses = expBy[k] ?: 0.0,
            purchase = purchBy[k] ?: 0.0,
            miles = miles
        )
    }
}

/** A dated odometer value and where it came from. [readingId] is set for readings you entered. */
data class OdoEntry(val date: Long, val odometer: Double, val source: String, val readingId: Long? = null)

fun odometerTimeline(
    fills: List<FuelEntry>,
    services: List<ServiceRecord>,
    expenses: List<Expense>,
    readings: List<OdometerReading>,
    range: DayRange = DayRange.ALL
): List<OdoEntry> = (
    fills.map { OdoEntry(it.date, it.odometer, it.station.ifBlank { "Fill-up" }) } +
        services.map { OdoEntry(it.date, it.odometer, it.items.joinToString(", ") { i -> i.name }.ifBlank { "Service" }) } +
        expenses.mapNotNull { x -> x.odometer?.let { OdoEntry(x.date, it, x.category) } } +
        readings.map { OdoEntry(it.date, it.odometer, "Odometer reading", it.id) }
    ).filter { it.date in range }
    .sortedWith(compareByDescending<OdoEntry> { it.date }.thenByDescending { it.odometer })

/** Average miles per day between the first and last entries, or null if under a day apart. */
fun milesPerDay(timeline: List<OdoEntry>): Double? {
    if (timeline.size < 2) return null
    val first = timeline.minWith(compareBy<OdoEntry> { it.date }.thenBy { it.odometer })
    val last = timeline.maxWith(compareBy<OdoEntry> { it.date }.thenBy { it.odometer })
    val days = last.date - first.date
    if (days < 1) return null
    return (last.odometer - first.odometer).coerceAtLeast(0.0) / days
}

data class StationMpg(val station: String, val tanks: Int, val miles: Double, val gallons: Double) {
    val mpg: Double get() = miles / gallons
}

/** Fuel economy grouped by the station of the fill-up that ended each tank. */
fun mpgByStation(fills: List<FuelEntry>, points: List<MpgPoint>): List<StationMpg> {
    val byId = fills.associateBy { it.id }
    return points.groupBy { byId[it.fuelId]?.station?.trim()?.ifBlank { null } ?: "No station" }
        .map { (name, ps) -> StationMpg(name, ps.size, ps.sumOf { it.miles }, ps.sumOf { it.gallons }) }
        .filter { it.gallons > 0.0 }
        .sortedByDescending { it.tanks }
}

/** What you've paid per gallon. Averages are weighted by gallons (total paid / gallons). */
data class PriceStats(
    val average: Double,
    val lowest: FuelEntry,
    val highest: FuelEntry,
    val byStation: List<StationPrice>
)

data class StationPrice(val station: String, val fillUps: Int, val average: Double)

fun priceStats(fills: List<FuelEntry>): PriceStats? {
    val priced = fills.filter { it.pricePerGallon > 0.0 && it.gallons > 0.0 }
    if (priced.isEmpty()) return null
    val byStation = priced.groupBy { it.station.trim().ifBlank { "No station" } }
        .map { (name, fs) -> StationPrice(name, fs.size, fs.sumOf { it.total } / fs.sumOf { it.gallons }) }
        .sortedBy { it.average }
    return PriceStats(
        average = priced.sumOf { it.total } / priced.sumOf { it.gallons },
        lowest = priced.minBy { it.pricePerGallon },
        highest = priced.maxBy { it.pricePerGallon },
        byStation = byStation
    )
}

// ---------------- Reminders ----------------

enum class DueState { OVERDUE, SOON, OK }

const val SOON_DAYS = 14L
const val SOON_MILES = 500.0

fun reminderState(r: Reminder, today: Long, currentOdometer: Double?): DueState {
    val dueDate = r.dueDate
    val dueOdo = r.dueOdometer
    val dateOver = dueDate != null && today >= dueDate
    val odoOver = dueOdo != null && currentOdometer != null && currentOdometer >= dueOdo
    if (dateOver || odoOver) return DueState.OVERDUE
    val dateSoon = dueDate != null && dueDate - today <= SOON_DAYS
    val odoSoon = dueOdo != null && currentOdometer != null && dueOdo - currentOdometer <= SOON_MILES
    return if (dateSoon || odoSoon) DueState.SOON else DueState.OK
}

fun addInterval(epochDay: Long, amount: Int, unit: IntervalUnit): Long {
    val d = LocalDate.ofEpochDay(epochDay)
    return when (unit) {
        IntervalUnit.DAY -> d.plusDays(amount.toLong())
        IntervalUnit.WEEK -> d.plusWeeks(amount.toLong())
        IntervalUnit.MONTH -> d.plusMonths(amount.toLong())
        IntervalUnit.YEAR -> d.plusYears(amount.toLong())
    }.toEpochDay()
}

/**
 * For a repeating reminder: sets when it was last done and works out the next due
 * date and mileage from its intervals. Only the parts that repeat get a due point.
 */
fun withLastDone(r: Reminder, doneDate: Long, doneOdometer: Double?): Reminder {
    val amount = r.intervalAmount
    val unit = r.intervalUnit
    val miles = r.intervalMiles
    val nextDate = if (amount != null && unit != null) addInterval(doneDate, amount, unit) else null
    val nextOdo = if (miles != null && doneOdometer != null) doneOdometer + miles else null
    return r.copy(
        lastDoneDate = doneDate,
        lastDoneOdometer = doneOdometer,
        dueDate = nextDate,
        dueOdometer = nextOdo
    )
}

/**
 * Marks a reminder done. Repeating reminders roll forward from the given date and
 * odometer; one-time reminders return null (caller deletes them).
 */
fun completeReminder(r: Reminder, doneDate: Long, doneOdometer: Double?): Reminder? {
    if (!r.repeats) return null
    return withLastDone(r, doneDate, doneOdometer ?: r.lastDoneOdometer)
}

/**
 * Whether an overdue reminder should notify now, given its alert setting and the day it
 * last notified for the same due point (null if it hasn't yet).
 */
fun shouldAlert(alert: AlertFrequency, today: Long, lastAlertDay: Long?): Boolean = when (alert) {
    AlertFrequency.NEVER -> false
    AlertFrequency.ONCE -> lastAlertDay == null
    else -> lastAlertDay == null || today - lastAlertDay >= (alert.days ?: 1)
}

fun intervalText(miles: Double?, amount: Int?, unit: IntervalUnit?): String? {
    val parts = mutableListOf<String>()
    if (miles != null) parts.add(String.format(java.util.Locale.US, "%,.0f mi", miles))
    if (amount != null && unit != null) parts.add("$amount ${unit.label(amount)}")
    return if (parts.isEmpty()) null else "Every " + parts.joinToString(" or ")
}

fun today(): Long = LocalDate.now().toEpochDay()

// ---------------- Odometer sanity check ----------------

data class OdoPoint(val date: Long, val odometer: Double)

/**
 * Looks for a likely typo: a reading lower than an earlier record, higher than a later
 * one, or an impossible jump. Returns a warning to show, or null if it looks fine.
 */
fun odometerWarning(date: Long, odometer: Double, others: List<OdoPoint>): String? {
    val before = others.filter { it.date <= date }.maxByOrNull { it.odometer }
    val after = others.filter { it.date > date }.minByOrNull { it.odometer }
    val fmt = { v: Double -> String.format(java.util.Locale.US, "%,.0f mi", v) }
    if (before != null && odometer < before.odometer) {
        return "That's lower than ${fmt(before.odometer)}, recorded on ${LocalDate.ofEpochDay(before.date)}."
    }
    if (after != null && odometer > after.odometer) {
        return "That's higher than ${fmt(after.odometer)}, recorded later on ${LocalDate.ofEpochDay(after.date)}."
    }
    if (before != null) {
        val days = (date - before.date).coerceAtLeast(1)
        val jump = odometer - before.odometer
        if (jump > 1500.0 * days && jump > 3000.0) {
            return "That's ${fmt(jump)} since ${LocalDate.ofEpochDay(before.date)}. Is there an extra digit?"
        }
    }
    return null
}
