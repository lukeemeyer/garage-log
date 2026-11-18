@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.data.IntervalUnit
import app.garagelog.data.ItemType
import app.garagelog.data.Spec
import app.garagelog.data.SpecFields
import app.garagelog.data.TypeKind
import app.garagelog.data.intervalText
import app.garagelog.net.VinDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------- Specs ----------------

private data class CustomRow(val key: Long, val label: String, val value: String)

@Composable
fun SpecsEditor(nav: Navigator, vehicleId: Long) {
    val repo = Graph.repo
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vehicle = remember(vehicleId) { repo.vehicle(vehicleId) }
    val existing = remember(vehicleId) { repo.specs(vehicleId) }
    val preset = remember { SpecFields.SECTIONS.flatMap { (section, labels) -> labels.map { section to it } } }
    val presetLabels = remember { preset.map { it.second }.toSet() }

    // Preset field values keyed by label.
    val values = remember {
        mutableStateMapOf<String, String>().apply {
            existing.filter { it.label in presetLabels }.forEach { put(it.label, it.value) }
        }
    }
    var nextKey by remember { mutableLongStateOf(1L) }
    val custom = remember {
        mutableStateListOf<CustomRow>().apply {
            existing.filter { it.label !in presetLabels }.forEachIndexed { i, s -> add(CustomRow(1000L + i, s.label, s.value)) }
        }
    }
    var looking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    EditorScaffold(
        title = "Specs",
        onClose = { nav.back() },
        onSave = {
            val out = preset.mapNotNull { (section, label) ->
                values[label]?.trim()?.takeIf { it.isNotEmpty() }?.let { Spec(vehicleId = vehicleId, section = section, label = label, value = it) }
            } + custom.filter { it.label.isNotBlank() && it.value.isNotBlank() }.map {
                Spec(vehicleId = vehicleId, section = SpecFields.CUSTOM_SECTION, label = it.label.trim(), value = it.value.trim())
            }
            repo.saveSpecs(vehicleId, out)
            nav.back()
        },
        onDelete = null
    ) {
        SubText("Fill in what you know; blank fields are skipped. Tap a value on the Overview to copy it.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val vin = vehicle?.vin.orEmpty()
            if (vin.length == 17) {
                OutlinedButton(enabled = !looking, onClick = {
                    looking = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { VinDecoder.decode(vin) } }
                        looking = false
                        result.onSuccess { r ->
                            var added = 0
                            r.specs.forEach { s ->
                                if (values[s.label].isNullOrBlank()) {
                                    values[s.label] = s.value
                                    added++
                                }
                            }
                            note = if (added == 0) "Nothing new from the VIN." else "Filled in $added field${if (added == 1) "" else "s"} from the VIN."
                        }.onFailure { note = "Couldn't look up the VIN (${it.message ?: "no connection"})." }
                    }
                }) { Text(if (looking) "Looking…" else "Fill from VIN") }
            }
            OutlinedButton(onClick = {
                val engine = values["Engine"].orEmpty()
                openWebSearch(context, listOfNotNull(vehicle?.year?.toString(), vehicle?.make, vehicle?.model, engine, "oil capacity filter specs")
                    .filter { it.isNotBlank() }.joinToString(" "))
            }) { Text("Search the web") }
        }
        note?.let { SubText(it) }

        SpecFields.SECTIONS.forEach { (section, labels) ->
            SectionTitle(section)
            labels.forEach { label ->
                PlainField(values[label] ?: "", { values[label] = it }, label)
            }
        }

        SectionTitle("Your own fields")
        custom.forEachIndexed { index, row ->
            key(row.key) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlainField(row.label, { custom[index] = row.copy(label = it) }, "Name", modifier = Modifier.weight(1f))
                    PlainField(row.value, { custom[index] = row.copy(value = it) }, "Value", modifier = Modifier.weight(1f))
                    IconButton(onClick = { custom.removeAt(index) }) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove field")
                    }
                }
            }
        }
        TextButton(onClick = {
            custom.add(CustomRow(nextKey, "", ""))
            nextKey += 1
        }) { Text("+ Add a field") }
    }
}

// ---------------- Types ----------------

@Composable
fun TypesScreen(nav: Navigator) {
    val repo = Graph.repo
    val rev = repo.revision.intValue
    val services = remember(rev) { repo.types(TypeKind.SERVICE) }
    val expenses = remember(rev) { repo.types(TypeKind.EXPENSE) }
    var editing by remember { mutableStateOf<ItemType?>(null) }
    var adding by remember { mutableStateOf<TypeKind?>(null) }
    var toDelete by remember { mutableStateOf<ItemType?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Service & expense types") },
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 48.dp)
        ) {
            item {
                SubText(
                    "These show up as quick picks when you log work or expenses. A default interval is used " +
                        "when you add reminders. Deleting a type keeps your past records."
                )
            }
            item { SectionTitle("Service types") }
            items(services, key = { it.id }) { t -> TypeRow(t, onEdit = { editing = t }, onDelete = { toDelete = t }) }
            item { TextButton(onClick = { adding = TypeKind.SERVICE }) { Text("+ Add service type") } }
            item { SectionTitle("Expense categories") }
            items(expenses, key = { it.id }) { t -> TypeRow(t, onEdit = { editing = t }, onDelete = { toDelete = t }) }
            item { TextButton(onClick = { adding = TypeKind.EXPENSE }) { Text("+ Add expense category") } }
        }
    }

    val kindToAdd = adding
    if (kindToAdd != null) {
        TypeDialog(kind = kindToAdd, existing = null, onSave = {
            repo.saveType(it)
            adding = null
        }, onDismiss = { adding = null })
    }
    editing?.let { t ->
        TypeDialog(kind = t.kind, existing = t, onSave = {
            repo.saveType(it)
            editing = null
        }, onDismiss = { editing = null })
    }
    toDelete?.let { t ->
        ConfirmDialog(
            title = "Delete \"${t.name}\"?",
            text = "Past records keep the name. Reminders linked to it stay but won't reset automatically.",
            confirmLabel = "Delete",
            onConfirm = {
                repo.deleteType(t.id)
                toDelete = null
            },
            onDismiss = { toDelete = null }
        )
    }
}

@Composable
private fun TypeRow(t: ItemType, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(t.name, style = MaterialTheme.typography.bodyLarge)
            SubText(intervalText(t.intervalMiles, t.intervalAmount, t.intervalUnit) ?: "No default interval")
        }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete ${t.name}") }
    }
}

/** Add or edit a service type or expense category, with an optional default interval. */
@Composable
fun TypeDialog(kind: TypeKind, existing: ItemType?, onSave: (ItemType) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var miles by remember { mutableStateOf(existing?.intervalMiles?.let { Fmt.plain(it) } ?: "") }
    var amount by remember { mutableStateOf(existing?.intervalAmount?.toString() ?: "") }
    var unit by remember { mutableStateOf(existing?.intervalUnit ?: IntervalUnit.MONTH) }
    var error by remember { mutableStateOf<String?>(null) }
    val noun = if (kind == TypeKind.SERVICE) "service type" else "expense category"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "New $noun" else "Edit $noun") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                PlainField(name, { name = it }, "Name")
                SubText("Default interval (optional)")
                if (kind == TypeKind.SERVICE) NumberField(miles, { miles = it }, "Every", suffix = "mi")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(amount, { amount = it }, if (kind == TypeKind.SERVICE) "Or every" else "Every",
                        modifier = Modifier.weight(1f), decimal = false)
                    DropdownField(
                        label = "",
                        options = IntervalUnit.values().toList(),
                        selected = unit,
                        optionLabel = { it.plural },
                        onSelect = { unit = it },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val n = name.trim()
                val m = if (miles.isBlank()) null else Fmt.parse(miles)?.takeIf { it > 0 }
                val a = if (amount.isBlank()) null else Fmt.parseInt(amount)?.takeIf { it > 0 }
                when {
                    n.isEmpty() -> error = "Give it a name."
                    miles.isNotBlank() && m == null -> error = "Miles should be a number."
                    amount.isNotBlank() && a == null -> error = "Time should be a whole number."
                    else -> onSave(
                        (existing ?: ItemType(kind = kind, name = n)).copy(
                            name = n,
                            intervalMiles = if (kind == TypeKind.SERVICE) m else null,
                            intervalAmount = a,
                            intervalUnit = if (a != null) unit else null
                        )
                    )
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
