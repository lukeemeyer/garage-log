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
import app.garagelog.Graph
import app.garagelog.data.Backup
import app.garagelog.data.DocumentStore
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

    var busy by remember { mutableStateOf(false) }
    var folderUri by remember { mutableStateOf(settings.backupFolderUri) }
    var auto by remember { mutableStateOf(settings.autoBackup) }
    var interval by remember { mutableIntStateOf(settings.backupIntervalDays) }
    var lastAuto by remember { mutableLongStateOf(settings.lastAutoBackupMillis) }
    var lastError by remember { mutableStateOf(settings.lastAutoBackupError) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    val folderName = remember(folderUri) { folderUri?.let { folderDisplayName(context, Uri.parse(it)) } }

    fun report(message: String) {
        scope.launch { snackbar.showSnackbar(message) }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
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
                result.onSuccess { report("Backed up $it.") }
                    .onFailure { report("Backup failed: ${it.message}") }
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

    fun shareBackup() {
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.cacheDir, "share").apply {
                        deleteRecursively()
                        mkdirs()
                    }
                    val file = File(dir, "garagelog-backup-${LocalDate.now()}.zip")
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
                    clipData = ClipData.newRawUri("Garage Log backup", uri)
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
            SectionTitle("Your data")
            Text(
                "Everything in Garage Log is stored only on this phone. The app has no internet " +
                    "permission, so nothing leaves the phone unless you back it up or share it.",
                style = MaterialTheme.typography.bodyMedium
            )

            SectionTitle("Back up now")
            Text(
                "A backup is one .zip file holding all your records (as readable JSON) and documents.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = { saveAsLauncher.launch("garagelog-backup-${LocalDate.now()}.zip") },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save a backup to…") }
            OutlinedButton(
                onClick = { shareBackup() },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Share a backup (e.g. to Proton Drive)") }

            SectionTitle("Automatic backups")
            Text(
                "Pick a folder and Garage Log puts a fresh backup in it on a schedule, keeping the newest 10. " +
                    "If your cloud app shows up in the folder picker, choose it there; otherwise pick a " +
                    "phone folder that gets synced.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = { folderLauncher.launch(null) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (folderName == null) "Choose backup folder" else "Folder: $folderName") }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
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
                FilterChip(
                    selected = interval == 1,
                    onClick = {
                        interval = 1
                        settings.backupIntervalDays = 1
                    },
                    label = { Text("Daily") }
                )
                FilterChip(
                    selected = interval == 7,
                    onClick = {
                        interval = 7
                        settings.backupIntervalDays = 7
                    },
                    label = { Text("Weekly") }
                )
            }
            val lastText = if (lastAuto == 0L) {
                "never"
            } else {
                Instant.ofEpochMilli(lastAuto).atZone(ZoneId.systemDefault()).format(stampFmt)
            }
            Text("Last automatic backup: $lastText", style = MaterialTheme.typography.bodySmall)
            lastError?.let {
                Text(
                    "Last attempt failed: $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            TextButton(
                onClick = {
                    busy = true
                    scope.launch {
                        val err = withContext(Dispatchers.IO) {
                            AutoBackup.run(context.applicationContext, force = true)
                        }
                        busy = false
                        lastAuto = settings.lastAutoBackupMillis
                        lastError = settings.lastAutoBackupError
                        report(err ?: "Backup saved to the folder.")
                    }
                },
                enabled = !busy && folderUri != null
            ) { Text("Back up to the folder now") }

            SectionTitle("Restore")
            Text(
                "Replace everything in the app with a backup file — on a new phone or after reinstalling.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = {
                    restoreLauncher.launch(
                        arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")
                    )
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Restore from a backup…") }

            if (busy) {
                Text("Working…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }

            SectionTitle("About")
            Text(
                "Garage Log 1.0 — your own fuel and service log.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(32.dp))
        }
    }

    restoreUri?.let { uri ->
        ConfirmDialog(
            title = "Restore this backup?",
            text = "Everything currently in Garage Log will be replaced by what's in the backup. " +
                "This can't be undone.",
            confirmLabel = "Restore",
            onConfirm = {
                restoreUri = null
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openInputStream(uri)?.use {
                                Backup.restore(repo, it, context.cacheDir)
                            } ?: throw IllegalStateException("Couldn't open that file.")
                        }
                    }
                    busy = false
                    result.onSuccess { report("Restored $it.") }
                        .onFailure { report("Restore failed: ${it.message}") }
                }
            },
            onDismiss = { restoreUri = null }
        )
    }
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
    context.contentResolver.query(
        doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
    )?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Chosen folder"
} catch (e: Exception) {
    "Chosen folder (can't reach it right now)"
}
