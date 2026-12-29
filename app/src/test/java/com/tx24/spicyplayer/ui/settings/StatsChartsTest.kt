package com.tx24.spicyplayer.ui.settings

import com.tx24.spicyplayer.stats.ListeningLog
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsChartsTest {
    private val hour = 3_600_000L
    private val minute = 60_000L

    @Test fun `a chart has two or three lines of round numbers`() {
        assertEquals(minute, axisStepMs(0))
        assertEquals(30 * minute, axisStepMs(89 * minute))
        assertEquals(hour, axisStepMs(3 * hour))
        assertEquals(2 * hour, axisStepMs(3 * hour + 1))
        // Whatever the history holds, the lines reach over the longest bar and stay few.
        for (most in longArrayOf(1, 59_000, 7 * minute, 45 * minute, 4 * hour, 26 * hour, 97 * hour, 700 * hour, 5_000 * hour)) {
            val step = axisStepMs(most)
            val lines = (most + step - 1) / step
            assertTrue("$most has $lines lines", lines in 1..3)
        }
    }

    @Test fun `lines are named in minutes and hours`() {
        assertEquals("30 min", axisLabel(30 * minute))
        assertEquals("1 h", axisLabel(hour))
        assertEquals("1 h 30", axisLabel(90 * minute))
        assertEquals("20 h", axisLabel(20 * hour))
    }

    private fun day(date: String) = LocalDate.parse(date).toEpochDay()

    @Test fun `a week names each day, a month one a week`() {
        val week = ListeningLog().bars(day("2026-12-23"), day("2026-12-29"), ListeningLog.Step.Day)
        assertEquals(listOf("Wed", "Thu", "Fri", "Sat", "Sun", "Mon", "Tue"), timeBars(week, ListeningLog.Step.Day, Locale.US).map { it.label })
        val month = timeBars(ListeningLog().bars(day("2026-11-30"), day("2026-12-29"), ListeningLog.Step.Day), ListeningLog.Step.Day, Locale.US)
        assertEquals(listOf("1 Dec", "8 Dec", "15 Dec", "22 Dec", "29 Dec"), month.map { it.label }.filter { it.isNotBlank() })
        assertEquals("Tue Dec 29, 2026", month.last().name)
    }

    @Test fun `months are named, some of them when there are many`() {
        val bars = timeBars(ListeningLog().bars(day("2025-01-15"), day("2026-12-29"), ListeningLog.Step.Month), ListeningLog.Step.Month, Locale.US)
        assertEquals(24, bars.size)
        assertEquals("December 2026", bars.last().name)
        assertEquals("Dec", bars.last().label)
        assertTrue(bars.count { it.label.isNotBlank() } <= 7)
    }

    @Test fun `hours follow the phone's clock`() {
        val hours = LongArray(24).also { it[23] = 5 }
        val twelve = hourBars(hours, clock24 = false)
        assertEquals("11 pm to 12 am", twelve[23].name)
        assertEquals(listOf("12 am", "6 am", "12 pm", "6 pm"), twelve.map { it.label }.filter { it.isNotBlank() })
        assertEquals("23:00 to 00:00", hourBars(hours, clock24 = true)[23].name)
        assertEquals(5, twelve[23].ms)
    }
}
