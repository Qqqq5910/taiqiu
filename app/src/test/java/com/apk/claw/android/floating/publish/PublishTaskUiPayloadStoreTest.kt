package com.apk.claw.android.floating.publish

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PublishTaskUiPayloadStoreTest {

    @Before
    fun setUp() {
        PublishTaskUiPayloadStore.clearAll()
    }

    @Test
    fun mergeAndSnapshot_preservesVideoFieldsByTaskKey() {
        PublishTaskUiPayloadStore.merge(
            taskKey = "task-1",
            params = mapOf(
                "video_uri" to "https://example.com/video.mp4",
                "duration_text" to "00:15",
                "size_text" to "8M",
                "title" to "原标题",
            ),
        )
        PublishTaskUiPayloadStore.merge(
            taskKey = "task-1",
            params = mapOf(
                "description" to "发布失败时的描述",
            ),
        )

        val snapshot = PublishTaskUiPayloadStore.snapshot("task-1")

        assertEquals("https://example.com/video.mp4", snapshot["video_uri"])
        assertEquals("00:15", snapshot["duration_text"])
        assertEquals("8M", snapshot["size_text"])
        assertEquals("原标题", snapshot["title"])
        assertEquals("发布失败时的描述", snapshot["description"])
    }

    @Test
    fun mergeForTerminalFailure_preservesSavedVideoDataAndLetsCurrentStatusWin() {
        PublishTaskUiPayloadStore.merge(
            taskKey = "task-1",
            params = mapOf(
                "template" to "publish_task",
                "stage" to "task_triggered",
                "video_uri" to "https://example.com/video.mp4",
                "duration_text" to "00:15",
                "size_text" to "8M",
                "title" to "原标题",
            ),
        )

        val merged = PublishTaskUiPayloadStore.mergeForDisplay(
            taskKey = "task-1",
            currentParams = mapOf(
                "template" to "publish_task",
                "stage" to "publish_failed",
                "title" to "失败标题",
                "description" to "检测失败",
            ),
        )

        assertEquals("https://example.com/video.mp4", merged["video_uri"])
        assertEquals("00:15", merged["duration_text"])
        assertEquals("8M", merged["size_text"])
        assertEquals("失败标题", merged["title"])
        assertEquals("检测失败", merged["description"])
        assertEquals("publish_failed", merged["stage"])
    }

    @Test
    fun activeFallbackLetsVerifyResultRecoverVideoWhenTaskIdIsNotPassedAgain() {
        PublishTaskUiPayloadStore.merge(
            taskKey = "task-1",
            params = mapOf(
                "video_uri" to "https://example.com/video.mp4",
                "duration_text" to "00:15",
                "size_text" to "8M",
                "task_id" to "task-1",
            ),
        )

        val merged = PublishTaskUiPayloadStore.mergeForDisplay(
            taskKey = null,
            currentParams = mapOf(
                "template" to "publish_task",
                "stage" to "publish_success",
                "description" to "验证成功",
            ),
        )

        assertEquals("https://example.com/video.mp4", merged["video_uri"])
        assertEquals("00:15", merged["duration_text"])
        assertEquals("8M", merged["size_text"])
        assertEquals("publish_success", merged["stage"])
        assertEquals("验证成功", merged["description"])
    }

    @Test
    fun clearAll_removesPayloadWhenOverlayResetsToIdle() {
        PublishTaskUiPayloadStore.merge(
            taskKey = "task-1",
            params = mapOf("video_uri" to "https://example.com/video.mp4"),
        )

        assertTrue(PublishTaskUiPayloadStore.snapshot("task-1").isNotEmpty())

        PublishTaskUiPayloadStore.clearAll()

        assertTrue(PublishTaskUiPayloadStore.snapshot("task-1").isEmpty())
        assertFalse(PublishTaskUiPayloadStore.hasPayload("task-1"))
    }
}
