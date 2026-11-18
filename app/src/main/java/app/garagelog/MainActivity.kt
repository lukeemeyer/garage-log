package app.garagelog

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import app.garagelog.ui.GarageLogApp
import app.garagelog.ui.GarageTheme

class MainActivity : ComponentActivity() {
    private val action = mutableStateOf<String?>(null)
    private val actionKey = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        action.value = if (savedInstanceState == null) intent?.action?.takeIf { it.startsWith("app.glovebox.") } else null
        setContent {
            GarageTheme {
                GarageLogApp(action.value, actionKey.intValue)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val a = intent.action?.takeIf { it.startsWith("app.glovebox.") } ?: return
        action.value = a
        actionKey.intValue = actionKey.intValue + 1
    }
}
