package triphotos

import kotlin.math.max

/**
 * One photo or video, as the platform reads it.
 *
 * @param wallClockSeconds see [civilDate]
 * @param hasCameraMake the metadata names a camera brand ("Apple", "samsung"…)
 * @param pinnedFolder folder it is already sorted into ([sortedFolder]), or null if new
 * @param theme "Dossier thème" group it belongs to, if any
 * @param reviewCategory "À revoir" group it belongs to, if any
 */
data class MediaItem(
    val id: String,
    val wallClockSeconds: Long,
    val location: GeoPoint?,
    val hasCameraMake: Boolean,
    val pinnedFolder: String?,
    val theme: String?,
    val reviewCategory: String?,
) {
    /** Taken by an identifiable camera, or geotagged. */
    val hasOrigin: Boolean get() = hasCameraMake || location != null
}

data class PlannerConfig(
    val home: GeoPoint,
    val tripKm: Double = 100.0,
    val tripGapDays: Double = 3.0,
    val tripMinItems: Int = 8,
)

/** Names a trip from the locations of its items (offline reverse geocoding). */
fun interface TripNamer {
    fun name(locations: List<GeoPoint>): String
}

/** Used until an offline geocoder is bundled: every trip is called "Voyage". */
object NoPlaceNames : TripNamer {
    override fun name(locations: List<GeoPoint>) = "Voyage"
}

enum class PlacementReason { ALREADY_SORTED, TRIP, THEME, MONTH, MONTH_UNKNOWN_ORIGIN, REVIEW }

data class Placement(val item: MediaItem, val destination: String, val reason: PlacementReason)

/**
 * Decides where each item goes, without touching anything: step 4 of `build_plan` in
 * tri_photos.py (trips, themes, months) and its final assignment.
 *
 * Not ported yet: CLIP categories and quality checks (`--revoir-auto`) and
 * near-duplicates, which need image embeddings.
 */
class SortPlanner(
    private val config: PlannerConfig,
    private val tripNamer: TripNamer = NoPlaceNames,
) {
    fun plan(items: List<MediaItem>): List<Placement> {
        // Items already sorted (except _A_REVOIR) take part in trip detection: a new
        // photo taken during a sorted trip joins its folder, whatever it is now called.
        val keptAll = items.indices.filter { i ->
            val p = items[i]
            if (p.pinnedFolder != null) !p.pinnedFolder.startsWith(REVIEW_ROOT)
            else p.reviewCategory == null
        }.sortedBy { items[it].wallClockSeconds }
        // Only items of known origin define trips: a picture received during a trip
        // must not join it, nor split it.
        val kept = keptAll.filter { items[it].pinnedFolder != null || items[it].hasOrigin }
        val times = LongArray(kept.size) { items[kept[it]].wallClockSeconds }
        val trips = findTrips(
            kept.map { items[it].location }, times, config.home, config.tripKm, config.tripGapDays,
        )

        val tripOf = HashMap<Int, String>()  // index in items -> trip folder
        for (trip in trips) {
            val fresh = trip.filter { items[kept[it]].pinnedFolder == null }
            if (fresh.isEmpty()) continue
            // If new items join several sorted trips, each goes to the closest in time.
            val spans = LinkedHashMap<String, LongArray>()
            for (i in trip) {
                val folder = items[kept[i]].pinnedFolder ?: continue
                if (!folder.startsWith("Voyages/")) continue
                val s = spans.getOrPut(folder) { longArrayOf(times[i], times[i]) }
                s[0] = minOf(s[0], times[i])
                s[1] = maxOf(s[1], times[i])
            }
            if (spans.isNotEmpty()) {
                for (i in fresh) {
                    tripOf[kept[i]] = spans.keys.minBy { f ->
                        val s = spans.getValue(f)
                        max(max(s[0] - times[i], times[i] - s[1]), 0L)
                    }
                }
            } else if (trip.size >= config.tripMinItems) {
                val coords = trip.mapNotNull { items[kept[it]].location }
                val label = if (coords.isEmpty()) "Voyage" else safeName(tripNamer.name(coords))
                val folder = "Voyages/${civilDate(times[trip[0]]).isoDate()}_Voyage_$label"
                for (i in fresh) tripOf[kept[i]] = folder
            }
        }

        val result = arrayOfNulls<Placement>(items.size)
        for (i in keptAll) {
            val p = items[i]
            if (p.pinnedFolder != null) continue
            val trip = tripOf[i]
            result[i] = when {
                trip != null -> Placement(p, trip, PlacementReason.TRIP)
                p.theme != null -> Placement(p, "Themes/${p.theme}", PlacementReason.THEME)
                else -> Placement(
                    p, civilDate(p.wallClockSeconds).monthFolder(),
                    if (p.hasOrigin) PlacementReason.MONTH else PlacementReason.MONTH_UNKNOWN_ORIGIN,
                )
            }
        }
        return items.mapIndexed { i, p ->
            result[i] ?: when {
                p.pinnedFolder != null -> Placement(p, p.pinnedFolder, PlacementReason.ALREADY_SORTED)
                else -> Placement(p, "$REVIEW_ROOT/${p.reviewCategory}", PlacementReason.REVIEW)
            }
        }
    }
}
