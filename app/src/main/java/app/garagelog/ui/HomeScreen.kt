@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.data.DueState
import app.garagelog.data.Vehicle
import app.garagelog.data.reminderState
import app.garagelog.data.today

private data class VehicleRow(val vehicle: Vehicle, val odometer: Double?, val overdue: Int, val soon: Int)

@Composable
fun HomeScreen(nav: Navigator) {
    val repo = Graph.repo
    val rev = repo.revision.intValue
    val rows = remember(rev) {
        val now = today()
        repo.vehicles().map { v ->
            val odo = repo.currentOdometer(v.id)
            val states = repo.reminders(v.id).map { reminderState(it, now, odo) }
            VehicleRow(
                vehicle = v,
                odometer = odo,
                overdue = states.count { it == DueState.OVERDUE },
                soon = states.count { it == DueState.SOON }
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Garage Log") },
                actions = {
                    IconButton(onClick = { nav.go(Screen.Settings) }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings and backups")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nav.go(Screen.EditVehicle(null)) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add vehicle") }
            )
        }
    ) { padding ->
        if (rows.isEmpty()) {
            Column(Modifier.padding(padding)) {
                EmptyState("No vehicles yet.\nTap \"Add vehicle\" to get started.")
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(rows, key = { it.vehicle.id }) { row ->
                    VehicleCard(row) { nav.go(Screen.VehicleDetail(row.vehicle.id)) }
                }
            }
        }
    }
}

@Composable
private fun VehicleCard(row: VehicleRow, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(row.vehicle.name, style = MaterialTheme.typography.titleLarge)
            val sub = row.vehicle.subtitle
            if (sub.isNotBlank()) {
                Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            row.odometer?.let {
                Text(Fmt.miles(it), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
            when {
                row.overdue > 0 -> Text(
                    "${row.overdue} reminder${if (row.overdue == 1) "" else "s"} overdue",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 4.dp)
                )
                row.soon > 0 -> Text(
                    "${row.soon} reminder${if (row.soon == 1) "" else "s"} due soon",
                    color = MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}
