package com.apk.claw.android.tool.impl;

import com.apk.claw.android.service.ClawAccessibilityService;
import com.apk.claw.android.tool.BaseTool;
import com.apk.claw.android.tool.ToolParameter;
import com.apk.claw.android.tool.ToolResult;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class PressEnterTool extends BaseTool {

    @Override
    public String getName() {
        return "press_enter";
    }

    @Override
    public String getDisplayName() {
        return "回车/搜索";
    }

    @Override
    public String getDescriptionEN() {
        return "Press the Enter key (KEYCODE_ENTER). Used to submit forms or trigger the 'Search' / 'Done' action on the soft keyboard after inputting text.";
    }

    @Override
    public String getDescriptionCN() {
        return "模拟按下回车键(Enter)。通常用于在使用 input_text 输入内容后，触发软键盘的“搜索”、“确认”或“完成”操作。";
    }

    @Override
    public List<ToolParameter> getParameters() {
        return Collections.emptyList();
    }

    @Override
    public ToolResult execute(Map<String, Object> params) {
        ClawAccessibilityService service = ClawAccessibilityService.getInstance();
        if (service == null) {
            return ToolResult.error("Accessibility service is not running");
        }
        
        // 66 is KeyEvent.KEYCODE_ENTER
        if (service.sendKeyEvent(66)) {
            return ToolResult.success("Pressed enter key successfully");
        } else {
            return ToolResult.error("Failed to press enter key");
        }
    }
}
