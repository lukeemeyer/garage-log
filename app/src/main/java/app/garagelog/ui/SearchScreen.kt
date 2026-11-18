@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.R
import app.garagelog.data.DocumentStore
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** One thing that matched, ready to show and open. */
private data class Hit(
    val key: String,
    val group: String,
    val icon: Int,
    val accent: Color,
    val date: Long?,
    val title: String,
    val trailing: String,
    val lines: List<String>,
    val open: () -> Unit
)

/** Every word in the query has to appear somewhere in the record. */
internal fun matchesQuery(haystack: String, query: String): Boolean {
    val words = query.lowercase(Locale.US).split(' ', ',').filter { it.isNotBlank() }
    if (words.isEmpty()) return false
    val text = haystack.lowercase(Locale.US)
    return words.all { text.contains(it) }
}

private fun dateWords(day: Long): String {
    val d = LocalDate.ofEpochDay(day)
    return "${Fmt.date(day)} ${d.month.getDisplayName(TextStyle.FULL, Locale.US)} ${d.year}"
}

/** Searches one vehicle, or every vehicle when [vehicleId] is null. */
@Composable
fun SearchScreen(nav: Navigator, vehicleId: Long?) {
    val repo = Graph.repo
    val rev = repo.revision.intValue
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val vehicles = remember(rev) { repo.vehicles() }
    val names = remember(vehicles) { vehicles.associate { it.id to it.name } }
    val ids = vehicleId?.let { listOf(it) } ?: vehicles.map { it.id }
    val showVehicle = vehicleId == null && vehicles.size > 1

    // Everything searchable, built once per change: (text to match, hit to show).
    val index: List<Pair<String, Hit>> = remember(rev, vehicleId) {
        buildList {
            for (vid in ids) {
                val tag = if (showVehicle) names[vid] else null
                for (f in repo.fuel(vid)) add(
                    listOf(f.station, f.notes, dateWords(f.date), Fmt.money(f.total), "fuel fill-up gas").joinToString(" ") to Hit(
                        "f${f.id}", "Fill-ups", R.drawable.ic_fuel, Accents.Fuel, f.date,
                        f.station.ifBlank { "Fill-up" }, Fmt.money(f.total),
                        listOf(listOfNotNull(Fmt.date(f.date), Fmt.miles(f.odometer), tag).joinToString(" · "), f.notes)
                    ) { nav.go(Screen.EditFuel(vid, f.id)) }
                )
                for (s in repo.services(vid)) {
                    val work = s.items.joinToString(", ") { it.name }.ifBlank { "Service" }
                    add(
                        listOf(work, s.shop, s.notes, dateWords(s.date), "service").joinToString(" ") to Hit(
                            "s${s.id}", "Services", R.drawable.ic_wrench, Accents.Service, s.date,
                            work, Fmt.money(s.total),
                            listOf(listOfNotNull(Fmt.date(s.date), Fmt.miles(s.odometer), s.shop.ifBlank { null }, tag).joinToString(" · "), s.notes)
                        ) { nav.go(Screen.EditService(vid, s.id)) }
                    )
                }
                for (e in repo.expenses(vid)) add(
                    listOf(e.category, e.notes, dateWords(e.date), Fmt.money(e.amount), "expense").joinToString(" ") to Hit(
                        "e${e.id}", "Expenses", R.drawable.ic_receipt, Accents.Expenses, e.date,
                        e.category, Fmt.money(e.amount),
                        listOf(listOfNotNull(Fmt.date(e.date), e.odometer?.let { Fmt.miles(it) }, tag).joinToString(" · "), e.notes)
                    ) { nav.go(Screen.EditExpense(vid, e.id)) }
                )
                for (d in repo.documentsForVehicle(vid)) add(
                    "${d.displayName} ${kindOf(d.mimeType)} document" to Hit(
                        "d${d.id}", "Documents", R.drawable.ic_doc, Accents.Docs, d.addedDate,
                        d.displayName, kindOf(d.mimeType),
                        listOf(listOfNotNull("Added ${Fmt.date(d.addedDate)}", tag).joinToString(" · "))
                    ) { DocumentStore.open(context, repo.docsDir, d) }
                )
                for (sp in repo.specs(vid)) add(
                    "${sp.label} ${sp.value} ${sp.section} spec" to Hit(
                        "p${sp.id}", "Specs", R.drawable.ic_overview, Accents.Overview, null,
                        sp.label, "",
                        listOf(sp.value, listOfNotNull(sp.section, tag).joinToString(" · "))
                    ) {
                        copyToClipboard(context, sp.label, sp.value)
                        nav.go(Screen.EditSpecs(vid))
                    }
                )
            }
        }
    }
    val hits = remember(index, query) {
        if (query.isBlank()) emptyList()
        else index.filter { matchesQuery(it.first, query) }.map { it.second }
            .sortedByDescending { it.date ?: Long.MAX_VALUE }
    }
    val groups = listOf("Specs", "Fill-ups", "Services", "Expenses", "Documents")

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Station, shop, part, note…") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focus)
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, contentDescription = "Clear") }
                    }
                }
            )
        }
    ) { padding ->
        when {
            query.isBlank() -> androidx.compose.foundation.layout.Box(Modifier.padding(padding)) {
                EmptyState(
                    "Search ${if (vehicleId == null) "every vehicle" else names[vehicleId] ?: "this vehicle"}: " +
                        "stations, shops, work done, notes, categories, documents and specs like \"oil filter\" or \"wiper\"."
                )
            }
            hits.isEmpty() -> androidx.compose.foundation.layout.Box(Modifier.padding(padding)) {
                EmptyState("Nothing matches \"${query.trim()}\".")
            }
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (g in groups) {
                    val inGroup = hits.filter { it.group == g }
                    if (inGroup.isEmpty()) continue
                    item(key = "header-$g") { SectionTitle("$g · ${inGroup.size}") }
                    items(inGroup.take(50), key = { it.key }) { h ->
                        RecordCard(h.icon, h.accent, h.title, h.trailing, h.lines, onClick = h.open)
                    }
                    if (inGroup.size > 50) item(key = "more-$g") { SubText("and ${inGroup.size - 50} more. Add another word to narrow it down.") }
                }
            }
        }
    }
}
