package com.vpnautoinstall.app.lock

import kotlinx.coroutines.Job

/** Process lifecycle, identity changes and timers are serialized on the main thread. */
internal class BackgroundLockCoordinator(
    private val lock: LockController,
    private val identityGate: IdentityConfirmationGate,
    private val elapsedMillis: () -> Long,
    private val schedule: (Long, () -> Unit) -> Job,
) {
    private var backgrounded = false
    private var graceStartedAt: Long? = null
    private var timer: Job? = null

    fun onStop() {
        if (backgrounded) return
        backgrounded = true
        if (identityGate.pending.value == null) {
            startBackgroundLock()
        } else {
            // The system credential activity can temporarily hide the entire process.
            graceStartedAt = elapsedMillis()
            timer = schedule(GRACE_MILLIS) { expireGrace() }
        }
    }

    fun onIdentityChanged(request: IdentityConfirmationGate.Request?) {
        if (backgrounded && graceStartedAt != null && request == null) {
            startBackgroundLock()
        }
    }

    fun onStart() {
        // A main-thread delay can sleep with the device. Reject an overdue result
        // before restoring foreground access even if the timer hasn't run yet.
        val since = graceStartedAt
        if (since != null && elapsedMillis() - since >= GRACE_MILLIS) expireGrace()
        backgrounded = false
        graceStartedAt = null
        timer?.cancel()
        timer = null
        lock.onForeground()
    }

    private fun expireGrace() {
        if (graceStartedAt == null) return
        // End the deferral first: cancelPending may synchronously notify onIdentityChanged.
        startBackgroundLock()
        identityGate.cancelPending()
    }

    private fun startBackgroundLock() {
        val since = graceStartedAt
        graceStartedAt = null
        timer?.cancel()
        timer = null
        val timeout = lock.onBackground() ?: return
        if (since != null && elapsedMillis() - since >= GRACE_MILLIS + timeout) {
            // Both the grace period and the configured timeout elapsed during sleep.
            lock.lockNow()
        } else {
            timer = schedule(timeout, lock::expireIfNeeded)
        }
    }

    private companion object {
        const val GRACE_MILLIS = 60_000L
    }
}
