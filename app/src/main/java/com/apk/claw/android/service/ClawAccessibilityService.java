package com.apk.claw.android.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.EditText;
import com.apk.claw.android.core.MatchMode;
import com.apk.claw.android.utils.PerfTracker;
import com.apk.claw.android.utils.XLog;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Core accessibility service that provides all device interaction capabilities.
 * Singleton-pattern: the running instance is accessible via {@link #getInstance()}.
 */
public class ClawAccessibilityService extends AccessibilityService {

    private static final String TAG = "ClawA11yService";
    private static volatile ClawAccessibilityService instance;

    // ======================== UI Change Observation ========================

    /**
     * Categories of UI change, in ascending priority order.
     * Events are only upgraded, never downgraded.
     */
    public enum UIChangeCategory {
        NONE,            // no significant events observed
        IN_PAGE,         // in-page content update (like count, text change, focus)
        SCROLL,          // ViewPager / RecyclerView scrolled (video swipe transition)
        PAGE_TRANSITION  // window state changed (new page / dialog / tab switch)
    }

    private volatile boolean observing = false;
    private volatile UIChangeCategory observedCategory = UIChangeCategory.NONE;

    /** Start collecting accessibility events for classification. */
    public void startObservation() {
        observedCategory = UIChangeCategory.NONE;
        observing = true;
    }

    /** Stop collecting and return the highest-priority category seen. */
    public UIChangeCategory stopObservation() {
        observing = false;
        return observedCategory;
    }

    /** Get current category without stopping observation. */
    public UIChangeCategory getObservedCategory() {
        return observedCategory;
    }

    private UIChangeCategory classifyEvent(AccessibilityEvent event) {
        switch (event.getEventType()) {
            case AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED:
                return UIChangeCategory.PAGE_TRANSITION;
            case AccessibilityEvent.TYPE_VIEW_SCROLLED:
                return UIChangeCategory.SCROLL;
            case AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED:
            case AccessibilityEvent.TYPE_VIEW_CLICKED:
            case AccessibilityEvent.TYPE_VIEW_FOCUSED:
            case AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED:
                return UIChangeCategory.IN_PAGE;
            default:
                return UIChangeCategory.NONE;
        }
    }

    public static ClawAccessibilityService getInstance() {
        return instance;
    }

    public static boolean isRunning() {
        return instance != null;
    }

    public static boolean isActiveWindowPackage(String packageName) {
        if (packageName == null || packageName.isEmpty()) return false;
        ClawAccessibilityService service = instance;
        if (service != null) {
            List<AccessibilityWindowInfo> windows = service.getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo window : windows) {
                    if (window == null || !window.isActive()) continue;
                    AccessibilityNodeInfo root = window.getRoot();
                    if (root == null) continue;
                    CharSequence activePackage = root.getPackageName();
                    if (window.getType() == AccessibilityWindowInfo.TYPE_APPLICATION && packageName.contentEquals(activePackage)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!observing) return;
        UIChangeCategory cat = classifyEvent(event);
        // Only upgrade priority, never downgrade
        if (cat.ordinal() > observedCategory.ordinal()) {
            observedCategory = cat;
        }
    }

    @Override
    public void onInterrupt() {
        XLog.w(TAG, "Accessibility service interrupted");
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        // AccessibilityService can be rebound by the system during debug/tool execution.
        // If an older service instance is destroyed after a newer one has connected,
        // clearing the static reference unconditionally would make isRunning() report false.
        if (instance == this) {
            instance = null;
        }
    }

    // ======================== Gesture Operations ========================

    /**
     * Performs a tap at the given screen coordinates.
     */
    public boolean performTap(int x, int y) {
        return performTap(x, y, 100);
    }

    public boolean performTap(int x, int y, long durationMs) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, durationMs);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(stroke)
                .build();
        long start = System.currentTimeMillis();
        boolean result = dispatchGestureSync(gesture);
        PerfTracker.INSTANCE.gesture("tap", System.currentTimeMillis() - start, result);
        return result;
    }

    /**
     * Performs a double-tap at the given screen coordinates.
     *
     * Both taps are packed into a single GestureDescription so the system
     * recognises them as a genuine double-tap (important for apps like Douyin
     * that use double-tap to trigger the like heart animation).
     *
     * Timing: tap1 at t=0 (50ms), gap 150ms, tap2 at t=200ms (50ms).
     */
    public boolean performDoubleTap(int x, int y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription tap1 =
                new GestureDescription.StrokeDescription(path, 0,   50);
        GestureDescription.StrokeDescription tap2 =
                new GestureDescription.StrokeDescription(path, 200, 50);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(tap1)
                .addStroke(tap2)
                .build();
        long start = System.currentTimeMillis();
        boolean result = dispatchGestureSync(gesture);
        PerfTracker.INSTANCE.gesture("double_tap", System.currentTimeMillis() - start, result);
        return result;
    }

    /**
     * Performs a long press at the given screen coordinates.
     */
    public boolean performLongPress(int x, int y, long durationMs) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, durationMs);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(stroke)
                .build();
        long start = System.currentTimeMillis();
        boolean result = dispatchGestureSync(gesture);
        PerfTracker.INSTANCE.gesture("long_press", System.currentTimeMillis() - start, result);
        return result;
    }

    /**
     * Performs a swipe gesture from (startX, startY) to (endX, endY).
     */
    public boolean performSwipe(int startX, int startY, int endX, int endY, long durationMs) {
        Path path = new Path();
        path.moveTo(startX, startY);
        path.lineTo(endX, endY);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, durationMs);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(stroke)
                .build();
        long start = System.currentTimeMillis();
        boolean result = dispatchGestureSync(gesture);
        if (result) markSwipeCompleted();
        PerfTracker.INSTANCE.gesture("swipe", System.currentTimeMillis() - start, result);
        return result;
    }

    /**
     * Dispatches a gesture and waits for it to complete synchronously.
     */
    private boolean dispatchGestureSync(GestureDescription gesture) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean result = new AtomicBoolean(false);

        boolean dispatched = dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                result.set(true);
                latch.countDown();
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                result.set(false);
                latch.countDown();
            }
        }, null);

        if (!dispatched) {
            return false;
        }

        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return result.get();
    }

    // ======================== Node Operations ========================

    /**
     * Finds all nodes matching the given text.
     */
    public List<AccessibilityNodeInfo> findNodesByText(String text) {
        return findNodesByText(text, MatchMode.CONTAINS);
    }

    /**
     * Finds all nodes matching the given text with the specified match mode.
     */
    public List<AccessibilityNodeInfo> findNodesByText(String text, MatchMode mode) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return new ArrayList<>();
        }
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(text);
        if (nodes == null || nodes.isEmpty()) {
            return new ArrayList<>();
        }
        return filterByText(nodes, text, mode);
    }

    /**
     * Finds all nodes matching the given view ID (e.g. "com.example:id/button").
     */
    public List<AccessibilityNodeInfo> findNodesById(String viewId) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return new ArrayList<>();
        }
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(viewId);
        return nodes != null ? nodes : new ArrayList<>();
    }

    /**
     * Finds all nodes whose contentDescription matches the given string with the specified match mode.
     * Simple recursive walk, same pattern as Android's findAccessibilityNodeInfosByText.
     */
    public List<AccessibilityNodeInfo> findNodesByContentDescription(String desc, MatchMode mode) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return new ArrayList<>();
        List<AccessibilityNodeInfo> result = new ArrayList<>();
        collectByContentDescription(root, desc, normalizeMatchMode(mode), result);
        return result;
    }

    private void collectByContentDescription(AccessibilityNodeInfo node, String desc, MatchMode mode, List<AccessibilityNodeInfo> out) {
        CharSequence cd = node.getContentDescription();
        if (match(cd, desc, mode)) {
            out.add(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collectByContentDescription(child, desc, mode, out);
            }
        }
    }

    /**
     * Finds EditText nodes whose hint text matches the given string with the specified match mode.
     * Useful for matching EditText placeholder hints.
     */
    public List<AccessibilityNodeInfo> findEditTextByHint(String hint, MatchMode mode) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return new ArrayList<>();
        List<AccessibilityNodeInfo> result = new ArrayList<>();
        collectByHint(root, hint, normalizeMatchMode(mode), result);
        root.recycle();
        return result;
    }

    private void collectByHint(AccessibilityNodeInfo node, String hint, MatchMode mode, List<AccessibilityNodeInfo> out) {
        CharSequence cls = node.getClassName();
        if (TextUtils.equals(cls, EditText.class.getName())) {
            CharSequence h = node.getHintText();
            if (match(h, hint, mode)) {
                out.add(node);
                return;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collectByHint(child, hint, mode, out);
            }
        }
    }

    private List<AccessibilityNodeInfo> filterByText(List<AccessibilityNodeInfo> nodes, String text, MatchMode mode) {
        MatchMode safeMode = normalizeMatchMode(mode);
        if (safeMode == MatchMode.CONTAINS) {
            return nodes;
        }
        List<AccessibilityNodeInfo> result = new ArrayList<>();
        for (AccessibilityNodeInfo node : nodes) {
            if (match(node.getText(), text, safeMode)) {
                result.add(node);
            } else {
                node.recycle();
            }
        }
        return result;
    }

    private MatchMode normalizeMatchMode(MatchMode mode) {
        return mode != null ? mode : MatchMode.CONTAINS;
    }

    private boolean match(CharSequence source, String target, MatchMode mode) {
        if (source == null || target == null) return false;
        String value = source.toString();
        switch (normalizeMatchMode(mode)) {
            case EXACT:
                return value.equals(target);
            case CONTAINS:
            default:
                return value.contains(target);
        }
    }

    /**
     * Clicks on a node.
     */
    public boolean clickNode(AccessibilityNodeInfo node) {
        if (node == null) {
            XLog.w(TAG, "clickNode failed: node=null");
            return false;
        }

        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (node.isClickable()) {
            boolean clicked = node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            return clicked;
        }

        // Try clicking the parent if the node itself is not clickable
        AccessibilityNodeInfo parent = node.getParent();
        int parentDepth = 0;
        while (parent != null) {
            if (parent.isClickable()) {
                Rect parentBounds = new Rect();
                parent.getBoundsInScreen(parentBounds);
                boolean clicked = parent.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                return clicked;
            }
            parent = parent.getParent();
            parentDepth++;
        }

        boolean tapped = performTap(bounds.centerX(), bounds.centerY());
        return tapped;
    }

    /**
     * 拟人点击节点，适合抖音这类节点声明 clickable 但 ACTION_CLICK 可能不生效的复杂 UI。
     *
     * 点击顺序：
     * 1. 如果节点自身 clickable，先执行无障碍语义点击 ACTION_CLICK。
     * 2. 如果节点自身不可点击或语义点击失败，取原始节点可见 bounds 的中心 40% 区域内随机坐标，使用 dispatchGesture 模拟点击。
     *
     * 拟人策略：
     * - 不固定点击几何中心，而是在可见 bounds 的中心 40% 安全区域内随机取点。
     * - 不实现随机按压时长，仍复用 performTap 的标准点击时长。
     *
     * 说明：
     * - clickable=true 只表示节点声明支持点击，不保证 performAction(ACTION_CLICK) 一定返回 true。
     * - 坐标兜底会先取 bounds 与屏幕的可见交集；如果节点完全在屏幕外，不做坐标兜底，避免误点到屏幕边缘。
     */
    public boolean humanClickNode(AccessibilityNodeInfo node) {
        if (node == null) {
            return false;
        }

        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);

        if (node.isClickable()) {
            boolean clicked = node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            if (clicked) {
                return true;
            }
        }

        if (bounds.width() <= 0 || bounds.height() <= 0) {
            XLog.w(TAG, "humanClickNode fallback skipped: invalid bounds=" + bounds.toShortString());
            return false;
        }

        int screenW = getScreenWidth();
        int screenH = getScreenHeight();
        if (screenW <= 0 || screenH <= 0) {
            XLog.w(TAG, "humanClickNode fallback skipped: invalid screen size=" + screenW + "x" + screenH);
            return false;
        }

        // 只在节点实际露出屏幕的区域内点击，避免 RecyclerView/ViewPager 缓存的离屏节点误触屏幕边缘。
        Rect visibleBounds = new Rect(bounds);
        Rect screenBounds = new Rect(0, 0, screenW, screenH);
        if (!visibleBounds.intersect(screenBounds)) {
            XLog.w(TAG, "humanClickNode fallback skipped: bounds outside screen bounds="
                    + bounds.toShortString() + " screen=" + screenBounds.toShortString());
            return false;
        }

        // 拟人点击区域：只在可见区域的中心 40% 内随机取点。
        // 中心 40% 等价于四边各内缩 30%：(1 - 0.40) / 2 = 0.30。
        // 这样比固定中心点更自然，也比大范围随机更不容易点到相邻控件或容器空白区。
        final float tapAreaRatio = 0.40f;
        Rect safeBounds = centerAreaOf(visibleBounds, tapAreaRatio);

        int tapX = randomIntInclusive(safeBounds.left, safeBounds.right - 1);
        int tapY = randomIntInclusive(safeBounds.top, safeBounds.bottom - 1);
        boolean tapped = performTap(tapX, tapY);
        return tapped;
    }

    /**
     * Returns the centered sub-rectangle used as the safe random tap area.
     */
    private Rect centerAreaOf(Rect bounds, float areaRatio) {
        float safeRatio = Math.max(0.01f, Math.min(areaRatio, 1.0f));
        int areaW = Math.max(1, Math.round(bounds.width() * safeRatio));
        int areaH = Math.max(1, Math.round(bounds.height() * safeRatio));
        int left = bounds.centerX() - areaW / 2;
        int top = bounds.centerY() - areaH / 2;
        return new Rect(left, top, left + areaW, top + areaH);
    }

    /**
     * Returns a random integer in [min, max], tolerating collapsed ranges.
     */
    private int randomIntInclusive(int min, int max) {
        if (max <= min) {
            return min;
        }
        return ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    /**
     * Sets text on a node (for EditText fields).
     */
    public boolean setNodeText(AccessibilityNodeInfo node, String text) {
        if (node == null) {
            return false;
        }
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    /** Timestamp of the last completed swipe gesture, for stale-read diagnosis. */
    private volatile long lastSwipeCompletedAt = 0;

    public void markSwipeCompleted() {
        lastSwipeCompletedAt = System.currentTimeMillis();
    }

    /**
     * Returns the logical screen height in pixels (derived from root node bounds).
     * Falls back to DisplayMetrics if the root node is unavailable.
     */
    public int getScreenHeight() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            Rect b = new Rect();
            root.getBoundsInScreen(b);
            if (b.bottom > 0) return b.bottom;
        }
        return getResources().getDisplayMetrics().heightPixels;
    }

    /**
     * Returns the logical screen width in pixels (derived from root node bounds).
     */
    public int getScreenWidth() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            Rect b = new Rect();
            root.getBoundsInScreen(b);
            if (b.right > 0) return b.right;
        }
        return getResources().getDisplayMetrics().widthPixels;
    }

    // ======================== Screen Traversal Engine ========================

    /**
     * Returns the root accessibility node, using depth-first descendant prefetching on API 30+.
     *
     * <p>On Android 11+ (API 30), passing {@code FLAG_PREFETCH_DESCENDANTS_DEPTH_FIRST} causes
     * the system to batch-transfer the entire subtree in ~10–20 IPC round-trips instead of one
     * IPC per {@link AccessibilityNodeInfo#getChild} call (~500 round-trips for a complex UI).
     * Subsequent {@code getChild()} calls then hit the local node cache and cost effectively 0.
     *
     * <p>On API < 30 falls back to the plain {@link #getRootInActiveWindow()}.
     */
    @SuppressWarnings("NewApi")
    public AccessibilityNodeInfo getRootWithPrefetch() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return getRootInActiveWindow(
                    AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_DEPTH_FIRST
                            | AccessibilityNodeInfo.FLAG_PREFETCH_SIBLINGS);
        }
        return getRootInActiveWindow();
    }



    /**
     * Visitor callback for {@link #traverseScreenDFS}.
     *
     * <p>Called once per node that overlaps the screen (or is a zero-area container).
     * <b>Do NOT recycle or store the {@code node} reference</b> — it is recycled by the
     * traversal engine immediately after this method returns.
     */
    public interface ScreenNodeVisitor {
        /**
         * @param node   current node
         * @param bounds getBoundsInScreen result (may be empty rect for zero-area containers)
         * @param depth  tree depth (0 = root)
         * @return true to descend into children; false to skip this subtree
         */
        boolean onNode(AccessibilityNodeInfo node, Rect bounds, int depth);
    }

    /**
     * Returns a screen-bounding {@code Rect(0, 0, w, h)} derived from the root node's bounds,
     * falling back to {@link android.util.DisplayMetrics} if root bounds are unavailable.
     */
    public Rect getScreenRect(AccessibilityNodeInfo root) {
        Rect b = new Rect();
        root.getBoundsInScreen(b);
        int w = b.right  > 0 ? b.right  : getResources().getDisplayMetrics().widthPixels;
        int h = b.bottom > 0 ? b.bottom : getResources().getDisplayMetrics().heightPixels;
        return new Rect(0, 0, w, h);
    }

    /**
     * Shared iterative DFS traversal over the accessibility tree.
     *
     * <p>Traversal rules:
     * <ul>
     *   <li>Zero-area node        → visitor called, children always descended</li>
     *   <li>No screen overlap     → entire subtree skipped (visitor NOT called)</li>
     *   <li>Overlap &lt; 20%     → entire subtree skipped (likely preloaded off-screen content)</li>
     *   <li>Overlap &ge; 20%     → visitor called; descend if visitor returns {@code true}</li>
     * </ul>
     *
     * <p>Why DFS (not BFS): in Douyin the video description is deeply nested (~depth 31).
     * BFS exhausts its node budget on shallow navigation elements before reaching content.
     * DFS reaches deep content nodes within the first ~50–100 visits.
     *
     * <p>Children are pushed in reverse order so that {@code child[0]} is processed first,
     * preserving the natural left-to-right, top-to-bottom DOM order.
     *
     * <p><b>Recycling:</b> the root node is NOT recycled (caller owns it).
     * All child nodes obtained via {@link AccessibilityNodeInfo#getChild} are recycled
     * after {@link ScreenNodeVisitor#onNode} returns (or when the budget is exhausted).
     *
     * @param root       root of the accessibility tree (not recycled by this method)
     * @param screenRect screen bounds (from {@link #getScreenRect})
     * @param maxNodes   maximum nodes to visit; {@code 0} = unlimited
     * @param visitor    callback invoked for each on-screen node
     * @return number of nodes visited
     */
    public int traverseScreenDFS(AccessibilityNodeInfo root, Rect screenRect,
                                 int maxNodes, ScreenNodeVisitor visitor) {
        // Two parallel stacks for (node, depth) to avoid per-entry object allocation.
        java.util.ArrayDeque<AccessibilityNodeInfo> nodeStack  = new java.util.ArrayDeque<>();
        java.util.ArrayDeque<Integer>               depthStack = new java.util.ArrayDeque<>();
        nodeStack.addFirst(root);
        depthStack.addFirst(0);
        int visited = 0;

        while (!nodeStack.isEmpty() && (maxNodes <= 0 || visited < maxNodes)) {
            AccessibilityNodeInfo node = nodeStack.pollFirst();
            int depth   = depthStack.pollFirst();
            boolean isRoot = (node == root);
            visited++;

            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            long area = (long) bounds.width() * bounds.height();

            boolean descend;
            if (area <= 0) {
                // Zero-area container: always visit and always descend
                visitor.onNode(node, bounds, depth);
                descend = true;
            } else {
                Rect tmp = new Rect(bounds);
                if (!tmp.intersect(screenRect)) {
                    // No overlap: prune entire subtree
                    if (!isRoot) node.recycle();
                    continue;
                }
                // Overlap < 20%: prune subtree (likely preloaded off-screen content)
                double overlapRatio = (double)(tmp.width() * tmp.height()) / area;
                if (overlapRatio < 0.2) {
                    if (!isRoot) node.recycle();
                    continue;
                }
                // Overlap >= 20%: let visitor decide
                descend = visitor.onNode(node, bounds, depth);
            }

            if (descend) {
                int childCount = node.getChildCount();
                // Push in reverse so child[0] is processed first (top of stack)
                for (int i = childCount - 1; i >= 0; i--) {
                    long t0 = System.currentTimeMillis();
                    AccessibilityNodeInfo child = node.getChild(i);
                    long dt = System.currentTimeMillis() - t0;
                    if (dt > 5) {
                    }
                    if (child != null) {
                        nodeStack.addFirst(child);
                        depthStack.addFirst(depth + 1);
                    }
                }
            }

            if (!isRoot) node.recycle();
        }

        // Drain remaining stack (node budget exhausted)
        while (!nodeStack.isEmpty()) {
            nodeStack.pollFirst().recycle();
            depthStack.pollFirst();
        }

        return visited;
    }

    // ======================== Screen Info Methods ========================

    /** Maximum nodes visited by {@link #getScreenSummary()}. */
    private static final int MAX_SUMMARY_NODES = 500;

    /**
     * Returns a compact text summary of all visible on-screen content.
     * Collects text and contentDescription from on-screen nodes via {@link #traverseScreenDFS},
     * deduplicates, and joins by newlines. Much smaller than the full tree (~50× token reduction).
     */
    public String getScreenSummary() {
        return getScreenSummary(null);
    }

    /**
     * Overload of getScreenSummary that allows providing a specific root node for extraction.
     * If rootNode is null, the active window's root is used.
     */
    public String getScreenSummary(AccessibilityNodeInfo rootNode) {
        AccessibilityNodeInfo root = (rootNode != null) ? rootNode : getRootWithPrefetch();
        if (root == null) return null;

        Rect screenRect = getScreenRect(root);
        List<String> textList = new ArrayList<>();

        int visited = traverseScreenDFS(root, screenRect, MAX_SUMMARY_NODES,
                (node, bounds, depth) -> {
                    // Collect text only from nodes with non-zero area on screen
                    if (bounds.width() > 0 && bounds.height() > 0) {
                        CharSequence text = node.getText();
                        if (text != null && text.length() > 2) textList.add(text.toString());
                        CharSequence desc = node.getContentDescription();
                        if (desc != null && desc.length() > 2) textList.add(desc.toString());
                    }
                    return true; // always descend
                });

        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>(textList);
        StringBuilder sb = new StringBuilder();
        for (String item : seen) sb.append(item).append('\n');
        String summary = sb.toString().trim();
        return summary;
    }

    /**
     * Collects a full structured tree of the current screen for AI analysis.
     * Outputs className / id / text / desc / clickable / bounds for every on-screen node
     * via {@link #traverseScreenDFS} (no node count limit).
     */
    public String getScreenTree() {
        long sinceSwipe = lastSwipeCompletedAt > 0
                ? System.currentTimeMillis() - lastSwipeCompletedAt : -1;
        if (sinceSwipe >= 0 && sinceSwipe < 600) {
            XLog.w(TAG, "[ScreenTree] ⚠ called only " + sinceSwipe
                    + "ms after last swipe — UI may still be animating");
        }

        AccessibilityNodeInfo root = getRootWithPrefetch();
        if (root == null) return null;

        Rect screenRect = getScreenRect(root);
        long start = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        List<String> textSummary = new ArrayList<>();
        int[] nodeCount = {0};

        traverseScreenDFS(root, screenRect, 0 /* unlimited */,
                (node, bounds, depth) -> {
                    nodeCount[0]++;
                    String indent = "  ".repeat(depth);
                    sb.append(indent).append("[").append(node.getClassName()).append("]");
                    if (node.getViewIdResourceName() != null)
                        sb.append(" id=").append(node.getViewIdResourceName());
                    CharSequence text = node.getText();
                    if (text != null && text.length() > 0) {
                        sb.append(" text=\"").append(text).append("\"");
                        if (text.length() > 2) textSummary.add("T:" + text);
                    }
                    CharSequence desc = node.getContentDescription();
                    if (desc != null && desc.length() > 0) {
                        sb.append(" desc=\"").append(desc).append("\"");
                        if (desc.length() > 2) textSummary.add("D:" + desc);
                    }
                    if (node.isClickable())  sb.append(" [clickable]");
                    if (node.isScrollable()) sb.append(" [scrollable]");
                    if (node.isFocusable())  sb.append(" [focusable]");
                    if (node.isEditable())   sb.append(" [editable]");
                    sb.append(" bounds=").append(bounds.toShortString()).append("\n");
                    return true; // always descend
                });

        String tree = sb.toString();
        int lineCount = 0;
        for (int i = 0; i < tree.length(); i++) if (tree.charAt(i) == '\n') lineCount++;
        PerfTracker.INSTANCE.screenTree(System.currentTimeMillis() - start, lineCount);
        if (!textSummary.isEmpty()) {
        }
        return tree;
    }


    /**
     * DFS traversal that finds a node whose text contains {@code text} and clicks it.
     * Bypasses {@link #findNodesByText} which is unreliable for WebView content.
     *
     * <p>Click strategy: {@code ACTION_CLICK} if the node is clickable,
     * otherwise falls back to {@link #shellTap} at the node's center coordinates.
     *
     * @param text             target text (substring match)
     * @param boundsConstraint optional screen-coordinate rect; only nodes whose center
     *                         falls inside will be considered. Pass {@code null} for no constraint.
     * @return true if a matching node was found and clicked
     */
    public boolean clickByTextDFS(String text, Rect boundsConstraint) {
        AccessibilityNodeInfo root = getRootWithPrefetch();
        if (root == null) return false;

        Rect screenRect = getScreenRect(root);
        java.util.ArrayDeque<AccessibilityNodeInfo> stack = new java.util.ArrayDeque<>();
        stack.addFirst(root);
        boolean clicked = false;

        while (!stack.isEmpty()) {
            AccessibilityNodeInfo node = stack.pollFirst();
            boolean isRoot = (node == root);

            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            long area = (long) bounds.width() * bounds.height();

            // Screen overlap pruning (same logic as traverseScreenDFS)
            if (area > 0) {
                Rect tmp = new Rect(bounds);
                if (!tmp.intersect(screenRect)) {
                    if (!isRoot) node.recycle();
                    continue;
                }
                double overlapRatio = (double) (tmp.width() * tmp.height()) / area;
                if (overlapRatio < 0.2) {
                    if (!isRoot) node.recycle();
                    continue;
                }
            }

            // Text match
            CharSequence nodeText = node.getText();
            if (nodeText != null && nodeText.toString().contains(text)) {
                if (boundsConstraint == null
                        || boundsConstraint.contains(bounds.centerX(), bounds.centerY())) {
                    // Belt-and-suspenders: ACTION_CLICK + performTap
                    // WebView virtual nodes accept ACTION_CLICK but often
                    // don't trigger the JS handler, so also inject a gesture.
                    boolean actionClicked = false;
                    if (node.isClickable()) {
                        actionClicked = node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    }
                    int cx = bounds.centerX();
                    int cy = bounds.centerY();
                    boolean tapOk = performTap(cx, cy, 150);
                    clicked = actionClicked || tapOk;
                    if (!isRoot) node.recycle();
                    // Drain remaining stack
                    while (!stack.isEmpty()) {
                        stack.pollFirst().recycle();
                    }
                    return clicked;
                }
            }

            // Push children in reverse order for correct DFS
            int childCount = node.getChildCount();
            for (int i = childCount - 1; i >= 0; i--) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    stack.addFirst(child);
                }
            }

            if (!isRoot) node.recycle();
        }

        return false;
    }

    /**
     * Recycles a list of AccessibilityNodeInfo nodes.
     * Call this after you are done using nodes returned by findNodesByText/findNodesById.
     */
    public static void recycleNodes(List<AccessibilityNodeInfo> nodes) {
        if (nodes == null) return;
        for (AccessibilityNodeInfo node : nodes) {
            if (node != null) {
                try {
                    node.recycle();
                } catch (Exception ignored) {
                    // Already recycled
                }
            }
        }
    }

    /**
     * Finds a specific node and returns detailed info as a string.
     */
    public String getNodeDetail(AccessibilityNodeInfo node) {
        if (node == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("class=").append(node.getClassName());
        if (node.getViewIdResourceName() != null) {
            sb.append(", id=").append(node.getViewIdResourceName());
        }
        if (node.getText() != null) {
            sb.append(", text=\"").append(node.getText()).append("\"");
        }
        if (node.getContentDescription() != null) {
            sb.append(", desc=\"").append(node.getContentDescription()).append("\"");
        }
        sb.append(", clickable=").append(node.isClickable());
        sb.append(", enabled=").append(node.isEnabled());
        sb.append(", visible=").append(node.isVisibleToUser());
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        sb.append(", bounds=").append(bounds.toShortString());
        return sb.toString();
    }

    // ======================== Global Actions ========================

    public boolean pressBack() {
        return performGlobalAction(GLOBAL_ACTION_BACK);
    }

    public boolean pressHome() {
        return performGlobalAction(GLOBAL_ACTION_HOME);
    }

    public boolean openRecentApps() {
        return performGlobalAction(GLOBAL_ACTION_RECENTS);
    }

    public boolean expandNotifications() {
        return performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
    }

    public boolean collapseNotifications() {
        return performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
    }

    public boolean lockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
        }
        return false;
    }

    // ======================== Screenshot ========================

    /**
     * Shared background executor for screenshot callbacks.
     *
     * <p>Previously we used {@code getMainExecutor()}, which caused the callback to be posted to
     * the app's (TikTok's) main thread. When TikTok is continuously rendering video frames its
     * main thread is saturated, so our callback could be delayed by 700 ms – 2 500 ms.
     *
     * <p>Using a dedicated background executor lets the system invoke the callback immediately
     * when the GPU has finished compositing, reducing latency to the true hardware floor (~150 ms).
     */
    private static final java.util.concurrent.Executor SCREENSHOT_EXECUTOR =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "screenshot-cb");
                t.setDaemon(true);
                return t;
            });

    /**
     * Takes a screenshot (requires API 30+) and returns a <b>scaled software Bitmap</b>.
     *
     * <p>The hardware-backed full-res buffer from the system compositor is immediately scaled to
     * {@code targetWidth} pixels wide and converted to a CPU-resident {@link android.graphics.Bitmap.Config#ARGB_8888}
     * bitmap inside the callback thread. This means only one GPU→CPU copy of a small image,
     * instead of a full 1080×2400 copy followed by a software scale later.
     *
     * @param timeoutMs  maximum wait time; returns {@code null} on timeout or failure
     * @param targetWidth width (px) of the returned bitmap; 0 = keep original size
     */
    public Bitmap takeScreenshot(long timeoutMs, int targetWidth) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return null;
        }
        long start = System.currentTimeMillis();
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Bitmap> bitmapRef = new AtomicReference<>(null);

        takeScreenshot(Display.DEFAULT_DISPLAY, SCREENSHOT_EXECUTOR,
                new TakeScreenshotCallback() {
                    @Override
                    public void onSuccess(ScreenshotResult result) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(
                                result.getHardwareBuffer(), result.getColorSpace());
                        result.getHardwareBuffer().close();

                        Bitmap out;
                        if (targetWidth > 0 && hw.getWidth() > targetWidth) {
                            // Step 1: hardware-accelerated scale (hardware→hardware, no crash)
                            int targetH = (int) (hw.getHeight() * ((float) targetWidth / hw.getWidth()));
                            Bitmap scaled = Bitmap.createScaledBitmap(hw, targetWidth, targetH, true);
                            hw.recycle();
                            // Step 2: small GPU→CPU copy so callers can compress/encode freely
                            out = scaled.copy(Bitmap.Config.ARGB_8888, false);
                            scaled.recycle();
                        } else {
                            // No scale — full GPU→CPU copy
                            out = hw.copy(Bitmap.Config.ARGB_8888, false);
                            hw.recycle();
                        }
                        bitmapRef.set(out);
                        latch.countDown();
                    }

                    @Override
                    public void onFailure(int errorCode) {
                        XLog.e(TAG, "Screenshot failed with error code: " + errorCode);
                        latch.countDown();
                    }
                });

        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        Bitmap bitmap = bitmapRef.get();
        PerfTracker.INSTANCE.screenshot(System.currentTimeMillis() - start, bitmap != null);
        return bitmap;
    }

    /** Backwards-compatible overload: returns original size software bitmap. */
    public Bitmap takeScreenshot(long timeoutMs) {
        return takeScreenshot(timeoutMs, 0);
    }

    // ======================== Key Event Injection (TV Remote) ========================

    /**
     * Sends a key event via shell command. Works reliably on Android TV boxes.
     *
     * @param keyCode Android KeyEvent keycode (e.g. KeyEvent.KEYCODE_DPAD_UP = 19)
     * @return true if the command executed without error
     */
    public boolean sendKeyEvent(int keyCode) {
        try {
            Process process = Runtime.getRuntime().exec(
                    new String[]{"input", "keyevent", String.valueOf(keyCode)});
            int exitCode = process.waitFor();
            return exitCode == 0;
        } catch (Exception e) {
            XLog.e(TAG, "Failed to send key event: " + keyCode, e);
            return false;
        }
    }

    /**
     * Taps at screen coordinates via {@code input tap} shell command.
     * Uses the Linux input subsystem instead of {@link #performTap} (which uses
     * {@code dispatchGesture}), because WebView H5 buttons often ignore synthetic
     * accessibility gestures but respond to real input events.
     */
    public boolean shellTap(int x, int y) {
        try {
            Process p = Runtime.getRuntime().exec(
                    new String[]{"input", "tap", String.valueOf(x), String.valueOf(y)});
            int exitCode = p.waitFor();
            return exitCode == 0;
        } catch (Exception e) {
            XLog.e(TAG, "shellTap failed: " + x + "," + y, e);
            return false;
        }
    }

    // ======================== App Launch ========================

    /**
     * Opens an app by its package name.
     */
    public boolean openApp(String packageName) {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(packageName);
            if (intent == null) {
                XLog.e(TAG, "Cannot resolve launch intent for " + packageName);
                return false;
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return true;
        } catch (Exception e) {
            XLog.e(TAG, "Failed to open app: " + packageName, e);
            return false;
        }
    }

    /**
     * 通过 ACTION_VIEW Intent 打开指定 URI。
     * @param uriString URI 字符串（如 snssdk1128://live?room_id=xxx）
     * @param packageName 目标应用包名（如 com.ss.android.ugc.aweme）
     */
    public boolean openUri(String uriString, String packageName) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(uriString));
            intent.setPackage(packageName);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return true;
        } catch (Exception e) {
            XLog.e(TAG, "Failed to open URI: " + uriString, e);
            return false;
        }
    }

    /**
     * 直接读取剪贴板（需要应用有焦点，Android 10+ 后台受限）。
     */
    public String getClipboardText() {
        // 在后台无障碍服务中，即使应用已切换到前台，也可能因为窗口焦点尚未完全切换完毕导致瞬间读取失败。
        // 我们通过循环重试（最多 10 次，每次间隔 300ms）来等待焦点就绪。
        for (int retry = 0; retry < 10; retry++) {
            try {
                final android.content.ClipboardManager[] clipboardHolder = new android.content.ClipboardManager[1];
                final boolean[] hasClip = new boolean[1];
                final android.content.ClipData[] clipHolder = new android.content.ClipData[1];
                
                // 为了确保线程安全和最高兼容性，在主线程获取并检查 Clipboard
                final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            android.content.ClipboardManager cb = (android.content.ClipboardManager) getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                            clipboardHolder[0] = cb;
                            if (cb != null && cb.hasPrimaryClip()) {
                                hasClip[0] = true;
                                clipHolder[0] = cb.getPrimaryClip();
                            }
                        } catch (Exception e) {
                            XLog.e(TAG, "主线程获取剪贴板失败: " + e.getMessage());
                        } finally {
                            latch.countDown();
                        }
                    }
                });
                
                latch.await(1, java.util.concurrent.TimeUnit.SECONDS);
                
                if (hasClip[0] && clipHolder[0] != null && clipHolder[0].getItemCount() > 0) {
                    android.content.ClipData.Item item = clipHolder[0].getItemAt(0);
                    CharSequence text = item.getText();
                    if (text != null && text.length() > 0) {
                        String result = text.toString();
                        return result;
                    }
                    if (item.getUri() != null) {
                        return item.getUri().toString();
                    }
                }
            } catch (Exception e) {
                XLog.e(TAG, "获取剪贴板重试异常: " + e.getMessage());
            }
            
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {}
        }
        XLog.w(TAG, "剪贴板读取重试耗尽，未能获取内容");
        return null;
    }
}
