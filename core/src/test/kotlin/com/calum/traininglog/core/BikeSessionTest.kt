package com.calum.traininglog.core

import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ticket T1: the BIKE session type and ride model change nothing for old data and count where the spec says. */
class BikeSessionTest {
    private val json = Json { ignoreUnknownKeys = true }
    private var n = 0
    private fun bike(date: LocalDate, minutes: Int = 45, ride: RideLog? = null) =
        SessionRecord("b${n++}", date, SessionType.BIKE, minutes, minutes, Feeling.GOOD, ride = ride)

    // ---- the race plan counts a ride for everything except strength ----

    @Test fun aRideCountsForEasyLongEasyAndKeyButNeverForStrength() {
        val profile = NO_REST
        val today = LocalDate.of(2026, 11, 19)
        val plan = RacePlanner.build(RacePlanSettings(), emptyList(), today, profile)
        val seen = mutableSetOf<SessionKind>()
        for (w in plan.weeks) {
            val planned = RacePlanner.counted(w)
            // A ride on every planned day: each easy, long easy and key session is done, no strength session is.
            val done = RacePlanner.doneSessions(w, planned.map { bike(it.date) }, w.end)
            for (s in planned) {
                if (s.kind == SessionKind.STRENGTH) assertFalse(s in done, "a ride must not count for strength")
                else if (s.kind in setOf(SessionKind.EASY, SessionKind.LONG_EASY, SessionKind.KEY)) {
                    assertTrue(s in done, "a ride on the day should count for ${s.kind}")
                    seen += s.kind
                }
            }
            // Rides alone never complete strength, even on the strength day itself.
            val strength = planned.filter { it.kind == SessionKind.STRENGTH }
            assertTrue(RacePlanner.doneSessions(w, strength.map { bike(it.date) }, w.end).none { it.kind == SessionKind.STRENGTH })
        }
        assertEquals(setOf(SessionKind.EASY, SessionKind.LONG_EASY, SessionKind.KEY), seen)
    }

    @Test fun aRideCountsInTheGoodWeekAndWeekProgress() {
        val today = LocalDate.of(2026, 11, 19)
        val sun = LocalDate.of(2026, 11, 22)
        val p = Profile(restWeekdays = emptySet(), settings = UserSettings(racePlan = RacePlanSettings(sessionsPerWeek = 4, maxWeeklyMinutes = 300)))
        val plan = assertNotNull(Coach.racePlan(p, emptyList(), today))
        val w = assertNotNull(RacePlanner.thisWeek(plan, today))
        val easy = RacePlanner.counted(w).first { it.kind != SessionKind.STRENGTH }
        val ride = bike(minOf(easy.date, sun))
        assertEquals(0, assertNotNull(Coach.weekProgress(plan, emptyList(), sun)).done)
        assertEquals(1, assertNotNull(Coach.weekProgress(plan, listOf(ride), sun)).done)
        assertEquals(1, Coach.goodWeek(plan, listOf(ride), p, sun).done)
    }

    // ---- old data is untouched ----

    /** Expected values were produced by running the same history on main BEFORE BIKE existed. */
    @Test fun historyOfOldTypesGivesTheSameStreakXpAndTrophiesAsBefore() {
        val mon = LocalDate.of(2026, 9, 7)
        val recs = (0 until 8).flatMap { w ->
            val d = mon.plusWeeks(w.toLong())
            listOf(
                SessionRecord("g$w", d, SessionType.GYM, 60, 45, Feeling.GOOD, exercises = listOf(ExerciseLog("squat", listOf(LoggedSet(80.0, 5, 5, 2), LoggedSet(80.0, 5, 5, 2))))),
                SessionRecord("t$w", d.plusDays(1), SessionType.TREADMILL, 30, 30, Feeling.GOOD, treadmill = TreadmillLog(TreadmillStyle.STEADY, 1800, 1800)),
                SessionRecord("h$w", d.plusDays(2), SessionType.HIKE, 60, 60, Feeling.OKAY),
                SessionRecord("c$w", d.plusDays(3), SessionType.CORE, 15, 15, Feeling.OKAY),
                SessionRecord("x$w", d.plusDays(4), SessionType.HYROX, 60, 50, Feeling.GOOD),
            )
        }
        val s = Rewards.summary(recs, LocalDate.of(2026, 11, 1))
        assertEquals(3879, s.xp)
        assertEquals(8, s.activeWeekStreak)
        assertEquals(8, s.longestStreak)
        assertEquals(listOf("first_session", "first_gym", "first_treadmill", "sessions_5", "sessions_10", "sessions_25", "streak_4"), s.badges.filter { it.unlocked }.map { it.id })
        assertEquals(0.4, s.ring.progress)
        assertEquals(40, recs.size)
        assertEquals(40, s.totalSessions)
    }

    @Test fun aRideEarnsLikeAHikeAndIntensityNeverChangesXp() {
        val d = LocalDate.of(2026, 11, 2)
        val hike = SessionRecord("h", d, SessionType.HIKE, 60, 60, Feeling.GOOD)
        val easy = bike(d, 60)
        val hard = bike(d, 60, RideLog(BikeCategory.VO2MAX))
        assertEquals(Rewards.sessionXp(hike, emptyList()).total, Rewards.sessionXp(easy, emptyList()).total)
        assertEquals(Rewards.sessionXp(easy, emptyList()).total, Rewards.sessionXp(hard, emptyList()).total)
    }

    @Test fun oldJsonWithoutRideOrFtpStillDecodes() {
        val r = json.decodeFromString<SessionRecord>(
            """{"id":"a","date":"2026-10-05","type":"HIKE","minutesAvailable":60,"minutesActual":60,"feeling":"GOOD"}""",
        )
        assertNull(r.ride)
        assertNull(json.decodeFromString<UserSettings>("""{"gymTarget":2}""").ftpWatts)
    }

    @Test fun aRideRoundTripsThroughJson() {
        val r = bike(LocalDate.of(2026, 10, 5), 50, RideLog(BikeCategory.SWEET_SPOT, 190, 205, 62, tssEstimated = true))
        assertEquals(r, json.decodeFromString<SessionRecord>(json.encodeToString(SessionRecord.serializer(), r)))
    }

    // ---- settings, stats, classification ----

    @Test fun ftpIsClampedOrLeftNull() {
        assertNull(UserSettings().sanitized().ftpWatts)
        assertEquals(80, UserSettings(ftpWatts = 10).sanitized().ftpWatts)
        assertEquals(600, UserSettings(ftpWatts = 5000).sanitized().ftpWatts)
        assertEquals(250, UserSettings(ftpWatts = 250).sanitized().ftpWatts)
    }

    @Test fun aHardCategoryRideIsHardTimeAndAnEasyOrUnlabelledOneIsEasy() {
        val d = LocalDate.of(2026, 11, 2)
        assertEquals(TimeSplit(0, 40, 0), IntensityBalance.classify(bike(d, 40, RideLog(BikeCategory.THRESHOLD))))
        assertEquals(TimeSplit(0, 40, 0), IntensityBalance.classify(bike(d, 40, RideLog(BikeCategory.SWEET_SPOT))))
        assertEquals(TimeSplit(0, 40, 0), IntensityBalance.classify(bike(d, 40, RideLog(BikeCategory.VO2MAX))))
        assertEquals(TimeSplit(40, 0, 0), IntensityBalance.classify(bike(d, 40, RideLog(BikeCategory.ENDURANCE))))
        assertEquals(TimeSplit(40, 0, 0), IntensityBalance.classify(bike(d, 40, RideLog(BikeCategory.RECOVERY))))
        assertEquals(TimeSplit(40, 0, 0), IntensityBalance.classify(bike(d, 40)))
    }

    @Test fun aRideIsNotRunningAndCountsAsOtherInTheWeeklyStats() {
        val d = LocalDate.of(2026, 11, 2)
        assertEquals(0, RunStageLogic.runSeconds(bike(d)))
        assertEquals(1, Stats.week(listOf(bike(d)), d).other)
        assertTrue(Export.summary(listOf(bike(d)), d, d).contains("other 1"))
    }
}
