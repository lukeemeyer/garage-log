package app.garagelog

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import app.garagelog.data.Repository
import app.garagelog.work.scheduleBackgroundWork

class GarageApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
        val channel = NotificationChannel(
            REMINDER_CHANNEL,
            "Service reminders",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "Alerts when a service reminder comes due" }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        scheduleBackgroundWork(this)
    }

    companion object {
        const val REMINDER_CHANNEL = "reminders"
    }
}

/** Simple app-wide singletons. */
object Graph {
    lateinit var repo: Repository
        private set
    lateinit var settings: Settings
        private set

    fun init(context: Context) {
        val app = context.applicationContext
        repo = Repository(app)
        settings = Settings(app)
    }
}

class Settings(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Folder (Storage Access Framework tree URI) that automatic backups go to. */
    var backupFolderUri: String?
        get() = prefs.getString("backup_folder_uri", null)
        set(value) = prefs.edit().putString("backup_folder_uri", value).apply()

    var autoBackup: Boolean
        get() = prefs.getBoolean("auto_backup", false)
        set(value) = prefs.edit().putBoolean("auto_backup", value).apply()

    /** 1 = daily, 7 = weekly. */
    var backupIntervalDays: Int
        get() = prefs.getInt("backup_interval_days", 7)
        set(value) = prefs.edit().putInt("backup_interval_days", value).apply()

    var lastAutoBackupMillis: Long
        get() = prefs.getLong("last_auto_backup", 0L)
        set(value) = prefs.edit().putLong("last_auto_backup", value).apply()

    var lastAutoBackupError: String?
        get() = prefs.getString("last_auto_backup_error", null)
        set(value) = prefs.edit().putString("last_auto_backup_error", value).apply()
}
