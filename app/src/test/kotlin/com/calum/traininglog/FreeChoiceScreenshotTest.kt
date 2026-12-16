package com.calum.traininglog

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.calum.traininglog.core.Feeling
import com.calum.traininglog.core.HOME_STRENGTH_LABEL
import com.calum.traininglog.core.Profile
import com.calum.traininglog.core.RUN_WALK_LABEL
import com.calum.traininglog.core.RacePlanSettings
import com.calum.traininglog.core.SessionRecord
import com.calum.traininglog.core.SessionType
import com.calum.traininglog.core.TreadmillLog
import com.calum.traininglog.core.TreadmillStyle
import com.calum.traininglog.core.UserSettings
import com.calum.traininglog.ui.AppColors
import com.calum.traininglog.ui.TrainingTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

private fun outDir() = File(System.getProperty("roborazzi.output.dir") ?: "../docs/screenshots").also { it.mkdirs() }

/** The free-choice card in its main states, for docs/screenshots and the UX review. Tall screen so a whole verdict fits. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h2000dp-xxhdpi", application = Application::class)
class FreeChoiceScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 12, 17)
    private val profile = Profile(settings = UserSettings(racePlan = RacePlanSettings(enabled = false, sessionsPerWeek = 4)))
    private var n = 0
    private fun bike(daysAgo: Long, min: Int, knee: Int? = null) =
        SessionRecord("s${n++}", today.minusDays(daysAgo), SessionType.BIKE, min, min, Feeling.GOOD, kneePain = knee)
    private fun runWalk(daysAgo: Long, knee: Int) = SessionRecord(
        "s${n++}", today.minusDays(daysAgo), SessionType.TREADMILL, 25, 25, Feeling.GOOD, kneePain = knee, dayLabel = RUN_WALK_LABEL,
        treadmill = TreadmillLog(TreadmillStyle.STEADY, 1500, 1500, null, runSec = 480),
    )
    private fun strength(daysAgo: Long, letter: String) =
        SessionRecord("s${n++}", today.minusDays(daysAgo), SessionType.GYM, 30, 30, Feeling.GOOD, dayLabel = HOME_STRENGTH_LABEL, homeRoutine = letter)

    /** Calum's December: 90 min rides, run-walks, home A and B, a flare to 5/10 yesterday. */
    private val december = listOf(bike(10, 90), bike(8, 90), runWalk(8, 1), runWalk(5, 1), strength(6, "A"), bike(3, 90), strength(3, "B"), bike(1, 45), runWalk(1, 5))
    /** Two calm weeks after that: running is back at run-walk. */
    private val calm = (32L downTo 16L step 2).map { bike(it, 60, knee = 0) }

    @Before fun setUp() { TreadmillEngine.stop() }

    private fun shot(name: String, records: List<SessionRecord>, activity: String?, minutes: Int?, knee: Int?, feeling: String? = null, open: Boolean = true) {
        rule.setContent {
            TrainingTheme {
                Surface(Modifier.fillMaxSize(), color = AppColors.background) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                        FreeChoiceCard(records, profile, today, restToday = false, onLog = {}, onHipRoutine = {})
                    }
                }
            }
        }
        activity?.let { rule.onNodeWithText(it).performClick() }
        minutes?.let { rule.onNodeWithTag("free-minutes-custom").performTextInput("$it") }
        feeling?.let { rule.onNodeWithTag("free-feeling-$it").performClick() }
        knee?.let { rule.onNodeWithTag("free-knee-$it").performClick() }
        rule.waitForIdle()
        if (open) listOf("verdict-steps-toggle", "verdict-why").forEach { tag ->
            if (rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithTag(tag).performClick()
        }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage(File(outDir(), "free-$name.png").path)
    }

    @Test fun empty() = shot("empty", december, null, null, null)
    @Test fun bikeTooLongWithSoreKnee() = shot("bike-90-knee-3", december, "Bike", 90, 3)
    @Test fun bikeGo() = shot("bike-90-calm", calm, "Bike", 90, 0)
    @Test fun strengthSoreKnee() = shot("strength-30-knee-4", december, "Strength", 30, 4)
    @Test fun strengthCalm() = shot("strength-30-calm", calm, "Strength", 30, 0)
    @Test fun strengthClosed() = shot("strength-30-closed", calm, "Strength", 30, 0, open = false)
    @Test fun runNotYet() = shot("run-30-not-yet", december, "Run", 30, 0)
    @Test fun runWalkGo() = shot("run-30-run-walk", calm, "Run", 30, 0)
    @Test fun runSoreKnee() = shot("run-30-knee-4", december, "Run", 30, 4)
    @Test fun unwell() = shot("bike-unwell", december, "Bike", 60, 0, feeling = "ill")
}
