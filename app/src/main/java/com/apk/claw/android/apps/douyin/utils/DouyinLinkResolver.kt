package com.apk.claw.android.apps.douyin.utils

import com.apk.claw.android.utils.XLog
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 从各种格式的抖音链接 / 分享口令文本中解析出直播间 room_id。
 *
 * 支持的输入：
 *   - 分享短链  https://v.douyin.com/xxx/
 *   - Web 长链  https://live.douyin.com/{web_id}?...
 *   - 包含上述链接的混合文本（分享口令）
 *
 * 解析流程（链式）：
 *   1. extractUrl  —— 从文本中正则提取第一个抖音 URL
 *   2. resolveShortLink —— 短链 302 → Location header → 提取 room_id
 *      如果 Location 不含 /reflow/{id}，回退到 resolveWebLink
 *   3. resolveWebLink —— GET HTML → 正则提取 roomId
 */
object DouyinLinkResolver {

    private const val TAG = "LinkResolver"

    private val URL_EXTRACT = Regex(
        "https?://(?:v\\.douyin\\.com|live\\.douyin\\.com)/[a-zA-Z0-9_/?=&%\\-.]+",
        RegexOption.IGNORE_CASE
    )

    private val SHORT_LINK = Regex("https?://v\\.douyin\\.com/", RegexOption.IGNORE_CASE)

    private val WEB_LIVE_LINK = Regex("https?://live\\.douyin\\.com/(\\d+)", RegexOption.IGNORE_CASE)

    private val REFLOW_ROOM_ID = Regex("/reflow/(\\d{15,20})")

    private val HTML_ROOM_ID = Regex("""roomId\\?":\\?"(\d{15,20})\\?"""")

    private val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val noRedirectClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 从用户输入中解析直播间 room_id。
     * @param input 纯 URL、混合文本（分享口令）或关键词
     * @return 19 位 room_id 字符串；解析失败返回 null
     */
    fun resolveRoomId(input: String): String? {
        val url = extractUrl(input) ?: return null
        return try {
            when {
                SHORT_LINK.containsMatchIn(url) -> resolveShortLink(url)
                WEB_LIVE_LINK.containsMatchIn(url) -> resolveWebLink(url)
                else -> null
            }
        } catch (e: Exception) {
            XLog.w(TAG, "resolveRoomId 异常: ${e.message}")
            null
        }
    }

    /** 从混合文本中提取第一个抖音相关 URL；无匹配返回 null */
    fun extractUrl(input: String): String? {
        return URL_EXTRACT.find(input)?.value?.trimEnd('/')
    }

    // ── 短链解析 ──────────────────────────────────────────────────────

    private fun resolveShortLink(shortUrl: String): String? {
        val request = Request.Builder()
            .url(shortUrl)
            .header("User-Agent", USER_AGENT)
            .build()

        val response = noRedirectClient.newCall(request).execute()
        val location: String?
        try {
            location = response.header("Location")
        } finally {
            response.close()
        }

        if (location.isNullOrBlank()) return null

        val reflowMatch = REFLOW_ROOM_ID.find(location)
        if (reflowMatch != null) {
            val roomId = reflowMatch.groupValues[1]
            return roomId
        }

        if (WEB_LIVE_LINK.containsMatchIn(location)) {
            return resolveWebLink(location)
        }

        XLog.w(TAG, "Location 格式未识别: ${location.take(120)}")
        return null
    }

    // ── Web 长链解析 ──────────────────────────────────────────────────

    private fun resolveWebLink(webUrl: String): String? {
        val request = Request.Builder()
            .url(webUrl)
            .header("User-Agent", USER_AGENT)
            .build()

        val response = httpClient.newCall(request).execute()
        val body: String?
        try {
            body = response.body?.string()
        } finally {
            response.close()
        }

        if (body.isNullOrEmpty()) return null

        val match = HTML_ROOM_ID.find(body)
        if (match != null) {
            val roomId = match.groupValues[1]
            return roomId
        }
        XLog.w(TAG, "HTML 中未匹配到 roomId (body length=${body.length})")
        return null
    }
}
