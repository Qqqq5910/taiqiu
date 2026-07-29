package com.apk.claw.android.tool.impl;

import com.apk.claw.android.ClawApplication;
import com.apk.claw.android.R;
import com.apk.claw.android.tool.BaseTool;
import com.apk.claw.android.tool.ToolParameter;
import com.apk.claw.android.tool.ToolResult;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class WaitTool extends BaseTool {

    @Override
    public String getName() {
        return "wait";
    }

    @Override
    public String getDisplayName() {
        return ClawApplication.Companion.getInstance().getString(R.string.tool_name_wait);
    }

    @Override
    public String getDescriptionEN() {
        return "Wait for a specified number of seconds (0-30). Useful for waiting for UI transitions, animations, or loading to complete. Parameter: duration_seconds (integer, required).";
    }

    @Override
    public String getDescriptionCN() {
        return "等待指定的秒数 (0-30)。适用于等待 UI 过渡、动画或加载完成。参数：duration_seconds (整数, 必填)。";
    }

    @Override
    public List<ToolParameter> getParameters() {
        return Collections.singletonList(
                new ToolParameter("duration_seconds", "integer", "Duration to wait in seconds (range: 0-30)", true)
        );
    }

    @Override
    public ToolResult execute(Map<String, Object> params) {
        long seconds = requireLong(params, "duration_seconds");
        if (seconds < 0 || seconds > 30) {
            return ToolResult.error("Duration must be between 0 and 30 seconds");
        }
        long durationMs = seconds * 1000;
        try {
            Thread.sleep(durationMs);
            return ToolResult.success("Waited for " + seconds + "s");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ToolResult.error("Wait was interrupted");
        }
    }
}
