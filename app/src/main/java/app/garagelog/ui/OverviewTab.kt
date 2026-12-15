@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.data.DueState
import app.garagelog.data.MpgPoint
import app.garagelog.data.OdometerReading
import app.garagelog.data.SpecFields
import app.garagelog.data.Vehicle
import app.garagelog.data.computeStats
import app.garagelog.data.DateFilter
import app.garagelog.data.DayRange
import app.garagelog.data.odometerWarning
import app.garagelog.data.reminderState
import app.garagelog.data.today
import java.time.LocalDate
import java.util.Locale

@Composable
fun OverviewTab(nav: Navigator, vehicle: Vehicle, rev: Int, filter: DateFilter = DateFilter(), range: DayRange = DayRange.ALL) {
    val repo = Graph.repo
    val context = LocalContext.current
    val vid = vehicle.id
    val now = today()
    val odo = remember(rev, vid) { repo.currentOdometer(vid) }
    val fuel = remember(rev, vid) { repo.fuel(vid) }
    val services = remember(rev, vid) { repo.services(vid) }
    val expenses = remember(rev, vid) { repo.expenses(vid) }
    val readings = remember(rev, vid) { repo.readings(vid) }
    val stats = remember(rev, vid, range) { computeStats(fuel, services, expenses, readings, range) }
    val allTime = remember(rev, vid) { computeStats(fuel, services, expenses, readings) }
    val thisYear = remember(rev, vid) {
        computeStats(fuel, services, expenses, readings, DayRange.year(LocalDate.now().year)).totalCost
    }
    val attention = remember(rev, vid) {
        repo.reminders(vid).map { it to reminderState(it, now, odo) }
            .filter { it.second != DueState.OK }
            .sortedBy { it.second.ordinal }
    }
    val specs = remember(rev, vid) { repo.specs(vid) }
    val types = remember(rev) { repo.allTypes().associateBy { it.id } }
    val lastDone = remember(rev, vid) {
        repo.lastDoneByType(vid).mapNotNull { (typeId, p) -> types[typeId]?.let { it to p } }
            .sortedByDescending { it.second.date }
    }

    var showAllLastDone by remember { mutableStateOf(false) }
    fun open(kind: StatKind) = nav.go(Screen.StatDetail(vid, kind, filter))

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---- Headline numbers ----
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                "Odometer", odo?.let { Fmt.odo(it) } ?: "—",
                if (filter.isAll) "History & update" else stats.milesTracked?.let { "${Fmt.wholeMiles(it)} in range" } ?: "No miles in range",
                Accents.Overview, onClick = { open(StatKind.ODOMETER) }
            )
            StatTile(
                "Average MPG", stats.averageMpg?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                stats.lastMpg?.let { "Last tank ${String.format(Locale.US, "%.1f", it)}" } ?: "Needs 2 full tanks",
                Accents.Fuel, onClick = { open(StatKind.MPG) }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                "Cost per mile", stats.costPerMile?.let { String.format(Locale.US, "$%.2f", it) } ?: "—",
                if (stats.purchaseCost > 0.0 || allTime.purchaseCost > 0.0) "Not counting the purchase" else "Fuel, service & expenses",
                Accents.Expenses, onClick = { open(StatKind.COST_PER_MILE) }
            )
            if (filter.isAll) {
                StatTile("Spent this year", Fmt.money(thisYear), "All time ${Fmt.money(allTime.totalCost)}", Accents.Service,
                    onClick = { open(StatKind.SPENDING) })
            } else {
                StatTile("Spent", Fmt.money(stats.totalCost), filter.label(now), Accents.Service, onClick = { open(StatKind.SPENDING) })
            }
        }

        // ---- Only what needs attention ----
        if (attention.isNotEmpty()) {
            Card(
                Modifier
                    .fillMaxWidth()
                    .clickable { nav.go(Screen.Reminders(vid)) },
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f).compositeOver(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Coming up", style = MaterialTheme.typography.titleMedium)
                    attention.take(3).forEach { (r, state) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text(
                                if (state == DueState.OVERDUE) "Overdue" else "Due soon",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (state == DueState.OVERDUE) MaterialTheme.colorScheme.error else Accents.Fuel
                            )
                        }
                    }
                    SubText(if (attention.size > 3) "and ${attention.size - 3} more · tap to see reminders" else "Tap to see reminders")
                }
            }
        }

        // ---- VIN & plate ----
        val hasIds = vehicle.vin.isNotBlank() || vehicle.plate.isNotBlank()
        OverviewCard("VIN & plate", action = if (hasIds) "Edit" else "Add", onAction = { nav.go(Screen.EditVehicle(vid)) }) {
            if (!hasIds) {
                SubText("Add the VIN and license plate to have them here when you need them.")
            } else {
                listOf("VIN" to vehicle.vin, "Plate" to vehicle.plate).forEach { (label, value) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = value.isNotBlank()) { copyToClipboard(context, label, value) }
                            .padding(vertical = 4.dp)
                    ) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f))
                        Text(
                            value.ifBlank { "—" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(2.4f)
                        )
                    }
                }
                SubText("Tap a value to copy it.")
            }
        }

        // ---- Specs ----
        OverviewCard("Specs", action = if (specs.isEmpty()) "Add" else "Edit", onAction = { nav.go(Screen.EditSpecs(vid)) }) {
            if (specs.isEmpty()) {
                SubText("Oil and fluid capacities, filter part numbers, tire and wiper sizes. Everything you look up at the parts counter.")
            } else {
                val byLabel = specs.associateBy { it.label }
                val fluids = SpecFields.FLUIDS.mapNotNull { f ->
                    val type = byLabel[f.typeLabel]?.value
                    val cap = f.capacityLabel?.let { byLabel[it]?.value }
                    if (type == null && cap == null) null else f.name to listOfNotNull(type, cap).joinToString(" · ")
                }
                val fluidLabels = SpecFields.FLUIDS.flatMap { listOfNotNull(it.typeLabel, it.capacityLabel) }.toSet()
                val others = specs.filter { it.label !in fluidLabels }
                    .groupBy { SpecFields.ALL_LABELS[it.label] ?: it.section }
                val order = SpecFields.ORDER
                val sections = (others.keys + if (fluids.isNotEmpty()) listOf(SpecFields.FLUIDS_SECTION) else emptyList())
                    .distinct()
                    .sortedBy { order.indexOf(it).let { i -> if (i < 0) order.size else i } }
                sections.forEach { section ->
                    Text(
                        section,
                        style = MaterialTheme.typography.labelLarge,
                        color = Accents.Overview,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                    )
                    val rows = if (section == SpecFields.FLUIDS_SECTION) fluids else others[section].orEmpty().map { it.label to it.value }
                    rows.forEach { (label, value) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { copyToClipboard(context, label, value) }
                                .padding(vertical = 4.dp)
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f))
                            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1.3f))
                        }
                    }
                }
                SubText("Tap a value to copy it.")
            }
        }

        // ---- Last done ----
        if (lastDone.isNotEmpty()) {
            OverviewCard(
                "Last done",
                action = if (lastDone.size > 5) (if (showAllLastDone) "Fewer" else "All ${lastDone.size}") else null,
                onAction = { showAllLastDone = !showAllLastDone }
            ) {
                (if (showAllLastDone) lastDone else lastDone.take(5)).forEach { (type, p) ->
                    val since = if (p.odometer >= 0 && odo != null) odo - p.odometer else null
                    Row(Modifier.padding(vertical = 4.dp)) {
                        Text(type.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(agoText(now - p.date), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            if (since != null && since > 0) SubText("${Fmt.miles(since)} ago")
                        }
                    }
                }
            }
        }

        // ---- Fuel economy ----
        if (stats.mpgPoints.size >= 2) {
            OverviewCard("MPG per tank", action = "Details", onAction = { open(StatKind.MPG) }) { MpgChart(stats.mpgPoints) }
        }

        // ---- Totals ----
        OverviewCard(if (filter.isAll) "Totals" else "Totals · ${filter.label(now)}", action = "By month", onAction = { open(StatKind.SPENDING) }) {
            InfoRow("Fuel", Fmt.money(stats.fuelCost))
            InfoRow("Service", Fmt.money(stats.serviceCost))
            InfoRow("Expenses", Fmt.money(stats.expenseCost))
            InfoRow("Running costs", Fmt.money(stats.totalCost))
            if (stats.purchaseCost > 0.0) InfoRow("Vehicle purchase", Fmt.money(stats.purchaseCost))
            InfoRow("Miles tracked", stats.milesTracked?.let { Fmt.wholeMiles(it) } ?: "—")
            InfoRow("Fill-ups", "${stats.fillUps} · " + String.format(Locale.US, "%,.1f gal", stats.gallons))
        }
        Spacer(Modifier.height(40.dp))
    }

}

@Composable
internal fun RowScope.StatTile(label: String, value: String, sub: String, color: Color, onClick: (() -> Unit)? = null) {
    Card(
        modifier = Modifier
            .weight(1f)
            .clickable(enabled = onClick != null) { onClick?.invoke() },
        colors = CardDefaults.cardColors(
            containerColor = color.copy(alpha = 0.16f).compositeOver(MaterialTheme.colorScheme.surfaceContainerHigh)
        )
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = color)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            SubText(sub)
        }
    }
}

@Composable
internal fun OverviewCard(
    title: String,
    action: String? = null,
    onAction: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (action != null) TextButton(onClick = onAction) { Text(action) } else Spacer(Modifier.height(40.dp))
            }
            content()
        }
    }
}

internal fun agoText(days: Long): String = when {
    days < 0 -> "in ${-days} days"
    days == 0L -> "today"
    days < 45 -> "$days days ago"
    days < 365 * 2 -> "${days / 30} months ago"
    else -> String.format(Locale.US, "%.1f years ago", days / 365.0)
}

/** Log just the current mileage. */
@Composable
internal fun OdometerDialog(vehicleId: Long, current: Double?, onDismiss: () -> Unit) {
    val repo = Graph.repo
    var text by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(today()) }
    var error by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }

    fun save(value: Double) {
        repo.addReading(OdometerReading(vehicleId = vehicleId, date = date, odometer = value))
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update odometer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                NumberField(text, { text = it }, "Odometer", suffix = "mi", supporting = current?.let { "Last: ${Fmt.miles(it)}" }, decimals = 1)
                DateField("Date", date, { d -> if (d != null) date = d })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = Fmt.parse(text)
                if (v == null || v < 0) {
                    error = "Enter the odometer reading."
                } else {
                    val w = odometerWarning(date, v, repo.odometerPoints(vehicleId))
                    if (w != null) warning = w else save(v)
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    warning?.let { w ->
        OdometerWarningDialog(
            message = w,
            onSaveAnyway = {
                warning = null
                Fmt.parse(text)?.let { save(it) }
            },
            onFix = { warning = null }
        )
    }
}

@Composable
internal fun MpgChart(points: List<MpgPoint>) {
    val values = points.sortedBy { it.odometer }.map { it.mpg }
    val lineColor = Accents.Fuel
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val minV = values.min()
    val maxV = values.max()
    SubText("Low ${Fmt.mpg(minV)} · High ${Fmt.mpg(maxV)} · tap Details for each tank")
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(120.dp)
            .padding(top = 12.dp, bottom = 4.dp)
    ) {
        val range = if (maxV - minV > 0.0) maxV - minV else 1.0
        val stepX = if (values.size > 1) size.width / (values.size - 1) else 0f
        val pad = 8f
        val usable = size.height - pad * 2
        fun yOf(v: Double): Float = pad + (usable - ((v - minV) / range * usable)).toFloat()

        drawLine(axisColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2f)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = i * stepX
            if (i == 0) path.moveTo(x, yOf(v)) else path.lineTo(x, yOf(v))
        }
        drawPath(path, lineColor, style = Stroke(width = 5f))
        values.forEachIndexed { i, v ->
            drawCircle(lineColor, radius = 6f, center = Offset(i * stepX, yOf(v)))
        }
    }
}
