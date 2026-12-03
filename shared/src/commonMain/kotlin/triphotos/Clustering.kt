package triphotos

import kotlin.math.sqrt

/**
 * Average-linkage hierarchical clustering on cosine distance, cut at [threshold]:
 * the equivalent of SciPy's `fcluster(linkage(E, "average", "cosine"), t, "distance")`
 * used by `decouvrir` in tri_photos.py.
 *
 * Uses the nearest-neighbour-chain algorithm: O(n²) time, and O(n²) memory for the
 * distance matrix (about 100 MB for 5,000 images).
 *
 * @return a cluster label per vector, numbered from 0 in order of first appearance
 */
fun averageLinkageClusters(vectors: List<FloatArray>, threshold: Double): IntArray {
    val n = vectors.size
    if (n == 0) return IntArray(0)
    require(n.toLong() * (n - 1) / 2 <= Int.MAX_VALUE) { "too many vectors: $n" }

    val norms = DoubleArray(n) { i -> sqrt(vectors[i].sumOf { it.toDouble() * it }) }
    val dist = DoubleArray(n * (n - 1) / 2)
    for (i in 0 until n) for (j in i + 1 until n) {
        var dot = 0.0
        val a = vectors[i]
        val b = vectors[j]
        for (k in a.indices) dot += a[k].toDouble() * b[k]
        dist[index(n, i, j)] = 1.0 - dot / (norms[i] * norms[j])
    }
    fun d(i: Int, j: Int) = if (i < j) dist[index(n, i, j)] else dist[index(n, j, i)]

    val active = BooleanArray(n) { true }
    val size = IntArray(n) { 1 }
    val parent = IntArray(n) { it }
    fun find(x: Int): Int {
        var r = x
        while (parent[r] != r) r = parent[r]
        var c = x
        while (parent[c] != r) { val next = parent[c]; parent[c] = r; c = next }
        return r
    }

    val chain = ArrayList<Int>()
    var remaining = n
    while (remaining > 1) {
        if (chain.isEmpty()) chain += active.indexOfFirst { it }
        var a: Int
        var b: Int
        var best: Double
        while (true) {
            a = chain.last()
            // nearest active cluster; ties keep the previous element of the chain
            b = if (chain.size >= 2) chain[chain.size - 2] else -1
            best = if (b >= 0) d(a, b) else Double.POSITIVE_INFINITY
            for (x in 0 until n) {
                if (!active[x] || x == a) continue
                val dx = d(a, x)
                if (dx < best) { best = dx; b = x }
            }
            if (chain.size >= 2 && b == chain[chain.size - 2]) break
            chain += b
        }
        chain.removeAt(chain.size - 1)
        chain.removeAt(chain.size - 1)

        // Average linkage is monotone, so cutting at the threshold amounts to keeping
        // every merge at or below it, whatever order the chain finds them in.
        if (best <= threshold) parent[find(a)] = find(b)

        // Lance–Williams update: the merged cluster lives in slot b.
        val na = size[a].toDouble()
        val nb = size[b].toDouble()
        for (k in 0 until n) {
            if (!active[k] || k == a || k == b) continue
            val v = (na * d(a, k) + nb * d(b, k)) / (na + nb)
            if (k < b) dist[index(n, k, b)] = v else dist[index(n, b, k)] = v
        }
        size[b] += size[a]
        active[a] = false
        remaining--
    }

    val labels = IntArray(n)
    val ids = HashMap<Int, Int>()
    for (i in 0 until n) labels[i] = ids.getOrPut(find(i)) { ids.size }
    return labels
}

private fun index(n: Int, i: Int, j: Int) = n * i - i * (i + 1) / 2 + (j - i - 1)
