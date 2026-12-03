package triphotos

/**
 * Dates are "wall clock" times, as in the Python script: the local time shown on the
 * camera, without a time zone. They are stored as seconds since 1970-01-01T00:00:00
 * *as if that wall time were UTC*, so differences between two dates are plain
 * subtractions and no time zone database is needed.
 */
data class CivilDate(val year: Int, val month: Int, val day: Int) {
    /** 2024-03-07 */
    fun isoDate(): String = "${pad(year, 4)}-${pad(month, 2)}-${pad(day, 2)}"

    /** 2024/2024-03 */
    fun monthFolder(): String = "${pad(year, 4)}/${pad(year, 4)}-${pad(month, 2)}"
}

/** Calendar date of a wall-clock time (Howard Hinnant's days-to-civil algorithm). */
fun civilDate(wallClockSeconds: Long): CivilDate {
    val z = wallClockSeconds.floorDiv(86_400L) + 719_468L
    val era = z.floorDiv(146_097L)
    val doe = z - era * 146_097L
    val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val day = doy - (153 * mp + 2) / 5 + 1
    val month = if (mp < 10) mp + 3 else mp - 9
    val year = yoe + era * 400 + (if (month <= 2) 1 else 0)
    return CivilDate(year.toInt(), month.toInt(), day.toInt())
}

private fun pad(n: Int, width: Int) = n.toString().padStart(width, '0')
