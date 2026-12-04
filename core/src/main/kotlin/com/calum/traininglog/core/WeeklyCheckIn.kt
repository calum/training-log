package com.calum.traininglog.core

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * The weekly check-in (docs/bike-coach-spec.md D10, D11; docs/mywhoosh-feasibility.md section 0): a progress summary,
 * a short tap interview, and PROPOSED changes to next week and the longer plan. Pure logic, no screen.
 *
 * Only [Coach] calls [propose] (`CoachRulesTest`). Nothing here changes a saved session record, the race date, the taper
 * or the race week. A [Change] may touch only:
 *  - [RacePlanSettings.sessionsPerWeek] and [RacePlanSettings.maxWeeklyMinutes],
 *  - [Profile.restWeekdays],
 *  - "repeat this week" ([PlanAdjustments.holdWeeks]) and "swap the hard session for an easy one"
 *    ([PlanAdjustments.easyWeeks]), both facts that [RacePlanner.build] re-applies, so undo is deleting the fact.
 *
 * Rules reuse the planner's: a week under [RacePlanner.REPEAT_BELOW] done repeats; a knee score of
 * [RunStageLogic.STEP_BACK_KNEE] or more takes running (and the hard session) out of next week, exactly as the run
 * stage steps back from a logged score of that size; an ILL session or [PlanHealth.UNWELL_FOR_SUGGEST] unwell days drop the
 * hard session. Fatigue, sleep, soreness and stress are extra inputs. Self-reported wellbeing tracks training load well in
 * a 56-study review (Saw et al., BJSM 2016) but single-item measures are inconsistent in a later one, so the answers are
 * signals and EVERY threshold below is a [EvidenceTag.DESIGN] choice, except the easy/hard balance (PARTLY, the 80/20
 * source in hyrox-plan-evidence.md). The wording never frames a quiet week as a failure.
 */
object WeeklyCheckIn {
    /** Fatigue (1 fresh to 5 exhausted) at or above this counts as a flag. DESIGN. */
    const val FATIGUE_HIGH = 4
    /** Sleep (1 poor to 5 great) at or below this counts as a flag. DESIGN. */
    const val SLEEP_LOW = 2
    /** Soreness (1 none to 5 very sore) at or above this counts as a flag. DESIGN. */
    const val SORENESS_HIGH = 4
    /** Stress (1 calm to 5 very stressed) at or above this counts as a flag. DESIGN. */
    const val STRESS_HIGH = 4
    /** This many flags swap the hard session for an easy one. DESIGN. */
    const val FLAGS_FOR_EASY = 2
    /** This many flags also stop the load growing next week. DESIGN. */
    const val FLAGS_FOR_HOLD = 3
    /** Next-week phases whose hard session and load a check-in may change; never the taper, race week or maintenance. */
    private val SHAPEABLE = setOf(RacePhase.BASE, RacePhase.BUILD, RacePhase.SPECIFIC, RacePhase.SHARPEN)

    private fun dayName(d: DayOfWeek) = d.getDisplayName(TextStyle.SHORT, Locale.UK)
    private fun dayList(s: Set<DayOfWeek>) = s.sorted().joinToString(", ") { dayName(it) }.ifEmpty { "none" }

    enum class Place(val label: String) { GYM("Gym"), HOME("Home"), EITHER("Either") }

    /**
     * What the person tapped. Null means not answered (no rule fires on it). Scales: [fatigue] 1 fresh to 5 exhausted,
     * [sleep] 1 poor to 5 great, [soreness] 1 none to 5 very sore, [stress] 1 calm to 5 very stressed (mood and stress in
     * one question), [knee] 0 to 10. [availableDays] are the days next week can hold a session (null: no change);
     * [weeklyMinutes] the time next week can take in all. [place] and [note] only go into the saved check-in and the summary
     * text; they never change the plan.
     */
    @Serializable
    data class Answers(
        val fatigue: Int? = null,
        val sleep: Int? = null,
        val soreness: Int? = null,
        val stress: Int? = null,
        val knee: Int? = null,
        @Serializable(with = DayOfWeekSetSerializer::class) val availableDays: Set<DayOfWeek>? = null,
        val weeklyMinutes: Int? = null,
        val place: Place = Place.EITHER,
        val note: String = "",
    ) {
        fun sanitized(): Answers = copy(
            fatigue = fatigue?.coerceIn(1, 5), sleep = sleep?.coerceIn(1, 5), soreness = soreness?.coerceIn(1, 5),
            stress = stress?.coerceIn(1, 5), knee = knee?.coerceIn(0, 10), weeklyMinutes = weeklyMinutes?.takeIf { it > 0 },
        )
    }

    data class RideNote(val date: LocalDate, val minutes: Int, val category: BikeCategory?)

    /**
     * The progress part, from the records and the plan. [plannedMinutes] and [plannedSessions] count only what was due by
     * [today] (a Saturday check-in does not call Sunday's session a miss); [plannedWeekMinutes] is the whole week.
     * [planActive] is false when the race plan is off: then there is nothing to change.
     */
    data class Summary(
        val today: LocalDate,
        val weekStart: LocalDate,
        val planActive: Boolean,
        val maintenance: Boolean,
        val plannedMinutes: Int,
        val plannedWeekMinutes: Int,
        val doneMinutes: Int,
        val plannedSessions: Int,
        val doneSessions: Int,
        val skippedSessions: Int,
        val easyMinutes: Int,
        val hardMinutes: Int,
        val strengthMinutes: Int,
        val balance: BalanceStatus,
        val balanceLabel: String?,
        val kneeScores: List<Int>,
        val rides: List<RideNote>,
        val unwellDays: Int,
        val illRecently: Boolean,
        val runStage: String?,
        val nextWeekStart: LocalDate,
        val nextWeekPhase: RacePhase?,
        val nextWeekPlannedMinutes: Int?,
        val nextWeekHasHard: Boolean,
    ) {
        /** Done over due minutes, null when nothing was due. */
        val fractionDone: Double? get() = if (plannedMinutes > 0) doneMinutes.toDouble() / plannedMinutes else null
    }

    /** Builds the [Summary] for the week of [today]. [plan] is null when the race plan is off. Does not build a plan (that is [Coach]'s job). */
    fun summarize(plan: RacePlan?, records: List<SessionRecord>, profile: Profile, today: LocalDate): Summary {
        val ws = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val nw = ws.plusWeeks(1)
        val week = plan?.let { RacePlanner.thisWeek(it, today) }?.takeIf { today in it.start..it.end }
        val nextWeek = plan?.weekOf(nw)
        val counted = week?.let { RacePlanner.counted(it) }.orEmpty()
        val due = counted.filter { it.date <= today }
        val done = week?.let { RacePlanner.doneSessions(it, records, today) }.orEmpty()
        val inWeek = records.filter { it.date in ws..today }
        val bal = IntensityBalance.of(records, ws)
        val adj = profile.planAdjustments
        val unwell = (adj.skips.filter { it.reason == SkipReason.UNWELL && it.date in today.minusDays(6)..today }.map { it.date } +
            records.filter { it.feeling == Feeling.ILL && it.date in today.minusDays(6)..today }.map { it.date }).toSet().size
        return Summary(
            today = today, weekStart = ws, planActive = plan != null, maintenance = plan?.maintenance == true,
            plannedMinutes = due.sumOf { it.minutes }, plannedWeekMinutes = counted.sumOf { it.minutes },
            doneMinutes = RacePlanner.loggedMinutes(records, ws, today),
            plannedSessions = due.size, doneSessions = done.count { it.date <= today },
            skippedSessions = week?.skippedSessions?.size ?: 0,
            easyMinutes = bal.week.easyMin, hardMinutes = bal.week.hardMin, strengthMinutes = bal.week.strengthMin,
            balance = bal.weekStatus, balanceLabel = bal.weekLabel,
            kneeScores = inWeek.sortedBy { it.date }.mapNotNull { it.kneePain },
            rides = inWeek.filter { it.type == SessionType.BIKE }.sortedBy { it.date }.map { RideNote(it.date, it.minutesActual, it.ride?.category) },
            unwellDays = unwell,
            illRecently = records.any { it.feeling == Feeling.ILL && it.date in today.minusDays(3)..today },
            runStage = plan?.runStatus?.stage?.label,
            nextWeekStart = nw, nextWeekPhase = nextWeek?.phase,
            nextWeekPlannedMinutes = nextWeek?.plannedMinutes,
            nextWeekHasHard = nextWeek?.sessions?.any { (it.kind == SessionKind.KEY || it.kind == SessionKind.SIM) && !it.isRaceDay && it.skipReason == null } == true,
        )
    }

    // ------------------------------------------------------------------------------------------ changes

    enum class ChangeKind { SESSIONS_PER_WEEK, WEEKLY_CAP, REST_DAYS, REPEAT_WEEK, EASY_WEEK }

    /**
     * One proposed (or accepted) change. Flat on purpose, and [kind] a string, so a record written by a newer app with a
     * kind this version does not know still decodes (and is simply left alone by [apply] and [undo]).
     * [fromInt] / [toInt] carry sessions per week or the minutes cap (null cap = none); [fromDays] / [toDays] the rest weekdays;
     * [week] the Monday for REPEAT_WEEK and EASY_WEEK. The user's "Edit" is a [copy] with another [toInt] or [toDays].
     */
    @Serializable
    data class Change(
        val kind: String,
        val title: String,
        val reasons: List<Reason> = emptyList(),
        val fromInt: Int? = null,
        val toInt: Int? = null,
        @Serializable(with = DayOfWeekSetSerializer::class) val fromDays: Set<DayOfWeek> = emptySet(),
        @Serializable(with = DayOfWeekSetSerializer::class) val toDays: Set<DayOfWeek> = emptySet(),
        @Serializable(with = LocalDateSerializer::class) val week: LocalDate? = null,
        val noRun: Boolean = false,
    ) {
        val type: ChangeKind? get() = ChangeKind.entries.firstOrNull { it.name == kind }
        /** All reasons in one sentence block. */
        val reason: String get() = reasons.joinToString(" ") { it.text }
        /** The weakest tag among the reasons (DESIGN is weakest), DESIGN with none. */
        val tag: EvidenceTag get() = reasons.maxOfOrNull { it.tag } ?: EvidenceTag.DESIGN

        companion object {
            fun sessionsPerWeek(from: Int, to: Int, reasons: List<Reason>) =
                Change(ChangeKind.SESSIONS_PER_WEEK.name, "Plan $to sessions a week (now $from)", reasons, fromInt = from, toInt = to)

            fun weeklyCap(from: Int?, to: Int?, reasons: List<Reason>) = Change(
                ChangeKind.WEEKLY_CAP.name,
                if (to == null) "Take off the weekly time cap" else "Cap the week at $to minutes (now ${from?.let { "$it" } ?: "no cap"})",
                reasons, fromInt = from, toInt = to,
            )

            fun restDays(from: Set<DayOfWeek>, to: Set<DayOfWeek>, reasons: List<Reason>) =
                Change(ChangeKind.REST_DAYS.name, "Rest days: ${dayList(to)} (now ${dayList(from)})", reasons, fromDays = from, toDays = to)

            fun repeatWeek(week: LocalDate, reasons: List<Reason>) =
                Change(ChangeKind.REPEAT_WEEK.name, "Next week repeats this week's load", reasons, week = week)

            fun easyWeek(week: LocalDate, noRun: Boolean, reasons: List<Reason>) = Change(
                ChangeKind.EASY_WEEK.name,
                if (noRun) "Swap next week's hard session for an easy one, with no running" else "Swap next week's hard session for an easy one",
                reasons, week = week, noRun = noRun,
            )
        }
    }

    /** A saved check-in: [date] it was saved, [weekStart] the Monday of the week it planned, the answers and the changes that were accepted (and really changed something). */
    @Serializable
    data class Record(
        val id: String,
        @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
        @Serializable(with = LocalDateSerializer::class) val weekStart: LocalDate,
        val answers: Answers = Answers(),
        val changes: List<Change> = emptyList(),
        val undone: Boolean = false,
    )

    // ------------------------------------------------------------------------------------------ rules

    private fun reason(tag: EvidenceTag, text: String) = Reason(tag, text)

    /**
     * The proposed changes for next week and the longer plan, in a fixed order (easy week, repeat, sessions, cap, rest
     * days), each with its reasons and tags. Empty when the plan is off or nothing needs to change. A fact that is already
     * in [profile] is not proposed again. Only [Coach] calls this.
     */
    fun propose(summary: Summary, answers: Answers, profile: Profile, today: LocalDate): List<Change> {
        if (!summary.planActive || summary.nextWeekStart <= today) return emptyList()
        val a = answers.sanitized()
        val cfg = profile.settings.racePlan
        val adj = profile.planAdjustments
        val nw = summary.nextWeekStart
        val shapeable = !summary.maintenance && summary.nextWeekPhase in SHAPEABLE
        val easy = mutableListOf<Reason>()
        val hold = mutableListOf<Reason>()
        var noRun = false

        // Existing rule: a week under 60 percent of what was due repeats.
        val frac = summary.fractionDone
        if (frac != null && frac < RacePlanner.REPEAT_BELOW) {
            hold += reason(
                EvidenceTag.DESIGN,
                "This week came to ${summary.doneMinutes} of ${summary.plannedMinutes} planned minutes so far. Quiet weeks happen; next week can repeat this load instead of adding more.",
            )
        }

        // Existing rule: a knee score of 5 or more steps running back (here: no running and no hard session next week).
        val kneeWorst = listOfNotNull(a.knee, summary.kneeScores.maxOrNull()).maxOrNull()
        if (kneeWorst != null && kneeWorst >= RunStageLogic.STEP_BACK_KNEE) {
            noRun = true
            val text = "Knee at $kneeWorst/10. Next week has no running and no hard session, and holds its load. " +
                "Running also steps back a stage by itself whenever a logged session scores ${RunStageLogic.STEP_BACK_KNEE} or more. ${RunStageLogic.PHYSIO_NOTE}"
            easy += reason(EvidenceTag.DESIGN, text)
            hold += reason(EvidenceTag.DESIGN, "A sore knee is not a week to add load.")
        }

        // Existing rule: ILL, or several unwell days, drops the hard session.
        if (summary.illRecently || summary.unwellDays >= PlanHealth.UNWELL_FOR_SUGGEST) {
            easy += reason(EvidenceTag.DESIGN, "You have been unwell lately, so next week's hard session becomes an easy one. Rest comes first and the plan carries on.")
        }

        // New inputs: fatigue, sleep, soreness, stress. Signals, not measurements; thresholds are design choices.
        val flags = buildList {
            if ((a.fatigue ?: 0) >= FATIGUE_HIGH) add("very tired (${a.fatigue}/5)")
            if (a.sleep != null && a.sleep <= SLEEP_LOW) add("short on sleep (${a.sleep}/5)")
            if ((a.soreness ?: 0) >= SORENESS_HIGH) add("sore (${a.soreness}/5)")
            if ((a.stress ?: 0) >= STRESS_HIGH) add("stressed (${a.stress}/5)")
        }
        if (flags.size >= FLAGS_FOR_EASY || a.fatigue == 5) {
            easy += reason(EvidenceTag.DESIGN, "You said you are ${flags.joinToString(", ")}. Easy work keeps you moving without adding strain, so the hard session becomes an easy one.")
        }
        if (flags.size >= FLAGS_FOR_HOLD) {
            hold += reason(EvidenceTag.DESIGN, "With ${flags.size} signs of strain, next week does not need to add load.")
        }

        // The 80/20 balance of the week (the same source as the plan).
        if (summary.balance == BalanceStatus.MOSTLY_HARD) {
            easy += reason(EvidenceTag.PARTLY, "This week leaned hard${summary.balanceLabel?.let { " ($it)" } ?: ""}. A mostly-easy week (about 80/20) is a sound default, not a proven optimum.")
        }

        val out = mutableListOf<Change>()
        if (shapeable && summary.nextWeekHasHard && easy.isNotEmpty() && adj.easyWeeks.none { it.weekStart == nw }) {
            out += Change.easyWeek(nw, noRun, easy)
        }
        if (shapeable && hold.isNotEmpty() && nw !in adj.holdWeeks) out += Change.repeatWeek(nw, hold)

        // Next week's days and minutes: the longer plan's settings.
        val days = a.availableDays?.takeIf { it.isNotEmpty() }
        if (days != null) {
            val newRest = DayOfWeek.entries.toSet() - days
            if (days.size < cfg.sessionsPerWeek && cfg.sessionsPerWeek > RacePlanSettings.SESSIONS_RANGE.first) {
                val to = days.size.coerceIn(RacePlanSettings.SESSIONS_RANGE)
                if (to != cfg.sessionsPerWeek) {
                    out += Change.sessionsPerWeek(
                        cfg.sessionsPerWeek, to,
                        listOf(reason(EvidenceTag.DESIGN, "You can train on ${days.size} days (${dayList(days)}), so the plan asks for $to sessions a week. The plan's lowest setting is ${RacePlanSettings.SESSIONS_RANGE.first}.")),
                    )
                }
            }
            if (newRest != profile.restWeekdays) {
                out += Change.restDays(
                    profile.restWeekdays, newRest,
                    listOf(reason(EvidenceTag.DESIGN, "Sessions go on ${dayList(days)}. This stays until you change the rest days in Settings, or undo it here.")),
                )
            }
        }
        val minutes = a.weeklyMinutes
        val baseMinutes = summary.nextWeekPlannedMinutes ?: summary.plannedWeekMinutes.takeIf { it > 0 }
        if (minutes != null && baseMinutes != null && minutes < baseMinutes) {
            val to = RacePlanSettings.snapCap(minutes)
            if (to != cfg.maxWeeklyMinutes && to < baseMinutes) {
                out += Change.weeklyCap(
                    cfg.maxWeeklyMinutes, to,
                    listOf(reason(EvidenceTag.DESIGN, "Next week can take about $minutes minutes and the plan has $baseMinutes, so the weekly cap becomes $to minutes. The whole plan scales to it until you change or remove it.")),
                )
            }
        }
        return out
    }

    // ------------------------------------------------------------------------------------------ apply and undo

    /** [profile] with [changes] applied. Touches only the fields listed in the class comment. Unknown kinds are ignored. */
    fun apply(profile: Profile, changes: List<Change>): Profile = changes.fold(profile) { p, c -> applyOne(p, c) }

    private fun applyOne(p: Profile, c: Change): Profile {
        val adj = p.planAdjustments
        return when (c.type) {
            ChangeKind.SESSIONS_PER_WEEK -> c.toInt?.let { p.withRace(p.settings.racePlan.copy(sessionsPerWeek = it.coerceIn(RacePlanSettings.SESSIONS_RANGE))) } ?: p
            ChangeKind.WEEKLY_CAP -> p.withRace(p.settings.racePlan.copy(maxWeeklyMinutes = c.toInt?.let { RacePlanSettings.snapCap(it) }))
            ChangeKind.REST_DAYS -> p.copy(restWeekdays = c.toDays)
            ChangeKind.REPEAT_WEEK -> c.week?.takeIf { it !in adj.holdWeeks }?.let { p.copy(planAdjustments = adj.copy(holdWeeks = adj.holdWeeks + it)) } ?: p
            ChangeKind.EASY_WEEK -> c.week?.takeIf { w -> adj.easyWeeks.none { it.weekStart == w } }
                ?.let { p.copy(planAdjustments = adj.copy(easyWeeks = adj.easyWeeks + PlanEasyWeek(it, c.noRun))) } ?: p
            null -> p
        }
    }

    /** Undoes [changes] (last first): every field goes back to its recorded "from" value, every added fact is deleted. */
    fun undo(profile: Profile, changes: List<Change>): Profile = changes.asReversed().fold(profile) { p, c -> undoOne(p, c) }

    private fun undoOne(p: Profile, c: Change): Profile {
        val adj = p.planAdjustments
        return when (c.type) {
            ChangeKind.SESSIONS_PER_WEEK -> c.fromInt?.let { p.withRace(p.settings.racePlan.copy(sessionsPerWeek = it)) } ?: p
            ChangeKind.WEEKLY_CAP -> p.withRace(p.settings.racePlan.copy(maxWeeklyMinutes = c.fromInt))
            ChangeKind.REST_DAYS -> p.copy(restWeekdays = c.fromDays)
            ChangeKind.REPEAT_WEEK -> p.copy(planAdjustments = adj.copy(holdWeeks = adj.holdWeeks.filter { it != c.week }))
            ChangeKind.EASY_WEEK -> p.copy(planAdjustments = adj.copy(easyWeeks = adj.easyWeeks.filter { it.weekStart != c.week }))
            null -> p
        }
    }

    private fun Profile.withRace(r: RacePlanSettings) = copy(settings = settings.copy(racePlan = r))

    /**
     * Saves the check-in: applies the [accepted] changes and stores the answers with the ones that really changed something
     * (none for "keep as planned"). The record is added to [Profile.checkIns]; nothing else is touched. The week it planned is
     * the Monday after [today].
     */
    fun save(profile: Profile, answers: Answers, accepted: List<Change>, today: LocalDate): Profile {
        val applied = accepted.filter { apply(profile, listOf(it)) != profile }
        val next = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        val rec = Record("ci-$today-${profile.checkIns.size + 1}", today, next, answers.sanitized(), applied)
        return apply(profile, applied).let { it.copy(checkIns = it.checkIns + rec) }
    }

    /** Undoes the saved check-in [id]: its changes are reverted and it is marked undone (the answers stay). No-op when unknown or already undone. */
    fun undoSaved(profile: Profile, id: String): Profile {
        val rec = profile.checkIns.firstOrNull { it.id == id && !it.undone } ?: return profile
        val reverted = undo(profile, rec.changes)
        return reverted.copy(checkIns = reverted.checkIns.map { if (it.id == id) it.copy(undone = true) else it })
    }

    // ------------------------------------------------------------------------------------------ due

    /** The Saturday of the plan week containing [today] (today itself on a Saturday). Only meaningful on Saturday or Sunday. */
    internal fun saturdayOf(today: LocalDate): LocalDate = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY))

    // ------------------------------------------------------------------------------------------ export

    /**
     * A plain, compact text to paste to Claude ("copy summary for Claude"), like [ReplanExport]. Includes the private answers
     * and note; keep it between you two. [changes] are the proposed or accepted changes (may be empty).
     */
    fun summaryText(summary: Summary, answers: Answers, changes: List<Change>, profile: Profile, today: LocalDate): String {
        val a = answers.sanitized()
        val cfg = profile.settings.racePlan
        val sb = StringBuilder()
        sb.appendLine("WEEKLY CHECK-IN $today")
        sb.appendLine("Race: ${cfg.raceDate}${if (!cfg.enabled) " (race plan switched off)" else if (summary.maintenance) " (race over, maintenance plan)" else ""}")
        sb.appendLine()
        sb.appendLine("THIS WEEK (from ${summary.weekStart})")
        sb.appendLine("- Minutes: planned so far ${summary.plannedMinutes} (week ${summary.plannedWeekMinutes}), done ${summary.doneMinutes}")
        sb.appendLine("- Sessions: ${summary.doneSessions} of ${summary.plannedSessions} due so far${if (summary.skippedSessions > 0) ", ${summary.skippedSessions} skipped" else ""}")
        sb.appendLine("- Easy ${summary.easyMinutes} min, hard ${summary.hardMinutes} min, strength ${summary.strengthMinutes} min${summary.balanceLabel?.let { " (endurance split $it)" } ?: ""}")
        sb.appendLine("- Knee scores: ${if (summary.kneeScores.isEmpty()) "none logged" else summary.kneeScores.joinToString(", ") { "$it/10" }}")
        sb.appendLine("- Rides: ${if (summary.rides.isEmpty()) "none" else summary.rides.joinToString(", ") { "${it.date} ${it.minutes} min${it.category?.let { c -> " ${c.label}" } ?: ""}" }}")
        if (summary.unwellDays > 0) sb.appendLine("- Unwell days in the last week: ${summary.unwellDays}")
        summary.runStage?.let { sb.appendLine("- Run stage: $it") }
        sb.appendLine()
        sb.appendLine("HOW I FEEL (1-5 unless stated)")
        sb.appendLine("- Fatigue (1 fresh, 5 exhausted): ${a.fatigue ?: "not answered"}")
        sb.appendLine("- Sleep (1 poor, 5 great): ${a.sleep ?: "not answered"}")
        sb.appendLine("- Soreness (1 none, 5 very sore): ${a.soreness ?: "not answered"}")
        sb.appendLine("- Mood or stress (1 calm, 5 very stressed): ${a.stress ?: "not answered"}")
        sb.appendLine("- Knee (0-10): ${a.knee ?: "not answered"}")
        sb.appendLine()
        sb.appendLine("NEXT WEEK")
        sb.appendLine("- Days available: ${a.availableDays?.let { dayList(it) } ?: "as the plan has them (rest days: ${dayList(profile.restWeekdays)})"}")
        sb.appendLine("- Minutes available: ${a.weeklyMinutes ?: "not given"}")
        sb.appendLine("- Strength: ${a.place.label.lowercase()}")
        sb.appendLine("- Settings now: ${cfg.sessionsPerWeek} sessions a week, cap ${cfg.maxWeeklyMinutes?.let { "$it minutes" } ?: "none"}")
        if (a.note.isNotBlank()) sb.appendLine("- Note: ${a.note.trim()}")
        sb.appendLine()
        sb.appendLine("CHANGES THE APP PROPOSES")
        if (changes.isEmpty()) sb.appendLine("None; keep the plan as it is.")
        changes.forEach { sb.appendLine("- ${it.title} [${it.tag.name.lowercase()}]: ${it.reason}") }
        sb.appendLine()
        sb.appendLine(
            "Please look at this week and next week for my Hyrox prep and say whether you would change anything beyond those rules " +
                "(they only move sessions per week, the weekly minutes cap, rest days, repeat a week or swap a hard session for an easy one). " +
                "Keep about 80/20 easy/hard and the graded running return for my ITB knee.",
        )
        return sb.toString().trimEnd()
    }
}
