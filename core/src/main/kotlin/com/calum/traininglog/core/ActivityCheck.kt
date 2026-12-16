package com.calum.traininglog.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/** What the user wants to do (free choice). */
enum class Activity(val label: String) { BIKE("Bike"), STRENGTH("Strength"), RUN("Run"), WALK("Walk"), HIP("Hip routine") }

/** GO: as asked. SHORTER: yes, but less. INSTEAD: not this today, see the alternatives. REST: nothing today. */
enum class CheckStatus { GO, SHORTER, INSTEAD, REST }

/** Something else that fits today; tapping it checks that activity for [minutes]. */
data class CheckOption(val activity: Activity, val minutes: Int, val title: String)

/**
 * The answer to "I want to do [activity] for N minutes". [minutes] and [what] describe what to actually do (0 and the
 * refusal for INSTEAD / REST). [steps] is a routine to follow; [category], [routine], [runLabel] and [runMinutes] let the
 * screen pre-fill the log.
 */
data class Verdict(
    val status: CheckStatus,
    val activity: Activity,
    val minutes: Int,
    val headline: String,
    val what: String,
    val steps: List<String> = emptyList(),
    val reasons: List<Reason> = emptyList(),
    val alternatives: List<CheckOption> = emptyList(),
    val category: BikeCategory? = null,
    val routine: HomeRoutine? = null,
    val runLabel: String? = null,
    val runMinutes: Int? = null,
    /** A harder ride also fits today ([hardWhat] says what it is); the screen offers to log that instead of the easy one. */
    val hardCategory: BikeCategory? = null,
    val hardWhat: String? = null,
    /** Strength with the knee changes (sit-to-stand or no squat). */
    val gentle: Boolean = false,
)

/**
 * Free choice with guard rails: the user picks an activity and a time, and this says go, go but shorter, or something
 * else instead. There is no schedule; the rules only keep progression safe. Only [Coach.check] calls this
 * (`CoachRulesTest`). Every rule and its evidence tag is listed in docs/free-choice-rules.md.
 */
object ActivityCheck {
    /** Rolling 7-day ceiling: about 30% over the average week of the three weeks before, never under the floor. */
    const val WEEK_FLOOR = 150
    const val WEEK_GROWTH = 1.3
    /** An easy ride may be up to 30 minutes longer than the longest of the last 4 weeks, at least 60, at most 3 hours. */
    const val RIDE_STEP = 30
    const val RIDE_FLOOR = 60
    const val RIDE_MAX = 180
    const val WALK_FLOOR = 90
    const val WALK_MAX = 180
    /** Knee score lines (today's score, 0-10). */
    const val KNEE_AMBER = 3
    const val KNEE_NO_SQUAT = 5
    /** Strength drops the squat from 4/10 (a single-leg squat loads the outer knee near 30 degrees of bend). */
    const val KNEE_NO_SQUAT_STRENGTH = 4
    const val KNEE_GENTLE = 7
    const val AMBER_RIDE = 45
    const val RED_RIDE = 30
    const val AMBER_WALK = 30
    const val ROUGH_RIDE = 45
    const val HARD_PER_WEEK = 2
    const val STRENGTH_PER_WEEK = 2
    const val STRENGTH_GAP_DAYS = 2L
    const val HIP_MIN = 10
    const val MIN_SESSION = 10
    /** Intervals and race-pace runs need a 10 min warm-up and their repeats: about 40 min. */
    const val RUN_SESSION_MIN = 40
    /** The weekly floor is never more than this over the average week, so a quiet spell can't jump straight to 150. */
    const val FLOOR_OVER_BASE = 30
    const val FLOOR_MIN = 60
    private const val RUN_WARM_UP = 5

    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

    fun minutesOf(r: SessionRecord): Int = r.treadmill?.let { it.completedSec / 60 } ?: r.minutesActual

    /** The line to stop at, shown with any session on a sore knee and with every run. */
    const val STOP_RULE = "Stop if the knee gets sorer than when you started, or reaches 5/10: walk or spin easy for the rest. Log the worst moment's score."
    const val MORNING_CHECK = "Check the knee tomorrow morning. Worse than before the session? Log it as a flare and hold running."
    /** One safety line for a sore-knee session. */
    const val SAFETY = "Safety: $STOP_RULE $MORNING_CHECK"
    /** At 5/10 or more the "reaches 5/10" line is already met: stop on any rise. */
    const val SAFETY_HIGH = "Safety: stop if the knee gets any sorer than when you started. Log the worst moment's score. $MORNING_CHECK"
    const val RED_FLAGS = "Pain this high, or swelling, locking, giving way, night pain or pain at rest: see your physio or GP."
    /** While the load is held, an easy session of up to this long still fits (knee under 5). */
    const val HOLD_EASY = 30
    /** One safety line for every run. */
    const val RUN_SAFETY = "Safety: at the first sign of outer-knee pain, or 5/10, walk the rest. Log the worst moment's score. $MORNING_CHECK"

    /**
     * Aerobic minutes (bike, run, walk; not strength, not knee care) in the last 7 days, today included, and the safe
     * ceiling for them: 1.3 x the average week of the 3 weeks before (days 8-28), with a floor of 150 that is never more
     * than 30 over that average (at least 60), never over the weekly cap setting. While the knee is sore (3+) or flared in
     * the last week ([holding]) there is no growth: the ceiling is the average week. Strength has its own limits.
     */
    data class Load(val last7: Int, val ceiling: Int, val base: Int, val holding: Boolean = false) {
        val left: Int get() = (ceiling - last7).coerceAtLeast(0)
    }

    private fun countsForLoad(r: SessionRecord) = !r.isKneeCare && r.type != SessionType.GYM && r.type != SessionType.CORE

    fun load(records: List<SessionRecord>, today: LocalDate, cap: Int?, holding: Boolean = false): Load {
        val rs = records.filter { it.date <= today && countsForLoad(it) }
        val last7 = rs.filter { it.date > today.minusDays(7) }.sumOf(::minutesOf)
        val before = rs.filter { it.date > today.minusDays(28) && it.date <= today.minusDays(7) }.sumOf(::minutesOf)
        val base = (before / 3.0).roundToInt()
        val floor = minOf(WEEK_FLOOR, maxOf(FLOOR_MIN, base + FLOOR_OVER_BASE))
        var ceiling = maxOf(floor, (base * (if (holding) 1.0 else WEEK_GROWTH) / 5).roundToInt() * 5)
        if (holding) ceiling = minOf(ceiling, maxOf(FLOOR_MIN, (base / 5.0).roundToInt() * 5))
        if (cap != null) ceiling = minOf(ceiling, cap)
        return Load(last7, ceiling, base, holding)
    }

    fun check(
        activity: Activity, minutes: Int, feeling: Feeling, kneePain: Int,
        records: List<SessionRecord>, profile: Profile, today: LocalDate, withAlternatives: Boolean = true,
    ): Verdict {
        val knee = kneePain.coerceIn(0, 10)
        val m = minutes.coerceAtLeast(0)
        val past = records.filter { it.date <= today }
        if (feeling == Feeling.ILL) {
            return Verdict(
                CheckStatus.REST, activity, 0, "Rest today.", "Unwell means rest. Rest is training too.",
                reasons = listOf(Reason(EvidenceTag.DESIGN, "Train again once you have been 24 to 48 hours without symptoms.")),
            )
        }
        val run = RunStageLogic.assess(past, today)
        val c = Ctx(knee, feeling, m, past, today, profile, run, load(past, today, profile.settings.racePlan.maxWeeklyMinutes, knee >= KNEE_AMBER || run.flareRecent))
        val v = when (activity) {
            Activity.BIKE -> bike(c)
            Activity.STRENGTH -> strength(c)
            Activity.RUN -> run(c)
            Activity.WALK -> walk(c)
            Activity.HIP -> hip(c)
        }
        val physio = c.run.physioNote?.takeIf { knee >= KNEE_AMBER }?.let { Reason(EvidenceTag.DESIGN, it) }
        val withPhysio = if (physio != null) v.copy(reasons = v.reasons + physio) else v
        if (!withAlternatives || withPhysio.status == CheckStatus.GO) return withPhysio
        return withPhysio.copy(alternatives = alternatives(c, activity))
    }

    private class Ctx(
        val knee: Int, val feeling: Feeling, val minutes: Int, val records: List<SessionRecord>, val today: LocalDate,
        val profile: Profile, val run: RunStatus, val load: Load,
    ) {
        fun copyWith(minutes: Int) = Ctx(knee, feeling, minutes, records, today, profile, run, load)
    }

    private fun tooShort(a: Activity, need: Int) = instead(a, "Under $need minutes: the hip routine fits instead.", emptyList())

    private fun instead(activity: Activity, headline: String, why: List<Reason>, plain: String = "Something else fits better today.") =
        Verdict(CheckStatus.INSTEAD, activity, 0, headline, plain, reasons = why)

    /** The held-load recovery allowance: below 5/10, once a day (no riding, running or walking logged today), never past the weekly cap setting. */
    private fun recoveryFits(c: Ctx): Boolean {
        if (!c.load.holding || c.knee >= KNEE_NO_SQUAT) return false
        if (c.records.any { it.date == c.today && countsForLoad(it) }) return false
        val cap = c.profile.settings.racePlan.maxWeeklyMinutes
        return cap == null || c.load.last7 + HOLD_EASY <= cap
    }

    private fun safety(knee: Int) = if (knee >= KNEE_NO_SQUAT) SAFETY_HIGH else SAFETY

    /** The weekly-load reason. The 30% line is from novice runners, so it is PARTLY only for running growth. */
    private fun loadReason(c: Ctx, a: Activity = Activity.RUN) = Reason(
        if (c.load.holding || a != Activity.RUN) EvidenceTag.DESIGN else EvidenceTag.PARTLY,
        "You have done ${c.load.last7} min of riding, running and walking in the last 7 days. The ceiling is ${c.load.ceiling} min: " +
            (if (c.load.holding) "no growth over your average week (${c.load.base} min) while the knee is sore or recently flared. "
            else "about 30% over your average week of the 3 weeks before (${c.load.base} min). ") +
            "Big jumps in weekly load went with more injuries in novice runners (Nielsen 2014); for cycling it is a design choice.",
    )

    /** The first day (within a week) when [need] minutes fit under the ceiling again, as older sessions drop out of the 7 days. */
    private fun roomFrom(c: Ctx, need: Int): LocalDate? {
        val rs = c.records.filter(::countsForLoad)
        return (1L..7L).map { c.today.plusDays(it) }.firstOrNull { d ->
            c.load.ceiling - rs.filter { it.date > d.minusDays(7) }.sumOf(::minutesOf) >= need
        }
    }

    private fun loadUsedUp(c: Ctx, a: Activity): Verdict {
        val from = roomFrom(c, 30)
        val head = if (from != null) "No room for more riding, running or walking until ${from.format(day)}." else "No room for more riding, running or walking this week."
        val strengthFits = strength(c.copyWith(minutes = maxOf(c.minutes, HomeRoutines.FULL_MIN))).status == CheckStatus.GO
        val plain = "You've done ${c.load.last7} min of riding, running and walking in 7 days. " +
            (if (c.load.holding) "With a sore or recently flared knee the limit is your average week, ${c.load.ceiling} min." else "The safe limit is ${c.load.ceiling} min.") +
            if (strengthFits) " Strength or the hip routine still fit." else " The hip routine still fits."
        return instead(a, head, listOf(loadReason(c, a)), plain)
    }

    private fun headline(asked: Int, given: Int, what: String) =
        if (given < asked) "That's too much right now: $given min at most." else "Go for it: $what, $given min."

    // ------------------------------------------------------------------------------------------------------ bike

    private fun hardAllowed(c: Ctx): Boolean {
        if (c.knee >= KNEE_AMBER || c.feeling == Feeling.ROUGH || c.run.flareRecent) return false
        val hard = c.records.filter { it.ride?.category?.isHard == true }
        if (hard.any { ChronoUnit.DAYS.between(it.date, c.today) < 2 }) return false
        return hard.count { it.date > c.today.minusDays(7) } < HARD_PER_WEEK
    }

    private fun bike(c: Ctx): Verdict {
        if (c.knee >= KNEE_GENTLE) return instead(Activity.BIKE, "Not on the bike today.", listOf(Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10: gentle mobility or rest only.")))
        if (c.minutes < MIN_SESSION) return tooShort(Activity.BIKE, MIN_SESSION)
        val longest = c.records.filter { it.type == SessionType.BIKE && it.date > c.today.minusDays(28) }.maxOfOrNull { it.minutesActual } ?: 0
        val reasons = mutableListOf<Reason>()
        var cap = (longest + RIDE_STEP).coerceIn(RIDE_FLOOR, RIDE_MAX)
        val capWhy = Reason(EvidenceTag.DESIGN, "Your longest ride in the last 4 weeks was $longest min. Rides grow by up to $RIDE_STEP min at a time, to 3 hours at most.")
        var cat = BikeCategory.ENDURANCE
        var kneeWhy: Reason? = null
        when {
            c.knee >= KNEE_NO_SQUAT -> { cap = minOf(cap, RED_RIDE); cat = BikeCategory.RECOVERY; kneeWhy = Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10: a very easy spin of up to $RED_RIDE min, only if pedalling does not hurt.") }
            c.knee >= KNEE_AMBER -> { cap = minOf(cap, AMBER_RIDE); cat = BikeCategory.RECOVERY; kneeWhy = Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10: easy only, up to $AMBER_RIDE min. Stop if it gets sorer than when you started, reaches 5/10, or is worse the next morning. The next-morning check comes from pain monitoring in an Achilles trial (Silbernagel 2007), not an ITB study.") }
            c.feeling == Feeling.ROUGH -> { cap = minOf(cap, ROUGH_RIDE); cat = BikeCategory.RECOVERY; kneeWhy = Reason(EvidenceTag.DESIGN, "Feeling rough: easy only, up to $ROUGH_RIDE min.") }
        }
        var allowed = minOf(cap, c.load.left)
        // Held load (sore or recent flare): an easy spin of up to 30 min still fits below 5/10, as recovery, not growth.
        val holdEasy = recoveryFits(c) && allowed < minOf(cap, HOLD_EASY)
        if (holdEasy) { allowed = minOf(cap, HOLD_EASY); cat = BikeCategory.RECOVERY }
        if (allowed < BikePrescriber.MIN_MINUTES) return loadUsedUp(c, Activity.BIKE)
        val ride = minOf(c.minutes, allowed).coerceAtLeast(BikePrescriber.MIN_MINUTES)
        if (holdEasy) {
            reasons += Reason(EvidenceTag.DESIGN, "The weekly load is held while the knee settles, so no growth. A very easy spin of up to $HOLD_EASY min still fits: recovery, not more training.")
            reasons += loadReason(c, Activity.BIKE)
        } else if (ride < c.minutes) {
            if (kneeWhy != null && cap <= c.load.left) reasons += kneeWhy
            else if (cap <= c.load.left) reasons += capWhy
            else reasons += loadReason(c, Activity.BIKE)
        } else if (kneeWhy != null) reasons += kneeWhy
        val rx = BikePrescriber.fit(cat, ride, c.profile.settings.ftpWatts)
        val steps = mutableListOf<String>()
        var hard: BikeCategory? = null
        var hardWhat: String? = null
        if (hardAllowed(c) && ride >= 45) {
            val hardMin = minOf(ride, BikePrescriber.longest(BikeCategory.SWEET_SPOT) ?: ride)
            BikePrescriber.fit(BikeCategory.SWEET_SPOT, hardMin, c.profile.settings.ftpWatts)?.let {
                hardWhat = it.description + if (hardMin < ride) " Ride easy for the rest." else ""
                hard = BikeCategory.SWEET_SPOT
            }
        }
        if (c.knee >= KNEE_AMBER) {
            steps += "Low resistance, cadence 85-95. Check the saddle isn't too high: that irritates the outer knee."
            steps += safety(c.knee)
        }
        reasons += Reason(EvidenceTag.PARTLY, "Most riding stays easy (about 80% easy, 20% hard); hard rides at most $HARD_PER_WEEK a week and never two days running.")
        val label = if (cat == BikeCategory.RECOVERY) "very easy ride" else "easy ride"
        return Verdict(
            if (ride < c.minutes) CheckStatus.SHORTER else CheckStatus.GO, Activity.BIKE, ride,
            headline(c.minutes, ride, label), (if (holdEasy) "Your weekly limit is held while the knee settles. " else "") + (rx?.description ?: "${cat.label} ride, $ride min."), steps, reasons, category = cat, hardCategory = hard, hardWhat = hardWhat,
        )
    }

    // -------------------------------------------------------------------------------------------------- strength

    private fun strength(c: Ctx): Verdict {
        if (c.knee >= KNEE_GENTLE) return instead(Activity.STRENGTH, "No loaded strength today.", listOf(Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10: gentle mobility only.")))
        val done = c.records.filter { it.type == SessionType.GYM }
        val last = done.maxOfOrNull { it.date }
        if (last != null && ChronoUnit.DAYS.between(last, c.today) < STRENGTH_GAP_DAYS) {
            val next = last.plusDays(STRENGTH_GAP_DAYS)
            return instead(Activity.STRENGTH, "Strength again from ${next.format(day)}.", listOf(
                Reason(EvidenceTag.DESIGN, "Strength was ${if (last == c.today) "today" else "yesterday"}. About 48 hours between strength sessions."),
            ))
        }
        val week = Stats.weekOf(c.today)
        if (done.count { it.date in week } >= STRENGTH_PER_WEEK) {
            return instead(Activity.STRENGTH, "Two strength sessions are done this week. Next from Monday.", listOf(
                Reason(EvidenceTag.DESIGN, "Your plan's dose is 2 sessions a week, and a missed one is never made up."),
            ))
        }
        if (c.minutes < HomeRoutines.C_MIN) return instead(Activity.STRENGTH, "Under ${HomeRoutines.C_MIN} minutes: the hip routine fits instead.", listOf(Reason(EvidenceTag.DESIGN, "The shortest session, C, needs about ${HomeRoutines.C_MIN} minutes.")))
        val reasons = mutableListOf<Reason>()
        val routine = if (c.minutes < HomeRoutines.SHORT_MIN || c.feeling == Feeling.ROUGH) HomeRoutine.C else HomeRoutines.nextAB(c.records)
        val full = routine != HomeRoutine.C && c.minutes >= HomeRoutines.FULL_MIN
        val mins = HomeRoutines.minutes(routine, full)
        reasons += when {
            routine == HomeRoutine.C && c.feeling == Feeling.ROUGH -> Reason(EvidenceTag.DESIGN, "A rough day: C, the short session. It counts as a session.")
            routine == HomeRoutine.C -> Reason(EvidenceTag.DESIGN, "Under 20 minutes: C, the short session. It counts as a session.")
            else -> Reason(EvidenceTag.DESIGN, (if (routine == HomeRoutine.A && HomeRoutines.lastAB(c.records) == null) "A and B take turns, starting with A." else "A and B take turns: last was ${if (routine == HomeRoutine.A) "B" else "A"}, so ${routine.letter} today.") + if (!full) " Under 30 minutes: the short version, 2 sets of each." else "")
        }
        val flare48 = c.run.lastFlare?.let { ChronoUnit.DAYS.between(it, c.today) < 2 } == true
        val mode = when {
            c.knee >= KNEE_NO_SQUAT_STRENGTH || (c.knee >= KNEE_AMBER && flare48) -> KneeMode.NO_SQUAT
            c.knee >= KNEE_AMBER || c.run.flareRecent -> KneeMode.CAREFUL
            else -> KneeMode.NORMAL
        }
        if (mode != KneeMode.NORMAL) reasons += Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10" + (if (c.run.flareRecent && c.knee < KNEE_AMBER) " and a flare in the last week" else "") + ": the squat is " + (if (mode == KneeMode.NO_SQUAT) "left out." else "swapped for a two-leg sit-to-stand or a wall sit."))
        val impact = mode == KneeMode.NORMAL && (c.run.stage > RunStage.RUN_WALK || (c.run.stage == RunStage.RUN_WALK && c.run.cleanRuns >= 2))
        if (!impact && routine != HomeRoutine.C) reasons += Reason(EvidenceTag.DESIGN, "Jumps and landings come back after two clean run-walks.")
        reasons += Reason(EvidenceTag.PARTLY, "Twice a week is a good dose. Twice beat once in one meta-analysis (Schoenfeld 2016), but much of the gap goes when weekly volume is equal (Schoenfeld 2019).")
        val steps = HomeRoutines.steps(routine, full, mode, impact, c.knee).toMutableList()
        if (c.knee >= KNEE_AMBER) steps += "Safety: any exercise that hurts the outer knee, leave it out today. " + safety(c.knee).removePrefix("Safety: ")
        if (c.minutes >= mins + 10) steps += "That leaves about ${c.minutes - mins} min: an easy spin or the hip routine if you want more."
        val name = "Routine ${routine.letter}" + if (routine != HomeRoutine.C && !full) " (short)" else ""
        val head = if (mode == KneeMode.NORMAL) "Go for it: $name, $mins min." else "Go gently: $name, $mins min."
        return Verdict(CheckStatus.GO, Activity.STRENGTH, mins, head, HomeRoutines.summary(routine, mode), steps, reasons, routine = routine, gentle = mode != KneeMode.NORMAL)
    }

    // ------------------------------------------------------------------------------------------------------- run

    /** When running may start again from walking only: 7 days after the last flare and 14 calm days with 4 calm sessions. */
    fun earliestRunWalk(records: List<SessionRecord>, today: LocalDate, run: RunStatus): Pair<LocalDate, Int> {
        val flare = run.lastFlare
        val calm = records.filter { r -> r.kneePain != null && r.kneePain <= RunStageLogic.CLEAN_KNEE_MAX && (flare == null || r.date > flare) && r.date <= today }
        val first = calm.minOfOrNull { it.date } ?: today
        val byFlare = flare?.plusDays(RunStageLogic.FLARE_COOLDOWN_DAYS) ?: today
        val byCalm = first.plusDays(RunStageLogic.CALM_DAYS_FOR_FIRST_RUN)
        return maxOf(byFlare, byCalm, today) to calm.size
    }

    private fun run(c: Ctx): Verdict {
        if (c.knee >= KNEE_AMBER) return instead(Activity.RUN, "No running with the knee at ${c.knee}/10.", listOf(
            Reason(EvidenceTag.PARTLY, "Running waits for a knee at 2/10 or less. A staged return after ITB pain is clinical consensus, not trial-proven."),
        ), "Running waits for a knee at 2/10 or less. A walk or an easy spin fits.")
        if (c.feeling == Feeling.ROUGH) return instead(Activity.RUN, "Not on a rough day: a walk or an easy spin instead.", listOf(Reason(EvidenceTag.DESIGN, "Running is coming back; it waits for a day you feel normal.")))
        if (c.run.stage == RunStage.NONE) {
            val (earliest, calm) = earliestRunWalk(c.records, c.today, c.run)
            val more = RunStageLogic.CALM_SESSIONS_FOR_FIRST_RUN - calm
            return instead(Activity.RUN, "Walking for now: running is coming back.", listOf(Reason(
                EvidenceTag.DESIGN,
                "Run-walks come back after 14 calm days with at least ${RunStageLogic.CALM_SESSIONS_FOR_FIRST_RUN} sessions at 2/10 or less, and no flare for 7 days. " +
                    (if (calm == 0) "No calm sessions logged since the last flare yet. " else "$calm calm session${if (calm == 1) "" else "s"} so far. ") +
                    "Earliest: about ${earliest.format(day)}" + (if (more > 0) ", and after $more more calm session${if (more == 1) "" else "s"}." else ", once a session with a calm knee is logged that day or later."),
            )), "Run-walks come back from about ${earliest.format(day)}" + (if (more > 0) ", after $more more session${if (more == 1) "" else "s"} with the knee at 2/10 or less." else ".") + " A walk fits today.")
        }
        if (c.run.flareRecent) {
            val from = c.run.lastFlare!!.plusDays(RunStageLogic.FLARE_COOLDOWN_DAYS)
            return instead(Activity.RUN, "Holding running until ${from.format(day)}.", listOf(Reason(EvidenceTag.DESIGN, "The knee flared on ${c.run.lastFlare.format(day)}; running waits 7 calm days after a flare.")))
        }
        val lastRun = c.records.filter { RunStageLogic.isRun(it) }.maxOfOrNull { it.date }
        if (lastRun != null && ChronoUnit.DAYS.between(lastRun, c.today) < 2) {
            return instead(Activity.RUN, if (lastRun == c.today) "You've run today already." else "You ran yesterday. Next run from ${c.today.plusDays(1).format(day)}.", listOf(
                Reason(EvidenceTag.DESIGN, "A day between runs while running is coming back."),
            ))
        }
        val budget = minOf(c.minutes, c.load.left)
        val loadBound = c.load.left < c.minutes
        val reasons = mutableListOf<Reason>()
        if (loadBound) reasons += loadReason(c)
        val stageWhy = { text: String -> Reason(EvidenceTag.PARTLY, text) }
        return when (c.run.stage) {
            RunStage.RUN_WALK -> {
                val step = RunStageLogic.RUN_WALK_LADDER[c.run.rung]
                val cycle = step.runSec + step.walkSec
                val reps = step.reps
                val total = RUN_WARM_UP + ceil(reps * cycle / 60.0).toInt()
                if (budget < total) {
                    if (loadBound && c.load.left < MIN_SESSION) return loadUsedUp(c, Activity.RUN)
                    return instead(Activity.RUN, "Today's run-walk needs about $total min.", listOf(
                        stageWhy("Run-walk step ${c.run.rung + 1}: ${step.label}. A shorter one wouldn't move you up a step, so it waits for a day with $total min.") ,
                    ) + if (loadBound) listOf(loadReason(c)) else emptyList())
                }
                val thisStep = step
                reasons += stageWhy(
                    "You are at run-walk, step ${c.run.rung + 1} of ${RunStageLogic.RUN_WALK_LADDER.size}. Each clean run-walk (knee 2/10 or less) moves you up a step; " +
                        "proper runs start after ${RunStageLogic.RUN_WALK_LADDER.size} clean ones in a row (staged return: clinical consensus, not trials).",
                )
                val steps = mutableListOf(
                    "5 min brisk walk to warm up.", "${thisStep.label}, easy chatty effort, flat or 1% incline.",
                    RUN_SAFETY,
                )
                if (c.minutes > total + 5 && !loadBound) steps += "That leaves about ${c.minutes - total} min: walk it, or an easy spin."
                Verdict(
                    if (loadBound && total < c.minutes) CheckStatus.SHORTER else CheckStatus.GO, Activity.RUN, total,
                    if (loadBound) "That's too much right now: $total min at most." else "Go for it: run-walk, $total min.",
                    "Run-walk step ${c.run.rung + 1} of ${RunStageLogic.RUN_WALK_LADDER.size}: ${thisStep.label}.", steps, reasons, runLabel = RUN_WALK_LABEL, runMinutes = reps * step.runSec / 60,
                )
            }
            RunStage.CONTINUOUS -> {
                val target = RunStageLogic.CONTINUOUS_LADDER_MIN[c.run.rung]
                val runMin = target
                if (budget < RUN_WARM_UP + target) {
                    if (loadBound && c.load.left < MIN_SESSION) return loadUsedUp(c, Activity.RUN)
                    return instead(Activity.RUN, "Today's run needs about ${RUN_WARM_UP + target} min.", listOf(
                        stageWhy("Continuous running, step ${c.run.rung + 1}: $target min. A shorter run wouldn't move you up a step."),
                    ) + if (loadBound) listOf(loadReason(c)) else emptyList())
                }
                reasons += stageWhy("Continuous running, step ${c.run.rung + 1} of ${RunStageLogic.CONTINUOUS_LADDER_MIN.size}: $target min. It grows only after a clean run (knee 2/10 or less).")
                val total = RUN_WARM_UP + runMin
                Verdict(
                    if (loadBound && total < c.minutes) CheckStatus.SHORTER else CheckStatus.GO, Activity.RUN, total,
                    headline(if (loadBound) c.minutes else total, total, "easy run"), "Easy continuous run, $runMin min, after a 5 min walk.",
                    listOf("5 min brisk walk.", "$runMin min easy, chatty running.", RUN_SAFETY), reasons, runLabel = RUN_LABEL, runMinutes = runMin,
                )
            }
            RunStage.INTERVALS, RunStage.RACE_RUNS -> {
                val text = if (c.run.stage == RunStage.INTERVALS) RunStageLogic.INTERVAL_LADDER[c.run.rung]
                else "${RunStageLogic.RACE_RUN_LADDER_M[c.run.rung]} m race-pace runs with easy walking between"
                val total = RUN_SESSION_MIN
                if (budget < total) {
                    if (loadBound && c.load.left < MIN_SESSION) return loadUsedUp(c, Activity.RUN)
                    return instead(Activity.RUN, "Today's run session needs about $total min.", if (loadBound) listOf(loadReason(c)) else emptyList())
                }
                reasons += stageWhy("Running stage: ${c.run.stage.label.lowercase()}.")
                Verdict(
                    if (total < c.minutes && loadBound) CheckStatus.SHORTER else CheckStatus.GO, Activity.RUN, total,
                    headline(if (loadBound) c.minutes else total, total, "run session"), "$text, with a 10 min warm-up.",
                    listOf("10 min easy warm-up.", text, "Easy walking to fill the rest.", RUN_SAFETY), reasons, runLabel = RUN_LABEL, runMinutes = total - 10,
                )
            }
            RunStage.NONE -> error("handled above")
        }
    }

    // ------------------------------------------------------------------------------------------------- walk, hip

    private fun walk(c: Ctx): Verdict {
        if (c.knee >= KNEE_GENTLE) return instead(Activity.WALK, "Rest the knee today.", listOf(Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10: gentle mobility or rest only.")))
        if (c.minutes < MIN_SESSION) return tooShort(Activity.WALK, MIN_SESSION)
        val longest = c.records.filter { it.type == SessionType.HIKE || (it.type == SessionType.TREADMILL && !RunStageLogic.isRun(it)) }
            .filter { it.date > c.today.minusDays(28) }.maxOfOrNull(::minutesOf) ?: 0
        var cap = (longest + RIDE_STEP).coerceIn(WALK_FLOOR, WALK_MAX)
        val reasons = mutableListOf<Reason>()
        val sore = c.knee >= KNEE_AMBER
        if (sore) { cap = minOf(cap, AMBER_WALK); reasons += Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10: a flat walk of up to $AMBER_WALK min, no hills or incline.") }
        else if (c.feeling == Feeling.ROUGH) { cap = minOf(cap, AMBER_WALK); reasons += Reason(EvidenceTag.DESIGN, "Feeling rough: an easy walk of up to $AMBER_WALK min.") }
        var allowed = minOf(cap, c.load.left)
        val holdEasy = recoveryFits(c) && allowed < minOf(cap, HOLD_EASY)
        if (holdEasy) {
            allowed = minOf(cap, HOLD_EASY)
            reasons += Reason(EvidenceTag.DESIGN, "The weekly load is held while the knee settles. An easy walk of up to $HOLD_EASY min still fits.")
        }
        if (allowed < 10) return loadUsedUp(c, Activity.WALK)
        val w = minOf(c.minutes, allowed)
        if (w < c.minutes && !holdEasy) {
            if (cap > c.load.left) reasons += loadReason(c, Activity.WALK)
            else if (!sore && c.feeling != Feeling.ROUGH) reasons += Reason(EvidenceTag.DESIGN, "Your longest walk in the last 4 weeks was $longest min; walks grow by up to $RIDE_STEP min at a time.")
        }
        val what = if (sore) "Flat walk, $w min." else "Brisk walk or incline treadmill walk (4-8%), $w min."
        val steps = if (sore) listOf(safety(c.knee)) else emptyList()
        return Verdict(if (w < c.minutes) CheckStatus.SHORTER else CheckStatus.GO, Activity.WALK, w, headline(c.minutes, w, if (sore) "flat walk" else "walk"), what, steps, reasons)
    }

    private fun hip(c: Ctx): Verdict = Verdict(
        CheckStatus.GO, Activity.HIP, HIP_MIN,
        if (c.knee >= KNEE_GENTLE) "Gently: only the parts that don't hurt, about $HIP_MIN min." else "Go for it: the hip and knee routine, about $HIP_MIN min.",
        if (c.knee >= KNEE_GENTLE) "Side plank and side-lying leg raises only. Skip calf raises and any stretch that hurts."
        else "The hip and knee routine (hip strength, calf raises, stretches). Stop anything that hurts.",
        steps = if (c.knee >= KNEE_GENTLE) listOf(RED_FLAGS) else emptyList(),
        reasons = listOf(Reason(EvidenceTag.PARTLY, "Hip-abductor strength is a mainstay of ITB rehab (small studies and clinical consensus). It is fine on any day, sore knee or not, as long as it doesn't hurt.")),
    )

    // ----------------------------------------------------------------------------------------------- alternatives

    /** A short name for an alternative row, e.g. "Strength: Routine A (knee changes)". */
    private fun optionTitle(v: Verdict): String = when (v.activity) {
        Activity.BIKE -> if (v.category == BikeCategory.RECOVERY) "Bike: very easy ride" else "Bike: easy ride"
        Activity.STRENGTH -> "Strength: Routine ${v.routine?.letter ?: "C"}" + if (v.gentle) " (knee changes)" else ""
        Activity.RUN -> if (v.runLabel == RUN_WALK_LABEL) "Run-walk" else "Run"
        Activity.WALK -> if (v.what.startsWith("Flat")) "Flat walk" else "Walk"
        Activity.HIP -> "Hip and knee routine"
    }

    private fun alternatives(c: Ctx, asked: Activity): List<CheckOption> {
        // Asked to run and can't: a walk is the closest thing, so it comes first.
        val base = if (asked == Activity.RUN) listOf(Activity.WALK, Activity.BIKE, Activity.STRENGTH, Activity.HIP)
        else listOf(Activity.BIKE, Activity.STRENGTH, Activity.WALK, Activity.RUN, Activity.HIP)
        val order = base.filter { it != asked }
        val m = c.minutes.coerceAtLeast(HomeRoutines.C_MIN)
        return order.mapNotNull { a ->
            val v = check(a, m, c.feeling, c.knee, c.records, c.profile, c.today, withAlternatives = false)
            if (v.status == CheckStatus.GO || v.status == CheckStatus.SHORTER) CheckOption(a, v.minutes, optionTitle(v)) else null
        }.take(3)
    }
}
