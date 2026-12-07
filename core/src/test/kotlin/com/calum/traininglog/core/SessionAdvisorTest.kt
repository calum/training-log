package com.calum.traininglog.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionAdvisorTest {
    private val settings = UserSettings() // travel 10 each way, so the gym needs 50
    private val minutesList = listOf(1, 5, 10, 15, 19, 20, 25, 29, 30, 45, 49, 50, 60, 90)
    private val knees = listOf(0, 4, 5, 7, 9)

    private fun slot(kind: SessionKind, rpe: IntRange = 5..6, minutes: Int = 60) = PlannedSession(
        date = LocalDate.of(2026, 12, 5), kind = kind, title = kind.name, minutes = minutes,
        intensity = if (kind == SessionKind.KEY) Intensity.HARD else if (kind == SessionKind.STRENGTH) Intensity.STRENGTH else Intensity.EASY,
        hardMinutes = 0, rpeTarget = rpe, modalityOptions = listOf(Modality.BIKE), detail = emptyList(), why = "",
        launch = LaunchHint(SessionType.BIKE, minutes = minutes),
    )

    private val slots: List<PlannedSession?> = listOf(
        null, slot(SessionKind.STRENGTH), slot(SessionKind.KEY, 6..7), slot(SessionKind.KEY, 7..8),
        slot(SessionKind.KEY, 8..9), slot(SessionKind.LONG_EASY), slot(SessionKind.EASY),
    )

    private fun advise(s: PlannedSession?, m: Int, f: Feeling, k: Int, ftp: Int? = 250) = SessionAdvisor.advise(s, m, f, k, settings, ftp)

    @Test fun simAndRestReturnNull() {
        for (kind in listOf(SessionKind.SIM, SessionKind.REST)) for (m in minutesList) for (f in Feeling.values()) for (k in knees)
            assertNull(advise(slot(kind), m, f, k))
    }

    @Test fun tableOfRules() {
        for (s in slots) for (m in minutesList) for (f in Feeling.values()) for (k in knees) {
            val ctx = "slot=${s?.kind}/${s?.rpeTarget} m=$m $f knee=$k"
            val a = assertNotNull(advise(s, m, f, k), ctx)
            assertTrue(a.reasons.isNotEmpty(), ctx)
            assertTrue(a.reasons.all { it.text.isNotBlank() }, ctx)
            assertTrue(a.primary.minutes in 0..m, "primary over time: $ctx")
            a.alternative?.let {
                assertTrue(it.minutes in 1..m, "alt over time: $ctx")
                if (a.primary.kind != AdviceKind.REST) assertTrue(it.minutes <= a.primary.minutes, "alt longer: $ctx")
            }
            a.primary.bike?.let { assertEquals(a.primary.minutes, it.minutes, ctx) }
            a.alternative?.bike?.let { assertEquals(a.alternative!!.minutes, it.minutes, ctx) }

            if (f == Feeling.ILL) {
                assertEquals(AdviceKind.REST, a.primary.kind, ctx); assertNull(a.alternative, ctx)
                continue
            }
            for (x in listOfNotNull(a.primary, a.alternative)) {
                if (f == Feeling.ROUGH || k >= 7) assertTrue(x.category?.isHard != true, "hard on easy day: $ctx")
                if (x.category?.isHard == true) assertTrue(x.minutes >= 23, "hard work without the time: $ctx")
            }
            if (m < SessionAdvisor.SHORT_DAY_LINE) assertTrue(a.primary.kind in setOf(AdviceKind.HIP_ROUTINE, AdviceKind.EASY_SPIN), "short day: $ctx")
            if (s?.kind == SessionKind.STRENGTH && f != Feeling.ROUGH) {
                val gymFits = m >= 2 * settings.travelMinEachWay + 30 && k < 7
                if (gymFits) {
                    assertEquals(AdviceKind.STRENGTH_GYM, a.primary.kind, ctx)
                    assertEquals(m - 20, a.primary.minutes, ctx)
                    if (k < 7) assertEquals(AdviceKind.STRENGTH_HOME, a.alternative?.kind, ctx)
                } else assertTrue(a.primary.kind != AdviceKind.STRENGTH_GYM, ctx)
                if (k >= 7) assertEquals(AdviceKind.HIP_ROUTINE, a.primary.kind, ctx)
                if (k in 5..6) assertTrue(listOfNotNull(a.primary, a.alternative).filter { it.kind == AdviceKind.STRENGTH_HOME }.none { it.description.contains("squat") }, ctx)
                if (k < 5 && m in 30..49) assertTrue(a.primary.description.contains("squat"), ctx)
            }
            if (m >= 20 && s?.kind != SessionKind.STRENGTH && a.primary.category?.isHard == true) {
                // a hard primary keeps a shorter alternative that is also never cut down
                assertNotNull(a.alternative, ctx)
            }
        }
    }

    @Test fun slotCategoryMapping() {
        assertEquals(BikeCategory.SWEET_SPOT, advise(slot(SessionKind.KEY, 6..7), 60, Feeling.GOOD, 0)!!.primary.category)
        assertEquals(BikeCategory.THRESHOLD, advise(slot(SessionKind.KEY, 7..8), 60, Feeling.OKAY, 0)!!.primary.category)
        assertEquals(BikeCategory.VO2MAX, advise(slot(SessionKind.KEY, 8..9), 60, Feeling.GOOD, 0)!!.primary.category)
        assertEquals(BikeCategory.ENDURANCE, advise(slot(SessionKind.EASY), 60, Feeling.GOOD, 0)!!.primary.category)
        assertEquals(BikeCategory.ENDURANCE, advise(slot(SessionKind.LONG_EASY), 90, Feeling.OKAY, 0)!!.primary.category)
        assertEquals(BikeCategory.RECOVERY, advise(slot(SessionKind.EASY), 60, Feeling.ROUGH, 0)!!.primary.category)
        assertEquals(BikeCategory.RECOVERY, advise(slot(SessionKind.KEY, 8..9), 60, Feeling.ROUGH, 0)!!.primary.category)
    }

    @Test fun shortTimeStepsDownInsteadOfCuttingHardWork() {
        val a = advise(slot(SessionKind.KEY, 8..9), 25, Feeling.GOOD, 0)!!
        assertTrue(a.primary.category!! != BikeCategory.VO2MAX)
        assertEquals(25, a.primary.minutes)
        assertTrue(a.reasons.any { it.text.contains("steps down") })
    }

    @Test fun shorterAlternativeIsAboutSixtyFivePercent() {
        val a = advise(slot(SessionKind.EASY), 60, Feeling.GOOD, 0)!!
        assertEquals(60, a.primary.minutes) // never padded or capped by the slot's own length
        assertEquals(39, a.alternative!!.minutes)
        assertEquals(45, advise(slot(SessionKind.EASY, minutes = 30), 45, Feeling.OKAY, 0)!!.primary.minutes)
    }

    @Test fun strengthGymVersusHome() {
        val gym = advise(slot(SessionKind.STRENGTH), 60, Feeling.GOOD, 0)!!
        assertEquals(AdviceKind.STRENGTH_GYM, gym.primary.kind)
        assertEquals(AdviceKind.STRENGTH_HOME, gym.alternative!!.kind)
        assertEquals(AdviceKind.STRENGTH_GYM, advise(slot(SessionKind.STRENGTH), 50, Feeling.OKAY, 0)!!.primary.kind)
        val home = advise(slot(SessionKind.STRENGTH), 49, Feeling.OKAY, 0)!!
        assertEquals(AdviceKind.STRENGTH_HOME, home.primary.kind)
        assertEquals(30, home.primary.minutes)
        assertEquals(AdviceKind.STRENGTH_HOME, advise(slot(SessionKind.STRENGTH), 25, Feeling.OKAY, 0)!!.primary.kind)
        assertEquals(AdviceKind.HIP_ROUTINE, advise(slot(SessionKind.STRENGTH), 15, Feeling.OKAY, 0)!!.primary.kind)
        // travel is read from settings
        val far = settings.copy(travelMinEachWay = 20)
        assertEquals(AdviceKind.STRENGTH_HOME, SessionAdvisor.advise(slot(SessionKind.STRENGTH), 60, Feeling.GOOD, 0, far, null)!!.primary.kind)
    }

    @Test fun roughStrengthDayFallsBackToEasyBike() {
        val a = advise(slot(SessionKind.STRENGTH), 45, Feeling.ROUGH, 0)!!
        assertEquals(BikeCategory.RECOVERY, a.primary.category)
    }

    @Test fun evidenceTagsAppear() {
        val tags = advise(slot(SessionKind.STRENGTH), 60, Feeling.GOOD, 0)!!.reasons.map { it.tag }.toSet()
        assertTrue(EvidenceTag.EVIDENCE in tags && EvidenceTag.DESIGN in tags)
        assertTrue(EvidenceTag.PARTLY in advise(slot(SessionKind.STRENGTH), 30, Feeling.GOOD, 0)!!.reasons.map { it.tag })
    }

    @Test fun coachDelegates() {
        val s = slot(SessionKind.EASY)
        assertEquals(advise(s, 40, Feeling.OKAY, 0), Coach.advise(s, 40, Feeling.OKAY, 0, settings, 250))
        assertNull(Coach.advise(slot(SessionKind.SIM), 40, Feeling.OKAY, 0, settings, 250))
    }

    @Test fun longDaysGiveFullEasyRidesButHardSessionsStayShort() {
        val long = listOf(120, 150, 180)
        for (m in long) {
            // Easy riding fills the time given, up to three hours.
            for (kind in listOf(SessionKind.LONG_EASY, SessionKind.EASY)) {
                val a = assertNotNull(advise(slot(kind), m, Feeling.OKAY, 0))
                assertEquals(BikeCategory.ENDURANCE, a.primary.category, "$kind $m")
                assertEquals(m, a.primary.minutes, "$kind $m")
            }
            // A hard session is never stretched: warm-up, a few blocks and a cool-down, about 90 minutes at most.
            for (s in listOf(null, slot(SessionKind.KEY, 6..7), slot(SessionKind.KEY, 7..8), slot(SessionKind.KEY, 8..9))) {
                val a = assertNotNull(advise(s, m, Feeling.GOOD, 0), "${s?.rpeTarget} $m")
                assertTrue(a.primary.category!!.isHard, "stays hard: ${s?.rpeTarget} $m")
                assertEquals(BikePrescriber.longest(a.primary.category!!), a.primary.minutes, "capped at the type's longest: ${s?.rpeTarget} $m")
                val segs = a.primary.bike!!.segments
                assertTrue(segs.last().minutes <= 19, "no endless cool-down: ${s?.rpeTarget} $m (${segs.last().minutes})")
                assertTrue(a.reasons.any { it.text.contains("is kept to about ${a.primary.minutes} minutes") }, "says why: ${s?.rpeTarget} $m")
                assertTrue(a.alternative!!.minutes <= a.primary.minutes, "alternative not longer: ${s?.rpeTarget} $m")
            }
            // Rough or sore knee: easy only, and still not capped at an hour and a half.
            assertEquals(m, assertNotNull(advise(null, m, Feeling.ROUGH, 0)).primary.minutes)
        }
    }
}
