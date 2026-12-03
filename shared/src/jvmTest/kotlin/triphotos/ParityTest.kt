package triphotos

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compares the Kotlin port with the original Python sorter, on synthetic data
 * produced by tools/make_fixtures.py.
 */
class ParityTest {
    private fun fixture(name: String): JsonElement =
        Json.parseToJsonElement(javaClass.getResource("/fixtures/$name")!!.readText())

    private val JsonElement.str: String? get() = if (this is JsonNull) null else jsonPrimitive.content
    private fun JsonElement.doubleOrNull() = if (this is JsonNull) null else jsonPrimitive.double
    private fun JsonElement.floats() = jsonArray.map { it.jsonPrimitive.double.toFloat() }.toFloatArray()

    @Test
    fun plannerMatchesPython() {
        var renamedTripJoined = false
        for (case in fixture("planner.json").jsonArray.map { it.jsonObject }) {
            val cfg = case["config"]!!.jsonObject
            val home = cfg["home"]!!.jsonArray
            val planner = SortPlanner(
                PlannerConfig(
                    home = GeoPoint(home[0].jsonPrimitive.double, home[1].jsonPrimitive.double),
                    tripKm = cfg["tripKm"]!!.jsonPrimitive.double,
                    tripGapDays = cfg["tripGapDays"]!!.jsonPrimitive.double,
                    tripMinItems = cfg["tripMinItems"]!!.jsonPrimitive.int,
                ),
                // same stand-in for reverse geocoding as the fixture generator
                tripNamer = { "${it.size} lieux" },
            )
            val items = case["items"]!!.jsonArray.map { it.jsonObject }.map { o ->
                val rel = o["rel"]!!.str!!
                val pinned = sortedFolder(rel)
                val lat = o["lat"]!!.doubleOrNull()
                MediaItem(
                    id = rel,
                    wallClockSeconds = o["wall"]!!.jsonPrimitive.long,
                    location = lat?.let { GeoPoint(it, o["lon"]!!.jsonPrimitive.double) },
                    hasCameraMake = o["make"]!!.jsonPrimitive.boolean,
                    pinnedFolder = pinned,
                    theme = if (pinned == null) o["theme"]!!.str else null,
                    reviewCategory = if (pinned == null) o["category"]!!.str else null,
                )
            }
            val expected = case["expected"]!!.jsonArray.map { it.str }
            val actual = planner.plan(items).map { it.destination }
            val diffs = items.indices.filter { expected[it] != actual[it] }
            assertTrue(
                diffs.isEmpty(),
                "seed ${case["seed"]}: ${diffs.size} differences, first: " +
                    diffs.take(5).joinToString { "${items[it].id}: python=${expected[it]} kotlin=${actual[it]}" },
            )
            renamedTripJoined = renamedTripJoined || items.indices.any {
                items[it].pinnedFolder == null && actual[it] == "Voyages/Renamed by hand"
            }
        }
        assertTrue(renamedTripJoined, "no new photo joined the trip renamed by hand: fixtures too weak")
    }

    @Test
    fun clusteringMatchesScipy() {
        val data = fixture("clustering.json").jsonObject
        for (case in data["clusterings"]!!.jsonArray.map { it.jsonObject }) {
            val vectors = case["vectors"]!!.jsonArray.map { it.floats() }
            for ((t, labels) in case["cuts"]!!.jsonObject) {
                val expected = labels.jsonArray.map { it.jsonPrimitive.int }
                val actual = averageLinkageClusters(vectors, t.toDouble())
                assertEquals(partition(expected), partition(actual.toList()), "cut at $t")
            }
            for (p in case["profiles"]!!.jsonArray.map { it.jsonObject }) {
                val members = p["members"]!!.jsonArray.map { vectors[it.jsonPrimitive.int] }
                val profile = GroupProfile.of(members)
                val centre = p["centre"]!!.floats()
                for (k in centre.indices) assertClose(centre[k].toDouble(), profile.centre[k].toDouble(), 1e-5)
                assertClose(p["seuil"]!!.jsonPrimitive.double, profile.threshold, 1e-5)
            }
        }
    }

    @Test
    fun groupMatchingMatchesPython() {
        val m = fixture("clustering.json").jsonObject["matching"]!!.jsonObject
        val actions = mapOf("revoir" to GroupAction.REVIEW, "theme" to GroupAction.THEME, "garder" to GroupAction.KEEP)
        val matcher = GroupMatcher(m["groups"]!!.jsonArray.map { it.jsonObject }.map { g ->
            NamedGroup(
                g["nom"]!!.str!!, actions.getValue(g["action"]!!.str!!),
                GroupProfile(g["centre"]!!.floats(), g["seuil"]!!.jsonPrimitive.double),
            )
        })
        val queries = m["queries"]!!.jsonArray.map { it.floats() }
        val expected = m["expected"]!!.jsonArray
        for ((i, q) in queries.withIndex()) {
            val e = expected[i] as? JsonArray
            val actual = matcher.match(q)
            assertEquals(e?.let { actions.getValue(it[0].str!!) to it[1].str!! },
                actual?.let { it.action to it.folderName }, "query $i")
        }
    }

    /** Clusters as sets of indices, independent of label numbering. */
    private fun partition(labels: List<Int>): Set<Set<Int>> =
        labels.indices.groupBy { labels[it] }.values.map { it.toSet() }.toSet()

    private fun assertClose(expected: Double, actual: Double, tol: Double) =
        assertTrue(abs(expected - actual) <= tol, "expected $expected, got $actual")
}
