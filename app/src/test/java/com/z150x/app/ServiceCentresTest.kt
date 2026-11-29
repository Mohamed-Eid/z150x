package com.z150x.app

import java.io.File
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceCentresTest {

    /** The list that ships in the app. Unit tests run with the module folder as the working directory. */
    private val shipped = ServiceCentres.parse(File("src/main/assets/service-centres.json").readText())!!

    private fun centre(id: String) = shipped.centres.first { it.id == id }

    @Test
    fun theShippedListIsWellFormed() {
        assertTrue(shipped.version >= 1)
        assertTrue(shipped.centres.isNotEmpty())
        assertEquals(shipped.centres.size, shipped.centres.map { it.id }.toSet().size)
        for (c in shipped.centres) {
            // Every centre is in Egypt, has a place on the map and an Egyptian phone number.
            assertTrue(c.id, c.lat in 22.0..32.0 && c.lon in 24.5..37.0)
            assertTrue(c.id, c.area.isNotEmpty() && c.governorate.isNotEmpty())
            assertNotNull(c.id, c.areaAr)
            assertNotNull(c.id, c.governorateAr)
            assertNotNull(c.id, c.placeId)
            assertTrue(c.id, Regex("\\+20\\d{10}").matches(c.phone!!))
            assertNotNull(c.id, c.hours)
            // Nothing is claimed as authorised without a dealer list to back it.
            assertFalse(c.id, c.authorised)
        }
    }

    @Test
    fun readsHoursIncludingAClosedDay() {
        val abu = centre("abu-youssef-zontes-maadi")
        assertEquals(ServiceCentres.Kind.WORKSHOP, abu.kind)
        assertEquals(ServiceCentres.Hours(15 * 60, 23 * 60), abu.hours!![Calendar.SUNDAY])
        assertEquals(ServiceCentres.Hours(17 * 60, 23 * 60), abu.hours!![Calendar.FRIDAY])
        assertNull(abu.hours!![Calendar.SATURDAY])
        assertEquals(ServiceCentres.Hours(12 * 60, 24 * 60), centre("iride-nasr-city").hours!![Calendar.MONDAY])
    }

    @Test
    fun saysWhenItIsOpenAndWhenThatChanges() {
        val abu = centre("abu-youssef-zontes-maadi")
        // Sunday 4 PM: open until 11 PM.
        assertEquals(ServiceCentres.OpenState.Open(23 * 60), ServiceCentres.openState(abu, Calendar.SUNDAY, 16 * 60))
        // Sunday noon: opens today at 3 PM.
        assertEquals(
            ServiceCentres.OpenState.Closed(Calendar.SUNDAY, 15 * 60, today = true),
            ServiceCentres.openState(abu, Calendar.SUNDAY, 12 * 60),
        )
        // The minute it closes it is closed, and next opens tomorrow.
        assertEquals(
            ServiceCentres.OpenState.Closed(Calendar.MONDAY, 15 * 60, today = false),
            ServiceCentres.openState(abu, Calendar.SUNDAY, 23 * 60),
        )
        // Friday night after closing: Saturday is a day off, so it is Sunday.
        assertEquals(
            ServiceCentres.OpenState.Closed(Calendar.SUNDAY, 15 * 60, today = false),
            ServiceCentres.openState(abu, Calendar.FRIDAY, 23 * 60 + 30),
        )
        // All of Saturday is closed.
        assertEquals(
            ServiceCentres.OpenState.Closed(Calendar.SUNDAY, 15 * 60, today = false),
            ServiceCentres.openState(abu, Calendar.SATURDAY, 16 * 60),
        )
    }

    @Test
    fun closingAtMidnightReadsAsMidnight() {
        val iride = centre("iride-nasr-city")
        assertEquals(ServiceCentres.OpenState.Open(0), ServiceCentres.openState(iride, Calendar.TUESDAY, 23 * 60 + 59))
        // Just past midnight it is closed until noon the same day.
        assertEquals(
            ServiceCentres.OpenState.Closed(Calendar.WEDNESDAY, 12 * 60, today = true),
            ServiceCentres.openState(iride, Calendar.WEDNESDAY, 5),
        )
    }

    @Test
    fun aPlaceOpenPastMidnightIsStillOpenTheNextMorning() {
        val late = shipped.centres.first().copy(
            hours = mapOf(Calendar.THURSDAY to ServiceCentres.Hours(18 * 60, 26 * 60)),
        )
        assertEquals(ServiceCentres.OpenState.Open(2 * 60), ServiceCentres.openState(late, Calendar.FRIDAY, 60))
        assertEquals(
            ServiceCentres.OpenState.Closed(Calendar.THURSDAY, 18 * 60, today = false),
            ServiceCentres.openState(late, Calendar.FRIDAY, 3 * 60),
        )
        assertEquals(ServiceCentres.OpenState.Unknown, ServiceCentres.openState(late.copy(hours = null), Calendar.FRIDAY, 60))
        assertEquals(ServiceCentres.OpenState.Unknown, ServiceCentres.openState(late.copy(hours = emptyMap()), Calendar.FRIDAY, 60))
    }

    @Test
    fun nearestComesFirst() {
        // From Tahrir Square in Cairo, the Alexandria shops are last and about 180 km away.
        val fromCairo = ServiceCentres.byDistance(shipped.centres, 30.0444, 31.2357)
        assertEquals("Cairo", fromCairo.first().first.governorate)
        assertEquals("Alexandria", fromCairo.last().first.governorate)
        assertTrue(fromCairo.zipWithNext().all { (a, b) -> a.second!! <= b.second!! })
        assertTrue(fromCairo.last().second!! in 150_000.0..220_000.0)
        // From Alexandria the order turns round.
        assertEquals("Alexandria", ServiceCentres.byDistance(shipped.centres, 31.2, 29.92).first().first.governorate)
        // Without a position the list keeps its own order and shows no distances.
        val unplaced = ServiceCentres.byDistance(shipped.centres, null, null)
        assertEquals(shipped.centres, unplaced.map { it.first })
        assertTrue(unplaced.all { it.second == null })
    }

    @Test
    fun searchWorksInBothLanguages() {
        fun found(q: String) = shipped.centres.filter { ServiceCentres.matches(it, q) }.map { it.id }
        assertEquals(listOf("abu-youssef-zontes-maadi"), found("maadi"))
        assertEquals(listOf("abu-youssef-zontes-maadi"), found("المعادي"))
        assertEquals(4, found("iride").size)
        assertEquals(listOf("iride-alexandria"), found("iRide  alexandria"))
        assertEquals(2, found("الإسكندرية").size)
        assertEquals(shipped.centres.size, found("   ").size)
        assertTrue(found("nowhere").isEmpty())
    }

    @Test
    fun mapLinkNamesThePlace() {
        val url = ServiceCentres.mapsUrl(centre("abu-youssef-zontes-maadi"))
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=29.9624184,31.3067751&query_place_id=ChIJ3w3wEM1HWBQRjF0Dwq6XPF0",
            url,
        )
        val bare = ServiceCentres.mapsUrl(centre("abu-youssef-zontes-maadi").copy(placeId = null))
        assertEquals("https://www.google.com/maps/search/?api=1&query=29.9624184,31.3067751", bare)
    }

    @Test
    fun badEntriesAreLeftOutAndABadFileIsNoList() {
        val listing = ServiceCentres.parse(
            """{"version":3,"centres":[
                {"id":"ok","name":"Ok","lat":30.0,"lon":31.0,"hours":{"sun":"9:00-17:30","mon":"closed","tue":"17:00-09:00"}},
                {"id":"ok","name":"Same id again","lat":30.0,"lon":31.0},
                {"id":"no-place","name":"No place"},
                {"name":"No id","lat":30.0,"lon":31.0},
                {"id":"far","name":"Not on Earth","lat":300.0,"lon":31.0}
            ]}""",
        )!!
        assertEquals(3, listing.version)
        assertEquals(listOf("ok"), listing.centres.map { it.id })
        // A span that does not read as hours is dropped, so that day counts as closed.
        assertEquals(mapOf(Calendar.SUNDAY to ServiceCentres.Hours(9 * 60, 17 * 60 + 30)), listing.centres[0].hours)
        assertNull(ServiceCentres.parse("not json"))
        assertNull(ServiceCentres.parse("""{"version":1}"""))
    }

    @Test
    fun distanceReadsLikeTheRestOfTheApp() {
        assertEquals("3.2", ServiceCentres.kilometres(3_240.0))
        assertEquals("0.4", ServiceCentres.kilometres(420.0))
        assertEquals("183", ServiceCentres.kilometres(183_400.0))
    }
}
