package cn.edu.qau.timetable.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class ExamTiming { TODAY, UPCOMING, UNDATED, PAST }

data class ExamDisplay<T>(
    val raw: T,
    val course: String,
    val date: String,
    val time: String,
    val room: String,
    val seat: String,
    val note: String,
    val timing: ExamTiming,
    val daysUntil: Long?,
    val badgeText: String,
    val dateLine: String,
    val placeLine: String,
)

data class ExamScheduleSummary<T>(
    val upcoming: List<ExamDisplay<T>>,
    val past: List<ExamDisplay<T>>,
    val todayCount: Int,
    val upcomingCount: Int,
    val totalCount: Int,
    val headline: String,
    val subtitle: String,
)

/**
 * 考试安排整理器（纯 Kotlin，便于单测验证）。
 *
 * 按给定日期把考试分成「未结束（含今天 / 即将开考 / 待定）」与「已结束」，
 * 并生成卡片与页头摘要文案。
 */
object ExamSchedule {

    private val WEEKDAYS = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    private val TIME_START_RE = Regex("""(\d{1,2}):(\d{2})""")

    private class Entry<T>(
        val parsedDate: LocalDate?,
        val startMinutes: Int?,
        val display: ExamDisplay<T>,
    )

    private fun startMinutes(time: String): Int? {
        val m = TIME_START_RE.find(time) ?: return null
        val hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    fun <T> organize(
        items: List<T>,
        today: LocalDate,
        courseOf: (T) -> String,
        dateOf: (T) -> String,
        timeOf: (T) -> String,
        roomOf: (T) -> String,
        seatOf: (T) -> String,
        noteOf: (T) -> String,
    ): ExamScheduleSummary<T> {
        val entries = items.map { item ->
            val course = courseOf(item).trim()
            val date = dateOf(item).trim()
            val time = timeOf(item).trim()
            val room = roomOf(item).trim()
            val seat = seatOf(item).trim()
            val note = noteOf(item).trim()

            val parsedDate = date.takeIf { it.isNotEmpty() }?.let {
                runCatching { LocalDate.parse(it) }.getOrNull()
            }

            val daysUntil = parsedDate?.let { ChronoUnit.DAYS.between(today, it) }
            val timing: ExamTiming
            val badgeText: String
            when {
                daysUntil == null -> {
                    timing = ExamTiming.UNDATED
                    badgeText = "待定"
                }
                daysUntil == 0L -> {
                    timing = ExamTiming.TODAY
                    badgeText = "今天"
                }
                daysUntil == 1L -> {
                    timing = ExamTiming.UPCOMING
                    badgeText = "明天"
                }
                daysUntil > 1L -> {
                    timing = ExamTiming.UPCOMING
                    badgeText = "还有 ${daysUntil} 天"
                }
                else -> {
                    timing = ExamTiming.PAST
                    badgeText = "已结束"
                }
            }

            val datePart = if (parsedDate != null) {
                val weekday = WEEKDAYS[parsedDate.dayOfWeek.value - 1]
                "$date $weekday"
            } else {
                date
            }
            val dateLine = listOf(datePart, time)
                .filter { it.isNotEmpty() }
                .joinToString("  ")

            val seatText = when {
                seat.isEmpty() -> ""
                "座" in seat -> seat
                else -> "座位 $seat"
            }
            val placeLine = listOf(room, seatText)
                .filter { it.isNotEmpty() }
                .joinToString(" · ")

            Entry(
                parsedDate = parsedDate,
                startMinutes = startMinutes(time),
                display = ExamDisplay(
                    raw = item,
                    course = course,
                    date = date,
                    time = time,
                    room = room,
                    seat = seat,
                    note = note,
                    timing = timing,
                    daysUntil = daysUntil,
                    badgeText = badgeText,
                    dateLine = dateLine,
                    placeLine = placeLine,
                ),
            )
        }

        val upcoming = entries
            .filter { it.display.timing != ExamTiming.PAST }
            .sortedWith(
                compareBy<Entry<T>>(
                    { it.parsedDate == null },
                    { it.parsedDate },
                    { if (it.parsedDate != null) it.startMinutes ?: Int.MAX_VALUE else Int.MAX_VALUE },
                    { if (it.parsedDate != null) it.display.time else "" },
                    { it.display.course },
                ),
            )
            .map { it.display }

        val past = entries
            .filter { it.display.timing == ExamTiming.PAST }
            .sortedWith(
                compareByDescending<Entry<T>> { it.parsedDate }
                    .thenByDescending { it.startMinutes ?: Int.MIN_VALUE }
                    .thenByDescending { it.display.time }
                    .thenBy { it.display.course },
            )
            .map { it.display }

        val todayCount = upcoming.count { it.timing == ExamTiming.TODAY }
        val upcomingCount = upcoming.size
        val totalCount = items.size

        val headline = when {
            todayCount > 0 -> "今天有 ${todayCount} 场考试"
            upcomingCount > 0 -> "还有 ${upcomingCount} 场考试"
            else -> "共 ${totalCount} 场考试"
        }

        val next = upcoming.firstOrNull {
            it.timing == ExamTiming.TODAY || it.timing == ExamTiming.UPCOMING
        }
        val subtitle = when {
            next != null -> {
                "下一场：${next.course}" +
                    if (next.dateLine.isNotEmpty()) " · ${next.dateLine}" else ""
            }
            upcoming.isNotEmpty() -> "共 ${totalCount} 场考试 · 时间待定"
            else -> "本学期考试已全部结束"
        }

        return ExamScheduleSummary(
            upcoming = upcoming,
            past = past,
            todayCount = todayCount,
            upcomingCount = upcomingCount,
            totalCount = totalCount,
            headline = headline,
            subtitle = subtitle,
        )
    }
}
