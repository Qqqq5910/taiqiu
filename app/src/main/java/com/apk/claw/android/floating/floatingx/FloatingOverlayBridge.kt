package com.apk.claw.android.floating.floatingx

import com.apk.claw.android.floating.model.FloatingOverlayResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

object FloatingOverlayBridge {

    private val mutex = Mutex()
    private val pending = LinkedHashMap<String, CompletableDeferred<FloatingOverlayResult>>()

    suspend fun register(overlayId: String) {
        val cancelledRequests = mutex.withLock {
            val snapshot = pending.toMap()
            pending.clear()
            pending[overlayId] = CompletableDeferred()
            snapshot
        }
        cancelledRequests.forEach { (pendingOverlayId, deferred) ->
            deferred.complete(FloatingOverlayResult.cancelled(pendingOverlayId))
        }
    }

    suspend fun awaitResult(overlayId: String, timeoutMs: Long): FloatingOverlayResult {
        val deferred = mutex.withLock { pending[overlayId] }
            ?: return FloatingOverlayResult.cancelled(overlayId)
        val result = withTimeoutOrNull(timeoutMs.coerceAtLeast(1L)) {
            deferred.await()
        } ?: FloatingOverlayResult.timeout(overlayId)
        mutex.withLock {
            if (pending[overlayId] === deferred) {
                pending.remove(overlayId)
            }
        }
        return result
    }

    suspend fun resolve(overlayId: String, result: FloatingOverlayResult): Boolean {
        val deferred = mutex.withLock { pending[overlayId] } ?: return false
        return deferred.complete(result)
    }

    suspend fun cancel(overlayId: String): Boolean {
        val deferred = mutex.withLock { pending.remove(overlayId) } ?: return false
        return deferred.complete(FloatingOverlayResult.cancelled(overlayId))
    }

    suspend fun cancelAll() {
        val requests = mutex.withLock {
            val snapshot = pending.toMap()
            pending.clear()
            snapshot
        }
        requests.forEach { (overlayId, deferred) ->
            deferred.complete(FloatingOverlayResult.cancelled(overlayId))
        }
    }

    suspend fun hasPending(overlayId: String): Boolean = mutex.withLock {
        pending.containsKey(overlayId)
    }
}
