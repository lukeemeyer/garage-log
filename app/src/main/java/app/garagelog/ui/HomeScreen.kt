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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Search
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
                title = { Text("Glovebox") },
                actions = {
                    if (rows.isNotEmpty()) {
                        IconButton(onClick = { nav.go(Screen.Search(null)) }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search all vehicles")
                        }
                    }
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
                itemsIndexed(rows, key = { _, r -> r.vehicle.id }) { i, row ->
                    VehicleCard(row, Accents.Badges[i % Accents.Badges.size]) {
                        nav.go(Screen.VehicleDetail(row.vehicle.id, Graph.settings.startTab.takeIf { it >= 0 } ?: Tabs.FUEL))
                    }
                }
            }
        }
    }
}

@Composable
private fun VehicleCard(row: VehicleRow, color: Color, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = color.copy(alpha = 0.10f).compositeOver(MaterialTheme.colorScheme.surfaceContainerHigh)
        )
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(color),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    row.vehicle.name.trim().take(1).uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF14171C)
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(row.vehicle.name, style = MaterialTheme.typography.titleLarge)
                val sub = listOfNotNull(row.vehicle.subtitle.ifBlank { null }, row.odometer?.let { Fmt.miles(it) }).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        color = Accents.Fuel,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}
