package app.garagelog.ui

import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

object Fmt {
    private val dateFmt = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    fun money(v: Double): String = NumberFormat.getCurrencyInstance(Locale.US).format(v)
    fun odo(v: Double): String = String.format(Locale.US, "%,.0f", v)
    fun miles(v: Double): String = String.format(Locale.US, "%,.0f mi", v)
    fun gallons(v: Double): String = String.format(Locale.US, "%.3f gal", v)
    fun pricePerGallon(v: Double): String = String.format(Locale.US, "$%.3f/gal", v)
    fun mpg(v: Double): String = String.format(Locale.US, "%.1f mpg", v)
    fun perMile(v: Double): String = String.format(Locale.US, "$%.3f/mi", v)
    fun date(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dateFmt)

    /** Number for an edit field: no trailing zeros, no thousands separators. */
    fun plain(v: Double): String = BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

    /** Accepts "1,234.5", " 12 ", "$3.29". Returns null for blank or junk. */
    fun parse(s: String): Double? =
        s.trim().replace(",", "").removePrefix("$").trim().toDoubleOrNull()

    fun parseInt(s: String): Int? = parse(s)?.toInt()
}
