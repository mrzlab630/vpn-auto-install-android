package com.vpnautoinstall.app.lock

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class IdentityConfirmationGateTest {
    private val gate = IdentityConfirmationGate()

    @Test fun replacementCancelsPreviousAndIgnoresStaleResults() = runBlocking {
        val first = async(start = CoroutineStart.UNDISPATCHED) { gate.confirm("one", "a") }
        val old = checkNotNull(gate.pending.value)
        val second = async(start = CoroutineStart.UNDISPATCHED) { gate.confirm("two", "b") }
        assertEquals(IdentityResult.Cancelled, first.await())
        val current = checkNotNull(gate.pending.value)
        assertTrue(current.id > old.id)
        assertEquals("two", current.title)
        assertEquals("b", current.subtitle)
        gate.deliver(old.id, IdentityResult.Verified)
        gate.deliver(current.id + 1, IdentityResult.Verified)
        assertEquals(current, gate.pending.value)
        val failure = IdentityResult.Failed(IdentityError.LOCKOUT)
        gate.deliver(current.id, failure)
        gate.deliver(current.id, IdentityResult.Verified)
        assertNull(gate.pending.value)
        assertEquals(failure, second.await())
    }

    @Test fun cancellationAndVerificationAreOneShot() = runBlocking {
        val first = async(start = CoroutineStart.UNDISPATCHED) { gate.confirm("one", "a") }
        gate.cancelPending()
        gate.cancelPending()
        assertNull(gate.pending.value)
        assertEquals(IdentityResult.Cancelled, first.await())
        val second = async(start = CoroutineStart.UNDISPATCHED) { gate.confirm("one", "a") }
        gate.deliver(checkNotNull(gate.pending.value).id, IdentityResult.Verified)
        gate.cancelPending()
        assertEquals(IdentityResult.Verified, second.await())
        assertNull(gate.pending.value)
    }

    @Test fun synchronousRetryCannotBeOrphanedBySupersession() = runBlocking {
        val retry = async(Dispatchers.Unconfined) {
            assertEquals(IdentityResult.Cancelled, gate.confirm("first", "a"))
            gate.confirm("retry", "a")
        }
        val replacement = async(start = CoroutineStart.UNDISPATCHED) { gate.confirm("second", "b") }
        val active = checkNotNull(gate.pending.value)
        assertEquals("retry", active.title)
        gate.deliver(active.id, IdentityResult.Verified)
        assertEquals(IdentityResult.Verified, retry.await())
        assertEquals(IdentityResult.Cancelled, replacement.await())
    }

    @Test fun cancelledCallerClearsRequest() = runBlocking {
        val caller = async(start = CoroutineStart.UNDISPATCHED) { gate.confirm("one", "a") }
        caller.cancelAndJoin()
        assertNull(gate.pending.value)
    }
}
