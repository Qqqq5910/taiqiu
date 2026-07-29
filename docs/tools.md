工具体系概览
所有工具均继承自 BaseTool，通过 ToolRegistry 统一注册管理，分为通用工具（手机+电视共用）、手机专属工具、电视专属工具三类。

底层执行统一依赖 ClawAccessibilityService（Android 无障碍服务）。

一、通用工具（16个）
1. get_screen_info — 获取屏幕信息
实现原理：调用 ClawAccessibilityService.getScreenTree()，通过无障碍服务 API 遍历当前窗口的 AccessibilityNodeInfo 节点树，将所有可见 UI 元素（文本、资源ID、边界坐标、可点击状态等属性）序列化为树形文本返回给 LLM。这是 Agent 感知界面状态的核心工具。

2. find_node_info — 查找节点信息
参数：text（可选）、id（可选）

实现原理：调用 findNodesById() 或 findNodesByText() 在节点树中精确查找匹配元素，返回匹配节点的详细属性（类名、边界、可点击性等）。适合在交互前先确认目标元素是否存在。

3. input_text — 文本输入
参数：text（必填）、id（可选，目标输入框资源ID）

实现原理：采用双策略兼容方案：

策略1：ACTION_SET_TEXT（无障碍标准 API，直接设置文本）
策略2（兜底）：将文本写入系统剪贴板（通过主线程 Handler 操作 ClipboardManager），再执行 ACTION_PASTE 粘贴。先全选已有内容再粘贴，实现覆盖输入。
4. press_back — 返回键
实现原理：调用 ClawAccessibilityService.pressBack()，通过无障碍服务的 performGlobalAction(GLOBAL_ACTION_BACK) 模拟系统返回键。

5. press_home — Home 键
实现原理：与返回键同理，调用 performGlobalAction(GLOBAL_ACTION_HOME)，返回桌面。

6. open_recent_apps — 打开最近任务
实现原理：调用 performGlobalAction(GLOBAL_ACTION_RECENTS)，打开系统多任务列表。

7. expand_notifications — 展开通知栏
实现原理：调用 performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)，下拉展开系统通知栏。

8. collapse_notifications — 收起通知栏
实现原理：调用 performGlobalAction(GLOBAL_ACTION_RECENTS) 相关 API 收起通知面板。

9. open_app — 启动应用
参数：package_name（包名，必填）

实现原理：

调用 PackageManager.getLaunchIntentForPackage() 获取启动 Intent 并启动
启动后自动处理厂商链式启动拦截弹窗（每 500ms 检测一次，最多 3 次）：遍历查找"允许"/"允许打开"/"打开"/"Allow"等按钮并自动点击，覆盖小米、华为、OPPO、vivo、三星等主流厂商
10. get_installed_apps — 获取已安装应用列表
参数：keyword（可选，过滤关键词）

实现原理：通过 PackageManager.queryIntentActivities() 查询所有带 CATEGORY_LAUNCHER 的 Intent，获取全部可启动应用的应用名和包名，支持关键词过滤后按字母排序返回。

11. lock_screen — 锁定屏幕
实现原理：调用 performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) 触发系统锁屏（需 API 28+）。

12. take_screenshot — 截图
实现原理：调用 ClawAccessibilityService.takeScreenshot(5000)，使用 Android 11+（API 30）提供的无障碍截图 API takeScreenshot()，将 Bitmap 转为 ARGB_8888 格式后压缩为 PNG 文件保存至应用缓存目录，返回文件绝对路径（可供 send_file 发送给用户）。

13. wait — 等待
参数：duration_ms（等待时长，0~30000ms）

实现原理：Thread.sleep(duration_ms)，阻塞当前工具执行线程，等待 UI 动画、页面加载等异步过程完成。

14. repeat_actions — 重复动作编排
参数：actions（JSON 动作序列）、repeat_count（重复次数）、interval_min_ms/interval_max_ms（轮间随机间隔）

实现原理：这是一个宏工具/编排器，接收其他工具调用的 JSON 数组，按序列循环执行：

用 Gson 解析 actions JSON 数组，每个元素包含 tool 名和 params
禁止递归调用自身和 finish
每轮之间加入 [min, max] 范围内的随机延迟，模拟真人操作节奏
限制：最多 2000 步、总时长不超过 30 分钟
典型场景：刷抖音（[swipe up, wait] × N 次）
15. send_file — 发送文件
参数：file_path（文件绝对路径，必填）

实现原理：检查存储权限（Android 11+ 使用 Environment.isExternalStorageManager()，低版本检查 READ_EXTERNAL_STORAGE），然后从 AppViewModel 获取当前任务所在的消息渠道和消息 ID，调用 ChannelManager.sendFile() 通过原消息渠道（钉钉/飞书/Discord 等）将文件回传给用户。

16. finish — 标记任务完成
参数：summary（完成摘要，必填）

实现原理：这是 Agent 循环的终止信号工具。Agent 调用此工具时，AgentService 识别到任务结束，停止循环并将 summary 作为最终回复发送给用户。

二、手机专属工具（5个）
17. tap — 坐标点击
参数：x、y

实现原理：调用 ClawAccessibilityService.performTap(x, y)，通过无障碍服务的 GestureDescription API 构造单点触摸路径，模拟手指点击指定坐标。

18. long_press — 长按
参数：x、y、duration_ms（默认 1000ms）

实现原理：同 tap，但通过 GestureDescription 将触摸持续时间设为 duration_ms，模拟长按手势。

19. swipe — 滑动
参数：start_x、start_y、end_x、end_y、duration_ms（默认 500ms）

实现原理：调用 ClawAccessibilityService.performSwipe()，构造从起点到终点的线性 GestureDescription，通过无障碍服务注入滑动手势，可用于滚动页面、下拉刷新等。

20. click_by_text — 按文字点击
参数：text（可见文本）

实现原理：先用 findNodesByText(text) 在节点树中查找包含该文本的节点，找到后调用 service.clickNode(node) 执行 ACTION_CLICK，操作结束后 recycleNodes() 释放资源。

21. click_by_id — 按资源 ID 点击
参数：id（如 com.example:id/button）

实现原理：同上，改用 findNodesById(id) 精确匹配资源 ID，再对找到的第一个节点执行点击。

22. search_app_in_store — 打开应用商店搜索
参数：keyword（应用名关键词）

实现原理：读取 Build.MANUFACTURER 识别手机品牌，按预置的品牌→包名映射表（华为/荣耀→应用市场、小米/红米→小米应用商店、OPPO/一加/真我→应用商店、vivo/iQOO→应用商店、三星→Galaxy Store 等）启动对应商店；品牌未命中时依次尝试腾讯应用宝、Google Play 兜底。

三、电视专属工具（9个）
全部继承自 BaseKeyTool，实现原理统一：调用 ClawAccessibilityService.sendKeyEvent(keyCode)，通过无障碍服务注入对应的 KeyEvent，模拟遥控器按键。

工具名	按键	KeyCode
dpad_up	方向键↑	KEYCODE_DPAD_UP
dpad_down	方向键↓	KEYCODE_DPAD_DOWN
dpad_left	方向键←	KEYCODE_DPAD_LEFT
dpad_right	方向键→	KEYCODE_DPAD_RIGHT
dpad_center	确认键	KEYCODE_DPAD_CENTER
volume_up	音量+	KEYCODE_VOLUME_UP
volume_down	音量-	KEYCODE_VOLUME_DOWN
press_menu	菜单键	KEYCODE_MENU
press_power	电源键	KEYCODE_POWER
工具与底层关系总结
LLM Agent
    │
    ▼ 调用工具
ToolRegistry.executeTool()
    │
    ▼ 分派到具体工具
BaseTool.execute()
    │
    ├─ 节点操作 ──▶ AccessibilityNodeInfo API（查找、点击、输入）
    ├─ 手势操作 ──▶ GestureDescription API（tap/swipe/long_press）
    ├─ 全局操作 ──▶ performGlobalAction()（返回/Home/通知栏/锁屏）
    ├─ 按键注入 ──▶ sendKeyEvent()（TV遥控器按键）
    └─ 文件/渠道 ──▶ ChannelManager（send_file回传文件）