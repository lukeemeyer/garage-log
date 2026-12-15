package app.garagelog.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.garagelog.BuildConfig
import app.garagelog.Graph
import app.garagelog.update.Updater

/** Settings → Updates: check GitHub for a newer build and install it over this one. */
@Composable
fun UpdatesSection() {
    val context = LocalContext.current
    val settings = Graph.settings
    val stage by Updater.stage
    var token by remember { mutableStateOf(settings.githubToken) }
    var showTokenHelp by remember { mutableStateOf(settings.githubToken.isBlank()) }
    var askPermission by remember { mutableStateOf<Updater.Release?>(null) }
    var waitingFor by remember { mutableStateOf<Updater.Release?>(null) }

    // Back from Android's "Install unknown apps" screen: carry on if it was allowed.
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val release = waitingFor ?: return@rememberLauncherForActivityResult
        waitingFor = null
        if (canInstall(context)) {
            Updater.install(context, release)
        } else {
            Updater.stage.value = Updater.Stage.Failed(
                "Glovebox isn't allowed to install updates yet. Turn on \"Allow from this source\" for it, then try again.",
                release
            )
        }
    }

    fun startInstall(release: Updater.Release) {
        if (canInstall(context)) Updater.install(context, release) else askPermission = release
    }

    SectionTitle("Updates")
    SubText("This is version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}).")
    if (BuildConfig.DEBUG) {
        SubText("This is a test build; it can't update itself. Use the release app for updates.")
        return
    }

    when (val s = stage) {
        is Updater.Stage.Available -> {
            Text("Version ${s.release.version} is ready.", style = MaterialTheme.typography.bodyLarge)
            if (s.changes.isNotEmpty()) {
                SubText("What's new:")
                s.changes.take(15).forEach { SubText("•  $it") }
            }
            Button(onClick = { startInstall(s.release) }, modifier = Modifier.fillMaxWidth()) {
                Text("Download and install")
            }
            SubText("Installs over this version; your records and settings stay.")
        }

        is Updater.Stage.Downloading -> {
            val progress = s.progress
            Text(
                if (progress == null) "Downloading ${s.release.version}…"
                else "Downloading ${s.release.version}… ${(progress * 100).toInt()}%",
                style = MaterialTheme.typography.bodyLarge
            )
            if (progress == null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
        }

        is Updater.Stage.Installing -> {
            Text("Installing ${s.release.version}…", style = MaterialTheme.typography.bodyLarge)
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            SubText(
                "Android may ask you to confirm. Glovebox then closes for a moment while the new version goes in; " +
                    "you'll get a notification when it's done, and can open it again."
            )
        }

        else -> {
            when (s) {
                is Updater.Stage.UpToDate -> SubText("You're on the newest version.")
                is Updater.Stage.Failed -> Text(
                    s.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                else -> {}
            }
            val checking = s is Updater.Stage.Checking
            Button(onClick = { Updater.check() }, enabled = !checking, modifier = Modifier.fillMaxWidth()) {
                Text(if (checking) "Checking…" else "Check for updates")
            }
            val retry = (s as? Updater.Stage.Failed)?.retry
            if (retry != null) {
                OutlinedButton(onClick = { startInstall(retry) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Try installing ${retry.version} again")
                }
            }
        }
    }

    OutlinedTextField(
        value = token,
        onValueChange = {
            token = it.trim()
            settings.githubToken = token
        },
        label = { Text("GitHub access token") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth()
    )
    SubText(
        if (token.isBlank()) "Needed because Glovebox's code is in a private GitHub repository."
        else "Kept on this phone only; it isn't in backups."
    )
    TextButton(onClick = { showTokenHelp = !showTokenHelp }) {
        Text(if (showTokenHelp) "Hide how to get a token" else "How to get a token")
    }
    if (showTokenHelp) {
        SubText(
            "On github.com: your picture → Settings → Developer settings → Personal access tokens → " +
                "Fine-grained tokens → Generate new token."
        )
        SubText(
            "Repository access: only select repositories → garage-log. Permissions: Contents, read-only. " +
                "Pick a long expiration; when it runs out, the check will say so."
        )
        SubText("Copy the token and paste it above.")
    }

    askPermission?.let { release ->
        ConfirmDialog(
            title = "Let Glovebox install updates?",
            text = "Android asks once before an app can install updates of itself. On the next screen, " +
                "turn on \"Allow from this source\", then come back here.",
            confirmLabel = "Open setting",
            onConfirm = {
                askPermission = null
                waitingFor = release
                try {
                    permissionLauncher.launch(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    )
                } catch (e: Exception) {
                    waitingFor = null
                    Updater.stage.value = Updater.Stage.Failed(
                        "Couldn't open the setting. In Android Settings → Apps → Glovebox, allow \"Install unknown apps\", then try again.",
                        release
                    )
                }
            },
            onDismiss = { askPermission = null }
        )
    }
}

private fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()
