package cn.edu.qau.timetable

import cn.edu.qau.timetable.data.qz.QzEndpoints.Target
import cn.edu.qau.timetable.ui.MoreFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationContractTest {
    @Test
    fun bottomBarHasThreeTabs() {
        assertEquals(listOf("课表", "今日", "更多"), Tab.available().map { it.label })
    }

    @Test
    fun moreFeaturesIncludeStudyModules() {
        assertEquals(
            listOf("考试", "成绩", "考研"),
            MoreFeature.available().map { it.label },
        )
    }

    @Test
    fun syncTargetsMatch() {
        assertTrue(MoreFeature.EXAMS in MoreFeature.available())
        assertTrue(MoreFeature.GRADES in MoreFeature.available())
        assertTrue(MoreFeature.KAOYAN in MoreFeature.available())
        assertEquals(listOf("课表", "考试安排", "成绩"), Target.entries.map { it.label })
    }
}
