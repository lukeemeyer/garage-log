@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.R
import app.garagelog.data.DayRange
import app.garagelog.data.DateFilter
import app.garagelog.data.Expense
import app.garagelog.data.FuelEntry
import app.garagelog.data.MonthTotals
import app.garagelog.data.OdoEntry
import app.garagelog.data.OdometerReading
import app.garagelog.data.ServiceRecord
import app.garagelog.data.computeMpg
import app.garagelog.data.computeStats
import app.garagelog.data.milesPerDay
import app.garagelog.data.monthlyTotals
import app.garagelog.data.mpgByStation
import app.garagelog.data.odometerTimeline
import app.garagelog.data.priceStats
import app.garagelog.data.today
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/** Everything recorded for one vehicle, read once per change. */
private data class VehicleData(
    val fills: List<FuelEntry>,
    val services: List<ServiceRecord>,
    val expenses: List<Expense>,
    val readings: List<OdometerReading>
)

private val detailPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 40.dp)

@Composable
fun StatDetailScreen(nav: Navigator, screen: Screen.StatDetail) {
    val repo = Graph.repo
    val rev = repo.revision.intValue
    val vid = screen.vehicleId
    val vehicle = remember(rev, vid) { repo.vehicle(vid) }
    if (vehicle == null) {
        LaunchedEffect(Unit) { nav.backToHome() }
        return
    }
    val now = today()
    val filter = screen.filter
    val range = remember(filter) { filter.range(now) }
    val data = remember(rev, vid) { VehicleData(repo.fuel(vid), repo.services(vid), repo.expenses(vid), repo.readings(vid)) }
    val (title, accent) = when (screen.kind) {
        StatKind.ODOMETER -> "Odometer" to Accents.Overview
        StatKind.MPG -> "Fuel" to Accents.Fuel
        StatKind.COST_PER_MILE -> "Cost per mile" to Accents.Expenses
        StatKind.SPENDING -> "Spending" to Accents.Service
    }

    AccentTheme(accent) {
        Scaffold(
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = accent.copy(alpha = 0.14f).compositeOver(MaterialTheme.colorScheme.surface)
                    ),
                    title = {
                        Column {
                            Text(title, maxLines = 1)
                            Text(
                                vehicle.name + if (filter.isAll || screen.kind == StatKind.SPENDING) "" else " · ${filter.label(now)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { nav.back() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            }
        ) { padding ->
            val modifier = Modifier
                .fillMaxSize()
                .padding(padding)
            when (screen.kind) {
                StatKind.ODOMETER -> OdometerDetail(modifier, vid, data, range, accent)
                StatKind.MPG -> MpgDetail(modifier, nav, vid, data, range)
                StatKind.COST_PER_MILE -> CostDetail(modifier, data, range, filter)
                StatKind.SPENDING -> SpendingDetail(modifier, data, range, filter)
            }
        }
    }
}

private fun monthName(m: Int, style: TextStyle = TextStyle.SHORT) = Month.of(m).getDisplayName(style, Locale.US)

/** "J" for each month; the year where a new one starts when the chart spans years. */
private fun barLabel(m: MonthTotals, multiYear: Boolean): String =
    if (multiYear && m.month == 1) "'" + (m.year % 100).toString().padStart(2, '0') else monthName(m.month).take(1)

private fun costBars(months: List<MonthTotals>): List<Bar> {
    val multiYear = months.map { it.year }.distinct().size > 1
    return months.map { m ->
        Bar(listOf(m.fuel to Accents.Fuel, m.service to Accents.Service, m.expenses to Accents.Expenses), barLabel(m, multiYear))
    }
}

private val costLegend = listOf("Fuel" to Accents.Fuel, "Service" to Accents.Service, "Expenses" to Accents.Expenses)

@Composable
private fun Note(text: String, color: Color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = color)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
    }
}

// ---------------- Odometer ----------------

@Composable
private fun OdometerDetail(modifier: Modifier, vid: Long, data: VehicleData, range: DayRange, accent: Color) {
    val repo = Graph.repo
    val timeline = remember(data, range) { odometerTimeline(data.fills, data.services, data.expenses, data.readings, range) }
    val stats = remember(data, range) { computeStats(data.fills, data.services, data.expenses, data.readings, range) }
    val months = remember(data, range) { monthlyTotals(data.fills, data.services, data.expenses, data.readings, range).takeLast(12) }
    val perDay = milesPerDay(timeline)
    var showUpdate by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<OdoEntry?>(null) }

    LazyColumn(modifier, contentPadding = detailPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Current", stats.currentOdometer?.let { Fmt.odo(it) } ?: "—", "Tap to log a reading", accent,
                    onClick = { showUpdate = true })
                StatTile("Per month", perDay?.let { Fmt.wholeMiles(it * 30.44) } ?: "—",
                    perDay?.let { "${Fmt.wholeMiles(it)} a day" } ?: "Needs readings on 2 days", Accents.Fuel)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Miles tracked", stats.milesTracked?.let { Fmt.wholeMiles(it) } ?: "—", "First to last record", Accents.Service)
                StatTile("Per year", perDay?.let { Fmt.wholeMiles(it * 365.25) } ?: "—", "At this pace", Accents.Expenses)
            }
        }
        if (timeline.size >= 2) {
            item {
                OverviewCard("Mileage over time") {
                    val pts = timeline.reversed()
                    LineChart(pts.map { it.date.toDouble() }, pts.map { it.odometer }, accent)
                    SubText("${Fmt.date(pts.first().date)} to ${Fmt.date(pts.last().date)}")
                }
            }
        }
        if (months.count { it.miles != null } >= 2) {
            item {
                OverviewCard("Miles per month") {
                    val multiYear = months.map { it.year }.distinct().size > 1
                    BarChart(months.map { Bar(listOf((it.miles ?: 0.0) to accent), barLabel(it, multiYear)) })
                    val best = months.filter { it.miles != null }.maxByOrNull { it.miles!! }
                    if (best != null) SubText("Most: ${monthName(best.month, TextStyle.FULL)} ${best.year}, ${Fmt.wholeMiles(best.miles!!)}")
                }
            }
        }
        item {
            Column {
                SectionTitle("Every reading")
                SubText("Readings you logged by hand can be deleted here. The rest come from your fill-ups, services and expenses.")
            }
        }
        // No keys: two records can share a date, mileage and name.
        items(timeline) { e ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(R.drawable.ic_overview, accent, size = 34)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(Fmt.miles(e.odometer), style = MaterialTheme.typography.titleMedium)
                        SubText("${Fmt.date(e.date)} · ${e.source}")
                    }
                    if (e.readingId != null) {
                        IconButton(onClick = { toDelete = e }) { Icon(Icons.Filled.Delete, contentDescription = "Delete reading") }
                    }
                }
            }
        }
    }

    if (showUpdate) OdometerDialog(vid, stats.currentOdometer, onDismiss = { showUpdate = false })
    toDelete?.let { e ->
        ConfirmDialog(
            title = "Delete this reading?",
            text = "${Fmt.miles(e.odometer)} on ${Fmt.date(e.date)}",
            confirmLabel = "Delete",
            onConfirm = {
                e.readingId?.let { repo.deleteReading(it) }
                toDelete = null
            },
            onDismiss = { toDelete = null }
        )
    }
}

// ---------------- MPG ----------------

@Composable
private fun MpgDetail(modifier: Modifier, nav: Navigator, vid: Long, data: VehicleData, range: DayRange) {
    val points = remember(data, range) { computeMpg(data.fills).filter { it.date in range } }
    val byId = remember(data) { data.fills.associateBy { it.id } }
    val stations = remember(data, points) { mpgByStation(data.fills, points) }
    val inRange = remember(data, range) { data.fills.filter { it.date in range }.sortedBy { it.date } }
    val prices = remember(inRange) { priceStats(inRange) }
    if (points.isEmpty() && prices == null) {
        EmptyState("No fill-ups yet.\nMPG shows after your second full tank; prices after your first fill-up.")
        return
    }
    val median = points.map { it.mpg }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
    fun looksOff(mpg: Double) = points.size >= 4 && (mpg < median * 0.6 || mpg > median * 1.6)
    val offCount = points.count { looksOff(it.mpg) }

    LazyColumn(modifier, contentPadding = detailPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (points.isEmpty()) {
            item { Note("No MPG yet. It's worked out between two full fill-ups, so it shows after your second full tank.") }
        } else mpgSection(nav, vid, points, stations, offCount, ::looksOff)
        if (prices != null) priceSection(prices, inRange)
        if (points.isNotEmpty()) tankList(nav, vid, points, byId, ::looksOff)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.mpgSection(
    nav: Navigator,
    vid: Long,
    points: List<app.garagelog.data.MpgPoint>,
    stations: List<app.garagelog.data.StationMpg>,
    offCount: Int,
    looksOff: (Double) -> Boolean
) {
    val avg = points.sumOf { it.miles } / points.sumOf { it.gallons }
    val best = points.maxBy { it.mpg }
    val worst = points.minBy { it.mpg }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Average", String.format(Locale.US, "%.1f", avg), "${points.size} tank${if (points.size == 1) "" else "s"}", Accents.Fuel)
                StatTile("Last tank", String.format(Locale.US, "%.1f", points.last().mpg), Fmt.date(points.last().date), Accents.Overview)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Best", String.format(Locale.US, "%.1f", best.mpg), Fmt.date(best.date), Accents.Expenses,
                    onClick = { nav.go(Screen.EditFuel(vid, best.fuelId)) })
                StatTile("Worst", String.format(Locale.US, "%.1f", worst.mpg), Fmt.date(worst.date), Accents.Service,
                    onClick = { nav.go(Screen.EditFuel(vid, worst.fuelId)) })
            }
        }
        if (points.size >= 2) {
            item {
                OverviewCard("MPG per tank") {
                    LineChart(points.map { it.date.toDouble() }, points.map { it.mpg }, Accents.Fuel)
                    SubText("Low ${Fmt.mpg(worst.mpg)} · High ${Fmt.mpg(best.mpg)}")
                }
            }
        }
        if (offCount > 0) {
            item {
                Note(
                    "$offCount tank${if (offCount == 1) " looks" else "s look"} off (marked below). That usually means a missed fill-up " +
                        "or an odometer typo. Tap one to check it, or tick \"Missed logging the previous fill-up\" on it.",
                    MaterialTheme.colorScheme.error.copy(alpha = 0.12f).compositeOver(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
            }
        }
        if (stations.size > 1 || (stations.size == 1 && stations[0].station != "No station")) {
            item {
                OverviewCard("By station") {
                    stations.forEach { s ->
                        InfoRow(s.station, "${Fmt.mpg(s.mpg)} · ${s.tanks} tank${if (s.tanks == 1) "" else "s"}")
                    }
                    SubText("Each tank counts toward the station where you filled it back up.")
                }
            }
        }
}

private fun androidx.compose.foundation.lazy.LazyListScope.priceSection(prices: app.garagelog.data.PriceStats, fills: List<FuelEntry>) {
    item {
        OverviewCard("Price per gallon") {
            val priced = fills.filter { it.pricePerGallon > 0.0 }
            if (priced.size >= 2) {
                LineChart(priced.map { it.date.toDouble() }, priced.map { it.pricePerGallon }, Accents.Expenses)
            }
            InfoRow("Average paid", Fmt.pricePerGallon(prices.average))
            InfoRow("Lowest", "${Fmt.pricePerGallon(prices.lowest.pricePerGallon)} · ${Fmt.date(prices.lowest.date)}")
            InfoRow("Highest", "${Fmt.pricePerGallon(prices.highest.pricePerGallon)} · ${Fmt.date(prices.highest.date)}")
            if (priced.size >= 2) SubText("${Fmt.date(priced.first().date)} to ${Fmt.date(priced.last().date)}")
        }
    }
    if (prices.byStation.size > 1) {
        item {
            OverviewCard("Price by station") {
                prices.byStation.forEach { s ->
                    InfoRow(s.station, "${Fmt.pricePerGallon(s.average)} · ${s.fillUps} fill-up${if (s.fillUps == 1) "" else "s"}")
                }
                SubText("Average paid at each, cheapest first. Prices move over time, so a station you mostly used months ago can look cheaper or pricier than it is now.")
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.tankList(
    nav: Navigator,
    vid: Long,
    points: List<app.garagelog.data.MpgPoint>,
    byId: Map<Long, FuelEntry>,
    looksOff: (Double) -> Boolean
) {
        item { SectionTitle("Every tank") }
        items(points.reversed(), key = { it.fuelId }) { p ->
            val f = byId[p.fuelId]
            RecordCard(
                icon = R.drawable.ic_fuel,
                accent = if (looksOff(p.mpg)) MaterialTheme.colorScheme.error else Accents.Fuel,
                title = Fmt.mpg(p.mpg),
                trailing = Fmt.date(p.date),
                lines = listOf(
                    "${Fmt.wholeMiles(p.miles)} on ${Fmt.gallons(p.gallons)}",
                    listOfNotNull(
                        f?.station?.ifBlank { null },
                        if (looksOff(p.mpg)) "Looks off: check this fill-up and the one before" else null
                    ).joinToString(" · ")
                ),
                onClick = { nav.go(Screen.EditFuel(vid, p.fuelId)) }
            )
        }
        item { SubText("MPG is worked out between full fill-ups. Partial fills add their gallons to the tank they're in.") }
}

// ---------------- Cost per mile ----------------

@Composable
private fun CostDetail(modifier: Modifier, data: VehicleData, range: DayRange, filter: DateFilter) {
    val stats = remember(data, range) { computeStats(data.fills, data.services, data.expenses, data.readings, range) }
    val months = remember(data, range) { monthlyTotals(data.fills, data.services, data.expenses, data.readings, range) }
    val miles = stats.milesTracked
    fun per(v: Double) = if (miles != null && miles > 0.0) Fmt.perMile(v / miles) else "—"

    LazyColumn(modifier, contentPadding = detailPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Per mile", stats.costPerMile?.let { String.format(Locale.US, "$%.2f", it) } ?: "—",
                    miles?.let { "Over ${Fmt.wholeMiles(it)}" } ?: "Needs 2 odometer readings", Accents.Expenses)
                StatTile("Running costs", Fmt.money(stats.totalCost), "Fuel, service & expenses", Accents.Service)
            }
        }
        item {
            OverviewCard("Where it goes") {
                InfoRow("Fuel", "${Fmt.money(stats.fuelCost)} · ${per(stats.fuelCost)}")
                InfoRow("Service", "${Fmt.money(stats.serviceCost)} · ${per(stats.serviceCost)}")
                InfoRow("Expenses", "${Fmt.money(stats.expenseCost)} · ${per(stats.expenseCost)}")
                InfoRow("Total", "${Fmt.money(stats.totalCost)} · ${per(stats.totalCost)}")
                if (stats.purchaseCost > 0.0) {
                    SubText(
                        "The vehicle purchase (${Fmt.money(stats.purchaseCost)}) isn't counted, since it's a one-time cost. " +
                            "With it, it'd be ${per(stats.totalWithPurchase)}."
                    )
                }
                SubText("Miles run from the first to the last odometer logged${if (filter.isAll) "" else " in these dates"}.")
            }
        }
        if (months.size >= 2) {
            item {
                OverviewCard("By month") {
                    BarChart(costBars(months.takeLast(24)))
                    Legend(costLegend)
                }
            }
        }
        item { SectionTitle("Month by month") }
        items(months.reversed(), key = { it.year * 12 + it.month }) { m ->
            MonthRow(m, m.miles?.let { mi -> "${Fmt.wholeMiles(mi)}" + (m.costPerMile?.let { " · ${Fmt.perMile(it)}" } ?: "") } ?: "No mileage logged")
        }
    }
}

@Composable
private fun MonthRow(m: MonthTotals, detail: String) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row {
                Text("${monthName(m.month, TextStyle.FULL)} ${m.year}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(Fmt.money(m.running), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(detail, style = MaterialTheme.typography.bodyMedium)
            if (m.purchase > 0.0) SubText("Plus the vehicle purchase, ${Fmt.money(m.purchase)}")
        }
    }
}

// ---------------- Spending ----------------

@Composable
private fun SpendingDetail(modifier: Modifier, data: VehicleData, range: DayRange, filter: DateFilter) {
    val now = today()
    val years = remember(data) {
        (data.fills.map { it.date } + data.services.map { it.date } + data.expenses.map { it.date } + listOf(now))
            .map { LocalDate.ofEpochDay(it).year }.distinct().sortedDescending()
    }
    val choices: List<Pair<String, DayRange>> = remember(years, filter) {
        (if (filter.isAll) emptyList() else listOf(filter.label(now) to range)) +
            years.map { it.toString() to DayRange.year(it) } + listOf("All time" to DayRange.ALL)
    }
    var selected by remember { mutableIntStateOf(0) }
    val (label, r) = choices[selected.coerceIn(0, choices.lastIndex)]
    val stats = remember(data, r) { computeStats(data.fills, data.services, data.expenses, data.readings, r) }
    val months = remember(data, r) { monthlyTotals(data.fills, data.services, data.expenses, data.readings, r) }
    val byCategory = remember(data, r) {
        data.expenses.filter { it.date in r }.groupBy { it.category.trim() }
            .map { (c, xs) -> c to xs.sumOf { it.amount } }.sortedByDescending { it.second }
    }
    val byItem = remember(data, r) {
        data.services.filter { it.date in r }.flatMap { it.items }.groupBy { it.name.trim() }
            .map { (n, xs) -> n to xs.sumOf { it.cost } }.filter { it.second > 0.0 }.sortedByDescending { it.second }
    }

    LazyColumn(modifier, contentPadding = detailPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEachIndexed { i, (name, _) ->
                    FilterChip(selected = i == selected, onClick = { selected = i }, label = { Text(name) })
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Spent", Fmt.money(stats.totalCost), label, Accents.Service)
                val n = months.size.coerceAtLeast(1)
                StatTile("Per month", Fmt.money(stats.totalCost / n), "Over $n month${if (n == 1) "" else "s"}", Accents.Expenses)
            }
        }
        if (months.isNotEmpty()) {
            item {
                OverviewCard("By month") {
                    BarChart(costBars(months.takeLast(24)))
                    Legend(costLegend)
                    if (months.size > 24) SubText("Showing the last 24 months.")
                }
            }
        }
        item {
            OverviewCard("Breakdown") {
                InfoRow("Fuel", Fmt.money(stats.fuelCost))
                InfoRow("Service", Fmt.money(stats.serviceCost))
                InfoRow("Expenses", Fmt.money(stats.expenseCost))
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text("Running costs", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(Fmt.money(stats.totalCost), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
                if (stats.purchaseCost > 0.0) InfoRow("Vehicle purchase", Fmt.money(stats.purchaseCost))
                InfoRow("Fill-ups", "${stats.fillUps} · " + String.format(Locale.US, "%,.1f gal", stats.gallons))
                InfoRow("Services", stats.serviceCount.toString())
            }
        }
        if (byCategory.isNotEmpty()) {
            item {
                OverviewCard("Expenses by category") {
                    byCategory.forEach { (c, v) -> InfoRow(c, Fmt.money(v)) }
                }
            }
        }
        if (byItem.isNotEmpty()) {
            item {
                OverviewCard("Service by item") {
                    byItem.take(10).forEach { (n, v) -> InfoRow(n, Fmt.money(v)) }
                    if (byItem.size > 10) SubText("and ${byItem.size - 10} more")
                }
            }
        }
        val listed = months.reversed().filter { it.running > 0.0 || it.purchase > 0.0 }
        if (listed.isNotEmpty()) item { SectionTitle("Month by month") }
        items(listed, key = { it.year * 12 + it.month }) { m ->
            MonthRow(m, "Fuel ${Fmt.money(m.fuel)} · Service ${Fmt.money(m.service)} · Expenses ${Fmt.money(m.expenses)}")
        }
    }
}
