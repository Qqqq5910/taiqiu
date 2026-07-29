package com.apk.claw.android.floating.floatingx

import com.apk.claw.android.floating.model.FloatingOverlayResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingOverlayBridgeTest {

    @Test
    fun awaitResult_returnsResolvedResult_andClearsPendingRequest() = runTest {
        val overlayId = "overlay_test_resolve"
        FloatingOverlayBridge.register(overlayId)

        val deferred = async {
            FloatingOverlayBridge.awaitResult(overlayId, timeoutMs = 1_000)
        }
        assertTrue(FloatingOverlayBridge.hasPending(overlayId))

        FloatingOverlayBridge.resolve(
            overlayId,
            FloatingOverlayResult(
                overlayId = overlayId,
                result = "confirmed",
                source = "primary",
                metadataJson = "{\"task\":\"demo\"}",
            ),
        )

        val result = deferred.await()
        assertEquals("confirmed", result.result)
        assertEquals("primary", result.source)
        assertEquals("{\"task\":\"demo\"}", result.metadataJson)
        assertFalse(FloatingOverlayBridge.hasPending(overlayId))
    }

    @Test
    fun awaitResult_returnsTimeout_andClearsPendingRequest() = runTest {
        val overlayId = "overlay_test_timeout"
        FloatingOverlayBridge.register(overlayId)

        val deferred = async {
            FloatingOverlayBridge.awaitResult(overlayId, timeoutMs = 100)
        }
        advanceTimeBy(101)

        val result = deferred.await()
        assertEquals(overlayId, result.overlayId)
        assertEquals("timeout", result.result)
        assertEquals("timeout", result.source)
        assertFalse(FloatingOverlayBridge.hasPending(overlayId))
    }

    @Test
    fun register_cancelsExistingPendingRequestForSingleOverlayMode() = runTest {
        val overlayId = "overlay_test_replace"
        FloatingOverlayBridge.register(overlayId)
        val first = async { FloatingOverlayBridge.awaitResult(overlayId, timeoutMs = 1_000) }
        runCurrent()

        FloatingOverlayBridge.register(overlayId)

        val result = first.await()
        assertEquals("cancelled", result.result)
        assertEquals("cancel", result.source)
        assertTrue(FloatingOverlayBridge.hasPending(overlayId))
        FloatingOverlayBridge.cancelAll()
    }
}
