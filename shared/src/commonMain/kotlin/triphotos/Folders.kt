package triphotos

/** Top-level folders of the sorted structure (plus YYYY/YYYY-MM/). */
val SORTED_TOP = setOf(REVIEW_ROOT, "Voyages", "Themes")
const val REVIEW_ROOT = "_A_REVOIR"

/**
 * Folder-safe name: letters, digits, '-' and '_' kept, everything else becomes '_',
 * at most 60 characters (`safe_name` in tri_commun.py).
 *
 * The Python version always falls back to "Voyage"; [fallback] makes that explicit,
 * because a group without a name should not be called "Voyage".
 */
fun safeName(s: String, fallback: String = "Voyage"): String {
    val keep = buildString {
        for (c in s) append(if (c.isLetterOrDigit() || c.isNumberLike() || c in " -_") c else ' ')
    }
    val joined = keep.split(' ').filter { it.isNotEmpty() }.joinToString("_")
    return joined.take(60).ifEmpty { fallback }
}

// Python's str.isalnum() also accepts numbers such as '²' or 'Ⅻ'.
private fun Char.isNumberLike() =
    category == CharCategory.LETTER_NUMBER || category == CharCategory.OTHER_NUMBER

private val YEAR = Regex("[0-9]{4}")

/**
 * Folder an item is already sorted into, given its path relative to the library root
 * (`sorted_folder` in tri_commun.py): `_A_REVOIR/…`, `Voyages/…`, `Themes/…` or
 * `YYYY/YYYY-MM/…`. Anything else (root, `Import/`…) is new and will be sorted.
 */
fun sortedFolder(relativePath: String): String? {
    val parts = relativePath.split('/').filter { it.isNotEmpty() && it != "." }.dropLast(1)
    if (parts.isEmpty()) return null
    val first = parts[0]
    val sorted = first in SORTED_TOP ||
        (parts.size >= 2 && YEAR.matches(first) && Regex("$first-[0-9]{2}").matches(parts[1]))
    return if (sorted) parts.joinToString("/") else null
}
