package cn.edu.qau.timetable.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.qau.timetable.data.model.ExamEntity

@Composable
fun ExamsScreen(vm: MainViewModel, onSync: () -> Unit, modifier: Modifier = Modifier) {
    val exams = vm.exams.collectAsStateWithLifecycle().value
    if (exams == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (exams.isEmpty()) {
        ExpressiveEmptyState(
            "暂无考试安排", "登录教务系统，同步本学期的考试时间、考场和座位号。",
            modifier, Icons.AutoMirrored.Outlined.Assignment, onSync,
        )
        return
    }

    val term by vm.activeTerm.collectAsStateWithLifecycle()
    val today = rememberLocalDate().toString()
    val byDate = remember(exams) { exams.groupBy { it.date } }
    val nextDate = byDate.keys.firstOrNull { it >= today }
    val summary = when (nextDate) {
        today -> "今天有 ${byDate.getValue(today).size} 场考试"
        null -> if ("" in byDate) "还有考试日期待定" else "已同步的考试日期均已过去"
        else -> "下个考试日 · $nextDate"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "summary") {
            ExpressiveIntro(
                eyebrow = term?.name.orEmpty().ifBlank { "本学期" },
                title = "共 ${exams.size} 场考试",
                subtitle = summary,
                icon = Icons.AutoMirrored.Outlined.Assignment,
            )
        }
        byDate.forEach { (date, dayExams) ->
            item(key = "date-$date") {
                SectionLabel(when (date) {
                    "" -> "日期待定"
                    today -> "今天 · $date"
                    else -> date
                })
            }
            items(dayExams, key = { it.id }) { exam -> ExamCard(exam) }
        }
    }
}

@Composable
private fun ExamCard(exam: ExamEntity) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(exam.course, style = MaterialTheme.typography.titleMedium)
            Text(
                exam.time.ifBlank { "时间待定" },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            val room = exam.room.ifBlank { "考场待定" }
            val seat = if (exam.seat.isBlank()) "" else " · 座位号 ${exam.seat}"
            Text(room + seat, style = MaterialTheme.typography.bodyMedium)
            if (exam.note.isNotBlank()) {
                Text(exam.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
