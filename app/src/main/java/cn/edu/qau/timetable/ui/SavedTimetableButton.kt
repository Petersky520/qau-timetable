package cn.edu.qau.timetable.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cn.edu.qau.timetable.data.qz.QzPayload
import cn.edu.qau.timetable.data.qz.QzTableParser
import cn.edu.qau.timetable.data.qz.SavedTimetable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class TimetablePreview(val payload: QzPayload, val count: Int, val names: String)

@Composable
internal fun SavedTimetableButton(enabled: Boolean, onImport: (QzPayload) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<TimetablePreview?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        reading = true
        scope.launch {
            try {
                preview = withContext(Dispatchers.IO) {
                    val payload = resolver.openInputStream(uri)?.use(SavedTimetable::read)
                        ?: error("无法打开文件")
                    require(payload.ok) { payload.error }
                    val events = QzTableParser.parseTimetable(payload.rows, payload.rowspans)
                    require(events.isNotEmpty()) { "网页中没有课程，请保存包含完整学期课表的 HTML 文件。" }
                    TimetablePreview(payload, events.size, events.map { it.name }.distinct().take(3).joinToString("、"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = if (e is IllegalArgumentException) e.message else "无法读取文件，请重新选择课表网页。"
            } finally {
                reading = false
            }
        }
    }
    TextButton(
        enabled = enabled && !reading,
        onClick = { picker.launch(arrayOf("text/html", "application/xhtml+xml")) },
    ) { Text(if (reading) "读取中…" else "导入 HTML") }

    val result = preview
    if (result != null || error != null) {
        val close = { preview = null; error = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(if (result != null) "导入本学期课表？" else "无法导入课表") },
            text = {
                if (result == null) Text(error.orEmpty())
                else Text("识别到 ${result.count} 条课程记录，包括${result.names}。导入后会替换本学期课表。")
            },
            confirmButton = {
                TextButton(
                    enabled = result == null || enabled,
                    onClick = {
                        close()
                        if (result != null) onImport(result.payload)
                    },
                ) { Text(if (result != null) "确认导入" else "知道了") }
            },
            dismissButton = { if (result != null) TextButton(onClick = close) { Text("取消") } },
        )
    }
}
