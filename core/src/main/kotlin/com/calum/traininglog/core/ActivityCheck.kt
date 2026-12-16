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
    const val KNEE_GENTLE = 7
    const val AMBER_RIDE = 45
    const val RED_RIDE = 30
    const val AMBER_WALK = 30
    const val ROUGH_RIDE = 45
    const val HARD_PER_WEEK = 2
    const val STRENGTH_PER_WEEK = 2
    const val STRENGTH_GAP_DAYS = 2L
    const val HIP_MIN = 10
    private const val RUN_WARM_UP = 5
    private const val MIN_RUN_WALK_REPS = 3

    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

    fun minutesOf(r: SessionRecord): Int = r.treadmill?.let { it.completedSec / 60 } ?: r.minutesActual

    /**
     * Aerobic minutes (bike, run, walk; not strength, not knee care) in the last 7 days, today included, and the safe
     * ceiling for them: 1.3 x the average week of the last 28 days (the 7 days included, so the ceiling rises with steady
     * training), never under [WEEK_FLOOR], never over the weekly cap setting. Strength has its own limits (48 h, twice a week).
     */
    data class Load(val last7: Int, val ceiling: Int, val base: Int) {
        val left: Int get() = (ceiling - last7).coerceAtLeast(0)
    }

    private fun countsForLoad(r: SessionRecord) = !r.isKneeCare && r.type != SessionType.GYM && r.type != SessionType.CORE

    fun load(records: List<SessionRecord>, today: LocalDate, cap: Int?): Load {
        val rs = records.filter { it.date <= today && countsForLoad(it) }
        val last7 = rs.filter { it.date > today.minusDays(7) }.sumOf(::minutesOf)
        val base = (rs.filter { it.date > today.minusDays(28) }.sumOf(::minutesOf) / 4.0).roundToInt()
        var ceiling = maxOf(WEEK_FLOOR, (base * WEEK_GROWTH / 5).roundToInt() * 5)
        if (cap != null) ceiling = minOf(ceiling, cap)
        return Load(last7, ceiling, base)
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
                CheckStatus.REST, activity, 0, "Rest today.", "Unwell means rest. Nothing is needed today.",
                reasons = listOf(Reason(EvidenceTag.DESIGN, "Train again once you have been 24 to 48 hours without symptoms.")),
            )
        }
        val c = Ctx(knee, feeling, m, past, today, profile, RunStageLogic.assess(past, today), load(past, today, profile.settings.racePlan.maxWeeklyMinutes))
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
    )

    private fun instead(activity: Activity, headline: String, why: List<Reason>) =
        Verdict(CheckStatus.INSTEAD, activity, 0, headline, "Something else fits better today.", reasons = why)

    private fun loadReason(c: Ctx) = Reason(
        EvidenceTag.PARTLY,
        "You have done ${c.load.last7} min of riding, running and walking in the last 7 days. The safe ceiling is ${c.load.ceiling} min: " +
            "about 30% over your average week of the last 4 weeks (${c.load.base} min). Big jumps in weekly load go with more injuries (Nielsen 2014, runners).",
    )

    private fun loadUsedUp(c: Ctx, a: Activity) =
        instead(a, "Your 7-day load is used up. Strength or the hip routine still fit.", listOf(loadReason(c)))

    private fun headline(asked: Int, given: Int, what: String) =
        if (given < asked) "That's too much right now: $given min at most." else "Go for it: $what, $given min."

    // ------------------------------------------------------------------------------------------------------ bike

    private fun hardAllowed(c: Ctx): Boolean {
        if (c.knee >= KNEE_AMBER || c.feeling == Feeling.ROUGH) return false
        val hard = c.records.filter { it.ride?.category?.isHard == true }
        if (hard.any { ChronoUnit.DAYS.between(it.date, c.today) < 2 }) return false
        return hard.count { it.date > c.today.minusDays(7) } < HARD_PER_WEEK
    }

    private fun bike(c: Ctx): Verdict {
        if (c.knee >= KNEE_GENTLE) return instead(Activity.BIKE, "Not on the bike today.", listOf(Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10: gentle mobility or rest only.")))
        val longest = c.records.filter { it.type == SessionType.BIKE && it.date > c.today.minusDays(28) }.maxOfOrNull { it.minutesActual } ?: 0
        val reasons = mutableListOf<Reason>()
        var cap = (longest + RIDE_STEP).coerceIn(RIDE_FLOOR, RIDE_MAX)
        val capWhy = Reason(EvidenceTag.DESIGN, "Your longest ride in the last 4 weeks was $longest min. Rides grow by up to $RIDE_STEP min at a time, to 3 hours at most.")
        var cat = BikeCategory.ENDURANCE
        var kneeWhy: Reason? = null
        when {
            c.knee >= KNEE_NO_SQUAT -> { cap = minOf(cap, RED_RIDE); cat = BikeCategory.RECOVERY; kneeWhy = Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10: a very easy spin of up to $RED_RIDE min, only if pedalling does not hurt.") }
            c.knee >= KNEE_AMBER -> { cap = minOf(cap, AMBER_RIDE); cat = BikeCategory.RECOVERY; kneeWhy = Reason(EvidenceTag.PARTLY, "Knee ${c.knee}/10: easy only, up to $AMBER_RIDE min. Stop if it climbs above 3 or is worse the next morning (pain-monitoring, Silbernagel 2007).") }
            c.feeling == Feeling.ROUGH -> { cap = minOf(cap, ROUGH_RIDE); cat = BikeCategory.RECOVERY; kneeWhy = Reason(EvidenceTag.DESIGN, "Feeling rough: easy only, up to $ROUGH_RIDE min.") }
        }
        val allowed = minOf(cap, c.load.left)
        if (allowed < BikePrescriber.MIN_MINUTES) return loadUsedUp(c, Activity.BIKE)
        val ride = minOf(c.minutes, allowed).coerceAtLeast(BikePrescriber.MIN_MINUTES)
        if (ride < c.minutes) {
            if (kneeWhy != null && cap <= c.load.left) reasons += kneeWhy
            else if (cap <= c.load.left) reasons += capWhy
            else reasons += loadReason(c)
        } else if (kneeWhy != null) reasons += kneeWhy
        val rx = BikePrescriber.fit(cat, ride, c.profile.settings.ftpWatts)
        val steps = mutableListOf<String>()
        if (hardAllowed(c) && ride >= 45) {
            val hardMin = minOf(ride, BikePrescriber.longest(BikeCategory.SWEET_SPOT) ?: ride)
            BikePrescriber.fit(BikeCategory.SWEET_SPOT, hardMin, c.profile.settings.ftpWatts)?.let {
                steps += "A hard session fits today if you want one: ${it.description}" + if (hardMin < ride) " Ride easy for the rest." else ""
            }
        }
        reasons += Reason(EvidenceTag.PARTLY, "Most riding stays easy (about 80% easy, 20% hard); hard rides at most $HARD_PER_WEEK a week and never two days running.")
        val label = if (cat == BikeCategory.RECOVERY) "very easy ride" else "easy ride"
        return Verdict(
            if (ride < c.minutes) CheckStatus.SHORTER else CheckStatus.GO, Activity.BIKE, ride,
            headline(c.minutes, ride, label), rx?.description ?: "${cat.label} ride, $ride min.", steps, reasons, category = cat,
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
                Reason(EvidenceTag.PARTLY, "Strength was ${if (last == c.today) "today" else "yesterday"}. Muscles need about 48 hours between hard sessions."),
            ))
        }
        val week = Stats.weekOf(c.today)
        if (done.count { it.date in week } >= STRENGTH_PER_WEEK) {
            return instead(Activity.STRENGTH, "Two strength sessions are done this week. Next from Monday.", listOf(
                Reason(EvidenceTag.DESIGN, "Your plan's dose is 2 sessions a week, and a missed one is never made up."),
            ))
        }
        if (c.minutes < HIP_MIN) return instead(Activity.STRENGTH, "Under $HIP_MIN minutes: the hip routine fits instead.", listOf(Reason(EvidenceTag.DESIGN, "Your plan's C session needs about 12 minutes.")))
        val reasons = mutableListOf<Reason>()
        val routine = if (c.minutes < HomeRoutines.SHORT_MIN || c.feeling == Feeling.ROUGH) HomeRoutine.C else HomeRoutines.nextAB(c.records)
        val full = routine != HomeRoutine.C && c.minutes >= HomeRoutines.FULL_MIN
        val mins = HomeRoutines.minutes(routine, full)
        reasons += when {
            routine == HomeRoutine.C && c.feeling == Feeling.ROUGH -> Reason(EvidenceTag.DESIGN, "A rough day: C, the short session. It counts as a session.")
            routine == HomeRoutine.C -> Reason(EvidenceTag.DESIGN, "Under 20 minutes: C, the short session. It counts as a session.")
            else -> Reason(EvidenceTag.DESIGN, "A and B take turns: ${routine.letter} is next." + if (!full) " Under 30 minutes: Short 20, 2 sets of each." else "")
        }
        val mode = when {
            c.knee >= KNEE_NO_SQUAT -> KneeMode.NO_SQUAT
            c.knee >= KNEE_AMBER || c.run.flareRecent -> KneeMode.CAREFUL
            else -> KneeMode.NORMAL
        }
        if (mode != KneeMode.NORMAL) reasons += Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10" + (if (c.run.flareRecent && c.knee < KNEE_AMBER) " and a flare in the last week" else "") + ": the squat is " + (if (mode == KneeMode.NO_SQUAT) "left out." else "bodyweight only, to a high box."))
        val impact = mode == KneeMode.NORMAL && (c.run.stage > RunStage.RUN_WALK || (c.run.stage == RunStage.RUN_WALK && c.run.cleanRuns >= 2))
        if (!impact && routine != HomeRoutine.C) reasons += Reason(EvidenceTag.DESIGN, "Jumps and landings come back after two clean run-walks.")
        reasons += Reason(EvidenceTag.EVIDENCE, "Training each muscle twice a week builds more than once a week (Schoenfeld 2016 meta-analysis).")
        val steps = HomeRoutines.steps(routine, full, mode, impact, c.knee).toMutableList()
        if (c.minutes >= mins + 10) steps += "That leaves about ${c.minutes - mins} min: an easy spin or the hip routine if you want more."
        val name = "Routine ${routine.letter}" + if (routine != HomeRoutine.C && !full) " (Short 20)" else ""
        return Verdict(CheckStatus.GO, Activity.STRENGTH, mins, "Go for it: $name, $mins min.", "$name at home.", steps, reasons, routine = routine)
    }

    // ------------------------------------------------------------------------------------------------------- run

    /** When running may start again from walking only: 7 days after the last flare and 14 calm days with 4 calm sessions. */
    fun earliestRunWalk(records: List<SessionRecord>, today: LocalDate, run: RunStatus): Pair<LocalDate, Int> {
        val flare = run.lastFlare
        val calm = records.filter { r -> r.kneePain != null && r.kneePain <= RunStageLogic.CLEAN_KNEE_MAX && (flare == null || r.date > flare) && r.date <= today }
        val first = calm.minOfOrNull { it.date } ?: today.plusDays(1)
        val byFlare = flare?.plusDays(RunStageLogic.FLARE_COOLDOWN_DAYS) ?: today
        val byCalm = first.plusDays(RunStageLogic.CALM_DAYS_FOR_FIRST_RUN)
        return maxOf(byFlare, byCalm, today) to calm.size
    }

    private fun run(c: Ctx): Verdict {
        if (c.knee >= KNEE_AMBER) return instead(Activity.RUN, "No running with the knee at ${c.knee}/10.", listOf(
            Reason(EvidenceTag.PARTLY, "Running waits for a knee at 2/10 or less. A staged return after ITB pain is clinical consensus, not trial-proven."),
        ))
        if (c.run.stage == RunStage.NONE) {
            val (earliest, calm) = earliestRunWalk(c.records, c.today, c.run)
            return instead(Activity.RUN, "Not yet: running is at walking only.", listOf(Reason(
                EvidenceTag.DESIGN,
                "Run-walks come back after 14 calm days with at least ${RunStageLogic.CALM_SESSIONS_FOR_FIRST_RUN} sessions at 2/10 or less, and no flare for 7 days. " +
                    "Calm sessions so far: $calm. Earliest: about ${earliest.format(day)}, once a session with a calm knee is logged that day or later.",
            )))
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
                val reps = minOf(step.reps, (budget - RUN_WARM_UP) * 60 / cycle)
                if (reps < MIN_RUN_WALK_REPS) {
                    if (loadBound) return loadUsedUp(c, Activity.RUN)
                    return instead(Activity.RUN, "Too short for today's run-walk: it needs about ${RUN_WARM_UP + MIN_RUN_WALK_REPS * cycle / 60} min.", listOf(stageWhy("Run-walk step ${c.run.rung + 1}: ${step.label}.")))
                }
                val total = RUN_WARM_UP + ceil(reps * cycle / 60.0).toInt()
                val thisStep = RunWalkStep(step.runSec, step.walkSec, reps)
                reasons += stageWhy(
                    "You are at run-walk, step ${c.run.rung + 1} of ${RunStageLogic.RUN_WALK_LADDER.size}. Each clean run-walk (knee 2/10 or less) moves you up a step; " +
                        "proper runs start after ${RunStageLogic.RUN_WALK_LADDER.size} clean ones in a row (staged return: clinical consensus, not trials).",
                )
                val steps = mutableListOf("5 min brisk walk to warm up.", "${thisStep.label}, easy chatty effort, flat or 1% incline.", "Log it with your knee score after, so the next step can unlock.")
                if (reps < step.reps) steps += "Fewer repeats than the full step (${step.reps}): fine, it still counts."
                if (c.minutes > total + 5 && !loadBound) steps += "That leaves about ${c.minutes - total} min: walk it, or an easy spin."
                Verdict(
                    if (loadBound && total < c.minutes) CheckStatus.SHORTER else CheckStatus.GO, Activity.RUN, total,
                    if (loadBound) "That's too much right now: $total min at most." else "Go for it: run-walk, $total min.",
                    "Run-walk: ${thisStep.label}.", steps, reasons, runLabel = RUN_WALK_LABEL, runMinutes = reps * step.runSec / 60,
                )
            }
            RunStage.CONTINUOUS -> {
                val target = RunStageLogic.CONTINUOUS_LADDER_MIN[c.run.rung]
                val runMin = minOf(target, budget - RUN_WARM_UP)
                if (runMin < 10) return if (loadBound) loadUsedUp(c, Activity.RUN) else instead(Activity.RUN, "Too short for today's run: it needs about ${RUN_WARM_UP + 10} min.", emptyList())
                reasons += stageWhy("Continuous running, step ${c.run.rung + 1} of ${RunStageLogic.CONTINUOUS_LADDER_MIN.size}: $target min. It grows only after a clean run (knee 2/10 or less).")
                val total = RUN_WARM_UP + runMin
                Verdict(
                    if (loadBound && total < c.minutes) CheckStatus.SHORTER else CheckStatus.GO, Activity.RUN, total,
                    headline(if (loadBound) c.minutes else total, total, "easy run"), "Easy continuous run, $runMin min, after a 5 min walk.",
                    listOf("5 min brisk walk.", "$runMin min easy, chatty running.", "Log it with your knee score after."), reasons, runLabel = RUN_LABEL, runMinutes = runMin,
                )
            }
            RunStage.INTERVALS, RunStage.RACE_RUNS -> {
                val text = if (c.run.stage == RunStage.INTERVALS) RunStageLogic.INTERVAL_LADDER[c.run.rung]
                else "${RunStageLogic.RACE_RUN_LADDER_M[c.run.rung]} m race-pace runs with easy walking between"
                val total = minOf(budget, 40)
                if (total < 20) return if (loadBound) loadUsedUp(c, Activity.RUN) else instead(Activity.RUN, "Too short for today's run: it needs about 20 min.", emptyList())
                reasons += stageWhy("Running stage: ${c.run.stage.label.lowercase()}.")
                Verdict(
                    if (total < c.minutes && loadBound) CheckStatus.SHORTER else CheckStatus.GO, Activity.RUN, total,
                    headline(if (loadBound) c.minutes else total, total, "run session"), "$text, with a 10 min warm-up.",
                    listOf("10 min easy warm-up.", text, "Log it with your knee score after."), reasons, runLabel = RUN_LABEL, runMinutes = total - 10,
                )
            }
            RunStage.NONE -> error("handled above")
        }
    }

    // ------------------------------------------------------------------------------------------------- walk, hip

    private fun walk(c: Ctx): Verdict {
        if (c.knee >= KNEE_GENTLE) return instead(Activity.WALK, "Rest the knee today.", listOf(Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10: gentle mobility or rest only.")))
        val longest = c.records.filter { it.type == SessionType.HIKE || (it.type == SessionType.TREADMILL && !RunStageLogic.isRun(it)) }
            .filter { it.date > c.today.minusDays(28) }.maxOfOrNull(::minutesOf) ?: 0
        var cap = (longest + RIDE_STEP).coerceIn(WALK_FLOOR, WALK_MAX)
        val reasons = mutableListOf<Reason>()
        val sore = c.knee >= KNEE_AMBER
        if (sore) { cap = minOf(cap, AMBER_WALK); reasons += Reason(EvidenceTag.DESIGN, "Knee ${c.knee}/10: a flat walk of up to $AMBER_WALK min, no hills or incline.") }
        val allowed = minOf(cap, c.load.left)
        if (allowed < 10) return loadUsedUp(c, Activity.WALK)
        val w = minOf(c.minutes, allowed).coerceAtLeast(10)
        if (w < c.minutes && !sore) reasons += if (cap <= c.load.left) Reason(EvidenceTag.DESIGN, "Your longest walk in the last 4 weeks was $longest min; walks grow by up to $RIDE_STEP min at a time.") else loadReason(c)
        val what = if (sore) "Flat walk, $w min." else "Brisk walk or incline treadmill walk (4-8%), $w min."
        return Verdict(if (w < c.minutes) CheckStatus.SHORTER else CheckStatus.GO, Activity.WALK, w, headline(c.minutes, w, if (sore) "flat walk" else "walk"), what, reasons = reasons)
    }

    private fun hip(c: Ctx): Verdict = Verdict(
        CheckStatus.GO, Activity.HIP, HIP_MIN, "Go for it: the hip and knee routine, about $HIP_MIN min.",
        "The hip and knee routine (hip strength, calf raises, stretches).",
        reasons = listOf(Reason(EvidenceTag.PARTLY, "Hip-abductor strength is the mainstay of ITB rehab (clinical consensus). It is fine on any day, sore knee or not, as long as it doesn't hurt.")),
    )

    // ----------------------------------------------------------------------------------------------- alternatives

    private fun alternatives(c: Ctx, asked: Activity): List<CheckOption> {
        val order = listOf(Activity.BIKE, Activity.STRENGTH, Activity.WALK, Activity.RUN, Activity.HIP).filter { it != asked }
        val m = c.minutes.coerceAtLeast(HIP_MIN)
        return order.mapNotNull { a ->
            val v = check(a, m, c.feeling, c.knee, c.records, c.profile, c.today, withAlternatives = false)
            if (v.status == CheckStatus.GO || v.status == CheckStatus.SHORTER) CheckOption(a, v.minutes, "${a.label}: ${v.what}") else null
        }.take(3)
    }
}
