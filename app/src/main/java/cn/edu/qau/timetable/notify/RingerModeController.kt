package cn.edu.qau.timetable.notify

import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import cn.edu.qau.timetable.core.SilenceMode

internal data class PendingSilence(
    val startMillis: Long,
    val endMillis: Long,
    val startCode: Int,
    val endCode: Int,
    val mode: SilenceMode,
)

/** Captures and restores the ringer configuration changed by class silence. */
internal object RingerModeController {
    private const val PREF = "ringer_state"
    private const val KEY_ACTIVE = "active"
    private const val KEY_PREVIOUS = "previous_mode"
    private const val KEY_PREVIOUS_VOLUME = "previous_volume"
    private const val KEY_PREVIOUS_FILTER = "previous_filter"
    private const val KEY_TARGET = "target_mode"
    private const val KEY_APPLIED = "applied_mode"
    private const val KEY_APPLIED_FILTER = "applied_filter"
    private const val KEY_FILTER_CHANGED = "filter_changed"
    private const val KEY_UNTIL = "until"

    private const val KEY_START_MILLIS = "pending_start_millis"
    private const val KEY_END_MILLIS = "pending_end_millis"
    private const val KEY_START_CODE = "pending_start_code"
    private const val KEY_END_CODE = "pending_end_code"
    private const val KEY_MODE = "pending_mode"

    fun savePending(context: Context, pending: PendingSilence) {
        prefs(context).edit()
            .putLong(KEY_START_MILLIS, pending.startMillis)
            .putLong(KEY_END_MILLIS, pending.endMillis)
            .putInt(KEY_START_CODE, pending.startCode)
            .putInt(KEY_END_CODE, pending.endCode)
            .putString(KEY_MODE, pending.mode.name)
            .commit()
    }

    fun pendingSilence(context: Context): PendingSilence? {
        val values = prefs(context).all
        val start = values[KEY_START_MILLIS] as? Long ?: return null
        val end = values[KEY_END_MILLIS] as? Long ?: return null
        val startCode = values[KEY_START_CODE] as? Int ?: return null
        val endCode = values[KEY_END_CODE] as? Int ?: return null
        val mode = SilenceMode.values().firstOrNull { it.name == values[KEY_MODE] } ?: return null
        return PendingSilence(start, end, startCode, endCode, mode)
    }

    fun clearPending(context: Context) {
        prefs(context).edit().removePending().commit()
    }

    fun isGranted(context: Context): Boolean =
        runCatching { notificationManager(context)?.isNotificationPolicyAccessGranted == true }
            .getOrDefault(false)

    fun isActive(context: Context): Boolean = prefs(context).getBoolean(KEY_ACTIVE, false)

    fun silencedUntil(context: Context): Long? =
        if (!isActive(context)) null
        else prefs(context).getLong(KEY_UNTIL, 0L).takeIf { it > 0L }

    /** Leaves an already quieter device alone; records the actual result of a successful write. */
    fun silence(context: Context, mode: SilenceMode, untilMillis: Long? = null): Boolean {
        if (!isGranted(context)) return false
        val am = audioManager(context) ?: return false
        val nm = notificationManager(context)
        val target = when (mode) {
            SilenceMode.SILENT -> AudioManager.RINGER_MODE_SILENT
            SilenceMode.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
        }
        val previous = readMode(am) ?: return false
        if (previous <= target) return false

        val previousVolume = readVolume(am)
        val previousFilter = readFilter(nm)
        if (!runCatching { am.ringerMode = target }.isSuccess) return false
        val applied = readMode(am)
        val appliedFilter = readFilter(nm)

        prefs(context).edit()
            .putBoolean(KEY_ACTIVE, true)
            .putInt(KEY_PREVIOUS, previous)
            .putInt(KEY_PREVIOUS_VOLUME, previousVolume ?: -1)
            .putInt(KEY_PREVIOUS_FILTER, previousFilter ?: NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
            .putInt(KEY_TARGET, target)
            .putInt(KEY_APPLIED, applied ?: -1)
            .putInt(KEY_APPLIED_FILTER, appliedFilter ?: NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
            .putBoolean(KEY_FILTER_CHANGED, previousFilter != null && appliedFilter != null && previousFilter != appliedFilter)
            .putLong(KEY_UNTIL, untilMillis ?: 0L)
            .removePending()
            .commit()
        return true
    }

    /** Restores the active session only. A separately scheduled session remains pending. */
    fun restore(context: Context, force: Boolean = false): Boolean {
        val p = prefs(context)
        if (!p.getBoolean(KEY_ACTIVE, false)) return false
        val previous = p.getInt(KEY_PREVIOUS, AudioManager.RINGER_MODE_NORMAL)
        val applied = p.getInt(KEY_APPLIED, AudioManager.RINGER_MODE_SILENT).takeIf { it >= 0 }
        val target = p.getInt(KEY_TARGET, applied ?: AudioManager.RINGER_MODE_SILENT)
        val previousVolume = p.getInt(KEY_PREVIOUS_VOLUME, -1).takeIf { it >= 0 }
        val previousFilter = p.getInt(KEY_PREVIOUS_FILTER, NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
            .takeIf { it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }
        val appliedFilter = p.getInt(KEY_APPLIED_FILTER, NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
        val filterChanged = p.getBoolean(KEY_FILTER_CHANGED, false)
        val am = audioManager(context)
        val nm = notificationManager(context)
        val currentFilter = readFilter(nm)
        val current = am?.let(::readMode)

        p.edit().remove(KEY_ACTIVE).remove(KEY_PREVIOUS).remove(KEY_PREVIOUS_VOLUME)
            .remove(KEY_PREVIOUS_FILTER).remove(KEY_TARGET).remove(KEY_APPLIED)
            .remove(KEY_APPLIED_FILTER).remove(KEY_FILTER_CHANGED).remove(KEY_UNTIL).commit()

        if (!RingerRestorePolicy.shouldRestore(
                current, target, applied,
                appDndStillApplied = filterChanged && currentFilter == appliedFilter,
                force = force,
            )
        ) return false

        var changed = false
        // DND can block a mode transition; restore its filter before touching audio.
        val filter = RingerRestorePolicy.filterToRestore(
            previousFilter, currentFilter, target, filterChanged, force, nm != null && isGranted(context),
        )
        if (nm != null && filter != null) {
            changed = runCatching { nm.setInterruptionFilter(filter) }.isSuccess
        }
        if (am == null) return changed
        if (readMode(am) != previous && runCatching { am.ringerMode = previous }.isSuccess) changed = true

        if (previous == AudioManager.RINGER_MODE_NORMAL) {
            val ring = AudioManager.STREAM_RING
            val muted = runCatching { am.isStreamMute(ring) }.getOrDefault(false)
            if (RingerRestorePolicy.shouldUnmute(previous, muted) &&
                runCatching { am.adjustStreamVolume(ring, AudioManager.ADJUST_UNMUTE, 0) }.isSuccess
            ) changed = true
            val volume = RingerRestorePolicy.volumeToRestore(previous, previousVolume, readMode(am), readVolume(am))
            if (volume != null && runCatching { am.setStreamVolume(ring, volume, 0) }.isSuccess) changed = true
            if (RingerRestorePolicy.shouldRetryNormal(previous, readMode(am)) &&
                runCatching { am.ringerMode = AudioManager.RINGER_MODE_NORMAL }.isSuccess
            ) changed = true
        }
        return changed
    }

    private fun readMode(am: AudioManager): Int? = runCatching { am.ringerMode }.getOrNull()

    private fun readVolume(am: AudioManager): Int? =
        runCatching { am.getStreamVolume(AudioManager.STREAM_RING) }.getOrNull()

    private fun readFilter(nm: NotificationManager?): Int? =
        runCatching { nm?.currentInterruptionFilter }.getOrNull()
            ?.takeIf { it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }

    private fun notificationManager(context: Context): NotificationManager? =
        runCatching { context.getSystemService(NotificationManager::class.java) }.getOrNull()

    private fun audioManager(context: Context): AudioManager? =
        runCatching { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }.getOrNull()

    private fun SharedPreferences.Editor.removePending(): SharedPreferences.Editor =
        remove(KEY_START_MILLIS).remove(KEY_END_MILLIS).remove(KEY_START_CODE).remove(KEY_END_CODE).remove(KEY_MODE)

    private fun prefs(context: Context) = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}
