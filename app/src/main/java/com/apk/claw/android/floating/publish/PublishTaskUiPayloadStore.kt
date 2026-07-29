package com.apk.claw.android.floating.publish

object PublishTaskUiPayloadStore {
    private const val ACTIVE_TASK_KEY = "active_publish_task"
    private val payloads = linkedMapOf<String, MutableMap<String, Any>>()

    @Synchronized
    fun merge(
        taskKey: String?,
        params: Map<String, Any>,
    ) {
        val resolvedKey = taskKey.normalizeTaskKey()
        mergeInto(resolvedKey, params)
        if (resolvedKey != ACTIVE_TASK_KEY) {
            mergeInto(ACTIVE_TASK_KEY, params)
        }
    }

    @Synchronized
    fun snapshot(taskKey: String?): Map<String, Any> {
        val resolvedKey = taskKey.normalizeTaskKey()
        return payloads[resolvedKey]?.toMap().orEmpty()
    }

    @Synchronized
    fun mergeForDisplay(
        taskKey: String?,
        currentParams: Map<String, Any>,
    ): Map<String, Any> {
        val resolvedKey = taskKey.normalizeTaskKey()
        val savedParams = payloads[resolvedKey].orEmpty()
        return linkedMapOf<String, Any>().apply {
            putAll(savedParams)
            putAll(currentParams)
        }
    }

    @Synchronized
    fun hasPayload(taskKey: String?): Boolean {
        val resolvedKey = taskKey.normalizeTaskKey()
        return payloads.containsKey(resolvedKey)
    }

    @Synchronized
    fun clear(taskKey: String?) {
        payloads.remove(taskKey.normalizeTaskKey())
    }

    @Synchronized
    fun clearAll() {
        payloads.clear()
    }

    fun resolveTaskKey(
        explicitTaskId: String?,
        metadataJson: String?,
        overlayId: String? = null,
    ): String {
        explicitTaskId?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        metadataJson?.let(::taskIdFromMetadataJson)?.let { return it }
        overlayId?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return ACTIVE_TASK_KEY
    }

    private fun String?.normalizeTaskKey(): String {
        return this?.trim()?.takeIf { it.isNotEmpty() } ?: ACTIVE_TASK_KEY
    }

    private fun mergeInto(taskKey: String, params: Map<String, Any>) {
        val target = payloads.getOrPut(taskKey) { linkedMapOf() }
        params.forEach { (key, value) ->
            target[key] = value
        }
    }

    private fun taskIdFromMetadataJson(metadataJson: String): String? {
        return Regex("\"task_id\"\\s*:\\s*\"([^\"]+)\"")
            .find(metadataJson)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }
}
