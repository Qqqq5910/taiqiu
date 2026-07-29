package com.apk.claw.android.core

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.service.ClawAccessibilityService
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

object SemanticActionEngine {
    private const val TAG = "SemanticActionEngine"

    data class UiElement(
        val className: String,
        val text: String,
        val desc: String,
        val bounds: Rect,
        val clickable: Boolean,
        val id: String = ""
    )

    /**
     * Parses DOM XML or OCR XML structure into a list of UiElements.
     */
    fun parseXml(xml: String): List<UiElement> {
        val result = mutableListOf<UiElement>()
        try {
            val factory = DocumentBuilderFactory.newInstance()
            val builder = factory.newDocumentBuilder()
            val doc = builder.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
            doc.documentElement.normalize()

            val nodeList = doc.getElementsByTagName("*")
            for (i in 0 until nodeList.length) {
                val node = nodeList.item(i)
                if (node.nodeType == Node.ELEMENT_NODE) {
                    val element = node as Element
                    val tagName = element.tagName
                    if (tagName == "node" || tagName == "text") {
                        val className = element.getAttribute("class").takeIf { it.isNotEmpty() } ?: "unknown"
                        val text = if (tagName == "text") element.textContent else element.getAttribute("text")
                        val desc = element.getAttribute("desc")
                        val id = element.getAttribute("id")
                        val clickable = element.getAttribute("clickable") == "true"
                        val boundsStr = element.getAttribute("bounds")
                        val bounds = parseBounds(boundsStr)
                        if (bounds != null) {
                            result.add(UiElement(className, text, desc, bounds, clickable, id))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse XML structure", e)
        }
        Log.d(TAG, "parseXml: parsed ${result.size} elements")
        result.forEach {
            Log.d(TAG, "  Element: text=\"${it.text}\" desc=\"${it.desc}\" id=\"${it.id}\" class=\"${it.className}\" bounds=${it.bounds} click=${it.clickable}")
        }
        return result
    }

    private fun parseBounds(boundsStr: String?): Rect? {
        if (boundsStr.isNullOrEmpty()) return null
        try {
            val parts = boundsStr.replace("[", "").replace("]", ",").split(",")
            val numbers = parts.filter { it.isNotEmpty() }.map { it.toInt() }
            if (numbers.size >= 4) {
                return Rect(numbers[0], numbers[1], numbers[2], numbers[3])
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse bounds: $boundsStr")
        }
        return null
    }

    /**
     * Locate a real AccessibilityNodeInfo node corresponding to the parsed UiElement.
     */
    fun findNodeForElement(service: ClawAccessibilityService, element: UiElement): AccessibilityNodeInfo? {
        if (element.id.isNotEmpty()) {
            val nodes = service.findNodesById(element.id)
            for (node in nodes) {
                val b = Rect()
                node.getBoundsInScreen(b)
                if (b == element.bounds) {
                    nodes.filter { it != node }.forEach { it.recycle() }
                    return node
                }
                node.recycle()
            }
        }

        val root = service.getRootWithPrefetch() ?: return null
        val nodeStack = java.util.ArrayDeque<AccessibilityNodeInfo>()
        nodeStack.addFirst(root)

        while (nodeStack.isNotEmpty()) {
            val node = nodeStack.pollFirst() ?: continue
            val b = Rect()
            node.getBoundsInScreen(b)

            if (node.className?.toString() == element.className && b == element.bounds) {
                while (nodeStack.isNotEmpty()) {
                    nodeStack.pollFirst()?.recycle()
                }
                if (node != root) {
                    root.recycle()
                }
                return node
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child != null) {
                    nodeStack.addFirst(child)
                }
            }

            if (node != root) {
                node.recycle()
            }
        }
        root.recycle()
        return null
    }

    /**
     * Builds a flat-node XML string from the current A11Y tree.
     *
     * Format compatible with [parseXml]:
     * ```
     * <nodes>
     *   <node class="..." text="..." desc="..." id="..." clickable="true|false"
     *         bounds="[l,t][r,b]"/>
     * </nodes>
     * ```
     *
     * This replaces the removed `ClawAccessibilityService.getStableScreenStructure()`.
     * The `useOcr` parameter is kept for call-site compatibility but the OCR path
     * is not implemented here; use [UniversalPageHandler] directly for OCR.
     */
    private fun getScreenXml(
        service: ClawAccessibilityService,
        @Suppress("UNUSED_PARAMETER") useOcr: Boolean? = null,
    ): String? {
        val root = service.getRootWithPrefetch() ?: return null
        val screenRect = service.getScreenRect(root)
        val sb = StringBuilder("<nodes>\n")
        try {
            service.traverseScreenDFS(root, screenRect, 500) { node, bounds, _ ->
                val rawText = node.text?.toString()?.trim() ?: ""
                val rawDesc = node.contentDescription?.toString()?.trim() ?: ""
                val rawId   = node.viewIdResourceName ?: ""
                val cls     = node.className?.toString() ?: ""
                val click   = node.isClickable
                val b       = "[${bounds.left},${bounds.top}][${bounds.right},${bounds.bottom}]"

                if (rawText.isNotEmpty() || rawDesc.isNotEmpty() || click) {
                    val text = escapeXmlAttr(rawText)
                    val desc = escapeXmlAttr(rawDesc)
                    val id   = escapeXmlAttr(rawId)
                    sb.append("  <node class=\"${escapeXmlAttr(cls)}\" text=\"$text\" desc=\"$desc\"")
                    sb.append(" id=\"$id\" clickable=\"$click\" bounds=\"$b\"/>\n")
                }
                true
            }
        } finally {
            try { root.recycle() } catch (_: Exception) {}
        }
        sb.append("</nodes>")
        return sb.toString()
    }

    private fun escapeXmlAttr(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    // ── Action Helpers ────────────────────────────────────────────────────────

    /**
     * Click a visible element by text or description (exact matching first, partial matching second).
     */
    fun clickText(text: String, useOcrOverride: Boolean? = null): Boolean {
        val service = ClawAccessibilityService.getInstance() ?: return false
        val xml = getScreenXml(service, useOcrOverride) ?: return false
        val elements = parseXml(xml)

        val exactMatch   = elements.firstOrNull { it.text == text || it.desc == text }
        val partialMatch = if (exactMatch == null) {
            elements.firstOrNull { it.text.contains(text) || it.desc.contains(text) }
        } else null

        val target = exactMatch ?: partialMatch ?: return false.also {
            Log.w(TAG, "clickText: '$text' not found on screen")
        }

        val cx = target.bounds.centerX()
        val cy = target.bounds.centerY()
        Log.i(TAG, "clickText: '$text' -> click position ($cx, $cy), bounds=${target.bounds}")
        return service.performTap(cx, cy)
    }

    /**
     * Input text into an editable element matching hintOrLabel.
     */
    fun inputText(hintOrLabel: String, content: String): Boolean {
        val service = ClawAccessibilityService.getInstance() ?: return false
        val xml = getScreenXml(service, false) ?: return false // DOM is preferred for input fields
        val elements = parseXml(xml)

        val inputElement = elements.firstOrNull {
            (it.className.contains("EditText") || it.className.contains("Input") || it.id.contains("input")) &&
            (it.text.contains(hintOrLabel) || it.desc.contains(hintOrLabel) || it.id.contains(hintOrLabel))
        } ?: elements.firstOrNull {
            it.text.contains(hintOrLabel) || it.desc.contains(hintOrLabel)
        } ?: return false.also {
            Log.w(TAG, "inputText: input field matching '$hintOrLabel' not found")
        }

        val node = findNodeForElement(service, inputElement) ?: return false.also {
            Log.w(TAG, "inputText: real accessibility node not found for element")
        }

        return try {
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            Thread.sleep(300)
            val ok = service.setNodeText(node, content)
            Log.i(TAG, "inputText in '${inputElement.text}/${inputElement.id}' success=$ok")
            ok
        } finally {
            node.recycle()
        }
    }

    // ── Navigation Helpers ───────────────────────────────────────────────────

    fun hasBottomNav(elements: List<UiElement>, screenH: Int): Boolean {
        return elements.any { it.text == "首页" && it.bounds.centerY() > screenH * 0.85 } &&
               elements.any { it.text == "我" && it.bounds.centerY() > screenH * 0.85 }
    }

    fun isOnHomePage(elements: List<UiElement>, screenH: Int): Boolean {
        return elements.any { it.text == "推荐" && it.bounds.centerY() < screenH * 0.15 }
    }

    fun isRecommendActive(elements: List<UiElement>, screenH: Int): Boolean {
        return elements.any {
            it.text == "推荐" && it.bounds.centerY() < screenH * 0.15 && it.desc.contains("已选中")
        }
    }

    fun isInCardMode(elements: List<UiElement>): Boolean {
        return elements.any { it.id.contains("c1f") || it.className.contains("RecyclerView") }
    }

    /**
     * Navigate to the Douyin core homepage/feed.
     */
    fun navigateHome(): Boolean = navigateToTab("首页")

    /**
     * Navigate to a core bottom tab.
     */
    fun navigateToTab(tabName: String): Boolean {
        val service = ClawAccessibilityService.getInstance() ?: return false
        val screenH = service.getScreenHeight()
        var backCount = 0
        val maxBacks = 20

        Log.i(TAG, "navigateToTab: Starting navigation to '$tabName'")

        while (backCount < maxBacks) {
            val xml = getScreenXml(service, false) ?: return false
            val elements = parseXml(xml)

            // Handle publish discard dialog
            val discardBtn = elements.firstOrNull {
                it.text.contains("不保存") || it.text.contains("返回") || it.desc.contains("不保存")
            }
            if (discardBtn != null) {
                Log.i(TAG, "navigateToTab: Discard dialog detected, clicking '${discardBtn.text}'")
                service.performTap(discardBtn.bounds.centerX(), discardBtn.bounds.centerY())
                Thread.sleep(800)
                continue
            }

            if (hasBottomNav(elements, screenH)) {
                Log.i(TAG, "navigateToTab: Bottom navigation bar visible")
                break
            }

            Log.i(TAG, "navigateToTab: Back press #${backCount + 1}")
            service.pressBack()
            Thread.sleep(800)
            backCount++
        }

        var xml = getScreenXml(service, false) ?: return false
        var elements = parseXml(xml)

        // Click target bottom tab
        val tab = elements.firstOrNull { it.text == tabName && it.bounds.centerY() > screenH * 0.85 }
        if (tab != null) {
            Log.i(TAG, "navigateToTab: Clicking Bottom '$tabName' Tab")
            service.performTap(tab.bounds.centerX(), tab.bounds.centerY())
            Thread.sleep(800)
        }

        // Special handling for homepage recommendation feed activation and card mode
        if (tabName == "首页") {
            xml = getScreenXml(service, false) ?: return false
            elements = parseXml(xml)

            if (!isRecommendActive(elements, screenH)) {
                val recommendTab = elements.firstOrNull { it.text == "推荐" && it.bounds.centerY() < screenH * 0.15 }
                if (recommendTab != null) {
                    Log.i(TAG, "navigateToTab: Clicking Top '推荐' Tab")
                    service.performTap(recommendTab.bounds.centerX(), recommendTab.bounds.centerY())
                    Thread.sleep(800)
                }
            }

            xml = getScreenXml(service, false) ?: return false
            elements = parseXml(xml)
            if (isInCardMode(elements)) {
                val homeTab = elements.firstOrNull { it.text == "首页" && it.bounds.centerY() > screenH * 0.85 }
                if (homeTab != null) {
                    Log.i(TAG, "navigateToTab: In card mode, clicking Bottom '首页' Tab to exit")
                    service.performTap(homeTab.bounds.centerX(), homeTab.bounds.centerY())
                    Thread.sleep(800)
                }
            }
        }

        Log.i(TAG, "navigateToTab: Navigation finished successfully")
        return true
    }

    /**
     * Attempts to find and click buttons commonly used to dismiss popups or dialogs.
     * If no such buttons are found, performs pressBack().
     */
    fun dismissDialogsOrUnknownPages(): Boolean {
        val service = ClawAccessibilityService.getInstance() ?: return false
        val xml = getScreenXml(service, false) ?: return false
        val elements = parseXml(xml)

        val dismissTexts = listOf(
            "我知道了", "以后再说", "取消", "允许", "不保存", "暂不", "确定", "同意",
            "关闭", "知道了", "跳过", "去开启", "始终允许", "仅在使用中允许"
        )

        for (dismissText in dismissTexts) {
            val target = elements.firstOrNull {
                it.text == dismissText || it.desc == dismissText ||
                it.text.contains(dismissText) || it.desc.contains(dismissText)
            }
            if (target != null) {
                val cx = target.bounds.centerX()
                val cy = target.bounds.centerY()
                Log.i(TAG, "dismissDialogsOrUnknownPages: Found dismiss button '$dismissText' at ($cx, $cy), clicking it")
                if (service.performTap(cx, cy)) {
                    Thread.sleep(1000)
                    return true
                }
            }
        }

        Log.i(TAG, "dismissDialogsOrUnknownPages: No dismiss buttons found, performing pressBack()")
        service.pressBack()
        Thread.sleep(1000)
        return true
    }
}
