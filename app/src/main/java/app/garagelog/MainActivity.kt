package app.garagelog

import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import app.garagelog.ui.GarageLogApp
import app.garagelog.ui.GarageTheme
import app.garagelog.ui.LockScreen

class MainActivity : ComponentActivity() {
    private val action = mutableStateOf<String?>(null)
    private val actionKey = mutableIntStateOf(0)

    /** True while the optional app lock is covering the screen. */
    private val locked = mutableStateOf(false)
    private var stoppedAt = 0L
    private var authenticating = false
    private var pendingResult: ((Boolean) -> Unit)? = null
    private lateinit var confirmCredential: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        confirmCredential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            finishAuth(r.resultCode == RESULT_OK)
        }
        action.value = if (savedInstanceState == null) intent?.action?.takeIf { it.startsWith("app.glovebox.") } else null
        locked.value = Graph.settings.appLock && canLock()
        applyRecentsPrivacy()
        setContent {
            GarageTheme {
                Box {
                    GarageLogApp(action.value, actionKey.intValue)
                    if (locked.value) {
                        LockScreen(onUnlock = { unlock() }, onLeave = { moveTaskToBack(true) })
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !authenticating) stoppedAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        val away = stoppedAt != 0L && SystemClock.elapsedRealtime() - stoppedAt > LOCK_AFTER_MS
        if (away && Graph.settings.appLock && canLock() && !authenticating) locked.value = true
        applyRecentsPrivacy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val a = intent.action?.takeIf { it.startsWith("app.glovebox.") } ?: return
        action.value = a
        actionKey.intValue = actionKey.intValue + 1
    }

    /** Whether the phone has a screen lock that the app lock can use. */
    fun canLock(): Boolean = getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    private fun unlock() {
        authenticate("Unlock Glovebox") { ok -> if (ok) locked.value = false }
    }

    /** Fingerprint, face or the phone's screen PIN/pattern/password. */
    fun authenticate(title: String, onResult: (Boolean) -> Unit) {
        if (authenticating) return
        authenticating = true
        pendingResult = onResult
        try {
            when {
                Build.VERSION.SDK_INT >= 30 -> BiometricPrompt.Builder(this)
                    .setTitle(title)
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    .build()
                    .authenticate(CancellationSignal(), mainExecutor, callback)
                Build.VERSION.SDK_INT >= 28 -> @Suppress("DEPRECATION") BiometricPrompt.Builder(this)
                    .setTitle(title)
                    .setDeviceCredentialAllowed(true)
                    .build()
                    .authenticate(CancellationSignal(), mainExecutor, callback)
                else -> {
                    @Suppress("DEPRECATION")
                    val intent = getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(title, null)
                    if (intent == null) finishAuth(true) else confirmCredential.launch(intent)
                }
            }
        } catch (e: Exception) {
            finishAuth(false)
        }
    }

    private val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = finishAuth(true)
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = finishAuth(false)
    }

    private fun finishAuth(ok: Boolean) {
        authenticating = false
        stoppedAt = 0L
        val r = pendingResult
        pendingResult = null
        r?.invoke(ok)
    }

    /** With the lock on, the recent-apps preview doesn't show your records. */
    fun applyRecentsPrivacy() {
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!Graph.settings.appLock)
    }

    companion object {
        /** Coming back within this long (say, from the file picker) doesn't lock again. */
        const val LOCK_AFTER_MS = 60_000L
    }
}
