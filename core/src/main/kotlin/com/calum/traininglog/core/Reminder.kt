package com.calum.traininglog.core

import java.time.LocalDate

/**
 * Pure decision logic for the optional, opt-in evening nudge. Warm and quiet by design: it only ever
 * invites, and never mentions missed sessions, streaks or anything guilt-based.
 */
object Reminder {
    /** Warm phrasings; one is chosen deterministically per date. */
    val phrases = listOf(
        "Kids down? You've got time for a 30-minute walk if you fancy it.",
        "Quiet house? A little movement could be a nice way to end the day.",
        "If you've got the energy, the treadmill is there for you tonight.",
        "No pressure at all. A short session is on offer if the evening suits.",
        "Evening's yours. Fancy a gentle stroll on the belt?",
        "Feet up is fine too. But if you feel like moving, 20 minutes would be lovely.",
        "Whenever you're ready, something easy is waiting. Totally optional.",
        "A calm bit of exercise could be a good way to unwind tonight, if you like.",
    )

    /** Used while a race plan is on: they name no activity, because the suggestion that follows comes from the plan. */
    val planPhrases = listOf(
        "Kids down? A short session could be a nice way to end the day, if you fancy it.",
        "Quiet house? A little movement could be a good way to end the day.",
        "No pressure at all. Something easy is on offer if the evening suits.",
        "Evening's yours. Feet up is fine too, but something gentle is waiting if you like.",
        "Whenever you're ready, a calm session is there. Totally optional.",
    )

    fun phrase(date: LocalDate, planOn: Boolean = false): String {
        val list = if (planOn) planPhrases else phrases
        return list[Math.floorMod(date.toEpochDay(), list.size.toLong()).toInt()]
    }

    /** True when a nudge is appropriate today. [sentThisWeek] is how many were already sent this Mon-Sun week. */
    fun shouldNudge(
        records: List<SessionRecord>, profile: Profile, today: LocalDate, sentThisWeek: Int,
        plan: RacePlan? = Coach.racePlan(profile, records, today),
    ): Boolean {
        val s = profile.settings
        if (!s.reminderEnabled) return false
        if (today.dayOfWeek !in s.reminderDays) return false
        if (sentThisWeek >= s.reminderMaxPerWeek) return false
        if (RestDays.isRestDay(profile, today)) return false
        if (records.withoutKneeCare().any { it.date == today }) return false
        val planned = Coach.weekProgress(plan, records, today) ?: if (Coach.freeChoice(profile)) Coach.freeWeek(records, profile, today) else null
        if (planned != null) {
            // The plan owns the week: once everything it asked for is done there is nothing to nudge about.
            if (planned.total > 0 && planned.done >= planned.total) return false
        } else {
            val week = Stats.week(records.filter { it.date <= today }, today)
            if (minOf(week.gym, s.gymTarget) + minOf(week.treadmill, s.treadmillTarget) >= s.gymTarget + s.treadmillTarget) return false
        }
        val lastFeeling = records.withoutKneeCare().filter { it.date <= today && it.date >= today.minusDays(2) }.maxByOrNull { it.date }?.feeling
        if (lastFeeling == Feeling.ILL || lastFeeling == Feeling.ROUGH) return false
        return true
    }

    /** The notification text for [today], or null when no nudge should be sent. */
    fun nudgeText(records: List<SessionRecord>, profile: Profile, today: LocalDate, sentThisWeek: Int): String? {
        val plan = Coach.racePlan(profile, records, today)
        if (!shouldNudge(records, profile, today, sentThisWeek, plan)) return null
        // Free choice names no activity either: what to do is the user's pick.
        val base = phrase(today, planOn = plan != null || Coach.freeChoice(profile))
        val suggestion = Coach.nextUpText(plan, records, profile, today)
        return if (suggestion == null) base else "$base $suggestion"
    }
}
