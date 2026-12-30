package app.garagelog.ui

import app.garagelog.data.Round
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

object Fmt {
    private val dateFmt = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    fun money(v: Double): String = NumberFormat.getCurrencyInstance(Locale.US).format(v)
    /** Whole miles, or one decimal when the reading has a tenth. */
    fun odo(v: Double): String {
        val r = Round.odometer(v)
        return if (r % 1.0 == 0.0) String.format(Locale.US, "%,.0f", r) else String.format(Locale.US, "%,.1f", r)
    }
    fun miles(v: Double): String = odo(v) + " mi"
    /** Rounded to whole miles, for averages and distances where a tenth is noise. */
    fun wholeMiles(v: Double): String = String.format(Locale.US, "%,.0f mi", v)
    fun gallons(v: Double): String = String.format(Locale.US, "%.3f gal", Round.gallons(v))
    /** Two places, cut off rather than rounded: a pump's 2.899 is saved in full and reads $2.89. */
    fun pricePerGallon(v: Double): String {
        val p = Round.price(v)
        val shown = if (p.isFinite()) BigDecimal.valueOf(p).setScale(2, RoundingMode.DOWN).toPlainString() else "$p"
        return "\$$shown/gal"
    }
    fun mpg(v: Double): String = String.format(Locale.US, "%.1f mpg", v)
    fun perMile(v: Double): String = String.format(Locale.US, "$%.3f/mi", v)
    fun date(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dateFmt)

    /** Number for an edit field: no trailing zeros, no thousands separators. */
    fun plain(v: Double, decimals: Int? = null): String =
        BigDecimal.valueOf(if (decimals != null) Round.to(v, decimals) else v).stripTrailingZeros().toPlainString()

    /** True if [s] has no more than [max] digits after the decimal point. */
    fun fitsDecimals(s: String, max: Int): Boolean {
        val i = s.indexOf('.')
        return i < 0 || s.substring(i + 1).count { it.isDigit() } <= max
    }

    /** Accepts "1,234.5", " 12 ", "$3.29". Returns null for blank or junk. */
    fun parse(s: String): Double? =
        s.trim().replace(",", "").removePrefix("$").trim().toDoubleOrNull()

    fun parseInt(s: String): Int? = parse(s)?.toInt()
}
