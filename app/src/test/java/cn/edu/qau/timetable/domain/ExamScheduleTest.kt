package cn.edu.qau.timetable.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ExamScheduleTest {

    private val today = LocalDate.of(2027, 1, 5) // 周二

    private fun organize(items: List<ExamItem>, day: LocalDate = today) =
        ExamSchedule.organize(
            items = items,
            today = day,
            courseOf = { it.course },
            dateOf = { it.date },
            timeOf = { it.time },
            roomOf = { it.room },
            seatOf = { it.seat },
            noteOf = { it.note },
        )

    @Test
    fun `分类排序、日期星期与考场座位格式化正确`() {
        val items = listOf(
            ExamItem("体育", date = "", time = "待定", room = "操场", seat = ""),
            ExamItem("英语", date = "2027-01-08", time = "09:00-11:00", room = "文经楼B101", seat = "12号座"),
            ExamItem("高数", date = "2027-01-05", time = "14:00-16:00", room = "教1-101", seat = "23"),
            ExamItem("思政", date = "2027-01-03", time = "08:30-10:30", room = "教2-201", seat = "5"),
            ExamItem("线性代数", date = "2027-01-06", time = "14:00-16:00", room = "教1-102", seat = ""),
            ExamItem("大学物理", date = "2027-01-04", time = "14:00-16:00", room = "", seat = "8"),
            ExamItem("离散数学", date = "2027-01-05", time = "08:30-10:30", room = "教1-103", seat = "1"),
        )

        val summary = organize(items)

        assertEquals(2, summary.todayCount)
        assertEquals(5, summary.upcomingCount)
        assertEquals(7, summary.totalCount)
        assertEquals("今天有 2 场考试", summary.headline)
        assertEquals("下一场：离散数学 · 2027-01-05 周二  08:30-10:30", summary.subtitle)

        // upcoming：按日期、时间升序，待定排在最后
        assertEquals(
            listOf("离散数学", "高数", "线性代数", "英语", "体育"),
            summary.upcoming.map { it.course },
        )
        assertEquals(ExamTiming.TODAY, summary.upcoming[0].timing)
        assertEquals(0L, summary.upcoming[0].daysUntil)
        assertEquals("今天", summary.upcoming[0].badgeText)
        assertEquals("教1-103 · 座位 1", summary.upcoming[0].placeLine)

        assertEquals(ExamTiming.UPCOMING, summary.upcoming[2].timing)
        assertEquals(1L, summary.upcoming[2].daysUntil)
        assertEquals("明天", summary.upcoming[2].badgeText)

        assertEquals(ExamTiming.UPCOMING, summary.upcoming[3].timing)
        assertEquals(3L, summary.upcoming[3].daysUntil)
        assertEquals("还有 3 天", summary.upcoming[3].badgeText)
        assertEquals("2027-01-08 周五  09:00-11:00", summary.upcoming[3].dateLine)
        assertEquals("文经楼B101 · 12号座", summary.upcoming[3].placeLine)

        assertEquals(ExamTiming.UNDATED, summary.upcoming[4].timing)
        assertNull(summary.upcoming[4].daysUntil)
        assertEquals("待定", summary.upcoming[4].badgeText)
        assertEquals("待定", summary.upcoming[4].dateLine)
        assertEquals("操场", summary.upcoming[4].placeLine)

        // past：按日期、时间倒序
        assertEquals(listOf("大学物理", "思政"), summary.past.map { it.course })
        assertEquals(ExamTiming.PAST, summary.past[0].timing)
        assertEquals(-1L, summary.past[0].daysUntil)
        assertEquals("已结束", summary.past[0].badgeText)
        assertEquals("座位 8", summary.past[0].placeLine)
    }

    @Test
    fun `今天无考试但有即将到来的考试时摘要正确`() {
        val summary = organize(
            listOf(
                ExamItem("概率论", date = "2027-01-09", time = "14:00-16:00", room = "教3-301"),
                ExamItem("操作系统", date = "2027-01-07", time = "09:00-11:00", room = "教3-201"),
            ),
        )
        assertEquals(0, summary.todayCount)
        assertEquals(2, summary.upcomingCount)
        assertEquals("还有 2 场考试", summary.headline)
        assertEquals("下一场：操作系统 · 2027-01-07 周四  09:00-11:00", summary.subtitle)
    }

    @Test
    fun `全部待定时副标题提示时间待定`() {
        val summary = organize(
            listOf(
                ExamItem("音乐鉴赏", date = "", time = "待定"),
                ExamItem("创新创业", date = "", time = ""),
            ),
        )
        assertEquals(0, summary.todayCount)
        assertEquals(2, summary.upcomingCount)
        assertEquals("还有 2 场考试", summary.headline)
        assertEquals("共 2 场考试 · 时间待定", summary.subtitle)
        assertEquals(listOf("创新创业", "音乐鉴赏"), summary.upcoming.map { it.course })
    }

    @Test
    fun `全部已结束时摘要提示本学期考试已全部结束`() {
        val summary = organize(
            listOf(
                ExamItem("数据结构", date = "2027-01-02", time = "08:30-10:30"),
                ExamItem("计算机网络", date = "2027-01-04", time = "14:00-16:00"),
            ),
        )
        assertEquals(0, summary.todayCount)
        assertEquals(0, summary.upcomingCount)
        assertEquals(2, summary.totalCount)
        assertEquals("共 2 场考试", summary.headline)
        assertEquals("本学期考试已全部结束", summary.subtitle)
        assertEquals(listOf("计算机网络", "数据结构"), summary.past.map { it.course })
    }

    @Test
    fun `同一天未补零时间按数值先后排序`() {
        val summary = organize(
            listOf(
                ExamItem("下午考试", date = "2027-01-05", time = "14:00-16:00"),
                ExamItem("上午考试", date = "2027-01-05", time = "8:30-10:30"),
                ExamItem("过往下午", date = "2027-01-04", time = "14:00-16:00"),
                ExamItem("过往上午", date = "2027-01-04", time = "8:30-10:30"),
            ),
        )
        assertEquals(listOf("上午考试", "下午考试"), summary.upcoming.map { it.course })
        assertEquals("下一场：上午考试 · 2027-01-05 周二  8:30-10:30", summary.subtitle)
        assertEquals(listOf("过往下午", "过往上午"), summary.past.map { it.course })
    }
}
