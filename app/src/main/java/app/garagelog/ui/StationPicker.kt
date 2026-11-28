@file:OptIn(ExperimentalMaterial3Api::class)

package app.garagelog.ui

import androidx.activity.compose.BackHandler
import android.location.Location
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import app.garagelog.Graph
import app.garagelog.R
import app.garagelog.data.PlaceKind
import app.garagelog.data.Shops
import app.garagelog.data.Station
import app.garagelog.data.distanceTo
import app.garagelog.net.Locator
import app.garagelog.net.StationSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import java.util.Locale

private fun distanceText(meters: Double): String =
    if (meters < 160) "${meters.toInt()} m" else String.format(Locale.US, "%.1f mi", meters / 1609.344)

/** The words the picker uses for gas stations or for service shops. */
private class PickerWords(
    val title: String,
    val yours: String,
    val mapTitle: String,
    val one: String,
    val many: String,
    val forgetText: String,
    val nameHint: String
)

private fun wordsFor(kind: PlaceKind) = when (kind) {
    PlaceKind.FUEL -> PickerWords(
        title = "Pick a station",
        yours = "Your stations",
        mapTitle = "Nearby stations",
        one = "station",
        many = "gas stations",
        forgetText = "Past fill-ups keep the station name; it just won't be suggested any more.",
        nameHint = "Or search by name, e.g. Costco"
    )
    PlaceKind.SHOP -> PickerWords(
        title = "Pick a shop",
        yours = "Your shops",
        mapTitle = "Nearby shops",
        one = "shop",
        many = "repair shops, dealers and tire shops",
        forgetText = "Past services keep the shop name; it just won't be suggested any more.",
        nameHint = "Or search by name, e.g. Discount Tire"
    )
}

/**
 * Choose a gas station or, with [PlaceKind.SHOP], the shop that did a service: one you've
 * saved before (works offline), or pick one on the map (needs internet for the map and
 * the list of places). Fills the screen; show it in place of the editor, not on top of it.
 * [onDiy], when given, adds a "Did it myself" choice at the top.
 */
@Composable
fun StationPickerDialog(
    here: Location?,
    onPick: (Station) -> Unit,
    onLocation: (Location) -> Unit,
    onDismiss: () -> Unit,
    kind: PlaceKind = PlaceKind.FUEL,
    onDiy: (() -> Unit)? = null
) {
    val repo = Graph.repo
    val context = LocalContext.current
    val rev = repo.revision.intValue
    val words = remember(kind) { wordsFor(kind) }
    var location by remember { mutableStateOf(here) }
    var hasPermission by remember { mutableStateOf(Locator.hasPermission(context)) }
    // Straight to the map when there's nothing saved to choose from.
    var showMap by remember { mutableStateOf(onDiy == null && repo.stations(kind).isEmpty()) }
    var toDelete by remember { mutableStateOf<Station?>(null) }
    val askLocation = rememberLocationPermission { hasPermission = it }

    LaunchedEffect(hasPermission) {
        if (location == null && hasPermission) {
            Locator.current(context, 8_000)?.let {
                location = it
                onLocation(it)
            }
        }
    }

    val saved = remember(rev, location) {
        val loc = location
        val all = repo.stations(kind)
        if (loc == null) all.map { it to null } else {
            all.map { it to distanceTo(it, loc.latitude, loc.longitude) }
                .sortedBy { it.second ?: Double.MAX_VALUE }
        }
    }

    // Drawn in the app's own window rather than a pop-up one, so it fits between the
    // status bar and the navigation bar like every other screen.
    val hasList = saved.isNotEmpty() || onDiy != null
    BackHandler { if (showMap && hasList) showMap = false else onDismiss() }
    Box(Modifier.fillMaxSize()) {
        if (showMap) {
            MapPicker(
                kind = kind,
                words = words,
                location = location,
                hasPermission = hasPermission,
                askLocation = askLocation,
                onBack = { if (hasList) showMap = false else onDismiss() },
                onPick = onPick
            )
        } else {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(words.title) },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                        }
                    )
                }
            ) { padding ->
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Button(onClick = { showMap = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Find it on the map")
                        }
                        SubText("The map needs an internet connection. ${words.yours} below work offline.")
                    }
                    if (!hasPermission) {
                        item { TextButton(onClick = askLocation) { Text("Use my location to sort by distance") } }
                    }
                    if (onDiy != null) {
                        item {
                            Card(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onDiy() }
                            ) {
                                Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                                    Text(Shops.DIY, style = MaterialTheme.typography.titleMedium)
                                    SubText("No shop; you did the work")
                                }
                            }
                        }
                    }
                    item { SectionTitle(words.yours) }
                    if (saved.isEmpty()) {
                        item { SubText("None saved yet. Find one on the map, or type the name and it'll be saved here.") }
                    }
                    items(saved, key = { it.first.id }) { (s, dist) ->
                        Card(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(s) }
                        ) {
                            Row(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(s.name, style = MaterialTheme.typography.titleMedium)
                                    val sub = listOfNotNull(
                                        dist?.let { distanceText(it) },
                                        s.address.ifBlank { null },
                                        s.brand.takeIf { it.isNotBlank() && !it.equals(s.name, ignoreCase = true) }
                                    ).joinToString(" · ")
                                    if (sub.isNotBlank()) SubText(sub)
                                }
                                IconButton(onClick = { toDelete = s }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Forget ${s.name}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    toDelete?.let { s ->
        ConfirmDialog(
            title = "Forget ${s.name}?",
            text = words.forgetText,
            confirmLabel = "Forget",
            onConfirm = {
                repo.deleteStation(s.id)
                toDelete = null
            },
            onDismiss = { toDelete = null }
        )
    }
}

@Composable
private fun MapPicker(
    kind: PlaceKind,
    words: PickerWords,
    location: Location?,
    hasPermission: Boolean,
    askLocation: () -> Unit,
    onBack: () -> Unit,
    onPick: (Station) -> Unit
) {
    val repo = Graph.repo
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<StationSearch.Found>>(emptyList()) }
    var selected by remember { mutableStateOf<StationSearch.Found?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    val stationMarkers = remember { mutableListOf<Marker>() }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            minZoomLevel = 4.0
            maxZoomLevel = 19.0
            overlays.add(CopyrightOverlay(context))
            if (location != null) {
                controller.setZoom(15.5)
                controller.setCenter(GeoPoint(location.latitude, location.longitude))
            } else {
                controller.setZoom(4.0)
                controller.setCenter(GeoPoint(39.5, -98.35))
            }
        }
    }

    DisposableEffect(Unit) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }

    var nameQuery by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current

    fun runSearch(
        label: String,
        emptyText: String = "No ${words.many} here. Move or zoom out a little and tap Search this area.",
        block: () -> StationSearch.Result
    ) {
        searching = true
        selected = null
        status = label
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching(block) }
            searching = false
            r.onSuccess { found ->
                results = found.stations
                status = when {
                    found.stations.isEmpty() -> emptyText
                    found.maybeMore -> "Showing the first ${found.stations.size}. Zoom in and search again to see the rest. Tap your ${words.one}."
                    else -> "Found ${found.stations.size}. Tap your ${words.one}."
                }
            }.onFailure {
                status = it.message ?: "Couldn't load ${words.many}. Try again in a moment."
            }
        }
    }

    /** Places on screen with this name, for when the type search misses one. */
    fun searchName() {
        val n = nameQuery.trim()
        if (n.isEmpty()) return
        focus.clearFocus()
        if (mapView.zoomLevelDouble < 9.0) {
            status = "Zoom in to your area, then search for the name."
            return
        }
        val box = mapView.boundingBox
        runSearch(
            "Looking for \"$n\" on screen…",
            emptyText = "Nothing called \"$n\" on screen. Check the spelling, or move the map and search again."
        ) {
            StationSearch.byName(kind, n, box.latSouth, box.lonWest, box.latNorth, box.lonEast)
        }
    }

    /** Searches exactly what's on screen. */
    fun searchVisible() {
        if (mapView.zoomLevelDouble < 12.0) {
            status = "Zoom in closer, then tap Search this area."
            return
        }
        val box = mapView.boundingBox
        runSearch("Looking for ${words.many} on screen…") {
            StationSearch.inBox(kind, box.latSouth, box.lonWest, box.latNorth, box.lonEast)
        }
    }

    // Show where you are.
    LaunchedEffect(location) {
        val loc = location ?: return@LaunchedEffect
        val me = Marker(mapView).apply {
            position = GeoPoint(loc.latitude, loc.longitude)
            icon = ContextCompat.getDrawable(context, R.drawable.ic_my_location)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            title = "You are here"
            setInfoWindow(null)
        }
        mapView.overlays.add(me)
        mapView.controller.animateTo(GeoPoint(loc.latitude, loc.longitude))
        mapView.invalidate()
    }

    // First search: around where you are (the map may not be laid out yet, so use the GPS point).
    LaunchedEffect(location) {
        val loc = location
        if (loc != null && results.isEmpty() && !searching) {
            runSearch("Looking for ${words.many} near you…") { StationSearch.near(kind, loc.latitude, loc.longitude, 2500) }
        } else if (loc == null) {
            status = "Move the map to your area and tap Search this area."
        }
    }

    // Station markers.
    LaunchedEffect(results) {
        mapView.overlays.removeAll(stationMarkers)
        stationMarkers.clear()
        for (f in results) {
            val m = Marker(mapView).apply {
                position = GeoPoint(f.lat, f.lon)
                title = f.name
                subDescription = f.address
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setInfoWindow(null)
                setOnMarkerClickListener { _, _ ->
                    selected = f
                    true
                }
            }
            stationMarkers.add(m)
        }
        mapView.overlays.addAll(stationMarkers)
        mapView.invalidate()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(words.mapTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = nameQuery,
                            onValueChange = { nameQuery = it },
                            placeholder = { Text(words.nameHint) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { if (!searching) searchName() }),
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 6.dp)
                        )
                        IconButton(onClick = { searchName() }, enabled = !searching && nameQuery.isNotBlank()) {
                            Icon(Icons.Filled.Search, contentDescription = "Search by name")
                        }
                    }
                }
                FilledTonalButton(onClick = { searchVisible() }, enabled = !searching) {
                    Text(if (searching) "Searching…" else "Search this area")
                }
                if (!hasPermission) {
                    FilledTonalButton(onClick = askLocation) { Text("Show my location") }
                }
            }

            Card(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp)
            ) {
                val s = selected
                Column(Modifier.padding(12.dp)) {
                    if (s == null) {
                        Text(status ?: "Tap your ${words.one} on the map.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text(s.name, style = MaterialTheme.typography.titleMedium)
                        val sub = listOfNotNull(
                            s.address.ifBlank { null },
                            s.brand.takeIf { it.isNotBlank() && !it.equals(s.name, ignoreCase = true) },
                            location?.let { distanceText(app.garagelog.data.distanceMeters(it.latitude, it.longitude, s.lat, s.lon)) }
                        ).joinToString(" · ")
                        if (sub.isNotBlank()) SubText(sub)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val id = repo.saveStation(
                                    Station(name = s.name, brand = s.brand, address = s.address, latitude = s.lat, longitude = s.lon,
                                        osmId = s.osmId, kind = kind)
                                )
                                repo.station(id)?.let(onPick)
                            }) { Text("Use this ${words.one}") }
                            TextButton(onClick = { selected = null }) { Text("Cancel") }
                        }
                    }
                    SubText("Map data © OpenStreetMap contributors")
                }
            }
        }
    }
}
