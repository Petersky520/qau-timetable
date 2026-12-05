package cn.edu.qau.timetable.notify

import cn.edu.qau.timetable.core.SilenceWindow
import cn.edu.qau.timetable.core.TimeSpan
import java.time.LocalTime

internal data class SilenceActionWindow(
    val start: LocalTime?,
    val end: LocalTime?,
    val mergedStart: LocalTime?,
) {
    fun plan(now: LocalTime): SilenceActionPlan = when {
        start == null || end == null || end <= start || now >= end -> SilenceActionPlan.AlreadyEnded
        now < start -> SilenceActionPlan.ScheduleForLater(start, end)
        else -> SilenceActionPlan.SilenceNow(end)
    }

    companion object {
        fun resolve(specStart: LocalTime?, specEnd: LocalTime?, spans: List<TimeSpan>, now: LocalTime): SilenceActionWindow {
            val span = specStart?.let { start -> spans.firstOrNull { start in it.start..it.end } }
                ?: SilenceWindow.spanFor(spans, now)
            return SilenceActionWindow(specStart ?: span?.start, span?.end ?: specEnd, span?.start)
        }
    }
}

internal sealed interface SilenceActionPlan {
    object AlreadyEnded : SilenceActionPlan
    data class ScheduleForLater(val start: LocalTime, val end: LocalTime) : SilenceActionPlan
    data class SilenceNow(val end: LocalTime) : SilenceActionPlan
}
