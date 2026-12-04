package com.calum.traininglog.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RideLoadTest {
    @Test fun anHourAtFtpIsOneHundred() = assertEquals(100, RideLoad.estimateTss(250, 250, 60))
    @Test fun halfAnHourAtEightyPercent() = assertEquals(32, RideLoad.estimateTss(200, 250, 30)) // 0.5 x 0.64 x 100
    @Test fun roundsToNearest() = assertEquals(58, RideLoad.estimateTss(190, 250, 60)) // 57.76
    @Test fun noFtpMeansNoEstimate() = assertNull(RideLoad.estimateTss(200, null, 60))
    @Test fun noWattsMeansNoEstimate() = assertNull(RideLoad.estimateTss(null, 250, 60))
    @Test fun nonPositiveInputsGiveNull() {
        assertNull(RideLoad.estimateTss(0, 250, 60))
        assertNull(RideLoad.estimateTss(200, 0, 60))
        assertNull(RideLoad.estimateTss(200, 250, 0))
    }
    @Test fun summaryMarksEstimates() {
        assertEquals("Sweet spot, 190 W avg, TSS 58 (estimate)", RideLoad.summary(RideLog(BikeCategory.SWEET_SPOT, 190, null, 58, true)))
        assertEquals("Endurance, 150 W avg, 160 W NP, TSS 70", RideLoad.summary(RideLog(BikeCategory.ENDURANCE, 150, 160, 70)))
        assertEquals("", RideLoad.summary(RideLog()))
    }

    @Test fun withEstimateFlagsOnlyWhatItWorkedOut() {
        assertEquals(RideLog(null, 200, null, 32, true), RideLoad.withEstimate(RideLog(avgWatts = 200), 30, 250))
        assertEquals(RideLog(null, 200, null, null, false), RideLoad.withEstimate(RideLog(avgWatts = 200), 30, null))
        assertEquals(RideLog(null, 200, null, 90, false), RideLoad.withEstimate(RideLog(avgWatts = 200, tss = 90), 30, 250))
    }
}
