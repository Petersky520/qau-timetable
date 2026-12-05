package cn.edu.qau.timetable.notify

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ClassNotificationRenderTest {
    private val detail = "15:35–17:35  教学楼"
    private val zone = ZoneId.of("Asia/Shanghai")
    private val start = Instant.parse("2026-12-02T07:35:00Z").toEpochMilli()
    private val end = Instant.parse("2026-12-02T09:35:00Z").toEpochMilli()

    @Test
    fun `未静音时保留课程详情并允许上课静音`() {
        assertEquals(ClassNotificationRender(detail, ClassSilenceAction.SILENCE), render())
    }

    @Test
    fun `已排程时展示起止时间并允许取消`() {
        assertEquals(
            ClassNotificationRender("$detail　·　将在 15:35 静音，17:35 恢复", ClassSilenceAction.CANCEL_SCHEDULED),
            render(pendingStart = start, pendingEnd = end),
        )
    }

    @Test
    fun `到截止时刻不再显示待执行排程`() {
        assertEquals(
            ClassNotificationRender(detail, ClassSilenceAction.SILENCE),
            render(pendingStart = start, pendingEnd = end, now = end),
        )
    }

    @Test
    fun `静音中展示恢复时刻并允许恢复`() {
        assertEquals(
            ClassNotificationRender("$detail　·　已静音，17:35 恢复", ClassSilenceAction.RESTORE),
            render(active = true, until = end),
        )
    }

    @Test
    fun `静音中没有恢复时刻仍优先于待执行排程`() {
        assertEquals(
            ClassNotificationRender("$detail　·　已静音", ClassSilenceAction.RESTORE),
            render(active = true, pendingStart = start, pendingEnd = end),
        )
    }

    private fun render(
        active: Boolean = false,
        until: Long? = null,
        pendingStart: Long? = null,
        pendingEnd: Long? = null,
        now: Long = start - 1,
    ): ClassNotificationRender = renderClassNotification(detail, active, until, pendingStart, pendingEnd, now, zone)
}
