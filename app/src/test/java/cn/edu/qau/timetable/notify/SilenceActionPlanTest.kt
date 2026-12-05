package cn.edu.qau.timetable.notify

import cn.edu.qau.timetable.core.TimeSpan
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime

class SilenceActionPlanTest {
    private fun at(time: String) = LocalTime.parse(time)
    private val merged = listOf(TimeSpan(at("08:00"), at("11:35")))
    private fun plan(now: String, start: String?, end: String?, spans: List<TimeSpan> = merged): SilenceActionPlan {
        val time = at(now)
        return SilenceActionWindow.resolve(start?.let(::at), end?.let(::at), spans, time).plan(time)
    }

    @Test fun beforeClassSchedulesInsteadOfSilencing() {
        assertEquals(SilenceActionPlan.ScheduleForLater(at("08:00"), at("11:35")), plan("07:50", "08:00", "09:40"))
    }

    @Test fun betweenClassesWaitsForNextClassInsideMergedSpan() {
        assertEquals(SilenceActionPlan.ScheduleForLater(at("09:55"), at("11:35")), plan("09:40", "09:55", "11:35"))
    }

    @Test fun inClassSilencesThroughMergedEnd() {
        for (now in listOf("08:00", "08:30")) {
            assertEquals(SilenceActionPlan.SilenceNow(at("11:35")), plan(now, "08:00", "09:40"))
        }
    }

    @Test fun atOrAfterEndDoesNothing() {
        for (now in listOf("11:35", "12:00")) {
            assertEquals(SilenceActionPlan.AlreadyEnded, plan(now, "08:00", "09:40"))
        }
    }

    @Test fun noTimetableUsesSingleClassTimes() {
        assertEquals(SilenceActionPlan.ScheduleForLater(at("08:00"), at("09:40")), plan("07:50", "08:00", "09:40", emptyList()))
    }

    @Test fun missingSpecUsesCurrentOrNextSpan() {
        assertEquals(SilenceActionPlan.ScheduleForLater(at("08:00"), at("11:35")), plan("07:50", null, null))
    }

    @Test fun missingOrEmptyWindowDoesNothing() {
        assertEquals(SilenceActionPlan.AlreadyEnded, plan("07:50", null, "09:40", emptyList()))
        assertEquals(SilenceActionPlan.AlreadyEnded, plan("07:50", "08:00", null, emptyList()))
        assertEquals(SilenceActionPlan.AlreadyEnded, plan("07:50", "08:00", "08:00", emptyList()))
    }
}
