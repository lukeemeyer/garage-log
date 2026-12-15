package app.garagelog.net

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import app.garagelog.BuildConfig
import app.garagelog.data.PlaceKind
import app.garagelog.data.Spec
import app.garagelog.data.SpecFields
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/**
 * The only parts of Glovebox that use the internet, and only when you ask:
 * VIN lookup (NHTSA) and finding gas stations or shops on the map (OpenStreetMap),
 * plus Check for updates (update/Updater.kt). Everything else works without a connection.
 */
object Http {
    val USER_AGENT = "Glovebox/${BuildConfig.VERSION_NAME} (personal Android app)"

    /** The server answered, but not with what we asked for. */
    class HttpError(val code: Int) : Exception("The server answered with error $code.")

    /** Blocking: call off the main thread. */
    fun get(url: String, connectMs: Int = 15_000, readMs: Int = 30_000): String = request(url, null, connectMs, readMs)

    /** Blocking: call off the main thread. */
    fun postForm(url: String, form: Map<String, String>, connectMs: Int = 15_000, readMs: Int = 30_000): String =
        request(url, form.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }, connectMs, readMs)

    private fun request(url: String, body: String?, connectMs: Int, readMs: Int): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = connectMs
            conn.readTimeout = readMs
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (code !in 200..299) throw HttpError(code)
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}

/** Decodes a VIN with the free US government (NHTSA vPIC) database. */
object VinDecoder {
    data class Result(
        val year: Int?,
        val make: String,
        val model: String,
        val specs: List<Spec>,
        val note: String?
    )

    /** Blocking: call off the main thread. */
    fun decode(vin: String): Result {
        val clean = vin.trim().uppercase(Locale.US)
        require(clean.length == 17) { "A VIN is 17 characters long." }
        val json = JSONObject(Http.get("https://vpic.nhtsa.dot.gov/api/vehicles/DecodeVinValues/$clean?format=json"))
        val r = json.getJSONArray("Results").getJSONObject(0)
        fun v(key: String): String = r.optString(key, "").trim().let { if (it == "null" || it == "Not Applicable") "" else it }

        val displacement = v("DisplacementL").toDoubleOrNull()?.let { String.format(Locale.US, "%.1fL", it) }.orEmpty()
        val cyl = v("EngineCylinders").let { if (it.isNotBlank()) "$it-cyl" else "" }
        val config = v("EngineConfiguration").let { cfg ->
            when {
                cfg.startsWith("V", ignoreCase = true) && v("EngineCylinders").isNotBlank() -> "V" + v("EngineCylinders")
                else -> ""
            }
        }
        val engine = listOf(displacement, config.ifBlank { cyl }, v("EngineModel"))
            .filter { it.isNotBlank() }.joinToString(" ")
        val hp = v("EngineHP").let { if (it.isNotBlank()) "$it hp" else "" }

        val specs = listOf(
            "Engine" to "Engine" to listOf(engine, hp).filter { it.isNotBlank() }.joinToString(", "),
            SpecFields.FLUIDS_SECTION to "Fuel type" to v("FuelTypePrimary"),
            "Vehicle" to "Trim" to listOf(v("Trim"), v("Series")).filter { it.isNotBlank() }.distinct().joinToString(" "),
            "Vehicle" to "Drivetrain" to v("DriveType"),
            "Vehicle" to "Transmission" to listOf(v("TransmissionSpeeds").let { if (it.isNotBlank()) "$it-speed" else "" }, v("TransmissionStyle"))
                .filter { it.isNotBlank() }.joinToString(" "),
            "Vehicle" to "Body style" to listOf(v("BodyClass"), v("BodyCabType")).filter { it.isNotBlank() }.joinToString(", ")
        ).filter { it.second.isNotBlank() }.map { (key, value) ->
            Spec(vehicleId = 0, section = key.first, label = key.second, value = value)
        }

        val errorCode = v("ErrorCode")
        val note = if (errorCode.isNotBlank() && errorCode != "0") v("ErrorText").ifBlank { null } else null
        return Result(
            year = v("ModelYear").toIntOrNull(),
            make = v("Make").lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) },
            model = v("Model"),
            specs = specs,
            note = note
        )
    }
}

/**
 * Gas stations, or shops that do services, from OpenStreetMap. Asks OpenStreetMap's own
 * search (Nominatim) first, which answers quickly; if that fails, tries the Overpass
 * servers, which are often busy.
 */
object StationSearch {
    data class Found(
        val osmId: String,
        val name: String,
        val brand: String,
        val address: String,
        val lat: Double,
        val lon: Double
    )

    /** [maybeMore] is true when the search hit its limit, so zooming in may show more. */
    data class Result(val stations: List<Found>, val maybeMore: Boolean)

    /** Every source failed; [message] says why in plain words. */
    class SearchFailed(message: String) : Exception(message)

    /** What to look for, for one kind of place. */
    private class PlaceQuery(
        /**
         * Nominatim searches, asked one after another (one request a second): a type word
         * ("amenity" = one of Nominatim's special phrases) or words in the name ("q").
         */
        val searches: List<Pair<String, String>>,
        /** OpenStreetMap "key/value" tags to keep from Nominatim's answers; null keeps all. */
        val keep: Set<String>?,
        /** The same places as an Overpass filter. */
        val overpass: String,
        /** Ask Overpass too when Nominatim finds nothing (its search words may miss). */
        val overpassWhenEmpty: Boolean,
        /** Plural word for messages. */
        val noun: String,
        /** Name for a place with none, from its OpenStreetMap type. */
        val unnamed: (String) -> String
    )

    private val FUEL = PlaceQuery(
        searches = listOf("amenity" to "fuel"),
        keep = null,
        overpass = "nwr[\"amenity\"=\"fuel\"]",
        overpassWhenEmpty = false,
        noun = "stations",
        unnamed = { "Gas station" }
    )

    /**
     * Repair shops (Jiffy Lube, Firestone…), dealerships and tire shops. Nominatim has type
     * words for repair shops and car dealers ("Car Shop") but none for tire shops, so those
     * are found by "tire"/"tires" in the name (Discount Tire, Big O Tires…) and kept only
     * if they're tagged as one of these shops.
     */
    private val SHOP = PlaceQuery(
        searches = listOf("amenity" to "car repair", "amenity" to "car shop", "q" to "tire", "q" to "tires"),
        keep = setOf("shop/car_repair", "shop/car", "shop/tyres"),
        overpass = "nwr[\"shop\"~\"^(car_repair|car|tyres)$\"]",
        overpassWhenEmpty = true,
        noun = "shops",
        unnamed = { type ->
            when (type) {
                "car" -> "Car dealer"
                "tyres" -> "Tire shop"
                else -> "Repair shop"
            }
        }
    )

    private fun spec(kind: PlaceKind) = when (kind) {
        PlaceKind.FUEL -> FUEL
        PlaceKind.SHOP -> SHOP
    }

    private const val NOMINATIM = "https://nominatim.openstreetmap.org/search"
    private const val LIMIT = 50
    private val OVERPASS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
    )

    /** Nominatim allows one request a second. */
    private var lastNominatim = 0L

    /** Blocking: places within about [radiusMeters] of a point. */
    fun near(kind: PlaceKind, lat: Double, lon: Double, radiusMeters: Int = 2500): Result {
        val dLat = radiusMeters / 111_320.0
        val dLon = radiusMeters / (111_320.0 * Math.cos(Math.toRadians(lat)).coerceAtLeast(0.01))
        return inBox(kind, lat - dLat, lon - dLon, lat + dLat, lon + dLon)
    }

    /** Blocking: places inside the box that's visible on the map. */
    fun inBox(kind: PlaceKind, south: Double, west: Double, north: Double, east: Double): Result {
        val spec = spec(kind)
        val errors = mutableListOf<Exception>()
        val found = mutableListOf<Found>()
        var maybeMore = false
        var answered = false
        for ((param, words) in spec.searches) {
            try {
                val r = nominatim(param, words, spec.keep, spec.unnamed, south, west, north, east)
                found.addAll(r.stations)
                maybeMore = maybeMore || r.maybeMore
                answered = true
            } catch (e: Exception) {
                errors.add(e)
            }
        }
        val merged = found.distinctBy { it.osmId }
        if (answered && (merged.isNotEmpty() || !spec.overpassWhenEmpty)) return Result(merged, maybeMore)

        val area = String.format(Locale.US, "(%.6f,%.6f,%.6f,%.6f)", south, west, north, east)
        for (server in OVERPASS) {
            try {
                return Result(overpass(server, spec, area), false)
            } catch (e: Exception) {
                errors.add(e)
            }
        }
        // Nominatim answered (with nothing) and Overpass is busy: that's still an answer.
        if (answered) return Result(merged, maybeMore)
        throw SearchFailed(explain(errors, spec.noun))
    }

    /** One plain reason for the person, from whatever went wrong. */
    private fun explain(errors: List<Exception>, noun: String): String = when {
        errors.isNotEmpty() && errors.all { it is java.net.UnknownHostException || it is java.net.ConnectException } ->
            "No internet connection. Your saved $noun still work offline."
        errors.any { it is Http.HttpError && it.code == 429 } ->
            "Too many searches in a row. Wait a minute and try again."
        errors.any { it is java.net.SocketTimeoutException || (it is Http.HttpError && it.code >= 500) } ->
            "The OpenStreetMap search services are busy right now. Try again in a minute."
        else -> "Couldn't load $noun (${errors.firstOrNull()?.message ?: "unknown error"})."
    }

    /**
     * Blocking: places on screen whose name matches [name] ("Discount Tire"), of any kind.
     * For when the type search misses one.
     */
    fun byName(kind: PlaceKind, name: String, south: Double, west: Double, north: Double, east: Double): Result {
        val spec = spec(kind)
        try {
            return nominatim("q", name.trim(), null, spec.unnamed, south, west, north, east)
        } catch (e: Exception) {
            throw SearchFailed(explain(listOf(e), spec.noun))
        }
    }

    private fun nominatim(
        param: String,
        words: String,
        keep: Set<String>?,
        unnamed: (String) -> String,
        south: Double, west: Double, north: Double, east: Double
    ): Result {
        synchronized(this) {
            val wait = lastNominatim + 1_100 - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            lastNominatim = System.currentTimeMillis()
        }
        val box = String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", west, north, east, south)
        val value = URLEncoder.encode(words, "UTF-8")
        val url = "$NOMINATIM?format=jsonv2&$param=$value&viewbox=$box&bounded=1&limit=$LIMIT&addressdetails=1&extratags=1"
        val arr = org.json.JSONArray(Http.get(url, connectMs = 10_000, readMs = 15_000))
        val out = mutableListOf<Found>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val type = o.optString("type", "")
            if (keep != null && "${o.optString("category", "")}/$type" !in keep) continue
            val lat = o.optString("lat").toDoubleOrNull() ?: continue
            val lon = o.optString("lon").toDoubleOrNull() ?: continue
            val extra = o.optJSONObject("extratags") ?: JSONObject()
            val addr = o.optJSONObject("address") ?: JSONObject()
            val brand = extra.optString("brand", "")
            val street = listOf(addr.optString("house_number", ""), addr.optString("road", "")).filter { it.isNotBlank() }.joinToString(" ")
            val city = listOf("city", "town", "village", "hamlet", "suburb").map { addr.optString(it, "") }.firstOrNull { it.isNotBlank() }.orEmpty()
            val name = o.optString("name", "").ifBlank { brand }.ifBlank { unnamed(type) }
            out.add(
                Found(
                    osmId = "${o.optString("osm_type")}/${o.optLong("osm_id")}",
                    name = name,
                    brand = brand,
                    address = listOf(street, city).filter { it.isNotBlank() }.joinToString(", "),
                    lat = lat,
                    lon = lon
                )
            )
        }
        return Result(out, arr.length() >= LIMIT)
    }

    private fun overpass(server: String, spec: PlaceQuery, area: String): List<Found> {
        val query = "[out:json][timeout:12][maxsize:4000000];${spec.overpass}$area;out center tags 150;"
        val json = JSONObject(Http.postForm(server, mapOf("data" to query), connectMs = 8_000, readMs = 15_000))
        val remark = json.optString("remark", "")
        if (remark.contains("error", ignoreCase = true) && !json.has("elements")) throw IllegalStateException(remark)
        val elements = json.optJSONArray("elements") ?: return emptyList()
        val out = mutableListOf<Found>()
        for (i in 0 until elements.length()) {
            val e = elements.getJSONObject(i)
            val tags = e.optJSONObject("tags") ?: JSONObject()
            val center = e.optJSONObject("center")
            val pLat = if (e.has("lat")) e.getDouble("lat") else center?.optDouble("lat") ?: continue
            val pLon = if (e.has("lon")) e.getDouble("lon") else center?.optDouble("lon") ?: continue
            val brand = tags.optString("brand", "")
            val type = tags.optString("shop", "").ifBlank { tags.optString("amenity", "") }
            val name = tags.optString("name", "").ifBlank { brand }.ifBlank { spec.unnamed(type) }
            val street = listOf(tags.optString("addr:housenumber", ""), tags.optString("addr:street", ""))
                .filter { it.isNotBlank() }.joinToString(" ")
            val address = listOf(street, tags.optString("addr:city", "")).filter { it.isNotBlank() }.joinToString(", ")
            out.add(Found("${e.optString("type")}/${e.optLong("id")}", name, brand, address, pLat, pLon))
        }
        return out
    }
}

/** Current location from the phone's own GPS / network location; no Google services needed. */
object Locator {
    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** A fresh fix if one arrives within [timeoutMs], otherwise the last known location. */
    @SuppressLint("MissingPermission")
    suspend fun current(context: Context, timeoutMs: Long = 10_000): Location? {
        if (!hasPermission(context)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31 && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) add(LocationManager.FUSED_PROVIDER)
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
        }
        if (providers.isEmpty()) return null
        val lastKnown = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        val fresh = withTimeoutOrNull(timeoutMs) { singleFix(lm, providers.first()) }
        return fresh ?: lastKnown
    }

    @SuppressLint("MissingPermission")
    private suspend fun singleFix(lm: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    lm.removeUpdates(this)
                    if (cont.isActive) cont.resume(location)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit
            }
            try {
                lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(null)
            }
            cont.invokeOnCancellation { lm.removeUpdates(listener) }
        }
}
