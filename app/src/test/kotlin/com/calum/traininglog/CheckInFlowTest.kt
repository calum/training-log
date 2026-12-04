package com.calum.traininglog

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.calum.traininglog.core.Coach
import com.calum.traininglog.core.PublicExport
import com.calum.traininglog.core.WeeklyCheckIn
import com.calum.traininglog.core.WeeklyCheckIn.ChangeKind
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The weekly check-in (T8) through the real screens, ViewModel and disk. `LocalToday` keeps the dates off the device date.
 *
 * Test tags: `checkin-screen`, `checkin-summary`, `checkin-summary-minutes`, `checkin-fatigue-N|sleep-N|soreness-N|stress-N` (1..5), `checkin-knee-N` (0..10),
 * `checkin-day-MON..SUN`, `checkin-minutes-N`, `checkin-place-GYM|HOME|EITHER`, `checkin-note`, `checkin-see-proposal`,
 * `checkin-change-i`, `checkin-accept-i`, `checkin-edit-i`, `checkin-keep-i`, `checkin-reason-i`, `checkin-tag-i`,
 * `checkin-save`, `checkin-saved`, `checkin-undo`, `checkin-undone`, `checkin-copy`, `checkin-back` (see CheckInScreen.kt);
 * Home: `home-checkin-card`, `home-checkin-open`, `home-checkin-more`, `home-more`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h2000dp-xxhdpi", application = Application::class)
class CheckInFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<Context>() as Application
    private val saturday = LocalDate.of(2026, 11, 28)
    private val wednesday = LocalDate.of(2026, 11, 25)
    private fun onDisk() = Store(app).load()

    @Before fun setUp() { TreadmillEngine.stop() }
    @After fun tearDown() { TreadmillEngine.stop() }

    private fun show(day: LocalDate): AppViewModel {
        Fixtures.seed(app, PlanAdjustFixtures.week1(), PlanAdjustFixtures.profile())
        val vm = AppViewModel(app, clock = { day })
        rule.setContent { CompositionLocalProvider(LocalToday provides day) { AppRoot(vm, inPip = false) } }
        rule.waitForIdle()
        return vm
    }

    private fun tap(tag: String) { rule.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick(); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTagCount(tag) > 0
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(tag: String) =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun wholeCheckInAcceptOneKeepOneSaveAndUndo() {
        val vm = show(saturday)
        val before = onDisk().profile
        vm.go(Screen.CheckIn); rule.waitForIdle()
        rule.onNodeWithTag("checkin-summary-minutes", useUnmergedTree = true).assertTextContains("planned minutes", substring = true)

        tap("checkin-fatigue-5"); tap("checkin-sleep-2"); tap("checkin-knee-1")
        tap("checkin-day-MON"); tap("checkin-day-WED"); tap("checkin-day-SAT")
        tap("checkin-place-HOME")
        rule.onNodeWithTag("checkin-note").performScrollTo().performTextInput("legs heavy after travel")
        tap("checkin-see-proposal")

        val answers = WeeklyCheckIn.Answers(
            fatigue = 5, sleep = 2, knee = 1,
            availableDays = setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.WEDNESDAY, java.time.DayOfWeek.SATURDAY),
            place = WeeklyCheckIn.Place.HOME, note = "legs heavy after travel",
        )
        val plan = Coach.racePlan(vm.data.value.profile, vm.data.value.records, saturday)
        val expected = Coach.checkInProposal(plan, vm.data.value.records, answers, vm.data.value.profile, saturday)
        assertTrue(expected.size >= 2, "needs two changes to accept one and keep another: ${expected.map { it.kind }}")
        assertEquals(ChangeKind.EASY_WEEK.name, expected[0].kind)
        for (i in expected.indices) {
            rule.onNodeWithTag("checkin-change-$i", useUnmergedTree = true).assertExists()
            rule.onNodeWithTag("checkin-tag-$i", useUnmergedTree = true).assertTextContains("DESIGN", substring = true)
            rule.onNodeWithTag("checkin-reason-$i", useUnmergedTree = true).assertTextContains(expected[i].reasons.first().text.take(20), substring = true)
        }

        tap("checkin-accept-0")
        tap("checkin-keep-1")
        tap("checkin-save")
        rule.onNodeWithTag("checkin-saved", useUnmergedTree = true).assertExists()

        val saved = onDisk().profile
        val rec = saved.checkIns.single()
        assertEquals(listOf(expected[0]), rec.changes)
        assertEquals(5, rec.answers.fatigue)
        assertEquals("legs heavy after travel", rec.answers.note)
        assertEquals(before.planAdjustments.easyWeeks + com.calum.traininglog.core.PlanEasyWeek(expected[0].week!!, expected[0].noRun), saved.planAdjustments.easyWeeks)
        // The change kept as planned touched nothing.
        assertEquals(before.settings, saved.settings)
        assertEquals(before.restWeekdays, saved.restWeekdays)
        assertEquals(before.planAdjustments.holdWeeks, saved.planAdjustments.holdWeeks)

        tap("checkin-undo")
        rule.onNodeWithTag("checkin-undone", useUnmergedTree = true).assertExists()
        val after = onDisk().profile
        assertEquals(before.planAdjustments, after.planAdjustments)
        assertEquals(before.settings, after.settings)
        assertTrue(after.checkIns.single().undone)
        assertEquals("legs heavy after travel", after.checkIns.single().answers.note)

        // Copy for Claude puts the summary text on the clipboard.
        tap("checkin-copy")
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertTrue(cm.primaryClip!!.getItemAt(0).text.toString().startsWith("WEEKLY CHECK-IN $saturday"))
    }

    @Test fun everyQuestionIsSkippableAndNothingProposedKeepsThePlan() {
        val vm = show(saturday)
        val before = onDisk().profile
        vm.go(Screen.CheckIn); rule.waitForIdle()
        tap("checkin-see-proposal")
        tap("checkin-save")
        val rec = onDisk().profile.checkIns.single()
        assertTrue(rec.changes.isEmpty())
        assertEquals(before.planAdjustments, onDisk().profile.planAdjustments)
        assertEquals(before.settings, onDisk().profile.settings)
    }

    @Test fun homeCardShowsOnlyWhenDue() {
        show(saturday)
        rule.onNodeWithTag("home-checkin-card", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("home-checkin-open", useUnmergedTree = true).performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("checkin-screen", useUnmergedTree = true).assertExists()
    }

    @Test fun homeCardIsHiddenMidWeekButMoreStillOpensIt() {
        val vm = show(wednesday)
        assertFalse(exists("home-checkin-card"))
        tap("home-more")
        tap("home-checkin-more")
        assertEquals(Screen.CheckIn, vm.screen.value)
        rule.onNodeWithTag("checkin-screen", useUnmergedTree = true).assertExists()
    }

    @Test fun cardGoesAwayOnceTheCheckInIsSaved() {
        val vm = show(saturday)
        assertTrue(exists("home-checkin-card"))
        vm.saveCheckIn(WeeklyCheckIn.Answers(), emptyList(), saturday); rule.waitForIdle()
        assertFalse(exists("home-checkin-card"))
    }

    @Test fun answersNeverReachThePublicExportOrTheSyncedFiles() {
        val vm = show(saturday)
        val secret = "PRIVATE-NOTE-7731"
        vm.saveCheckIn(WeeklyCheckIn.Answers(fatigue = 4, knee = 3, note = secret), emptyList(), saturday)
        assertTrue(Store(app).load().profile.checkIns.single().answers.note == secret) // kept locally
        val records = vm.data.value.records
        assertFalse(vm.exportText(null).contains(secret))
        assertFalse(PublicExport.files(records).values.any { secret in it })
        assertFalse(PublicExport.files(records).keys.any { "check" in it.lowercase() })
    }
}
