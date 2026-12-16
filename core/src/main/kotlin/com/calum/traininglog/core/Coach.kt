package com.calum.traininglog.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * The one place that answers "what should I do next?".
 *
 * Two planners exist: [RacePlanner] (the Hyrox plan) and the older weekly gym / treadmill targets ([WeekPlanner] via
 * [NextUp]). They know nothing of each other, so every screen, notification or widget that suggests a session MUST
 * ask this object instead of picking one itself; otherwise two cards can say two different things.
 * `CoachRulesTest` fails the build if anything else calls [NextUp.describe].
 *
 * While the race plan is on it is the only source. Without one the weekly-target text is used until the maintenance
 * plan replaces it (see docs/unified-design.md).
 */
object Coach {
    private val shortDate = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

    /**
     * The plan for [today]: the race plan, or the maintenance plan once the race week is over. Always built, even when
     * the race plan is switched off (the Plan screen still shows it). Building it is not free: build once per screen.
     */
    fun plan(profile: Profile, records: List<SessionRecord>, today: LocalDate): RacePlan {
        val cfg = profile.settings.racePlan
        if (today > RacePlanner.raceWeekEnd(cfg.raceDate)) return RacePlanner.buildMaintenance(cfg, records, today, profile)
        return RacePlanner.build(cfg, records, today, profile)
    }

    /** [plan] while the race plan is switched on (the default), null when it is off. */
    fun racePlan(profile: Profile, records: List<SessionRecord>, today: LocalDate): RacePlan? =
        if (profile.settings.racePlan.enabled) plan(profile, records, today) else null

    /** Today's planned session if still to do, else the next open one this week; null when nothing is left. */
    fun nextPlanned(plan: RacePlan, records: List<SessionRecord>, today: LocalDate): PlannedSession? {
        val w = RacePlanner.thisWeek(plan, today) ?: return null
        val done = RacePlanner.doneSessions(w, records, today)
        return RacePlanner.counted(w).filter { it !in done && it.date >= today }.minByOrNull { it.date }
    }

    /**
     * Free choice: true while the race plan is switched off. Home then asks what you want to do and [check] answers;
     * nothing is scheduled, and the old gym / treadmill weekly targets are no longer used.
     */
    fun freeChoice(profile: Profile): Boolean = !profile.settings.racePlan.enabled

    /** "I want to do [activity] for [minutes]": go, shorter, or something else. The only caller of [ActivityCheck] (`CoachRulesTest`). */
    fun check(activity: Activity, minutes: Int, feeling: Feeling, kneePain: Int, records: List<SessionRecord>, profile: Profile, today: LocalDate): Verdict =
        ActivityCheck.check(activity, minutes, feeling, kneePain, records, profile, today)

    /** Free choice's week: sessions logged this Mon-Sun week (knee care not counted) against the sessions-per-week setting. */
    fun freeWeek(records: List<SessionRecord>, profile: Profile, today: LocalDate): WeekProgress {
        val range = Stats.weekOf(today)
        val done = records.count { it.date in range && it.date <= today && !it.isKneeCare }
        return WeekProgress(done, profile.settings.racePlan.sessionsPerWeek)
    }

    /** The Home "Next up" line. Pass the already built [plan] (null: the race plan is off). Null: show nothing. */
    fun nextUpText(plan: RacePlan?, records: List<SessionRecord>, profile: Profile, today: LocalDate): String? {
        if (plan == null) {
            // Free choice suggests nothing by itself; the user picks. (NextUp's weekly gym / treadmill text is retired.)
            if (freeChoice(profile)) return null
            val view = WeekPlanner.plan(records, profile, today, profile.settings)
            return NextUp.describe(records, view, today)
        }
        val next = nextPlanned(plan, records, today) ?: return null
        val source = if (plan.maintenance) "your plan" else "your race plan"
        return if (next.date == today) "From $source: ${next.title}, ${next.minutes} min."
        else "${next.title}, ${next.minutes} min, ${next.date.format(shortDate)}."
    }

    /**
     * "I have some time": the session to suggest for [slot] (null = free choice) given minutes, feeling and knee score.
     * Null when the slot is SIM or REST. The only caller of [SessionAdvisor] (`CoachRulesTest`).
     */
    fun advise(slot: PlannedSession?, minutes: Int, feeling: Feeling, kneePain: Int, settings: UserSettings, ftp: Int?): Advice? =
        SessionAdvisor.advise(slot, minutes, feeling, kneePain, settings, ftp)

    /** How many of this week's planned sessions are done, and how many were planned (skipped and rest days excluded). */
    data class WeekProgress(val done: Int, val total: Int)

    /** Null when there is no race plan or no plan week for [today] (before or after it). */
    fun weekProgress(plan: RacePlan?, records: List<SessionRecord>, today: LocalDate): WeekProgress? {
        val w = RacePlanner.thisWeek(plan ?: return null, today) ?: return null
        return WeekProgress(RacePlanner.doneSessions(w, records, today).size, RacePlanner.counted(w).size)
    }

    /**
     * The good week for the Home ring: the plan's sessions this week while a race plan is on, the weekly targets
     * otherwise. A plan week with nothing planned counts as reached, like a week with no targets.
     */
    fun goodWeek(plan: RacePlan?, records: List<SessionRecord>, profile: Profile, today: LocalDate): GoodWeek {
        val p = weekProgress(plan, records, today)
        if (p == null && freeChoice(profile)) {
            val f = freeWeek(records, profile, today)
            val progress = if (f.total == 0) 1.0 else (f.done.toDouble() / f.total).coerceIn(0.0, 1.0)
            val bonus = ((f.done - f.total).coerceAtLeast(0).toDouble() / maxOf(1, f.total)).coerceIn(0.0, 1.0)
            return GoodWeek(f.done, f.total, progress, bonus, fromPlan = false)
        }
        if (p == null) {
            val view = WeekPlanner.plan(records, profile, today, profile.settings)
            val ring = Rewards.ring(records.sortedBy { it.date }, today, profile.settings)
            return GoodWeek(view.goodWeekDone, view.goodWeekTotal, ring.progress, ring.bonus, fromPlan = false)
        }
        val range = Stats.weekOf(today)
        val loggedThisWeek = records.count { it.date in range && it.date <= today && !it.isKneeCare }
        val extra = (loggedThisWeek - p.done).coerceAtLeast(0)
        val progress = if (p.total == 0) 1.0 else (p.done.toDouble() / p.total).coerceIn(0.0, 1.0)
        val bonus = (extra.toDouble() / maxOf(1, p.total)).coerceIn(0.0, 1.0)
        return GoodWeek(p.done, p.total, progress, bonus, fromPlan = true)
    }

    /**
     * Is the weekly check-in due (docs/bike-coach-spec.md D11)? Yes on Saturday and Sunday of a race-plan week when no
     * check-in was saved since that Saturday. Not due while the race plan is off, before week 1 (the kick-off), in the race
     * week itself, once the maintenance plan has taken over, or with nothing logged yet (a new install has nothing to
     * summarise). It is always available from Home "More..." whatever this says. The Home card and the Saturday
     * notification both ask this.
     */
    fun checkInDue(profile: Profile, records: List<SessionRecord>, today: LocalDate): Boolean {
        val cfg = profile.settings.racePlan
        if (!cfg.enabled || records.isEmpty()) return false
        if (today.dayOfWeek != DayOfWeek.SATURDAY && today.dayOfWeek != DayOfWeek.SUNDAY) return false
        if (today < RacePlanner.planStart(cfg.raceDate) || today > RacePlanner.raceWeekEnd(cfg.raceDate)) return false
        if (today >= cfg.raceDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) return false
        val saturday = WeeklyCheckIn.saturdayOf(today)
        return profile.checkIns.none { it.date >= saturday }
    }

    /** The check-in progress summary for the week of [today]. Pass the already built [plan] (null: the race plan is off). */
    fun checkInSummary(plan: RacePlan?, records: List<SessionRecord>, profile: Profile, today: LocalDate): WeeklyCheckIn.Summary =
        WeeklyCheckIn.summarize(plan, records, profile, today)

    /**
     * The changes to propose for next week and the longer plan (docs/bike-coach-spec.md D10): empty while the race plan is
     * off. The only caller of [WeeklyCheckIn.propose] (`CoachRulesTest`).
     */
    fun checkInProposal(plan: RacePlan?, records: List<SessionRecord>, answers: WeeklyCheckIn.Answers, profile: Profile, today: LocalDate): List<WeeklyCheckIn.Change> =
        WeeklyCheckIn.propose(WeeklyCheckIn.summarize(plan, records, profile, today), answers, profile, today)

    fun nextUpText(records: List<SessionRecord>, profile: Profile, today: LocalDate): String? =
        nextUpText(racePlan(profile, records, today), records, profile, today)
}
