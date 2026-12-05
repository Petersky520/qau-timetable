package cn.edu.qau.timetable.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.edu.qau.timetable.QauApp
import cn.edu.qau.timetable.core.Campus
import cn.edu.qau.timetable.core.PeriodTimes
import cn.edu.qau.timetable.core.SilenceMode
import cn.edu.qau.timetable.data.repo.TimetableRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/** Handles the explicit silence/cancel actions attached to a class notification. */
class SilenceActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val spec = ClassNotification.specOf(intent) ?: return
        val appContext = context.applicationContext
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = (appContext as? QauApp)?.container?.repo
                val now = LocalDateTime.now()
                val settings = runCatching { repo?.settingsFlow?.first() }.getOrNull()
                val window = resolveWindow(repo, spec, now, settings?.dayOverrides.orEmpty())
                synchronized(SilenceAlarms.lock) {
                    val action = intent.action ?: if (RingerModeController.isActive(appContext) ||
                        RingerModeController.pendingSilence(appContext)?.let { System.currentTimeMillis() < it.endMillis } == true
                    ) ACTION_CANCEL else ACTION_SILENCE
                    val today = now.toLocalDate()
                    when (action) {
                        ACTION_CANCEL -> cancel(appContext, today, window)
                        ACTION_SILENCE -> settings?.silenceMode?.let {
                            activate(appContext, today, window.plan(LocalDateTime.now().toLocalTime()), it)
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("SilenceActionReceiver", "Could not handle silence action", e)
            } finally {
                try {
                    ClassNotification.post(appContext, spec)
                } finally {
                    result.finish()
                }
            }
        }
    }

    private suspend fun resolveWindow(
        repo: TimetableRepository?, spec: ClassNotification.Spec, now: LocalDateTime,
        overrides: List<cn.edu.qau.timetable.core.DayOverride>,
    ): SilenceActionWindow {
        val today = now.toLocalDate()
        val timetable = runCatching {
            val entity = repo?.activeTermEntity() ?: return@runCatching null
            val term = entity.toDomain() ?: return@runCatching null
            val week = term.weekOf(today)
            if (week !in 1..term.totalWeeks) return@runCatching null
            term.campus to SilencePlan.spansOn(term.campus, repo.coursesNow(entity.id), today, week, overrides)
        }.getOrNull()
        val campus = timetable?.first ?: Campus.fromName(spec.campusLabel)
        return SilenceActionWindow.resolve(
            PeriodTimes.startOf(campus, spec.startPeriod), PeriodTimes.endOf(campus, spec.endPeriod),
            timetable?.second.orEmpty(), now.toLocalTime(),
        )
    }

    private fun activate(context: Context, today: LocalDate, plan: SilenceActionPlan, mode: SilenceMode) {
        if (plan == SilenceActionPlan.AlreadyEnded || RingerModeController.isActive(context)) return
        when (plan) {
            SilenceActionPlan.AlreadyEnded -> Unit
            is SilenceActionPlan.ScheduleForLater -> {
                val startAt = today.atTime(plan.start)
                val endAt = today.atTime(plan.end)
                val endMillis = SilenceAlarms.millisOf(endAt)
                val startCode = SilencePlan.codeOf(today, plan.start)
                val endCode = SilencePlan.codeOf(today, plan.end)
                if (!SilenceAlarms.schedule(context, endAt, mode, restore = true)) return
                if (SilenceAlarms.schedule(context, startAt, mode, restore = false, untilMillis = endMillis)) {
                    RingerModeController.savePending(context, PendingSilence(
                        SilenceAlarms.millisOf(startAt), endMillis, startCode, endCode, mode,
                    ))
                }
            }
            is SilenceActionPlan.SilenceNow -> {
                val endAt = today.atTime(plan.end)
                if (RingerModeController.silence(context, mode, untilMillis = SilenceAlarms.millisOf(endAt)) &&
                    !SilenceAlarms.schedule(context, endAt, mode, restore = true)
                ) RingerModeController.restore(context, force = true)
            }
        }
    }

    private fun cancel(context: Context, today: LocalDate, window: SilenceActionWindow) {
        val pending = RingerModeController.pendingSilence(context)
        RingerModeController.clearPending(context)
        val codes = listOfNotNull(window.start, window.end, window.mergedStart)
            .map { SilencePlan.codeOf(today, it) }.toMutableSet()
        pending?.let { codes.addAll(listOf(it.startCode, it.endCode)) }
        try {
            SilenceAlarms.cancel(context, codes)
        } finally {
            if (RingerModeController.isActive(context)) RingerModeController.restore(context, force = true)
        }
    }

    companion object {
        internal const val ACTION_SILENCE = "cn.edu.qau.timetable.action.SILENCE"
        internal const val ACTION_CANCEL = "cn.edu.qau.timetable.action.CANCEL_SILENCE"

        internal fun intentFor(context: Context, spec: ClassNotification.Spec, action: String): Intent =
            ClassNotification.putSpec(Intent(context, SilenceActionReceiver::class.java).setAction(action), spec)
    }
}
