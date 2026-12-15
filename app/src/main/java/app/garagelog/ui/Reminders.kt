@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.garagelog.Graph
import app.garagelog.R
import app.garagelog.data.AlertFrequency
import app.garagelog.data.DueState
import app.garagelog.data.Reminder
import app.garagelog.data.completeReminder
import app.garagelog.data.intervalText
import app.garagelog.data.reminderState
import app.garagelog.data.today

/** Service reminders for one vehicle (pick which at the top if you have several). */
@Composable
fun RemindersScreen(nav: Navigator, vehicleId: Long?) {
    val repo = Graph.repo
    val context = LocalContext.current
    val rev = repo.revision.intValue
    val vehicles = remember(rev) { repo.vehicles() }
    var selectedId by remember { mutableLongStateOf(vehicleId ?: defaultVehicleId() ?: vehicles.firstOrNull()?.id ?: 0L) }
    val vehicle = vehicles.firstOrNull { it.id == selectedId }
    val now = today()
    val odo = remember(rev, selectedId) { repo.currentOdometer(selectedId) }
    val reminders = remember(rev, selectedId) {
        repo.reminders(selectedId).sortedWith(compareBy({ reminderState(it, now, odo).ordinal }, { it.dueDate ?: Long.MAX_VALUE }))
    }
    var confirmDone by remember { mutableStateOf<Reminder?>(null) }
    var notificationsOn by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notificationsOn = it }

    AccentTheme(Accents.Service) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Service reminders") },
                    navigationIcon = {
                        IconButton(onClick = { nav.back() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (vehicles.isEmpty()) {
                    item { EmptyState("Add a vehicle first.") }
                    return@LazyColumn
                }
                if (vehicles.size > 1) {
                    item {
                        DropdownField(
                            label = "Vehicle",
                            options = vehicles,
                            selected = vehicle ?: vehicles.first(),
                            optionLabel = { it.name },
                            onSelect = { selectedId = it.id }
                        )
                    }
                }
                item {
                    SubText(
                        "Each reminder repeats by miles and/or time, whichever comes first, and resets when you log " +
                            "that service. Default intervals are set under Settings → Manage types."
                    )
                }
                if (!notificationsOn && reminders.isNotEmpty()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Column(Modifier.padding(12.dp)) {
                                Text("Turn on notifications so overdue reminders can alert you.")
                                TextButton(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Turn on") }
                            }
                        }
                    }
                }
                items(reminders, key = { it.id }) { r ->
                    ReminderRow(r, now, odo, onOpen = { nav.go(Screen.EditReminder(selectedId, r.id)) }, onDone = { confirmDone = r })
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { nav.go(Screen.EditReminder(selectedId, null)) }) { Text("+ Add reminder") }
                        TextButton(onClick = { repo.addDefaultReminders(selectedId) }) { Text("Add usual intervals") }
                    }
                }
            }
        }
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

@Composable
private fun ReminderRow(r: Reminder, now: Long, odo: Double?, onOpen: () -> Unit, onDone: () -> Unit) {
    val state = reminderState(r, now, odo)
    val color = when (state) {
        DueState.OVERDUE -> MaterialTheme.colorScheme.error
        DueState.SOON -> Accents.Fuel
        DueState.OK -> Accents.Expenses
    }
    Card(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Row(Modifier.padding(start = 12.dp, top = 10.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.Top) {
            IconBadge(R.drawable.ic_wrench, color)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text(
                        when (state) {
                            DueState.OVERDUE -> "Overdue"
                            DueState.SOON -> "Due soon"
                            DueState.OK -> "OK"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = color,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                Text(dueText(r, odo, now), style = MaterialTheme.typography.bodyMedium)
                intervalText(r.intervalMiles, r.intervalAmount, r.intervalUnit)?.let { SubText(it) }
                if (r.alert != AlertFrequency.DAILY) SubText(r.alert.shortLabel)
                TextButton(onClick = onDone) { Text("Mark done") }
            }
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
