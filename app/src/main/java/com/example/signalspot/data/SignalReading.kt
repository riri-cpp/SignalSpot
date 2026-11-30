@file:Suppress("unused")

package com.example.signalspot.data

import java.util.Locale
import kotlin.math.floor

data class SignalReading(
    val id: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val gridKey: String = "",
    val accuracy: Float = 0f,
    val carrier: String = "",
    val networkType: String = "",
    val dbm: Int = 0,
    val level: Int = 0,
    val wifiDbm: Int? = null,
    val timestamp: Long = 0L,
)

const val GRID_SIZE = 0.0002

fun gridKeyFor(lat: Double, lng: Double): String {
    val row = floor(lat / GRID_SIZE).toLong()
    val col = floor(lng / GRID_SIZE).toLong()
    return "${row}_$col"
}

/**
 * Normalizes Philippine carrier names and numeric MCC+MNC PLMN codes
 * (e.g. 51566 -> DITO, 51503/51505 -> Smart, 51502 -> Globe) so readings
 * from all Android brands match the map filters and carrier comparisons.
 */
fun normalizeCarrierName(raw: String): String {
    val trimmed = raw.trim()
    val lower = trimmed.lowercase(Locale.ROOT)
    val digitsOnly = trimmed.filter { it.isDigit() }
    return when {
        "dito" in lower || digitsOnly == "51566" || "51566" in digitsOnly -> "DITO"
        "smart" in lower || "tnt" in lower || "talk 'n text" in lower || "sun" in lower ||
            digitsOnly == "51503" || digitsOnly == "51505" || digitsOnly == "51518" -> "Smart"
        "globe" in lower || lower == "tm" || "touch mobile" in lower || "islacom" in lower ||
            digitsOnly == "51502" || digitsOnly == "51501" -> "Globe"
        else -> trimmed.ifEmpty { "Unknown" }
    }
}
