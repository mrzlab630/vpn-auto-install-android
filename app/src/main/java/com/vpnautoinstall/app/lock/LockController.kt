package com.vpnautoinstall.app.lock

import com.vpnautoinstall.core.model.VaultSettings
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-local gate. Only a successful system authentication may open the UI. */
class LockController(private val elapsedMillis: () -> Long) {
    private val locked = MutableStateFlow(true)
    val isLocked = locked.asStateFlow()
    private var backgroundSince: Long? = null
    private var timeoutMillis = 0L

    @Synchronized
    fun configure(settings: VaultSettings) {
        timeoutMillis = settings.autoLockSeconds * 1_000L
        expireIfNeeded()
    }

    @Synchronized
    internal fun onAuthenticationSucceeded() {
        if (backgroundSince == null) locked.value = false
    }

    @Synchronized
    fun lockNow() {
        locked.value = true
    }

    /** Returns the delay for a process-lifecycle timer, or null if already locked. */
    @Synchronized
    fun onBackground(): Long? {
        if (backgroundSince == null) backgroundSince = elapsedMillis()
        expireIfNeeded()
        return if (locked.value) null else timeoutMillis
    }

    @Synchronized
    fun expireIfNeeded() {
        val since = backgroundSince ?: return
        if (elapsedMillis() - since >= timeoutMillis) lockNow()
    }

    @Synchronized
    fun onForeground() {
        // Check the monotonic clock too: the timer may have slept with the device.
        expireIfNeeded()
        backgroundSince = null
    }

    @Synchronized
    fun acquireServiceLease(): ServiceLease {
        requireAccess()
        return Lease(this)
    }

    @Synchronized
    internal fun requireAccess(lease: ServiceLease? = null) {
        expireIfNeeded()
        val allowed = if (lease == null) {
            !locked.value && backgroundSince == null
        } else {
            lease is Lease && lease.validFor(this)
        }
        if (!allowed) throw VaultLockedException()
    }

    /** Independent of UI lock state; close from the owning service's finally block. */
    sealed interface ServiceLease : Closeable

    private class Lease(private val owner: LockController) : ServiceLease {
        private val closed = AtomicBoolean()
        fun validFor(controller: LockController) = owner === controller && !closed.get()
        override fun close() { closed.set(true) }
    }
}
