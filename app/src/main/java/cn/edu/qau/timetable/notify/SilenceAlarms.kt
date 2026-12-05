package cn.edu.qau.timetable.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import cn.edu.qau.timetable.core.SilenceMode
import java.time.LocalDateTime
import java.time.ZoneId

internal object SilenceAlarms {
    // Serialize notification actions, alarm delivery and scheduler changes within this process.
    val lock = Any()

    fun millisOf(at: LocalDateTime): Long = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun codes(context: Context): List<Int> = ScheduledAlarms.load(context, ScheduledAlarms.KEY_SILENCE)

    fun schedule(context: Context, at: LocalDateTime, mode: SilenceMode, restore: Boolean, untilMillis: Long? = null): Boolean {
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        val code = SilencePlan.codeOf(at.toLocalDate(), at.toLocalTime())
        val pending = PendingIntent.getBroadcast(
            context, code, SilenceReceiver.intentFor(context, restore, mode, untilMillis, code),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val millis = millisOf(at)
        val scheduled = runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending)
            }
        }.recoverCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending) }.isSuccess
        if (scheduled) ScheduledAlarms.save(context, ScheduledAlarms.KEY_SILENCE, (codes(context) + code).distinct())
        return scheduled
    }

    fun cancel(context: Context, codes: Collection<Int>) {
        val am = context.getSystemService(AlarmManager::class.java)
        for (code in codes) {
            // Alarm extras are not part of PendingIntent identity (including older alarms).
            PendingIntent.getBroadcast(context, code, Intent(context, SilenceReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let {
                am?.cancel(it)
                it.cancel()
            }
        }
        ScheduledAlarms.save(context, ScheduledAlarms.KEY_SILENCE, codes(context) - codes.toSet())
    }
}
