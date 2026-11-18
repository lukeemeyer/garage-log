package app.garagelog

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.garagelog.data.Repository
import app.garagelog.net.Http
import app.garagelog.work.scheduleBackgroundWork
import org.osmdroid.config.Configuration
import java.io.File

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
        setUpShortcuts()
        setUpMap()
    }

    /** Long-press the app icon for these. */
    private fun setUpShortcuts() {
        val shortcuts = listOf(
            Triple(ACTION_ADD_FUEL, "Log fill-up", R.drawable.ic_shortcut_fuel),
            Triple(ACTION_ADD_SERVICE, "Log service", R.drawable.ic_shortcut_service),
            Triple(ACTION_ADD_EXPENSE, "Log expense", R.drawable.ic_shortcut_expense)
        ).map { (action, label, icon) ->
            ShortcutInfoCompat.Builder(this, action)
                .setShortLabel(label)
                .setIcon(IconCompat.createWithResource(this, icon))
                .setIntent(Intent(this, MainActivity::class.java).setAction(action))
                .build()
        }
        try {
            ShortcutManagerCompat.setDynamicShortcuts(this, shortcuts)
        } catch (e: Exception) {
            // Some launchers don't support shortcuts; the app works the same without them.
        }
    }

    /** Map tiles are cached in the app's own cache folder and requests identify the app. */
    private fun setUpMap() {
        val config = Configuration.getInstance()
        config.userAgentValue = Http.USER_AGENT
        config.osmdroidBasePath = File(cacheDir, "osmdroid")
        config.osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
    }

    companion object {
        const val REMINDER_CHANNEL = "reminders"
        const val ACTION_ADD_FUEL = "app.glovebox.ADD_FUEL"
        const val ACTION_ADD_SERVICE = "app.glovebox.ADD_SERVICE"
        const val ACTION_ADD_EXPENSE = "app.glovebox.ADD_EXPENSE"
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

    /** 0 = none. */
    var defaultVehicleId: Long
        get() = prefs.getLong("default_vehicle_id", 0L)
        set(value) = prefs.edit().putLong("default_vehicle_id", value).apply()

    /** -1 = vehicle list; otherwise the tab index to open the default vehicle on. */
    var startTab: Int
        get() = prefs.getInt("start_tab", -1)
        set(value) = prefs.edit().putInt("start_tab", value).apply()

    /** Whether new fill-ups try to recognise the station from GPS. */
    var detectStation: Boolean
        get() = prefs.getBoolean("detect_station", true)
        set(value) = prefs.edit().putBoolean("detect_station", value).apply()
}
