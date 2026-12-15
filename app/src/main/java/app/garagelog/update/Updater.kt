package app.garagelog.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.IntentCompat
import app.garagelog.BuildConfig
import app.garagelog.GarageApp
import app.garagelog.Graph
import app.garagelog.MainActivity
import app.garagelog.R
import app.garagelog.net.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Settings → Check for updates. Asks GitHub for builds newer than this one and
 * installs one over the app. Every build is signed with the same key, so records
 * and settings stay. Only runs when asked; nothing else depends on it.
 */
object Updater {
    private const val RELEASES = "https://api.github.com/repos/lukeemeyer/garage-log/releases?per_page=30"

    /** A published build with its .apk. [assetUrl] is GitHub's API address for the file. */
    data class Release(val build: Int, val version: String, val assetUrl: String, val size: Long)

    sealed interface Stage {
        data object Idle : Stage
        data object Checking : Stage
        data object UpToDate : Stage
        data class Available(val release: Release, val changes: List<String>) : Stage
        /** [progress] is 0..1, or null while the size isn't known. */
        data class Downloading(val release: Release, val progress: Float?) : Stage
        data class Installing(val release: Release) : Stage
        /** [retry] is set when the install (not the check) failed, so it can be tried again. */
        data class Failed(val message: String, val retry: Release?) : Stage
    }

    /** Lives outside the Settings screen so a download keeps going if you leave it. */
    val stage = mutableStateOf<Stage>(Stage.Idle)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class UpdateError(message: String) : Exception(message)

    private val busy: Boolean
        get() = stage.value.let { it is Stage.Checking || it is Stage.Downloading || it is Stage.Installing }

    fun check() {
        if (busy) return
        stage.value = Stage.Checking
        scope.launch {
            stage.value = try {
                val newer = newerReleases(Graph.settings.githubToken)
                if (newer.isEmpty()) Stage.UpToDate
                else Stage.Available(newer.first().first, newer.flatMap { it.second }.distinct())
            } catch (e: UpdateError) {
                Stage.Failed(e.message ?: "Couldn't check for updates.", null)
            } catch (e: IOException) {
                Stage.Failed("Couldn't reach GitHub. Check your internet connection and try again.", null)
            } catch (e: Exception) {
                Stage.Failed("Couldn't check for updates: ${e.message}", null)
            }
        }
    }

    /** Only call once the phone allows Glovebox to install apps (canRequestPackageInstalls). */
    fun install(context: Context, release: Release) {
        if (busy) return
        val app = context.applicationContext
        stage.value = Stage.Downloading(release, null)
        scope.launch {
            try {
                downloadAndCommit(app, release)
            } catch (e: UpdateError) {
                stage.value = Stage.Failed(e.message ?: "Couldn't download the update.", release)
            } catch (e: IOException) {
                stage.value = Stage.Failed("The download stopped. Check your internet connection and try again.", release)
            } catch (e: Exception) {
                stage.value = Stage.Failed("Couldn't install the update: ${e.message}", release)
            }
        }
    }

    /** Newer builds than this one, newest first, each with its "- " lines from the release notes. */
    private fun newerReleases(token: String): List<Pair<Release, List<String>>> {
        val conn = open(RELEASES, token, "application/vnd.github+json", follow = true)
        try {
            val code = conn.responseCode
            if (code != 200) throw UpdateError(explain(code, conn, token))
            val list = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            val out = mutableListOf<Pair<Release, List<String>>>()
            for (i in 0 until list.length()) {
                val r = list.getJSONObject(i)
                if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue
                val build = r.optString("tag_name").removePrefix("build-").toIntOrNull() ?: continue
                if (build <= BuildConfig.VERSION_CODE) continue
                val assets = r.optJSONArray("assets") ?: continue
                var apk: JSONObject? = null
                for (j in 0 until assets.length()) {
                    val a = assets.getJSONObject(j)
                    if (a.optString("name").endsWith(".apk")) {
                        apk = a
                        break
                    }
                }
                if (apk == null) continue
                val notes = if (r.isNull("body")) "" else r.optString("body")
                val changes = notes.lines().map { it.trim() }.filter { it.startsWith("- ") }.map { it.removePrefix("- ").trim() }
                out += Release(build, "2.0.$build", apk.getString("url"), apk.optLong("size", -1L)) to changes
            }
            return out.sortedByDescending { it.first.build }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadAndCommit(context: Context, release: Release) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (release.size > 0) setSize(release.size)
            // Android 12+: an app updating itself can skip the "Do you want to update?" prompt.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        var committed = false
        try {
            download(release) { input, length ->
                val total = if (length > 0) length else release.size
                session.openWrite("glovebox.apk", 0, if (length > 0) length else -1L).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt().coerceAtMost(100)
                            if (pct != shown) {
                                shown = pct
                                stage.value = Stage.Downloading(release, pct / 100f)
                            }
                        }
                    }
                    session.fsync(out)
                }
            }
            Graph.settings.pendingUpdateBuild = release.build
            // Set before committing: Android's answer can arrive before commit() returns.
            stage.value = Stage.Installing(release)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val callback = PendingIntent.getBroadcast(
                context, sessionId, Intent(context, InstallResultReceiver::class.java), flags
            )
            session.commit(callback.intentSender)
            committed = true
        } finally {
            if (committed) session.close() else session.abandon()
        }
    }

    private fun download(release: Release, write: (InputStream, Long) -> Unit) {
        val token = Graph.settings.githubToken
        var conn = open(release.assetUrl, token, "application/octet-stream", follow = false)
        try {
            var code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location") ?: throw UpdateError("GitHub didn't give a download link.")
                conn.disconnect()
                // The file itself comes from GitHub's download servers; the token isn't sent there.
                conn = open(location, null, "application/octet-stream", follow = true)
                code = conn.responseCode
            }
            if (code !in 200..299) throw UpdateError(explain(code, conn, token))
            conn.inputStream.use { write(it, conn.contentLengthLong) }
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String, token: String?, accept: String, follow: Boolean): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = follow
            setRequestProperty("User-Agent", Http.USER_AGENT)
            setRequestProperty("Accept", accept)
            if (url.startsWith("https://api.github.com/")) {
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer ${token.trim()}")
            }
        }

    private fun explain(code: Int, conn: HttpURLConnection, token: String): String = when {
        code == 401 -> "GitHub didn't accept the access token; it may have expired. Make a new one and paste it below."
        (code == 403 || code == 429) && conn.getHeaderField("X-RateLimit-Remaining") == "0" ->
            "GitHub is limiting checks right now. Try again in an hour" +
                (if (token.isBlank()) ", or add an access token below." else ".")
        code == 403 -> "The access token isn't allowed to read releases. Give it read-only Contents access to garage-log."
        code == 404 && token.isBlank() ->
            "Glovebox's GitHub repository is private, so checking needs an access token. Add one below."
        code == 404 -> "The access token can't see the garage-log repository. Check which repositories it has access to."
        else -> "GitHub answered with error $code. Try again later."
    }

    fun failureText(status: Int, detail: String?): String {
        val text = when (status) {
            PackageInstaller.STATUS_FAILURE_ABORTED -> return "Update cancelled."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "Android blocked the install."
            PackageInstaller.STATUS_FAILURE_CONFLICT ->
                "Android couldn't install it over the app on this phone (it may be signed with a different key)."
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "This build doesn't work on this phone."
            PackageInstaller.STATUS_FAILURE_INVALID -> "The downloaded file wasn't a valid app. Try again."
            PackageInstaller.STATUS_FAILURE_STORAGE -> "There isn't enough free space on the phone."
            else -> "The install didn't finish."
        }
        return if (detail.isNullOrBlank()) text else "$text ($detail)"
    }
}

/** Android reports how an install session went here. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val release = (Updater.stage.value as? Updater.Stage.Installing)?.release
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android wants a tap to confirm (first update, older Android, or Play Protect).
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                try {
                    context.startActivity(confirm!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    Graph.settings.pendingUpdateBuild = 0
                    Updater.stage.value = Updater.Stage.Failed(
                        "Android needs you to confirm the install but couldn't show the prompt. Try again with Glovebox open.",
                        release
                    )
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.stage.value = Updater.Stage.Idle
            else -> {
                Graph.settings.pendingUpdateBuild = 0
                Updater.stage.value = Updater.Stage.Failed(
                    Updater.failureText(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)),
                    release
                )
            }
        }
    }
}

/**
 * Runs in the new version right after the app has been replaced. If the update was
 * started from Settings, post a notice, since updating closes the app.
 */
class UpdatedReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val settings = Graph.settings
        if (settings.pendingUpdateBuild == 0) return
        settings.pendingUpdateBuild = 0
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, GarageApp.UPDATE_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Glovebox updated")
            .setContentText("Now on ${BuildConfig.VERSION_NAME}. Tap to open.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(UPDATED_NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Notifications are off; the update still went in.
        }
    }

    private companion object {
        const val UPDATED_NOTIFICATION_ID = 0x0D0E
    }
}
