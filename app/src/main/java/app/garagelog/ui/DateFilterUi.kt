@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.garagelog.data.DateFilter
import app.garagelog.data.RangePreset
import app.garagelog.data.VehicleStats
import app.garagelog.data.today
import java.util.Locale

private const val DAY_MILLIS = 86_400_000L

/** Choose a preset range, or pick start and end dates. */
@Composable
fun DateFilterDialog(current: DateFilter, onPick: (DateFilter) -> Unit, onDismiss: () -> Unit) {
    var pickDates by remember { mutableStateOf(false) }
    if (pickDates) {
        val now = today()
        val start0 = if (current.preset == RangePreset.CUSTOM) current.customStart else null
        val end0 = if (current.preset == RangePreset.CUSTOM) current.customEnd else null
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = start0?.let { it * DAY_MILLIS },
            initialSelectedEndDateMillis = end0?.let { it * DAY_MILLIS },
            initialDisplayedMonthMillis = (end0 ?: now) * DAY_MILLIS
        )
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(
                    enabled = state.selectedStartDateMillis != null,
                    onClick = {
                        val a = state.selectedStartDateMillis?.let { Math.floorDiv(it, DAY_MILLIS) }
                        val b = state.selectedEndDateMillis?.let { Math.floorDiv(it, DAY_MILLIS) } ?: a
                        if (a != null) onPick(DateFilter(RangePreset.CUSTOM, a, b))
                    }
                ) { Text("Show") }
            },
            dismissButton = { TextButton(onClick = { pickDates = false }) { Text("Back") } }
        ) {
            DateRangePicker(
                state = state,
                modifier = Modifier.weight(1f),
                title = { Text("Pick the first and last day", Modifier.padding(start = 24.dp, top = 16.dp)) }
            )
        }
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Show records from") },
        text = {
            Column {
                RangePreset.values().forEach { p ->
                    val selected = current.preset == p
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (p == RangePreset.CUSTOM) pickDates = true else onPick(DateFilter(p))
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(if (p == RangePreset.CUSTOM) "Pick dates…" else p.label, style = MaterialTheme.typography.bodyLarge)
                            if (p == RangePreset.CUSTOM && selected) SubText(current.label(today()))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

/** Totals for the chosen dates, shown above every tab while a filter is on. */
@Composable
fun FilterSummary(filter: DateFilter, stats: VehicleStats, accent: Color, onEdit: () -> Unit, onClear: () -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp)
            .clickable(onClick = onEdit),
        colors = CardDefaults.cardColors(
            containerColor = accent.copy(alpha = 0.12f).compositeOver(MaterialTheme.colorScheme.surfaceContainerHigh)
        )
    ) {
        Column(Modifier.padding(start = 12.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.DateRange, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(filter.label(today()), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(Fmt.money(stats.totalWithPurchase), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = onClear) { Icon(Icons.Filled.Close, contentDescription = "Show all dates") }
            }
            val driving = listOfNotNull(
                stats.milesTracked?.let { Fmt.wholeMiles(it) },
                if (stats.gallons > 0.0) String.format(Locale.US, "%,.1f gal", stats.gallons) else null,
                stats.averageMpg?.let { Fmt.mpg(it) }
            ).joinToString(" · ")
            Text(
                driving.ifBlank { "No mileage logged in these dates" },
                style = MaterialTheme.typography.bodyMedium
            )
            val money = buildList {
                add("Fuel ${Fmt.money(stats.fuelCost)}")
                add("Service ${Fmt.money(stats.serviceCost)}")
                add("Expenses ${Fmt.money(stats.expenseCost)}")
                if (stats.purchaseCost > 0.0) add("Purchase ${Fmt.money(stats.purchaseCost)}")
            }
            SubText(money.joinToString(" · "))
        }
    }
}

/** Shown in a tab when the filter leaves nothing to list. */
@Composable
fun FilteredEmpty(filter: DateFilter, what: String) {
    val span = if (filter.preset == RangePreset.CUSTOM) filter.label(today()) else filter.preset.label.lowercase(Locale.US)
    EmptyState("No $what in $span.\nTap the dates above to change them.")
}
