package com.calum.traininglog.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ticket T3: the bike prescriber fits a ride to the minutes or says no; it never cuts a hard session down. */
class BikePrescriberTest {
    private fun work(c: BikeCategory, p: BikePrescription) = p.segments.filter { it.label.startsWith(c.label) }

    @Test fun tableOverMinutesAndCategories() {
        for (c in BikeCategory.entries) for (m in 10..120) for (ftp in listOf(null, 250)) {
            val p = BikePrescriber.fit(c, m, ftp)
            if (p == null) {
                assertTrue(c.isHard, "$c $m should fit")
                continue
            }
            assertEquals(m, p.segments.sumOf { it.minutes }, "$c $m total")
            assertTrue(p.segments.all { it.minutes > 0 })
            assertEquals(m, p.minutes)
            assertEquals("Search MyWhoosh for: ${c.label}, $m min", p.searchHint)
            val w = work(c, p)
            assertTrue(w.isNotEmpty())
            if (c.isHard) {
                assertEquals("Warm-up", p.segments.first().label)
                assertTrue(p.segments.first().minutes >= 10)
                assertTrue(p.segments.last().minutes >= 5)
                when (c) {
                    BikeCategory.SWEET_SPOT -> assertTrue(w.all { it.minutes >= 10 })
                    BikeCategory.THRESHOLD -> assertTrue(w.all { it.minutes >= 8 })
                    else -> { assertTrue(w.size >= 4); assertTrue(w.all { it.minutes >= 3 }) }
                }
            }
            // watts text only with FTP
            assertEquals(ftp != null, p.wattsText != null)
            assertEquals(ftp != null, p.segments.all { it.watts != null })
            assertEquals(ftp != null, p.description.contains(" W"))
        }
    }

    @Test fun thresholdsForHardWork() {
        fun first(c: BikeCategory) = (10..120).first { BikePrescriber.fit(c, it, null) != null }
        assertEquals(25, first(BikeCategory.SWEET_SPOT))
        assertEquals(23, first(BikeCategory.THRESHOLD))
        assertEquals(36, first(BikeCategory.VO2MAX))
        assertEquals(10, first(BikeCategory.ENDURANCE))
        assertEquals(10, first(BikeCategory.RECOVERY))
    }

    @Test fun underTenMinutesIsNullForEverything() {
        for (c in BikeCategory.entries) for (m in -5..9) assertNull(BikePrescriber.fit(c, m, 250))
    }

    @Test fun wattsFollowFtp() {
        val p = assertNotNull(BikePrescriber.fit(BikeCategory.SWEET_SPOT, 60, 250))
        assertEquals("220-235 W", p.wattsText)
        assertTrue(p.description.contains("88-94% FTP"))
        assertNull(BikePrescriber.fit(BikeCategory.SWEET_SPOT, 60, null)!!.wattsText)
    }

    @Test fun stepDownOrder() {
        assertEquals(BikeCategory.THRESHOLD, BikeCategory.VO2MAX.stepDown)
        assertEquals(BikeCategory.SWEET_SPOT, BikeCategory.THRESHOLD.stepDown)
        assertEquals(BikeCategory.ENDURANCE, BikeCategory.SWEET_SPOT.stepDown)
        assertEquals(BikeCategory.RECOVERY, BikeCategory.ENDURANCE.stepDown)
        assertNull(BikeCategory.RECOVERY.stepDown)
    }

    @Test fun longestHardSessionHasNoEndlessCoolDownAndEasyRidesHaveNoLimit() {
        assertEquals(95, BikePrescriber.longest(BikeCategory.SWEET_SPOT))
        assertEquals(70, BikePrescriber.longest(BikeCategory.THRESHOLD))
        assertEquals(60, BikePrescriber.longest(BikeCategory.VO2MAX))
        assertNull(BikePrescriber.longest(BikeCategory.ENDURANCE))
        assertNull(BikePrescriber.longest(BikeCategory.RECOVERY))
        for (c in BikeCategory.entries.filter { it.isHard }) {
            val rx = assertNotNull(BikePrescriber.fit(c, BikePrescriber.longest(c)!!, 250))
            assertTrue(rx.segments.last().minutes <= 19, "${c.label}: cool-down ${rx.segments.last().minutes}")
        }
        // Easy riding fills any time up to six hours.
        for (m in listOf(120, 180, 240, 360)) assertEquals(m, BikePrescriber.fit(BikeCategory.ENDURANCE, m, null)!!.segments.sumOf { it.minutes })
    }
}
