package com.calum.traininglog

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.calum.traininglog.core.BikeCategory
import com.calum.traininglog.core.Coach
import com.calum.traininglog.core.Feeling
import com.calum.traininglog.core.SessionKind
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * "I have some time" advice on Home (T5), through the real screens, ViewModel and disk.
 *
 * Test tags used: `some-time`, `minutes-N`, `feeling-good|okay|rough|ill`, `knee-minus`, `knee-plus`, `knee-value`
 * (the panel), `advice-card`, `advice-kind`, `advice-primary`, `advice-reason-N`, `advice-tag-N`, `advice-alt`,
 * `advice-log` (the advice). The dates come from the shared plan fixture; `LocalToday` keeps them off the device date.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h2000dp-xxhdpi", application = Application::class)
class AdviceFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<Context>() as Application
    private var today = LocalDate.of(2026, 11, 23)
    private val monday = LocalDate.of(2026, 11, 23) // strength (rest days are Tuesday and Friday)
    private val wednesday = LocalDate.of(2026, 11, 25) // a hard session (KEY)
    private fun onDisk() = Store(app).load()

    @Before fun setUp() { TreadmillEngine.stop() }
    @After fun tearDown() { TreadmillEngine.stop() }

    /** Home on [day] with the week's history except Monday's own lift, so strength is still open on Monday. */
    private fun home(day: LocalDate, kind: SessionKind): AppViewModel {
        today = day
        Fixtures.seed(app, PlanAdjustFixtures.week1().dropLast(1), PlanAdjustFixtures.profile())
        val vm = AppViewModel(app, clock = { day })
        val plan = assertNotNull(Coach.racePlan(vm.data.value.profile, vm.data.value.records, day))
        val slot = assertNotNull(RacePlanFormat.todaysOpenSession(plan, vm.data.value.records, day))
        assertEquals(kind, slot.kind)
        rule.setContent { CompositionLocalProvider(LocalToday provides day) { AppRoot(vm, inPip = false) } }
        rule.waitForIdle()
        return vm
    }

    private fun tap(tag: String) { rule.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick(); rule.waitForIdle() }

    private fun ask(minutes: Int, feeling: String? = null, knee: Int = 0) {
        tap("some-time")
        tap("minutes-$minutes")
        feeling?.let { tap("feeling-$it") }
        repeat(knee) { tap("knee-plus") }
    }

    private fun text(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo()

    @Test fun strengthAt60MinutesIsTheGymAndLogItPrefillsGymMinutes() {
        val vm = home(monday, SessionKind.STRENGTH)
        ask(60)
        text("advice-kind").assertTextContains("Strength, gym", substring = true)
        text("advice-primary").assertTextContains("Gym strength, about 40 min", substring = true)
        text("advice-alt").assertTextContains("Home strength", substring = true)
        text("advice-tag-0") // every reason carries a tag
        tap("advice-log")
        assertEquals(Screen.Manual, vm.screen.value)
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
        val r = onDisk().records.last()
        assertEquals(SessionType.GYM, r.type)
        assertEquals(40, r.minutesActual)
    }

    @Test fun strengthAt30MinutesIsHomeNotTheGym() {
        val vm = home(monday, SessionKind.STRENGTH)
        ask(30, feeling = "okay", knee = 2)
        text("advice-kind").assertTextContains("Strength, home", substring = true)
        text("advice-primary").assertTextContains("Home strength", substring = true)
        tap("advice-log")
        assertEquals(Screen.Manual, vm.screen.value)
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
        val r = onDisk().records.last()
        assertEquals(SessionType.GYM, r.type)
        assertEquals(30, r.minutesActual)
        assertEquals("Home strength", r.dayLabel)
        assertEquals(Feeling.OKAY, r.feeling)
        assertEquals(2, r.kneePain)
        assertTrue(r.exercises.isEmpty())
    }

    @Test fun logItFromTheGymAdviceSavesAPlainGymRecordWithNoDayLabel() {
        home(monday, SessionKind.STRENGTH)
        ask(60, feeling = "good", knee = 3)
        text("advice-kind").assertTextContains("Strength, gym", substring = true)
        tap("advice-log")
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
        val r = onDisk().records.last()
        assertEquals(SessionType.GYM, r.type)
        assertEquals(null, r.dayLabel)
        assertTrue(r.exercises.isEmpty())
    }

    @Test fun roughFeelingOnAHardDayGivesEasyRidingAndLogItPrefillsABike() {
        val vm = home(wednesday, SessionKind.KEY)
        ask(60, feeling = "rough")
        text("advice-kind").assertTextContains("Recovery", substring = true)
        text("advice-reason-0").assertTextContains("rough", substring = true)
        tap("advice-log")
        assertEquals(Screen.Manual, vm.screen.value)
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
        val r = onDisk().records.last()
        assertEquals(SessionType.BIKE, r.type)
        assertEquals(BikeCategory.RECOVERY, r.ride!!.category)
        assertTrue(r.minutesActual in 10..60)
    }

    @Test fun aShortDayIsNeverACutDownHardSession() {
        home(wednesday, SessionKind.KEY)
        ask(15)
        text("advice-kind").assertTextContains("Easy spin", substring = true)
        text("advice-alt").assertTextContains("hip", substring = true)
    }

    @Test fun unwellShowsRestWithNoLogButton() {
        home(wednesday, SessionKind.KEY)
        ask(60, feeling = "ill")
        text("advice-kind").assertTextContains("Rest", substring = true)
        rule.onNodeWithTag("advice-log", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun aBadKneeMakesStrengthGentleMobilityOnly() {
        home(monday, SessionKind.STRENGTH)
        ask(60, knee = 7)
        text("knee-value").assertTextContains("7", substring = true)
        text("advice-kind").assertTextContains("Hip routine", substring = true)
    }

    @Test fun beginBikeOpensTheLogWithTheBikeChipChosen() {
        val vm = AppViewModel(app, clock = { today })
        rule.setContent { AppRoot(vm, inPip = false) }
        vm.begin(SessionType.BIKE, 45)
        rule.waitForIdle()
        assertEquals(Screen.Manual, vm.screen.value)
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
        val r = onDisk().records.single()
        assertEquals(SessionType.BIKE, r.type)
        assertEquals(45, r.minutesActual)
    }

    @Test fun typingMinutesGivesAdviceForThatTimeAndKeepsHardWorkShort() {
        home(wednesday, SessionKind.KEY)
        tap("some-time")
        // Nothing is chosen until a time is typed or tapped.
        rule.onNodeWithTag("advice-card", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("minutes-custom", useUnmergedTree = true).performScrollTo().performTextInput("150")
        rule.waitForIdle()
        text("advice-kind").assertTextContains("Bike", substring = true)
        // 150 minutes is more than a hard session should be; the card says why and does not stretch it.
        text("advice-reason-0")
        assertTrue(
            (0..6).any { i ->
                runCatching { rule.onNodeWithTag("advice-reason-$i", useUnmergedTree = true).assertTextContains("is kept to about", substring = true) }.isSuccess
            },
        )
    }
}
