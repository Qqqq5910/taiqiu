package com.apk.claw.android.model

/**
 * 媒体下载进度事件数据类
 *
 * @param url 下载的链接（用作唯一标识）
 * @param progress 下载百分比 (0 - 100)
 * @param bytesDownloaded 已下载的字节数
 * @param totalBytes 总字节数 (若服务器未返回，则为 -1)
 * @param isFinished 是否下载完成
 * @param errorMsg 错误信息（若下载失败非空）
 */
data class DownloadProgressEvent(
    val url: String,
    val progress: Int,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val isFinished: Boolean = false,
    val errorMsg: String? = null
)
