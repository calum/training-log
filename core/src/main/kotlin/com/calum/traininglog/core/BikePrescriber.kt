package com.calum.traininglog.core

/** One block of a ride. [ftpLow]..[ftpHigh] are percent of FTP; [watts] is set only when FTP is known. */
data class BikeSegment(
    val label: String,
    val minutes: Int,
    val ftpLow: Int,
    val ftpHigh: Int,
    val watts: IntRange? = null,
) {
    val wattsText: String? get() = watts?.let { "${it.first}-${it.last} W" }
}

/**
 * A ride sized to a time. Segment minutes always add up to exactly [minutes].
 * [wattsText] (the work target) is null unless FTP is known. [searchHint] never names a proprietary workout.
 */
data class BikePrescription(
    val category: BikeCategory,
    val minutes: Int,
    val segments: List<BikeSegment>,
    val description: String,
    val wattsText: String?,
    val searchHint: String,
)

/**
 * Turns a category and a number of minutes into a ride, or null when it does not fit.
 * The caller steps down ([BikeCategory.stepDown]) on null: a hard session is never cut down.
 * Every number here is a DESIGN choice (docs/bike-coach-spec.md D4).
 */
object BikePrescriber {
    const val MIN_MINUTES = 10
    const val WARM_UP = 10
    const val COOL_DOWN = 5
    private const val SPIN_UP = 5

    private class Shape(val minRep: Int, val maxRep: Int, val maxReps: Int, val rest: Int)

    // Sweet spot: 1-3 blocks of 10-20 min. Threshold: 1-3 blocks of 8-12 min. VO2: 4-6 reps of exactly 3 min.
    // The rest between reps is counted inside the session time. Conservative reading: "4 x 3" includes the 3 recoveries.
    private val shapes = mapOf(
        BikeCategory.SWEET_SPOT to Shape(10, 20, 3, 5),
        BikeCategory.THRESHOLD to Shape(8, 12, 3, 4),
        BikeCategory.VO2MAX to Shape(3, 3, 6, 3),
    )
    private const val VO2_MIN_REPS = 4

    /** Extra cool-down allowed beyond the usual 5 minutes before a hard session is simply too long. DESIGN. */
    private const val LONG_COOL_DOWN_SLACK = 10

    /**
     * The longest sensible session of a hard [category]: warm-up, the most work blocks it uses, the rests between and a
     * cool-down with a little slack, rounded up to 5 minutes (sweet spot 95, threshold 70, VO2max 60). Null for easy
     * categories, which can fill any amount of time. Longer than this, extra time is better as easy riding.
     */
    fun longest(category: BikeCategory): Int? {
        val s = shapes[category] ?: return null
        val raw = WARM_UP + s.maxReps * s.maxRep + (s.maxReps - 1) * s.rest + COOL_DOWN + LONG_COOL_DOWN_SLACK
        return (raw + 4) / 5 * 5
    }

    fun fit(category: BikeCategory, minutes: Int, ftp: Int?): BikePrescription? {
        if (minutes < MIN_MINUTES) return null
        val f = ftp?.takeIf { it > 0 }
        val segs = (if (category.isHard) structured(category, minutes, f) else steady(category, minutes, f)) ?: return null
        check(segs.sumOf { it.minutes } == minutes)
        val work = segs.filter { it.label == category.label || it.label.startsWith("${category.label} ") }
        val watts = if (f != null) work.firstOrNull()?.wattsText else null
        return BikePrescription(
            category, minutes, segs, describe(category, segs, watts), watts,
            "Search MyWhoosh for: ${category.label}, $minutes min",
        )
    }

    private fun seg(label: String, minutes: Int, lo: Int, hi: Int, ftp: Int?) =
        BikeSegment(label, minutes, lo, hi, ftp?.let { Math.round(it * lo / 100.0).toInt()..Math.round(it * hi / 100.0).toInt() })

    private fun steady(c: BikeCategory, m: Int, ftp: Int?): List<BikeSegment> =
        listOf(seg("Spin-up", SPIN_UP, 45, 55, ftp), seg(c.label, m - SPIN_UP, c.ftpLow, c.ftpHigh, ftp))

    private fun structured(c: BikeCategory, m: Int, ftp: Int?): List<BikeSegment>? {
        val s = shapes.getValue(c)
        val avail = m - WARM_UP - COOL_DOWN
        // Pick the layout with the most work; on a tie, fewer reps. The leftover goes to the cool-down.
        var best: Triple<Int, Int, Int>? = null // reps, repLen, total work
        for (r in 1..s.maxReps) {
            if (c == BikeCategory.VO2MAX && r < VO2_MIN_REPS) continue
            val len = minOf(s.maxRep, (avail - (r - 1) * s.rest) / r)
            if (len < s.minRep) continue
            val total = r * len
            if (best == null || total > best.third) best = Triple(r, len, total)
        }
        val (reps, len, total) = best ?: return null
        val out = mutableListOf(seg("Warm-up", WARM_UP, 50, 65, ftp))
        for (i in 1..reps) {
            out += seg("${c.label} ${if (reps > 1) "$i of $reps" else "block"}", len, c.ftpLow, c.ftpHigh, ftp)
            if (i < reps) out += seg("Easy spin", s.rest, 45, 55, ftp)
        }
        out += seg("Cool-down", avail - total - (reps - 1) * s.rest + COOL_DOWN, 45, 55, ftp)
        return out
    }

    private fun describe(c: BikeCategory, segs: List<BikeSegment>, watts: String?): String {
        val work = segs.filter { it.label.startsWith(c.label) }
        val pct = "${c.ftpLow}-${c.ftpHigh}% FTP" + (watts?.let { " ($it)" } ?: "")
        return if (!c.isHard) {
            "${c.label}, steady ${work.first().minutes} min at $pct, after a ${segs.first().minutes} min spin-up."
        } else {
            val shape = if (work.size == 1) "${work[0].minutes} min" else "${work.size} x ${work[0].minutes} min"
            "${c.label}, $shape at $pct, with ${segs.first().minutes} min warm-up and ${segs.last().minutes} min cool-down."
        }
    }
}
