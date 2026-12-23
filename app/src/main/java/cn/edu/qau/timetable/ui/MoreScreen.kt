package cn.edu.qau.timetable.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import cn.edu.qau.timetable.core.GradeRecord
import cn.edu.qau.timetable.core.GradeSummary
import cn.edu.qau.timetable.domain.ExamSchedule
import cn.edu.qau.timetable.ui.motion.rememberEntranceWindow
import cn.edu.qau.timetable.ui.motion.staggeredAppear

enum class MoreFeature(
    val label: String,
    val icon: ImageVector,
) {
    EXAMS("考试", Icons.AutoMirrored.Outlined.Assignment),
    GRADES("成绩", Icons.Outlined.School),
    KAOYAN("考研", Icons.Outlined.AutoStories),
    ;

    companion object {
        fun available(): List<MoreFeature> = entries.toList()
    }
}

@Composable
fun MoreScreen(
    vm: MainViewModel,
    onOpenFeature: (MoreFeature) -> Unit,
    modifier: Modifier = Modifier,
) {
    val exams by vm.exams.collectAsState()
    val grades by vm.grades.collectAsState()
    val today = rememberLocalDate()
    val features = remember { MoreFeature.available() }

    val examSubtitle = remember(exams, today) {
        if (exams.isEmpty()) {
            "同步教务查看考试时间与考场安排"
        } else {
            val summary = ExamSchedule.organize(
                items = exams,
                today = today,
                courseOf = { it.course },
                dateOf = { it.date },
                timeOf = { it.time },
                roomOf = { it.room },
                seatOf = { it.seat },
                noteOf = { it.note },
            )
            "${summary.headline} · ${summary.subtitle}"
        }
    }

    val gradeSubtitle = remember(grades) {
        if (grades.isEmpty()) {
            "同步成绩查看学分、绩点与学期明细"
        } else {
            val stats = GradeSummary.of(grades.map { GradeRecord(it.credit, it.score, it.gpa) })
            val gpaText = if (stats.hasGpa) "平均绩点 ${String.format("%.3f", stats.gpa)}" else "共 ${stats.courseCount} 门"
            "$gpaText · 已获 ${String.format("%.1f", stats.earnedCredit)} 学分"
        }
    }

    val entrance = rememberEntranceWindow(features.size + 1)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "intro") {
            ExpressiveIntro(
                eyebrow = "青小农工具箱",
                title = "更多功能",
                subtitle = "考试、成绩与考研工具，一站直达。",
                icon = Icons.Outlined.Widgets,
                modifier = Modifier.staggeredAppear(0, animate = entrance),
            )
        }

        item(key = "section-study") {
            SectionLabel("学业与备考", "考试日程、成绩统计与考研工具")
        }

        item(key = "feature-exams") {
            MoreFeatureCard(
                title = MoreFeature.EXAMS.label,
                subtitle = examSubtitle,
                icon = MoreFeature.EXAMS.icon,
                containerTint = MaterialTheme.colorScheme.secondaryContainer,
                iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = { onOpenFeature(MoreFeature.EXAMS) },
                modifier = Modifier.staggeredAppear(1, animate = entrance),
            )
        }

        item(key = "feature-grades") {
            MoreFeatureCard(
                title = MoreFeature.GRADES.label,
                subtitle = gradeSubtitle,
                icon = MoreFeature.GRADES.icon,
                containerTint = MaterialTheme.colorScheme.primaryContainer,
                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                onClick = { onOpenFeature(MoreFeature.GRADES) },
                modifier = Modifier.staggeredAppear(2, animate = entrance),
            )
        }

        item(key = "feature-kaoyan") {
            MoreFeatureCard(
                title = MoreFeature.KAOYAN.label,
                subtitle = "选校推荐、论文检索、备考资料与 AI 搜索",
                icon = MoreFeature.KAOYAN.icon,
                containerTint = MaterialTheme.colorScheme.tertiaryContainer,
                iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                onClick = { onOpenFeature(MoreFeature.KAOYAN) },
                modifier = Modifier.staggeredAppear(3, animate = entrance),
            )
        }
    }
}

@Composable
private fun MoreFeatureCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    containerTint: Color,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier.size(52.dp),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 10.dp, bottomEnd = 20.dp, bottomStart = 10.dp),
                color = containerTint,
                contentColor = iconTint,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(26.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
