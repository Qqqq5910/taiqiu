package com.apk.claw.android.tool.impl;

import android.util.Log;

import com.apk.claw.android.ClawApplication;
import com.apk.claw.android.R;
import com.apk.claw.android.core.ScreenOcrFallback;
import com.apk.claw.android.service.ClawAccessibilityService;
import com.apk.claw.android.tool.BaseTool;
import com.apk.claw.android.tool.ToolParameter;
import com.apk.claw.android.tool.ToolResult;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class GetScreenInfoTool extends BaseTool {

    private static final String TAG = "GetScreenInfoTool";

    @Override
    public String getName() {
        return "get_screen_info";
    }

    @Override
    public String getDisplayName() {
        return ClawApplication.Companion.getInstance().getString(R.string.tool_name_get_screen_info);
    }

    @Override
    public String getDescriptionEN() {
        return "Get the current screen's UI hierarchy tree, including all visible elements with their " +
               "properties (text, id, bounds, clickable, etc.). " +
               "If the screen is blocked by a system dialog (e.g. a permission popup), " +
               "automatically falls back to screenshot + OCR analysis and returns text content " +
               "with screen coordinates so you can tap the correct button.";
    }

    @Override
    public String getDescriptionCN() {
        return "获取当前屏幕的 UI 层级树，包括所有可见元素的属性（文本、ID、边界、可点击状态等）。" +
               "若屏幕被系统弹窗遮挡（如权限申请），自动降级为截图 OCR 分析，返回文字内容及屏幕坐标，供直接 tap。";
    }

    @Override
    public List<ToolParameter> getParameters() {
        return Collections.emptyList();
    }

    public static final String SYSTEM_DIALOG_BLOCKED = "__SYSTEM_DIALOG_BLOCKED__";

    @Override
    public ToolResult execute(Map<String, Object> params) {
        ClawAccessibilityService service = ClawAccessibilityService.getInstance();
        if (service == null) {
            return ToolResult.error("Accessibility service is not running");
        }

        // 1. 正常路径：无障碍树
        String tree = service.getScreenTree();
        if (tree != null) {
            return ToolResult.success(tree);
        }

        // 2. 无障碍树为 null（通常是系统弹窗遮挡）→ 截图 + OCR 降级
        Log.w(TAG, "getScreenTree() returned null, attempting OCR fallback");
        ScreenOcrFallback.OcrSnapshot snapshot = ScreenOcrFallback.buildOcrSnapshot(service);
        if (snapshot != null) {
            Log.i(TAG, "OCR fallback succeeded, pageType=" + snapshot.getPageType());
            return ToolResult.success(snapshot.toMap());
        }

        // 3. OCR 也失败，返回原有错误码
        Log.e(TAG, "OCR fallback also failed, returning SYSTEM_DIALOG_BLOCKED");
        return ToolResult.error(SYSTEM_DIALOG_BLOCKED);
    }
}
