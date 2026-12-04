package com.calum.traininglog.core

/**
 * The kind of ride, by intensity. Stored by name inside [RideLog]; [BikePrescriber] builds sessions on top.
 * [isHard] marks the rides that count as hard time in the easy/hard balance (see [IntensityBalance]).
 *
 * [ftpLow]..[ftpHigh] is the target power as a percent of FTP. Evidence label for every range: DESIGN
 * (a plain-language choice following common zone conventions, docs/bike-coach-spec.md D4), not a research result.
 * RECOVERY is "below about 55"; its lower bound 45 is only a floor for the printed range.
 */
enum class BikeCategory(val label: String, val ftpLow: Int, val ftpHigh: Int) {
    RECOVERY("Recovery", 45, 55),        // DESIGN
    ENDURANCE("Endurance", 56, 75),      // DESIGN
    SWEET_SPOT("Sweet spot", 88, 94),    // DESIGN
    THRESHOLD("Threshold", 95, 105),     // DESIGN
    VO2MAX("VO2max", 106, 120);          // DESIGN

    val isHard: Boolean get() = this == SWEET_SPOT || this == THRESHOLD || this == VO2MAX

    /** The next easier category when the time does not fit this one; null for [RECOVERY]. DESIGN. */
    val stepDown: BikeCategory?
        get() = when (this) {
            VO2MAX -> THRESHOLD
            THRESHOLD -> SWEET_SPOT
            SWEET_SPOT -> ENDURANCE
            ENDURANCE -> RECOVERY
            RECOVERY -> null
        }
}
