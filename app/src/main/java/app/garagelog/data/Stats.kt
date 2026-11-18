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
    val currentOdometer: Double?,
    val milesTracked: Double?,
    val fuelCost: Double,
    val serviceCost: Double,
    val expenseCost: Double,
    val gallons: Double,
    val fillUps: Int,
    val averageMpg: Double?,
    val lastMpg: Double?,
    val costPerMile: Double?,
    val mpgPoints: List<MpgPoint>
) {
    val totalCost: Double get() = fuelCost + serviceCost + expenseCost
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
    readings: List<OdometerReading> = emptyList()
): VehicleStats {
    val points = computeMpg(fills)
    val odometers = fills.map { it.odometer } + services.map { it.odometer } +
        expenses.mapNotNull { it.odometer } + readings.map { it.odometer }
    val maxOdo = odometers.maxOrNull()
    val minOdo = odometers.minOrNull()
    val milesTracked = if (maxOdo != null && minOdo != null && maxOdo > minOdo) maxOdo - minOdo else null
    val fuelCost = fills.sumOf { it.total }
    val serviceCost = services.sumOf { it.total }
    val expenseCost = expenses.sumOf { it.amount }
    val segMiles = points.sumOf { it.miles }
    val segGallons = points.sumOf { it.gallons }
    return VehicleStats(
        currentOdometer = maxOdo,
        milesTracked = milesTracked,
        fuelCost = fuelCost,
        serviceCost = serviceCost,
        expenseCost = expenseCost,
        gallons = fills.sumOf { it.gallons },
        fillUps = fills.size,
        averageMpg = if (segGallons > 0.0) segMiles / segGallons else null,
        lastMpg = points.lastOrNull()?.mpg,
        costPerMile = if (milesTracked != null) (fuelCost + serviceCost + expenseCost) / milesTracked else null,
        mpgPoints = points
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
