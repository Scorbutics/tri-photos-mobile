package triphotos

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class GeoPoint(val latitude: Double, val longitude: Double)

/** Great-circle distance in km (same formula as `haversine_km` in tri_commun.py). */
fun haversineKm(a: GeoPoint, b: GeoPoint): Double {
    val r = 6371.0
    val p1 = radians(a.latitude)
    val p2 = radians(b.latitude)
    val dp = p2 - p1
    val dl = radians(b.longitude - a.longitude)
    val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
    return 2 * r * asin(sqrt(h))
}

private fun radians(deg: Double) = deg * kotlin.math.PI / 180.0
