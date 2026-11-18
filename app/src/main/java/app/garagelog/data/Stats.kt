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
    val gallons: Double,
    val fillUps: Int,
    val averageMpg: Double?,
    val lastMpg: Double?,
    val costPerMile: Double?,
    val mpgPoints: List<MpgPoint>
) {
    val totalCost: Double get() = fuelCost + serviceCost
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

fun computeStats(fills: List<FuelEntry>, services: List<ServiceRecord>): VehicleStats {
    val points = computeMpg(fills)
    val odometers = fills.map { it.odometer } + services.map { it.odometer }
    val maxOdo = odometers.maxOrNull()
    val minOdo = odometers.minOrNull()
    val milesTracked = if (maxOdo != null && minOdo != null && maxOdo > minOdo) maxOdo - minOdo else null
    val fuelCost = fills.sumOf { it.total }
    val serviceCost = services.sumOf { it.total }
    val segMiles = points.sumOf { it.miles }
    val segGallons = points.sumOf { it.gallons }
    return VehicleStats(
        currentOdometer = maxOdo,
        milesTracked = milesTracked,
        fuelCost = fuelCost,
        serviceCost = serviceCost,
        gallons = fills.sumOf { it.gallons },
        fillUps = fills.size,
        averageMpg = if (segGallons > 0.0) segMiles / segGallons else null,
        lastMpg = points.lastOrNull()?.mpg,
        costPerMile = if (milesTracked != null) (fuelCost + serviceCost) / milesTracked else null,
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

/**
 * Marks a reminder done. Repeating reminders roll forward from today / the current
 * odometer; one-time reminders return null (caller deletes them).
 */
fun completeReminder(r: Reminder, today: Long, currentOdometer: Double?): Reminder? {
    if (!r.repeats) return null
    val months = r.repeatMonths
    val miles = r.repeatMiles
    // Only the parts that repeat roll forward; a one-off date or mileage is cleared.
    val newDate = if (months != null) {
        LocalDate.ofEpochDay(today).plusMonths(months.toLong()).toEpochDay()
    } else {
        null
    }
    val newOdo = if (miles != null) {
        (currentOdometer ?: r.dueOdometer ?: 0.0) + miles
    } else {
        null
    }
    return r.copy(dueDate = newDate, dueOdometer = newOdo)
}

fun today(): Long = LocalDate.now().toEpochDay()
