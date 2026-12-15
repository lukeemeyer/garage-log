@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import app.garagelog.MainActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.garagelog.BuildConfig
import app.garagelog.Graph
import app.garagelog.data.Backup
import app.garagelog.data.CsvExport
import app.garagelog.data.DocumentStore
import app.garagelog.data.DrivvoImport
import app.garagelog.data.ItemType
import app.garagelog.data.Vehicle
import app.garagelog.work.AutoBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val stampFmt = DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a", Locale.US)

@Composable
fun SettingsScreen(nav: Navigator) {
    val context = LocalContext.current
    val repo = Graph.repo
    val settings = Graph.settings
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val rev = repo.revision.intValue
    val vehicles = remember(rev) { repo.vehicles() }

    var busy by remember { mutableStateOf(false) }
    var folderUri by remember { mutableStateOf(settings.backupFolderUri) }
    var auto by remember { mutableStateOf(settings.autoBackup) }
    var interval by remember { mutableIntStateOf(settings.backupIntervalDays) }
    var lastAuto by remember { mutableLongStateOf(settings.lastAutoBackupMillis) }
    var lastError by remember { mutableStateOf(settings.lastAutoBackupError) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var defaultVehicle by remember { mutableLongStateOf(settings.defaultVehicleId) }
    var startTab by remember { mutableIntStateOf(settings.startTab) }
    var detectStation by remember { mutableStateOf(settings.detectStation) }
    var alwaysDark by remember { mutableStateOf(settings.alwaysDark) }
    var appLock by remember { mutableStateOf(settings.appLock) }
    val activity = context as? MainActivity
    var drivvo by remember { mutableStateOf<DrivvoImport.Parsed?>(null) }
    val folderName = remember(folderUri) { folderUri?.let { folderDisplayName(context, Uri.parse(it)) } }

    fun report(message: String) {
        scope.launch { snackbar.showSnackbar(message) }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { Backup.write(repo, it) }
                            ?: throw IllegalStateException("Couldn't open that location.")
                    }
                }
                busy = false
                result.onSuccess { report("Backed up $it.") }.onFailure { report("Backup failed: ${it.message}") }
            }
        }
    }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { CsvExport.write(repo, it) }
                            ?: throw IllegalStateException("Couldn't open that location.")
                    }
                }
                busy = false
                result.onSuccess { report("Exported $it rows.") }.onFailure { report("Export failed: ${it.message}") }
            }
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            val message = useBackupFolder(context, uri)
            if (message == null) {
                folderUri = uri.toString()
                auto = true
                settings.autoBackup = true
                report("Automatic backups will go to that folder.")
            } else {
                report(message)
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) restoreUri = uri
    }

    val drivvoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                            ?: throw IllegalStateException("Couldn't open that file.")
                        DrivvoImport.parse(text)
                    }
                }
                busy = false
                result.onSuccess { p ->
                    if (p.isEmpty) report("Nothing to import. Is that Drivvo's \"Export to CSV\" file?") else drivvo = p
                }.onFailure { report("Couldn't read that file: ${it.message}") }
            }
        }
    }

    fun shareBackup() {
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.cacheDir, "share").apply {
                        deleteRecursively()
                        mkdirs()
                    }
                    val file = File(dir, "glovebox-backup-${LocalDate.now()}.zip")
                    file.outputStream().use { Backup.write(repo, it) }
                    file
                }
            }
            busy = false
            result.onSuccess { file ->
                val uri = FileProvider.getUriForFile(context, DocumentStore.authority(context), file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri("Glovebox backup", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "Send backup to…"))
            }.onFailure { report("Couldn't make the backup: ${it.message}") }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings & backups") },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // ---- Vehicles ----
            SectionTitle("Vehicles")
            vehicles.forEach { v ->
                Card(
                    Modifier
                        .fillMaxWidth()
                        .clickable { nav.go(Screen.EditVehicle(v.id)) }
                ) {
                    Row(Modifier.padding(start = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(v.name, style = MaterialTheme.typography.titleMedium)
                            val sub = listOfNotNull(v.subtitle.ifBlank { null }, v.plate.ifBlank { null }).joinToString(" · ")
                            if (sub.isNotBlank()) SubText(sub)
                        }
                        IconButton(onClick = { nav.go(Screen.EditVehicle(v.id)) }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit ${v.name}")
                        }
                    }
                }
            }
            TextButton(onClick = { nav.go(Screen.EditVehicle(null)) }) { Text("+ Add a vehicle") }
            SubText("Edit a vehicle's name, VIN, plate and notes, or delete it.")

            // ---- Start-up ----
            SectionTitle("When the app opens")
            val vehicleOptions: List<Vehicle?> = listOf<Vehicle?>(null) + vehicles
            DropdownField(
                label = "Default vehicle",
                options = vehicleOptions,
                selected = vehicles.firstOrNull { it.id == defaultVehicle },
                optionLabel = { it?.name ?: "None" },
                onSelect = {
                    defaultVehicle = it?.id ?: 0L
                    settings.defaultVehicleId = defaultVehicle
                }
            )
            DropdownField(
                label = "Open to",
                options = listOf(-1) + Tabs.TITLES.indices.toList(),
                selected = startTab,
                optionLabel = { if (it < 0) "Vehicle list" else "${Tabs.TITLES[it]} tab" },
                onSelect = {
                    startTab = it
                    settings.startTab = it
                }
            )
            SubText(
                "With only one vehicle, it's used automatically. The app icon's long-press shortcuts " +
                    "(Log fill-up, service, expense) use the default vehicle too."
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Recognise the gas station", style = MaterialTheme.typography.bodyLarge)
                    SubText("Uses your location when you start a fill-up. Stays on this phone.")
                }
                Switch(checked = detectStation, onCheckedChange = {
                    detectStation = it
                    settings.detectStation = it
                })
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Always use dark theme", style = MaterialTheme.typography.bodyLarge)
                    SubText("Off: follow the phone's light/dark setting.")
                }
                Switch(checked = alwaysDark, onCheckedChange = {
                    alwaysDark = it
                    settings.alwaysDark = it
                })
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("App lock", style = MaterialTheme.typography.bodyLarge)
                    SubText("Ask for your fingerprint, face or screen lock to open Glovebox, and again after a minute away.")
                }
                Switch(checked = appLock, onCheckedChange = { on ->
                    if (!on) {
                        appLock = false
                        settings.appLock = false
                        activity?.applyRecentsPrivacy()
                    } else if (activity == null || !activity.canLock()) {
                        report("Set a screen lock (PIN, pattern or password) on your phone first.")
                    } else {
                        activity.authenticate("Turn on app lock") { ok ->
                            if (ok) {
                                appLock = true
                                settings.appLock = true
                                activity.applyRecentsPrivacy()
                            }
                        }
                    }
                })
            }

            // ---- Services ----
            SectionTitle("Services")
            SubText("Service reminders repeat by miles and/or time and reset when you log the service.")
            Button(onClick = { nav.go(Screen.Reminders(null)) }, modifier = Modifier.fillMaxWidth()) { Text("Service reminders") }
            OutlinedButton(onClick = { nav.go(Screen.Types) }, modifier = Modifier.fillMaxWidth()) { Text("Service types & expense categories") }
            SubText("Add things like \"PTU fluid\", remove ones you don't use, and set each service's usual interval.")

            // ---- Backups ----
            SectionTitle("Back up now")
            SubText("A backup is one .zip file holding all your records (as readable JSON) and documents.")
            Button(
                onClick = { saveAsLauncher.launch("glovebox-backup-${LocalDate.now()}.zip") },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save a backup to…") }
            OutlinedButton(onClick = { shareBackup() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Share a backup (e.g. to Proton Drive)")
            }

            SectionTitle("Automatic backups")
            SubText(
                "Pick a folder and Glovebox puts a fresh backup in it on a schedule, keeping the newest 10. " +
                    "If your cloud app shows up in the folder picker, choose it there; otherwise pick a " +
                    "phone folder that gets synced."
            )
            OutlinedButton(onClick = { folderLauncher.launch(null) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (folderName == null) "Choose backup folder" else "Folder: $folderName")
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Automatic backups", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(
                    checked = auto && folderUri != null,
                    onCheckedChange = {
                        auto = it
                        settings.autoBackup = it
                    },
                    enabled = folderUri != null
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = interval == 1, onClick = {
                    interval = 1
                    settings.backupIntervalDays = 1
                }, label = { Text("Daily") })
                FilterChip(selected = interval == 7, onClick = {
                    interval = 7
                    settings.backupIntervalDays = 7
                }, label = { Text("Weekly") })
            }
            val lastText = if (lastAuto == 0L) "never" else Instant.ofEpochMilli(lastAuto).atZone(ZoneId.systemDefault()).format(stampFmt)
            SubText("Last automatic backup: $lastText")
            lastError?.let {
                Text("Last attempt failed: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            TextButton(
                onClick = {
                    busy = true
                    scope.launch {
                        val err = withContext(Dispatchers.IO) { AutoBackup.run(context.applicationContext, force = true) }
                        busy = false
                        lastAuto = settings.lastAutoBackupMillis
                        lastError = settings.lastAutoBackupError
                        report(err ?: "Backup saved to the folder.")
                    }
                },
                enabled = !busy && folderUri != null
            ) { Text("Back up to the folder now") }

            SectionTitle("Restore")
            SubText("Replace everything in the app with a backup file — on a new phone or after reinstalling. Garage Log backups work too.")
            OutlinedButton(
                onClick = { restoreLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Restore from a backup…") }

            // ---- Import / export ----
            SectionTitle("Import from Drivvo")
            SubText(
                "In Drivvo, use Export to CSV (a Pro feature) for each vehicle, then pick the file here. " +
                    "Fill-ups, services, expenses and odometer readings come across; photos don't."
            )
            OutlinedButton(
                onClick = { drivvoLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream", "*/*")) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Import a Drivvo CSV…") }

            SectionTitle("Export spreadsheets")
            SubText("Fuel, services, expenses, odometer and specs as CSV files (opens in Excel, LibreOffice, Sheets).")
            OutlinedButton(
                onClick = { csvLauncher.launch("glovebox-export-${LocalDate.now()}.zip") },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Export CSV files…") }

            if (busy) Text("Working…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)

            UpdatesSection()

            SectionTitle("About")
            SubText(
                "Glovebox ${BuildConfig.VERSION_NAME}. Your records stay on this phone. The internet is used only when " +
                    "you open the station map, look up a VIN or check for updates; everything else works offline."
            )
            SubText("Map data © OpenStreetMap contributors. VIN data from NHTSA's vPIC database.")
            Spacer(Modifier.height(32.dp))
        }
    }

    restoreUri?.let { uri ->
        ConfirmDialog(
            title = "Restore this backup?",
            text = "Everything currently in Glovebox will be replaced by what's in the backup. This can't be undone.",
            confirmLabel = "Restore",
            onConfirm = {
                restoreUri = null
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openInputStream(uri)?.use { Backup.restore(repo, it, context.cacheDir) }
                                ?: throw IllegalStateException("Couldn't open that file.")
                        }
                    }
                    busy = false
                    result.onSuccess { report("Restored $it.") }.onFailure { report("Restore failed: ${it.message}") }
                }
            },
            onDismiss = { restoreUri = null }
        )
    }

    drivvo?.let { parsed ->
        DrivvoImportDialog(
            parsed = parsed,
            vehicles = vehicles,
            onDone = { message ->
                drivvo = null
                report(message)
            },
            onDismiss = { drivvo = null }
        )
    }
}

@Composable
private fun DrivvoImportDialog(
    parsed: DrivvoImport.Parsed,
    vehicles: List<Vehicle>,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val repo = Graph.repo
    val options: List<Vehicle?> = vehicles + listOf<Vehicle?>(null)
    var target by remember { mutableStateOf(vehicles.firstOrNull()) }
    var newName by remember { mutableStateOf("") }
    var addReminders by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import from Drivvo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Found $parsed.")
                if (parsed.skippedRows > 0) SubText("${parsed.skippedRows} rows couldn't be read and will be skipped.")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                DropdownField(
                    label = "Into",
                    options = options,
                    selected = target,
                    optionLabel = { it?.name ?: "A new vehicle" },
                    onSelect = { target = it }
                )
                if (target == null) PlainField(newName, { newName = it }, "New vehicle name")
                CheckRow(addReminders, { addReminders = it }, "Set up the usual reminders", "Counted from the history you're importing.")
            }
        },
        confirmButton = {
            TextButton(onClick = click@{
                val chosen = target
                val vid = if (chosen != null) {
                    chosen.id
                } else {
                    if (newName.isBlank()) {
                        error = "Name the new vehicle."
                        return@click
                    }
                    repo.saveVehicle(Vehicle(name = newName.trim()))
                }
                val known = repo.allTypes().toMutableList()
                val (fuel, services, rest) = DrivvoImport.toRecords(parsed, vid) { kind, name ->
                    known.firstOrNull { it.kind == kind && it.name.equals(name.trim(), ignoreCase = true) }?.id
                        ?: repo.saveType(ItemType(kind = kind, name = name.trim())).also { id ->
                            known.add(ItemType(id = id, kind = kind, name = name.trim()))
                        }
                }
                val result = repo.importRecords(fuel, services, rest.first, rest.second)
                repo.refreshRemindersFromHistory(vid)
                if (addReminders) repo.addDefaultReminders(vid)
                onDone(
                    if (result.duplicates == 0) "Imported $parsed."
                    else if (result.added == 0) "Nothing new: everything in that file is already here."
                    else "Imported ${result.added} records. Skipped ${result.duplicates} already in Glovebox."
                )
            }) { Text("Import") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Takes long-term permission on the folder. Returns an error message, or null on success. */
private fun useBackupFolder(context: Context, uri: Uri): String? {
    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    val resolver = context.contentResolver
    try {
        resolver.takePersistableUriPermission(uri, flags)
    } catch (e: SecurityException) {
        return "That location doesn't allow automatic backups. Try another folder."
    }
    val settings = Graph.settings
    val old = settings.backupFolderUri
    if (old != null && old != uri.toString()) {
        try {
            resolver.releasePersistableUriPermission(Uri.parse(old), flags)
        } catch (e: Exception) {
            // Already gone; nothing to release.
        }
    }
    settings.backupFolderUri = uri.toString()
    return null
}

private fun folderDisplayName(context: Context, tree: Uri): String = try {
    val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Chosen folder"
} catch (e: Exception) {
    "Chosen folder (can't reach it right now)"
}
