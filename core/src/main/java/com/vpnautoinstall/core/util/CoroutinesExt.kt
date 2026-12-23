package com.vpnautoinstall.core.util

import kotlinx.coroutines.CancellationException

/** Capture recoverable errors without turning structured cancellation into a failure. */
inline fun <T> runCatchingNonCancellation(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}
