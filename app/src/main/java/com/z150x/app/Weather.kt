package com.z150x.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * The weather a rider cares about before setting off: temperature, wind and gusts, and the chance
 * of rain over the next hours, with one caution when any of them is bad for a scooter.
 *
 * One Open-Meteo request (free, no account, the same service as the rain alert) for the phone's
 * position rounded to about 1 km. The answer is kept for [FRESH_MS], so opening the home screen
 * again does not ask again. Switched off in Settings, it never asks at all.
 */
object Weather {

    /** One answer from the service. Speeds in km/h, temperatures in °C, times in epoch millis. */
    data class Reading(
        val at: Long,
        val tempC: Double,
        val feelsC: Double,
        val code: Int,
        val isDay: Boolean,
        val windKmh: Double,
        val gustKmh: Double,
        /** Highest chance of rain in the hours covered, in percent. */
        val rainChancePct: Int,
        /** Strongest gust in the hours covered, now included. */
        val peakGustKmh: Double,
        /** The hour of that gust, or 0 when it is the current one. */
        val peakGustAt: Long,
    )

    enum class Sky { CLEAR, MOSTLY_CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, SHOWERS, THUNDER, UNKNOWN }

    /** The one thing worth warning about, worst first. */
    enum class Caution { NONE, RAIN, GUSTS, HEAT }

    enum class Outcome { UPDATED, FRESH, OFF, NO_LOCATION, FAILED }

    const val FRESH_MS = 30 * 60_000L
    /** An older reading than this is not shown as "now". */
    const val SHOWN_MAX_AGE_MS = 3 * 60 * 60_000L
    const val RAIN_CHANCE_PCT = 60
    /** Around 40 km/h a gust starts to push a light scooter across its lane. */
    const val GUST_KMH = 40.0
    const val HEAT_FEELS_C = 40.0

    private const val PREFS = "weather"
    private const val KEY_ON = "on"
    private const val KEY_READING = "reading"
    private const val LOCATION_MAX_AGE_MS = 12 * 60 * 60_000L
    private const val FORECAST_HOURS = 6

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "weather").apply { isDaemon = true } }
    // Lazy: the parsing and rules above are unit-tested on the JVM, where there is no main looper.
    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var memory: Reading? = null

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ON, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        val edit = prefs(ctx).edit().putBoolean(KEY_ON, on)
        if (!on) {
            edit.remove(KEY_READING)
            memory = null
        }
        edit.apply()
    }

    /** The last reading, whatever its age; null when there is none or the feature is off. */
    fun cached(ctx: Context): Reading? {
        if (!enabled(ctx)) return null
        memory?.let { return it }
        val raw = prefs(ctx).getString(KEY_READING, null) ?: return null
        return decode(raw)?.also { memory = it }
    }

    /**
     * Gets a new reading unless the last one is younger than [FRESH_MS] (or [force] is set).
     * [done] runs on the main thread.
     */
    fun refresh(ctx: Context, force: Boolean = false, done: ((Outcome) -> Unit)? = null) {
        val app = ctx.applicationContext
        fun finish(outcome: Outcome) {
            if (done != null) main.post { done(outcome) }
        }
        if (!enabled(app)) return finish(Outcome.OFF)
        val last = cached(app)
        if (!force && last != null && System.currentTimeMillis() - last.at < FRESH_MS) return finish(Outcome.FRESH)
        io.execute {
            // A second ask that queued behind this one finds the reading it was waiting for.
            val now = System.currentTimeMillis()
            memory?.let { if (!force && now - it.at < FRESH_MS) return@execute finish(Outcome.FRESH) }
            val location = RideExtras.lastLocation(app, LOCATION_MAX_AGE_MS)
            if (location == null) {
                LogBus.log("[WX] no location — skipped")
                return@execute finish(Outcome.NO_LOCATION)
            }
            try {
                val body = AppHttp.getText(url(location.latitude, location.longitude))
                val reading = parse(body, System.currentTimeMillis()) ?: error("no current weather in the answer")
                memory = reading
                prefs(app).edit().putString(KEY_READING, encode(reading)).apply()
                LogBus.log("[WX] ${reading.tempC}° code=${reading.code} wind=${reading.windKmh} gust=${reading.peakGustKmh} rain=${reading.rainChancePct}%")
                finish(Outcome.UPDATED)
            } catch (e: Exception) {
                LogBus.log("[WX] failed: ${e.message}")
                finish(Outcome.FAILED)
            }
        }
    }

    /** The request, with the position rounded to two decimals (about 1 km). */
    fun url(lat: Double, lon: Double): String =
        "https://api.open-meteo.com/v1/forecast" +
            "?latitude=" + String.format(Locale.ROOT, "%.2f", lat) +
            "&longitude=" + String.format(Locale.ROOT, "%.2f", lon) +
            "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,wind_gusts_10m,is_day" +
            "&hourly=precipitation_probability,wind_gusts_10m" +
            "&forecast_hours=$FORECAST_HOURS&timezone=auto"

    /** Reads an Open-Meteo forecast answer. Null when it has no current weather. */
    fun parse(body: String, fetchedAt: Long): Reading? {
        val root = try { JSONObject(body) } catch (_: Exception) { return null }
        val current = root.optJSONObject("current") ?: return null
        val temp = current.optDouble("temperature_2m")
        if (temp.isNaN()) return null
        val wind = current.optDouble("wind_speed_10m", 0.0)
        val gustNow = current.optDouble("wind_gusts_10m", wind)

        var rain = 0
        var peakGust = gustNow
        var peakAt = 0L
        val hourly = root.optJSONObject("hourly")
        val times = hourly?.optJSONArray("time")
        val chances = hourly?.optJSONArray("precipitation_probability")
        val gusts = hourly?.optJSONArray("wind_gusts_10m")
        // Hour stamps are local time at the place asked about; the answer says how far that is from UTC.
        val offsetMs = root.optLong("utc_offset_seconds", 0L) * 1000L
        val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        for (i in 0 until (times?.length() ?: 0)) {
            chances?.optInt(i, 0)?.let { if (it > rain) rain = it }
            val gust = gusts?.optDouble(i) ?: Double.NaN
            // The first hour is the one we are in: its gust is "now", not a forecast for later.
            if (i > 0 && !gust.isNaN() && gust > peakGust) {
                peakGust = gust
                peakAt = try { (stamp.parse(times!!.optString(i))?.time ?: 0L) - offsetMs } catch (_: Exception) { 0L }
            }
        }
        return Reading(
            at = fetchedAt,
            tempC = temp,
            feelsC = current.optDouble("apparent_temperature", temp),
            code = current.optInt("weather_code", -1),
            isDay = current.optInt("is_day", 1) != 0,
            windKmh = wind,
            gustKmh = gustNow,
            rainChancePct = rain.coerceIn(0, 100),
            peakGustKmh = peakGust,
            peakGustAt = peakAt,
        )
    }

    /** WMO weather interpretation codes, as Open-Meteo reports them. */
    fun sky(code: Int): Sky = when (code) {
        0 -> Sky.CLEAR
        1 -> Sky.MOSTLY_CLEAR
        2 -> Sky.PARTLY_CLOUDY
        3 -> Sky.CLOUDY
        45, 48 -> Sky.FOG
        in 51..57 -> Sky.DRIZZLE
        in 61..67 -> Sky.RAIN
        in 71..77, 85, 86 -> Sky.SNOW
        in 80..82 -> Sky.SHOWERS
        in 95..99 -> Sky.THUNDER
        else -> Sky.UNKNOWN
    }

    fun caution(r: Reading): Caution = when {
        r.rainChancePct >= RAIN_CHANCE_PCT -> Caution.RAIN
        r.peakGustKmh >= GUST_KMH -> Caution.GUSTS
        r.feelsC >= HEAT_FEELS_C -> Caution.HEAT
        else -> Caution.NONE
    }

    internal fun encode(r: Reading): String = JSONObject()
        .put("at", r.at).put("t", r.tempC).put("f", r.feelsC).put("c", r.code).put("d", r.isDay)
        .put("w", r.windKmh).put("g", r.gustKmh).put("r", r.rainChancePct)
        .put("pg", r.peakGustKmh).put("pa", r.peakGustAt)
        .toString()

    internal fun decode(raw: String): Reading? = try {
        val o = JSONObject(raw)
        Reading(
            at = o.getLong("at"),
            tempC = o.getDouble("t"),
            feelsC = o.getDouble("f"),
            code = o.getInt("c"),
            isDay = o.optBoolean("d", true),
            windKmh = o.getDouble("w"),
            gustKmh = o.getDouble("g"),
            rainChancePct = o.getInt("r"),
            peakGustKmh = o.getDouble("pg"),
            peakGustAt = o.optLong("pa", 0L),
        )
    } catch (_: Exception) {
        null
    }
}

/**
 * The weather a ride was ridden in, kept beside the ride (by its id) rather than inside it, so the
 * ride files, GPX export and backups keep their format. Only the temperature and the sky: enough
 * for the shared picture.
 */
object TripWeather {
    class Note(val tempC: Double, val code: Int)

    private const val PREFS = "trip_weather"
    /** A reading counts for a ride when it was taken from this long before it started... */
    const val BEFORE_START_MS = 45 * 60_000L
    /** ...until this long after it ended. */
    const val AFTER_END_MS = 15 * 60_000L

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun covers(readingAt: Long, tripStart: Long, tripEnd: Long): Boolean =
        readingAt >= tripStart - BEFORE_START_MS && readingAt <= tripEnd + AFTER_END_MS

    /** Called when a ride has been saved: remembers the weather if a reading was taken around it. */
    fun onTripSaved(ctx: Context, trip: Trip) {
        val reading = Weather.cached(ctx) ?: return
        if (!covers(reading.at, trip.start, trip.end)) return
        put(ctx, trip.id, reading.tempC, reading.code)
    }

    internal fun put(ctx: Context, tripId: String, tempC: Double, code: Int) {
        prefs(ctx).edit().putString(tripId, "$tempC;$code").apply()
    }

    fun get(ctx: Context, tripId: String): Note? {
        val raw = prefs(ctx).getString(tripId, null) ?: return null
        val parts = raw.split(';')
        val temp = parts.getOrNull(0)?.toDoubleOrNull() ?: return null
        val code = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return Note(temp, code)
    }

    fun remove(ctx: Context, tripId: String) {
        prefs(ctx).edit().remove(tripId).apply()
    }
}

/** Words and icons for the weather, in the rider's language. */
object WeatherText {
    fun degrees(celsius: Double): Int = Math.round(celsius).toInt()

    /** Null for a code the app has no word for. */
    fun sky(ctx: Context, code: Int): String? = when (Weather.sky(code)) {
        Weather.Sky.CLEAR -> R.string.wx_sky_clear
        Weather.Sky.MOSTLY_CLEAR -> R.string.wx_sky_mostly_clear
        Weather.Sky.PARTLY_CLOUDY -> R.string.wx_sky_partly_cloudy
        Weather.Sky.CLOUDY -> R.string.wx_sky_cloudy
        Weather.Sky.FOG -> R.string.wx_sky_fog
        Weather.Sky.DRIZZLE -> R.string.wx_sky_drizzle
        Weather.Sky.RAIN -> R.string.wx_sky_rain
        Weather.Sky.SNOW -> R.string.wx_sky_snow
        Weather.Sky.SHOWERS -> R.string.wx_sky_showers
        Weather.Sky.THUNDER -> R.string.wx_sky_thunder
        Weather.Sky.UNKNOWN -> null
    }?.let { ctx.getString(it) }

    fun detail(ctx: Context, r: Weather.Reading): String = ctx.getString(
        R.string.wx_detail, degrees(r.feelsC), Math.round(r.windKmh).toInt(), r.rainChancePct,
    )

    fun caution(ctx: Context, r: Weather.Reading): String? = when (Weather.caution(r)) {
        Weather.Caution.RAIN -> ctx.getString(R.string.wx_caution_rain, r.rainChancePct)
        Weather.Caution.GUSTS -> {
            val gust = Math.round(r.peakGustKmh).toInt()
            if (r.peakGustAt == 0L) {
                ctx.getString(R.string.wx_caution_gusts_now, gust)
            } else {
                ctx.getString(R.string.wx_caution_gusts, gust, Trip.formatForRider("h:mm a", r.peakGustAt))
            }
        }
        Weather.Caution.HEAT -> ctx.getString(R.string.wx_caution_heat, degrees(r.feelsC))
        Weather.Caution.NONE -> null
    }

    fun icon(r: Weather.Reading): Int = when (Weather.sky(r.code)) {
        Weather.Sky.CLEAR, Weather.Sky.MOSTLY_CLEAR, Weather.Sky.UNKNOWN ->
            if (r.isDay) R.drawable.ic_z_sun else R.drawable.ic_wx_moon
        Weather.Sky.PARTLY_CLOUDY, Weather.Sky.CLOUDY, Weather.Sky.FOG -> R.drawable.ic_wx_cloud
        else -> R.drawable.ic_wx_rain
    }
}
