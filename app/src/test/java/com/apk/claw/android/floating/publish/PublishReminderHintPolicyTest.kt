package com.apk.claw.android.floating.publish

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublishReminderHintPolicyTest {

    @Test
    fun firstPublishReminderForTaskShowsHintAndDelaysButton() {
        val state = PublishReminderHintPolicy.resolve(
            stage = DouYinPublishTaskOverlayStage.PUBLISH_REMINDER,
            hasTrailingHint = true,
            hasShownForTask = false,
            primaryActionInitiallyVisible = false,
            primaryActionRevealDelayMs = 10_000L,
            trailingEmojiInitiallyVisible = true,
        )

        assertFalse(state.primaryActionInitiallyVisible)
        assertEquals(10_000L, state.primaryActionRevealDelayMs)
        assertTrue(state.trailingEmojiInitiallyVisible)
        assertTrue(state.shouldMarkHintShown)
    }

    @Test
    fun sameTaskAfterHintWasShownShowsButtonImmediately() {
        val state = PublishReminderHintPolicy.resolve(
            stage = DouYinPublishTaskOverlayStage.PUBLISH_REMINDER,
            hasTrailingHint = true,
            hasShownForTask = true,
            primaryActionInitiallyVisible = false,
            primaryActionRevealDelayMs = 10_000L,
            trailingEmojiInitiallyVisible = true,
        )

        assertTrue(state.primaryActionInitiallyVisible)
        assertEquals(null, state.primaryActionRevealDelayMs)
        assertFalse(state.trailingEmojiInitiallyVisible)
        assertFalse(state.shouldMarkHintShown)
    }

    @Test
    fun newTaskShowsHintAgain() {
        val shownTaskKeys = mutableSetOf("task-1")
        val taskKey = PublishReminderHintPolicy.resolveTaskKey(
            explicitTaskId = "task-2",
            metadataJson = null,
            overlayId = "same-overlay",
        )

        val state = PublishReminderHintPolicy.resolve(
            stage = DouYinPublishTaskOverlayStage.PUBLISH_REMINDER,
            hasTrailingHint = true,
            hasShownForTask = taskKey in shownTaskKeys,
            primaryActionInitiallyVisible = false,
            primaryActionRevealDelayMs = 10_000L,
            trailingEmojiInitiallyVisible = true,
        )

        assertEquals("task-2", taskKey)
        assertFalse(state.primaryActionInitiallyVisible)
        assertEquals(10_000L, state.primaryActionRevealDelayMs)
        assertTrue(state.trailingEmojiInitiallyVisible)
        assertTrue(state.shouldMarkHintShown)
    }

    @Test
    fun nonPublishReminderDoesNotConsumePublishReminderHint() {
        val state = PublishReminderHintPolicy.resolve(
            stage = DouYinPublishTaskOverlayStage.VERIFICATION_READY,
            hasTrailingHint = true,
            hasShownForTask = false,
            primaryActionInitiallyVisible = true,
            primaryActionRevealDelayMs = null,
            trailingEmojiInitiallyVisible = true,
        )

        assertTrue(state.primaryActionInitiallyVisible)
        assertEquals(null, state.primaryActionRevealDelayMs)
        assertTrue(state.trailingEmojiInitiallyVisible)
        assertFalse(state.shouldMarkHintShown)
    }

    @Test
    fun taskKeyResolverPrefersExplicitTaskIdOverOverlayId() {
        val taskKey = PublishReminderHintPolicy.resolveTaskKey(
            explicitTaskId = "task-1",
            metadataJson = null,
            overlayId = "overlay-1",
        )

        assertEquals("task-1", taskKey)
    }

    @Test
    fun taskKeyResolverReadsTaskIdFromMetadataJson() {
        val taskKey = PublishReminderHintPolicy.resolveTaskKey(
            explicitTaskId = null,
            metadataJson = "{\"task_id\":\"task-1\"}",
            overlayId = "overlay-1",
        )

        assertEquals("task-1", taskKey)
    }

    @Test
    fun taskKeyResolverFallsBackToOverlayId() {
        val taskKey = PublishReminderHintPolicy.resolveTaskKey(
            explicitTaskId = " ",
            metadataJson = "{not-json}",
            overlayId = "overlay-1",
        )

        assertEquals("overlay-1", taskKey)
    }
}
