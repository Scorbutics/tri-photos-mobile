package triphotos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Small unit tests; they also run on iOS (Kotlin/Native) in CI. */
class SharedTest {
    private val home = GeoPoint(48.8566, 2.3522)
    private val far = GeoPoint(45.7640, 4.8357)  // ~390 km
    private val day = 86_400L
    private val t0 = 1_700_000_000L

    @Test
    fun civilDates() {
        assertEquals(CivilDate(1970, 1, 1), civilDate(0))
        assertEquals(CivilDate(1969, 12, 31), civilDate(-1))
        assertEquals(CivilDate(2024, 2, 29), civilDate(1_709_164_800))
        assertEquals("2024/2024-02", civilDate(1_709_164_800).monthFolder())
    }

    @Test
    fun safeNames() {
        assertEquals("Reçus_tickets", safeName("Reçus & tickets"))
        assertEquals("Voyage", safeName("  /  "))
        assertEquals("groupe", safeName("", fallback = "groupe"))
        assertEquals(60, safeName("a".repeat(80)).length)
    }

    @Test
    fun sortedFolders() {
        assertEquals("2024/2024-03", sortedFolder("2024/2024-03/IMG_1.jpg"))
        assertEquals("Voyages/Rome", sortedFolder("Voyages/Rome/IMG_1.jpg"))
        assertNull(sortedFolder("IMG_1.jpg"))
        assertNull(sortedFolder("Import/IMG_1.jpg"))
        assertNull(sortedFolder("2024/2023-03/IMG_1.jpg"))
    }

    @Test
    fun tripsEndAtHomeOrAfterAGap() {
        val points = listOf(home, far, null, far, home, far, far)
        val times = longArrayOf(t0, t0 + day, t0 + day + 3_600, t0 + 2 * day, t0 + 3 * day,
            t0 + 4 * day, t0 + 9 * day)
        assertEquals(listOf(listOf(1, 2, 3), listOf(5), listOf(6)),
            findTrips(points, times, home, tripKm = 100.0, gapDays = 3.0))
    }

    @Test
    fun plannerSortsByTripThenMonth() {
        fun item(id: String, t: Long, where: GeoPoint?, make: Boolean = true) =
            MediaItem(id, t, where, make, pinnedFolder = null, theme = null, reviewCategory = null)
        val items = (0 until 3).map { item("far$it", t0 + it * 3_600, far) } +
            item("home", t0 + day, home) +
            item("received", t0 + 3_600, null, make = false)
        val plan = SortPlanner(PlannerConfig(home, tripMinItems = 3), { "Lyon" }).plan(items)
        assertEquals(
            listOf("Voyages/2023-11-14_Voyage_Lyon", "Voyages/2023-11-14_Voyage_Lyon",
                "Voyages/2023-11-14_Voyage_Lyon", "2023/2023-11", "2023/2023-11"),
            plan.map { it.destination },
        )
        assertEquals(PlacementReason.MONTH_UNKNOWN_ORIGIN, plan.last().reason)
    }

    @Test
    fun clustersSeparateDistinctDirections() {
        val v = listOf(floatArrayOf(1f, 0f), floatArrayOf(0.99f, 0.05f), floatArrayOf(0f, 1f),
            floatArrayOf(0.05f, 0.99f))
        val labels = averageLinkageClusters(v, 0.1)
        assertEquals(listOf(0, 0, 1, 1), labels.toList())
    }
}
