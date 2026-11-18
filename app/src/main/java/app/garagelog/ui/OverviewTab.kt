@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.garagelog.Graph
import app.garagelog.data.DueState
import app.garagelog.data.MpgPoint
import app.garagelog.data.OdometerReading
import app.garagelog.data.Reminder
import app.garagelog.data.SpecFields
import app.garagelog.data.Vehicle
import app.garagelog.data.completeReminder
import app.garagelog.data.computeStats
import app.garagelog.data.intervalText
import app.garagelog.data.odometerWarning
import app.garagelog.data.reminderState
import app.garagelog.data.today
import java.util.Locale

@Composable
fun OverviewTab(nav: Navigator, vehicle: Vehicle, rev: Int) {
    val repo = Graph.repo
    val context = LocalContext.current
    val vid = vehicle.id
    val now = today()
    val odo = remember(rev, vid) { repo.currentOdometer(vid) }
    val reminders = remember(rev, vid) {
        repo.reminders(vid).sortedWith(compareBy({ reminderState(it, now, odo).ordinal }, { it.dueDate ?: Long.MAX_VALUE }))
    }
    val stats = remember(rev, vid) {
        computeStats(repo.fuel(vid), repo.services(vid), repo.expenses(vid), repo.readings(vid))
    }
    val specs = remember(rev, vid) { repo.specs(vid) }
    val types = remember(rev) { repo.allTypes().associateBy { it.id } }
    val lastDone = remember(rev, vid) {
        repo.lastDoneByType(vid).mapNotNull { (typeId, p) -> types[typeId]?.let { it to p } }
            .sortedByDescending { it.second.date }
    }

    var showOdoDialog by remember { mutableStateOf(false) }
    var confirmDone by remember { mutableStateOf<Reminder?>(null) }
    var showAllReminders by remember { mutableStateOf(false) }
    var showAllLastDone by remember { mutableStateOf(false) }
    var notificationsOn by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsOn = granted
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        // ---- Odometer ----
        SectionTitle("Odometer")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                odo?.let { Fmt.miles(it) } ?: "No readings yet",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = { showOdoDialog = true }) { Text("Update") }
        }

        // ---- Reminders ----
        SectionTitle("Reminders")
        if (!notificationsOn && reminders.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("Turn on notifications so overdue reminders can alert you.")
                    TextButton(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                        Text("Turn on")
                    }
                }
            }
        }
        if (reminders.isEmpty()) {
            SubText("No reminders yet. Start with the usual service intervals, or add your own.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { repo.addDefaultReminders(vid) }) { Text("Add usual intervals") }
                TextButton(onClick = { nav.go(Screen.EditReminder(vid, null)) }) { Text("+ Custom") }
            }
        } else {
            val shown = if (showAllReminders) reminders else reminders.take(4)
            shown.forEach { r ->
                ReminderCard(r, now, odo, onOpen = { nav.go(Screen.EditReminder(vid, r.id)) }, onDone = { confirmDone = r })
                Spacer(Modifier.height(8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (reminders.size > 4) {
                    TextButton(onClick = { showAllReminders = !showAllReminders }) {
                        Text(if (showAllReminders) "Show fewer" else "Show all ${reminders.size}")
                    }
                }
                TextButton(onClick = { nav.go(Screen.EditReminder(vid, null)) }) { Text("+ Add reminder") }
            }
        }

        // ---- Last done ----
        if (lastDone.isNotEmpty()) {
            SectionTitle("Last done")
            val shown = if (showAllLastDone) lastDone else lastDone.take(5)
            shown.forEach { (type, p) ->
                val ago = now - p.date
                val parts = buildList {
                    add(Fmt.date(p.date) + " (" + agoText(ago) + ")")
                    if (p.odometer >= 0) {
                        val since = odo?.let { it - p.odometer }
                        add(Fmt.miles(p.odometer) + (if (since != null && since > 0) " · ${Fmt.miles(since)} ago" else ""))
                    }
                }
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text(type.name, style = MaterialTheme.typography.bodyLarge)
                    SubText(parts.joinToString(" · "))
                }
            }
            if (lastDone.size > 5) {
                TextButton(onClick = { showAllLastDone = !showAllLastDone }) {
                    Text(if (showAllLastDone) "Show fewer" else "Show all ${lastDone.size}")
                }
            }
        }

        // ---- Stats ----
        SectionTitle("Fuel economy & costs")
        InfoRow("Average", stats.averageMpg?.let { Fmt.mpg(it) } ?: "—")
        InfoRow("Last full tank", stats.lastMpg?.let { Fmt.mpg(it) } ?: "—")
        if (stats.mpgPoints.size >= 2) {
            MpgChart(stats.mpgPoints)
        } else {
            SubText("MPG appears after two full-tank fill-ups.")
        }
        InfoRow("Fuel", Fmt.money(stats.fuelCost))
        InfoRow("Service", Fmt.money(stats.serviceCost))
        InfoRow("Expenses", Fmt.money(stats.expenseCost))
        InfoRow("Total", Fmt.money(stats.totalCost))
        InfoRow("Cost per mile", stats.costPerMile?.let { Fmt.perMile(it) } ?: "—")
        InfoRow("Miles tracked", stats.milesTracked?.let { Fmt.miles(it) } ?: "—")
        InfoRow("Fill-ups", "${stats.fillUps} · " + String.format(Locale.US, "%,.1f gal", stats.gallons))

        // ---- Specs ----
        SectionTitle("Specs")
        if (specs.isEmpty()) {
            SubText("Oil capacity, filter part numbers, tire and wiper sizes… everything you look up at the parts counter.")
        } else {
            val order = SpecFields.SECTIONS.map { it.first } + SpecFields.CUSTOM_SECTION
            specs.groupBy { it.section }
                .toList()
                .sortedBy { (section, _) -> order.indexOf(section).let { if (it < 0) order.size else it } }
                .forEach { (section, list) ->
                    Text(
                        section,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    list.forEach { s ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { copyToClipboard(context, s.label, s.value) }
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(s.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(s.value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1.2f))
                        }
                    }
                }
            SubText("Tap a value to copy it.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { nav.go(Screen.EditSpecs(vid)) }) { Text(if (specs.isEmpty()) "+ Add specs" else "Edit specs") }
            TextButton(onClick = {
                val engine = specs.firstOrNull { it.label == "Engine" }?.value.orEmpty()
                openWebSearch(context, listOf(vehicle.year?.toString().orEmpty(), vehicle.make, vehicle.model, engine, "oil capacity filter specs")
                    .filter { it.isNotBlank() }.joinToString(" "))
            }) { Text("Search the web") }
        }
        Spacer(Modifier.height(48.dp))
    }

    if (showOdoDialog) {
        OdometerDialog(vid, odo, onDismiss = { showOdoDialog = false })
    }

    confirmDone?.let { r ->
        ConfirmDialog(
            title = "Mark \"${r.title}\" done?",
            text = if (r.repeats) {
                "The next one is counted from today" + (odo?.let { " and ${Fmt.miles(it)}" } ?: "") + ". " +
                    "Logging a service of this type does this automatically."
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

private fun agoText(days: Long): String = when {
    days < 0 -> "in ${-days} days"
    days == 0L -> "today"
    days < 45 -> "$days days ago"
    days < 365 * 2 -> "${days / 30} months ago"
    else -> String.format(Locale.US, "%.1f years ago", days / 365.0)
}

@Composable
private fun ReminderCard(r: Reminder, now: Long, odo: Double?, onOpen: () -> Unit, onDone: () -> Unit) {
    val state = reminderState(r, now, odo)
    Card(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Column(Modifier.padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 2.dp)) {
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
            intervalText(r.intervalMiles, r.intervalAmount, r.intervalUnit)?.let { SubText("$it, whichever comes first") }
            TextButton(onClick = onDone) { Text("Mark done") }
        }
    }
}

internal fun dueText(r: Reminder, odo: Double?, now: Long): String {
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
    return if (parts.isEmpty()) "No due date or mileage yet" else "Due " + parts.joinToString(" or ")
}

/** Log just the current mileage. */
@Composable
private fun OdometerDialog(vehicleId: Long, current: Double?, onDismiss: () -> Unit) {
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
                NumberField(
                    text, { text = it }, "Odometer",
                    suffix = "mi",
                    supporting = current?.let { "Last: ${Fmt.miles(it)}" }
                )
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
        SubText("MPG per tank: low ${Fmt.mpg(minV)}, high ${Fmt.mpg(maxV)}")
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
            drawPath(path, lineColor, style = Stroke(width = 4f))
            values.forEachIndexed { i, v ->
                drawCircle(lineColor, radius = 6f, center = Offset(i * stepX, yOf(v)))
            }
        }
    }
}
