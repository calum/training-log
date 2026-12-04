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
import com.calum.traininglog.core.BikeCategory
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

/** Logging a ride through the real manual screen, checked on disk. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi", application = Application::class)
class BikeLogFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<Context>() as Application
    private val today = LocalDate.of(2026, 6, 10)
    private fun newVm() = AppViewModel(app, clock = { today })
    private fun onDisk() = Store(app).load()

    @Before fun setUp() { TreadmillEngine.stop() }
    @After fun tearDown() { TreadmillEngine.stop() }

    private fun logRide(vm: AppViewModel, avg: String?, np: String? = null, tss: String? = null) {
        rule.setContent { ManualLogScreen(vm) }
        rule.onNodeWithText("Bike").performScrollTo().performClick()
        rule.onNodeWithText("Sweet spot").performScrollTo().performClick()
        avg?.let { rule.onNodeWithTag("ride-avg").performScrollTo().performTextInput(it) }
        np?.let { rule.onNodeWithTag("ride-np").performScrollTo().performTextInput(it) }
        tss?.let { rule.onNodeWithTag("ride-tss").performScrollTo().performTextInput(it) }
        rule.onNodeWithText("Add to log").performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test fun aRideWithAverageWattsAndFtpIsSavedWithAnEstimatedTss() {
        val vm = newVm()
        vm.updateProfile { it.copy(settings = it.settings.copy(ftpWatts = 250)) }
        logRide(vm, avg = "200")
        val r = onDisk().records.single()
        assertEquals(SessionType.BIKE, r.type)
        assertEquals(30, r.minutesActual)
        assertEquals(BikeCategory.SWEET_SPOT, r.ride!!.category)
        assertEquals(200, r.ride!!.avgWatts)
        assertEquals(16 * 2, r.ride!!.tss) // 0.5 h x 0.8^2 x 100
        assertTrue(r.ride!!.tssEstimated)
    }

    @Test fun withoutFtpNoEstimateIsMade() {
        val vm = newVm()
        logRide(vm, avg = "200")
        val ride = onDisk().records.single().ride!!
        assertEquals(200, ride.avgWatts)
        assertNull(ride.tss)
        assertEquals(false, ride.tssEstimated)
    }

    @Test fun aTypedTssIsKeptAndNotMarkedEstimated() {
        val vm = newVm()
        vm.updateProfile { it.copy(settings = it.settings.copy(ftpWatts = 250)) }
        logRide(vm, avg = "200", np = "215", tss = "41")
        val ride = onDisk().records.single().ride!!
        assertEquals(215, ride.normalizedWatts)
        assertEquals(41, ride.tss)
        assertEquals(false, ride.tssEstimated)
    }
}
