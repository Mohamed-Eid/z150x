package com.z150x.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * The list of service centres and shops riders use, and what can be worked out from it: who is
 * nearest, who is open, who matches a search. No Android drawing here, so it is unit-tested.
 *
 * The list is a JSON file (`assets/service-centres.json`) that ships in the app and is also read
 * from the app's repository, so a centre can be added without a new release ([ServiceCentreStore]).
 */
object ServiceCentres {

    enum class Kind { WORKSHOP, SHOP }

    /** One day's opening, in minutes from midnight. [closeMin] is 1440 for midnight, more for later. */
    data class Hours(val openMin: Int, val closeMin: Int)

    data class Centre(
        val id: String,
        val name: String,
        val nameAr: String?,
        val kind: Kind,
        val area: String,
        val areaAr: String?,
        val governorate: String,
        val governorateAr: String?,
        val address: String?,
        val addressAr: String?,
        val lat: Double,
        val lon: Double,
        /** International form, e.g. +201060760298. */
        val phone: String?,
        val whatsapp: String?,
        val placeId: String?,
        /** True only for a centre on the importer's own dealer list. */
        val authorised: Boolean,
        /** By [Calendar.DAY_OF_WEEK]; a day that is absent is a closed day. Null when not known. */
        val hours: Map<Int, Hours>?,
    ) {
        fun name(arabic: Boolean) = if (arabic) nameAr ?: name else name
        fun area(arabic: Boolean) = if (arabic) areaAr ?: area else area
        fun governorate(arabic: Boolean) = if (arabic) governorateAr ?: governorate else governorate
        fun address(arabic: Boolean) = if (arabic) addressAr ?: address else address
    }

    class Listing(val version: Int, val centres: List<Centre>)

    sealed class OpenState {
        /** Open now; [closesAtMin] is the time of day it closes (0 for midnight). */
        data class Open(val closesAtMin: Int) : OpenState()
        /** Closed now; opens next on [day] ([Calendar.DAY_OF_WEEK]) at [opensAtMin]. */
        data class Closed(val day: Int, val opensAtMin: Int, val today: Boolean) : OpenState()
        object Unknown : OpenState()
    }

    private val DAY_KEYS = mapOf(
        "sun" to Calendar.SUNDAY, "mon" to Calendar.MONDAY, "tue" to Calendar.TUESDAY,
        "wed" to Calendar.WEDNESDAY, "thu" to Calendar.THURSDAY, "fri" to Calendar.FRIDAY,
        "sat" to Calendar.SATURDAY,
    )

    /** Reads the list. An entry without an id, a name or a position is left out; null for no list at all. */
    fun parse(json: String): Listing? {
        val root = try { JSONObject(json) } catch (_: Exception) { return null }
        val array = root.optJSONArray("centres") ?: return null
        val out = ArrayList<Centre>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val name = o.optString("name").trim()
            val lat = o.optDouble("lat")
            val lon = o.optDouble("lon")
            if (id.isEmpty() || name.isEmpty() || lat.isNaN() || lon.isNaN()) continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || !seen.add(id)) continue
            out += Centre(
                id = id,
                name = name,
                nameAr = text(o, "name_ar"),
                kind = if (o.optString("kind") == "workshop") Kind.WORKSHOP else Kind.SHOP,
                area = o.optString("area").trim(),
                areaAr = text(o, "area_ar"),
                governorate = o.optString("governorate").trim(),
                governorateAr = text(o, "governorate_ar"),
                address = text(o, "address"),
                addressAr = text(o, "address_ar"),
                lat = lat,
                lon = lon,
                phone = text(o, "phone"),
                whatsapp = text(o, "whatsapp"),
                placeId = text(o, "place_id"),
                authorised = o.optBoolean("authorised", false),
                hours = o.optJSONObject("hours")?.let { hours(it) },
            )
        }
        return Listing(root.optInt("version", 0), out)
    }

    private fun text(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key).trim().takeIf { it.isNotEmpty() }

    private fun hours(o: JSONObject): Map<Int, Hours> {
        val out = HashMap<Int, Hours>()
        for ((key, day) in DAY_KEYS) {
            if (o.isNull(key)) continue
            span(o.optString(key))?.let { out[day] = it }
        }
        return out
    }

    /** "12:00-24:00" → 720..1440. Null when it does not read as a time span. */
    internal fun span(value: String): Hours? {
        val parts = value.split('-')
        if (parts.size != 2) return null
        val open = minutes(parts[0]) ?: return null
        val close = minutes(parts[1]) ?: return null
        return if (close > open) Hours(open, close) else null
    }

    private fun minutes(value: String): Int? {
        val hm = value.trim().split(':')
        if (hm.size != 2) return null
        val h = hm[0].toIntOrNull() ?: return null
        val m = hm[1].toIntOrNull() ?: return null
        return if (h in 0..47 && m in 0..59) h * 60 + m else null
    }

    /** Whether [c] is open on [day] ([Calendar.DAY_OF_WEEK]) at [minuteOfDay], and when that changes. */
    fun openState(c: Centre, day: Int, minuteOfDay: Int): OpenState {
        val hours = c.hours ?: return OpenState.Unknown
        // Still open from yesterday, for a place that closes after midnight.
        hours[previous(day)]?.let { y ->
            if (y.closeMin > DAY && minuteOfDay < y.closeMin - DAY) return OpenState.Open(y.closeMin - DAY)
        }
        val today = hours[day]
        if (today != null && minuteOfDay >= today.openMin && minuteOfDay < today.closeMin) {
            return OpenState.Open(today.closeMin % DAY)
        }
        if (today != null && minuteOfDay < today.openMin) return OpenState.Closed(day, today.openMin, today = true)
        var d = day
        repeat(7) {
            d = next(d)
            hours[d]?.let { return OpenState.Closed(d, it.openMin, today = false) }
        }
        return OpenState.Unknown
    }

    private fun next(day: Int) = if (day == Calendar.SATURDAY) Calendar.SUNDAY else day + 1
    private fun previous(day: Int) = if (day == Calendar.SUNDAY) Calendar.SATURDAY else day - 1

    /**
     * The centres with how far each is from ([lat], [lon]), nearest first. Without a position they
     * keep the list's own order and have no distance.
     */
    fun byDistance(centres: List<Centre>, lat: Double?, lon: Double?): List<Pair<Centre, Double?>> {
        if (lat == null || lon == null) return centres.map { it to null }
        val here = TrackPoint(lat, lon, 0L, 0f)
        return centres.map { it to TripShare.meters(here, TrackPoint(it.lat, it.lon, 0L, 0f)) }
            .sortedBy { it.second }
    }

    /** True when every word of [query] is in the centre's name, area, governorate or address, in either language. */
    fun matches(c: Centre, query: String): Boolean {
        val words = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val haystack = listOfNotNull(
            c.name, c.nameAr, c.area, c.areaAr, c.governorate, c.governorateAr, c.address, c.addressAr,
        ).joinToString(" ").lowercase(Locale.ROOT)
        return words.all { haystack.contains(it) }
    }

    /** A Google Maps link that opens the place itself when its id is known, else its position. */
    fun mapsUrl(c: Centre): String {
        val at = String.format(Locale.ROOT, "%.7f,%.7f", c.lat, c.lon)
        val base = "https://www.google.com/maps/search/?api=1&query=$at"
        return if (c.placeId != null) "$base&query_place_id=${c.placeId}" else base
    }

    /** "3.2" below 100 km, "132" from there up. Western digits. */
    fun kilometres(meters: Double): String {
        val km = meters / 1000.0
        return String.format(Locale.US, if (km < 99.95) "%.1f" else "%.0f", km)
    }

    private const val DAY = 24 * 60
}

/**
 * Where the list comes from: the copy in the app, or a newer one downloaded from the app's
 * repository. The download sends nothing about the rider and happens at most once a day, when the
 * Service centres page is opened.
 */
object ServiceCentreStore {
    const val URL =
        "https://raw.githubusercontent.com/Mohamed-Eid/z150x/main/app/src/main/assets/service-centres.json"
    private const val ASSET = "service-centres.json"
    private const val FILE = "service-centres.json"
    private const val PREFS = "service_centres"
    private const val KEY_CHECKED = "checked_at"
    private const val CHECK_EVERY_MS = 24 * 60 * 60_000L

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "service-centres").apply { isDaemon = true } }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    private fun downloaded(ctx: Context) = File(ctx.applicationContext.filesDir, FILE)

    /** The newer of the list in the app and the one downloaded earlier. Reads two small files. */
    fun load(ctx: Context): ServiceCentres.Listing {
        val bundled = try {
            ctx.assets.open(ASSET).bufferedReader().use { it.readText() }.let(ServiceCentres::parse)
        } catch (_: Exception) {
            null
        }
        val saved = try {
            downloaded(ctx).takeIf { it.exists() }?.readText()?.let(ServiceCentres::parse)
        } catch (_: Exception) {
            null
        }
        return listOfNotNull(saved, bundled).maxByOrNull { it.version }
            ?: ServiceCentres.Listing(0, emptyList())
    }

    /**
     * Looks for a newer list online if a day has passed since the last look. [done] runs on the
     * main thread with true when a newer list was saved.
     */
    fun refresh(ctx: Context, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_CHECKED, 0L) < CHECK_EVERY_MS) return
        io.execute {
            var newer = false
            try {
                val body = AppHttp.getText(URL)
                val listing = ServiceCentres.parse(body)
                if (listing != null && listing.centres.isNotEmpty() && listing.version > load(app).version) {
                    TripStore.writeAtomic(downloaded(app), body)
                    newer = true
                }
                prefs.edit().putLong(KEY_CHECKED, now).apply()
                LogBus.log("[centres] checked the online list: ${if (newer) "newer, saved" else "nothing newer"}")
            } catch (e: Exception) {
                // No network, or the file is not published yet: the list in the app is used.
                LogBus.log("[centres] online list not read: ${e.message}")
            }
            main.post { done(newer) }
        }
    }
}
