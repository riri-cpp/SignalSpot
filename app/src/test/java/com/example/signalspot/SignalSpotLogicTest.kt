package com.example.signalspot

import com.example.signalspot.data.GRID_SIZE
import com.example.signalspot.data.SignalReading
import com.example.signalspot.data.gridKeyFor
import com.example.signalspot.data.normalizeCarrierName
import com.example.signalspot.map.SignalLevel
import com.example.signalspot.map.buildGridSquares
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalSpotLogicTest {

    @Test
    fun gridKeyFor_snapsNearbyCoordinatesIntoSame22mSquare() {
        val k1 = gridKeyFor(13.78471, 121.07351)
        val k2 = gridKeyFor(13.78478, 121.07358)
        val kFar = gridKeyFor(13.78471 + GRID_SIZE * 2, 121.07351)
        assertEquals(k1, k2)
        assertNotEquals(k1, kFar)
    }

    @Test
    fun normalizeCarrierName_mapsPhilippinePlmnCodesAndBrands() {
        assertEquals("DITO", normalizeCarrierName("51566"))
        assertEquals("DITO", normalizeCarrierName("515-66"))
        assertEquals("DITO", normalizeCarrierName("DITO Telecommunity"))
        assertEquals("Smart", normalizeCarrierName("51503"))
        assertEquals("Smart", normalizeCarrierName("51505"))
        assertEquals("Smart", normalizeCarrierName("TNT"))
        assertEquals("Globe", normalizeCarrierName("51502"))
        assertEquals("Globe", normalizeCarrierName("TM"))
        assertEquals("Globe", normalizeCarrierName("Globe Telecom-PH"))
        assertEquals("Unknown", normalizeCarrierName(""))
    }

    @Test
    fun buildGridSquares_missingSmartWithStrongGlobe_isStrongGreen() {
        val lat = 13.7847
        val lng = 121.0735
        val key = gridKeyFor(lat, lng)
        val readings = listOf(
            // Stray blank Unknown 0-bar record (e.g. phone without readable SIM)
            SignalReading(
                id = "u1", lat = lat, lng = lng, gridKey = key,
                carrier = "Unknown", networkType = "Unknown", dbm = 0, level = 0, timestamp = 1000L
            ),
            // Strong Globe 4G reading; no Smart reading in this square
            SignalReading(
                id = "g1", lat = lat, lng = lng, gridKey = key,
                carrier = "Globe", networkType = "4G", dbm = -82, level = 4, timestamp = 2000L
            )
        )

        val squares = buildGridSquares(readings, carrierFilter = "All", networkFilter = "All")
        assertEquals(1, squares.size)
        assertEquals(SignalLevel.STRONG, squares.first().level)
        assertEquals(4.0, squares.first().avgBars, 0.01)
    }

    @Test
    fun buildGridSquares_ditoPlmn51566_appearsUnderDitoFilter() {
        val lat = 13.7849
        val lng = 121.0737
        val readings = listOf(
            SignalReading(
                id = "d1", lat = lat, lng = lng, gridKey = gridKeyFor(lat, lng),
                carrier = "51566", networkType = "5G", dbm = -78, level = 4, timestamp = 3000L
            )
        )

        val ditoSquares = buildGridSquares(readings, carrierFilter = "DITO", networkFilter = "All")
        assertEquals(1, ditoSquares.size)
        assertEquals(SignalLevel.STRONG, ditoSquares.first().level)
    }

    @Test
    fun buildGridSquares_singleStray2GDoesNotOverrideStrong4G() {
        val lat = 13.7851
        val lng = 121.0739
        val key = gridKeyFor(lat, lng)
        val readings = listOf(
            SignalReading(id = "1", lat = lat, lng = lng, gridKey = key, carrier = "Smart", networkType = "4G", dbm = -80, level = 4, timestamp = 1000L),
            SignalReading(id = "2", lat = lat, lng = lng, gridKey = key, carrier = "Smart", networkType = "4G", dbm = -84, level = 4, timestamp = 2000L),
            SignalReading(id = "3", lat = lat, lng = lng, gridKey = key, carrier = "Smart", networkType = "2G", dbm = -95, level = 3, timestamp = 3000L)
        )

        val squares = buildGridSquares(readings, carrierFilter = "Smart", networkFilter = "All")
        assertEquals(1, squares.size)
        assertEquals(SignalLevel.STRONG, squares.first().level)
    }

    @Test
    fun buildGridSquares_majority2GDowngradesToWeakRed() {
        val lat = 13.7853
        val lng = 121.0741
        val key = gridKeyFor(lat, lng)
        val readings = listOf(
            SignalReading(id = "1", lat = lat, lng = lng, gridKey = key, carrier = "Globe", networkType = "2G", dbm = -92, level = 3, timestamp = 1000L),
            SignalReading(id = "2", lat = lat, lng = lng, gridKey = key, carrier = "Globe", networkType = "2G", dbm = -94, level = 3, timestamp = 2000L)
        )

        val squares = buildGridSquares(readings, carrierFilter = "All", networkFilter = "All")
        assertEquals(1, squares.size)
        assertEquals(SignalLevel.WEAK, squares.first().level)
    }

    @Test
    fun buildGridSquares_equalCarrierWeightingOnAllFilter() {
        val lat = 13.7855
        val lng = 121.0743
        val key = gridKeyFor(lat, lng)
        // Smart has 4 weak readings (1 bar); Globe has 1 strong reading (4 bars)
        // Per-carrier average: (1.0 + 4.0) / 2 = 2.5 -> FAIR (Amber)
        val readings = listOf(
            SignalReading(id = "s1", lat = lat, lng = lng, gridKey = key, carrier = "Smart", networkType = "4G", dbm = -112, level = 1, timestamp = 1000L),
            SignalReading(id = "s2", lat = lat, lng = lng, gridKey = key, carrier = "Smart", networkType = "4G", dbm = -114, level = 1, timestamp = 2000L),
            SignalReading(id = "s3", lat = lat, lng = lng, gridKey = key, carrier = "Smart", networkType = "4G", dbm = -113, level = 1, timestamp = 3000L),
            SignalReading(id = "s4", lat = lat, lng = lng, gridKey = key, carrier = "Smart", networkType = "4G", dbm = -115, level = 1, timestamp = 4000L),
            SignalReading(id = "g1", lat = lat, lng = lng, gridKey = key, carrier = "Globe", networkType = "4G", dbm = -78, level = 4, timestamp = 5000L)
        )

        val allSquares = buildGridSquares(readings, carrierFilter = "All", networkFilter = "All")
        assertEquals(1, allSquares.size)
        assertEquals(2.5, allSquares.first().avgBars, 0.01)
        assertEquals(SignalLevel.FAIR, allSquares.first().level)

        val globeOnly = buildGridSquares(readings, carrierFilter = "Globe", networkFilter = "All")
        assertEquals(SignalLevel.STRONG, globeOnly.first().level)

        val smartOnly = buildGridSquares(readings, carrierFilter = "Smart", networkFilter = "All")
        assertEquals(SignalLevel.WEAK, smartOnly.first().level)
    }

    @Test
    fun buildGridSquares_filtersOutInvalidZeroCoordinates() {
        val readings = listOf(
            SignalReading(id = "z1", lat = 0.0, lng = 0.0, carrier = "Smart", networkType = "4G", level = 4)
        )
        val squares = buildGridSquares(readings, carrierFilter = "All", networkFilter = "All")
        assertTrue(squares.isEmpty())
    }
}
