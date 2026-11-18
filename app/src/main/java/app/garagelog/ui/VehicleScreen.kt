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
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.data.Document
import app.garagelog.data.DocumentStore
import app.garagelog.data.computeMpg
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

    var pendingDoc by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    var showAddMenu by remember { mutableStateOf(false) }
    val picker = rememberDocumentPicker { uri, name -> pendingDoc = uri to name }

    Scaffold(
        topBar = {
            TopAppBar(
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
                    IconButton(onClick = { nav.go(Screen.EditVehicle(vehicle.id)) }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit vehicle")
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
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                Tabs.TITLES.forEachIndexed { i, title ->
                    Tab(
                        selected = i == tab,
                        onClick = { nav.replaceTop(screen.copy(tab = i)) },
                        text = { Text(title) }
                    )
                }
            }
            when (tab) {
                Tabs.FUEL -> FuelTab(nav, vehicle.id, rev)
                Tabs.SERVICE -> ServiceTab(nav, vehicle.id, rev)
                Tabs.EXPENSES -> ExpensesTab(nav, vehicle.id, rev)
                Tabs.DOCS -> DocsTab(vehicle.id, rev)
                else -> OverviewTab(nav, vehicle, rev)
            }
        }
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

@Composable
private fun AddButton(label: String, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
        text = { Text(label) }
    )
}

@Composable
internal fun SubText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

// ---------------- Fuel ----------------

@Composable
private fun FuelTab(nav: Navigator, vehicleId: Long, rev: Int) {
    val repo = Graph.repo
    val fills = remember(rev, vehicleId) { repo.fuel(vehicleId) }
    val mpgById = remember(fills) { computeMpg(fills).associate { it.fuelId to it.mpg } }
    if (fills.isEmpty()) {
        EmptyState("No fill-ups yet.\nTap \"Fill-up\" after your next trip to the pump.")
        return
    }
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(fills, key = { it.id }) { f ->
            Card(
                Modifier
                    .fillMaxWidth()
                    .clickable { nav.go(Screen.EditFuel(vehicleId, f.id)) }
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(Fmt.date(f.date), style = MaterialTheme.typography.titleMedium)
                        Text(Fmt.money(f.total), style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "${Fmt.miles(f.odometer)} · ${Fmt.gallons(f.gallons)} at ${Fmt.pricePerGallon(f.pricePerGallon)}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    val mpg = mpgById[f.id]
                    val extras = buildList {
                        if (mpg != null) add(Fmt.mpg(mpg))
                        if (!f.fullTank) add("Partial fill")
                        if (f.missedPrevious) add("Missed previous fill-up")
                        if (f.station.isNotBlank()) add(f.station)
                    }
                    if (extras.isNotEmpty()) SubText(extras.joinToString(" · "))
                }
            }
        }
    }
}

// ---------------- Service ----------------

@Composable
private fun ServiceTab(nav: Navigator, vehicleId: Long, rev: Int) {
    val repo = Graph.repo
    val services = remember(rev, vehicleId) { repo.services(vehicleId) }
    val docCounts = remember(rev, vehicleId) {
        repo.documentsForVehicle(vehicleId).mapNotNull { it.serviceId }.groupingBy { it }.eachCount()
    }
    if (services.isEmpty()) {
        EmptyState("No service records yet.\nLog oil changes, tires, repairs and anything else done to the vehicle.")
        return
    }
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(services, key = { it.id }) { s ->
            Card(
                Modifier
                    .fillMaxWidth()
                    .clickable { nav.go(Screen.EditService(vehicleId, s.id)) }
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(Fmt.date(s.date), style = MaterialTheme.typography.titleMedium)
                        Text(Fmt.money(s.total), style = MaterialTheme.typography.titleMedium)
                    }
                    Text(s.items.joinToString(", ") { it.name }.ifBlank { "Service" }, style = MaterialTheme.typography.bodyMedium)
                    val extras = buildList {
                        add(Fmt.miles(s.odometer))
                        if (s.shop.isNotBlank()) add(s.shop)
                        val n = docCounts[s.id] ?: 0
                        if (n > 0) add("$n attachment${if (n == 1) "" else "s"}")
                    }
                    SubText(extras.joinToString(" · "))
                }
            }
        }
    }
}

// ---------------- Expenses ----------------

@Composable
private fun ExpensesTab(nav: Navigator, vehicleId: Long, rev: Int) {
    val repo = Graph.repo
    val expenses = remember(rev, vehicleId) { repo.expenses(vehicleId) }
    val docCounts = remember(rev, vehicleId) {
        repo.documentsForVehicle(vehicleId).mapNotNull { it.expenseId }.groupingBy { it }.eachCount()
    }
    if (expenses.isEmpty()) {
        EmptyState("No expenses yet.\nRegistration, insurance, tolls, parking, car washes and the like go here.")
        return
    }
    val yearTotal = expenses.filter { java.time.LocalDate.ofEpochDay(it.date).year == java.time.LocalDate.now().year }
        .sumOf { it.amount }
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            SubText("This year: ${Fmt.money(yearTotal)} · All time: ${Fmt.money(expenses.sumOf { it.amount })}")
        }
        items(expenses, key = { it.id }) { e ->
            Card(
                Modifier
                    .fillMaxWidth()
                    .clickable { nav.go(Screen.EditExpense(vehicleId, e.id)) }
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(e.category, style = MaterialTheme.typography.titleMedium)
                        Text(Fmt.money(e.amount), style = MaterialTheme.typography.titleMedium)
                    }
                    val extras = buildList {
                        add(Fmt.date(e.date))
                        e.odometer?.let { add(Fmt.miles(it)) }
                        if (e.notes.isNotBlank()) add(e.notes)
                        val n = docCounts[e.id] ?: 0
                        if (n > 0) add("$n attachment${if (n == 1) "" else "s"}")
                    }
                    SubText(extras.joinToString(" · "))
                }
            }
        }
    }
}

// ---------------- Documents ----------------

@Composable
private fun DocsTab(vehicleId: Long, rev: Int) {
    val repo = Graph.repo
    val context = LocalContext.current
    val docs = remember(rev, vehicleId) { repo.documentsForVehicle(vehicleId) }
    val serviceLabels = remember(rev, vehicleId) {
        repo.services(vehicleId).associate { s ->
            s.id to "${s.items.firstOrNull()?.name ?: "Service"}, ${Fmt.date(s.date)}"
        }
    }
    val expenseLabels = remember(rev, vehicleId) {
        repo.expenses(vehicleId).associate { e -> e.id to "${e.category}, ${Fmt.date(e.date)}" }
    }
    var toDelete by remember { mutableStateOf<Document?>(null) }

    if (docs.isEmpty()) {
        EmptyState("No documents yet.\nAdd your registration, insurance card, title, manuals or receipts.")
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
