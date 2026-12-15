package cn.edu.qau.timetable

import cn.edu.qau.timetable.data.qz.QzTableParser
import cn.edu.qau.timetable.data.qz.SavedTimetable
import org.junit.Assert.*
import org.junit.Test

class SavedTimetableTest {
    private val header = "<tr><th>节次</th><th>星期一</th><th>星期二</th><th>星期三</th></tr>"

    @Test fun importsCourseFromSavedPage() {
        val html = """
            <table><tr><td>菜单</td></tr></table>
            <table>$header
            <tr><td>第1节</td><td rowspan="2">
                <div style="display: none">旧数据</div>
                <div>高等数学<br><span title="老师">张三</span><br><span title="周次">1-12周</span><br><span title="教室">A102</span></div>
                <script>document.write('错误数据')</script>
            </td><td colspan="2"></td></tr>
            <tr><td>第2节</td><td></td><td>英语<br>1-8周<br>A201</td></tr></table>
        """.trimIndent()
        val payload = SavedTimetable.read(html.byteInputStream())
        val courses = QzTableParser.parseTimetable(payload.rows, payload.rowspans)
        assertEquals(2, courses.size)
        val math = courses.single { it.name == "高等数学" }
        assertEquals("张三", math.teacher)
        assertEquals("A102", math.room)
        assertEquals(2, math.endPeriod)
        assertEquals((1..12).toSet(), math.pattern.weeks)
        assertEquals(3, courses.single { it.name == "英语" }.dayOfWeek)
    }

    @Test fun refusesErrorAndNonTimetablePages() {
        listOf("<html><h1>403 Forbidden</h1></html>", "<table><tr><td>课程名称</td><td>成绩</td></tr></table>").forEach {
            assertFalse(SavedTimetable.read(it.byteInputStream()).ok)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsExcessiveColspan() {
        SavedTimetable.read("<table>$header<tr><td colspan='9999999'>bad</td></tr></table>".byteInputStream())
    }
}
