package com.calum.traininglog.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Pure decision logic for the Saturday weekly check-in reminder (docs/bike-coach-spec.md D12). Separate from the evening
 * [Reminder] and its weekly quota. Whether a check-in is due is [Coach.checkInDue]'s call, never decided here. The wording
 * names no activity and never mentions anything missed.
 */
object CheckInReminder {
    /** Dropped when WorkManager runs more than this long after the Saturday time. */
    const val MAX_LATE_MINUTES = 120L

    val phrases = listOf(
        "Your weekly check-in is ready. A few taps, whenever suits.",
        "Weekly check-in time, if you fancy it. A few quick taps, and every question is optional.",
        "A quick look back at the week is ready for you, whenever it suits.",
    )

    fun phrase(now: LocalDateTime): String =
        phrases[Math.floorMod(now.toLocalDate().toEpochDay(), phrases.size.toLong()).toInt()]

    private fun saturdayAt(date: LocalDate, s: UserSettings): LocalDateTime =
        date.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)).atTime(s.checkInReminderHour, s.checkInReminderMinute)

    /** The next Saturday at the configured time that is strictly after [now]. */
    fun nextFire(now: LocalDateTime, settings: UserSettings): LocalDateTime {
        val thisSat = saturdayAt(now.toLocalDate(), settings)
        return if (thisSat.isAfter(now)) thisSat else thisSat.plusWeeks(1)
    }

    /**
     * True when the notification should be posted at [now]: the setting is on, it is Saturday and not more than 2 hours
     * after the configured time, and [Coach.checkInDue] says a check-in is due (which already covers the plan being off,
     * maintenance, and a check-in saved since that Saturday).
     */
    fun shouldNudge(profile: Profile, records: List<SessionRecord>, now: LocalDateTime): Boolean {
        val s = profile.settings
        if (!s.checkInReminderEnabled) return false
        if (now.dayOfWeek != DayOfWeek.SATURDAY) return false
        val due = now.toLocalDate().atTime(s.checkInReminderHour, s.checkInReminderMinute)
        if (ChronoUnit.MINUTES.between(due, now) > MAX_LATE_MINUTES) return false
        return Coach.checkInDue(profile, records, now.toLocalDate())
    }

    /** The notification text, or null when none should be sent. */
    fun nudgeText(profile: Profile, records: List<SessionRecord>, now: LocalDateTime): String? =
        if (shouldNudge(profile, records, now)) phrase(now) else null
}
