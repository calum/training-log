package com.calum.traininglog

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.calum.traininglog.core.RUN_LABEL
import com.calum.traininglog.core.RUN_WALK_LABEL
import com.calum.traininglog.core.RunStageLogic
import com.calum.traininglog.core.SessionType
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Logging a run-walk and a full run through the real manual screen, checked on disk. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi", application = Application::class)
class RunLogFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<Context>() as Application
    private val today = LocalDate.of(2026, 6, 10)
    private fun newVm() = AppViewModel(app, clock = { today })
    private fun onDisk() = Store(app).load()

    @Before fun setUp() { TreadmillEngine.stop() }
    @After fun tearDown() { TreadmillEngine.stop() }

    @Test fun aRunWalkKeepsTheMinutesRunAndTheKneeScoreAndCountsAsARun() {
        val vm = newVm()
        rule.setContent { ManualLogScreen(vm) }
        rule.onNodeWithText("Run-walk").performScrollTo().performClick()
        rule.onNodeWithTag("run-minutes").performScrollTo().performTextInput("8")
        rule.onNodeWithText("1").performScrollTo().performClick() // knee 1/10
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
        val r = onDisk().records.single()
        assertEquals(SessionType.TREADMILL, r.type)
        assertEquals(RUN_WALK_LABEL, r.dayLabel)
        assertEquals(30, r.minutesActual)
        assertEquals(8 * 60, r.treadmill!!.runSec)
        assertEquals(1, r.kneePain)
        assertTrue(RunStageLogic.isRun(r))
        assertEquals(8 * 60, RunStageLogic.runSeconds(r))
    }

    @Test fun aFullRunKeepsItsDistanceAndHasNoRunWalkMinutes() {
        val vm = newVm()
        rule.setContent { ManualLogScreen(vm) }
        rule.onNodeWithText("Run").performScrollTo().performClick()
        rule.onNodeWithTag("run-km").performScrollTo().performTextInput("3.5")
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
        val r = onDisk().records.single()
        assertEquals(RUN_LABEL, r.dayLabel)
        assertEquals(3500, r.treadmill!!.distanceM)
        assertNull(r.treadmill!!.runSec)
        assertNull(r.kneePain)
        assertEquals(30 * 60, RunStageLogic.runSeconds(r))
    }

    @Test fun anOrdinaryTreadmillWalkIsUnchanged() {
        val vm = newVm()
        rule.setContent { ManualLogScreen(vm) }
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
        val r = onDisk().records.single()
        assertNull(r.dayLabel)
        assertNull(r.treadmill!!.runSec)
        assertEquals(0, RunStageLogic.runSeconds(r))
    }
}
