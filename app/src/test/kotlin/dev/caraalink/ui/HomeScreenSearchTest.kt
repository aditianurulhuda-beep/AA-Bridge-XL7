package dev.caraalink.ui

import dev.aditixl7.R
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeScreenSearchTest {

    @Test
    fun elapsedFormatsAsMinutesAndSeconds() {
        assertEquals("0:00", formatElapsed(0))
        assertEquals("0:09", formatElapsed(9))
        assertEquals("1:05", formatElapsed(65))
        assertEquals("10:00", formatElapsed(600))
        assertEquals("59:59", formatElapsed(3_599))
    }

    @Test
    fun stagedHintChangesAt15And45Seconds() {
        assertEquals(R.string.home_search_car_hint, searchStageRes(0))
        assertEquals(R.string.home_search_car_hint, searchStageRes(14))
        assertEquals(R.string.home_search_stage_mid, searchStageRes(15))
        assertEquals(R.string.home_search_stage_mid, searchStageRes(44))
        assertEquals(R.string.home_search_stage_late, searchStageRes(45))
        assertEquals(R.string.home_search_stage_late, searchStageRes(3_600))
    }
}
