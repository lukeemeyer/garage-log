package app.garagelog.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Inclusive range of epoch days. A null end is open. */
data class DayRange(val start: Long? = null, val end: Long? = null) {
    val isAll: Boolean get() = start == null && end == null

    operator fun contains(day: Long): Boolean = (start == null || day >= start) && (end == null || day <= end)

    companion object {
        val ALL = DayRange()

        fun year(year: Int) = DayRange(
            LocalDate.of(year, 1, 1).toEpochDay(),
            LocalDate.of(year, 12, 31).toEpochDay()
        )
    }
}

enum class RangePreset(val label: String) {
    ALL("All time"),
    LAST_30("Last 30 days"),
    THIS_MONTH("This month"),
    LAST_MONTH("Last month"),
    THIS_YEAR("This year"),
    LAST_YEAR("Last year"),
    CUSTOM("Pick dates")
}

/**
 * What the date filter on a vehicle is set to. Presets count from today, so
 * "This month" stays this month; custom dates are fixed.
 */
data class DateFilter(
    val preset: RangePreset = RangePreset.ALL,
    val customStart: Long? = null,
    val customEnd: Long? = null
) {
    val isAll: Boolean get() = preset == RangePreset.ALL

    fun range(today: Long): DayRange {
        val t = LocalDate.ofEpochDay(today)
        return when (preset) {
            RangePreset.ALL -> DayRange.ALL
            RangePreset.LAST_30 -> DayRange(today - 29, today)
            RangePreset.THIS_MONTH -> DayRange(t.withDayOfMonth(1).toEpochDay(), t.withDayOfMonth(t.lengthOfMonth()).toEpochDay())
            RangePreset.LAST_MONTH -> {
                val m = t.minusMonths(1)
                DayRange(m.withDayOfMonth(1).toEpochDay(), m.withDayOfMonth(m.lengthOfMonth()).toEpochDay())
            }
            RangePreset.THIS_YEAR -> DayRange.year(t.year)
            RangePreset.LAST_YEAR -> DayRange.year(t.year - 1)
            RangePreset.CUSTOM -> {
                val a = customStart
                val b = customEnd
                if (a != null && b != null && a > b) DayRange(b, a) else DayRange(a, b)
            }
        }
    }

    fun label(today: Long): String {
        if (preset != RangePreset.CUSTOM) return preset.label
        val r = range(today)
        return rangeLabel(r.start, r.end)
    }

    companion object {
        private val full = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
        private val short = DateTimeFormatter.ofPattern("MMM d", Locale.US)

        fun rangeLabel(start: Long?, end: Long?): String {
            val a = start?.let { LocalDate.ofEpochDay(it) }
            val b = end?.let { LocalDate.ofEpochDay(it) }
            return when {
                a == null && b == null -> RangePreset.ALL.label
                a == null -> "Until ${b!!.format(full)}"
                b == null -> "Since ${a.format(full)}"
                a == b -> a.format(full)
                a.year == b.year -> "${a.format(short)} – ${b.format(full)}"
                else -> "${a.format(full)} – ${b.format(full)}"
            }
        }
    }
}
