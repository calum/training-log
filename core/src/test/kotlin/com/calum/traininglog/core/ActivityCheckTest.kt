package com.calum.traininglog.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActivityCheckTest {
    private val today = LocalDate.of(2026, 12, 17)
    private val profile = Profile(settings = UserSettings().copy(racePlan = RacePlanSettings(enabled = false, sessionsPerWeek = 4)))
    private var n = 0

    private fun rec(daysAgo: Long, type: SessionType, min: Int, knee: Int? = null, label: String? = null, routine: String? = null, cat: BikeCategory? = null, runSec: Int? = null) =
        SessionRecord(
            id = "r${n++}", date = today.minusDays(daysAgo), type = type, minutesAvailable = min, minutesActual = min,
            feeling = Feeling.GOOD, kneePain = knee, dayLabel = label, homeRoutine = routine,
            treadmill = if (type == SessionType.TREADMILL) TreadmillLog(TreadmillStyle.STEADY, min * 60, min * 60, null, runSec = runSec) else null,
            ride = cat?.let { RideLog(it) },
        )

    private fun bike(daysAgo: Long, min: Int, cat: BikeCategory? = null) = rec(daysAgo, SessionType.BIKE, min, cat = cat)
    private fun runWalk(daysAgo: Long, knee: Int) = rec(daysAgo, SessionType.TREADMILL, 25, knee, RUN_WALK_LABEL, runSec = 8 * 60)
    private fun strength(daysAgo: Long, routine: String) = rec(daysAgo, SessionType.GYM, 30, label = HOME_STRENGTH_LABEL, routine = routine)

    /** Calum's last weeks: 90 minute rides, run-walks, a flare to 5/10 yesterday. */
    private val december = listOf(
        bike(20, 45), bike(19, 30), bike(18, 30), bike(16, 45), rec(17, SessionType.CORE, 14, knee = 0),
        bike(10, 90), bike(8, 90), runWalk(8, 1), runWalk(5, 1), bike(3, 90), bike(1, 45), runWalk(1, 5),
        strength(6, "A"), strength(3, "B"),
    )

    private fun check(a: Activity, min: Int, knee: Int = 0, feeling: Feeling = Feeling.GOOD, records: List<SessionRecord> = december) =
        ActivityCheck.check(a, min, feeling, knee, records, profile, today)

    @Test fun runWithASoreKneeIsRefusedWithSomethingElseOffered() {
        val v = check(Activity.RUN, 30, knee = 4)
        assertEquals(CheckStatus.INSTEAD, v.status)
        assertTrue(v.alternatives.isNotEmpty())
        assertTrue(v.alternatives.none { it.activity == Activity.RUN })
    }

    @Test fun afterTheFlareRunningIsBackToWalkingOnlyWithAnEarliestDate() {
        val v = check(Activity.RUN, 30, knee = 0)
        assertEquals(CheckStatus.INSTEAD, v.status)
        assertTrue(v.headline.contains("walking only"), v.headline)
        assertTrue(v.reasons.single().text.contains("Earliest"), v.reasons.single().text)
    }

    @Test fun runThirtyGivesARunWalkUntilProperRunsAreEarned() {
        // Two calm weeks of knee scores with no flare: the stage leaves walking only and a run-walk is offered.
        val calm = (32L downTo 16L step 2).map { bike(it, 40).copy(kneePain = 0) }
        val v = check(Activity.RUN, 30, records = calm)
        assertEquals(CheckStatus.GO, v.status, v.headline)
        assertEquals(RUN_WALK_LABEL, v.runLabel)
        assertTrue(v.what.contains("1 min run / 2 min walk x 8"), v.what)
        assertEquals(29, v.minutes) // 5 min walk + 8 x 3 min
        assertEquals(8, v.runMinutes)
    }

    @Test fun properRunsOnlyAfterTheRunWalkLadderIsDone() {
        val calm = (32L downTo 16L step 2).map { bike(it, 40).copy(kneePain = 0) }
        val ladder = listOf(13L, 11L, 9L, 7L).map { runWalk(it, 0) }
        val v = check(Activity.RUN, 30, records = calm + ladder)
        assertEquals(RUN_LABEL, v.runLabel, v.what)
        assertTrue(v.what.contains("continuous"), v.what)
    }

    @Test fun noRunTheDayAfterARun() {
        val calm = (32L downTo 16L step 2).map { bike(it, 40).copy(kneePain = 0) }
        val v = check(Activity.RUN, 30, records = calm + runWalk(1, 0))
        assertEquals(CheckStatus.INSTEAD, v.status)
        assertTrue(v.headline.contains("yesterday"), v.headline)
    }

    @Test fun ninetyMinutesOnTheBikeWithASoreKneeIsCutToAnEasyFortyFive() {
        val v = check(Activity.BIKE, 90, knee = 3, records = december.filter { it.date < today.minusDays(4) })
        assertEquals(CheckStatus.SHORTER, v.status)
        assertEquals(ActivityCheck.AMBER_RIDE, v.minutes)
        assertEquals(BikeCategory.RECOVERY, v.category)
        assertTrue(v.headline.startsWith("That's too much right now"))
    }

    @Test fun rideLengthGrowsThirtyMinutesAtATime() {
        val rides = listOf(27L, 25L, 23L, 20L, 18L, 16L, 13L, 11L, 9L).map { bike(it, 90) } + bike(6, 60)
        assertEquals(CheckStatus.GO, check(Activity.BIKE, 120, records = rides).status)
        val v = check(Activity.BIKE, 180, records = rides)
        assertEquals(CheckStatus.SHORTER, v.status)
        assertEquals(120, v.minutes)
    }

    @Test fun theSevenDayCeilingCapsABigWeek() {
        // 390 min over the three weeks before, 150 in the last 7 days: 540 / 4 = 135 a week, ceiling 175, 25 left.
        // Strength does not count towards it.
        val base = listOf(27L, 25L, 20L, 18L, 13L, 11L).map { bike(it, 65) }
        val recent = listOf(bike(5, 75), bike(2, 75), strength(3, "A"))
        val load = ActivityCheck.load(base + recent, today, null)
        assertEquals(150, load.last7)
        assertEquals(135, load.base)
        assertEquals(175, load.ceiling)
        val v = check(Activity.BIKE, 60, records = base + recent)
        assertEquals(25, v.minutes)
        assertEquals(CheckStatus.GO, check(Activity.STRENGTH, 30, records = base + recent.dropLast(1)).status)
        assertTrue(v.reasons.any { it.text.contains("last 7 days") })
    }

    @Test fun theCeilingNeverDropsBelowTheFloor() {
        assertEquals(ActivityCheck.WEEK_FLOOR, ActivityCheck.load(emptyList(), today, null).ceiling)
    }

    @Test fun strengthAlternatesAAndBAndUsesCWhenShort() {
        val lastA = listOf(strength(5, "A"))
        assertEquals(HomeRoutine.B, check(Activity.STRENGTH, 30, records = lastA).routine)
        assertEquals(HomeRoutine.A, check(Activity.STRENGTH, 30, records = listOf(strength(5, "B"))).routine)
        assertEquals(HomeRoutine.C, check(Activity.STRENGTH, 15, records = lastA).routine)
        assertEquals(HomeRoutine.C, check(Activity.STRENGTH, 30, feeling = Feeling.ROUGH, records = lastA).routine)
    }

    @Test fun strengthNeedsFortyEightHoursAndTwoAWeekIsTheDose() {
        assertEquals(CheckStatus.INSTEAD, check(Activity.STRENGTH, 30, records = listOf(strength(1, "A"))).status)
        // Thursday 17 Dec: Monday and Tuesday's sessions make two this week.
        val v = check(Activity.STRENGTH, 30, records = listOf(strength(3, "A"), strength(2, "B")))
        assertTrue(v.headline.contains("Two strength sessions"), v.headline)
    }

    @Test fun aSoreKneeDropsJumpsAndTheLoadedSquat() {
        val v = check(Activity.STRENGTH, 30, knee = 4, records = listOf(strength(5, "A")))
        assertEquals(CheckStatus.GO, v.status)
        assertTrue(v.steps.none { it.contains("Stick landings") || it.contains("Pogo") })
        assertTrue(v.steps.any { it.contains("bodyweight only") })
        val red = check(Activity.STRENGTH, 30, knee = 5, records = listOf(strength(5, "A")))
        assertTrue(red.steps.none { it.contains("squat", ignoreCase = true) && it.contains("kettlebell") })
        assertTrue(red.steps.any { it.contains("Squat left out") })
    }

    @Test fun jumpsComeBackOnlyAfterTwoCleanRunWalks() {
        val calm = (32L downTo 16L step 2).map { bike(it, 40).copy(kneePain = 0) }
        val noRuns = check(Activity.STRENGTH, 30, records = calm)
        assertTrue(noRuns.steps.none { it.contains("Pogo") })
        val twoClean = check(Activity.STRENGTH, 30, records = calm + runWalk(13, 0) + runWalk(10, 0))
        assertTrue(twoClean.steps.any { it.contains("Pogo") }, twoClean.steps.toString())
    }

    @Test fun hardRidesAreOfferedOnlyWithACalmKneeAndRoomInTheWeek() {
        val easyWeeks = listOf(bike(20, 90), bike(13, 90), bike(6, 60))
        assertTrue(check(Activity.BIKE, 90, records = easyWeeks).steps.any { it.contains("hard session") })
        assertTrue(check(Activity.BIKE, 90, knee = 3, records = easyWeeks).steps.none { it.contains("hard session") })
        val twoHard = easyWeeks + bike(5, 60, BikeCategory.SWEET_SPOT) + bike(3, 60, BikeCategory.THRESHOLD)
        assertTrue(check(Activity.BIKE, 90, records = twoHard).steps.none { it.contains("hard session") })
    }

    @Test fun illMeansRestAndAVeryHighKneeMeansNoBike() {
        assertEquals(CheckStatus.REST, check(Activity.BIKE, 60, feeling = Feeling.ILL).status)
        val v = check(Activity.BIKE, 60, knee = 7)
        assertEquals(CheckStatus.INSTEAD, v.status)
        assertTrue(v.alternatives.all { it.activity == Activity.HIP }, v.alternatives.toString())
    }

    @Test fun theHipRoutineIsAlwaysFine() {
        assertEquals(CheckStatus.GO, check(Activity.HIP, 15, knee = 6).status)
    }

    @Test fun freeChoiceWeekCountsSessionsAgainstTheSetting() {
        val w = Coach.freeWeek(listOf(bike(0, 30), bike(1, 30), rec(1, SessionType.CORE, 10, label = KneeCareRecord.DAY_LABEL)), profile, today)
        assertEquals(4, w.total)
        assertEquals(2, w.done)
        assertNull(Coach.nextUpText(null, emptyList(), profile, today))
        assertNotNull(Coach.goodWeek(null, emptyList(), profile, today))
    }
}
