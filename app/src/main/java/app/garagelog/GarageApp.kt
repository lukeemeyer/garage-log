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
import app.garagelog.ui.Tabs
import androidx.compose.runtime.mutableStateOf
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
        val updates = NotificationChannel(
            UPDATE_CHANNEL,
            "App updates",
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Says when an update you started from Settings has finished" }
        getSystemService(NotificationManager::class.java)?.createNotificationChannels(listOf(channel, updates))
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
        const val UPDATE_CHANNEL = "updates"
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

    /** -1 = vehicle list; otherwise the tab to open the default vehicle on (see Tabs). */
    var startTab: Int
        get() {
            val name = prefs.getString("start_tab_name", null)
            if (name != null) return Tabs.indexOf(name)
            // Version 2.0 stored a position in the old tab order (Overview first).
            val old = prefs.getInt("start_tab", -1)
            val oldNames = listOf("overview", "fuel", "service", "expenses", "docs")
            return if (old in oldNames.indices) Tabs.indexOf(oldNames[old]) else -1
        }
        set(value) = prefs.edit().putString("start_tab_name", Tabs.nameOf(value)).apply()

    /** Dark theme regardless of the phone's setting (the default). */
    val alwaysDarkState = mutableStateOf(prefs.getBoolean("always_dark", true))
    var alwaysDark: Boolean
        get() = alwaysDarkState.value
        set(value) {
            alwaysDarkState.value = value
            prefs.edit().putBoolean("always_dark", value).apply()
        }

    /** Ask for fingerprint, face or screen lock to open the app. Off unless turned on. */
    var appLock: Boolean
        get() = prefs.getBoolean("app_lock", false)
        set(value) = prefs.edit().putBoolean("app_lock", value).apply()

    /** Whether new fill-ups try to recognise the station from GPS. */
    var detectStation: Boolean
        get() = prefs.getBoolean("detect_station", true)
        set(value) = prefs.edit().putBoolean("detect_station", value).apply()

    /**
     * Read-only GitHub token for Check for updates (the repository is private).
     * Stays on this phone: app backups don't include settings and Android backup is off.
     */
    var githubToken: String
        get() = prefs.getString("github_token", "") ?: ""
        set(value) = prefs.edit().putString("github_token", value).apply()

    /**
     * Build being installed from Settings, so the new version knows to say it's done; 0 = none.
     * Written with commit(): the app is closed moments later by the install.
     */
    var pendingUpdateBuild: Int
        get() = prefs.getInt("pending_update_build", 0)
        set(value) {
            prefs.edit().putInt("pending_update_build", value).commit()
        }
}
