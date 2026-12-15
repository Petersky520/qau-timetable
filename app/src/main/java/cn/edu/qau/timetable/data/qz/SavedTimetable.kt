package cn.edu.qau.timetable.data.qz

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.InputStream

/** 文件选择器提供的静态教务网页。只解析本地内容，不在登录用的 WebView 中打开文件。 */
internal object SavedTimetable {
    private const val MAX_BYTES = 3 * 1024 * 1024
    private const val MAX_ROWS = 100
    private const val MAX_COLUMNS = 32
    private val hidden = Regex("""display\s*:\s*none""", RegexOption.IGNORE_CASE)

    fun read(input: InputStream): QzPayload {
        val bytes = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(bytes.size() + count <= MAX_BYTES) { "课表网页不能超过 3 MB。" }
            bytes.write(buffer, 0, count)
        }
        val doc = Jsoup.parse(bytes.toByteArray().inputStream(), null, "")
        doc.select("script,style,noscript,[hidden]").remove()
        doc.select("[style]").filter { hidden.containsMatchIn(it.attr("style")) }.forEach { it.remove() }
        val table = doc.select("table").firstOrNull { candidate ->
            candidate.select("tr").any { row ->
                row.closest("table") == candidate && QzTableParser.hasWeekdays(row.children().map { it.text() })
            }
        } ?: return QzPayload(false, error = "未找到课表，请选择教务系统「学期课表」保存的 HTML 网页。")

        val rows = table.select("tr").filter { it.closest("table") == table }
        require(rows.size <= MAX_ROWS) { "课表行数过多。" }
        val cells = List(rows.size) { arrayOfNulls<String>(MAX_COLUMNS) }
        val spans = List(rows.size) { MutableList(MAX_COLUMNS) { 0 } }
        rows.forEachIndexed { r, row ->
            var c = 0
            for (cell in row.children()) {
                if (cell.normalName() !in listOf("td", "th")) continue
                while (c < MAX_COLUMNS && cells[r][c] != null) c++
                val width = cell.attr("colspan").toIntOrNull() ?: 1
                val height = cell.attr("rowspan").toIntOrNull() ?: 1
                require(width in 1..(MAX_COLUMNS - c) && height in 1..(rows.size - r)) { "课表单元格跨度异常。" }
                val text = cellText(cell)
                for (i in r until r + height) {
                    for (j in c until c + width) cells[i][j] = text
                }
                spans[r][c] = height
                c += width
            }
        }
        return QzPayload(
            ok = true, kind = QzEndpoints.Target.TIMETABLE.key,
            rows = cells.map { row -> row.map { it.orEmpty() } }, rowspans = spans,
        )
    }

    private fun cellText(cell: Element): String {
        for (tag in cell.select("[title]")) {
            val key = tag.attr("title")
            if (key.contains("周") || key.contains("教室") || key.contains("老师") || key.contains("教师")) {
                tag.text("\n" + key + QzTableParser.TITLE_SEP + tag.text() + "\n")
            }
        }
        return cell.wholeText().replace('\u00a0', ' ').trim()
    }
}
