@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import app.garagelog.R
import app.garagelog.data.DueState
import app.garagelog.data.reminderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.data.Document
import app.garagelog.data.DocumentStore
import app.garagelog.data.computeMpg
import app.garagelog.data.computeStats
import app.garagelog.data.DateFilter
import app.garagelog.data.DayRange
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material.icons.filled.Search
import app.garagelog.data.today
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val listPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp)

@Composable
fun VehicleScreen(nav: Navigator, screen: Screen.VehicleDetail) {
    val repo = Graph.repo
    val rev = repo.revision.intValue
    val vehicle = remember(rev, screen.vehicleId) { repo.vehicle(screen.vehicleId) }
    if (vehicle == null) {
        LaunchedEffect(Unit) { nav.backToHome() }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tab = screen.tab
    val accent = Accents.forTab(tab)
    val filter = screen.filter
    val range = remember(filter) { filter.range(today()) }
    var showFilter by remember { mutableStateOf(false) }
    val overdue = remember(rev, screen.vehicleId) {
        val odo = repo.currentOdometer(screen.vehicleId)
        repo.reminders(screen.vehicleId).count { reminderState(it, today(), odo) == DueState.OVERDUE }
    }
    val rangeStats = remember(rev, screen.vehicleId, filter) {
        if (filter.isAll) null else computeStats(
            repo.fuel(screen.vehicleId), repo.services(screen.vehicleId),
            repo.expenses(screen.vehicleId), repo.readings(screen.vehicleId), range
        )
    }

    var pendingDoc by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    var showAddMenu by remember { mutableStateOf(false) }
    val picker = rememberDocumentPicker { uri, name -> pendingDoc = uri to name }

    AccentTheme(accent) {
    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = accent.copy(alpha = 0.14f).compositeOver(MaterialTheme.colorScheme.surface)
                ),
                title = {
                    Column {
                        Text(vehicle.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (vehicle.subtitle.isNotBlank()) {
                            Text(
                                vehicle.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { nav.go(Screen.Search(vehicle.id)) }) {
                        Icon(Icons.Filled.Search, contentDescription = "Search")
                    }
                    IconButton(onClick = { showFilter = true }) {
                        Icon(
                            Icons.Filled.DateRange,
                            contentDescription = "Filter by date",
                            tint = if (filter.isAll) LocalContentColor.current else accent
                        )
                    }
                    IconButton(onClick = { nav.go(Screen.Reminders(vehicle.id)) }) {
                        if (overdue > 0) {
                            BadgedBox(badge = { Badge { Text(overdue.toString()) } }) {
                                Icon(painterResource(R.drawable.ic_bell), contentDescription = "Reminders, $overdue overdue",
                                    modifier = Modifier.size(24.dp))
                            }
                        } else {
                            Icon(painterResource(R.drawable.ic_bell), contentDescription = "Reminders", modifier = Modifier.size(24.dp))
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            when (tab) {
                Tabs.FUEL -> AddButton("Fill-up") { nav.go(Screen.EditFuel(vehicle.id, null)) }
                Tabs.SERVICE -> AddButton("Service") { nav.go(Screen.EditService(vehicle.id, null)) }
                Tabs.EXPENSES -> AddButton("Expense") { nav.go(Screen.EditExpense(vehicle.id, null)) }
                Tabs.DOCS -> Box {
                    AddButton("Document") { showAddMenu = true }
                    DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Choose a file") },
                            onClick = {
                                showAddMenu = false
                                picker.pickFile()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Take a photo") },
                            onClick = {
                                showAddMenu = false
                                picker.takePhoto()
                            }
                        )
                    }
                }
                else -> Unit
            }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            ScrollableTabRow(
                selectedTabIndex = tab,
                edgePadding = 0.dp,
                containerColor = accent.copy(alpha = 0.14f).compositeOver(MaterialTheme.colorScheme.surface)
            ) {
                Tabs.TITLES.forEachIndexed { i, title ->
                    Tab(
                        selected = i == tab,
                        onClick = { nav.replaceTop(screen.copy(tab = i)) },
                        text = { Text(title) },
                        icon = { Icon(painterResource(tabIcon(i)), contentDescription = null, modifier = Modifier.size(20.dp)) },
                        selectedContentColor = Accents.forTab(i),
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (rangeStats != null) {
                FilterSummary(
                    filter = filter,
                    stats = rangeStats,
                    accent = accent,
                    onEdit = { showFilter = true },
                    onClear = { nav.replaceTop(screen.copy(filter = DateFilter())) }
                )
            }
            when (tab) {
                Tabs.FUEL -> FuelTab(nav, vehicle.id, rev, filter, range)
                Tabs.SERVICE -> ServiceTab(nav, vehicle.id, rev, filter, range)
                Tabs.EXPENSES -> ExpensesTab(nav, vehicle.id, rev, filter, range)
                Tabs.DOCS -> DocsTab(vehicle.id, rev, filter, range)
                else -> OverviewTab(nav, vehicle, rev, filter, range)
            }
        }
    }
    }

    if (showFilter) {
        DateFilterDialog(
            current = filter,
            onPick = {
                showFilter = false
                nav.replaceTop(screen.copy(filter = it))
            },
            onDismiss = { showFilter = false }
        )
    }

    pendingDoc?.let { (uri, suggested) ->
        NameDocumentDialog(
            initial = suggested,
            onDismiss = {
                pendingDoc = null
                DocumentStore.clearCameraCache(context)
            },
            onConfirm = { finalName ->
                pendingDoc = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { DocumentStore.importFile(context, uri, repo.docsDir) }
                    }
                    result.onSuccess { imported ->
                        repo.addDocument(
                            Document(
                                vehicleId = vehicle.id,
                                fileName = imported.fileName,
                                displayName = finalName,
                                mimeType = imported.mimeType,
                                addedDate = today()
                            )
                        )
                    }.onFailure {
                        Toast.makeText(context, "Couldn't add the document: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                    DocumentStore.clearCameraCache(context)
                }
            }
        )
    }
}

internal fun tabIcon(tab: Int): Int = when (tab) {
    Tabs.FUEL -> R.drawable.ic_fuel
    Tabs.SERVICE -> R.drawable.ic_wrench
    Tabs.EXPENSES -> R.drawable.ic_receipt
    Tabs.DOCS -> R.drawable.ic_doc
    else -> R.drawable.ic_overview
}

/** A list row: colored icon on the left, title and amount, then details. */
@Composable
internal fun RecordCard(icon: Int, accent: androidx.compose.ui.graphics.Color, title: String, trailing: String, lines: List<String>, onClick: () -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, accent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(trailing, style = MaterialTheme.typography.titleMedium, color = accent)
                }
                lines.filter { it.isNotBlank() }.forEachIndexed { i, line ->
                    if (i == 0) Text(line, style = MaterialTheme.typography.bodyMedium) else SubText(line)
                }
            }
        }
    }
}

@Composable
private fun AddButton(label: String, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
        text = { Text(label) }
    )
}

@Composable
internal fun SubText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

// ---------------- Fuel ----------------

@Composable
private fun FuelTab(nav: Navigator, vehicleId: Long, rev: Int, filter: DateFilter, range: DayRange) {
    val repo = Graph.repo
    val all = remember(rev, vehicleId) { repo.fuel(vehicleId) }
    val mpgById = remember(all) { computeMpg(all).associate { it.fuelId to it.mpg } }
    val fills = remember(all, range) { all.filter { it.date in range } }
    if (all.isEmpty()) {
        EmptyState("No fill-ups yet.\nTap \"Fill-up\" after your next trip to the pump.")
        return
    }
    if (fills.isEmpty()) {
        FilteredEmpty(filter, "fill-ups")
        return
    }
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "trends") {
            val gal = fills.sumOf { it.gallons }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SubText(
                    "${fills.size} fill-up${if (fills.size == 1) "" else "s"}" +
                        (if (gal > 0.0) " · avg ${Fmt.pricePerGallon(fills.sumOf { it.total } / gal)}" else ""),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { nav.go(Screen.StatDetail(vehicleId, StatKind.MPG, filter)) }) {
                    Text("Price & MPG charts")
                }
            }
        }
        items(fills, key = { it.id }) { f ->
            val mpg = mpgById[f.id]
            val extras = buildList {
                if (mpg != null) add(Fmt.mpg(mpg))
                if (!f.fullTank) add("Partial fill")
                if (f.missedPrevious) add("Missed previous fill-up")
            }
            RecordCard(
                icon = R.drawable.ic_fuel,
                accent = Accents.Fuel,
                title = f.station.ifBlank { Fmt.date(f.date) },
                trailing = Fmt.money(f.total),
                lines = listOf(
                    "${Fmt.gallons(f.gallons)} at ${Fmt.pricePerGallon(f.pricePerGallon)}",
                    listOfNotNull(if (f.station.isNotBlank()) Fmt.date(f.date) else null, Fmt.miles(f.odometer)).joinToString(" · ") +
                        (if (extras.isNotEmpty()) " · " + extras.joinToString(" · ") else "")
                ),
                onClick = { nav.go(Screen.EditFuel(vehicleId, f.id)) }
            )
        }
    }
}

// ---------------- Service ----------------

@Composable
private fun ServiceTab(nav: Navigator, vehicleId: Long, rev: Int, filter: DateFilter, range: DayRange) {
    val repo = Graph.repo
    val allServices = remember(rev, vehicleId) { repo.services(vehicleId) }
    val services = remember(allServices, range) { allServices.filter { it.date in range } }
    val docCounts = remember(rev, vehicleId) {
        repo.documentsForVehicle(vehicleId).mapNotNull { it.serviceId }.groupingBy { it }.eachCount()
    }
    if (services.isEmpty()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
            RemindersChip(nav, vehicleId, rev)
            if (allServices.isEmpty()) {
                EmptyState("No service records yet.\nLog oil changes, tires, repairs and anything else done to the vehicle.")
            } else {
                FilteredEmpty(filter, "services")
            }
        }
        return
    }
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { RemindersChip(nav, vehicleId, rev) }
        items(services, key = { it.id }) { s ->
            val n = docCounts[s.id] ?: 0
            RecordCard(
                icon = R.drawable.ic_wrench,
                accent = Accents.Service,
                title = s.items.joinToString(", ") { it.name }.ifBlank { "Service" },
                trailing = Fmt.money(s.total),
                lines = listOf(
                    listOfNotNull(Fmt.date(s.date), Fmt.miles(s.odometer)).joinToString(" · "),
                    listOfNotNull(s.shop.ifBlank { null }, if (n > 0) "$n attachment${if (n == 1) "" else "s"}" else null).joinToString(" · ")
                ),
                onClick = { nav.go(Screen.EditService(vehicleId, s.id)) }
            )
        }
    }
}

/** Service reminders live behind this chip instead of filling the screen. */
@Composable
private fun RemindersChip(nav: Navigator, vehicleId: Long, rev: Int) {
    val repo = Graph.repo
    val summary = remember(rev, vehicleId) {
        val odo = repo.currentOdometer(vehicleId)
        val states = repo.reminders(vehicleId).map { reminderState(it, today(), odo) }
        Triple(states.size, states.count { it == DueState.OVERDUE }, states.count { it == DueState.SOON })
    }
    val (total, overdue, soon) = summary
    val label = when {
        total == 0 -> "Set up service reminders"
        overdue > 0 -> "Reminders · $overdue overdue"
        soon > 0 -> "Reminders · $soon due soon"
        else -> "Reminders · all good"
    }
    AssistChip(
        onClick = { nav.go(Screen.Reminders(vehicleId)) },
        label = { Text(label) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_bell), contentDescription = null, modifier = Modifier.size(18.dp)) },
        colors = AssistChipDefaults.assistChipColors(
            labelColor = if (overdue > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            leadingIconContentColor = if (overdue > 0) MaterialTheme.colorScheme.error else Accents.Service
        )
    )
}

// ---------------- Expenses ----------------

@Composable
private fun ExpensesTab(nav: Navigator, vehicleId: Long, rev: Int, filter: DateFilter, range: DayRange) {
    val repo = Graph.repo
    val allExpenses = remember(rev, vehicleId) { repo.expenses(vehicleId) }
    val expenses = remember(allExpenses, range) { allExpenses.filter { it.date in range } }
    val docCounts = remember(rev, vehicleId) {
        repo.documentsForVehicle(vehicleId).mapNotNull { it.expenseId }.groupingBy { it }.eachCount()
    }
    if (allExpenses.isEmpty()) {
        EmptyState("No expenses yet.\nRegistration, insurance, tolls, parking, car washes and the like go here.")
        return
    }
    if (expenses.isEmpty()) {
        FilteredEmpty(filter, "expenses")
        return
    }
    val yearTotal = allExpenses.filter { java.time.LocalDate.ofEpochDay(it.date).year == java.time.LocalDate.now().year }
        .sumOf { it.amount }
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            SubText(
                if (filter.isAll) "This year: ${Fmt.money(yearTotal)} · All time: ${Fmt.money(allExpenses.sumOf { it.amount })}"
                else "${expenses.size} expense${if (expenses.size == 1) "" else "s"}: ${Fmt.money(expenses.sumOf { it.amount })}"
            )
        }
        items(expenses, key = { it.id }) { e ->
            val n = docCounts[e.id] ?: 0
            RecordCard(
                icon = R.drawable.ic_receipt,
                accent = Accents.Expenses,
                title = e.category,
                trailing = Fmt.money(e.amount),
                lines = listOf(
                    listOfNotNull(Fmt.date(e.date), e.odometer?.let { Fmt.miles(it) }).joinToString(" · "),
                    listOfNotNull(e.notes.ifBlank { null }, if (n > 0) "$n attachment${if (n == 1) "" else "s"}" else null).joinToString(" · ")
                ),
                onClick = { nav.go(Screen.EditExpense(vehicleId, e.id)) }
            )
        }
    }
}

// ---------------- Documents ----------------

@Composable
private fun DocsTab(vehicleId: Long, rev: Int, filter: DateFilter, range: DayRange) {
    val repo = Graph.repo
    val context = LocalContext.current
    val allDocs = remember(rev, vehicleId) { repo.documentsForVehicle(vehicleId) }
    val docs = remember(allDocs, range) { allDocs.filter { it.addedDate in range } }
    val serviceLabels = remember(rev, vehicleId) {
        repo.services(vehicleId).associate { s ->
            s.id to "${s.items.firstOrNull()?.name ?: "Service"}, ${Fmt.date(s.date)}"
        }
    }
    val expenseLabels = remember(rev, vehicleId) {
        repo.expenses(vehicleId).associate { e -> e.id to "${e.category}, ${Fmt.date(e.date)}" }
    }
    var toDelete by remember { mutableStateOf<Document?>(null) }

    if (allDocs.isEmpty()) {
        EmptyState("No documents yet.\nAdd your registration, insurance card, title, manuals or receipts.")
        return
    }
    if (docs.isEmpty()) {
        FilteredEmpty(filter, "documents added")
        return
    }
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(docs, key = { it.id }) { d ->
            Card(
                Modifier
                    .fillMaxWidth()
                    .clickable { DocumentStore.open(context, repo.docsDir, d) }
            ) {
                Row(
                    Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconBadge(R.drawable.ic_doc, Accents.Docs)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.displayName, style = MaterialTheme.typography.titleMedium)
                        val attachedTo = d.serviceId?.let { serviceLabels[it] }
                            ?: d.expenseId?.let { expenseLabels[it] }
                            ?: "Vehicle document"
                        SubText("$attachedTo · ${kindOf(d.mimeType)} · added ${Fmt.date(d.addedDate)}")
                    }
                    IconButton(onClick = { toDelete = d }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete document")
                    }
                }
            }
        }
    }

    toDelete?.let { d ->
        ConfirmDialog(
            title = "Delete document?",
            text = "\"${d.displayName}\" will be removed from this phone. Backups you already made still have it.",
            confirmLabel = "Delete",
            onConfirm = {
                repo.deleteDocument(d)
                toDelete = null
            },
            onDismiss = { toDelete = null }
        )
    }
}

internal fun kindOf(mime: String): String = when {
    mime.startsWith("image/") -> "Photo"
    mime == "application/pdf" -> "PDF"
    else -> "File"
}
