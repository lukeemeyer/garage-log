@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.data.AlertFrequency
import app.garagelog.data.IntervalUnit
import app.garagelog.data.Reminder
import app.garagelog.data.TypeKind
import app.garagelog.data.today
import app.garagelog.data.withLastDone

@Composable
fun ReminderEditor(nav: Navigator, vehicleId: Long, reminderId: Long?) {
    val repo = Graph.repo
    val existing = remember(reminderId) { reminderId?.let { repo.reminder(it) } }
    val currentOdo = remember(vehicleId) { repo.currentOdometer(vehicleId) }
    val types = remember { repo.types(TypeKind.SERVICE).sortedWith(compareBy({ !it.hasInterval }, { it.sortOrder })) }
    val history = remember(vehicleId) { repo.lastDoneByType(vehicleId) }

    var title by remember { mutableStateOf(existing?.title ?: "") }
    var typeId by remember { mutableStateOf(existing?.typeId) }
    var repeats by remember { mutableStateOf(existing?.repeats ?: true) }
    var everyMiles by remember { mutableStateOf(existing?.intervalMiles?.let { Fmt.plain(it) } ?: "") }
    var everyAmount by remember { mutableStateOf(existing?.intervalAmount?.toString() ?: "") }
    var everyUnit by remember { mutableStateOf(existing?.intervalUnit ?: IntervalUnit.MONTH) }
    var lastDate by remember { mutableStateOf<Long?>(existing?.lastDoneDate ?: today()) }
    var lastOdo by remember {
        mutableStateOf(existing?.lastDoneOdometer?.let { Fmt.plain(it, 1) } ?: currentOdo?.let { Fmt.plain(it, 1) } ?: "")
    }
    var dueDate by remember { mutableStateOf(existing?.dueDate) }
    var dueOdo by remember { mutableStateOf(existing?.dueOdometer?.let { Fmt.plain(it, 1) } ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var alert by remember { mutableStateOf(existing?.alert ?: AlertFrequency.DAILY) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun pickType(name: String) {
        val t = types.firstOrNull { it.name == name } ?: return
        title = t.name
        typeId = t.id
        if (t.hasInterval) {
            repeats = true
            everyMiles = t.intervalMiles?.let { Fmt.plain(it) } ?: ""
            everyAmount = t.intervalAmount?.toString() ?: ""
            t.intervalUnit?.let { everyUnit = it }
        }
        history[t.id]?.let { p ->
            lastDate = p.date
            if (p.odometer >= 0) lastOdo = Fmt.plain(p.odometer, 1)
        }
    }

    // What the reminder would look like with the current inputs (null if incomplete).
    fun build(): Reminder? {
        val t = title.trim()
        if (t.isEmpty()) {
            error = "Give the reminder a name."
            return null
        }
        val base = Reminder(
            id = existing?.id ?: 0, vehicleId = vehicleId, title = t, typeId = typeId, notes = notes.trim(), alert = alert
        )
        if (repeats) {
            val miles = if (everyMiles.isBlank()) null else Fmt.parse(everyMiles)?.takeIf { it > 0 }
            val amount = if (everyAmount.isBlank()) null else Fmt.parseInt(everyAmount)?.takeIf { it > 0 }
            if (everyMiles.isNotBlank() && miles == null) {
                error = "Miles should be a number like 5000."
                return null
            }
            if (everyAmount.isNotBlank() && amount == null) {
                error = "The time should be a whole number like 6."
                return null
            }
            if (miles == null && amount == null) {
                error = "Set how often it repeats: miles, time, or both."
                return null
            }
            val odo = if (lastOdo.isBlank()) null else Fmt.parse(lastOdo)
            val withIntervals = base.copy(intervalMiles = miles, intervalAmount = amount, intervalUnit = if (amount != null) everyUnit else null)
            return withLastDone(withIntervals, lastDate ?: today(), odo)
        } else {
            val odo = if (dueOdo.isBlank()) null else Fmt.parse(dueOdo)
            if (dueOdo.isNotBlank() && odo == null) {
                error = "The due mileage isn't a number."
                return null
            }
            if (dueDate == null && odo == null) {
                error = "Set a due date, a due mileage, or both."
                return null
            }
            return base.copy(dueDate = dueDate, dueOdometer = odo)
        }
    }

    AccentTheme(Accents.Service) {
    EditorScaffold(
        title = if (existing == null) "Add reminder" else "Edit reminder",
        accent = Accents.Service,
        onClose = { nav.back() },
        onSave = {
            val r = build()
            if (r != null) {
                repo.saveReminder(r)
                nav.back()
            }
        },
        onDelete = if (existing != null) {
            { confirmDelete = true }
        } else null
    ) {
        error?.let { ErrorText(it) }
        PlainField(title, {
            title = it
            typeId = null
        }, "What's due")
        SuggestionRow(types.map { it.name }) { pickType(it) }
        if (typeId != null) SubText("Linked to \"$title\": logging this service resets the reminder.")

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = repeats, onClick = { repeats = true }, label = { Text("Repeats") })
            FilterChip(selected = !repeats, onClick = { repeats = false }, label = { Text("One time") })
        }

        if (repeats) {
            SectionTitle("Every… (whichever comes first)")
            NumberField(everyMiles, { everyMiles = it }, "Miles", suffix = "mi")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(everyAmount, { everyAmount = it }, "Time", modifier = Modifier.weight(1f), decimal = false)
                DropdownField(
                    label = "",
                    options = IntervalUnit.values().toList(),
                    selected = everyUnit,
                    optionLabel = { it.plural },
                    onSelect = { everyUnit = it },
                    modifier = Modifier.weight(1f)
                )
            }
            SectionTitle("Last done")
            DateField("Date", lastDate, { lastDate = it })
            NumberField(
                lastOdo, { lastOdo = it }, "At odometer",
                suffix = "mi",
                supporting = currentOdo?.let { "Current: ${Fmt.miles(it)}" },
                decimals = 1
            )
            // Preview of the next due point.
            val preview = runCatching {
                val miles = Fmt.parse(everyMiles)?.takeIf { it > 0 }
                val amount = Fmt.parseInt(everyAmount)?.takeIf { it > 0 }
                if (miles == null && amount == null) null else withLastDone(
                    Reminder(vehicleId = vehicleId, title = "", intervalMiles = miles, intervalAmount = amount,
                        intervalUnit = if (amount != null) everyUnit else null),
                    lastDate ?: today(),
                    Fmt.parse(lastOdo)
                )
            }.getOrNull()
            if (preview != null) {
                Text("Next: " + dueText(preview, currentOdo, today()).removePrefix("Due "), style = MaterialTheme.typography.titleSmall)
            }
        } else {
            SectionTitle("Due")
            DateField("Due date", dueDate, { dueDate = it }, allowClear = true)
            NumberField(
                dueOdo, { dueOdo = it }, "Due at odometer",
                suffix = "mi",
                supporting = currentOdo?.let { "Current: ${Fmt.miles(it)}" },
                decimals = 1
            )
        }
        SectionTitle("When it's overdue")
        DropdownField(
            label = "Phone alert",
            options = AlertFrequency.entries,
            selected = alert,
            optionLabel = { it.label },
            onSelect = { alert = it }
        )
        SubText("It always shows as overdue in the app; this is only how often your phone notifies you.")
        PlainField(notes, { notes = it }, "Notes", singleLine = false)
    }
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
