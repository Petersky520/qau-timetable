package cn.edu.qau.timetable.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingerRestorePolicyTest {
    private val policy = RingerRestorePolicy
    private val silent = RingerRestorePolicy.SILENT
    private val vibrate = 1
    private val normal = RingerRestorePolicy.NORMAL
    private val all = 1
    private val priority = 2

    @Test fun forceIgnoresCurrentMode() {
        assertTrue(policy.shouldRestore(normal, silent, silent, false, force = true))
        assertTrue(policy.shouldRestore(null, silent, silent, false, force = true))
        assertFalse(policy.shouldRestore(null, silent, silent, false, force = false))
    }

    @Test fun restoreAcceptsTargetOrSystemRewrittenMode() {
        assertTrue(policy.shouldRestore(silent, silent, vibrate, false, false))
        assertTrue(policy.shouldRestore(vibrate, silent, vibrate, false, false))
    }

    @Test fun dndFallbackRequiresMissingReadbackAndPreservesManualChanges() {
        assertTrue(policy.shouldRestore(vibrate, silent, null, true, false))
        assertFalse(policy.shouldRestore(vibrate, silent, silent, true, false))
        assertFalse(policy.shouldRestore(vibrate, silent, silent, false, false))
        assertFalse(policy.shouldRestore(normal, silent, silent, true, false))
    }

    @Test fun restoresDndFilterForChangedFilterSilentTargetOrForce() {
        assertEquals(all, policy.filterToRestore(all, priority, vibrate, true, false, true))
        assertEquals(all, policy.filterToRestore(all, priority, silent, false, false, true))
        assertEquals(all, policy.filterToRestore(all, priority, vibrate, false, true, true))
        assertNull(policy.filterToRestore(all, priority, vibrate, false, false, true))
        assertNull(policy.filterToRestore(all, priority, silent, true, true, false))
        assertNull(policy.filterToRestore(all, all, silent, true, true, true))
        assertNull(policy.filterToRestore(null, priority, silent, true, true, true))
    }

    @Test fun repairsVolumeAndModeOnlyWhenRestoringNormal() {
        assertTrue(policy.shouldUnmute(normal, muted = true))
        assertFalse(policy.shouldUnmute(normal, muted = false))
        assertFalse(policy.shouldUnmute(vibrate, muted = true))
        assertEquals(4, policy.volumeToRestore(normal, 4, normal, 0))
        assertEquals(4, policy.volumeToRestore(normal, 4, vibrate, 2))
        assertNull(policy.volumeToRestore(normal, 4, normal, 2))
        assertNull(policy.volumeToRestore(normal, 0, normal, 0))
        assertNull(policy.volumeToRestore(vibrate, 4, silent, 0))
        assertTrue(policy.shouldRetryNormal(normal, vibrate))
        assertFalse(policy.shouldRetryNormal(normal, normal))
    }
}
