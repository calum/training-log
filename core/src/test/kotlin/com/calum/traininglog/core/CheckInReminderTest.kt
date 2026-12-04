package com.calum.traininglog.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CheckInReminderTest {
    private val sat = LocalDate.of(2026, 12, 5) // Saturday of plan week 2
    private val s = UserSettings()
    private val profile = Profile()
    private val records = listOf(SessionRecord("r1", LocalDate.of(2026, 11, 30), SessionType.TREADMILL, 30, 30, Feeling.GOOD))
    private fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(h, m)

    @Test fun defaults() {
        assertTrue(s.checkInReminderEnabled)
        assertEquals(9, s.checkInReminderHour)
        assertEquals(0, s.checkInReminderMinute)
    }

    @Test fun oldJsonDecodesWithDefaultsAndClamps() {
        val old = kotlinx.serialization.json.Json.decodeFromString<UserSettings>("""{"gymTarget":2,"reminderEnabled":true}""")
        assertTrue(old.checkInReminderEnabled)
        assertEquals(9, old.checkInReminderHour)
        assertEquals(0, old.checkInReminderMinute)
        val wild = UserSettings(checkInReminderHour = 99, checkInReminderMinute = -5).sanitized()
        assertEquals(23, wild.checkInReminderHour)
        assertEquals(0, wild.checkInReminderMinute)
    }

    @Test fun nextFireFromEveryWeekdayIsASaturdayAt0900() {
        val monday = LocalDate.of(2026, 11, 30)
        for (i in 0..6) {
            val d = monday.plusDays(i.toLong())
            val f = CheckInReminder.nextFire(at(d, 12), s)
            assertEquals(DayOfWeek.SATURDAY, f.dayOfWeek)
            assertEquals(9, f.hour)
            assertEquals(0, f.minute)
            // Saturday noon and Sunday are past this week's 09:00, so the following Saturday; Mon to Fri: this coming one.
            assertEquals(if (d >= sat) sat.plusDays(7) else sat, f.toLocalDate(), "from $d")
        }
    }

    @Test fun nextFireAroundNineOnSaturday() {
        assertEquals(at(sat, 9), CheckInReminder.nextFire(at(sat, 8, 59), s))
        assertEquals(at(sat.plusDays(7), 9), CheckInReminder.nextFire(at(sat, 9), s), "exactly 09:00 is not after now")
        assertEquals(at(sat.plusDays(7), 9), CheckInReminder.nextFire(at(sat, 9, 1), s))
        assertEquals(at(sat, 9), CheckInReminder.nextFire(at(sat.minusDays(6), 0), s))
    }

    @Test fun nextFireUsesTheConfiguredTime() {
        val c = s.copy(checkInReminderHour = 18, checkInReminderMinute = 30)
        assertEquals(at(sat, 18, 30), CheckInReminder.nextFire(at(sat, 10), c))
    }

    @Test fun nudgesWhenDueOnTime() {
        assertTrue(CheckInReminder.shouldNudge(profile, records, at(sat, 9)))
        assertTrue(CheckInReminder.shouldNudge(profile, records, at(sat, 9, 5)))
        assertTrue(CheckInReminder.shouldNudge(profile, records, at(sat, 11)), "exactly 2 hours late is still fine")
        assertNotNull(CheckInReminder.nudgeText(profile, records, at(sat, 9)))
    }

    @Test fun notWhenOff() {
        val off = profile.copy(settings = s.copy(checkInReminderEnabled = false))
        assertFalse(CheckInReminder.shouldNudge(off, records, at(sat, 9)))
        assertNull(CheckInReminder.nudgeText(off, records, at(sat, 9)))
    }

    @Test fun notMoreThanTwoHoursLate() {
        assertFalse(CheckInReminder.shouldNudge(profile, records, at(sat, 11, 1)))
        assertFalse(CheckInReminder.shouldNudge(profile, records, at(sat, 20)))
    }

    @Test fun notOnOtherDays() {
        assertFalse(CheckInReminder.shouldNudge(profile, records, at(sat.plusDays(1), 9)))
        assertFalse(CheckInReminder.shouldNudge(profile, records, at(sat.minusDays(1), 9)))
    }

    @Test fun notWhenACheckInWasAlreadySaved() {
        val done = WeeklyCheckIn.save(profile, WeeklyCheckIn.Answers(), emptyList(), sat)
        assertFalse(CheckInReminder.shouldNudge(done, records, at(sat, 9, 30)))
        // Next Saturday it is due again.
        assertTrue(CheckInReminder.shouldNudge(done, records, at(sat.plusDays(7), 9)))
    }

    @Test fun notWhenThePlanIsOffOrMaintenanceOrNothingLogged() {
        val off = profile.copy(settings = s.copy(racePlan = s.racePlan.copy(enabled = false)))
        assertFalse(CheckInReminder.shouldNudge(off, records, at(sat, 9)))
        assertFalse(CheckInReminder.shouldNudge(profile, records, at(LocalDate.of(2027, 3, 6), 9)), "maintenance")
        assertFalse(CheckInReminder.shouldNudge(profile, emptyList(), at(sat, 9)))
    }

    @Test fun phrasesNameNoActivityAndNoGuilt() {
        val banned = listOf(
            "walk", "treadmill", "run", "row", "ski", "bike", "ride", "cycl", "strength", "gym", "lift", "session", "workout",
            "train", "exercise", "movement", "stroll", "missed", "streak", "behind", "didn't", "haven't", "should", "must", "don't forget",
        )
        for (p in CheckInReminder.phrases) {
            val lower = p.lowercase()
            banned.forEach { assertFalse(it in lower, "'$p' contains '$it'") }
            assertTrue("!" !in p)
        }
        assertTrue(Reminder.planPhrases.none { it in CheckInReminder.phrases })
        assertEquals("Your weekly check-in is ready. A few taps, whenever suits.", CheckInReminder.phrases.first())
    }
}
