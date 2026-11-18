@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.garagelog.Graph
import app.garagelog.data.Document
import app.garagelog.data.DocumentStore
import app.garagelog.data.DueState
import app.garagelog.data.MpgPoint
import app.garagelog.data.Reminder
import app.garagelog.data.completeReminder
import app.garagelog.data.computeMpg
import app.garagelog.data.computeStats
import app.garagelog.data.reminderState
import app.garagelog.data.today
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val TABS = listOf("Fuel", "Service", "Reminders", "Docs", "Stats")

private val listPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp)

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
                0 -> AddButton("Fill-up") { nav.go(Screen.EditFuel(vehicle.id, null)) }
                1 -> AddButton("Service") { nav.go(Screen.EditService(vehicle.id, null)) }
                2 -> AddButton("Reminder") { nav.go(Screen.EditReminder(vehicle.id, null)) }
                3 -> Box {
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
                TABS.forEachIndexed { i, title ->
                    Tab(
                        selected = i == tab,
                        onClick = { nav.replaceTop(screen.copy(tab = i)) },
                        text = { Text(title) }
                    )
                }
            }
            when (tab) {
                0 -> FuelTab(nav, vehicle.id, rev)
                1 -> ServiceTab(nav, vehicle.id, rev)
                2 -> RemindersTab(nav, vehicle.id, rev)
                3 -> DocsTab(vehicle.id, rev)
                else -> StatsTab(vehicle.id, rev)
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
                    if (extras.isNotEmpty()) {
                        Text(
                            extras.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
                    val work = s.items.joinToString(", ") { it.name }.ifBlank { "Service" }
                    Text(work, style = MaterialTheme.typography.bodyMedium)
                    val extras = buildList {
                        add(Fmt.miles(s.odometer))
                        if (s.shop.isNotBlank()) add(s.shop)
                        val n = docCounts[s.id] ?: 0
                        if (n > 0) add("$n attachment${if (n == 1) "" else "s"}")
                    }
                    Text(
                        extras.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

// ---------------- Reminders ----------------

@Composable
private fun RemindersTab(nav: Navigator, vehicleId: Long, rev: Int) {
    val repo = Graph.repo
    val context = LocalContext.current
    val now = today()
    val odo = remember(rev, vehicleId) { repo.currentOdometer(vehicleId) }
    val reminders = remember(rev, vehicleId) {
        repo.reminders(vehicleId).sortedBy { reminderState(it, now, odo).ordinal }
    }
    var notificationsOn by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsOn = granted
    }
    var confirmDone by remember { mutableStateOf<Reminder?>(null) }

    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!notificationsOn) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Turn on notifications so overdue reminders can alert you.")
                        TextButton(onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Turn on")
                        }
                    }
                }
            }
        }
        if (reminders.isEmpty()) {
            item {
                Text(
                    "No reminders yet. Add one for oil changes, tire rotations, registration, inspections…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        items(reminders, key = { it.id }) { r ->
            val state = reminderState(r, now, odo)
            Card(
                Modifier
                    .fillMaxWidth()
                    .clickable { nav.go(Screen.EditReminder(vehicleId, r.id)) }
            ) {
                Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(r.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text(
                            when (state) {
                                DueState.OVERDUE -> "Overdue"
                                DueState.SOON -> "Due soon"
                                DueState.OK -> "OK"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = when (state) {
                                DueState.OVERDUE -> MaterialTheme.colorScheme.error
                                DueState.SOON -> MaterialTheme.colorScheme.tertiary
                                DueState.OK -> MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                    Text(dueText(r, odo, now), style = MaterialTheme.typography.bodyMedium)
                    if (r.repeats) {
                        val every = listOfNotNull(
                            r.repeatMonths?.let { "$it month${if (it == 1) "" else "s"}" },
                            r.repeatMiles?.let { Fmt.miles(it) }
                        ).joinToString(" or ")
                        Text(
                            "Repeats every $every",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { confirmDone = r }) { Text("Mark done") }
                }
            }
        }
    }

    confirmDone?.let { r ->
        ConfirmDialog(
            title = "Mark \"${r.title}\" done?",
            text = if (r.repeats) {
                "The next one will be scheduled from today and the current odometer."
            } else {
                "This one-time reminder will be removed."
            },
            confirmLabel = "Done",
            onConfirm = {
                val next = completeReminder(r, today(), odo)
                if (next == null) repo.deleteReminder(r.id) else repo.saveReminder(next)
                confirmDone = null
            },
            onDismiss = { confirmDone = null }
        )
    }
}

private fun dueText(r: Reminder, odo: Double?, now: Long): String {
    val parts = mutableListOf<String>()
    r.dueDate?.let { d ->
        val days = d - now
        val rel = when {
            days < 0L -> "${-days} days ago"
            days == 0L -> "today"
            days == 1L -> "tomorrow"
            else -> "in $days days"
        }
        parts.add("${Fmt.date(d)} ($rel)")
    }
    r.dueOdometer?.let { m ->
        val rel = when {
            odo == null -> ""
            m - odo < 0.0 -> " (${Fmt.miles(odo - m)} past)"
            else -> " (${Fmt.miles(m - odo)} to go)"
        }
        parts.add(Fmt.miles(m) + rel)
    }
    return if (parts.isEmpty()) "No due date or mileage set" else "Due " + parts.joinToString(" or ")
}

// ---------------- Documents ----------------

@Composable
private fun DocsTab(vehicleId: Long, rev: Int) {
    val repo = Graph.repo
    val context = LocalContext.current
    val docs = remember(rev, vehicleId) { repo.documentsForVehicle(vehicleId) }
    val serviceLabels = remember(rev, vehicleId) {
        repo.services(vehicleId).associate { s ->
            val what = s.items.firstOrNull()?.name ?: "Service"
            s.id to "$what, ${Fmt.date(s.date)}"
        }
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
                        val attachedTo = d.serviceId?.let { serviceLabels[it] } ?: "Vehicle document"
                        Text(
                            "$attachedTo · ${kindOf(d.mimeType)} · added ${Fmt.date(d.addedDate)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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

// ---------------- Stats ----------------

@Composable
private fun StatsTab(vehicleId: Long, rev: Int) {
    val repo = Graph.repo
    val stats = remember(rev, vehicleId) { computeStats(repo.fuel(vehicleId), repo.services(vehicleId)) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        SectionTitle("Distance")
        InfoRow("Current odometer", stats.currentOdometer?.let { Fmt.miles(it) } ?: "—")
        InfoRow("Miles tracked", stats.milesTracked?.let { Fmt.miles(it) } ?: "—")

        SectionTitle("Fuel economy")
        InfoRow("Average", stats.averageMpg?.let { Fmt.mpg(it) } ?: "—")
        InfoRow("Last full tank", stats.lastMpg?.let { Fmt.mpg(it) } ?: "—")
        if (stats.mpgPoints.size >= 2) {
            MpgChart(stats.mpgPoints)
        } else {
            Text(
                "MPG appears after two full-tank fill-ups.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SectionTitle("Costs")
        InfoRow("Fuel", Fmt.money(stats.fuelCost))
        InfoRow("Service", Fmt.money(stats.serviceCost))
        InfoRow("Total", Fmt.money(stats.totalCost))
        InfoRow("Cost per mile", stats.costPerMile?.let { Fmt.perMile(it) } ?: "—")
        InfoRow("Fill-ups", stats.fillUps.toString())
        InfoRow("Gallons", String.format(Locale.US, "%,.1f", stats.gallons))
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun MpgChart(points: List<MpgPoint>) {
    val values = points.sortedBy { it.odometer }.map { it.mpg }
    val lineColor = MaterialTheme.colorScheme.primary
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val minV = values.min()
    val maxV = values.max()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Text(
            "MPG per tank: low ${Fmt.mpg(minV)}, high ${Fmt.mpg(maxV)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(140.dp)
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
            drawPath(path, lineColor, style = Stroke(width = 4f))
            values.forEachIndexed { i, v ->
                drawCircle(lineColor, radius = 6f, center = Offset(i * stepX, yOf(v)))
            }
        }
    }
}
