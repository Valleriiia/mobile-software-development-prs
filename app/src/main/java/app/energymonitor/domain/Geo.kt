package app.energymonitor.domain

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Географічна точка (градуси). Не залежить від Google Maps: його LatLng лишається в UI-шарі. */
data class GeoPoint(val latitude: Double, val longitude: Double) {
    val isValid: Boolean get() = latitude in -90.0..90.0 && longitude in -180.0..180.0
}

/** Прямокутник, що охоплює набір точок; потрібен, щоб камера мапи показала всі маркери. */
data class GeoBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double
) {
    val center: GeoPoint get() = GeoPoint((south + north) / 2.0, (west + east) / 2.0)

    /** Усі точки збігаються (або точка одна): масштабувати "під рамку" немає сенсу. */
    val isSinglePoint: Boolean get() = south == north && west == east

    companion object {
        fun of(points: List<GeoPoint>): GeoBounds? {
            if (points.isEmpty()) return null
            return GeoBounds(
                south = points.minOf { it.latitude },
                west = points.minOf { it.longitude },
                north = points.maxOf { it.latitude },
                east = points.maxOf { it.longitude }
            )
        }
    }
}

/** Стан визначення позиції користувача для банера на екрані. */
sealed interface LocationState {
    /** Дозвіл не надано: мапа працює, але позиції користувача немає. */
    object PermissionDenied : LocationState

    /** Дозвіл є, перше визначення позиції ще триває. */
    object Searching : LocationState

    data class Fix(val point: GeoPoint) : LocationState

    data class Failed(val message: String) : LocationState
}

object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /** Відстань по поверхні Землі між двома точками за формулою гаверсинусів, метри. */
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(h)))
    }

    /** "230 м", "1.4 км", "412 км": точність залежить від масштабу відстані. */
    fun formatDistance(meters: Double): String = when {
        meters < 1_000 -> "${Math.round(meters)} м"
        meters < 10_000 -> "${(meters / 1000).fmt(1)} км"
        else -> "${Math.round(meters / 1000)} км"
    }
}
