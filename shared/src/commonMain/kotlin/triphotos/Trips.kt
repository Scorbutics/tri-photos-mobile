package triphotos

import kotlin.math.abs

/**
 * Splits a chronological sequence into trips (`find_trips` in tri_commun.py): runs of
 * items far from home, ended by a return home or by a gap longer than [gapDays].
 * An item without GPS takes the status of the GPS item closest in time (12 h max),
 * otherwise it is "unknown": it neither joins nor ends a trip.
 *
 * @param points location of each item, null when unknown
 * @param times wall-clock seconds of each item, sorted ascending
 * @return trips, as lists of indices into [points]
 */
fun findTrips(
    points: List<GeoPoint?>,
    times: LongArray,
    home: GeoPoint,
    tripKm: Double,
    gapDays: Double,
): List<List<Int>> {
    val n = points.size
    require(times.size == n) { "points and times differ in size" }
    val gps = (0 until n).filter { points[it] != null }
    val away = arrayOfNulls<Boolean>(n)
    for (i in gps) away[i] = haversineKm(points[i]!!, home) > tripKm

    if (gps.isNotEmpty()) {
        val gpsTimes = LongArray(gps.size) { times[gps[it]] }
        for (i in 0 until n) {
            if (away[i] != null) continue
            val k = lowerBound(gpsTimes, times[i])
            var best = Long.MAX_VALUE
            var bestItem = -1
            for (c in intArrayOf(k - 1, k)) {
                if (c !in gps.indices) continue
                val d = abs(gpsTimes[c] - times[i])
                if (d < best || (d == best && gps[c] < bestItem)) {
                    best = d
                    bestItem = gps[c]
                }
            }
            if (best <= 12 * 3_600L) away[i] = away[bestItem]
        }
    }

    val gapSeconds = gapDays * 86_400.0
    val trips = mutableListOf<List<Int>>()
    var current = mutableListOf<Int>()
    for (i in 0 until n) {
        when (away[i]) {
            true -> {
                if (current.isNotEmpty() && times[i] - times[current.last()] > gapSeconds) {
                    trips += current
                    current = mutableListOf()
                }
                current += i
            }
            false -> if (current.isNotEmpty()) {  // back home
                trips += current
                current = mutableListOf()
            }
            null -> Unit
        }
    }
    if (current.isNotEmpty()) trips += current
    return trips
}

/** First index whose value is >= [key] (Python's bisect_left). */
private fun lowerBound(sorted: LongArray, key: Long): Int {
    var lo = 0
    var hi = sorted.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (sorted[mid] < key) lo = mid + 1 else hi = mid
    }
    return lo
}
