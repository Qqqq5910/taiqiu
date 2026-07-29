package com.apk.claw.android.core

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * ML Kit Text Recognition V2 (Chinese) 端上 OCR 工具。
 *
 * 所有方法均为同步阻塞，必须在后台线程调用。
 * 返回的 [Rect] 坐标是 bitmap 像素坐标，调用方需自行转换为屏幕坐标：
 *   screenX = rect.centerX() * screenW / bitmap.width
 *   screenY = rect.centerY() * screenH / bitmap.height
 */
object MlKitOcrUtils {

    private const val TAG = "MlKitOcr"

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    data class OcrHit(
        val text: String,
        val boundingBox: Rect,
        val confidence: Float,
        val level: MatchLevel
    )

    enum class MatchLevel { ELEMENT, LINE, BLOCK }

    /**
     * 识别 bitmap 中的所有文字，返回 line 级别的结果列表。
     * bitmap 不会被 recycle，由调用方管理。
     */
    fun recognizeText(bitmap: Bitmap, timeoutMs: Long = 5000L): List<OcrHit> {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result: Text = Tasks.await(
                recognizer.process(image), timeoutMs, TimeUnit.MILLISECONDS
            )
            val hits = mutableListOf<OcrHit>()
            for (block in result.textBlocks) {
                for (line in block.lines) {
                    val box = line.boundingBox ?: continue
                    hits.add(OcrHit(line.text, box, line.confidence ?: 0f, MatchLevel.LINE))
                }
            }
            hits
        } catch (e: TimeoutException) {
            Log.w(TAG, "recognizeText timeout after ${timeoutMs}ms")
            emptyList()
        } catch (e: Exception) {
            Log.e(TAG, "recognizeText failed", e)
            emptyList()
        }
    }

    /**
     * 在 bitmap 中查找包含 [targetText] 的文字区域。
     *
     * 匹配策略（优先级从高到低）：
     * 1. Element 级精确匹配：element.text == targetText
     * 2. Line 级子串匹配：line.text.contains(targetText)
     *
     * @return 匹配区域的 bounding box（bitmap 像素坐标），未找到返回 null。
     *         调用方需转换为屏幕坐标后再使用。
     *         bitmap 不会被 recycle，由调用方管理。
     */
    fun findText(bitmap: Bitmap, targetText: String, timeoutMs: Long = 5000L): Rect? {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result: Text = Tasks.await(
                recognizer.process(image), timeoutMs, TimeUnit.MILLISECONDS
            )

            // Round 1: Element-level exact match
            for (block in result.textBlocks) {
                for (line in block.lines) {
                    for (element in line.elements) {
                        if (element.text == targetText && element.boundingBox != null) {
                            Log.d(TAG, "findText '$targetText' -> ELEMENT match: '${element.text}' box=${element.boundingBox}")
                            return element.boundingBox
                        }
                    }
                }
            }

            // Round 2: Line-level substring match
            for (block in result.textBlocks) {
                for (line in block.lines) {
                    if (line.text.contains(targetText) && line.boundingBox != null) {
                        Log.d(TAG, "findText '$targetText' -> LINE match: '${line.text}' box=${line.boundingBox}")
                        return line.boundingBox
                    }
                }
            }

            // Round 3: Block-level concatenation match
            // Lynx 渲染可能将文字拆分到不同 line，但 block.text 会自动拼接所有子 line
            for (block in result.textBlocks) {
                if (block.text.contains(targetText) && block.boundingBox != null) {
                    val prefix = targetText.take(3)
                    for (line in block.lines) {
                        if (line.text.contains(prefix) && line.boundingBox != null) {
                            Log.d(TAG, "findText '$targetText' -> BLOCK concat match via line: '${line.text}' box=${line.boundingBox}")
                            return line.boundingBox
                        }
                    }
                    Log.d(TAG, "findText '$targetText' -> BLOCK concat match (fallback to block box): '${block.text}' box=${block.boundingBox}")
                    return block.boundingBox
                }
            }

            // Round 4: Partial keyword fallback — 尝试匹配前半或后半
            if (targetText.length >= 4) {
                val half = targetText.length / 2
                val front = targetText.substring(0, half + 1)
                val back = targetText.substring(half)
                for (block in result.textBlocks) {
                    for (line in block.lines) {
                        if ((line.text.contains(front) || line.text.contains(back)) && line.boundingBox != null) {
                            Log.d(TAG, "findText '$targetText' -> PARTIAL match: '${line.text}' box=${line.boundingBox}")
                            return line.boundingBox
                        }
                    }
                }
            }

            Log.d(TAG, "findText '$targetText' -> not found in ${result.textBlocks.size} blocks")
            null
        } catch (e: TimeoutException) {
            Log.w(TAG, "findText '$targetText' timeout after ${timeoutMs}ms")
            null
        } catch (e: Exception) {
            Log.e(TAG, "findText '$targetText' failed", e)
            null
        }
    }

    /**
     * 在 bitmap 中查找同时包含所有 [keywords] 的文本行。
     *
     * 与 [findText] 不同，此方法不要求精确匹配完整字符串，
     * 只要某一行文字同时包含所有关键词即命中。
     * 适用于 OCR 可能将中间部分文字误识别的场景（如 "连线申请权限" 被识别为 "连线申靖权限"）。
     *
     * @return 匹配行的 bounding box（bitmap 像素坐标），未找到返回 null。
     */
    fun findTextByKeywords(bitmap: Bitmap, keywords: List<String>, timeoutMs: Long = 5000L): Rect? {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result: Text = Tasks.await(
                recognizer.process(image), timeoutMs, TimeUnit.MILLISECONDS
            )

            for (block in result.textBlocks) {
                for (line in block.lines) {
                    val lineText = line.text
                    val box = line.boundingBox ?: continue
                    if (keywords.all { lineText.contains(it) }) {
                        Log.d(TAG, "findTextByKeywords $keywords -> LINE match: '$lineText' box=$box")
                        return box
                    }
                }
            }

            Log.d(TAG, "findTextByKeywords $keywords -> not found in ${result.textBlocks.size} blocks")
            null
        } catch (e: TimeoutException) {
            Log.w(TAG, "findTextByKeywords timeout after ${timeoutMs}ms")
            null
        } catch (e: Exception) {
            Log.e(TAG, "findTextByKeywords failed", e)
            null
        }
    }

    fun close() {
        try {
            recognizer.close()
        } catch (_: Exception) {
        }
    }
}
