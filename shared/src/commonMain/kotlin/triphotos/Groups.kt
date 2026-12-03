package triphotos

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/** What the user decided for a discovered group. */
enum class GroupAction { KEEP, REVIEW, THEME }

/**
 * A discovered group, as saved in categories.json: its "average portrait" (unit
 * centre) and the similarity a new image needs to belong to it.
 */
data class GroupProfile(val centre: FloatArray, val threshold: Double) {
    override fun equals(other: Any?) =
        other is GroupProfile && centre.contentEquals(other.centre) && threshold == other.threshold
    override fun hashCode() = centre.contentHashCode() * 31 + threshold.hashCode()

    companion object {
        /**
         * Profile of a group (`decouvrir` in tri_photos.py): the normalised mean of its
         * embeddings, and a threshold a little below its least typical members
         * (10th percentile of their similarity to the centre, minus 0.02, at least 0.5).
         */
        fun of(members: List<FloatArray>): GroupProfile {
            require(members.isNotEmpty()) { "empty group" }
            val dim = members[0].size
            val mean = DoubleArray(dim)
            for (m in members) for (k in 0 until dim) mean[k] += m[k].toDouble()
            val norm = sqrt(mean.sumOf { it * it })
            val centre = DoubleArray(dim) { mean[it] / norm }
            val sims = members.map { m -> (0 until dim).sumOf { m[it] * centre[it] } }
            val threshold = max(0.5, percentile(sims, 10.0) - 0.02)
            return GroupProfile(FloatArray(dim) { centre[it].toFloat() }, threshold)
        }
    }
}

/** A group the user named, with a choice that has an effect (review or theme). */
data class NamedGroup(val name: String, val action: GroupAction, val profile: GroupProfile)

data class GroupMatch(val action: GroupAction, val folderName: String)

/**
 * Recognises the named groups in new images (`Groups` in tri_ia.py): the most similar
 * centre wins if the image is at least as similar as that group's threshold.
 * "Keep" groups have no effect and are ignored.
 */
class GroupMatcher(groups: List<NamedGroup>) {
    private val groups = groups.filter { it.action != GroupAction.KEEP }

    fun match(embedding: FloatArray): GroupMatch? {
        if (groups.isEmpty()) return null
        var best = -1
        var bestSim = Double.NEGATIVE_INFINITY
        for ((i, g) in groups.withIndex()) {
            val c = g.profile.centre
            var s = 0.0
            for (k in c.indices) s += c[k].toDouble() * embedding[k]
            if (s > bestSim) { bestSim = s; best = i }
        }
        val g = groups[best]
        if (bestSim < g.profile.threshold) return null
        return GroupMatch(g.action, safeName(g.name, fallback = "groupe"))
    }
}

/** NumPy's default (linear) percentile. */
internal fun percentile(values: List<Double>, q: Double): Double {
    val s = values.sorted()
    val pos = q / 100.0 * (s.size - 1)
    val lo = floor(pos).toInt()
    val hi = minOf(lo + 1, s.size - 1)
    return s[lo] + (s[hi] - s[lo]) * (pos - lo)
}
