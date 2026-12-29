package cn.edu.qau.timetable.core

import java.time.LocalDate

/**
 * 学期名规范化。
 *
 * 教务页面里同一个学期有多种写法：
 *   - 下拉框 value / URL 参数 `xnxq01id`："2025-2026-1"
 *   - 下拉框显示文本 / 页面标题："2025-2026学年第一学期"、"2025-2026 第一学期"
 *
 * 数据库存储和去重统一用 `"yyyy-yyyy-1"` 形式，避免同一个学期因为写法不同
 * 在 `terms` 表里建出两行、各存一半课表。
 */
object TermNames {

    private val DASH_FORM = Regex("""(\d{4})\s*[-–—－]\s*(\d{4})\s*[-–—－]\s*([1-3])(?!\d)""")
    private val LABEL_FORM = Regex(
        """(\d{4})\s*[-–—－]\s*(\d{4})\s*学年?\s*第?\s*([一二两三123])\s*学期""",
    )

    /** 提取并规范化出 `"2025-2026-1"`；无法识别时返回 null。 */
    fun normalize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
        DASH_FORM.find(s)?.let { m ->
            return "${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}"
        }
        LABEL_FORM.find(s)?.let { m ->
            val term = when (m.groupValues[3]) {
                "一", "1" -> "1"
                "二", "2" -> "2"
                else -> "3"
            }
            return "${m.groupValues[1]}-${m.groupValues[2]}-$term"
        }
        return null
    }

    /** 按今天日期推算的当前学期代码（8–1 月为秋季 `1`，2–7 月为春季 `2`）。 */
    fun currentByDate(today: LocalDate = LocalDate.now()): String {
        val y = today.year
        val m = today.monthValue
        return if (m in 8..12 || m == 1) {
            val start = if (m == 1) y - 1 else y
            "$start-${start + 1}-1"
        } else {
            val start = y - 1
            "$start-${start + 1}-2"
        }
    }

    /** 排序键：形如 `202601`（2026-2027-1）；非法输入返回 null。 */
    fun sortKey(termName: String?): Int? {
        val n = normalize(termName) ?: return null
        val parts = n.split('-')
        return parts[0].toIntOrNull()?.let { it * 10 + (parts[2].toIntOrNull() ?: 0) }
    }

    /** 下一个学期代码：`1`（秋）→ 同年 `2`（春）；`2`/`3` → 下一学年的 `1`（秋）。 */
    fun nextTermOf(name: String?): String? {
        val n = normalize(name) ?: return null
        val parts = n.split('-')
        val y1 = parts[0].toInt()
        return when (parts[2]) {
            "1" -> "$y1-${y1 + 1}-2"
            else -> "${y1 + 1}-${y1 + 2}-1"
        }
    }

    /** [candidate] 是否与 [reference] 同学期或在其之后（比较前先规范化）。 */
    fun isCurrentOrAfter(candidate: String?, reference: String?): Boolean {
        val c = sortKey(candidate) ?: return false
        val r = sortKey(reference) ?: return true
        return c >= r
    }
}
