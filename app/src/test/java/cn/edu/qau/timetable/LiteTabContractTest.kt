package cn.edu.qau.timetable

import cn.edu.qau.timetable.data.qz.QzEndpoints
import cn.edu.qau.timetable.data.qz.QzEndpoints.Target
import cn.edu.qau.timetable.ui.KaoyanFeature
import org.junit.Assert.assertEquals
import org.junit.Test

class LiteTabContractTest {
    @Test
    fun liteNavigation() {
        assertEquals(listOf("课表", "今日", "考试", "成绩"), Tab.available(hasKaoyan = false).map { it.label })
    }

    @Test
    fun fullNavigation() {
        assertEquals(listOf("课表", "今日", "考试", "成绩", "考研"), Tab.available(hasKaoyan = true).map { it.label })
    }

    @Test
    fun currentBuildAndSyncTargets() {
        assertEquals(KaoyanFeature.hasKaoyan, Tab.KAOYAN in Tab.available())
        assertEquals(Target.EXAMS, Tab.EXAMS.syncTarget)
        assertEquals("exam", Target.EXAMS.key)
        assertEquals(QzEndpoints.BASE + "kwgl/kscx_ksxx", QzEndpoints.defaultUrl(Target.EXAMS))
        assertEquals(listOf("课表", "考试安排", "成绩"), Target.entries.map { it.label })
    }
}
