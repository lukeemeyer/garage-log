package app.garagelog.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember

sealed interface Screen {
    data object Home : Screen
    data class VehicleDetail(val vehicleId: Long, val tab: Int = 0) : Screen
    data class EditVehicle(val vehicleId: Long?) : Screen
    data class EditFuel(val vehicleId: Long, val fuelId: Long?) : Screen
    data class EditService(val vehicleId: Long, val serviceId: Long?) : Screen
    data class EditReminder(val vehicleId: Long, val reminderId: Long?) : Screen
    data object Settings : Screen
}

/** Minimal back stack: the last screen in the list is the one showing. */
class Navigator(private val stack: MutableList<Screen>) {
    val current: Screen get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    fun go(screen: Screen) {
        stack.add(screen)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** Swap the top screen without adding history (used for tab changes). */
    fun replaceTop(screen: Screen) {
        stack[stack.lastIndex] = screen
    }

    /** Go back past every screen for a deleted vehicle. */
    fun backToHome() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
}

@Composable
fun GarageLogApp() {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    val nav = remember { Navigator(stack) }

    BackHandler(enabled = stack.size > 1) { nav.back() }

    when (val screen = stack.last()) {
        Screen.Home -> HomeScreen(nav)
        is Screen.VehicleDetail -> VehicleScreen(nav, screen)
        is Screen.EditVehicle -> VehicleEditor(nav, screen.vehicleId)
        is Screen.EditFuel -> FuelEditor(nav, screen.vehicleId, screen.fuelId)
        is Screen.EditService -> ServiceEditor(nav, screen.vehicleId, screen.serviceId)
        is Screen.EditReminder -> ReminderEditor(nav, screen.vehicleId, screen.reminderId)
        Screen.Settings -> SettingsScreen(nav)
    }
}
