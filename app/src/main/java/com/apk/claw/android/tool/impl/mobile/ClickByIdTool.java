package com.apk.claw.android.tool.impl.mobile;

import android.graphics.Rect;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;

import com.apk.claw.android.ClawApplication;
import com.apk.claw.android.R;
import com.apk.claw.android.service.ClawAccessibilityService;
import com.apk.claw.android.tool.BaseTool;
import com.apk.claw.android.tool.ToolParameter;
import com.apk.claw.android.tool.ToolResult;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ClickByIdTool extends BaseTool {

    private static final String TAG = "ClickByIdTool";

    @Override
    public String getName() {
        return "click_by_id";
    }

    @Override
    public String getDisplayName() {
        return ClawApplication.Companion.getInstance().getString(R.string.tool_name_click_by_id);
    }

    @Override
    public String getDescriptionEN() {
        return "Find an element by its resource ID (e.g. 'com.example:id/button') and click on it.";
    }

    @Override
    public String getDescriptionCN() {
        return "通过资源ID查找元素（例如 'com.example:id/button'）并点击。";
    }

    @Override
    public List<ToolParameter> getParameters() {
        return Collections.singletonList(
                new ToolParameter("id", "string", "The resource ID of the element (e.g. 'com.example:id/button')", true)
        );
    }

    @Override
    public ToolResult execute(Map<String, Object> params) {
        ClawAccessibilityService service = ClawAccessibilityService.getInstance();
        if (service == null) {
            return ToolResult.error("Accessibility service is not running");
        }
        String id = requireString(params, "id");
        List<AccessibilityNodeInfo> nodes = service.findNodesById(id);
        if (nodes.isEmpty()) {
            return ToolResult.error("No element found with id: " + id);
        }
        try {
            // 抖音 ViewPager 会预加载相邻视频，findNodesById 可能返回多个同 ID 节点，
            // 包含当前可见帧和屏幕外的帧。必须优先选取屏幕内可见的节点，
            // 否则 performAction(ACTION_CLICK) 会打到不可见元素上，
            // 虽然返回 true 但实际无任何效果。
            int screenW = service.getScreenWidth();
            int screenH = service.getScreenHeight();
            if (screenW <= 0) screenW = 1080;
            if (screenH <= 0) screenH = 2400;

            AccessibilityNodeInfo target = pickVisibleNode(nodes, screenW, screenH);
            if (target == null) {
                Log.w(TAG, "click_by_id(" + id + "): all " + nodes.size() + " nodes are off-screen, fallback to first");
                target = nodes.get(0);
            } else {
                Rect b = new Rect();
                target.getBoundsInScreen(b);
                Log.d(TAG, "click_by_id(" + id + "): picked visible node at (" + b.centerX() + "," + b.centerY() + ") from " + nodes.size() + " candidates");
            }

            boolean success = service.clickNode(target);
            return success
                    ? ToolResult.success("Clicked element with id: " + id)
                    : ToolResult.error("Found element but failed to click: " + id);
        } finally {
            ClawAccessibilityService.recycleNodes(nodes);
        }
    }

    /**
     * 从候选节点中挑选与屏幕重叠面积最大（且 ≥ 50% 自身面积）的节点。
     * 适配 ViewPager 预加载场景：同一 resource-id 在当前帧和相邻帧都存在，
     * 只有中心坐标在屏幕内的节点才是真正可见的交互目标。
     */
    private AccessibilityNodeInfo pickVisibleNode(List<AccessibilityNodeInfo> nodes, int screenW, int screenH) {
        AccessibilityNodeInfo best = null;
        long bestOverlap = -1;
        Rect screen = new Rect(0, 0, screenW, screenH);

        for (AccessibilityNodeInfo node : nodes) {
            Rect b = new Rect();
            node.getBoundsInScreen(b);
            long nodeArea = (long) b.width() * b.height();
            if (nodeArea <= 0) continue;

            Rect overlap = new Rect(b);
            if (!overlap.intersect(screen)) continue;
            long overlapArea = (long) overlap.width() * overlap.height();

            // 重叠面积需达到节点自身面积的 50% 才认为可见
            if (overlapArea * 100 / nodeArea < 50) continue;

            if (overlapArea > bestOverlap) {
                bestOverlap = overlapArea;
                best = node;
            }
        }
        return best;
    }
}
