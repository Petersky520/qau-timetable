package cn.edu.qau.timetable.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.edu.qau.timetable.core.SilenceMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** Start/restore alarms share a component; requestCode identifies each scheduled time. */
class SilenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                synchronized(SilenceAlarms.lock) { handleAlarm(appContext, intent) }
                ClassNotification.refreshIfShowing(appContext)
            } catch (e: Exception) {
                android.util.Log.w("SilenceReceiver", "Could not handle silence alarm", e)
            } finally {
                result.finish()
            }
        }
    }

    private fun handleAlarm(context: Context, intent: Intent) {
        if (intent.hasExtra(EXTRA_CODE)) {
            val code = intent.getIntExtra(EXTRA_CODE, 0)
            if (code !in SilenceAlarms.codes(context)) return // canceled after broadcast dispatch
            SilenceAlarms.cancel(context, listOf(code))
        }
        if (intent.getStringExtra(EXTRA_KIND) == KIND_RESTORE) {
            val until = RingerModeController.silencedUntil(context)
            if (until == null || System.currentTimeMillis() >= until) RingerModeController.restore(context)
            return
        }

        RingerModeController.clearPending(context)
        if (RingerModeController.isActive(context)) return
        val until = intent.getLongExtra(EXTRA_UNTIL, 0L).takeIf { it > 0L }
        if (until != null && System.currentTimeMillis() >= until) return
        val mode = SilenceMode.fromName(intent.getStringExtra(EXTRA_MODE))
        if (until != null) {
            val end = Instant.ofEpochMilli(until).atZone(ZoneId.systemDefault()).toLocalDateTime()
            val code = SilencePlan.codeOf(end.toLocalDate(), end.toLocalTime())
            if (code !in SilenceAlarms.codes(context) && !SilenceAlarms.schedule(context, end, mode, restore = true)) return
        }
        RingerModeController.silence(context, mode, untilMillis = until)
    }

    companion object {
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_UNTIL = "until"
        private const val EXTRA_CODE = "code"
        private const val KIND_SILENCE = "silence"
        private const val KIND_RESTORE = "restore"

        fun intentFor(context: Context, restore: Boolean, mode: SilenceMode, untilMillis: Long? = null, code: Int? = null): Intent =
            Intent(context, SilenceReceiver::class.java).apply {
                putExtra(EXTRA_KIND, if (restore) KIND_RESTORE else KIND_SILENCE)
                putExtra(EXTRA_MODE, mode.name)
                untilMillis?.let { putExtra(EXTRA_UNTIL, it) }
                code?.let { putExtra(EXTRA_CODE, it) }
            }
    }
}
