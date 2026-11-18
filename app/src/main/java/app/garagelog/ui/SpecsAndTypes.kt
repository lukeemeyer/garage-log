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
    val scope = rememberCoroutineScope()
    val vehicle = remember(vehicleId) { repo.vehicle(vehicleId) }
    val existing = remember(vehicleId) { repo.specs(vehicleId) }
    val presetLabels = remember { SpecFields.ALL_LABELS.keys }

    // Preset values keyed by label (fluids use two labels: type and capacity).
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

    AccentTheme(Accents.Overview) {
    EditorScaffold(
        title = "Specs",
        accent = Accents.Overview,
        onClose = { nav.back() },
        onSave = {
            val out = mutableListOf<Spec>()
            fun add(label: String) {
                val v = values[label]?.trim().orEmpty()
                if (v.isNotEmpty()) out.add(Spec(vehicleId = vehicleId, section = SpecFields.ALL_LABELS[label] ?: SpecFields.CUSTOM_SECTION, label = label, value = v))
            }
            SpecFields.SECTIONS.first { it.first == "Engine" }.second.forEach { add(it) }
            SpecFields.FLUIDS.forEach { f ->
                add(f.typeLabel)
                f.capacityLabel?.let { add(it) }
            }
            SpecFields.SECTIONS.filter { it.first != "Engine" }.forEach { (_, labels) -> labels.forEach { add(it) } }
            custom.filter { it.label.isNotBlank() && it.value.isNotBlank() }.forEach {
                out.add(Spec(vehicleId = vehicleId, section = SpecFields.CUSTOM_SECTION, label = it.label.trim(), value = it.value.trim()))
            }
            repo.saveSpecs(vehicleId, out)
            nav.back()
        },
        onDelete = null
    ) {
        SubText("Fill in what you know; blank fields are skipped. Tap a value on the Overview to copy it.")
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
            }) { Text(if (looking) "Looking…" else "Fill engine details from VIN") }
        }
        note?.let { SubText(it) }

        SpecFields.SECTIONS.first { it.first == "Engine" }.let { (name, labels) -> SpecSection(name, labels, values) }

        SectionTitle(SpecFields.FLUIDS_SECTION)
        SpecFields.FLUIDS.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlainField(values[f.typeLabel] ?: "", { values[f.typeLabel] = it }, f.name, modifier = Modifier.weight(1.4f))
                val cap = f.capacityLabel
                if (cap != null) {
                    PlainField(values[cap] ?: "", { values[cap] = it }, "Capacity", modifier = Modifier.weight(1f))
                }
            }
        }
        SubText("Type in the first box (e.g. 0W-20 full synthetic), amount in the second (e.g. 6.0 qt).")

        SpecFields.SECTIONS.filter { it.first != "Engine" }.forEach { (name, labels) -> SpecSection(name, labels, values) }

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
}

@Composable
private fun SpecSection(name: String, labels: List<String>, values: MutableMap<String, String>) {
    SectionTitle(name)
    labels.forEach { label -> PlainField(values[label] ?: "", { values[label] = it }, label) }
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
                    "These show up as quick picks when you log work or expenses. A service's interval is used " +
                        "when you add reminders for it. Deleting a type keeps your past records."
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
            if (t.kind == TypeKind.SERVICE) SubText(intervalText(t.intervalMiles, t.intervalAmount, t.intervalUnit) ?: "No default interval")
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
                if (kind == TypeKind.SERVICE) {
                    SubText("Reminder interval (optional), whichever comes first")
                    NumberField(miles, { miles = it }, "Every", suffix = "mi")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(amount, { amount = it }, "Or every", modifier = Modifier.weight(1f), decimal = false)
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
                            intervalAmount = if (kind == TypeKind.SERVICE) a else null,
                            intervalUnit = if (kind == TypeKind.SERVICE && a != null) unit else null
                        )
                    )
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
