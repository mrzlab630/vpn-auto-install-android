package com.vpnautoinstall.app.lock

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class IdentityError { LOCKOUT, LOCKOUT_PERMANENT, NO_HARDWARE, UNAVAILABLE, TIMEOUT, UNKNOWN }

sealed interface IdentityResult {
    data object Verified : IdentityResult
    data object Cancelled : IdentityResult
    data class Failed(val error: IdentityError) : IdentityResult
}

class IdentityConfirmationGate {
    data class Request(val id: Long, val title: String, val subtitle: String)

    private val lock = Any()
    private var lastId = 0L
    private val current = MutableStateFlow<Request?>(null)
    val pending = current.asStateFlow()
    private var response: CompletableDeferred<IdentityResult>? = null

    suspend fun confirm(title: String, subtitle: String): IdentityResult {
        val deferred = CompletableDeferred<IdentityResult>()
        val request = synchronized(lock) {
            val next = Request(++lastId, title, subtitle)
            finish(IdentityResult.Cancelled)
            // Completing a waiter on Main.immediate may synchronously start a newer request.
            if (next.id == lastId) {
                response = deferred
                current.value = next
            } else {
                deferred.complete(IdentityResult.Cancelled)
            }
            next
        }
        try {
            return deferred.await()
        } finally {
            deliver(request.id, IdentityResult.Cancelled)
        }
    }

    fun deliver(id: Long, result: IdentityResult) = synchronized(lock) {
        if (current.value?.id == id) finish(result)
    }

    fun cancelPending() = synchronized(lock) { finish(IdentityResult.Cancelled) }

    private fun finish(result: IdentityResult) {
        val deferred = response ?: return
        response = null
        current.value = null
        deferred.complete(result)
    }
}
