package com.apk.claw.android.tool.impl.mobile;

import android.view.accessibility.AccessibilityNodeInfo;

import com.apk.claw.android.ClawApplication;
import com.apk.claw.android.R;
import com.apk.claw.android.core.PageUtils;
import com.apk.claw.android.service.ClawAccessibilityService;
import com.apk.claw.android.tool.BaseTool;
import com.apk.claw.android.tool.ToolParameter;
import com.apk.claw.android.tool.ToolResult;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ClickByTextTool extends BaseTool {

    @Override
    public String getName() {
        return "click_by_text";
    }

    @Override
    public String getDisplayName() {
        return ClawApplication.Companion.getInstance().getString(R.string.tool_name_click_by_text);
    }

    @Override
    public String getDescriptionEN() {
        return "Find an element by its visible text and click on it. Useful when you know the text label of a button or link.";
    }

    @Override
    public String getDescriptionCN() {
        return "通过可见文本查找元素并点击。适用于已知按钮或链接的文本标签时使用。";
    }

    @Override
    public List<ToolParameter> getParameters() {
        return Collections.singletonList(
                new ToolParameter("text", "string", "The visible text of the element to click", true)
        );
    }

    @Override
    public ToolResult execute(Map<String, Object> params) {
        ClawAccessibilityService service = ClawAccessibilityService.getInstance();
        if (service == null) {
            return ToolResult.error("Accessibility service is not running");
        }
        String text = requireString(params, "text");

        // 基础四件套: findNodesByText → pickVisibleNode → clickNode → recycleNodes
        List<AccessibilityNodeInfo> nodes = service.findNodesByText(text);
        try {
            int screenW = service.getScreenWidth();
            int screenH = service.getScreenHeight();
            if (screenW <= 0) screenW = 1080;
            if (screenH <= 0) screenH = 2400;

            AccessibilityNodeInfo node = PageUtils.INSTANCE.pickVisibleNode(nodes, screenW, screenH);
            if (node == null) {
                return ToolResult.error("No visible element found with text: " + text);
            }
            boolean success = service.clickNode(node);
            return success
                    ? ToolResult.success("Clicked element with text: " + text)
                    : ToolResult.error("Found element but failed to click: " + text);
        } finally {
            ClawAccessibilityService.recycleNodes(nodes);
        }
    }
}
