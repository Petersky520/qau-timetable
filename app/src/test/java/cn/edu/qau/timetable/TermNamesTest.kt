package cn.edu.qau.timetable

import cn.edu.qau.timetable.core.TermNames
import cn.edu.qau.timetable.data.qz.QzTermScript
import cn.edu.qau.timetable.data.repo.TimetableRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TermNamesTest {

    @Test
    fun `规范化学期代码与中文标签`() {
        assertEquals("2025-2026-1", TermNames.normalize("2025-2026-1"))
        assertEquals("2025-2026-2", TermNames.normalize("2025–2026—2"))
        assertEquals("2024-2025-1", TermNames.normalize("2024-2025学年第一学期"))
        assertEquals("2024-2025-2", TermNames.normalize("2024-2025 学年 第 二 学期"))
        assertEquals("2024-2025-2", TermNames.normalize("2024-2025学年第二学期（学生）"))
        assertEquals("2024-2025-3", TermNames.normalize("2024-2025学年第三学期"))
        assertEquals("2023-2024-2", TermNames.normalize("选项：2023-2024-2"))
    }

    @Test
    fun `只保留当前学期及以后的学期`() {
        val cutoff = "2025-2026-2"
        val all = listOf("2023-2024-1", "2024-2025-2", "2025-2026-1", "2025-2026-2", "2026-2027-1")
        assertEquals(
            listOf("2025-2026-2", "2026-2027-1"),
            all.filter { TermNames.isCurrentOrAfter(it, cutoff) },
        )
        assertEquals("2025-2026-2", TermNames.currentByDate(java.time.LocalDate.of(2026, 3, 1)))
        assertEquals("2025-2026-1", TermNames.currentByDate(java.time.LocalDate.of(2026, 1, 15)))
        assertEquals("2026-2027-1", TermNames.currentByDate(java.time.LocalDate.of(2026, 9, 1)))
        assertEquals(cutoff, listOf(cutoff, "2025-2026-2").minByOrNull { TermNames.sortKey(it) ?: Int.MAX_VALUE })
        assertEquals("2026-2027-2", TermNames.nextTermOf("2026-2027-1"))
        assertEquals("2027-2028-1", TermNames.nextTermOf("2026-2027-2"))
        assertNull(TermNames.nextTermOf("abc"))
    }

    @Test
    fun `不完整学年或日期不误判为学期`() {
        assertNull(TermNames.normalize(null))
        assertNull(TermNames.normalize(""))
        assertNull(TermNames.normalize("2024-2025"))
        assertNull(TermNames.normalize("2024-2025-12"))
    }

    @Test
    fun `多学期导入后激活学期选择优先级`() {
        val names = listOf("2025-2026-2", "2025-2026-1", "2024-2025-2")
        assertEquals("2024-2025-2", TimetableRepository.chooseActiveAfterMultiImport(names, "2024-2025-2", "2025-2026-2", "2025-2026-1"))
        assertEquals("2025-2026-2", TimetableRepository.chooseActiveAfterMultiImport(names, "2023-2024-1", "2025-2026-2", "2025-2026-1"))
        assertEquals("2025-2026-1", TimetableRepository.chooseActiveAfterMultiImport(names, null, null, "2025-2026-1"))
        assertEquals("2025-2026-2", TimetableRepository.chooseActiveAfterMultiImport(names, null, null, "2026-2027-1"))
        assertNull(TimetableRepository.chooseActiveAfterMultiImport(emptyList(), "2025-2026-2", null, "2025-2026-2"))
    }

    @Test
    fun `JS 参数拼装与回调解码往返一致`() {
        val json = QzTermScript.jsonObject(
            mapOf(
                "name" to "2025-2026-1",
                "value" to "value-\"1\"\\x\n",
                "extra" to mapOf("k" to "中文\"引号\"\t"),
            ),
        )
        val wrapped = QzTermScript.quoteString(json)
        assertEquals(json, QzTermScript.unwrapEvalResult(wrapped))
        val startJs = QzTermScript.buildFetchStartCall("term_0_x\"1", "{\"name\":\"2026-2027-2\"}")
        assertTrue(startJs.contains("window.__qauJobs"))
        val pollJs = QzTermScript.buildJobPollCall("term_0_x\"1")
        assertTrue(pollJs.contains("term_0_x\\\"1"))
        assertEquals(null, QzTermScript.unwrapEvalResult("null"))
        assertEquals("plain", QzTermScript.unwrapEvalResult("plain"))
    }
}
