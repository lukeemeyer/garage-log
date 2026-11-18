package app.garagelog.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import app.garagelog.GarageApp
import app.garagelog.Graph
import app.garagelog.data.DateFilter

/** Tabs on a vehicle, in order. */
object Tabs {
    const val FUEL = 0
    const val SERVICE = 1
    const val EXPENSES = 2
    const val DOCS = 3
    const val OVERVIEW = 4
    val TITLES = listOf("Fuel", "Service", "Expenses", "Docs", "Overview")
    private val NAMES = listOf("fuel", "service", "expenses", "docs", "overview")

    /** -1 (vehicle list) for unknown names. */
    fun indexOf(name: String): Int = NAMES.indexOf(name)
    fun nameOf(index: Int): String = NAMES.getOrNull(index) ?: "list"
}

/** The detail page behind each Overview tile. */
enum class StatKind { ODOMETER, MPG, COST_PER_MILE, SPENDING }

sealed interface Screen {
    data object Home : Screen
    data class VehicleDetail(val vehicleId: Long, val tab: Int = Tabs.FUEL, val filter: DateFilter = DateFilter()) : Screen
    data class StatDetail(val vehicleId: Long, val kind: StatKind, val filter: DateFilter = DateFilter()) : Screen
    data class EditVehicle(val vehicleId: Long?) : Screen
    data class EditFuel(val vehicleId: Long, val fuelId: Long?) : Screen
    data class EditService(val vehicleId: Long, val serviceId: Long?) : Screen
    data class EditExpense(val vehicleId: Long, val expenseId: Long?) : Screen
    data class EditReminder(val vehicleId: Long, val reminderId: Long?) : Screen
    data class EditSpecs(val vehicleId: Long) : Screen
    data class Reminders(val vehicleId: Long?) : Screen
    data class Search(val vehicleId: Long?) : Screen
    data object Types : Screen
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

    fun reset(screens: List<Screen>) {
        stack.clear()
        stack.addAll(screens)
    }
}

/** The vehicle the app opens to and shortcuts act on, if one can be chosen. */
fun defaultVehicleId(): Long? {
    val repo = Graph.repo
    val chosen = Graph.settings.defaultVehicleId
    if (chosen != 0L && repo.vehicle(chosen) != null) return chosen
    val all = repo.vehicles()
    return if (all.size == 1) all.first().id else null
}

/** Where the app starts, given settings and an optional shortcut action. */
fun startScreens(action: String?): List<Screen> {
    val vid = defaultVehicleId()
    val base = mutableListOf<Screen>(Screen.Home)
    if (vid != null) {
        val tab = when (action) {
            GarageApp.ACTION_ADD_FUEL -> Tabs.FUEL
            GarageApp.ACTION_ADD_SERVICE -> Tabs.SERVICE
            GarageApp.ACTION_ADD_EXPENSE -> Tabs.EXPENSES
            else -> Graph.settings.startTab
        }
        if (tab >= 0) base.add(Screen.VehicleDetail(vid, tab.coerceIn(0, Tabs.TITLES.lastIndex)))
        when (action) {
            GarageApp.ACTION_ADD_FUEL -> base.add(Screen.EditFuel(vid, null))
            GarageApp.ACTION_ADD_SERVICE -> base.add(Screen.EditService(vid, null))
            GarageApp.ACTION_ADD_EXPENSE -> base.add(Screen.EditExpense(vid, null))
        }
    }
    return base
}

@Composable
fun GarageLogApp(action: String?, actionKey: Int) {
    val stack = remember { mutableStateListOf<Screen>().apply { addAll(startScreens(action)) } }
    val nav = remember { Navigator(stack) }

    // A shortcut used while the app is already open.
    LaunchedEffect(actionKey) {
        if (actionKey > 0 && action != null) nav.reset(startScreens(action))
    }

    BackHandler(enabled = stack.size > 1) { nav.back() }

    when (val screen = stack.last()) {
        Screen.Home -> HomeScreen(nav)
        is Screen.VehicleDetail -> VehicleScreen(nav, screen)
        is Screen.StatDetail -> StatDetailScreen(nav, screen)
        is Screen.EditVehicle -> VehicleEditor(nav, screen.vehicleId)
        is Screen.EditFuel -> FuelEditor(nav, screen.vehicleId, screen.fuelId)
        is Screen.EditService -> ServiceEditor(nav, screen.vehicleId, screen.serviceId)
        is Screen.EditExpense -> ExpenseEditor(nav, screen.vehicleId, screen.expenseId)
        is Screen.EditReminder -> ReminderEditor(nav, screen.vehicleId, screen.reminderId)
        is Screen.EditSpecs -> SpecsEditor(nav, screen.vehicleId)
        is Screen.Reminders -> RemindersScreen(nav, screen.vehicleId)
        is Screen.Search -> SearchScreen(nav, screen.vehicleId)
        Screen.Types -> TypesScreen(nav)
        Screen.Settings -> SettingsScreen(nav)
    }
}
