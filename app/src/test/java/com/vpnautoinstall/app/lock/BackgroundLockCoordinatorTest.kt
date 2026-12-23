package com.vpnautoinstall.app.lock

import com.vpnautoinstall.app.ui.vultr.VpsDestroyGuard
import com.vpnautoinstall.core.model.VaultSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class BackgroundLockCoordinatorTest {
    private class Timer(val deadline: Long, val action: () -> Unit) {
        val job = Job()
    }

    private var now = 0L
    private val timers = mutableListOf<Timer>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val lock = LockController { now }
    private val gate = IdentityConfirmationGate()
    private val coordinator = BackgroundLockCoordinator(lock, gate, { now }) { delay, action ->
        Timer(now + delay, action).also { timers.add(it) }.job
    }

    @Before fun setUp() {
        scope.launch { gate.pending.collect(coordinator::onIdentityChanged) }
        lock.configure(VaultSettings(autoLockSeconds = 0))
        coordinator.onStart()
        lock.onAuthenticationSucceeded()
    }

    @After fun tearDown() = scope.cancel()

    private fun prompt() = scope.async(start = CoroutineStart.UNDISPATCHED) { gate.confirm("Delete", "server") }

    private fun advanceBy(millis: Long) {
        now += millis
        timers.filter { it.deadline <= now && it.job.isActive }.forEach {
            it.job.complete()
            it.action()
        }
    }

    @Test fun ordinaryStopLocksImmediately() {
        coordinator.onStop()
        assertTrue(lock.isLocked.value)
    }

    @Test fun credentialRoundTripAllowsVerifiedDestroyWithoutUnlockingAgain() = runBlocking {
        val result = prompt()
        val id = checkNotNull(gate.pending.value).id
        coordinator.onStop()
        advanceBy(59_999)
        assertFalse(lock.isLocked.value)
        coordinator.onStart()
        gate.deliver(id, IdentityResult.Verified)
        assertEquals(IdentityResult.Verified, result.await())
        advanceBy(60_000)
        lock.requireAccess()
        assertTrue(VpsDestroyGuard.canExecute("server", "server", "id", "id", !lock.isLocked.value))
    }

    @Test fun completionBeforeForegroundLocksImmediately() {
        prompt()
        coordinator.onStop()
        gate.deliver(checkNotNull(gate.pending.value).id, IdentityResult.Verified)
        assertTrue(lock.isLocked.value)
    }

    @Test fun backgroundCancellationRestoresConfiguredTimeout() {
        lock.configure(VaultSettings(autoLockSeconds = 30))
        prompt()
        coordinator.onStop()
        advanceBy(45_000)
        gate.cancelPending()
        advanceBy(29_999)
        assertFalse(lock.isLocked.value)
        advanceBy(1)
        assertTrue(lock.isLocked.value)
    }

    @Test fun abandonedPromptIsCancelledAtGraceLimit() = runBlocking {
        val result = prompt()
        coordinator.onStop()
        advanceBy(59_999)
        assertNotNull(gate.pending.value)
        advanceBy(1)
        assertNull(gate.pending.value)
        assertTrue(lock.isLocked.value)
        assertEquals(IdentityResult.Cancelled, result.await())
    }

    @Test fun overduePromptCannotSurviveDeviceSleep() {
        lock.configure(VaultSettings(autoLockSeconds = 30))
        prompt()
        coordinator.onStop()
        now += 90_001 // elapsed time advanced without dispatching timers
        coordinator.onStart()
        assertNull(gate.pending.value)
        assertTrue(lock.isLocked.value)
    }

    @Test fun lateGraceTimerOnlySchedulesTheRemainingTimeout() {
        lock.configure(VaultSettings(autoLockSeconds = 30))
        prompt()
        coordinator.onStop()
        advanceBy(80_000)
        assertNull(gate.pending.value)
        advanceBy(9_999)
        assertFalse(lock.isLocked.value)
        advanceBy(1)
        assertTrue(lock.isLocked.value)
    }

    @Test fun foregroundChecksOriginalDeadlineEvenIfBothTimersSlept() {
        lock.configure(VaultSettings(autoLockSeconds = 30))
        prompt()
        coordinator.onStop()
        advanceBy(80_000)
        now += 10_000
        coordinator.onStart()
        assertTrue(lock.isLocked.value)
    }

    @Test fun manualLockIsNeverDeferredOrReversedByVerification() {
        prompt()
        coordinator.onStop()
        lock.lockNow()
        assertTrue(lock.isLocked.value)
        coordinator.onStart()
        gate.deliver(checkNotNull(gate.pending.value).id, IdentityResult.Verified)
        assertTrue(lock.isLocked.value)
    }
}
