package com.z150x.app

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherTest {

    /** A real Open-Meteo answer for central Cairo (29 Nov 2026), with the gusts optionally replaced. */
    private fun answer(
        gusts: String = "13.0, 13.0, 12.6, 7.9, 5.4, 3.2",
        chances: String = "0, 0, 0, 0, 0, 0",
        feels: String = "23.1",
    ) = """
        {"latitude":30.02866,"longitude":31.219194,"utc_offset_seconds":7200,"timezone":"Africa/Cairo",
         "current":{"time":"2026-11-29T15:00","interval":900,"temperature_2m":23.6,
                    "apparent_temperature":$feels,"weather_code":1,"wind_speed_10m":4.7,
                    "wind_gusts_10m":13.0,"is_day":1},
         "hourly":{"time":["2026-11-29T15:00","2026-11-29T16:00","2026-11-29T17:00","2026-11-29T18:00",
                           "2026-11-29T19:00","2026-11-29T20:00"],
                   "precipitation_probability":[$chances],
                   "wind_gusts_10m":[$gusts]}}
    """.trimIndent()

    private fun utc(stamp: String): Long =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(stamp)!!.time

    @Test
    fun readsACalmDay() {
        val r = Weather.parse(answer(), fetchedAt = 1234L)
        assertNotNull(r)
        r!!
        assertEquals(1234L, r.at)
        assertEquals(23.6, r.tempC, 0.001)
        assertEquals(23.1, r.feelsC, 0.001)
        assertEquals(Weather.Sky.MOSTLY_CLEAR, Weather.sky(r.code))
        assertTrue(r.isDay)
        assertEquals(4.7, r.windKmh, 0.001)
        assertEquals(13.0, r.gustKmh, 0.001)
        assertEquals(0, r.rainChancePct)
        // Nothing later is stronger than now, so the strongest gust is the current one.
        assertEquals(13.0, r.peakGustKmh, 0.001)
        assertEquals(0L, r.peakGustAt)
        assertEquals(Weather.Caution.NONE, Weather.caution(r))
    }

    @Test
    fun findsTheStrongestGustAndWhenItComes() {
        val r = Weather.parse(answer(gusts = "13.0, 20.0, 46.4, 30.0, 12.0, 8.0"), 0L)!!
        assertEquals(46.4, r.peakGustKmh, 0.001)
        // 17:00 in Cairo (UTC+2) is 15:00 UTC.
        assertEquals(utc("2026-11-29T15:00"), r.peakGustAt)
        assertEquals(Weather.Caution.GUSTS, Weather.caution(r))
    }

    @Test
    fun rainComesBeforeGustsAndGustsBeforeHeat() {
        val wetAndWindy = Weather.parse(answer(gusts = "13, 50, 20, 10, 10, 10", chances = "10, 20, 70, 40, 0, 0"), 0L)!!
        assertEquals(70, wetAndWindy.rainChancePct)
        assertEquals(Weather.Caution.RAIN, Weather.caution(wetAndWindy))

        val hot = Weather.parse(answer(feels = "41.5"), 0L)!!
        assertEquals(Weather.Caution.HEAT, Weather.caution(hot))

        val hotAndWindy = Weather.parse(answer(gusts = "13, 45, 20, 10, 10, 10", feels = "41.5"), 0L)!!
        assertEquals(Weather.Caution.GUSTS, Weather.caution(hotAndWindy))
    }

    @Test
    fun thresholdsAreInclusive() {
        val base = Weather.parse(answer(), 0L)!!
        assertEquals(Weather.Caution.RAIN, Weather.caution(base.copy(rainChancePct = Weather.RAIN_CHANCE_PCT)))
        assertEquals(Weather.Caution.NONE, Weather.caution(base.copy(rainChancePct = Weather.RAIN_CHANCE_PCT - 1)))
        assertEquals(Weather.Caution.GUSTS, Weather.caution(base.copy(peakGustKmh = Weather.GUST_KMH)))
        assertEquals(Weather.Caution.NONE, Weather.caution(base.copy(peakGustKmh = Weather.GUST_KMH - 0.1)))
    }

    @Test
    fun anAnswerWithoutCurrentWeatherIsNoReading() {
        assertNull(Weather.parse("""{"hourly":{"time":[]}}""", 0L))
        assertNull(Weather.parse("""{"current":{"weather_code":1}}""", 0L))
        assertNull(Weather.parse("not json", 0L))
    }

    @Test
    fun aReadingWithoutHourlyDataStillWorks() {
        val r = Weather.parse("""{"current":{"temperature_2m":18.2,"weather_code":61,"wind_speed_10m":9.0,"is_day":0}}""", 5L)!!
        assertEquals(18.2, r.tempC, 0.001)
        assertEquals(18.2, r.feelsC, 0.001)
        assertFalse(r.isDay)
        assertEquals(9.0, r.peakGustKmh, 0.001)
        assertEquals(Weather.Sky.RAIN, Weather.sky(r.code))
    }

    @Test
    fun skyCoversTheWmoCodes() {
        assertEquals(Weather.Sky.CLEAR, Weather.sky(0))
        assertEquals(Weather.Sky.PARTLY_CLOUDY, Weather.sky(2))
        assertEquals(Weather.Sky.CLOUDY, Weather.sky(3))
        assertEquals(Weather.Sky.FOG, Weather.sky(48))
        assertEquals(Weather.Sky.DRIZZLE, Weather.sky(53))
        assertEquals(Weather.Sky.RAIN, Weather.sky(65))
        assertEquals(Weather.Sky.SNOW, Weather.sky(75))
        assertEquals(Weather.Sky.SHOWERS, Weather.sky(81))
        assertEquals(Weather.Sky.SNOW, Weather.sky(86))
        assertEquals(Weather.Sky.THUNDER, Weather.sky(96))
        assertEquals(Weather.Sky.UNKNOWN, Weather.sky(-1))
        assertEquals(Weather.Sky.UNKNOWN, Weather.sky(42))
    }

    @Test
    fun aReadingSurvivesBeingStored() {
        val r = Weather.parse(answer(gusts = "13.0, 20.0, 46.4, 30.0, 12.0, 8.0", chances = "5, 0, 0, 0, 0, 0"), 99L)!!
        assertEquals(r, Weather.decode(Weather.encode(r)))
        assertNull(Weather.decode("{}"))
        assertNull(Weather.decode("garbage"))
    }

    @Test
    fun thePositionIsRoundedToAboutAKilometre() {
        val url = Weather.url(30.044419, 31.235712)
        assertTrue(url, url.contains("latitude=30.04&longitude=31.24&"))
        assertFalse(url.contains("30.044"))
        assertTrue(url.startsWith("https://api.open-meteo.com/"))
    }

    @Test
    fun aReadingCountsForARideOnlyAroundIt() {
        val start = 10 * 3_600_000L
        val end = 11 * 3_600_000L
        assertTrue(TripWeather.covers(start, start, end))
        assertTrue(TripWeather.covers(start - TripWeather.BEFORE_START_MS, start, end))
        assertFalse(TripWeather.covers(start - TripWeather.BEFORE_START_MS - 1, start, end))
        assertTrue(TripWeather.covers(end + TripWeather.AFTER_END_MS, start, end))
        assertFalse(TripWeather.covers(end + TripWeather.AFTER_END_MS + 1, start, end))
    }
}
