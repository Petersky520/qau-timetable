package cn.edu.qau.timetable.notify

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class ClassSilenceAction(val label: String, val cancelsSilence: Boolean) {
    SILENCE("上课静音", false),
    CANCEL_SCHEDULED("取消静音", true),
    RESTORE("恢复铃声", true),
}

internal data class ClassNotificationRender(val body: String, val action: ClassSilenceAction)

private val notificationTimeFormat = DateTimeFormatter.ofPattern("HH:mm")

internal fun renderClassNotification(
    detail: String,
    active: Boolean,
    untilMillis: Long?,
    pendingStartMillis: Long?,
    pendingEndMillis: Long?,
    nowMillis: Long,
    zone: ZoneId,
): ClassNotificationRender {
    fun time(millis: Long): String = notificationTimeFormat.format(Instant.ofEpochMilli(millis).atZone(zone))

    return when {
        active -> {
            val status = untilMillis?.let { "已静音，${time(it)} 恢复" } ?: "已静音"
            ClassNotificationRender("$detail　·　$status", ClassSilenceAction.RESTORE)
        }
        pendingStartMillis != null && pendingEndMillis != null &&
            pendingEndMillis > pendingStartMillis && nowMillis < pendingEndMillis ->
            ClassNotificationRender(
                "$detail　·　将在 ${time(pendingStartMillis)} 静音，${time(pendingEndMillis)} 恢复",
                ClassSilenceAction.CANCEL_SCHEDULED,
            )
        else -> ClassNotificationRender(detail, ClassSilenceAction.SILENCE)
    }
}
