package com.calum.traininglog

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.calum.traininglog.core.BikeCategory
import com.calum.traininglog.core.HOME_STRENGTH_LABEL
import com.calum.traininglog.core.Profile
import com.calum.traininglog.core.RUN_WALK_LABEL
import com.calum.traininglog.core.RacePlanSettings
import com.calum.traininglog.core.SessionType
import com.calum.traininglog.core.UserSettings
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
import kotlin.test.assertNotNull

/** Free choice through the real card: pick, get the verdict, log what it said. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi", application = Application::class)
class FreeChoiceFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<Context>() as Application
    private val today = LocalDate.of(2026, 12, 17)
    private val profile = Profile(settings = UserSettings(racePlan = RacePlanSettings(enabled = false, sessionsPerWeek = 4)))
    private fun onDisk() = Store(app).load()

    @Before fun setUp() { TreadmillEngine.stop() }
    @After fun tearDown() { TreadmillEngine.stop() }

    private fun pick(activity: String, minutes: Int?, knee: Int, hip: (Int?) -> Unit = {}, logged: (ManualPrefill) -> Unit = {}) {
        rule.setContent {
            // On Home the card sits in a scrolling list; give it one here too.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FreeChoiceCard(emptyList(), profile, today, restToday = false, onLog = logged, onHipRoutine = hip)
            }
        }
        rule.onNodeWithText(activity).performClick()
        minutes?.let { rule.onNodeWithTag("free-minutes-custom").performScrollTo().performTextInput("$it") }
        rule.onNodeWithTag("free-knee-$knee").performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test fun aLongRideWithASoreKneeIsCutToAnEasyFortyFiveAndLogsAsThat() {
        var pre: ManualPrefill? = null
        pick("Bike", 90, knee = 3) { pre = it }
        rule.onNodeWithTag("verdict-headline").assertTextContains("too much right now: 45 min", substring = true)
        rule.onNodeWithTag("verdict-log").performScrollTo().performClick()
        val p = assertNotNull(pre)
        assertEquals(SessionType.BIKE, p.type)
        assertEquals(45, p.minutes)
        assertEquals(BikeCategory.RECOVERY, p.category)
    }

    @Test fun theHipRoutineGetsTheKneeScoreFromTheCard() {
        var got: Int? = null
        pick("Hip routine", null, knee = 4, hip = { got = it })
        rule.onNodeWithTag("verdict-hip").performScrollTo().performClick()
        assertEquals(4, got)
    }

    @Test fun theWhyIsBehindAToggle() {
        pick("Bike", 30, knee = 0)
        assertEquals(0, rule.onAllNodesWithTag("verdict-reason-0").fetchSemanticsNodes().size)
        rule.onNodeWithTag("verdict-why").performScrollTo().performClick()
        rule.onNodeWithTag("verdict-reason-0").assertExists()
    }

    @Test fun strengthGivesRoutineA() {
        var pre: ManualPrefill? = null
        pick("Strength", 30, knee = 0) { pre = it }
        rule.onNodeWithTag("verdict-headline").assertTextContains("Routine A", substring = true)
        rule.onNodeWithTag("verdict-log").performScrollTo().performClick()
        assertEquals("A", assertNotNull(pre).routine)
    }

    @Test fun aHomeRoutineLogKeepsItsLetter() {
        val vm = AppViewModel(app, clock = { today })
        vm.openManualLog(ManualPrefill(SessionType.GYM, 30, dayLabel = HOME_STRENGTH_LABEL, routine = "A"))
        rule.setContent { ManualLogScreen(vm) }
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
        val r = onDisk().records.single()
        assertEquals(SessionType.GYM, r.type)
        assertEquals(HOME_STRENGTH_LABEL, r.dayLabel)
        assertEquals("A", r.homeRoutine)
    }

    @Test fun runningNotYetOffersSomethingThatFits() {
        pick("Run", 30, knee = 0)
        rule.onNodeWithTag("verdict-headline").assertTextContains("Walking for now", substring = true)
        rule.onNodeWithTag("verdict-alt-0").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("verdict-headline").assertTextContains("Go for it", substring = true)
    }

    @Test fun aSuggestedRunWalkPrefillsTheRunWalkLog() {
        val vm = AppViewModel(app, clock = { today })
        vm.openManualLog(ManualPrefill(SessionType.TREADMILL, 29, runLabel = RUN_WALK_LABEL, runMinutes = 8))
        rule.setContent { ManualLogScreen(vm) }
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
        val r = onDisk().records.single()
        assertEquals(RUN_WALK_LABEL, r.dayLabel)
        assertEquals(8 * 60, r.treadmill!!.runSec)
    }
}
