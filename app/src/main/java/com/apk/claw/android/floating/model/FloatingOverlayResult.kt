package com.apk.claw.android.floating.model

data class FloatingOverlayResult(
    val overlayId: String,
    val result: String,
    val source: String,
    val metadataJson: String? = null,
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "overlay_id" to overlayId,
        "result" to result,
        "source" to source,
        "metadata_json" to metadataJson,
    )

    companion object {
        fun timeout(overlayId: String): FloatingOverlayResult = FloatingOverlayResult(
            overlayId = overlayId,
            result = "timeout",
            source = "timeout",
        )

        fun cancelled(overlayId: String): FloatingOverlayResult = FloatingOverlayResult(
            overlayId = overlayId,
            result = "cancelled",
            source = "cancel",
        )
    }
}
