package com.z150x.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripShareTest {

    /** Points every ~55.6 m along a meridian, from [fromLat] to [toLat]. */
    private fun line(fromLat: Double, toLat: Double, lon: Double = 31.3): List<TrackPoint> {
        val steps = Math.round(Math.abs(toLat - fromLat) / STEP).toInt()
        val dir = if (toLat >= fromLat) 1 else -1
        return List(steps + 1) { i -> TrackPoint(fromLat + dir * i * STEP, lon, i * 1000L, 10f) }
    }

    @Test
    fun withoutHidingTheWholeTrackIsOnePiece() {
        val track = line(30.0, 30.02)
        assertEquals(listOf(track), TripShare.visibleSegments(track, hideEnds = false))
    }

    @Test
    fun hidingDropsEverythingWithin300mOfBothEnds() {
        val track = line(30.0, 30.02) // about 2.2 km
        val pieces = TripShare.visibleSegments(track, hideEnds = true)
        assertEquals(1, pieces.size)
        val shown = pieces[0]
        for (p in shown) {
            assertTrue(TripShare.meters(p, track.first()) > 300.0)
            assertTrue(TripShare.meters(p, track.last()) > 300.0)
        }
        // Only what the radius covers is lost: the first point shown is the first one outside it.
        assertEquals(track[6], shown.first())
        assertEquals(track[track.size - 7], shown.last())
    }

    @Test
    fun aRideThatComesBackPastItsStartDoesNotDrawThatStreet() {
        // North a kilometre, back through the start, then a kilometre south and stop there.
        val track = line(30.0, 30.01) + line(30.01, 30.0).drop(1) + line(30.0, 29.99).drop(1)
        val start = track.first()
        val pieces = TripShare.visibleSegments(track, hideEnds = true)
        assertEquals(2, pieces.size)
        for (piece in pieces) for (p in piece) {
            assertTrue(TripShare.meters(p, start) > 300.0)
            assertTrue(TripShare.meters(p, track.last()) > 300.0)
        }
    }

    @Test
    fun aRideThatNeverLeavesTheRadiusShowsNoRoute() {
        val track = line(30.0, 30.002) // about 220 m
        assertTrue(TripShare.visibleSegments(track, hideEnds = true).isEmpty())
        assertNull(TripShare.projector(emptyList(), 0f, 0f, 100f, 100f))
    }

    @Test
    fun tooFewPointsIsNoRouteEitherWay() {
        val one = listOf(TrackPoint(30.0, 31.0, 0L, 0f))
        assertTrue(TripShare.visibleSegments(one, hideEnds = false).isEmpty())
        assertTrue(TripShare.visibleSegments(emptyList(), hideEnds = true).isEmpty())
    }

    @Test
    fun metersMatchesAKnownDistance() {
        // One thousandth of a degree of latitude is about 111.2 m.
        val d = TripShare.meters(TrackPoint(30.0, 31.0, 0L, 0f), TrackPoint(30.001, 31.0, 0L, 0f))
        assertEquals(111.2, d, 0.5)
    }

    @Test
    fun durationIsWholeHoursAndMinutes() {
        assertEquals(1 to 12, TripShare.durationParts(72 * 60_000L + 59_000L))
        assertEquals(0 to 45, TripShare.durationParts(45 * 60_000L))
        assertEquals(0 to 0, TripShare.durationParts(59_000L))
        assertEquals(0 to 0, TripShare.durationParts(-5L))
    }

    @Test
    fun distanceHasOneDecimalBelowAHundred() {
        assertEquals("42.6", TripShare.distanceNumber(42.64))
        assertEquals("0.0", TripShare.distanceNumber(0.0))
        assertEquals("99.9", TripShare.distanceNumber(99.94))
        assertEquals("100", TripShare.distanceNumber(99.96))
        assertEquals("132", TripShare.distanceNumber(132.4))
    }

    @Test
    fun routeIsPlacedInsideTheBoxWithItsShapeKept() {
        val south = TrackPoint(30.0, 31.0, 0L, 0f)
        val north = TrackPoint(30.01, 31.02, 1000L, 0f)
        val p = TripShare.projector(listOf(listOf(south, north)), 10f, 20f, 110f, 120f)
        assertNotNull(p)
        p!!
        // East-west is the longer side here, so it fills the box's width...
        assertEquals(10f, p.x(south), 0.01f)
        assertEquals(110f, p.x(north), 0.01f)
        // ...north is up, and the shorter side is centred with equal space above and below.
        assertTrue(p.y(north) < p.y(south))
        assertEquals(p.y(north) - 20f, 120f - p.y(south), 0.01f)
        // 0.01 deg of latitude against 0.02 deg of longitude at 30 N is about 0.577 : 1.
        assertEquals(0.577f, (p.y(south) - p.y(north)) / 100f, 0.005f)
    }

    @Test
    fun thinningKeepsBothEnds() {
        val track = line(30.0, 30.05)
        val thinned = TripShare.thin(track, 50)
        assertEquals(50, thinned.size)
        assertEquals(track.first(), thinned.first())
        assertEquals(track.last(), thinned.last())
        assertEquals(track, TripShare.thin(track, track.size))
    }

    private companion object {
        const val STEP = 0.0005
    }
}
