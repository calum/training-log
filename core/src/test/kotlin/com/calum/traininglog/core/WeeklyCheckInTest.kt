package com.calum.traininglog.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The weekly check-in rules (docs/bike-coach-spec.md D10, D11). The default race plan: week 1 is Monday 23 Nov 2026,
 * so Saturday 5 Dec is the end of week 2 (BASE) and next week (Monday 7 Dec, week 3, BASE) has a hard session.
 */
class WeeklyCheckInTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val sat = LocalDate.of(2026, 12, 5)
    private val nextMon = LocalDate.of(2026, 12, 7)
    private val profile = Profile()
    private var n = 0

    private fun log(s: PlannedSession) =
        if (s.kind == SessionKind.STRENGTH) SessionRecord("g${n++}", s.date, SessionType.GYM, s.minutes, s.minutes, Feeling.GOOD) else walk(s.date, s.minutes)

    private fun walk(date: LocalDate, min: Int) =
        SessionRecord("w${n++}", date, SessionType.TREADMILL, min, min, Feeling.GOOD, treadmill = TreadmillLog(TreadmillStyle.STEADY, min * 60, min * 60, distanceM = min * 85))

    /** Records covering [share] of week 2's planned sessions up to Saturday. */
    private fun records(share: Double): List<SessionRecord> {
        val w = RacePlanner.build(profile.settings.racePlan, emptyList(), sat, profile).weeks[1]
        val due = RacePlanner.counted(w).filter { it.date <= sat }
        val take = Math.round(due.size * share).toInt()
        return listOf(walk(LocalDate.of(2026, 11, 20), 30)) + due.take(take).map { log(it) }
    }

    private fun summary(records: List<SessionRecord> = records(1.0), p: Profile = profile, today: LocalDate = sat) =
        Coach.checkInSummary(Coach.racePlan(p, records, today), records, p, today)

    private fun kinds(cs: List<WeeklyCheckIn.Change>) = cs.map { it.type }

    // ---------------------------------------------------------------------------------------- summary

    @Test fun theSummaryComparesPlannedWithDoneAndNamesNextWeek() {
        val s = summary()
        assertEquals(LocalDate.of(2026, 11, 30), s.weekStart)
        assertEquals(nextMon, s.nextWeekStart)
        assertEquals(RacePhase.BASE, s.nextWeekPhase)
        assertTrue(s.nextWeekHasHard)
        assertTrue(s.plannedMinutes > 0 && s.doneMinutes >= s.plannedMinutes - 5)
        assertEquals(s.plannedSessions, s.doneSessions)
        val low = summary(records(0.0))
        assertEquals(0, low.doneSessions)
        assertTrue(low.fractionDone!! < RacePlanner.REPEAT_BELOW)
    }

    @Test fun theSummaryListsRidesKneeScoresAndUnwellDays() {
        val ride = SessionRecord("b1", LocalDate.of(2026, 12, 2), SessionType.BIKE, 60, 55, Feeling.OKAY, kneePain = 2, ride = RideLog(BikeCategory.SWEET_SPOT))
        val ill = SessionRecord("i1", sat, SessionType.HIKE, 30, 20, Feeling.ILL, kneePain = 1)
        val s = summary(records(1.0) + ride + ill)
        assertEquals(listOf(RideNoteOf(ride)), s.rides)
        assertEquals(listOf(2, 1), s.kneeScores)
        assertTrue(s.illRecently)
        assertEquals(1, s.unwellDays)
        assertEquals(BalanceStatus.entries.contains(s.balance), true)
    }

    private fun RideNoteOf(r: SessionRecord) = WeeklyCheckIn.RideNote(r.date, r.minutesActual, r.ride?.category)

    // ---------------------------------------------------------------------------------------- the rules, as a table

    private class Case(val name: String, val answers: WeeklyCheckIn.Answers, val expect: List<WeeklyCheckIn.ChangeKind>, val tweak: (WeeklyCheckIn.Summary) -> WeeklyCheckIn.Summary = { it })

    private val E = WeeklyCheckIn.ChangeKind.EASY_WEEK
    private val H = WeeklyCheckIn.ChangeKind.REPEAT_WEEK
    private fun a(f: Int? = null, s: Int? = null, so: Int? = null, st: Int? = null, k: Int? = null) = WeeklyCheckIn.Answers(f, s, so, st, k)

    private val cases = listOf(
        Case("nothing to say", WeeklyCheckIn.Answers(), emptyList()),
        Case("fine answers", a(2, 4, 2, 2, 1), emptyList()),
        Case("tired alone", a(f = 4), emptyList()),
        Case("sleep alone", a(s = 1), emptyList()),
        Case("sore and stressed", a(so = 4, st = 4), listOf(E)),
        Case("tired and short on sleep", a(f = 4, s = 2), listOf(E)),
        Case("exhausted alone", a(f = 5), listOf(E)),
        Case("three signs", a(f = 4, s = 2, so = 4), listOf(E, H)),
        Case("four signs", a(4, 1, 5, 5), listOf(E, H)),
        Case("knee 4", a(k = 4), emptyList()),
        Case("knee 5", a(k = 5), listOf(E, H)),
        Case("knee 9", a(k = 9), listOf(E, H)),
        Case("a quiet week", WeeklyCheckIn.Answers(), listOf(H)) { it.copy(doneMinutes = (it.plannedMinutes * 0.59).toInt()) },
        Case("exactly 60 percent", WeeklyCheckIn.Answers(), emptyList()) { it.copy(plannedMinutes = 100, doneMinutes = 60) },
        Case("nothing was due", WeeklyCheckIn.Answers(), emptyList()) { it.copy(plannedMinutes = 0, doneMinutes = 0) },
        Case("a week's knee score of 6", WeeklyCheckIn.Answers(), listOf(E, H)) { it.copy(kneeScores = listOf(1, 6)) },
        Case("ill recently", WeeklyCheckIn.Answers(), listOf(E)) { it.copy(illRecently = true) },
        Case("three unwell days", WeeklyCheckIn.Answers(), listOf(E)) { it.copy(unwellDays = 3) },
        Case("two unwell days", WeeklyCheckIn.Answers(), emptyList()) { it.copy(unwellDays = 2) },
        Case("a week that leaned hard", WeeklyCheckIn.Answers(), listOf(E)) { it.copy(balance = BalanceStatus.MOSTLY_HARD) },
        Case("a bit hard is fine", WeeklyCheckIn.Answers(), emptyList()) { it.copy(balance = BalanceStatus.A_BIT_HARD) },
        Case("no hard session next week", a(f = 5), emptyList()) { it.copy(nextWeekHasHard = false) },
        Case("taper week is left alone", a(4, 1, 5, 5, 9), emptyList()) { it.copy(nextWeekPhase = RacePhase.TAPER) },
        Case("race week is left alone", a(f = 5, k = 8), emptyList()) { it.copy(nextWeekPhase = RacePhase.RACE) },
        Case("maintenance has nothing hard", a(f = 5), emptyList()) { it.copy(maintenance = true, nextWeekPhase = RacePhase.MAINTAIN) },
        Case("plan off", a(f = 5, k = 9), emptyList()) { it.copy(planActive = false) },
    )

    @Test fun answerCombinationsGiveTheExpectedChanges() {
        val base = summary()
        for (c in cases) {
            val got = WeeklyCheckIn.propose(c.tweak(base), c.answers, profile, sat)
            assertEquals(c.expect, kinds(got), c.name)
            assertTrue(got.all { it.reasons.isNotEmpty() && it.title.isNotBlank() }, c.name)
        }
    }

    @Test fun theKneeProposalHasNoRunningAndAnAlreadyProposedFactIsNotRepeated() {
        val base = summary()
        val knee = WeeklyCheckIn.propose(base, a(k = 6), profile, sat)
        assertTrue(knee.first { it.type == E }.noRun)
        assertTrue(knee.first().reason.contains("6/10"))
        val done = WeeklyCheckIn.apply(profile, knee)
        assertEquals(emptyList(), WeeklyCheckIn.propose(base, a(k = 6), done, sat))
    }

    @Test fun everyThresholdIsADesignChoiceExceptTheEightyTwentyBalance() {
        val base = summary()
        val all = cases.flatMap { c -> WeeklyCheckIn.propose(c.tweak(base), c.answers, profile, sat) }
        assertTrue(all.isNotEmpty())
        for (ch in all) for (r in ch.reasons) {
            val balance = r.text.contains("leaned hard")
            assertEquals(if (balance) EvidenceTag.PARTLY else EvidenceTag.DESIGN, r.tag, r.text)
        }
    }

    @Test fun noGuiltWording() {
        val base = summary()
        val bad = listOf("miss", "fail", "behind", "should have", "lazy", "guilt", "slack", "excuse", "disappoint")
        val texts = cases.flatMap { c -> WeeklyCheckIn.propose(c.tweak(base), c.answers, profile, sat) }.flatMap { listOf(it.title) + it.reasons.map { r -> r.text } }
        for (t in texts) for (w in bad) assertFalse(w in t.lowercase(), "'$w' in: $t")
    }

    // ---------------------------------------------------------------------------------------- days, minutes, settings

    @Test fun fewerDaysLowerSessionsAndChangeTheRestDays() {
        val base = summary()
        val three = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.SATURDAY)
        val got = WeeklyCheckIn.propose(base, WeeklyCheckIn.Answers(availableDays = three), profile, sat)
        assertEquals(listOf(WeeklyCheckIn.ChangeKind.SESSIONS_PER_WEEK, WeeklyCheckIn.ChangeKind.REST_DAYS), kinds(got))
        val after = WeeklyCheckIn.apply(profile, got)
        assertEquals(3, after.settings.racePlan.sessionsPerWeek)
        assertEquals(DayOfWeek.entries.toSet() - three, after.restWeekdays)
        // One day is below the plan's lowest setting: 3.
        val one = WeeklyCheckIn.propose(base, WeeklyCheckIn.Answers(availableDays = setOf(DayOfWeek.SUNDAY)), profile, sat)
        assertEquals(3, WeeklyCheckIn.apply(profile, one).settings.racePlan.sessionsPerWeek)
        // The days it already has: nothing to change. An empty answer is "no answer".
        val same = DayOfWeek.entries.toSet() - profile.restWeekdays
        assertEquals(emptyList(), WeeklyCheckIn.propose(base, WeeklyCheckIn.Answers(availableDays = same), profile, sat))
        assertEquals(emptyList(), WeeklyCheckIn.propose(base, WeeklyCheckIn.Answers(availableDays = emptySet()), profile, sat))
    }

    @Test fun moreDaysFreeRestDaysButNeverRaiseTheSessions() {
        val got = WeeklyCheckIn.propose(summary(), WeeklyCheckIn.Answers(availableDays = DayOfWeek.entries.toSet()), profile, sat)
        assertEquals(listOf(WeeklyCheckIn.ChangeKind.REST_DAYS), kinds(got))
        assertEquals(emptySet(), WeeklyCheckIn.apply(profile, got).restWeekdays)
        assertEquals(profile.settings.racePlan.sessionsPerWeek, WeeklyCheckIn.apply(profile, got).settings.racePlan.sessionsPerWeek)
    }

    @Test fun lessTimeThanPlannedSetsTheCapSnappedToFifteen() {
        val base = summary()
        val planned = base.nextWeekPlannedMinutes!!
        val got = WeeklyCheckIn.propose(base, WeeklyCheckIn.Answers(weeklyMinutes = planned - 40), profile, sat)
        assertEquals(listOf(WeeklyCheckIn.ChangeKind.WEEKLY_CAP), kinds(got))
        val cap = WeeklyCheckIn.apply(profile, got).settings.racePlan.maxWeeklyMinutes!!
        assertEquals(0, cap % RacePlanSettings.CAP_STEP)
        assertTrue(cap in RacePlanSettings.CAP_RANGE && cap < planned)
        assertEquals(emptyList(), WeeklyCheckIn.propose(base, WeeklyCheckIn.Answers(weeklyMinutes = planned + 60), profile, sat))
        // Very little time clamps to the lowest cap.
        val tiny = WeeklyCheckIn.propose(base, WeeklyCheckIn.Answers(weeklyMinutes = 30), profile, sat)
        assertEquals(RacePlanSettings.CAP_RANGE.first, WeeklyCheckIn.apply(profile, tiny).settings.racePlan.maxWeeklyMinutes)
    }

    // ---------------------------------------------------------------------------------------- apply, undo, D10

    private fun everything(): List<WeeklyCheckIn.Change> {
        val base = summary()
        val all = WeeklyCheckIn.propose(base, a(4, 1, 5, 5, 7).copy(availableDays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY, DayOfWeek.SUNDAY), weeklyMinutes = 150), profile, sat)
        assertEquals(5, all.map { it.type }.toSet().size, "the table should reach all five kinds")
        return all
    }

    private val profiles = listOf(
        Profile(),
        Profile(settings = UserSettings(racePlan = RacePlanSettings(sessionsPerWeek = 4, maxWeeklyMinutes = 300)), restWeekdays = setOf(DayOfWeek.MONDAY)),
        Profile(restWeekdays = emptySet(), restDates = setOf(LocalDate.of(2026, 12, 9)), headlineKg = 90.0,
            planAdjustments = PlanAdjustments(skips = listOf(PlanSkip(LocalDate.of(2026, 12, 1), SessionKind.EASY, reason = SkipReason.NO_TIME)))),
    )

    @Test fun applyThenUndoRestoresTheProfileExactly() {
        for (p in profiles) {
            val changes = WeeklyCheckIn.propose(summary(p = p), a(4, 1, 5, 5, 7).copy(availableDays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY, DayOfWeek.SUNDAY), weeklyMinutes = 150), p, sat)
            assertTrue(changes.isNotEmpty())
            val applied = WeeklyCheckIn.apply(p, changes)
            assertNotEquals(p, applied)
            assertEquals(p, WeeklyCheckIn.undo(applied, changes))
            // Through save and undoSaved: the same, apart from the stored record (kept, marked undone, answers still there).
            val saved = WeeklyCheckIn.save(p, a(f = 4), changes, sat)
            assertEquals(1, saved.checkIns.size)
            assertEquals(changes, saved.checkIns.single().changes)
            val back = WeeklyCheckIn.undoSaved(saved, saved.checkIns.single().id)
            assertEquals(p, back.copy(checkIns = emptyList()))
            assertTrue(back.checkIns.single().undone)
            assertEquals(4, back.checkIns.single().answers.fatigue)
            assertEquals(back, WeeklyCheckIn.undoSaved(back, back.checkIns.single().id), "a second undo is a no-op")
        }
    }

    @Test fun keepAsPlannedSavesTheAnswersAndChangesNothing() {
        val saved = WeeklyCheckIn.save(profile, a(f = 2).copy(note = "all good"), emptyList(), sat)
        assertEquals(profile, saved.copy(checkIns = emptyList()))
        assertEquals("all good", saved.checkIns.single().answers.note)
        assertEquals(nextMon, saved.checkIns.single().weekStart)
        assertEquals(sat, saved.checkIns.single().date)
    }

    @Test fun aChangeThatAlreadyHoldsIsNotRecordedSoUndoCannotRemoveSomethingOlder() {
        val c = WeeklyCheckIn.Change.repeatWeek(nextMon, listOf(Reason(EvidenceTag.DESIGN, "x")))
        val had = WeeklyCheckIn.apply(profile, listOf(c))
        val saved = WeeklyCheckIn.save(had, WeeklyCheckIn.Answers(), listOf(c), sat)
        assertEquals(emptyList(), saved.checkIns.single().changes)
        assertEquals(had, WeeklyCheckIn.undoSaved(saved, saved.checkIns.single().id).copy(checkIns = emptyList()))
    }

    @Test fun nothingOutsideD10Changes() {
        for (p in profiles) {
            val after = WeeklyCheckIn.apply(p, everything())
            // Whole profile, minus the allowed fields, is identical.
            val masked = after.copy(
                restWeekdays = p.restWeekdays,
                settings = after.settings.copy(racePlan = p.settings.racePlan),
                planAdjustments = p.planAdjustments,
            )
            assertEquals(p, masked)
            val r = after.settings.racePlan
            assertEquals(p.settings.racePlan, r.copy(sessionsPerWeek = p.settings.racePlan.sessionsPerWeek, maxWeeklyMinutes = p.settings.racePlan.maxWeeklyMinutes))
            assertEquals(p.settings.racePlan.raceDate, r.raceDate)
            assertEquals(p.settings.racePlan.enabled, r.enabled)
            val adj = after.planAdjustments
            assertEquals(p.planAdjustments.moves, adj.moves)
            assertEquals(p.planAdjustments.skips, adj.skips)
            assertEquals(p.planAdjustments.replanDismissedUntil, adj.replanDismissedUntil)
            assertEquals(p.restDates, after.restDates)
            assertEquals(p.workoutOverrides, after.workoutOverrides)
            assertEquals(p.blocks, after.blocks)
        }
    }

    @Test fun applyIsSanitisedAndUnknownKindsAreIgnored() {
        val wild = WeeklyCheckIn.apply(
            profile,
            listOf(
                WeeklyCheckIn.Change(WeeklyCheckIn.ChangeKind.SESSIONS_PER_WEEK.name, "x", toInt = 99),
                WeeklyCheckIn.Change(WeeklyCheckIn.ChangeKind.WEEKLY_CAP.name, "x", toInt = 7),
                WeeklyCheckIn.Change("MOVE_THE_RACE", "x", toInt = 1, week = LocalDate.of(2027, 1, 1)),
            ),
        )
        assertEquals(6, wild.settings.racePlan.sessionsPerWeek)
        assertEquals(120, wild.settings.racePlan.maxWeeklyMinutes)
        assertEquals(profile.settings.racePlan.raceDate, wild.settings.racePlan.raceDate)
        assertEquals(wild, WeeklyCheckIn.undo(WeeklyCheckIn.apply(wild, listOf(WeeklyCheckIn.Change("FUTURE", "x"))), listOf(WeeklyCheckIn.Change("FUTURE", "x"))))
    }

    // ---------------------------------------------------------------------------------------- the planner honours the facts

    @Test fun repeatWeekStopsNextWeekGrowing() {
        val recs = records(1.0)
        val c = WeeklyCheckIn.Change.repeatWeek(nextMon, emptyList())
        val held = WeeklyCheckIn.apply(profile, listOf(c))
        val plain = Coach.plan(profile, recs, sat).weeks
        val plan = Coach.plan(held, recs, sat).weeks
        assertTrue(plan[2].plannedMinutes < plain[2].plannedMinutes, "${plan[2].plannedMinutes} vs ${plain[2].plannedMinutes}")
        assertTrue(plan[2].plannedMinutes <= plan[1].plannedMinutes + 10)
        assertTrue(plan[2].adjustment!!.contains("weekly check-in"))
        assertEquals(plain[1].plannedMinutes, plan[1].plannedMinutes)
        assertEquals(plain[0].plannedMinutes, plan[0].plannedMinutes)
    }

    @Test fun easyWeekSwapsTheHardSessionForAnEasyOneOfTheSameLength() {
        val recs = records(1.0)
        val plain = Coach.plan(profile, recs, sat)
        val key = plain.weeks[2].sessions.first { it.kind == SessionKind.KEY }
        val easy = WeeklyCheckIn.apply(profile, listOf(WeeklyCheckIn.Change.easyWeek(nextMon, true, emptyList())))
        val plan = Coach.plan(easy, recs, sat)
        val w = plan.weeks[2]
        assertTrue(w.sessions.none { it.kind == SessionKind.KEY || it.kind == SessionKind.SIM })
        val swapped = w.sessions.first { it.date == key.date }
        assertEquals(SessionKind.EASY, swapped.kind)
        assertEquals(key.minutes, swapped.minutes)
        assertEquals(0, swapped.hardMinutes)
        assertTrue(w.sessions.none { it.includesRunning })
        assertEquals(plain.weeks[2].plannedMinutes, w.plannedMinutes)
        assertTrue(w.adjustment!!.contains("weekly check-in"))
        // Other weeks, the race date and the taper are untouched.
        assertEquals(plain.race, plan.race)
        for (i in plain.weeks.indices) if (i != 2) assertEquals(plain.weeks[i].sessions.map { it.kind to it.minutes }, plan.weeks[i].sessions.map { it.kind to it.minutes }, "week ${i + 1}")
    }

    @Test fun theFactsDoNothingInTheTaperOrRaceWeek() {
        val taper = RacePlanner.planStart(profile.settings.racePlan.raceDate).plusWeeks(12)
        val race = taper.plusWeeks(1)
        val facts = WeeklyCheckIn.apply(
            profile,
            listOf(taper, race).flatMap { listOf(WeeklyCheckIn.Change.easyWeek(it, true, emptyList()), WeeklyCheckIn.Change.repeatWeek(it, emptyList())) },
        )
        val recs = records(1.0)
        val a0 = Coach.plan(profile, recs, sat)
        val a1 = Coach.plan(facts, recs, sat)
        for (i in 11..13) assertEquals(a0.weeks[i].sessions, a1.weeks[i].sessions, "week ${i + 1}")
    }

    // ---------------------------------------------------------------------------------------- D11: due

    @Test fun dueOnSaturdayAndSundayOnly() {
        val recs = records(1.0)
        val week = generateSequence(LocalDate.of(2026, 11, 30)) { it.plusDays(1) }.take(7).toList()
        val due = week.associateWith { Coach.checkInDue(profile, recs, it) }
        assertEquals(listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), due.filterValues { it }.keys.map { it.dayOfWeek })
    }

    @Test fun savedSinceThatSaturdayMeansNotDueButEarlierDoesNot() {
        val recs = records(1.0)
        val sun = sat.plusDays(1)
        val onSat = WeeklyCheckIn.save(profile, WeeklyCheckIn.Answers(), emptyList(), sat)
        assertFalse(Coach.checkInDue(onSat, recs, sat))
        assertFalse(Coach.checkInDue(onSat, recs, sun))
        val onSun = WeeklyCheckIn.save(profile, WeeklyCheckIn.Answers(), emptyList(), sun)
        assertFalse(Coach.checkInDue(onSun, recs, sun))
        val onFri = WeeklyCheckIn.save(profile, WeeklyCheckIn.Answers(), emptyList(), sat.minusDays(1))
        assertTrue(Coach.checkInDue(onFri, recs, sat), "a Friday check-in does not cover the Saturday one")
        // Next week it is due again.
        assertTrue(Coach.checkInDue(onSat, recs, sat.plusDays(7)))
        // Undoing a check-in does not make it due again (the answers were given).
        val undone = WeeklyCheckIn.undoSaved(onSat, onSat.checkIns.single().id)
        assertFalse(Coach.checkInDue(undone, recs, sat))
    }

    @Test fun notDueWhenThePlanIsOffBeforeWeekOneInRaceWeekAfterTheRaceOrWithNoHistory() {
        val recs = records(1.0)
        val off = profile.copy(settings = profile.settings.copy(racePlan = profile.settings.racePlan.copy(enabled = false)))
        assertFalse(Coach.checkInDue(off, recs, sat))
        assertFalse(Coach.checkInDue(profile, emptyList(), sat))
        assertFalse(Coach.checkInDue(profile, recs, LocalDate.of(2026, 11, 21)), "kick-off, before week 1")
        assertFalse(Coach.checkInDue(profile, recs, LocalDate.of(2026, 11, 22)))
        assertTrue(Coach.checkInDue(profile, recs, LocalDate.of(2026, 11, 29)), "Sunday of week 1")
        // Taper week: due (settings only); race week and the race itself: not.
        assertTrue(Coach.checkInDue(profile, recs, LocalDate.of(2027, 2, 20)))
        assertTrue(Coach.checkInDue(profile, recs, LocalDate.of(2027, 2, 21)))
        assertFalse(Coach.checkInDue(profile, recs, LocalDate.of(2027, 2, 27)))
        assertFalse(Coach.checkInDue(profile, recs, LocalDate.of(2027, 2, 28)))
        // Maintenance after the race.
        assertFalse(Coach.checkInDue(profile, recs, LocalDate.of(2027, 3, 6)))
        assertFalse(Coach.checkInDue(profile, recs, LocalDate.of(2027, 3, 13)))
    }

    @Test fun theMaintenancePlanStillAllowsSettingsChangesOnly() {
        val today = LocalDate.of(2027, 3, 6)
        val recs = records(1.0)
        val plan = Coach.plan(profile, recs, today)
        assertTrue(plan.maintenance)
        val s = Coach.checkInSummary(plan, recs, profile, today)
        assertTrue(s.maintenance)
        val got = Coach.checkInProposal(plan, recs, a(f = 5, k = 9).copy(availableDays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY, DayOfWeek.SUNDAY)), profile, today)
        assertTrue(got.none { it.type == E || it.type == H })
        assertEquals(listOf(WeeklyCheckIn.ChangeKind.SESSIONS_PER_WEEK, WeeklyCheckIn.ChangeKind.REST_DAYS), kinds(got))
    }

    @Test fun withThePlanOffNothingIsProposed() {
        val off = profile.copy(settings = profile.settings.copy(racePlan = profile.settings.racePlan.copy(enabled = false)))
        val recs = records(1.0)
        assertEquals(emptyList(), Coach.checkInProposal(Coach.racePlan(off, recs, sat), recs, a(f = 5, k = 9), off, sat))
        assertFalse(Coach.checkInSummary(null, recs, off, sat).planActive)
    }

    // ---------------------------------------------------------------------------------------- storage

    @Test fun oldFilesWithoutCheckInsDecodeAndFutureFieldsDoNotCorrupt() {
        assertEquals(emptyList(), json.decodeFromString<Profile>("{}").checkIns)
        val old = json.decodeFromString<Profile>("""{"planAdjustments":{"skips":[],"replanDismissedUntil":"2026-12-01"}}""")
        assertEquals(emptyList(), old.planAdjustments.holdWeeks)
        assertEquals(emptyList(), old.planAdjustments.easyWeeks)
        val future = json.decodeFromString<Profile>(
            """{"checkIns":[{"id":"c9","date":"2026-12-05","weekStart":"2026-12-07","shiny":1,
                "answers":{"fatigue":4,"mood":"new field","note":"n"},
                "changes":[{"kind":"BRAND_NEW_KIND","title":"t","extra":[1,2]},{"kind":"REPEAT_WEEK","title":"r","week":"2026-12-07"}]}],
               "planAdjustments":{"holdWeeks":["2026-12-07"],"easyWeeks":[{"weekStart":"2026-12-14","noRun":true,"later":1}]}}""",
        )
        val rec = future.checkIns.single()
        assertEquals(4, rec.answers.fatigue)
        assertEquals(2, rec.changes.size)
        assertNull(rec.changes[0].type)
        assertEquals(listOf(nextMon), future.planAdjustments.holdWeeks)
        assertEquals(listOf(PlanEasyWeek(LocalDate.of(2026, 12, 14), true)), future.planAdjustments.easyWeeks)
        // An unknown kind is carried along untouched and ignored by apply and undo.
        assertEquals(future, WeeklyCheckIn.apply(future, listOf(rec.changes[0])))
        assertEquals(future, WeeklyCheckIn.undo(future, listOf(rec.changes[0])))
    }

    @Test fun checkInsRoundTripThroughJson() {
        val changes = everything()
        val p = WeeklyCheckIn.save(profile, a(4, 2, 3, 3, 5).copy(availableDays = setOf(DayOfWeek.MONDAY), weeklyMinutes = 150, place = WeeklyCheckIn.Place.HOME, note = "busy"), changes, sat)
        assertEquals(p, json.decodeFromString<Profile>(json.encodeToString(p)))
    }

    // ---------------------------------------------------------------------------------------- export

    @Test fun summaryTextHasTheProgressTheAnswersTheNoteAndTheChanges() {
        val changes = everything()
        val s = summary()
        val text = WeeklyCheckIn.summaryText(s, a(4, 2, 3, 3, 6).copy(note = "Kid is ill, work is mad", weeklyMinutes = 150, place = WeeklyCheckIn.Place.HOME), changes, profile, sat)
        for (needle in listOf("WEEKLY CHECK-IN 2026-12-05", "THIS WEEK", "Minutes:", "Knee scores:", "Rides:", "Fatigue", "Sleep", "Soreness", "Knee (0-10): 6", "Minutes available: 150", "Strength: home", "Kid is ill, work is mad", "CHANGES THE APP PROPOSES")) {
            assertTrue(needle in text, "missing '$needle'")
        }
        for (c in changes) assertTrue(c.title in text)
        assertTrue(WeeklyCheckIn.summaryText(s, WeeklyCheckIn.Answers(), emptyList(), profile, sat).contains("None; keep the plan as it is."))
    }
}
