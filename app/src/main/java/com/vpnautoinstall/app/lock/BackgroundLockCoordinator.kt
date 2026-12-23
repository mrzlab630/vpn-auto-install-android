package com.vpnautoinstall.app.lock

import com.vpnautoinstall.app.config.AppConfig.Lock.IDENTITY_GRACE_MS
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
    private var deferredLockAt: Long? = null
    private var timer: Job? = null

    fun onStop() {
        if (backgrounded) return
        backgrounded = true
        if (identityGate.pending.value == null) {
            startBackgroundLock()
        } else {
            // The system credential activity can temporarily hide the entire process.
            graceStartedAt = elapsedMillis()
            timer = schedule(IDENTITY_GRACE_MS) { expireGrace() }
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
        if (since != null && elapsedMillis() - since >= IDENTITY_GRACE_MS) expireGrace()
        deferredLockAt?.let { if (elapsedMillis() >= it) lock.lockNow() }
        backgrounded = false
        graceStartedAt = null
        deferredLockAt = null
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
        val now = elapsedMillis()
        if (since != null && now > since + IDENTITY_GRACE_MS) {
            // A late grace callback must not restart the entire timeout after sleep.
            val deadline = since + IDENTITY_GRACE_MS + timeout
            deferredLockAt = deadline
            if (now >= deadline) lock.lockNow() else timer = schedule(deadline - now, lock::lockNow)
        } else {
            timer = schedule(timeout, lock::expireIfNeeded)
        }
    }
}
