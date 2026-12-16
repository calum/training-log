package com.calum.traininglog.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Architecture rule (see CLAUDE.md and docs/unified-design.md): only [Coach] decides what to suggest next, so two
 * screens can never disagree. This scans the production sources and fails when a new caller appears.
 */
class CoachRulesTest {
    private fun sources(): List<File> {
        val roots = listOf(File("src/main/kotlin"), File("../core/src/main/kotlin"), File("../app/src/main/kotlin")).filter { it.isDirectory }
        return roots.flatMap { r -> r.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }.distinctBy { it.canonicalPath }
    }

    private fun callers(needle: String): Set<String> =
        sources().filter { needle in it.readText() }.map { it.name }.toSet()

    @Test fun theScanSeesTheSources() {
        assertTrue("Coach.kt" in sources().map { it.name }, "the scan found no sources; check the working directory")
    }

    @Test fun onlyCoachAsksTheOldNextUpText() {
        assertEquals(setOf("Coach.kt"), callers("NextUp.describe("))
    }

    @Test fun onlyAllowedPlacesBuildTheWeeklyPlan() {
        // HomeScreen still draws the week strip and ring from it; that goes away with phases 2 and 4 of the design.
        assertEquals(setOf("Coach.kt", "HomeScreen.kt"), callers("WeekPlanner.plan("))
    }

    @Test fun onlyTheFreeChoicePickerUsesTheRecommender() {
        // "Time and energy" below the planned session on the Start screen; the plan stays first.
        assertEquals(setOf("AppViewModel.kt"), callers("Recommender.recommend("))
    }

    @Test fun theGoodWeekOnHomeComesFromCoachNotFromTheOldTargets() {
        // Home's ring, number and headline use Coach.goodWeek; the old per-target values stay inside core.
        assertEquals(emptySet<String>(), callers("rewards.ring"))
        assertTrue(callers("goodWeekDone").none { it.endsWith("Screen.kt") }, "a screen reads the old good-week numbers")
    }

    @Test fun onlyCoachBuildsPlans() {
        // Race plan before the race, maintenance plan after it: one place decides which, so no screen can show the wrong one.
        assertEquals(setOf("Coach.kt"), callers("RacePlanner.build(") + callers("RacePlanner.buildMaintenance("))
    }

    @Test fun onlyCoachCallsTheSessionAdvisor() {
        // Allowlist: Coach.advise only. SessionAdvisor.kt itself defines it and its own tests live under src/test.
        assertEquals(setOf("Coach.kt"), callers("SessionAdvisor.advise("))
    }

    @Test fun onlyCoachRunsTheActivityCheck() {
        // Free choice: Coach.check only. ActivityCheck.kt defines it (its alternatives call check() unqualified); its tests live under src/test.
        assertEquals(setOf("Coach.kt"), callers("ActivityCheck.check("))
    }

    @Test fun onlyCoachProposesWeeklyCheckInChanges() {
        // Allowlist: Coach.checkInProposal / Coach.checkInSummary only. WeeklyCheckIn.kt defines them and its tests live
        // under src/test. A screen or notification that wants a proposal or the summary asks Coach (D10, D11).
        assertEquals(setOf("Coach.kt"), callers("WeeklyCheckIn.propose(") + callers("WeeklyCheckIn.summarize("))
    }

    @Test fun onlyTheCheckInLogicAndTheCheckInScreenTouchTheStoredCheckIns() {
        // Privacy (D10): answers and notes stay in Profile.checkIns on the phone. Models.kt declares the field and
        // WeeklyCheckIn.kt owns it; Coach.kt reads it for checkInDue; Store.kt only names it in the 3 -> 4 migration comment
        // (it writes the whole profile to the one local file and never to GitHub). Nothing that exports, syncs or uploads may mention it.
        // CheckInScreen.kt (T8) reads the just-saved record from the local profile to show it and offer Undo; it never
        // exports, syncs or uploads it.
        assertEquals(setOf("Models.kt", "WeeklyCheckIn.kt", "Coach.kt", "Store.kt", "CheckInScreen.kt"), callers("checkIns"))
    }
}
