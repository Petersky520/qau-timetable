package cn.edu.qau.timetable.notify

import android.content.Context
import cn.edu.qau.timetable.core.SilenceMode
import cn.edu.qau.timetable.data.repo.TimetableRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 上课自动静音。
 *
 * 与 [ReminderScheduler] 一样走 AlarmManager，只排未来 7 天，
 * 在开机 / 改设置 / 导入课表后重排 —— 不一次性排几百个闹钟。
 *
 * 每个静音时段排两个闹钟：开始静音、下课还原。
 * 时段由 [SilencePlan] 算出（课间的短间隔会被合并，午休/晚饭不会），
 * 那部分是纯逻辑、有单测覆盖。
 *
 * 通知上那个「上课静音」按钮走的是同一个 [SilencePlan]，
 * 所以"点按钮提前静音"和"到点自动静音"恢复铃声的时刻是一致的。
 */
class SilenceScheduler(
    private val context: Context,
    private val repo: TimetableRepository,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun reschedule() {
        scope.launch {
            runCatching { doReschedule() }
        }
    }

    /** 关掉功能时调用：撤销所有静音闹钟，并把铃声还原回去。 */
    fun stop() {
        scope.launch {
            runCatching {
                synchronized(SilenceAlarms.lock) {
                    cancelAll()
                    RingerModeController.restore(context)
                }
            }
            runCatching { ClassNotification.refreshIfShowing(context) }
        }
    }

    private suspend fun doReschedule() {
        val settings = repo.settingsFlow.first()
        // Keep the active session's restore even if the new timetable has no matching span.
        synchronized(SilenceAlarms.lock) { cancelAll(keepActiveRestore = true) }
        runCatching { ClassNotification.refreshIfShowing(context) }

        // 关掉功能、或用户撤销了「通知策略访问权限」时都不该继续排，
        // 而且要把可能残留的静音还原掉 —— 否则手机会一直哑着。
        //
        // 这两种情况要分开报：一个是用户自己关的，另一个是他不知道要去授权。
        // 「通知策略访问权限」在卸载重装后会被系统撤销，是最容易被误当成 bug 的一种，
        // 所以这里把原因写清楚，设置页会原样显示。
        if (!settings.silenceEnabled) {
            RingerModeController.restore(context)
            ScheduleStatus.save(context, ScheduleStatus.Kind.SILENCE, "静音开关是关的")
            return
        }
        if (!RingerModeController.isGranted(context)) {
            RingerModeController.restore(context)
            ScheduleStatus.save(
                context, ScheduleStatus.Kind.SILENCE,
                "没有「通知策略访问权限」—— 去设置里点「去授予」开一下（重装 App 后要重新授权）",
            )
            return
        }

        val termEntity = repo.activeTermEntity()
        if (termEntity == null) {
            ScheduleStatus.save(context, ScheduleStatus.Kind.SILENCE, "还没有课表：先在「同步」页抓一次")
            return
        }
        // 学期行可能还没填「第 1 周周一」（算不出周次），这时排不了静音
        val term = termEntity.toDomain()
        if (term == null) {
            ScheduleStatus.save(
                context, ScheduleStatus.Kind.SILENCE,
                "第 1 周周一没填对，算不出现在第几周 —— 去「学期」卡里补上",
            )
            return
        }
        val courses = repo.coursesNow(termEntity.id)
        if (courses.isEmpty()) {
            ScheduleStatus.save(context, ScheduleStatus.Kind.SILENCE, "本学期课表是空的")
            return
        }

        val today = LocalDate.now()
        val now = LocalDateTime.now()
        val mode = settings.silenceMode
        val scheduled = ArrayList<Int>()

        synchronized(SilenceAlarms.lock) {
            for (offset in 0..6) {
                val date = today.plusDays(offset.toLong())
                val week = term.weekOf(date)
                if (week <= 0 || week > term.totalWeeks) continue

                val spans = SilencePlan.spansOn(term.campus, courses, date, week, settings.dayOverrides)
                spans.forEach { span ->
                    val startAt = date.atTime(span.start)
                    val endAt = date.atTime(span.end)
                    // 整段都过完了，跳过
                    if (!endAt.isAfter(now)) return@forEach

                    // 静音闹钟只给还没开始的时段排：刚打开开关时不该"突然静音"。
                    if (startAt.isAfter(now)) {
                        scheduleOne(scheduled, startAt, mode, restore = false, endAt = endAt)
                    }
                    // 还原闹钟则**正在进行的时段也要排**。以前这里跟着静音闹钟一起跳过，
                    // 于是任何一次重排（改设置 / 重启 / 重新导入课表）都会把还挂着的还原
                    // 闹钟 cancelAll 掉又没人补上，正在上课的手机就一路哑到下次重排为止。
                    scheduleOne(scheduled, endAt, mode, restore = true)
                }
            }
        }

        // 同 ReminderScheduler：7 天窗口用完后必须有东西续上，见 ChainReceiver。
        runCatching { ChainReceiver.schedule(context) }
        ScheduleStatus.save(
            context, ScheduleStatus.Kind.SILENCE,
            if (scheduled.isEmpty()) {
                "未来 7 天没有可静音的课时（放假、或课都在今天更早的时间）"
            } else {
                "已排 ${scheduled.size} 个静音/还原闹钟（${mode.label}）"
            },
        )
    }

    private fun scheduleOne(
        scheduled: MutableList<Int>,
        at: LocalDateTime,
        mode: SilenceMode,
        restore: Boolean,
        endAt: LocalDateTime? = null,
    ) {
        val code = SilencePlan.codeOf(at.toLocalDate(), at.toLocalTime())
        val pending = RingerModeController.pendingSilence(context)
        if (code == pending?.startCode || code == pending?.endCode) return
        if (SilenceAlarms.schedule(context, at, mode, restore, endAt?.let(SilenceAlarms::millisOf))) {
            scheduled += code
        }
    }

    private fun cancelAll(keepActiveRestore: Boolean = false) {
        RingerModeController.clearPending(context)
        val activeEnd = if (keepActiveRestore) RingerModeController.silencedUntil(context) else null
        val activeCode = activeEnd?.let {
            val end = java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault())
            SilencePlan.codeOf(end.toLocalDate(), end.toLocalTime())
        }
        SilenceAlarms.cancel(context, SilenceAlarms.codes(context).filter { it != activeCode })
    }
}
