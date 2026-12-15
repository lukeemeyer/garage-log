@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import android.location.Location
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Place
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.data.Document
import app.garagelog.data.DocumentStore
import app.garagelog.data.FuelEntry
import app.garagelog.data.OdometerReading
import app.garagelog.data.Spec
import app.garagelog.data.Station
import app.garagelog.data.Vehicle
import app.garagelog.data.odometerWarning
import app.garagelog.data.today
import app.garagelog.net.Locator
import app.garagelog.net.VinDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal fun round2(v: Double) = app.garagelog.data.Round.money(v)

// ---------------- Shared pieces ----------------

@Composable
internal fun EditorScaffold(
    title: String,
    onClose: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    accent: androidx.compose.ui.graphics.Color = Accents.Fuel,
    content: @Composable ColumnScope.() -> Unit
) {
    AccentTheme(accent) {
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
}

@Composable
internal fun ErrorText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, title: String, subtitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            SubText(subtitle)
        }
    }
}

internal data class PendingDoc(val fileName: String, val displayName: String, val mimeType: String)

/** New attachments are copied in right away but only linked on Save; leaving without saving deletes them. */
internal class PendingAttachments(val items: SnapshotStateList<PendingDoc>, private val committed: BooleanArray) {
    fun commit() {
        committed[0] = true
    }
}

@Composable
internal fun rememberPendingAttachments(): PendingAttachments {
    val repo = Graph.repo
    val items = remember { mutableStateListOf<PendingDoc>() }
    val committed = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            if (!committed[0]) items.forEach { File(repo.docsDir, it.fileName).delete() }
        }
    }
    return remember { PendingAttachments(items, committed) }
}

@Composable
internal fun AttachmentsSection(saved: List<Document>, pending: PendingAttachments) {
    val repo = Graph.repo
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingPick by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    val picker = rememberDocumentPicker { uri, name -> pendingPick = uri to name }

    SectionTitle("Receipts & attachments")
    saved.forEach { d ->
        AttachmentRow(d.displayName, kindOf(d.mimeType), onOpen = { DocumentStore.open(context, repo.docsDir, d) }, onRemove = null)
    }
    pending.items.forEach { p ->
        AttachmentRow(p.displayName, kindOf(p.mimeType), onOpen = null, onRemove = {
            File(repo.docsDir, p.fileName).delete()
            pending.items.remove(p)
        })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = picker.pickFile) { Text("Attach file") }
        OutlinedButton(onClick = picker.takePhoto) { Text("Take photo") }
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
                        pending.items.add(PendingDoc(imported.fileName, finalName, imported.mimeType))
                    }.onFailure {
                        Toast.makeText(context, "Couldn't attach the file: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                    DocumentStore.clearCameraCache(context)
                }
            }
        )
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
            SubText(if (onOpen == null) "$kind · attaches when you save" else "$kind · tap to open")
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
    val scope = rememberCoroutineScope()
    val existing = remember(vehicleId) { vehicleId?.let { repo.vehicle(it) } }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var year by remember { mutableStateOf(existing?.year?.toString() ?: "") }
    var make by remember { mutableStateOf(existing?.make ?: "") }
    var model by remember { mutableStateOf(existing?.model ?: "") }
    var plate by remember { mutableStateOf(existing?.plate ?: "") }
    var vin by remember { mutableStateOf(existing?.vin ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var addDefaults by remember { mutableStateOf(true) }
    var startOdo by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var looking by remember { mutableStateOf(false) }
    var lookupNote by remember { mutableStateOf<String?>(null) }
    var foundSpecs by remember { mutableStateOf<List<Spec>>(emptyList()) }

    fun lookUp() {
        looking = true
        lookupNote = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { VinDecoder.decode(vin) } }
            looking = false
            result.onSuccess { r ->
                if (year.isBlank()) r.year?.let { year = it.toString() }
                if (make.isBlank()) make = r.make
                if (model.isBlank()) model = r.model
                if (name.isBlank()) name = listOf(r.make, r.model).filter { it.isNotBlank() }.joinToString(" ")
                foundSpecs = r.specs
                val what = listOfNotNull(r.year?.toString(), r.make.ifBlank { null }, r.model.ifBlank { null }).joinToString(" ")
                lookupNote = buildString {
                    append(if (what.isBlank()) "Nothing found for that VIN." else "Found: $what.")
                    if (r.specs.isNotEmpty()) append(" Engine and drivetrain details go into Specs when you save.")
                    r.note?.let { append(" NHTSA says: $it") }
                }
            }.onFailure {
                lookupNote = "Couldn't look that up (${it.message ?: "no connection"}). You can fill it in yourself."
            }
        }
    }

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
                    vin = vin.trim().uppercase(),
                    notes = notes.trim()
                )
            )
            if (foundSpecs.isNotEmpty()) repo.mergeSpecs(id, foundSpecs)
            if (existing == null) {
                Fmt.parse(startOdo)?.let { repo.addReading(OdometerReading(vehicleId = id, date = today(), odometer = it)) }
                if (addDefaults) repo.addDefaultReminders(id)
            }
            nav.back()
            if (existing == null) nav.go(Screen.VehicleDetail(id))
        },
        onDelete = if (existing != null) {
            { confirmDelete = true }
        } else null
    ) {
        error?.let { ErrorText(it) }
        PlainField(name, { name = it }, "Name")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlainField(vin, { vin = it.uppercase() }, "VIN", modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { lookUp() }, enabled = !looking && vin.trim().length == 17) {
                Text(if (looking) "Looking…" else "Look up")
            }
        }
        SubText(lookupNote ?: "Look up fills in year, make, model and engine details from the VIN (needs internet).")
        NumberField(year, { year = it }, "Year", decimal = false)
        PlainField(make, { make = it }, "Make")
        PlainField(model, { model = it }, "Model")
        PlainField(plate, { plate = it }, "License plate")
        PlainField(notes, { notes = it }, "Notes", singleLine = false)
        if (existing == null) {
            NumberField(startOdo, { startOdo = it }, "Current odometer", suffix = "mi",
                supporting = "Optional, but mileage reminders count from it.", decimals = 1)
            CheckRow(
                addDefaults, { addDefaults = it },
                "Add the usual service reminders",
                "Oil change every 5,000 mi or 6 months, tire rotation, filters and more. Edit or delete any of them later."
            )
        }
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            title = "Delete ${existing.name}?",
            text = "This deletes the vehicle and all of its fill-ups, services, expenses, reminders, specs and documents. " +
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

/** The three fill-up numbers that any two of work out the third. */
private enum class FuelPart { GALLONS, PRICE, TOTAL }

@Composable
fun FuelEditor(nav: Navigator, vehicleId: Long, fuelId: Long?) {
    val repo = Graph.repo
    val context = LocalContext.current
    val existing = remember(fuelId) { fuelId?.let { repo.fuelEntry(it) } }
    val lastOdo = remember(vehicleId) { repo.currentOdometer(vehicleId) }
    val lastPrice = remember(vehicleId) { repo.fuel(vehicleId).firstOrNull()?.pricePerGallon }

    var date by remember { mutableStateOf(existing?.date ?: today()) }
    var odometer by remember { mutableStateOf(existing?.odometer?.let { Fmt.plain(it, 1) } ?: "") }
    var gallons by remember { mutableStateOf(existing?.gallons?.let { Fmt.plain(it, 3) } ?: "") }
    var price by remember { mutableStateOf(existing?.pricePerGallon?.let { Fmt.plain(it, 2) } ?: "") }
    var total by remember { mutableStateOf(existing?.total?.let { Fmt.plain(it, 2) } ?: "") }
    var full by remember { mutableStateOf(existing?.fullTank ?: true) }
    var missed by remember { mutableStateOf(existing?.missedPrevious ?: false) }
    var station by remember { mutableStateOf(existing?.station ?: "") }
    var stationId by remember { mutableStateOf(existing?.stationId) }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var here by remember { mutableStateOf<Location?>(null) }
    var stationNote by remember { mutableStateOf<String?>(null) }
    var hasLocation by remember { mutableStateOf(Locator.hasPermission(context)) }
    var detectKey by remember { mutableStateOf(0) }
    val askLocation = rememberLocationPermission { granted ->
        hasLocation = granted
        if (granted) detectKey++
    }

    // New fill-up: find where we are and fill in a station saved near here.
    LaunchedEffect(detectKey, hasLocation) {
        if (existing != null || !hasLocation || !Graph.settings.detectStation) return@LaunchedEffect
        stationNote = "Finding your location…"
        val loc = Locator.current(context, 8_000)
        here = loc
        if (loc == null) {
            stationNote = null
            return@LaunchedEffect
        }
        val near = repo.nearestStation(loc.latitude, loc.longitude, 150.0)
        stationNote = if (near != null && station.isBlank()) {
            station = near.first.name
            stationId = near.first.id
            "Recognised from your location (${near.second.toInt()} m away)."
        } else if (near == null) {
            "New station? Tap the pin to pick it on the map, or type the name and it'll be remembered here."
        } else {
            null
        }
    }

    // Gallons, price and total: on leaving one of them, if only one is still empty
    // it's worked out from the other two. A number the app worked out keeps
    // following the other two until it's typed in by hand; nothing typed (or
    // already saved) is ever overwritten. Clearing a field and leaving it
    // recalculates it.
    var autoPart by remember { mutableStateOf<FuelPart?>(null) }
    var focusedPart by remember { mutableStateOf<FuelPart?>(null) }
    var focusStartText by remember { mutableStateOf("") }

    fun partText(part: FuelPart) = when (part) {
        FuelPart.GALLONS -> gallons
        FuelPart.PRICE -> price
        FuelPart.TOTAL -> total
    }

    fun settleFuelNumbers() {
        val g = Fmt.parse(gallons)
        val p = Fmt.parse(price)
        val t = Fmt.parse(total)
        val empty = listOfNotNull(
            FuelPart.GALLONS.takeIf { g == null },
            FuelPart.PRICE.takeIf { p == null },
            FuelPart.TOTAL.takeIf { t == null }
        )
        val target = when {
            empty.size == 1 -> empty[0]
            empty.isEmpty() -> autoPart
            else -> null
        } ?: return
        val done = when (target) {
            FuelPart.GALLONS -> if (p != null && t != null && p > 0.0) {
                gallons = Fmt.plain(t / p, 3); true
            } else false
            FuelPart.PRICE -> if (g != null && t != null && g > 0.0) {
                price = Fmt.plain(t / g, 2); true
            } else false
            FuelPart.TOTAL -> if (g != null && p != null) {
                total = Fmt.plain(g * p, 2); true
            } else false
        }
        if (done) autoPart = target
    }

    fun onPartFocus(part: FuelPart, isFocused: Boolean) {
        if (isFocused) {
            focusedPart = part
            focusStartText = partText(part)
        } else if (focusedPart == part) {
            focusedPart = null
            if (partText(part) != focusStartText) settleFuelNumbers()
        }
    }

    // Live hint for whichever of gallons / price / total is left blank.
    val g0 = Fmt.parse(gallons)
    val p0 = Fmt.parse(price)
    val t0 = Fmt.parse(total)
    val totalHint = if (t0 == null && g0 != null && p0 != null) "Will be ${Fmt.money(g0 * p0)}" else null
    val gallonsHint = if (g0 == null && p0 != null && t0 != null && p0 > 0.0) "Will be ${Fmt.gallons(t0 / p0)}" else null
    val priceHint = if (p0 == null && g0 != null && t0 != null && g0 > 0.0) {
        "Will be ${Fmt.pricePerGallon(t0 / g0)}"
    } else if (existing == null && lastPrice != null) {
        "Last time: ${Fmt.pricePerGallon(lastPrice)}"
    } else null

    fun buildEntry(): FuelEntry? {
        val o = Fmt.parse(odometer)
        if (o == null || o < 0.0) {
            error = "Enter the odometer reading."
            return null
        }
        var g = Fmt.parse(gallons)
        var p = Fmt.parse(price)
        var t = Fmt.parse(total)
        if (listOf(g, p, t).count { it != null } < 2) {
            error = "Fill in at least two of gallons, price per gallon and total."
            return null
        }
        if (g == null && p != null && t != null && p > 0.0) g = t / p
        if (p == null && g != null && t != null && g > 0.0) p = t / g
        if (t == null && g != null && p != null) t = g * p
        if (g == null || p == null || t == null || g <= 0.0) {
            error = "Gallons has to be more than zero."
            return null
        }
        return FuelEntry(
            id = existing?.id ?: 0,
            vehicleId = vehicleId,
            date = date,
            odometer = app.garagelog.data.Round.odometer(o),
            gallons = app.garagelog.data.Round.gallons(g),
            pricePerGallon = app.garagelog.data.Round.price(p),
            total = round2(t),
            fullTank = full,
            missedPrevious = missed,
            station = station.trim(),
            stationId = stationId,
            notes = notes.trim()
        )
    }

    fun commit(entry: FuelEntry) {
        var e = entry
        // First visit to a station typed by hand: remember it at this spot.
        val loc = here
        if (e.stationId == null && e.station.isNotBlank() && loc != null) {
            val sid = repo.saveStation(Station(name = e.station, latitude = loc.latitude, longitude = loc.longitude))
            e = e.copy(stationId = sid)
        }
        repo.saveFuel(e)
        nav.back()
    }

    if (showPicker) {
        StationPickerDialog(
            here = here,
            onPick = { st ->
                station = st.name
                stationId = st.id
                stationNote = null
                showPicker = false
            },
            onLocation = { here = it },
            onDismiss = { showPicker = false }
        )
        return
    }

    EditorScaffold(
        title = if (existing == null) "Add fill-up" else "Edit fill-up",
        accent = Accents.Fuel,
        onClose = { nav.back() },
        onSave = {
            // Tapping Save doesn't take focus off the field being typed in, so
            // settle the numbers here as if it had been left.
            focusedPart?.let { part ->
                if (partText(part) != focusStartText) {
                    settleFuelNumbers()
                    focusStartText = partText(part)
                }
            }
            val entry = buildEntry()
            if (entry != null) {
                val w = odometerWarning(entry.date, entry.odometer, repo.odometerPoints(vehicleId, "fuel", entry.id))
                if (w != null) warning = w else commit(entry)
            }
        },
        onDelete = if (existing != null) {
            { confirmDelete = true }
        } else null
    ) {
        error?.let { ErrorText(it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlainField(station, {
                station = it
                stationId = null
            }, "Station", modifier = Modifier.weight(1f))
            IconButton(onClick = { showPicker = true }) {
                Icon(Icons.Filled.Place, contentDescription = "Pick a station")
            }
        }
        stationNote?.let { SubText(it) }
        if (existing == null && !hasLocation && Graph.settings.detectStation) {
            TextButton(onClick = askLocation) { Text("Use location to fill in the station") }
        }
        DateField("Date", date, { d -> if (d != null) date = d })
        NumberField(
            odometer, { odometer = it }, "Odometer",
            suffix = "mi",
            supporting = if (existing == null && lastOdo != null) "Last recorded: ${Fmt.miles(lastOdo)}" else null,
            decimals = 1
        )
        NumberField(
            gallons, {
                gallons = it
                if (autoPart == FuelPart.GALLONS) autoPart = null
            }, "Gallons",
            suffix = "gal",
            supporting = if (autoPart == FuelPart.GALLONS) "Calculated from price and total" else gallonsHint,
            decimals = 3,
            onFocusChange = { onPartFocus(FuelPart.GALLONS, it) }
        )
        NumberField(
            price, {
                price = it
                if (autoPart == FuelPart.PRICE) autoPart = null
            }, "Price per gallon",
            prefix = "$",
            supporting = if (autoPart == FuelPart.PRICE) "Calculated from gallons and total" else priceHint,
            decimals = 2,
            onFocusChange = { onPartFocus(FuelPart.PRICE, it) }
        )
        NumberField(
            total, {
                total = it
                if (autoPart == FuelPart.TOTAL) autoPart = null
            }, "Total cost",
            prefix = "$",
            supporting = if (autoPart == FuelPart.TOTAL) "Calculated from gallons × price"
                else totalHint ?: "Fill in any two of these three",
            decimals = 2,
            onFocusChange = { onPartFocus(FuelPart.TOTAL, it) }
        )
        CheckRow(full, { full = it }, "Filled the tank", "MPG is calculated between full fill-ups")
        CheckRow(missed, { missed = it }, "Missed logging the previous fill-up", "Skips the MPG for this tank so it isn't wrong")
        PlainField(notes, { notes = it }, "Notes", singleLine = false)
    }

    warning?.let { w ->
        OdometerWarningDialog(
            message = w,
            onSaveAnyway = {
                warning = null
                buildEntry()?.let { commit(it) }
            },
            onFix = { warning = null }
        )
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
