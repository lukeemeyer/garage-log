@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import android.location.Location
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.garagelog.Graph
import app.garagelog.data.Document
import app.garagelog.data.Expense
import app.garagelog.data.PlaceKind
import app.garagelog.data.ServiceItem
import app.garagelog.data.ServiceRecord
import app.garagelog.data.Shops
import app.garagelog.data.TypeKind
import app.garagelog.data.odometerWarning
import app.garagelog.data.today

private data class ItemRow(val key: Long, val name: String, val cost: String, val typeId: Long?)

// ---------------- Service ----------------

@Composable
fun ServiceEditor(nav: Navigator, vehicleId: Long, serviceId: Long?) {
    val repo = Graph.repo
    val rev = repo.revision.intValue
    val existing = remember(serviceId) { serviceId?.let { repo.service(it) } }
    val lastOdo = remember(vehicleId) { repo.currentOdometer(vehicleId) }
    val types = remember(rev) { repo.types(TypeKind.SERVICE) }

    var date by remember { mutableStateOf(existing?.date ?: today()) }
    var odometer by remember { mutableStateOf(existing?.odometer?.let { Fmt.plain(it, 1) } ?: "") }
    var shop by remember { mutableStateOf(existing?.shop ?: "") }
    var shopId by remember { mutableStateOf(existing?.shopId) }
    var showShopPicker by remember { mutableStateOf(false) }
    var here by remember { mutableStateOf<Location?>(null) }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showNewType by remember { mutableStateOf(false) }
    var nextKey by remember { mutableLongStateOf(1000L) }
    val rows = remember {
        mutableStateListOf<ItemRow>().apply {
            existing?.items?.forEachIndexed { i, item -> add(ItemRow(i.toLong(), item.name, Fmt.plain(item.cost, 2), item.typeId)) }
            if (isEmpty()) add(ItemRow(0L, "", "", null))
        }
    }
    val savedDocs = remember(rev, serviceId) { serviceId?.let { repo.documentsForService(it) } ?: emptyList() }
    val pending = rememberPendingAttachments()

    fun addItem(name: String, typeId: Long?) {
        val blank = rows.indexOfFirst { it.name.isBlank() }
        if (blank >= 0) {
            rows[blank] = rows[blank].copy(name = name, typeId = typeId)
        } else {
            rows.add(ItemRow(nextKey, name, "", typeId))
            nextKey += 1
        }
    }

    fun buildRecord(): ServiceRecord? {
        val o = Fmt.parse(odometer)
        if (o == null || o < 0.0) {
            error = "Enter the odometer reading."
            return null
        }
        val used = rows.filter { it.name.isNotBlank() || it.cost.isNotBlank() }
        if (used.any { it.cost.isNotBlank() && Fmt.parse(it.cost) == null }) {
            error = "One of the costs isn't a number."
            return null
        }
        if (used.isEmpty()) {
            error = "Add at least one line for the work that was done."
            return null
        }
        return ServiceRecord(
            id = existing?.id ?: 0,
            vehicleId = vehicleId,
            date = date,
            odometer = o,
            shop = shop.trim(),
            shopId = shopId,
            notes = notes.trim(),
            items = used.map {
                ServiceItem(name = it.name.trim().ifBlank { "Service" }, cost = round2(Fmt.parse(it.cost) ?: 0.0), typeId = it.typeId)
            }
        )
    }

    fun commit(record: ServiceRecord) {
        val id = repo.saveService(record)
        for (p in pending.items) {
            repo.addDocument(
                Document(vehicleId = vehicleId, serviceId = id, fileName = p.fileName, displayName = p.displayName,
                    mimeType = p.mimeType, addedDate = today())
            )
        }
        pending.commit()
        nav.back()
    }

    if (showShopPicker) {
        AccentTheme(Accents.Service) {
            StationPickerDialog(
                here = here,
                kind = PlaceKind.SHOP,
                onPick = { st ->
                    shop = st.name
                    shopId = st.id
                    showShopPicker = false
                },
                onDiy = {
                    shop = Shops.DIY
                    shopId = null
                    showShopPicker = false
                },
                onLocation = { here = it },
                onDismiss = { showShopPicker = false }
            )
        }
        return
    }

    EditorScaffold(
        title = if (existing == null) "Add service" else "Edit service",
        accent = Accents.Service,
        onClose = { nav.back() },
        onSave = {
            val record = buildRecord()
            if (record != null) {
                val w = odometerWarning(record.date, record.odometer, repo.odometerPoints(vehicleId, "services", record.id))
                if (w != null) warning = w else commit(record)
            }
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
            supporting = if (existing == null && lastOdo != null) "Last recorded: ${Fmt.miles(lastOdo)}" else null,
            decimals = 1
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlainField(shop, {
                shop = it
                shopId = null
            }, "Shop (or \"Did it myself\")", modifier = Modifier.weight(1f))
            IconButton(onClick = { showShopPicker = true }) {
                Icon(Icons.Filled.Place, contentDescription = "Pick a shop")
            }
        }

        SectionTitle("Work done")
        SuggestionRow(types.map { it.name } + "+ New type") { pick ->
            if (pick == "+ New type") showNewType = true else addItem(pick, types.firstOrNull { it.name == pick }?.id)
        }
        rows.forEachIndexed { index, row ->
            key(row.key) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlainField(
                        row.name, { rows[index] = row.copy(name = it, typeId = null) }, "Item",
                        modifier = Modifier.weight(1f)
                    )
                    NumberField(
                        row.cost, { rows[index] = row.copy(cost = it) }, "Cost",
                        modifier = Modifier.width(120.dp),
                        prefix = "$",
                        decimals = 2
                    )
                    IconButton(onClick = {
                        rows.removeAt(index)
                        if (rows.isEmpty()) {
                            rows.add(ItemRow(nextKey, "", "", null))
                            nextKey += 1
                        }
                    }) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove line")
                    }
                }
            }
        }
        TextButton(onClick = {
            rows.add(ItemRow(nextKey, "", "", null))
            nextKey += 1
        }) { Text("+ Add another line") }
        Text("Total: ${Fmt.money(rows.sumOf { Fmt.parse(it.cost) ?: 0.0 })}", style = MaterialTheme.typography.titleMedium)
        SubText("Logging a type resets its reminder automatically.")

        PlainField(notes, { notes = it }, "Notes (part numbers, oil weight…)", singleLine = false)
        AttachmentsSection(savedDocs, pending)
    }

    if (showNewType) {
        TypeDialog(
            kind = TypeKind.SERVICE,
            existing = null,
            onSave = { t ->
                val id = repo.saveType(t)
                addItem(t.name, id)
                showNewType = false
            },
            onDismiss = { showNewType = false }
        )
    }

    warning?.let { w ->
        OdometerWarningDialog(
            message = w,
            onSaveAnyway = {
                warning = null
                buildRecord()?.let { commit(it) }
            },
            onFix = { warning = null }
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

// ---------------- Expense ----------------

@Composable
fun ExpenseEditor(nav: Navigator, vehicleId: Long, expenseId: Long?) {
    val repo = Graph.repo
    val rev = repo.revision.intValue
    val existing = remember(expenseId) { expenseId?.let { repo.expense(it) } }
    val types = remember(rev) { repo.types(TypeKind.EXPENSE) }

    var date by remember { mutableStateOf(existing?.date ?: today()) }
    var category by remember { mutableStateOf(existing?.category ?: "") }
    var typeId by remember { mutableStateOf(existing?.typeId) }
    var amount by remember { mutableStateOf(existing?.amount?.let { Fmt.plain(it, 2) } ?: "") }
    var odometer by remember { mutableStateOf(existing?.odometer?.let { Fmt.plain(it, 1) } ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showNewType by remember { mutableStateOf(false) }
    val savedDocs = remember(rev, expenseId) { expenseId?.let { repo.documentsForExpense(it) } ?: emptyList() }
    val pending = rememberPendingAttachments()

    fun buildExpense(): Expense? {
        val c = category.trim()
        if (c.isEmpty()) {
            error = "Pick or type a category."
            return null
        }
        val a = Fmt.parse(amount)
        if (a == null) {
            error = "Enter the amount."
            return null
        }
        val o = if (odometer.isBlank()) null else Fmt.parse(odometer)
        if (odometer.isNotBlank() && o == null) {
            error = "The odometer isn't a number."
            return null
        }
        return Expense(
            id = existing?.id ?: 0,
            vehicleId = vehicleId,
            date = date,
            odometer = o,
            typeId = typeId,
            category = c,
            amount = round2(a),
            notes = notes.trim()
        )
    }

    fun commit(e: Expense) {
        val id = repo.saveExpense(e)
        for (p in pending.items) {
            repo.addDocument(
                Document(vehicleId = vehicleId, expenseId = id, fileName = p.fileName, displayName = p.displayName,
                    mimeType = p.mimeType, addedDate = today())
            )
        }
        pending.commit()
        nav.back()
    }

    EditorScaffold(
        title = if (existing == null) "Add expense" else "Edit expense",
        accent = Accents.Expenses,
        onClose = { nav.back() },
        onSave = {
            val e = buildExpense()
            if (e != null) {
                val odo = e.odometer
                val w = if (odo != null) odometerWarning(e.date, odo, repo.odometerPoints(vehicleId, "expenses", e.id)) else null
                if (w != null) warning = w else commit(e)
            }
        },
        onDelete = if (existing != null) {
            { confirmDelete = true }
        } else null
    ) {
        error?.let { ErrorText(it) }
        PlainField(category, {
            category = it
            typeId = null
        }, "Category")
        SuggestionRow(types.map { it.name } + "+ New category") { pick ->
            if (pick == "+ New category") {
                showNewType = true
            } else {
                category = pick
                typeId = types.firstOrNull { it.name == pick }?.id
            }
        }
        NumberField(amount, { amount = it }, "Amount", prefix = "$", decimals = 2)
        DateField("Date", date, { d -> if (d != null) date = d })
        NumberField(odometer, { odometer = it }, "Odometer (optional)", suffix = "mi", decimals = 1)
        PlainField(notes, { notes = it }, "Notes", singleLine = false)
        AttachmentsSection(savedDocs, pending)
    }

    if (showNewType) {
        TypeDialog(
            kind = TypeKind.EXPENSE,
            existing = null,
            onSave = { t ->
                typeId = repo.saveType(t)
                category = t.name
                showNewType = false
            },
            onDismiss = { showNewType = false }
        )
    }

    warning?.let { w ->
        OdometerWarningDialog(
            message = w,
            onSaveAnyway = {
                warning = null
                buildExpense()?.let { commit(it) }
            },
            onFix = { warning = null }
        )
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            title = "Delete this expense?",
            text = "${existing.category}, ${Fmt.money(existing.amount)}. Its attachments are deleted too.",
            confirmLabel = "Delete",
            onConfirm = {
                confirmDelete = false
                repo.deleteExpense(existing.id)
                nav.back()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}
