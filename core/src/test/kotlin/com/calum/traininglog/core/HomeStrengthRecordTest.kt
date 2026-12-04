package com.calum.traininglog.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A home strength log is a GYM record with no exercises (T6): matched, counted and exported without disturbing the lifts. */
class HomeStrengthRecordTest {
    private val today = LocalDate.of(2026, 11, 23)
    private fun home(date: LocalDate, id: String = "home-$date") = SessionRecord(
        id, date, SessionType.GYM, 30, 30, Feeling.ROUGH, kneePain = 6, dayLabel = HOME_STRENGTH_LABEL, note = "SECRETNOTE",
    )
    private fun lift(date: LocalDate, kg: Double = 100.0) = SessionRecord(
        "lift-$date", date, SessionType.GYM, 60, 50, Feeling.GOOD, dayLabel = "Squat + RDL",
        exercises = listOf(ExerciseLog("squat", List(3) { LoggedSet(kg, 5, 5, 2) })),
    )

    @Test fun aHomeStrengthRecordMatchesAPlannedStrengthSession() {
        val profile = Profile()
        val plan = assertNotNull(Coach.racePlan(profile, emptyList(), today))
        val week = assertNotNull(RacePlanner.thisWeek(plan, today))
        val strength = RacePlanner.counted(week).first { it.kind == SessionKind.STRENGTH }
        val rec = home(strength.date)
        assertTrue(strength in RacePlanner.doneSessions(week, listOf(rec), strength.date))
        assertTrue(strength !in RacePlanner.doneSessions(week, emptyList(), strength.date))
    }

    @Test fun itDoesNotChangeLiftProgressionOrTheGymClocks() {
        val lifts = listOf(lift(today.minusDays(10)), lift(today.minusDays(7), 102.5))
        val withHome = lifts + home(today.minusDays(2)) + home(today.minusDays(1))
        assertEquals(GymBuilder.history("squat", lifts), GymBuilder.history("squat", withHome))
        val a = GymBuilder.build(60, lifts, today)
        val b = GymBuilder.build(60, withHome, today)
        assertEquals(a.exercises.map { it.exercise.id to it.prescription }, b.exercises.map { it.exercise.id to it.prescription })
        assertEquals(GymBuilder.nextDayLabel(lifts), GymBuilder.nextDayLabel(withHome))
        assertEquals(Rebaseline.status(lifts, today), Rebaseline.status(withHome, today))
        // A home session after a long break does not end the break or start the easing-in count.
        val old = listOf(lift(today.minusDays(60)))
        assertEquals(Rebaseline.status(old, today), Rebaseline.status(old + home(today.minusDays(1)), today))
        assertTrue(home(today).isHomeStrength)
        assertFalse(lift(today).isHomeStrength)
    }

    @Test fun itStillCountsAsAStrengthSessionInTheWeek() {
        assertEquals(1, Stats.week(listOf(home(today)), today).gym)
    }

    @Test fun exportHasNoGymRowForItAndLeaksNothingPrivate() {
        val files = PublicExport.files(listOf(home(today), lift(today.minusDays(3))))
        val gym = files.entries.single { it.key.startsWith("data/gym/") }.value
        assertEquals(listOf(PublicExport.GYM_HEADER, "2026-11-20,squat,1,100,5,5,2"), gym.trim().lines().take(2))
        assertTrue(gym.lines().none { it.startsWith("2026-11-23") }, "no exercise lines for the home session")
        assertTrue("\"sessions_per_week\"" in files.getValue(PublicExport.SUMMARY_PATH))
        for ((path, content) in files) {
            val all = (path + content).lowercase()
            for (bad in listOf("secret", "home strength", "rough", "knee", "note")) assertFalse(bad in all, "'$bad' leaked into $path")
        }
    }

    @Test fun aHomeOnlyExportHasNoGymFileAndStillCountsTheSessionInTheSummary() {
        val files = PublicExport.files(listOf(home(today)))
        assertTrue(files.keys.none { it.startsWith("data/gym/") })
        // The session is still a session of the week in the summary (no exercise lines, no lift weights).
        assertTrue("2026-W48" in files.getValue(PublicExport.SUMMARY_PATH))
    }

    @Test fun anImportOfTheExportDoesNotTripOnIt() {
        val files = PublicExport.files(listOf(home(today), lift(today.minusDays(3))))
        val imported = PublicImport.records(files)
        assertEquals(1, imported.count { it.type == SessionType.GYM && it.exercises.isNotEmpty() })
    }
}
