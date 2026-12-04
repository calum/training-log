package com.calum.traininglog.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.min

/**
 * Rewards and motivation engine. Pure and deterministic: everything is derived from the session history.
 *
 * Design rules (no guilt):
 *  - Only effort is rewarded. Nothing is ever deducted and no screen needs to show a deficit.
 *  - Rings and streaks never go negative; an empty week is simply a week with nothing in it.
 *  - Variable positive feedback: celebration wording varies (deterministically per session).
 */

/** XP earned by one session, split so the finish screen can show where it came from. */
data class XpBreakdown(
    val base: Int,
    /** Working sets (gym) or minutes (everything else). */
    val effort: Int,
    val variety: Int,
    val rir: Int,
    val pr: Int,
    /** Hyrox only: a station completed at the full race standard. */
    val race: Int = 0,
    /** Hyrox only: a simulation (a bonus for the true race-order rehearsal). */
    val sim: Int = 0,
) {
    val total: Int get() = base + effort + variety + rir + pr + race + sim

    /** Human readable parts, only the non-zero ones, e.g. "Session 100", "Sets 48", "PR 25". */
    val lines: List<String>
        get() = buildList {
            add("Session $base")
            if (effort > 0) add("Effort $effort")
            if (variety > 0) add("New style $variety")
            if (rir > 0) add("RIR logged $rir")
            if (pr > 0) add("PR $pr")
            if (race > 0) add("Race standard $race")
            if (sim > 0) add("Simulation $sim")
        }
}

data class PersonalRecord(val date: LocalDate, val exerciseId: String, val text: String, val sessionId: String = "")

data class Badge(val id: String, val title: String, val description: String, val unlockedOn: LocalDate?) {
    val unlocked: Boolean get() = unlockedOn != null
}

/**
 * Progress toward the "good week" (the targets in [UserSettings]; default 2 gym + 3 treadmill) for the current Mon-Sun week.
 * [progress] is 0..1 toward the target. [bonus] is 0..1 past the target up to the stretch ceiling
 * (the stretch targets in [UserSettings]). Both are clamped; there is no negative value.
 */
data class WeeklyRing(
    val gym: Int,
    val treadmill: Int,
    val gymTarget: Int,
    val treadmillTarget: Int,
    val progress: Double,
    val bonus: Double,
) {
    val goodWeek: Boolean get() = progress >= 1.0
}

/**
 * [xpIntoLevel] is XP earned inside the current level; [xpForNextLevel] is the size of the current level
 * (XP needed to go from its start to the next level). `xpIntoLevel / xpForNextLevel` is the level bar fraction.
 *
 * Streak: "active weeks in a row" (Mon-Sun weeks). See [Rewards.streakFor] for the exact rules.
 */
data class RewardsSummary(
    val xp: Int,
    val level: Int,
    val levelName: String,
    val xpIntoLevel: Int,
    val xpForNextLevel: Int,
    val prs: List<PersonalRecord>,
    /** Ids of sessions that set at least one PR, so history rows can be marked. */
    val prSessionIds: Set<String>,
    val ring: WeeklyRing,
    val activeWeekStreak: Int,
    val longestStreak: Int,
    val restTokens: Int,
    val badges: List<Badge>,
    val sessionXp: Map<String, XpBreakdown>,
    val totalSessions: Int,
) {
    val levelFraction: Double get() = if (xpForNextLevel <= 0) 0.0 else (xpIntoLevel.toDouble() / xpForNextLevel).coerceIn(0.0, 1.0)
    val unlockedBadges: List<Badge> get() = badges.filter { it.unlocked }
}

object Rewards {
    const val GYM_BASE = 100
    const val GYM_PER_SET = 8
    const val GYM_SET_CAP = 20
    const val OTHER_BASE = 40
    const val PER_MINUTE = 1.5
    const val TREADMILL_MINUTE_CAP = 90
    const val CORE_MINUTE_CAP = 30
    const val HIKE_MINUTE_CAP = 120
    const val VARIETY_BONUS = 15
    const val RIR_BONUS = 10
    const val PR_BONUS = 25
    const val VARIETY_WINDOW = 3
    const val HYROX_BASE = 80
    const val HYROX_PER_STATION = 15
    const val HYROX_NEW_STATION = 10
    const val HYROX_RACE_STANDARD = 30
    /** A small bonus for each run between stations (up to [HYROX_RUN_CAP] of them). */
    const val HYROX_PER_RUN = 5
    const val HYROX_RUN_CAP = 8
    /** A Hyrox simulation (race-order rehearsal): a flat bonus for doing it in order, however it went. */
    const val HYROX_SIM_BONUS = 40

    const val TOKEN_EVERY_ACTIVE_WEEKS = 4
    const val MAX_TOKENS = 2
    const val COMEBACK_GAP_DAYS = 14L

    val levelNames = listOf(
        "Warm-up", "Regular", "Showing Up", "Iron Dad", "Hill Climber", "Steady Engine",
        "Plate Mover", "Trail Blazer", "Tireless", "Mountain Goat", "Iron Legend", "Evergreen",
    )

    /** Size of the span from level [level] to [level]+1: 200, 250, 300 ... (gently increasing). */
    fun levelSpan(level: Int): Int = 150 + 50 * level

    /** Total XP at which [level] starts. Level 1 starts at 0. */
    fun levelStart(level: Int): Int = (1 until level).sumOf { levelSpan(it) }

    fun levelFor(xp: Int): Int {
        var level = 1
        var start = 0
        while (xp >= start + levelSpan(level)) {
            start += levelSpan(level)
            level++
        }
        return level
    }

    fun levelName(level: Int): String = levelNames[(level - 1).coerceIn(0, levelNames.lastIndex)]

    // ---------------------------------------------------------------- summary

    fun summary(records: List<SessionRecord>, today: LocalDate, settings: UserSettings = UserSettings()): RewardsSummary {
        val sorted = records.filter { it.date <= today }.sortedBy { it.date }
        val a = analyse(sorted, settings)
        val xp = a.xp.values.sumOf { it.total }
        val level = levelFor(xp)
        val streak = streakFor(sorted, today)
        return RewardsSummary(
            xp = xp,
            level = level,
            levelName = levelName(level),
            xpIntoLevel = xp - levelStart(level),
            xpForNextLevel = levelSpan(level),
            prs = a.prs,
            prSessionIds = a.prs.map { it.sessionId }.toSet(),
            ring = ring(sorted, today, settings),
            activeWeekStreak = streak.streak,
            longestStreak = streak.longest,
            restTokens = streak.tokens,
            badges = badges(sorted, a, streak, settings),
            sessionXp = a.xp,
            totalSessions = sorted.count { !it.isKneeCare },
        )
    }

    /** XP for one session given the sessions before it (the record is placed after them). */
    fun sessionXp(record: SessionRecord, before: List<SessionRecord>, settings: UserSettings = UserSettings()): XpBreakdown {
        val prior = before.filter { it.id != record.id && it.date <= record.date }.sortedBy { it.date }
        return analyse(prior + record, settings).xp.getValue(record.id)
    }

    // ---------------------------------------------------------------- weekly ring

    fun ring(sorted: List<SessionRecord>, today: LocalDate, settings: UserSettings = UserSettings()): WeeklyRing {
        val gymTarget = settings.gymTarget
        val tmTarget = settings.treadmillTarget
        val gymStretch = settings.effectiveGymStretch
        val tmStretch = settings.effectiveTreadmillStretch
        val w = Stats.week(sorted.filter { it.date <= today }, today)
        val gymDone = min(w.gym, gymTarget)
        val tmDone = min(w.treadmill, tmTarget)
        val total = gymTarget + tmTarget
        val progress = if (total == 0) 1.0 else (gymDone + tmDone).toDouble() / total
        val bonusCap = (gymStretch - gymTarget) + (tmStretch - tmTarget)
        val bonusDone = (min(w.gym, gymStretch) - gymDone) + (min(w.treadmill, tmStretch) - tmDone)
        return WeeklyRing(
            gym = w.gym,
            treadmill = w.treadmill,
            gymTarget = gymTarget,
            treadmillTarget = tmTarget,
            progress = progress.coerceIn(0.0, 1.0),
            bonus = if (bonusCap == 0) 0.0 else (bonusDone.toDouble() / bonusCap).coerceIn(0.0, 1.0),
        )
    }

    // ---------------------------------------------------------------- streak

    internal data class StreakResult(val streak: Int, val longest: Int, val tokens: Int, val fourWeekOn: LocalDate?)

    private fun weekStart(date: LocalDate): LocalDate = Stats.weekOf(date).start

    /**
     * Active-weeks streak with rest tokens.
     *  - A Mon-Sun week is active if at least one session (any type) was logged in it.
     *  - Active week: streak +1. Every 4th active week ever earns 1 rest token (max 2 banked).
     *  - A fully empty PAST week while a streak is running automatically spends 1 token and the streak is
     *    kept (it is not extended). With no token, the streak restarts from zero; nothing else is lost.
     *  - The current week still in progress never counts against you: empty so far means no change at all.
     *  - Counting starts at the first week with a session, so a brand new user has no empty weeks.
     */
    internal fun streakFor(sorted: List<SessionRecord>, today: LocalDate): StreakResult {
        if (sorted.isEmpty()) return StreakResult(0, 0, 0, null)
        val byWeek = sorted.groupBy { weekStart(it.date) }
        val currentWeek = weekStart(today)
        var week = weekStart(sorted.first().date)
        var streak = 0
        var longest = 0
        var tokens = 0
        var activeTotal = 0
        var fourOn: LocalDate? = null
        while (week <= currentWeek) {
            val sessions = byWeek[week]
            if (sessions != null) {
                streak++
                activeTotal++
                if (activeTotal % TOKEN_EVERY_ACTIVE_WEEKS == 0) tokens = min(MAX_TOKENS, tokens + 1)
                if (streak > longest) longest = streak
                if (streak >= 4 && fourOn == null) fourOn = sessions.maxOf { it.date }
            } else if (week < currentWeek && streak > 0) {
                if (tokens > 0) tokens-- else streak = 0
            }
            week = week.plusWeeks(1)
        }
        return StreakResult(streak, longest, tokens, fourOn)
    }

    // ---------------------------------------------------------------- XP and PR analysis

    private data class Analysis(val xp: Map<String, XpBreakdown>, val prs: List<PersonalRecord>)

    private fun analyse(sorted: List<SessionRecord>, settings: UserSettings = UserSettings()): Analysis {
        val bestWeight = HashMap<String, Double>()
        val bestReps = HashMap<String, HashMap<Double, Int>>()
        val recentStyles = ArrayDeque<TreadmillStyle>()
        val xp = LinkedHashMap<String, XpBreakdown>()
        val prs = mutableListOf<PersonalRecord>()
        val stationHistory = HashMap<String, MutableList<StationLog>>()
        // Complete simulations so far, by format: (load factor, total seconds).
        val simHistory = HashMap<SimFormat, MutableList<Pair<Double, Int>>>()

        for (rec in sorted) {
            val found = mutableListOf<PersonalRecord>()
            for (log in rec.exercises) {
                val sets = log.sets.filter { it.reps > 0 }
                if (sets.isEmpty()) continue
                val id = log.exerciseId
                if (ExerciseLibrary.isCustom(id)) continue // no personal records for free-text exercises
                if (id == ExerciseLibrary.CALF_HOME_ID) continue // home calf work is a small add-on: its progress shows in the prescription, not as PRs
                val name = ExerciseLibrary.nameOf(id)
                val known = bestWeight.containsKey(id)
                val prevMax = bestWeight[id] ?: 0.0
                val repsAt = bestReps.getOrPut(id) { HashMap() }
                val sessMax = sets.maxOf { it.weightKg }
                if (known) {
                    if (sessMax > prevMax && sessMax > 0.0) {
                        found += PersonalRecord(rec.date, id, "$name: heaviest yet at ${num(sessMax)} kg", rec.id)
                    } else {
                        val repPr = sets.groupBy { it.weightKg }
                            .mapValues { (_, v) -> v.maxOf { it.reps } }
                            .filter { (w, r) -> repsAt[w]?.let { r > it } == true }
                            .maxByOrNull { it.key }
                        if (repPr != null) {
                            found += PersonalRecord(
                                rec.date, id,
                                "$name: ${repPr.value} reps at ${num(repPr.key)} kg (was ${repsAt.getValue(repPr.key)})",
                                rec.id,
                            )
                        }
                    }
                }
                bestWeight[id] = maxOf(prevMax, sessMax)
                for (s in sets) repsAt[s.weightKg] = maxOf(repsAt[s.weightKg] ?: 0, s.reps)
            }

            var hyroxVariety = 0
            var race = 0
            if (rec.stations.isNotEmpty()) {
                val stationPrs = LinkedHashMap<String, PersonalRecord>()
                for (st in rec.stations) {
                    if (HyroxStation.byId(st.stationId) == null) continue
                    if (st.stationId !in stationPrs) {
                        hyroxPr(rec, st, stationHistory[st.stationId].orEmpty())?.let { stationPrs[st.stationId] = it }
                    }
                }
                found += stationPrs.values
                hyroxVariety = rec.stations.map { it.stationId }.distinct()
                    .count { HyroxStation.byId(it) != null && stationHistory[it].isNullOrEmpty() } * HYROX_NEW_STATION
                if (rec.stations.any { HyroxStandards.meets(settings.hyroxDivision, it, settings.hyroxWeightOverrides) }) race = HYROX_RACE_STANDARD
                for (st in rec.stations) stationHistory.getOrPut(st.stationId) { mutableListOf() }.add(st)
            }
            rec.sim?.let { sim -> simPr(rec, sim, simHistory[sim.format].orEmpty())?.let { found += it } }
            rec.sim?.takeIf { it.complete }?.let { simHistory.getOrPut(it.format) { mutableListOf() }.add(it.loadFactor to it.totalSec) }
            prs += found

            var variety = 0
            if (rec.type == SessionType.TREADMILL) {
                rec.treadmill?.let { t ->
                    if (t.style !in recentStyles) variety = VARIETY_BONUS
                    recentStyles.addLast(t.style)
                    while (recentStyles.size > VARIETY_WINDOW) recentStyles.removeFirst()
                }
            }
            xp[rec.id] = baseXp(rec).copy(variety = variety + hyroxVariety, pr = if (found.isNotEmpty()) PR_BONUS else 0, race = race, sim = if (rec.sim != null) HYROX_SIM_BONUS else 0)
        }
        return Analysis(xp, prs)
    }

    private fun volume(st: StationLog): Int? = st.distanceM ?: st.reps

    /** PR for one station: heaviest load for the same distance or reps, or the best time at the same or a heavier weight. */
    private fun hyroxPr(rec: SessionRecord, st: StationLog, priors: List<StationLog>): PersonalRecord? {
        val station = HyroxStation.byId(st.stationId) ?: return null
        val vol = volume(st) ?: return null
        val same = priors.filter { volume(it) == vol }
        if (same.isEmpty()) return null
        val unit = if (station.kind == StationKind.REPS) "reps" else "m"
        val id = "hyrox:${station.id}"
        val w = st.weightKg
        if (w != null && w > (same.maxOf { it.weightKg ?: 0.0 })) {
            return PersonalRecord(rec.date, id, "${station.displayName}: heaviest yet at ${num(w)} kg over $vol $unit", rec.id)
        }
        val secs = st.seconds
        if (secs != null) {
            val comparable = same.filter { it.seconds != null && (it.weightKg ?: 0.0) >= (w ?: 0.0) }
            if (comparable.isNotEmpty()) {
                val best = comparable.minOf { it.seconds!! }
                if (secs < best) {
                    return PersonalRecord(rec.date, id, "${station.displayName}: $vol $unit in ${clock(secs)} (was ${clock(best)})", rec.id)
                }
            }
        }
        return null
    }

    private fun clock(sec: Int) = "${sec / 60}:${"%02d".format(sec % 60)}"

    private fun longClock(sec: Int) = if (sec >= 3600) "${sec / 3600}:${"%02d".format(sec % 3600 / 60)}:${"%02d".format(sec % 60)}" else clock(sec)

    /**
     * A simulation PR: a complete simulation quicker than every earlier complete one of the same format done at the
     * same or a lighter load (so a fast lighter first attempt never blocks a heavier one). The first never counts.
     */
    private fun simPr(rec: SessionRecord, sim: SimMeta, priors: List<Pair<Double, Int>>): PersonalRecord? {
        if (!sim.complete || sim.totalSec <= 0) return null
        val comparable = priors.filter { it.first <= sim.loadFactor + 0.001 && it.second > 0 }
        if (comparable.isEmpty()) return null
        val best = comparable.minOf { it.second }
        if (sim.totalSec >= best) return null
        return PersonalRecord(rec.date, "hyrox_sim:${sim.format.id}", "${sim.format.label} simulation: ${longClock(sim.totalSec)} (was ${longClock(best)})", rec.id)
    }

    private fun baseXp(rec: SessionRecord): XpBreakdown {
        return when (rec.type) {
            SessionType.GYM -> {
                val setCount = rec.exercises.sumOf { e -> e.sets.count { it.reps > 0 } }
                val allSets = rec.exercises.flatMap { it.sets }
                val rir = if (allSets.isNotEmpty() && allSets.all { it.rir != null }) RIR_BONUS else 0
                XpBreakdown(GYM_BASE, min(setCount, GYM_SET_CAP) * GYM_PER_SET, 0, rir, 0)
            }
            SessionType.TREADMILL -> {
                val minutes = rec.treadmill?.let { it.completedSec / 60 } ?: rec.minutesActual
                XpBreakdown(OTHER_BASE, minuteXp(minutes, TREADMILL_MINUTE_CAP), 0, 0, 0)
            }
            SessionType.CORE ->
                if (rec.isKneeCare) XpBreakdown(KneeCareRecord.XP_BASE, minuteXp(rec.minutesActual, KneeCareRecord.XP_MINUTE_CAP, KneeCareRecord.XP_PER_MINUTE), 0, 0, 0)
                else XpBreakdown(OTHER_BASE, minuteXp(rec.minutesActual, CORE_MINUTE_CAP), 0, 0, 0)
            // A ride earns like a hike (other base plus capped minutes); intensity never changes XP.
            SessionType.HIKE, SessionType.BIKE -> XpBreakdown(OTHER_BASE, minuteXp(rec.minutesActual, HIKE_MINUTE_CAP), 0, 0, 0)
            SessionType.HYROX -> XpBreakdown(
                HYROX_BASE,
                rec.stations.map { it.stationId }.distinct().count { HyroxStation.byId(it) != null } * HYROX_PER_STATION +
                    min(rec.stations.count { HyroxRuns.isRun(it) }, HYROX_RUN_CAP) * HYROX_PER_RUN,
                0, 0, 0,
            )
        }
    }

    private fun minuteXp(minutes: Int, cap: Int, perMinute: Double = PER_MINUTE): Int = (min(minutes.coerceAtLeast(0), cap) * perMinute).toInt()

    private fun num(x: Double) = if (x % 1.0 == 0.0) x.toInt().toString() else x.toString()

    // ---------------------------------------------------------------- badges

    private fun badges(all: List<SessionRecord>, a: Analysis, streak: StreakResult, settings: UserSettings): List<Badge> {
        // Knee care is an add-on, not a workout: it has its own badge and does not count towards the session badges.
        val kneeCare = all.filter { it.isKneeCare }
        val sorted = all.filter { !it.isKneeCare }
        fun nth(n: Int) = sorted.getOrNull(n - 1)?.date
        fun first(pred: (SessionRecord) -> Boolean) = sorted.firstOrNull(pred)?.date

        val comeback = sorted.zipWithNext().firstOrNull { (p, c) -> ChronoUnit.DAYS.between(p.date, c.date) >= COMEBACK_GAP_DAYS }?.second?.date

        val seen = mutableSetOf<TreadmillStyle>()
        var allStyles: LocalDate? = null
        for (r in sorted) {
            r.treadmill?.let { seen += it.style }
            if (allStyles == null && seen.size == TreadmillStyle.entries.size) allStyles = r.date
        }

        val goodWeekText = buildList {
            if (settings.gymTarget > 0) add("${settings.gymTarget} gym")
            if (settings.treadmillTarget > 0) add("${settings.treadmillTarget} treadmill")
        }.joinToString(" + ")
        // With both targets at 0 there is no good week to be early for.
        val earlyWeek = if (goodWeekText.isEmpty()) null else sorted.groupBy { weekStart(it.date) }.toSortedMap().firstNotNullOfOrNull { (start, list) ->
            val friday = start.with(DayOfWeek.FRIDAY)
            var gym = 0
            var tm = 0
            list.filter { it.date <= friday }.sortedBy { it.date }.firstOrNull { r ->
                if (r.type == SessionType.GYM) gym++
                if (r.type == SessionType.TREADMILL) tm++
                gym >= settings.gymTarget && tm >= settings.treadmillTarget
            }?.date
        }

        val prFirst = a.prs.firstOrNull()?.date

        val firstStation = first { r -> r.stations.any { HyroxStation.byId(it.stationId) != null } }
        val seenStations = mutableSetOf<String>()
        var allEight: LocalDate? = null
        var raceStandard: LocalDate? = null
        for (r in sorted) {
            r.stations.forEach { st -> HyroxStation.byId(st.stationId)?.let { seenStations += it.id } }
            if (allEight == null && seenStations.size == HyroxStation.entries.size) allEight = r.date
            if (raceStandard == null && r.stations.any { HyroxStandards.meets(settings.hyroxDivision, it, settings.hyroxWeightOverrides) }) raceStandard = r.date
        }

        return listOf(
            Badge("first_session", "First step", "Log your first session", nth(1)),
            Badge("first_gym", "Iron welcome", "Log your first gym session", first { it.type == SessionType.GYM }),
            Badge("first_treadmill", "On the belt", "Log your first treadmill session", first { it.type == SessionType.TREADMILL }),
            Badge("first_pr", "New high", "Set your first personal record", prFirst),
            Badge("sessions_5", "High five", "Log 5 sessions", nth(5)),
            Badge("sessions_10", "Double digits", "Log 10 sessions", nth(10)),
            Badge("sessions_25", "Quarter century", "Log 25 sessions", nth(25)),
            Badge("sessions_50", "Fifty strong", "Log 50 sessions", nth(50)),
            Badge("squat_100", "Hundred club", "Squat 100 kg", first { r -> r.exercises.any { it.exerciseId == "squat" && it.sets.any { s -> s.weightKg >= 100.0 && s.reps > 0 } } }),
            Badge("comeback", "Welcome back", "Return after 2 weeks or more away. Coming back is the hard part", comeback),
            Badge("all_styles", "Style collector", "Try every treadmill style", allStyles),
            Badge("long_walker", "Long walker", "Walk for 90 minutes or more in one treadmill session", first { r ->
                r.type == SessionType.TREADMILL && (r.treadmill?.completedSec?.div(60) ?: r.minutesActual) >= 90
            }),
            Badge("early_week", "Early bird week", if (goodWeekText.isEmpty()) "Hit your good-week target by Friday" else "Hit the good-week target ($goodWeekText) by Friday", earlyWeek),
            Badge("quiet_hero", "Quiet hero", "Felt rough, still showed up for 30 minutes or less", first { it.feeling == Feeling.ROUGH && it.minutesActual in 1..30 }),
            Badge("streak_4", "Month of momentum", "Be active 4 weeks in a row", streak.fourWeekOn),
            Badge("hyrox_first_station", "First station", "Log any Hyrox station", firstStation),
            Badge("hyrox_all_eight", "All eight", "Log all 8 Hyrox stations at least once", allEight),
            Badge("hyrox_race_standard", "Race standard", "Complete any Hyrox station at the full race standard for your division", raceStandard),
            Badge("hyrox_first_sim", "First simulation", "Finish a Hyrox simulation, in race order", first { it.sim != null }),
            Badge("knee_care_10", "Knee care x ${KneeCareRecord.BADGE_COUNT}", "Do ${KneeCareRecord.BADGE_COUNT} knee care sessions", kneeCare.getOrNull(KneeCareRecord.BADGE_COUNT - 1)?.date),
        )
    }

    // ---------------------------------------------------------------- celebration

    private val xpPhrases = listOf(
        "+%d XP banked. Nice work.",
        "That's +%d XP in the bag.",
        "+%d XP. Every session counts.",
        "You earned +%d XP today.",
        "+%d XP. Showing up, again.",
        "+%d XP. Future you says thanks.",
    )
    private val levelPhrases = listOf(
        "Level up! You're now level %1\$d: %2\$s.",
        "New level: %2\$s (level %1\$d). Well earned.",
        "Level %1\$d reached. Welcome, %2\$s.",
        "You levelled up to %2\$s (level %1\$d)!",
        "Ding! Level %1\$d, %2\$s.",
        "Onwards and upwards: %2\$s, level %1\$d.",
    )
    private val prPhrases = listOf(
        "New personal record! %s",
        "PR! %s",
        "Personal best: %s",
        "You just beat your best. %s",
        "Record broken. %s",
        "Stronger than ever. %s",
    )
    private val badgePhrases = listOf(
        "Badge unlocked: %s.",
        "New badge: %s!",
        "You earned the %s badge.",
        "Trophy shelf update: %s.",
        "Unlocked: %s.",
        "A shiny new badge: %s.",
    )

    private fun pick(pool: List<String>, id: String, kind: String): String =
        pool[Math.floorMod("$id|$kind".hashCode(), pool.size)]

    /**
     * Up to 3 short upbeat messages for the finish screen. The XP message (with breakdown) always comes first,
     * then at most two of: level up, badge unlocked, personal record (in that priority).
     * Wording varies but is fully determined by the record id.
     */
    fun celebration(record: SessionRecord, before: List<SessionRecord>, settings: UserSettings = UserSettings()): List<String> {
        val prior = before.filter { it.id != record.id && it.date <= record.date }
        val withIt = prior + record
        val beforeSummary = summary(prior, record.date, settings)
        val after = summary(withIt, record.date, settings)
        val xp = after.sessionXp.getValue(record.id)

        val special = mutableListOf<String>()
        if (after.level > beforeSummary.level) {
            special += String.format(pick(levelPhrases, record.id, "level"), after.level, after.levelName)
        }
        val already = beforeSummary.unlockedBadges.map { it.id }.toSet()
        val newBadges = after.unlockedBadges.filter { it.id !in already }
        if (newBadges.isNotEmpty()) special += String.format(pick(badgePhrases, record.id, "badge"), newBadges.first().title)
        val prs = after.prs.filter { it.sessionId == record.id }
        if (prs.isNotEmpty()) special += String.format(pick(prPhrases, record.id, "pr"), prs.first().text)

        val xpMsg = String.format(pick(xpPhrases, record.id, "xp"), xp.total) + " (" + xp.lines.joinToString(", ") + ")"
        return (listOf(xpMsg) + special).take(3)
    }
}
