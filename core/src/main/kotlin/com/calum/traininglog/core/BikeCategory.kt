package com.calum.traininglog.core

/**
 * The kind of ride, by intensity. Stored by name inside [RideLog]; a later ticket adds the prescriber on top.
 * [isHard] marks the rides that count as hard time in the easy/hard balance (see [IntensityBalance]).
 */
enum class BikeCategory(val label: String) {
    RECOVERY("Recovery"),
    ENDURANCE("Endurance"),
    SWEET_SPOT("Sweet spot"),
    THRESHOLD("Threshold"),
    VO2MAX("VO2max");

    val isHard: Boolean get() = this == SWEET_SPOT || this == THRESHOLD || this == VO2MAX
}
