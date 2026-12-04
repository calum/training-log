package com.calum.traininglog.core

import kotlin.math.roundToInt

/** Training load for a ride: pure helpers, no UI. */
object RideLoad {
    /**
     * Estimated TSS from average power only: IF = avg / FTP, TSS = hours x IF^2 x 100. Average (not normalised) power
     * under-reads a variable ride, so this is a floor and the UI labels it "estimate". Null when FTP, watts or minutes
     * are missing or not positive: no FTP means no estimate.
     */
    fun estimateTss(avgWatts: Int?, ftp: Int?, minutes: Int): Int? {
        if (avgWatts == null || ftp == null || avgWatts <= 0 || ftp <= 0 || minutes <= 0) return null
        val intensity = avgWatts.toDouble() / ftp
        return (minutes / 60.0 * intensity * intensity * 100).roundToInt()
    }

    /** One line for History: category, watts and load, e.g. "Sweet spot, 190 W avg, 205 W NP, TSS 62 (estimate)". */
    fun summary(ride: RideLog): String = listOfNotNull(
        ride.category?.label,
        ride.avgWatts?.let { "$it W avg" },
        ride.normalizedWatts?.let { "$it W NP" },
        ride.tss?.let { "TSS $it" + if (ride.tssEstimated) " (estimate)" else "" },
    ).joinToString(", ")

    /** A typed TSS is kept as is. Otherwise, with average watts and an FTP, the load is estimated and flagged. */
    fun withEstimate(ride: RideLog, minutes: Int, ftp: Int?): RideLog {
        if (ride.tss != null) return ride.copy(tssEstimated = false)
        val est = estimateTss(ride.avgWatts, ftp, minutes) ?: return ride
        return ride.copy(tss = est, tssEstimated = true)
    }
}
