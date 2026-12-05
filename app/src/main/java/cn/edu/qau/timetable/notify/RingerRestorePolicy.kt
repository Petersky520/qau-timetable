package cn.edu.qau.timetable.notify

/** Decisions shared by the Android adapter and JVM tests. */
internal object RingerRestorePolicy {
    // Android's stable ringer-mode values; no Android dependency in this policy.
    const val SILENT = 0
    const val NORMAL = 2

    fun shouldRestore(
        currentMode: Int?, targetMode: Int, appliedMode: Int?,
        appDndStillApplied: Boolean, force: Boolean,
    ): Boolean = force || currentMode == targetMode ||
        (currentMode != null && currentMode == appliedMode) ||
        // DND alone is not evidence of a mode change if we have a successful readback.
        (appliedMode == null && currentMode != null && currentMode != NORMAL && appDndStillApplied)

    fun filterToRestore(
        previousFilter: Int?, currentFilter: Int?, targetMode: Int,
        filterChanged: Boolean, force: Boolean, hasPolicyAccess: Boolean,
    ): Int? = previousFilter?.takeIf {
        hasPolicyAccess && currentFilter != null && currentFilter != it &&
            (filterChanged || targetMode == SILENT || force)
    }

    fun shouldUnmute(previousMode: Int, muted: Boolean): Boolean =
        previousMode == NORMAL && muted

    fun volumeToRestore(
        previousMode: Int, previousVolume: Int?, currentMode: Int?, currentVolume: Int?,
    ): Int? = previousVolume?.takeIf {
        previousMode == NORMAL && it > 0 &&
            (currentVolume == 0 || (currentMode != null && currentMode != NORMAL))
    }

    fun shouldRetryNormal(previousMode: Int, currentMode: Int?): Boolean =
        previousMode == NORMAL && currentMode != null && currentMode != NORMAL
}
