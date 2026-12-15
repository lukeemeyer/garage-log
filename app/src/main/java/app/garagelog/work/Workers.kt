package app.garagelog.work

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import app.garagelog.GarageApp
import app.garagelog.Graph
import app.garagelog.MainActivity
import app.garagelog.R
import app.garagelog.data.AlertFrequency
import app.garagelog.data.Backup
import app.garagelog.data.DueState
import app.garagelog.data.reminderState
import app.garagelog.data.shouldAlert
import app.garagelog.data.today
import app.garagelog.ui.Fmt
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

fun scheduleBackgroundWork(context: Context) {
    val wm = WorkManager.getInstance(context)
    wm.enqueueUniquePeriodicWork(
        "reminder-check",
        ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<ReminderWorker>(12, TimeUnit.HOURS).build()
    )
    wm.enqueueUniquePeriodicWork(
        "auto-backup",
        ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<BackupWorker>(12, TimeUnit.HOURS).build()
    )
}

/**
 * Notifies about overdue reminders, each as often as its alert setting says (every day,
 * week or month, once, or never). Runs about every 12 hours.
 */
class ReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return Result.success()
        }
        val repo = Graph.repo
        val now = today()
        val openApp = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val manager = NotificationManagerCompat.from(ctx)
        // "r<id>" -> "<day last notified>|<due point it was for>", kept only while overdue,
        // so a reminder that's been reset starts fresh the next time it comes due.
        val log = ctx.getSharedPreferences("reminder_alerts", Context.MODE_PRIVATE)
        val stillOverdue = mutableSetOf<String>()
        for (vehicle in repo.vehicles()) {
            val odo = repo.currentOdometer(vehicle.id)
            for (r in repo.reminders(vehicle.id)) {
                if (reminderState(r, now, odo) != DueState.OVERDUE) continue
                val key = "r${r.id}"
                stillOverdue += key
                val duePoint = "${r.dueDate}/${r.dueOdometer}"
                val logged = log.getString(key, null)?.split('|')
                val lastDay = logged?.takeIf { it.size == 2 && it[1] == duePoint }?.get(0)?.toLongOrNull()
                if (r.alert == AlertFrequency.NEVER) {
                    manager.cancel(r.id.toInt())
                    continue
                }
                if (!shouldAlert(r.alert, now, lastDay)) continue
                val due = buildList {
                    r.dueDate?.let { add(Fmt.date(it)) }
                    r.dueOdometer?.let { add(Fmt.miles(it)) }
                }.joinToString(" or ")
                val notification = NotificationCompat.Builder(ctx, GarageApp.REMINDER_CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("${vehicle.name}: ${r.title}")
                    .setContentText(if (due.isBlank()) "Due now" else "Due $due")
                    .setContentIntent(openApp)
                    .setAutoCancel(true)
                    .build()
                try {
                    manager.notify(r.id.toInt(), notification)
                } catch (e: SecurityException) {
                    return Result.success()
                }
                log.edit().putString(key, "$now|$duePoint").apply()
            }
        }
        // Reminders no longer overdue (done, reset or deleted): forget them and clear their alert.
        val edit = log.edit()
        for (key in log.all.keys) {
            if (key in stillOverdue) continue
            edit.remove(key)
            key.removePrefix("r").toLongOrNull()?.let { manager.cancel(it.toInt()) }
        }
        edit.apply()
        return Result.success()
    }
}

class BackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        AutoBackup.run(applicationContext, force = false)
        return Result.success()
    }
}

object AutoBackup {
    private const val PREFIX = "glovebox-auto-"
    private const val OLD_PREFIX = "garagelog-auto-"
    private const val KEEP = 10
    private val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

    /**
     * Writes a backup into the chosen folder if one is due (or [force] is set).
     * Returns null on success / nothing to do, or an error message.
     */
    fun run(context: Context, force: Boolean): String? {
        val settings = Graph.settings
        val folder = settings.backupFolderUri ?: return if (force) "Choose a backup folder first." else null
        if (!force) {
            if (!settings.autoBackup) return null
            val intervalMs = TimeUnit.DAYS.toMillis(settings.backupIntervalDays.toLong())
            val slackMs = TimeUnit.HOURS.toMillis(2)
            if (System.currentTimeMillis() - settings.lastAutoBackupMillis < intervalMs - slackMs) return null
        }
        return try {
            val resolver = context.contentResolver
            val tree = Uri.parse(folder)
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val name = PREFIX + LocalDateTime.now().format(stamp) + ".zip"
            val doc = DocumentsContract.createDocument(resolver, parent, "application/zip", name)
                ?: throw IllegalStateException("The backup folder refused a new file.")
            val out = resolver.openOutputStream(doc)
                ?: throw IllegalStateException("Couldn't write to the backup folder.")
            out.use { Backup.write(Graph.repo, it) }
            prune(context, tree)
            settings.lastAutoBackupMillis = System.currentTimeMillis()
            settings.lastAutoBackupError = null
            null
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            settings.lastAutoBackupError = msg
            msg
        }
    }

    /** Keeps the newest [KEEP] automatic backups and deletes older ones. */
    private fun prune(context: Context, tree: Uri) {
        val resolver = context.contentResolver
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val ours = mutableListOf<Pair<String, String>>()
        resolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                if ((name.startsWith(PREFIX) || name.startsWith(OLD_PREFIX)) && name.endsWith(".zip")) {
                    ours.add(id to name.removePrefix(OLD_PREFIX).removePrefix(PREFIX))
                }
            }
        }
        ours.sortBy { it.second }
        ours.dropLast(KEEP).forEach { (id, _) ->
            try {
                DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id))
            } catch (e: Exception) {
                // Not fatal; old backups just stay.
            }
        }
    }
}
