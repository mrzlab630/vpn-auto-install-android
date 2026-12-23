package com.vpnautoinstall.app.lock

import com.vpnautoinstall.core.model.VaultSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LockControllerTest {
    private var now = 100L
    private val lock = LockController { now }

    @Test fun startsLockedAndManualLockRevokesUiAccess() {
        assertTrue(lock.isLocked.value)
        assertThrows(IllegalStateException::class.java) { lock.acquireServiceLease() }
        lock.onAuthenticationSucceeded()
        lock.requireAccess()
        assertFalse(lock.isLocked.value)
        lock.lockNow()
        assertThrows(IllegalStateException::class.java) { lock.requireAccess() }
        assertTrue(lock.isLocked.value)
    }

    @Test fun lockedVaultRequiresAValidLeaseAndReportsTypedDenial() {
        assertThrows(VaultLockedException::class.java) { lock.requireAccess() }
        lock.onAuthenticationSucceeded()
        val lease = lock.acquireServiceLease()
        lock.lockNow()
        lock.requireAccess(lease)
        lease.close()
        assertThrows(VaultLockedException::class.java) { lock.requireAccess(lease) }
        assertThrows(VaultLockedException::class.java) { lock.acquireServiceLease() }
    }

    @Test fun immediateLockIgnoresStaleAuthenticationWhileBackgrounded() {
        lock.onAuthenticationSucceeded()
        assertNull(lock.onBackground())
        lock.onAuthenticationSucceeded()
        lock.onForeground()
        assertTrue(lock.isLocked.value)
    }

    @Test fun shortAbsenceDoesNotCountTowardNextTimeout() {
        lock.configure(VaultSettings(autoLockSeconds = 30))
        lock.onAuthenticationSucceeded()
        assertEquals(30_000L, lock.onBackground())
        assertThrows(IllegalStateException::class.java) { lock.requireAccess() }
        now += 29_999
        lock.onForeground()
        lock.requireAccess()
        lock.onBackground()
        now += 30_000
        lock.onForeground()
        assertTrue(lock.isLocked.value)
    }

    @Test fun timerCanExpireWhileStillInBackground() {
        lock.configure(VaultSettings(autoLockSeconds = 60))
        lock.onAuthenticationSucceeded()
        lock.onBackground()
        now += 60_000
        lock.expireIfNeeded()
        assertTrue(lock.isLocked.value)
        lock.onForeground()
        assertTrue(lock.isLocked.value)
    }

    @Test fun leaseSurvivesUiLockButCannotUnlockOrAuthorizeAnotherController() {
        lock.onAuthenticationSucceeded()
        val lease = lock.acquireServiceLease()
        val second = lock.acquireServiceLease()
        lock.onBackground()
        lock.requireAccess(lease)
        assertTrue(lock.isLocked.value)
        assertThrows(IllegalStateException::class.java) { lock.requireAccess() }
        assertThrows(IllegalStateException::class.java) { lock.acquireServiceLease() }
        assertThrows(IllegalStateException::class.java) { LockController { now }.requireAccess(lease) }
        lease.close()
        assertThrows(IllegalStateException::class.java) { lock.requireAccess(lease) }
        lock.requireAccess(second)
        second.close()
        lock.onForeground()
        lock.onAuthenticationSucceeded()
        assertThrows(IllegalStateException::class.java) { lock.requireAccess(second) }
    }
}
