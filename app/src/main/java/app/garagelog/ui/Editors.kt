@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.data.Document
import app.garagelog.data.DocumentStore
import app.garagelog.data.FuelEntry
import app.garagelog.data.Reminder
import app.garagelog.data.ServiceItem
import app.garagelog.data.ServiceRecord
import app.garagelog.data.Vehicle
import app.garagelog.data.today
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import kotlin.math.round

private val DEFAULT_SERVICE_ITEMS = listOf(
    "Oil change", "Oil filter", "Tire rotation", "Air filter", "Cabin air filter",
    "Brake pads", "Wiper blades", "Battery", "Coolant", "Transmission fluid",
    "Spark plugs", "Alignment", "Inspection", "New tires"
)

private val DEFAULT_REMINDERS = listOf(
    "Oil change", "Tire rotation", "Registration renewal", "Insurance renewal",
    "Inspection", "Air filter", "Brake check", "Coolant flush", "Transmission fluid"
)

private fun round2(v: Double) = round(v * 100.0) / 100.0
private fun round3(v: Double) = round(v * 1000.0) / 1000.0

// ---------------- Shared pieces ----------------

@Composable
private fun EditorScaffold(
    title: String,
    onClose: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel")
                    }
                },
                actions = {
                    if (onDelete != null) {
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete")
                        }
                    }
                    TextButton(onClick = onSave) { Text("Save") }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            content()
            Spacer(Modifier.height(48.dp))
        }
    }
}

@Composable
private fun ErrorText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, title: String, subtitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AttachmentRow(name: String, kind: String, onOpen: (() -> Unit)?, onRemove: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onOpen != null) { onOpen?.invoke() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(
                if (onOpen == null) "$kind · attaches when you save" else "$kind · tap to open",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Close, contentDescription = "Remove attachment")
            }
        }
    }
}

// ---------------- Vehicle ----------------

@Composable
fun VehicleEditor(nav: Navigator, vehicleId: Long?) {
    val repo = Graph.repo
    val existing = remember(vehicleId) { vehicleId?.let { repo.vehicle(it) } }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var year by remember { mutableStateOf(existing?.year?.toString() ?: "") }
    var make by remember { mutableStateOf(existing?.make ?: "") }
    var model by remember { mutableStateOf(existing?.model ?: "") }
    var plate by remember { mutableStateOf(existing?.plate ?: "") }
    var vin by remember { mutableStateOf(existing?.vin ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    EditorScaffold(
        title = if (existing == null) "Add vehicle" else "Edit vehicle",
        onClose = { nav.back() },
        onSave = save@{
            val trimmed = name.trim()
            if (trimmed.isEmpty()) {
                error = "Give the vehicle a name, like \"Silverado\" or \"Work truck\"."
                return@save
            }
            val y = if (year.isBlank()) null else year.trim().toIntOrNull()
            if (year.isNotBlank() && (y == null || y < 1900 || y > 2100)) {
                error = "That year doesn't look right."
                return@save
            }
            val id = repo.saveVehicle(
                Vehicle(
                    id = existing?.id ?: 0,
                    name = trimmed,
                    year = y,
                    make = make.trim(),
                    model = model.trim(),
                    plate = plate.trim(),
                    vin = vin.trim(),
                    notes = notes.trim()
                )
            )
            nav.back()
            if (existing == null) nav.go(Screen.VehicleDetail(id))
        },
        onDelete = if (existing != null) {
            { confirmDelete = true }
        } else null
    ) {
        error?.let { ErrorText(it) }
        PlainField(name, { name = it }, "Name")
        NumberField(year, { year = it }, "Year", decimal = false)
        PlainField(make, { make = it }, "Make")
        PlainField(model, { model = it }, "Model")
        PlainField(plate, { plate = it }, "License plate")
        PlainField(vin, { vin = it }, "VIN")
        PlainField(notes, { notes = it }, "Notes (tire size, oil type, paint code…)", singleLine = false)
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            title = "Delete ${existing.name}?",
            text = "This deletes the vehicle and all of its fill-ups, services, reminders and documents. " +
                "Make a backup first if you might want them later.",
            confirmLabel = "Delete",
            onConfirm = {
                confirmDelete = false
                repo.deleteVehicle(existing.id)
                nav.backToHome()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

// ---------------- Fuel ----------------

@Composable
fun FuelEditor(nav: Navigator, vehicleId: Long, fuelId: Long?) {
    val repo = Graph.repo
    val existing = remember(fuelId) { fuelId?.let { repo.fuelEntry(it) } }
    val lastOdo = remember(vehicleId) { repo.currentOdometer(vehicleId) }
    val lastPrice = remember(vehicleId) { repo.fuel(vehicleId).firstOrNull()?.pricePerGallon }

    var date by remember { mutableStateOf(existing?.date ?: today()) }
    var odometer by remember { mutableStateOf(existing?.odometer?.let { Fmt.plain(it) } ?: "") }
    var gallons by remember { mutableStateOf(existing?.gallons?.let { Fmt.plain(it) } ?: "") }
    var price by remember { mutableStateOf(existing?.pricePerGallon?.let { Fmt.plain(it) } ?: "") }
    var total by remember { mutableStateOf(existing?.total?.let { Fmt.plain(it) } ?: "") }
    var full by remember { mutableStateOf(existing?.fullTank ?: true) }
    var missed by remember { mutableStateOf(existing?.missedPrevious ?: false) }
    var station by remember { mutableStateOf(existing?.station ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    // Live hint for whichever of gallons / price / total is left blank.
    val g0 = Fmt.parse(gallons)
    val p0 = Fmt.parse(price)
    val t0 = Fmt.parse(total)
    val totalHint = if (t0 == null && g0 != null && p0 != null) "Will be ${Fmt.money(g0 * p0)}" else null
    val gallonsHint = if (g0 == null && p0 != null && t0 != null && p0 > 0.0) {
        "Will be ${Fmt.gallons(t0 / p0)}"
    } else null
    val priceHint = if (p0 == null && g0 != null && t0 != null && g0 > 0.0) {
        "Will be ${Fmt.pricePerGallon(t0 / g0)}"
    } else if (existing == null && lastPrice != null) {
        "Last time: ${Fmt.pricePerGallon(lastPrice)}"
    } else null

    EditorScaffold(
        title = if (existing == null) "Add fill-up" else "Edit fill-up",
        onClose = { nav.back() },
        onSave = save@{
            val o = Fmt.parse(odometer)
            if (o == null || o < 0.0) {
                error = "Enter the odometer reading."
                return@save
            }
            var g = Fmt.parse(gallons)
            var p = Fmt.parse(price)
            var t = Fmt.parse(total)
            if (listOf(g, p, t).count { it != null } < 2) {
                error = "Fill in at least two of gallons, price per gallon and total."
                return@save
            }
            if (g == null && p != null && t != null && p > 0.0) g = t / p
            if (p == null && g != null && t != null && g > 0.0) p = t / g
            if (t == null && g != null && p != null) t = g * p
            if (g == null || p == null || t == null || g <= 0.0) {
                error = "Gallons has to be more than zero."
                return@save
            }
            repo.saveFuel(
                FuelEntry(
                    id = existing?.id ?: 0,
                    vehicleId = vehicleId,
                    date = date,
                    odometer = o,
                    gallons = round3(g),
                    pricePerGallon = round3(p),
                    total = round2(t),
                    fullTank = full,
                    missedPrevious = missed,
                    station = station.trim(),
                    notes = notes.trim()
                )
            )
            nav.back()
        },
        onDelete = if (existing != null) {
            { confirmDelete = true }
        } else null
    ) {
        error?.let { ErrorText(it) }
        DateField("Date", date, { d -> if (d != null) date = d })
        NumberField(
            odometer, { odometer = it }, "Odometer",
            suffix = "mi",
            supporting = if (existing == null && lastOdo != null) "Last recorded: ${Fmt.miles(lastOdo)}" else null
        )
        NumberField(gallons, { gallons = it }, "Gallons", suffix = "gal", supporting = gallonsHint)
        NumberField(price, { price = it }, "Price per gallon", prefix = "$", supporting = priceHint)
        NumberField(total, { total = it }, "Total cost", prefix = "$", supporting = totalHint ?: "Fill in any two of these three")
        CheckRow(full, { full = it }, "Filled the tank", "MPG is calculated between full fill-ups")
        CheckRow(missed, { missed = it }, "Missed logging the previous fill-up", "Skips the MPG for this tank so it isn't wrong")
        PlainField(station, { station = it }, "Station")
        PlainField(notes, { notes = it }, "Notes", singleLine = false)
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            title = "Delete this fill-up?",
            text = "${Fmt.date(existing.date)}, ${Fmt.money(existing.total)}",
            confirmLabel = "Delete",
            onConfirm = {
                confirmDelete = false
                repo.deleteFuel(existing.id)
                nav.back()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

// ---------------- Service ----------------

private data class ItemRow(val key: Long, val name: String, val cost: String)

private data class PendingDoc(val fileName: String, val displayName: String, val mimeType: String)

@Composable
fun ServiceEditor(nav: Navigator, vehicleId: Long, serviceId: Long?) {
    val repo = Graph.repo
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rev = repo.revision.intValue
    val existing = remember(serviceId) { serviceId?.let { repo.service(it) } }
    val lastOdo = remember(vehicleId) { repo.currentOdometer(vehicleId) }
    val suggestions = remember {
        (repo.usedItemNames() + DEFAULT_SERVICE_ITEMS).distinctBy { it.lowercase() }.take(16)
    }

    var date by remember { mutableStateOf(existing?.date ?: today()) }
    var odometer by remember { mutableStateOf(existing?.odometer?.let { Fmt.plain(it) } ?: "") }
    var shop by remember { mutableStateOf(existing?.shop ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var nextKey by remember { mutableLongStateOf(1000L) }
    val rows = remember {
        mutableStateListOf<ItemRow>().apply {
            existing?.items?.forEachIndexed { i, item -> add(ItemRow(i.toLong(), item.name, Fmt.plain(item.cost))) }
            if (isEmpty()) add(ItemRow(0L, "", ""))
        }
    }

    // Attachments: saved ones live in the database; new ones wait here until Save.
    val savedDocs = remember(rev, serviceId) { serviceId?.let { repo.documentsForService(it) } ?: emptyList() }
    val pending = remember { mutableStateListOf<PendingDoc>() }
    val committed = remember { booleanArrayOf(false) }
    var pendingPick by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    val picker = rememberDocumentPicker { uri, name -> pendingPick = uri to name }

    DisposableEffect(Unit) {
        onDispose {
            // Leaving without saving: throw away files that were never attached.
            if (!committed[0]) pending.forEach { File(repo.docsDir, it.fileName).delete() }
        }
    }

    EditorScaffold(
        title = if (existing == null) "Add service" else "Edit service",
        onClose = { nav.back() },
        onSave = save@{
            val o = Fmt.parse(odometer)
            if (o == null || o < 0.0) {
                error = "Enter the odometer reading."
                return@save
            }
            val used = rows.filter { it.name.isNotBlank() || it.cost.isNotBlank() }
            if (used.any { it.cost.isNotBlank() && Fmt.parse(it.cost) == null }) {
                error = "One of the costs isn't a number."
                return@save
            }
            if (used.isEmpty()) {
                error = "Add at least one line for the work that was done."
                return@save
            }
            val items = used.map {
                ServiceItem(name = it.name.trim().ifBlank { "Service" }, cost = round2(Fmt.parse(it.cost) ?: 0.0))
            }
            val id = repo.saveService(
                ServiceRecord(
                    id = existing?.id ?: 0,
                    vehicleId = vehicleId,
                    date = date,
                    odometer = o,
                    shop = shop.trim(),
                    notes = notes.trim(),
                    items = items
                )
            )
            for (p in pending) {
                repo.addDocument(
                    Document(
                        vehicleId = vehicleId,
                        serviceId = id,
                        fileName = p.fileName,
                        displayName = p.displayName,
                        mimeType = p.mimeType,
                        addedDate = today()
                    )
                )
            }
            committed[0] = true
            nav.back()
        },
        onDelete = if (existing != null) {
            { confirmDelete = true }
        } else null
    ) {
        error?.let { ErrorText(it) }
        DateField("Date", date, { d -> if (d != null) date = d })
        NumberField(
            odometer, { odometer = it }, "Odometer",
            suffix = "mi",
            supporting = if (existing == null && lastOdo != null) "Last recorded: ${Fmt.miles(lastOdo)}" else null
        )
        PlainField(shop, { shop = it }, "Shop (or \"Did it myself\")")

        SectionTitle("Work done")
        SuggestionRow(suggestions) { pick ->
            val blank = rows.indexOfFirst { it.name.isBlank() }
            if (blank >= 0) {
                rows[blank] = rows[blank].copy(name = pick)
            } else {
                rows.add(ItemRow(nextKey, pick, ""))
                nextKey += 1
            }
        }
        rows.forEachIndexed { index, row ->
            key(row.key) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlainField(
                        row.name, { rows[index] = row.copy(name = it) }, "Item",
                        modifier = Modifier.weight(1f)
                    )
                    NumberField(
                        row.cost, { rows[index] = row.copy(cost = it) }, "Cost",
                        modifier = Modifier.width(120.dp),
                        prefix = "$"
                    )
                    IconButton(onClick = {
                        rows.removeAt(index)
                        if (rows.isEmpty()) {
                            rows.add(ItemRow(nextKey, "", ""))
                            nextKey += 1
                        }
                    }) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove line")
                    }
                }
            }
        }
        TextButton(onClick = {
            rows.add(ItemRow(nextKey, "", ""))
            nextKey += 1
        }) { Text("+ Add another line") }
        val runningTotal = rows.sumOf { Fmt.parse(it.cost) ?: 0.0 }
        Text("Total: ${Fmt.money(runningTotal)}", style = MaterialTheme.typography.titleMedium)

        PlainField(notes, { notes = it }, "Notes (part numbers, oil weight…)", singleLine = false)

        SectionTitle("Receipts & attachments")
        savedDocs.forEach { d ->
            AttachmentRow(
                d.displayName, kindOf(d.mimeType),
                onOpen = { DocumentStore.open(context, repo.docsDir, d) },
                onRemove = null
            )
        }
        pending.forEach { p ->
            AttachmentRow(
                p.displayName, kindOf(p.mimeType),
                onOpen = null,
                onRemove = {
                    File(repo.docsDir, p.fileName).delete()
                    pending.remove(p)
                }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = picker.pickFile) { Text("Attach file") }
            OutlinedButton(onClick = picker.takePhoto) { Text("Take photo") }
        }
    }

    pendingPick?.let { (uri, suggested) ->
        NameDocumentDialog(
            initial = suggested,
            onDismiss = {
                pendingPick = null
                DocumentStore.clearCameraCache(context)
            },
            onConfirm = { finalName ->
                pendingPick = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { DocumentStore.importFile(context, uri, repo.docsDir) }
                    }
                    result.onSuccess { imported ->
                        pending.add(PendingDoc(imported.fileName, finalName, imported.mimeType))
                    }.onFailure {
                        Toast.makeText(context, "Couldn't attach the file: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                    DocumentStore.clearCameraCache(context)
                }
            }
        )
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            title = "Delete this service record?",
            text = "Its attachments are deleted too.",
            confirmLabel = "Delete",
            onConfirm = {
                confirmDelete = false
                repo.deleteService(existing.id)
                nav.back()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

// ---------------- Reminder ----------------

@Composable
fun ReminderEditor(nav: Navigator, vehicleId: Long, reminderId: Long?) {
    val repo = Graph.repo
    val existing = remember(reminderId) { reminderId?.let { repo.reminder(it) } }
    val currentOdo = remember(vehicleId) { repo.currentOdometer(vehicleId) }

    var title by remember { mutableStateOf(existing?.title ?: "") }
    var dueDate by remember { mutableStateOf(existing?.dueDate) }
    var dueOdo by remember { mutableStateOf(existing?.dueOdometer?.let { Fmt.plain(it) } ?: "") }
    var repeatMonths by remember { mutableStateOf(existing?.repeatMonths?.toString() ?: "") }
    var repeatMiles by remember { mutableStateOf(existing?.repeatMiles?.let { Fmt.plain(it) } ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    EditorScaffold(
        title = if (existing == null) "Add reminder" else "Edit reminder",
        onClose = { nav.back() },
        onSave = save@{
            val t = title.trim()
            if (t.isEmpty()) {
                error = "Give the reminder a name."
                return@save
            }
            val odo: Double? = if (dueOdo.isBlank()) null else Fmt.parse(dueOdo) ?: run {
                error = "The due mileage isn't a number."
                return@save
            }
            val months: Int? = if (repeatMonths.isBlank()) null else Fmt.parseInt(repeatMonths)?.takeIf { it > 0 } ?: run {
                error = "Repeat months should be a whole number like 6."
                return@save
            }
            val miles: Double? = if (repeatMiles.isBlank()) null else Fmt.parse(repeatMiles)?.takeIf { it > 0.0 } ?: run {
                error = "Repeat miles should be a number like 5000."
                return@save
            }
            var date = dueDate
            var odoDue = odo
            if (date == null && odoDue == null && months == null && miles == null) {
                error = "Set a due date, a due mileage, or how often it repeats."
                return@save
            }
            // Repeating with no first due point: start counting from now.
            if (date == null && months != null) {
                date = LocalDate.ofEpochDay(today()).plusMonths(months.toLong()).toEpochDay()
            }
            if (odoDue == null && miles != null) {
                odoDue = (currentOdo ?: 0.0) + miles
            }
            repo.saveReminder(
                Reminder(
                    id = existing?.id ?: 0,
                    vehicleId = vehicleId,
                    title = t,
                    dueDate = date,
                    dueOdometer = odoDue,
                    repeatMonths = months,
                    repeatMiles = miles,
                    notes = notes.trim()
                )
            )
            nav.back()
        },
        onDelete = if (existing != null) {
            { confirmDelete = true }
        } else null
    ) {
        error?.let { ErrorText(it) }
        PlainField(title, { title = it }, "What's due")
        SuggestionRow(DEFAULT_REMINDERS) { title = it }

        SectionTitle("When it's due")
        DateField("Due date", dueDate, { dueDate = it }, allowClear = true)
        NumberField(
            dueOdo, { dueOdo = it }, "Due at odometer",
            suffix = "mi",
            supporting = currentOdo?.let { "Current: ${Fmt.miles(it)}" }
        )

        SectionTitle("Repeat (optional)")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(
                repeatMonths, { repeatMonths = it }, "Every",
                modifier = Modifier.weight(1f),
                suffix = "months",
                decimal = false
            )
            NumberField(
                repeatMiles, { repeatMiles = it }, "Or every",
                modifier = Modifier.weight(1f),
                suffix = "mi"
            )
        }
        Text(
            "Whichever comes first. Leave the due date or mileage blank and it's counted from today.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        PlainField(notes, { notes = it }, "Notes", singleLine = false)
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            title = "Delete this reminder?",
            text = existing.title,
            confirmLabel = "Delete",
            onConfirm = {
                confirmDelete = false
                repo.deleteReminder(existing.id)
                nav.back()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}
