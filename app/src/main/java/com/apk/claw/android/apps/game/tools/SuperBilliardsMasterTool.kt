package com.apk.claw.android.apps.game.tools

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.apk.claw.android.ClawApplication
import com.apk.claw.android.appViewModel
import com.apk.claw.android.agent.llm.LlmClientFactory
import com.apk.claw.android.apps.game.super_billiards.aim.NearContactTapMath
import com.apk.claw.android.apps.game.super_billiards.aim.ObservedImpactGeometryMath
import com.apk.claw.android.apps.game.super_billiards.aim.TapOnlyAimCorrectionMath
import com.apk.claw.android.apps.game.super_billiards.aim.TargetPredictionIdentityMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingFastPolicyKnnMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingPowerSelectionMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingArenaSuccessGateMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingArenaTargetStateMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingArenaTurnDeadlineMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingArenaWaitWatchdog
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingCandidateGeometryMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingCueBallStateMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingArenaDecisionContextMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingGreenTargetRecoveryMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingSafePocketMath
import com.apk.claw.android.apps.game.super_billiards.aim.TrainingShotCandidateLockMath
import com.apk.claw.android.core.MatchMode
import com.apk.claw.android.core.MlKitOcrUtils
import com.apk.claw.android.log.CallTracer
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.ScreenshotScaleUtils
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.langchain4j.data.message.ChatMessage
import dev.langchain4j.data.message.ImageContent
import dev.langchain4j.data.message.SystemMessage
import dev.langchain4j.data.message.TextContent
import dev.langchain4j.data.message.UserMessage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FileWriter
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 超级台球大师小游戏的模型游玩工具。
 *
 * 该工具用于在已经进入《超级台球大师》后，基于截图让 gpt-5.5 决策下一步动作，
 * 再通过无障碍执行点击、拖拽、等待、重开等操作。当前版本使用截图级视觉闭环，
 * 并通过本地快路径、分阶段耗时记录和动作感知等待降低非必要延迟。
 */
class SuperBilliardsMasterTool : BaseTool() {

    companion object {
        private const val TAG = "SuperBilliards"
        private const val TOOL_NAME = "game_super_billiards_master"
        private const val GAME_NAME = "超级台球大师"
        private const val MODEL_NAME = "gpt-5.5"
        private const val DEFAULT_MAX_STEPS = 20
        private const val MAX_STEPS = 160
        private const val DEFAULT_STEP_DELAY_MS = 1200L
        private const val POST_WAIT_AFTER_WAIT_MS = 260L
        private const val POST_WAIT_AFTER_LOADING_WAIT_MS = 420L
        private const val POST_WAIT_AFTER_TAP_CHANGED_MS = 180L
        private const val POST_WAIT_AFTER_TAP_UNCERTAIN_MS = 320L
        private const val POST_WAIT_AFTER_DRAG_MS = 280L
        private const val POST_WAIT_AFTER_SHOT_MS = 650L
        private const val CHALLENGE_POST_SHOT_REVIEW_WAIT_MS = 2800L
        private const val CUE_BALL_VISIBLE_COUNT = 1
        private const val POST_WAIT_AFTER_FAILED_ACTION_MS = 220L
        private const val POST_WAIT_DEFAULT_MS = 350L
        private const val VERIFY_SETTLE_AFTER_TAP_MS = 320L
        private const val VERIFY_SETTLE_AFTER_DRAG_MS = 420L
        private const val VERIFY_SETTLE_AFTER_SHOT_MS = 520L
        private const val VERIFY_SETTLE_DEFAULT_MS = 450L
        private const val SCREENSHOT_MAX_LONG_EDGE = 768
        private const val SCREENSHOT_JPEG_QUALITY = 76
        private const val POWER_BAR_X_RATIO = 0.88
        private const val POWER_BAR_START_Y_RATIO = 0.34
        private const val POWER_BAR_END_Y_RATIO = 0.88
        private const val SPIN_PANEL_BUTTON_X_RATIO = 0.045
        private const val SPIN_PANEL_BUTTON_Y_RATIO = 0.19
        private const val SPIN_OPTION_X_RATIO = 0.80
        private const val SPIN_OPTION_HIGH_Y_RATIO = 0.335
        private const val SPIN_OPTION_LOW_Y_RATIO = 0.445
        private const val SPIN_OPTION_LEFT_Y_RATIO = 0.555
        private const val SPIN_OPTION_RIGHT_Y_RATIO = 0.665
        private const val AIM_DRAG_DEFAULT_DURATION_MS = 450L
        private const val AIM_DRAG_AMPLIFICATION = 1.6
        private const val MIN_AIM_DRAG_SCREEN_DISTANCE = 260.0
        private const val LOCAL_AIM_SCAN_STEPS = 96
        private const val LOCAL_AIM_SCAN_DURATION_MS = 180L
        private const val LOCAL_AIM_SCAN_SETTLE_MS = 90L
        private const val LOCAL_AIM_SCAN_RADIUS_RATIO = 0.28
        private const val LOCAL_AIM_CUE_LINE_SAMPLE_COUNT = 32
        private const val LOCAL_AIM_EXTENSION_SAMPLE_COUNT = 24
        private const val LOCAL_AIM_LINE_TUBE_RADIUS = 5
        private const val LOCAL_AIM_CUE_LINE_HIT_RATIO = 0.28
        private const val LOCAL_AIM_EXTENSION_HIT_RATIO = 0.18
        private const val LLM_DECISION_MAX_ATTEMPTS = 3
        private const val LLM_DECISION_RETRY_DELAY_MS = 650L
        private const val GEOMETRY_AIM_MAX_ITERATIONS = 180
        private const val GEOMETRY_AIM_SCREENSHOT_MAX_LONG_EDGE = 1280
        private const val GEOMETRY_AIM_ANGLE_TOLERANCE_DEG = 3.5
        private const val GEOMETRY_AIM_EXTENSION_VISIBLE_TOLERANCE_DEG = 4.2
        private const val GEOMETRY_AIM_MAX_STEP_DEG = 10.0
        private const val GEOMETRY_AIM_MIN_STEP_DEG = 1.6
        private const val GEOMETRY_AIM_DRAG_DURATION_MS = 100L
        private const val GEOMETRY_AIM_SETTLE_MS = 55L
        private const val DIRECTION_CONTROL_X_RATIO = 0.098
        private const val DIRECTION_CONTROL_CENTER_Y_RATIO = 0.30
        private const val DIRECTION_CONTROL_TOP_Y_RATIO = 0.18
        private const val DIRECTION_CONTROL_BOTTOM_Y_RATIO = 0.46
        private const val DIRECTION_CONTROL_PROBE_DRAG_PX = 46.0
        private const val DIRECTION_CONTROL_GHOST_MIN_DRAG_PX = 4.0
        private const val DIRECTION_CONTROL_MIN_DRAG_PX = 8.0
        private const val DIRECTION_CONTROL_MAX_DRAG_PX = 140.0
        private const val DIRECTION_CONTROL_BURST_GAP_MS = 25L
        private const val DIRECTION_CONTROL_MIN_CALIBRATION_DELTA_DEG = 0.35
        private const val GEOMETRY_AIM_EXTENSION_ANGLE_TOLERANCE_DEG = 3.5
        private const val GEOMETRY_AIM_EXTENSION_SEARCH_ARC_DEG = 60.0
        private const val GEOMETRY_AIM_MIN_EXTENSION_HIT_RATIO = 0.18
        private const val GEOMETRY_AIM_MIN_EXTENSION_RUN = 4
        private const val GEOMETRY_AIM_EXTENSION_PIXEL_RADIUS = 2
        private const val GEOMETRY_AIM_SHORT_EXTENSION_SEARCH_ARC_DEG = 18.0
        private const val GEOMETRY_AIM_SHORT_EXTENSION_SAMPLE_COUNT = 14
        private const val GEOMETRY_AIM_MIN_SHORT_EXTENSION_HIT_RATIO = 0.16
        private const val GEOMETRY_AIM_MIN_SHORT_EXTENSION_HITS = 3
        private const val GEOMETRY_AIM_MIN_SHORT_EXTENSION_RUN = 2
        private const val GEOMETRY_AIM_MIN_SHOT_SHORT_EXTENSION_HIT_RATIO = 0.28
        private const val GEOMETRY_AIM_MIN_SHOT_SHORT_EXTENSION_HITS = 4
        private const val GEOMETRY_AIM_MIN_SHOT_SHORT_EXTENSION_RUN = 4
        private const val GEOMETRY_AIM_MAX_PREDICTION_CONTROL_ERROR_DEG = 20.0
        private const val GEOMETRY_AIM_SEPARATION_90_SEARCH_ARC_DEG = 22.0
        private const val GEOMETRY_AIM_MIN_SEPARATION_90_HIT_RATIO = 0.16
        private const val GEOMETRY_AIM_MIN_SEPARATION_90_HITS = 4
        private const val GEOMETRY_AIM_MIN_SEPARATION_90_RUN = 3
        private const val GEOMETRY_AIM_SEPARATION_90_POCKET_TOLERANCE_RADIUS_MULTIPLIER = 1.12
        private const val GEOMETRY_AIM_OBSERVED_CUE_SEARCH_ARC_DEG = 70.0
        private const val GEOMETRY_AIM_OBSERVED_CUE_SCAN_STEP_DEG = 1.0
        private const val GEOMETRY_AIM_MIN_OBSERVED_CUE_HIT_RATIO = 0.34
        private const val GEOMETRY_AIM_MIN_OBSERVED_CUE_HITS = 12
        private const val GEOMETRY_AIM_MIN_OBSERVED_CUE_RUN = 8
        private const val GEOMETRY_AIM_OBSERVED_IMPACT_STABILITY_DEG = 1.5
        private const val GEOMETRY_AIM_OBSERVED_TARGET_IMPACT_DIRECTION_TOLERANCE_DEG = 4.0
        private const val GEOMETRY_AIM_TARGET_PREDICTION_PHYSICS_SELECTION_ARC_DEG = 45.0
        private const val GEOMETRY_AIM_MIN_INDEPENDENT_SHORT_EXTENSION_HIT_RATIO = 0.45
        private const val GEOMETRY_AIM_MIN_INDEPENDENT_SHORT_EXTENSION_HITS = 6
        private const val GEOMETRY_AIM_MIN_INDEPENDENT_SHORT_EXTENSION_RUN = 4
        private const val GEOMETRY_AIM_OBSERVED_GHOST_STABILITY_RADIUS_MULTIPLIER = 0.25
        private const val GEOMETRY_AIM_SHORT_EXTENSION_PIXEL_RADIUS = 3
        private const val GEOMETRY_AIM_SHORT_CUE_TOLERANCE_DEG = 6.0
        private const val GEOMETRY_AIM_GHOST_CUE_LINE_DISTANCE_RADIUS_MULTIPLIER = 0.45
        private const val GEOMETRY_AIM_GHOST_CUE_CLOSE_DISTANCE_RADIUS_MULTIPLIER = 0.65
        private const val GEOMETRY_AIM_PREDICTION_MEMORY_FRAMES = 3
        private const val GEOMETRY_AIM_POCKET_TOLERANCE_RADIUS_MULTIPLIER = 0.70
        private const val GEOMETRY_AIM_POCKET_MIN_TOLERANCE_PX = 16.0
        private const val GEOMETRY_AIM_POCKET_OPENING_RADIUS_MULTIPLIER = 1.62
        private const val GEOMETRY_AIM_POCKET_CLEARANCE_RADIUS_MULTIPLIER = 1.00
        private const val GEOMETRY_AIM_POCKET_MIN_CLEARANCE_RADIUS_MULTIPLIER = 0.20
        private const val GEOMETRY_AIM_GHOST_ONLY_ANGLE_TOLERANCE_DEG = 2.0
        private const val GEOMETRY_AIM_NEAR_CONTACT_DEFAULT_BACKOFF_RADIUS_MULTIPLIER = 2.2
        private const val GEOMETRY_AIM_NEAR_CONTACT_MIN_BACKOFF_RADIUS_MULTIPLIER = 1.5
        private const val GEOMETRY_AIM_NEAR_CONTACT_MAX_BACKOFF_RADIUS_MULTIPLIER = 4.0
        private const val GEOMETRY_AIM_NEAR_CONTACT_ADAPT_STEP_RADIUS_MULTIPLIER = 0.4
        private const val GEOMETRY_AIM_CLICK_EDGE_MARGIN_FRACTION = 0.035
        private const val GEOMETRY_AIM_CLICK_MIN_CUE_RADIUS_MULTIPLIER = 1.55
        private const val GEOMETRY_AIM_CLICK_SETTLE_MS = 180L
        private const val SINGLE_BALL_GHOST_CENTER_TAP_SETTLE_MS = 700L
        private const val SINGLE_BALL_MIDDLE_POCKET_TARGET_RESPONSE_COMPENSATION_DEG = 7.0
        private const val SINGLE_BALL_GHOST_CENTER_FIXED_POWER = 0.50
        private const val GEOMETRY_AIM_CLICK_CONFIRM_RETRY_MS = 220L
        private const val TRAINING_TAP_CORRECTION_MAX_ATTEMPTS = 1
        private const val TRAINING_TAP_CORRECTION_PROBE_DEG = 1.0
        private const val TRAINING_TAP_CORRECTION_MAX_CUE_STEP_DEG = 3.0
        private const val TRAINING_TAP_CORRECTION_MIN_IMPROVEMENT_DEG = 0.45
        private const val TRAINING_TAP_CORRECTION_MIN_CUE_RESPONSE = 0.01
        private const val TRAINING_TAP_CORRECTION_MAX_CUE_RESPONSE = 1.5
        private const val TRAINING_TAP_CORRECTION_MIN_TAP_ANGLE_DELTA_DEG = 0.25
        private const val TRAINING_TAP_CORRECTION_MIN_TANGENTIAL_MOVE_PX = 5.0
        private const val TRAINING_TAP_CORRECTION_EXECUTION_FAILURE_BUDGET = 2
        private const val TRAINING_TAP_CORRECTION_PERCEPTION_FAILURE_BUDGET = 2
        private const val GEOMETRY_AIM_LINE_CLICK_MAX_CUT_WITHOUT_PREDICTION_DEG = 30.0
        private const val GEOMETRY_AIM_LINE_CLICK_REPAIR_MAX_DRAGS = 5
        private const val GEOMETRY_AIM_LINE_CLICK_REPAIR_NO_IMPROVE_MAX = 2
        private const val GEOMETRY_AIM_LINE_CLICK_REPAIR_ERROR_TO_PX = 2.2
        private const val GEOMETRY_AIM_TARGET_PREDICTION_REPAIR_ERROR_TO_PX = 12.0
        private const val GEOMETRY_AIM_RECLICK_MAX_ERROR_DEG = 75.0
        private const val GEOMETRY_AIM_RECLICK_ALWAYS_ERROR_DEG = 35.0
        private const val GEOMETRY_AIM_TABLE_DRAG_MIN_RADIUS_MULTIPLIER = 4.2
        private const val GEOMETRY_AIM_TABLE_DRAG_MAX_SCREEN_FRACTION = 0.46
        private const val GEOMETRY_AIM_TABLE_DRAG_NO_MOVE_MAX = 2
        private const val GEOMETRY_AIM_TABLE_DRAG_STEP_FRACTION = 0.22
        private const val GEOMETRY_AIM_TABLE_DRAG_FINE_STEP_FRACTION = 0.18
        private const val GEOMETRY_AIM_TABLE_DRAG_MAX_STEP_DEG = 6.5
        private const val GEOMETRY_AIM_TABLE_DRAG_MEDIUM_MAX_STEP_DEG = 12.0
        private const val GEOMETRY_AIM_TABLE_DRAG_LARGE_MAX_STEP_DEG = 22.0
        private const val GEOMETRY_AIM_TABLE_DRAG_ACCELERATED_MAX_STEP_DEG = 42.0
        private const val GEOMETRY_AIM_TABLE_DRAG_MIN_EFFECTIVE_PX = 32.0
        private const val GEOMETRY_AIM_TABLE_DRAG_FINE_MIN_EFFECTIVE_PX = 8.0
        private const val GEOMETRY_AIM_TABLE_DRAG_NEAR_MIN_EFFECTIVE_PX = 12.0
        private const val GEOMETRY_AIM_TABLE_DRAG_MEDIUM_MIN_EFFECTIVE_PX = 18.0
        private const val GEOMETRY_AIM_TABLE_DRAG_LEFT_BOUND_RATIO = 0.17
        private const val GEOMETRY_AIM_TABLE_DRAG_RIGHT_BOUND_RATIO = 0.91
        private const val GEOMETRY_AIM_TABLE_DRAG_TOP_BOUND_RATIO = 0.17
        private const val GEOMETRY_AIM_TABLE_DRAG_BOTTOM_BOUND_RATIO = 0.91
        private const val GEOMETRY_AIM_POCKET_CAPTURE_OUTWARD_RADIUS_MULTIPLIER = 0.45
        private const val GEOMETRY_AIM_MIDDLE_POCKET_CAPTURE_OUTWARD_RADIUS_MULTIPLIER = 2.10
        private const val GEOMETRY_AIM_ALIGNED_FRAME_COUNT = 1
        private const val GEOMETRY_AIM_SHOT_POWER = 0.92
        private const val GEOMETRY_AIM_FALLBACK_POWER = 0.52
        private const val GEOMETRY_AIM_MAX_LINE_CLICK_CUT_DEG = 65.0
        private const val SHOT_CANDIDATE_LOCAL_OVERRIDE_MARGIN = 0.055
        private const val SHOT_CANDIDATE_POLICY_WEIGHT = 0.15
        private const val RANKED_UNCLEAR_TARGET_POWER = 1.0
        private const val RANKED_ALIGNED_TARGET_POWER_FLOOR = 0.52
        private const val FAST_SAFETY_REPEAT_MIN_STREAK = 2
        private const val FAST_SAFETY_REPEAT_MAX_BURST = 2
        private const val FAST_RANKED_REPEAT_POWER = 1.0
        private const val GEOMETRY_AIM_STUCK_MIN_IMPROVEMENT_PX = 1.0
        private const val GEOMETRY_AIM_MAX_SCAN_DEG = 360.0
        private const val GEOMETRY_AIM_MIN_SCAN_DELTA_DEG = 0.15
        private const val GEOMETRY_AIM_MAX_REASONABLE_SCAN_DELTA_DEG = 45.0
        private const val GEOMETRY_AIM_BALL_RADIUS_RATIO = 0.024
        private const val GEOMETRY_AIM_LINE_SAMPLE_COUNT = 56
        private const val GEOMETRY_AIM_ANGLE_SCAN_STEP_DEG = 0.5
        private const val GEOMETRY_AIM_SEARCH_ARC_DEG = 125.0
        private const val GEOMETRY_AIM_MIN_GUIDE_HIT_RATIO = 0.08
        private const val GEOMETRY_AIM_OVERLAY_TEXT_SIZE = 26f
        private const val ACTION_CHANGE_THRESHOLD = 0.018
        private const val COORDINATE_SCALE = 1000.0
        private const val SIGNATURE_GRID_COLUMNS = 12
        private const val SIGNATURE_GRID_ROWS = 8
        private const val HIGHLIGHT_PLAYBOOK_ASSET = "game/super_billiards_highlight_playbook.md"
        private const val FAST_POLICY_ASSET = "game/super_billiards_fast_policy.json"
        private const val FAST_POLICY_BAD_OVERRIDE_CONFIDENCE = 0.86
        private const val FAST_POLICY_ALIGNED_DIRECT_POWER = 0.72
        private const val FAST_VLM_REQUEST_TIMEOUT_MS = 8000L
        private const val LOCAL_GEOMETRY_MIN_SCORE = 0.48
        private const val LOCAL_GEOMETRY_RELAXED_MIN_SCORE = 0.54
        private const val LOCAL_GEOMETRY_EXECUTE_MIN_SCORE = 0.66
        private const val LOCAL_GEOMETRY_EXECUTE_MIN_RANK_SCORE = 0.66
        private const val LOCAL_GEOMETRY_EXECUTE_LOCAL_OVERRIDE_RANK_MARGIN = 0.08
        private const val LOCAL_GEOMETRY_EXECUTE_LOW_CUT_MIN_SCORE = 0.64
        private const val LOCAL_GEOMETRY_EXECUTE_LOW_CUT_MAX_DEG = 20.0
        private const val LOCAL_GEOMETRY_EXECUTE_LOW_CUT_RANK_MARGIN = 0.14
        private const val LOCAL_GEOMETRY_EXECUTE_MAX_CUT_DEG = 22.0
        private const val LOCAL_GEOMETRY_EXECUTE_MAX_TARGET_TO_POCKET_NORM = 0.62
        private const val LOCAL_GEOMETRY_LONG_POCKET_DISTANCE_SCORE_PENALTY_START_NORM = 0.42
        private const val LOCAL_GEOMETRY_LONG_POCKET_DISTANCE_SCORE_PENALTY_WEIGHT = 0.30
        private const val LOCAL_GEOMETRY_BAD_POLICY_VETO_CONFIDENCE = 0.60
        private const val LOCAL_GEOMETRY_CHALLENGE_PROBE_LOW_CUT_MIN_SCORE = 0.58
        private const val LOCAL_GEOMETRY_CHALLENGE_PROBE_LOW_CUT_RANK_MARGIN = 0.16
        private const val LOCAL_GEOMETRY_CANDIDATE_REPLAN_EXHAUSTED_MAX_WAITS = 2
        private const val TRAINING_ARENA_TURN_SHOT_DEADLINE_MS = 5000L
        private const val TRAINING_ARENA_MAX_AIM_CANDIDATES_PER_TURN = 2
        private const val TRAINING_ARENA_TARGET_GUIDE_SCAN_STEP_DEG = 1.0
        private const val TRAINING_ARENA_MIN_TARGET_GUIDE_HIT_RATIO = 0.28
        private const val TRAINING_ARENA_MIN_TARGET_GUIDE_HITS = 10
        private const val TRAINING_ARENA_MIN_TARGET_GUIDE_RUN = 8
        private const val TRAINING_ARENA_MIN_TARGET_DISTANCE_RADIUS_MULTIPLIER = 4.5
        private const val TRAINING_ARENA_SAFE_POCKET_UNCERTAINTY_DEG = 0.2
        private const val TRAINING_ARENA_SAFE_POCKET_MIN_CLEARANCE_RADIUS_MULTIPLIER = 0.08
        private const val TRAINING_ARENA_TRANSIENT_OVERLAY_RATIO = 0.30
        private const val TRAINING_CUE_RAW_COMPONENT_MIN_AREA = 3
        private const val TRAINING_CUE_GUIDE_REVIEW_LIMIT = 14
        private const val TRAINING_CUE_RAY_SCAN_STEP_DEG = 5.0
        private const val TRAINING_CUE_RAY_SAMPLE_COUNT = 28
        private const val TRAINING_CUE_RAY_PIXEL_RADIUS = 2
        private const val TRAINING_FRAME_SIGNATURE_COLUMNS = 56
        private const val TRAINING_FRAME_SIGNATURE_ROWS = 24
        private const val TRAINING_FRAME_STABLE_CHANGE_RATIO = 0.012
        private const val TRAINING_POWER_BAR_MIN_MATCHING_PIXELS = 18
        private const val TRAINING_POWER_KNN_MAX_NEAREST_DISTANCE = 0.20
        private const val TRAINING_POWER_LONG_TOTAL_ROUTE_DISTANCE_NORM = 0.50
        private const val TRAINING_POWER_LONG_ROUTE_MINIMUM = 0.88
        private const val LOCAL_GEOMETRY_EXECUTE_ENABLED = false
        private const val LOCAL_GEOMETRY_FAST_MIN_STREAK = 1
        private const val LOCAL_GEOMETRY_MAX_TARGET_BALLS = 12
        private const val LOCAL_GEOMETRY_MAX_CANDIDATES = 8
        private val FAST_VLM_TIMEOUT_EXECUTOR = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "super-billiards-fast-vlm").apply { isDaemon = true }
        }
        private val FAST_TEXT_TAP_TARGETS = listOf(
            "直接进入",
            "开始比赛",
            "开始匹配",
            "开始游戏",
            "快速开始",
            "立即开始",
            "进入比赛",
            "点击继续",
            "确定",
            "确认",
        )
        private val FAST_CHALLENGE_TEXT_TAP_TARGETS = listOf(
            "重新闯关",
            "再试一次",
            "重新挑战",
            "重试",
            "点击继续",
        )
        private val GSON = Gson()

        private const val SYSTEM_PROMPT = """
你是专门操作抖音小游戏《超级台球大师》的视觉自动化助手。
只根据当前截图判断下一步，必须只输出一个 JSON 对象，不要输出解释文本。

核心目标：跑完当前一局。
- 看到可点击的开始、匹配、继续、确认、关闭弹窗按钮：action=tap，并给 target 坐标。
- 默认模式只判断一件事：右侧是否有可用的球杆/竖向蓄力条，且画面处于等待击球状态。
- 如果右侧球杆/蓄力条可用且没有启用方向/旋转控制：screenState=MY_TURN_READY, action=powerShot。
- 如果是开球/抢开/只比力度的开球页：不要瞄准，action=powerShot，可给 power=0.2~1.0。
- 如果明确启用了方向控制且本地几何瞄准开启：不要输出拖杆终点，输出 localAimScan，并给 cueBallCenter、targetBallCenter、targetPocketCenter、aimHandle（可选）等 0~1000 点位；8 球排位还必须给 legalGroup 和 targetLegal=true；工具会先点目标线、必要时桌面拖杆微调并闭环确认后再击球。学习目标是“相对几何关系 -> signed delta_angle”，不是“屏幕某点往哪拖”。
- MY_TURN_READY 时必须输出 shotCandidates 数组，最多 3 个候选；每个候选给 targetBall,targetPocket,cueBallCenter,targetBallCenter,targetPocketCenter,pathBlocked,legalGroup,targetLegal,cueLineHitsTargetBall,targetBallExtensionLineVisible,targetLineEntersPocket。即使最终 action=powerShot，也要尽量给候选；完全看不清才 shotCandidates=[]。
- 每次能看到球桌时输出 tableObjectBallCount 和 tableTotalBallCount：tableObjectBallCount 只数桌面目标球/彩球，不包括白球，当前 8 球训练场初始应约为 8；tableTotalBallCount=目标球/彩球+白球，初始应约为 9；如果加上白球一共 9 颗，不要把 9 填到 tableObjectBallCount；同时输出 cueBallVisible=true/false。
- 普通排位如果当前确实没有可进洞线路或所有线路风险很高：不要花时间转向，保持当前方向 action=powerShot；连续闯关复盘模式不要用不确定 powerShot 消耗杆数，应换其它目标球/袋口，全部不清晰才 action=wait。
- 8 球排位每次我方可击球都必须判断合法球组：legalGroup=solids/stripes/open_table/black_only/unknown，并输出 targetLegal=true/false。
- 合法袋口只有 6 个：top_left/top_middle/top_right/bottom_left/bottom_middle/bottom_right；不存在 left_middle/right_middle/side_middle，中袋不确定就 targetLegal=false。
- 8 球排位/闯关不是斯诺克，不考虑防守/safety；实时操作保持简单：当前瞄准哪个目标球，就只针对这个目标球和目标袋口看预测线；预测不到任何能进方向时，不继续转向，保持当前方向 powerShot，power=1.0。
- 如果明确启用了方向控制但本地几何瞄准未开启，可以先输出 aimDrag 或 aimAndShot；如果明确启用了旋转控制，可以输出 setSpin 或 aimAndShot 携带 spin。
- 如果不是我方回合、球在运动、右侧蓄力条不可用：action=wait。
- 看到胜利、失败、结算、再来一局、返回大厅等结束页：screenState=GAME_OVER, action=finish。
- 未启用对应开关时，不要调整方向，不要拖动球杆角度，不要点左侧旋转面板；不要点击支付/登录/授权等高风险按钮。

坐标协议：tap/drag/aimDrag 坐标使用 0~1000 相对坐标。
powerShot 不需要坐标，工具用右侧蓄力条下拉击球；可选 power=0.2~1.0 覆盖力度。清晰近距离/直线球 0.45~0.60，普通球 0.60~0.76，长距离或需要更多动能 0.76~0.88；只有开球或完全不确定 fallback 用 1.0。
localAimScan 不需要拖杆终点；只给结构化点位：cueBallCenter、targetBallCenter、targetPocketCenter、aimHandle（可选），8 球排位附加 legalGroup、targetLegal，由工具本地计算 ghost ball，记录归一化几何、当前预测线角度误差、delta_angle、拖动校准和闭环剩余误差；先点目标线，必要时桌面拖杆微调并闭环确认后击球。
控制说明：右侧竖条只用于蓄力击球；方向优先由目标线点击/桌面拖杆微调完成，左侧方向条/黄色指示块只作为兜底，不把右侧蓄力条当方向控制。
aimDrag 用于旧版拖动调方向，格式：{"action":"aimDrag","target":{"fromX":500,"fromY":500,"toX":650,"toY":500}}。
aimAndShot 会先按 target 调整方向，再按可选 power=0.2~1.0 击球；可选 spin=high/low/left/right/center。
方向控制原则：不要把白球直接瞄袋口。应选择一个目标球，让白球撞击目标球；目标球碰撞后路线必须让目标球整个圆能过袋口开口，不能只看目标球中心线进入袋口。白球路径如果没有撞到目标球，即使看到白球自身的线或指向袋口，也不是有效延长线。普通排位当前目标没有能进方向时可保持当前方向 powerShot；闯关/smoke 不确定目标时不要朝空线出杆，应改选其它目标袋口或 wait 复查。
setSpin 只设置杆法，不击球，格式：{"action":"setSpin","spin":"low"}。

JSON 格式：
{"screenState":"MY_TURN_READY","action":"powerShot","tableObjectBallCount":8,"tableTotalBallCount":9,"cueBallVisible":true,"confidence":0.9}
{"screenState":"MY_TURN_READY","action":"localAimScan","targetBall":"yellow_1","targetPocket":"top_right","legalGroup":"solids","targetLegal":true,"cueBallCenter":{"x":520,"y":610},"targetBallCenter":{"x":690,"y":260},"targetPocketCenter":{"x":820,"y":130},"pathBlocked":false,"confidence":0.82}
{"screenState":"MY_TURN_READY","action":"aimDrag","target":{"fromX":500,"fromY":500,"toX":650,"toY":500},"targetBall":"yellow","targetPocket":"top_right","aimLineStatus":"needs_adjustment","confidence":0.75}
{"screenState":"MY_TURN_READY","action":"aimAndShot","target":{"fromX":500,"fromY":500,"toX":650,"toY":500},"targetBall":"yellow","targetPocket":"top_right","aimLineStatus":"aligned_to_pocket","spin":"low","confidence":0.75}
{"screenState":"OPPONENT_TURN","action":"wait","confidence":0.8}
{"screenState":"GAME_OVER","action":"finish","confidence":0.95}
{"screenState":"LOBBY","action":"tap","target":{"x":500,"y":900},"confidence":0.85}
"""
        private const val PURE_LLM_FULL_CONTROL_SYSTEM_PROMPT = """
你是《超级台球大师》的纯视觉动作控制器。只根据当前截图决定下一步。
只输出一个合法 JSON 对象；不要 Markdown、不要解释、不要 confidence、不要 reason、不要任何额外字段。

只允许以下五种动作及其字段：
- wait: screenState, action
- finish: screenState, action
- tap: screenState, action, target:{x,y}
- powerShot: screenState, action, power
- aimAndShot: screenState, action, target:{fromX,fromY,toX,toY}, power

坐标必须是截图内 0~1000 相对坐标；power 必须在 0.2~1.0。
如果方向需要改变后再击球，必须在同一次回复输出 aimAndShot；当前方向已经合适才输出 powerShot。
球在运动、不是我方回合或无法安全判断时输出 wait；看到结算/胜负页面输出 finish；只点击清晰可见的开始/匹配/继续/确认/关闭按钮。
禁止输出 localAimScan、aimDrag、setSpin、drag、shotCandidates、目标球/袋口、球数、几何点位、训练字段或任何其它字段。
"""
        private const val FAST_SYSTEM_PROMPT = """
你是《超级台球大师》视觉控制器，只输出 JSON。
动作只用 tap、powerShot、localAimScan、wait、finish。
开始/匹配/确认/关闭弹窗：tap。开球/抢开/只比力度：powerShot，可给 power=0.2..1.0。
如果当前白色瞄准线已撞目标球，且目标球延长线按球半径余量能进袋：powerShot，绝对不要改方向。
MY_TURN_READY 必须带 tableObjectBallCount、tableTotalBallCount 和 cueBallVisible。tableObjectBallCount 只数桌面目标球/彩球，不包括白球，8 球闯关初始约 8；tableTotalBallCount=tableObjectBallCount+白球是否可见，初始约 9；同时带 shotCandidates 数组，最多 3 个候选；每个候选给 targetBall,targetPocket,cueBallCenter,targetBallCenter,targetPocketCenter,pathBlocked,legalGroup,targetLegal,cueLineHitsTargetBall,targetBallExtensionLineVisible,targetLineEntersPocket。完全看不清才 []。
只有当前线没对准、能看清白球/目标球/目标袋，且 8 球排位确认 targetLegal=true 时才 localAimScan；给 cueBallCenter、targetBallCenter、targetPocketCenter、pathBlocked、legalGroup、targetLegal。
8 球排位每次击球都必须输出 legalGroup 和 targetLegal；合法袋口只有 top_left/top_middle/top_right/bottom_left/bottom_middle/bottom_right，不存在 left_middle/right_middle/side_middle。
8 球排位/闯关不是斯诺克，不考虑防守/safety；当前瞄准哪个目标球，就只针对这个目标球和目标袋口看预测线，别的球只作为遮挡背景。普通排位若当前目标预测不到任何能进方向，可直接 powerShot 且 power=1.0；闯关/smoke 不确定目标时不要朝空线出杆。
普通排位没有好球/不确定好球：powerShot 保持当前方向，power=1.0；闯关/smoke 应改选其它目标袋口或 wait 复查。非我方回合/球在动：wait。结算：finish。
 localAimScan 不要给拖动坐标；工具会先点目标线，必要时桌面拖杆微调并闭环确认后击球。
JSON 必带 screenState,action,confidence；能看到球桌时带 tableObjectBallCount,tableTotalBallCount,cueBallVisible；瞄准时带 targetBall,targetPocket,aimLineStatus,cueLineHitsTargetBall,targetBallExtensionLineVisible,targetLineEntersPocket。
"""
    }

    override fun getName(): String = TOOL_NAME

    override fun getDisplayName(): String = "超级台球大师-模型游玩"

    override fun getDescriptionEN(): String =
        "Play the Douyin mini game Super Billiards Master with a screenshot-based VLM loop. The tool captures screenshots, asks gpt-5.5 for the next game action, executes slow accessibility actions, and records a play trajectory."

    override fun getDescriptionCN(): String =
        "基于截图和 gpt-5.5 操作抖音小游戏《超级台球大师》：模型只输出 tap、drag、powerShot、wait、askHuman、finish 等低层动作；工具执行动作、验证画面变化并保存游玩轨迹。"

    override fun getParameters(): List<ToolParameter> = listOf(
        ToolParameter("goal", "string", "本次模型游玩目标，默认处理弹窗后进入八球排位赛，开始比赛，并在轮到我方时通过右侧下拉蓄力击球", false),
        ToolParameter("max_steps", "number", "最大视觉决策步数，默认 20，最多 160；传 0 表示不设步数上限，直到识别到结束页才退出", false),
        ToolParameter("step_delay_ms", "number", "每步执行动作后的等待时间，默认 1200ms", false),
        ToolParameter("execute_actions", "boolean", "是否真正执行模型动作；false 时只截图和记录模型判断，默认 true", false),
        ToolParameter("save_screenshots", "boolean", "是否保存每步截图到轨迹目录，默认 false；调试时可设为 true", false),
        ToolParameter("enable_highlight_playbook", "boolean", "是否把离线高光短手册注入视觉提示；默认 false，当前只用于识别标签，不执行杆法/方向", false),
        ToolParameter("enable_aim_control", "boolean", "是否允许模型通过 aimDrag/aimAndShot 调整球杆方向；默认 false", false),
        ToolParameter("pure_llm_full_control", "boolean", "是否仅让大模型按最小动作契约决定 wait/finish/tap/powerShot/aimAndShot；默认 false", false),
        ToolParameter("enable_spin_control", "boolean", "是否允许模型通过 setSpin/aimAndShot 使用左侧旋转面板；默认 false", false),
        ToolParameter("strict_aim_confirmation", "boolean", "方向控制开启时是否要求先确认目标球延长线指向袋口再击球；默认 false", false),
        ToolParameter("local_aim_scan", "boolean", "方向控制开启且未对准时，是否由工具本地持续旋转球杆并用图像检测目标球延长线对准袋口中心；默认 false", false),
        ToolParameter("challenge_mode", "boolean", "是否启用闯关调试模式：成功进填写球局信息页才结束；失败页由 stop_on_challenge_miss 决定停机复盘或重开；默认 false", false),
        ToolParameter("challenge_target_balls", "number", "challenge_mode 下本次闯关目标进球数；1 表示单杆调试，8 表示 8 球连续闯关，默认 1", false),
        ToolParameter("stop_on_challenge_miss", "boolean", "challenge_mode 下识别到没中/重新闯关页时是否停止等待复盘，而不是自动点重新闯关；默认跟随 challenge_mode", false),
        ToolParameter("max_misses", "number", "challenge_mode 下最多允许不中次数，默认 5", false),
        ToolParameter("game_mode", "string", "当前玩法模式标签，例如 8_ball_ranked / 8_ball_match / snooker / single_challenge；仅用于训练样本记录，默认 unknown", false),
        ToolParameter("training_fixed_shot_power", "number", "仅本次训练场击球使用的临时固定力度；不传则按训练策略计算，范围 0.05~1.0", false),
        ToolParameter("training_ghost_tap_lead_deg", "number", "单球训练场仅用一次幽灵球点击时，对屏幕点击射线附加的小角度校准；默认 0，范围 -8~8 度", false),
        ToolParameter("training_ghost_tap_radial_lead_px", "number", "单球训练场幽灵点击沿母球射线的像素校准；默认 0，范围 -12~12 像素", false),
        ToolParameter("training_target_contact_lead_deg", "number", "单球训练场的接触点安全校准：沿目标球碰撞圆移动幽灵球中心后只点一次；默认 0，范围 -18~18 度", false),
        ToolParameter("record_training_samples", "boolean", "是否额外保存每杆训练样本到 training_samples.jsonl，默认 true", false),
        ToolParameter("save_training_screenshots", "boolean", "记录训练样本时是否保存每步截图，默认跟随 record_training_samples", false),
        ToolParameter("fast_vlm_mode", "boolean", "是否使用短 system/user prompt 降低 VLM 延迟；默认 false", false),
        ToolParameter("fast_vlm_timeout_ms", "number", "fast_vlm_mode 下单次 VLM 软超时毫秒，默认 8000，超时后走本地候选/满力兜底", false),
        ToolParameter("llm_select_shot_candidate", "boolean", "临时调试开关：候选目标球/袋口由大模型判断，本地几何候选只记录不自动执行；默认 false", false),
        ToolParameter("training_ui_action", "string", "训练场外层控制专用：direct_tap、direct_swipe、retry_training_attempt 或 advance_training_position；传入后只执行该明确手势或流程并立即返回，不进入击球循环", false),
        ToolParameter("training_ui_x", "number", "training_ui_action=direct_tap 的屏幕 X 坐标", false),
        ToolParameter("training_ui_y", "number", "training_ui_action=direct_tap 的屏幕 Y 坐标", false),
        ToolParameter("training_ui_from_x", "number", "training_ui_action=direct_swipe 的起点 X 坐标", false),
        ToolParameter("training_ui_from_y", "number", "training_ui_action=direct_swipe 的起点 Y 坐标", false),
        ToolParameter("training_ui_to_x", "number", "training_ui_action=direct_swipe 的终点 X 坐标", false),
        ToolParameter("training_ui_to_y", "number", "training_ui_action=direct_swipe 的终点 Y 坐标", false),
        ToolParameter("training_ui_duration_ms", "number", "训练场外层直接手势的持续时间，默认 450ms", false),
        ToolParameter("model_name", "string", "视觉决策模型名，默认使用系统配置模型；例如 gpt-5.5", false)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行，无法截图或执行小游戏动作")

        val requestedMaxSteps = optionalNumber(params, "max_steps", DEFAULT_MAX_STEPS.toDouble())
            .roundToInt()
        val unlimitedSteps = requestedMaxSteps <= 0
        val maxSteps = if (unlimitedSteps) Int.MAX_VALUE else requestedMaxSteps.coerceIn(1, MAX_STEPS)
        val maxStepsLabel = if (unlimitedSteps) "unlimited" else maxSteps.toString()
        val stepDelayMs = optionalNumber(params, "step_delay_ms", DEFAULT_STEP_DELAY_MS.toDouble())
            .toLong()
            .coerceIn(0L, 5000L)
        val executeActions = optionalBoolean(params, "execute_actions", true)
        val trainingUiAction = optionalString(params, "training_ui_action", "")
            .trim()
            .lowercase(Locale.ROOT)
        if (trainingUiAction.isNotEmpty()) {
            return executeTrainingUiAction(
                service = service,
                params = params,
                action = trainingUiAction,
                executeActions = executeActions,
            )
        }
        val saveScreenshots = optionalBoolean(params, "save_screenshots", false)
        val enableHighlightPlaybook = optionalBoolean(params, "enable_highlight_playbook", false)
        val enableAimControl = optionalBoolean(params, "enable_aim_control", false)
        val pureLlmFullControl = optionalBoolean(params, "pure_llm_full_control", false)
        val enableSpinControl = optionalBoolean(params, "enable_spin_control", false)
        val strictAimConfirmation = if (pureLlmFullControl) false else optionalBoolean(params, "strict_aim_confirmation", false)
        val challengeMode = optionalBoolean(params, "challenge_mode", false)
        val challengeTargetBalls = optionalNumber(params, "challenge_target_balls", 1.0).roundToInt().coerceIn(1, 15)
        val localAimScan = if (pureLlmFullControl) false else optionalBoolean(params, "local_aim_scan", enableAimControl)
        val stopOnChallengeMiss = optionalBoolean(params, "stop_on_challenge_miss", challengeMode)
        val maxMisses = optionalNumber(params, "max_misses", 5.0).roundToInt().coerceIn(1, 20)
        val requestedGameMode = optionalString(params, "game_mode", "unknown").trim().ifEmpty { "unknown" }
        val recordTrainingSamples = optionalBoolean(params, "record_training_samples", true)
        val saveTrainingScreenshots = optionalBoolean(params, "save_training_screenshots", recordTrainingSamples)
        val requestedFastVlmMode = optionalBoolean(params, "fast_vlm_mode", false)
        val maxVlmTimeoutMs = if (pureLlmFullControl) 60_000L else 30_000L
        val fastVlmTimeoutMs = optionalNumber(params, "fast_vlm_timeout_ms", FAST_VLM_REQUEST_TIMEOUT_MS.toDouble())
            .toLong()
            .coerceIn(3000L, maxVlmTimeoutMs)
        val llmSelectShotCandidate = optionalBoolean(params, "llm_select_shot_candidate", false)
        val trainingFixedShotPower = optionalNumber(params, "training_fixed_shot_power", -1.0)
            .takeIf { it in 0.05..1.0 }
        val trainingArenaMode = challengeMode && stopOnChallengeMiss && !llmSelectShotCandidate
        val singleBallTrainingMode = trainingArenaMode
        val gameMode = if (
            trainingArenaMode && normalizePolicyText(requestedGameMode) in setOf("unknown", "8_ball_ranked", "8ball_ranked", "ranked_8_ball")
        ) {
            "8_ball_training_arena"
        } else {
            requestedGameMode
        }
        val fastVlmMode = requestedFastVlmMode || trainingArenaMode
        val tapOnlyAim = trainingArenaMode
        val highlightPlaybook = if (enableHighlightPlaybook) loadHighlightPlaybook() else null
        val defaultGoal = if (challengeMode) {
            val challengeScene = if (challengeTargetBalls == 1) {
                "当前目标是用户已摆好的单球单杆训练/闯关场：1 颗目标球加白球共 2 颗，只允许一杆。"
            } else {
                "当前目标是用户已摆好的连续训练/闯关场：$challengeTargetBalls 颗目标球加白球共 ${challengeTargetBalls + 1} 颗，最多连续 $challengeTargetBalls 杆清完全部目标球。"
            }
            if (stopOnChallengeMiss) {
                "$challengeScene 失败/重试页立即停止复盘重训，不点击重新闯关；只有出现填写球局信息才算成功。不要进入 8 球排位、晋级赛、匹配或普通整局比赛。"
            } else {
                "$challengeScene 失败/重试页只点重新闯关，直到出现填写球局信息才算成功。不要进入 8 球排位、晋级赛、匹配或普通整局比赛。"
            }
        } else {
            "处理所有弹窗和广告；在大厅进入八球排位赛；开始比赛；对局中判断是否轮到我方，看到右侧可用蓄力条时下拉蓄力并松手击球，否则等待。"
        }
        val goal = optionalString(
            params,
            "goal",
            defaultGoal
        )

        val sessionDir = createSessionDir()
        val sessionId = sessionDir.name
        val logFile = File(sessionDir, "trajectory.jsonl")
        val trainingFile = File(sessionDir, "training_samples.jsonl")
        val modelName = optionalString(params, "model_name", MODEL_NAME)
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: MODEL_NAME
        val llmClient = LlmClientFactory.create(
            appViewModel.getSkillAgentConfig().copy(
                modelName = modelName,
                maxIterations = maxSteps,
                temperature = 0.0,
                thinkingEffort = "minimal",
                requestTimeoutMs = fastVlmTimeoutMs
            )
        )
        val fastShotPolicy = loadFastShotPolicy()
        val realtimeVlmEnabled = !trainingArenaMode

        val stateCounts = linkedMapOf<String, Int>()
        val actionCounts = linkedMapOf<String, Int>()
        val stepSummaries = mutableListOf<Map<String, Any?>>()
        var finalState = "UNKNOWN"
        var stoppedBy = if (unlimitedSteps) "waiting_for_game_over" else "max_steps"
        var totalLatencyMs = 0L
        var missCount = 0
        var previousMissStep = 0
        var lastShotAttemptStep: Int? = null
        var lastShotPowerResultLog: Map<String, Any?>? = null
        var challengeShotAwaitingReview = false
        var challengeShotAttemptCount = 0
        var challengeContinuedAfterShotCount = 0
        var challengeConfirmedObjectBallsPottedCount = 0
        var lastChallengeShotObjectBallCountBefore: Int? = null
        var lastChallengeShotObjectBallCountBeforeReliable = false
        var lastChallengeShotStepForBallCount: Int? = null
        var challengeCurrentAttemptMinObjectBallCount: Int? = null
        var challengeShotLimitResultWaitCount = 0
        var challengeForceResetNextReady = false
        var trainingArenaClearObservationStreak = 0
        var consecutiveRankedSafetyShots = 0
        var consecutiveLocalSafetyFastShots = 0
        val rejectedLocalGeometryCandidateIds = linkedSetOf<String>()
        var consecutiveCandidateReplanWaits = 0
        var trainingLockedTargetBallCenter: ScreenPoint? = null
        var trainingLockedTargetBallRadius: Double? = null
        var trainingPendingTargetBallCenter: ScreenPoint? = null
        var trainingPendingTargetBallRadius: Double? = null
        var trainingLockedShotCandidate: LockedShotCandidate? = null
        var trainingTurnReadyStartedAtMs: Long? = null
        var trainingFallbackDirectionRestored = false
        var trainingReplanDirectionRestored = false
        var consecutiveTrainingStaleLockWaits = 0
        var maxTrainingStaleLockWaitStreak = 0
        var consecutiveScreenshotFailures = 0
        var totalScreenshotFailures = 0
        var lastValidScreenshotPath: String? = null
        var trainingTurnId = 1
        val trainingCueBallTracker = TrainingCueBallStateMath.Tracker()
        val trainingWaitWatchdog = TrainingArenaWaitWatchdog.Tracker()
        var previousTrainingFrameSignature: TrainingArenaFrameSignature? = null

        fun resetTrainingArenaTargetState(
            reason: String,
            decision: JsonObject? = null,
            staleLockReset: Boolean = false,
        ) {
            val previousTargetLock = trainingLockedTargetBallCenter
            val previousShotCandidateLock = trainingLockedShotCandidate
            trainingLockedTargetBallCenter = null
            trainingLockedTargetBallRadius = null
            trainingPendingTargetBallCenter = null
            trainingPendingTargetBallRadius = null
            trainingLockedShotCandidate = null
            trainingTurnReadyStartedAtMs = null
            trainingFallbackDirectionRestored = false
            trainingReplanDirectionRestored = false
            consecutiveTrainingStaleLockWaits = 0
            consecutiveCandidateReplanWaits = 0
            rejectedLocalGeometryCandidateIds.clear()
            decision?.apply {
                addProperty("trainingTurnStateResetReason", reason)
                addProperty("trainingTargetStateResetReason", reason)
                if (staleLockReset) {
                    addProperty("staleLockReset", true)
                    addProperty("shotFired", false)
                }
                previousTargetLock?.let {
                    add("trainingPreviousTargetLockBeforeResetPx", GSON.toJsonTree(mapOf("x" to it.x, "y" to it.y)))
                }
                previousShotCandidateLock?.let {
                    add("trainingPreviousShotCandidateLockBeforeReset", GSON.toJsonTree(it.toMap()))
                }
            }
        }

        fun unlockTrainingShotCandidate(
            decision: JsonObject,
            transition: TrainingShotCandidateLockMath.Transition,
        ) {
            val lockedCandidate = trainingLockedShotCandidate ?: return
            decision.add("trainingShotCandidateLockBeforeUnlock", GSON.toJsonTree(lockedCandidate.toMap()))
            decision.addProperty("candidateUnlockReason", transition.unlockReason?.name ?: "UNKNOWN")
            decision.addProperty("candidateWasPhysicallyInvalid", transition.candidateWasPhysicallyInvalid)
            decision.addProperty("candidateWasExecutionUnresponsive", transition.candidateWasExecutionUnresponsive)
            decision.addProperty("candidateWasPerceptionUncertain", transition.candidateWasPerceptionUncertain)
            trainingLockedShotCandidate = null
        }

        var step = 1
        while (unlimitedSteps || step <= maxSteps) {
            val stepStartedAtMs = System.currentTimeMillis()
            val stepLatency = StepLatency()
            val rawScreenW = service.getScreenWidth().takeIf { it > 0 }
            val rawScreenH = service.getScreenHeight().takeIf { it > 0 }
            val targetWidth = ScreenshotScaleUtils.targetWidthForMaxLongEdge(
                screenWidth = rawScreenW,
                screenHeight = rawScreenH,
                maxLongEdge = SCREENSHOT_MAX_LONG_EDGE,
            )
            val captureStartedAtMs = System.currentTimeMillis()
            val bitmap = takeScreenshotWithRetry(service, 2500L, targetWidth)
            stepLatency.captureMs = System.currentTimeMillis() - captureStartedAtMs
            if (bitmap == null) {
                consecutiveScreenshotFailures += 1
                totalScreenshotFailures += 1
                val screenshotFailureLimitReached = TrainingArenaTargetStateMath.shouldStopAfterScreenshotFailure(
                    consecutiveFailureCount = consecutiveScreenshotFailures,
                )
                stepLatency.postWaitMs = if (screenshotFailureLimitReached) 0L else 800L
                stepLatency.totalStepMs = System.currentTimeMillis() - stepStartedAtMs + stepLatency.postWaitMs
                appendRecord(logFile, mapOf(
                    "step" to step,
                    "status" to if (screenshotFailureLimitReached) {
                        "consecutive_screenshot_failure_limit"
                    } else {
                        "screenshot_failed_retry_continue"
                    },
                    "game" to GAME_NAME,
                    "consecutive_screenshot_failure_count" to consecutiveScreenshotFailures,
                    "total_screenshot_failure_count" to totalScreenshotFailures,
                    "screenshot_failure_limit" to TrainingArenaTargetStateMath.DEFAULT_SCREENSHOT_FAILURE_LIMIT,
                    "last_valid_screenshot" to lastValidScreenshotPath,
                    "aim_control_trainable" to false,
                    "candidate_selection_trainable" to false,
                    "stopped_by" to "consecutive_screenshot_failure_limit".takeIf { screenshotFailureLimitReached },
                    "latency" to stepLatency.toMap(),
                    "timestamp" to System.currentTimeMillis(),
                ))
                if (screenshotFailureLimitReached) {
                    stoppedBy = "consecutive_screenshot_failure_limit"
                    finalState = "SCREENSHOT_FAILURE_LIMIT"
                    Log.e(TAG, "[$GAME_NAME] step=$step screenshot failed $consecutiveScreenshotFailures consecutive times; stop")
                    break
                }
                Log.w(TAG, "[$GAME_NAME] step=$step screenshot failed after retries; wait and continue count=$consecutiveScreenshotFailures")
                Thread.sleep(800L)
                step += 1
                continue
            }
            consecutiveScreenshotFailures = 0

            val imageWidth = bitmap.width
            val imageHeight = bitmap.height
            val screenW = rawScreenW ?: imageWidth
            val screenH = rawScreenH ?: imageHeight
            val screenshotFile = if (saveScreenshots || saveTrainingScreenshots || fastVlmMode) File(sessionDir, "step_${step}.jpg") else null
            var encodedImage: String? = null
            val beforeSignature: ImageSignature
            val fastDecision: JsonObject?
            val localBallCountObservation: LocalBallCountObservation?
            val trainingFrameContext: TrainingArenaFrameContext?

            try {
                val screenshotSaveStartedAtMs = System.currentTimeMillis()
                screenshotFile?.let {
                    saveScreenshot(bitmap, it)
                    lastValidScreenshotPath = it.absolutePath
                }
                stepLatency.screenshotSaveMs = System.currentTimeMillis() - screenshotSaveStartedAtMs
                val signatureStartedAtMs = System.currentTimeMillis()
                beforeSignature = imageSignature(bitmap)
                stepLatency.signatureMs = System.currentTimeMillis() - signatureStartedAtMs
                localBallCountObservation = detectLocalBallCountObservation(bitmap, screenW, screenH)
                trainingFrameContext = if (trainingArenaMode) {
                    observeTrainingArenaFrame(bitmap, screenW, screenH, previousTrainingFrameSignature).also {
                        previousTrainingFrameSignature = it.signature
                    }
                } else {
                    null
                }
                fastDecision = if (fastVlmMode) {
                    val localDetectStartedAtMs = System.currentTimeMillis()
                    val decision = if (llmSelectShotCandidate) {
                        detectFastTextDecision(service, screenW, screenH, challengeMode)
                    } else {
                        detectFastDecision(
                            service = service,
                            bitmap = bitmap,
                            screenW = screenW,
                            screenH = screenH,
                            challengeMode = challengeMode,
                            step = step,
                            hasPreviousShotAttempt = lastShotAttemptStep != null,
                            gameMode = gameMode,
                            consecutiveRankedSafetyShots = consecutiveRankedSafetyShots,
                            consecutiveLocalSafetyFastShots = consecutiveLocalSafetyFastShots,
                            fastShotPolicy = fastShotPolicy,
                            rejectedCandidateIds = rejectedLocalGeometryCandidateIds,
                            trainingArenaMode = trainingArenaMode,
                            singleBallTrainingMode = singleBallTrainingMode,
                            trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                            trainingPendingTargetBallCenter = trainingPendingTargetBallCenter,
                            trainingFallbackDirectionRestored = trainingFallbackDirectionRestored,
                            trainingReplanDirectionRestored = trainingReplanDirectionRestored,
                            trainingCueBallTracker = trainingCueBallTracker,
                            trainingFrameContext = trainingFrameContext,
                        )
                    }
                    decision.also {
                        stepLatency.localDetectMs = System.currentTimeMillis() - localDetectStartedAtMs
                    }
                } else {
                    null
                }
                if (fastDecision == null && realtimeVlmEnabled) {
                    val encodeStartedAtMs = System.currentTimeMillis()
                    encodedImage = encodeScreenshot(bitmap)
                    stepLatency.encodeMs = System.currentTimeMillis() - encodeStartedAtMs
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }

            var answer = ""
            var llmLatencyMs = 0L
            var llmAttempts = 0
            var parsedDecision: JsonObject? = fastDecision
            var lastDecisionError = "unknown"
            fun buildFastFallbackDecision(): JsonObject {
                val fallbackStartedAtMs = System.currentTimeMillis()
                return try {
                    fallbackDecisionAfterLlmTimeout(
                        screenshotFile = screenshotFile,
                        service = service,
                        screenW = screenW,
                        screenH = screenH,
                        step = step,
                        hasPreviousShotAttempt = lastShotAttemptStep != null,
                        gameMode = gameMode,
                        consecutiveRankedSafetyShots = consecutiveRankedSafetyShots,
                        consecutiveLocalSafetyFastShots = consecutiveLocalSafetyFastShots,
                        timeoutMs = fastVlmTimeoutMs,
                        fastShotPolicy = fastShotPolicy,
                        llmSelectShotCandidate = llmSelectShotCandidate,
                        challengeMode = challengeMode,
                        rejectedCandidateIds = rejectedLocalGeometryCandidateIds,
                        trainingArenaMode = trainingArenaMode,
                        singleBallTrainingMode = singleBallTrainingMode,
                        trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                        trainingPendingTargetBallCenter = trainingPendingTargetBallCenter,
                        trainingFallbackDirectionRestored = trainingFallbackDirectionRestored,
                        trainingReplanDirectionRestored = trainingReplanDirectionRestored,
                        trainingCueBallTracker = trainingCueBallTracker,
                        trainingFrameContext = trainingFrameContext,
                    )
                } finally {
                    stepLatency.fallbackMs += System.currentTimeMillis() - fallbackStartedAtMs
                }
            }
            if (fastDecision != null) {
                answer = GSON.toJson(fastDecision)
                lastDecisionError = "fast_text_decision"
            } else if (!realtimeVlmEnabled) {
                parsedDecision = buildFastFallbackDecision()
                answer = GSON.toJson(parsedDecision)
                lastDecisionError = "challenge_realtime_vlm_disabled_fallback"
                appendRecord(logFile, mapOf(
                    "step" to step,
                    "status" to "challenge_realtime_vlm_disabled_fallback",
                    "screenshot" to screenshotFile?.absolutePath,
                    "llm_latency_ms" to 0L,
                    "timestamp" to System.currentTimeMillis(),
                ))
            } else {
                val promptBuildStartedAtMs = System.currentTimeMillis()
                val userPrompt = buildUserPrompt(
                    step = step,
                    maxStepsLabel = maxStepsLabel,
                    goal = goal,
                    imageWidth = imageWidth,
                    imageHeight = imageHeight,
                    executeActions = executeActions,
                    recentSteps = stepSummaries.takeLast(5),
                    highlightPlaybook = highlightPlaybook,
                    enableAimControl = enableAimControl,
                    enableSpinControl = enableSpinControl,
                    strictAimConfirmation = strictAimConfirmation,
                    localAimScan = localAimScan,
                    pureLlmFullControl = pureLlmFullControl,
                    challengeMode = challengeMode,
                    stopOnChallengeMiss = stopOnChallengeMiss,
                    challengeTargetBalls = challengeTargetBalls,
                    challengeShotAttemptCount = challengeShotAttemptCount,
                    challengeContinuedAfterShotCount = challengeContinuedAfterShotCount,
                    missCount = missCount,
                    maxMisses = maxMisses,
                    fastVlmMode = fastVlmMode,
                    llmSelectShotCandidate = llmSelectShotCandidate,
                )

                val messages = listOf<ChatMessage>(
                    SystemMessage.from(
                        when {
                            pureLlmFullControl -> PURE_LLM_FULL_CONTROL_SYSTEM_PROMPT
                            fastVlmMode -> FAST_SYSTEM_PROMPT
                            else -> SYSTEM_PROMPT
                        }
                    ),
                    UserMessage.from(
                        ImageContent.from(encodedImage.orEmpty(), "image/jpeg"),
                        TextContent(userPrompt)
                    )
                )
                stepLatency.promptBuildMs = System.currentTimeMillis() - promptBuildStartedAtMs

                for (attempt in 1..LLM_DECISION_MAX_ATTEMPTS) {
                    llmAttempts = attempt
                    val llmStart = System.currentTimeMillis()
                    try {
                        val response = CallTracer.trackLlm(
                            model = modelName,
                            hasImageInput = true,
                            messages = messages,
                            iteration = step,
                        ) {
                            callLlmWithTimeout(
                                llmClient = llmClient,
                                messages = messages,
                                timeoutMs = fastVlmTimeoutMs,
                            )
                        }
                        val attemptLatencyMs = System.currentTimeMillis() - llmStart
                        llmLatencyMs += attemptLatencyMs
                        stepLatency.vlmMs += attemptLatencyMs
                        answer = response.text?.trim().orEmpty()
                        if (answer.isBlank()) {
                            lastDecisionError = "empty_response"
                            appendRecord(logFile, mapOf(
                                "step" to step,
                                "status" to if (attempt < LLM_DECISION_MAX_ATTEMPTS) "empty_llm_answer_retry" else "empty_llm_answer_failed",
                                "attempt" to attempt,
                                "max_attempts" to LLM_DECISION_MAX_ATTEMPTS,
                                "screenshot" to screenshotFile?.absolutePath,
                                "llm_latency_ms" to attemptLatencyMs,
                                "timestamp" to System.currentTimeMillis(),
                            ))
                            if (step == 1 && attempt == 1) {
                                parsedDecision = fastStartTapFallbackDecision()
                                answer = GSON.toJson(parsedDecision)
                                break
                            }
                            if (fastVlmMode) {
                                parsedDecision = buildFastFallbackDecision()
                                answer = GSON.toJson(parsedDecision)
                                lastDecisionError = "empty_response_fast_fallback"
                                appendRecord(logFile, mapOf(
                                    "step" to step,
                                    "status" to "fast_empty_response_fallback",
                                    "attempt" to attempt,
                                    "max_attempts" to LLM_DECISION_MAX_ATTEMPTS,
                                    "screenshot" to screenshotFile?.absolutePath,
                                    "llm_latency_ms" to attemptLatencyMs,
                                    "timestamp" to System.currentTimeMillis(),
                                ))
                                break
                            }
                            if (fastVlmMode && attemptLatencyMs >= fastVlmTimeoutMs) {
                                parsedDecision = buildFastFallbackDecision()
                                answer = GSON.toJson(parsedDecision)
                                lastDecisionError = "empty_response_fast_fallback"
                                appendRecord(logFile, mapOf(
                                    "step" to step,
                                    "status" to "fast_timeout_fallback",
                                    "attempt" to attempt,
                                    "max_attempts" to LLM_DECISION_MAX_ATTEMPTS,
                                    "screenshot" to screenshotFile?.absolutePath,
                                    "llm_latency_ms" to attemptLatencyMs,
                                    "timestamp" to System.currentTimeMillis(),
                                ))
                                break
                            }
                        } else {
                            val parseStartedAtMs = System.currentTimeMillis()
                            parsedDecision = parseDecision(answer)
                            stepLatency.parseMs += System.currentTimeMillis() - parseStartedAtMs
                            if (parsedDecision != null) break
                            lastDecisionError = "parse_failed"
                            appendRecord(logFile, mapOf(
                                "step" to step,
                                "status" to if (attempt < LLM_DECISION_MAX_ATTEMPTS) "parse_failed_retry" else "parse_failed_final",
                                "attempt" to attempt,
                                "max_attempts" to LLM_DECISION_MAX_ATTEMPTS,
                                "answer" to answer.take(2000),
                                "screenshot" to screenshotFile?.absolutePath,
                                "llm_latency_ms" to attemptLatencyMs,
                                "timestamp" to System.currentTimeMillis(),
                            ))
                            if (fastVlmMode) {
                                parsedDecision = buildFastFallbackDecision()
                                answer = GSON.toJson(parsedDecision)
                                lastDecisionError = "parse_failed_fast_fallback"
                                appendRecord(logFile, mapOf(
                                    "step" to step,
                                    "status" to if (attemptLatencyMs >= fastVlmTimeoutMs) "fast_timeout_fallback" else "fast_parse_failed_fallback",
                                    "attempt" to attempt,
                                    "max_attempts" to LLM_DECISION_MAX_ATTEMPTS,
                                    "screenshot" to screenshotFile?.absolutePath,
                                    "llm_latency_ms" to attemptLatencyMs,
                                    "timestamp" to System.currentTimeMillis(),
                                ))
                                break
                            }
                        }
                    } catch (e: Exception) {
                        val attemptLatencyMs = System.currentTimeMillis() - llmStart
                        llmLatencyMs += attemptLatencyMs
                        stepLatency.vlmMs += attemptLatencyMs
                        lastDecisionError = e.message ?: e.javaClass.simpleName
                        Log.e(TAG, "VLM 决策失败 attempt=$attempt/$LLM_DECISION_MAX_ATTEMPTS: ${e.message}", e)
                        appendRecord(logFile, mapOf(
                            "step" to step,
                            "status" to if (attempt < LLM_DECISION_MAX_ATTEMPTS) "llm_failed_retry" else "llm_failed_final",
                            "attempt" to attempt,
                            "max_attempts" to LLM_DECISION_MAX_ATTEMPTS,
                            "error" to e.message,
                            "screenshot" to screenshotFile?.absolutePath,
                            "llm_latency_ms" to attemptLatencyMs,
                            "timestamp" to System.currentTimeMillis(),
                        ))
                        if (fastVlmMode) {
                            parsedDecision = buildFastFallbackDecision()
                            answer = GSON.toJson(parsedDecision)
                            lastDecisionError = "exception_fast_fallback"
                            appendRecord(logFile, mapOf(
                                "step" to step,
                                "status" to if (attemptLatencyMs >= fastVlmTimeoutMs) "fast_timeout_fallback" else "fast_exception_fallback",
                                "attempt" to attempt,
                                "max_attempts" to LLM_DECISION_MAX_ATTEMPTS,
                                "screenshot" to screenshotFile?.absolutePath,
                                "llm_latency_ms" to attemptLatencyMs,
                                "timestamp" to System.currentTimeMillis(),
                            ))
                            break
                        }
                    }
                    if (parsedDecision == null && attempt < LLM_DECISION_MAX_ATTEMPTS) {
                        Thread.sleep(LLM_DECISION_RETRY_DELAY_MS)
                    }
                }
            }
            totalLatencyMs += llmLatencyMs

            val decision = parsedDecision
            if (decision == null) {
                return ToolResult.error("$modelName 第 ${step} 步决策重试 ${llmAttempts} 次仍失败: $lastDecisionError; lastAnswer=${answer.take(300)}")
            }

            var trainingTargetConfirmedThisFrame = false
            if (trainingArenaMode) {
                val detectedTrainingTargetBallCenter = readScreenPoint(
                    decision,
                    screenW,
                    screenH,
                    imageWidth,
                    imageHeight,
                    "trainingTargetBallLockCenter",
                    "training_target_ball_lock_center",
                )
                val detectedTrainingTargetBallRadius = decision.get("trainingTargetBallLockRadius")?.asDoubleSafe()
                    ?: decision.get("training_target_ball_lock_radius")?.asDoubleSafe()
                val targetLockSource = decision.get("trainingTargetLockSource")?.asStringSafe()
                    ?: decision.get("training_target_lock_source")?.asStringSafe()
                val targetLockInStableSet = readBooleanField(decision, "targetLockInStableSet", "target_lock_in_stable_set") == true
                val staleLockResetRequested = readBooleanField(
                    decision,
                    "trainingStaleLockResetRequested",
                    "training_stale_lock_reset_requested",
                ) == true
                val targetMatchTolerance = max(
                    (detectedTrainingTargetBallRadius ?: trainingLockedTargetBallRadius ?: trainingPendingTargetBallRadius ?: 8.0) * 3.0,
                    min(screenW, screenH) * 0.035,
                )
                val detectedTargetPoint = detectedTrainingTargetBallCenter?.let {
                    TrainingArenaTargetStateMath.Point(it.x.toDouble(), it.y.toDouble())
                }
                val lockedTargetPoint = trainingLockedTargetBallCenter?.let {
                    TrainingArenaTargetStateMath.Point(it.x.toDouble(), it.y.toDouble())
                }
                val pendingTargetPoint = trainingPendingTargetBallCenter?.let {
                    TrainingArenaTargetStateMath.Point(it.x.toDouble(), it.y.toDouble())
                }
                when {
                    staleLockResetRequested -> {
                        consecutiveTrainingStaleLockWaits = TrainingArenaTargetStateMath.nextStaleLockWaitStreak(
                            consecutiveTrainingStaleLockWaits,
                            targetLockSource,
                        )
                        maxTrainingStaleLockWaitStreak = max(maxTrainingStaleLockWaitStreak, consecutiveTrainingStaleLockWaits)
                        decision.addProperty("activeTurnStaleLockWaitStreak", consecutiveTrainingStaleLockWaits)
                        resetTrainingArenaTargetState(
                            reason = targetLockSource ?: "stale_target_lock",
                            decision = decision,
                            staleLockReset = true,
                        )
                    }
                    detectedTrainingTargetBallCenter != null && !targetLockInStableSet -> {
                        decision.addProperty("trainingTargetLockRejectedAsArtifact", true)
                        resetTrainingArenaTargetState(
                            reason = "locked_target_not_in_stable_set",
                            decision = decision,
                            staleLockReset = true,
                        )
                        decision.addProperty("action", "wait")
                    }
                    detectedTrainingTargetBallCenter != null && trainingLockedTargetBallCenter != null -> {
                        if (TrainingArenaTargetStateMath.pendingTargetConfirmed(lockedTargetPoint, detectedTargetPoint, targetMatchTolerance)) {
                            trainingLockedTargetBallCenter = detectedTrainingTargetBallCenter
                            trainingLockedTargetBallRadius = detectedTrainingTargetBallRadius
                            trainingPendingTargetBallCenter = null
                            trainingPendingTargetBallRadius = null
                            consecutiveTrainingStaleLockWaits = 0
                            trainingTargetConfirmedThisFrame = true
                        } else {
                            resetTrainingArenaTargetState(
                                reason = "locked_target_unstable",
                                decision = decision,
                                staleLockReset = true,
                            )
                            decision.addProperty("action", "wait")
                        }
                    }
                    detectedTrainingTargetBallCenter != null && TrainingArenaTargetStateMath.pendingTargetConfirmed(
                        pendingTargetPoint,
                        detectedTargetPoint,
                        targetMatchTolerance,
                    ) -> {
                        trainingLockedTargetBallCenter = detectedTrainingTargetBallCenter
                        trainingLockedTargetBallRadius = detectedTrainingTargetBallRadius
                        trainingPendingTargetBallCenter = null
                        trainingPendingTargetBallRadius = null
                        consecutiveTrainingStaleLockWaits = 0
                        trainingTargetConfirmedThisFrame = true
                        decision.addProperty("trainingTargetLockConfirmedAcrossFrames", true)
                    }
                    detectedTrainingTargetBallCenter != null -> {
                        trainingPendingTargetBallCenter = detectedTrainingTargetBallCenter
                        trainingPendingTargetBallRadius = detectedTrainingTargetBallRadius
                        consecutiveTrainingStaleLockWaits = 0
                        decision.addProperty("screenState", "TRAINING_ARENA_TARGET_LOCK_CONFIRMATION_WAIT")
                        decision.addProperty("action", "wait")
                        decision.addProperty("reason", "stable training target detected once; wait for the next clean frame before locking or aiming")
                        decision.addProperty("fastDecisionSource", "training_target_lock_pending")
                        decision.addProperty("trainingTargetLockPending", true)
                        decision.addProperty("trainingTargetConfirmedThisFrame", false)
                    }
                    trainingLockedTargetBallCenter != null && TrainingArenaTargetStateMath.isStaleLockStatus(targetLockSource) -> {
                        consecutiveTrainingStaleLockWaits = TrainingArenaTargetStateMath.nextStaleLockWaitStreak(
                            consecutiveTrainingStaleLockWaits,
                            targetLockSource,
                        )
                        maxTrainingStaleLockWaitStreak = max(maxTrainingStaleLockWaitStreak, consecutiveTrainingStaleLockWaits)
                        decision.addProperty("activeTurnStaleLockWaitStreak", consecutiveTrainingStaleLockWaits)
                        if (TrainingArenaTargetStateMath.shouldResetStaleLock(targetLockSource, consecutiveTrainingStaleLockWaits)) {
                            resetTrainingArenaTargetState(
                                reason = targetLockSource ?: "stale_target_lock",
                                decision = decision,
                                staleLockReset = true,
                            )
                        }
                    }
                    else -> consecutiveTrainingStaleLockWaits = 0
                }
                decision.addProperty("trainingTargetLockActive", trainingLockedTargetBallCenter != null)
                decision.addProperty("trainingTurnId", trainingTurnId)
                decision.addProperty("trainingTargetConfirmedThisFrame", trainingTargetConfirmedThisFrame)
                trainingLockedTargetBallCenter?.let {
                        decision.add("trainingActiveTargetBallLockCenter", GSON.toJsonTree(it.toRelativeMap(screenW, screenH)))
                    }
                trainingPendingTargetBallCenter?.let {
                    decision.add("trainingPendingTargetBallLockCenter", GSON.toJsonTree(it.toRelativeMap(screenW, screenH)))
                }
                if (trainingTargetConfirmedThisFrame && trainingTurnReadyStartedAtMs == null) {
                    trainingTurnReadyStartedAtMs = stepStartedAtMs
                }
            }

            var screenState = decision.get("screenState")?.asStringSafe()
                ?: decision.get("screen_state")?.asStringSafe()
                ?: "UNKNOWN"
            var action = decision.get("action")?.asStringSafe() ?: "wait"
            val confidence = decision.get("confidence")?.asDoubleSafe() ?: 0.0
            var reason = decision.get("reason")?.asStringSafe().orEmpty()
            val highlightSkill = decision.get("highlightSkill")?.asStringSafe()
                ?: decision.get("highlight_skill")?.asStringSafe()
            val shouldUseSkill = decision.get("shouldUseSkill")?.asBooleanSafe()
                ?: decision.get("should_use_skill")?.asBooleanSafe()
            var targetBall = decision.get("targetBall")?.asStringSafe()
                ?: decision.get("target_ball")?.asStringSafe()
            var targetPocket = decision.get("targetPocket")?.asStringSafe()
                ?: decision.get("target_pocket")?.asStringSafe()
            var aimLineStatus = decision.get("aimLineStatus")?.asStringSafe()
                ?: decision.get("aim_line_status")?.asStringSafe()
            var cueLineHitsTargetBall = decision.get("cueLineHitsTargetBall")?.asBooleanSafe()
                ?: decision.get("cue_line_hits_target_ball")?.asBooleanSafe()
            var targetBallExtensionLineVisible = decision.get("targetBallExtensionLineVisible")?.asBooleanSafe()
                ?: decision.get("target_ball_extension_line_visible")?.asBooleanSafe()
            var targetLineEntersPocket = decision.get("targetLineEntersPocket")?.asBooleanSafe()
                ?: decision.get("target_line_enters_pocket")?.asBooleanSafe()
            var outcome = decision.get("outcome")?.asStringSafe()
            if (challengeMode && isChallengeOutOfGameRecoveryState(screenState)) {
                action = "back"
                decision.addProperty("action", action)
                decision.addProperty("challengeOutOfGameRecovery", true)
                decision.addProperty("challengeOutOfGameRecoveryReason", "screenState=$screenState; press back to return from gallery/recording/non-game screen")
            }
            val vlmTableObjectBallCount = decision.readIntField(
                "tableObjectBallCount",
                "table_object_ball_count",
                "objectBallsRemaining",
                "object_balls_remaining",
                "remainingObjectBalls",
                "remaining_object_balls",
            )
            val localTableObjectBallCount = localBallCountObservation?.tableObjectBallCount
            val vlmTableTotalBallCount = decision.readIntField(
                "tableTotalBallCount",
                "table_total_ball_count",
                "totalBallsOnTable",
                "total_balls_on_table",
            )
            val vlmCueBallVisible = readBooleanField(decision, "cueBallVisible", "cue_ball_visible")
            val localCueBallVisible = localBallCountObservation?.cueBallVisible
            val cueBallVisible = when {
                vlmCueBallVisible == true || localCueBallVisible == true -> true
                vlmCueBallVisible == false && localCueBallVisible == false -> false
                localCueBallVisible != null -> localCueBallVisible
                else -> vlmCueBallVisible
            }
            val localTableTotalBallCount = localBallCountObservation?.tableTotalBallCount
            val localCountConfidence = localBallCountObservation?.confidence ?: 0.0
            val localCountReliable = localBallCountObservation?.hudObjectBallCount != null || localCountConfidence >= 0.75
            val vlmObjectCountEqualsVisibleTotal = vlmTableObjectBallCount != null &&
                cueBallVisible == true &&
                vlmTableObjectBallCount > 0 &&
                (
                    vlmTableObjectBallCount == vlmTableTotalBallCount ||
                        vlmTableObjectBallCount == localTableTotalBallCount
                    )
            val correctedVlmTableObjectBallCount = if (vlmObjectCountEqualsVisibleTotal) {
                (vlmTableObjectBallCount - 1).coerceAtLeast(0)
            } else {
                vlmTableObjectBallCount
            }
            val vlmObjectCountLikelyIncludedCue = localTableObjectBallCount != null &&
                vlmTableObjectBallCount != null &&
                cueBallVisible == true &&
                localCountReliable &&
                vlmTableObjectBallCount == localTableObjectBallCount + 1 &&
                (
                    vlmTableObjectBallCount == localTableTotalBallCount ||
                        vlmTableObjectBallCount == vlmTableTotalBallCount
                    )
            val uncappedTableObjectBallCount = when {
                vlmObjectCountLikelyIncludedCue || vlmObjectCountEqualsVisibleTotal -> correctedVlmTableObjectBallCount ?: localTableObjectBallCount
                localTableObjectBallCount != null && correctedVlmTableObjectBallCount != null && abs(localTableObjectBallCount - correctedVlmTableObjectBallCount) <= 1 -> max(localTableObjectBallCount, correctedVlmTableObjectBallCount)
                localTableObjectBallCount != null && correctedVlmTableObjectBallCount != null -> correctedVlmTableObjectBallCount
                localTableObjectBallCount != null -> localTableObjectBallCount
                else -> correctedVlmTableObjectBallCount
            }
            val tableObjectBallCount = if (challengeMode && uncappedTableObjectBallCount != null) {
                uncappedTableObjectBallCount.coerceAtMost(challengeTargetBalls)
            } else {
                uncappedTableObjectBallCount
            }
            val challengeObjectCountCapped = uncappedTableObjectBallCount != null && tableObjectBallCount != null && tableObjectBallCount < uncappedTableObjectBallCount
            val challengeObjectCountMonotonicCapped = challengeMode &&
                uncappedTableObjectBallCount != null &&
                tableObjectBallCount != null &&
                challengeCurrentAttemptMinObjectBallCount != null &&
                tableObjectBallCount < uncappedTableObjectBallCount.coerceAtMost(challengeTargetBalls) &&
                tableObjectBallCount == challengeCurrentAttemptMinObjectBallCount
            val tableTotalBallCount = tableObjectBallCount?.let { it + if (cueBallVisible == true) CUE_BALL_VISIBLE_COUNT else 0 }
                ?: localBallCountObservation?.tableTotalBallCount
                ?: vlmTableTotalBallCount
            val ballCountSource = when {
                challengeObjectCountMonotonicCapped -> "challenge_attempt_min_${localBallCountObservation?.objectBallCountSourceDetail ?: "count"}"
                challengeObjectCountCapped -> "challenge_cap_${localBallCountObservation?.objectBallCountSourceDetail ?: "count"}"
                vlmObjectCountLikelyIncludedCue -> "local_blob_vlm_cue_corrected"
                vlmObjectCountEqualsVisibleTotal -> "vlm_total_cue_corrected"
                localBallCountObservation != null && localTableObjectBallCount != null && tableObjectBallCount == localTableObjectBallCount -> "local_${localBallCountObservation.objectBallCountSourceDetail}"
                localBallCountObservation?.hudObjectBallCount != null -> "hud_target_icons"
                localTableObjectBallCount != null && correctedVlmTableObjectBallCount != null && tableObjectBallCount == max(localTableObjectBallCount, correctedVlmTableObjectBallCount) && abs(localTableObjectBallCount - correctedVlmTableObjectBallCount) <= 1 -> "local_blob_vlm_max"
                localTableObjectBallCount != null && correctedVlmTableObjectBallCount != null -> "vlm_disagreed_with_local"
                localTableObjectBallCount != null -> "local_blob"
                vlmTableObjectBallCount != null || vlmCueBallVisible != null -> "vlm"
                else -> "missing"
            }
            tableObjectBallCount?.let { decision.addProperty("tableObjectBallCount", it) }
            uncappedTableObjectBallCount?.let { decision.addProperty("rawTableObjectBallCount", it) }
            tableTotalBallCount?.let { decision.addProperty("tableTotalBallCount", it) }
            if (challengeMode) {
                decision.addProperty("challengeExpectedInitialObjectBallCount", challengeTargetBalls)
                decision.addProperty("challengeExpectedInitialTotalBallCount", challengeTargetBalls + CUE_BALL_VISIBLE_COUNT)
            }
            cueBallVisible?.let { decision.addProperty("cueBallVisible", it) }
            decision.addProperty("tableObjectBallCountSource", ballCountSource)
            decision.addProperty("tableObjectBallCountCueCorrected", vlmObjectCountLikelyIncludedCue)
            localBallCountObservation?.let { decision.add("localBallCountObservation", GSON.toJsonTree(it.toMap())) }
            val trainingArenaClearCandidate = trainingArenaMode &&
                localTableObjectBallCount == 0 &&
                localCueBallVisible == true &&
                localCountConfidence >= 0.80 &&
                (localBallCountObservation?.tableGreenRatio ?: 0.0) >= 0.18
            trainingArenaClearObservationStreak = if (trainingArenaClearCandidate) {
                trainingArenaClearObservationStreak + 1
            } else {
                0
            }
            decision.addProperty("trainingArenaMode", trainingArenaMode)
            decision.addProperty("singleBallTrainingMode", singleBallTrainingMode)
            decision.addProperty("trainingGhostBallCenterTapOnly", trainingArenaMode)
            decision.addProperty("trainingSequentialGhostBallMode", trainingArenaMode && challengeTargetBalls > 1)
            trainingFixedShotPower?.let { power ->
            decision.addProperty("trainingFixedShotPower", power)
            }
            decision.addProperty("trainingArenaClearCandidate", trainingArenaClearCandidate)
            decision.addProperty("trainingArenaClearObservationStreak", trainingArenaClearObservationStreak)
            decision.addProperty("policyScope", "shared_potting")
            val fillGameInfoDetected = readBooleanField(decision, "challengeSuccess") == true ||
                screenState.equals("CHALLENGE_SUCCESS", ignoreCase = true)
            when (
                TrainingArenaSuccessGateMath.evaluate(
                    fillGameInfoDetected = fillGameInfoDetected,
                    reliableZeroObjectBallStreak = trainingArenaClearObservationStreak,
                    hasShotAttemptInCurrentSession = lastShotAttemptStep != null,
                )
            ) {
                TrainingArenaSuccessGateMath.State.SETUP_PENDING -> {
                    screenState = "TRAINING_ARENA_SETUP_PENDING"
                    action = "wait"
                    outcome = "setup_pending"
                    decision.addProperty("screenState", screenState)
                    decision.addProperty("action", action)
                    decision.addProperty("outcome", outcome)
                    decision.addProperty("trainingArenaSuccessFormIgnoredBeforeShot", true)
                    decision.addProperty("reason", "Fill Game Info is visible before this task fired a shot; wait for the external setup controller instead of declaring success")
                }
                TrainingArenaSuccessGateMath.State.WAIT_FOR_FILL_GAME_INFO -> {
                    screenState = "TRAINING_ARENA_ZERO_BALL_WAIT"
                    action = "wait"
                    outcome = "pending_success_confirmation"
                    decision.addProperty("screenState", screenState)
                    decision.addProperty("action", action)
                    decision.addProperty("outcome", outcome)
                    decision.addProperty("trainingArenaZeroBallAwaitingSuccessPage", true)
                    decision.addProperty("reason", "zero object balls confirmed; wait for the Fill Game Info page before declaring success")
                }
                TrainingArenaSuccessGateMath.State.SUCCESS_CONFIRMED -> {
                    screenState = "CHALLENGE_SUCCESS"
                    action = "finish"
                    outcome = "success"
                    decision.addProperty("screenState", screenState)
                    decision.addProperty("action", action)
                    decision.addProperty("outcome", outcome)
                    decision.addProperty("trainingArenaSuccessFormConfirmed", true)
                }
                TrainingArenaSuccessGateMath.State.CONTINUE_PLAYING -> Unit
            }
            decision.addProperty("gameMode", gameMode)
            applyRankedTargetLegalityInference(decision, gameMode, targetBall)
            val vlmShotCandidates = generateShotCandidates(
                decision = decision,
                gameMode = gameMode,
                screenW = screenW,
                screenH = screenH,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
            )
            val localGeometryShotCandidates = if (!trainingArenaMode && !llmSelectShotCandidate && localAimScan && screenState.contains("MY_TURN_READY", ignoreCase = true)) {
                generateLocalGeometryShotCandidatesFromFile(
                    screenshotFile = screenshotFile,
                    screenW = screenW,
                    screenH = screenH,
                    gameMode = gameMode,
                )
            } else {
                emptyList()
            }
            val shotCandidates = (vlmShotCandidates + localGeometryShotCandidates)
                .distinctBy { listOf(it.targetBall, it.targetPocket, it.targetBallCenter.x, it.targetBallCenter.y, it.targetPocketCenter.x, it.targetPocketCenter.y).joinToString("|") }
                .sortedWith(compareBy<ShotCandidate> { it.rejectReason != null }.thenByDescending { candidateRankScore(fastShotPolicy, it) })
                .take(8)
            if (localGeometryShotCandidates.isNotEmpty()) {
                decision.addProperty("localGeometryCandidateMergeCount", localGeometryShotCandidates.size)
            }
            attachShotCandidates(decision, shotCandidates, fastShotPolicy)
            if (trainingArenaMode && localAimScan && screenState.contains("MY_TURN_READY", ignoreCase = true)) {
                val existingCandidateLock = trainingLockedShotCandidate
                if (existingCandidateLock != null) {
                    val targetMatchTolerance = max(
                        existingCandidateLock.candidate.ballRadius * 3.0,
                        min(screenW, screenH) * 0.035,
                    )
                    val pocketMatchTolerance = max(
                        existingCandidateLock.candidate.ballRadius * 4.0,
                        min(screenW, screenH) * 0.04,
                    )
                    val candidateForCurrentFrame = shotCandidates.firstOrNull { candidate ->
                        ((!candidate.targetBall.isNullOrBlank() &&
                            candidate.targetBall == existingCandidateLock.candidate.targetBall) ||
                            distance(candidate.targetBallCenter, existingCandidateLock.candidate.targetBallCenter) <= targetMatchTolerance) &&
                            ((!candidate.targetPocket.isNullOrBlank() &&
                                candidate.targetPocket == existingCandidateLock.candidate.targetPocket) ||
                                distance(candidate.targetPocketCenter, existingCandidateLock.candidate.targetPocketCenter) <= pocketMatchTolerance)
                    }
                    val physicalInvalidObservation = candidateForCurrentFrame?.let { candidate ->
                        when {
                            candidate.pathBlocked -> TrainingShotCandidateLockMath.Observation.PATH_BLOCKED
                            candidate.trainingGeometryReview?.ghostBallInsideTable == false -> TrainingShotCandidateLockMath.Observation.GHOST_OUTSIDE_TABLE
                            candidate.rejectReason != null -> TrainingShotCandidateLockMath.Observation.EXPLICITLY_UNEXECUTABLE
                            else -> null
                        }
                    }
                    if (physicalInvalidObservation != null) {
                        val transition = TrainingShotCandidateLockMath.observe(
                            state = existingCandidateLock.state,
                            observation = physicalInvalidObservation,
                            executionFailureBudget = TRAINING_TAP_CORRECTION_EXECUTION_FAILURE_BUDGET,
                            perceptionFailureBudget = TRAINING_TAP_CORRECTION_PERCEPTION_FAILURE_BUDGET,
                        )
                        if (transition != null) unlockTrainingShotCandidate(decision, transition)
                    } else {
                        val retainedCandidate = candidateForCurrentFrame ?: existingCandidateLock.candidate
                        if (candidateForCurrentFrame != null) {
                            trainingLockedShotCandidate = existingCandidateLock.copy(candidate = candidateForCurrentFrame)
                        }
                        applyShotCandidateToDecision(decision, retainedCandidate, screenW, screenH, fastShotPolicy)
                        action = "localAimScan"
                        decision.addProperty("action", action)
                        decision.addProperty("trainingShotCandidateLockActive", true)
                        decision.addProperty("trainingShotCandidateLockApplied", true)
                        decision.addProperty("trainingShotCandidateLockFreshMatch", candidateForCurrentFrame != null)
                        decision.addProperty("trainingShotCandidateLockPerceptionUncertain", candidateForCurrentFrame == null)
                        decision.addProperty(
                            "trainingInitialAimTapAlreadyDispatched",
                            existingCandidateLock.state.initialAimCommandIssued,
                        )
                        decision.addProperty(
                            "trainingResidualAimTapAlreadyDispatched",
                            existingCandidateLock.state.residualAimCommandIssued,
                        )
                        trainingLockedShotCandidate?.let {
                            decision.add("trainingLockedShotCandidate", GSON.toJsonTree(it.toMap()))
                        }
                    }
                } else if (action.equals("localAimScan", ignoreCase = true)) {
                    val selectedCandidateId = selectedCandidateIdForReplan(decision)
                    val selectedCandidate = shotCandidates.firstOrNull { it.id == selectedCandidateId }
                    if (selectedCandidate != null && !selectedCandidate.pathBlocked && selectedCandidate.rejectReason == null) {
                        trainingLockedShotCandidate = LockedShotCandidate(
                            candidate = selectedCandidate,
                            createdStep = step,
                            state = TrainingShotCandidateLockMath.State(candidateId = selectedCandidate.id),
                        )
                        decision.addProperty("trainingShotCandidateLockActive", true)
                        decision.addProperty("trainingShotCandidateLockCreated", true)
                        decision.add("trainingLockedShotCandidate", GSON.toJsonTree(trainingLockedShotCandidate?.toMap()))
                    }
                }
            }
            if (llmSelectShotCandidate && localAimScan &&
                action.equals("powerShot", ignoreCase = true) &&
                screenState.contains("MY_TURN_READY", ignoreCase = true) &&
                hasCompleteShotReferencePoints(decision) &&
                readBooleanField(decision, "pathBlocked", "path_blocked", "hasObstacle", "has_obstacle", "obstructed") != true &&
                readBooleanField(decision, "targetLegal", "target_legal", "legalTarget", "legal_target") != false
            ) {
                action = "localAimScan"
                decision.addProperty("action", action)
                decision.addProperty("llmSelectionForcedLocalAimScan", true)
                decision.addProperty("llmSelectionForcedLocalAimReason", "temporary teacher selection mode executes model-selected target/pocket before power shot")
            }
            if (challengeMode && localAimScan &&
                action.equals("wait", ignoreCase = true) &&
                screenState.contains("POST_SHOT_REVIEW", ignoreCase = true) &&
                stepSummaries.takeLast(2).count {
                    (it["screenState"] as? String)?.contains("POST_SHOT_REVIEW", ignoreCase = true) == true &&
                        (it["action"] as? String)?.equals("wait", ignoreCase = true) == true
                } >= 2
            ) {
                action = "localAimScan"
                decision.addProperty("staticAimingGuard", true)
            }
            val isMissRetry = challengeMode && (
                screenState.contains("MISS", ignoreCase = true) ||
                    screenState.contains("RETRY", ignoreCase = true) ||
                    outcome.equals("miss", ignoreCase = true)
                )
            val isChallengeSuccess = challengeMode && (
                screenState.contains("SUCCESS", ignoreCase = true) ||
                    screenState.contains("FORM", ignoreCase = true) ||
                    outcome.equals("success", ignoreCase = true)
                )
            var postShotPowerResultLogOverride: Map<String, Any?>? = null
            if (challengeMode && challengeShotAwaitingReview && (isMissRetry || isChallengeSuccess)) {
                postShotPowerResultLogOverride = enrichPowerResultLogWithOutcome(
                    base = lastShotPowerResultLog,
                    targetPotted = if (isChallengeSuccess) true else false,
                    objectBallsPotted = if (isMissRetry) 0 else null,
                )
                lastShotPowerResultLog = postShotPowerResultLogOverride ?: lastShotPowerResultLog
                challengeShotAwaitingReview = false
                decision.addProperty("challengeShotResultDetected", true)
                appendRecord(logFile, mapOf(
                    "step" to step,
                    "event" to "challenge_shot_result_detected",
                    "status" to if (isChallengeSuccess) "prior_shot_success_screen" else "prior_shot_miss_retry_screen",
                    "screen_state" to screenState,
                    "challenge_prior_shot_step" to lastShotAttemptStep,
                    "power_result_update" to postShotPowerResultLogOverride,
                    "timestamp" to System.currentTimeMillis(),
                ))
            }
            val isChallengeNextShotReadyAfterPriorShot = challengeMode &&
                challengeTargetBalls > 1 &&
                challengeShotAwaitingReview &&
                !isMissRetry &&
                !isChallengeSuccess &&
                (
                    isChallengeNextShotReady(screenState, action) ||
                        (trainingArenaMode && trainingTargetConfirmedThisFrame && isFastPolicyShotAction(action))
                    )
            if (isChallengeNextShotReadyAfterPriorShot) {
                challengeShotAwaitingReview = false
                challengeContinuedAfterShotCount += 1
                val ballCountBefore = lastChallengeShotObjectBallCountBefore
                val rawBallCountAfter = tableObjectBallCount
                val ballCountAfter = rawBallCountAfter
                val ballCountAfterReliable = ballCountAfter?.let {
                    isChallengeBallCountReliableForPot(
                        observation = localBallCountObservation,
                        ballCountSource = ballCountSource,
                        objectBallCount = it,
                        challengeTargetBalls = challengeTargetBalls,
                    )
                } == true
                if (ballCountAfter != null && ballCountAfterReliable) {
                    challengeCurrentAttemptMinObjectBallCount = min(challengeCurrentAttemptMinObjectBallCount ?: ballCountAfter, ballCountAfter)
                }
                val pottedByCount = when {
                    ballCountBefore != null &&
                        ballCountAfter != null &&
                        lastChallengeShotObjectBallCountBeforeReliable &&
                        ballCountAfterReliable &&
                        ballCountAfter <= ballCountBefore -> ballCountBefore - ballCountAfter
                    ballCountBefore != null && ballCountAfter != null && ballCountAfter >= ballCountBefore -> 0
                    else -> null
                }
                val priorShotOutcomeByBallCount = when {
                    pottedByCount != null && pottedByCount > 0 -> "object_ball_potted_target_unknown"
                    pottedByCount == 0 -> "no_object_ball_potted"
                    ballCountBefore != null && ballCountAfter != null && ballCountAfter < ballCountBefore -> "unresolved_low_confidence_ball_count"
                    else -> "unresolved_ball_count_missing"
                }
                val priorShotTrainingOutcome = when (priorShotOutcomeByBallCount) {
                    "no_object_ball_potted" -> "miss"
                    else -> "unknown"
                }
                if (pottedByCount != null && pottedByCount > 0) {
                    challengeConfirmedObjectBallsPottedCount = (challengeConfirmedObjectBallsPottedCount + pottedByCount).coerceAtMost(challengeTargetBalls)
                }
                val priorShotPowerResultLog = enrichPowerResultLogWithOutcome(
                    base = lastShotPowerResultLog,
                    targetPotted = null,
                    objectBallsPotted = pottedByCount,
                )
                lastShotPowerResultLog = priorShotPowerResultLog ?: lastShotPowerResultLog
                decision.addProperty("challengeNextShotReadyAfterPriorShot", true)
                decision.addProperty("challengePriorShotOutcome", priorShotOutcomeByBallCount)
                decision.addProperty("challengePriorShotTrainingOutcome", priorShotTrainingOutcome)
                decision.addProperty("challengePriorShotObjectBallCountBefore", ballCountBefore)
                decision.addProperty("challengePriorShotObjectBallCountBeforeReliable", lastChallengeShotObjectBallCountBeforeReliable)
                decision.addProperty("challengePriorShotObjectBallCountAfter", ballCountAfter)
                decision.addProperty("challengePriorShotObjectBallCountAfterReliable", ballCountAfterReliable)
                decision.addProperty("challengePriorShotRawObjectBallCountAfter", rawBallCountAfter)
                decision.addProperty("challengePriorShotObjectBallsPotted", pottedByCount)
                decision.addProperty("challengePriorShotStep", lastChallengeShotStepForBallCount)
                decision.addProperty("challengeCurrentAttemptMinObjectBallCount", challengeCurrentAttemptMinObjectBallCount)
                decision.addProperty("challengeContinuedAfterShotCount", challengeContinuedAfterShotCount)
                decision.addProperty("challengeConfirmedObjectBallsPottedCount", challengeConfirmedObjectBallsPottedCount)
                decision.addProperty("challengeTargetBalls", challengeTargetBalls)
                appendRecord(logFile, mapOf(
                    "step" to step,
                    "event" to "challenge_next_shot_ready_continue",
                    "status" to "prior_shot_${priorShotOutcomeByBallCount}_ready_for_next_shot",
                    "screen_state" to screenState,
                    "action_name" to action,
                    "table_object_ball_count" to tableObjectBallCount,
                    "table_total_ball_count" to tableTotalBallCount,
                    "table_object_ball_count_source" to ballCountSource,
                    "local_ball_count_observation" to localBallCountObservation?.toMap(),
                    "cue_ball_visible" to cueBallVisible,
                    "challenge_prior_shot_step" to lastChallengeShotStepForBallCount,
                    "challenge_prior_shot_outcome" to priorShotOutcomeByBallCount,
                    "challenge_prior_shot_object_ball_count_before" to ballCountBefore,
                    "challenge_prior_shot_object_ball_count_before_reliable" to lastChallengeShotObjectBallCountBeforeReliable,
                    "challenge_prior_shot_object_ball_count_after" to ballCountAfter,
                    "challenge_prior_shot_object_ball_count_after_reliable" to ballCountAfterReliable,
                    "challenge_prior_shot_raw_object_ball_count_after" to rawBallCountAfter,
                    "challenge_prior_shot_object_balls_potted" to pottedByCount,
                    "power_result_update" to priorShotPowerResultLog,
                    "challenge_confirmed_object_balls_potted_count" to challengeConfirmedObjectBallsPottedCount,
                    "challenge_continued_after_shot_count" to challengeContinuedAfterShotCount,
                    "challenge_current_attempt_min_object_ball_count" to challengeCurrentAttemptMinObjectBallCount,
                    "challenge_target_balls" to challengeTargetBalls,
                    "timestamp" to System.currentTimeMillis(),
                ))
                if (recordTrainingSamples) {
                    val postShotReviewResult = ActionResult(
                        performed = false,
                        status = "challenge_prior_shot_ready_for_next_review_required",
                        detail = "previous challenge shot ended and table is ready again; object ball count before=$ballCountBefore after=$ballCountAfter potted=$pottedByCount outcome=$priorShotOutcomeByBallCount trainingOutcome=$priorShotTrainingOutcome; continue run and send to teacher review as positive-or-negative sample",
                    )
                    val postShotReviewVerification = ActionVerification(
                        checked = false,
                        changed = false,
                        changeRatio = null,
                        detail = "post-shot ready screen captured for prior shot review",
                    )
                    buildTrainingSample(
                        sessionId = sessionId,
                        gameMode = gameMode,
                        goal = goal,
                        step = step,
                        modelName = modelName,
                        screenState = screenState,
                        actionName = "postShotReadyReview",
                        confidence = confidence,
                        reason = "previous shot outcome unresolved; continue run but keep this as teacher-review sample",
                        targetBall = targetBall,
                        targetPocket = targetPocket,
                        aimLineStatus = aimLineStatus,
                        cueLineHitsTargetBall = cueLineHitsTargetBall,
                        targetBallExtensionLineVisible = targetBallExtensionLineVisible,
                        targetLineEntersPocket = targetLineEntersPocket,
                        outcome = priorShotTrainingOutcome,
                        missCount = missCount,
                        decision = decision,
                        actionResult = postShotReviewResult,
                        actionVerification = postShotReviewVerification,
                        screenshotPath = screenshotFile?.absolutePath,
                        imageWidth = imageWidth,
                        imageHeight = imageHeight,
                        screenW = screenW,
                        screenH = screenH,
                        llmLatencyMs = llmLatencyMs,
                        lastShotAttemptStep = lastShotAttemptStep,
                        powerResultLogOverride = priorShotPowerResultLog,
                    )?.let { appendRecord(trainingFile, it) }
                }
            }
            if (challengeMode && challengeShotAwaitingReview && !isMissRetry && !isChallengeSuccess) {
                action = "wait"
                decision.addProperty("action", "wait")
                decision.addProperty("challengePostShotAwaitingResult", true)
                decision.addProperty("challengePostShotAwaitingResultReason", "wait_for_retry_success_or_next_ready_state")
                decision.addProperty("rankedUnclearTargetShot", false)
                decision.addProperty("rankedUnclearTargetReason", "challenge_waiting_after_shot")
            }
            if (!challengeMode && isFullGameSettlementScreen(screenState, outcome)) {
                action = "finish"
                decision.addProperty("action", "finish")
                decision.addProperty("settlementGuard", true)
            }
            applyRankedUnclearTargetPowerCap(
                decision = decision,
                gameMode = gameMode,
                screenState = screenState,
                action = action,
                targetBall = targetBall,
                targetPocket = targetPocket,
                hasPreviousShotAttempt = lastShotAttemptStep != null,
                step = step,
            )
            applyRankedAlignedTargetPowerFloor(
                decision = decision,
                gameMode = gameMode,
                action = action,
                targetBall = targetBall,
                targetPocket = targetPocket,
                cueLineHitsTargetBall = cueLineHitsTargetBall,
                hasPreviousShotAttempt = lastShotAttemptStep != null,
            )
            action = applyFastShotPolicyGate(
                decision = decision,
                policy = fastShotPolicy,
                gameMode = gameMode,
                screenState = screenState,
                action = action,
                targetBall = targetBall,
                targetPocket = targetPocket,
                cueLineHitsTargetBall = cueLineHitsTargetBall,
                targetBallExtensionLineVisible = targetBallExtensionLineVisible,
                targetLineEntersPocket = targetLineEntersPocket,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                screenW = screenW,
                screenH = screenH,
                shotCandidates = shotCandidates,
                hasPreviousShotAttempt = lastShotAttemptStep != null,
                llmSelectShotCandidate = llmSelectShotCandidate,
            )
            targetBall = decision.get("targetBall")?.asStringSafe()
                ?: decision.get("target_ball")?.asStringSafe()
            targetPocket = decision.get("targetPocket")?.asStringSafe()
                ?: decision.get("target_pocket")?.asStringSafe()
            aimLineStatus = decision.get("aimLineStatus")?.asStringSafe()
                ?: decision.get("aim_line_status")?.asStringSafe()
            cueLineHitsTargetBall = decision.get("cueLineHitsTargetBall")?.asBooleanSafe()
                ?: decision.get("cue_line_hits_target_ball")?.asBooleanSafe()
            targetBallExtensionLineVisible = decision.get("targetBallExtensionLineVisible")?.asBooleanSafe()
                ?: decision.get("target_ball_extension_line_visible")?.asBooleanSafe()
            targetLineEntersPocket = decision.get("targetLineEntersPocket")?.asBooleanSafe()
                ?: decision.get("target_line_enters_pocket")?.asBooleanSafe()
            val genericCueBallVisible = readBooleanField(decision, "cueBallVisible", "cue_ball_visible")
            val stableCueBallVisible = readBooleanField(decision, "stableCueBallVisible", "trainingCueBallConfirmed")
            val cueBallDetectionStatus = decision.get("cueBallDetectionStatus")?.asStringSafe()
            val trainingCueBallConfirmed = if (trainingArenaMode) {
                TrainingArenaDecisionContextMath.isCueBallConfirmedForTrainingAction(
                    stableCueBallVisible = stableCueBallVisible,
                    cueBallDetectionStatus = cueBallDetectionStatus,
                    fallbackCueBallVisible = genericCueBallVisible,
                )
            } else {
                genericCueBallVisible == true
            }
            if (trainingArenaMode) {
                decision.addProperty("trainingCueGateConfirmed", trainingCueBallConfirmed)
                genericCueBallVisible?.let { decision.addProperty("trainingCueGateGenericCueBallVisible", it) }
                stableCueBallVisible?.let { decision.addProperty("trainingCueGateStableCueBallVisible", it) }
                cueBallDetectionStatus?.let { decision.addProperty("trainingCueGateDetectionStatus", it) }
            }
            val trainingCueRecoveryFailure = readBooleanField(
                decision,
                "trainingCuePerceptionFailure",
                "trainingCueBallTrackLost",
            ) == true
            if (
                trainingArenaMode &&
                !isMissRetry &&
                !isChallengeSuccess &&
                !trainingCueBallConfirmed &&
                !trainingCueRecoveryFailure
            ) {
                screenState = "TRAINING_ARENA_CUE_PERCEPTION_WAIT"
                action = "wait"
                reason = "cue ball is not independently confirmed; suppress target and pocket planning until two fresh frames agree"
                decision.addProperty("screenState", screenState)
                decision.addProperty("action", action)
                decision.addProperty("reason", reason)
                decision.addProperty("trainingCuePlanningBlocked", true)
                decision.addProperty("trainingCueBallPending", true)
                decision.addProperty("aimControlTrainable", false)
                decision.addProperty("candidateSelectionTrainable", false)
                decision.remove("staleLockReset")
                decision.remove("trainingStaleLockResetRequested")
            }
            if (trainingArenaMode && !singleBallTrainingMode && trainingTargetConfirmedThisFrame && action.equals("wait", ignoreCase = true)) {
                action = "powerShot"
                decision.addProperty("action", action)
                decision.addProperty("power", RANKED_UNCLEAR_TARGET_POWER)
                decision.addProperty("trainingKeepCurrentDirectionFullPower", true)
                decision.addProperty("trainingInitialDirectionPreserved", rejectedLocalGeometryCandidateIds.isEmpty())
                decision.addProperty("trainingActiveTurnWaitForbidden", true)
                decision.addProperty("challengeNoClearPotFullPower", true)
                decision.addProperty("challengeNoClearPotReason", "training_active_turn_wait_forbidden_keep_current_full_power")
                decision.addProperty("fastPolicyActionOverride", "training_active_turn_wait_to_full_power")
            }
            if (trainingArenaMode && trainingTargetConfirmedThisFrame && isFastPolicyShotAction(action)) {
                val turnStartedAtMs = trainingTurnReadyStartedAtMs ?: stepStartedAtMs.also {
                    trainingTurnReadyStartedAtMs = it
                }
                val elapsedMs = (System.currentTimeMillis() - turnStartedAtMs).coerceAtLeast(0L)
                val deadlineReview = TrainingArenaTurnDeadlineMath.review(
                    elapsedMs = elapsedMs,
                    deadlineMs = TRAINING_ARENA_TURN_SHOT_DEADLINE_MS,
                )
                val remainingMs = deadlineReview.remainingMs
                val aimAttemptIndex = rejectedLocalGeometryCandidateIds.size + 1
                decision.addProperty("trainingTurnElapsedMsBeforeAction", elapsedMs)
                decision.addProperty("trainingTurnRemainingMsBeforeAction", remainingMs)
                decision.addProperty("trainingTurnShotDeadlineMs", TRAINING_ARENA_TURN_SHOT_DEADLINE_MS)
                decision.addProperty("trainingTurnDeadlineExceeded", deadlineReview.deadlineExceeded)
                decision.addProperty("trainingDeadlineAllowsUnconfirmedFullPowerFallback", deadlineReview.allowUnconfirmedFullPowerFallback)
                decision.addProperty("trainingAimAttemptIndex", aimAttemptIndex)
                if (isLocalAimAction(action)) {
                    val finalAimAttempt = aimAttemptIndex >= TRAINING_ARENA_MAX_AIM_CANDIDATES_PER_TURN
                    decision.addProperty("trainingFinalAimAttempt", finalAimAttempt)
                    if (deadlineReview.deadlineExceeded) {
                        decision.addProperty("trainingShotDeadlineFallback", false)
                        decision.addProperty("trainingDeadlineDidNotBypassAimValidation", true)
                    }
                }
            }
            finalState = screenState
            stateCounts[screenState] = (stateCounts[screenState] ?: 0) + 1
            actionCounts[action] = (actionCounts[action] ?: 0) + 1

            if (isMissRetry && stopOnChallengeMiss && previousMissStep != step) {
                missCount += 1
                previousMissStep = step
                val reviewResult = ActionResult(
                    performed = false,
                    status = "challenge_miss_review_required",
                    detail = "challenge_mode detected miss/retry page before tapping; stop now for failure analysis instead of retrying or continuing edit",
                )
                val reviewVerification = ActionVerification(false, null, null, "miss review stop before action")
                stepLatency.totalStepMs = System.currentTimeMillis() - stepStartedAtMs
                val stepSummary = mapOf(
                    "step" to step,
                    "screenState" to screenState,
                    "action" to action,
                    "confidence" to confidence,
                    "reason" to reason.take(160),
                    "targetBall" to targetBall,
                    "targetPocket" to targetPocket,
                    "aimLineStatus" to aimLineStatus,
                    "cueLineHitsTargetBall" to cueLineHitsTargetBall,
                    "targetBallExtensionLineVisible" to targetBallExtensionLineVisible,
                    "targetLineEntersPocket" to targetLineEntersPocket,
                    "outcome" to outcome,
                    "missCount" to missCount,
                    "actionStatus" to reviewResult.status,
                    "actionDetail" to reviewResult.detail,
                    "latency" to stepLatency.toMap(),
                )
                stepSummaries.add(stepSummary)
                appendRecord(logFile, mapOf(
                    "step" to step,
                    "game" to GAME_NAME,
                    "model" to modelName,
                    "screen_state" to screenState,
                    "action_name" to action,
                    "confidence" to confidence,
                    "reason" to reason,
                    "target_ball" to targetBall,
                    "target_pocket" to targetPocket,
                    "aim_line_status" to aimLineStatus,
                    "cue_line_hits_target_ball" to cueLineHitsTargetBall,
                    "target_ball_extension_line_visible" to targetBallExtensionLineVisible,
                    "target_line_enters_pocket" to targetLineEntersPocket,
                    "outcome" to outcome,
                    "miss_count" to missCount,
                    "raw_answer" to answer,
                    "action" to reviewResult.toMap(),
                    "action_verification" to reviewVerification.toMap(),
                    "screenshot" to screenshotFile?.absolutePath,
                    "image_size" to mapOf<String, Any?>("width" to imageWidth, "height" to imageHeight),
                    "screen_size" to mapOf<String, Any?>("width" to screenW, "height" to screenH),
                    "llm_latency_ms" to llmLatencyMs,
                    "llm_attempts" to llmAttempts,
                    "latency" to stepLatency.toMap(),
                    "timestamp" to System.currentTimeMillis(),
                ))
                if (recordTrainingSamples) {
                    buildTrainingSample(
                        sessionId = sessionId,
                        gameMode = gameMode,
                        goal = goal,
                        step = step,
                        modelName = modelName,
                        screenState = screenState,
                        actionName = action,
                        confidence = confidence,
                        reason = reason,
                        targetBall = targetBall,
                        targetPocket = targetPocket,
                        aimLineStatus = aimLineStatus,
                        cueLineHitsTargetBall = cueLineHitsTargetBall,
                        targetBallExtensionLineVisible = targetBallExtensionLineVisible,
                        targetLineEntersPocket = targetLineEntersPocket,
                        outcome = outcome,
                        missCount = missCount,
                        decision = decision,
                        actionResult = reviewResult,
                        actionVerification = reviewVerification,
                        screenshotPath = screenshotFile?.absolutePath,
                        imageWidth = imageWidth,
                        imageHeight = imageHeight,
                        screenW = screenW,
                        screenH = screenH,
                        llmLatencyMs = llmLatencyMs,
                        lastShotAttemptStep = lastShotAttemptStep,
                    )?.let { appendRecord(trainingFile, it) }
                }
                stoppedBy = "challenge_miss_review"
                finalState = "CHALLENGE_MISS_REVIEW_REQUIRED"
                break
            }

            val normalizedActionForShotLimit = action.trim().lowercase(Locale.ROOT).replace("_", "")
            val challengeShotActionRequested = normalizedActionForShotLimit == "powershot" ||
                normalizedActionForShotLimit == "localaimscan" ||
                normalizedActionForShotLimit == "scanandshot" ||
                normalizedActionForShotLimit == "aimandshot"
            val challengeFreshRunLooksStale = challengeMode &&
                challengeTargetBalls > 1 &&
                challengeShotAttemptCount == 0 &&
                challengeContinuedAfterShotCount == 0 &&
                challengeShotActionRequested &&
                !isMissRetry &&
                !isChallengeSuccess &&
                tableObjectBallCount != null &&
                tableObjectBallCount in 1 until challengeTargetBalls
            val challengeResetBeforeShot = challengeFreshRunLooksStale || (
                challengeMode &&
                    challengeForceResetNextReady &&
                    challengeShotActionRequested &&
                    !isMissRetry &&
                    !isChallengeSuccess
                )
            if (challengeResetBeforeShot) {
                action = "tap"
                decision.addProperty("action", action)
                decision.addProperty("challengeResetBallPosition", true)
                decision.addProperty(
                    "challengeResetBallPositionReason",
                    if (challengeForceResetNextReady) {
                        "previous challenge attempt failed; force reset before next shot regardless of noisy ball count"
                    } else {
                        "fresh tool invocation sees stale partial table objectBalls=$tableObjectBallCount/$challengeTargetBalls before any shot; reset to full $challengeTargetBalls-ball challenge"
                    },
                )
                decision.addProperty("rankedUnclearTargetShot", false)
                decision.addProperty("rankedUnclearTargetReason", if (challengeForceResetNextReady) "challenge_force_reset_failed_attempt" else "challenge_reset_stale_partial_attempt")
            }
            val singleShotChallengeNeedsGeometryAim = challengeMode &&
                challengeTargetBalls == 1 &&
                localAimScan &&
                screenState.contains("MY_TURN_READY", ignoreCase = true) &&
                !isMissRetry &&
                !isChallengeSuccess &&
                !challengeShotAwaitingReview &&
                challengeShotAttemptCount < challengeTargetBalls
            if (singleShotChallengeNeedsGeometryAim && action.equals("powerShot", ignoreCase = true)) {
                if (!hasCompleteShotReferencePoints(decision)) {
                    shotCandidates.firstOrNull { it.rejectReason == null }?.let { candidate ->
                        applyShotCandidateToDecision(decision, candidate, screenW, screenH, fastShotPolicy)
                        decision.addProperty("singleShotForcedLocalAimCandidateId", candidate.id)
                    }
                }
                val referencesComplete = hasCompleteShotReferencePoints(decision)
                val pathBlockedForSingleShot = readBooleanField(
                    decision,
                    "pathBlocked",
                    "path_blocked",
                    "hasObstacle",
                    "has_obstacle",
                    "obstructed",
                ) == true
                val targetLegalForSingleShot = readBooleanField(
                    decision,
                    "targetLegal",
                    "target_legal",
                    "legalTarget",
                    "legal_target",
                ) != false
                if (referencesComplete && !pathBlockedForSingleShot && targetLegalForSingleShot) {
                    action = "localAimScan"
                    decision.addProperty("action", action)
                    decision.addProperty("singleShotForcedLocalAimScan", true)
                    decision.addProperty(
                        "singleShotForcedLocalAimReason",
                        "single-ball challenge requires a geometry line click and post-click confirmation before powerShot",
                    )
                    decision.addProperty("singleShotModelAimLineStatus", aimLineStatus ?: "unknown")
                } else {
                    action = "wait"
                    decision.addProperty("action", action)
                    decision.addProperty("singleShotGeometryAimBlocked", true)
                    decision.addProperty(
                        "singleShotGeometryAimBlockedReason",
                        "references_complete=$referencesComplete path_blocked=$pathBlockedForSingleShot target_legal=$targetLegalForSingleShot",
                    )
                }
            }
            if (challengeMode && challengeShotAttemptCount >= challengeTargetBalls &&
                challengeShotActionRequested && !isMissRetry && !isChallengeSuccess
            ) {
                action = "wait"
                decision.addProperty("action", action)
                decision.addProperty("challengeShotLimitReached", true)
                decision.addProperty("challengeShotLimitResultWaitCount", challengeShotLimitResultWaitCount + 1)
                decision.addProperty("challengeShotLimitReachedReason", "already used $challengeShotAttemptCount/$challengeTargetBalls shots in this attempt; wait for success/retry instead of firing again")
                decision.addProperty("rankedUnclearTargetShot", false)
                decision.addProperty("rankedUnclearTargetReason", "challenge_shot_limit_wait_for_result")
            }
            challengeNonTrainingTapBlockReason(
                screenState = screenState,
                action = action,
                decision = decision,
                tableObjectBallCount = tableObjectBallCount,
                tableTotalBallCount = tableTotalBallCount,
                cueBallVisible = cueBallVisible,
                isMissRetry = isMissRetry,
                isChallengeSuccess = isChallengeSuccess,
            )?.let { blockReason ->
                action = "wait"
                decision.addProperty("action", action)
                decision.addProperty("challengeNonTrainingTapBlocked", true)
                decision.addProperty("challengeNonTrainingTapBlockedReason", blockReason)
                decision.addProperty("rankedUnclearTargetShot", false)
                decision.addProperty("rankedUnclearTargetReason", "challenge_non_training_tap_blocked")
            }

            var stopAfterTrainingPerceptionLimit = false
            if (trainingArenaMode) {
                TrainingArenaDecisionContextMath.attachRuntimeGameMode(
                    decision = decision,
                    trainingArenaMode = true,
                    gameMode = gameMode,
                )
                val waitSignal = trainingArenaWaitSignal(decision, action, executeActions)
                val waitSnapshot = trainingWaitWatchdog.observe(waitSignal)
                attachTrainingWaitSnapshot(decision, waitSnapshot)
                if (waitSnapshot.perceptionStateReset) {
                    val resetReason = waitSnapshot.perceptionStateResetReason ?: waitSignal.reason
                    resetTrainingArenaTargetState(
                        reason = resetReason,
                        decision = decision,
                        staleLockReset = waitSignal.category == TrainingArenaWaitWatchdog.Category.STATE_RESET_REQUIRED,
                    )
                    trainingCueBallTracker.reset(resetReason)
                    decision.addProperty("aimControlTrainable", false)
                    decision.addProperty("candidateSelectionTrainable", false)
                }
                if (waitSnapshot.terminalFailure) {
                    stopAfterTrainingPerceptionLimit = true
                    screenState = "TRAINING_ARENA_PERCEPTION_RECOVERY_LIMIT"
                    action = "wait"
                    reason = "training perception recovery budget exhausted; stop instead of consuming max_steps"
                    decision.addProperty("screenState", screenState)
                    decision.addProperty("action", action)
                    decision.addProperty("reason", reason)
                    decision.addProperty("stoppedBy", "training_perception_recovery_limit")
                    decision.addProperty("aimControlTrainable", false)
                    decision.addProperty("candidateSelectionTrainable", false)
                }
                answer = GSON.toJson(decision)
            }

            val executeStartedAtMs = System.currentTimeMillis()
            val actionResult = executeDecision(
                service = service,
                decision = decision,
                action = action,
                executeActions = executeActions,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                screenW = screenW,
                screenH = screenH,
                enableAimControl = enableAimControl,
                enableSpinControl = enableSpinControl,
                strictAimConfirmation = strictAimConfirmation,
                localAimScan = localAimScan,
                challengeMode = challengeMode,
                sessionDir = sessionDir,
                step = step,
                saveDebugOverlays = saveScreenshots,
                fastShotPolicy = fastShotPolicy,
                llmSelectShotCandidate = llmSelectShotCandidate,
                tapOnlyAim = tapOnlyAim,
            )
            if (trainingArenaMode) {
                when {
                    actionResult.status == "training_restore_locked_target_for_fallback_success" -> {
                        trainingFallbackDirectionRestored = true
                        trainingReplanDirectionRestored = false
                    }
                    actionResult.status == "training_restore_locked_target_for_replan_success" -> {
                        trainingFallbackDirectionRestored = false
                        trainingReplanDirectionRestored = true
                    }
                    actionResult.status.startsWith("training_restore_locked_target_for_") -> {
                        trainingFallbackDirectionRestored = false
                        trainingReplanDirectionRestored = false
                    }
                    isShotAttemptStatus(actionResult.status) -> {
                        trainingFallbackDirectionRestored = false
                        trainingReplanDirectionRestored = false
                    }
                }
                val existingCandidateLock = trainingLockedShotCandidate
                if (existingCandidateLock != null) {
                    val initialAimTapDispatched = actionResult.coordinates["initialAimTapDispatched"] == true
                    val residualAimTapDispatched = actionResult.coordinates["residualAimTapDispatched"] == true
                    if (initialAimTapDispatched &&
                        TrainingShotCandidateLockMath.shouldIssueInitialAimCommand(existingCandidateLock.state)
                    ) {
                        existingCandidateLock.state = TrainingShotCandidateLockMath.recordInitialAimCommand(existingCandidateLock.state)
                    }
                    if (residualAimTapDispatched &&
                        TrainingShotCandidateLockMath.shouldIssueResidualAimCommand(existingCandidateLock.state)
                    ) {
                        existingCandidateLock.state = TrainingShotCandidateLockMath.recordResidualAimCommand(existingCandidateLock.state)
                    }
                    if (initialAimTapDispatched || residualAimTapDispatched) {
                        decision.add("trainingLockedShotCandidate", GSON.toJsonTree(existingCandidateLock.toMap()))
                    }
                }
                val candidateLockObservation = when (actionResult.status) {
                    "geometry_aim_tap_only_execution_unresponsive" -> TrainingShotCandidateLockMath.Observation.NO_RESPONSE
                    "geometry_aim_tap_only_perception_uncertain" -> TrainingShotCandidateLockMath.Observation.PERCEPTION_UNCERTAIN
                    else -> null
                }
                if (candidateLockObservation != null && existingCandidateLock != null) {
                    val transition = TrainingShotCandidateLockMath.observe(
                        state = existingCandidateLock.state,
                        observation = candidateLockObservation,
                        executionFailureBudget = TRAINING_TAP_CORRECTION_EXECUTION_FAILURE_BUDGET,
                        perceptionFailureBudget = TRAINING_TAP_CORRECTION_PERCEPTION_FAILURE_BUDGET,
                    )
                    if (transition != null) {
                        existingCandidateLock.state = transition.state
                        decision.add("trainingLockedShotCandidate", GSON.toJsonTree(existingCandidateLock.toMap()))
                        decision.addProperty("trainingShotCandidateLockActive", transition.remainsLocked)
                        decision.addProperty("trainingShotCandidateLockObservation", candidateLockObservation.name)
                        if (!transition.remainsLocked) {
                            unlockTrainingShotCandidate(decision, transition)
                            decision.addProperty("candidateRejected", true)
                            decision.addProperty("candidate_rejected", true)
                            decision.addProperty("replanAction", "REJECT_CURRENT_CANDIDATE_AND_REPLAN")
                            decision.addProperty("replan_action", "REJECT_CURRENT_CANDIDATE_AND_REPLAN")
                            decision.addProperty("aimControlTrainable", false)
                            decision.addProperty("candidateSelectionTrainable", false)
                        }
                    }
                }
                decision.addProperty("trainingFallbackDirectionRestoredStateAfterAction", trainingFallbackDirectionRestored)
                decision.addProperty("trainingReplanDirectionRestoredStateAfterAction", trainingReplanDirectionRestored)
            }
            if (challengeMode && readBooleanField(decision, "challengeResetBallPosition", "challenge_reset_ball_position") == true && actionResult.performed) {
                challengeForceResetNextReady = false
            }
            stepLatency.executeMs = System.currentTimeMillis() - executeStartedAtMs
            val verifyStartedAtMs = System.currentTimeMillis()
            val actionVerification = verifyActionEffect(
                service = service,
                before = beforeSignature,
                actionResult = actionResult,
                saveFile = if (saveScreenshots && actionResult.performed && shouldVerifyAction(actionResult.status)) {
                    File(sessionDir, "step_${step}_after.jpg")
                } else {
                    null
                }
            )
            stepLatency.verifyMs = System.currentTimeMillis() - verifyStartedAtMs
            val candidateReplanNeeded = !isShotAttemptStatus(actionResult.status) && candidateReplanRequested(decision, actionResult)
            val selectedRejectedCandidateId = if (candidateReplanNeeded) selectedCandidateIdForReplan(decision) else null
            val rejectedCandidateAdded = selectedRejectedCandidateId?.let { rejectedLocalGeometryCandidateIds.add(it) } == true
            var stopAfterCandidateReplanExhausted = false
            if (candidateReplanNeeded) {
                decision.addProperty("candidateRejected", true)
                decision.addProperty("candidate_rejected", true)
                decision.addProperty("replanAction", "REJECT_CURRENT_CANDIDATE_AND_REPLAN")
                decision.addProperty("replan_action", "REJECT_CURRENT_CANDIDATE_AND_REPLAN")
                selectedRejectedCandidateId?.let {
                    decision.addProperty("localGeometryRejectedCandidateId", it)
                    decision.addProperty("local_geometry_rejected_candidate_id", it)
                }
                decision.add("localGeometryRejectedCandidateIds", GSON.toJsonTree(rejectedLocalGeometryCandidateIds.toList()))
                decision.add("local_geometry_rejected_candidate_ids", GSON.toJsonTree(rejectedLocalGeometryCandidateIds.toList()))
                decision.addProperty("localGeometryRejectedCandidateAdded", rejectedCandidateAdded)
                val allCandidatesRejected = readBooleanField(decision, "allCandidatesRejected", "all_candidates_rejected") == true ||
                    (decision.get("screenState")?.asStringSafe() ?: decision.get("screen_state")?.asStringSafe()) == "LOCAL_GEOMETRY_CANDIDATES_EXHAUSTED_REPLAN"
                if (allCandidatesRejected) {
                    consecutiveCandidateReplanWaits += 1
                    decision.addProperty("candidateReplanExhaustedWaitCount", consecutiveCandidateReplanWaits)
                    stopAfterCandidateReplanExhausted =
                        consecutiveCandidateReplanWaits >= LOCAL_GEOMETRY_CANDIDATE_REPLAN_EXHAUSTED_MAX_WAITS
                    if (stopAfterCandidateReplanExhausted) {
                        decision.addProperty("candidateReplanExhaustedStop", true)
                    }
                } else {
                    consecutiveCandidateReplanWaits = 0
                }
                answer = GSON.toJson(decision)
            } else {
                consecutiveCandidateReplanWaits = 0
                if (isShotAttemptStatus(actionResult.status)) {
                    val previousTrainingTargetLock = trainingLockedTargetBallCenter
                    resetTrainingArenaTargetState(
                        reason = "shot_fired",
                        decision = decision,
                    )
                    trainingCueBallTracker.reset("shot_fired")
                    trainingTurnId += 1
                    decision.addProperty("trainingNextTurnId", trainingTurnId)
                    previousTrainingTargetLock?.let {
                        decision.add("trainingPreviousTargetLockBeforeReset", GSON.toJsonTree(it.toRelativeMap(screenW, screenH)))
                    }
                }
            }
            val basePostActionWaitMs = dynamicPostActionWaitMs(
                configuredStepDelayMs = stepDelayMs,
                action = action,
                screenState = screenState,
                outcome = outcome,
                actionResult = actionResult,
                actionVerification = actionVerification,
            )
            val postActionWaitMs = if (challengeMode && isShotAttemptStatus(actionResult.status)) {
                max(basePostActionWaitMs, CHALLENGE_POST_SHOT_REVIEW_WAIT_MS)
            } else {
                basePostActionWaitMs
            }
            val currentPowerResultLog = buildPowerResultLog(
                sessionId = sessionId,
                step = step,
                actionName = action,
                decision = decision,
                actionResult = actionResult,
                actionVerification = actionVerification,
                aimControlDataChain = null,
                targetPotted = null,
                objectBallsPotted = null,
                cueLineHitsTargetBall = cueLineHitsTargetBall,
                targetBallExtensionLineVisible = targetBallExtensionLineVisible,
                targetLineEntersPocket = targetLineEntersPocket,
            )
            val challengeShotAttemptIndex = if (challengeMode && isShotAttemptStatus(actionResult.status)) {
                challengeShotAttemptCount += 1
                challengeShotLimitResultWaitCount = 0
                decision.addProperty("challengeShotAttemptIndex", challengeShotAttemptCount)
                challengeShotAttemptCount
            } else {
                null
            }
            if (challengeMode) {
                decision.addProperty("challengeTargetBalls", challengeTargetBalls)
                decision.addProperty("challengeShotAttemptCount", challengeShotAttemptCount)
                decision.addProperty("challengeContinuedAfterShotCount", challengeContinuedAfterShotCount)
                decision.addProperty("challengeConfirmedObjectBallsPottedCount", challengeConfirmedObjectBallsPottedCount)
                if (challengeShotAttemptIndex != null) {
                    decision.addProperty("challengeShotObjectBallCountBefore", tableObjectBallCount)
                }
            }
            stepLatency.postWaitMs = postActionWaitMs
            stepLatency.totalStepMs = System.currentTimeMillis() - stepStartedAtMs + postActionWaitMs

            val stepSummary = mapOf(
                "step" to step,
                "screenState" to screenState,
                "action" to action,
                "confidence" to confidence,
                "reason" to reason.take(160),
                "highlightSkill" to highlightSkill,
                "shouldUseSkill" to shouldUseSkill,
                "targetBall" to targetBall,
                "targetPocket" to targetPocket,
                "aimLineStatus" to aimLineStatus,
                "cueLineHitsTargetBall" to cueLineHitsTargetBall,
                "targetBallExtensionLineVisible" to targetBallExtensionLineVisible,
                "targetLineEntersPocket" to targetLineEntersPocket,
                "outcome" to outcome,
                "tableObjectBallCount" to tableObjectBallCount,
                "tableTotalBallCount" to tableTotalBallCount,
                "cueBallVisible" to cueBallVisible,
                "tableObjectBallCountSource" to ballCountSource,
                "missCount" to missCount,
                "challengeTargetBalls" to if (challengeMode) challengeTargetBalls else null,
                "challengeShotAttemptIndex" to challengeShotAttemptIndex,
                "challengeShotAttemptCount" to if (challengeMode) challengeShotAttemptCount else null,
                "challengeContinuedAfterShotCount" to if (challengeMode) challengeContinuedAfterShotCount else null,
                "challengeConfirmedObjectBallsPottedCount" to if (challengeMode) challengeConfirmedObjectBallsPottedCount else null,
                "actionStatus" to actionResult.status,
                "actionCoordinates" to actionResult.coordinates,
                "actionDetail" to actionResult.detail.take(240),
                "candidateRejected" to candidateReplanNeeded,
                "replanAction" to if (candidateReplanNeeded) "REJECT_CURRENT_CANDIDATE_AND_REPLAN" else null,
                "localGeometryRejectedCandidateId" to selectedRejectedCandidateId,
                "localGeometryRejectedCandidateIds" to rejectedLocalGeometryCandidateIds.toList(),
                "actionChanged" to actionVerification.changed,
                "changeRatio" to actionVerification.changeRatio,
                "powerResultLog" to currentPowerResultLog,
                "powerResultUpdate" to postShotPowerResultLogOverride,
                "postActionWaitMs" to postActionWaitMs,
                "latency" to stepLatency.toMap(),
            )
            stepSummaries.add(stepSummary)

            appendRecord(logFile, mapOf(
                "step" to step,
                "game" to GAME_NAME,
                "model" to modelName,
                "screen_state" to screenState,
                "action_name" to action,
                "confidence" to confidence,
                "reason" to reason,
                "highlight_skill" to highlightSkill,
                "should_use_skill" to shouldUseSkill,
                "target_ball" to targetBall,
                "target_pocket" to targetPocket,
                "aim_line_status" to aimLineStatus,
                "cue_line_hits_target_ball" to cueLineHitsTargetBall,
                "target_ball_extension_line_visible" to targetBallExtensionLineVisible,
                "target_line_enters_pocket" to targetLineEntersPocket,
                "outcome" to outcome,
                "table_object_ball_count" to tableObjectBallCount,
                "table_total_ball_count" to tableTotalBallCount,
                "cue_ball_visible" to cueBallVisible,
                "table_object_ball_count_source" to ballCountSource,
                "local_ball_count_observation" to localBallCountObservation?.toMap(),
                "miss_count" to missCount,
                "challenge_target_balls" to if (challengeMode) challengeTargetBalls else null,
                "challenge_shot_attempt_index" to challengeShotAttemptIndex,
                "challenge_shot_attempt_count" to if (challengeMode) challengeShotAttemptCount else null,
                "challenge_continued_after_shot_count" to if (challengeMode) challengeContinuedAfterShotCount else null,
                "challenge_confirmed_object_balls_potted_count" to if (challengeMode) challengeConfirmedObjectBallsPottedCount else null,
                "fast_decision_source" to (decision.get("fastDecisionSource")?.asStringSafe() ?: decision.get("fast_decision_source")?.asStringSafe()),
                "ranked_unclear_target_shot" to (decision.get("rankedUnclearTargetShot")?.asBooleanSafe() ?: decision.get("ranked_unclear_target_shot")?.asBooleanSafe()),
                "local_geometry_execution_blocked" to (decision.get("localGeometryExecutionBlocked")?.asBooleanSafe() ?: decision.get("local_geometry_execution_blocked")?.asBooleanSafe()),
                "local_geometry_observe_only" to (decision.get("localGeometryObserveOnly")?.asBooleanSafe() ?: decision.get("local_geometry_observe_only")?.asBooleanSafe()),
                "candidate_aim_observe_only" to (decision.get("candidateAimObserveOnly")?.asBooleanSafe() ?: decision.get("candidate_aim_observe_only")?.asBooleanSafe()),
                "shot_candidate_count" to decision.get("shotCandidateCount")?.asDoubleSafe(),
                "selected_shot_candidate_id" to decision.get("selectedShotCandidateId")?.asStringSafe(),
                "candidate_rejected" to candidateReplanNeeded,
                "replan_action" to if (candidateReplanNeeded) "REJECT_CURRENT_CANDIDATE_AND_REPLAN" else null,
                "local_geometry_rejected_candidate_id" to selectedRejectedCandidateId,
                "local_geometry_rejected_candidate_ids" to rejectedLocalGeometryCandidateIds.toList(),
                "training_wait_category" to decision.get("trainingWaitCategory")?.asStringSafe(),
                "training_wait_reason" to decision.get("trainingWaitReason")?.asStringSafe(),
                "training_wait_streak" to decision.get("trainingWaitStreak")?.asDoubleSafe(),
                "max_training_wait_streak" to decision.get("maxTrainingWaitStreak")?.asDoubleSafe(),
                "stable_actionable_wait_streak" to decision.get("stableActionableWaitStreak")?.asDoubleSafe(),
                "perception_recovery_attempt" to decision.get("perceptionRecoveryAttempt")?.asDoubleSafe(),
                "perception_recovery_reason" to decision.get("perceptionRecoveryReason")?.asStringSafe(),
                "perception_state_reset" to decision.get("perceptionStateReset")?.asBooleanSafe(),
                "perception_state_reset_reason" to decision.get("perceptionStateResetReason")?.asStringSafe(),
                "raw_cue_blob_count" to decision.get("rawCueBlobCount")?.asDoubleSafe(),
                "cue_candidate_count" to decision.get("cueCandidateCount")?.asDoubleSafe(),
                "valid_cue_candidate_count" to decision.get("validCueCandidateCount")?.asDoubleSafe(),
                "selected_cue_candidate_id" to decision.get("selectedCueCandidateId")?.asStringSafe(),
                "stable_cue_ball_visible" to decision.get("stableCueBallVisible")?.asBooleanSafe(),
                "cue_ball_detection_status" to decision.get("cueBallDetectionStatus")?.asStringSafe(),
                "cue_ball_reject_reason_counts" to decision.get("cueBallRejectReasonCounts"),
                "cue_ball_detection_confidence" to decision.get("cueBallDetectionConfidence")?.asDoubleSafe(),
                "training_cue_ball_candidates" to decision.get("trainingCueBallCandidates"),
                "aim_control_trainable" to decision.get("aimControlTrainable")?.asBooleanSafe(),
                "candidate_selection_trainable" to decision.get("candidateSelectionTrainable")?.asBooleanSafe(),
                "raw_answer" to answer,
                "action" to actionResult.toMap(),
                "action_verification" to actionVerification.toMap(),
                "power_result_log" to currentPowerResultLog,
                "power_result_update" to postShotPowerResultLogOverride,
                "screenshot" to screenshotFile?.absolutePath,
                "image_size" to mapOf<String, Any?>("width" to imageWidth, "height" to imageHeight),
                "screen_size" to mapOf<String, Any?>("width" to screenW, "height" to screenH),
                "llm_latency_ms" to llmLatencyMs,
                "llm_attempts" to llmAttempts,
                "post_action_wait_ms" to postActionWaitMs,
                "latency" to stepLatency.toMap(),
                "timestamp" to System.currentTimeMillis(),
            ))
            if (recordTrainingSamples) {
                buildTrainingSample(
                    sessionId = sessionId,
                    gameMode = gameMode,
                    goal = goal,
                    step = step,
                    modelName = modelName,
                    screenState = screenState,
                    actionName = action,
                    confidence = confidence,
                    reason = reason,
                    targetBall = targetBall,
                    targetPocket = targetPocket,
                    aimLineStatus = aimLineStatus,
                    cueLineHitsTargetBall = cueLineHitsTargetBall,
                    targetBallExtensionLineVisible = targetBallExtensionLineVisible,
                    targetLineEntersPocket = targetLineEntersPocket,
                    outcome = outcome,
                    missCount = missCount,
                    decision = decision,
                    actionResult = actionResult,
                    actionVerification = actionVerification,
                    screenshotPath = screenshotFile?.absolutePath,
                    imageWidth = imageWidth,
                    imageHeight = imageHeight,
                    screenW = screenW,
                    screenH = screenH,
                    llmLatencyMs = llmLatencyMs,
                    lastShotAttemptStep = lastShotAttemptStep,
                    powerResultLogOverride = currentPowerResultLog,
                )?.let { appendRecord(trainingFile, it) }
            }
            if (stopAfterTrainingPerceptionLimit) {
                stoppedBy = "training_perception_recovery_limit"
                finalState = "TRAINING_ARENA_PERCEPTION_RECOVERY_LIMIT"
                break
            }
            if (stopAfterCandidateReplanExhausted) {
                stoppedBy = "local_geometry_candidates_exhausted_replan"
                finalState = "LOCAL_GEOMETRY_CANDIDATES_EXHAUSTED_REPLAN"
                break
            }
            if (isShotAttemptStatus(actionResult.status)) {
                lastShotAttemptStep = step
                lastShotPowerResultLog = currentPowerResultLog
                if (challengeMode) {
                    challengeShotAwaitingReview = true
                    val effectiveObjectBallCountBefore = tableObjectBallCount
                    val effectiveObjectBallCountBeforeReliable = effectiveObjectBallCountBefore?.let {
                        isChallengeBallCountReliableForPot(
                            observation = localBallCountObservation,
                            ballCountSource = ballCountSource,
                            objectBallCount = it,
                            challengeTargetBalls = challengeTargetBalls,
                        )
                    } == true
                    if (effectiveObjectBallCountBefore != null && effectiveObjectBallCountBeforeReliable) {
                        challengeCurrentAttemptMinObjectBallCount = min(challengeCurrentAttemptMinObjectBallCount ?: effectiveObjectBallCountBefore, effectiveObjectBallCountBefore)
                    }
                    lastChallengeShotObjectBallCountBefore = effectiveObjectBallCountBefore
                    lastChallengeShotObjectBallCountBeforeReliable = effectiveObjectBallCountBeforeReliable
                    lastChallengeShotStepForBallCount = step
                    decision.addProperty("challengeShotObjectBallCountBefore", effectiveObjectBallCountBefore)
                    decision.addProperty("challengeShotObjectBallCountBeforeReliable", effectiveObjectBallCountBeforeReliable)
                    decision.addProperty("challengeShotRawObjectBallCountBefore", tableObjectBallCount)
                    decision.addProperty("challengeCurrentAttemptMinObjectBallCount", challengeCurrentAttemptMinObjectBallCount)
                }
                val currentSafetyCap = decision.get("safetyPowerCap")?.asBooleanSafe()
                    ?: decision.get("safety_power_cap")?.asBooleanSafe()
                    ?: false
                val currentRankedUnclearShot = decision.get("rankedUnclearTargetShot")?.asBooleanSafe()
                    ?: decision.get("ranked_unclear_target_shot")?.asBooleanSafe()
                    ?: false
                val currentFastDecisionSource = decision.get("fastDecisionSource")?.asStringSafe()
                    ?: decision.get("fast_decision_source")?.asStringSafe()
                    ?: ""
                val usedLocalSafetyPolicy = currentFastDecisionSource.equals("local_safety_policy", ignoreCase = true) ||
                    currentFastDecisionSource.equals("local_ranked_repeat_policy", ignoreCase = true)
                consecutiveRankedSafetyShots = if (gameMode.equals("8_ball_ranked", ignoreCase = true) && (currentSafetyCap || currentRankedUnclearShot)) {
                    consecutiveRankedSafetyShots + 1
                } else {
                    0
                }
                consecutiveLocalSafetyFastShots = if (usedLocalSafetyPolicy && (currentSafetyCap || currentRankedUnclearShot)) {
                    consecutiveLocalSafetyFastShots + 1
                } else {
                    0
                }
            }

            Log.i(TAG, "[$GAME_NAME] step=$step state=$screenState action=$action confidence=$confidence result=${actionResult.status} changed=${actionVerification.changed} changeRatio=${actionVerification.changeRatio} detail=${actionResult.detail} verify=${actionVerification.detail} reason=$reason")

            if (challengeMode && stopOnChallengeMiss && isShotAttemptStatus(actionResult.status)) {
                appendRecord(logFile, mapOf(
                    "step" to step,
                    "event" to "challenge_shot_fired_waiting_result",
                    "status" to "shot_fired_waiting_result",
                    "detail" to "challenge debug mode fired one shot; wait for the next screen so VLM can classify Fill Game Info as success or retry dialog as miss",
                    "timestamp" to System.currentTimeMillis(),
                ))
            }

            if (challengeMode && localAimScan && (
                    actionResult.status == "local_aim_scan_missing_reference" ||
                        actionResult.status == "local_aim_scan_not_aligned" ||
                        actionResult.status == "geometry_aim_missing_reference" ||
                        actionResult.status == "geometry_aim_line_not_found" ||
                        actionResult.status == "geometry_aim_not_aligned" ||
                        actionResult.status == "geometry_aim_path_blocked" ||
                        actionResult.status == "geometry_aim_invalid_reference" ||
                        actionResult.status == "geometry_aim_drag_failed" ||
                        (stopOnChallengeMiss && actionResult.status == "geometry_aim_unconfirmed_no_shot" && !candidateReplanNeeded) ||
                        actionResult.status == "geometry_aim_rule_reject_no_shot" ||
                        actionResult.status == "geometry_aim_shot_failed"
                    )
            ) {
                stoppedBy = actionResult.status
                finalState = "LOCAL_AIM_SCAN_REVIEW_REQUIRED"
                break
            }
            if (challengeMode && readBooleanField(decision, "challengeShotLimitReached", "challenge_shot_limit_reached") == true) {
                challengeShotLimitResultWaitCount += 1
                if (challengeShotLimitResultWaitCount >= 5) {
                    missCount += 1
                    previousMissStep = step
                    appendRecord(logFile, mapOf(
                        "step" to step,
                        "event" to if (stopOnChallengeMiss) "challenge_shot_limit_review_required" else "challenge_shot_limit_failed_attempt_reset",
                        "status" to if (stopOnChallengeMiss) "shot_limit_review_required" else "shot_limit_no_success_retry_next_attempt",
                        "detail" to if (stopOnChallengeMiss) {
                            "used $challengeShotAttemptCount/$challengeTargetBalls shots without Fill Game Info success; stop now for teacher review and retraining before the next attempt"
                        } else {
                            "used $challengeShotAttemptCount/$challengeTargetBalls shots without Fill Game Info success; count as failed attempt and reset on next ready frame"
                        },
                        "challenge_confirmed_object_balls_potted_count" to challengeConfirmedObjectBallsPottedCount,
                        "challenge_target_balls" to challengeTargetBalls,
                        "miss_count" to missCount,
                        "timestamp" to System.currentTimeMillis(),
                    ))
                    if (stopOnChallengeMiss) {
                        decision.addProperty("challengeShotLimitReviewRequired", true)
                        stoppedBy = "challenge_shot_limit_review"
                        finalState = "CHALLENGE_SHOT_LIMIT_REVIEW_REQUIRED"
                        break
                    }
                    challengeShotAwaitingReview = false
                    challengeShotAttemptCount = 0
                    challengeContinuedAfterShotCount = 0
                    challengeConfirmedObjectBallsPottedCount = 0
                    challengeShotLimitResultWaitCount = 0
                    challengeForceResetNextReady = true
                    lastChallengeShotObjectBallCountBefore = null
                    lastChallengeShotStepForBallCount = null
                    lastShotPowerResultLog = null
                    challengeCurrentAttemptMinObjectBallCount = null
                    decision.addProperty("challengeAttemptResetAfterShotLimit", true)
                    if (missCount >= maxMisses) {
                        stoppedBy = "max_misses"
                        finalState = "MAX_MISSES"
                        break
                    }
                }
            }

            if (isMissRetry && previousMissStep != step) {
                missCount += 1
                previousMissStep = step
                challengeShotAwaitingReview = false
                challengeShotAttemptCount = 0
                challengeContinuedAfterShotCount = 0
                challengeConfirmedObjectBallsPottedCount = 0
                challengeShotLimitResultWaitCount = 0
                challengeForceResetNextReady = false
                lastChallengeShotObjectBallCountBefore = null
                lastChallengeShotObjectBallCountBeforeReliable = false
                lastChallengeShotStepForBallCount = null
                challengeCurrentAttemptMinObjectBallCount = null
                decision.addProperty("challengeAttemptResetAfterMissRetry", true)
                Log.i(TAG, "[$GAME_NAME] challenge miss counted missCount=$missCount/$maxMisses step=$step")
                if (missCount >= maxMisses) {
                    stoppedBy = "max_misses"
                    finalState = "MAX_MISSES"
                    break
                }
            }

            if (isChallengeSuccess) {
                if (recordTrainingSamples) {
                    val postShotResult = ActionResult(
                        performed = false,
                        status = "challenge_prior_shot_success_review_required",
                        detail = "previous challenge shot reached success/result screen; record final shot power outcome for review",
                    )
                    val postShotVerification = ActionVerification(
                        checked = false,
                        changed = false,
                        changeRatio = null,
                        detail = "post-shot success screen captured for prior shot review",
                    )
                    buildTrainingSample(
                        sessionId = sessionId,
                        gameMode = gameMode,
                        goal = goal,
                        step = step,
                        modelName = modelName,
                        screenState = screenState,
                        actionName = "postShotResultReview",
                        confidence = confidence,
                        reason = "previous shot reached challenge success/result screen; keep this as teacher-review sample",
                        targetBall = targetBall,
                        targetPocket = targetPocket,
                        aimLineStatus = aimLineStatus,
                        cueLineHitsTargetBall = cueLineHitsTargetBall,
                        targetBallExtensionLineVisible = targetBallExtensionLineVisible,
                        targetLineEntersPocket = targetLineEntersPocket,
                        outcome = "success",
                        missCount = missCount,
                        decision = decision,
                        actionResult = postShotResult,
                        actionVerification = postShotVerification,
                        screenshotPath = screenshotFile?.absolutePath,
                        imageWidth = imageWidth,
                        imageHeight = imageHeight,
                        screenW = screenW,
                        screenH = screenH,
                        llmLatencyMs = llmLatencyMs,
                        lastShotAttemptStep = lastShotAttemptStep,
                        powerResultLogOverride = postShotPowerResultLogOverride,
                    )?.let { appendRecord(trainingFile, it) }
                }
                stoppedBy = if (trainingArenaMode && screenState == "TRAINING_ARENA_CLEARED") {
                    "training_arena_cleared"
                } else {
                    "challenge_success"
                }
                finalState = if (trainingArenaMode && screenState == "TRAINING_ARENA_CLEARED") {
                    "TRAINING_ARENA_CLEARED"
                } else {
                    "CHALLENGE_SUCCESS"
                }
                break
            }

            if (action.equals("finish", ignoreCase = true)) {
                if (challengeMode) {
                    Log.i(TAG, "[$GAME_NAME] challenge mode ignored non-success finish at step=$step screenState=$screenState outcome=$outcome")
                } else {
                    stoppedBy = "model_finish"
                    break
                }
            }
            if (action.equals("askHuman", ignoreCase = true) || action.equals("ask_human", ignoreCase = true)) {
                stoppedBy = "ask_human"
                break
            }

            if (postActionWaitMs > 0L) Thread.sleep(postActionWaitMs)
            step += 1
        }

        val avgLatency = if (stepSummaries.isNotEmpty()) totalLatencyMs / stepSummaries.size else 0L
        val finalTrainingWaitSnapshot = trainingWaitWatchdog.snapshot()
        return ToolResult.success(mapOf(
            "status" to "completed",
            "game" to GAME_NAME,
            "model" to modelName,
            "mode" to "screenshot_vlm_play",
            "execute_actions" to executeActions,
            "highlight_playbook_enabled" to enableHighlightPlaybook,
            "aim_control_enabled" to enableAimControl,
            "spin_control_enabled" to enableSpinControl,
            "strict_aim_confirmation" to strictAimConfirmation,
            "local_aim_scan" to localAimScan,
            "stop_on_challenge_miss" to stopOnChallengeMiss,
            "challenge_mode" to challengeMode,
            "challenge_target_balls" to if (challengeMode) challengeTargetBalls else null,
            "challenge_shot_attempt_count" to if (challengeMode) challengeShotAttemptCount else null,
            "challenge_continued_after_shot_count" to if (challengeMode) challengeContinuedAfterShotCount else null,
            "miss_count" to missCount,
            "max_misses" to maxMisses,
            "game_mode" to gameMode,
            "record_training_samples" to recordTrainingSamples,
            "save_training_screenshots" to saveTrainingScreenshots,
            "fast_vlm_mode" to fastVlmMode,
            "llm_select_shot_candidate" to llmSelectShotCandidate,
            "realtime_vlm_enabled" to realtimeVlmEnabled,
            "training_arena_mode" to trainingArenaMode,
            "tap_only_aim" to tapOnlyAim,
            "policy_scope" to "shared_potting",
            "max_training_stale_lock_wait_streak" to maxTrainingStaleLockWaitStreak,
            "max_training_wait_streak" to finalTrainingWaitSnapshot.maxTrainingWaitStreak,
            "max_stable_actionable_wait_streak" to finalTrainingWaitSnapshot.maxStableActionableWaitStreak,
            "perception_recovery_attempt" to finalTrainingWaitSnapshot.perceptionRecoveryAttempt,
            "perception_recovery_reason" to finalTrainingWaitSnapshot.perceptionRecoveryReason,
            "total_screenshot_failure_count" to totalScreenshotFailures,
            "consecutive_screenshot_failure_count" to consecutiveScreenshotFailures,
            "screenshot_failure_limit" to TrainingArenaTargetStateMath.DEFAULT_SCREENSHOT_FAILURE_LIMIT,
            "last_valid_screenshot" to lastValidScreenshotPath,
            "steps" to stepSummaries.size,
            "max_steps" to if (unlimitedSteps) null else maxSteps,
            "max_steps_unlimited" to unlimitedSteps,
            "stopped_by" to stoppedBy,
            "final_state" to finalState,
            "state_counts" to stateCounts,
            "action_counts" to actionCounts,
            "avg_llm_latency_ms" to avgLatency,
            "log_dir" to sessionDir.absolutePath,
            "trajectory_file" to logFile.absolutePath,
            "training_samples_file" to trainingFile.absolutePath.takeIf { recordTrainingSamples },
            "recent_steps" to stepSummaries.takeLast(5),
            "note" to if (trainingArenaMode) {
                "训练场实时阶段只使用本地状态检测、通用小模型和 ghost-ball 几何；点击预测线确认后击球，不调用实时大模型，也不拖动左侧方向条。"
            } else {
                "这是截图级视觉闭环：local_aim_scan 下由本地几何计算 ghost ball，并在校验后执行固定右侧蓄力条 powerShot。"
            }
        ))
    }

    private data class ActionResult(
        val performed: Boolean,
        val status: String,
        val detail: String,
        val coordinates: Map<String, Any?> = emptyMap(),
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "performed" to performed,
            "status" to status,
            "detail" to detail,
            "coordinates" to coordinates,
        )
    }

    private fun selectedCandidateIdForReplan(decision: JsonObject): String? =
        listOfNotNull(
            decision.get("selectedShotCandidateId")?.asStringSafe(),
            decision.get("selected_shot_candidate_id")?.asStringSafe(),
            decision.getAsJsonObjectSafe("selectedShotCandidate")?.get("id")?.asStringSafe(),
            decision.getAsJsonObjectSafe("selected_shot_candidate")?.get("id")?.asStringSafe(),
            decision.getAsJsonObjectSafe("bestShotCandidate")?.get("id")?.asStringSafe(),
            decision.getAsJsonObjectSafe("best_shot_candidate")?.get("id")?.asStringSafe(),
            decision.get("localGeometryBestCandidateId")?.asStringSafe(),
            decision.get("local_geometry_best_candidate_id")?.asStringSafe(),
            decision.get("localGeometryExecutableCandidateId")?.asStringSafe(),
            decision.get("local_geometry_executable_candidate_id")?.asStringSafe(),
            decision.get("localGeometryObservedBestCandidateId")?.asStringSafe(),
            decision.get("local_geometry_observed_best_candidate_id")?.asStringSafe(),
        ).firstOrNull { it.isNotBlank() }

    private fun decisionRequestsCandidateReplan(decision: JsonObject): Boolean {
        val replanAction = decision.get("replanAction")?.asStringSafe()
            ?: decision.get("replan_action")?.asStringSafe()
        val screenState = decision.get("screenState")?.asStringSafe()
            ?: decision.get("screen_state")?.asStringSafe()
        return readBooleanField(decision, "candidateRejected", "candidate_rejected") == true ||
            readBooleanField(decision, "allCandidatesRejected", "all_candidates_rejected") == true ||
            replanAction == "REJECT_CURRENT_CANDIDATE_AND_REPLAN" ||
            screenState == "REJECT_CURRENT_CANDIDATE_AND_REPLAN" ||
            screenState == "LOCAL_GEOMETRY_CANDIDATES_EXHAUSTED_REPLAN"
    }

    private fun actionRequestsCandidateReplan(actionResult: ActionResult): Boolean {
        if (actionResult.detail.contains("REJECT_CURRENT_CANDIDATE_AND_REPLAN")) return true
        val coordinates = actionResult.coordinates
        if (nestedBoolean(coordinates, "candidateRejected") == true ||
            nestedBoolean(coordinates, "candidate_rejected") == true ||
            nestedString(coordinates, "replanAction") == "REJECT_CURRENT_CANDIDATE_AND_REPLAN" ||
            nestedString(coordinates, "replan_action") == "REJECT_CURRENT_CANDIDATE_AND_REPLAN"
        ) {
            return true
        }
        val repair = nestedMap(coordinates, "repair")
        if (nestedBoolean(repair, "candidateRejected") == true ||
            nestedBoolean(repair, "candidate_rejected") == true ||
            nestedString(repair, "replanAction") == "REJECT_CURRENT_CANDIDATE_AND_REPLAN" ||
            nestedString(repair, "replan_action") == "REJECT_CURRENT_CANDIDATE_AND_REPLAN"
        ) {
            return true
        }
        val lastRepairIteration = nestedMapList(repair, "iterations").lastOrNull()
        if (lastRepairIteration != null && iterationRequestsCandidateReplan(lastRepairIteration)) return true
        val lastTopIteration = nestedMapList(coordinates, "iterations").lastOrNull()
        return lastTopIteration != null && iterationRequestsCandidateReplan(lastTopIteration)
    }

    private fun iterationRequestsCandidateReplan(iteration: Map<*, *>): Boolean =
        nestedBoolean(iteration, "candidateRejected") == true ||
            nestedBoolean(iteration, "candidate_rejected") == true ||
            nestedString(iteration, "replanAction") == "REJECT_CURRENT_CANDIDATE_AND_REPLAN" ||
            nestedString(iteration, "replan_action") == "REJECT_CURRENT_CANDIDATE_AND_REPLAN" ||
            nestedString(iteration, "decision")?.contains("candidate_rejected", ignoreCase = true) == true

    private fun candidateReplanRequested(decision: JsonObject, actionResult: ActionResult): Boolean =
        decisionRequestsCandidateReplan(decision) || actionRequestsCandidateReplan(actionResult)

    private data class StepLatency(
        var captureMs: Long = 0L,
        var screenshotSaveMs: Long = 0L,
        var signatureMs: Long = 0L,
        var localDetectMs: Long = 0L,
        var encodeMs: Long = 0L,
        var promptBuildMs: Long = 0L,
        var vlmMs: Long = 0L,
        var parseMs: Long = 0L,
        var fallbackMs: Long = 0L,
        var executeMs: Long = 0L,
        var verifyMs: Long = 0L,
        var postWaitMs: Long = 0L,
        var totalStepMs: Long = 0L,
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "capture_ms" to captureMs,
            "screenshot_save_ms" to screenshotSaveMs,
            "signature_ms" to signatureMs,
            "local_detect_ms" to localDetectMs,
            "encode_ms" to encodeMs,
            "prompt_build_ms" to promptBuildMs,
            "vlm_ms" to vlmMs,
            "parse_ms" to parseMs,
            "fallback_ms" to fallbackMs,
            "execute_ms" to executeMs,
            "verify_ms" to verifyMs,
            "post_wait_ms" to postWaitMs,
            "total_step_ms" to totalStepMs,
        )
    }

    private data class ImageSignature(
        val width: Int,
        val height: Int,
        val samples: IntArray,
    )

    private data class FastPolicyPrediction(
        val label: String,
        val confidence: Double,
        val features: Map<String, String>,
    )

    private data class TrainingPolicyKnnPrediction(
        val value: Double,
        val neighborCount: Int,
        val nearestDistance: Double,
        val modelKey: String,
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "value" to value,
            "neighborCount" to neighborCount,
            "nearestDistance" to nearestDistance,
            "modelKey" to modelKey,
        )
    }

    private data class TrainingPowerSelection(
        val power: Double,
        val source: String,
        val prediction: TrainingPolicyKnnPrediction?,
        val usesKnnPrediction: Boolean,
        val knnRejectedOutOfDistribution: Boolean,
        val fallbackReason: String?,
        val longRoutePowerFloorApplied: Boolean,
    )

    private data class ShotCandidate(
        val id: String,
        val source: String,
        val targetBall: String?,
        val targetPocket: String?,
        val legalGroup: String?,
        val targetLegal: Boolean?,
        val pathBlocked: Boolean,
        val currentLinePottable: Boolean,
        val cueBall: ScreenPoint,
        val targetBallCenter: ScreenPoint,
        val targetPocketCenter: ScreenPoint,
        val safeTargetPocket: ScreenPoint,
        val ghostBall: ScreenPoint,
        val ballRadius: Double,
        val targetResponseCompensationDeg: Double = 0.0,
        val cueToGhostDistance: Double,
        val targetToPocketDistance: Double,
        val cutAngleDeg: Double,
        val minScreen: Double,
        val rejectReason: String?,
        val localScore: Double,
        val recommendedPower: Double,
        val recommendedPowerSource: String = "geometry_heuristic",
        val recommendedPowerNeighborCount: Int? = null,
        val recommendedPowerNearestDistance: Double? = null,
        val recommendedPowerKnnRejectedOutOfDistribution: Boolean = false,
        val recommendedPowerFallbackReason: String? = null,
        val recommendedPowerLongRoutePowerFloorApplied: Boolean = false,
        val detectedTargetBallRadius: Double? = null,
        val trainingGeometryReview: TrainingCandidateGeometryMath.CandidateReview? = null,
        val pocketCapturePlan: TrainingSafePocketMath.CapturePlan? = null,
    ) {
        fun toMap(): Map<String, Any?> {
            val nearestPath = trainingGeometryReview?.let { review ->
                listOf("cue" to review.cuePath, "target" to review.targetPath)
                    .filter { it.second.clearanceMarginPx != null }
                    .minByOrNull { it.second.clearanceMarginPx ?: Double.POSITIVE_INFINITY }
            }
            return linkedMapOf(
                "id" to id,
                "source" to source,
                "targetBall" to targetBall,
                "targetPocket" to targetPocket,
                "legalGroup" to legalGroup,
                "targetLegal" to targetLegal,
                "pathBlocked" to pathBlocked,
                "cuePathBlocked" to trainingGeometryReview?.cuePath?.blocked,
                "targetPathBlocked" to trainingGeometryReview?.targetPath?.blocked,
                "ghostBallInsideTable" to trainingGeometryReview?.ghostBallInsideTable,
                "pocketApproachValid" to trainingGeometryReview?.pocketApproachValid,
                "cueContactRayClearancePx" to trainingGeometryReview?.cueContact?.rayClearancePx,
                "cueContactCollisionDiameterPx" to trainingGeometryReview?.cueContact?.collisionDiameterPx,
                "cueContactMarginPx" to trainingGeometryReview?.cueContact?.contactMarginPx,
                "cueContactRequiredMarginPx" to trainingGeometryReview?.cueContact?.requiredContactMarginPx,
                "cueContactRobustForSingleTap" to trainingGeometryReview?.cueContact?.robustForSingleTap,
                "trainingPredictionValidationEligible" to trainingGeometryReview?.let {
                    TrainingCandidateGeometryMath.hardRejectReason(it) == null
                },
                "singleTapGhostBallExecutable" to trainingGeometryReview?.let {
                    TrainingCandidateGeometryMath.singleTapGhostBallRejectReason(it) == null
                },
                "currentLinePottable" to currentLinePottable,
                "cueBall" to mapOf("x" to cueBall.x, "y" to cueBall.y),
                "targetBallCenter" to mapOf("x" to targetBallCenter.x, "y" to targetBallCenter.y),
                "targetPocketCenter" to mapOf("x" to targetPocketCenter.x, "y" to targetPocketCenter.y),
                "safeTargetPocket" to mapOf("x" to safeTargetPocket.x, "y" to safeTargetPocket.y),
                "pocketCaptureAimPoint" to pocketCapturePlan?.aimPoint?.let { point ->
                    mapOf("x" to point.x, "y" to point.y)
                },
                "pocketCaptureEntryPoint" to pocketCapturePlan?.tableEntryPoint?.let { point ->
                    mapOf("x" to point.x, "y" to point.y)
                },
                "pocketCaptureMarginPx" to pocketCapturePlan?.pocketCaptureMarginPx,
                "pocketCaptureEntryDeviationPx" to pocketCapturePlan?.entryDeviationPx,
                "targetPathEntersPocketCaptureZone" to pocketCapturePlan?.targetPathEntersCaptureZone,
                "pocketCaptureRejectReason" to pocketCapturePlan?.rejectReason,
                "ghostBall" to mapOf("x" to ghostBall.x, "y" to ghostBall.y),
                "ballRadius" to ballRadius,
                "targetResponseCompensationDeg" to targetResponseCompensationDeg,
                "detectedTargetBallRadius" to detectedTargetBallRadius,
                "cueToGhostDistance" to cueToGhostDistance,
                "targetToPocketDistance" to targetToPocketDistance,
                "cutAngleDeg" to cutAngleDeg,
                "rejectReason" to rejectReason,
                "localScore" to localScore,
                "recommendedPower" to recommendedPower,
                "recommendedPowerSource" to recommendedPowerSource,
                "recommendedPowerNeighborCount" to recommendedPowerNeighborCount,
                "recommendedPowerNearestDistance" to recommendedPowerNearestDistance,
                "recommendedPowerKnnRejectedOutOfDistribution" to recommendedPowerKnnRejectedOutOfDistribution,
                "recommendedPowerFallbackReason" to recommendedPowerFallbackReason,
                "recommendedPowerLongRoutePowerFloorApplied" to recommendedPowerLongRoutePowerFloorApplied,
                "pathClearancePx" to nearestPath?.second?.pathClearancePx,
                "blockingThresholdPx" to nearestPath?.second?.blockingThresholdPx,
                "clearanceMarginPx" to nearestPath?.second?.clearanceMarginPx,
                "nearestBlockingPath" to nearestPath?.first,
                "nearestObstacle" to nearestPath?.second?.nearestObstacleCenter?.let { point ->
                    mapOf("x" to point.x, "y" to point.y)
                },
                "cuePathReview" to trainingGeometryReview?.cuePath?.let { path ->
                    mapOf(
                        "blocked" to path.blocked,
                        "pathClearancePx" to path.pathClearancePx,
                        "blockingThresholdPx" to path.blockingThresholdPx,
                        "clearanceMarginPx" to path.clearanceMarginPx,
                        "nearestObstacleId" to path.nearestObstacleId,
                        "nearestObstacleCenter" to path.nearestObstacleCenter?.let { point ->
                            mapOf("x" to point.x, "y" to point.y)
                        },
                    )
                },
                "targetPathReview" to trainingGeometryReview?.targetPath?.let { path ->
                    mapOf(
                        "blocked" to path.blocked,
                        "pathClearancePx" to path.pathClearancePx,
                        "blockingThresholdPx" to path.blockingThresholdPx,
                        "clearanceMarginPx" to path.clearanceMarginPx,
                        "nearestObstacleId" to path.nearestObstacleId,
                        "nearestObstacleCenter" to path.nearestObstacleCenter?.let { point ->
                            mapOf("x" to point.x, "y" to point.y)
                        },
                    )
                },
            )
        }
    }

    private data class LockedShotCandidate(
        val candidate: ShotCandidate,
        val createdStep: Int,
        var state: TrainingShotCandidateLockMath.State,
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "lockedTargetBall" to mapOf("x" to candidate.targetBallCenter.x, "y" to candidate.targetBallCenter.y),
            "lockedPocket" to mapOf("x" to candidate.targetPocketCenter.x, "y" to candidate.targetPocketCenter.y),
            "lockedPlannedGhostBall" to mapOf("x" to candidate.ghostBall.x, "y" to candidate.ghostBall.y),
            "lockedCandidateId" to state.candidateId,
            "lockedCandidateCreatedStep" to createdStep,
            "lockedCorrectionAttempt" to state.correctionAttempts,
            "lockedExecutionFailureCount" to state.executionFailureCount,
            "lockedPerceptionFailureCount" to state.perceptionFailureCount,
            "lockedInitialAimCommandIssued" to state.initialAimCommandIssued,
            "lockedResidualAimCommandIssued" to state.residualAimCommandIssued,
        )
    }

    private data class LocalTableBounds(
        val imageBounds: Rect,
        val screenBounds: Rect,
        val greenRatio: Double,
    )

    private data class LocalBallBlob(
        val centerImage: ScreenPoint,
        val centerScreen: ScreenPoint,
        val radiusImage: Double,
        val radiusScreen: Double,
        val area: Int,
        val boxWidth: Int,
        val boxHeight: Int,
        val fillRatio: Double,
        val kind: String,
        val source: String = "legacy_ball_component",
    )

    private data class TrainingGreenTargetRecoveryComponent(
        val centerImage: ScreenPoint,
        val centerScreen: ScreenPoint,
        val areaPx: Int,
        val boxWidthPx: Int,
        val boxHeightPx: Int,
        val fillRatio: Double,
        val review: TrainingGreenTargetRecoveryMath.ComponentReview,
        val recovered: Boolean,
        val rejectReason: String?,
    )

    private data class TrainingGreenTargetRecoveryResult(
        val predominantlyBlueTable: Boolean,
        val blueFeltPixelCount: Int,
        val greenOnlyPixelCount: Int,
        val tablePixelCount: Int,
        val recoveredBlobs: List<LocalBallBlob>,
        val components: List<TrainingGreenTargetRecoveryComponent>,
    )

    private data class TrainingArenaFrameSignature(
        val samples: IntArray,
    )

    private data class TrainingArenaFrameContext(
        val tableVisible: Boolean,
        val tableStable: Boolean,
        val ballMotionDetected: Boolean,
        val powerBarVisible: Boolean,
        val transientOverlayRatio: Double,
        val frameChangeRatio: Double?,
        val signature: TrainingArenaFrameSignature?,
    ) {
        val stableActionableFrame: Boolean
            get() = tableVisible && tableStable && powerBarVisible && !ballMotionDetected &&
                transientOverlayRatio < TRAINING_ARENA_TRANSIENT_OVERLAY_RATIO
    }

    private data class TrainingCueComponentMetrics(
        val centerImage: TrainingCueBallStateMath.Point,
        val areaPx: Int,
        val boxWidthPx: Int,
        val boxHeightPx: Int,
        val fillRatio: Double,
        val circularity: Double,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int,
    ) {
        val aspectRatio: Double
            get() = max(boxWidthPx, boxHeightPx).toDouble() / min(boxWidthPx, boxHeightPx).coerceAtLeast(1)
    }

    private data class TrainingRawCueComponent(
        val id: String,
        val points: List<ScreenPoint>,
        val metrics: TrainingCueComponentMetrics,
    )

    private data class TrainingCueCandidateRuntime(
        val id: String,
        val blob: LocalBallBlob,
        val rawComponent: TrainingRawCueComponent,
        val effectiveMetrics: TrainingCueComponentMetrics,
        val source: String,
        val guideMatch: LocalTargetGuideMatch?,
        val touchesCueStick: Boolean,
        val cueStickAnchor: GuideLineDetection?,
        val legacyRejectReasons: List<String>,
    )

    private data class TrainingCueBallDetectionResult(
        val frameReview: TrainingCueBallStateMath.FrameReview,
        val candidateById: Map<String, TrainingCueCandidateRuntime>,
        val rawCueBlobCount: Int,
        val expectedRadiusScreenPx: Double,
        val guideOriginScreen: ScreenPoint?,
        val predictionLineOriginScreen: ScreenPoint?,
        val cueStickAxisStartScreen: ScreenPoint?,
        val cueStickAxisEndScreen: ScreenPoint?,
    ) {
        val executableCueBall: LocalBallBlob?
            get() = frameReview.selectedStableCueBallCandidateId?.let { candidateById[it]?.blob }
    }

    private data class LocalTargetGuideMatch(
        val targetBall: LocalBallBlob,
        val guide: GuideLineDetection,
        val score: Double,
    )

    private data class HudTargetIconComponent(
        val centerX: Double,
        val centerY: Double,
        val area: Int,
        val width: Int,
        val height: Int,
    )

    private data class LocalBallCountObservation(
        val tableObjectBallCount: Int,
        val tableTotalBallCount: Int,
        val cueBallVisible: Boolean,
        val cueBallCount: Int,
        val hudObjectBallCount: Int?,
        val rawTargetBlobCount: Int,
        val visualObjectBallCount: Int,
        val rawCueBlobCount: Int,
        val objectBallCountSourceDetail: String,
        val mergedTargetCenters: List<ScreenPoint>,
        val tableGreenRatio: Double,
        val confidence: Double,
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "tableObjectBallCount" to tableObjectBallCount,
            "tableTotalBallCount" to tableTotalBallCount,
            "cueBallVisible" to cueBallVisible,
            "cueBallCount" to cueBallCount,
            "hudObjectBallCount" to hudObjectBallCount,
            "rawTargetBlobCount" to rawTargetBlobCount,
            "visualObjectBallCount" to visualObjectBallCount,
            "rawCueBlobCount" to rawCueBlobCount,
            "objectBallCountSourceDetail" to objectBallCountSourceDetail,
            "mergedTargetCenters" to mergedTargetCenters.map { mapOf("x" to it.x, "y" to it.y) },
            "tableGreenRatio" to tableGreenRatio,
            "confidence" to confidence,
        )
    }

    private data class LocalPocket(
        val name: String,
        val center: ScreenPoint,
    )

    private data class ActionVerification(
        val checked: Boolean,
        val changed: Boolean?,
        val changeRatio: Double?,
        val detail: String,
        val afterScreenshot: String? = null,
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "checked" to checked,
            "changed" to changed,
            "change_ratio" to changeRatio,
            "detail" to detail,
            "after_screenshot" to afterScreenshot,
        )
    }

    private fun buildTrainingSample(
        sessionId: String,
        gameMode: String,
        goal: String,
        step: Int,
        modelName: String,
        screenState: String,
        actionName: String,
        confidence: Double,
        reason: String,
        targetBall: String?,
        targetPocket: String?,
        aimLineStatus: String?,
        cueLineHitsTargetBall: Boolean?,
        targetBallExtensionLineVisible: Boolean?,
        targetLineEntersPocket: Boolean?,
        outcome: String?,
        missCount: Int,
        decision: JsonObject,
        actionResult: ActionResult,
        actionVerification: ActionVerification,
        screenshotPath: String?,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
        llmLatencyMs: Long,
        lastShotAttemptStep: Int?,
        powerResultLogOverride: Map<String, Any?>? = null,
    ): Map<String, Any?>? {
        val sampleType = inferTrainingSampleType(actionName, screenState, outcome, actionResult.status) ?: return null
        val cueBall = readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "cueBallCenter", "cue_ball_center", "scanCenter", "scan_center")
        val targetBallCenter = readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "targetBallCenter", "target_ball_center")
        val targetPocketCenter = readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "targetPocketCenter", "target_pocket_center", "pocketCenter", "pocket_center")
        val aimHandle = readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "aimHandle", "aim_handle")
            ?: readAimDragStartPoint(decision, screenW, screenH, imageWidth, imageHeight)
        val pathBlocked = readBooleanField(decision, "pathBlocked", "path_blocked", "hasObstacle", "has_obstacle", "obstructed")
        val legalGroup = decision.get("legalGroup")?.asStringSafe()
            ?: decision.get("legal_group")?.asStringSafe()
        val targetLegal = readBooleanField(decision, "targetLegal", "target_legal", "legalTarget", "legal_target")
        val targetLegalityInferred = decision.get("targetLegalityInferred")?.asBooleanSafe()
            ?: decision.get("target_legality_inferred")?.asBooleanSafe()
        val targetLegalityInferredReason = decision.get("targetLegalityInferredReason")?.asStringSafe()
            ?: decision.get("target_legality_inferred_reason")?.asStringSafe()
        val safetyPowerCap = decision.get("safetyPowerCap")?.asBooleanSafe()
            ?: decision.get("safety_power_cap")?.asBooleanSafe()
        val safetyPowerCapReason = decision.get("safetyPowerCapReason")?.asStringSafe()
            ?: decision.get("safety_power_cap_reason")?.asStringSafe()
        val rankedUnclearTargetShot = decision.get("rankedUnclearTargetShot")?.asBooleanSafe()
            ?: decision.get("ranked_unclear_target_shot")?.asBooleanSafe()
        val rankedUnclearTargetReason = decision.get("rankedUnclearTargetReason")?.asStringSafe()
            ?: decision.get("ranked_unclear_target_reason")?.asStringSafe()
        val rankedAlignedPowerFloor = decision.get("rankedAlignedPowerFloor")?.asBooleanSafe()
            ?: decision.get("ranked_aligned_power_floor")?.asBooleanSafe()
        val rankedAlignedPowerFloorReason = decision.get("rankedAlignedPowerFloorReason")?.asStringSafe()
            ?: decision.get("ranked_aligned_power_floor_reason")?.asStringSafe()
        val fastDecisionSource = decision.get("fastDecisionSource")?.asStringSafe()
            ?: decision.get("fast_decision_source")?.asStringSafe()
        val fastPolicyLabel = decision.get("fastPolicyLabel")?.asStringSafe()
            ?: decision.get("fast_policy_label")?.asStringSafe()
        val fastPolicyConfidence = decision.get("fastPolicyConfidence")?.asDoubleSafe()
            ?: decision.get("fast_policy_confidence")?.asDoubleSafe()
        val fastPolicyApplied = decision.get("fastPolicyApplied")?.asBooleanSafe()
            ?: decision.get("fast_policy_applied")?.asBooleanSafe()
        val fastPolicyActionOverride = decision.get("fastPolicyActionOverride")?.asStringSafe()
            ?: decision.get("fast_policy_action_override")?.asStringSafe()
        val fastPolicyShotCategory = decision.get("fastPolicyShotCategory")?.asStringSafe()
            ?: decision.get("fast_policy_shot_category")?.asStringSafe()
        val localGeometryObservedBestCandidateId = decision.get("localGeometryObservedBestCandidateId")?.asStringSafe()
            ?: decision.get("local_geometry_observed_best_candidate_id")?.asStringSafe()
        val localGeometryExecutableCandidateId = decision.get("localGeometryExecutableCandidateId")?.asStringSafe()
            ?: decision.get("local_geometry_executable_candidate_id")?.asStringSafe()
        val localGeometryBestCandidateId = decision.get("localGeometryBestCandidateId")?.asStringSafe()
            ?: decision.get("local_geometry_best_candidate_id")?.asStringSafe()
        val localGeometryCandidateSwitched = decision.get("localGeometryCandidateSwitched")?.asBooleanSafe()
            ?: decision.get("local_geometry_candidate_switched")?.asBooleanSafe()
        val localGeometryCandidateSwitchSuppressed = decision.get("localGeometryCandidateSwitchSuppressed")?.asBooleanSafe()
            ?: decision.get("local_geometry_candidate_switch_suppressed")?.asBooleanSafe()
        val candidateRejected = readBooleanField(decision, "candidateRejected", "candidate_rejected")
        val replanAction = decision.get("replanAction")?.asStringSafe()
            ?: decision.get("replan_action")?.asStringSafe()
        val localGeometryRejectedCandidateId = decision.get("localGeometryRejectedCandidateId")?.asStringSafe()
            ?: decision.get("local_geometry_rejected_candidate_id")?.asStringSafe()
        val localGeometryRejectedCandidateIds = decision.get("localGeometryRejectedCandidateIds")
            ?: decision.get("local_geometry_rejected_candidate_ids")
        val challengeNoClearPotFullPower = decision.get("challengeNoClearPotFullPower")?.asBooleanSafe()
            ?: decision.get("challenge_no_clear_pot_full_power")?.asBooleanSafe()
        val challengeNoClearPotReason = decision.get("challengeNoClearPotReason")?.asStringSafe()
            ?: decision.get("challenge_no_clear_pot_reason")?.asStringSafe()
        val tableObjectBallCount = decision.readIntField(
            "tableObjectBallCount",
            "table_object_ball_count",
            "objectBallsRemaining",
            "object_balls_remaining",
            "remainingObjectBalls",
            "remaining_object_balls",
        )
        val cueBallVisible = readBooleanField(decision, "cueBallVisible", "cue_ball_visible")
        val tableTotalBallCount = decision.readIntField(
            "tableTotalBallCount",
            "table_total_ball_count",
            "totalBallsOnTable",
            "total_balls_on_table",
        )
        val tableObjectBallCountSource = decision.get("tableObjectBallCountSource")?.asStringSafe()
            ?: decision.get("table_object_ball_count_source")?.asStringSafe()
        val localBallCountObservation = decision.get("localBallCountObservation")
            ?: decision.get("local_ball_count_observation")
        val challengePriorShotOutcome = decision.get("challengePriorShotOutcome")?.asStringSafe()
            ?: decision.get("challenge_prior_shot_outcome")?.asStringSafe()
        val challengePriorShotTrainingOutcome = decision.get("challengePriorShotTrainingOutcome")?.asStringSafe()
            ?: decision.get("challenge_prior_shot_training_outcome")?.asStringSafe()
        val challengePriorShotObjectBallCountBefore = decision.readIntField("challengePriorShotObjectBallCountBefore", "challenge_prior_shot_object_ball_count_before")
        val challengePriorShotObjectBallCountAfter = decision.readIntField("challengePriorShotObjectBallCountAfter", "challenge_prior_shot_object_ball_count_after")
        val challengePriorShotObjectBallsPotted = decision.readIntField("challengePriorShotObjectBallsPotted", "challenge_prior_shot_object_balls_potted")
        val actionCoordinates = actionResult.coordinates
        val confirmationMap = actionCoordinates["confirmation"] as? Map<*, *>
        val ballRadius = readBallRadius(decision, screenW, screenH)
        val aimControlDataChain = buildAimControlDataChain(
            cueBall = cueBall,
            targetBall = targetBallCenter,
            targetPocket = targetPocketCenter,
            ballRadius = ballRadius,
            screenW = screenW,
            screenH = screenH,
            pathBlocked = pathBlocked,
            actionCoordinates = actionCoordinates,
        )
        val aimControlSummary = aimControlDataChain?.get("summary")
        val rawPowerResultLog = powerResultLogOverride ?: buildPowerResultLog(
            sessionId = sessionId,
            step = step,
            actionName = actionName,
            decision = decision,
            actionResult = actionResult,
            actionVerification = actionVerification,
            aimControlDataChain = aimControlDataChain,
            targetPotted = null,
            objectBallsPotted = challengePriorShotObjectBallsPotted,
            cueLineHitsTargetBall = cueLineHitsTargetBall,
            targetBallExtensionLineVisible = targetBallExtensionLineVisible,
            targetLineEntersPocket = targetLineEntersPocket,
        )
        val powerResultUpdateOnly = rawPowerResultLog != null && (
            actionName.equals("postShotReadyReview", ignoreCase = true) ||
                actionName.equals("postShotResultReview", ignoreCase = true) ||
                actionResult.status.startsWith("challenge_prior_shot_")
            )
        val powerResultLog = rawPowerResultLog.takeUnless { powerResultUpdateOnly }
        val powerResultUpdate = rawPowerResultLog.takeIf { powerResultUpdateOnly }
        val normalizedState = screenState.trim().lowercase(Locale.ROOT)
        val normalizedAction = actionName.trim().lowercase(Locale.ROOT)
        val normalizedTargetBall = targetBall?.trim()?.lowercase(Locale.ROOT)
        val shotCategory = if (sampleType == "shot_attempt" && safetyPowerCap == true) {
            "safety_power_cap"
        } else if (sampleType == "shot_attempt" && rankedUnclearTargetShot == true) {
            "ranked_unclear_target_shot"
        } else if (sampleType == "shot_attempt" && (
                normalizedState.contains("break") ||
                    normalizedTargetBall == "rack" ||
                    (normalizedAction.contains("power") && cueBall == null && targetBallCenter == null && targetPocketCenter == null && actionCoordinates["geometry"] == null)
                )
        ) {
            "power_only_or_break"
        } else if (sampleType == "shot_attempt") {
            "targeted_shot"
        } else {
            null
        }
        val features = linkedMapOf<String, Any?>(
            "shot_category" to shotCategory,
            "fast_policy_shot_category" to fastPolicyShotCategory,
            "screen_points" to mapOf(
                "cueBall" to cueBall?.toMap(),
                "targetBall" to targetBallCenter?.toMap(),
                "targetPocket" to targetPocketCenter?.toMap(),
                "aimHandle" to aimHandle?.toMap(),
            ),
            "path_blocked" to pathBlocked,
            "table_object_ball_count" to tableObjectBallCount,
            "table_total_ball_count" to tableTotalBallCount,
            "cue_ball_visible" to cueBallVisible,
            "table_object_ball_count_source" to tableObjectBallCountSource,
            "local_ball_count_observation" to localBallCountObservation,
            "challenge_prior_shot_outcome" to challengePriorShotOutcome,
            "challenge_prior_shot_training_outcome" to challengePriorShotTrainingOutcome,
            "challenge_prior_shot_object_ball_count_before" to challengePriorShotObjectBallCountBefore,
            "challenge_prior_shot_object_ball_count_after" to challengePriorShotObjectBallCountAfter,
            "challenge_prior_shot_object_balls_potted" to challengePriorShotObjectBallsPotted,
            "ball_radius" to roundMetric(ballRadius),
            "geometry" to actionCoordinates["geometry"],
            "aim_control_data_chain" to aimControlDataChain,
            "aim_control_summary" to aimControlSummary,
            "power_result_log" to powerResultLog,
            "power_result_update" to powerResultUpdate,
            "shot_alignment_mode" to actionCoordinates["shotAlignmentMode"],
            "cue_angle_error_deg" to firstPresent(actionCoordinates, "cueAngleErrorDeg", "lastCueAngleErrorDeg", "bestCueAngleErrorDeg"),
            "prediction_angle_error_deg" to firstPresent(actionCoordinates, "predictionAngleErrorDeg", "lastPredictionAngleErrorDeg"),
            "cue_ghost_check" to firstPresent(actionCoordinates, "cueGhostCheck", "lastCueGhostCheck", "bestCueGhostCheck"),
            "pocket_ray_check" to firstPresent(actionCoordinates, "pocketRayCheck", "lastPocketRayCheck"),
            "iterations" to actionCoordinates["iterations"],
            "shot_candidates" to decision.get("shotCandidatesLocal"),
            "shot_candidate_count" to decision.get("shotCandidateCount")?.asDoubleSafe(),
            "best_shot_candidate" to decision.get("bestShotCandidate"),
            "selected_shot_candidate" to decision.get("selectedShotCandidate"),
            "selected_shot_candidate_id" to decision.get("selectedShotCandidateId")?.asStringSafe(),
            "local_geometry_observed_best_candidate_id" to localGeometryObservedBestCandidateId,
            "local_geometry_executable_candidate_id" to localGeometryExecutableCandidateId,
            "local_geometry_best_candidate_id" to localGeometryBestCandidateId,
            "local_geometry_candidate_switched" to localGeometryCandidateSwitched,
            "local_geometry_candidate_switch_suppressed" to localGeometryCandidateSwitchSuppressed,
            "candidate_rejected" to candidateRejected,
            "replan_action" to replanAction,
            "local_geometry_rejected_candidate_id" to localGeometryRejectedCandidateId,
            "local_geometry_rejected_candidate_ids" to localGeometryRejectedCandidateIds,
            "challenge_no_clear_pot_full_power" to challengeNoClearPotFullPower,
            "challenge_no_clear_pot_reason" to challengeNoClearPotReason,
            "target_pot_path_confirmed" to confirmationMap?.get("targetPotPathConfirmed"),
            "target_to_pocket_distance_px" to confirmationMap?.get("targetToPocketDistancePx"),
            "target_prediction_error_deg" to confirmationMap?.get("targetPredictionErrorDeg"),
            "projected_pocket_miss_px" to confirmationMap?.get("projectedPocketMissPx"),
            "allowed_pocket_margin_px" to confirmationMap?.get("allowedPocketMarginPx"),
            "target_line_enters_safe_pocket_zone" to confirmationMap?.get("targetLineEntersSafePocketZone"),
            "aim_confirmation_aligned" to confirmationMap?.get("aligned"),
            "target_prediction_strong_enough" to confirmationMap?.get("targetPredictionStrongEnough"),
        )
        features.putAll(
            shotDirectionGeometryFeatures(
                cueBall = cueBall,
                targetBall = targetBallCenter,
                targetPocket = targetPocketCenter,
                ballRadius = ballRadius,
                screenW = screenW,
                screenH = screenH,
                pathBlocked = pathBlocked,
                cueLineHitsTargetBall = cueLineHitsTargetBall,
                targetBallExtensionLineVisible = targetBallExtensionLineVisible,
                targetLineEntersPocket = targetLineEntersPocket,
                targetLegal = targetLegal,
                action = actionName,
                actionStatus = actionResult.status,
                shotAlignmentMode = actionCoordinates["shotAlignmentMode"]?.toString(),
            )
        )
        val targetRejectedAsArtifact = readBooleanField(
            decision,
            "targetRejectedAsPredictionArtifact",
            "target_rejected_as_prediction_artifact",
        ) == true && readBooleanField(decision, "targetLockInStableSet", "target_lock_in_stable_set") == false
        val controlTrainability = TrainingArenaTargetStateMath.controlTrainability(
            trainingArenaMode = TrainingArenaTargetStateMath.appliesTo(gameMode),
            signals = TrainingArenaTargetStateMath.TrainingBoundarySignals(
                keepCurrentDirectionFullPower = readBooleanField(
                    decision,
                    "trainingKeepCurrentDirectionFullPower",
                    "training_keep_current_direction_full_power",
                ) == true,
                physicalInvalidFallback = readBooleanField(
                    decision,
                    "trainingPhysicalInvalidFallback",
                    "training_physical_invalid_fallback",
                    "allGeneratedCandidatesGeometricallyRejected",
                    "all_generated_candidates_geometrically_rejected",
                ) == true,
                staleLockReset = readBooleanField(decision, "staleLockReset", "stale_lock_reset") == true,
                targetLockRejectedAsArtifact = targetRejectedAsArtifact,
                targetLockPending = readBooleanField(decision, "trainingTargetLockPending", "training_target_lock_pending") == true,
                screenshotFailure = actionResult.status.contains("screenshot_failure", ignoreCase = true),
                cuePerceptionFailure = readBooleanField(decision, "trainingCuePerceptionFailure") == true,
                cueTrackLost = readBooleanField(decision, "trainingCueBallTrackLost") == true,
                targetPerceptionFailure = readBooleanField(decision, "trainingTargetPerceptionFailure") == true,
                perceptionReset = readBooleanField(decision, "perceptionStateReset") == true,
                stableActionableTimeout = readBooleanField(decision, "trainingWaitTerminalFailure") == true,
            ),
        )
        return mapOf(
            "schema_version" to 1,
            "sample_type" to sampleType,
            "label_status" to "unlabeled",
            "needs_llm_review" to needsLlmReview(sampleType, confidence, outcome, actionResult, actionVerification),
            "aim_control_trainable" to controlTrainability.aimControlTrainable,
            "candidate_selection_trainable" to controlTrainability.candidateSelectionTrainable,
            "session_id" to sessionId,
            "step" to step,
            "linked_previous_shot_step" to lastShotAttemptStep.takeIf { sampleType == "post_shot_review" },
            "game" to GAME_NAME,
            "game_mode" to gameMode,
            "environment_mode" to if (gameMode.equals("8_ball_training_arena", ignoreCase = true)) "training_arena" else gameMode,
            "policy_scope" to "shared_potting",
            "goal" to goal,
            "model" to modelName,
            "screen" to mapOf(
                "state" to screenState,
                "image_size" to mapOf("width" to imageWidth, "height" to imageHeight),
                "screen_size" to mapOf("width" to screenW, "height" to screenH),
                "screenshot" to screenshotPath,
            ),
            "vlm_decision" to mapOf(
                "action" to actionName,
                "confidence" to confidence,
                "reason" to reason,
                "target_ball" to targetBall,
                "target_pocket" to targetPocket,
                "aim_line_status" to aimLineStatus,
                "cue_line_hits_target_ball" to cueLineHitsTargetBall,
                "target_ball_extension_line_visible" to targetBallExtensionLineVisible,
                "target_line_enters_pocket" to targetLineEntersPocket,
                "legal_group" to legalGroup,
                "target_legal" to targetLegal,
                "target_legality_inferred" to targetLegalityInferred,
                "target_legality_inferred_reason" to targetLegalityInferredReason,
                "safety_power_cap" to safetyPowerCap,
                "safety_power_cap_reason" to safetyPowerCapReason,
                "ranked_unclear_target_shot" to rankedUnclearTargetShot,
                "ranked_unclear_target_reason" to rankedUnclearTargetReason,
                "ranked_aligned_power_floor" to rankedAlignedPowerFloor,
                "ranked_aligned_power_floor_reason" to rankedAlignedPowerFloorReason,
                "table_object_ball_count" to tableObjectBallCount,
                "table_total_ball_count" to tableTotalBallCount,
                "cue_ball_visible" to cueBallVisible,
                "table_object_ball_count_source" to tableObjectBallCountSource,
                "local_ball_count_observation" to localBallCountObservation,
                "challenge_prior_shot_outcome" to challengePriorShotOutcome,
                "challenge_prior_shot_training_outcome" to challengePriorShotTrainingOutcome,
                "challenge_prior_shot_object_ball_count_before" to challengePriorShotObjectBallCountBefore,
                "challenge_prior_shot_object_ball_count_after" to challengePriorShotObjectBallCountAfter,
                "challenge_prior_shot_object_balls_potted" to challengePriorShotObjectBallsPotted,
                "fast_decision_source" to fastDecisionSource,
                "fast_policy_label" to fastPolicyLabel,
                "fast_policy_confidence" to fastPolicyConfidence,
                "fast_policy_applied" to fastPolicyApplied,
                "fast_policy_action_override" to fastPolicyActionOverride,
                "local_geometry_observed_best_candidate_id" to localGeometryObservedBestCandidateId,
                "local_geometry_executable_candidate_id" to localGeometryExecutableCandidateId,
                "local_geometry_best_candidate_id" to localGeometryBestCandidateId,
                "local_geometry_candidate_switched" to localGeometryCandidateSwitched,
                "local_geometry_candidate_switch_suppressed" to localGeometryCandidateSwitchSuppressed,
                "candidate_rejected" to candidateRejected,
                "replan_action" to replanAction,
                "local_geometry_rejected_candidate_id" to localGeometryRejectedCandidateId,
                "local_geometry_rejected_candidate_ids" to localGeometryRejectedCandidateIds,
                "challenge_no_clear_pot_full_power" to challengeNoClearPotFullPower,
                "challenge_no_clear_pot_reason" to challengeNoClearPotReason,
                "outcome" to outcome,
                "raw_points_1000" to mapOf(
                    "cueBallCenter" to readRawPoint(decision, "cueBallCenter", "cue_ball_center", "scanCenter", "scan_center"),
                    "targetBallCenter" to readRawPoint(decision, "targetBallCenter", "target_ball_center"),
                    "targetPocketCenter" to readRawPoint(decision, "targetPocketCenter", "target_pocket_center", "pocketCenter", "pocket_center"),
                    "aimHandle" to readRawPoint(decision, "aimHandle", "aim_handle"),
                ),
            ),
            "aim_control_data_chain" to aimControlDataChain,
            "power_result_log" to powerResultLog,
            "power_result_update" to powerResultUpdate,
            "features" to features,
            "execution" to mapOf(
                "status" to actionResult.status,
                "performed" to actionResult.performed,
                "detail" to actionResult.detail,
                "coordinates" to actionCoordinates,
                "verification" to actionVerification.toMap(),
                "llm_latency_ms" to llmLatencyMs,
            ),
            "labels" to mapOf(
                "outcome" to outcome,
                "miss_count" to missCount,
                "failure_reason" to null,
                "angle_label" to null,
                "power_label" to null,
                "strategy_label" to null,
                "teacher_notes" to null,
            ),
            "timestamp" to System.currentTimeMillis(),
        )
    }

    private fun buildPowerResultLog(
        sessionId: String,
        step: Int,
        actionName: String,
        decision: JsonObject,
        actionResult: ActionResult,
        actionVerification: ActionVerification,
        aimControlDataChain: Map<String, Any?>?,
        targetPotted: Boolean?,
        objectBallsPotted: Int?,
        cueLineHitsTargetBall: Boolean?,
        targetBallExtensionLineVisible: Boolean?,
        targetLineEntersPocket: Boolean?,
    ): Map<String, Any?>? {
        val coordinates = actionResult.coordinates
        val requestedPower = firstPowerValue(
            nestedDouble(coordinates, "requestedPower"),
            nestedDouble(coordinates, "requested_power"),
            nestedDouble(coordinates, "shot", "requestedPower"),
            nestedDouble(coordinates, "shot", "requested_power"),
            nestedDouble(coordinates, "shotPower"),
            nestedDouble(coordinates, "shot_power"),
            decision.get("power")?.asDoubleSafe(),
            decision.get("shotPower")?.asDoubleSafe(),
            decision.get("shot_power")?.asDoubleSafe(),
            nestedDouble(coordinates, "power"),
            nestedDouble(coordinates, "shot", "power"),
        )
        val executedPower = firstPowerValue(
            nestedDouble(coordinates, "executedPower"),
            nestedDouble(coordinates, "executed_power"),
            nestedDouble(coordinates, "actualPower"),
            nestedDouble(coordinates, "actual_power"),
            nestedDouble(coordinates, "shot", "executedPower"),
            nestedDouble(coordinates, "shot", "executed_power"),
            nestedDouble(coordinates, "shot", "actualPower"),
            nestedDouble(coordinates, "shot", "actual_power"),
            nestedDouble(coordinates, "power"),
            nestedDouble(coordinates, "shot", "power"),
        )
        val shotAttempt = isShotAttemptStatus(actionResult.status)
        if (!shotAttempt) return null
        val shotId = nestedString(coordinates, "shotId")
            ?: nestedString(coordinates, "shot_id")
            ?: nestedString(coordinates, "shot", "shotId")
            ?: nestedString(coordinates, "shot", "shot_id")
            ?: "${sessionId}:shot_${step}"
        val aimSummary = aimControlDataChain?.get("summary") as? Map<*, *>
        val closedLoop = aimControlDataChain?.get("closed_loop") as? Map<*, *>
        val finalAngleErrorDeg = firstPowerValue(
            anyToDouble(aimSummary?.get("final_angle_error_deg")),
            anyToDouble(closedLoop?.get("final_angle_error_deg")),
            nestedDouble(coordinates, "finalAngleErrorDeg"),
            nestedDouble(coordinates, "final_angle_error_deg"),
            nestedDouble(coordinates, "cueAngleErrorDeg"),
            nestedDouble(coordinates, "lastCueAngleErrorDeg"),
            nestedDouble(coordinates, "bestCueAngleErrorDeg"),
            nestedDouble(coordinates, "confirmation", "targetPredictionAngleErrorDeg"),
        )?.let { abs(it) }
        val alignmentConfirmed = nestedBoolean(coordinates, "confirmation", "aligned")
            ?: nestedBoolean(coordinates, "confirmation", "targetPotPathConfirmed")
            ?: anyToBoolean(closedLoop?.get("confirmed"))
            ?: anyToBoolean(closedLoop?.get("target_pot_path_confirmed"))
            ?: if (
                cueLineHitsTargetBall == true &&
                targetBallExtensionLineVisible == true &&
                targetLineEntersPocket == true
            ) {
                true
            } else {
                null
            }
        val cueBallPotted = readBooleanField(decision, "cueBallPotted", "cue_ball_potted", "whiteBallPotted", "white_ball_potted")
        val cueBallHitCushion = readBooleanField(decision, "cueBallHitCushion", "cue_ball_hit_cushion", "whiteBallHitCushion", "white_ball_hit_cushion")
        val cueBallFollowedTarget = readBooleanField(decision, "cueBallFollowedTarget", "cue_ball_followed_target", "whiteBallFollowedTarget", "white_ball_followed_target")
        return linkedMapOf(
            "schema_version" to "power_result_log_v1",
            "shot_id" to shotId,
            "shot_fired" to true,
            "result_source" to "shot_execution",
            "result_update_count" to 0,
            "source_step" to step,
            "action_name" to actionName,
            "action_status" to actionResult.status,
            "requested_power" to requestedPower?.let { roundMetric(it, 3) },
            "executed_power" to executedPower?.let { roundMetric(it, 3) },
            "alignment_confirmed" to alignmentConfirmed,
            "final_angle_error_deg" to finalAngleErrorDeg?.let { roundMetric(it) },
            "target_potted" to targetPotted,
            "object_balls_potted" to objectBallsPotted,
            "cue_ball_potted" to cueBallPotted,
            "cue_ball_hit_cushion" to cueBallHitCushion,
            "cue_ball_followed_target" to cueBallFollowedTarget,
            "power_trainable" to powerResultTrainable(
                executedPower = executedPower,
                alignmentConfirmed = alignmentConfirmed,
                finalAngleErrorDeg = finalAngleErrorDeg,
                targetPotted = targetPotted,
            ),
            "training_boundary" to "record_only_not_used_by_fast_policy",
            "verification_changed" to actionVerification.changed,
            "verification_change_ratio" to actionVerification.changeRatio?.let { roundMetric(it, 4) },
        )
    }

    private fun enrichPowerResultLogWithOutcome(
        base: Map<String, Any?>?,
        targetPotted: Boolean?,
        objectBallsPotted: Int?,
    ): Map<String, Any?>? {
        if (base == null && targetPotted == null && objectBallsPotted == null) return null
        val merged = linkedMapOf<String, Any?>()
        base?.let { merged.putAll(it) }
        val executedPower = anyToDouble(merged["executed_power"])
        val finalAngleErrorDeg = anyToDouble(merged["final_angle_error_deg"])
        val alignmentConfirmed = anyToBoolean(merged["alignment_confirmed"])
        val previousUpdateCount = anyToDouble(merged["result_update_count"])?.roundToInt() ?: 0
        merged["shot_fired"] = true
        merged["result_source"] = "post_shot_result_update"
        merged["result_update_count"] = previousUpdateCount + 1
        merged["target_potted"] = targetPotted
        merged["object_balls_potted"] = objectBallsPotted
        if (!merged.containsKey("cue_ball_potted")) merged["cue_ball_potted"] = null
        if (!merged.containsKey("cue_ball_hit_cushion")) merged["cue_ball_hit_cushion"] = null
        if (!merged.containsKey("cue_ball_followed_target")) merged["cue_ball_followed_target"] = null
        merged["power_trainable"] = powerResultTrainable(
            executedPower = executedPower,
            alignmentConfirmed = alignmentConfirmed,
            finalAngleErrorDeg = finalAngleErrorDeg,
            targetPotted = targetPotted,
        )
        return merged
    }

    private fun powerResultTrainable(
        executedPower: Double?,
        alignmentConfirmed: Boolean?,
        finalAngleErrorDeg: Double?,
        targetPotted: Boolean?,
    ): Boolean = executedPower != null &&
        targetPotted != null &&
        alignmentConfirmed == true &&
        (finalAngleErrorDeg == null || finalAngleErrorDeg <= 3.0)

    private fun firstPowerValue(vararg values: Double?): Double? =
        values.firstOrNull { it != null && !it.isNaN() && !it.isInfinite() }

    private fun inferTrainingSampleType(
        actionName: String,
        screenState: String,
        outcome: String?,
        actionStatus: String,
    ): String? {
        val normalizedAction = actionName.trim().lowercase(Locale.ROOT)
        val normalizedState = screenState.trim().lowercase(Locale.ROOT)
        val normalizedStatus = actionStatus.trim().lowercase(Locale.ROOT)
        if (isShotAttemptStatus(normalizedStatus)) return "shot_attempt"
        if (!outcome.isNullOrBlank() ||
            normalizedState.contains("miss") ||
            normalizedState.contains("retry") ||
            normalizedState.contains("success") ||
            normalizedState.contains("game_over") ||
            normalizedState.contains("settlement") ||
            normalizedState.contains("result") ||
            normalizedState.contains("failure") ||
            normalizedState.contains("failed") ||
            normalizedState.contains("defeat") ||
            normalizedState.contains("victory") ||
            normalizedState.contains("post_shot") ||
            normalizedStatus.contains("review_required")
        ) return "post_shot_review"
        if (normalizedAction.contains("aim") || normalizedStatus.contains("geometry_aim") || normalizedStatus.contains("aim_drag")) return "aim_alignment"
        return null
    }

    private fun isFullGameSettlementScreen(screenState: String, outcome: String?): Boolean {
        val normalizedState = screenState.trim().lowercase(Locale.ROOT)
            .replace("-", "_")
            .replace(" ", "_")
        val normalizedOutcome = outcome?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (normalizedState.contains("app_search") || normalizedState.contains("search_result")) return false
        val settlementState = normalizedState.contains("game_over") ||
            normalizedState.contains("settlement") ||
            normalizedState.contains("result") ||
            normalizedState.contains("miss_retry") ||
            normalizedState == "miss" ||
            normalizedState == "retry" ||
            normalizedState.contains("failed") ||
            normalizedState.contains("failure") ||
            normalizedState.contains("fail") ||
            normalizedState.contains("defeat") ||
            normalizedState.contains("lose") ||
            normalizedState.contains("lost") ||
            normalizedState.contains("victory") ||
            normalizedState.contains("win") ||
            normalizedState.contains("success")
        if (settlementState) return true
        return normalizedState.contains("post_shot") &&
            normalizedOutcome in setOf("miss", "failed", "failure", "fail", "lose", "lost", "defeat", "success", "win", "won", "victory")
    }

    private fun challengeNonTrainingTapBlockReason(
        screenState: String,
        action: String,
        decision: JsonObject,
        tableObjectBallCount: Int?,
        tableTotalBallCount: Int?,
        cueBallVisible: Boolean?,
        isMissRetry: Boolean,
        isChallengeSuccess: Boolean,
    ): String? {
        if (!action.equals("tap", ignoreCase = true)) return null
        if (isMissRetry || isChallengeSuccess) return null
        if (readBooleanField(decision, "challengeResetBallPosition", "challenge_reset_ball_position") == true) return null
        val tapTarget = decision.get("tapTarget")?.asStringSafe()
            ?: decision.get("tap_target")?.asStringSafe()
            ?: decision.get("target")?.asStringSafe()
        if (tapTarget != null && tapTarget.contains("retry", ignoreCase = true)) return null
        val normalizedState = screenState.trim().uppercase(Locale.ROOT)
            .replace("-", "_")
            .replace(" ", "_")
        val looksLikeTrainingTable = cueBallVisible == true &&
            tableObjectBallCount != null &&
            tableObjectBallCount in 0..LOCAL_GEOMETRY_MAX_TARGET_BALLS &&
            tableTotalBallCount != null &&
            tableTotalBallCount == tableObjectBallCount + CUE_BALL_VISIBLE_COUNT
        if (looksLikeTrainingTable && (
                normalizedState.contains("MY_TURN") ||
                    normalizedState.contains("READY") ||
                    normalizedState.contains("LOCAL_GEOMETRY") ||
                    normalizedState.contains("CHALLENGE")
                )
        ) return null
        val blockedState = normalizedState.contains("GAME_ENTRY") ||
            normalizedState.contains("GAME_LIST") ||
            normalizedState.contains("MINI_GAME_LIST") ||
            normalizedState.contains("HOME_GAME_LIST") ||
            normalizedState.contains("SEARCH") ||
            normalizedState.contains("SOCIAL") ||
            normalizedState.contains("MENU") ||
            normalizedState.contains("RANKED") ||
            normalizedState.contains("MATCHING") ||
            normalizedState.contains("CONFIRM_POPUP") ||
            normalizedState.contains("START_POPUP") ||
            normalizedState.contains("GAME_OVER") ||
            normalizedState.contains("SETTLEMENT") ||
            normalizedState.contains("RESULT")
        return if (blockedState) {
            "challenge_mode refuses tap outside the prepared training table: screenState=$screenState objectBalls=$tableObjectBallCount totalBalls=$tableTotalBallCount cue=$cueBallVisible tapTarget=$tapTarget"
        } else {
            null
        }
    }

    private fun isChallengeOutOfGameRecoveryState(screenState: String): Boolean {
        val normalized = screenState.trim().uppercase(Locale.ROOT)
        if (normalized.isBlank()) return false
        return normalized.contains("OUT_OF_GAME") ||
            normalized.contains("NOT_IN_GAME") ||
            normalized.contains("NOT_GAME") ||
            normalized.contains("NON_GAME") ||
            normalized.contains("OTHER_APP") ||
            normalized.contains("SYSTEM_GALLERY") ||
            normalized.contains("GALLERY") ||
            normalized.contains("SCREEN_RECORDING") ||
            normalized.contains("RECORDINGS") ||
            normalized.contains("RECORDING_LIST")
    }

    private fun applyRankedUnclearTargetPowerCap(
        decision: JsonObject,
        gameMode: String,
        screenState: String,
        action: String,
        targetBall: String?,
        targetPocket: String?,
        hasPreviousShotAttempt: Boolean,
        step: Int,
    ) {
        if (!gameMode.equals("8_ball_ranked", ignoreCase = true)) return
        if (!action.equals("powerShot", ignoreCase = true) && !action.equals("power_shot", ignoreCase = true)) return
        if (!hasPreviousShotAttempt && isBreakOrPowerOnlyState(screenState)) return
        if (!hasPreviousShotAttempt && isUnclearTargetName(targetBall) && isUnclearTargetName(targetPocket)) return
        val capReason = rankedPowerShotSafetyCapReason(decision, targetBall, targetPocket) ?: return
        val currentPower = decision.get("power")?.asDoubleSafe()
            ?: decision.get("shotPower")?.asDoubleSafe()
            ?: decision.get("shot_power")?.asDoubleSafe()
            ?: 1.0
        if (currentPower != RANKED_UNCLEAR_TARGET_POWER) {
            decision.addProperty("power", RANKED_UNCLEAR_TARGET_POWER)
        }
        decision.addProperty("rankedUnclearTargetShot", true)
        decision.addProperty("rankedUnclearTargetReason", capReason)
    }

    private fun rankedPowerShotSafetyCapReason(
        decision: JsonObject,
        targetBall: String?,
        targetPocket: String?,
    ): String? {
        invalidPocketNameReason(targetPocket.orEmpty())?.let { return it }
        val legalGroup = decision.get("legalGroup")?.asStringSafe()
            ?: decision.get("legal_group")?.asStringSafe()
            ?: "unknown"
        val normalizedLegalGroup = legalGroup.trim().lowercase(Locale.ROOT)
            .replace("_", " ")
            .replace("-", " ")
        if (isBlackEightTarget(targetBall.orEmpty()) && normalizedLegalGroup != "black only") {
            return "black_8_target_forbidden_before_endgame targetBall=$targetBall legalGroup=$legalGroup"
        }
        val targetLegal = readBooleanField(decision, "targetLegal", "target_legal", "legalTarget", "legal_target")
        if (targetLegal != true) {
            return "target_legality_not_confirmed legalGroup=$legalGroup targetLegal=$targetLegal targetBall=$targetBall"
        }
        if (isUnclearTargetName(targetBall) || isUnclearTargetName(targetPocket)) {
            return "unclear_target_after_opening"
        }
        return null
    }

    private fun isBreakOrPowerOnlyState(screenState: String): Boolean {
        val normalized = screenState.trim().lowercase(Locale.ROOT)
            .replace("-", "_")
            .replace(" ", "_")
        return normalized.contains("break") ||
            normalized.contains("opening") ||
            normalized.contains("tutorial") ||
            normalized.contains("power_only") ||
            normalized.contains("lag") ||
            normalized.contains("kick_off") ||
            normalized.contains("serve")
    }

    private fun applyRankedTargetLegalityInference(
        decision: JsonObject,
        gameMode: String,
        targetBall: String?,
    ) {
        if (!gameMode.equals("8_ball_ranked", ignoreCase = true)) return
        val inferred = inferRankedTargetLegal(decision, targetBall) ?: return
        val existing = readBooleanField(decision, "targetLegal", "target_legal", "legalTarget", "legal_target")
        if (existing == inferred) return
        decision.addProperty("targetLegal", inferred)
        decision.addProperty("targetLegalityInferred", true)
        decision.addProperty("targetLegalityInferredReason", "target_name_matches_legal_group")
    }

    private fun applyRankedAlignedTargetPowerFloor(
        decision: JsonObject,
        gameMode: String,
        action: String,
        targetBall: String?,
        targetPocket: String?,
        cueLineHitsTargetBall: Boolean?,
        hasPreviousShotAttempt: Boolean,
    ) {
        if (!gameMode.equals("8_ball_ranked", ignoreCase = true)) return
        if (!hasPreviousShotAttempt) return
        if (!action.equals("powerShot", ignoreCase = true) && !action.equals("power_shot", ignoreCase = true)) return
        if (decision.get("safetyPowerCap")?.asBooleanSafe() == true) return
        if (cueLineHitsTargetBall != true) return
        if (inferRankedTargetLegal(decision, targetBall) != true) return
        if (isUnclearTargetName(targetPocket)) return
        if (invalidPocketNameReason(targetPocket.orEmpty()) != null) return
        val currentPower = decision.get("power")?.asDoubleSafe()
            ?: decision.get("shotPower")?.asDoubleSafe()
            ?: decision.get("shot_power")?.asDoubleSafe()
            ?: 1.0
        if (currentPower >= RANKED_ALIGNED_TARGET_POWER_FLOOR) return
        decision.addProperty("power", RANKED_ALIGNED_TARGET_POWER_FLOOR)
        decision.addProperty("rankedAlignedPowerFloor", true)
        decision.addProperty("rankedAlignedPowerFloorReason", "legal_target_current_line_hits_ball")
    }

    private fun applyFastShotPolicyGate(
        decision: JsonObject,
        policy: JsonObject?,
        gameMode: String,
        screenState: String,
        action: String,
        targetBall: String?,
        targetPocket: String?,
        cueLineHitsTargetBall: Boolean?,
        targetBallExtensionLineVisible: Boolean?,
        targetLineEntersPocket: Boolean?,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
        shotCandidates: List<ShotCandidate>,
        hasPreviousShotAttempt: Boolean,
        llmSelectShotCandidate: Boolean,
    ): String {
        if (!isSharedPottingGameMode(gameMode)) return action
        if (!isFastPolicyShotAction(action)) return action
        if (readBooleanField(decision, "trainingKeepCurrentDirectionFullPower", "training_keep_current_direction_full_power") == true) {
            decision.addProperty("action", "powerShot")
            decision.addProperty("power", RANKED_UNCLEAR_TARGET_POWER)
            decision.addProperty("fastPolicyActionOverride", "training_keep_current_direction_full_power")
            return "powerShot"
        }
        if (isTrainingArenaGameMode(gameMode) && isLocalAimAction(action)) {
            decision.addProperty("fastPolicyApplied", true)
            decision.addProperty("fastPolicyActionOverride", "training_arena_prediction_confirmation_first")
            decision.addProperty("fastPolicyReason", "locked-target candidate must be tested against the in-game prediction line before policy veto")
            return action
        }

        var effectiveAction = action
        var shotCategory = fastPolicyShotCategory(decision, screenState, effectiveAction, targetBall)
        val alreadyAligned = cueLineHitsTargetBall == true &&
            targetBallExtensionLineVisible == true &&
            targetLineEntersPocket == true
        if (!llmSelectShotCandidate && isLocalAimAction(effectiveAction) && alreadyAligned) {
            effectiveAction = "powerShot"
            decision.addProperty("action", effectiveAction)
            decision.addProperty("power", policy?.let { recommendedPower(it, "targeted_shot") } ?: FAST_POLICY_ALIGNED_DIRECT_POWER)
            decision.addProperty("fastPolicyApplied", true)
            decision.addProperty("fastPolicyActionOverride", "preserve_aligned_direct_shot")
            decision.addProperty("fastPolicyReason", "current_line_already_pottable_do_not_turn")
        }

        val selectedCandidate = chooseBestShotCandidate(policy, shotCandidates)
        val candidateDirectionPrediction = selectedCandidate?.let { candidate ->
            policy?.let { predictDirectionGate(it, candidatePolicyFeatures(candidate)) }
        }
        if (candidateDirectionPrediction != null) {
            decision.addProperty("candidateDirectionGateLabel", candidateDirectionPrediction.label)
            decision.addProperty("candidateDirectionGateConfidence", candidateDirectionPrediction.confidence)
        }
        if (!llmSelectShotCandidate && selectedCandidate != null && shouldUseCandidateShot(decision, effectiveAction, selectedCandidate, cueLineHitsTargetBall, candidateDirectionPrediction, policy)) {
            applyShotCandidateToDecision(decision, selectedCandidate, screenW, screenH, policy)
            effectiveAction = if (selectedCandidate.currentLinePottable) "powerShot" else "localAimScan"
            decision.addProperty("action", effectiveAction)
            decision.addProperty("fastPolicyApplied", true)
            decision.addProperty("fastPolicyActionOverride", "candidate_ranker_selected_shot")
            decision.addProperty("fastPolicyReason", "candidate_ranker_selected ${selectedCandidate.id} score=${roundMetric(candidateRankScore(policy, selectedCandidate), 3)}")
            shotCategory = "targeted_shot"
        }

        if (policy != null) {
            applyFastPolicyRecommendedPower(decision, policy, screenState, effectiveAction, shotCategory, hasPreviousShotAttempt)
        }

        if (isLocalAimAction(effectiveAction) && !runtimeGeometryExecutionEnabled(policy)) {
            effectiveAction = "powerShot"
            decision.addProperty("action", effectiveAction)
            decision.addProperty("power", RANKED_UNCLEAR_TARGET_POWER)
            decision.addProperty("rankedUnclearTargetShot", true)
            decision.addProperty("rankedUnclearTargetReason", "runtime_geometry_gate_disabled_keep_current_full_power")
            decision.addProperty("localGeometryExecutionBlocked", true)
            decision.addProperty("localGeometryObserveOnly", true)
            decision.addProperty("fastPolicyApplied", true)
            decision.addProperty("fastPolicyActionOverride", "runtime_geometry_gate_disabled_local_aim_to_full_power_shot")
        }

        val features = fastPolicyFeatures(
            decision = decision,
            screenState = screenState,
            action = effectiveAction,
            targetBall = targetBall,
            targetPocket = targetPocket,
            cueLineHitsTargetBall = cueLineHitsTargetBall,
            targetBallExtensionLineVisible = targetBallExtensionLineVisible,
            targetLineEntersPocket = targetLineEntersPocket,
            shotCategory = shotCategory,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            screenW = screenW,
            screenH = screenH,
        )
        val directionPrediction = policy?.let { predictDirectionGate(it, features) }
        if (directionPrediction != null) {
            decision.addProperty("directionGateLabel", directionPrediction.label)
            decision.addProperty("directionGateConfidence", directionPrediction.confidence)
        }
        val prediction = policy?.let { predictFastPolicy(it, features) }
        if (prediction != null) {
            decision.addProperty("fastPolicyLabel", prediction.label)
            decision.addProperty("fastPolicyConfidence", prediction.confidence)
            decision.addProperty("fastPolicyShotCategory", shotCategory)
            decision.add("fastPolicyFeatures", GSON.toJsonTree(prediction.features))
        }

        if (!llmSelectShotCandidate && prediction?.label == "bad" && prediction.confidence >= FAST_POLICY_BAD_OVERRIDE_CONFIDENCE && isLocalAimAction(effectiveAction)) {
            effectiveAction = "powerShot"
            decision.addProperty("action", effectiveAction)
            decision.addProperty("power", RANKED_UNCLEAR_TARGET_POWER)
            decision.addProperty("rankedUnclearTargetShot", true)
            decision.addProperty("rankedUnclearTargetReason", "fast_policy_bad_local_aim confidence=${prediction.confidence}")
            decision.addProperty("fastPolicyApplied", true)
            decision.addProperty("fastPolicyActionOverride", "bad_local_aim_to_full_power_shot")
        }
        return effectiveAction
    }

    private fun attachShotCandidates(decision: JsonObject, candidates: List<ShotCandidate>, policy: JsonObject?) {
        if (candidates.isEmpty()) return
        decision.add("shotCandidatesLocal", GSON.toJsonTree(candidates.map { candidate -> candidate.toRankedMap(policy) }))
        decision.addProperty("shotCandidateCount", candidates.size)
        candidates.firstOrNull { it.rejectReason == null }?.let { best ->
            decision.add("bestShotCandidate", GSON.toJsonTree(best.toRankedMap(policy)))
        }
    }

    private fun ShotCandidate.toRankedMap(policy: JsonObject?): Map<String, Any?> = toMap().toMutableMap().apply {
        val policyPrediction = candidatePolicyPrediction(policy, this@toRankedMap)
        put("policyLabel", policyPrediction?.label)
        put("policyConfidence", policyPrediction?.confidence)
        put("policyScore", policyPrediction?.let { candidatePolicyScore(it) })
        put("rankScore", roundMetric(candidateRankScore(policy, this@toRankedMap), 3))
    }

    private fun detectLocalGeometryShotDecision(
        bitmap: Bitmap,
        screenW: Int,
        screenH: Int,
        step: Int,
        gameMode: String,
        challengeMode: Boolean,
        policy: JsonObject?,
        source: String,
        timeoutMs: Long?,
        rejectedCandidateIds: Set<String> = emptySet(),
        trainingArenaMode: Boolean = false,
        singleBallTrainingMode: Boolean = false,
        trainingLockedTargetBallCenter: ScreenPoint? = null,
        trainingPendingTargetBallCenter: ScreenPoint? = null,
        trainingFallbackDirectionRestored: Boolean = false,
        trainingReplanDirectionRestored: Boolean = false,
        trainingCueBallTracker: TrainingCueBallStateMath.Tracker? = null,
        trainingFrameContext: TrainingArenaFrameContext? = null,
    ): JsonObject? {
        if (!isSharedPottingGameMode(gameMode)) return null
        val table = detectLocalTableBounds(bitmap, screenW, screenH) ?: return null
        if (trainingArenaMode) {
            val transientOverlayRatio = trainingArenaTransientOverlayRatio(bitmap, table)
            if (transientOverlayRatio >= TRAINING_ARENA_TRANSIENT_OVERLAY_RATIO) {
                return trainingArenaTransientWaitDecision(
                    reason = "central foul/result banner is still visible; wait for a clean table frame",
                    trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                    screenW = screenW,
                    screenH = screenH,
                    transientOverlayRatio = transientOverlayRatio,
                ).apply {
                    addProperty("trainingTransientOverlayPresent", true)
                    attachTrainingArenaFrameContext(this, trainingFrameContext)
                }
            }
        }
        val legacyBlobs = detectLocalBallBlobs(bitmap, table, screenW, screenH)
        val trainingGreenTargetRecovery = if (trainingArenaMode) {
            detectTrainingGreenTargetRecovery(
                bitmap = bitmap,
                table = table,
                screenW = screenW,
                screenH = screenH,
                existingBlobs = legacyBlobs,
            )
        } else {
            null
        }
        val blobs = if (trainingGreenTargetRecovery == null) {
            legacyBlobs
        } else {
            legacyBlobs + trainingGreenTargetRecovery.recoveredBlobs
        }
        val trainingCueDetection = if (trainingArenaMode) {
            detectTrainingCueBall(
                bitmap = bitmap,
                table = table,
                legacyBlobs = blobs,
                screenW = screenW,
                screenH = screenH,
                step = step,
                tracker = trainingCueBallTracker ?: return null,
                frameContext = trainingFrameContext,
            )
        } else {
            null
        }
        val cueBall = if (trainingArenaMode) {
            trainingCueDetection?.executableCueBall ?: return trainingArenaTransientWaitDecision(
                reason = when (trainingCueDetection?.frameReview?.detectionStatus) {
                    "cue_ball_pending_confirmation" -> "new cue ball detected once; wait for the next clean frame before planning"
                    "stable_cue_ball_reacquire_wait" -> "stable cue ball was missed on this frame; wait only for bounded re-identification"
                    "stable_cue_ball_track_lost" -> "stable cue ball track was lost; reset perception before replanning"
                    "cue_ball_tracking_paused_transient" -> "table frame is changing or not actionable; pause cue-ball confirmation"
                    else -> "cue ball was not found by the training perception path; enter bounded recovery"
                },
                trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                screenW = screenW,
                screenH = screenH,
            ).apply {
                addProperty("screenState", "TRAINING_ARENA_CUE_PERCEPTION_WAIT")
                trainingCueDetection?.let { attachTrainingCueBallDiagnostics(this, it) }
                trainingGreenTargetRecovery?.let { attachTrainingGreenTargetRecoveryDiagnostics(this, it, screenW, screenH) }
                attachTrainingArenaFrameContext(this, trainingFrameContext)
            }
        } else {
            selectLocalCueBall(bitmap, blobs, screenW, screenH) ?: return null
        }
        val detectedTargetBalls = localTargetBallBlobs(blobs, cueBall)
            .sortedBy { distance(it.centerScreen, cueBall.centerScreen) }
        val targetBalls = if (trainingArenaMode) {
            detectedTargetBalls
        } else {
            detectedTargetBalls.take(LOCAL_GEOMETRY_MAX_TARGET_BALLS)
        }
        val trainingCueCoreGuideSearchTargets = if (trainingArenaMode) {
            val selectedStableCueCandidateId = trainingCueDetection?.frameReview?.selectedStableCueBallCandidateId
            val cueReviewById = trainingCueDetection?.frameReview?.candidateReviews
                .orEmpty()
                .associateBy { review -> review.observation.id }
            val expectedRadius = trainingCueDetection?.expectedRadiusScreenPx?.coerceAtLeast(1.0) ?: cueBall.radiusScreen.coerceAtLeast(1.0)
            val minimumTargetDistance = max(
                cueBall.radiusScreen * TRAINING_ARENA_MIN_TARGET_DISTANCE_RADIUS_MULTIPLIER,
                min(screenW, screenH) * 0.075,
            )
            trainingCueDetection?.candidateById?.values.orEmpty().mapNotNull { candidate ->
                val observation = cueReviewById[candidate.id]?.observation ?: return@mapNotNull null
                val radiusRatio = candidate.blob.radiusScreen / expectedRadius
                val distanceToCueBall = distance(candidate.blob.centerScreen, cueBall.centerScreen)
                val overlapsDetectedTarget = targetBalls.any { target ->
                    distance(target.centerScreen, candidate.blob.centerScreen) <=
                        max(target.radiusScreen, candidate.blob.radiusScreen) * 1.35
                }
                if (overlapsDetectedTarget || !TrainingArenaTargetStateMath.isGuideSearchCueCoreCandidate(
                        source = candidate.source,
                        selectedAsStableCueBall = candidate.id == selectedStableCueCandidateId,
                        touchesTableEdge = observation.touchesTableEdge,
                        radiusRatio = radiusRatio,
                        effectiveAspectRatio = observation.effectiveAspectRatio,
                        effectiveFillRatio = observation.effectiveFillRatio,
                        distanceToCueBallPx = distanceToCueBall,
                        minimumTargetDistancePx = minimumTargetDistance,
                    )
                ) {
                    null
                } else {
                    candidate.blob.copy(
                        area = observation.effectiveAreaPx,
                        boxWidth = observation.effectiveBoxWidthPx.roundToInt().coerceAtLeast(1),
                        boxHeight = observation.effectiveBoxHeightPx.roundToInt().coerceAtLeast(1),
                        fillRatio = observation.effectiveFillRatio,
                        kind = "target",
                        source = "training_cue_core_guide_search:${candidate.source}",
                    )
                }
            }
        } else {
            emptyList()
        }
        val rawGuideSearchTargetBalls = if (trainingArenaMode) {
            targetBalls + trainingCueCoreGuideSearchTargets
        } else {
            targetBalls
        }
        if (rawGuideSearchTargetBalls.isEmpty()) {
            if (trainingArenaMode) {
                return trainingArenaTransientWaitDecision(
                    reason = "no stable object ball was detected; wait instead of firing a timeout shot",
                    trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                    screenW = screenW,
                    screenH = screenH,
                ).apply {
                    addProperty("trainingTargetPerceptionFailure", true)
                    trainingCueDetection?.let { attachTrainingCueBallDiagnostics(this, it) }
                    trainingGreenTargetRecovery?.let { attachTrainingGreenTargetRecoveryDiagnostics(this, it, screenW, screenH) }
                    attachTrainingArenaFrameContext(this, trainingFrameContext)
                }
            }
            return null
        }
        val trainingTargetCandidates = if (trainingArenaMode) {
            targetBalls.filter { target ->
                target.kind == "target" && isLikelyCountableTargetBallBlob(target, cueBall)
            }
        } else {
            emptyList()
        }
        val trainingHudTargetCount = if (trainingArenaMode) detectHudTargetBallCount(bitmap) else null
        val rawTrainingTargetGuideMatch = if (trainingArenaMode) {
            detectTrainingArenaCurrentTargetGuideMatch(bitmap, cueBall, rawGuideSearchTargetBalls, screenW, screenH)
        } else {
            null
        }
        val guideOnlyRawTarget = rawTrainingTargetGuideMatch?.targetBall?.takeIf { rawTarget ->
            rawTarget.kind == "target" && trainingTargetCandidates.none { candidate -> candidate === rawTarget }
        }
        val trainingReviewedTargetCandidates = if (guideOnlyRawTarget != null) {
            trainingTargetCandidates + guideOnlyRawTarget
        } else {
            trainingTargetCandidates
        }
        val trainingTargetObservations = trainingReviewedTargetCandidates.mapIndexed { index, target ->
            TrainingArenaTargetStateMath.TargetObservation(
                id = "training_target_$index",
                center = TrainingArenaTargetStateMath.Point(
                    x = target.centerScreen.x.toDouble(),
                    y = target.centerScreen.y.toDouble(),
                ),
                radiusPx = target.radiusScreen,
                boxWidthPx = target.boxWidth.toDouble(),
                boxHeightPx = target.boxHeight.toDouble(),
                fillRatio = target.fillRatio,
                countable = trainingTargetCandidates.any { candidate -> candidate === target },
                source = target.source,
            )
        }
        val rawGuideTargetCandidateIndex = rawTrainingTargetGuideMatch?.targetBall?.let { rawTarget ->
            trainingReviewedTargetCandidates.indexOfFirst { candidate -> candidate === rawTarget }
        } ?: -1
        val rawGuideTargetCandidateId = rawGuideTargetCandidateIndex
            .takeIf { it >= 0 }
            ?.let { "training_target_$it" }
        val guideAssociatedTargetIds = rawGuideTargetCandidateId?.let(::setOf).orEmpty()
        val trainingTargetLockTolerance = max(cueBall.radiusScreen * 3.0, min(screenW, screenH) * 0.035)
        val rawGuideTargetTemporallyTrusted = trainingArenaMode &&
            TrainingArenaTargetStateMath.isTemporallyTrustedGuideTarget(
                currentGuideCenter = rawTrainingTargetGuideMatch?.targetBall?.centerScreen?.let {
                    TrainingArenaTargetStateMath.Point(it.x.toDouble(), it.y.toDouble())
                },
                lockedCenter = trainingLockedTargetBallCenter?.let {
                    TrainingArenaTargetStateMath.Point(it.x.toDouble(), it.y.toDouble())
                },
                pendingCenter = trainingPendingTargetBallCenter?.let {
                    TrainingArenaTargetStateMath.Point(it.x.toDouble(), it.y.toDouble())
                },
                matchTolerancePx = trainingTargetLockTolerance,
                stableActionableFrame = trainingFrameContext?.stableActionableFrame == true,
            )
        val temporallyTrustedGuideClusterTargetIds = if (rawGuideTargetTemporallyTrusted) {
            rawGuideTargetCandidateId?.let(::setOf).orEmpty()
        } else {
            emptySet()
        }
        val trainingTargetSetReview = if (trainingArenaMode) {
            TrainingArenaTargetStateMath.reviewStableTargets(
                rawVisualTargetCount = targetBalls.size,
                hudTargetCount = trainingHudTargetCount,
                targets = trainingTargetObservations,
                guideAssociatedTargetIds = guideAssociatedTargetIds,
                temporallyTrustedGuideClusterTargetIds = temporallyTrustedGuideClusterTargetIds,
            )
        } else {
            null
        }
        val stableTrainingTargetIds = trainingTargetSetReview?.stableTargetIds?.toSet().orEmpty()
        val stableTrainingTargetBalls = trainingReviewedTargetCandidates.filterIndexed { index, _ ->
            "training_target_$index" in stableTrainingTargetIds
        }
        val stableTrainingTargetObservations = trainingTargetObservations.filter { it.id in stableTrainingTargetIds }
        val trainingTargetGuideMatch = if (trainingArenaMode && stableTrainingTargetBalls.isNotEmpty()) {
            detectTrainingArenaCurrentTargetGuideMatch(bitmap, cueBall, stableTrainingTargetBalls, screenW, screenH)
        } else {
            null
        }
        val rawGuideTargetInStableSet = rawTrainingTargetGuideMatch?.targetBall?.let { rawTarget ->
            stableTrainingTargetBalls.any { stableTarget -> stableTarget === rawTarget }
        } ?: true
        val rawGuideTargetRejectedAsArtifact = trainingArenaMode && rawTrainingTargetGuideMatch != null && !rawGuideTargetInStableSet
        val rawGuideTargetRejectedReason = when {
            !rawGuideTargetRejectedAsArtifact -> null
            rawGuideTargetCandidateIndex < 0 -> "non_target_or_uncountable_blob"
            else -> trainingTargetSetReview?.rejectedTargets
                ?.firstOrNull { it.id == "training_target_$rawGuideTargetCandidateIndex" }
                ?.reason
                ?: "not_in_stable_training_target_set"
        }
        fun attachTrainingTargetSetDiagnostics(
            decision: JsonObject,
            targetLockInStableSet: Boolean?,
        ): JsonObject = decision.apply {
            if (!trainingArenaMode) return@apply
            trainingCueDetection?.let { attachTrainingCueBallDiagnostics(this, it) }
            trainingGreenTargetRecovery?.let { attachTrainingGreenTargetRecoveryDiagnostics(this, it, screenW, screenH) }
            attachTrainingArenaFrameContext(this, trainingFrameContext)
            addProperty("legacyRawTargetBlobCount", legacyBlobs.count { it.kind == "target" })
            addProperty("rawTargetBlobCount", blobs.count { it.kind == "target" })
            addProperty("visualObjectBallCount", targetBalls.size)
            add(
                "trainingLocalTableImageBounds",
                GSON.toJsonTree(
                    mapOf(
                        "left" to table.imageBounds.left,
                        "top" to table.imageBounds.top,
                        "right" to table.imageBounds.right,
                        "bottom" to table.imageBounds.bottom,
                    ),
                ),
            )
            add(
                "trainingLocalTableScreenBounds",
                GSON.toJsonTree(
                    mapOf(
                        "left" to table.screenBounds.left,
                        "top" to table.screenBounds.top,
                        "right" to table.screenBounds.right,
                        "bottom" to table.screenBounds.bottom,
                    ),
                ),
            )
            trainingHudTargetCount?.let { addProperty("hudObjectBallCount", it) }
            addProperty("stableTrainingTargetBallCount", stableTrainingTargetBalls.size)
            addProperty("rawTargetSetExecutable", trainingTargetSetReview?.rawTargetSetExecutable == true)
            addProperty("stableTargetCountCloseToHud", trainingTargetSetReview?.stableTargetCountCloseToHud == true)
            trainingTargetSetReview?.robustRadiusPx?.let { addProperty("stableTrainingTargetBallRadius", roundMetric(it)) }
            targetLockInStableSet?.let { addProperty("targetLockInStableSet", it) }
            addProperty("targetRejectedAsPredictionArtifact", rawGuideTargetRejectedAsArtifact)
            add("guideRecoveredTrainingTargetIds", GSON.toJsonTree(trainingTargetSetReview?.guideRecoveredTargetIds.orEmpty()))
            addProperty("trainingGuideTargetTemporalMatch", rawGuideTargetTemporallyTrusted)
            add("temporallyTrustedGuideClusterTargetIds", GSON.toJsonTree(temporallyTrustedGuideClusterTargetIds))
            add(
                "temporallyTrustedGuideClusterRecoveredTrainingTargetIds",
                GSON.toJsonTree(trainingTargetSetReview?.temporallyTrustedGuideClusterRecoveredTargetIds.orEmpty()),
            )
            add("stableTrainingTargetBallCenters", GSON.toJsonTree(stableTrainingTargetBalls.map { ball ->
                ball.centerScreen.toRelativeMap(screenW, screenH)
            }))
            add("trainingRejectedTargetArtifacts", GSON.toJsonTree(trainingTargetSetReview?.rejectedTargets.orEmpty().map { rejection ->
                mapOf(
                    "id" to rejection.id,
                    "reason" to rejection.reason,
                    "radiusRatio" to rejection.radiusRatio?.let { roundMetric(it, 3) },
                    "aspectRatio" to rejection.aspectRatio?.let { roundMetric(it, 3) },
                    "centerPx" to mapOf(
                        "x" to roundMetric(rejection.center.x),
                        "y" to roundMetric(rejection.center.y),
                    ),
                    "fillRatio" to roundMetric(rejection.fillRatio, 3),
                    "source" to rejection.source,
                    "guideAssociated" to rejection.guideAssociated,
                    "temporallyTrustedGuideCluster" to rejection.temporallyTrustedGuideCluster,
                )
            }))
            if (rawGuideTargetRejectedAsArtifact) {
                addProperty("targetLockRejectedAsArtifact", true)
                addProperty("targetRejectedAsPredictionArtifactReason", rawGuideTargetRejectedReason)
                rawTrainingTargetGuideMatch?.targetBall?.let { rejectedTarget ->
                    add("targetRejectedAsPredictionArtifactCenter", GSON.toJsonTree(rejectedTarget.centerScreen.toRelativeMap(screenW, screenH)))
                    addProperty("targetRejectedAsPredictionArtifactRadius", roundMetric(rejectedTarget.radiusScreen))
                    addProperty("targetRejectedAsPredictionArtifactFillRatio", roundMetric(rejectedTarget.fillRatio, 3))
                    addProperty("targetRejectedAsPredictionArtifactSource", rejectedTarget.source)
                }
            }
        }
        val lockedTargetReview = if (trainingArenaMode) {
            TrainingArenaTargetStateMath.reviewLockedTarget(
                lockedCenter = trainingLockedTargetBallCenter?.let {
                    TrainingArenaTargetStateMath.Point(it.x.toDouble(), it.y.toDouble())
                },
                stableTargets = stableTrainingTargetObservations,
                matchTolerancePx = trainingTargetLockTolerance,
            )
        } else {
            null
        }
        val matchedTrainingTargetBall = lockedTargetReview?.matchedTargetId?.let { matchedId ->
            val matchedIndex = trainingTargetObservations.indexOfFirst { it.id == matchedId }
            trainingReviewedTargetCandidates.getOrNull(matchedIndex)
        }
        val pendingGuideDropoutTargetId = if (trainingArenaMode && trainingLockedTargetBallCenter == null) {
            TrainingArenaTargetStateMath.pendingTargetMatchDuringGuideDropout(
                pendingCenter = trainingPendingTargetBallCenter?.let {
                    TrainingArenaTargetStateMath.Point(it.x.toDouble(), it.y.toDouble())
                },
                stableTargets = stableTrainingTargetObservations,
                matchTolerancePx = trainingTargetLockTolerance,
                currentStableGuideTargetPresent = trainingTargetGuideMatch != null,
                stableActionableFrame = trainingFrameContext?.stableActionableFrame == true,
            )
        } else {
            null
        }
        val pendingGuideDropoutTargetBall = pendingGuideDropoutTargetId?.let { matchedId ->
            val matchedIndex = trainingTargetObservations.indexOfFirst { it.id == matchedId }
            trainingReviewedTargetCandidates.getOrNull(matchedIndex)
        }
        val guideMatchesLockedTarget = matchedTrainingTargetBall != null && trainingTargetGuideMatch != null &&
            distance(matchedTrainingTargetBall.centerScreen, trainingTargetGuideMatch.targetBall.centerScreen) <= trainingTargetLockTolerance
        val persistedTargetTrustedAfterReplanRestore = trainingReplanDirectionRestored &&
            matchedTrainingTargetBall != null && rejectedCandidateIds.isNotEmpty()
        val trainingTargetBall = when {
            !trainingArenaMode -> null
            trainingLockedTargetBallCenter == null -> trainingTargetGuideMatch?.targetBall ?: pendingGuideDropoutTargetBall
            guideMatchesLockedTarget -> matchedTrainingTargetBall
            persistedTargetTrustedAfterReplanRestore -> matchedTrainingTargetBall
            else -> null
        }
        val selectedTrainingTargetGuideMatch = trainingTargetGuideMatch?.takeIf { guideMatch ->
            trainingTargetBall != null &&
                distance(trainingTargetBall.centerScreen, guideMatch.targetBall.centerScreen) <= trainingTargetLockTolerance
        }
        val trainingTargetLockSource = when {
            !trainingArenaMode -> null
            trainingLockedTargetBallCenter == null && trainingTargetGuideMatch != null -> "initial_prediction_line"
            trainingLockedTargetBallCenter == null && pendingGuideDropoutTargetBall != null -> "pending_target_stable_guide_dropout"
            guideMatchesLockedTarget -> "persisted_target_lock_stable_guide"
            persistedTargetTrustedAfterReplanRestore -> "persisted_target_lock_after_replan_restore"
            lockedTargetReview?.staleLockReset == true -> lockedTargetReview.status
            trainingLockedTargetBallCenter != null -> "locked_target_guide_missing_or_mismatch"
            else -> "stable_current_prediction_target_not_found"
        }
        val trainingGeometryTargetBootstrap = trainingArenaMode && TrainingArenaTargetStateMath.shouldBootstrapGeometryTarget(
            currentTargetPresent = trainingTargetBall != null,
            lockedTargetPresent = trainingLockedTargetBallCenter != null,
            pendingTargetPresent = trainingPendingTargetBallCenter != null,
            rawTargetSetExecutable = trainingTargetSetReview?.rawTargetSetExecutable == true,
            stableTargetCountCloseToHud = trainingTargetSetReview?.stableTargetCountCloseToHud == true,
            stableTargetCount = stableTrainingTargetBalls.size,
        )
        fun trainingGeometryBootstrapWait(reason: String): JsonObject = attachTrainingTargetSetDiagnostics(
            trainingArenaTransientWaitDecision(
                reason = reason,
                trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                screenW = screenW,
                screenH = screenH,
                targetLockSource = "geometry_candidate_bootstrap",
                targetGuideMatch = null,
            ).apply {
                addProperty("screenState", "TRAINING_ARENA_GEOMETRY_TARGET_BOOTSTRAP_WAIT")
                addProperty("trainingTargetPerceptionFailure", true)
                addProperty("trainingGeometryTargetBootstrap", true)
                addProperty("trainingTargetConfirmedThisFrame", false)
            },
            targetLockInStableSet = false,
        )
        if (trainingArenaMode && trainingTargetBall == null && !trainingGeometryTargetBootstrap) {
            val staleLockReset = lockedTargetReview?.staleLockReset == true
            return attachTrainingTargetSetDiagnostics(trainingArenaTransientWaitDecision(
                reason = if (staleLockReset) {
                    "locked training target is absent from the stable target set; clear it now and replan on the next frame"
                } else if (rawGuideTargetRejectedAsArtifact) {
                    "raw cue-guide match was rejected as a prediction artifact; wait for a stable real target"
                } else {
                    "current cue prediction line did not stably hit the locked target; wait instead of changing direction or shooting"
                },
                trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                screenW = screenW,
                screenH = screenH,
                targetLockSource = trainingTargetLockSource,
                targetGuideMatch = trainingTargetGuideMatch,
            ).apply {
                if (staleLockReset) {
                    addProperty("screenState", "TRAINING_ARENA_STALE_TARGET_LOCK_RESET")
                    addProperty("trainingStaleLockResetRequested", true)
                    addProperty("staleLockReset", true)
                    addProperty("shotFired", false)
                } else {
                    addProperty("trainingTargetLockPending", true)
                    addProperty("trainingTargetConfirmedThisFrame", false)
                }
            }, targetLockInStableSet = false)
        }
        val candidateTargetBalls = if (trainingArenaMode) {
            trainingTargetBall?.let(::listOf) ?: stableTrainingTargetBalls
        } else {
            targetBalls
        }
        val candidates = generateLocalShotCandidates(
            table = table,
            cueBall = cueBall,
            targetBalls = candidateTargetBalls,
            allBalls = blobs,
            stableTrainingTargetBalls = stableTrainingTargetBalls,
            singleBallPredictionOnly = singleBallTrainingMode,
            gameMode = gameMode,
            screenW = screenW,
            screenH = screenH,
            policy = policy,
        )
        val availableCandidates = candidates.filter { it.id !in rejectedCandidateIds }
        if (availableCandidates.isEmpty()) {
            if (trainingArenaMode) {
                if (trainingGeometryTargetBootstrap) {
                    return trainingGeometryBootstrapWait(
                        "no untested geometry candidate can establish a new target lock; reset perception instead of shooting targetless",
                    )
                }
                return trainingArenaTransientWaitDecision(
                    reason = "training ghost-ball planner found no unblocked candidate; wait for a fresh table frame instead of changing direction or firing full power",
                    trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                    screenW = screenW,
                    screenH = screenH,
                    targetLockSource = trainingTargetLockSource,
                    targetGuideMatch = selectedTrainingTargetGuideMatch,
                ).apply {
                    addProperty("screenState", "TRAINING_ARENA_GEOMETRY_CANDIDATE_WAIT")
                    addProperty("trainingGhostBallCenterTapOnly", true)
                    addProperty("trainingKeepCurrentDirectionFullPower", false)
                    attachTrainingTargetSetDiagnostics(this, targetLockInStableSet = true)
                }
            }
            return fastDecision(
                screenState = "LOCAL_GEOMETRY_CANDIDATES_EXHAUSTED_REPLAN",
                action = "wait",
                confidence = 0.30,
                reason = "all local geometry candidates rejected in current rack; re-detect table or stop for review rejected=${rejectedCandidateIds.size}",
            ).apply {
                addProperty("fastDecisionSource", "local_geometry_candidates_exhausted")
                addProperty("replanAction", "REJECT_CURRENT_CANDIDATE_AND_REPLAN")
                addProperty("allCandidatesRejected", true)
                add("localGeometryRejectedCandidateIds", GSON.toJsonTree(rejectedCandidateIds.toList()))
                attachShotCandidates(this, candidates, policy)
            }
        }
        val trainingPredictionValidationEligibleCount = availableCandidates.count { candidate ->
            candidate.trainingGeometryReview?.let { review ->
                TrainingCandidateGeometryMath.hardRejectReason(review) == null
            } == true
        }
        if (
            trainingArenaMode &&
            !singleBallTrainingMode &&
            TrainingCandidateGeometryMath.shouldKeepCurrentDirectionFullPower(
                generatedCandidateCount = availableCandidates.size,
                predictionValidationEligibleCount = trainingPredictionValidationEligibleCount,
            )
        ) {
            if (trainingGeometryTargetBootstrap) {
                return trainingGeometryBootstrapWait(
                    "all geometry candidates for target reacquisition were physically invalid; reset perception instead of shooting targetless",
                )
            }
            return trainingArenaTransientWaitDecision(
                reason = "all generated pocket candidates for the locked target are physically invalid; wait and replan instead of preserving direction or firing full power",
                trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                screenW = screenW,
                screenH = screenH,
                targetLockSource = trainingTargetLockSource,
                targetGuideMatch = selectedTrainingTargetGuideMatch,
            ).apply {
                addProperty("screenState", "TRAINING_ARENA_GEOMETRY_CANDIDATE_WAIT")
                addProperty("trainingGhostBallCenterTapOnly", true)
                addProperty("trainingKeepCurrentDirectionFullPower", false)
                addProperty("allGeneratedCandidatesGeometricallyRejected", true)
                addProperty("generatedCandidateCount", availableCandidates.size)
                addProperty("trainingPredictionValidationEligibleCount", trainingPredictionValidationEligibleCount)
                attachTrainingTargetSetDiagnostics(this, targetLockInStableSet = true)
            }
        }
        val observedSelected = if (singleBallTrainingMode) {
            availableCandidates.maxByOrNull { it.localScore } ?: availableCandidates.first()
        } else {
            chooseBestShotCandidate(policy, availableCandidates) ?: if (trainingArenaMode) {
                if (trainingGeometryTargetBootstrap) {
                    return trainingGeometryBootstrapWait(
                        "no geometry candidate could be ranked for target reacquisition; reset perception instead of shooting targetless",
                    )
                }
                return trainingArenaTransientWaitDecision(
                    reason = "no generated pocket candidate can be ranked for a ghost-ball shot; wait and replan instead of preserving direction or firing full power",
                    trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                    screenW = screenW,
                    screenH = screenH,
                    targetLockSource = trainingTargetLockSource,
                    targetGuideMatch = selectedTrainingTargetGuideMatch,
                ).apply {
                    addProperty("screenState", "TRAINING_ARENA_GEOMETRY_CANDIDATE_WAIT")
                    addProperty("trainingGhostBallCenterTapOnly", true)
                    addProperty("trainingKeepCurrentDirectionFullPower", false)
                    addProperty("allGeneratedCandidatesGeometricallyRejected", true)
                    addProperty("generatedCandidateCount", availableCandidates.size)
                    addProperty(
                        "geometricallyRejectedCandidateCount",
                        availableCandidates.count { it.rejectReason != null || it.pathBlocked },
                    )
                    attachTrainingTargetSetDiagnostics(this, targetLockInStableSet = true)
                }
            } else {
                return null
            }
        }
        val bestExecutableCandidate = if (singleBallTrainingMode) {
            observedSelected
        } else {
            availableCandidates
                .filter { localGeometryCandidateCanExecute(policy, it, challengeMode, trainingArenaMode) }
                .maxByOrNull { candidateRankScore(policy, it) }
        }
        val shouldPreferExecutableCandidate = true
        val selected = if (singleBallTrainingMode) {
            observedSelected
        } else if (shouldPreferExecutableCandidate) {
            bestExecutableCandidate ?: observedSelected
        } else {
            observedSelected
        }
        val selectedTrainingTargetBall = if (trainingArenaMode) {
            trainingTargetBall ?: stableTrainingTargetBalls.minByOrNull { target ->
                distance(target.centerScreen, selected.targetBallCenter)
            }
        } else {
            null
        }
        val selectedTrainingTargetLockSource = if (trainingGeometryTargetBootstrap) {
            "geometry_candidate_bootstrap"
        } else {
            trainingTargetLockSource
        }
        val candidateSwitchSuppressed = challengeMode &&
            !shouldPreferExecutableCandidate &&
            bestExecutableCandidate != null &&
            bestExecutableCandidate.id != observedSelected.id
        val minScore = if (isRelaxedOpenTableCandidate(selected)) LOCAL_GEOMETRY_RELAXED_MIN_SCORE else LOCAL_GEOMETRY_MIN_SCORE
        val score = candidateRankScore(policy, selected).coerceIn(0.0, 0.99)
        val geometryGateEnabled = runtimeGeometryExecutionEnabled(policy)
        val minLocalScore = runtimeGeometryMinLocalScore(policy)
        val minRankScore = runtimeGeometryMinRankScore(policy)
        val maxCutAngleDeg = runtimeGeometryMaxCutAngleDeg(policy)
        val selectedPolicyPrediction = candidatePolicyPrediction(policy, selected)
        val selectedPolicyVeto = !trainingArenaMode && selectedPolicyPrediction?.label == "bad" &&
            selectedPolicyPrediction.confidence >= LOCAL_GEOMETRY_BAD_POLICY_VETO_CONFIDENCE
        val lowCutCandidate = selected.cutAngleDeg <= LOCAL_GEOMETRY_EXECUTE_LOW_CUT_MAX_DEG
        val localOverrideMinScore = if (lowCutCandidate) {
            LOCAL_GEOMETRY_EXECUTE_LOW_CUT_MIN_SCORE
        } else {
            LOCAL_GEOMETRY_EXECUTE_MIN_SCORE
        }
        val localOverrideRankMargin = if (lowCutCandidate) {
            LOCAL_GEOMETRY_EXECUTE_LOW_CUT_RANK_MARGIN
        } else {
            LOCAL_GEOMETRY_EXECUTE_LOCAL_OVERRIDE_RANK_MARGIN
        }
        val localOverrideCanExecuteAim = geometryGateEnabled &&
            !selectedPolicyVeto &&
            selected.localScore >= localOverrideMinScore &&
            score >= minRankScore - localOverrideRankMargin &&
            selected.cutAngleDeg <= min(maxCutAngleDeg, LOCAL_GEOMETRY_EXECUTE_MAX_CUT_DEG)
        val canExecuteAim = if (singleBallTrainingMode) {
            true
        } else {
            localGeometryCandidateCanExecute(policy, selected, challengeMode, trainingArenaMode)
        }
        val trainingCandidateRejectReason = if (trainingArenaMode && !canExecuteAim) {
            selected.pocketCapturePlan?.rejectReason
                ?: selected.rejectReason
                ?: selected.trainingGeometryReview?.let(TrainingCandidateGeometryMath::singleTapGhostBallRejectReason)
                ?: "selected_candidate_not_executable"
        } else {
            null
        }
        val usedLocalOverride = localOverrideCanExecuteAim && score < minRankScore
        if ((!trainingArenaMode && selected.localScore < minScore) || !canExecuteAim) {
            val observeSource = when (source) {
                "timeout_local_geometry_candidate" -> "timeout_local_geometry_observe_only"
                "timeout_llm_candidate_local_geometry" -> "timeout_local_geometry_observe_only"
                "local_geometry_candidate" -> "local_geometry_observe_only"
                else -> "local_geometry_observe_only"
            }
            val noClearShotBlocked = challengeMode && !trainingArenaMode && source in setOf(
                "local_geometry_candidate",
                "timeout_llm_candidate_local_geometry",
                "timeout_local_geometry_candidate",
            )
            val trainingCandidateRejected = trainingArenaMode && !canExecuteAim
            return fastDecision(
                screenState = if (trainingCandidateRejected) {
                    "TRAINING_ARENA_GEOMETRY_CANDIDATE_WAIT"
                } else if (noClearShotBlocked) {
                    "REJECT_CURRENT_CANDIDATE_AND_REPLAN"
                } else if (challengeMode) {
                    "LOCAL_GEOMETRY_NO_CLEAR_POT_POWER_SHOT"
                } else {
                    "LOCAL_GEOMETRY_OBSERVE_ONLY"
                },
                action = if (trainingCandidateRejected || noClearShotBlocked) "wait" else "powerShot",
                confidence = if (trainingCandidateRejected) {
                    0.38
                } else if (challengeMode) {
                    0.62
                } else {
                    roundMetric((0.28 + score * 0.28).coerceIn(0.28, 0.56))
                },
                reason = if (trainingCandidateRejected) {
                    "training ghost-ball planner rejected ${selected.id}: $trainingCandidateRejectReason; replan a pocket capture direction instead of changing direction or firing"
                } else if (challengeMode) {
                    if (noClearShotBlocked) {
                        "challenge target prediction found no executable one-shot pot; block blind full-power shot and wait selected=${selected.id} localScore=${roundMetric(selected.localScore, 3)} rankScore=${roundMetric(score, 3)} cutAngleDeg=${roundMetric(selected.cutAngleDeg)} source=$source"
                    } else {
                        "challenge target prediction found no executable one-shot pot; keep current direction and shoot full power selected=${selected.id} localScore=${roundMetric(selected.localScore, 3)} rankScore=${roundMetric(score, 3)} cutAngleDeg=${roundMetric(selected.cutAngleDeg)} source=$source"
                    }
                } else {
                    "local geometry candidate observed but not trusted enough; keep current direction selected=${selected.id} localScore=${roundMetric(selected.localScore, 3)} rankScore=${roundMetric(score, 3)} cutAngleDeg=${roundMetric(selected.cutAngleDeg)} source=$source"
                },
            ).apply {
                addProperty(
                    "fastDecisionSource",
                    if (trainingCandidateRejected) "training_geometry_candidate_replan" else observeSource,
                )
                addProperty("localGeometryObserveOnly", !trainingCandidateRejected)
                addProperty("localGeometryObservedBestCandidateId", observedSelected.id)
                addProperty("localGeometryBestCandidateId", selected.id)
                addProperty("localGeometryExecutableCandidateId", bestExecutableCandidate?.id)
                addProperty("localGeometryCandidateSwitched", observedSelected.id != selected.id)
                addProperty("localGeometryCandidateSwitchSuppressed", candidateSwitchSuppressed)
                add("localGeometryRejectedCandidateIds", GSON.toJsonTree(rejectedCandidateIds.toList()))
                addProperty("localGeometryBestScore", roundMetric(score, 3))
                addProperty("localGeometryGateEnabled", geometryGateEnabled)
                addProperty("localGeometryGateMinLocalScore", minLocalScore)
                addProperty("localGeometryGateMinRankScore", minRankScore)
                addProperty("localGeometryGateLocalOverrideAvailable", localOverrideCanExecuteAim)
                addProperty("localGeometryGateLocalOverrideLowCut", lowCutCandidate)
                addProperty("localGeometryGateLocalOverrideMinScore", localOverrideMinScore)
                addProperty("localGeometryGateLocalOverrideRankMargin", localOverrideRankMargin)
                addProperty("localGeometryGateMaxCutAngleDeg", maxCutAngleDeg)
                addProperty("localGeometryGateMaxTargetToPocketNorm", LOCAL_GEOMETRY_EXECUTE_MAX_TARGET_TO_POCKET_NORM)
                addProperty("localGeometryPolicyVeto", selectedPolicyVeto)
                addProperty("localGeometryGreenRatio", roundMetric(table.greenRatio, 3))
                addProperty("localGeometryBallCount", blobs.size)
                addProperty("localGeometryTargetCount", targetBalls.size)
                if (trainingArenaMode) {
                    addProperty("trainingGhostBallCenterTapOnly", true)
                    addProperty("trainingSequentialGhostBallMode", !singleBallTrainingMode)
                    addProperty("trainingKeepCurrentDirectionFullPower", false)
                    addProperty("trainingInitialDirectionPreserved", false)
                    attachTrainingArenaTargetContext(this, trainingTargetBall, trainingTargetLockSource, screenW, screenH, selectedTrainingTargetGuideMatch)
                    addProperty("trainingReplanDirectionRestored", trainingReplanDirectionRestored)
                    attachTrainingTargetSetDiagnostics(this, targetLockInStableSet = trainingTargetBall != null)
                }
                if (trainingCandidateRejected) {
                    addProperty("trainingGhostBallCenterTapOnly", true)
                    addProperty("candidateRejected", true)
                    addProperty("candidate_rejected", true)
                    addProperty("replanAction", "REJECT_CURRENT_CANDIDATE_AND_REPLAN")
                    addProperty("pocketCaptureRejectReason", trainingCandidateRejectReason)
                    addProperty("shotFired", false)
                    addProperty("rankedUnclearTargetShot", false)
                    addProperty("rankedUnclearTargetReason", "training_pocket_capture_candidate_rejected")
                } else if (challengeMode) {
                    addProperty("challengeNoClearPotFullPower", !noClearShotBlocked)
                    addProperty("candidateRejected", noClearShotBlocked)
                    if (noClearShotBlocked) {
                        addProperty("replanAction", "REJECT_CURRENT_CANDIDATE_AND_REPLAN")
                    }
                    addProperty("challengeNoClearPotReason", if (noClearShotBlocked) {
                        "no_candidate_passed_geometry_policy_distance_gate_blind_shot_blocked"
                    } else {
                        "no_candidate_passed_geometry_policy_distance_gate_keep_current_full_power"
                    })
                    addProperty("rankedUnclearTargetShot", false)
                    addProperty("rankedUnclearTargetReason", if (noClearShotBlocked) {
                        "challenge_no_clear_pot_blind_power_shot_blocked"
                    } else {
                        "challenge_no_clear_pot_keep_current_full_power"
                    })
                    if (!noClearShotBlocked) {
                        addProperty("power", RANKED_UNCLEAR_TARGET_POWER)
                    }
                } else {
                    addProperty("power", RANKED_UNCLEAR_TARGET_POWER)
                    addProperty("rankedUnclearTargetShot", true)
                    addProperty("rankedUnclearTargetReason", "local_geometry_observe_only_keep_current_direction")
                }
                addProperty("legalGroup", selected.legalGroup ?: "unknown")
                addProperty("targetLegal", if (trainingArenaMode) true else selected.targetLegal == true)
                addProperty("targetBall", selected.targetBall ?: "unknown")
                addProperty("targetPocket", selected.targetPocket ?: "unknown")
                add("cueBallCenter", GSON.toJsonTree(selected.cueBall.toRelativeMap(screenW, screenH)))
                add("targetBallCenter", GSON.toJsonTree(selected.targetBallCenter.toRelativeMap(screenW, screenH)))
                add("targetPocketCenter", GSON.toJsonTree(selected.targetPocketCenter.toRelativeMap(screenW, screenH)))
                addProperty("coordinateSpace", "relative_0_1000")
                addProperty("ballRadius", roundMetric(selected.ballRadius))
                addProperty("aimLineStatus", "local_geometry_observe_only")
                addProperty("cueLineHitsTargetBall", false)
                addProperty("targetBallExtensionLineVisible", false)
                addProperty("targetLineEntersPocket", false)
                timeoutMs?.let {
                    addProperty("llmTimeout", true)
                    addProperty("llmTimeoutMs", it)
                }
                attachShotCandidates(this, candidates, policy)
            }
        }
        val actionName = if (trainingArenaMode) "localAimScan" else if (selected.currentLinePottable) "powerShot" else "localAimScan"
        return fastDecision(
            screenState = "LOCAL_GEOMETRY_CANDIDATE_SHOT",
            action = actionName,
            confidence = roundMetric((0.36 + score * 0.44).coerceIn(0.36, 0.82)),
            reason = "local geometry candidate ${selected.id} score=${roundMetric(score, 3)} source=$source",
        ).apply {
            addProperty("fastDecisionSource", source)
            addProperty("localGeometryCandidate", true)
            addProperty("localGeometryObservedBestCandidateId", observedSelected.id)
            addProperty("localGeometryExecutableCandidateId", bestExecutableCandidate?.id)
            addProperty("localGeometryCandidateSwitched", observedSelected.id != selected.id)
            addProperty("localGeometryCandidateSwitchSuppressed", candidateSwitchSuppressed)
            add("localGeometryRejectedCandidateIds", GSON.toJsonTree(rejectedCandidateIds.toList()))
            addProperty("localGeometryGreenRatio", roundMetric(table.greenRatio, 3))
            addProperty("localGeometryBallCount", blobs.size)
            addProperty("localGeometryTargetCount", targetBalls.size)
            if (trainingArenaMode) {
                addProperty("trainingGhostBallCenterTapOnly", true)
                addProperty("trainingSequentialGhostBallMode", !singleBallTrainingMode)
                addProperty("trainingKeepCurrentDirectionFullPower", false)
                attachTrainingArenaTargetContext(
                    this,
                    selectedTrainingTargetBall,
                    selectedTrainingTargetLockSource,
                    screenW,
                    screenH,
                    selectedTrainingTargetGuideMatch,
                )
                addProperty("trainingGeometryTargetBootstrap", trainingGeometryTargetBootstrap)
                addProperty("trainingReplanDirectionRestored", trainingReplanDirectionRestored)
                attachTrainingTargetSetDiagnostics(this, targetLockInStableSet = true)
            }
            addProperty("localGeometryGateEnabled", geometryGateEnabled)
            addProperty("localGeometryGateLocalOverride", usedLocalOverride)
            addProperty("localGeometryGateMinLocalScore", minLocalScore)
            addProperty("localGeometryGateMinRankScore", minRankScore)
            addProperty("localGeometryGateLocalOverrideLowCut", lowCutCandidate)
            addProperty("localGeometryGateLocalOverrideMinScore", localOverrideMinScore)
            addProperty("localGeometryGateLocalOverrideRankMargin", localOverrideRankMargin)
            addProperty("localGeometryGateMaxCutAngleDeg", maxCutAngleDeg)
            addProperty("localGeometryGateMaxTargetToPocketNorm", LOCAL_GEOMETRY_EXECUTE_MAX_TARGET_TO_POCKET_NORM)
            addProperty("localGeometryPolicyVeto", selectedPolicyVeto)
            timeoutMs?.let {
                addProperty("llmTimeout", true)
                addProperty("llmTimeoutMs", it)
            }
            attachShotCandidates(this, candidates, policy)
            applyShotCandidateToDecision(this, selected, screenW, screenH, policy)
            addProperty("action", actionName)
            addProperty("fastPolicyApplied", true)
            addProperty("fastPolicyActionOverride", "local_geometry_candidate_selected_shot")
        }
    }

    private fun detectTrainingArenaCurrentTargetBall(
        bitmap: Bitmap,
        cueBall: LocalBallBlob,
        targetBalls: List<LocalBallBlob>,
        screenW: Int,
        screenH: Int,
    ): LocalBallBlob? = detectTrainingArenaCurrentTargetGuideMatch(
        bitmap = bitmap,
        cueBall = cueBall,
        targetBalls = targetBalls,
        screenW = screenW,
        screenH = screenH,
    )?.targetBall

    private fun detectTrainingArenaCurrentTargetGuideMatch(
        bitmap: Bitmap,
        cueBall: LocalBallBlob,
        targetBalls: List<LocalBallBlob>,
        screenW: Int,
        screenH: Int,
    ): LocalTargetGuideMatch? {
        val cueCenter = cueBall.centerImage
        val minDistance = (cueBall.radiusImage * 2.2).coerceAtLeast(12.0)
        var bestMatch: LocalTargetGuideMatch? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (target in targetBalls) {
            val deltaX = (target.centerImage.x - cueCenter.x).toDouble()
            val deltaY = (target.centerImage.y - cueCenter.y).toDouble()
            val targetDistance = sqrt(deltaX * deltaX + deltaY * deltaY)
            val minimumStableTargetDistance = max(
                cueBall.radiusImage * TRAINING_ARENA_MIN_TARGET_DISTANCE_RADIUS_MULTIPLIER,
                min(bitmap.width, bitmap.height) * 0.075,
            )
            if (targetDistance <= max(minDistance + target.radiusImage, minimumStableTargetDistance)) continue
            val hitTolerance = max(target.radiusImage * 1.8, 6.0)
            val centerAngle = atan2(deltaY, deltaX)
            val halfAngle = asin((hitTolerance / targetDistance).coerceIn(0.0, 0.95))
            val scanStep = Math.toRadians(TRAINING_ARENA_TARGET_GUIDE_SCAN_STEP_DEG)
            val targetAngles = mutableListOf<Double>()
            var angle = centerAngle - halfAngle
            while (angle <= centerAngle + halfAngle + 0.0001) {
                targetAngles.add(normalizeSignedAngle(angle))
                angle += scanStep
            }
            if (targetAngles.isEmpty()) targetAngles.add(centerAngle)
            val maxDistance = (targetDistance - target.radiusImage * 0.55).coerceAtLeast(minDistance + 4.0)
            val guide = bestGuideAngle(bitmap, cueCenter, targetAngles, minDistance, maxDistance) ?: continue
            if (guide.hitRatio < TRAINING_ARENA_MIN_TARGET_GUIDE_HIT_RATIO ||
                guide.hits < TRAINING_ARENA_MIN_TARGET_GUIDE_HITS ||
                guide.longestRun < TRAINING_ARENA_MIN_TARGET_GUIDE_RUN
            ) {
                continue
            }
            val score = guide.hitRatio +
                guide.longestRun.toDouble() / guide.samples.coerceAtLeast(1) * 0.18 -
                targetDistance / max(bitmap.width, bitmap.height).coerceAtLeast(1) * 0.01
            if (score > bestScore) {
                bestScore = score
                bestMatch = LocalTargetGuideMatch(
                    targetBall = target,
                    guide = guide,
                    score = score,
                )
            }
        }
        return bestMatch
    }

    private fun trainingArenaTransientOverlayRatio(bitmap: Bitmap, table: LocalTableBounds): Double {
        val bounds = table.imageBounds
        val bannerRegion = Rect(
            bounds.left + (bounds.width() * 0.10).roundToInt(),
            bounds.top + (bounds.height() * 0.38).roundToInt(),
            bounds.right - (bounds.width() * 0.10).roundToInt(),
            bounds.top + (bounds.height() * 0.60).roundToInt(),
        )
        return bitmapRegionRatio(bitmap, bannerRegion) { pixel ->
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            val maximum = max(red, max(green, blue))
            val minimum = min(red, min(green, blue))
            red <= 95 && green <= 120 && blue <= 135 && maximum - minimum <= 75
        }
    }

    private fun attachTrainingArenaTargetGuideMetrics(
        decision: JsonObject,
        targetGuideMatch: LocalTargetGuideMatch?,
    ) {
        targetGuideMatch?.guide?.let { guide ->
            decision.addProperty("trainingTargetGuideHitRatio", roundMetric(guide.hitRatio, 3))
            decision.addProperty("trainingTargetGuideHits", guide.hits)
            decision.addProperty("trainingTargetGuideSamples", guide.samples)
            decision.addProperty("trainingTargetGuideLongestRun", guide.longestRun)
            decision.addProperty("trainingTargetGuideSource", guide.source)
        }
    }

    private fun trainingArenaTransientWaitDecision(
        reason: String,
        trainingLockedTargetBallCenter: ScreenPoint?,
        screenW: Int,
        screenH: Int,
        transientOverlayRatio: Double? = null,
        targetLockSource: String? = null,
        targetGuideMatch: LocalTargetGuideMatch? = null,
    ): JsonObject = fastDecision(
        screenState = "TRAINING_ARENA_TRANSIENT_WAIT",
        action = "wait",
        confidence = 0.92,
        reason = reason,
    ).apply {
        addProperty("fastDecisionSource", "training_transient_wait")
        addProperty("trainingArenaMode", true)
        addProperty("trainingArenaTransientWait", true)
        addProperty("trainingTargetLockActive", trainingLockedTargetBallCenter != null)
        targetLockSource?.let { addProperty("trainingTargetLockSource", it) }
        transientOverlayRatio?.let { addProperty("trainingTransientOverlayRatio", roundMetric(it, 3)) }
        trainingLockedTargetBallCenter?.let {
            add("trainingActiveTargetBallLockCenter", GSON.toJsonTree(it.toRelativeMap(screenW, screenH)))
        }
        attachTrainingArenaTargetGuideMetrics(this, targetGuideMatch)
    }

    private fun trainingArenaWaitSignal(
        decision: JsonObject,
        action: String,
        executeActions: Boolean,
    ): TrainingArenaWaitWatchdog.WaitSignal {
        val waiting = action.equals("wait", ignoreCase = true)
        val reason = decision.get("reason")?.asStringSafe().orEmpty().ifBlank { "training_wait" }
        val normalizedReason = reason.lowercase(Locale.ROOT)
        val screenState = decision.get("screenState")?.asStringSafe().orEmpty().lowercase(Locale.ROOT)
        val stableActionableFrame = readBooleanField(decision, "trainingStableActionableFrame") == true
        val overlayOrMotion = readBooleanField(decision, "trainingTransientOverlayPresent") == true ||
            readBooleanField(decision, "trainingBallMotionDetected") == true ||
            readBooleanField(decision, "trainingTableVisible") == false ||
            readBooleanField(decision, "trainingPowerBarVisible") == false
        val cuePending = readBooleanField(decision, "trainingCueBallPending") == true
        val targetPending = readBooleanField(decision, "trainingTargetLockPending") == true
        val zeroBallAwaitingSuccessPage = readBooleanField(decision, "trainingArenaZeroBallAwaitingSuccessPage") == true ||
            screenState.contains("zero_ball_wait")
        val cueTrackLost = readBooleanField(decision, "trainingCueBallTrackLost") == true ||
            normalizedReason.contains("stable cue ball track was lost")
        val staleTarget = readBooleanField(decision, "trainingStaleLockResetRequested", "staleLockReset") == true ||
            normalizedReason.contains("stale target") || normalizedReason.contains("locked training target is absent")
        val candidateReplanWait = readBooleanField(decision, "candidateRejected", "candidate_rejected") == true ||
            decision.get("replanAction")?.asStringSafe() == "REJECT_CURRENT_CANDIDATE_AND_REPLAN" ||
            decision.get("replan_action")?.asStringSafe() == "REJECT_CURRENT_CANDIDATE_AND_REPLAN" ||
            screenState.contains("single_ball_candidate_wait") ||
            screenState.contains("local_geometry_candidates_exhausted_replan") ||
            normalizedReason.contains("single-ball ghost-ball planner rejected") ||
            normalizedReason.contains("replan a pocket capture direction") ||
            normalizedReason.contains("all local geometry candidates rejected")
        val expectedConfirmationWait = cuePending || (targetPending && !stableActionableFrame)
        val stableActionableLimitEligible = executeActions &&
            stableActionableFrame &&
            !overlayOrMotion &&
            !expectedConfirmationWait &&
            !zeroBallAwaitingSuccessPage &&
            !candidateReplanWait
        val recoverablePerceptionFailure = readBooleanField(
            decision,
            "trainingCuePerceptionFailure",
            "trainingTargetPerceptionFailure",
        ) == true || normalizedReason.contains("prediction line") || normalizedReason.contains("not stable") ||
            normalizedReason.contains("not found") || normalizedReason.contains("fragmentation")
        val category = when {
            !waiting -> TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT
            !executeActions -> TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT
            cueTrackLost || staleTarget || screenState.contains("stale_target_lock") -> TrainingArenaWaitWatchdog.Category.STATE_RESET_REQUIRED
            overlayOrMotion -> TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT
            cuePending -> TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT
            candidateReplanWait -> TrainingArenaWaitWatchdog.Category.CANDIDATE_REPLAN
            targetPending && stableActionableFrame -> TrainingArenaWaitWatchdog.Category.RECOVERABLE_PERCEPTION_FAILURE
            targetPending -> TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT
            zeroBallAwaitingSuccessPage -> TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT
            recoverablePerceptionFailure -> TrainingArenaWaitWatchdog.Category.RECOVERABLE_PERCEPTION_FAILURE
            stableActionableFrame -> TrainingArenaWaitWatchdog.Category.RECOVERABLE_PERCEPTION_FAILURE
            else -> TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT
        }
        val normalizedWaitReason = when {
            cueTrackLost -> "stable_cue_ball_track_lost"
            staleTarget -> "stale_target_lock"
            cuePending -> "cue_ball_pending_confirmation"
            targetPending -> "target_pending_confirmation"
            zeroBallAwaitingSuccessPage -> "zero_ball_wait_for_fill_game_info"
            candidateReplanWait -> "candidate_replan_pending"
            readBooleanField(decision, "trainingCuePerceptionFailure") == true -> "cue_ball_not_stable"
            readBooleanField(decision, "trainingTargetPerceptionFailure") == true -> "target_not_stable"
            normalizedReason.contains("prediction line") -> "prediction_line_unstable"
            stableActionableFrame && stableActionableLimitEligible -> "active_turn_no_action"
            else -> screenState.ifBlank { normalizedReason.take(96) }
        }
        return TrainingArenaWaitWatchdog.WaitSignal(
            waiting = waiting,
            category = category,
            reason = normalizedWaitReason,
            stableActionableFrame = stableActionableFrame && !zeroBallAwaitingSuccessPage,
            stableActionableLimitEligible = stableActionableLimitEligible,
            countsTowardRecoveryBudget = executeActions &&
                !zeroBallAwaitingSuccessPage &&
                !overlayOrMotion &&
                !expectedConfirmationWait &&
                !candidateReplanWait &&
                (category != TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT || stableActionableFrame),
        )
    }

    private fun attachTrainingWaitSnapshot(
        decision: JsonObject,
        snapshot: TrainingArenaWaitWatchdog.Snapshot,
    ) {
        snapshot.trainingWaitCategory?.let { decision.addProperty("trainingWaitCategory", it.name) }
        snapshot.trainingWaitReason?.let { decision.addProperty("trainingWaitReason", it) }
        decision.addProperty("trainingWaitStreak", snapshot.trainingWaitStreak)
        decision.addProperty("maxTrainingWaitStreak", snapshot.maxTrainingWaitStreak)
        decision.addProperty("stableActionableWaitStreak", snapshot.stableActionableWaitStreak)
        decision.addProperty("maxStableActionableWaitStreak", snapshot.maxStableActionableWaitStreak)
        decision.addProperty("perceptionRecoveryAttempt", snapshot.perceptionRecoveryAttempt)
        snapshot.perceptionRecoveryReason?.let { decision.addProperty("perceptionRecoveryReason", it) }
        decision.addProperty("perceptionStateReset", snapshot.perceptionStateReset)
        snapshot.perceptionStateResetReason?.let { decision.addProperty("perceptionStateResetReason", it) }
        decision.addProperty("trainingWaitTerminalFailure", snapshot.terminalFailure)
        snapshot.stoppedBy?.let { decision.addProperty("stoppedBy", it) }
    }

    private fun attachTrainingArenaTargetContext(
        decision: JsonObject,
        targetBall: LocalBallBlob?,
        targetLockSource: String?,
        screenW: Int,
        screenH: Int,
        targetGuideMatch: LocalTargetGuideMatch? = null,
    ) {
        decision.addProperty("trainingArenaCurrentTargetOnly", true)
        targetLockSource?.let { decision.addProperty("trainingTargetLockSource", it) }
        targetBall?.let {
            decision.add("trainingTargetBallLockCenter", GSON.toJsonTree(it.centerScreen.toRelativeMap(screenW, screenH)))
            decision.addProperty("trainingTargetBallLockRadius", roundMetric(it.radiusScreen))
            decision.addProperty("trainingTargetBallPerceptionSource", it.source)
        }
        attachTrainingArenaTargetGuideMetrics(decision, targetGuideMatch)
    }

    private fun trainingArenaCurrentDirectionFallbackDecision(
        reason: String,
        cueBall: LocalBallBlob,
        targetBall: LocalBallBlob?,
        targetLockSource: String?,
        screenW: Int,
        screenH: Int,
        rejectedCandidateIds: Set<String>,
        candidates: List<ShotCandidate>,
        policy: JsonObject?,
        initialDirectionPreserved: Boolean = rejectedCandidateIds.isEmpty(),
        targetGuideMatch: LocalTargetGuideMatch? = null,
    ): JsonObject = fastDecision(
        screenState = "TRAINING_ARENA_KEEP_CURRENT_DIRECTION_FULL_POWER",
        action = "powerShot",
        confidence = 0.66,
        reason = reason,
    ).apply {
        addProperty("fastDecisionSource", "training_current_target_full_power_fallback")
        addProperty("power", RANKED_UNCLEAR_TARGET_POWER)
        addProperty("trainingKeepCurrentDirectionFullPower", true)
        addProperty("trainingInitialDirectionPreserved", initialDirectionPreserved)
        addProperty("challengeNoClearPotFullPower", true)
        addProperty("challengeNoClearPotReason", "training_locked_target_has_no_confirmed_pocket_direction")
        addProperty("localGeometryObserveOnly", true)
        addProperty("rankedUnclearTargetShot", false)
        addProperty("rankedUnclearTargetReason", "training_keep_current_direction_full_power")
        addProperty("targetBall", if (targetBall != null) "training_locked_target" else "current_aim_target_unknown")
        addProperty("targetPocket", "unknown")
        addProperty("targetLegal", true)
        addProperty("aimLineStatus", "training_keep_current_direction_full_power")
        addProperty("cueLineHitsTargetBall", targetBall != null)
        addProperty("targetBallExtensionLineVisible", false)
        addProperty("targetLineEntersPocket", false)
        add("cueBallCenter", GSON.toJsonTree(cueBall.centerScreen.toRelativeMap(screenW, screenH)))
        targetBall?.let {
            add("targetBallCenter", GSON.toJsonTree(it.centerScreen.toRelativeMap(screenW, screenH)))
        }
        add("localGeometryRejectedCandidateIds", GSON.toJsonTree(rejectedCandidateIds.toList()))
        attachTrainingArenaTargetContext(this, targetBall, targetLockSource, screenW, screenH, targetGuideMatch)
        if (candidates.isNotEmpty()) attachShotCandidates(this, candidates, policy)
    }

    private fun detectLocalTableBounds(bitmap: Bitmap, screenW: Int, screenH: Int): LocalTableBounds? {
        val rowGreenCounts = IntArray(bitmap.height)
        var green = 0
        var total = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                if (isTableFeltPixel(bitmap.getPixel(x, y))) {
                    rowGreenCounts[y] += 1
                    green += 1
                }
                total += 1
                x += 1
            }
            y += 1
        }
        if (green <= 0 || total <= 0) return null
        val rowRun = longestIndexRun(
            counts = rowGreenCounts,
            threshold = (bitmap.width * 0.28).roundToInt().coerceAtLeast(8),
            minLength = (bitmap.height * 0.34).roundToInt().coerceAtLeast(32),
        ) ?: return null
        val columnGreenCounts = IntArray(bitmap.width)
        for (row in rowRun.first..rowRun.last) {
            for (column in 0 until bitmap.width) {
                if (isTableFeltPixel(bitmap.getPixel(column, row))) columnGreenCounts[column] += 1
            }
        }
        val rowRunHeight = rowRun.last - rowRun.first + 1
        val columnRun = longestIndexRun(
            counts = columnGreenCounts,
            threshold = (rowRunHeight * 0.28).roundToInt().coerceAtLeast(8),
            minLength = (bitmap.width * 0.42).roundToInt().coerceAtLeast(64),
        ) ?: return null
        val imageBounds = Rect(
            columnRun.first.coerceIn(0, bitmap.width - 1),
            rowRun.first.coerceIn(0, bitmap.height - 1),
            (columnRun.last + 1).coerceIn(1, bitmap.width),
            (rowRun.last + 1).coerceIn(1, bitmap.height),
        )
        if (imageBounds.width() < bitmap.width * 0.45 || imageBounds.height() < bitmap.height * 0.45) return null
        var tableGreen = 0
        var tableTotal = 0
        for (row in imageBounds.top until imageBounds.bottom) {
            for (column in imageBounds.left until imageBounds.right) {
                if (isTableFeltPixel(bitmap.getPixel(column, row))) tableGreen += 1
                tableTotal += 1
            }
        }
        val ratio = tableGreen.toDouble() / tableTotal.coerceAtLeast(1)
        val screenBounds = Rect(
            imageXToScreen(imageBounds.left, bitmap.width, screenW),
            imageYToScreen(imageBounds.top, bitmap.height, screenH),
            imageXToScreen(imageBounds.right, bitmap.width, screenW).coerceAtLeast(1),
            imageYToScreen(imageBounds.bottom, bitmap.height, screenH).coerceAtLeast(1),
        )
        return LocalTableBounds(imageBounds, screenBounds, ratio)
    }

    private fun longestIndexRun(counts: IntArray, threshold: Int, minLength: Int): IntRange? {
        var bestStart = -1
        var bestEnd = -1
        var currentStart = -1
        for (index in counts.indices) {
            if (counts[index] >= threshold) {
                if (currentStart < 0) currentStart = index
            } else if (currentStart >= 0) {
                if (index - currentStart > bestEnd - bestStart + 1) {
                    bestStart = currentStart
                    bestEnd = index - 1
                }
                currentStart = -1
            }
        }
        if (currentStart >= 0 && counts.size - currentStart > bestEnd - bestStart + 1) {
            bestStart = currentStart
            bestEnd = counts.size - 1
        }
        if (bestStart < 0 || bestEnd - bestStart + 1 < minLength) return null
        return bestStart..bestEnd
    }

    private fun observeTrainingArenaFrame(
        bitmap: Bitmap,
        screenW: Int,
        screenH: Int,
        previousSignature: TrainingArenaFrameSignature?,
    ): TrainingArenaFrameContext {
        val table = detectLocalTableBounds(bitmap, screenW, screenH)
            ?: return TrainingArenaFrameContext(
                tableVisible = false,
                tableStable = false,
                ballMotionDetected = false,
                powerBarVisible = false,
                transientOverlayRatio = 0.0,
                frameChangeRatio = null,
                signature = null,
            )
        val signature = trainingArenaFrameSignature(bitmap, table.imageBounds)
        val changeRatio = previousSignature?.let { trainingArenaFrameDifference(it, signature) }
        val ballMotionDetected = changeRatio != null && changeRatio > TRAINING_FRAME_STABLE_CHANGE_RATIO
        val transientOverlayRatio = trainingArenaTransientOverlayRatio(bitmap, table)
        return TrainingArenaFrameContext(
            tableVisible = true,
            tableStable = !ballMotionDetected,
            ballMotionDetected = ballMotionDetected,
            powerBarVisible = trainingArenaPowerBarVisible(bitmap, table),
            transientOverlayRatio = transientOverlayRatio,
            frameChangeRatio = changeRatio,
            signature = signature,
        )
    }

    private fun trainingArenaFrameSignature(bitmap: Bitmap, bounds: Rect): TrainingArenaFrameSignature {
        val samples = IntArray(TRAINING_FRAME_SIGNATURE_COLUMNS * TRAINING_FRAME_SIGNATURE_ROWS)
        var sampleIndex = 0
        for (row in 0 until TRAINING_FRAME_SIGNATURE_ROWS) {
            val y = (bounds.top + (row + 0.5) * bounds.height() / TRAINING_FRAME_SIGNATURE_ROWS)
                .roundToInt()
                .coerceIn(bounds.top, bounds.bottom - 1)
            for (column in 0 until TRAINING_FRAME_SIGNATURE_COLUMNS) {
                val x = (bounds.left + (column + 0.5) * bounds.width() / TRAINING_FRAME_SIGNATURE_COLUMNS)
                    .roundToInt()
                    .coerceIn(bounds.left, bounds.right - 1)
                val pixel = bitmap.getPixel(x, y)
                samples[sampleIndex++] = (Color.red(pixel) shl 16) or (Color.green(pixel) shl 8) or Color.blue(pixel)
            }
        }
        return TrainingArenaFrameSignature(samples)
    }

    private fun trainingArenaFrameDifference(
        previous: TrainingArenaFrameSignature,
        current: TrainingArenaFrameSignature,
    ): Double {
        val count = min(previous.samples.size, current.samples.size)
        if (count <= 0) return 0.0
        var total = 0.0
        for (index in 0 until count) {
            val before = previous.samples[index]
            val after = current.samples[index]
            total += (
                abs((before shr 16 and 0xff) - (after shr 16 and 0xff)) +
                    abs((before shr 8 and 0xff) - (after shr 8 and 0xff)) +
                    abs((before and 0xff) - (after and 0xff))
                ) / 765.0
        }
        return total / count
    }

    private fun trainingArenaPowerBarVisible(bitmap: Bitmap, table: LocalTableBounds): Boolean {
        val left = (table.imageBounds.right + bitmap.width * 0.015).roundToInt().coerceIn(0, bitmap.width - 1)
        val right = (table.imageBounds.right + bitmap.width * 0.18).roundToInt().coerceIn(left + 1, bitmap.width)
        val top = table.imageBounds.top.coerceIn(0, bitmap.height - 1)
        val bottom = table.imageBounds.bottom.coerceIn(top + 1, bitmap.height)
        var matchingPixels = 0
        for (y in top until bottom) {
            for (x in left until right) {
                val pixel = bitmap.getPixel(x, y)
                val red = Color.red(pixel)
                val green = Color.green(pixel)
                val blue = Color.blue(pixel)
                if (red >= 150 && green >= 78 && blue <= 132 && red > green * 1.18) {
                    matchingPixels += 1
                    if (matchingPixels >= TRAINING_POWER_BAR_MIN_MATCHING_PIXELS) return true
                }
            }
        }
        return false
    }

    private fun detectTrainingCueBall(
        bitmap: Bitmap,
        table: LocalTableBounds,
        legacyBlobs: List<LocalBallBlob>,
        screenW: Int,
        screenH: Int,
        step: Int,
        tracker: TrainingCueBallStateMath.Tracker,
        frameContext: TrainingArenaFrameContext?,
    ): TrainingCueBallDetectionResult {
        val rawComponents = detectTrainingRawCueComponents(bitmap, table)
        val imageToScreenScale = (
            screenW.toDouble() / bitmap.width.coerceAtLeast(1) +
                screenH.toDouble() / bitmap.height.coerceAtLeast(1)
            ) / 2.0
        val imageToScreenAreaScale = imageToScreenScale * imageToScreenScale
        val screenToImageScale = 1.0 / imageToScreenScale.coerceAtLeast(0.001)
        val stableRadiusImage = tracker.state.stableCueBallRadius?.times(screenToImageScale)
        val targetRadiusImage = legacyBlobs
            .asSequence()
            .filter { it.kind == "target" }
            .filter { min(it.boxWidth, it.boxHeight) >= 4 && it.fillRatio >= 0.20 }
            .map { it.radiusImage }
            .filter { it.isFinite() && it in 3.0..16.0 }
            .toList()
            .let(::medianValue)
        val cueCoreRadiusCandidates = rawComponents
            .asSequence()
            .map { it.metrics }
            .filter { metrics ->
                metrics.aspectRatio <= 2.15 &&
                    metrics.fillRatio >= 0.20 &&
                    metrics.circularity >= 0.11
            }
            .map { metrics -> min(metrics.boxWidthPx, metrics.boxHeightPx).toDouble() / 2.0 }
            .filter { radius -> radius in 4.0..13.0 }
            .toList()
        val expectedRadiusImage = TrainingCueBallStateMath.resolveExpectedRadiusPx(
            stableRadiusPx = stableRadiusImage,
            targetRadiusPx = targetRadiusImage,
            cueCoreRadiusCandidates = cueCoreRadiusCandidates,
            fallbackRadiusPx = min(bitmap.width, bitmap.height) * 0.018,
            minRadiusPx = 4.0,
            maxRadiusPx = 13.0,
        )
        val expectedRadiusScreen = expectedRadiusImage * imageToScreenScale
        val targetBalls = mergeNearbyTargetBallBlobs(legacyBlobs.filter { it.kind == "target" })
            .filter { isLikelyCountableTargetBallBlob(it, null) }
            .take(LOCAL_GEOMETRY_MAX_TARGET_BALLS)

        val preliminary = rawComponents.map { component ->
            val effectivePoints = extractTrainingCueCore(component.points, expectedRadiusImage)
            val effectiveMetrics = trainingCueComponentMetrics(effectivePoints)
            val centerImage = ScreenPoint(
                effectiveMetrics.centerImage.x.roundToInt().coerceIn(0, bitmap.width - 1),
                effectiveMetrics.centerImage.y.roundToInt().coerceIn(0, bitmap.height - 1),
            )
            val centerScreen = ScreenPoint(
                imageXToScreen(centerImage.x, bitmap.width, screenW),
                imageYToScreen(centerImage.y, bitmap.height, screenH),
            )
            val radiusImage = max(effectiveMetrics.boxWidthPx, effectiveMetrics.boxHeightPx).toDouble() / 2.0
            val blob = LocalBallBlob(
                centerImage = centerImage,
                centerScreen = centerScreen,
                radiusImage = radiusImage,
                radiusScreen = radiusImage * imageToScreenScale,
                area = effectiveMetrics.areaPx,
                boxWidth = effectiveMetrics.boxWidthPx,
                boxHeight = effectiveMetrics.boxHeightPx,
                fillRatio = effectiveMetrics.fillRatio,
                kind = "cue",
            )
            val legacyRejectReasons = trainingCueLegacyRejectReasons(component.metrics, bitmap)
            Triple(component, effectiveMetrics, Triple(blob, effectivePoints, legacyRejectReasons))
        }
        val guideReviewIds = preliminary
            .filter { (_, effectiveMetrics, _) ->
                effectiveMetrics.areaPx >= 10 && min(effectiveMetrics.boxWidthPx, effectiveMetrics.boxHeightPx) >= 3
            }
            .sortedByDescending { (_, effectiveMetrics, _) -> effectiveMetrics.areaPx }
            .take(TRAINING_CUE_GUIDE_REVIEW_LIMIT)
            .map { it.first.id }
            .toSet()
        val runtimeCandidates = preliminary.map { (component, effectiveMetrics, nested) ->
            val blob = nested.first
            val effectivePoints = nested.second
            val legacyRejectReasons = nested.third
            val guideMatch = if (component.id in guideReviewIds) {
                detectTrainingArenaCurrentTargetGuideMatch(bitmap, blob, targetBalls, screenW, screenH)
            } else {
                null
            }
            val cueStickAnchor = if (component.id in guideReviewIds) {
                detectTrainingCueStickAnchor(bitmap, blob, guideMatch?.targetBall)
            } else {
                null
            }
            TrainingCueCandidateRuntime(
                id = component.id,
                blob = blob,
                rawComponent = component,
                effectiveMetrics = effectiveMetrics,
                source = if (effectivePoints.size < component.points.size) {
                    "circular_core_from_attached_component"
                } else {
                    "raw_white_component"
                },
                guideMatch = guideMatch,
                touchesCueStick = cueStickAnchor != null,
                cueStickAnchor = cueStickAnchor,
                legacyRejectReasons = legacyRejectReasons,
            )
        }
        val guideOriginCandidate = runtimeCandidates.maxByOrNull { candidate ->
            (candidate.guideMatch?.score ?: 0.0) +
                if (candidate.touchesCueStick) 0.9 else 0.0 +
                min(candidate.effectiveMetrics.areaPx, 120) / 120.0 * 0.08
        }?.takeIf { it.guideMatch != null }
        val guideOrigin = guideOriginCandidate?.blob?.centerScreen
        val predictionOrigin = guideOrigin
        val cueAxisTarget = guideOriginCandidate?.guideMatch?.targetBall?.centerScreen
        val stableCenter = tracker.state.stableCueBallCenter
        val observations = runtimeCandidates.map { candidate ->
            val raw = candidate.rawComponent.metrics
            val effective = candidate.effectiveMetrics
            val candidateCenter = TrainingCueBallStateMath.Point(
                candidate.blob.centerScreen.x.toDouble(),
                candidate.blob.centerScreen.y.toDouble(),
            )
            val edgeMargin = max(2.0, expectedRadiusImage * 0.55)
            val touchesTableEdge = raw.minX - table.imageBounds.left <= edgeMargin ||
                table.imageBounds.right - 1 - raw.maxX <= edgeMargin ||
                raw.minY - table.imageBounds.top <= edgeMargin ||
                table.imageBounds.bottom - 1 - raw.maxY <= edgeMargin
            val overlapsDetectedTargetBall = trainingCueCandidateOverlapsDetectedTargetBall(
                cueCandidate = candidate.blob,
                targetBalls = targetBalls,
            )
            TrainingCueBallStateMath.CandidateObservation(
                id = candidate.id,
                center = candidateCenter,
                areaPx = (raw.areaPx * imageToScreenAreaScale).roundToInt(),
                boxWidthPx = raw.boxWidthPx.toDouble() * imageToScreenScale,
                boxHeightPx = raw.boxHeightPx.toDouble() * imageToScreenScale,
                estimatedRadiusPx = candidate.blob.radiusScreen,
                aspectRatio = raw.aspectRatio,
                fillRatio = raw.fillRatio,
                circularity = raw.circularity,
                effectiveAreaPx = (effective.areaPx * imageToScreenAreaScale).roundToInt(),
                effectiveBoxWidthPx = effective.boxWidthPx.toDouble() * imageToScreenScale,
                effectiveBoxHeightPx = effective.boxHeightPx.toDouble() * imageToScreenScale,
                effectiveAspectRatio = effective.aspectRatio,
                effectiveFillRatio = effective.fillRatio,
                effectiveCircularity = effective.circularity,
                insideTable = table.imageBounds.contains(candidate.blob.centerImage.x, candidate.blob.centerImage.y),
                overlapsDetectedTargetBall = overlapsDetectedTargetBall,
                distanceToLastStableCueBallPx = stableCenter?.let {
                    TrainingCueBallStateMath.distance(it, candidateCenter)
                },
                distanceToGuideOriginPx = guideOrigin?.let { distance(it, candidate.blob.centerScreen) },
                distanceToCueStickAxisPx = if (guideOrigin != null && cueAxisTarget != null) {
                    pointToLineDistance(candidate.blob.centerScreen, guideOrigin, cueAxisTarget)
                } else {
                    null
                },
                distanceToPredictionLineOriginPx = predictionOrigin?.let { distance(it, candidate.blob.centerScreen) },
                touchesGuideLine = candidate.guideMatch != null ||
                    (raw.aspectRatio >= 2.6 && max(raw.boxWidthPx, raw.boxHeightPx) >= expectedRadiusImage * 3.0),
                touchesCueStick = candidate.touchesCueStick,
                touchesTableEdge = touchesTableEdge,
                source = candidate.source,
                legacyRejectReasons = candidate.legacyRejectReasons,
            )
        }
        val frameEligible = frameContext?.let {
            it.tableVisible && !it.ballMotionDetected &&
                it.transientOverlayRatio < TRAINING_ARENA_TRANSIENT_OVERLAY_RATIO && it.powerBarVisible
        } ?: true
        val frameReview = tracker.observe(
            step = step,
            candidates = observations,
            expectedRadiusPx = expectedRadiusScreen,
            frameEligibleForConfirmation = frameEligible,
        )
        return TrainingCueBallDetectionResult(
            frameReview = frameReview,
            candidateById = runtimeCandidates.associateBy { it.id },
            rawCueBlobCount = rawComponents.size,
            expectedRadiusScreenPx = expectedRadiusScreen,
            guideOriginScreen = guideOrigin,
            predictionLineOriginScreen = predictionOrigin,
            cueStickAxisStartScreen = guideOrigin,
            cueStickAxisEndScreen = cueAxisTarget,
        )
    }

    private fun detectTrainingRawCueComponents(
        bitmap: Bitmap,
        table: LocalTableBounds,
    ): List<TrainingRawCueComponent> {
        val width = bitmap.width
        val visited = BooleanArray(width * bitmap.height)
        val components = mutableListOf<TrainingRawCueComponent>()
        for (y in table.imageBounds.top until table.imageBounds.bottom) {
            for (x in table.imageBounds.left until table.imageBounds.right) {
                val startIndex = y * width + x
                if (visited[startIndex]) continue
                if (localBallPixelKind(bitmap.getPixel(x, y)) != 1) {
                    visited[startIndex] = true
                    continue
                }
                val queue = ArrayDeque<Int>()
                val points = mutableListOf<ScreenPoint>()
                queue.add(startIndex)
                visited[startIndex] = true
                while (queue.isNotEmpty()) {
                    val index = queue.removeFirst()
                    val pointX = index % width
                    val pointY = index / width
                    points += ScreenPoint(pointX, pointY)
                    for ((nextX, nextY) in arrayOf(pointX - 1 to pointY, pointX + 1 to pointY, pointX to pointY - 1, pointX to pointY + 1)) {
                        if (nextX < table.imageBounds.left || nextX >= table.imageBounds.right ||
                            nextY < table.imageBounds.top || nextY >= table.imageBounds.bottom
                        ) continue
                        val nextIndex = nextY * width + nextX
                        if (visited[nextIndex]) continue
                        if (localBallPixelKind(bitmap.getPixel(nextX, nextY)) != 1) continue
                        visited[nextIndex] = true
                        queue.add(nextIndex)
                    }
                }
                if (points.size < TRAINING_CUE_RAW_COMPONENT_MIN_AREA) continue
                components += TrainingRawCueComponent(
                    id = "training_cue_component_${components.size}",
                    points = points,
                    metrics = trainingCueComponentMetrics(points),
                )
            }
        }
        return components
    }

    private fun extractTrainingCueCore(points: List<ScreenPoint>, expectedRadiusImage: Double): List<ScreenPoint> {
        if (points.isEmpty()) return points
        val raw = trainingCueComponentMetrics(points)
        val shouldExtract = raw.aspectRatio > 2.15 || raw.fillRatio < 0.34 ||
            max(raw.boxWidthPx, raw.boxHeightPx) > expectedRadiusImage * 3.0
        if (!shouldExtract) return points
        val searchRadius = expectedRadiusImage * 1.35
        val searchRadiusSquared = searchRadius * searchRadius
        val innerRadiusSquared = expectedRadiusImage * expectedRadiusImage * 0.58
        var bestPoint = points.first()
        var bestScore = Double.NEGATIVE_INFINITY
        for (candidate in points) {
            var localCount = 0
            var innerCount = 0
            var quadrants = 0
            var quadrantMask = 0
            for (point in points) {
                val deltaX = (point.x - candidate.x).toDouble()
                val deltaY = (point.y - candidate.y).toDouble()
                val distanceSquared = deltaX * deltaX + deltaY * deltaY
                if (distanceSquared <= searchRadiusSquared) {
                    localCount += 1
                    if (distanceSquared <= innerRadiusSquared) innerCount += 1
                    quadrantMask = quadrantMask or when {
                        deltaX >= 0 && deltaY >= 0 -> 1
                        deltaX < 0 && deltaY >= 0 -> 2
                        deltaX < 0 -> 4
                        else -> 8
                    }
                }
            }
            quadrants = Integer.bitCount(quadrantMask)
            val score = localCount + innerCount * 0.55 + quadrants * 2.0
            if (score > bestScore) {
                bestScore = score
                bestPoint = candidate
            }
        }
        return points.filter { point ->
            val deltaX = (point.x - bestPoint.x).toDouble()
            val deltaY = (point.y - bestPoint.y).toDouble()
            deltaX * deltaX + deltaY * deltaY <= searchRadiusSquared
        }
    }

    private fun trainingCueCandidateOverlapsDetectedTargetBall(
        cueCandidate: LocalBallBlob,
        targetBalls: List<LocalBallBlob>,
    ): Boolean = targetBalls.any { targetBall ->
        val cueRadius = cueCandidate.radiusImage.coerceAtLeast(1.0)
        val targetRadius = targetBall.radiusImage.coerceAtLeast(1.0)
        val markerContainmentDistance = targetRadius + cueRadius * 0.85
        distance(cueCandidate.centerImage, targetBall.centerImage) <= markerContainmentDistance
    }

    private fun trainingCueComponentMetrics(points: List<ScreenPoint>): TrainingCueComponentMetrics {
        if (points.isEmpty()) {
            return TrainingCueComponentMetrics(
                centerImage = TrainingCueBallStateMath.Point(0.0, 0.0),
                areaPx = 0,
                boxWidthPx = 0,
                boxHeightPx = 0,
                fillRatio = 0.0,
                circularity = 0.0,
                minX = 0,
                minY = 0,
                maxX = 0,
                maxY = 0,
            )
        }
        var sumX = 0L
        var sumY = 0L
        var minX = points.first().x
        var minY = points.first().y
        var maxX = points.first().x
        var maxY = points.first().y
        val pointSet = points.mapTo(hashSetOf()) { (it.y.toLong() shl 32) or (it.x.toLong() and 0xffffffffL) }
        var perimeter = 0
        for (point in points) {
            sumX += point.x
            sumY += point.y
            minX = min(minX, point.x)
            minY = min(minY, point.y)
            maxX = max(maxX, point.x)
            maxY = max(maxY, point.y)
            for ((nextX, nextY) in arrayOf(point.x - 1 to point.y, point.x + 1 to point.y, point.x to point.y - 1, point.x to point.y + 1)) {
                val key = (nextY.toLong() shl 32) or (nextX.toLong() and 0xffffffffL)
                if (key !in pointSet) perimeter += 1
            }
        }
        val boxWidth = maxX - minX + 1
        val boxHeight = maxY - minY + 1
        val area = points.size
        return TrainingCueComponentMetrics(
            centerImage = TrainingCueBallStateMath.Point(sumX.toDouble() / area, sumY.toDouble() / area),
            areaPx = area,
            boxWidthPx = boxWidth,
            boxHeightPx = boxHeight,
            fillRatio = area.toDouble() / (boxWidth * boxHeight).coerceAtLeast(1),
            circularity = if (perimeter > 0) 4.0 * Math.PI * area / (perimeter.toDouble() * perimeter) else 0.0,
            minX = minX,
            minY = minY,
            maxX = maxX,
            maxY = maxY,
        )
    }

    private fun trainingCueLegacyRejectReasons(
        metrics: TrainingCueComponentMetrics,
        bitmap: Bitmap,
    ): List<String> {
        val minSide = min(metrics.boxWidthPx, metrics.boxHeightPx)
        val maxSide = max(metrics.boxWidthPx, metrics.boxHeightPx)
        val minDimension = min(bitmap.width, bitmap.height).toDouble()
        val cueMinArea = (minDimension * minDimension * 0.00032).roundToInt().coerceIn(28, 120)
        val componentMaxSide = (minDimension * 0.11).roundToInt().coerceIn(16, 52)
        return buildList {
            if (metrics.areaPx < 12) add("legacy_component_area_below_12")
            if (metrics.boxWidthPx < 3 || metrics.boxHeightPx < 3) add("legacy_component_min_side_below_3")
            if (maxSide > componentMaxSide) add("legacy_component_max_side_above_$componentMaxSide")
            if (metrics.aspectRatio > 2.35) add("legacy_component_aspect_above_2.35")
            if (metrics.fillRatio < 0.16) add("legacy_component_fill_below_0.16")
            if (metrics.areaPx < cueMinArea) add("legacy_cue_area_below_$cueMinArea")
            if (minSide < 6) add("legacy_cue_min_side_below_6")
            if (metrics.fillRatio < 0.34) add("legacy_cue_fill_below_0.34")
        }
    }

    private fun detectTrainingCueStickAnchor(
        bitmap: Bitmap,
        cueBall: LocalBallBlob,
        targetBall: LocalBallBlob?,
    ): GuideLineDetection? {
        val targetAxisSupport = targetBall?.let {
            val deltaX = (it.centerImage.x - cueBall.centerImage.x).toDouble()
            val deltaY = (it.centerImage.y - cueBall.centerImage.y).toDouble()
            if (deltaX == 0.0 && deltaY == 0.0) {
                null
            } else {
                scoreTrainingCueStickRay(
                    bitmap = bitmap,
                    cueBall = cueBall,
                    angleRadians = atan2(deltaY, deltaX) + Math.PI,
                    source = "target_axis_cue_stick",
                )
            }
        }?.takeIf {
            TrainingCueBallStateMath.isCueRayAnchor(it.hits, it.samples, it.longestRun)
        }
        if (targetAxisSupport != null) return targetAxisSupport

        var bestSupport: GuideLineDetection? = null
        var angleDeg = 0.0
        while (angleDeg < 360.0) {
            val support = scoreTrainingCueStickRay(
                bitmap = bitmap,
                cueBall = cueBall,
                angleRadians = Math.toRadians(angleDeg),
                source = "independent_radial_cue_stick",
            )
            val currentBest = bestSupport
            if (currentBest == null || support.hitRatio > currentBest.hitRatio ||
                (support.hitRatio == currentBest.hitRatio && support.hits > currentBest.hits) ||
                (support.hitRatio == currentBest.hitRatio && support.hits == currentBest.hits && support.longestRun > currentBest.longestRun)
            ) {
                bestSupport = support
            }
            angleDeg += TRAINING_CUE_RAY_SCAN_STEP_DEG
        }
        return bestSupport?.takeIf {
            TrainingCueBallStateMath.isCueRayAnchor(it.hits, it.samples, it.longestRun)
        }
    }

    private fun scoreTrainingCueStickRay(
        bitmap: Bitmap,
        cueBall: LocalBallBlob,
        angleRadians: Double,
        source: String,
    ): GuideLineDetection {
        val startDistance = cueBall.radiusImage * 1.1
        val endDistance = max(cueBall.radiusImage * 11.0, startDistance + 24.0)
        var hits = 0
        var checked = 0
        var currentRun = 0
        var longestRun = 0
        for (index in 0 until TRAINING_CUE_RAY_SAMPLE_COUNT) {
            val distance = startDistance +
                (endDistance - startDistance) * index / (TRAINING_CUE_RAY_SAMPLE_COUNT - 1).coerceAtLeast(1).toDouble()
            val centerX = (cueBall.centerImage.x + cos(angleRadians) * distance).roundToInt()
            val centerY = (cueBall.centerImage.y + sin(angleRadians) * distance).roundToInt()
            if (centerX !in 0 until bitmap.width || centerY !in 0 until bitmap.height) continue
            checked += 1
            if (hasPixelNear(bitmap, centerX, centerY, TRAINING_CUE_RAY_PIXEL_RADIUS, ::isCueStickPixel)) {
                hits += 1
                currentRun += 1
                longestRun = max(longestRun, currentRun)
            } else {
                currentRun = 0
            }
        }
        val hitRatio = if (checked > 0) hits.toDouble() / checked else 0.0
        val handle = ScreenPoint(
            x = (cueBall.centerImage.x + cos(angleRadians) * endDistance).roundToInt().coerceIn(0, bitmap.width - 1),
            y = (cueBall.centerImage.y + sin(angleRadians) * endDistance).roundToInt().coerceIn(0, bitmap.height - 1),
        )
        return GuideLineDetection(
            angleRadians = angleRadians,
            hitRatio = hitRatio,
            hits = hits,
            samples = checked,
            handle = handle,
            longestRun = longestRun,
            source = source,
        )
    }

    private fun isCueStickPixel(pixel: Int): Boolean {
        val red = Color.red(pixel)
        val green = Color.green(pixel)
        val blue = Color.blue(pixel)
        val maximum = max(red, max(green, blue))
        val minimum = min(red, min(green, blue))
        val saturation = maximum - minimum
        val patternedGreen = green >= 92 && green > red * 1.04 && green > blue * 1.04 && saturation >= 28
        val cueBand = red >= 120 && green >= 72 && blue <= 125 && saturation >= 38
        val brightSegment = red >= 165 && green >= 165 && blue >= 145 && saturation <= 70
        return !isTableFeltPixel(pixel) && (patternedGreen || cueBand || brightSegment)
    }

    private fun pointToLineDistance(point: ScreenPoint, lineStart: ScreenPoint, lineEnd: ScreenPoint): Double {
        val deltaX = (lineEnd.x - lineStart.x).toDouble()
        val deltaY = (lineEnd.y - lineStart.y).toDouble()
        val denominator = sqrt(deltaX * deltaX + deltaY * deltaY)
        if (denominator <= 0.0) return distance(point, lineStart)
        return abs(deltaY * point.x - deltaX * point.y + lineEnd.x.toDouble() * lineStart.y - lineEnd.y.toDouble() * lineStart.x) / denominator
    }

    private fun medianValue(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2.0
    }

    private fun attachTrainingArenaFrameContext(
        decision: JsonObject,
        context: TrainingArenaFrameContext?,
    ) {
        if (context == null) return
        decision.addProperty("trainingTableVisible", context.tableVisible)
        decision.addProperty("trainingTableStable", context.tableStable)
        decision.addProperty("trainingBallMotionDetected", context.ballMotionDetected)
        decision.addProperty("trainingPowerBarVisible", context.powerBarVisible)
        decision.addProperty("trainingStableActionableFrame", context.stableActionableFrame)
        decision.addProperty("trainingTransientOverlayRatio", roundMetric(context.transientOverlayRatio, 4))
        context.frameChangeRatio?.let { decision.addProperty("trainingFrameChangeRatio", roundMetric(it, 5)) }
    }

    private fun attachTrainingCueBallDiagnostics(
        decision: JsonObject,
        detection: TrainingCueBallDetectionResult,
    ) {
        val review = detection.frameReview
        val state = review.state
        val rejectReasonCounts = linkedMapOf<String, Int>()
        review.candidateReviews.flatMap { it.rejectReasons }.forEach { reason ->
            rejectReasonCounts[reason] = (rejectReasonCounts[reason] ?: 0) + 1
        }
        decision.addProperty("rawCueBlobCount", detection.rawCueBlobCount)
        decision.addProperty("cueCandidateCount", review.candidateReviews.size)
        decision.addProperty("validCueCandidateCount", review.candidateReviews.count { it.valid })
        review.selectedCueCandidateId?.let { decision.addProperty("selectedCueCandidateId", it) }
        decision.addProperty("stableCueBallVisible", review.currentFrameConfirmed)
        decision.addProperty("trainingCueBallConfirmed", review.currentFrameConfirmed)
        decision.addProperty("cueBallVisible", review.currentFrameConfirmed)
        decision.addProperty("cueBallDetectionStatus", review.detectionStatus)
        decision.add("cueBallRejectReasonCounts", GSON.toJsonTree(rejectReasonCounts))
        decision.addProperty("cueBallDetectionConfidence", roundMetric(review.detectionConfidence, 4))
        decision.addProperty("trainingCueExpectedRadiusPx", roundMetric(detection.expectedRadiusScreenPx, 3))
        decision.addProperty("trainingCueBallPending", review.detectionStatus == "cue_ball_pending_confirmation")
        decision.addProperty(
            "trainingCuePerceptionFailure",
            review.detectionStatus in setOf("cue_ball_not_found", "stable_cue_ball_reacquire_wait", "stable_cue_ball_track_lost"),
        )
        decision.addProperty("trainingCueBallTrackLost", review.detectionStatus == "stable_cue_ball_track_lost")
        decision.addProperty("trainingCuePerceptionResetRequested", review.perceptionStateResetRequired)
        if (!review.currentFrameConfirmed) {
            decision.addProperty("aimControlTrainable", false)
            decision.addProperty("candidateSelectionTrainable", false)
        }
        state.stableCueBallCenter?.let {
            decision.add("stableCueBallCenter", GSON.toJsonTree(mapOf("x" to it.x, "y" to it.y)))
        }
        state.stableCueBallRadius?.let { decision.addProperty("stableCueBallRadius", roundMetric(it, 3)) }
        decision.addProperty("stableCueBallConfidence", roundMetric(state.stableCueBallConfidence, 4))
        decision.addProperty("stableCueBallTrackAge", state.stableCueBallTrackAge)
        state.stableCueBallLastSeenStep?.let { decision.addProperty("stableCueBallLastSeenStep", it) }
        decision.addProperty("stableCueBallMissingFrameCount", state.stableCueBallMissingFrameCount)
        state.stableCueBallSource?.let { decision.addProperty("stableCueBallSource", it) }
        state.stableCueBallPendingCenter?.let {
            decision.add("stableCueBallPendingCenter", GSON.toJsonTree(mapOf("x" to it.x, "y" to it.y)))
        }
        state.stableCueBallPendingRadius?.let { decision.addProperty("stableCueBallPendingRadius", roundMetric(it, 3)) }
        detection.guideOriginScreen?.let {
            decision.add("trainingCueGuideOrigin", GSON.toJsonTree(mapOf("x" to it.x, "y" to it.y)))
        }
        detection.predictionLineOriginScreen?.let {
            decision.add("trainingPredictionLineOrigin", GSON.toJsonTree(mapOf("x" to it.x, "y" to it.y)))
        }
        decision.add("trainingCueBallCandidates", GSON.toJsonTree(review.candidateReviews.map { candidateReview ->
            val observation = candidateReview.observation
            val runtime = detection.candidateById[observation.id]
            val raw = runtime?.rawComponent?.metrics
            val effective = runtime?.effectiveMetrics
            mapOf(
                "candidateId" to observation.id,
                "centerX" to observation.center.x,
                "centerY" to observation.center.y,
                "centerImageX" to raw?.centerImage?.x,
                "centerImageY" to raw?.centerImage?.y,
                "areaPx" to raw?.areaPx,
                "areaScreenPx" to observation.areaPx,
                "boxWidthPx" to raw?.boxWidthPx,
                "boxHeightPx" to raw?.boxHeightPx,
                "minSidePx" to raw?.let { min(it.boxWidthPx, it.boxHeightPx) },
                "maxSidePx" to raw?.let { max(it.boxWidthPx, it.boxHeightPx) },
                "estimatedRadiusPx" to observation.estimatedRadiusPx,
                "aspectRatio" to observation.aspectRatio,
                "fillRatio" to observation.fillRatio,
                "circularity" to observation.circularity,
                "effectiveAreaPx" to effective?.areaPx,
                "effectiveAreaScreenPx" to observation.effectiveAreaPx,
                "effectiveBoxWidthPx" to effective?.boxWidthPx,
                "effectiveBoxHeightPx" to effective?.boxHeightPx,
                "effectiveAspectRatio" to observation.effectiveAspectRatio,
                "effectiveFillRatio" to observation.effectiveFillRatio,
                "effectiveCircularity" to observation.effectiveCircularity,
                "insideTable" to observation.insideTable,
                "overlapsDetectedTargetBall" to observation.overlapsDetectedTargetBall,
                "distanceToLastStableCueBallPx" to observation.distanceToLastStableCueBallPx,
                "distanceToGuideOriginPx" to observation.distanceToGuideOriginPx,
                "distanceToCueStickAxisPx" to observation.distanceToCueStickAxisPx,
                "distanceToPredictionLineOriginPx" to observation.distanceToPredictionLineOriginPx,
                "touchesGuideLine" to observation.touchesGuideLine,
                "touchesCueStick" to observation.touchesCueStick,
                "cueStickAnchor" to runtime?.cueStickAnchor?.toMap(),
                "touchesTableEdge" to observation.touchesTableEdge,
                "cueCandidateScore" to roundMetric(candidateReview.cueCandidateScore, 4),
                "rejectReasons" to candidateReview.rejectReasons,
                "legacyRejectReasons" to observation.legacyRejectReasons,
                "source" to observation.source,
                "selectedAsRawCueCandidate" to (review.selectedCueCandidateId == observation.id),
                "selectedAsStableCueBall" to (review.selectedStableCueBallCandidateId == observation.id),
            )
        }))
    }

    private fun attachTrainingGreenTargetRecoveryDiagnostics(
        decision: JsonObject,
        recovery: TrainingGreenTargetRecoveryResult,
        screenW: Int,
        screenH: Int,
    ) {
        decision.addProperty("trainingGreenTargetRecoveryEnabled", recovery.predominantlyBlueTable)
        decision.addProperty(
            "trainingGreenTargetRecoveryBlueFeltRatio",
            roundMetric(recovery.blueFeltPixelCount.toDouble() / recovery.tablePixelCount.coerceAtLeast(1), 4),
        )
        decision.addProperty(
            "trainingGreenTargetRecoveryGreenOnlyRatio",
            roundMetric(recovery.greenOnlyPixelCount.toDouble() / recovery.tablePixelCount.coerceAtLeast(1), 4),
        )
        decision.addProperty("trainingGreenTargetRecoveryComponentCount", recovery.components.size)
        decision.addProperty("trainingGreenTargetRecoveredCount", recovery.recoveredBlobs.size)
        decision.add(
            "trainingGreenTargetRecoveredCenters",
            GSON.toJsonTree(recovery.recoveredBlobs.map { blob -> blob.centerScreen.toRelativeMap(screenW, screenH) }),
        )
        decision.add("trainingGreenTargetRecoveryComponents", GSON.toJsonTree(recovery.components.map { component ->
            mapOf(
                "centerImageX" to component.centerImage.x,
                "centerImageY" to component.centerImage.y,
                "centerScreenX" to component.centerScreen.x,
                "centerScreenY" to component.centerScreen.y,
                "areaPx" to component.areaPx,
                "boxWidthPx" to component.boxWidthPx,
                "boxHeightPx" to component.boxHeightPx,
                "fillRatio" to roundMetric(component.fillRatio, 3),
                "minSidePx" to component.review.minSidePx,
                "maxSidePx" to component.review.maxSidePx,
                "maxAllowedSidePx" to component.review.maxAllowedSidePx,
                "aspectRatio" to roundMetric(component.review.aspectRatio, 3),
                "recovered" to component.recovered,
                "rejectReason" to component.rejectReason,
            )
        }))
    }

    private fun detectTrainingGreenTargetRecovery(
        bitmap: Bitmap,
        table: LocalTableBounds,
        screenW: Int,
        screenH: Int,
        existingBlobs: List<LocalBallBlob>,
    ): TrainingGreenTargetRecoveryResult {
        val width = bitmap.width
        val height = bitmap.height
        val left = table.imageBounds.left.coerceIn(0, width - 1)
        val top = table.imageBounds.top.coerceIn(0, height - 1)
        val right = table.imageBounds.right.coerceIn(left + 1, width)
        val bottom = table.imageBounds.bottom.coerceIn(top + 1, height)
        val tablePixelCount = (right - left) * (bottom - top)
        var blueFeltPixelCount = 0
        var greenOnlyPixelCount = 0
        for (y in top until bottom) {
            for (x in left until right) {
                val pixel = bitmap.getPixel(x, y)
                if (isBlueFeltPixel(pixel)) blueFeltPixelCount += 1
                if (isTrainingGreenTargetPixel(pixel)) greenOnlyPixelCount += 1
            }
        }
        val predominantlyBlueTable = TrainingGreenTargetRecoveryMath.isPredominantlyBlueTable(
            blueFeltPixelCount = blueFeltPixelCount,
            greenOnlyPixelCount = greenOnlyPixelCount,
            tablePixelCount = tablePixelCount,
        )
        if (!predominantlyBlueTable) {
            return TrainingGreenTargetRecoveryResult(
                predominantlyBlueTable = false,
                blueFeltPixelCount = blueFeltPixelCount,
                greenOnlyPixelCount = greenOnlyPixelCount,
                tablePixelCount = tablePixelCount,
                recoveredBlobs = emptyList(),
                components = emptyList(),
            )
        }

        val visited = BooleanArray(width * height)
        val existingTargetBlobs = existingBlobs.filter { it.kind == "target" }
        val recoveredBlobs = mutableListOf<LocalBallBlob>()
        val components = mutableListOf<TrainingGreenTargetRecoveryComponent>()
        for (startY in top until bottom) {
            for (startX in left until right) {
                val startIndex = startY * width + startX
                if (visited[startIndex]) continue
                if (!isTrainingGreenTargetPixel(bitmap.getPixel(startX, startY))) {
                    visited[startIndex] = true
                    continue
                }
                val queue = ArrayDeque<Int>()
                queue.add(startIndex)
                visited[startIndex] = true
                var area = 0
                var sumX = 0L
                var sumY = 0L
                var minX = startX
                var minY = startY
                var maxX = startX
                var maxY = startY
                while (!queue.isEmpty()) {
                    val index = queue.removeFirst()
                    val x = index % width
                    val y = index / width
                    area += 1
                    sumX += x.toLong()
                    sumY += y.toLong()
                    minX = min(minX, x)
                    minY = min(minY, y)
                    maxX = max(maxX, x)
                    maxY = max(maxY, y)
                    for ((nextX, nextY) in arrayOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) {
                        if (nextX < left || nextX >= right || nextY < top || nextY >= bottom) continue
                        val nextIndex = nextY * width + nextX
                        if (visited[nextIndex]) continue
                        if (!isTrainingGreenTargetPixel(bitmap.getPixel(nextX, nextY))) continue
                        visited[nextIndex] = true
                        queue.add(nextIndex)
                    }
                }
                val boxWidth = maxX - minX + 1
                val boxHeight = maxY - minY + 1
                val fillRatio = area.toDouble() / (boxWidth * boxHeight).coerceAtLeast(1)
                val centerImage = ScreenPoint(
                    x = (sumX.toDouble() / area.coerceAtLeast(1)).roundToInt().coerceIn(0, width - 1),
                    y = (sumY.toDouble() / area.coerceAtLeast(1)).roundToInt().coerceIn(0, height - 1),
                )
                val centerScreen = ScreenPoint(
                    x = imageXToScreen(centerImage.x, width, screenW),
                    y = imageYToScreen(centerImage.y, height, screenH),
                )
                val radiusImage = max(boxWidth, boxHeight).toDouble() / 2.0
                val radiusScreen = radiusImage * ((screenW.toDouble() / width) + (screenH.toDouble() / height)) / 2.0
                val review = TrainingGreenTargetRecoveryMath.reviewComponent(
                    areaPx = area,
                    boxWidthPx = boxWidth,
                    boxHeightPx = boxHeight,
                    fillRatio = fillRatio,
                    tableHeightPx = bottom - top,
                )
                val duplicateExistingTarget = review.accepted && existingTargetBlobs.any { existing ->
                    TrainingGreenTargetRecoveryMath.isDuplicateOfExistingBall(
                        candidateCenterX = centerImage.x.toDouble(),
                        candidateCenterY = centerImage.y.toDouble(),
                        candidateRadiusPx = radiusImage,
                        existingCenterX = existing.centerImage.x.toDouble(),
                        existingCenterY = existing.centerImage.y.toDouble(),
                        existingRadiusPx = existing.radiusImage,
                    )
                }
                val rejectReason = review.rejectReason ?: if (duplicateExistingTarget) "duplicate_existing_target" else null
                val recovered = rejectReason == null
                if (recovered) {
                    recoveredBlobs.add(
                        LocalBallBlob(
                            centerImage = centerImage,
                            centerScreen = centerScreen,
                            radiusImage = radiusImage,
                            radiusScreen = radiusScreen,
                            area = area,
                            boxWidth = boxWidth,
                            boxHeight = boxHeight,
                            fillRatio = fillRatio,
                            kind = "target",
                            source = "training_green_target_recovery",
                        ),
                    )
                }
                components.add(
                    TrainingGreenTargetRecoveryComponent(
                        centerImage = centerImage,
                        centerScreen = centerScreen,
                        areaPx = area,
                        boxWidthPx = boxWidth,
                        boxHeightPx = boxHeight,
                        fillRatio = fillRatio,
                        review = review,
                        recovered = recovered,
                        rejectReason = rejectReason,
                    ),
                )
            }
        }
        return TrainingGreenTargetRecoveryResult(
            predominantlyBlueTable = true,
            blueFeltPixelCount = blueFeltPixelCount,
            greenOnlyPixelCount = greenOnlyPixelCount,
            tablePixelCount = tablePixelCount,
            recoveredBlobs = recoveredBlobs,
            components = components,
        )
    }

    private fun detectLocalBallBlobs(bitmap: Bitmap, table: LocalTableBounds, screenW: Int, screenH: Int): List<LocalBallBlob> {
        val width = bitmap.width
        val height = bitmap.height
        val visited = BooleanArray(width * height)
        val blobs = mutableListOf<LocalBallBlob>()
        val left = table.imageBounds.left.coerceIn(0, width - 1)
        val top = table.imageBounds.top.coerceIn(0, height - 1)
        val right = table.imageBounds.right.coerceIn(left + 1, width)
        val bottom = table.imageBounds.bottom.coerceIn(top + 1, height)
        for (y in top until bottom) {
            for (x in left until right) {
                val index = y * width + x
                if (visited[index]) continue
                val kind = localBallPixelKind(bitmap.getPixel(x, y))
                if (kind == 0) {
                    visited[index] = true
                    continue
                }
                localBallBlobFromComponent(bitmap, x, y, kind, visited, table, screenW, screenH)?.let { blobs.add(it) }
            }
        }
        return blobs
    }

    private fun detectLocalBallCountObservation(bitmap: Bitmap, screenW: Int, screenH: Int): LocalBallCountObservation? {
        val table = detectLocalTableBounds(bitmap, screenW, screenH) ?: return null
        val blobs = detectLocalBallBlobs(bitmap, table, screenW, screenH)
        val cueBlobs = blobs.filter { it.kind == "cue" }
        val primaryCueBlob = cueBlobs
            .maxByOrNull { it.area }
            ?.takeIf { isLikelyCueBallBlob(it, bitmap) }
        val rawTargetBlobs = blobs.filter { it.kind == "target" }
        val mergedTargets = primaryCueBlob?.let { localTargetBallBlobs(blobs, it) }
            ?: mergeNearbyTargetBallBlobs(rawTargetBlobs)
        val countableTargets = mergedTargets.filter { isLikelyCountableTargetBallBlob(it, primaryCueBlob) }
        val visualObjectBallCount = countableTargets.size
        val hudObjectBallCount = detectHudTargetBallCount(bitmap)
        val (objectBallCount, objectBallCountSourceDetail) = fuseLocalObjectBallCount(
            visualObjectBallCount = visualObjectBallCount,
            hudObjectBallCount = hudObjectBallCount,
            rawMergedTargetCount = mergedTargets.size,
        )
        val cueBallVisible = primaryCueBlob != null
        val confidence = when {
            objectBallCountSourceDetail == "visual_hud_close_max" -> 0.88
            objectBallCountSourceDetail.startsWith("visual_") -> 0.82
            hudObjectBallCount != null -> 0.72
            table.greenRatio < 0.18 -> 0.35
            countableTargets.isEmpty() && !cueBallVisible -> 0.4
            rawTargetBlobs.size >= countableTargets.size && countableTargets.size <= 15 -> 0.82
            else -> 0.65
        }
        return LocalBallCountObservation(
            tableObjectBallCount = objectBallCount,
            tableTotalBallCount = objectBallCount + if (cueBallVisible) CUE_BALL_VISIBLE_COUNT else 0,
            cueBallVisible = cueBallVisible,
            cueBallCount = if (cueBallVisible) CUE_BALL_VISIBLE_COUNT else 0,
            hudObjectBallCount = hudObjectBallCount,
            rawTargetBlobCount = rawTargetBlobs.size,
            visualObjectBallCount = visualObjectBallCount,
            rawCueBlobCount = cueBlobs.size,
            objectBallCountSourceDetail = objectBallCountSourceDetail,
            mergedTargetCenters = countableTargets.map { it.centerScreen },
            tableGreenRatio = table.greenRatio,
            confidence = roundMetric(confidence, 2),
        )
    }

    private fun isLikelyCueBallBlob(blob: LocalBallBlob, bitmap: Bitmap): Boolean {
        val minSide = min(blob.boxWidth, blob.boxHeight)
        val minDimension = min(bitmap.width, bitmap.height).toDouble()
        val minArea = (minDimension * minDimension * 0.00032).roundToInt().coerceIn(28, 120)
        return blob.area >= minArea &&
            minSide >= 6 &&
            blob.fillRatio >= 0.34
    }

    private fun selectLocalCueBall(
        bitmap: Bitmap,
        blobs: List<LocalBallBlob>,
        screenW: Int,
        screenH: Int,
    ): LocalBallBlob? {
        val candidates = blobs
            .filter { it.kind == "cue" && isLikelyCueBallBlob(it, bitmap) }
            .sortedByDescending { it.area }
            .take(4)
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        val maxArea = candidates.maxOf { it.area }.coerceAtLeast(1).toDouble()
        var bestCandidate = candidates.first()
        var bestScore = Double.NEGATIVE_INFINITY
        for (candidate in candidates) {
            val targetBalls = localTargetBallBlobs(blobs, candidate)
                .sortedBy { distance(it.centerScreen, candidate.centerScreen) }
                .take(LOCAL_GEOMETRY_MAX_TARGET_BALLS)
            val guideMatch = detectTrainingArenaCurrentTargetGuideMatch(
                bitmap = bitmap,
                cueBall = candidate,
                targetBalls = targetBalls,
                screenW = screenW,
                screenH = screenH,
            )
            val areaScore = candidate.area / maxArea
            val guideScore = guideMatch?.let {
                it.score +
                    it.guide.hitRatio * 0.35 +
                    min(it.guide.longestRun, 12).toDouble() / 12.0 * 0.12
            } ?: 0.0
            val score = guideScore + areaScore * 0.08
            if (score > bestScore) {
                bestScore = score
                bestCandidate = candidate
            }
        }
        return bestCandidate
    }

    private fun localTargetBallBlobs(
        blobs: List<LocalBallBlob>,
        cueBall: LocalBallBlob,
    ): List<LocalBallBlob> = mergeNearbyTargetBallBlobs(
        blobs.filter { blob ->
            if (blob === cueBall) return@filter false
            val cueExclusionRadius = max(cueBall.radiusScreen, blob.radiusScreen).coerceAtLeast(6.0) * 2.2
            distance(blob.centerScreen, cueBall.centerScreen) > cueExclusionRadius
        }
    )

    private fun isLikelyCountableTargetBallBlob(blob: LocalBallBlob, primaryCueBlob: LocalBallBlob?): Boolean {
        val minSide = min(blob.boxWidth, blob.boxHeight)
        if (blob.area < 12 || minSide < 3 || blob.fillRatio < 0.24) return false
        if (primaryCueBlob != null) {
            val cueExclusionRadius = max(primaryCueBlob.radiusScreen, blob.radiusScreen).coerceAtLeast(6.0) * 2.25
            if (distance(blob.centerScreen, primaryCueBlob.centerScreen) <= cueExclusionRadius) return false
        }
        return true
    }

    private fun fuseLocalObjectBallCount(
        visualObjectBallCount: Int,
        hudObjectBallCount: Int?,
        rawMergedTargetCount: Int,
    ): Pair<Int, String> {
        val visualCount = visualObjectBallCount.takeIf { it > 0 }?.coerceIn(0, LOCAL_GEOMETRY_MAX_TARGET_BALLS)
        val hudCount = hudObjectBallCount?.coerceIn(0, LOCAL_GEOMETRY_MAX_TARGET_BALLS)
        val rawCount = rawMergedTargetCount.takeIf { it > 0 }?.coerceIn(0, LOCAL_GEOMETRY_MAX_TARGET_BALLS)
        return when {
            visualCount != null && hudCount != null && hudCount < visualCount - 1 &&
                rawCount != null && rawCount in (visualCount + 1)..(visualCount + 2) -> rawCount to "raw_blob_rescued_hud_low"
            visualCount != null && hudCount != null && hudCount < visualCount - 1 -> visualCount to "visual_hud_low_rejected"
            visualCount != null && hudCount != null && hudCount > visualCount + 1 -> visualCount to "visual_hud_high_rejected"
            visualCount != null && hudCount != null -> max(visualCount, hudCount) to "visual_hud_close_max"
            visualCount != null -> visualCount to "visual_only"
            hudCount != null -> hudCount to "hud_only"
            rawCount != null -> rawCount to "raw_blob_fallback"
            else -> 0 to "missing"
        }
    }

    private fun isChallengeBallCountReliableForPot(
        observation: LocalBallCountObservation?,
        ballCountSource: String,
        objectBallCount: Int,
        challengeTargetBalls: Int,
    ): Boolean {
        if (objectBallCount !in 0..challengeTargetBalls) return false
        val detail = observation?.objectBallCountSourceDetail.orEmpty()
        val source = ballCountSource.lowercase(Locale.ROOT)
        val hasAgreeingHud = observation?.hudObjectBallCount == objectBallCount
        val visualClose = observation?.let { abs(it.visualObjectBallCount - objectBallCount) <= 1 } == true
        return when {
            detail == "visual_hud_close_max" && hasAgreeingHud -> true
            detail == "raw_blob_rescued_hud_low" && observation?.rawTargetBlobCount == objectBallCount -> true
            detail == "hud_only" && hasAgreeingHud -> true
            source.contains("visual_hud_close_max") && hasAgreeingHud && visualClose -> true
            else -> false
        }
    }

    private fun detectHudTargetBallCount(bitmap: Bitmap): Int? {
        val width = bitmap.width
        val height = bitmap.height
        val left = (width * 0.18).roundToInt().coerceIn(0, width - 1)
        val right = (width * 0.56).roundToInt().coerceIn(left + 1, width)
        val top = (height * 0.02).roundToInt().coerceIn(0, height - 1)
        val bottom = (height * 0.12).roundToInt().coerceIn(top + 1, height)
        val visited = BooleanArray(width * height)
        val components = mutableListOf<HudTargetIconComponent>()
        for (y in top until bottom) {
            for (x in left until right) {
                val index = y * width + x
                if (visited[index]) continue
                if (!isHudTargetBallPixel(bitmap.getPixel(x, y))) {
                    visited[index] = true
                    continue
                }
                val component = hudColorComponent(bitmap, x, y, visited, left, top, right, bottom) ?: continue
                components += component
            }
        }
        val plausible = components
            .filter { component ->
                val maxSide = max(component.width, component.height)
                val minSide = min(component.width, component.height).coerceAtLeast(1)
                val aspect = maxSide.toDouble() / minSide
                component.area >= 45 &&
                    component.width in 8..22 &&
                    component.height in 8..22 &&
                    aspect <= 1.65 &&
                    component.centerY >= top + 3 &&
                    component.centerY <= bottom - 3
            }
            .sortedBy { it.centerX }
        val mergedCenters = mutableListOf<Double>()
        for (component in plausible) {
            val previous = mergedCenters.lastOrNull()
            if (previous == null || abs(component.centerX - previous) > 15.0) {
                mergedCenters += component.centerX
            } else {
                mergedCenters[mergedCenters.lastIndex] = (previous + component.centerX) / 2.0
            }
        }
        return mergedCenters.size.takeIf { it in 1..15 }
    }

    private fun hudColorComponent(
        bitmap: Bitmap,
        startX: Int,
        startY: Int,
        visited: BooleanArray,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ): HudTargetIconComponent? {
        val width = bitmap.width
        val queue = ArrayDeque<Int>()
        queue.add(startY * width + startX)
        visited[startY * width + startX] = true
        var area = 0
        var sumX = 0L
        var sumY = 0L
        var minX = startX
        var minY = startY
        var maxX = startX
        var maxY = startY
        while (!queue.isEmpty()) {
            val index = queue.removeFirst()
            val x = index % width
            val y = index / width
            area += 1
            sumX += x.toLong()
            sumY += y.toLong()
            minX = min(minX, x)
            minY = min(minY, y)
            maxX = max(maxX, x)
            maxY = max(maxY, y)
            for ((nextX, nextY) in arrayOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) {
                if (nextX < left || nextX >= right || nextY < top || nextY >= bottom) continue
                val nextIndex = nextY * width + nextX
                if (visited[nextIndex]) continue
                if (!isHudTargetBallPixel(bitmap.getPixel(nextX, nextY))) continue
                visited[nextIndex] = true
                queue.add(nextIndex)
            }
        }
        val boxW = maxX - minX + 1
        val boxH = maxY - minY + 1
        val maxSide = (min(bitmap.width, bitmap.height) * 0.055).roundToInt().coerceIn(10, 24)
        if (area < 12 || boxW < 4 || boxH < 4 || boxW > maxSide || boxH > maxSide) return null
        val aspect = max(boxW, boxH).toDouble() / min(boxW, boxH).coerceAtLeast(1)
        val fill = area.toDouble() / (boxW * boxH).coerceAtLeast(1)
        if (aspect > 1.7 || fill < 0.22) return null
        return HudTargetIconComponent(
            centerX = sumX.toDouble() / area.coerceAtLeast(1),
            centerY = sumY.toDouble() / area.coerceAtLeast(1),
            area = area,
            width = boxW,
            height = boxH,
        )
    }

    private fun isHudTargetBallPixel(pixel: Int): Boolean {
        val red = Color.red(pixel)
        val green = Color.green(pixel)
        val blue = Color.blue(pixel)
        val maxChannel = max(red, max(green, blue))
        val minChannel = min(red, min(green, blue))
        val saturation = maxChannel - minChannel
        return maxChannel >= 80 && saturation >= 42
    }

    private fun mergeNearbyTargetBallBlobs(targetBlobs: List<LocalBallBlob>): List<LocalBallBlob> {
        val merged = mutableListOf<LocalBallBlob>()
        for (blob in targetBlobs.sortedByDescending { it.area }) {
            val duplicate = merged.any { existing ->
                val mergeDistance = max(existing.radiusScreen, blob.radiusScreen).coerceAtLeast(8.0) * 2.4
                distance(existing.centerScreen, blob.centerScreen) <= mergeDistance
            }
            if (!duplicate) merged.add(blob)
        }
        return merged
    }

    private fun localBallBlobFromComponent(
        bitmap: Bitmap,
        startX: Int,
        startY: Int,
        kind: Int,
        visited: BooleanArray,
        table: LocalTableBounds,
        screenW: Int,
        screenH: Int,
    ): LocalBallBlob? {
        val width = bitmap.width
        val queue = ArrayDeque<Int>()
        queue.add(startY * width + startX)
        visited[startY * width + startX] = true
        var area = 0
        var sumX = 0L
        var sumY = 0L
        var minX = startX
        var minY = startY
        var maxX = startX
        var maxY = startY
        while (!queue.isEmpty()) {
            val index = queue.removeFirst()
            val x = index % width
            val y = index / width
            area += 1
            sumX += x.toLong()
            sumY += y.toLong()
            minX = min(minX, x)
            minY = min(minY, y)
            maxX = max(maxX, x)
            maxY = max(maxY, y)
            for ((nextX, nextY) in arrayOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) {
                if (nextX < table.imageBounds.left || nextX >= table.imageBounds.right || nextY < table.imageBounds.top || nextY >= table.imageBounds.bottom) continue
                val nextIndex = nextY * width + nextX
                if (visited[nextIndex]) continue
                if (localBallPixelKind(bitmap.getPixel(nextX, nextY)) != kind) continue
                visited[nextIndex] = true
                queue.add(nextIndex)
            }
        }
        val boxW = maxX - minX + 1
        val boxH = maxY - minY + 1
        val minArea = if (kind == 1) 12 else 8
        val maxSide = (min(bitmap.width, bitmap.height) * 0.11).roundToInt().coerceIn(16, 52)
        if (area < minArea || boxW < 3 || boxH < 3 || boxW > maxSide || boxH > maxSide) return null
        val aspect = max(boxW, boxH).toDouble() / min(boxW, boxH).coerceAtLeast(1)
        val fill = area.toDouble() / (boxW * boxH).coerceAtLeast(1)
        if (aspect > 2.35 || fill < 0.16) return null
        val centerImage = ScreenPoint(
            x = (sumX.toDouble() / area).roundToInt().coerceIn(0, bitmap.width - 1),
            y = (sumY.toDouble() / area).roundToInt().coerceIn(0, bitmap.height - 1),
        )
        val centerScreen = ScreenPoint(
            x = imageXToScreen(centerImage.x, bitmap.width, screenW),
            y = imageYToScreen(centerImage.y, bitmap.height, screenH),
        )
        val radiusImage = max(boxW, boxH).toDouble() / 2.0
        val radiusScreen = radiusImage * ((screenW.toDouble() / bitmap.width) + (screenH.toDouble() / bitmap.height)) / 2.0
        return LocalBallBlob(
            centerImage = centerImage,
            centerScreen = centerScreen,
            radiusImage = radiusImage,
            radiusScreen = radiusScreen,
            area = area,
            boxWidth = boxW,
            boxHeight = boxH,
            fillRatio = fill,
            kind = if (kind == 1) "cue" else "target",
        )
    }

    private fun generateLocalShotCandidates(
        table: LocalTableBounds,
        cueBall: LocalBallBlob,
        targetBalls: List<LocalBallBlob>,
        allBalls: List<LocalBallBlob>,
        stableTrainingTargetBalls: List<LocalBallBlob> = emptyList(),
        singleBallPredictionOnly: Boolean = false,
        gameMode: String,
        screenW: Int,
        screenH: Int,
        policy: JsonObject? = null,
    ): List<ShotCandidate> {
        val minBallRadius = min(screenW, screenH) * GEOMETRY_AIM_BALL_RADIUS_RATIO * 0.55
        val maxBallRadius = min(screenW, screenH) * GEOMETRY_AIM_BALL_RADIUS_RATIO * 1.8
        val detectedCueBallRadius = cueBall.radiusScreen.coerceIn(minBallRadius, maxBallRadius)
        val trainingArenaMode = TrainingCandidateGeometryMath.appliesTo(gameMode)
        val ballRadius = if (trainingArenaMode) {
            val targetRadius = TrainingCandidateGeometryMath.robustBallRadius(
                detectedRadii = stableTrainingTargetBalls.map { it.radiusScreen },
                fallbackRadius = detectedCueBallRadius,
                minRadius = minBallRadius,
                maxRadius = maxBallRadius,
            )
            if (stableTrainingTargetBalls.size == 1) {
                TrainingCandidateGeometryMath.singleTargetTrainingBallRadius(
                    targetRadius = targetRadius,
                    cueRadius = detectedCueBallRadius,
                    minRadius = minBallRadius,
                    maxRadius = maxBallRadius,
                )
            } else {
                targetRadius
            }
        } else {
            detectedCueBallRadius
        }
        val trainingObstacles = stableTrainingTargetBalls.mapIndexed { obstacleIndex, obstacle ->
            TrainingCandidateGeometryMath.Obstacle(
                id = "stable_target_${obstacleIndex + 1}",
                center = TrainingCandidateGeometryMath.Point(
                    x = obstacle.centerScreen.x.toDouble(),
                    y = obstacle.centerScreen.y.toDouble(),
                ),
            )
        }
        val trainingTableBounds = TrainingCandidateGeometryMath.Bounds(
            left = table.screenBounds.left.toDouble(),
            top = table.screenBounds.top.toDouble(),
            right = table.screenBounds.right.toDouble(),
            bottom = table.screenBounds.bottom.toDouble(),
        )
        val pocketCaptureBounds = TrainingSafePocketMath.Bounds(
            left = table.screenBounds.left.toDouble(),
            top = table.screenBounds.top.toDouble(),
            right = table.screenBounds.right.toDouble(),
            bottom = table.screenBounds.bottom.toDouble(),
        )
        val pockets = localPockets(table.screenBounds, screenW, screenH)
        val candidates = mutableListOf<ShotCandidate>()
        var index = 0
        for ((ballIndex, target) in targetBalls.withIndex()) {
            for (pocket in pockets) {
                val targetBallCenter = target.centerScreen
                val targetPocketCenter = pocket.center
                val pocketCapturePlan = if (singleBallPredictionOnly) {
                    null
                } else {
                    TrainingSafePocketMath.planCapture(
                        targetBall = TrainingSafePocketMath.Point(targetBallCenter.x.toDouble(), targetBallCenter.y.toDouble()),
                        targetPocket = TrainingSafePocketMath.Point(targetPocketCenter.x.toDouble(), targetPocketCenter.y.toDouble()),
                        tableBounds = pocketCaptureBounds,
                        ballRadiusPx = ballRadius,
                        outwardAimRadiusMultiplier = GEOMETRY_AIM_POCKET_CAPTURE_OUTWARD_RADIUS_MULTIPLIER,
                        pocketOpeningRadiusMultiplier = GEOMETRY_AIM_POCKET_OPENING_RADIUS_MULTIPLIER,
                        cushionClearanceRadiusMultiplier = GEOMETRY_AIM_POCKET_CLEARANCE_RADIUS_MULTIPLIER,
                        minClearanceRadiusMultiplier = GEOMETRY_AIM_POCKET_MIN_CLEARANCE_RADIUS_MULTIPLIER,
                        middlePocketOutwardAimRadiusMultiplier = GEOMETRY_AIM_MIDDLE_POCKET_CAPTURE_OUTWARD_RADIUS_MULTIPLIER,
                    )
                }
                val safeTargetPocketPoint = if (
                    singleBallPredictionOnly &&
                    (pocket.name == "top_middle" || pocket.name == "bottom_middle")
                ) {
                    TrainingSafePocketMath.Point(
                        x = targetPocketCenter.x.toDouble(),
                        y = targetPocketCenter.y.toDouble(),
                    )
                } else if (singleBallPredictionOnly) {
                    TrainingSafePocketMath.directVirtualPocketAimPoint(
                        targetBall = TrainingSafePocketMath.Point(targetBallCenter.x.toDouble(), targetBallCenter.y.toDouble()),
                        targetPocket = TrainingSafePocketMath.Point(targetPocketCenter.x.toDouble(), targetPocketCenter.y.toDouble()),
                        tableBounds = pocketCaptureBounds,
                        ballRadiusPx = ballRadius,
                        outwardAimRadiusMultiplier = GEOMETRY_AIM_POCKET_CAPTURE_OUTWARD_RADIUS_MULTIPLIER,
                        middlePocketOutwardAimRadiusMultiplier = GEOMETRY_AIM_MIDDLE_POCKET_CAPTURE_OUTWARD_RADIUS_MULTIPLIER,
                    )
                } else {
                    checkNotNull(pocketCapturePlan).aimPoint
                }
                val safeTargetPocket = ScreenPoint(
                    x = safeTargetPocketPoint.x.roundToInt().coerceIn(0, screenW - 1),
                    y = safeTargetPocketPoint.y.roundToInt().coerceIn(0, screenH - 1),
                )
                val targetResponseCompensationDeg = if (singleBallPredictionOnly) {
                    TrainingSafePocketMath.directPredictionResponseCompensationDegrees(
                        targetBall = TrainingSafePocketMath.Point(targetBallCenter.x.toDouble(), targetBallCenter.y.toDouble()),
                        targetPocket = TrainingSafePocketMath.Point(targetPocketCenter.x.toDouble(), targetPocketCenter.y.toDouble()),
                        tableBounds = pocketCaptureBounds,
                        ballRadiusPx = ballRadius,
                        absoluteMiddlePocketCompensationDegrees = SINGLE_BALL_MIDDLE_POCKET_TARGET_RESPONSE_COMPENSATION_DEG,
                    )
                } else {
                    0.0
                }
                val pocketDx = safeTargetPocket.x - targetBallCenter.x
                val pocketDy = safeTargetPocket.y - targetBallCenter.y
                val pocketDistance = sqrt((pocketDx * pocketDx + pocketDy * pocketDy).toDouble())
                if (!trainingArenaMode && pocketDistance <= 0.0) continue
                val targetObstacleId = stableTrainingTargetBalls.indexOfFirst { obstacle ->
                    obstacle === target || distance(obstacle.centerScreen, targetBallCenter) < ballRadius * 0.75
                }.takeIf { it >= 0 }?.let { "stable_target_${it + 1}" }
                val trainingGeometryReview = if (trainingArenaMode && !singleBallPredictionOnly) {
                    TrainingCandidateGeometryMath.evaluate(
                        cueBall = TrainingCandidateGeometryMath.Point(
                            x = cueBall.centerScreen.x.toDouble(),
                            y = cueBall.centerScreen.y.toDouble(),
                        ),
                        targetBall = TrainingCandidateGeometryMath.Point(
                            x = targetBallCenter.x.toDouble(),
                            y = targetBallCenter.y.toDouble(),
                        ),
                        safePocket = TrainingCandidateGeometryMath.Point(
                            x = safeTargetPocket.x.toDouble(),
                            y = safeTargetPocket.y.toDouble(),
                        ),
                        tableBounds = trainingTableBounds,
                        ballRadius = ballRadius,
                        obstacles = trainingObstacles,
                        targetObstacleId = targetObstacleId,
                    )
                } else {
                    null
                }
                val ghostBall = if (singleBallPredictionOnly) {
                    val calibratedGhost = checkNotNull(
                        TrainingSafePocketMath.directPredictionGhostBall(
                            targetBall = TrainingSafePocketMath.Point(targetBallCenter.x.toDouble(), targetBallCenter.y.toDouble()),
                            targetAimPoint = TrainingSafePocketMath.Point(safeTargetPocket.x.toDouble(), safeTargetPocket.y.toDouble()),
                            ballRadiusPx = ballRadius,
                            targetResponseCompensationDegrees = targetResponseCompensationDeg,
                        ),
                    )
                    ScreenPoint(
                        x = calibratedGhost.x.roundToInt().coerceIn(0, screenW - 1),
                        y = calibratedGhost.y.roundToInt().coerceIn(0, screenH - 1),
                    )
                } else {
                    trainingGeometryReview?.ghostBall?.let { ghost ->
                        ScreenPoint(ghost.x.roundToInt(), ghost.y.roundToInt())
                    } ?: run {
                    val pocketUnitX = pocketDx / pocketDistance
                    val pocketUnitY = pocketDy / pocketDistance
                    ScreenPoint(
                        x = (targetBallCenter.x - pocketUnitX * ballRadius * 2.0).roundToInt().coerceIn(0, screenW - 1),
                        y = (targetBallCenter.y - pocketUnitY * ballRadius * 2.0).roundToInt().coerceIn(0, screenH - 1),
                    )
                }
                }
                val targetDx = ghostBall.x - cueBall.centerScreen.x
                val targetDy = ghostBall.y - cueBall.centerScreen.y
                val cueToGhostDistance = trainingGeometryReview?.cueToGhostDistance
                    ?: sqrt((targetDx * targetDx + targetDy * targetDy).toDouble())
                val cutAngleDeg = trainingGeometryReview?.cutAngleDeg ?: run {
                    val cueToGhostAngle = atan2(targetDy.toDouble(), targetDx.toDouble())
                    val targetToPocketAngle = atan2(pocketDy.toDouble(), pocketDx.toDouble())
                    abs(Math.toDegrees(normalizeSignedAngle(cueToGhostAngle - targetToPocketAngle)))
                }
                val minScreen = min(screenW, screenH).toDouble().coerceAtLeast(1.0)
                val ballPathBlocked = if (singleBallPredictionOnly) {
                    false
                } else {
                    trainingGeometryReview?.let { review ->
                        review.cuePath.blocked || review.targetPath.blocked
                    } ?: (
                        localPathBlocked(cueBall.centerScreen, ghostBall, cueBall, target, allBalls, ballRadius) ||
                            localPathBlocked(targetBallCenter, safeTargetPocket, cueBall, target, allBalls, ballRadius)
                    )
                }
                val pathBlocked = if (singleBallPredictionOnly) {
                    false
                } else {
                    !checkNotNull(pocketCapturePlan).targetPathEntersCaptureZone || ballPathBlocked
                }
                val rejectReason = if (singleBallPredictionOnly) {
                    null
                } else {
                    checkNotNull(pocketCapturePlan).rejectReason ?: candidateRejectReason(
                        gameMode = gameMode,
                        targetLegal = null,
                        legalGroup = "unknown",
                        targetBall = "local_ball_${ballIndex + 1}",
                        targetPocket = pocket.name,
                        pathBlocked = pathBlocked,
                        cutAngleDeg = cutAngleDeg,
                        cueToGhostDistance = cueToGhostDistance,
                        pocketDistance = pocketDistance,
                        ballRadius = ballRadius,
                        minScreen = minScreen,
                        trainingGeometryReview = trainingGeometryReview,
                    )
                }
                val localScore = candidateLocalScore(rejectReason, false, null, cutAngleDeg, cueToGhostDistance, pocketDistance, screenW, screenH)
                val trainingPowerSelection = if (trainingArenaMode && !singleBallPredictionOnly) {
                    trainingTargetedPowerSelection(
                        policy = policy,
                        cutAngleDeg = cutAngleDeg,
                        cueToGhostDistance = cueToGhostDistance,
                        pocketDistance = pocketDistance,
                        minScreen = minScreen,
                        screenW = screenW,
                    )
                } else {
                    null
                }
                val recommendedPower = if (singleBallPredictionOnly) {
                    SINGLE_BALL_GHOST_CENTER_FIXED_POWER
                } else {
                    trainingPowerSelection?.power
                    ?: geometryAimShotPower(cutAngleDeg, cueToGhostDistance, pocketDistance, screenW)
                }
                index += 1
                candidates.add(
                    ShotCandidate(
                        id = "local_candidate_$index",
                        source = "local_geometry",
                        targetBall = "local_ball_${ballIndex + 1}",
                        targetPocket = pocket.name,
                        legalGroup = "unknown",
                        targetLegal = null,
                        pathBlocked = pathBlocked,
                        currentLinePottable = false,
                        cueBall = cueBall.centerScreen,
                        targetBallCenter = targetBallCenter,
                        targetPocketCenter = targetPocketCenter,
                        safeTargetPocket = safeTargetPocket,
                        ghostBall = ghostBall,
                        ballRadius = ballRadius,
                        targetResponseCompensationDeg = targetResponseCompensationDeg,
                        cueToGhostDistance = cueToGhostDistance,
                        targetToPocketDistance = pocketDistance,
                        cutAngleDeg = cutAngleDeg,
                        minScreen = minScreen,
                        rejectReason = rejectReason,
                        localScore = localScore,
                        recommendedPower = recommendedPower,
                        recommendedPowerSource = if (singleBallPredictionOnly) {
                            "single_ball_prediction_fixed_power"
                        } else {
                            trainingPowerSelection?.source ?: "geometry_heuristic"
                        },
                        recommendedPowerNeighborCount = trainingPowerSelection?.prediction?.neighborCount,
                        recommendedPowerNearestDistance = trainingPowerSelection?.prediction?.nearestDistance,
                        recommendedPowerKnnRejectedOutOfDistribution = trainingPowerSelection?.knnRejectedOutOfDistribution ?: false,
                        recommendedPowerFallbackReason = trainingPowerSelection?.fallbackReason,
                        recommendedPowerLongRoutePowerFloorApplied = trainingPowerSelection?.longRoutePowerFloorApplied ?: false,
                        detectedTargetBallRadius = target.radiusScreen,
                        trainingGeometryReview = trainingGeometryReview,
                        pocketCapturePlan = pocketCapturePlan,
                    )
                )
            }
        }
        return candidates
            .sortedWith(compareBy<ShotCandidate> { it.rejectReason != null }.thenByDescending { it.localScore })
            .take(LOCAL_GEOMETRY_MAX_CANDIDATES)
    }

    private fun localPockets(bounds: Rect, screenW: Int, screenH: Int): List<LocalPocket> {
        val left = bounds.left.coerceIn(0, screenW - 1)
        val right = bounds.right.coerceIn(left + 1, screenW - 1)
        val top = bounds.top.coerceIn(0, screenH - 1)
        val bottom = bounds.bottom.coerceIn(top + 1, screenH - 1)
        val centerX = ((left + right) / 2.0).roundToInt().coerceIn(0, screenW - 1)
        return listOf(
            LocalPocket("top_left", ScreenPoint(left, top)),
            LocalPocket("top_middle", ScreenPoint(centerX, top)),
            LocalPocket("top_right", ScreenPoint(right, top)),
            LocalPocket("bottom_left", ScreenPoint(left, bottom)),
            LocalPocket("bottom_middle", ScreenPoint(centerX, bottom)),
            LocalPocket("bottom_right", ScreenPoint(right, bottom)),
        )
    }

    private fun localPathBlocked(
        start: ScreenPoint,
        end: ScreenPoint,
        cueBall: LocalBallBlob,
        targetBall: LocalBallBlob,
        allBalls: List<LocalBallBlob>,
        ballRadius: Double,
    ): Boolean {
        for (ball in allBalls) {
            if (ball === cueBall || ball === targetBall) continue
            if (distance(ball.centerScreen, cueBall.centerScreen) < ballRadius * 0.75) continue
            if (distance(ball.centerScreen, targetBall.centerScreen) < ballRadius * 0.75) continue
            if (distancePointToSegment(ball.centerScreen, start, end) < max(ballRadius * 1.15, ball.radiusScreen * 1.10)) return true
        }
        return false
    }

    private fun distancePointToSegment(point: ScreenPoint, start: ScreenPoint, end: ScreenPoint): Double {
        val dx = (end.x - start.x).toDouble()
        val dy = (end.y - start.y).toDouble()
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= 1e-6) return distance(point, start)
        val t = (((point.x - start.x) * dx + (point.y - start.y) * dy) / lengthSquared).coerceIn(0.0, 1.0)
        val projectionX = start.x + t * dx
        val projectionY = start.y + t * dy
        val deltaX = point.x - projectionX
        val deltaY = point.y - projectionY
        return sqrt(deltaX * deltaX + deltaY * deltaY)
    }

    private fun localBallPixelKind(pixel: Int): Int {
        val red = Color.red(pixel)
        val green = Color.green(pixel)
        val blue = Color.blue(pixel)
        val maxChannel = max(red, max(green, blue))
        val minChannel = min(red, min(green, blue))
        val saturation = maxChannel - minChannel
        if (isTableFeltPixel(pixel)) return 0
        if (maxChannel >= 145 && saturation <= 72) return 1
        if (maxChannel >= 55 && saturation >= 36) return 2
        return 0
    }

    private fun isGreenFeltPixel(pixel: Int): Boolean {
        val red = Color.red(pixel)
        val green = Color.green(pixel)
        val blue = Color.blue(pixel)
        return green > 58 && green > red * 1.18 && green > blue * 1.08
    }

    private fun isBlueFeltPixel(pixel: Int): Boolean {
        val red = Color.red(pixel)
        val green = Color.green(pixel)
        val blue = Color.blue(pixel)
        return blue > 70 && green > 70 && blue > red * 1.18 && green > red * 1.10 && abs(blue - green) <= 95
    }

    private fun isTrainingGreenTargetPixel(pixel: Int): Boolean =
        isGreenFeltPixel(pixel) && !isBlueFeltPixel(pixel)

    private fun isTableFeltPixel(pixel: Int): Boolean = isGreenFeltPixel(pixel) || isBlueFeltPixel(pixel)

    private fun imageXToScreen(x: Int, imageWidth: Int, screenW: Int): Int =
        (x.toDouble() * screenW / imageWidth.coerceAtLeast(1)).roundToInt().coerceIn(0, screenW - 1)

    private fun imageYToScreen(y: Int, imageHeight: Int, screenH: Int): Int =
        (y.toDouble() * screenH / imageHeight.coerceAtLeast(1)).roundToInt().coerceIn(0, screenH - 1)

    private fun generateShotCandidates(
        decision: JsonObject,
        gameMode: String,
        screenW: Int,
        screenH: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): List<ShotCandidate> {
        val candidates = mutableListOf<ShotCandidate>()
        for ((index, source) in shotCandidateSources(decision).withIndex()) {
            buildShotCandidate(
                root = decision,
                source = source.first,
                candidate = source.second,
                index = index,
                gameMode = gameMode,
                screenW = screenW,
                screenH = screenH,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
            )?.let { candidates.add(it) }
        }
        return candidates
            .distinctBy { listOf(it.targetBall, it.targetPocket, it.targetBallCenter.x, it.targetBallCenter.y, it.targetPocketCenter.x, it.targetPocketCenter.y).joinToString("|") }
            .sortedWith(compareBy<ShotCandidate> { it.rejectReason != null }.thenByDescending { it.localScore })
            .take(6)
    }

    private fun generateLocalGeometryShotCandidatesFromFile(
        screenshotFile: File?,
        screenW: Int,
        screenH: Int,
        gameMode: String,
    ): List<ShotCandidate> {
        if (!isSharedPottingGameMode(gameMode)) return emptyList()
        val file = screenshotFile?.takeIf { it.exists() } ?: return emptyList()
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return emptyList()
        return try {
            val table = detectLocalTableBounds(bitmap, screenW, screenH) ?: return emptyList()
            val blobs = detectLocalBallBlobs(bitmap, table, screenW, screenH)
            val cueBall = selectLocalCueBall(bitmap, blobs, screenW, screenH) ?: return emptyList()
            val targetBalls = localTargetBallBlobs(blobs, cueBall)
                .sortedBy { distance(it.centerScreen, cueBall.centerScreen) }
                .take(LOCAL_GEOMETRY_MAX_TARGET_BALLS)
            if (targetBalls.isEmpty()) return emptyList()
            val stableTrainingTargetBalls = if (TrainingCandidateGeometryMath.appliesTo(gameMode)) {
                targetBalls.filter { target ->
                    target.kind == "target" && isLikelyCountableTargetBallBlob(target, cueBall)
                }
            } else {
                emptyList()
            }
            generateLocalShotCandidates(
                table = table,
                cueBall = cueBall,
                targetBalls = targetBalls,
                allBalls = blobs,
                stableTrainingTargetBalls = stableTrainingTargetBalls,
                gameMode = gameMode,
                screenW = screenW,
                screenH = screenH,
            )
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun shotCandidateSources(decision: JsonObject): List<Pair<String, JsonObject>> {
        val sources = mutableListOf("primary_decision" to decision)
        for (key in listOf("shotCandidates", "shot_candidates", "shotCandidatesLocal", "shot_candidates_local", "candidateShots", "candidate_shots", "candidates")) {
            val element = decision.get(key) ?: continue
            if (element.isJsonArray) {
                element.asJsonArray.forEachIndexed { index, item ->
                    if (item.isJsonObject) sources.add("$key[$index]" to item.asJsonObject)
                }
            } else if (element.isJsonObject) {
                sources.add(key to element.asJsonObject)
            }
        }
        return sources
    }

    private fun buildShotCandidate(
        root: JsonObject,
        source: String,
        candidate: JsonObject,
        index: Int,
        gameMode: String,
        screenW: Int,
        screenH: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): ShotCandidate? {
        val cueBall = readCandidateScreenPoint(candidate, root, screenW, screenH, imageWidth, imageHeight, "cueBallCenter", "cue_ball_center", "scanCenter", "scan_center") ?: return null
        val targetBallCenter = readCandidateScreenPoint(candidate, root, screenW, screenH, imageWidth, imageHeight, "targetBallCenter", "target_ball_center") ?: return null
        val targetPocketCenter = readCandidateScreenPoint(candidate, root, screenW, screenH, imageWidth, imageHeight, "targetPocketCenter", "target_pocket_center", "pocketCenter", "pocket_center") ?: return null
        val targetBall = readCandidateString(candidate, root, "targetBall", "target_ball")
        val targetPocket = readCandidateString(candidate, root, "targetPocket", "target_pocket")
        val legalGroup = readCandidateString(candidate, root, "legalGroup", "legal_group")
        val targetLegal = readBooleanField(candidate, "targetLegal", "target_legal", "legalTarget", "legal_target")
            ?: readBooleanField(root, "targetLegal", "target_legal", "legalTarget", "legal_target")
        val pathBlocked = readBooleanField(candidate, "pathBlocked", "path_blocked", "hasObstacle", "has_obstacle", "obstructed")
            ?: readBooleanField(root, "pathBlocked", "path_blocked", "hasObstacle", "has_obstacle", "obstructed")
            ?: false
        val cueHitsTarget = readBooleanField(candidate, "cueLineHitsTargetBall", "cue_line_hits_target_ball")
            ?: readBooleanField(root, "cueLineHitsTargetBall", "cue_line_hits_target_ball")
        val extensionVisible = readBooleanField(candidate, "targetBallExtensionLineVisible", "target_ball_extension_line_visible")
            ?: readBooleanField(root, "targetBallExtensionLineVisible", "target_ball_extension_line_visible")
        val targetLineEntersPocket = readBooleanField(candidate, "targetLineEntersPocket", "target_line_enters_pocket")
            ?: readBooleanField(root, "targetLineEntersPocket", "target_line_enters_pocket")
        val ballRadius = readBallRadius(root, screenW, screenH)
        val safeTargetPocket = safePocketAimPoint(targetBallCenter, targetPocketCenter, screenW, screenH, ballRadius)
        val pocketDx = safeTargetPocket.x - targetBallCenter.x
        val pocketDy = safeTargetPocket.y - targetBallCenter.y
        val pocketDistance = sqrt((pocketDx * pocketDx + pocketDy * pocketDy).toDouble())
        if (pocketDistance <= 0.0) return null
        val pocketUnitX = pocketDx / pocketDistance
        val pocketUnitY = pocketDy / pocketDistance
        val ghostBall = ScreenPoint(
            x = (targetBallCenter.x - pocketUnitX * ballRadius * 2.0).roundToInt().coerceIn(0, screenW - 1),
            y = (targetBallCenter.y - pocketUnitY * ballRadius * 2.0).roundToInt().coerceIn(0, screenH - 1),
        )
        val cueToGhostDistance = distance(cueBall, ghostBall)
        val targetAngle = atan2((ghostBall.y - cueBall.y).toDouble(), (ghostBall.x - cueBall.x).toDouble())
        val pocketAngle = atan2(pocketDy.toDouble(), pocketDx.toDouble())
        val cutAngleDeg = abs(Math.toDegrees(normalizeSignedAngle(targetAngle - pocketAngle)))
        val currentLinePottable = cueHitsTarget == true && extensionVisible == true && targetLineEntersPocket == true && !pathBlocked
        val minScreen = min(screenW, screenH).toDouble().coerceAtLeast(1.0)
        val rejectReason = candidateRejectReason(
            gameMode = gameMode,
            targetLegal = targetLegal,
            legalGroup = legalGroup,
            targetBall = targetBall,
            targetPocket = targetPocket,
            pathBlocked = pathBlocked,
            cutAngleDeg = cutAngleDeg,
            cueToGhostDistance = cueToGhostDistance,
            pocketDistance = pocketDistance,
            ballRadius = ballRadius,
            minScreen = minScreen,
        )
        val recommendedPower = geometryAimShotPower(cutAngleDeg, cueToGhostDistance, pocketDistance, screenW)
        val localScore = candidateLocalScore(rejectReason, currentLinePottable, targetLegal, cutAngleDeg, cueToGhostDistance, pocketDistance, screenW, screenH)
        return ShotCandidate(
            id = "candidate_${index + 1}",
            source = source,
            targetBall = targetBall,
            targetPocket = targetPocket,
            legalGroup = legalGroup,
            targetLegal = targetLegal,
            pathBlocked = pathBlocked,
            currentLinePottable = currentLinePottable,
            cueBall = cueBall,
            targetBallCenter = targetBallCenter,
            targetPocketCenter = targetPocketCenter,
            safeTargetPocket = safeTargetPocket,
            ghostBall = ghostBall,
            ballRadius = ballRadius,
            cueToGhostDistance = cueToGhostDistance,
            targetToPocketDistance = pocketDistance,
            cutAngleDeg = cutAngleDeg,
            minScreen = minScreen,
            rejectReason = rejectReason,
            localScore = localScore,
            recommendedPower = recommendedPower,
        )
    }

    private fun readCandidateScreenPoint(
        candidate: JsonObject,
        root: JsonObject,
        screenW: Int,
        screenH: Int,
        imageWidth: Int,
        imageHeight: Int,
        vararg keys: String,
    ): ScreenPoint? = readScreenPoint(candidate, screenW, screenH, imageWidth, imageHeight, *keys)
        ?: readScreenPoint(root, screenW, screenH, imageWidth, imageHeight, *keys)

    private fun readCandidateString(candidate: JsonObject, root: JsonObject, vararg keys: String): String? {
        for (key in keys) {
            candidate.get(key)?.asStringSafe()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        for (key in keys) {
            root.get(key)?.asStringSafe()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun candidateRejectReason(
        gameMode: String,
        targetLegal: Boolean?,
        legalGroup: String?,
        targetBall: String?,
        targetPocket: String?,
        pathBlocked: Boolean,
        cutAngleDeg: Double,
        cueToGhostDistance: Double,
        pocketDistance: Double,
        ballRadius: Double,
        minScreen: Double,
        trainingGeometryReview: TrainingCandidateGeometryMath.CandidateReview? = null,
    ): String? {
        val normalizedLegalGroup = legalGroup.orEmpty().trim().lowercase(Locale.ROOT).replace("_", " ").replace("-", " ")
        if (gameMode.equals("8_ball_ranked", ignoreCase = true) && targetLegal != true) {
            val canRelaxUnknownGroup = normalizedLegalGroup in setOf("unknown", "open table", "open") &&
                !isBlackEightTarget(targetBall.orEmpty())
            if (!canRelaxUnknownGroup) {
                return "target_legality_not_confirmed legalGroup=${legalGroup ?: "unknown"} targetLegal=$targetLegal targetBall=$targetBall"
            }
        }
        invalidPocketNameReason(targetPocket.orEmpty())?.let { return it }
        if (isBlackEightTarget(targetBall.orEmpty()) && normalizedLegalGroup != "black only") {
            return "black_8_target_forbidden_before_endgame targetBall=$targetBall legalGroup=$legalGroup"
        }
        val pocketDistanceNorm = pocketDistance / minScreen.coerceAtLeast(1.0)
        val legacyHardRejectReason = when {
            pathBlocked -> "path_blocked_by_vlm"
            pocketDistance < ballRadius * 3.0 -> "target_pocket_too_close"
            cueToGhostDistance < ballRadius * 2.0 -> "ghost_ball_too_close_to_cue_ball"
            pocketDistanceNorm > LOCAL_GEOMETRY_EXECUTE_MAX_TARGET_TO_POCKET_NORM ->
                "target_to_pocket_too_long norm=${roundMetric(pocketDistanceNorm, 3)} max=$LOCAL_GEOMETRY_EXECUTE_MAX_TARGET_TO_POCKET_NORM"
            cutAngleDeg > GEOMETRY_AIM_MAX_LINE_CLICK_CUT_DEG ->
                "cut_angle_too_large cutAngleDeg=${roundMetric(cutAngleDeg)} max=$GEOMETRY_AIM_MAX_LINE_CLICK_CUT_DEG"
            else -> null
        }
        return TrainingCandidateGeometryMath.selectModeSpecificHardRejectReason(
            gameMode = gameMode,
            legacyHardRejectReason = legacyHardRejectReason,
            trainingReview = trainingGeometryReview,
        )
    }

    private fun candidateLocalScore(
        rejectReason: String?,
        currentLinePottable: Boolean,
        targetLegal: Boolean?,
        cutAngleDeg: Double,
        cueToGhostDistance: Double,
        pocketDistance: Double,
        screenW: Int,
        screenH: Int,
    ): Double {
        if (rejectReason != null) return 0.0
        val minScreen = min(screenW, screenH).toDouble().coerceAtLeast(1.0)
        var score = 0.82
        score -= (cutAngleDeg / GEOMETRY_AIM_MAX_LINE_CLICK_CUT_DEG).coerceIn(0.0, 1.4) * 0.26
        score -= (cueToGhostDistance / minScreen).coerceIn(0.0, 1.2) * 0.12
        val pocketDistanceNorm = (pocketDistance / minScreen).coerceIn(0.0, 1.2)
        score -= pocketDistanceNorm * 0.14
        score -= ((pocketDistanceNorm - LOCAL_GEOMETRY_LONG_POCKET_DISTANCE_SCORE_PENALTY_START_NORM).coerceAtLeast(0.0) *
            LOCAL_GEOMETRY_LONG_POCKET_DISTANCE_SCORE_PENALTY_WEIGHT).coerceAtMost(0.20)
        if (currentLinePottable) score += 0.12
        if (targetLegal == true) score += 0.08
        if (targetLegal == false) score -= 0.16
        return roundMetric(score.coerceIn(0.0, 0.99), 3)
    }

    private fun localGeometryCandidateCanExecute(
        policy: JsonObject?,
        candidate: ShotCandidate,
        challengeMode: Boolean = false,
        trainingArenaMode: Boolean = false,
    ): Boolean {
        if (candidate.rejectReason != null || candidate.pathBlocked) return false
        if (!runtimeGeometryExecutionEnabled(policy)) return false
        if (trainingArenaMode) {
            val trainingReview = candidate.trainingGeometryReview ?: return false
            val prediction = candidatePolicyPrediction(policy, candidate)
            return TrainingCandidateGeometryMath.gateForPredictionValidation(
                review = trainingReview,
                rankingSignals = TrainingCandidateGeometryMath.RankingSignals(
                    localScore = candidate.localScore,
                    rankScore = candidateRankScore(policy, candidate),
                    policyLabel = prediction?.label,
                    policyConfidence = prediction?.confidence,
                ),
                minScreenPx = candidate.minScreen,
                legacyMaxCutAngleDeg = GEOMETRY_AIM_MAX_LINE_CLICK_CUT_DEG,
                legacyMaxTargetToPocketNorm = LOCAL_GEOMETRY_EXECUTE_MAX_TARGET_TO_POCKET_NORM,
                legacyMinLocalScore = LOCAL_GEOMETRY_MIN_SCORE,
                legacyMinRankScore = runtimeGeometryMinRankScore(policy),
            ).predictionValidationEligible
        }
        if (candidate.targetToPocketDistance / candidate.minScreen > LOCAL_GEOMETRY_EXECUTE_MAX_TARGET_TO_POCKET_NORM) return false
        val prediction = candidatePolicyPrediction(policy, candidate)
        if (prediction?.label == "bad" && prediction.confidence >= LOCAL_GEOMETRY_BAD_POLICY_VETO_CONFIDENCE) return false
        val score = candidateRankScore(policy, candidate).coerceIn(0.0, 0.99)
        val minRankScore = runtimeGeometryMinRankScore(policy)
        val maxCutAngleDeg = runtimeGeometryMaxCutAngleDeg(policy)
        val lowCutCandidate = candidate.cutAngleDeg <= LOCAL_GEOMETRY_EXECUTE_LOW_CUT_MAX_DEG
        val localOverrideMinScore = if (lowCutCandidate) {
            LOCAL_GEOMETRY_EXECUTE_LOW_CUT_MIN_SCORE
        } else {
            LOCAL_GEOMETRY_EXECUTE_MIN_SCORE
        }
        val localOverrideRankMargin = if (lowCutCandidate) {
            LOCAL_GEOMETRY_EXECUTE_LOW_CUT_RANK_MARGIN
        } else {
            LOCAL_GEOMETRY_EXECUTE_LOCAL_OVERRIDE_RANK_MARGIN
        }
        val localOverrideCanExecuteAim = candidate.localScore >= localOverrideMinScore &&
            score >= minRankScore - localOverrideRankMargin &&
            candidate.cutAngleDeg <= min(maxCutAngleDeg, LOCAL_GEOMETRY_EXECUTE_MAX_CUT_DEG)
        val strictCanExecute = candidate.localScore >= runtimeGeometryMinLocalScore(policy) &&
            (score >= minRankScore || localOverrideCanExecuteAim) &&
            candidate.cutAngleDeg <= maxCutAngleDeg
        if (strictCanExecute) return true
        return challengeMode &&
            lowCutCandidate &&
            candidate.localScore >= LOCAL_GEOMETRY_CHALLENGE_PROBE_LOW_CUT_MIN_SCORE &&
            score >= minRankScore - LOCAL_GEOMETRY_CHALLENGE_PROBE_LOW_CUT_RANK_MARGIN &&
            candidate.cutAngleDeg <= min(maxCutAngleDeg, LOCAL_GEOMETRY_EXECUTE_LOW_CUT_MAX_DEG)
    }

    private fun chooseBestShotCandidate(policy: JsonObject?, candidates: List<ShotCandidate>): ShotCandidate? {
        val viableCandidates = candidates.filter { it.rejectReason == null && !it.pathBlocked }
        val bestLocalCandidate = viableCandidates.maxByOrNull { it.localScore } ?: return null
        val bestRankedCandidate = viableCandidates.maxByOrNull { candidateRankScore(policy, it) } ?: return bestLocalCandidate
        return if (bestLocalCandidate.localScore >= bestRankedCandidate.localScore + SHOT_CANDIDATE_LOCAL_OVERRIDE_MARGIN) {
            bestLocalCandidate
        } else {
            bestRankedCandidate
        }
    }

    private fun candidateRankScore(policy: JsonObject?, candidate: ShotCandidate): Double {
        var score = candidate.localScore
        val prediction = candidatePolicyPrediction(policy, candidate)
        if (prediction != null) {
            score = (score * (1.0 - SHOT_CANDIDATE_POLICY_WEIGHT)) + (candidatePolicyScore(prediction) * SHOT_CANDIDATE_POLICY_WEIGHT)
        }
        return score
    }

    private fun candidatePolicyPrediction(policy: JsonObject?, candidate: ShotCandidate): FastPolicyPrediction? {
        val ranker = policy?.getAsJsonObjectSafe("shot_ranker") ?: policy?.getAsJsonObjectSafe("model") ?: return null
        return predictPolicyModel(ranker, candidatePolicyFeatures(candidate))
    }

    private fun candidatePolicyScore(prediction: FastPolicyPrediction): Double =
        if (prediction.label == "good") prediction.confidence else 1.0 - prediction.confidence

    private fun shouldUseCandidateShot(
        decision: JsonObject,
        action: String,
        candidate: ShotCandidate,
        cueLineHitsTargetBall: Boolean?,
        directionPrediction: FastPolicyPrediction?,
        policy: JsonObject?,
    ): Boolean {
        val minScore = if (isRelaxedOpenTableCandidate(candidate)) 0.30 else 0.58
        if (candidate.rejectReason != null || candidate.localScore < minScore) return false
        if (isLocalAimAction(action)) return false
        if (!candidate.currentLinePottable && !localGeometryCandidateCanExecute(policy, candidate)) {
            decision.addProperty("candidateAimObserveOnly", true)
            decision.addProperty("candidateAimObserveOnlyReason", "candidate_not_executable")
            decision.addProperty("candidateAimObserveOnlyId", candidate.id)
            decision.addProperty("candidateAimObserveOnlyScore", roundMetric(candidateRankScore(policy, candidate), 3))
            return false
        }
        if (directionPrediction?.label == "keep_current_direction" && directionPrediction.confidence >= 0.76 && !candidate.currentLinePottable) return false
        if (directionPrediction?.label == "aim_required" && directionPrediction.confidence >= 0.62) return true
        if (candidate.currentLinePottable) return true
        val rankedUnclear = readBooleanField(decision, "rankedUnclearTargetShot", "ranked_unclear_target_shot") == true
        val source = decision.get("fastDecisionSource")?.asStringSafe()
            ?: decision.get("fast_decision_source")?.asStringSafe()
            ?: ""
        val unclearTarget = isUnclearTargetName(decision.get("targetBall")?.asStringSafe()) || isUnclearTargetName(decision.get("targetPocket")?.asStringSafe())
        return rankedUnclear || source == "timeout_fallback" || source == "local_ranked_repeat_policy" || unclearTarget || cueLineHitsTargetBall != true
    }

    private fun applyShotCandidateToDecision(decision: JsonObject, candidate: ShotCandidate, screenW: Int, screenH: Int, policy: JsonObject?) {
        val relaxedOpenTableCandidate = isRelaxedOpenTableCandidate(candidate)
        decision.addProperty("targetBall", candidate.targetBall ?: "unknown")
        decision.addProperty("targetPocket", candidate.targetPocket ?: "unknown")
        decision.addProperty("legalGroup", candidate.legalGroup ?: "unknown")
        decision.addProperty("targetLegal", candidate.targetLegal == true || relaxedOpenTableCandidate)
        if (relaxedOpenTableCandidate) {
            decision.addProperty("targetLegalityInferred", true)
            decision.addProperty("targetLegalityInferredReason", "candidate_ranker_relaxed_unknown_or_open_table_non_black")
        }
        decision.addProperty("pathBlocked", candidate.pathBlocked)
        decision.add("cueBallCenter", GSON.toJsonTree(candidate.cueBall.toRelativeMap(screenW, screenH)))
        decision.add("targetBallCenter", GSON.toJsonTree(candidate.targetBallCenter.toRelativeMap(screenW, screenH)))
        decision.add("targetPocketCenter", GSON.toJsonTree(candidate.targetPocketCenter.toRelativeMap(screenW, screenH)))
        decision.add("plannedPocketCaptureAimPoint", GSON.toJsonTree(candidate.safeTargetPocket.toRelativeMap(screenW, screenH)))
        decision.add("plannedGhostBallCenter", GSON.toJsonTree(candidate.ghostBall.toRelativeMap(screenW, screenH)))
        decision.add("plannedCueBallCenterScreen", GSON.toJsonTree(candidate.cueBall.toMap()))
        decision.add("plannedTargetBallCenterScreen", GSON.toJsonTree(candidate.targetBallCenter.toMap()))
        decision.add("plannedTargetPocketCenterScreen", GSON.toJsonTree(candidate.targetPocketCenter.toMap()))
        decision.add("plannedPocketCaptureAimPointScreen", GSON.toJsonTree(candidate.safeTargetPocket.toMap()))
        decision.add("plannedGhostBallCenterScreen", GSON.toJsonTree(candidate.ghostBall.toMap()))
        decision.addProperty("plannedTargetResponseCompensationDeg", roundMetric(candidate.targetResponseCompensationDeg))
        decision.addProperty("plannedGeometryExecutionCoordinateSpace", "screen_pixels")
        decision.addProperty("coordinateSpace", "relative_0_1000")
        decision.addProperty("ballRadius", roundMetric(candidate.ballRadius))
        decision.addProperty("power", candidate.recommendedPower)
        decision.addProperty("aimMethod", "line_click")
        decision.addProperty("aimMethodReason", "local_geometry_candidate_prefers_fast_line_click; executor may bypass for high-cut prediction confirmation")
        decision.add("selectedShotCandidate", GSON.toJsonTree(candidate.toRankedMap(policy)))
        decision.addProperty("selectedShotCandidateId", candidate.id)
        decision.addProperty("rankedUnclearTargetShot", false)
        decision.addProperty("rankedUnclearTargetReason", "resolved_by_shot_candidate")
        decision.addProperty("safetyPowerCap", false)
        candidate.pocketCapturePlan?.let { capturePlan ->
            decision.addProperty("pocketCaptureMarginPx", roundMetric(capturePlan.pocketCaptureMarginPx))
            decision.addProperty("pocketCaptureEntryDeviationPx", capturePlan.entryDeviationPx?.let(::roundMetric))
            decision.addProperty("targetPathEntersPocketCaptureZone", capturePlan.targetPathEntersCaptureZone)
            decision.addProperty("pocketCaptureRejectReason", capturePlan.rejectReason)
        }
        if (!candidate.currentLinePottable) {
            decision.addProperty("aimLineStatus", "candidate_ranker_aim_required")
            decision.addProperty("cueLineHitsTargetBall", false)
            decision.addProperty("targetBallExtensionLineVisible", false)
            decision.addProperty("targetLineEntersPocket", false)
        }
    }

    private fun isRelaxedOpenTableCandidate(candidate: ShotCandidate): Boolean {
        if (candidate.targetLegal == true) return false
        val legalGroup = candidate.legalGroup.orEmpty().trim().lowercase(Locale.ROOT).replace("_", " ").replace("-", " ")
        return legalGroup in setOf("unknown", "open table", "open") && !isBlackEightTarget(candidate.targetBall.orEmpty())
    }

    private fun candidatePolicyFeatures(candidate: ShotCandidate): Map<String, String> = linkedMapOf(
        "action" to if (candidate.currentLinePottable) "powershot" else "localaimscan",
        "action_status" to "candidate",
        "shot_category" to "targeted_shot",
        "legal_group" to normalizePolicyText(candidate.legalGroup),
        "target_legal" to policyBoolString(candidate.targetLegal),
        "safety_power_cap" to "false",
        "ranked_unclear_target_shot" to "false",
        "target_pocket_valid" to fastPolicyPocketValid(candidate.targetPocket),
        "cue_hits_target" to policyBoolString(candidate.currentLinePottable),
        "target_line_enters_pocket" to policyBoolString(candidate.currentLinePottable),
        "path_blocked" to policyBoolString(candidate.pathBlocked),
        "power_bucket" to fastPolicyPowerBucket(candidate.recommendedPower),
        "has_reference_points" to "true",
        "current_line_pottable" to candidate.currentLinePottable.toString(),
        "should_aim_candidate" to (!candidate.currentLinePottable).toString(),
        "should_keep_current_direction_hint" to candidate.currentLinePottable.toString(),
        "aim_decision" to if (candidate.currentLinePottable) "keep_current_direction" else "aim_candidate",
        "shot_alignment_mode" to "candidate",
        "challenge_no_clear_pot_full_power" to "false",
        "local_geometry_candidate_switched" to "false",
        "local_geometry_candidate_switch_suppressed" to "false",
        "cue_to_target_distance_bucket" to distanceBucket(candidate.cueToGhostDistance, candidate.minScreen),
        "target_to_pocket_distance_bucket" to distanceBucket(candidate.targetToPocketDistance, candidate.minScreen),
        "cut_angle_bucket" to cutAngleBucket(candidate.cutAngleDeg),
    )

    private fun applyFastPolicyRecommendedPower(
        decision: JsonObject,
        policy: JsonObject,
        screenState: String,
        action: String,
        shotCategory: String,
        hasPreviousShotAttempt: Boolean,
    ) {
        if (!isPowerShotAction(action)) return
        val currentPower = decisionPower(decision)
        val safetyCap = readBooleanField(decision, "safetyPowerCap", "safety_power_cap") == true
        val rankedUnclearShot = readBooleanField(decision, "rankedUnclearTargetShot", "ranked_unclear_target_shot") == true
        val recommended = when {
            rankedUnclearShot -> RANKED_UNCLEAR_TARGET_POWER
            safetyCap -> min(RANKED_UNCLEAR_TARGET_POWER, currentPower ?: RANKED_UNCLEAR_TARGET_POWER)
            shotCategory == "power_only_or_break" -> recommendedPower(policy, shotCategory)
            shotCategory == "targeted_shot" && currentPower == null -> recommendedPower(policy, shotCategory)
            else -> null
        } ?: return
        val shouldApply = when {
            rankedUnclearShot -> currentPower == null || currentPower < recommended
            safetyCap -> currentPower == null || currentPower > recommended
            shotCategory == "power_only_or_break" -> currentPower == null || isBreakOrPowerOnlyState(screenState) || !hasPreviousShotAttempt
            else -> currentPower == null
        }
        if (!shouldApply) return
        decision.addProperty("power", recommended.coerceIn(0.2, 1.0))
        decision.addProperty("fastPolicyApplied", true)
        decision.addProperty("fastPolicyPowerCategory", shotCategory)
        decision.addProperty("fastPolicyPower", roundMetric(recommended))
    }

    private fun fastPolicyShotCategory(decision: JsonObject, screenState: String, action: String, targetBall: String?): String {
        if (readBooleanField(decision, "safetyPowerCap", "safety_power_cap") == true) return "safety_power_cap"
        if (readBooleanField(decision, "rankedUnclearTargetShot", "ranked_unclear_target_shot") == true) return "ranked_unclear_target_shot"
        val normalizedState = screenState.trim().lowercase(Locale.ROOT)
        val normalizedTargetBall = targetBall?.trim()?.lowercase(Locale.ROOT)
        val hasReferencePoints = readRawPoint(decision, "cueBallCenter", "cue_ball_center", "scanCenter", "scan_center") != null ||
            readRawPoint(decision, "targetBallCenter", "target_ball_center") != null ||
            readRawPoint(decision, "targetPocketCenter", "target_pocket_center", "pocketCenter", "pocket_center") != null
        return when {
            normalizedState.contains("break") || normalizedTargetBall == "rack" || (isPowerShotAction(action) && !hasReferencePoints) -> "power_only_or_break"
            isFastPolicyShotAction(action) -> "targeted_shot"
            else -> "unknown"
        }
    }

    private fun hasCompleteShotReferencePoints(decision: JsonObject): Boolean =
        readRawPoint(decision, "cueBallCenter", "cue_ball_center", "scanCenter", "scan_center") != null &&
            readRawPoint(decision, "targetBallCenter", "target_ball_center") != null &&
            readRawPoint(decision, "targetPocketCenter", "target_pocket_center", "pocketCenter", "pocket_center") != null

    private fun fastPolicyFeatures(
        decision: JsonObject,
        screenState: String,
        action: String,
        targetBall: String?,
        targetPocket: String?,
        cueLineHitsTargetBall: Boolean?,
        targetBallExtensionLineVisible: Boolean?,
        targetLineEntersPocket: Boolean?,
        shotCategory: String,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
    ): Map<String, String> {
        val pathBlocked = readBooleanField(decision, "pathBlocked", "path_blocked", "hasObstacle", "has_obstacle", "obstructed")
        val targetLegal = readBooleanField(decision, "targetLegal", "target_legal", "legalTarget", "legal_target")
        val cueBall = readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "cueBallCenter", "cue_ball_center", "scanCenter", "scan_center")
        val targetBallCenter = readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "targetBallCenter", "target_ball_center")
        val targetPocketCenter = readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "targetPocketCenter", "target_pocket_center", "pocketCenter", "pocket_center")
        val geometry = shotDirectionGeometryFeatures(
            cueBall = cueBall,
            targetBall = targetBallCenter,
            targetPocket = targetPocketCenter,
            ballRadius = readBallRadius(decision, screenW, screenH),
            screenW = screenW,
            screenH = screenH,
            pathBlocked = pathBlocked,
            cueLineHitsTargetBall = cueLineHitsTargetBall,
            targetBallExtensionLineVisible = targetBallExtensionLineVisible,
            targetLineEntersPocket = targetLineEntersPocket,
            targetLegal = targetLegal,
            action = action,
            actionStatus = null,
            shotAlignmentMode = null,
        )
        return linkedMapOf(
            "action" to normalizePolicyText(action),
            "action_status" to "unknown",
            "shot_category" to shotCategory,
            "legal_group" to normalizePolicyText(decision.get("legalGroup")?.asStringSafe() ?: decision.get("legal_group")?.asStringSafe() ?: "unknown"),
            "target_legal" to policyBoolString(targetLegal),
            "safety_power_cap" to (readBooleanField(decision, "safetyPowerCap", "safety_power_cap") == true).toString(),
            "ranked_unclear_target_shot" to (readBooleanField(decision, "rankedUnclearTargetShot", "ranked_unclear_target_shot") == true).toString(),
            "target_pocket_valid" to fastPolicyPocketValid(targetPocket),
            "cue_hits_target" to policyBoolString(cueLineHitsTargetBall),
            "target_line_enters_pocket" to policyBoolString(targetLineEntersPocket),
            "path_blocked" to policyBoolString(pathBlocked),
            "power_bucket" to fastPolicyPowerBucket(decisionPower(decision)),
            "has_reference_points" to policyBoolString(geometry["has_reference_points"] as? Boolean),
            "current_line_pottable" to policyBoolString(geometry["current_line_pottable"] as? Boolean),
            "should_aim_candidate" to policyBoolString(geometry["should_aim_candidate"] as? Boolean),
            "should_keep_current_direction_hint" to policyBoolString(geometry["should_keep_current_direction_hint"] as? Boolean),
            "aim_decision" to normalizePolicyText(geometry["aim_decision"] as? String),
            "shot_alignment_mode" to "unknown",
            "challenge_no_clear_pot_full_power" to (readBooleanField(decision, "challengeNoClearPotFullPower", "challenge_no_clear_pot_full_power") == true).toString(),
            "local_geometry_candidate_switched" to policyBoolString(readBooleanField(decision, "localGeometryCandidateSwitched", "local_geometry_candidate_switched")),
            "local_geometry_candidate_switch_suppressed" to policyBoolString(readBooleanField(decision, "localGeometryCandidateSwitchSuppressed", "local_geometry_candidate_switch_suppressed")),
            "cue_to_target_distance_bucket" to normalizePolicyText(geometry["cue_to_target_distance_bucket"] as? String),
            "target_to_pocket_distance_bucket" to normalizePolicyText(geometry["target_to_pocket_distance_bucket"] as? String),
            "cut_angle_bucket" to normalizePolicyText(geometry["cut_angle_bucket"] as? String),
        )
    }

    private fun shotDirectionGeometryFeatures(
        cueBall: ScreenPoint?,
        targetBall: ScreenPoint?,
        targetPocket: ScreenPoint?,
        ballRadius: Double,
        screenW: Int,
        screenH: Int,
        pathBlocked: Boolean?,
        cueLineHitsTargetBall: Boolean?,
        targetBallExtensionLineVisible: Boolean?,
        targetLineEntersPocket: Boolean?,
        targetLegal: Boolean?,
        action: String,
        actionStatus: String?,
        shotAlignmentMode: String?,
    ): Map<String, Any?> {
        val hasReferencePoints = cueBall != null && targetBall != null && targetPocket != null
        val currentLinePottable = cueLineHitsTargetBall == true &&
            targetBallExtensionLineVisible == true &&
            targetLineEntersPocket == true &&
            pathBlocked != true
        val shouldAimCandidate = hasReferencePoints && !currentLinePottable && pathBlocked != true && targetLegal != false
        val activeAimAction = isLocalAimAction(action)
        val normalizedStatus = actionStatus?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val activeAimExecuted = activeAimAction && !normalizedStatus.contains("preserve_current")
        val aimDecision = when {
            activeAimExecuted -> "active_aim"
            currentLinePottable || isPowerShotAction(action) -> "keep_current_direction"
            shouldAimCandidate -> "aim_candidate"
            else -> "none"
        }
        val cueToTargetDistance = if (cueBall != null && targetBall != null) distance(cueBall, targetBall) else null
        val targetToPocketDistance = if (targetBall != null && targetPocket != null) distance(targetBall, targetPocket) else null
        val cueToTargetAngle = if (cueBall != null && targetBall != null) atan2((targetBall.y - cueBall.y).toDouble(), (targetBall.x - cueBall.x).toDouble()) else null
        val targetToPocketAngle = if (targetBall != null && targetPocket != null) atan2((targetPocket.y - targetBall.y).toDouble(), (targetPocket.x - targetBall.x).toDouble()) else null
        val cutAngleDeg = if (cueToTargetAngle != null && targetToPocketAngle != null) {
            abs(Math.toDegrees(normalizeSignedAngle(cueToTargetAngle - targetToPocketAngle)))
        } else {
            null
        }
        val minScreen = min(screenW, screenH).toDouble().coerceAtLeast(1.0)
        return linkedMapOf(
            "has_reference_points" to hasReferencePoints,
            "current_line_pottable" to currentLinePottable,
            "current_line_hits_target" to cueLineHitsTargetBall,
            "target_extension_visible" to targetBallExtensionLineVisible,
            "target_line_enters_pocket" to targetLineEntersPocket,
            "should_aim_candidate" to shouldAimCandidate,
            "should_keep_current_direction_hint" to currentLinePottable,
            "aim_action_taken" to activeAimAction,
            "active_aim_executed" to activeAimExecuted,
            "aim_decision" to aimDecision,
            "shot_alignment_mode_normalized" to normalizePolicyText(shotAlignmentMode),
            "cue_to_target_distance" to cueToTargetDistance?.let { roundMetric(it) },
            "target_to_pocket_distance" to targetToPocketDistance?.let { roundMetric(it) },
            "cue_to_target_distance_norm" to cueToTargetDistance?.let { roundMetric(it / minScreen, 3) },
            "target_to_pocket_distance_norm" to targetToPocketDistance?.let { roundMetric(it / minScreen, 3) },
            "cue_to_target_distance_bucket" to distanceBucket(cueToTargetDistance, minScreen),
            "target_to_pocket_distance_bucket" to distanceBucket(targetToPocketDistance, minScreen),
            "cue_to_target_angle_deg" to cueToTargetAngle?.let { roundMetric(Math.toDegrees(it)) },
            "target_to_pocket_angle_deg" to targetToPocketAngle?.let { roundMetric(Math.toDegrees(it)) },
            "cut_angle_deg" to cutAngleDeg?.let { roundMetric(it) },
            "cut_angle_bucket" to cutAngleBucket(cutAngleDeg),
            "ball_radius_norm" to roundMetric(ballRadius / minScreen, 3),
        )
    }

    private fun buildAimControlDataChain(
        cueBall: ScreenPoint?,
        targetBall: ScreenPoint?,
        targetPocket: ScreenPoint?,
        ballRadius: Double,
        screenW: Int,
        screenH: Int,
        pathBlocked: Boolean?,
        actionCoordinates: Map<String, Any?>,
    ): Map<String, Any?>? {
        if (cueBall == null || targetBall == null || targetPocket == null) return null
        val minScreen = min(screenW, screenH).toDouble().coerceAtLeast(1.0)
        val safeTargetPocket = safePocketAimPoint(targetBall, targetPocket, screenW, screenH, ballRadius)
        val targetToSafePocketDistance = distance(targetBall, safeTargetPocket).coerceAtLeast(1.0)
        val pocketUnitX = (safeTargetPocket.x - targetBall.x) / targetToSafePocketDistance
        val pocketUnitY = (safeTargetPocket.y - targetBall.y) / targetToSafePocketDistance
        val ghostBall = ScreenPoint(
            x = (targetBall.x - pocketUnitX * ballRadius * 2.0).roundToInt().coerceIn(0, screenW - 1),
            y = (targetBall.y - pocketUnitY * ballRadius * 2.0).roundToInt().coerceIn(0, screenH - 1),
        )
        val cueToTargetDistance = distance(cueBall, targetBall)
        val cueToGhostDistance = distance(cueBall, ghostBall)
        val targetToPocketDistance = distance(targetBall, targetPocket)
        val cueToTargetAngle = atan2((targetBall.y - cueBall.y).toDouble(), (targetBall.x - cueBall.x).toDouble())
        val cueToGhostAngle = atan2((ghostBall.y - cueBall.y).toDouble(), (ghostBall.x - cueBall.x).toDouble())
        val targetToPocketAngle = atan2((safeTargetPocket.y - targetBall.y).toDouble(), (safeTargetPocket.x - targetBall.x).toDouble())
        val rawTargetToPocketAngle = atan2((targetPocket.y - targetBall.y).toDouble(), (targetPocket.x - targetBall.x).toDouble())
        val signedCutAngleDeg = roundMetric(Math.toDegrees(normalizeSignedAngle(cueToGhostAngle - targetToPocketAngle)))
        val cutAngleDeg = abs(signedCutAngleDeg)
        val cueTargetToTargetPocketRatio = cueToTargetDistance / targetToPocketDistance.coerceAtLeast(1.0)
        val cueGhostToTargetPocketRatio = cueToGhostDistance / targetToPocketDistance.coerceAtLeast(1.0)
        val cueTargetToCueGhostRatio = cueToTargetDistance / cueToGhostDistance.coerceAtLeast(1.0)
        val calibrationSamples = aimControlCalibrationSamples(actionCoordinates)
        val initialAimAngleDeg = initialAimGuideAngleDeg(actionCoordinates)
        val finalAimAngleDeg = finalAimGuideAngleDeg(actionCoordinates)
        val initialTargetPredictionAngleDeg = initialTargetPredictionAngleDeg(actionCoordinates)
        val finalTargetPredictionAngleDeg = finalTargetPredictionAngleDeg(actionCoordinates)
        val targetCueAngleDeg = angleDeg(cueToGhostAngle)
        val targetPocketAngleDeg = angleDeg(targetToPocketAngle)
        val initialDeltaAngleDeg = signedAngleDifferenceDeg(targetCueAngleDeg, initialAimAngleDeg)
            ?: calibrationSamples.firstOrNull()?.get("requested_delta_angle_deg")?.let(::anyToDouble)
        val finalDeltaAngleDeg = signedAngleDifferenceDeg(targetCueAngleDeg, finalAimAngleDeg)
        val finalMeasuredErrorDeg = finalDeltaAngleDeg?.let { abs(it) }
            ?: calibrationSamples.lastOrNull()?.get("after_angle_error_deg")?.let(::anyToDouble)
        val initialPredictionDeltaAngleDeg = signedLineAngleDifferenceDeg(targetPocketAngleDeg, initialTargetPredictionAngleDeg)
        val finalPredictionDeltaAngleDeg = signedLineAngleDifferenceDeg(targetPocketAngleDeg, finalTargetPredictionAngleDeg)
        val firstCalibration = calibrationSamples.firstOrNull()
        val firstTargetPredictionCalibration = calibrationSamples.firstOrNull {
            it["control_mode"]?.toString()?.equals("target_prediction", ignoreCase = true) == true
        }
        val targetPredictionRequestedDeltaDeg = firstTargetPredictionCalibration
            ?.let {
                anyToDouble(it["requested_delta_angle_deg"])
                    ?: anyToDouble(it["target_error_before_deg"])
                    ?: anyToDouble(it["target_prediction_error_deg"])
            }
            ?.let { normalizeLineAngleDeg(it) }
            ?: initialPredictionDeltaAngleDeg
        val totalDragDistancePx = calibrationSamples.mapNotNull { anyToDouble(it["drag_distance_px"]) }.sum()
        val observedDegreesPerPixel = calibrationSamples.asReversed()
            .mapNotNull { anyToDouble(it["observed_degrees_per_pixel"]) }
            .firstOrNull()
        val finalAngleErrorAbsDeg = finalMeasuredErrorDeg?.let { roundMetric(abs(it)) }
        val finalPredictionErrorAbsDeg = finalPredictionDeltaAngleDeg?.let { roundMetric(abs(it)) }
            ?: calibrationSamples.asReversed().firstNotNullOfOrNull {
                anyToDouble(it["target_error_after_deg"])?.let { value -> roundMetric(abs(value)) }
            }
        val initialAngleErrorAbsDeg = initialDeltaAngleDeg?.let { roundMetric(abs(it)) }
        val errorReductionDeg = if (initialAngleErrorAbsDeg != null && finalAngleErrorAbsDeg != null) {
            roundMetric(initialAngleErrorAbsDeg - finalAngleErrorAbsDeg)
        } else {
            null
        }
        val summary = linkedMapOf(
            "current_aim_angle_deg" to initialAimAngleDeg,
            "target_cue_angle_deg" to targetCueAngleDeg,
            "target_pocket_angle_deg" to targetPocketAngleDeg,
            "aim_to_ghost_error_deg" to initialDeltaAngleDeg,
            "target_prediction_error_deg" to initialPredictionDeltaAngleDeg,
            "coarse_delta_angle_deg" to initialDeltaAngleDeg,
            "target_prediction_requested_delta_deg" to targetPredictionRequestedDeltaDeg,
            "angle_error_deg" to initialDeltaAngleDeg,
            "delta_angle_deg" to initialDeltaAngleDeg,
            "drag_direction" to (firstCalibration?.get("drag_direction") ?: rotationDirection(initialDeltaAngleDeg)),
            "drag_distance_px" to firstCalibration?.get("drag_distance_px"),
            "final_angle_error_deg" to finalAngleErrorAbsDeg,
            "final_coarse_aim_error_deg" to finalDeltaAngleDeg,
            "final_coarse_aim_error_abs_deg" to finalAngleErrorAbsDeg,
            "final_target_prediction_error_deg" to finalPredictionDeltaAngleDeg,
            "final_target_prediction_error_abs_deg" to finalPredictionErrorAbsDeg,
            "closed_loop_iterations" to calibrationSamples.size,
            "total_drag_distance_px" to roundMetric(totalDragDistancePx),
            "error_reduction_deg" to errorReductionDeg,
            "outcome_signal" to actionCoordinates["shotAlignmentMode"],
        )
        return linkedMapOf(
            "schema_version" to "aim_control_data_chain_v1",
            "learning_target" to "control_mode_specific_delta_angle_deg",
            "coordinate_space" to "normalized_screen_0_1",
            "normalization_basis" to "x/screen_width,y/screen_height,distances/min(screen_width,screen_height)",
            "angle_convention" to "screen_atan2_deg_positive_clockwise_range_-180_to_180",
            "points_norm" to linkedMapOf(
                "cue_ball" to cueBall.toUnitList(screenW, screenH),
                "target_ball" to targetBall.toUnitList(screenW, screenH),
                "pocket" to targetPocket.toUnitList(screenW, screenH),
                "safe_pocket" to safeTargetPocket.toUnitList(screenW, screenH),
                "ghost_ball" to ghostBall.toUnitList(screenW, screenH),
            ),
            "distances_norm" to linkedMapOf(
                "cue_target_distance" to roundMetric(cueToTargetDistance / minScreen, 3),
                "cue_ghost_distance" to roundMetric(cueToGhostDistance / minScreen, 3),
                "target_pocket_distance" to roundMetric(targetToPocketDistance / minScreen, 3),
                "target_safe_pocket_distance" to roundMetric(targetToSafePocketDistance / minScreen, 3),
                "ball_radius" to roundMetric(ballRadius / minScreen, 3),
            ),
            "distance_ratios" to linkedMapOf(
                "cue_target_to_target_pocket" to roundMetric(cueTargetToTargetPocketRatio, 4),
                "cue_ghost_to_target_pocket" to roundMetric(cueGhostToTargetPocketRatio, 4),
                "cue_target_to_cue_ghost" to roundMetric(cueTargetToCueGhostRatio, 4),
            ),
            "angles_deg" to linkedMapOf(
                "cue_to_target_angle" to angleDeg(cueToTargetAngle),
                "cue_to_ghost_angle" to targetCueAngleDeg,
                "target_to_pocket_angle" to targetPocketAngleDeg,
                "raw_target_to_pocket_angle" to angleDeg(rawTargetToPocketAngle),
                "signed_cut_angle" to signedCutAngleDeg,
                "cut_angle" to roundMetric(cutAngleDeg),
                "current_aim_angle" to initialAimAngleDeg,
                "final_aim_angle" to finalAimAngleDeg,
                "current_target_prediction_angle" to initialTargetPredictionAngleDeg,
                "final_target_prediction_angle" to finalTargetPredictionAngleDeg,
                "delta_angle" to initialDeltaAngleDeg,
                "aim_to_ghost_error" to initialDeltaAngleDeg,
                "final_delta_angle" to finalDeltaAngleDeg,
                "target_prediction_delta_angle" to initialPredictionDeltaAngleDeg,
                "target_prediction_requested_delta_angle" to targetPredictionRequestedDeltaDeg,
                "final_target_prediction_delta_angle" to finalPredictionDeltaAngleDeg,
            ),
            "scene_factors" to linkedMapOf(
                "path_blocked" to pathBlocked,
                "cut_angle_deg" to roundMetric(cutAngleDeg),
                "cut_angle_bucket" to cutAngleBucket(cutAngleDeg),
            ),
            "control_calibration" to linkedMapOf(
                "model_boundary" to "angle_to_touch_drag",
                "sample_count" to calibrationSamples.size,
                "samples" to calibrationSamples,
                "observed_degrees_per_pixel" to observedDegreesPerPixel,
            ),
            "closed_loop" to linkedMapOf(
                "initial_angle_error_deg" to initialAngleErrorAbsDeg,
                "final_angle_error_deg" to finalAngleErrorAbsDeg,
                "final_coarse_aim_error_deg" to finalDeltaAngleDeg,
                "final_target_prediction_error_deg" to finalPredictionDeltaAngleDeg,
                "final_target_prediction_error_abs_deg" to finalPredictionErrorAbsDeg,
                "error_reduction_deg" to errorReductionDeg,
                "confirmed" to nestedBoolean(actionCoordinates, "confirmation", "aligned"),
                "target_pot_path_confirmed" to nestedBoolean(actionCoordinates, "confirmation", "targetPotPathConfirmed"),
                "target_to_pocket_distance_px" to nestedDouble(actionCoordinates, "confirmation", "targetToPocketDistancePx"),
                "target_prediction_error_deg" to nestedDouble(actionCoordinates, "confirmation", "targetPredictionErrorDeg"),
                "projected_pocket_miss_px" to nestedDouble(actionCoordinates, "confirmation", "projectedPocketMissPx"),
                "allowed_pocket_margin_px" to nestedDouble(actionCoordinates, "confirmation", "allowedPocketMarginPx"),
                "target_line_enters_safe_pocket_zone" to nestedBoolean(actionCoordinates, "confirmation", "targetLineEntersSafePocketZone"),
                "iterations" to calibrationSamples.size,
            ),
            "summary" to summary,
            "learning_notes" to listOf(
                "Learn relative geometry to signed delta_angle_deg.",
                "Do not memorize absolute screen drag endpoints.",
                "Use calibration samples only for converting angle corrections to touch gestures.",
            ),
        )
    }

    private fun aimControlCalibrationSamples(actionCoordinates: Map<String, Any?>): List<Map<String, Any?>> {
        val samples = mutableListOf<Map<String, Any?>>()
        for (iteration in nestedMapList(actionCoordinates, "iterations")) {
            val decision = nestedString(iteration, "decision").orEmpty()
            val dragResult = nestedMap(iteration, "dragResult") ?: nestedMap(iteration, "drag")
            val hasDrag = decision.contains("drag", ignoreCase = true) || dragResult != null || nestedDouble(iteration, "dragDy") != null
            if (!hasDrag) continue
            val controlSignedErrorDeg = nestedDouble(iteration, "controlSignedErrorDeg")
                ?: nestedDouble(iteration, "cueSignedErrorDeg")
                ?: nestedDouble(iteration, "predictionSignedErrorDeg")
                ?: nestedDouble(iteration, "controlPredictionSignedErrorDeg")
            val beforeAngleErrorDeg = nestedDouble(iteration, "controlErrorDeg")
                ?: controlSignedErrorDeg?.let { abs(it) }
            val afterAngleErrorDeg = nestedDouble(iteration, "nextControlErrorDeg")
                ?: nestedDouble(iteration, "retapControlErrorDeg")
            val observedAngleDeltaDeg = nestedDouble(iteration, "observedAngleDeltaDeg")
            val observedDegreesPerPixel = nestedDouble(iteration, "observedDegreesPerPixel")
            val dragControl = nestedString(iteration, "dragControl")
                ?: nestedString(dragResult, "control")
                ?: nestedString(iteration, "control")
            val signedDragPx = nestedDouble(iteration, "dragDy")
                ?: nestedDouble(dragResult, "actualDy")
                ?: nestedDouble(dragResult, "requestedDy")
            val dragDistancePx = nestedDouble(dragResult, "dragDistance")
                ?: signedDragPx?.let { abs(it) }
            val errorReductionDeg = if (beforeAngleErrorDeg != null && afterAngleErrorDeg != null) {
                roundMetric(beforeAngleErrorDeg - afterAngleErrorDeg)
            } else {
                null
            }
            val candidateId = nestedString(iteration, "candidateId")
                ?: nestedString(iteration, "candidate_id")
                ?: nestedString(actionCoordinates, "candidateId")
                ?: nestedString(actionCoordinates, "candidate_id")
            val targetErrorBeforeDeg = nestedDouble(iteration, "targetErrorBeforeDeg")
            val targetErrorAfterDeg = nestedDouble(iteration, "targetErrorAfterDeg")
            val targetErrorReductionDeg = nestedDouble(iteration, "targetErrorReductionDeg")
                ?: if (targetErrorBeforeDeg != null && targetErrorAfterDeg != null) {
                    abs(targetErrorBeforeDeg) - abs(targetErrorAfterDeg)
                } else {
                    null
                }
            val repairImproved = nestedBoolean(iteration, "repairImproved")
                ?: nestedBoolean(iteration, "errorImproved")
            val candidateRejected = nestedBoolean(iteration, "candidateRejected")
                ?: nestedBoolean(iteration, "candidate_rejected")
            val shotConfirmed = nestedBoolean(iteration, "shotConfirmed")
                ?: nestedBoolean(iteration, "shot_confirmed")
            val targetLineEntersPocket = nestedBoolean(iteration, "targetLineEntersPocket")
                ?: nestedBoolean(iteration, "target_line_enters_pocket")
                ?: nestedBoolean(iteration, "confirmationAfterRetap", "targetPotPathConfirmed")
                ?: nestedBoolean(iteration, "confirmationAfter", "targetPotPathConfirmed")
                ?: nestedBoolean(iteration, "confirmation", "targetPotPathConfirmed")
            val dragSign = signedDragPx?.let {
                when {
                    it > 0.0 -> 1
                    it < 0.0 -> -1
                    else -> 0
                }
            }
            samples += linkedMapOf(
                "iteration" to nestedDouble(iteration, "iteration")?.roundToInt(),
                "decision" to decision.takeIf { it.isNotBlank() },
                "control_mode" to nestedString(iteration, "controlMode"),
                "candidate_id" to candidateId,
                "coarse_aim_error_deg" to nestedDouble(iteration, "coarseAimErrorDeg"),
                "target_prediction_error_deg" to targetErrorBeforeDeg,
                "target_error_before_deg" to targetErrorBeforeDeg?.let { roundMetric(it) },
                "control" to dragControl,
                "requested_delta_angle_deg" to controlSignedErrorDeg?.let { normalizeAngleDeg(it) },
                "before_angle_error_deg" to beforeAngleErrorDeg?.let { roundMetric(it) },
                "drag_direction" to rotationDirection(controlSignedErrorDeg ?: observedAngleDeltaDeg),
                "drag_sign" to dragSign,
                "drag_distance_px" to dragDistancePx?.let { roundMetric(it) },
                "touch_drag_signed_px" to signedDragPx?.let { roundMetric(it) },
                "touch_drag_direction" to touchDragDirection(dragControl, signedDragPx, observedAngleDeltaDeg),
                "observed_angle_delta_deg" to observedAngleDeltaDeg?.let { normalizeAngleDeg(it) },
                "observed_degrees_per_pixel" to observedDegreesPerPixel?.let { roundMetric(it, 4) },
                "after_angle_error_deg" to afterAngleErrorDeg?.let { roundMetric(it) },
                "error_reduction_deg" to errorReductionDeg,
                "error_improved" to nestedBoolean(iteration, "errorImproved"),
                "target_error_after_deg" to targetErrorAfterDeg?.let { roundMetric(it) },
                "target_error_reduction_deg" to targetErrorReductionDeg?.let { roundMetric(it) },
                "repair_attempt" to nestedBoolean(iteration, "repairAttempt"),
                "repair_improved" to repairImproved,
                "consecutive_no_improvement" to nestedDouble(iteration, "consecutiveNoImprove")?.roundToInt(),
                "candidate_rejected" to candidateRejected,
                "shot_confirmed" to shotConfirmed,
                "target_line_enters_pocket" to targetLineEntersPocket,
                "path_blocked" to nestedBoolean(actionCoordinates, "pathBlocked"),
                "target_prediction_strong_enough" to nestedBoolean(iteration, "predictionStrongEnoughForShot"),
                "target_pocket_aligned" to nestedBoolean(iteration, "pocketRayCheck", "aligned"),
            )
        }
        return samples
    }

    private fun initialAimGuideAngleDeg(actionCoordinates: Map<String, Any?>): Double? =
        firstNestedDouble(
            actionCoordinates,
            listOf(
                listOf("initialConfirmation", "detection", "angleDeg"),
                listOf("confirmation", "detection", "angleDeg"),
                listOf("cueDetection", "angleDeg"),
                listOf("lastCueDetection", "angleDeg"),
                listOf("bestCueDetection", "angleDeg"),
            ),
        )?.let { normalizeAngleDeg(it) }
            ?: firstNestedDoubleInIterations(
                actionCoordinates,
                listOf(
                    listOf("confirmationBefore", "detection", "angleDeg"),
                    listOf("cueDetection", "angleDeg"),
                ),
            )?.let { normalizeAngleDeg(it) }

    private fun finalAimGuideAngleDeg(actionCoordinates: Map<String, Any?>): Double? =
        firstNestedDouble(
            actionCoordinates,
            listOf(
                listOf("confirmation", "detection", "angleDeg"),
                listOf("repair", "finalConfirmation", "detection", "angleDeg"),
                listOf("cueDetection", "angleDeg"),
                listOf("lastCueDetection", "angleDeg"),
                listOf("bestCueDetection", "angleDeg"),
            ),
        )?.let { normalizeAngleDeg(it) }
            ?: lastNestedDoubleInIterations(
                actionCoordinates,
                listOf(
                    listOf("confirmationAfterRetap", "detection", "angleDeg"),
                    listOf("confirmationAfter", "detection", "angleDeg"),
                    listOf("confirmationBefore", "detection", "angleDeg"),
                    listOf("cueDetection", "angleDeg"),
                ),
            )?.let { normalizeAngleDeg(it) }

    private fun initialTargetPredictionAngleDeg(actionCoordinates: Map<String, Any?>): Double? =
        firstNestedDouble(
            actionCoordinates,
            listOf(
                listOf("initialConfirmation", "targetPrediction", "angleDeg"),
                listOf("confirmation", "targetPrediction", "angleDeg"),
                listOf("targetPredictionDetection", "angleDeg"),
                listOf("lastTargetPredictionDetection", "angleDeg"),
                listOf("lastControlPredictionDetection", "angleDeg"),
            ),
        )?.let { normalizeAngleDeg(it) }
            ?: firstNestedDoubleInIterations(
                actionCoordinates,
                listOf(
                    listOf("confirmationBefore", "targetPrediction", "angleDeg"),
                    listOf("targetPredictionDetection", "angleDeg"),
                    listOf("controlPredictionDetection", "angleDeg"),
                ),
            )?.let { normalizeAngleDeg(it) }

    private fun finalTargetPredictionAngleDeg(actionCoordinates: Map<String, Any?>): Double? =
        firstNestedDouble(
            actionCoordinates,
            listOf(
                listOf("confirmation", "targetPrediction", "angleDeg"),
                listOf("repair", "finalConfirmation", "targetPrediction", "angleDeg"),
                listOf("targetPredictionDetection", "angleDeg"),
                listOf("lastTargetPredictionDetection", "angleDeg"),
                listOf("lastControlPredictionDetection", "angleDeg"),
            ),
        )?.let { normalizeAngleDeg(it) }
            ?: lastNestedDoubleInIterations(
                actionCoordinates,
                listOf(
                    listOf("confirmationAfterRetap", "targetPrediction", "angleDeg"),
                    listOf("confirmationAfter", "targetPrediction", "angleDeg"),
                    listOf("confirmationBefore", "targetPrediction", "angleDeg"),
                    listOf("targetPredictionDetection", "angleDeg"),
                    listOf("controlPredictionDetection", "angleDeg"),
                ),
            )?.let { normalizeAngleDeg(it) }

    private fun ScreenPoint.toUnitList(screenW: Int, screenH: Int): List<Double> = listOf(
        roundMetric(x.toDouble() / screenW.coerceAtLeast(1), 4),
        roundMetric(y.toDouble() / screenH.coerceAtLeast(1), 4),
    )

    private fun angleDeg(angleRadians: Double): Double =
        roundMetric(Math.toDegrees(normalizeSignedAngle(angleRadians)))

    private fun signedAngleDifferenceDeg(targetDeg: Double?, currentDeg: Double?): Double? {
        if (targetDeg == null || currentDeg == null) return null
        return normalizeAngleDeg(targetDeg - currentDeg)
    }

    private fun signedLineAngleDifferenceDeg(targetDeg: Double?, currentDeg: Double?): Double? {
        if (targetDeg == null || currentDeg == null) return null
        return normalizeLineAngleDeg(targetDeg - currentDeg)
    }

    private fun normalizeAngleDeg(angleDeg: Double): Double =
        roundMetric(Math.toDegrees(normalizeSignedAngle(Math.toRadians(angleDeg))))

    private fun normalizeLineAngleDeg(angleDeg: Double): Double =
        roundMetric(Math.toDegrees(normalizeSignedLineAngle(Math.toRadians(angleDeg))))

    private fun rotationDirection(deltaAngleDeg: Any?): String? {
        val value = anyToDouble(deltaAngleDeg) ?: return null
        return when {
            value > 0.05 -> "clockwise"
            value < -0.05 -> "counter_clockwise"
            else -> "aligned"
        }
    }

    private fun touchDragDirection(control: String?, signedDragPx: Double?, observedAngleDeltaDeg: Double?): String? {
        observedAngleDeltaDeg?.let { return rotationDirection(it) }
        val drag = signedDragPx ?: return null
        val normalizedControl = control.orEmpty().lowercase(Locale.ROOT)
        return when {
            normalizedControl.contains("left_direction") && drag > 0.0 -> "down_touch_clockwise"
            normalizedControl.contains("left_direction") && drag < 0.0 -> "up_touch_counter_clockwise"
            drag > 0.0 -> "positive_touch"
            drag < 0.0 -> "negative_touch"
            else -> "none"
        }
    }

    private fun nestedMapList(root: Any?, key: String): List<Map<*, *>> {
        val value = nestedValue(root, listOf(key))
        val list = value as? List<*> ?: return emptyList()
        return list.mapNotNull { it as? Map<*, *> }
    }

    private fun firstNestedDoubleInIterations(root: Any?, paths: List<List<String>>): Double? {
        for (iteration in nestedMapList(root, "iterations")) {
            firstNestedDouble(iteration, paths)?.let { return it }
        }
        return null
    }

    private fun lastNestedDoubleInIterations(root: Any?, paths: List<List<String>>): Double? {
        for (iteration in nestedMapList(root, "iterations").asReversed()) {
            firstNestedDouble(iteration, paths)?.let { return it }
        }
        return null
    }

    private fun firstNestedDouble(root: Any?, paths: List<List<String>>): Double? {
        for (path in paths) {
            nestedDouble(root, path)?.let { return it }
        }
        return null
    }

    private fun nestedMap(root: Any?, vararg path: String): Map<*, *>? =
        nestedValue(root, path.toList()) as? Map<*, *>

    private fun nestedString(root: Any?, vararg path: String): String? =
        nestedValue(root, path.toList())?.toString()?.takeIf { it.isNotBlank() }

    private fun nestedBoolean(root: Any?, vararg path: String): Boolean? {
        return when (val value = nestedValue(root, path.toList())) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> when (value.trim().lowercase(Locale.ROOT)) {
                "true", "yes", "y", "1" -> true
                "false", "no", "n", "0" -> false
                else -> null
            }
            is JsonElement -> value.asBooleanSafe()
            else -> null
        }
    }

    private fun nestedDouble(root: Any?, vararg path: String): Double? =
        nestedDouble(root, path.toList())

    private fun nestedDouble(root: Any?, path: List<String>): Double? =
        anyToDouble(nestedValue(root, path))

    private fun nestedValue(root: Any?, path: List<String>): Any? {
        var current: Any? = root
        for (key in path) {
            current = when (current) {
                is Map<*, *> -> current[key]
                is JsonObject -> current.get(key)
                is JsonElement -> current.takeIf { it.isJsonObject }?.asJsonObject?.get(key)
                else -> return null
            }
        }
        return current
    }

    private fun anyToDouble(value: Any?): Double? {
        val parsed = when (value) {
            null -> return null
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull() ?: return null
            is JsonElement -> value.asDoubleSafe() ?: return null
            else -> return null
        }
        return if (parsed.isNaN() || parsed.isInfinite()) null else parsed
    }

    private fun anyToBoolean(value: Any?): Boolean? = when (value) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> when (value.trim().lowercase(Locale.ROOT)) {
            "true", "yes", "y", "1" -> true
            "false", "no", "n", "0" -> false
            else -> null
        }
        is JsonElement -> value.asBooleanSafe()
        else -> null
    }

    private fun distanceBucket(distance: Double?, minScreen: Double): String = when {
        distance == null -> "missing"
        distance / minScreen < 0.18 -> "close"
        distance / minScreen < 0.35 -> "medium"
        distance / minScreen < 0.55 -> "long"
        else -> "very_long"
    }

    private fun cutAngleBucket(angleDeg: Double?): String = when {
        angleDeg == null -> "missing"
        angleDeg <= 12.0 -> "straight"
        angleDeg <= 25.0 -> "small"
        angleDeg <= 45.0 -> "medium"
        angleDeg <= 65.0 -> "large"
        else -> "extreme"
    }

    private fun predictFastPolicy(policy: JsonObject, features: Map<String, String>): FastPolicyPrediction? {
        val model = policy.getAsJsonObjectSafe("shot_ranker")
            ?: policy.getAsJsonObjectSafe("model")
            ?: return null
        return predictPolicyModel(model, features)
    }

    private fun predictDirectionGate(policy: JsonObject, features: Map<String, String>): FastPolicyPrediction? {
        val model = policy.getAsJsonObjectSafe("direction_gate") ?: return null
        return predictPolicyModel(model, features)
    }

    private fun predictPolicyModel(model: JsonObject, features: Map<String, String>): FastPolicyPrediction? {
        val classes = model.get("classes")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.asStringSafe() }
            ?.filter { it.isNotBlank() }
            ?: return null
        val priors = model.getAsJsonObjectSafe("priors") ?: return null
        val likelihoods = model.getAsJsonObjectSafe("likelihoods") ?: return null
        val classCounts = model.getAsJsonObjectSafe("class_counts")
        val scores = linkedMapOf<String, Double>()
        for (label in classes) {
            var score = ln((priors.get(label)?.asDoubleSafe() ?: 1e-9).coerceAtLeast(1e-9))
            val labelLikelihoods = likelihoods.getAsJsonObjectSafe(label) ?: JsonObject()
            for ((key, value) in features) {
                val valueLikelihoods = labelLikelihoods.getAsJsonObjectSafe(key) ?: JsonObject()
                val probability = valueLikelihoods.get(value)?.asDoubleSafe()
                    ?: (1.0 / ((classCounts?.get(label)?.asDoubleSafe() ?: 0.0) + valueLikelihoods.size() + 1.0))
                score += ln(probability.coerceAtLeast(1e-9))
            }
            scores[label] = score
        }
        val best = scores.maxByOrNull { it.value }?.key ?: return null
        val bestScore = scores[best] ?: return null
        val otherScore = scores.filterKeys { it != best }.values.maxOrNull() ?: bestScore
        val confidence = 1.0 / (1.0 + exp(otherScore - bestScore))
        return FastPolicyPrediction(best, roundMetric(confidence), features)
    }

    private fun recommendedPower(policy: JsonObject, category: String): Double? =
        policy.getAsJsonObjectSafe("recommended_power")
            ?.getAsJsonObjectSafe(category)
            ?.get("median_power")
            ?.asDoubleSafe()

    private fun predictTrainingPolicyKnn(
        policy: JsonObject,
        modelKey: String,
        query: Map<String, Double>,
    ): TrainingPolicyKnnPrediction? {
        val model = policy.getAsJsonObjectSafe(modelKey) ?: return null
        if (!model.get("status")?.asStringSafe().equals("ready", ignoreCase = true)) return null
        val featureSpace = model.get("feature_space")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.asStringSafe() }
            ?.filter { it.isNotBlank() }
            ?: return null
        if (featureSpace.isEmpty() || !featureSpace.all(query::containsKey)) return null
        val featureWeightsObject = model.getAsJsonObjectSafe("feature_weights") ?: JsonObject()
        val featureWeights = featureSpace.associateWith { feature ->
            featureWeightsObject.get(feature)?.asDoubleSafe()?.coerceAtLeast(0.0) ?: 1.0
        }
        val configuredAngularFeatures = model.get("angular_features")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { it.asStringSafe() }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            .orEmpty()
        val angularFeatures = if (configuredAngularFeatures.isNotEmpty()) {
            configuredAngularFeatures
        } else {
            featureSpace.filter { it.endsWith("_angle_deg") || it.endsWith("_error_deg") || it == "cut_angle_deg" }.toSet()
        }
        val outputKey = model.get("output")?.asStringSafe()?.takeIf { it.isNotBlank() } ?: return null
        val recordsArray = model.get("records")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        val records = recordsArray.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            val record = element.asJsonObject
            val output = record.get(outputKey)?.asDoubleSafe() ?: return@mapNotNull null
            val recordFeaturesObject = record.getAsJsonObjectSafe("features") ?: return@mapNotNull null
            val recordFeatures = linkedMapOf<String, Double>()
            for (feature in featureSpace) {
                val value = recordFeaturesObject.get(feature)?.asDoubleSafe() ?: return@mapNotNull null
                recordFeatures[feature] = value
            }
            TrainingFastPolicyKnnMath.Record(
                output = output,
                features = recordFeatures,
                sampleWeight = record.get("sample_weight")?.asDoubleSafe()?.coerceAtLeast(0.05) ?: 1.0,
            )
        }
        val k = model.get("k")?.asDoubleSafe()?.roundToInt()?.coerceAtLeast(1) ?: 5
        val prediction = TrainingFastPolicyKnnMath.predict(
            query = query,
            records = records,
            featureWeights = featureWeights,
            angularFeatures = angularFeatures,
            k = k,
        ) ?: return null
        return TrainingPolicyKnnPrediction(
            value = prediction.value,
            neighborCount = prediction.neighborCount,
            nearestDistance = prediction.nearestDistance,
            modelKey = modelKey,
        )
    }

    private fun trainingTargetedPowerPrediction(
        policy: JsonObject?,
        cutAngleDeg: Double,
        cueToGhostDistance: Double,
        pocketDistance: Double,
        minScreen: Double,
    ): TrainingPolicyKnnPrediction? {
        val activePolicy = policy ?: return null
        val normalizedScreen = minScreen.coerceAtLeast(1.0)
        val cueGhostDistanceNorm = cueToGhostDistance / normalizedScreen
        val targetPocketDistanceNorm = pocketDistance / normalizedScreen
        if (targetPocketDistanceNorm <= 1e-9) return null
        return predictTrainingPolicyKnn(
            policy = activePolicy,
            modelKey = "training_targeted_power_knn",
            query = mapOf(
                "cut_angle_deg" to abs(cutAngleDeg),
                "cue_ghost_distance_norm" to cueGhostDistanceNorm,
                "target_pocket_distance_norm" to targetPocketDistanceNorm,
                "cue_ghost_to_target_pocket_ratio" to cueGhostDistanceNorm / targetPocketDistanceNorm,
            ),
        )
    }

    private fun trainingTargetedPowerSelection(
        policy: JsonObject?,
        cutAngleDeg: Double,
        cueToGhostDistance: Double,
        pocketDistance: Double,
        minScreen: Double,
        screenW: Int,
        fixedPower: Double? = null,
    ): TrainingPowerSelection {
        val normalizedScreen = minScreen.coerceAtLeast(1.0)
        val prediction = trainingTargetedPowerPrediction(
            policy = policy,
            cutAngleDeg = cutAngleDeg,
            cueToGhostDistance = cueToGhostDistance,
            pocketDistance = pocketDistance,
            minScreen = normalizedScreen,
        )
        val selection = TrainingPowerSelectionMath.select(
            knnPrediction = prediction?.let { model ->
                TrainingPowerSelectionMath.KnnPrediction(
                    power = model.value,
                    nearestDistance = model.nearestDistance,
                )
            },
            geometryPower = geometryAimShotPower(cutAngleDeg, cueToGhostDistance, pocketDistance, screenW),
            totalRouteDistanceNorm = (cueToGhostDistance + pocketDistance) / normalizedScreen,
            maxKnnNearestDistance = TRAINING_POWER_KNN_MAX_NEAREST_DISTANCE,
            longRouteTotalDistanceNorm = TRAINING_POWER_LONG_TOTAL_ROUTE_DISTANCE_NORM,
            longRouteMinimumPower = TRAINING_POWER_LONG_ROUTE_MINIMUM,
            fixedPower = fixedPower,
        )
        return TrainingPowerSelection(
            power = selection.power.coerceIn(0.35, 0.9),
            source = selection.source,
            prediction = prediction,
            usesKnnPrediction = selection.usesKnnPrediction,
            knnRejectedOutOfDistribution = selection.knnRejectedOutOfDistribution,
            fallbackReason = selection.fallbackReason,
            longRoutePowerFloorApplied = selection.longRoutePowerFloorApplied,
        )
    }

    private fun trainingAimDeltaPrediction(
        policy: JsonObject?,
        cueBall: ScreenPoint,
        targetBall: ScreenPoint,
        ghostBall: ScreenPoint,
        safeTargetPocket: ScreenPoint,
        currentCueAngleRadians: Double,
        observedTargetAngleRadians: Double,
        targetAngleRadians: Double,
        targetExtensionAngleRadians: Double,
        screenW: Int,
        screenH: Int,
    ): TrainingPolicyKnnPrediction? {
        val activePolicy = policy ?: return null
        val minScreen = min(screenW, screenH).toDouble().coerceAtLeast(1.0)
        val cueTargetDistance = distance(cueBall, targetBall) / minScreen
        val cueGhostDistance = distance(cueBall, ghostBall) / minScreen
        val targetPocketDistance = distance(targetBall, safeTargetPocket) / minScreen
        if (targetPocketDistance <= 1e-9) return null
        val cueToTargetAngle = atan2(
            (targetBall.y - cueBall.y).toDouble(),
            (targetBall.x - cueBall.x).toDouble(),
        )
        val signedCutAngleDeg = Math.toDegrees(normalizeSignedAngle(targetAngleRadians - targetExtensionAngleRadians))
        return predictTrainingPolicyKnn(
            policy = activePolicy,
            modelKey = "aim_control_knn",
            query = mapOf(
                "aim_to_ghost_error_deg" to Math.toDegrees(normalizeSignedAngle(targetAngleRadians - currentCueAngleRadians)),
                "target_prediction_error_deg" to Math.toDegrees(normalizeSignedLineAngle(targetExtensionAngleRadians - observedTargetAngleRadians)),
                "target_prediction_available" to 1.0,
                "cue_to_target_angle_deg" to Math.toDegrees(cueToTargetAngle),
                "target_to_pocket_angle_deg" to Math.toDegrees(targetExtensionAngleRadians),
                "signed_cut_angle_deg" to signedCutAngleDeg,
                "cut_angle_deg" to abs(signedCutAngleDeg),
                "cue_target_distance_norm" to cueTargetDistance,
                "cue_ghost_distance_norm" to cueGhostDistance,
                "target_pocket_distance_norm" to targetPocketDistance,
                "cue_target_to_target_pocket_ratio" to cueTargetDistance / targetPocketDistance,
                "cue_ghost_to_target_pocket_ratio" to cueGhostDistance / targetPocketDistance,
            ),
        )
    }

    private fun runtimeGeometryGate(policy: JsonObject?): JsonObject? =
        policy?.getAsJsonObjectSafe("runtime_geometry_gate")

    private fun runtimeGeometryExecutionEnabled(policy: JsonObject?): Boolean =
        LOCAL_GEOMETRY_EXECUTE_ENABLED || runtimeGeometryGate(policy)?.get("enabled")?.asBooleanSafe() == true

    private fun runtimeGeometryMinLocalScore(policy: JsonObject?): Double =
        runtimeGeometryGate(policy)?.get("min_local_score")?.asDoubleSafe() ?: LOCAL_GEOMETRY_EXECUTE_MIN_SCORE

    private fun runtimeGeometryMinRankScore(policy: JsonObject?): Double =
        runtimeGeometryGate(policy)?.get("min_rank_confidence")?.asDoubleSafe() ?: LOCAL_GEOMETRY_EXECUTE_MIN_RANK_SCORE

    private fun runtimeGeometryMaxCutAngleDeg(policy: JsonObject?): Double =
        runtimeGeometryGate(policy)?.get("max_cut_angle_deg")?.asDoubleSafe() ?: LOCAL_GEOMETRY_EXECUTE_MAX_CUT_DEG

    private fun decisionPower(decision: JsonObject): Double? =
        decision.get("power")?.asDoubleSafe()
            ?: decision.get("shotPower")?.asDoubleSafe()
            ?: decision.get("shot_power")?.asDoubleSafe()

    private fun isFastPolicyShotAction(action: String): Boolean = isPowerShotAction(action) || isLocalAimAction(action)

    private fun isPowerShotAction(action: String): Boolean {
        val normalized = normalizePolicyText(action)
        return normalized == "powershot" || normalized == "power_shot"
    }

    private fun isLocalAimAction(action: String): Boolean {
        val normalized = normalizePolicyText(action)
        return normalized == "localaimscan" || normalized == "local_aim_scan" || normalized == "scanandshot" || normalized == "scan_and_shot" || normalized == "aimandshot" || normalized == "aim_and_shot"
    }

    private fun normalizePolicyText(value: String?): String =
        value?.trim()?.lowercase(Locale.ROOT)?.replace("-", "_")?.replace(" ", "_")?.takeIf { it.isNotBlank() } ?: "unknown"

    private fun policyBoolString(value: Boolean?): String = value?.toString() ?: "none"

    private fun fastPolicyPocketValid(value: String?): String {
        val normalized = normalizePolicyText(value)
        if (normalized in setOf("top_left", "top_middle", "top_right", "bottom_left", "bottom_middle", "bottom_right")) return "true"
        if (normalized in setOf("unknown", "none", "null", "uncertain", "unclear")) return "unknown"
        return "false"
    }

    private fun fastPolicyPowerBucket(value: Double?): String = when {
        value == null -> "unknown"
        value < 0.34 -> "very_light"
        value < 0.50 -> "light"
        value < 0.70 -> "medium"
        value < 0.88 -> "strong"
        else -> "full"
    }

    private fun inferRankedTargetLegal(decision: JsonObject, targetBall: String?): Boolean? {
        val legalGroup = decision.get("legalGroup")?.asStringSafe()
            ?: decision.get("legal_group")?.asStringSafe()
            ?: return null
        val normalizedGroup = legalGroup.trim().lowercase(Locale.ROOT)
            .replace("_", " ")
            .replace("-", " ")
        val normalizedBall = targetBall?.trim()?.lowercase(Locale.ROOT)
            ?.replace("_", " ")
            ?.replace("-", " ")
            ?: return null
        if (normalizedBall.isBlank() || isUnclearTargetName(normalizedBall)) return null
        if (normalizedBall == "rack") return true
        val blackEight = isBlackEightTarget(normalizedBall)
        return when (normalizedGroup) {
            "solids" -> when {
                blackEight -> false
                normalizedBall.contains("solid") -> true
                normalizedBall.contains("stripe") -> false
                else -> null
            }
            "stripes" -> when {
                blackEight -> false
                normalizedBall.contains("stripe") -> true
                normalizedBall.contains("solid") -> false
                else -> null
            }
            "open table" -> !blackEight
            "black only" -> blackEight
            else -> null
        }
    }

    private fun isUnclearTargetName(value: String?): Boolean {
        val normalized = value?.trim()?.lowercase(Locale.ROOT)
            ?.replace("_", " ")
            ?.replace("-", " ")
            ?: return true
        if (normalized.isBlank()) return true
        return normalized == "null" ||
            normalized == "none" ||
            normalized == "unknown" ||
            normalized == "unclear" ||
            normalized == "uncertain" ||
            normalized.contains("unknown") ||
            normalized.contains("unclear") ||
            normalized.contains("uncertain") ||
            normalized.contains("not visible")
    }

    private fun isShotAttemptStatus(status: String): Boolean {
        val normalized = status.trim().lowercase(Locale.ROOT)
        return normalized == "power_shot_success" ||
            normalized == "power_shot_failed" ||
            normalized == "aim_and_shot_success" ||
            normalized == "aim_and_shot_failed" ||
            normalized == "geometry_aim_shot_success" ||
            normalized == "geometry_aim_ghost_center_shot_success" ||
            normalized == "geometry_aim_preserve_current_shot_success" ||
            normalized == "geometry_aim_line_click_shot_success" ||
            normalized == "geometry_aim_tap_only_residual_corrected_shot_success" ||
            normalized == "geometry_aim_line_click_drag_confirmed_shot_success" ||
            normalized == "geometry_aim_line_click_drag_close_enough_shot_success" ||
            normalized == "geometry_aim_line_click_close_enough_shot_success" ||
            normalized == "geometry_aim_nearest_shot_success" ||
            normalized.endsWith("_fallback_shot_success") ||
            normalized.endsWith("_fallback_shot_failed") ||
            normalized == "geometry_aim_shot_failed"
    }

    private fun isChallengeNextShotReady(screenState: String, action: String): Boolean {
        val normalizedState = screenState.trim().lowercase(Locale.ROOT)
        if (normalizedState.contains("miss") ||
            normalizedState.contains("retry") ||
            normalizedState.contains("success") ||
            normalizedState.contains("form") ||
            normalizedState.contains("game_over")
        ) {
            return false
        }
        val normalizedAction = action.trim().lowercase(Locale.ROOT)
        val shotReadyAction = normalizedAction == "localaimscan" ||
            normalizedAction == "powershot" ||
            normalizedAction == "power_shot"
        val localGeometryShotState = normalizedState.contains("local_geometry_candidate_shot") ||
            normalizedState.contains("local_geometry_observe_only") ||
            normalizedState.contains("local_geometry_no_clear_pot_power_shot")
        val fastShotState = normalizedState.contains("fast_ranked_repeat_shot") ||
            normalizedState.contains("ranked_repeat_shot") ||
            normalizedState.contains("timeout_fallback") ||
            normalizedState.contains("fast_vlm_timeout_power_shot")
        return normalizedState.contains("my_turn_ready") ||
            normalizedState.contains("ready_to_shoot") ||
            (shotReadyAction && localGeometryShotState) ||
            (shotReadyAction && fastShotState) ||
            (shotReadyAction && normalizedState.contains("my_turn")) ||
            (shotReadyAction && normalizedState.contains("ready"))
    }

    private fun needsLlmReview(
        sampleType: String,
        confidence: Double,
        outcome: String?,
        actionResult: ActionResult,
        actionVerification: ActionVerification,
    ): Boolean {
        val status = actionResult.status.lowercase(Locale.ROOT)
        return sampleType == "shot_attempt" ||
            sampleType == "post_shot_review" ||
            !outcome.isNullOrBlank() ||
            confidence < 0.65 ||
            actionVerification.changed == false ||
            status.contains("failed") ||
            status.contains("required") ||
            status.contains("not_aligned") ||
            status.contains("blocked") ||
            status.contains("missing") ||
            status.contains("fallback") ||
            status.contains("rule_reject") ||
            status.contains("unconfirmed") ||
            status.contains("nearest")
    }

    private fun readRawPoint(decision: JsonObject, vararg keys: String): Map<String, Any?>? {
        for (key in keys) {
            val point = decision.getAsJsonObjectSafe(key) ?: continue
            val x = point.get("x")?.asDoubleSafe()
            val y = point.get("y")?.asDoubleSafe()
            if (x != null && y != null) return mapOf("x" to roundMetric(x), "y" to roundMetric(y))
        }
        return null
    }

    private fun firstPresent(values: Map<String, Any?>, vararg keys: String): Any? {
        for (key in keys) {
            if (values.containsKey(key)) return values[key]
        }
        return null
    }

    private fun ScreenPoint.toMap(): Map<String, Int> = mapOf("x" to x, "y" to y)

    private fun ScreenPoint.toRelativeMap(screenW: Int, screenH: Int): Map<String, Int> = mapOf(
        "x" to (x.toDouble() * COORDINATE_SCALE / screenW.coerceAtLeast(1)).roundToInt().coerceIn(0, COORDINATE_SCALE.roundToInt()),
        "y" to (y.toDouble() * COORDINATE_SCALE / screenH.coerceAtLeast(1)).roundToInt().coerceIn(0, COORDINATE_SCALE.roundToInt()),
    )

    private fun blindPowerShotBlockReason(decision: JsonObject): String? {
        if (readBooleanField(decision, "trainingKeepCurrentDirectionFullPower", "training_keep_current_direction_full_power") == true) return null
        val screenState = decision.get("screenState")?.asStringSafe()
            ?: decision.get("screen_state")?.asStringSafe()
            ?: ""
        if (isBreakOrPowerOnlyState(screenState)) return null
        val normalizedState = screenState.trim().lowercase(Locale.ROOT)
        val localGeometryNoClear = normalizedState.contains("local_geometry_no_clear_pot") ||
            normalizedState.contains("local_geometry_observe_only")
        val timeoutPowerShot = normalizedState.contains("fast_vlm_timeout_power_shot")
        val localGeometryObserveOnly = readBooleanField(decision, "localGeometryObserveOnly", "local_geometry_observe_only") == true
        val challengeNoClearPot = readBooleanField(decision, "challengeNoClearPotFullPower", "challenge_no_clear_pot_full_power") == true
        val rankedUnclearTargetShot = readBooleanField(decision, "rankedUnclearTargetShot", "ranked_unclear_target_shot") == true
        val targetLegal = readBooleanField(decision, "targetLegal", "target_legal", "legalTarget", "legal_target")
        val cueLineHitsTarget = readBooleanField(decision, "cueLineHitsTargetBall", "cue_line_hits_target_ball")
        val targetLineEntersPocket = readBooleanField(decision, "targetLineEntersPocket", "target_line_enters_pocket")
        val targetBall = decision.get("targetBall")?.asStringSafe()
            ?: decision.get("target_ball")?.asStringSafe()
        val targetPocket = decision.get("targetPocket")?.asStringSafe()
            ?: decision.get("target_pocket")?.asStringSafe()
        val explicitBlindFallback = localGeometryNoClear || timeoutPowerShot || localGeometryObserveOnly || challengeNoClearPot
        val unconfirmedTarget = rankedUnclearTargetShot &&
            (targetLegal != true || cueLineHitsTarget != true || targetLineEntersPocket != true)
        val unclearTarget = rankedUnclearTargetShot &&
            (isUnclearTargetName(targetBall) || isUnclearTargetName(targetPocket))
        return if (explicitBlindFallback || unconfirmedTarget || unclearTarget) {
            "blocked blind powerShot in candidate-selection smoke: screenState=$screenState targetBall=$targetBall targetPocket=$targetPocket targetLegal=$targetLegal cueLineHitsTarget=$cueLineHitsTarget targetLineEntersPocket=$targetLineEntersPocket rankedUnclear=$rankedUnclearTargetShot"
        } else {
            null
        }
    }

    private fun executeDecision(
        service: ClawAccessibilityService,
        decision: JsonObject,
        action: String,
        executeActions: Boolean,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
        enableAimControl: Boolean,
        enableSpinControl: Boolean,
        strictAimConfirmation: Boolean,
        localAimScan: Boolean,
        challengeMode: Boolean,
        sessionDir: File,
        step: Int,
        saveDebugOverlays: Boolean,
        fastShotPolicy: JsonObject?,
        llmSelectShotCandidate: Boolean,
        tapOnlyAim: Boolean,
    ): ActionResult {
        if (!executeActions) {
            return ActionResult(false, "dry_run", "execute_actions=false，仅记录模型决策")
        }

        val normalizedAction = action.trim().lowercase(Locale.ROOT)
        return when (normalizedAction) {
            "wait" -> ActionResult(false, "wait", "等待下一帧")
            "back", "pressback", "press_back" -> {
                val ok = service.pressBack()
                ActionResult(
                    performed = ok,
                    status = if (ok) "press_back_success" else "press_back_failed",
                    detail = "pressed Android back to recover from non-game screen",
                )
            }
            "finish" -> ActionResult(false, "finish", "模型请求结束本轮游玩")
            "askhuman", "ask_human" -> ActionResult(false, "ask_human", "模型请求人工处理")
            "powershot", "power_shot" -> {
                if (isTrainingGhostBallCenterTapMode(decision)) {
                    ActionResult(
                        performed = false,
                        status = "training_ghost_center_blind_power_shot_blocked",
                        detail = "training challenge only shoots from the exact ghost-ball center tap path; ignored standalone full-power fallback",
                        coordinates = mapOf("trainingGhostBallCenterTapOnly" to true),
                    )
                } else if (tapOnlyAim && readBooleanField(decision, "trainingKeepCurrentDirectionFullPower", "training_keep_current_direction_full_power") == true) {
                    executeTrainingArenaCurrentTargetFullPowerShot(service, decision, imageWidth, imageHeight, screenW, screenH)
                } else {
                    val blindShotBlock = if (localAimScan && (challengeMode || llmSelectShotCandidate)) {
                        blindPowerShotBlockReason(decision)
                    } else {
                        null
                    }
                    if (blindShotBlock != null) {
                        ActionResult(false, "power_shot_blocked_unconfirmed_target", blindShotBlock)
                    } else {
                        val guard = if (localAimScan) null else guardPowerShotByAimConfirmation(decision, enableAimControl, strictAimConfirmation)
                        guard ?: executePowerShot(service, decision, screenW, screenH)
                    }
                }
            }
            "localaimscan", "local_aim_scan", "scanandshot", "scan_and_shot" -> if (enableAimControl) {
                executeGeometryAimAndShot(service, decision, imageWidth, imageHeight, screenW, screenH, sessionDir, step, saveDebugOverlays, fastShotPolicy, llmSelectShotCandidate, challengeMode, tapOnlyAim)
            } else {
                ActionResult(false, "aim_control_disabled", "localAimScan requested but enable_aim_control=false")
            }
            "aimdrag", "aim_drag" -> if (enableAimControl) {
                if (localAimScan) {
                    executeGeometryAimAndShot(service, decision, imageWidth, imageHeight, screenW, screenH, sessionDir, step, saveDebugOverlays, fastShotPolicy, llmSelectShotCandidate, challengeMode, tapOnlyAim)
                } else {
                    executeAimDrag(service, decision, imageWidth, imageHeight, screenW, screenH)
                }
            } else {
                ActionResult(false, "aim_control_disabled", "模型请求调整方向，但 enable_aim_control=false")
            }
            "setspin", "set_spin" -> if (enableSpinControl) {
                executeSetSpin(service, decision, screenW, screenH)
            } else {
                ActionResult(false, "spin_control_disabled", "模型请求设置杆法，但 enable_spin_control=false")
            }
            "aimandshot", "aim_and_shot" -> if (localAimScan) {
                executeGeometryAimAndShot(service, decision, imageWidth, imageHeight, screenW, screenH, sessionDir, step, saveDebugOverlays, fastShotPolicy, llmSelectShotCandidate, challengeMode, tapOnlyAim)
            } else {
                executeAimAndShot(
                    service = service,
                    decision = decision,
                    imageWidth = imageWidth,
                    imageHeight = imageHeight,
                    screenW = screenW,
                    screenH = screenH,
                    enableAimControl = enableAimControl,
                    enableSpinControl = enableSpinControl,
                    strictAimConfirmation = strictAimConfirmation,
                )
            }
            "tap" -> if (challengeMode) {
                executeChallengeSafeTap(service, decision, imageWidth, imageHeight, screenW, screenH)
            } else {
                executeTap(service, decision, imageWidth, imageHeight, screenW, screenH)
            }
            "drag" -> executeDrag(service, decision, imageWidth, imageHeight, screenW, screenH)
            else -> ActionResult(false, "unsupported_action", "不支持的 action=$action")
        }
    }

    private fun executeTrainingArenaCurrentTargetFullPowerShot(
        service: ClawAccessibilityService,
        decision: JsonObject,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
    ): ActionResult {
        if (isTrainingGhostBallCenterTapMode(decision)) {
            return ActionResult(
                performed = false,
                status = "training_ghost_center_full_power_fallback_blocked",
                detail = "training challenge never restores the old direction for a full-power fallback; wait for a valid ghost-ball plan",
                coordinates = mapOf("trainingGhostBallCenterTapOnly" to true),
            )
        }
        val initialDirectionPreserved = readBooleanField(decision, "trainingInitialDirectionPreserved", "training_initial_direction_preserved") != false
        if (initialDirectionPreserved) {
            return executePowerShot(service, decision, screenW, screenH, RANKED_UNCLEAR_TARGET_POWER)
        }
        return restoreTrainingArenaLockedTargetDirection(
            service = service,
            decision = decision,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            screenW = screenW,
            screenH = screenH,
            purpose = "fallback",
        )
    }

    private fun restoreTrainingArenaLockedTargetDirection(
        service: ClawAccessibilityService,
        decision: JsonObject,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
        purpose: String,
    ): ActionResult {
        val cueBall = readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "cueBallCenter", "cue_ball_center")
        val targetBall = readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "targetBallCenter", "target_ball_center")
        if (cueBall == null || targetBall == null) {
            return ActionResult(
                performed = false,
                status = "training_restore_locked_target_for_${purpose}_failed",
                detail = "training direction restore skipped because cue/locked-target coordinates were unavailable; no shot was fired",
            )
        }
        val ballRadius = decision.get("ballRadius")?.asDoubleSafe()
            ?: decision.get("ball_radius")?.asDoubleSafe()
            ?: min(screenW, screenH) * GEOMETRY_AIM_BALL_RADIUS_RATIO
        val restorePoint = geometryAimLineClickPoint(cueBall, targetBall, ballRadius, screenW, screenH)
            ?: return ActionResult(
                performed = false,
                status = "training_restore_locked_target_for_${purpose}_failed",
                detail = "training direction restore had no safe click point outside the cue ball; no tap or shot was executed",
            )
        val restoreTap = performGeometryAimLineTap(service, restorePoint, cueBall, targetBall)
        if (restoreTap.performed) Thread.sleep(GEOMETRY_AIM_CLICK_SETTLE_MS)
        return ActionResult(
            performed = restoreTap.performed,
            status = if (restoreTap.performed) {
                "training_restore_locked_target_for_${purpose}_success"
            } else {
                "training_restore_locked_target_for_${purpose}_failed"
            },
            detail = "training restored the cue-to-locked-target direction for $purpose; no shot was fired and a fresh frame must confirm the guide first; restore=${restoreTap.status}",
            coordinates = mapOf(
                "aimControlMode" to "restore_locked_target_tap_only",
                "restorePurpose" to purpose,
                "restorePoint" to restorePoint.toMap(),
                "restoreTap" to restoreTap.coordinates,
                "drags" to 0,
            ),
        )
    }

    private fun shouldVerifyAction(status: String): Boolean {
        val normalized = status.lowercase(Locale.ROOT)
        return normalized.contains("tap") ||
            normalized.contains("drag") ||
            normalized.contains("swipe") ||
            normalized.contains("shot")
    }

    private fun dynamicPostActionWaitMs(
        configuredStepDelayMs: Long,
        action: String,
        screenState: String,
        outcome: String?,
        actionResult: ActionResult,
        actionVerification: ActionVerification,
    ): Long {
        if (configuredStepDelayMs <= 0L) return 0L
        val normalizedAction = action.trim().lowercase(Locale.ROOT)
        val normalizedStatus = actionResult.status.trim().lowercase(Locale.ROOT)
        val normalizedState = screenState.trim().lowercase(Locale.ROOT)
        val normalizedOutcome = outcome?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val plannedWaitMs = when {
            normalizedAction == "finish" || normalizedStatus == "finish" -> 0L
            normalizedAction == "askhuman" || normalizedAction == "ask_human" || normalizedStatus == "ask_human" -> 0L
            normalizedAction == "wait" || normalizedStatus == "wait" -> {
                if (normalizedState.contains("matching") ||
                    normalizedState.contains("loading") ||
                    normalizedState.contains("moving") ||
                    normalizedState.contains("opponent")
                ) {
                    POST_WAIT_AFTER_LOADING_WAIT_MS
                } else {
                    POST_WAIT_AFTER_WAIT_MS
                }
            }
            isShotAttemptStatus(actionResult.status) -> POST_WAIT_AFTER_SHOT_MS
            normalizedStatus.contains("tap") -> {
                if (actionVerification.checked && actionVerification.changed == true) {
                    POST_WAIT_AFTER_TAP_CHANGED_MS
                } else {
                    POST_WAIT_AFTER_TAP_UNCERTAIN_MS
                }
            }
            normalizedStatus.contains("drag") || normalizedStatus.contains("swipe") -> POST_WAIT_AFTER_DRAG_MS
            normalizedStatus.contains("failed") ||
                normalizedStatus.contains("blocked") ||
                normalizedStatus.contains("missing") -> POST_WAIT_AFTER_FAILED_ACTION_MS
            normalizedOutcome.contains("success") || normalizedOutcome.contains("miss") -> POST_WAIT_AFTER_TAP_CHANGED_MS
            else -> POST_WAIT_DEFAULT_MS
        }
        return min(configuredStepDelayMs, plannedWaitMs)
    }

    private fun actionVerificationSettleMs(status: String): Long {
        val normalized = status.trim().lowercase(Locale.ROOT)
        return when {
            isShotAttemptStatus(status) -> VERIFY_SETTLE_AFTER_SHOT_MS
            normalized.contains("tap") -> VERIFY_SETTLE_AFTER_TAP_MS
            normalized.contains("drag") || normalized.contains("swipe") -> VERIFY_SETTLE_AFTER_DRAG_MS
            else -> VERIFY_SETTLE_DEFAULT_MS
        }
    }

    private fun verifyActionEffect(
        service: ClawAccessibilityService,
        before: ImageSignature,
        actionResult: ActionResult,
        saveFile: File?,
    ): ActionVerification {
        if (!actionResult.performed || !shouldVerifyAction(actionResult.status)) {
            return ActionVerification(false, null, null, "无需验证该动作")
        }
        Thread.sleep(actionVerificationSettleMs(actionResult.status))
        val targetWidth = ScreenshotScaleUtils.targetWidthForMaxLongEdge(
            screenWidth = service.getScreenWidth().takeIf { it > 0 },
            screenHeight = service.getScreenHeight().takeIf { it > 0 },
            maxLongEdge = SCREENSHOT_MAX_LONG_EDGE,
        )
        val after = service.takeScreenshot(1800L, targetWidth)
            ?: return ActionVerification(true, null, null, "动作后截图失败，无法验证")
        return try {
            saveFile?.let { saveScreenshot(after, it) }
            val afterSignature = imageSignature(after)
            val ratio = signatureDifference(before, afterSignature)
            val changed = ratio >= ACTION_CHANGE_THRESHOLD
            ActionVerification(
                checked = true,
                changed = changed,
                changeRatio = ratio,
                detail = "动作后截图差异 ratio=$ratio, threshold=$ACTION_CHANGE_THRESHOLD, changed=$changed",
                afterScreenshot = saveFile?.absolutePath,
            )
        } finally {
            if (!after.isRecycled) after.recycle()
        }
    }

    private fun executeChallengeSafeTap(
        service: ClawAccessibilityService,
        decision: JsonObject,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
    ): ActionResult {
        if (readBooleanField(decision, "challengeResetBallPosition", "challenge_reset_ball_position") == true) {
            return executeChallengeResetBallPositionTap(service, screenW, screenH)
        }
        clickTextNode(service, listOf("重新闯关", "再试一次", "重新挑战", "重试"))?.let { result ->
            return result
        }

        val target = decision.getAsJsonObjectSafe("target")
            ?: decision.getAsJsonObjectSafe("tapPoint")
            ?: decision.getAsJsonObjectSafe("tap_point")
            ?: decision
        val x = toScreenCoordinate(target.get("x")?.asDoubleSafe(), screenW, imageWidth)
        val y = toScreenCoordinate(target.get("y")?.asDoubleSafe(), screenH, imageHeight)
        if (x != null && y != null && hasAnyTextNode(service, listOf("继续编辑")) && isLikelyContinueEditTap(x, y, screenW, screenH)) {
            return ActionResult(
                performed = false,
                status = "challenge_continue_edit_blocked",
                detail = "challenge_mode forbids likely Continue/Edit tap at screen=($x,$y); waiting for retry button instead",
                coordinates = mapOf("screenX" to x, "screenY" to y),
            )
        }
        val screenState = decision.get("screenState")?.asStringSafe()
            ?: decision.get("screen_state")?.asStringSafe()
            ?: ""
        val outcome = decision.get("outcome")?.asStringSafe() ?: ""
        val shouldUseRetryFallback = x == null && y == null && (
            screenState.contains("MISS", ignoreCase = true) ||
                screenState.contains("RETRY", ignoreCase = true) ||
                outcome.equals("miss", ignoreCase = true)
            )
        if (shouldUseRetryFallback) {
            val retryX = (screenW * 0.42).roundToInt().coerceIn(0, screenW - 1)
            val retryY = (screenH * 0.675).roundToInt().coerceIn(0, screenH - 1)
            val ok = service.performTap(retryX, retryY)
            return ActionResult(
                performed = ok,
                status = if (ok) "challenge_retry_fallback_tap_success" else "challenge_retry_fallback_tap_failed",
                detail = "challenge_mode fallback clicked retry button at screen=($retryX,$retryY) for screenState=$screenState outcome=$outcome",
                coordinates = mapOf("screenX" to retryX, "screenY" to retryY, "target" to "retry_fallback"),
            )
        }
        return executeTap(service, decision, imageWidth, imageHeight, screenW, screenH)
    }

    private fun executeChallengeResetBallPositionTap(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int,
    ): ActionResult {
        val resetTexts = listOf("重置球位", "重置球", "重新摆球")
        for (text in resetTexts) {
            val nodes = service.findNodesByText(text, MatchMode.CONTAINS)
            try {
                val node = nodes.firstOrNull { it.isVisibleToUser }
                if (node != null) {
                    val bounds = Rect()
                    node.getBoundsInScreen(bounds)
                    val ok = service.clickNode(node)
                    return ActionResult(
                        performed = ok,
                        status = if (ok) "challenge_reset_ball_position_tap_success" else "challenge_reset_ball_position_tap_failed",
                        detail = "challenge_mode clicked reset ball position text '$text' bounds=$bounds",
                        coordinates = mapOf("text" to text, "x" to bounds.centerX(), "y" to bounds.centerY()),
                    )
                }
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }
        }
        val resetX = (screenW * 0.675).roundToInt().coerceIn(0, screenW - 1)
        val resetY = (screenH * 0.065).roundToInt().coerceIn(0, screenH - 1)
        val ok = service.performTap(resetX, resetY)
        return ActionResult(
            performed = ok,
            status = if (ok) "challenge_reset_ball_position_fallback_tap_success" else "challenge_reset_ball_position_fallback_tap_failed",
            detail = "challenge_mode fallback clicked Reset Ball Position at screen=($resetX,$resetY)",
            coordinates = mapOf("screenX" to resetX, "screenY" to resetY, "target" to "reset_ball_position_fallback"),
        )
    }

    private data class FastTextTarget(
        val text: String,
        val bounds: Rect,
    )

    private data class FallbackTapTarget(
        val rawX: Double,
        val rawY: Double,
        val reason: String,
    )

    private data class RawTapPoint(
        val x: Double,
        val y: Double,
    )

    private fun detectFastDecision(
        service: ClawAccessibilityService,
        bitmap: Bitmap,
        screenW: Int,
        screenH: Int,
        challengeMode: Boolean,
        step: Int,
        hasPreviousShotAttempt: Boolean,
        gameMode: String,
        consecutiveRankedSafetyShots: Int,
        consecutiveLocalSafetyFastShots: Int,
        fastShotPolicy: JsonObject?,
        rejectedCandidateIds: Set<String>,
        trainingArenaMode: Boolean,
        singleBallTrainingMode: Boolean,
        trainingLockedTargetBallCenter: ScreenPoint?,
        trainingPendingTargetBallCenter: ScreenPoint?,
        trainingFallbackDirectionRestored: Boolean,
        trainingReplanDirectionRestored: Boolean,
        trainingCueBallTracker: TrainingCueBallStateMath.Tracker,
        trainingFrameContext: TrainingArenaFrameContext?,
    ): JsonObject? {
        if (challengeMode) {
            detectChallengeSuccessFormDecision(bitmap)?.let { return it }
            detectChallengeRetryDialogDecision(bitmap)?.let { return it }
        }
        detectFastTextDecision(service, screenW, screenH, challengeMode)?.let { return it }
        val tableGreenRatio = greenTableRatio(bitmap)
        if (canUseFastLocalGeometryCandidate(gameMode, hasPreviousShotAttempt, consecutiveRankedSafetyShots, tableGreenRatio)) {
            detectLocalGeometryShotDecision(
                bitmap = bitmap,
                screenW = screenW,
                screenH = screenH,
                step = step,
                gameMode = gameMode,
                challengeMode = challengeMode,
                policy = fastShotPolicy,
                source = "local_geometry_candidate",
                timeoutMs = null,
                rejectedCandidateIds = rejectedCandidateIds,
                trainingArenaMode = trainingArenaMode,
                singleBallTrainingMode = singleBallTrainingMode,
                trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                trainingPendingTargetBallCenter = trainingPendingTargetBallCenter,
                trainingFallbackDirectionRestored = trainingFallbackDirectionRestored,
                trainingReplanDirectionRestored = trainingReplanDirectionRestored,
                trainingCueBallTracker = trainingCueBallTracker,
                trainingFrameContext = trainingFrameContext,
            )?.let { return it }
        }
        if (canUseFastSafetyRepeat(gameMode, hasPreviousShotAttempt, consecutiveRankedSafetyShots, consecutiveLocalSafetyFastShots, tableGreenRatio)) {
            return fastDecision(
                screenState = "FAST_RANKED_REPEAT_SHOT",
                action = "powerShot",
                confidence = 0.68,
                reason = "ranked repeat fallback after repeated unclear pot checks",
            ).apply {
                addProperty("power", FAST_RANKED_REPEAT_POWER)
                addProperty("legalGroup", "unknown")
                addProperty("targetLegal", false)
                addProperty("targetBall", "unknown")
                addProperty("targetPocket", "unknown")
                addProperty("aimLineStatus", "fast_ranked_repeat")
                addProperty("cueLineHitsTargetBall", false)
                addProperty("targetBallExtensionLineVisible", false)
                addProperty("targetLineEntersPocket", false)
                addProperty("rankedUnclearTargetShot", true)
                addProperty("rankedUnclearTargetReason", "ranked_repeat_unclear_pot_keep_full_power_shooting")
                addProperty("fastDecisionSource", "local_ranked_repeat_policy")
                addProperty("fastSafetyStreak", consecutiveRankedSafetyShots)
                addProperty("greenTableRatio", roundMetric(tableGreenRatio))
            }
        }
        if (!shouldRunFastOcr(tableGreenRatio, step, hasPreviousShotAttempt)) return null
        val startMs = System.currentTimeMillis()
        val hits = MlKitOcrUtils.recognizeText(bitmap, timeoutMs = 1200L)
        val elapsedMs = System.currentTimeMillis() - startMs
        if (hits.isEmpty()) return null
        return detectFastOcrDecision(hits, bitmap.width, bitmap.height, hasPreviousShotAttempt, challengeMode)?.apply {
            addProperty("fastDecision", true)
            addProperty("fastDecisionSource", "ocr")
            addProperty("fastOcrLatencyMs", elapsedMs)
        }
    }

    private fun detectChallengeSuccessFormDecision(bitmap: Bitmap): JsonObject? {
        val width = bitmap.width
        val height = bitmap.height
        val panel = Rect(
            (width * 0.30).roundToInt(),
            (height * 0.20).roundToInt(),
            (width * 0.70).roundToInt(),
            (height * 0.80).roundToInt(),
        )
        val blueButton = Rect(
            (width * 0.34).roundToInt(),
            (height * 0.68).roundToInt(),
            (width * 0.49).roundToInt(),
            (height * 0.80).roundToInt(),
        )
        val yellowButton = Rect(
            (width * 0.53).roundToInt(),
            (height * 0.68).roundToInt(),
            (width * 0.67).roundToInt(),
            (height * 0.80).roundToInt(),
        )
        val inputFields = Rect(
            (width * 0.42).roundToInt(),
            (height * 0.30).roundToInt(),
            (width * 0.61).roundToInt(),
            (height * 0.52).roundToInt(),
        )
        val lightPanelRatio = bitmapRegionRatio(bitmap, panel) { pixel ->
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            red >= 155 && green >= 155 && blue >= 155
        }
        val blueButtonRatio = bitmapRegionRatio(bitmap, blueButton) { pixel ->
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            green >= 130 && blue >= 150 && red <= 90 && blue >= red + 70
        }
        val yellowButtonRatio = bitmapRegionRatio(bitmap, yellowButton) { pixel ->
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            red >= 180 && green >= 145 && blue <= 130 && red >= blue + 70
        }
        val inputFieldRatio = bitmapRegionRatio(bitmap, inputFields) { pixel ->
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            red in 70..190 &&
                kotlin.math.abs(red - green) <= 18 &&
                kotlin.math.abs(red - blue) <= 18 &&
                kotlin.math.abs(green - blue) <= 18
        }
        if (
            lightPanelRatio < 0.45 ||
            blueButtonRatio < 0.30 ||
            yellowButtonRatio < 0.32 ||
            inputFieldRatio < 0.45
        ) return null
        return fastDecision(
            screenState = "CHALLENGE_SUCCESS",
            action = "finish",
            confidence = 0.96,
            reason = "local image detected Fill Game Info form: lightPanel=${roundMetric(lightPanelRatio, 3)} blue=${roundMetric(blueButtonRatio, 3)} yellow=${roundMetric(yellowButtonRatio, 3)} fields=${roundMetric(inputFieldRatio, 3)}",
        ).apply {
            addProperty("outcome", "success")
            addProperty("challengeSuccess", true)
            addProperty("challengeSuccessFormLocalImage", true)
            addProperty("fastDecisionSource", "local_challenge_success_form")
        }
    }

    private fun detectChallengeRetryDialogDecision(bitmap: Bitmap): JsonObject? {
        val width = bitmap.width
        val height = bitmap.height
        val panel = Rect(
            (width * 0.32).roundToInt(),
            (height * 0.30).roundToInt(),
            (width * 0.68).roundToInt(),
            (height * 0.70).roundToInt(),
        )
        val blueButton = Rect(
            (width * 0.32).roundToInt(),
            (height * 0.61).roundToInt(),
            (width * 0.51).roundToInt(),
            (height * 0.73).roundToInt(),
        )
        val yellowButton = Rect(
            (width * 0.49).roundToInt(),
            (height * 0.61).roundToInt(),
            (width * 0.68).roundToInt(),
            (height * 0.73).roundToInt(),
        )
        val lightPanelRatio = bitmapRegionRatio(bitmap, panel) { pixel ->
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            red >= 155 && green >= 155 && blue >= 155
        }
        val blueButtonRatio = bitmapRegionRatio(bitmap, blueButton) { pixel ->
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            green >= 130 && blue >= 150 && red <= 90 && blue >= red + 70
        }
        val yellowButtonRatio = bitmapRegionRatio(bitmap, yellowButton) { pixel ->
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            red >= 180 && green >= 145 && blue <= 130 && red >= blue + 70
        }
        if (lightPanelRatio < 0.38 || blueButtonRatio < 0.24 || yellowButtonRatio < 0.24) return null
        return fastDecision(
            screenState = "MISS_RETRY",
            action = "tap",
            confidence = 0.93,
            reason = "local image detected challenge retry dialog: lightPanel=${roundMetric(lightPanelRatio, 3)} blue=${roundMetric(blueButtonRatio, 3)} yellow=${roundMetric(yellowButtonRatio, 3)}",
        ).apply {
            addProperty("outcome", "miss")
            addProperty("tapTarget", "retry")
            addProperty("challengeRetryDialogLocalImage", true)
            addProperty("fastDecisionSource", "local_challenge_retry_dialog")
        }
    }

    private inline fun bitmapRegionRatio(bitmap: Bitmap, rawRect: Rect, predicate: (Int) -> Boolean): Double {
        val left = rawRect.left.coerceIn(0, bitmap.width - 1)
        val top = rawRect.top.coerceIn(0, bitmap.height - 1)
        val right = rawRect.right.coerceIn(left + 1, bitmap.width)
        val bottom = rawRect.bottom.coerceIn(top + 1, bitmap.height)
        var hits = 0
        var total = 0
        for (y in top until bottom) {
            for (x in left until right) {
                total += 1
                if (predicate(bitmap.getPixel(x, y))) hits += 1
            }
        }
        return hits.toDouble() / total.coerceAtLeast(1)
    }

    private fun shouldRunFastOcr(tableGreenRatio: Double, step: Int, hasPreviousShotAttempt: Boolean): Boolean {
        if (step <= 8 || !hasPreviousShotAttempt) return true
        return tableGreenRatio < 0.18
    }

    private fun canUseFastSafetyRepeat(
        gameMode: String,
        hasPreviousShotAttempt: Boolean,
        consecutiveRankedSafetyShots: Int,
        consecutiveLocalSafetyFastShots: Int,
        tableGreenRatio: Double,
    ): Boolean {
        return gameMode.equals("8_ball_ranked", ignoreCase = true) &&
            hasPreviousShotAttempt &&
            consecutiveRankedSafetyShots >= FAST_SAFETY_REPEAT_MIN_STREAK &&
            consecutiveLocalSafetyFastShots < FAST_SAFETY_REPEAT_MAX_BURST &&
            tableGreenRatio >= 0.18
    }

    private fun canUseFastLocalGeometryCandidate(
        gameMode: String,
        hasPreviousShotAttempt: Boolean,
        consecutiveRankedSafetyShots: Int,
        tableGreenRatio: Double,
    ): Boolean {
        return isSharedPottingGameMode(gameMode) &&
            tableGreenRatio >= 0.18
    }

    private fun greenTableRatio(bitmap: Bitmap): Double {
        val xStep = max(1, bitmap.width / 36)
        val yStep = max(1, bitmap.height / 18)
        var green = 0
        var total = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                if (isTableFeltPixel(pixel)) {
                    green += 1
                }
                total += 1
                x += xStep
            }
            y += yStep
        }
        return if (total > 0) green.toDouble() / total else 0.0
    }

    private fun detectFastOcrDecision(
        hits: List<MlKitOcrUtils.OcrHit>,
        imageWidth: Int,
        imageHeight: Int,
        hasPreviousShotAttempt: Boolean,
        challengeMode: Boolean,
    ): JsonObject? {
        val compactText = hits.joinToString("|") { it.text }
            .replace(" ", "")
            .replace("\n", "")
        if (challengeMode) {
            detectChallengeModeOcrDecision(compactText, hits, imageWidth, imageHeight, hasPreviousShotAttempt)?.let { return it }
            return null
        }
        if (looksLikeFullGameSettlement(compactText)) {
            return fastDecision(
                screenState = "GAME_OVER",
                action = "finish",
                confidence = 0.96,
                reason = "ocr settlement/result page",
            ).apply {
                addProperty("outcome", if (compactText.contains("胜利")) "success" else if (compactText.contains("失败")) "failure" else "unknown")
            }
        }
        if (!hasPreviousShotAttempt && (compactText.contains("球杆能量") || compactText.contains("点击继续"))) {
            findOcrTapPoint(hits, imageWidth, imageHeight, listOf("点击继续"))?.let { point ->
                return fastDecision("CUE_ENERGY_POPUP", "tap", 0.94, "ocr cue energy continue", point)
            }
            return fastDecision("CUE_ENERGY_POPUP", "tap", 0.82, "ocr cue energy continue fallback", RawTapPoint(580.0, 680.0))
        }
        if (!hasPreviousShotAttempt) findOcrTapPoint(hits, imageWidth, imageHeight, listOf("直接进入"))?.let { point ->
            return fastDecision("CUE_TRIAL_POPUP", "tap", 0.92, "ocr direct enter", point)
        }
        if (!hasPreviousShotAttempt && (compactText.contains("球杆免费") || compactText.contains("免费试用"))) {
            return fastDecision("CUE_TRIAL_POPUP", "tap", 0.78, "ocr cue trial fallback", RawTapPoint(500.0, 930.0))
        }
        if (!hasPreviousShotAttempt && (
                compactText.contains("无尽好礼") ||
                    compactText.contains("限时无尽") ||
                    compactText.contains("免费领取")
                )
        ) {
            return fastDecision("GIFT_POPUP", "tap", 0.86, "ocr gift popup close", RawTapPoint(214.0, 102.0))
        }
        if (!hasPreviousShotAttempt && (
                compactText.contains("晋级赛") ||
                    compactText.contains("保级赛") ||
                    compactText.contains("不再扣星") ||
                    compactText.contains("本场比赛")
                ) && compactText.contains("开始")
        ) {
            return fastDecision("RANKED_LOBBY_PROMOTION_POPUP", "tap", 0.9, "ocr ranked promotion popup start", RawTapPoint(500.0, 845.0))
        }
        if (!hasPreviousShotAttempt) findOcrTapPoint(hits, imageWidth, imageHeight, listOf("开始比赛", "开始匹配", "开始游戏"))?.let { point ->
            return fastDecision("RANKED_LOBBY", "tap", 0.9, "ocr start match", point)
        }
        if (!hasPreviousShotAttempt && (compactText.contains("8球排位赛") || compactText.contains("8球排位"))) {
            return fastDecision("MODE_SELECT", "tap", 0.72, "ocr 8ball ranked card", RawTapPoint(145.0, 610.0))
        }
        if (compactText.contains("匹配中") || compactText.contains("匹配对手") || compactText.contains("加载中")) {
            return fastDecision("MATCHING", "wait", 0.9, "ocr matching/loading")
        }
        if (compactText.contains("等级提升")) {
            findOcrTapPoint(hits, imageWidth, imageHeight, listOf("确定", "确认"))?.let { point ->
                return fastDecision("LEVEL_UP_POPUP", "tap", 0.9, "ocr level up confirm", point)
            }
            return fastDecision("LEVEL_UP_POPUP", "tap", 0.76, "ocr level up fallback", RawTapPoint(595.0, 725.0))
        }
        if (!hasPreviousShotAttempt && (compactText.contains("确定") || compactText.contains("确认"))) {
            findOcrTapPoint(hits, imageWidth, imageHeight, listOf("确定", "确认"))?.let { point ->
                return fastDecision("CONFIRM_POPUP", "tap", 0.72, "ocr generic confirm", point)
            }
        }
        return null
    }

    private fun detectChallengeModeOcrDecision(
        compactText: String,
        hits: List<MlKitOcrUtils.OcrHit>,
        imageWidth: Int,
        imageHeight: Int,
        hasPreviousShotAttempt: Boolean,
    ): JsonObject? {
        if (compactText.contains("填写球局信息") || compactText.contains("球局信息")) {
            return fastDecision(
                screenState = "CHALLENGE_SUCCESS",
                action = "finish",
                confidence = 0.97,
                reason = "ocr challenge success fill-game-info form",
            ).apply {
                addProperty("outcome", "success")
                addProperty("challengeSuccess", true)
            }
        }
        if (compactText.contains("重新闯关") || compactText.contains("再试一次") || compactText.contains("闯关成功才能完成关卡创建")) {
            val point = findOcrTapPoint(hits, imageWidth, imageHeight, listOf("重新闯关", "再试一次", "重试"))
            return fastDecision(
                screenState = "MISS_RETRY",
                action = "tap",
                confidence = 0.94,
                reason = "ocr challenge retry/fail dialog",
                tapPoint = point,
            ).apply {
                addProperty("outcome", "miss")
                addProperty("tapTarget", "retry")
                addProperty("challengeRetryDialogOcr", true)
            }
        }
        if (looksLikeFullGameSettlement(compactText)) {
            return fastDecision(
                screenState = "CHALLENGE_WRONG_RANKED_RESULT_RECOVERY",
                action = "back",
                confidence = 0.88,
                reason = "challenge mode saw ranked/full-game settlement; press back instead of confirming result",
            ).apply {
                addProperty("outcome", "wrong_mode_failure")
                addProperty("challengeWrongModeRecovery", true)
            }
        }
        if (!hasPreviousShotAttempt && looksLikeRankedEntryOrPromotion(compactText)) {
            return fastDecision(
                screenState = "CHALLENGE_WRONG_RANKED_ENTRY_RECOVERY",
                action = "back",
                confidence = 0.86,
                reason = "challenge mode rejected ranked lobby/promotion/matching entry",
            ).apply {
                addProperty("challengeWrongModeRecovery", true)
                addProperty("rankedEntryTextDetected", true)
            }
        }
        return null
    }

    private fun looksLikeRankedEntryOrPromotion(compactText: String): Boolean {
        val hasRankedText = compactText.contains("8球排位") ||
            compactText.contains("排位赛") ||
            compactText.contains("晋级赛") ||
            compactText.contains("保级赛") ||
            compactText.contains("不再扣星") ||
            compactText.contains("本场比赛") ||
            compactText.contains("匹配对手") ||
            compactText.contains("匹配中")
        val hasRankedAction = compactText.contains("开始比赛") ||
            compactText.contains("开始匹配") ||
            compactText.contains("开始游戏")
        return hasRankedText || (hasRankedAction && (compactText.contains("排位") || compactText.contains("匹配") || compactText.contains("晋级") || compactText.contains("保级")))
    }

    private fun looksLikeFullGameSettlement(compactText: String): Boolean {
        val hasResult = compactText.contains("失败") ||
            compactText.contains("胜利") ||
            compactText.contains("总时间完") ||
            compactText.contains("结算")
        val hasSettlementAction = compactText.contains("对局分享") ||
            compactText.contains("添加对手") ||
            compactText.contains("再来一局") ||
            compactText.contains("返回大厅") ||
            compactText.contains("总时间完") ||
            (compactText.contains("确定") && (compactText.contains("进球") || compactText.contains("连杆") || compactText.contains("100分")))
        return hasResult && hasSettlementAction
    }

    private fun findOcrTapPoint(
        hits: List<MlKitOcrUtils.OcrHit>,
        imageWidth: Int,
        imageHeight: Int,
        keywords: List<String>,
    ): RawTapPoint? {
        for (keyword in keywords) {
            val hit = hits.firstOrNull { it.text.replace(" ", "").contains(keyword) } ?: continue
            return RawTapPoint(
                x = hit.boundingBox.centerX() * COORDINATE_SCALE / imageWidth.coerceAtLeast(1),
                y = hit.boundingBox.centerY() * COORDINATE_SCALE / imageHeight.coerceAtLeast(1),
            )
        }
        return null
    }

    private fun fastDecision(
        screenState: String,
        action: String,
        confidence: Double,
        reason: String,
        tapPoint: RawTapPoint? = null,
    ): JsonObject = JsonObject().apply {
        addProperty("screenState", screenState)
        addProperty("action", action)
        addProperty("confidence", confidence)
        addProperty("reason", reason)
        addProperty("fastDecision", true)
        tapPoint?.let { point ->
            add("target", JsonObject().apply {
                addProperty("x", point.x)
                addProperty("y", point.y)
            })
        }
    }

    private fun detectFastTextDecision(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int,
        challengeMode: Boolean,
    ): JsonObject? {
        val targets = if (challengeMode) FAST_CHALLENGE_TEXT_TAP_TARGETS else FAST_TEXT_TAP_TARGETS
        val target = findVisibleTextTarget(service, targets) ?: return null
        val rawX = target.bounds.centerX() * COORDINATE_SCALE / screenW.coerceAtLeast(1)
        val rawY = target.bounds.centerY() * COORDINATE_SCALE / screenH.coerceAtLeast(1)
        return JsonObject().apply {
            addProperty("screenState", if (challengeMode) "FAST_CHALLENGE_TEXT_RETRY_OR_POPUP" else "FAST_TEXT_START_OR_POPUP")
            addProperty("action", "tap")
            add("target", JsonObject().apply {
                addProperty("x", rawX)
                addProperty("y", rawY)
            })
            addProperty("confidence", 0.88)
            addProperty("reason", "fast text '${target.text}' bounds=${target.bounds} challengeMode=$challengeMode")
            if (challengeMode && target.text in listOf("重新闯关", "再试一次", "重新挑战", "重试")) {
                addProperty("outcome", "miss")
                addProperty("tapTarget", "retry")
            }
        }
    }

    private fun findVisibleTextTarget(service: ClawAccessibilityService, texts: List<String>): FastTextTarget? {
        for (text in texts) {
            val nodes = service.findNodesByText(text, MatchMode.CONTAINS)
            try {
                val node = nodes.firstOrNull { it.isVisibleToUser } ?: continue
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (!bounds.isEmpty) return FastTextTarget(text, Rect(bounds))
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }
        }
        return null
    }

    private fun clickTextNode(service: ClawAccessibilityService, texts: List<String>): ActionResult? {
        for (text in texts) {
            val nodes = service.findNodesByText(text, MatchMode.CONTAINS)
            try {
                val node = nodes.firstOrNull { it.isVisibleToUser }
                if (node != null) {
                    val bounds = Rect()
                    node.getBoundsInScreen(bounds)
                    val ok = service.clickNode(node)
                    return ActionResult(
                        performed = ok,
                        status = if (ok) "challenge_retry_text_tap_success" else "challenge_retry_text_tap_failed",
                        detail = "challenge_mode clicked retry text '$text' bounds=$bounds",
                        coordinates = mapOf("text" to text, "x" to bounds.centerX(), "y" to bounds.centerY()),
                    )
                }
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }
        }
        return null
    }

    private fun hasAnyTextNode(service: ClawAccessibilityService, texts: List<String>): Boolean {
        for (text in texts) {
            val nodes = service.findNodesByText(text, MatchMode.CONTAINS)
            try {
                if (nodes.any { it.isVisibleToUser }) return true
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }
        }
        return false
    }

    private fun isLikelyContinueEditTap(x: Int, y: Int, screenW: Int, screenH: Int): Boolean {
        val lowerHalf = y >= screenH * 0.45
        val leftButtonArea = x <= screenW * 0.52
        return lowerHalf && leftButtonArea
    }

    private fun executeTap(
        service: ClawAccessibilityService,
        decision: JsonObject,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
    ): ActionResult {
        val target = decision.getAsJsonObjectSafe("target")
            ?: decision.getAsJsonObjectSafe("tapPoint")
            ?: decision.getAsJsonObjectSafe("tap_point")
            ?: decision
        val fallback = if (target.get("x")?.asDoubleSafe() == null || target.get("y")?.asDoubleSafe() == null) {
            fallbackTapTargetForMissingCoordinate(service, decision, screenW, screenH)
        } else {
            null
        }
        val rawX = target.get("x")?.asDoubleSafe() ?: fallback?.rawX
        val rawY = target.get("y")?.asDoubleSafe() ?: fallback?.rawY
        val convertedX = toScreenCoordinateDebug(rawX, screenW, imageWidth)
        val convertedY = toScreenCoordinateDebug(rawY, screenH, imageHeight)
        val x = convertedX.value
        val y = convertedY.value
        if (x == null || y == null) {
            waitInsteadOfMissingTap(decision)?.let { return it }
            return ActionResult(false, "missing_coordinate", "点击动作缺少 target.x/target.y, raw=($rawX,$rawY)")
        }
        val gestureOk = service.performTap(x, y)
        val shellOk = if (!gestureOk) service.shellTap(x, y) else false
        val ok = gestureOk || shellOk
        return ActionResult(
            performed = ok,
            status = if (ok && fallback != null) "tap_fallback_success" else if (ok) "tap_success" else "tap_failed",
            detail = "点击 raw1000=($rawX,$rawY), mode=(${convertedX.mode},${convertedY.mode}), image=${imageWidth}x${imageHeight}, screen=${screenW}x${screenH}, screen=($x,$y), fallback=${fallback?.reason}, gestureOk=$gestureOk, shellOk=$shellOk",
            coordinates = mapOf(
                "rawX" to rawX,
                "rawY" to rawY,
                "screenX" to x,
                "screenY" to y,
                "xMode" to convertedX.mode,
                "yMode" to convertedY.mode,
                "fallback" to fallback?.reason,
            )
        )
    }

    private fun fallbackTapTargetForMissingCoordinate(
        service: ClawAccessibilityService,
        decision: JsonObject,
        screenW: Int,
        screenH: Int,
    ): FallbackTapTarget? {
        val screenState = decision.get("screenState")?.asStringSafe()
            ?: decision.get("screen_state")?.asStringSafe()
            ?: ""
        val outcome = decision.get("outcome")?.asStringSafe()
        if (isFullGameSettlementScreen(screenState, outcome)) return null
        findVisibleTextTarget(service, FAST_TEXT_TAP_TARGETS)?.let { target ->
            return FallbackTapTarget(
                rawX = target.bounds.centerX() * COORDINATE_SCALE / screenW.coerceAtLeast(1),
                rawY = target.bounds.centerY() * COORDINATE_SCALE / screenH.coerceAtLeast(1),
                reason = "visible_text_${target.text}",
            )
        }
        val normalized = screenState.trim().lowercase(Locale.ROOT)
            .replace("-", "_")
            .replace(" ", "_")
        val targetText = decision.get("target")?.asStringSafe()?.trim()?.lowercase(Locale.ROOT) ?: ""
        if (normalized.contains("miss") || normalized.contains("retry") || outcome.equals("miss", ignoreCase = true) || targetText.contains("retry")) {
            return FallbackTapTarget(420.0, 675.0, "challenge_retry_blue_button")
        }
        if (normalized.contains("login_timeout") || normalized.contains("timeout_dialog") || normalized.contains("connection_timeout")) {
            return FallbackTapTarget(500.0, 680.0, "login_timeout_confirm_button")
        }
        if (normalized.contains("system_permission") || normalized.contains("permission_panel") || normalized.contains("current_task")) {
            return FallbackTapTarget(500.0, 900.0, "system_permission_end_current_task_button")
        }
        if (normalized.contains("mode_select")) {
            return FallbackTapTarget(145.0, 610.0, "8_ball_ranked_mode_card")
        }
        if (normalized == "start_screen" || normalized.contains("game_start") || normalized.contains("home_start")) {
            return FallbackTapTarget(500.0, 930.0, "generic_start_button")
        }
        if (normalized.contains("start_promo") || normalized.contains("start_dialog") || normalized.contains("trial") || normalized.contains("cue_trial")) {
            return FallbackTapTarget(500.0, 930.0, "cue_trial_direct_enter_button")
        }
        if (normalized.contains("cue_energy")) {
            return FallbackTapTarget(580.0, 680.0, "cue_energy_continue_button")
        }
        if (normalized == "popup") {
            return FallbackTapTarget(214.0, 102.0, "unknown_popup_close_button")
        }
        if (normalized.contains("popup_confirm")) {
            return FallbackTapTarget(500.0, 680.0, "popup_confirm_button")
        }
        if (normalized.contains("popup_ad")) {
            return FallbackTapTarget(214.0, 102.0, "popup_ad_close_button")
        }
        if (normalized.contains("level_up") || normalized.contains("dialog_confirm")) {
            return FallbackTapTarget(595.0, 725.0, "non_settlement_confirm_button")
        }
        val rankedStartState = normalized.contains("ranked") && (
            normalized.contains("lobby") ||
                normalized.contains("start") ||
                normalized.contains("match")
            )
        if (rankedStartState || normalized == "lobby_ranked") {
            return FallbackTapTarget(500.0, 930.0, "ranked_start_button")
        }
        return null
    }

    private fun waitInsteadOfMissingTap(decision: JsonObject): ActionResult? {
        val screenState = decision.get("screenState")?.asStringSafe()
            ?: decision.get("screen_state")?.asStringSafe()
            ?: ""
        val normalized = screenState.trim().lowercase(Locale.ROOT)
            .replace("-", "_")
            .replace(" ", "_")
        val shouldWait = normalized.contains("matching") ||
            normalized.contains("match_loading") ||
            normalized.contains("loading") ||
            normalized.contains("opponent") ||
            normalized.contains("waiting")
        if (!shouldWait) return null
        return ActionResult(false, "wait", "tap without coordinates on transient state=$screenState; wait instead")
    }

    private fun executePowerShot(
        service: ClawAccessibilityService,
        decision: JsonObject,
        screenW: Int,
        screenH: Int,
        power: Double? = null,
    ): ActionResult {
        val requestedPower = power
            ?: decision.get("power")?.asDoubleSafe()
            ?: decision.get("shotPower")?.asDoubleSafe()
            ?: decision.get("shot_power")?.asDoubleSafe()
            ?: 1.0
        val normalizedPower = requestedPower.coerceIn(0.2, 1.0)
        val durationMs = 650L

        val x = (screenW * POWER_BAR_X_RATIO).roundToInt().coerceIn(0, screenW - 1)
        val startY = (screenH * POWER_BAR_START_Y_RATIO).roundToInt().coerceIn(0, screenH - 1)
        val maxEndY = (screenH * POWER_BAR_END_Y_RATIO).roundToInt().coerceIn(0, screenH - 1)
        val endY = (startY + (maxEndY - startY) * normalizedPower).roundToInt().coerceIn(startY + 1, maxEndY)

        val ok = service.performSwipe(x, startY, x, endY, durationMs)
        return ActionResult(
            performed = ok,
            status = if (ok) "power_shot_success" else "power_shot_failed",
            detail = "右侧蓄力条下拉击球 screen=($x,$startY)->($x,$endY), power=$normalizedPower, durationMs=$durationMs",
            coordinates = mapOf(
                "fromX" to x,
                "fromY" to startY,
                "toX" to x,
                "toY" to endY,
                "requestedPower" to requestedPower,
                "executedPower" to normalizedPower,
                "power" to normalizedPower,
            )
        )
    }

    private fun executeAimAndShot(
        service: ClawAccessibilityService,
        decision: JsonObject,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
        enableAimControl: Boolean,
        enableSpinControl: Boolean,
        strictAimConfirmation: Boolean,
    ): ActionResult {
        if (strictAimConfirmation) {
            val target = decision.getAsJsonObjectSafe("target") ?: decision
            val hasMovement = aimDragDistance1000(target) > 8.0
            if (hasMovement) {
                if (!enableAimControl) {
                    return ActionResult(false, "aim_control_disabled", "aimAndShot 请求调整方向，但 enable_aim_control=false")
                }
                val aimOnly = executeAimDrag(service, decision, imageWidth, imageHeight, screenW, screenH)
                return ActionResult(
                    performed = aimOnly.performed,
                    status = if (aimOnly.performed) "aim_drag_pending_confirmation" else aimOnly.status,
                    detail = "严格瞄准确认模式：aimAndShot 被降级为只调方向，等待下一帧确认延长线指向袋口 | ${aimOnly.detail}",
                    coordinates = aimOnly.coordinates,
                )
            }
            val guard = guardPowerShotByAimConfirmation(decision, enableAimControl, strictAimConfirmation)
            if (guard != null) return guard
        }

        val spin = decision.get("spin")?.asStringSafe()?.trim().orEmpty()
        val spinResult = if (spin.isNotEmpty() && !spin.equals("center", ignoreCase = true)) {
            if (!enableSpinControl) {
                return ActionResult(false, "spin_control_disabled", "aimAndShot 请求 spin=$spin，但 enable_spin_control=false")
            }
            executeSetSpin(service, decision, screenW, screenH).also { result ->
                if (!result.performed) return result
                Thread.sleep(250L)
            }
        } else {
            null
        }

        val aimResult = if (decision.getAsJsonObjectSafe("target") != null || hasAimCoordinates(decision)) {
            if (!enableAimControl) {
                return ActionResult(false, "aim_control_disabled", "aimAndShot 请求调整方向，但 enable_aim_control=false")
            }
            executeAimDrag(service, decision, imageWidth, imageHeight, screenW, screenH).also { result ->
                if (!result.performed) return result
                Thread.sleep(300L)
            }
        } else {
            null
        }

        val shotResult = executePowerShot(service, decision, screenW, screenH)
        return ActionResult(
            performed = shotResult.performed,
            status = if (shotResult.performed) "aim_and_shot_success" else "aim_and_shot_failed",
            detail = listOfNotNull(
                spinResult?.detail,
                aimResult?.detail,
                shotResult.detail,
            ).joinToString(" | "),
            coordinates = mapOf(
                "spin" to spin.takeIf { it.isNotEmpty() },
                "spinResult" to spinResult?.status,
                "aimResult" to aimResult?.status,
                "shot" to shotResult.coordinates,
            )
        )
    }

    private fun guardPowerShotByAimConfirmation(
        decision: JsonObject,
        enableAimControl: Boolean,
        strictAimConfirmation: Boolean,
    ): ActionResult? {
        if (!enableAimControl || !strictAimConfirmation) return null
        val aimLineStatus = decision.get("aimLineStatus")?.asStringSafe()
            ?: decision.get("aim_line_status")?.asStringSafe()
        val targetBall = decision.get("targetBall")?.asStringSafe()
            ?: decision.get("target_ball")?.asStringSafe()
        val targetPocket = decision.get("targetPocket")?.asStringSafe()
            ?: decision.get("target_pocket")?.asStringSafe()
        val cueLineHitsTargetBall = decision.get("cueLineHitsTargetBall")?.asBooleanSafe()
            ?: decision.get("cue_line_hits_target_ball")?.asBooleanSafe()
        val targetBallExtensionLineVisible = decision.get("targetBallExtensionLineVisible")?.asBooleanSafe()
            ?: decision.get("target_ball_extension_line_visible")?.asBooleanSafe()
        val targetLineEntersPocket = decision.get("targetLineEntersPocket")?.asBooleanSafe()
            ?: decision.get("target_line_enters_pocket")?.asBooleanSafe()
        val aligned = aimLineStatus.equals("aligned_to_pocket", ignoreCase = true) ||
            aimLineStatus.equals("aligned", ignoreCase = true)
        if (aligned &&
            !targetBall.isNullOrBlank() &&
            !targetPocket.isNullOrBlank() &&
            cueLineHitsTargetBall == true &&
            targetBallExtensionLineVisible == true &&
            targetLineEntersPocket == true
        ) return null
        return ActionResult(
            performed = false,
            status = "aim_alignment_required",
            detail = "严格瞄准确认模式：未确认白球撞到目标球且目标球按半径余量能进袋，拒绝击球 targetBall=$targetBall targetPocket=$targetPocket aimLineStatus=$aimLineStatus cueLineHitsTargetBall=$cueLineHitsTargetBall targetBallExtensionLineVisible=$targetBallExtensionLineVisible targetLineEntersPocket=$targetLineEntersPocket",
        )
    }

    private data class ScreenPoint(
        val x: Int,
        val y: Int,
    )

    private data class GuideLineDetection(
        val angleRadians: Double,
        val hitRatio: Double,
        val hits: Int,
        val samples: Int,
        val handle: ScreenPoint,
        val longestRun: Int = 0,
        val source: String = "guide",
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "angleDeg" to Math.toDegrees(angleRadians),
            "hitRatio" to hitRatio,
            "hits" to hits,
            "samples" to samples,
            "longestRun" to longestRun,
            "source" to source,
            "handle" to mapOf("x" to handle.x, "y" to handle.y),
        )
    }

    private data class PocketRayCheck(
        val forward: Boolean,
        val distanceToRay: Double,
        val tolerance: Double,
        val pocketOpeningRadius: Double,
        val requiredClearance: Double,
        val requiredPositiveClearance: Double,
        val clearanceMargin: Double,
        val aimPoint: ScreenPoint,
        val aligned: Boolean,
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "forward" to forward,
            "distanceToRay" to kotlin.math.round(distanceToRay * 100.0) / 100.0,
            "tolerance" to kotlin.math.round(tolerance * 100.0) / 100.0,
            "pocketOpeningRadius" to kotlin.math.round(pocketOpeningRadius * 100.0) / 100.0,
            "requiredClearance" to kotlin.math.round(requiredClearance * 100.0) / 100.0,
            "requiredPositiveClearance" to kotlin.math.round(requiredPositiveClearance * 100.0) / 100.0,
            "clearanceMargin" to kotlin.math.round(clearanceMargin * 100.0) / 100.0,
            "aimPoint" to mapOf("x" to aimPoint.x, "y" to aimPoint.y),
            "aligned" to aligned,
        )
    }

    private data class RayPointCheck(
        val forward: Boolean,
        val distanceToRay: Double,
        val tolerance: Double,
        val aimPoint: ScreenPoint,
        val aligned: Boolean,
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "forward" to forward,
            "distanceToRay" to kotlin.math.round(distanceToRay * 100.0) / 100.0,
            "tolerance" to kotlin.math.round(tolerance * 100.0) / 100.0,
            "aimPoint" to mapOf("x" to aimPoint.x, "y" to aimPoint.y),
            "aligned" to aligned,
        )
    }

    private data class ObservedImpactGeometry(
        val cueGuide: GuideLineDetection,
        val observedGhostBall: ScreenPoint,
        val targetDirectionRadians: Double,
        val plannedGhostDeltaPx: Double,
        val cueLineDistanceToTargetPx: Double,
    ) {
        private fun rounded(value: Double): Double = kotlin.math.round(value * 100.0) / 100.0

        fun targetPrediction(): GuideLineDetection = GuideLineDetection(
            angleRadians = targetDirectionRadians,
            hitRatio = cueGuide.hitRatio,
            hits = cueGuide.hits,
            samples = cueGuide.samples,
            handle = observedGhostBall,
            longestRun = cueGuide.longestRun,
            source = "observed_impact_geometry",
        )

        fun toMap(): Map<String, Any?> = mapOf(
            "cueGuide" to cueGuide.toMap(),
            "observedGhostBall" to mapOf("x" to observedGhostBall.x, "y" to observedGhostBall.y),
            "targetDirectionDeg" to rounded(Math.toDegrees(targetDirectionRadians)),
            "plannedGhostDeltaPx" to rounded(plannedGhostDeltaPx),
            "cueLineDistanceToTargetPx" to rounded(cueLineDistanceToTargetPx),
        )
    }

    private data class LineClickAimConfirmation(
        val checked: Boolean,
        val aligned: Boolean?,
        val detection: GuideLineDetection?,
        val cueGhostCheck: RayPointCheck?,
        val directTargetPrediction: GuideLineDetection?,
        val separation90TargetPrediction: GuideLineDetection?,
        val targetPrediction: GuideLineDetection?,
        val targetPocketCheck: PocketRayCheck?,
        val targetPredictionAngleErrorDeg: Double?,
        val targetPredictionStrongEnough: Boolean,
        val targetPredictionAssociatedWithTargetBall: Boolean,
        val targetPredictionAssociationDetail: String?,
        val physicsTargetDirectionDeg: Double?,
        val observedTargetPredictionDirectionDeg: Double?,
        val impactGeometryDirectionErrorDeg: Double?,
        val observedTargetLineAnchoredToImpact: Boolean,
        val observedTargetLineMatchesImpactGeometry: Boolean,
        val predictionLineIdentityConfirmed: Boolean,
        val observedLineMatchesPocket: Boolean,
        val targetPotPathConfirmed: Boolean,
        val trainingSafePocketCheck: TrainingSafePocketMath.Result?,
        val observedImpact: ObservedImpactGeometry?,
        val observedImpactTemporalStable: Boolean?,
        val directionKnob: ScreenPoint?,
        val closeEnough: Boolean,
        val screenshot: String?,
        val detail: String,
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "checked" to checked,
            "aligned" to aligned,
            "detection" to detection?.toMap(),
            "cueGhostCheck" to cueGhostCheck?.toMap(),
            "directTargetPrediction" to directTargetPrediction?.toMap(),
            "separation90TargetPrediction" to separation90TargetPrediction?.toMap(),
            "targetPrediction" to targetPrediction?.toMap(),
            "targetPocketCheck" to targetPocketCheck?.toMap(),
            "targetPredictionAngleErrorDeg" to targetPredictionAngleErrorDeg?.let { kotlin.math.round(it * 100.0) / 100.0 },
            "targetPredictionStrongEnough" to targetPredictionStrongEnough,
            "targetPredictionAssociatedWithTargetBall" to targetPredictionAssociatedWithTargetBall,
            "targetPredictionAssociationDetail" to targetPredictionAssociationDetail,
            "physicsTargetDirectionDeg" to physicsTargetDirectionDeg,
            "observedTargetPredictionDirectionDeg" to observedTargetPredictionDirectionDeg,
            "impactGeometryDirectionErrorDeg" to impactGeometryDirectionErrorDeg,
            "observedTargetLineAnchoredToImpact" to observedTargetLineAnchoredToImpact,
            "observedTargetLineMatchesImpactGeometry" to observedTargetLineMatchesImpactGeometry,
            "predictionLineIdentityConfirmed" to predictionLineIdentityConfirmed,
            "observedLineMatchesPocket" to observedLineMatchesPocket,
            "targetPotPathConfirmed" to targetPotPathConfirmed,
            "trainingSafePocketCheck" to trainingSafePocketCheck?.let { safePocket ->
                mapOf(
                    "targetToPocketDistancePx" to kotlin.math.round(safePocket.targetToPocketDistancePx * 100.0) / 100.0,
                    "targetPredictionErrorDeg" to safePocket.targetPredictionErrorDeg?.let { kotlin.math.round(it * 100.0) / 100.0 },
                    "projectedPocketMissPx" to safePocket.projectedPocketMissPx?.let { kotlin.math.round(it * 100.0) / 100.0 },
                    "uncertaintyReservePx" to kotlin.math.round(safePocket.uncertaintyReservePx * 100.0) / 100.0,
                    "allowedPocketMarginPx" to safePocket.allowedPocketMarginPx?.let { kotlin.math.round(it * 100.0) / 100.0 },
                    "targetLineEntersSafePocketZone" to safePocket.targetLineEntersSafePocketZone,
                )
            },
            "targetToPocketDistancePx" to trainingSafePocketCheck?.targetToPocketDistancePx?.let { kotlin.math.round(it * 100.0) / 100.0 },
            "targetPredictionErrorDeg" to trainingSafePocketCheck?.targetPredictionErrorDeg?.let { kotlin.math.round(it * 100.0) / 100.0 },
            "projectedPocketMissPx" to trainingSafePocketCheck?.projectedPocketMissPx?.let { kotlin.math.round(it * 100.0) / 100.0 },
            "allowedPocketMarginPx" to trainingSafePocketCheck?.allowedPocketMarginPx?.let { kotlin.math.round(it * 100.0) / 100.0 },
            "targetLineEntersSafePocketZone" to trainingSafePocketCheck?.targetLineEntersSafePocketZone,
            "target_line_enters_safe_pocket_zone" to trainingSafePocketCheck?.targetLineEntersSafePocketZone,
            "observedImpact" to observedImpact?.toMap(),
            "observed_impact" to observedImpact?.toMap(),
            "observedImpactTemporalStable" to observedImpactTemporalStable,
            "observed_impact_temporal_stable" to observedImpactTemporalStable,
            "directionKnob" to directionKnob?.let { mapOf("x" to it.x, "y" to it.y) },
            "closeEnough" to closeEnough,
            "screenshot" to screenshot,
            "detail" to detail,
        )
    }

    private data class LineClickAimRepairResult(
        val attempted: Boolean,
        val performed: Boolean,
        val confirmed: Boolean,
        val drags: Int,
        val finalConfirmation: LineClickAimConfirmation?,
        val iterations: List<Map<String, Any?>>,
        val detail: String,
    ) {
        private val finalIterationRejected: Boolean
            get() {
                val finalIteration = iterations.lastOrNull()
                return finalIteration?.get("candidateRejected") == true ||
                    finalIteration?.get("candidate_rejected") == true ||
                    detail.contains("REJECT_CURRENT_CANDIDATE_AND_REPLAN")
            }

        fun toMap(): Map<String, Any?> = mapOf(
            "attempted" to attempted,
            "performed" to performed,
            "confirmed" to confirmed,
            "drags" to drags,
            "finalConfirmation" to finalConfirmation?.toMap(),
            "iterations" to iterations,
            "candidateRejected" to finalIterationRejected,
            "candidate_rejected" to finalIterationRejected,
            "detail" to detail,
        )
    }

    private data class TrainingTapCorrectionResult(
        val attempted: Boolean,
        val performed: Boolean,
        val confirmed: Boolean,
        val taps: Int,
        val initialTargetErrorDeg: Double?,
        val finalTargetErrorDeg: Double?,
        val finalConfirmation: LineClickAimConfirmation?,
        val iterations: List<Map<String, Any?>>,
        val detail: String,
        val failureKind: String? = null,
        val correctionActuallyApplied: Boolean = false,
        val commandValid: Boolean? = null,
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "attempted" to attempted,
            "performed" to performed,
            "confirmed" to confirmed,
            "taps" to taps,
            "sameCandidateRetained" to attempted,
            "same_candidate_retained" to attempted,
            "initialTargetErrorDeg" to initialTargetErrorDeg,
            "finalTargetErrorDeg" to finalTargetErrorDeg,
            "finalConfirmation" to finalConfirmation?.toMap(),
            "iterations" to iterations,
            "detail" to detail,
            "failureKind" to failureKind,
            "correctionActuallyApplied" to correctionActuallyApplied,
            "commandValid" to commandValid,
        )
    }

    private fun executeTrainingUiAction(
        service: ClawAccessibilityService,
        params: Map<String, Any>,
        action: String,
        executeActions: Boolean,
    ): ToolResult {
        if (!executeActions) {
            return ToolResult.error("training_ui_action=$action requires execute_actions=true")
        }
        val screenW = service.getScreenWidth().takeIf { it > 0 }
            ?: return ToolResult.error("training_ui_action=$action cannot resolve screen width")
        val screenH = service.getScreenHeight().takeIf { it > 0 }
            ?: return ToolResult.error("training_ui_action=$action cannot resolve screen height")
        val durationMs = optionalNumber(params, "training_ui_duration_ms", 450.0)
            .toLong()
            .coerceIn(40L, 2_000L)
        fun coordinate(key: String, upperBoundExclusive: Int): Int? = optionalNumber(params, key, -1.0)
            .roundToInt()
            .takeIf { it in 0 until upperBoundExclusive }
        fun requiredPoint(prefix: String = "training_ui"): ScreenPoint? {
            val x = coordinate("${prefix}_x", screenW) ?: return null
            val y = coordinate("${prefix}_y", screenH) ?: return null
            return ScreenPoint(x, y)
        }
        val result = when (action) {
            "direct_tap" -> {
                val target = requiredPoint()
                    ?: return ToolResult.error("training_ui_action=direct_tap requires in-bounds training_ui_x and training_ui_y")
                val performed = service.performTap(target.x, target.y, durationMs)
                mapOf(
                    "performed" to performed,
                    "gesture" to "tap",
                    "target" to target.toMap(),
                    "durationMs" to durationMs,
                )
            }
            "direct_swipe" -> {
                val start = requiredPoint("training_ui_from")
                    ?: return ToolResult.error("training_ui_action=direct_swipe requires in-bounds training_ui_from_x and training_ui_from_y")
                val end = requiredPoint("training_ui_to")
                    ?: return ToolResult.error("training_ui_action=direct_swipe requires in-bounds training_ui_to_x and training_ui_to_y")
                val performed = service.performSwipe(start.x, start.y, end.x, end.y, durationMs)
                mapOf(
                    "performed" to performed,
                    "gesture" to "swipe",
                    "from" to start.toMap(),
                    "to" to end.toMap(),
                    "durationMs" to durationMs,
                )
            }
            "retry_training_attempt" -> {
                val retry = trainingArenaUiPoint(screenW, screenH, 0.418, 0.676)
                val performed = service.performTap(retry.x, retry.y, durationMs)
                mapOf(
                    "performed" to performed,
                    "gesture" to "retry_training_attempt",
                    "retry" to retry.toMap(),
                    "durationMs" to durationMs,
                )
            }
            "advance_training_position" -> {
                val previousTarget = requiredPoint("training_ui_from")
                    ?: return ToolResult.error("training_ui_action=advance_training_position requires in-bounds training_ui_from_x and training_ui_from_y")
                val nextTarget = requiredPoint("training_ui_to")
                    ?: return ToolResult.error("training_ui_action=advance_training_position requires in-bounds training_ui_to_x and training_ui_to_y")
                val continueEdit = trainingArenaUiPoint(screenW, screenH, 0.403, 0.741)
                val completeCreation = trainingArenaUiPoint(screenW, screenH, 0.608, 0.083)
                val targetSelection = trainingArenaUiPoint(screenW, screenH, 0.357, 0.528)
                val confirmCreation = trainingArenaUiPoint(screenW, screenH, 0.500, 0.730)
                val continueOk = service.performTap(continueEdit.x, continueEdit.y, durationMs)
                Thread.sleep(420L)
                val dragOk = service.performSwipe(previousTarget.x, previousTarget.y, nextTarget.x, nextTarget.y, durationMs.coerceAtLeast(600L))
                Thread.sleep(420L)
                val completeOk = service.performTap(completeCreation.x, completeCreation.y, durationMs)
                Thread.sleep(520L)
                val selectOk = service.performTap(targetSelection.x, targetSelection.y, durationMs)
                Thread.sleep(160L)
                val confirmOk = service.performTap(confirmCreation.x, confirmCreation.y, durationMs)
                mapOf(
                    "performed" to (continueOk && dragOk && completeOk && selectOk && confirmOk),
                    "gesture" to "advance_training_position",
                    "continueEdit" to continueEdit.toMap(),
                    "fromTarget" to previousTarget.toMap(),
                    "toTarget" to nextTarget.toMap(),
                    "completeCreation" to completeCreation.toMap(),
                    "targetSelection" to targetSelection.toMap(),
                    "confirmCreation" to confirmCreation.toMap(),
                    "steps" to mapOf(
                        "continueEdit" to continueOk,
                        "dragTarget" to dragOk,
                        "completeCreation" to completeOk,
                        "targetSelection" to selectOk,
                        "confirmCreation" to confirmOk,
                    ),
                    "durationMs" to durationMs,
                )
            }
            else -> return ToolResult.error("unsupported training_ui_action=$action; supported: direct_tap, direct_swipe, retry_training_attempt, advance_training_position")
        }
        return ToolResult.success(
            mapOf(
                "status" to "training_ui_action_completed",
                "action" to action,
                "screen_size" to mapOf("width" to screenW, "height" to screenH),
                "result" to result,
            ),
        )
    }

    private fun trainingArenaUiPoint(
        screenW: Int,
        screenH: Int,
        horizontalFraction: Double,
        verticalFraction: Double,
    ): ScreenPoint = ScreenPoint(
        x = (screenW * horizontalFraction).roundToInt().coerceIn(0, screenW - 1),
        y = (screenH * verticalFraction).roundToInt().coerceIn(0, screenH - 1),
    )

    private fun executeSetSpin(
        service: ClawAccessibilityService,
        decision: JsonObject,
        screenW: Int,
        screenH: Int,
    ): ActionResult {
        val spin = decision.get("spin")?.asStringSafe()
            ?: decision.get("spinType")?.asStringSafe()
            ?: decision.get("spin_type")?.asStringSafe()
            ?: return ActionResult(false, "missing_spin", "setSpin 缺少 spin=high/low/left/right/center")

        val normalizedSpin = spin.trim().lowercase(Locale.ROOT)
        if (normalizedSpin == "center" || normalizedSpin == "none" || normalizedSpin == "default") {
            return ActionResult(false, "spin_center_noop", "spin=$spin 不需要打开旋转面板")
        }

        val optionYRatio = when (normalizedSpin) {
            "high", "top", "follow" -> SPIN_OPTION_HIGH_Y_RATIO
            "low", "bottom", "draw" -> SPIN_OPTION_LOW_Y_RATIO
            "left", "leftspin", "left_spin" -> SPIN_OPTION_LEFT_Y_RATIO
            "right", "rightspin", "right_spin" -> SPIN_OPTION_RIGHT_Y_RATIO
            else -> return ActionResult(false, "unsupported_spin", "不支持的 spin=$spin")
        }

        val openX = (screenW * SPIN_PANEL_BUTTON_X_RATIO).roundToInt().coerceIn(0, screenW - 1)
        val openY = (screenH * SPIN_PANEL_BUTTON_Y_RATIO).roundToInt().coerceIn(0, screenH - 1)
        val optionX = (screenW * SPIN_OPTION_X_RATIO).roundToInt().coerceIn(0, screenW - 1)
        val optionY = (screenH * optionYRatio).roundToInt().coerceIn(0, screenH - 1)

        val openOk = service.performTap(openX, openY)
        Thread.sleep(300L)
        val optionOk = service.performTap(optionX, optionY)
        val ok = openOk && optionOk
        return ActionResult(
            performed = ok,
            status = if (ok) "set_spin_success" else "set_spin_failed",
            detail = "设置杆法 spin=$normalizedSpin, open=($openX,$openY) ok=$openOk, option=($optionX,$optionY) ok=$optionOk",
            coordinates = mapOf(
                "spin" to normalizedSpin,
                "openX" to openX,
                "openY" to openY,
                "optionX" to optionX,
                "optionY" to optionY,
            )
        )
    }

    private fun executeGeometryAimAndShot(
        service: ClawAccessibilityService,
        decision: JsonObject,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
        sessionDir: File,
        step: Int,
        saveDebugOverlays: Boolean,
        fastShotPolicy: JsonObject?,
        llmSelectShotCandidate: Boolean,
        challengeMode: Boolean,
        tapOnlyAim: Boolean,
    ): ActionResult {
        val trainingArenaGeometry = isTrainingArenaGameMode(decision)
        val singleBallTrainingGhostTapMode = isTrainingGhostBallCenterTapMode(decision)
        val plannedCueBallScreen = if (singleBallTrainingGhostTapMode) {
            readScreenPixelPoint(decision, screenW, screenH, "plannedCueBallCenterScreen", "planned_cue_ball_center_screen")
        } else {
            null
        }
        val plannedTargetBallScreen = if (singleBallTrainingGhostTapMode) {
            readScreenPixelPoint(decision, screenW, screenH, "plannedTargetBallCenterScreen", "planned_target_ball_center_screen")
        } else {
            null
        }
        val plannedTargetPocketScreen = if (singleBallTrainingGhostTapMode) {
            readScreenPixelPoint(decision, screenW, screenH, "plannedTargetPocketCenterScreen", "planned_target_pocket_center_screen")
        } else {
            null
        }
        val plannedPocketCaptureAimPointScreen = if (singleBallTrainingGhostTapMode) {
            readScreenPixelPoint(
                decision,
                screenW,
                screenH,
                "plannedPocketCaptureAimPointScreen",
                "planned_pocket_capture_aim_point_screen",
            )
        } else {
            null
        }
        val plannedGhostBallCenterScreen = if (singleBallTrainingGhostTapMode) {
            readScreenPixelPoint(decision, screenW, screenH, "plannedGhostBallCenterScreen", "planned_ghost_ball_center_screen")
        } else {
            null
        }
        val plannedTargetResponseCompensationDeg = if (singleBallTrainingGhostTapMode) {
            decision.get("plannedTargetResponseCompensationDeg")?.asDoubleSafe() ?: 0.0
        } else {
            0.0
        }
        val cueBall = plannedCueBallScreen
            ?: readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "cueBallCenter", "cue_ball_center", "scanCenter", "scan_center")
            ?: return ActionResult(false, "geometry_aim_missing_reference", "geometryAim needs cueBallCenter{x,y}")
        val targetBall = plannedTargetBallScreen
            ?: readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "targetBallCenter", "target_ball_center")
            ?: return ActionResult(false, "geometry_aim_missing_reference", "geometryAim needs targetBallCenter{x,y}")
        val targetPocket = plannedTargetPocketScreen
            ?: readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "targetPocketCenter", "target_pocket_center", "pocketCenter", "pocket_center")
            ?: return ActionResult(false, "geometry_aim_missing_reference", "geometryAim needs targetPocketCenter{x,y}")
        val aimHandle = readScreenPoint(decision, screenW, screenH, imageWidth, imageHeight, "aimHandle", "aim_handle")
            ?: readAimDragStartPoint(decision, screenW, screenH, imageWidth, imageHeight)
        val pathBlocked = readBooleanField(decision, "pathBlocked", "path_blocked", "hasObstacle", "has_obstacle", "obstructed") == true
        val selectedCandidateId = selectedCandidateIdForReplan(decision)
        val ballRadius = readBallRadius(decision, screenW, screenH)
        val safeTargetPocket = plannedPocketCaptureAimPointScreen ?: readScreenPoint(
            decision,
            screenW,
            screenH,
            imageWidth,
            imageHeight,
            "plannedPocketCaptureAimPoint",
            "planned_pocket_capture_aim_point",
        ) ?: safePocketAimPoint(targetBall, targetPocket, screenW, screenH, ballRadius)
        val pocketDx = safeTargetPocket.x - targetBall.x
        val pocketDy = safeTargetPocket.y - targetBall.y
        val pocketDistance = sqrt((pocketDx * pocketDx + pocketDy * pocketDy).toDouble())
        if (pocketDistance <= 1e-6 || (!trainingArenaGeometry && pocketDistance < ballRadius * 3.0)) {
            return executeInvalidGeometryFallbackShot(
                service = service,
                decision = decision,
                screenW = screenW,
                screenH = screenH,
                reason = if (pocketDistance <= 1e-6) {
                    "targetPocket direction is undefined"
                } else {
                    "targetPocket too close to targetBall"
                },
                referenceMap = mapOf(
                    "cueBall" to cueBall.toMap(),
                    "targetBall" to targetBall.toMap(),
                    "targetPocket" to targetPocket.toMap(),
                    "safeTargetPocket" to safeTargetPocket.toMap(),
                    "ballRadius" to roundMetric(ballRadius),
                    "pathBlocked" to pathBlocked,
                ),
            )
        }
        val pocketUnitX = pocketDx / pocketDistance
        val pocketUnitY = pocketDy / pocketDistance
        val plannedGhostBall = if (singleBallTrainingGhostTapMode) {
            plannedGhostBallCenterScreen ?: readScreenPoint(
                decision,
                screenW,
                screenH,
                imageWidth,
                imageHeight,
                "plannedGhostBallCenter",
                "planned_ghost_ball_center",
            )
        } else {
            null
        }
        val exactSingleBallPlanUsed = singleBallTrainingGhostTapMode &&
            plannedCueBallScreen != null &&
            plannedTargetBallScreen != null &&
            plannedTargetPocketScreen != null &&
            plannedPocketCaptureAimPointScreen != null &&
            plannedGhostBallCenterScreen != null
        val baseGhostBall = plannedGhostBall ?: ScreenPoint(
            x = (targetBall.x - pocketUnitX * ballRadius * 2.0).roundToInt().coerceIn(0, screenW - 1),
            y = (targetBall.y - pocketUnitY * ballRadius * 2.0).roundToInt().coerceIn(0, screenH - 1),
        )
        val ghostBall = baseGhostBall
        val ghostTapPoint = ghostBall
        val targetDx = ghostBall.x - cueBall.x
        val targetDy = ghostBall.y - cueBall.y
        val cueToGhostDistance = sqrt((targetDx * targetDx + targetDy * targetDy).toDouble())
        if (cueToGhostDistance <= 1e-6 || (!trainingArenaGeometry && cueToGhostDistance < ballRadius * 2.0)) {
            return executeInvalidGeometryFallbackShot(
                service = service,
                decision = decision,
                screenW = screenW,
                screenH = screenH,
                reason = if (cueToGhostDistance <= 1e-6) {
                    "cue-to-ghost direction is undefined"
                } else {
                    "ghost ball too close to cueBall"
                },
                referenceMap = mapOf(
                    "cueBall" to cueBall.toMap(),
                    "targetBall" to targetBall.toMap(),
                    "targetPocket" to targetPocket.toMap(),
                    "safeTargetPocket" to safeTargetPocket.toMap(),
                    "ghostBall" to ghostBall.toMap(),
                    "ballRadius" to roundMetric(ballRadius),
                    "pathBlocked" to pathBlocked,
                ),
            )
        }
        val targetAngle = atan2(targetDy.toDouble(), targetDx.toDouble())
        val targetExtensionAngle = atan2(pocketDy.toDouble(), pocketDx.toDouble())
        val cutAngleDeg = abs(Math.toDegrees(normalizeSignedAngle(targetAngle - targetExtensionAngle)))
        val trainingFixedShotPower = decision.get("trainingFixedShotPower")
            ?.asDoubleSafe()
            ?.takeIf { it in 0.05..1.0 }
        val trainingPowerSelection = if (trainingArenaGeometry && !singleBallTrainingGhostTapMode) {
            trainingTargetedPowerSelection(
                policy = fastShotPolicy,
                cutAngleDeg = cutAngleDeg,
                cueToGhostDistance = cueToGhostDistance,
                pocketDistance = pocketDistance,
                minScreen = min(screenW, screenH).toDouble(),
                screenW = screenW,
                fixedPower = trainingFixedShotPower,
            )
        } else {
            null
        }
        val shotPower = if (singleBallTrainingGhostTapMode) {
            SINGLE_BALL_GHOST_CENTER_FIXED_POWER
        } else {
            trainingPowerSelection?.power
            ?: geometryAimShotPower(cutAngleDeg, cueToGhostDistance, pocketDistance, screenW)
        }
        if (trainingPowerSelection != null) {
            decision.addProperty("trainingPowerPolicyApplied", trainingPowerSelection.usesKnnPrediction)
            decision.addProperty("trainingPowerPolicyValue", roundMetric(shotPower))
            decision.addProperty("trainingPowerPolicyNeighborCount", trainingPowerSelection.prediction?.neighborCount)
            decision.addProperty("trainingPowerPolicyNearestDistance", trainingPowerSelection.prediction?.nearestDistance?.let { roundMetric(it, 4) })
            decision.addProperty("trainingPowerSource", trainingPowerSelection.source)
            decision.addProperty("trainingPowerKnnRejectedOutOfDistribution", trainingPowerSelection.knnRejectedOutOfDistribution)
            decision.addProperty("trainingPowerFallbackReason", trainingPowerSelection.fallbackReason ?: "none")
            decision.addProperty("trainingPowerLongRoutePowerFloorApplied", trainingPowerSelection.longRoutePowerFloorApplied)
        } else if (singleBallTrainingGhostTapMode) {
            decision.addProperty("trainingPowerPolicyApplied", false)
            decision.addProperty("trainingPowerPolicyValue", roundMetric(shotPower))
            decision.addProperty("trainingPowerSource", "single_ball_prediction_fixed_power")
            decision.addProperty("trainingPowerFallbackReason", "fixed_single_ball_prediction_power")
            decision.addProperty("trainingPowerLongRoutePowerFloorApplied", false)
        }
        val referenceMap = geometryReferenceMap(
            cueBall,
            targetBall,
            targetPocket,
            ghostBall,
            ballRadius,
            aimHandle,
            pathBlocked,
            safeTargetPocket,
        ).toMutableMap().apply {
            if (trainingArenaGeometry) {
                put("gameMode", decision.get("gameMode")?.asStringSafe())
                put("trainingPowerPolicyApplied", trainingPowerSelection?.usesKnnPrediction ?: false)
                put("trainingPowerPolicyValue", roundMetric(shotPower))
                put("trainingPowerPolicyNeighborCount", trainingPowerSelection?.prediction?.neighborCount)
                put("trainingPowerPolicyNearestDistance", trainingPowerSelection?.prediction?.nearestDistance?.let { roundMetric(it, 4) })
                put("trainingPowerPolicyModelKey", trainingPowerSelection?.prediction?.modelKey)
                put(
                    "trainingPowerSource",
                    if (singleBallTrainingGhostTapMode) {
                        "single_ball_prediction_fixed_power"
                    } else {
                        trainingPowerSelection?.source ?: "geometry_heuristic"
                    },
                )
                put("trainingPowerKnnRejectedOutOfDistribution", trainingPowerSelection?.knnRejectedOutOfDistribution ?: false)
                put("trainingPowerFallbackReason", trainingPowerSelection?.fallbackReason)
                put("trainingPowerLongRoutePowerFloorApplied", trainingPowerSelection?.longRoutePowerFloorApplied ?: false)
                put("singleBallTrainingGhostTapMode", singleBallTrainingGhostTapMode)
                put("plannedGeometryExecutionCoordinateSpace", if (exactSingleBallPlanUsed) "screen_pixels" else "relative_0_1000_fallback")
                put("trainingExactScreenPointPlanUsed", exactSingleBallPlanUsed)
                put("targetResponseCompensationDeg", roundMetric(plannedTargetResponseCompensationDeg))
            }
        }
        if (singleBallTrainingGhostTapMode) {
            decision.addProperty("trainingGhostBallCenterTapOnly", true)
            decision.addProperty("trainingAimConfirmationSkipped", true)
            decision.addProperty("trainingResidualAimCorrectionSkipped", true)
            decision.addProperty("trainingFallbackPowerBlocked", true)
            decision.addProperty("trainingExactScreenPointPlanUsed", exactSingleBallPlanUsed)
            decision.addProperty("trainingGhostTapSettleMs", SINGLE_BALL_GHOST_CENTER_TAP_SETTLE_MS)
            decision.addProperty("trainingGhostTapIsExactCenter", true)
            decision.addProperty("trainingPredictionOnlyExecution", true)
            decision.addProperty("trainingTargetResponseCompensationDeg", roundMetric(plannedTargetResponseCompensationDeg))
            decision.add("baseGhostBallCenter", GSON.toJsonTree(baseGhostBall.toRelativeMap(screenW, screenH)))
            decision.addProperty("directionTapCountThisStep", 1)
            decision.add("ghostBallCenter", GSON.toJsonTree(ghostBall.toRelativeMap(screenW, screenH)))
            decision.add("ghostBallCenterScreen", GSON.toJsonTree(ghostBall.toMap()))
            decision.add("ghostBallTapPoint", GSON.toJsonTree(ghostTapPoint.toRelativeMap(screenW, screenH)))
            decision.add("ghostBallTapPointScreen", GSON.toJsonTree(ghostTapPoint.toMap()))
            val aimTap = performGhostBallCenterTap(
                service = service,
                cueBall = cueBall,
                ghostBall = ghostBall,
            )
            if (!aimTap.performed) {
                return ActionResult(
                    performed = false,
                    status = "geometry_aim_ghost_center_tap_failed",
                    detail = "single-ball training taps the exact ghost-ball centre; no confirmation, correction, or fallback shot was attempted | ${aimTap.detail}",
                    coordinates = mapOf(
                        "geometry" to referenceMap,
                        "aimControlMode" to "ghost_ball_center_tap_once",
                        "shotAlignmentMode" to "ghost_ball_center_direct_shot",
                        "candidateId" to selectedCandidateId,
                        "candidate_id" to selectedCandidateId,
                        "baseGhostBallCenter" to baseGhostBall.toMap(),
                        "ghostBallTapPoint" to ghostTapPoint.toMap(),
                        "directionTapCountThisStep" to 1,
                        "aimTap" to aimTap.coordinates,
                        "shotFired" to false,
                    ),
                )
            }
            Thread.sleep(SINGLE_BALL_GHOST_CENTER_TAP_SETTLE_MS)
            val shot = executePowerShot(service, decision, screenW, screenH, shotPower)
            decision.addProperty("shotFired", shot.performed)
            val iterationLog = mapOf(
                "iteration" to 1,
                "decision" to "single_ball_ghost_center_tap_once_then_shot",
                "aimControlMode" to "ghost_ball_center_tap_once",
                "shotAlignmentMode" to "ghost_ball_center_direct_shot",
                "ghostBallCenter" to ghostBall.toMap(),
                "ghostBallTapPoint" to ghostTapPoint.toMap(),
                "baseGhostBallCenter" to baseGhostBall.toMap(),
                "directionTapCountThisStep" to 1,
                "predictionSource" to "collision_geometry_target_response_compensated_ghost",
                "predictedTargetDirectionDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                "targetResponseCompensationDeg" to roundMetric(plannedTargetResponseCompensationDeg),
                "aimConfirmationSkipped" to true,
                "residualAimCorrectionSkipped" to true,
                "aimSettleMs" to SINGLE_BALL_GHOST_CENTER_TAP_SETTLE_MS,
                "shotPower" to shotPower,
                "shotStatus" to shot.status,
            )
            return ActionResult(
                performed = shot.performed,
                status = if (shot.performed) {
                    "geometry_aim_ghost_center_shot_success"
                } else {
                    "geometry_aim_ghost_center_shot_failed"
                },
                detail = "training challenge retained the collision-geometry target line, applied target-response compensation=${roundMetric(plannedTargetResponseCompensationDeg)}deg to derive the effective ghost-ball centre $ghostBall, then clicked it once and shot with power=$shotPower | ${shot.detail}",
                coordinates = mapOf(
                    "geometry" to referenceMap,
                    "aimControlMode" to "ghost_ball_center_tap_once",
                    "shotAlignmentMode" to "ghost_ball_center_direct_shot",
                    "candidateId" to selectedCandidateId,
                    "candidate_id" to selectedCandidateId,
                    "ghostBallCenter" to ghostBall.toMap(),
                    "ghostBallTapPoint" to ghostTapPoint.toMap(),
                    "baseGhostBallCenter" to baseGhostBall.toMap(),
                    "directionTapCountThisStep" to 1,
                "aimSettleMs" to SINGLE_BALL_GHOST_CENTER_TAP_SETTLE_MS,
                    "predictionSource" to "collision_geometry_target_response_compensated_ghost",
                "predictedTargetDirectionDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                "targetResponseCompensationDeg" to roundMetric(plannedTargetResponseCompensationDeg),
                "aimTap" to aimTap.coordinates,
                "shot" to shot.coordinates,
                    "iterations" to listOf(iterationLog),
                ),
            )
        }
        val rankedTargetPredictionRequired = isSharedPottingGameMode(decision)
        geometryAimRuleRejectReason(decision, pathBlocked, cutAngleDeg)?.let { rejectReason ->
            return executeGeometryFallbackShot(
                service = service,
                decision = decision,
                screenW = screenW,
                screenH = screenH,
                referenceMap = referenceMap,
                statusPrefix = "geometry_aim_rule_reject",
                reason = rejectReason,
                targetAngle = targetAngle,
                targetExtensionAngle = targetExtensionAngle,
                cutAngleDeg = cutAngleDeg,
                challengeMode = challengeMode,
            )
        }
        if (!rankedTargetPredictionRequired && !llmSelectShotCandidate && shouldPreserveCurrentAim(decision)) {
            val shot = executePowerShot(service, decision, screenW, screenH, shotPower)
            val iterationLog = mapOf(
                "iteration" to 1,
                "decision" to "preserve_current_aim_shot",
                "shotAlignmentMode" to "current_line_already_aligned",
                "aimControlMode" to "preserve_current_direction",
                "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                "cutAngleDeg" to roundMetric(cutAngleDeg),
                "shotPower" to shotPower,
                "pathBlocked" to pathBlocked,
                "shotStatus" to shot.status,
            )
            return ActionResult(
                performed = shot.performed,
                status = if (shot.performed) "geometry_aim_preserve_current_shot_success" else "geometry_aim_shot_failed",
                detail = "geometryAim preserved current direction because VLM reported cue/target/pocket already aligned; power=$shotPower cutAngleDeg=${roundMetric(cutAngleDeg)} | ${shot.detail}",
                coordinates = mapOf(
                    "geometry" to referenceMap,
                    "aimControlMode" to "preserve_current_direction",
                    "shotAlignmentMode" to "current_line_already_aligned",
                    "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                    "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                    "cutAngleDeg" to roundMetric(cutAngleDeg),
                    "shotPower" to shotPower,
                    "pathBlocked" to pathBlocked,
                    "screenshots" to 0,
                    "drags" to 0,
                    "shot" to shot.coordinates,
                    "iterations" to listOf(iterationLog),
                )
            )
        }
        if (!runtimeGeometryExecutionEnabled(fastShotPolicy)) {
            decision.addProperty("localGeometryExecutionBlocked", true)
            decision.addProperty("localGeometryObserveOnly", true)
            decision.addProperty("rankedUnclearTargetShot", true)
            decision.addProperty("rankedUnclearTargetReason", "runtime_geometry_gate_disabled_execute_fallback")
            return executeGeometryFallbackShot(
                service = service,
                decision = decision,
                screenW = screenW,
                screenH = screenH,
                referenceMap = referenceMap,
                statusPrefix = "geometry_aim_gate_disabled",
                reason = "runtime_geometry_gate_disabled",
                targetAngle = targetAngle,
                targetExtensionAngle = targetExtensionAngle,
                cutAngleDeg = cutAngleDeg,
            )
        }
        val targetLineEntersPocketReported = readBooleanField(decision, "targetLineEntersPocket", "target_line_enters_pocket")
        val selectedShotCandidate = decision.getAsJsonObjectSafe("selectedShotCandidate")
        val selectedLocalGeometryCandidate = selectedShotCandidate?.get("source")?.asStringSafe()
            ?.equals("local_geometry", ignoreCase = true) == true
        val selectedLocalGeometryScore = selectedShotCandidate?.get("localScore")?.asDoubleSafe()
            ?: selectedShotCandidate?.get("local_score")?.asDoubleSafe()
            ?: 0.0
        val challengeProbeLineClickAllowed = challengeMode &&
            selectedLocalGeometryCandidate &&
            selectedLocalGeometryScore >= LOCAL_GEOMETRY_CHALLENGE_PROBE_LOW_CUT_MIN_SCORE &&
            cutAngleDeg <= LOCAL_GEOMETRY_EXECUTE_LOW_CUT_MAX_DEG
        val selectedLocalGeometryLineClickAllowed = selectedLocalGeometryCandidate &&
            (selectedLocalGeometryScore >= LOCAL_GEOMETRY_EXECUTE_LOW_CUT_MIN_SCORE || challengeProbeLineClickAllowed) &&
            cutAngleDeg <= GEOMETRY_AIM_LINE_CLICK_MAX_CUT_WITHOUT_PREDICTION_DEG
        val shouldUsePredictionScan = !challengeMode &&
            targetLineEntersPocketReported != true &&
            cutAngleDeg > GEOMETRY_AIM_LINE_CLICK_MAX_CUT_WITHOUT_PREDICTION_DEG
        val aimMethod = if (shouldUsePredictionScan) {
            decision.addProperty("lineClickBypassedForTargetPredictionScan", true)
            decision.addProperty("lineClickBypassReason", if (challengeMode) "challenge_requires_target_prediction_confirmation" else "cut_angle_requires_target_prediction_confirmation")
            "legacy_drag_scan"
        } else {
            if (challengeMode && selectedLocalGeometryLineClickAllowed) {
                decision.addProperty("lineClickPreferredForLocalGeometryCandidate", true)
                decision.addProperty(
                    "lineClickPreferredReason",
                    if (challengeProbeLineClickAllowed) {
                        "challenge_probe_low_cut_local_geometry_candidate_avoids_legacy_drag_scan"
                    } else {
                        "challenge_low_cut_local_geometry_candidate_avoids_multi_ball_prediction_scan"
                    }
                )
                decision.addProperty("lineClickPreferredLocalGeometryScore", roundMetric(selectedLocalGeometryScore, 3))
            }
            decision.get("aimMethod")?.asStringSafe()
                ?: decision.get("aim_method")?.asStringSafe()
                ?: "line_click"
        }
        val requireTargetPotPath = challengeMode || rankedTargetPredictionRequired
        val trainingArenaAim = readBooleanField(decision, "trainingArenaMode", "training_arena_mode") == true
        val trainingSafePocketGateEnabled = tapOnlyAim && trainingArenaAim
        val initialAimTapAlreadyDispatched = tapOnlyAim && trainingArenaAim &&
            readBooleanField(decision, "trainingInitialAimTapAlreadyDispatched") == true
        val residualAimTapAlreadyDispatched = tapOnlyAim && trainingArenaAim &&
            readBooleanField(decision, "trainingResidualAimTapAlreadyDispatched") == true
        fun targetPathReadyForShot(confirmation: LineClickAimConfirmation): Boolean = when {
            trainingSafePocketGateEnabled -> confirmation.predictionLineIdentityConfirmed &&
                confirmation.observedLineMatchesPocket &&
                confirmation.trainingSafePocketCheck?.targetLineEntersSafePocketZone == true &&
                confirmation.observedImpact != null &&
                confirmation.observedImpactTemporalStable == true
            requireTargetPotPath -> confirmation.predictionLineIdentityConfirmed && confirmation.targetPotPathConfirmed
            else -> true
        }
        if (trainingSafePocketGateEnabled) {
            decision.addProperty("trainingSafePocketGateEnabled", true)
        }
        if (!aimMethod.equals("legacy_drag_scan", ignoreCase = true)) {
            val aimClickPoint = geometryAimLineClickPoint(cueBall, ghostBall, ballRadius, screenW, screenH)
                ?: return ActionResult(
                    performed = false,
                    status = "geometry_aim_line_click_blocked_inside_cue",
                    detail = "geometryAim rejected the candidate because the prediction segment has no safe click point outside the cue ball; no tap or shot fired",
                    coordinates = mapOf(
                        "geometry" to referenceMap,
                        "candidateId" to selectedCandidateId,
                        "candidate_id" to selectedCandidateId,
                        "candidateRejected" to true,
                        "candidate_rejected" to true,
                        "replanAction" to "REJECT_CURRENT_CANDIDATE_AND_REPLAN",
                        "replan_action" to "REJECT_CURRENT_CANDIDATE_AND_REPLAN",
                        "cueToGhostDistance" to roundMetric(distance(cueBall, ghostBall)),
                        "ballRadius" to roundMetric(ballRadius),
                    ),
                )
            val aimTap = if (initialAimTapAlreadyDispatched) {
                ActionResult(
                    performed = true,
                    status = "geometry_aim_line_click_reobserve",
                    detail = "reused the already-dispatched initial aim tap; capture fresh confirmation without another direction click",
                    coordinates = mapOf(
                        "x" to aimClickPoint.x,
                        "y" to aimClickPoint.y,
                        "reobserveOnly" to true,
                    ),
                )
            } else {
                performGeometryAimLineTap(service, aimClickPoint, cueBall, ghostBall)
            }
            if (!aimTap.performed) {
                return ActionResult(
                    performed = false,
                    status = "geometry_aim_line_click_failed",
                    detail = "geometryAim line-click failed; no shot fired | ${aimTap.detail}",
                    coordinates = mapOf(
                        "geometry" to referenceMap,
                        "aimControlMode" to "line_click",
                        "shotAlignmentMode" to "ghost_ball_line_click",
                        "candidateId" to selectedCandidateId,
                        "candidate_id" to selectedCandidateId,
                        "aimClick" to aimTap.coordinates,
                    )
                )
            }
            if (!initialAimTapAlreadyDispatched) {
                Thread.sleep(GEOMETRY_AIM_CLICK_SETTLE_MS)
            }
            var confirmation = confirmGeometryLineClickAim(
                service = service,
                cueBall = cueBall,
                ghostBall = ghostBall,
                targetBall = targetBall,
                safeTargetPocket = safeTargetPocket,
                targetAngle = targetAngle,
                targetExtensionAngle = targetExtensionAngle,
                ballRadius = ballRadius,
                screenW = screenW,
                screenH = screenH,
                saveFile = if (saveDebugOverlays) File(sessionDir, "step_${step}_line_click_confirm.jpg") else null,
            )
            var lineClickReadyForShot = confirmation.aligned == true && targetPathReadyForShot(confirmation)
            if (!lineClickReadyForShot) {
                Thread.sleep(GEOMETRY_AIM_CLICK_CONFIRM_RETRY_MS)
                val settledConfirmation = confirmGeometryLineClickAim(
                    service = service,
                    cueBall = cueBall,
                    ghostBall = ghostBall,
                    targetBall = targetBall,
                    safeTargetPocket = safeTargetPocket,
                    targetAngle = targetAngle,
                    targetExtensionAngle = targetExtensionAngle,
                    ballRadius = ballRadius,
                    screenW = screenW,
                    screenH = screenH,
                    saveFile = if (saveDebugOverlays) File(sessionDir, "step_${step}_line_click_confirm_retry.jpg") else null,
                )
                if (settledConfirmation.checked) {
                    confirmation = settledConfirmation.copy(
                        observedImpactTemporalStable = observedImpactIsTemporallyStable(
                            first = confirmation,
                            second = settledConfirmation,
                            ballRadius = ballRadius,
                        ),
                    )
                    decision.addProperty("lineClickConfirmationRetried", true)
                    lineClickReadyForShot = confirmation.aligned == true && targetPathReadyForShot(confirmation)
                }
            }
            var tapCorrection: TrainingTapCorrectionResult? = null
            val tapCorrectionEligible = tapOnlyAim &&
                !lineClickReadyForShot &&
                trainingArenaAim &&
                selectedLocalGeometryCandidate &&
                selectedLocalGeometryScore >= LOCAL_GEOMETRY_CHALLENGE_PROBE_LOW_CUT_MIN_SCORE &&
                !residualAimTapAlreadyDispatched &&
                (confirmation.aligned == true || confirmation.closeEnough) &&
                confirmation.targetPredictionStrongEnough &&
                confirmation.targetPredictionAssociatedWithTargetBall
            if (tapCorrectionEligible) {
                val correctionResult = correctTrainingTapOnlyAim(
                    service = service,
                    cueBall = cueBall,
                    ghostBall = ghostBall,
                    targetBall = targetBall,
                    safeTargetPocket = safeTargetPocket,
                    targetAngle = targetAngle,
                    targetExtensionAngle = targetExtensionAngle,
                    ballRadius = ballRadius,
                    screenW = screenW,
                    screenH = screenH,
                    sessionDir = sessionDir,
                    step = step,
                    saveDebugOverlays = saveDebugOverlays,
                    initialConfirmation = confirmation,
                    fastShotPolicy = fastShotPolicy,
                )
                tapCorrection = correctionResult
                correctionResult.finalConfirmation?.takeIf { it.checked }?.let { confirmation = it }
                lineClickReadyForShot = correctionResult.confirmed && targetPathReadyForShot(confirmation)
                decision.addProperty("trainingTapCorrectionAttempted", correctionResult.attempted)
                decision.addProperty("trainingTapCorrectionTaps", correctionResult.taps)
                decision.addProperty("trainingTapCorrectionSameCandidateRetained", correctionResult.attempted)
                correctionResult.initialTargetErrorDeg?.let { decision.addProperty("trainingTapCorrectionInitialErrorDeg", roundMetric(it)) }
                correctionResult.finalTargetErrorDeg?.let { decision.addProperty("trainingTapCorrectionFinalErrorDeg", roundMetric(it)) }
                if (lineClickReadyForShot) {
                    decision.addProperty("candidateRejected", false)
                    decision.addProperty("candidate_rejected", false)
                    decision.addProperty("targetLineEntersPocket", true)
                    decision.addProperty("target_line_enters_pocket", true)
                    val correctedShot = executePowerShot(service, decision, screenW, screenH, shotPower)
                    val shotIteration = mapOf(
                        "iteration" to correctionResult.taps + 1,
                        "decision" to "tap_only_same_candidate_residual_corrected_shot",
                        "shotAlignmentMode" to "target_prediction_residual_confirmed",
                        "aimControlMode" to "line_click_tap_only_residual_correction",
                        "candidateId" to selectedCandidateId,
                        "candidate_id" to selectedCandidateId,
                        "sameCandidateRetained" to true,
                        "same_candidate_retained" to true,
                        "initialTargetErrorDeg" to correctionResult.initialTargetErrorDeg?.let { roundMetric(it) },
                        "finalTargetErrorDeg" to correctionResult.finalTargetErrorDeg?.let { roundMetric(it) },
                        "shotPower" to shotPower,
                        "shotStatus" to correctedShot.status,
                    )
                    return ActionResult(
                        performed = aimTap.performed && correctionResult.performed && correctedShot.performed,
                        status = if (correctedShot.performed) {
                            "geometry_aim_tap_only_residual_corrected_shot_success"
                        } else {
                            "geometry_aim_shot_failed"
                        },
                        detail = "training tap-only aim retained candidate=$selectedCandidateId, corrected target prediction error ${correctionResult.initialTargetErrorDeg?.let { roundMetric(it) }}deg -> ${correctionResult.finalTargetErrorDeg?.let { roundMetric(it) }}deg with ${correctionResult.taps} extra path tap(s), then shot; no left slider or drag used | ${correctedShot.detail}",
                        coordinates = mapOf(
                            "geometry" to referenceMap,
                            "aimControlMode" to "line_click_tap_only_residual_correction",
                            "shotAlignmentMode" to "target_prediction_residual_confirmed",
                            "candidateId" to selectedCandidateId,
                            "candidate_id" to selectedCandidateId,
                            "sameCandidateRetained" to true,
                            "same_candidate_retained" to true,
                            "initialAimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                            "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                            "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                            "cutAngleDeg" to roundMetric(cutAngleDeg),
                            "shotPower" to shotPower,
                            "pathBlocked" to pathBlocked,
                            "targetLineEntersPocket" to true,
                            "target_line_enters_pocket" to true,
                            "shotConfirmed" to true,
                            "shot_confirmed" to true,
                            "screenshots" to 1 + correctionResult.taps,
                            "taps" to (if (initialAimTapAlreadyDispatched) 0 else 1) + correctionResult.taps,
                            "directionTapCountThisStep" to (if (initialAimTapAlreadyDispatched) 0 else 1) + correctionResult.taps,
                            "drags" to 0,
                            "tapOnlyAim" to true,
                            "initialAimTapDispatched" to !initialAimTapAlreadyDispatched,
                            "residualAimTapDispatched" to correctionResult.performed,
                            "initialAimTapAlreadyDispatched" to initialAimTapAlreadyDispatched,
                            "residualAimTapAlreadyDispatched" to residualAimTapAlreadyDispatched,
                            "initialAimTap" to aimTap.coordinates,
                            "tapCorrection" to correctionResult.toMap(),
                            "confirmation" to confirmation.toMap(),
                            "shot" to correctedShot.coordinates,
                            "iterations" to correctionResult.iterations + listOf(shotIteration),
                        ),
                    )
                }
            }
            val shouldRepairLineClick = confirmation.checked &&
                !lineClickReadyForShot &&
                (confirmation.aligned == false || requireTargetPotPath)
            if (tapOnlyAim && !lineClickReadyForShot) {
                if (trainingArenaAim) {
                    val correctionFailureKind = tapCorrection?.failureKind ?: when {
                        confirmation.observedImpact == null -> "OBSERVED_IMPACT_UNAVAILABLE"
                        !confirmation.predictionLineIdentityConfirmed -> "PREDICTION_LINE_IDENTITY_UNCONFIRMED"
                        else -> "LINE_CONFIRMATION_UNCERTAIN"
                    }
                    val perceptionUncertain = correctionFailureKind in setOf(
                        "OBSERVED_IMPACT_UNAVAILABLE",
                        "CONFIRMATION_UNAVAILABLE",
                        "TARGET_PREDICTION_UNAVAILABLE",
                        "PREDICTION_LINE_IDENTITY_UNCONFIRMED",
                        "LINE_CONFIRMATION_UNCERTAIN",
                    )
                    val executionUnresponsive = correctionFailureKind in setOf(
                        "NO_RESPONSE",
                        "REVERSED",
                    )
                    val status = when {
                        perceptionUncertain -> "geometry_aim_tap_only_perception_uncertain"
                        executionUnresponsive -> "geometry_aim_tap_only_execution_unresponsive"
                        correctionFailureKind == "AIM_CORRECTION_COMMAND_INVALID" -> "geometry_aim_tap_only_command_invalid"
                        else -> "geometry_aim_tap_only_rescreen"
                    }
                    decision.addProperty("tapOnlyAim", true)
                    decision.addProperty("candidateRejected", false)
                    decision.addProperty("candidate_rejected", false)
                    decision.remove("replanAction")
                    decision.remove("replan_action")
                    decision.addProperty("trainingShotCandidateRetainedForFreshFrame", true)
                    decision.addProperty("trainingAimCorrectionFailureKind", correctionFailureKind)
                    decision.addProperty("trainingAimControlPerceptionUncertain", perceptionUncertain)
                    decision.addProperty("trainingAimControlExecutionUnresponsive", executionUnresponsive)
                    decision.addProperty("aimControlTrainable", false)
                    decision.addProperty("candidateSelectionTrainable", false)
                    decision.addProperty("shotFired", false)
                    return ActionResult(
                        performed = (!initialAimTapAlreadyDispatched && aimTap.performed) ||
                            (tapCorrection?.performed == true),
                        status = status,
                        detail = "training tap-only aim kept candidate=$selectedCandidateId locked after $correctionFailureKind; no restore, replan, or shot fired. A fresh frame must verify the same target and pocket; repeated direction taps are suppressed.",
                        coordinates = mapOf(
                            "geometry" to referenceMap,
                            "aimControlMode" to "line_click_tap_only_locked_candidate",
                            "shotAlignmentMode" to "locked_candidate_unconfirmed",
                            "candidateId" to selectedCandidateId,
                            "candidate_id" to selectedCandidateId,
                            "sameCandidateRetained" to true,
                            "same_candidate_retained" to true,
                            "candidateRejected" to false,
                            "candidate_rejected" to false,
                            "candidateFailureKind" to correctionFailureKind,
                            "candidatePerceptionUncertain" to perceptionUncertain,
                            "candidateExecutionUnresponsive" to executionUnresponsive,
                            "aimControlTrainable" to false,
                            "candidateSelectionTrainable" to false,
                            "shotFired" to false,
                            "initialAimTapDispatched" to !initialAimTapAlreadyDispatched,
                            "residualAimTapDispatched" to (tapCorrection?.performed == true),
                            "initialAimTapAlreadyDispatched" to initialAimTapAlreadyDispatched,
                            "residualAimTapAlreadyDispatched" to residualAimTapAlreadyDispatched,
                            "directionTapCountThisStep" to (if (initialAimTapAlreadyDispatched) 0 else 1) + (tapCorrection?.taps ?: 0),
                            "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                            "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                            "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                            "tapCorrection" to tapCorrection?.toMap(),
                            "confirmation" to confirmation.toMap(),
                        ),
                    )
                }
                val candidateRejected = confirmation.checked &&
                    (confirmation.aligned == false || !targetPathReadyForShot(confirmation))
                val finalAimAttempt = readBooleanField(decision, "trainingFinalAimAttempt", "training_final_aim_attempt") == true
                if (candidateRejected && trainingArenaAim) {
                    val restorePurpose = if (finalAimAttempt) "fallback" else "replan"
                    decision.addProperty("tapOnlyAim", true)
                    decision.addProperty("trainingAimCandidateRejectedBeforeFallback", finalAimAttempt)
                    decision.addProperty("trainingAimCandidateRejectedBeforeReplan", !finalAimAttempt)
                    decision.addProperty("trainingKeepCurrentDirectionFullPower", finalAimAttempt)
                    decision.addProperty("trainingInitialDirectionPreserved", false)
                    decision.addProperty("trainingShotDeadlineFallback", false)
                    decision.addProperty("trainingCandidateAttemptsExhaustedFallback", finalAimAttempt)
                    decision.addProperty("trainingRestorePurpose", restorePurpose)
                    decision.addProperty("trainingFallbackRestorePendingFreshFrame", finalAimAttempt)
                    decision.addProperty("candidateRejected", true)
                    decision.addProperty("replanAction", "REJECT_CURRENT_CANDIDATE_AND_REPLAN")
                    decision.addProperty("targetLineEntersPocket", false)
                    if (finalAimAttempt) {
                        decision.addProperty("power", RANKED_UNCLEAR_TARGET_POWER)
                        decision.addProperty("challengeNoClearPotFullPower", true)
                        decision.addProperty("challengeNoClearPotReason", "training_final_aim_candidate_unconfirmed_restore_then_confirm_fresh_frame")
                    }
                    val restoreResult = restoreTrainingArenaLockedTargetDirection(
                        service = service,
                        decision = decision,
                        imageWidth = imageWidth,
                        imageHeight = imageHeight,
                        screenW = screenW,
                        screenH = screenH,
                        purpose = restorePurpose,
                    )
                    val restoreIterationLog = mapOf(
                        "iteration" to 1,
                        "decision" to if (finalAimAttempt) {
                            "tap_only_final_candidate_unconfirmed_restore_then_fresh_frame"
                        } else {
                            "tap_only_candidate_unconfirmed_restore_before_replan"
                        },
                        "shotAlignmentMode" to "ghost_ball_line_click_tap_only_unconfirmed_restore",
                        "aimControlMode" to "line_click_tap_only_then_restore_locked_target",
                        "candidateId" to selectedCandidateId,
                        "candidate_id" to selectedCandidateId,
                        "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                        "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                        "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                        "cutAngleDeg" to roundMetric(cutAngleDeg),
                        "pathBlocked" to pathBlocked,
                        "candidateRejected" to true,
                        "candidate_rejected" to true,
                        "shotConfirmed" to false,
                        "sameCandidateCorrectionAttempted" to (tapCorrection?.attempted == true),
                        "tapCorrection" to tapCorrection?.toMap(),
                        "restorePurpose" to restorePurpose,
                        "restoreStatus" to restoreResult.status,
                        "confirmation" to confirmation.toMap(),
                    )
                    return ActionResult(
                        performed = restoreResult.performed,
                        status = restoreResult.status,
                        detail = "training tap-only candidate was not confirmed after same-candidate correction taps=${tapCorrection?.taps ?: 0}; restored the locked target direction for $restorePurpose and did not shoot. A fresh stable frame is required before any fallback shot. correction=${tapCorrection?.detail} confirmation=${confirmation.detail} restore=${restoreResult.detail}",
                        coordinates = mapOf(
                            "geometry" to referenceMap,
                            "aimControlMode" to "line_click_tap_only_then_restore_locked_target",
                            "shotAlignmentMode" to "ghost_ball_line_click_tap_only_unconfirmed_restore",
                            "candidateId" to selectedCandidateId,
                            "candidate_id" to selectedCandidateId,
                            "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                            "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                            "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                            "cutAngleDeg" to roundMetric(cutAngleDeg),
                            "pathBlocked" to pathBlocked,
                            "candidateRejected" to true,
                            "candidate_rejected" to true,
                            "shotConfirmed" to false,
                            "shot_confirmed" to false,
                            "screenshots" to 1 + (tapCorrection?.taps ?: 0),
                            "taps" to 1 + (tapCorrection?.taps ?: 0),
                            "drags" to 0,
                            "tapOnlyAim" to true,
                            "aimTap" to aimTap.coordinates,
                            "tapCorrection" to tapCorrection?.toMap(),
                            "confirmation" to confirmation.toMap(),
                            "restorePurpose" to restorePurpose,
                            "restore" to restoreResult.toMap(),
                            "iterations" to (tapCorrection?.iterations ?: emptyList()) + listOf(restoreIterationLog),
                        ),
                    )
                }
                val replanAction = "REJECT_CURRENT_CANDIDATE_AND_REPLAN".takeIf { candidateRejected }
                decision.addProperty("tapOnlyAim", true)
                decision.addProperty("candidateRejected", candidateRejected)
                replanAction?.let { decision.addProperty("replanAction", it) }
                val iterationLog = mapOf(
                    "iteration" to 1,
                    "decision" to if (candidateRejected) "tap_only_line_click_candidate_rejected" else "tap_only_line_click_rescreen",
                    "shotAlignmentMode" to "ghost_ball_line_click_tap_only_unconfirmed",
                    "aimControlMode" to "line_click_tap_only",
                    "candidateId" to selectedCandidateId,
                    "candidate_id" to selectedCandidateId,
                    "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                    "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                    "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                    "cutAngleDeg" to roundMetric(cutAngleDeg),
                    "pathBlocked" to pathBlocked,
                    "candidateRejected" to candidateRejected,
                    "candidate_rejected" to candidateRejected,
                    "replanAction" to replanAction,
                    "replan_action" to replanAction,
                    "shotConfirmed" to false,
                    "tapOnlyAim" to true,
                    "tapCorrection" to tapCorrection?.toMap(),
                    "confirmation" to confirmation.toMap(),
                )
                return ActionResult(
                    performed = aimTap.performed,
                    status = if (candidateRejected) "geometry_aim_tap_only_candidate_rejected" else "geometry_aim_tap_only_rescreen",
                    detail = "training tap-only aim did not confirm the prediction line after same-candidate correction taps=${tapCorrection?.taps ?: 0}; no left slider or table drag was executed. candidateRejected=$candidateRejected correction=${tapCorrection?.detail} confirmation=${confirmation.detail}",
                    coordinates = mapOf(
                        "geometry" to referenceMap,
                        "aimControlMode" to "line_click_tap_only",
                        "shotAlignmentMode" to "ghost_ball_line_click_tap_only_unconfirmed",
                        "candidateId" to selectedCandidateId,
                        "candidate_id" to selectedCandidateId,
                        "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                        "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                        "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                        "cutAngleDeg" to roundMetric(cutAngleDeg),
                        "pathBlocked" to pathBlocked,
                        "candidateRejected" to candidateRejected,
                        "candidate_rejected" to candidateRejected,
                        "replanAction" to replanAction,
                        "replan_action" to replanAction,
                        "shotConfirmed" to false,
                        "shot_confirmed" to false,
                        "screenshots" to 1 + (tapCorrection?.taps ?: 0),
                        "taps" to 1 + (tapCorrection?.taps ?: 0),
                        "drags" to 0,
                        "tapOnlyAim" to true,
                        "aimTap" to aimTap.coordinates,
                        "tapCorrection" to tapCorrection?.toMap(),
                        "confirmation" to confirmation.toMap(),
                        "iterations" to (tapCorrection?.iterations ?: emptyList()) + listOf(iterationLog),
                    ),
                )
            }
            if (shouldRepairLineClick) {
                val repair = repairUnconfirmedLineClickAim(
                    service = service,
                    cueBall = cueBall,
                    ghostBall = ghostBall,
                    targetBall = targetBall,
                    safeTargetPocket = safeTargetPocket,
                    targetAngle = targetAngle,
                    targetExtensionAngle = targetExtensionAngle,
                    ballRadius = ballRadius,
                    screenW = screenW,
                    screenH = screenH,
                    sessionDir = sessionDir,
                    step = step,
                    saveDebugOverlays = saveDebugOverlays,
                    aimClickPoint = aimClickPoint,
                    initialConfirmation = confirmation,
                    requireTargetPotPath = requireTargetPotPath,
                )
                if (repair.confirmed && (!requireTargetPotPath || repair.finalConfirmation?.targetPotPathConfirmed == true)) {
                    val repairedShot = executePowerShot(service, decision, screenW, screenH, shotPower)
                    val repairIterationLog = mapOf(
                        "iteration" to 1,
                        "decision" to "line_click_drag_repair_shot",
                        "shotAlignmentMode" to "ghost_ball_line_click_drag_repair",
                        "aimControlMode" to "line_click_drag_repair",
                        "candidateId" to selectedCandidateId,
                        "candidate_id" to selectedCandidateId,
                        "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                        "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                        "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                        "cutAngleDeg" to roundMetric(cutAngleDeg),
                        "shotPower" to shotPower,
                        "pathBlocked" to pathBlocked,
                        "targetLineEntersPocket" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                        "target_line_enters_pocket" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                        "targetPredictionErrorDeg" to repair.finalConfirmation?.targetPredictionAngleErrorDeg,
                        "candidateRejected" to false,
                        "shotConfirmed" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                        "aimTapStatus" to aimTap.status,
                        "initialConfirmation" to confirmation.toMap(),
                        "repair" to repair.toMap(),
                        "shotStatus" to repairedShot.status,
                    )
                    return ActionResult(
                        performed = aimTap.performed && repair.performed && repairedShot.performed,
                        status = if (repairedShot.performed) "geometry_aim_line_click_drag_confirmed_shot_success" else "geometry_aim_shot_failed",
                        detail = "geometryAim line-click was repaired by drag; cutAngleDeg=${roundMetric(cutAngleDeg)} drags=${repair.drags} confirmation=${repair.finalConfirmation?.detail} repair=${repair.detail} | ${repairedShot.detail}",
                        coordinates = mapOf(
                            "geometry" to referenceMap,
                            "aimControlMode" to "line_click_drag_repair",
                            "shotAlignmentMode" to "ghost_ball_line_click_drag_repair",
                            "candidateId" to selectedCandidateId,
                            "candidate_id" to selectedCandidateId,
                            "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                            "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                            "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                            "cutAngleDeg" to roundMetric(cutAngleDeg),
                            "shotPower" to shotPower,
                            "pathBlocked" to pathBlocked,
                            "targetLineEntersPocket" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                            "target_line_enters_pocket" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                            "targetPredictionErrorDeg" to repair.finalConfirmation?.targetPredictionAngleErrorDeg,
                            "candidateRejected" to false,
                            "candidate_rejected" to false,
                            "shotConfirmed" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                            "shot_confirmed" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                            "screenshots" to 1 + repair.drags,
                            "drags" to repair.drags,
                            "aimTap" to aimTap.coordinates,
                            "initialConfirmation" to confirmation.toMap(),
                            "repair" to repair.toMap(),
                            "confirmation" to repair.finalConfirmation?.toMap(),
                            "shot" to repairedShot.coordinates,
                            "iterations" to listOf(repairIterationLog) + repair.iterations,
                        )
                    )
                }
                if (llmSelectShotCandidate || challengeMode || rankedTargetPredictionRequired) {
                    val blockedIterationLog = mapOf(
                        "iteration" to 1,
                        "decision" to "line_click_drag_unconfirmed_no_shot",
                        "shotAlignmentMode" to "ghost_ball_line_click_drag_unconfirmed_no_shot",
                        "aimControlMode" to "line_click_drag_repair",
                        "candidateId" to selectedCandidateId,
                        "candidate_id" to selectedCandidateId,
                        "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                        "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                        "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                        "cutAngleDeg" to roundMetric(cutAngleDeg),
                        "shotPower" to shotPower,
                        "pathBlocked" to pathBlocked,
                        "targetLineEntersPocket" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                        "target_line_enters_pocket" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                        "targetPredictionErrorDeg" to repair.finalConfirmation?.targetPredictionAngleErrorDeg,
                        "candidateRejected" to actionRequestsCandidateReplan(
                            ActionResult(false, "geometry_aim_line_click_drag_unconfirmed_no_shot", repair.detail, repair.toMap())
                        ),
                        "shotConfirmed" to false,
                        "aimTapStatus" to aimTap.status,
                        "initialConfirmation" to confirmation.toMap(),
                        "repair" to repair.toMap(),
                    )
                    return ActionResult(
                        performed = aimTap.performed || repair.performed,
                        status = "geometry_aim_line_click_drag_unconfirmed_no_shot",
                        detail = "geometryAim line-click repair was not confirmed; blocked blind shot in candidate-selection/challenge mode. cutAngleDeg=${roundMetric(cutAngleDeg)} initial=${confirmation.detail} repair=${repair.detail}",
                        coordinates = mapOf(
                            "geometry" to referenceMap,
                            "aimControlMode" to "line_click_drag_repair",
                            "shotAlignmentMode" to "ghost_ball_line_click_drag_unconfirmed_no_shot",
                            "candidateId" to selectedCandidateId,
                            "candidate_id" to selectedCandidateId,
                            "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                            "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                            "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                            "cutAngleDeg" to roundMetric(cutAngleDeg),
                            "shotPower" to shotPower,
                            "pathBlocked" to pathBlocked,
                            "targetLineEntersPocket" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                            "target_line_enters_pocket" to (repair.finalConfirmation?.targetPotPathConfirmed == true),
                            "targetPredictionErrorDeg" to repair.finalConfirmation?.targetPredictionAngleErrorDeg,
                            "candidateRejected" to actionRequestsCandidateReplan(
                                ActionResult(false, "geometry_aim_line_click_drag_unconfirmed_no_shot", repair.detail, repair.toMap())
                            ),
                            "candidate_rejected" to actionRequestsCandidateReplan(
                                ActionResult(false, "geometry_aim_line_click_drag_unconfirmed_no_shot", repair.detail, repair.toMap())
                            ),
                            "shotConfirmed" to false,
                            "shot_confirmed" to false,
                            "screenshots" to 1 + repair.drags,
                            "drags" to repair.drags,
                            "aimTap" to aimTap.coordinates,
                            "initialConfirmation" to confirmation.toMap(),
                            "repair" to repair.toMap(),
                            "confirmation" to (repair.finalConfirmation?.toMap() ?: confirmation.toMap()),
                            "iterations" to listOf(blockedIterationLog) + repair.iterations,
                        )
                    )
                }
                val finalLineClickConfirmation = repair.finalConfirmation ?: confirmation
                val closeEnoughSafeToShoot = finalLineClickConfirmation.closeEnough &&
                    finalLineClickConfirmation.cueGhostCheck?.forward == true &&
                    (!requireTargetPotPath || finalLineClickConfirmation.targetPotPathConfirmed)
                if (challengeMode && closeEnoughSafeToShoot) {
                    val closeEnoughShot = executePowerShot(service, decision, screenW, screenH, shotPower)
                    val closeEnoughIterationLog = mapOf(
                        "iteration" to 1,
                        "decision" to "line_click_close_enough_shot",
                        "shotAlignmentMode" to "ghost_ball_line_click_close_enough",
                        "aimControlMode" to if (repair.attempted) "line_click_drag_repair" else "line_click",
                        "candidateId" to selectedCandidateId,
                        "candidate_id" to selectedCandidateId,
                        "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                        "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                        "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                        "cutAngleDeg" to roundMetric(cutAngleDeg),
                        "shotPower" to shotPower,
                        "pathBlocked" to pathBlocked,
                        "targetLineEntersPocket" to finalLineClickConfirmation.targetPotPathConfirmed,
                        "target_line_enters_pocket" to finalLineClickConfirmation.targetPotPathConfirmed,
                        "targetPredictionErrorDeg" to finalLineClickConfirmation.targetPredictionAngleErrorDeg,
                        "candidateRejected" to false,
                        "shotConfirmed" to finalLineClickConfirmation.targetPotPathConfirmed,
                        "aimTapStatus" to aimTap.status,
                        "confirmation" to confirmation.toMap(),
                        "repair" to repair.toMap(),
                        "shotStatus" to closeEnoughShot.status,
                    )
                    return ActionResult(
                        performed = aimTap.performed && closeEnoughShot.performed,
                        status = if (closeEnoughShot.performed) {
                            if (repair.attempted) "geometry_aim_line_click_drag_close_enough_shot_success" else "geometry_aim_line_click_close_enough_shot_success"
                        } else {
                            "geometry_aim_shot_failed"
                        },
                        detail = "geometryAim line-click closeEnough accepted; cutAngleDeg=${roundMetric(cutAngleDeg)} confirmation=${finalLineClickConfirmation.detail} repair=${repair.detail} | ${closeEnoughShot.detail}",
                        coordinates = mapOf(
                            "geometry" to referenceMap,
                            "aimControlMode" to closeEnoughIterationLog["aimControlMode"],
                            "shotAlignmentMode" to "ghost_ball_line_click_close_enough",
                            "candidateId" to selectedCandidateId,
                            "candidate_id" to selectedCandidateId,
                            "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                            "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                            "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                            "cutAngleDeg" to roundMetric(cutAngleDeg),
                            "shotPower" to shotPower,
                            "pathBlocked" to pathBlocked,
                            "targetLineEntersPocket" to finalLineClickConfirmation.targetPotPathConfirmed,
                            "target_line_enters_pocket" to finalLineClickConfirmation.targetPotPathConfirmed,
                            "targetPredictionErrorDeg" to finalLineClickConfirmation.targetPredictionAngleErrorDeg,
                            "candidateRejected" to false,
                            "candidate_rejected" to false,
                            "shotConfirmed" to finalLineClickConfirmation.targetPotPathConfirmed,
                            "shot_confirmed" to finalLineClickConfirmation.targetPotPathConfirmed,
                            "screenshots" to 1 + repair.drags,
                            "drags" to repair.drags,
                            "aimTap" to aimTap.coordinates,
                            "initialConfirmation" to confirmation.toMap(),
                            "repair" to repair.toMap(),
                            "confirmation" to finalLineClickConfirmation.toMap(),
                            "shot" to closeEnoughShot.coordinates,
                            "iterations" to listOf(closeEnoughIterationLog) + repair.iterations,
                        )
                    )
                }
                val unconfirmedFallbackPower = if (challengeMode) RANKED_UNCLEAR_TARGET_POWER else if (isRankedGameMode(decision)) shotPower.coerceAtLeast(0.82) else GEOMETRY_AIM_FALLBACK_POWER
                val fallbackShot = executePowerShot(service, decision, screenW, screenH, unconfirmedFallbackPower)
                val fallbackDecision = if (repair.attempted) "line_click_drag_unconfirmed_fallback_shot" else "line_click_unconfirmed_fallback_shot"
                val fallbackAimControlMode = if (repair.attempted) "line_click_drag_repair" else "line_click"
                val fallbackShotAlignmentMode = if (repair.attempted) "line_click_drag_unconfirmed" else "line_click_unconfirmed"
                val fallbackIterationLog = mapOf(
                    "iteration" to 1,
                    "decision" to fallbackDecision,
                    "shotAlignmentMode" to fallbackShotAlignmentMode,
                    "aimControlMode" to fallbackAimControlMode,
                    "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                    "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                    "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                    "cutAngleDeg" to roundMetric(cutAngleDeg),
                    "shotPower" to unconfirmedFallbackPower,
                    "pathBlocked" to pathBlocked,
                    "aimTapStatus" to aimTap.status,
                    "confirmation" to confirmation.toMap(),
                    "repair" to repair.toMap(),
                    "shotStatus" to fallbackShot.status,
                )
                return ActionResult(
                    performed = aimTap.performed && fallbackShot.performed,
                    status = if (fallbackShot.performed) {
                        if (repair.attempted) "geometry_aim_line_click_drag_unconfirmed_fallback_shot_success" else "geometry_aim_line_click_unconfirmed_fallback_shot_success"
                    } else {
                        "geometry_aim_shot_failed"
                    },
                    detail = "geometryAim line-click was not confirmed after repairAttempted=${repair.attempted}; fallback power=$unconfirmedFallbackPower cutAngleDeg=${roundMetric(cutAngleDeg)} initial=${confirmation.detail} repair=${repair.detail} | ${fallbackShot.detail}",
                    coordinates = mapOf(
                        "geometry" to referenceMap,
                        "aimControlMode" to fallbackAimControlMode,
                        "shotAlignmentMode" to fallbackShotAlignmentMode,
                        "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                        "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                        "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                        "cutAngleDeg" to roundMetric(cutAngleDeg),
                        "shotPower" to unconfirmedFallbackPower,
                        "pathBlocked" to pathBlocked,
                        "screenshots" to 1 + repair.drags,
                        "drags" to repair.drags,
                        "aimTap" to aimTap.coordinates,
                        "initialConfirmation" to confirmation.toMap(),
                        "repair" to repair.toMap(),
                        "confirmation" to (repair.finalConfirmation?.toMap() ?: confirmation.toMap()),
                        "shot" to fallbackShot.coordinates,
                        "iterations" to listOf(fallbackIterationLog) + repair.iterations,
                    )
                )
            }
            if (requireTargetPotPath && (confirmation.aligned != true || !confirmation.targetPotPathConfirmed)) {
                if (llmSelectShotCandidate || challengeMode || rankedTargetPredictionRequired) {
                    val blockedIterationLog = mapOf(
                        "iteration" to 1,
                        "decision" to "line_click_target_path_unconfirmed_no_shot",
                        "shotAlignmentMode" to "ghost_ball_line_click_target_path_unconfirmed_no_shot",
                        "aimControlMode" to "line_click",
                        "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                        "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                        "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                        "cutAngleDeg" to roundMetric(cutAngleDeg),
                        "shotPower" to shotPower,
                        "pathBlocked" to pathBlocked,
                        "aimTapStatus" to aimTap.status,
                        "confirmation" to confirmation.toMap(),
                    )
                    return ActionResult(
                        performed = aimTap.performed,
                        status = "geometry_aim_unconfirmed_no_shot",
                        detail = "geometryAim line-click did not confirm target-ball pot path; blocked blind full-power shot in candidate-selection/challenge mode. cutAngleDeg=${roundMetric(cutAngleDeg)} confirmation=${confirmation.detail}",
                        coordinates = mapOf(
                            "geometry" to referenceMap,
                            "aimControlMode" to "line_click",
                            "shotAlignmentMode" to "ghost_ball_line_click_target_path_unconfirmed_no_shot",
                            "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                            "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                            "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                            "cutAngleDeg" to roundMetric(cutAngleDeg),
                            "shotPower" to shotPower,
                            "pathBlocked" to pathBlocked,
                            "screenshots" to 1,
                            "drags" to 0,
                            "aimTap" to aimTap.coordinates,
                            "confirmation" to confirmation.toMap(),
                            "iterations" to listOf(blockedIterationLog),
                        )
                    )
                }
                val fullPowerShot = executePowerShot(service, decision, screenW, screenH, RANKED_UNCLEAR_TARGET_POWER)
                val fallbackIterationLog = mapOf(
                    "iteration" to 1,
                    "decision" to "line_click_target_path_unconfirmed_full_power_shot",
                    "shotAlignmentMode" to "ghost_ball_line_click_target_path_unconfirmed_full_power",
                    "aimControlMode" to "line_click",
                    "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                    "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                    "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                    "cutAngleDeg" to roundMetric(cutAngleDeg),
                    "shotPower" to RANKED_UNCLEAR_TARGET_POWER,
                    "pathBlocked" to pathBlocked,
                    "aimTapStatus" to aimTap.status,
                    "confirmation" to confirmation.toMap(),
                    "shotStatus" to fullPowerShot.status,
                )
                return ActionResult(
                    performed = aimTap.performed && fullPowerShot.performed,
                    status = if (fullPowerShot.performed) "geometry_aim_unconfirmed_full_power_shot_success" else "geometry_aim_shot_failed",
                    detail = "geometryAim line-click did not confirm target-ball pot path; challenge mode stops further aiming and shoots full power. cutAngleDeg=${roundMetric(cutAngleDeg)} confirmation=${confirmation.detail} | ${fullPowerShot.detail}",
                    coordinates = mapOf(
                        "geometry" to referenceMap,
                        "aimControlMode" to "line_click",
                        "shotAlignmentMode" to "ghost_ball_line_click_target_path_unconfirmed_full_power",
                        "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                        "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                        "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                        "cutAngleDeg" to roundMetric(cutAngleDeg),
                        "shotPower" to RANKED_UNCLEAR_TARGET_POWER,
                        "pathBlocked" to pathBlocked,
                        "screenshots" to 1,
                        "drags" to 0,
                        "aimTap" to aimTap.coordinates,
                        "confirmation" to confirmation.toMap(),
                        "shot" to fullPowerShot.coordinates,
                        "iterations" to listOf(fallbackIterationLog),
                    )
                )
            }
            val shot = executePowerShot(service, decision, screenW, screenH, shotPower)
            val iterationLog = mapOf(
                "iteration" to 1,
                "decision" to "line_click_aim_and_shot",
                "shotAlignmentMode" to "ghost_ball_line_click",
                "aimControlMode" to "line_click",
                "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                "cutAngleDeg" to roundMetric(cutAngleDeg),
                "shotPower" to shotPower,
                "pathBlocked" to pathBlocked,
                "aimTapStatus" to aimTap.status,
                "confirmation" to confirmation.toMap(),
                "shotStatus" to shot.status,
            )
            return ActionResult(
                performed = aimTap.performed && shot.performed,
                status = if (shot.performed) "geometry_aim_line_click_shot_success" else "geometry_aim_shot_failed",
                detail = "geometryAim line-click shot mode=ghost_ball_line_click; aimClick=(${aimClickPoint.x},${aimClickPoint.y}) cueBall=$cueBall ghostBall=$ghostBall pathBlocked=$pathBlocked power=$shotPower cutAngleDeg=${roundMetric(cutAngleDeg)} confirmation=${confirmation.detail} | ${aimTap.detail} | ${shot.detail}",
                coordinates = mapOf(
                    "geometry" to referenceMap,
                    "aimControlMode" to "line_click",
                    "shotAlignmentMode" to "ghost_ball_line_click",
                    "aimClickPoint" to mapOf("x" to aimClickPoint.x, "y" to aimClickPoint.y),
                    "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                    "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                    "cutAngleDeg" to roundMetric(cutAngleDeg),
                    "shotPower" to shotPower,
                    "pathBlocked" to pathBlocked,
                    "screenshots" to 1,
                    "drags" to 0,
                    "aimTap" to aimTap.coordinates,
                    "confirmation" to confirmation.toMap(),
                    "shot" to shot.coordinates,
                    "iterations" to listOf(iterationLog),
                )
            )
        }
        val targetWidth = ScreenshotScaleUtils.targetWidthForMaxLongEdge(
            screenWidth = service.getScreenWidth().takeIf { it > 0 },
            screenHeight = service.getScreenHeight().takeIf { it > 0 },
            maxLongEdge = GEOMETRY_AIM_SCREENSHOT_MAX_LONG_EDGE,
        )
        var screenshots = 0
        var drags = 0
        var alignedFrames = 0
        var lastOverlay: String? = null
        var lastCueDetection: GuideLineDetection? = null
        var lastPredictionDetection: GuideLineDetection? = null
        var lastControlPredictionDetection: GuideLineDetection? = null
        var lastDirectionKnob: ScreenPoint? = null
        var lastCueGhostCheck: RayPointCheck? = null
        var lastCueAngleErrorDeg: Double? = null
        var lastPredictionAngleErrorDeg: Double? = null
        var lastControlPredictionAngleErrorDeg: Double? = null
        var lastPocketCheck: PocketRayCheck? = null
        var previousControlError: Double? = null
        var previousDragPixels: Double? = null
        var previousControlMode: String? = null
        var dragDirectionMultiplier = 1.0
        var pixelsPerRadian: Double? = null
        var rememberedPredictionDetection: GuideLineDetection? = null
        var rememberedPredictionFrames = 0
        var bestCueDetection: GuideLineDetection? = null
        var bestCueGhostCheck: RayPointCheck? = null
        var bestCueAngleErrorDeg: Double? = null
        var bestCueGhostDistance: Double? = null
        var bestOverlay: String? = null
        var bestIteration: Int? = null
        var noImproveFrames = 0
        var scanDirectionSign: Double? = null
        var previousCueAngleForScan: Double? = null
        var accumulatedScanRadians = 0.0
        val aimIterations = mutableListOf<Map<String, Any?>>()
        val calibrationDelta = Math.toRadians(DIRECTION_CONTROL_MIN_CALIBRATION_DELTA_DEG)
        val blockUnconfirmedFallbackShot = llmSelectShotCandidate || rankedTargetPredictionRequired

        fun fallbackNearestShot(fallbackReason: String): ActionResult {
            val shotAlignmentMode = "ghost_ball_nearest_fallback"
            val fallbackCoordinates = mapOf(
                "geometry" to referenceMap,
                "shotAlignmentMode" to shotAlignmentMode,
                "fallbackReason" to fallbackReason,
                "fallbackBlocked" to blockUnconfirmedFallbackShot,
                "lastCueGhostCheck" to lastCueGhostCheck?.toMap(),
                "bestCueGhostCheck" to bestCueGhostCheck?.toMap(),
                "lastCueAngleErrorDeg" to lastCueAngleErrorDeg?.let { roundMetric(it) },
                "bestCueAngleErrorDeg" to bestCueAngleErrorDeg?.let { roundMetric(it) },
                "lastCueDetection" to lastCueDetection?.toMap(),
                "bestCueDetection" to bestCueDetection?.toMap(),
                "lastTargetPredictionDetection" to lastPredictionDetection?.toMap(),
                "lastControlPredictionDetection" to lastControlPredictionDetection?.toMap(),
                "lastPredictionAngleErrorDeg" to lastPredictionAngleErrorDeg?.let { roundMetric(it) },
                "lastControlPredictionAngleErrorDeg" to lastControlPredictionAngleErrorDeg?.let { roundMetric(it) },
                "lastPocketRayCheck" to lastPocketCheck?.toMap(),
                "lastDirectionKnob" to lastDirectionKnob?.let { mapOf("x" to it.x, "y" to it.y) },
                "alignedFrames" to alignedFrames,
                "noImproveFrames" to noImproveFrames,
                "accumulatedScanDeg" to roundMetric(Math.toDegrees(accumulatedScanRadians)),
                "maxScanDeg" to GEOMETRY_AIM_MAX_SCAN_DEG,
                "scanDirectionSign" to scanDirectionSign?.let { roundMetric(it) },
                "bestIteration" to bestIteration,
                "screenshots" to screenshots,
                "drags" to drags,
                "maxIterations" to GEOMETRY_AIM_MAX_ITERATIONS,
                "pixelsPerRadian" to pixelsPerRadian?.let { roundMetric(it) },
                "dragDirectionMultiplier" to dragDirectionMultiplier,
                "controlMode" to previousControlMode,
                "debugOverlay" to lastOverlay,
                "bestDebugOverlay" to bestOverlay,
                "iterations" to aimIterations,
            )
            if (blockUnconfirmedFallbackShot) {
                return ActionResult(
                    performed = false,
                    status = "geometry_aim_unconfirmed_no_shot",
                    detail = "geometryAim blocked unconfirmed fallback reason=$fallbackReason mode=$shotAlignmentMode; one-shot/teacher mode requires cue-to-target and target-to-pocket confirmation before firing, lastCueGhost=${lastCueGhostCheck?.toMap()}, bestCueGhost=${bestCueGhostCheck?.toMap()}, scannedDeg=${roundMetric(Math.toDegrees(accumulatedScanRadians))}/$GEOMETRY_AIM_MAX_SCAN_DEG, screenshots=$screenshots drags=$drags",
                    coordinates = fallbackCoordinates,
                )
            }
            val shot = executePowerShot(service, decision, screenW, screenH, shotPower)
            return ActionResult(
                performed = shot.performed,
                status = if (shot.performed) "geometry_aim_nearest_shot_success" else "geometry_aim_shot_failed",
                detail = "geometryAim fallback shot reason=$fallbackReason mode=$shotAlignmentMode; fired after scanning toward the closest white-vs-purple alignment, lastCueGhost=${lastCueGhostCheck?.toMap()}, bestCueGhost=${bestCueGhostCheck?.toMap()}, lastCueAngleErrorDeg=${lastCueAngleErrorDeg?.let { roundMetric(it) }}, bestCueAngleErrorDeg=${bestCueAngleErrorDeg?.let { roundMetric(it) }}, scannedDeg=${roundMetric(Math.toDegrees(accumulatedScanRadians))}/$GEOMETRY_AIM_MAX_SCAN_DEG, noImproveFrames=$noImproveFrames, screenshots=$screenshots drags=$drags power=$shotPower | ${shot.detail}",
                coordinates = mapOf(
                    "geometry" to referenceMap,
                    "shotAlignmentMode" to shotAlignmentMode,
                    "fallbackReason" to fallbackReason,
                    "lastCueGhostCheck" to lastCueGhostCheck?.toMap(),
                    "bestCueGhostCheck" to bestCueGhostCheck?.toMap(),
                    "lastCueAngleErrorDeg" to lastCueAngleErrorDeg?.let { roundMetric(it) },
                    "bestCueAngleErrorDeg" to bestCueAngleErrorDeg?.let { roundMetric(it) },
                    "lastCueDetection" to lastCueDetection?.toMap(),
                    "bestCueDetection" to bestCueDetection?.toMap(),
                    "lastTargetPredictionDetection" to lastPredictionDetection?.toMap(),
                    "lastControlPredictionDetection" to lastControlPredictionDetection?.toMap(),
                    "lastPredictionAngleErrorDeg" to lastPredictionAngleErrorDeg?.let { roundMetric(it) },
                    "lastControlPredictionAngleErrorDeg" to lastControlPredictionAngleErrorDeg?.let { roundMetric(it) },
                    "lastPocketRayCheck" to lastPocketCheck?.toMap(),
                    "lastDirectionKnob" to lastDirectionKnob?.let { mapOf("x" to it.x, "y" to it.y) },
                    "alignedFrames" to alignedFrames,
                    "noImproveFrames" to noImproveFrames,
                    "accumulatedScanDeg" to roundMetric(Math.toDegrees(accumulatedScanRadians)),
                    "maxScanDeg" to GEOMETRY_AIM_MAX_SCAN_DEG,
                    "scanDirectionSign" to scanDirectionSign?.let { roundMetric(it) },
                    "bestIteration" to bestIteration,
                    "screenshots" to screenshots,
                    "drags" to drags,
                    "maxIterations" to GEOMETRY_AIM_MAX_ITERATIONS,
                    "pixelsPerRadian" to pixelsPerRadian?.let { roundMetric(it) },
                    "dragDirectionMultiplier" to dragDirectionMultiplier,
                    "controlMode" to previousControlMode,
                    "debugOverlay" to lastOverlay,
                    "bestDebugOverlay" to bestOverlay,
                    "iterations" to aimIterations,
                    "shot" to shot.coordinates,
                )
            )
        }

        for (iteration in 0 until GEOMETRY_AIM_MAX_ITERATIONS) {
            val bitmap = takeScreenshotWithRetry(service, 1000L, targetWidth)
            screenshots += 1
            val cueDetection = bitmap?.let { detectCueGuideLineAngle(it, cueBall, targetAngle, screenW, screenH, ballRadius) }
            val directPrediction = bitmap?.let { detectTargetPredictionRay(it, targetBall, targetExtensionAngle, screenW, screenH, ballRadius) }
            val inferredPrediction = if (directPrediction == null || !isPredictionStrongEnoughForShot(directPrediction)) {
                bitmap?.let { detectTargetPredictionFromCueSeparation90(it, targetBall, targetExtensionAngle, screenW, screenH, ballRadius) }
            } else {
                null
            }
            val detectedPrediction = when {
                directPrediction != null && isPredictionStrongEnoughForShot(directPrediction) -> directPrediction
                inferredPrediction != null -> inferredPrediction
                else -> directPrediction
            }
            if (detectedPrediction != null) {
                rememberedPredictionDetection = detectedPrediction
                rememberedPredictionFrames = GEOMETRY_AIM_PREDICTION_MEMORY_FRAMES
            } else if (rememberedPredictionFrames > 0) {
                rememberedPredictionFrames -= 1
            } else {
                rememberedPredictionDetection = null
            }
            val predictionDetection = detectedPrediction
            val controlPredictionDetection = predictionDetection ?: rememberedPredictionDetection?.takeIf { rememberedPredictionFrames > 0 }
            val predictionMemoryUsed = predictionDetection == null && controlPredictionDetection != null
            val pocketCheck = predictionDetection?.let { predictionRayEntersPocket(it, targetBall, safeTargetPocket, ballRadius) }
            val controlPocketCheck = controlPredictionDetection?.let { predictionRayEntersPocket(it, targetBall, safeTargetPocket, ballRadius) }
            val cueAngleError = cueDetection?.let { normalizeSignedAngle(targetAngle - it.angleRadians) }
            val cueAngleErrorDeg = cueAngleError?.let { Math.toDegrees(abs(it)) }
            val predictionAngleError = predictionDetection?.let { normalizeSignedLineAngle(targetExtensionAngle - it.angleRadians) }
            val predictionAngleErrorDeg = predictionAngleError?.let { Math.toDegrees(abs(it)) }
            val controlPredictionAngleError = controlPredictionDetection?.let { normalizeSignedLineAngle(targetExtensionAngle - it.angleRadians) }
            val controlPredictionAngleErrorDeg = controlPredictionAngleError?.let { Math.toDegrees(abs(it)) }
            val directionKnob = bitmap?.let { detectYellowDirectionKnob(it, screenW, screenH) }
            val predictionWithinAngleTolerance = predictionAngleErrorDeg != null &&
                predictionAngleErrorDeg <= GEOMETRY_AIM_EXTENSION_ANGLE_TOLERANCE_DEG
            val predictionStrongEnoughForShot = predictionDetection?.let { isPredictionStrongEnoughForShot(it) } == true
            val predictionLineAligned = predictionDetection != null &&
                predictionStrongEnoughForShot &&
                pocketCheck?.aligned == true &&
                predictionWithinAngleTolerance
            val shortPredictionCueReady = predictionDetection?.source != "target_prediction_short" ||
                (cueAngleErrorDeg != null && cueAngleErrorDeg <= GEOMETRY_AIM_SHORT_CUE_TOLERANCE_DEG)
            val cueGhostCheck = cueDetection?.let { cueRayHitsGhost(it, cueBall, ghostBall, ballRadius) }
            val cueGhostDistance = cueGhostCheck?.takeIf { it.forward }?.distanceToRay
            val cueGhostImproved = cueGhostDistance != null &&
                (bestCueGhostDistance == null || cueGhostDistance < bestCueGhostDistance!! - GEOMETRY_AIM_STUCK_MIN_IMPROVEMENT_PX)
            val cueScanDelta = cueDetection?.let { detection ->
                val previous = previousCueAngleForScan
                val delta = previous?.let { abs(normalizeSignedAngle(detection.angleRadians - it)) }
                previousCueAngleForScan = detection.angleRadians
                delta
            }
            if (cueScanDelta != null &&
                cueScanDelta >= Math.toRadians(GEOMETRY_AIM_MIN_SCAN_DELTA_DEG) &&
                cueScanDelta <= Math.toRadians(GEOMETRY_AIM_MAX_REASONABLE_SCAN_DELTA_DEG)
            ) {
                accumulatedScanRadians += cueScanDelta
            }
            val accumulatedScanDeg = Math.toDegrees(accumulatedScanRadians)
            val maxRotationReached = accumulatedScanDeg >= GEOMETRY_AIM_MAX_SCAN_DEG
            val cueAlignedForShot = cueGhostCheck?.aligned == true
            val cueStrictlyOnGhostForShot = cueGhostCheck?.let { check ->
                check.forward && check.distanceToRay <= (ballRadius * 0.25).coerceAtLeast(4.0)
            } == true &&
                cueAngleErrorDeg != null &&
                cueAngleErrorDeg <= 1.0
            val cueCloseEnoughForShot = cueGhostCheck?.let { check ->
                check.forward && check.distanceToRay <= (ballRadius * GEOMETRY_AIM_GHOST_CUE_CLOSE_DISTANCE_RADIUS_MULTIPLIER).coerceAtLeast(check.tolerance)
            } == true
            val strongPredictionContradictsGeometry = predictionDetection != null &&
                predictionStrongEnoughForShot &&
                (predictionAngleErrorDeg == null ||
                    predictionAngleErrorDeg > GEOMETRY_AIM_EXTENSION_VISIBLE_TOLERANCE_DEG ||
                    pocketCheck?.aligned != true)
            val strictGeometryAlignedForShot = cueStrictlyOnGhostForShot &&
                !requireTargetPotPath &&
                !strongPredictionContradictsGeometry
            val ghostOnlyPredictionLooksSafe = if (predictionDetection == null) {
                !requireTargetPotPath && cutAngleDeg <= GEOMETRY_AIM_LINE_CLICK_MAX_CUT_WITHOUT_PREDICTION_DEG
            } else {
                predictionAngleErrorDeg != null &&
                    predictionStrongEnoughForShot &&
                    predictionAngleErrorDeg <= GEOMETRY_AIM_EXTENSION_VISIBLE_TOLERANCE_DEG &&
                    pocketCheck?.aligned == true
            }
            val ghostOnlyAlignedForShot = !requireTargetPotPath &&
                cueAlignedForShot &&
                cueAngleErrorDeg != null &&
                cueAngleErrorDeg <= GEOMETRY_AIM_GHOST_ONLY_ANGLE_TOLERANCE_DEG &&
                shortPredictionCueReady &&
                ghostOnlyPredictionLooksSafe
            val controlPredictionErrorAcceptable = controlPredictionAngleErrorDeg != null &&
                controlPredictionAngleErrorDeg <= GEOMETRY_AIM_MAX_PREDICTION_CONTROL_ERROR_DEG
            val shouldControlTargetPrediction = controlPredictionAngleError != null &&
                controlPredictionErrorAcceptable &&
                controlPocketCheck?.aligned != true
            val controlMode = when {
                shouldControlTargetPrediction -> "target_prediction"
                cueAngleError != null -> "ghost_ball"
                else -> "none"
            }
            val controlError = when (controlMode) {
                "target_prediction" -> controlPredictionAngleError
                "ghost_ball" -> cueAngleError
                else -> null
            }
            val iterationLogBase = mapOf(
                "iteration" to iteration + 1,
                "cueAngleErrorDeg" to cueAngleErrorDeg?.let { roundMetric(it) },
                "cueSignedErrorDeg" to cueAngleError?.let { roundMetric(Math.toDegrees(it)) },
                "predictionAngleErrorDeg" to predictionAngleErrorDeg?.let { roundMetric(it) },
                "predictionSignedErrorDeg" to predictionAngleError?.let { roundMetric(Math.toDegrees(it)) },
                "controlPredictionAngleErrorDeg" to controlPredictionAngleErrorDeg?.let { roundMetric(it) },
                "controlPredictionSignedErrorDeg" to controlPredictionAngleError?.let { roundMetric(Math.toDegrees(it)) },
                "predictionSource" to predictionDetection?.source,
                "directPredictionSource" to directPrediction?.source,
                "directTargetPredictionDetection" to directPrediction?.toMap(),
                "separation90TargetPredictionDetection" to inferredPrediction?.toMap(),
                "controlPredictionSource" to controlPredictionDetection?.source,
                "predictionMemoryUsed" to predictionMemoryUsed,
                "predictionStrongEnoughForShot" to predictionStrongEnoughForShot,
                "predictionLineAligned" to predictionLineAligned,
                "shortPredictionCueReady" to shortPredictionCueReady,
                "cueAlignedForShot" to cueAlignedForShot,
                "cueStrictlyOnGhostForShot" to cueStrictlyOnGhostForShot,
                "cueCloseEnoughForShot" to cueCloseEnoughForShot,
                "strictGeometryAlignedForShot" to strictGeometryAlignedForShot,
                "strongPredictionContradictsGeometry" to strongPredictionContradictsGeometry,
                "ghostOnlyAlignedForShot" to ghostOnlyAlignedForShot,
                "ghostOnlyPredictionLooksSafe" to ghostOnlyPredictionLooksSafe,
                "cueGhostCheck" to cueGhostCheck?.toMap(),
                "cueScanDeltaDeg" to cueScanDelta?.let { roundMetric(Math.toDegrees(it)) },
                "accumulatedScanDeg" to roundMetric(accumulatedScanDeg),
                "maxScanDeg" to GEOMETRY_AIM_MAX_SCAN_DEG,
                "maxRotationReached" to maxRotationReached,
                "shotPolicy" to "green_prediction_then_white_to_purple_ghost",
                "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                "controlMode" to controlMode,
                "controlPredictionErrorAcceptable" to controlPredictionErrorAcceptable,
                "pocketRayCheck" to pocketCheck?.toMap(),
                "controlPocketRayCheck" to controlPocketCheck?.toMap(),
                "cueDetection" to cueDetection?.toMap(),
                "targetPredictionDetection" to predictionDetection?.toMap(),
                "directionKnob" to directionKnob?.let { mapOf("x" to it.x, "y" to it.y) },
                "bestCueGhostDistance" to bestCueGhostDistance?.let { roundMetric(it) },
                "cueGhostImproved" to cueGhostImproved,
                "noImproveFrames" to noImproveFrames,
                "pixelsPerRadian" to pixelsPerRadian?.let { roundMetric(it) },
                "dragDirectionMultiplier" to roundMetric(dragDirectionMultiplier),
            )

            if (controlMode != previousControlMode) {
                previousControlError = null
                previousDragPixels = null
                pixelsPerRadian = null
                dragDirectionMultiplier = 1.0
                scanDirectionSign = null
                previousControlMode = controlMode
            }
            var staleDirectionFlipped = false

            previousControlError?.let { previous ->
                val dragPixels = previousDragPixels
                if (controlError != null && dragPixels != null) {
                    val previousAbs = abs(previous)
                    val currentAbs = abs(controlError)
                    when {
                        currentAbs > previousAbs + calibrationDelta -> {
                            pixelsPerRadian = null
                            scanDirectionSign = scanDirectionSign?.let { -it }
                            dragDirectionMultiplier *= -1.0
                            staleDirectionFlipped = true
                        }
                        previousAbs > currentAbs + calibrationDelta -> {
                            val observed = (abs(dragPixels) / (previousAbs - currentAbs))
                                .coerceIn(80.0, 2400.0)
                            pixelsPerRadian = pixelsPerRadian?.let { it * 0.65 + observed * 0.35 } ?: observed
                        }
                    }
                }
            }

            lastCueDetection = cueDetection
            lastPredictionDetection = predictionDetection
            lastControlPredictionDetection = controlPredictionDetection
            lastDirectionKnob = directionKnob
            lastCueGhostCheck = cueGhostCheck
            lastCueAngleErrorDeg = cueAngleErrorDeg
            lastPredictionAngleErrorDeg = predictionAngleErrorDeg
            lastControlPredictionAngleErrorDeg = controlPredictionAngleErrorDeg
            lastPocketCheck = pocketCheck
            val shouldSaveDebugOverlay = saveDebugOverlays && (
                iteration == 0 ||
                    iteration == GEOMETRY_AIM_MAX_ITERATIONS - 1 ||
                    cueAlignedForShot ||
                    predictionLineAligned ||
                    cueGhostImproved ||
                    (iteration + 1) % 4 == 0
                )
            if (shouldSaveDebugOverlay && bitmap != null) {
                lastOverlay = saveGeometryDebugOverlay(
                    bitmap = bitmap,
                    file = File(sessionDir, "step_${step}_geometry_${iteration + 1}.jpg"),
                    cueBall = cueBall,
                    targetBall = targetBall,
                    targetPocket = safeTargetPocket,
                    ghostBall = ghostBall,
                    ballRadius = ballRadius,
                    detection = cueDetection,
                    targetAngle = targetAngle,
                    targetExtensionAngle = targetExtensionAngle,
                    extensionDetection = predictionDetection,
                    cueGhostCheck = cueGhostCheck,
                    angleErrorDeg = cueAngleErrorDeg,
                    extensionAngleErrorDeg = predictionAngleErrorDeg,
                    extensionVisible = predictionDetection != null,
                    screenW = screenW,
                    screenH = screenH,
                )
            }
            if (cueGhostDistance != null) {
                if (cueGhostImproved) {
                    bestCueGhostDistance = cueGhostDistance
                    bestCueGhostCheck = cueGhostCheck
                    bestCueAngleErrorDeg = cueAngleErrorDeg
                    bestCueDetection = cueDetection
                    bestOverlay = lastOverlay
                    bestIteration = iteration + 1
                    noImproveFrames = 0
                } else {
                    noImproveFrames += 1
                }
            } else {
                noImproveFrames = 0
            }

            val shotAlignmentMode = when {
                predictionLineAligned && cueAlignedForShot -> "green_prediction_and_white_on_purple"
                strictGeometryAlignedForShot -> "white_on_purple_strict_geometry"
                predictionLineAligned && cueCloseEnoughForShot -> "green_prediction_and_white_close_to_purple"
                ghostOnlyAlignedForShot -> "white_on_purple_ghost_only"
                else -> null
            }
            if (shotAlignmentMode != null) {
                alignedFrames += 1
                aimIterations += iterationLogBase + mapOf(
                    "decision" to "aligned_confirm",
                    "shotAlignmentMode" to shotAlignmentMode,
                    "alignedFrames" to alignedFrames,
                    "shortPredictionCueReady" to shortPredictionCueReady,
                )
                bitmap?.let { if (!it.isRecycled) it.recycle() }
                val requiredAlignedFrames = GEOMETRY_AIM_ALIGNED_FRAME_COUNT
                if (alignedFrames >= requiredAlignedFrames) {
                    val shot = executePowerShot(service, decision, screenW, screenH, shotPower)
                    val alignmentDetail = "greenPredictionAligned=$predictionLineAligned cueCloseEnough=$cueCloseEnoughForShot ghostOnlyAligned=$ghostOnlyAlignedForShot ghostOnlyPredictionSafe=$ghostOnlyPredictionLooksSafe cueGhost=${cueGhostCheck?.toMap()} cueErrorDebug=${cueAngleErrorDeg?.let { roundMetric(it) }}deg ghostBall=$ghostBall predictionError=${predictionAngleErrorDeg?.let { roundMetric(it) }}deg pocket=${pocketCheck?.toMap()}"
                    return ActionResult(
                        performed = shot.performed,
                        status = if (shot.performed) "geometry_aim_shot_success" else "geometry_aim_shot_failed",
                        detail = "geometryAim shot after $alignedFrames/$requiredAlignedFrames aligned frames mode=$shotAlignmentMode; $alignmentDetail screenshots=$screenshots drags=$drags power=$shotPower | ${shot.detail}",
                        coordinates = mapOf(
                            "geometry" to referenceMap,
                            "shotAlignmentMode" to shotAlignmentMode,
                            "requiredAlignedFrames" to requiredAlignedFrames,
                            "cueAngleErrorDeg" to cueAngleErrorDeg?.let { roundMetric(it) },
                            "cueGhostCheck" to cueGhostCheck?.toMap(),
                            "cueStrictlyOnGhostForShot" to cueStrictlyOnGhostForShot,
                            "cueCloseEnoughForShot" to cueCloseEnoughForShot,
                            "strictGeometryAlignedForShot" to strictGeometryAlignedForShot,
                            "strongPredictionContradictsGeometry" to strongPredictionContradictsGeometry,
                            "ghostOnlyAlignedForShot" to ghostOnlyAlignedForShot,
                            "ghostOnlyPredictionLooksSafe" to ghostOnlyPredictionLooksSafe,
                            "cueDetection" to cueDetection?.toMap(),
                            "predictionAngleErrorDeg" to predictionAngleErrorDeg?.let { roundMetric(it) },
                            "targetPredictionDetection" to predictionDetection?.toMap(),
                            "pocketRayCheck" to pocketCheck?.toMap(),
                            "alignedFrames" to alignedFrames,
                            "screenshots" to screenshots,
                            "drags" to drags,
                            "directionKnob" to directionKnob?.let { mapOf("x" to it.x, "y" to it.y) },
                            "pixelsPerRadian" to pixelsPerRadian?.let { roundMetric(it) },
                            "controlMode" to controlMode,
                            "debugOverlay" to lastOverlay,
                            "iterations" to aimIterations,
                            "shot" to shot.coordinates,
                        )
                    )
                }
                Thread.sleep(GEOMETRY_AIM_SETTLE_MS)
                continue
            } else {
                alignedFrames = 0
            }

            if (bestCueDetection != null && maxRotationReached) {
                aimIterations += iterationLogBase + mapOf(
                    "decision" to "nearest_fallback_shot",
                    "fallbackReason" to "max_rotation_360_nearest",
                    "shotAlignmentMode" to "ghost_ball_nearest_fallback",
                    "accumulatedScanDeg" to roundMetric(accumulatedScanDeg),
                    "maxScanDeg" to GEOMETRY_AIM_MAX_SCAN_DEG,
                    "lastCueGhostCheck" to lastCueGhostCheck?.toMap(),
                    "bestCueGhostCheck" to bestCueGhostCheck?.toMap(),
                    "lastCueAngleErrorDeg" to lastCueAngleErrorDeg?.let { roundMetric(it) },
                    "bestCueAngleErrorDeg" to bestCueAngleErrorDeg?.let { roundMetric(it) },
                    "bestIteration" to bestIteration,
                    "debugOverlay" to lastOverlay,
                    "bestDebugOverlay" to bestOverlay,
                )
                bitmap?.let { if (!it.isRecycled) it.recycle() }
                return fallbackNearestShot("max_rotation_360_nearest")
            }

            if (cueDetection == null) {
                aimIterations += iterationLogBase + mapOf("decision" to "cue_line_not_found")
                bitmap?.let { if (!it.isRecycled) it.recycle() }
                if (bestCueDetection != null) {
                    return fallbackNearestShot("cue_line_lost_after_best_seen")
                }
                return ActionResult(
                    performed = false,
                    status = "geometry_aim_cue_line_not_found",
                    detail = "geometryAim could not detect the current white cue line, so it cannot overlap the ghost ball; no shot fired",
                    coordinates = mapOf(
                        "geometry" to referenceMap,
                        "targetPredictionDetection" to predictionDetection?.toMap(),
                        "controlPredictionDetection" to controlPredictionDetection?.toMap(),
                        "screenshots" to screenshots,
                        "debugOverlay" to lastOverlay,
                        "iterations" to aimIterations,
                    )
                )
            }
            if (controlError == null) {
                aimIterations += iterationLogBase + mapOf("decision" to "error_not_available")
                bitmap?.let { if (!it.isRecycled) it.recycle() }
                if (bestCueDetection != null) {
                    return fallbackNearestShot("control_error_unavailable_after_best_seen")
                }
                return ActionResult(
                    performed = false,
                    status = "geometry_aim_error_not_available",
                    detail = "geometryAim detected line but could not compute signed angle error; no shot fired",
                    coordinates = mapOf(
                        "geometry" to referenceMap,
                        "cueDetection" to cueDetection?.toMap(),
                        "targetPredictionDetection" to predictionDetection?.toMap(),
                        "controlPredictionDetection" to controlPredictionDetection?.toMap(),
                        "debugOverlay" to lastOverlay,
                        "iterations" to aimIterations,
                    )
                )
            }
            if (directionKnob == null) {
                aimIterations += iterationLogBase + mapOf("decision" to "direction_control_not_found")
                bitmap?.let { if (!it.isRecycled) it.recycle() }
                if (bestCueDetection != null) {
                    return fallbackNearestShot("direction_control_not_found_after_best_seen")
                }
                return ActionResult(
                    performed = false,
                    status = "geometry_aim_direction_control_not_found",
                    detail = "geometryAim could not locate the yellow knob on the left direction control; no drag or shot fired",
                    coordinates = mapOf(
                        "geometry" to referenceMap,
                        "cueDetection" to cueDetection?.toMap(),
                        "targetPredictionDetection" to predictionDetection?.toMap(),
                        "pocketRayCheck" to pocketCheck?.toMap(),
                        "controlPredictionDetection" to controlPredictionDetection?.toMap(),
                        "controlPocketRayCheck" to controlPocketCheck?.toMap(),
                        "debugOverlay" to lastOverlay,
                        "iterations" to aimIterations,
                    )
                )
            }

            val controlErrorDegAbs = Math.toDegrees(abs(controlError))
            val linearDragMagnitude = controlErrorDegAbs * if (controlMode == "target_prediction") 12.0 else 6.5
            val scanDragMagnitude = when {
                controlMode == "target_prediction" && controlErrorDegAbs <= 2.0 -> linearDragMagnitude.coerceIn(14.0, 32.0)
                controlMode == "target_prediction" && controlErrorDegAbs <= 6.0 -> linearDragMagnitude.coerceIn(32.0, 72.0)
                controlMode == "target_prediction" -> linearDragMagnitude.coerceIn(72.0, 110.0)
                cueGhostDistance != null && cueGhostDistance <= ballRadius * 0.70 -> linearDragMagnitude.coerceIn(5.0, 12.0)
                cueGhostDistance != null && cueGhostDistance <= ballRadius * 1.40 -> linearDragMagnitude.coerceIn(12.0, 26.0)
                cueGhostDistance != null && cueGhostDistance <= ballRadius * 3.00 && controlErrorDegAbs <= 15.0 -> linearDragMagnitude.coerceIn(10.0, 22.0)
                cueGhostDistance != null && cueGhostDistance <= ballRadius * 3.00 -> linearDragMagnitude.coerceIn(22.0, 42.0)
                controlErrorDegAbs <= 3.0 -> linearDragMagnitude.coerceIn(5.0, 10.0)
                controlErrorDegAbs <= 7.0 -> linearDragMagnitude.coerceIn(8.0, 18.0)
                controlErrorDegAbs <= 15.0 -> linearDragMagnitude.coerceIn(14.0, 30.0)
                else -> linearDragMagnitude.coerceIn(42.0, 110.0)
            }
            val dragMagnitude = scanDragMagnitude
                .coerceIn(DIRECTION_CONTROL_GHOST_MIN_DRAG_PX, DIRECTION_CONTROL_MAX_DRAG_PX)
            if (scanDirectionSign == null) {
                scanDirectionSign = if (controlError >= 0.0) 1.0 else -1.0
            }
            val baseDragSign = scanDirectionSign ?: if (controlError >= 0.0) 1.0 else -1.0
            val controlDirectionMultiplier = if (controlMode == "target_prediction") -1.0 else 1.0
            val signedDragPixels = dragMagnitude * baseDragSign * controlDirectionMultiplier
            val burstCount = when {
                controlMode == "target_prediction" -> 1
                cueGhostDistance != null && cueGhostDistance <= ballRadius * 0.70 -> 1
                controlErrorDegAbs <= 3.0 -> 2
                controlErrorDegAbs <= 10.0 -> 3
                else -> 4
            }
            val dragIterationLog = iterationLogBase + mapOf(
                "decision" to "drag",
                "controlErrorDeg" to roundMetric(controlErrorDegAbs),
                "controlSignedErrorDeg" to roundMetric(Math.toDegrees(controlError)),
                "cueGhostDistance" to cueGhostDistance?.let { roundMetric(it) },
                "linearDragMagnitude" to roundMetric(linearDragMagnitude),
                "scanDragMagnitude" to roundMetric(scanDragMagnitude),
                "baseDragSign" to roundMetric(baseDragSign),
                "controlDirectionMultiplier" to roundMetric(controlDirectionMultiplier),
                "dragDirectionMultiplier" to roundMetric(dragDirectionMultiplier),
                "scanDirectionSign" to scanDirectionSign?.let { roundMetric(it) },
                "staleDirectionFlipped" to staleDirectionFlipped,
                "dragDy" to roundMetric(signedDragPixels),
                "burstCount" to burstCount,
                "alignedFrames" to alignedFrames,
            )
            previousControlError = controlError
            previousDragPixels = signedDragPixels
            val drag = performGeometryAngleDrag(service, directionKnob, signedDragPixels, screenW, screenH, burstCount)
            aimIterations += dragIterationLog + mapOf(
                "dragStatus" to drag.status,
                "dragResult" to drag.coordinates,
            )
            bitmap?.let { if (!it.isRecycled) it.recycle() }
            if (!drag.performed) {
                if (bestCueDetection != null) {
                    return fallbackNearestShot("drag_failed_after_best_seen")
                }
                return ActionResult(
                    performed = false,
                    status = "geometry_aim_drag_failed",
                    detail = "geometryAim drag failed at iteration=${iteration + 1}, controlErrorDeg=${roundMetric(Math.toDegrees(abs(controlError)))} | ${drag.detail}",
                    coordinates = mapOf(
                        "geometry" to referenceMap,
                        "cueAngleErrorDeg" to cueAngleErrorDeg?.let { roundMetric(it) },
                        "predictionAngleErrorDeg" to predictionAngleErrorDeg?.let { roundMetric(it) },
                        "cueDetection" to cueDetection?.toMap(),
                        "targetPredictionDetection" to predictionDetection?.toMap(),
                        "pocketRayCheck" to pocketCheck?.toMap(),
                        "controlPredictionDetection" to controlPredictionDetection?.toMap(),
                        "controlPocketRayCheck" to controlPocketCheck?.toMap(),
                        "drag" to drag.coordinates,
                        "debugOverlay" to lastOverlay,
                        "iterations" to aimIterations,
                    )
                )
            }
            drags += 1
            Thread.sleep(GEOMETRY_AIM_SETTLE_MS)
        }

        if (bestCueDetection != null) {
            aimIterations += mapOf(
                "iteration" to GEOMETRY_AIM_MAX_ITERATIONS,
                "decision" to "nearest_fallback_shot",
                "fallbackReason" to "max_iterations_nearest",
                "shotAlignmentMode" to "ghost_ball_nearest_fallback",
                "lastCueGhostCheck" to lastCueGhostCheck?.toMap(),
                "bestCueGhostCheck" to bestCueGhostCheck?.toMap(),
                "lastCueAngleErrorDeg" to lastCueAngleErrorDeg?.let { roundMetric(it) },
                "bestCueAngleErrorDeg" to bestCueAngleErrorDeg?.let { roundMetric(it) },
                "noImproveFrames" to noImproveFrames,
                "accumulatedScanDeg" to roundMetric(Math.toDegrees(accumulatedScanRadians)),
                "maxScanDeg" to GEOMETRY_AIM_MAX_SCAN_DEG,
                "scanDirectionSign" to scanDirectionSign?.let { roundMetric(it) },
                "bestIteration" to bestIteration,
                "debugOverlay" to lastOverlay,
                "bestDebugOverlay" to bestOverlay,
            )
            return fallbackNearestShot("max_iterations_nearest")
        }

        return ActionResult(
            performed = false,
            status = "geometry_aim_not_aligned",
            detail = "geometryAim reached max iterations without cue line overlapping ghost ball; no shot fired, lastCueGhost=${lastCueGhostCheck?.toMap()}, lastCueAngleErrorDeg=${lastCueAngleErrorDeg?.let { roundMetric(it) }}, lastPredictionAngleErrorDeg=${lastPredictionAngleErrorDeg?.let { roundMetric(it) }}, lastPocket=${lastPocketCheck?.toMap()}, alignedFrames=$alignedFrames",
            coordinates = mapOf(
                "geometry" to referenceMap,
                "lastCueGhostCheck" to lastCueGhostCheck?.toMap(),
                "lastCueAngleErrorDeg" to lastCueAngleErrorDeg?.let { roundMetric(it) },
                "lastPredictionAngleErrorDeg" to lastPredictionAngleErrorDeg?.let { roundMetric(it) },
                "lastCueDetection" to lastCueDetection?.toMap(),
                "lastTargetPredictionDetection" to lastPredictionDetection?.toMap(),
                "lastControlPredictionDetection" to lastControlPredictionDetection?.toMap(),
                "lastControlPredictionAngleErrorDeg" to lastControlPredictionAngleErrorDeg?.let { roundMetric(it) },
                "lastPocketRayCheck" to lastPocketCheck?.toMap(),
                "lastDirectionKnob" to lastDirectionKnob?.let { mapOf("x" to it.x, "y" to it.y) },
                "alignedFrames" to alignedFrames,
                "screenshots" to screenshots,
                "drags" to drags,
                "maxIterations" to GEOMETRY_AIM_MAX_ITERATIONS,
                "accumulatedScanDeg" to roundMetric(Math.toDegrees(accumulatedScanRadians)),
                "maxScanDeg" to GEOMETRY_AIM_MAX_SCAN_DEG,
                "iterations" to aimIterations,
                "pixelsPerRadian" to pixelsPerRadian?.let { roundMetric(it) },
                "dragDirectionMultiplier" to dragDirectionMultiplier,
                "controlMode" to previousControlMode,
                "debugOverlay" to lastOverlay,
            )
        )
    }

    private fun detectCueGuideLineAngle(
        bitmap: Bitmap,
        cueBallScreen: ScreenPoint,
        expectedAngle: Double,
        screenW: Int,
        screenH: Int,
        ballRadiusScreen: Double,
    ): GuideLineDetection? {
        val cueBall = scalePointToBitmap(cueBallScreen, bitmap, screenW, screenH)
        val scale = ((bitmap.width.toDouble() / screenW) + (bitmap.height.toDouble() / screenH)) / 2.0
        val ballRadiusBitmap = (ballRadiusScreen * scale).coerceAtLeast(6.0)
        val minDistance = (ballRadiusBitmap * 2.2).coerceAtLeast(12.0)
        val maxDistance = max(bitmap.width, bitmap.height) * 0.62
        val searchArc = Math.toRadians(GEOMETRY_AIM_SEARCH_ARC_DEG)
        val step = Math.toRadians(GEOMETRY_AIM_ANGLE_SCAN_STEP_DEG)
        val centeredAngles = mutableListOf<Double>()
        var offset = -searchArc
        while (offset <= searchArc + 0.0001) {
            centeredAngles.add(normalizeSignedAngle(expectedAngle + offset))
            offset += step
        }
        val bestCentered = bestGuideAngle(bitmap, cueBall, centeredAngles, minDistance, maxDistance)
        val best = if (bestCentered != null && bestCentered.hitRatio >= GEOMETRY_AIM_MIN_GUIDE_HIT_RATIO) {
            bestCentered
        } else {
            val allAngles = mutableListOf<Double>()
            var angle = -Math.PI
            while (angle <= Math.PI + 0.0001) {
                allAngles.add(angle)
                angle += step
            }
            bestGuideAngle(bitmap, cueBall, allAngles, minDistance, maxDistance)
        }
        return best?.takeIf { it.hitRatio >= GEOMETRY_AIM_MIN_GUIDE_HIT_RATIO && it.hits >= 3 }
    }

    private fun detectShortCueGhostGuideLine(
        bitmap: Bitmap,
        cueBallScreen: ScreenPoint,
        ghostBallScreen: ScreenPoint,
        targetAngle: Double,
        screenW: Int,
        screenH: Int,
    ): GuideLineDetection? {
        val cueBall = scalePointToBitmap(cueBallScreen, bitmap, screenW, screenH)
        val ghostBall = scalePointToBitmap(ghostBallScreen, bitmap, screenW, screenH)
        val dx = ghostBall.x - cueBall.x
        val dy = ghostBall.y - cueBall.y
        val distance = sqrt((dx * dx + dy * dy).toDouble())
        if (distance <= 0.0) return null
        val samples = 40
        val startRatio = 0.06
        val endRatio = 0.50
        val radius = (LOCAL_AIM_LINE_TUBE_RADIUS + 1).coerceAtLeast(5)
        var hits = 0
        var checked = 0
        var currentRun = 0
        var longestRun = 0
        for (index in 0 until samples) {
            val ratio = startRatio + (endRatio - startRatio) * index / (samples - 1).coerceAtLeast(1).toDouble()
            val x = (cueBall.x + dx * ratio).roundToInt()
            val y = (cueBall.y + dy * ratio).roundToInt()
            if (x !in 0 until bitmap.width || y !in 0 until bitmap.height) continue
            checked += 1
            if (hasShortCueAimPixelNear(bitmap, x, y, radius)) {
                hits += 1
                currentRun += 1
                longestRun = max(longestRun, currentRun)
            } else {
                currentRun = 0
            }
        }
        val hitRatio = if (checked > 0) hits.toDouble() / checked else 0.0
        if (hitRatio < 0.45 || longestRun < 8) return null
        return GuideLineDetection(
            angleRadians = targetAngle,
            hitRatio = hitRatio,
            hits = hits,
            samples = checked,
            handle = ghostBall,
            longestRun = longestRun,
            source = "cue_to_ghost_short_guide",
        )
    }

    private fun detectObservedCueGuideLine(
        bitmap: Bitmap,
        cueBallScreen: ScreenPoint,
        targetBallScreen: ScreenPoint,
        screenW: Int,
        screenH: Int,
        ballRadiusScreen: Double,
    ): GuideLineDetection? {
        val cueBall = scalePointToBitmap(cueBallScreen, bitmap, screenW, screenH)
        val targetBall = scalePointToBitmap(targetBallScreen, bitmap, screenW, screenH)
        val scale = ((bitmap.width.toDouble() / screenW) + (bitmap.height.toDouble() / screenH)) / 2.0
        val ballRadiusBitmap = (ballRadiusScreen * scale).coerceAtLeast(6.0)
        val minDistance = (ballRadiusBitmap * 2.2).coerceAtLeast(12.0)
        val maxDistance = max(bitmap.width, bitmap.height) * 0.62
        val targetAngle = atan2(
            (targetBall.y - cueBall.y).toDouble(),
            (targetBall.x - cueBall.x).toDouble(),
        )
        val searchArc = Math.toRadians(GEOMETRY_AIM_OBSERVED_CUE_SEARCH_ARC_DEG)
        val step = Math.toRadians(GEOMETRY_AIM_OBSERVED_CUE_SCAN_STEP_DEG)
        val angles = mutableListOf<Double>()
        var offset = -searchArc
        while (offset <= searchArc + 0.0001) {
            angles += normalizeSignedAngle(targetAngle + offset)
            offset += step
        }
        return bestGuideAngle(bitmap, cueBall, angles, minDistance, maxDistance)
            ?.takeIf {
                it.hitRatio >= GEOMETRY_AIM_MIN_OBSERVED_CUE_HIT_RATIO &&
                    it.hits >= GEOMETRY_AIM_MIN_OBSERVED_CUE_HITS &&
                    it.longestRun >= GEOMETRY_AIM_MIN_OBSERVED_CUE_RUN
            }
            ?.copy(source = "observed_cue_guide")
    }

    private fun detectObservedImpactGeometry(
        bitmap: Bitmap,
        cueBallScreen: ScreenPoint,
        targetBallScreen: ScreenPoint,
        plannedGhostBallScreen: ScreenPoint,
        ballRadiusScreen: Double,
        screenW: Int,
        screenH: Int,
        observedCueGuide: GuideLineDetection? = null,
    ): ObservedImpactGeometry? {
        val cueGuide = observedCueGuide ?: detectObservedCueGuideLine(
            bitmap = bitmap,
            cueBallScreen = cueBallScreen,
            targetBallScreen = targetBallScreen,
            screenW = screenW,
            screenH = screenH,
            ballRadiusScreen = ballRadiusScreen,
        ) ?: return null
        val cueBall = scalePointToBitmap(cueBallScreen, bitmap, screenW, screenH)
        val targetBall = scalePointToBitmap(targetBallScreen, bitmap, screenW, screenH)
        val scale = ((bitmap.width.toDouble() / screenW) + (bitmap.height.toDouble() / screenH)) / 2.0
        val ballRadiusBitmap = (ballRadiusScreen * scale).coerceAtLeast(6.0)
        val impact = ObservedImpactGeometryMath.deriveImpactGeometry(
            cueBall = ObservedImpactGeometryMath.Point(cueBall.x.toDouble(), cueBall.y.toDouble()),
            targetBall = ObservedImpactGeometryMath.Point(targetBall.x.toDouble(), targetBall.y.toDouble()),
            observedCueGuideAngleRadians = cueGuide.angleRadians,
            ballRadius = ballRadiusBitmap,
        ) ?: return null
        val observedGhostBall = scalePointFromBitmap(
            point = ScreenPoint(
                x = impact.observedGhostBall.x.roundToInt(),
                y = impact.observedGhostBall.y.roundToInt(),
            ),
            bitmap = bitmap,
            screenW = screenW,
            screenH = screenH,
        )
        val targetDirectionRadians = atan2(
            (targetBallScreen.y - observedGhostBall.y).toDouble(),
            (targetBallScreen.x - observedGhostBall.x).toDouble(),
        )
        val screenPerBitmap = ((screenW.toDouble() / bitmap.width) + (screenH.toDouble() / bitmap.height)) / 2.0
        return ObservedImpactGeometry(
            cueGuide = cueGuide,
            observedGhostBall = observedGhostBall,
            targetDirectionRadians = normalizeSignedAngle(targetDirectionRadians),
            plannedGhostDeltaPx = distance(plannedGhostBallScreen, observedGhostBall),
            cueLineDistanceToTargetPx = impact.cueLineDistanceToTargetPx * screenPerBitmap,
        )
    }

    private fun bestGuideAngle(
        bitmap: Bitmap,
        cueBall: ScreenPoint,
        angles: List<Double>,
        minDistance: Double,
        maxDistance: Double,
    ): GuideLineDetection? {
        var best: GuideLineDetection? = null
        for (angle in angles) {
            val detection = scoreGuideRay(bitmap, cueBall, angle, minDistance, maxDistance)
            val current = best
            if (current == null || detection.hitRatio > current.hitRatio ||
                (detection.hitRatio == current.hitRatio && detection.hits > current.hits)
            ) {
                best = detection
            }
        }
        return best
    }

    private fun scoreGuideRay(
        bitmap: Bitmap,
        cueBall: ScreenPoint,
        angle: Double,
        minDistance: Double,
        maxDistance: Double,
    ): GuideLineDetection {
        var hits = 0
        var checked = 0
        var currentRun = 0
        var longestRun = 0
        val samples = GEOMETRY_AIM_LINE_SAMPLE_COUNT
        for (index in 0 until samples) {
            val ratio = index / (samples - 1).coerceAtLeast(1).toDouble()
            val distance = minDistance + (maxDistance - minDistance) * ratio
            val x = (cueBall.x + cos(angle) * distance).roundToInt()
            val y = (cueBall.y + sin(angle) * distance).roundToInt()
            if (x !in 0 until bitmap.width || y !in 0 until bitmap.height) continue
            checked += 1
            if (hasCueGuidePixelNear(bitmap, x, y, LOCAL_AIM_LINE_TUBE_RADIUS)) {
                hits += 1
                currentRun += 1
                longestRun = max(longestRun, currentRun)
            } else {
                currentRun = 0
            }
        }
        val hitRatio = if (checked > 0) hits.toDouble() / checked else 0.0
        val handleDistance = min(maxDistance, minDistance + (maxDistance - minDistance) * 0.72)
        val handle = ScreenPoint(
            x = (cueBall.x + cos(angle) * handleDistance).roundToInt().coerceIn(0, bitmap.width - 1),
            y = (cueBall.y + sin(angle) * handleDistance).roundToInt().coerceIn(0, bitmap.height - 1),
        )
        return GuideLineDetection(angle, hitRatio, hits, checked, handle, longestRun, "cue_guide")
    }

    private fun detectTargetExtensionGuide(
        bitmap: Bitmap,
        targetBallScreen: ScreenPoint,
        pocketScreen: ScreenPoint,
        screenW: Int,
        screenH: Int,
        ballRadiusScreen: Double,
    ): Boolean {
        val targetBall = scalePointToBitmap(targetBallScreen, bitmap, screenW, screenH)
        val pocket = scalePointToBitmap(pocketScreen, bitmap, screenW, screenH)
        val scale = ((bitmap.width.toDouble() / screenW) + (bitmap.height.toDouble() / screenH)) / 2.0
        val radius = (ballRadiusScreen * scale).coerceAtLeast(6.0)
        val dx = pocket.x - targetBall.x
        val dy = pocket.y - targetBall.y
        val distance = sqrt((dx * dx + dy * dy).toDouble())
        if (distance < radius * 3.0) return false
        val unitX = dx / distance
        val unitY = dy / distance
        val start = ScreenPoint(
            x = (targetBall.x + unitX * radius * 1.4).roundToInt(),
            y = (targetBall.y + unitY * radius * 1.4).roundToInt(),
        )
        val end = ScreenPoint(
            x = (targetBall.x + unitX * radius * 7.0).roundToInt(),
            y = (targetBall.y + unitY * radius * 7.0).roundToInt(),
        )
        return lineHasGuidePixels(
            bitmap = bitmap,
            from = start,
            to = end,
            startRatio = 0.0,
            endRatio = 1.0,
            samples = LOCAL_AIM_EXTENSION_SAMPLE_COUNT,
            requiredHitRatio = LOCAL_AIM_EXTENSION_HIT_RATIO,
        )
    }

    private fun detectTargetPredictionRay(
        bitmap: Bitmap,
        targetBallScreen: ScreenPoint,
        expectedAngle: Double,
        screenW: Int,
        screenH: Int,
        ballRadiusScreen: Double,
    ): GuideLineDetection? {
        val targetBall = scalePointToBitmap(targetBallScreen, bitmap, screenW, screenH)
        val scale = ((bitmap.width.toDouble() / screenW) + (bitmap.height.toDouble() / screenH)) / 2.0
        val ballRadiusBitmap = (ballRadiusScreen * scale).coerceAtLeast(6.0)
        val minDistance = (ballRadiusBitmap * 1.35).coerceAtLeast(9.0)
        val maxDistance = (ballRadiusBitmap * 8.0).coerceAtLeast(42.0)
            .coerceAtMost(max(bitmap.width, bitmap.height) * 0.18)
        val searchArc = Math.toRadians(GEOMETRY_AIM_EXTENSION_SEARCH_ARC_DEG)
        val step = Math.toRadians(GEOMETRY_AIM_ANGLE_SCAN_STEP_DEG)
        val angles = mutableListOf<Double>()
        var offset = -searchArc
        while (offset <= searchArc + 0.0001) {
            angles.add(normalizeSignedAngle(expectedAngle + offset))
            offset += step
        }
        val shortPrediction = detectShortTargetPredictionRay(bitmap, targetBall, expectedAngle, ballRadiusBitmap)
        if (shortPrediction != null) return shortPrediction
        val best = bestPredictionAngle(bitmap, targetBall, angles, minDistance, maxDistance)
        return best?.takeIf {
            it.hitRatio >= GEOMETRY_AIM_MIN_EXTENSION_HIT_RATIO &&
                it.longestRun >= GEOMETRY_AIM_MIN_EXTENSION_RUN &&
                it.hits >= GEOMETRY_AIM_MIN_EXTENSION_RUN
        }
    }

    private fun isPredictionStrongEnoughForShot(detection: GuideLineDetection): Boolean {
        return when (detection.source) {
            "observed_impact_geometry" -> true
            "target_prediction_short" -> detection.hitRatio >= GEOMETRY_AIM_MIN_SHOT_SHORT_EXTENSION_HIT_RATIO &&
                detection.hits >= GEOMETRY_AIM_MIN_SHOT_SHORT_EXTENSION_HITS &&
                detection.longestRun >= GEOMETRY_AIM_MIN_SHOT_SHORT_EXTENSION_RUN
            "target_from_cue_separation_90" -> detection.hitRatio >= GEOMETRY_AIM_MIN_SEPARATION_90_HIT_RATIO &&
                detection.hits >= GEOMETRY_AIM_MIN_SEPARATION_90_HITS &&
                detection.longestRun >= GEOMETRY_AIM_MIN_SEPARATION_90_RUN
            else -> true
        }
    }

    private fun detectTargetPredictionFromCueSeparation90(
        bitmap: Bitmap,
        targetBallScreen: ScreenPoint,
        expectedTargetAngle: Double,
        screenW: Int,
        screenH: Int,
        ballRadiusScreen: Double,
    ): GuideLineDetection? {
        val targetBall = scalePointToBitmap(targetBallScreen, bitmap, screenW, screenH)
        val scale = ((bitmap.width.toDouble() / screenW) + (bitmap.height.toDouble() / screenH)) / 2.0
        val ballRadiusBitmap = (ballRadiusScreen * scale).coerceAtLeast(6.0)
        val minDistance = (ballRadiusBitmap * 1.2).coerceAtLeast(8.0)
        val maxDistance = (ballRadiusBitmap * 7.0).coerceAtLeast(36.0)
            .coerceAtMost(max(bitmap.width, bitmap.height) * 0.16)
        val searchArc = Math.toRadians(GEOMETRY_AIM_SEPARATION_90_SEARCH_ARC_DEG)
        val step = Math.toRadians(GEOMETRY_AIM_ANGLE_SCAN_STEP_DEG)
        var bestSeparation: GuideLineDetection? = null
        var bestInferredTargetAngle: Double? = null
        var bestInferredTargetError = Double.MAX_VALUE
        for (baseSeparationAngle in listOf(
            normalizeSignedAngle(expectedTargetAngle + Math.PI / 2.0),
            normalizeSignedAngle(expectedTargetAngle - Math.PI / 2.0),
        )) {
            var offset = -searchArc
            while (offset <= searchArc + 0.0001) {
                val separationAngle = normalizeSignedAngle(baseSeparationAngle + offset)
                val separation = scoreCueSeparationRay(bitmap, targetBall, separationAngle, minDistance, maxDistance)
                val inferredA = normalizeSignedAngle(separation.angleRadians + Math.PI / 2.0)
                val inferredB = normalizeSignedAngle(separation.angleRadians - Math.PI / 2.0)
                val errorA = abs(normalizeSignedLineAngle(expectedTargetAngle - inferredA))
                val errorB = abs(normalizeSignedLineAngle(expectedTargetAngle - inferredB))
                val inferredTargetAngle = if (errorA <= errorB) inferredA else inferredB
                val inferredTargetError = min(errorA, errorB)
                val inferredTargetErrorDeg = Math.toDegrees(inferredTargetError)
                val strongEnough = separation.hitRatio >= GEOMETRY_AIM_MIN_SEPARATION_90_HIT_RATIO &&
                    separation.hits >= GEOMETRY_AIM_MIN_SEPARATION_90_HITS &&
                    separation.longestRun >= GEOMETRY_AIM_MIN_SEPARATION_90_RUN &&
                    inferredTargetErrorDeg <= GEOMETRY_AIM_EXTENSION_VISIBLE_TOLERANCE_DEG
                if (strongEnough) {
                    val current = bestSeparation
                    if (current == null || separation.longestRun > current.longestRun ||
                        (separation.longestRun == current.longestRun && separation.hits > current.hits) ||
                        (separation.longestRun == current.longestRun && separation.hits == current.hits && inferredTargetError < bestInferredTargetError)
                    ) {
                        bestSeparation = separation
                        bestInferredTargetAngle = inferredTargetAngle
                        bestInferredTargetError = inferredTargetError
                    }
                }
                offset += step
            }
        }
        val separation = bestSeparation ?: return null
        val inferredAngle = bestInferredTargetAngle ?: return null
        return GuideLineDetection(
            angleRadians = inferredAngle,
            hitRatio = separation.hitRatio,
            hits = separation.hits,
            samples = separation.samples,
            handle = separation.handle,
            longestRun = separation.longestRun,
            source = "target_from_cue_separation_90",
        )
    }

    private fun scoreCueSeparationRay(
        bitmap: Bitmap,
        targetBall: ScreenPoint,
        angle: Double,
        minDistance: Double,
        maxDistance: Double,
    ): GuideLineDetection {
        var hits = 0
        var checked = 0
        var currentRun = 0
        var longestRun = 0
        val samples = GEOMETRY_AIM_SHORT_EXTENSION_SAMPLE_COUNT
        for (index in 0 until samples) {
            val ratio = index / (samples - 1).coerceAtLeast(1).toDouble()
            val distance = minDistance + (maxDistance - minDistance) * ratio
            val x = (targetBall.x + cos(angle) * distance).roundToInt()
            val y = (targetBall.y + sin(angle) * distance).roundToInt()
            if (x !in 0 until bitmap.width || y !in 0 until bitmap.height) continue
            checked += 1
            if (hasCueGuidePixelNear(bitmap, x, y, GEOMETRY_AIM_SHORT_EXTENSION_PIXEL_RADIUS)) {
                hits += 1
                currentRun += 1
                longestRun = max(longestRun, currentRun)
            } else {
                currentRun = 0
            }
        }
        val hitRatio = if (checked > 0) hits.toDouble() / checked else 0.0
        val handleDistance = min(maxDistance, minDistance + (maxDistance - minDistance) * 0.70)
        val handle = ScreenPoint(
            x = (targetBall.x + cos(angle) * handleDistance).roundToInt().coerceIn(0, bitmap.width - 1),
            y = (targetBall.y + sin(angle) * handleDistance).roundToInt().coerceIn(0, bitmap.height - 1),
        )
        return GuideLineDetection(angle, hitRatio, hits, checked, handle, longestRun, "cue_separation_90")
    }

    private fun detectShortTargetPredictionRay(
        bitmap: Bitmap,
        targetBall: ScreenPoint,
        expectedAngle: Double,
        ballRadiusBitmap: Double,
    ): GuideLineDetection? {
        val minDistance = (ballRadiusBitmap * 0.85).coerceAtLeast(5.0)
        val maxDistance = (ballRadiusBitmap * 3.8).coerceAtLeast(20.0)
            .coerceAtMost(max(bitmap.width, bitmap.height) * 0.09)
        val searchArc = Math.toRadians(GEOMETRY_AIM_SHORT_EXTENSION_SEARCH_ARC_DEG)
        val step = Math.toRadians(GEOMETRY_AIM_ANGLE_SCAN_STEP_DEG)
        var best: GuideLineDetection? = null
        var offset = -searchArc
        while (offset <= searchArc + 0.0001) {
            val angle = normalizeSignedAngle(expectedAngle + offset)
            val detection = scoreShortPredictionRay(bitmap, targetBall, angle, minDistance, maxDistance)
            val current = best
            val detectionAngleError = abs(normalizeSignedAngle(expectedAngle - detection.angleRadians))
            val currentAngleError = current?.let { abs(normalizeSignedAngle(expectedAngle - it.angleRadians)) } ?: Double.MAX_VALUE
            if (current == null || detection.longestRun > current.longestRun ||
                (detection.longestRun == current.longestRun && detection.hits > current.hits) ||
                (detection.longestRun == current.longestRun && detection.hits == current.hits && detectionAngleError < currentAngleError)
            ) {
                best = detection
            }
            offset += step
        }
        return best?.takeIf {
            it.hitRatio >= GEOMETRY_AIM_MIN_SHORT_EXTENSION_HIT_RATIO &&
                it.hits >= GEOMETRY_AIM_MIN_SHORT_EXTENSION_HITS &&
                it.longestRun >= GEOMETRY_AIM_MIN_SHORT_EXTENSION_RUN
        }
    }

    private fun detectIndependentTargetPredictionRay(
        bitmap: Bitmap,
        targetBallScreen: ScreenPoint,
        observedImpactDirectionRadians: Double?,
        screenW: Int,
        screenH: Int,
        ballRadiusScreen: Double,
    ): GuideLineDetection? {
        val targetBall = scalePointToBitmap(targetBallScreen, bitmap, screenW, screenH)
        val scale = ((bitmap.width.toDouble() / screenW) + (bitmap.height.toDouble() / screenH)) / 2.0
        val ballRadiusBitmap = (ballRadiusScreen * scale).coerceAtLeast(6.0)
        val minDistance = (ballRadiusBitmap * 0.85).coerceAtLeast(5.0)
        val maxDistance = (ballRadiusBitmap * 3.8).coerceAtLeast(20.0)
            .coerceAtMost(max(bitmap.width, bitmap.height) * 0.09)
        val step = Math.toRadians(GEOMETRY_AIM_ANGLE_SCAN_STEP_DEG)
        val candidates = mutableListOf<GuideLineDetection>()
        var angle = -Math.PI
        while (angle <= Math.PI + 0.0001) {
            val candidate = scoreShortPredictionRay(bitmap, targetBall, angle, minDistance, maxDistance)
            if (
                candidate.hitRatio >= GEOMETRY_AIM_MIN_INDEPENDENT_SHORT_EXTENSION_HIT_RATIO &&
                candidate.hits >= GEOMETRY_AIM_MIN_INDEPENDENT_SHORT_EXTENSION_HITS &&
                candidate.longestRun >= GEOMETRY_AIM_MIN_INDEPENDENT_SHORT_EXTENSION_RUN
            ) {
                candidates += candidate
            }
            angle += step
        }
        if (candidates.isEmpty()) return null
        val physicsCandidates = observedImpactDirectionRadians?.let { physicsDirection ->
            candidates.filter { candidate ->
                Math.toDegrees(abs(normalizeSignedAngle(candidate.angleRadians - physicsDirection))) <=
                    GEOMETRY_AIM_TARGET_PREDICTION_PHYSICS_SELECTION_ARC_DEG
            }
        }.orEmpty()
        val selectedCandidates = physicsCandidates.ifEmpty { candidates }
        return selectedCandidates.maxWithOrNull(
            compareBy<GuideLineDetection> { it.longestRun }
                .thenBy { it.hits }
                .thenBy { it.hitRatio },
        )?.copy(source = "target_prediction_independent_short")
    }

    private fun bestPredictionAngle(
        bitmap: Bitmap,
        targetBall: ScreenPoint,
        angles: List<Double>,
        minDistance: Double,
        maxDistance: Double,
    ): GuideLineDetection? {
        var best: GuideLineDetection? = null
        for (angle in angles) {
            val detection = scorePredictionRay(bitmap, targetBall, angle, minDistance, maxDistance)
            val current = best
            if (current == null || detection.longestRun > current.longestRun ||
                (detection.longestRun == current.longestRun && detection.hitRatio > current.hitRatio) ||
                (detection.longestRun == current.longestRun && detection.hitRatio == current.hitRatio && detection.hits > current.hits)
            ) {
                best = detection
            }
        }
        return best
    }

    private fun scorePredictionRay(
        bitmap: Bitmap,
        targetBall: ScreenPoint,
        angle: Double,
        minDistance: Double,
        maxDistance: Double,
    ): GuideLineDetection {
        var hits = 0
        var checked = 0
        var currentRun = 0
        var longestRun = 0
        val samples = LOCAL_AIM_EXTENSION_SAMPLE_COUNT
        for (index in 0 until samples) {
            val ratio = index / (samples - 1).coerceAtLeast(1).toDouble()
            val distance = minDistance + (maxDistance - minDistance) * ratio
            val x = (targetBall.x + cos(angle) * distance).roundToInt()
            val y = (targetBall.y + sin(angle) * distance).roundToInt()
            if (x !in 0 until bitmap.width || y !in 0 until bitmap.height) {
                currentRun = 0
                continue
            }
            checked += 1
            if (hasTargetPredictionPixelNear(bitmap, x, y, GEOMETRY_AIM_EXTENSION_PIXEL_RADIUS)) {
                hits += 1
                currentRun += 1
                longestRun = max(longestRun, currentRun)
            } else {
                currentRun = 0
            }
        }
        val hitRatio = if (checked > 0) hits.toDouble() / checked else 0.0
        val handleDistance = min(maxDistance, minDistance + (maxDistance - minDistance) * 0.72)
        val handle = ScreenPoint(
            x = (targetBall.x + cos(angle) * handleDistance).roundToInt().coerceIn(0, bitmap.width - 1),
            y = (targetBall.y + sin(angle) * handleDistance).roundToInt().coerceIn(0, bitmap.height - 1),
        )
        return GuideLineDetection(angle, hitRatio, hits, checked, handle, longestRun, "target_prediction_ray")
    }

    private fun scoreShortPredictionRay(
        bitmap: Bitmap,
        targetBall: ScreenPoint,
        angle: Double,
        minDistance: Double,
        maxDistance: Double,
    ): GuideLineDetection {
        var hits = 0
        var checked = 0
        var currentRun = 0
        var longestRun = 0
        val samples = GEOMETRY_AIM_SHORT_EXTENSION_SAMPLE_COUNT
        for (index in 0 until samples) {
            val ratio = index / (samples - 1).coerceAtLeast(1).toDouble()
            val distance = minDistance + (maxDistance - minDistance) * ratio
            val x = (targetBall.x + cos(angle) * distance).roundToInt()
            val y = (targetBall.y + sin(angle) * distance).roundToInt()
            if (x !in 0 until bitmap.width || y !in 0 until bitmap.height) {
                currentRun = 0
                continue
            }
            checked += 1
            if (hasShortTargetPredictionPixelNear(bitmap, x, y, GEOMETRY_AIM_SHORT_EXTENSION_PIXEL_RADIUS)) {
                hits += 1
                currentRun += 1
                longestRun = max(longestRun, currentRun)
            } else {
                currentRun = 0
            }
        }
        val hitRatio = if (checked > 0) hits.toDouble() / checked else 0.0
        val handleDistance = min(maxDistance, minDistance + (maxDistance - minDistance) * 0.72)
        val handle = ScreenPoint(
            x = (targetBall.x + cos(angle) * handleDistance).roundToInt().coerceIn(0, bitmap.width - 1),
            y = (targetBall.y + sin(angle) * handleDistance).roundToInt().coerceIn(0, bitmap.height - 1),
        )
        return GuideLineDetection(angle, hitRatio, hits, checked, handle, longestRun, "target_prediction_short")
    }

    private fun safePocketAimPoint(
        targetBall: ScreenPoint,
        targetPocket: ScreenPoint,
        screenW: Int,
        screenH: Int,
        ballRadius: Double,
    ): ScreenPoint {
        val horizontalSide = when {
            targetPocket.x < screenW * 0.36 -> -1
            targetPocket.x > screenW * 0.64 -> 1
            else -> 0
        }
        val verticalSide = when {
            targetPocket.y < screenH * 0.34 -> -1
            targetPocket.y > screenH * 0.66 -> 1
            else -> 0
        }
        val captureAim = TrainingSafePocketMath.captureAimPoint(
            targetPocket = TrainingSafePocketMath.Point(targetPocket.x.toDouble(), targetPocket.y.toDouble()),
            horizontalSide = horizontalSide,
            verticalSide = verticalSide,
            ballRadiusPx = ballRadius,
            outwardAimRadiusMultiplier = GEOMETRY_AIM_POCKET_CAPTURE_OUTWARD_RADIUS_MULTIPLIER,
        )
        return ScreenPoint(
            x = captureAim.x.roundToInt().coerceIn(0, screenW - 1),
            y = captureAim.y.roundToInt().coerceIn(0, screenH - 1),
        )
    }

    private fun predictionRayEntersPocket(
        prediction: GuideLineDetection,
        targetBall: ScreenPoint,
        safeTargetPocket: ScreenPoint,
        ballRadius: Double,
    ): PocketRayCheck {
        val unitX = cos(prediction.angleRadians)
        val unitY = sin(prediction.angleRadians)
        val vectorX = safeTargetPocket.x - targetBall.x
        val vectorY = safeTargetPocket.y - targetBall.y
        val forward = vectorX * unitX + vectorY * unitY > 0.0
        val distanceToRay = abs(vectorX * unitY - vectorY * unitX)
        val broadCenterLineTolerance = (ballRadius * GEOMETRY_AIM_POCKET_TOLERANCE_RADIUS_MULTIPLIER)
            .coerceAtLeast(GEOMETRY_AIM_POCKET_MIN_TOLERANCE_PX)
        val pocketOpeningRadius = ballRadius * GEOMETRY_AIM_POCKET_OPENING_RADIUS_MULTIPLIER
        val requiredClearance = ballRadius * GEOMETRY_AIM_POCKET_CLEARANCE_RADIUS_MULTIPLIER
        val physicalCenterTolerance = (pocketOpeningRadius - requiredClearance).coerceAtLeast(4.0)
        val baseTolerance = min(broadCenterLineTolerance, physicalCenterTolerance)
        val tolerance = if (prediction.source == "target_from_cue_separation_90") {
            max(baseTolerance, ballRadius * GEOMETRY_AIM_SEPARATION_90_POCKET_TOLERANCE_RADIUS_MULTIPLIER)
        } else {
            baseTolerance
        }
        val requiredPositiveClearance = (ballRadius * GEOMETRY_AIM_POCKET_MIN_CLEARANCE_RADIUS_MULTIPLIER).coerceAtLeast(3.0)
        val clearanceMargin = tolerance - distanceToRay
        return PocketRayCheck(
            forward = forward,
            distanceToRay = distanceToRay,
            tolerance = tolerance,
            pocketOpeningRadius = pocketOpeningRadius,
            requiredClearance = requiredClearance,
            requiredPositiveClearance = requiredPositiveClearance,
            clearanceMargin = clearanceMargin,
            aimPoint = safeTargetPocket,
            aligned = forward && clearanceMargin >= requiredPositiveClearance,
        )
    }

    private fun cueRayHitsGhost(
        cue: GuideLineDetection,
        cueBall: ScreenPoint,
        ghostBall: ScreenPoint,
        ballRadius: Double,
    ): RayPointCheck {
        val unitX = cos(cue.angleRadians)
        val unitY = sin(cue.angleRadians)
        val vectorX = ghostBall.x - cueBall.x
        val vectorY = ghostBall.y - cueBall.y
        val forward = vectorX * unitX + vectorY * unitY > 0.0
        val distanceToRay = abs(vectorX * unitY - vectorY * unitX)
        val tolerance = (ballRadius * GEOMETRY_AIM_GHOST_CUE_LINE_DISTANCE_RADIUS_MULTIPLIER).coerceAtLeast(4.0)
        return RayPointCheck(
            forward = forward,
            distanceToRay = distanceToRay,
            tolerance = tolerance,
            aimPoint = ghostBall,
            aligned = forward && distanceToRay <= tolerance,
        )
    }

    private fun detectYellowDirectionKnob(
        bitmap: Bitmap,
        screenW: Int,
        screenH: Int,
    ): ScreenPoint? {
        val minX = (bitmap.width * (DIRECTION_CONTROL_X_RATIO - 0.035)).roundToInt().coerceIn(0, bitmap.width - 1)
        val maxX = (bitmap.width * (DIRECTION_CONTROL_X_RATIO + 0.035)).roundToInt().coerceIn(minX, bitmap.width - 1)
        val minY = (bitmap.height * DIRECTION_CONTROL_TOP_Y_RATIO).roundToInt().coerceIn(0, bitmap.height - 1)
        val maxY = (bitmap.height * DIRECTION_CONTROL_BOTTOM_Y_RATIO).roundToInt().coerceIn(minY, bitmap.height - 1)
        var count = 0
        var sumX = 0L
        var sumY = 0L
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                if (isDirectionKnobPixel(bitmap.getPixel(x, y))) {
                    count += 1
                    sumX += x.toLong()
                    sumY += y.toLong()
                }
            }
        }
        if (count < 8) {
            return ScreenPoint(
                x = (screenW * DIRECTION_CONTROL_X_RATIO).roundToInt().coerceIn(0, screenW - 1),
                y = (screenH * ((DIRECTION_CONTROL_TOP_Y_RATIO + DIRECTION_CONTROL_BOTTOM_Y_RATIO) / 2.0))
                    .roundToInt()
                    .coerceIn(0, screenH - 1),
            )
        }
        val bitmapX = (sumX.toDouble() / count).roundToInt().coerceIn(0, bitmap.width - 1)
        val bitmapY = (sumY.toDouble() / count).roundToInt().coerceIn(0, bitmap.height - 1)
        return ScreenPoint(
            x = (bitmapX.toDouble() * screenW / bitmap.width).roundToInt().coerceIn(0, screenW - 1),
            y = (bitmapY.toDouble() * screenH / bitmap.height).roundToInt().coerceIn(0, screenH - 1),
        )
    }

    private fun geometryAimLineClickPoint(
        cueBall: ScreenPoint,
        ghostBall: ScreenPoint,
        ballRadius: Double,
        screenW: Int,
        screenH: Int,
        nearContactBackoffRadiusMultiplier: Double = GEOMETRY_AIM_NEAR_CONTACT_DEFAULT_BACKOFF_RADIUS_MULTIPLIER,
    ): ScreenPoint? {
        val dx = (ghostBall.x - cueBall.x).toDouble()
        val dy = (ghostBall.y - cueBall.y).toDouble()
        val cueToGhostDistance = sqrt(dx * dx + dy * dy).coerceAtLeast(1.0)
        return geometryAimLineClickPointAtAngle(
            cueBall = cueBall,
            angleRadians = atan2(dy, dx),
            referenceDistance = cueToGhostDistance,
            ballRadius = ballRadius,
            screenW = screenW,
            screenH = screenH,
            nearContactBackoffRadiusMultiplier = nearContactBackoffRadiusMultiplier,
        )
    }

    private fun geometryAimLineClickPointAtAngle(
        cueBall: ScreenPoint,
        angleRadians: Double,
        referenceDistance: Double,
        ballRadius: Double,
        screenW: Int,
        screenH: Int,
        nearContactBackoffRadiusMultiplier: Double = GEOMETRY_AIM_NEAR_CONTACT_DEFAULT_BACKOFF_RADIUS_MULTIPLIER,
    ): ScreenPoint? {
        val unitX = cos(angleRadians)
        val unitY = sin(angleRadians)
        val screenMin = min(screenW, screenH).toDouble()
        val edgeMargin = (screenMin * GEOMETRY_AIM_CLICK_EDGE_MARGIN_FRACTION).coerceAtLeast(24.0)
        val maxXDistance = when {
            unitX > 0.001 -> ((screenW - 1 - edgeMargin) - cueBall.x) / unitX
            unitX < -0.001 -> (edgeMargin - cueBall.x) / unitX
            else -> Double.POSITIVE_INFINITY
        }
        val maxYDistance = when {
            unitY > 0.001 -> ((screenH - 1 - edgeMargin) - cueBall.y) / unitY
            unitY < -0.001 -> (edgeMargin - cueBall.y) / unitY
            else -> Double.POSITIVE_INFINITY
        }
        val maxClickDistance = listOf(maxXDistance, maxYDistance)
            .filter { it.isFinite() && it > 1.0 }
            .minOrNull()
            ?: referenceDistance
        val minimumOutsideCueDistance = (ballRadius * GEOMETRY_AIM_CLICK_MIN_CUE_RADIUS_MULTIPLIER).coerceAtLeast(24.0)
        val tapDistance = NearContactTapMath.chooseTapDistance(
            cueToGhostDistancePx = referenceDistance,
            ballRadiusPx = ballRadius,
            minimumOutsideCueDistancePx = minimumOutsideCueDistance,
            maximumClickDistancePx = maxClickDistance.coerceAtLeast(1.0),
            requestedBackoffRadiusMultiplier = nearContactBackoffRadiusMultiplier,
            minimumBackoffRadiusMultiplier = GEOMETRY_AIM_NEAR_CONTACT_MIN_BACKOFF_RADIUS_MULTIPLIER,
            maximumBackoffRadiusMultiplier = GEOMETRY_AIM_NEAR_CONTACT_MAX_BACKOFF_RADIUS_MULTIPLIER,
        ) ?: return null
        val desiredDistance = tapDistance.distanceFromCuePx
        val x = (cueBall.x + unitX * desiredDistance)
            .roundToInt()
            .coerceIn(0, screenW - 1)
        val y = (cueBall.y + unitY * desiredDistance)
            .roundToInt()
            .coerceIn(0, screenH - 1)
        return ScreenPoint(x, y)
    }

    private fun performGeometryAimLineTap(
        service: ClawAccessibilityService,
        aimClickPoint: ScreenPoint,
        cueBall: ScreenPoint,
        ghostBall: ScreenPoint,
    ): ActionResult {
        val clickDx = aimClickPoint.x - cueBall.x
        val clickDy = aimClickPoint.y - cueBall.y
        val ghostDx = ghostBall.x - cueBall.x
        val ghostDy = ghostBall.y - cueBall.y
        val clickDistance = sqrt((clickDx * clickDx + clickDy * clickDy).toDouble())
        val cueToGhostDistance = sqrt((ghostDx * ghostDx + ghostDy * ghostDy).toDouble())
        val nearContactBackoffPx = (cueToGhostDistance - clickDistance).coerceAtLeast(0.0)
        val ok = service.performTap(aimClickPoint.x, aimClickPoint.y, 80L)
        return ActionResult(
            performed = ok,
            status = if (ok) "geometry_aim_line_click_success" else "geometry_aim_line_click_failed",
            detail = "clicked near-contact aim point=(${aimClickPoint.x},${aimClickPoint.y}) from cueBall=$cueBall toward ghostBall=$ghostBall clickDistance=${roundMetric(clickDistance)} cueToGhostDistance=${roundMetric(cueToGhostDistance)} nearContactBackoffPx=${roundMetric(nearContactBackoffPx)}",
            coordinates = mapOf(
                "x" to aimClickPoint.x,
                "y" to aimClickPoint.y,
                "cueBall" to mapOf("x" to cueBall.x, "y" to cueBall.y),
                "ghostBall" to mapOf("x" to ghostBall.x, "y" to ghostBall.y),
                "clickMode" to "near_contact",
                "lineFraction" to (clickDistance / cueToGhostDistance).takeIf { cueToGhostDistance > 0.0 },
                "clickDistance" to roundMetric(clickDistance),
                "cueToGhostDistance" to roundMetric(cueToGhostDistance),
                "nearContactBackoffPx" to roundMetric(nearContactBackoffPx),
            )
        )
    }

    private fun performGhostBallCenterTap(
        service: ClawAccessibilityService,
        cueBall: ScreenPoint,
        ghostBall: ScreenPoint,
    ): ActionResult {
        val cueToGhostDistance = distance(cueBall, ghostBall)
        val ok = service.performTap(ghostBall.x, ghostBall.y, 80L)
        return ActionResult(
            performed = ok,
            status = if (ok) "geometry_aim_ghost_center_tap_success" else "geometry_aim_ghost_center_tap_failed",
            detail = "clicked exact ghost-ball centre=(${ghostBall.x},${ghostBall.y}) from cueBall=$cueBall cueToGhostDistance=${roundMetric(cueToGhostDistance)}; no near-contact backoff, calibration, or residual correction was applied",
            coordinates = mapOf(
                "x" to ghostBall.x,
                "y" to ghostBall.y,
                "cueBall" to cueBall.toMap(),
                "ghostBall" to ghostBall.toMap(),
                "physicalGhostBall" to ghostBall.toMap(),
                "tapPoint" to ghostBall.toMap(),
                "clickMode" to "exact_ghost_ball_center",
                "clickDistance" to roundMetric(cueToGhostDistance),
                "cueToGhostDistance" to roundMetric(cueToGhostDistance),
                "nearContactBackoffPx" to 0.0,
            ),
        )
    }

    private fun confirmGeometryLineClickAim(
        service: ClawAccessibilityService,
        cueBall: ScreenPoint,
        ghostBall: ScreenPoint,
        targetBall: ScreenPoint,
        safeTargetPocket: ScreenPoint,
        targetAngle: Double,
        targetExtensionAngle: Double,
        ballRadius: Double,
        screenW: Int,
        screenH: Int,
        saveFile: File?,
    ): LineClickAimConfirmation {
        val targetWidth = ScreenshotScaleUtils.targetWidthForMaxLongEdge(
            screenWidth = service.getScreenWidth().takeIf { it > 0 },
            screenHeight = service.getScreenHeight().takeIf { it > 0 },
            maxLongEdge = GEOMETRY_AIM_SCREENSHOT_MAX_LONG_EDGE,
        )
        val bitmap = service.takeScreenshot(900L, targetWidth)
            ?: return LineClickAimConfirmation(
                checked = false,
                aligned = null,
                detection = null,
                cueGhostCheck = null,
                directTargetPrediction = null,
                separation90TargetPrediction = null,
                targetPrediction = null,
                targetPocketCheck = null,
                targetPredictionAngleErrorDeg = null,
                targetPredictionStrongEnough = false,
                targetPredictionAssociatedWithTargetBall = false,
                targetPredictionAssociationDetail = "screenshot_failed",
                physicsTargetDirectionDeg = null,
                observedTargetPredictionDirectionDeg = null,
                impactGeometryDirectionErrorDeg = null,
                observedTargetLineAnchoredToImpact = false,
                observedTargetLineMatchesImpactGeometry = false,
                predictionLineIdentityConfirmed = false,
                observedLineMatchesPocket = false,
                targetPotPathConfirmed = false,
                trainingSafePocketCheck = null,
                observedImpact = null,
                observedImpactTemporalStable = null,
                directionKnob = null,
                closeEnough = false,
                screenshot = null,
                detail = "line-click confirmation screenshot failed",
            )
        return try {
            saveFile?.let { saveScreenshot(bitmap, it) }
            val directCueGhostDetection = detectShortCueGhostGuideLine(
                bitmap = bitmap,
                cueBallScreen = cueBall,
                ghostBallScreen = ghostBall,
                targetAngle = targetAngle,
                screenW = screenW,
                screenH = screenH,
            )
            val detection = directCueGhostDetection
                ?: detectCueGuideLineAngle(bitmap, cueBall, targetAngle, screenW, screenH, ballRadius)
            val cueGhostCheck = detection?.let { cueRayHitsGhost(it, cueBall, ghostBall, ballRadius) }
            val observedImpact = detectObservedImpactGeometry(
                bitmap = bitmap,
                cueBallScreen = cueBall,
                targetBallScreen = targetBall,
                plannedGhostBallScreen = ghostBall,
                ballRadiusScreen = ballRadius,
                screenW = screenW,
                screenH = screenH,
                observedCueGuide = detection,
            )
            val directTargetPrediction = detectIndependentTargetPredictionRay(
                bitmap = bitmap,
                targetBallScreen = targetBall,
                observedImpactDirectionRadians = observedImpact?.targetDirectionRadians,
                screenW = screenW,
                screenH = screenH,
                ballRadiusScreen = ballRadius,
            )
            val separation90TargetPrediction = if (directTargetPrediction == null || !isPredictionStrongEnoughForShot(directTargetPrediction)) {
                detectTargetPredictionFromCueSeparation90(bitmap, targetBall, targetExtensionAngle, screenW, screenH, ballRadius)
            } else {
                null
            }
            val visualTargetPrediction = directTargetPrediction ?: separation90TargetPrediction
            val targetPrediction = observedImpact?.targetPrediction()
            val targetPocketCheck = targetPrediction?.let { predictionRayEntersPocket(it, targetBall, safeTargetPocket, ballRadius) }
            val targetPredictionAngleErrorDeg = targetPrediction?.let {
                Math.toDegrees(abs(normalizeSignedAngle(targetExtensionAngle - it.angleRadians)))
            }
            val targetPredictionStrongEnough = targetPrediction?.let { isPredictionStrongEnoughForShot(it) } == true
            val targetPredictionAssociatedWithTargetBall = targetPrediction?.source == "observed_impact_geometry"
            val visualPredictionStrongEnough = visualTargetPrediction?.let { isPredictionStrongEnoughForShot(it) } == true
            val visualPredictionAssociatedWithTargetBall = visualTargetPrediction?.source in setOf(
                "target_prediction_independent_short",
                "target_from_cue_separation_90",
            )
            val visualPredictionIdentity = TargetPredictionIdentityMath.evaluate(
                plannedPocketDirectionRadians = targetExtensionAngle,
                physicsTargetDirectionRadians = observedImpact?.targetDirectionRadians,
                observedTargetPredictionDirectionRadians = visualTargetPrediction?.angleRadians,
                targetPredictionStrongEnough = visualPredictionStrongEnough,
                observedTargetLineAnchoredToImpact = visualPredictionAssociatedWithTargetBall,
                maxImpactDirectionErrorDegrees = GEOMETRY_AIM_OBSERVED_TARGET_IMPACT_DIRECTION_TOLERANCE_DEG,
                maxPocketDirectionErrorDegrees = GEOMETRY_AIM_EXTENSION_ANGLE_TOLERANCE_DEG,
            )
            val targetPredictionAssociationDetail = targetPrediction?.let {
                "primary prediction derives from observed cue-ball collision geometry; source=${it.source}; physicsTargetDirectionDeg=${roundMetric(Math.toDegrees(it.angleRadians))} visualTargetPredictionDirectionDeg=${visualTargetPrediction?.let { visual -> roundMetric(Math.toDegrees(visual.angleRadians)) }} visualImpactErrorDeg=${visualPredictionIdentity.impactGeometryDirectionErrorDeg?.let { error -> roundMetric(error) }} geometryPocketErrorDeg=${targetPredictionAngleErrorDeg?.let { error -> roundMetric(error) }}"
            }
            val targetPocketNearEnough = targetPocketCheck?.let { pocket ->
                pocket.forward &&
                    pocket.distanceToRay <= pocket.pocketOpeningRadius &&
                    pocket.clearanceMargin >= -ballRadius * 0.25
            } == true
            val trainingSafePocketCheck = TrainingSafePocketMath.evaluate(
                targetToPocketDistancePx = distance(targetBall, safeTargetPocket),
                ballRadiusPx = ballRadius,
                pocketTolerancePx = targetPocketCheck?.tolerance,
                projectedPocketMissPx = targetPocketCheck?.distanceToRay,
                targetPredictionErrorDeg = targetPredictionAngleErrorDeg,
                targetPredictionStrongEnough = targetPredictionStrongEnough,
                targetPredictionAssociatedWithTargetBall = targetPredictionAssociatedWithTargetBall,
                forward = targetPocketCheck?.forward == true,
                angleToleranceDeg = GEOMETRY_AIM_EXTENSION_ANGLE_TOLERANCE_DEG,
                uncertaintyDeg = TRAINING_ARENA_SAFE_POCKET_UNCERTAINTY_DEG,
                minClearanceRadiusMultiplier = TRAINING_ARENA_SAFE_POCKET_MIN_CLEARANCE_RADIUS_MULTIPLIER,
            )
            val targetPotPathConfirmed = targetPrediction != null &&
                targetPredictionStrongEnough &&
                targetPredictionAssociatedWithTargetBall &&
                trainingSafePocketCheck.targetLineEntersSafePocketZone &&
                (targetPocketCheck?.aligned == true || targetPocketNearEnough)
            val directionKnob = detectYellowDirectionKnob(bitmap, screenW, screenH)
            val closeEnough = cueGhostCheck?.let { check ->
                check.forward && check.distanceToRay <= (ballRadius * GEOMETRY_AIM_GHOST_CUE_CLOSE_DISTANCE_RADIUS_MULTIPLIER).coerceAtLeast(check.tolerance)
            } == true
            val aligned = cueGhostCheck?.aligned == true
            LineClickAimConfirmation(
                checked = true,
                aligned = aligned,
                detection = detection,
                cueGhostCheck = cueGhostCheck,
                directTargetPrediction = directTargetPrediction,
                separation90TargetPrediction = separation90TargetPrediction,
                targetPrediction = targetPrediction,
                targetPocketCheck = targetPocketCheck,
                targetPredictionAngleErrorDeg = targetPredictionAngleErrorDeg,
                targetPredictionStrongEnough = targetPredictionStrongEnough,
                targetPredictionAssociatedWithTargetBall = targetPredictionAssociatedWithTargetBall,
                targetPredictionAssociationDetail = targetPredictionAssociationDetail,
                physicsTargetDirectionDeg = observedImpact?.let { impact -> roundMetric(Math.toDegrees(impact.targetDirectionRadians)) },
                observedTargetPredictionDirectionDeg = visualTargetPrediction?.let { prediction -> roundMetric(Math.toDegrees(prediction.angleRadians)) },
                impactGeometryDirectionErrorDeg = visualPredictionIdentity.impactGeometryDirectionErrorDeg?.let { error -> roundMetric(error) },
                observedTargetLineAnchoredToImpact = visualPredictionIdentity.observedTargetLineAnchoredToImpact,
                observedTargetLineMatchesImpactGeometry = visualPredictionIdentity.observedTargetLineMatchesImpactGeometry,
                predictionLineIdentityConfirmed = visualPredictionIdentity.predictionLineIdentityConfirmed,
                observedLineMatchesPocket = visualPredictionIdentity.observedLineMatchesPocket,
                targetPotPathConfirmed = targetPotPathConfirmed,
                trainingSafePocketCheck = trainingSafePocketCheck,
                observedImpact = observedImpact,
                observedImpactTemporalStable = null,
                directionKnob = directionKnob,
                closeEnough = closeEnough,
                screenshot = saveFile?.absolutePath,
                detail = "line-click confirmation aligned=$aligned closeEnough=$closeEnough predictionLineIdentityConfirmed=${visualPredictionIdentity.predictionLineIdentityConfirmed} observedLineMatchesPocket=${visualPredictionIdentity.observedLineMatchesPocket} targetPotPathConfirmed=$targetPotPathConfirmed targetLineEntersSafePocketZone=${trainingSafePocketCheck.targetLineEntersSafePocketZone} projectedPocketMissPx=${trainingSafePocketCheck.projectedPocketMissPx?.let { roundMetric(it) }} allowedPocketMarginPx=${trainingSafePocketCheck.allowedPocketMarginPx?.let { roundMetric(it) }} prediction=${targetPrediction?.toMap()} observedImpact=${observedImpact?.toMap()} pocket=${targetPocketCheck?.toMap()} detection=${detection?.toMap()} directShortGuide=${directCueGhostDetection != null} cueGhost=${cueGhostCheck?.toMap()} directionKnob=${directionKnob?.toMap()}",
            )
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun targetPredictionAngleError(
        expectedTargetAngle: Double,
        prediction: GuideLineDetection,
    ): Double = normalizeSignedAngle(expectedTargetAngle - prediction.angleRadians)

    private fun observedImpactIsTemporallyStable(
        first: LineClickAimConfirmation,
        second: LineClickAimConfirmation,
        ballRadius: Double,
    ): Boolean {
        val firstImpact = first.observedImpact ?: return false
        val secondImpact = second.observedImpact ?: return false
        return first.targetPotPathConfirmed &&
            second.targetPotPathConfirmed &&
            ObservedImpactGeometryMath.isDirectionStable(
                firstImpact.targetDirectionRadians,
                secondImpact.targetDirectionRadians,
                GEOMETRY_AIM_OBSERVED_IMPACT_STABILITY_DEG,
            ) &&
            distance(firstImpact.observedGhostBall, secondImpact.observedGhostBall) <=
            ballRadius * GEOMETRY_AIM_OBSERVED_GHOST_STABILITY_RADIUS_MULTIPLIER
    }

    private fun correctTrainingTapOnlyAim(
        service: ClawAccessibilityService,
        cueBall: ScreenPoint,
        ghostBall: ScreenPoint,
        targetBall: ScreenPoint,
        safeTargetPocket: ScreenPoint,
        targetAngle: Double,
        targetExtensionAngle: Double,
        ballRadius: Double,
        screenW: Int,
        screenH: Int,
        sessionDir: File,
        step: Int,
        saveDebugOverlays: Boolean,
        initialConfirmation: LineClickAimConfirmation,
        fastShotPolicy: JsonObject?,
    ): TrainingTapCorrectionResult {
        fun signedTargetError(confirmation: LineClickAimConfirmation?): Double? =
            confirmation?.targetPrediction?.let { normalizeSignedLineAngle(targetExtensionAngle - it.angleRadians) }

        fun targetErrorDeg(confirmation: LineClickAimConfirmation?): Double? =
            signedTargetError(confirmation)?.let { Math.toDegrees(it) }

        val initialTargetErrorDeg = targetErrorDeg(initialConfirmation)
        if (!initialConfirmation.checked) {
            return TrainingTapCorrectionResult(
                attempted = false,
                performed = false,
                confirmed = false,
                taps = 0,
                initialTargetErrorDeg = initialTargetErrorDeg,
                finalTargetErrorDeg = initialTargetErrorDeg,
                finalConfirmation = initialConfirmation,
                iterations = emptyList(),
                detail = "tap-only residual correction skipped because the confirmation frame was unavailable",
                failureKind = "CONFIRMATION_UNAVAILABLE",
            )
        }
        if (!initialConfirmation.targetPredictionStrongEnough || !initialConfirmation.targetPredictionAssociatedWithTargetBall) {
            return TrainingTapCorrectionResult(
                attempted = false,
                performed = false,
                confirmed = false,
                taps = 0,
                initialTargetErrorDeg = initialTargetErrorDeg,
                finalTargetErrorDeg = initialTargetErrorDeg,
                finalConfirmation = initialConfirmation,
                iterations = emptyList(),
                detail = "tap-only residual correction skipped because the target prediction was not strong and associated with the locked ball",
                failureKind = "TARGET_PREDICTION_UNAVAILABLE",
            )
        }
        if (initialConfirmation.observedImpact == null) {
            return TrainingTapCorrectionResult(
                attempted = false,
                performed = false,
                confirmed = false,
                taps = 0,
                initialTargetErrorDeg = initialTargetErrorDeg,
                finalTargetErrorDeg = initialTargetErrorDeg,
                finalConfirmation = initialConfirmation,
                iterations = emptyList(),
                detail = "tap-only residual correction deferred because OBSERVED_IMPACT_UNAVAILABLE; keep the locked target and pocket, refresh the frame, and do not shoot",
                failureKind = "OBSERVED_IMPACT_UNAVAILABLE",
            )
        }

        var currentConfirmation = initialConfirmation
        var completedTaps = 0
        val iterations = mutableListOf<Map<String, Any?>>()
        val cueRayDistance = distance(cueBall, ghostBall).coerceAtLeast(ballRadius * 2.0)
        var nearContactBackoffRadiusMultiplier = GEOMETRY_AIM_NEAR_CONTACT_DEFAULT_BACKOFF_RADIUS_MULTIPLIER
        var correctionActuallyApplied = false
        var terminalFailureKind: String? = null
        var lastCommandValid: Boolean? = null

        for (attempt in 1..TRAINING_TAP_CORRECTION_MAX_ATTEMPTS) {
            val cueDetection = currentConfirmation.observedImpact?.cueGuide
            if (cueDetection == null) {
                terminalFailureKind = "OBSERVED_IMPACT_UNAVAILABLE"
                iterations += mapOf(
                    "attempt" to attempt,
                    "decision" to "tap_only_same_candidate_observed_impact_unavailable",
                    "sameCandidateRetained" to true,
                    "nearContactResponse" to "OBSERVED_IMPACT_UNAVAILABLE",
                    "shotFired" to false,
                    "confirmationAfter" to currentConfirmation.toMap(),
                )
                break
            }
            val predictionDetection = currentConfirmation.targetPrediction
            if (predictionDetection == null) {
                terminalFailureKind = "TARGET_PREDICTION_UNAVAILABLE"
                break
            }
            val errorBefore = normalizeSignedLineAngle(targetExtensionAngle - predictionDetection.angleRadians)
            val errorBeforeDeg = Math.toDegrees(errorBefore)
            if (currentConfirmation.trainingSafePocketCheck?.targetLineEntersSafePocketZone == true) break
            if (abs(errorBeforeDeg) <= TRAINING_ARENA_SAFE_POCKET_UNCERTAINTY_DEG) break

            val geometricCorrection = TapOnlyAimCorrectionMath.solve(
                cueX = cueBall.x.toDouble(),
                cueY = cueBall.y.toDouble(),
                targetX = targetBall.x.toDouble(),
                targetY = targetBall.y.toDouble(),
                ballRadius = ballRadius,
                desiredTargetAngleRadians = targetExtensionAngle,
                observedTargetAngleRadians = predictionDetection.angleRadians,
                currentCueAngleRadians = cueDetection.angleRadians,
                probeAngleRadians = Math.toRadians(TRAINING_TAP_CORRECTION_PROBE_DEG),
                maxCueStepRadians = Math.toRadians(TRAINING_TAP_CORRECTION_MAX_CUE_STEP_DEG),
                maxTargetResidualRadians = Math.toRadians(GEOMETRY_AIM_MAX_PREDICTION_CONTROL_ERROR_DEG),
                minCueResponseMagnitude = TRAINING_TAP_CORRECTION_MIN_CUE_RESPONSE,
                maxCueResponseMagnitude = TRAINING_TAP_CORRECTION_MAX_CUE_RESPONSE,
            )
            val policyPrediction = if (attempt == 1) {
                trainingAimDeltaPrediction(
                    policy = fastShotPolicy,
                    cueBall = cueBall,
                    targetBall = targetBall,
                    ghostBall = ghostBall,
                    safeTargetPocket = safeTargetPocket,
                    currentCueAngleRadians = cueDetection.angleRadians,
                    observedTargetAngleRadians = predictionDetection.angleRadians,
                    targetAngleRadians = targetAngle,
                    targetExtensionAngleRadians = targetExtensionAngle,
                    screenW = screenW,
                    screenH = screenH,
                )
            } else {
                null
            }
            val policyDeltaRadians = policyPrediction?.value
                ?.takeIf { abs(it) >= 0.05 }
                ?.let(Math::toRadians)
            val usedPolicyPrediction = policyDeltaRadians != null
            val rawCueDeltaRadians = policyDeltaRadians ?: geometricCorrection?.rawCueDeltaRadians ?: break
            val maxCueStepRadians = Math.toRadians(TRAINING_TAP_CORRECTION_MAX_CUE_STEP_DEG)
            val appliedCueDeltaRadians = rawCueDeltaRadians.coerceIn(-maxCueStepRadians, maxCueStepRadians)
            val correctedCueAngleRadians = normalizeSignedAngle(cueDetection.angleRadians + appliedCueDeltaRadians)
            val backoffRadiusMultiplierBefore = nearContactBackoffRadiusMultiplier

            val tapPointBefore = geometryAimLineClickPointAtAngle(
                cueBall = cueBall,
                angleRadians = cueDetection.angleRadians,
                referenceDistance = cueRayDistance,
                ballRadius = ballRadius,
                screenW = screenW,
                screenH = screenH,
                nearContactBackoffRadiusMultiplier = backoffRadiusMultiplierBefore,
            )
            val correctedClickPoint = geometryAimLineClickPointAtAngle(
                cueBall = cueBall,
                angleRadians = correctedCueAngleRadians,
                referenceDistance = cueRayDistance,
                ballRadius = ballRadius,
                screenW = screenW,
                screenH = screenH,
                nearContactBackoffRadiusMultiplier = backoffRadiusMultiplierBefore,
            )
            if (tapPointBefore == null || correctedClickPoint == null) {
                terminalFailureKind = "AIM_CORRECTION_CLICK_POINT_UNAVAILABLE"
                iterations += mapOf(
                    "attempt" to attempt,
                    "decision" to "tap_only_same_candidate_correction_click_point_unavailable",
                    "sameCandidateRetained" to true,
                    "expectedCueDeltaDeg" to roundMetric(Math.toDegrees(appliedCueDeltaRadians)),
                    "nearContactBackoffRadiusMultiplier" to roundMetric(backoffRadiusMultiplierBefore, 2),
                    "shotFired" to false,
                )
                break
            }
            val tapCommand = NearContactTapMath.diagnoseAngularTapCommand(
                cuePoint = NearContactTapMath.Point(cueBall.x.toDouble(), cueBall.y.toDouble()),
                tapPointBefore = NearContactTapMath.Point(tapPointBefore.x.toDouble(), tapPointBefore.y.toDouble()),
                tapPointAfter = NearContactTapMath.Point(correctedClickPoint.x.toDouble(), correctedClickPoint.y.toDouble()),
                expectedCueDeltaRadians = appliedCueDeltaRadians,
                meaningfulAngleThresholdRadians = Math.toRadians(DIRECTION_CONTROL_MIN_CALIBRATION_DELTA_DEG),
                minimumTapAngleDeltaRadians = Math.toRadians(TRAINING_TAP_CORRECTION_MIN_TAP_ANGLE_DELTA_DEG),
                minimumTangentialMovePx = TRAINING_TAP_CORRECTION_MIN_TANGENTIAL_MOVE_PX,
            )
            lastCommandValid = tapCommand?.commandValid
            if (tapCommand == null || !tapCommand.commandValid) {
                terminalFailureKind = "AIM_CORRECTION_COMMAND_INVALID"
                iterations += mapOf(
                    "attempt" to attempt,
                    "decision" to "tap_only_same_candidate_correction_command_invalid",
                    "sameCandidateRetained" to true,
                    "expectedCueDeltaDeg" to roundMetric(Math.toDegrees(appliedCueDeltaRadians)),
                    "tapAngleBeforeDeg" to tapCommand?.let { roundMetric(Math.toDegrees(it.tapAngleBeforeRadians)) },
                    "tapAngleAfterDeg" to tapCommand?.let { roundMetric(Math.toDegrees(it.tapAngleAfterRadians)) },
                    "tapAngleDeltaDeg" to tapCommand?.let { roundMetric(Math.toDegrees(it.tapAngleDeltaRadians)) },
                    "tapRadiusBeforePx" to tapCommand?.tapRadiusBeforePx?.let { roundMetric(it) },
                    "tapRadiusAfterPx" to tapCommand?.tapRadiusAfterPx?.let { roundMetric(it) },
                    "tapRadialDeltaPx" to tapCommand?.tapRadialDeltaPx?.let { roundMetric(it) },
                    "tapTangentialDeltaPx" to tapCommand?.tapTangentialDeltaPx?.let { roundMetric(it) },
                    "tapPointBefore" to tapCommand?.tapPointBefore?.let { point -> mapOf("x" to roundMetric(point.x), "y" to roundMetric(point.y)) },
                    "tapPointAfter" to tapCommand?.tapPointAfter?.let { point -> mapOf("x" to roundMetric(point.x), "y" to roundMetric(point.y)) },
                    "aimCorrectionCommandValid" to false,
                    "shotFired" to false,
                )
                break
            }
            val correctedRayPoint = pointOnCircle(
                center = cueBall,
                angle = correctedCueAngleRadians,
                radius = cueRayDistance,
                screenW = screenW,
                screenH = screenH,
            )
            val correctionTap = performGeometryAimLineTap(
                service = service,
                aimClickPoint = correctedClickPoint,
                cueBall = cueBall,
                ghostBall = correctedRayPoint,
            )
            if (!correctionTap.performed) {
                terminalFailureKind = "TAP_DISPATCH_FAILED"
                iterations += mapOf(
                    "attempt" to attempt,
                    "decision" to "tap_only_same_candidate_residual_correction_tap_failed",
                    "sameCandidateRetained" to true,
                    "targetErrorBeforeDeg" to roundMetric(errorBeforeDeg),
                    "correctedClickPoint" to mapOf("x" to correctedClickPoint.x, "y" to correctedClickPoint.y),
                    "nearContactBackoffRadiusMultiplier" to roundMetric(backoffRadiusMultiplierBefore, 2),
                    "tap" to correctionTap.toMap(),
                )
                break
            }

            completedTaps += 1
            Thread.sleep(GEOMETRY_AIM_CLICK_SETTLE_MS)
            val immediateConfirmation = confirmGeometryLineClickAim(
                service = service,
                cueBall = cueBall,
                ghostBall = ghostBall,
                targetBall = targetBall,
                safeTargetPocket = safeTargetPocket,
                targetAngle = targetAngle,
                targetExtensionAngle = targetExtensionAngle,
                ballRadius = ballRadius,
                screenW = screenW,
                screenH = screenH,
                saveFile = if (saveDebugOverlays) File(sessionDir, "step_${step}_tap_correction_$attempt.jpg") else null,
            )
            val immediateCueGuide = immediateConfirmation.observedImpact?.cueGuide
            if (immediateCueGuide == null) {
                terminalFailureKind = "OBSERVED_IMPACT_UNAVAILABLE"
                iterations += mapOf(
                    "attempt" to attempt,
                    "decision" to "tap_only_same_candidate_observed_impact_unavailable_after_tap",
                    "sameCandidateRetained" to true,
                    "expectedCueDeltaDeg" to roundMetric(Math.toDegrees(appliedCueDeltaRadians)),
                    "tapAngleBeforeDeg" to roundMetric(Math.toDegrees(tapCommand.tapAngleBeforeRadians)),
                    "tapAngleAfterDeg" to roundMetric(Math.toDegrees(tapCommand.tapAngleAfterRadians)),
                    "tapAngleDeltaDeg" to roundMetric(Math.toDegrees(tapCommand.tapAngleDeltaRadians)),
                    "tapTangentialDeltaPx" to roundMetric(tapCommand.tapTangentialDeltaPx),
                    "aimCorrectionCommandValid" to true,
                    "nearContactResponse" to "OBSERVED_IMPACT_UNAVAILABLE",
                    "shotFired" to false,
                    "tap" to correctionTap.toMap(),
                    "confirmationAfter" to immediateConfirmation.toMap(),
                )
                currentConfirmation = immediateConfirmation
                break
            }
            val observedCueDeltaRadians = normalizeSignedAngle(immediateCueGuide.angleRadians - cueDetection.angleRadians)
            val cueResponse = NearContactTapMath.assessCueResponse(
                expectedCueDeltaRadians = appliedCueDeltaRadians,
                observedCueDeltaRadians = observedCueDeltaRadians,
                cueAngleNoiseMarginRadians = Math.toRadians(DIRECTION_CONTROL_MIN_CALIBRATION_DELTA_DEG),
            )
            if (cueResponse == null) {
                terminalFailureKind = "CUE_RESPONSE_UNAVAILABLE"
                currentConfirmation = immediateConfirmation
                break
            }
            val nearContactResponse = cueResponse.response
            nearContactBackoffRadiusMultiplier = NearContactTapMath.adaptBackoffRadiusMultiplier(
                current = backoffRadiusMultiplierBefore,
                response = nearContactResponse,
                step = GEOMETRY_AIM_NEAR_CONTACT_ADAPT_STEP_RADIUS_MULTIPLIER,
                minimum = GEOMETRY_AIM_NEAR_CONTACT_MIN_BACKOFF_RADIUS_MULTIPLIER,
                maximum = GEOMETRY_AIM_NEAR_CONTACT_MAX_BACKOFF_RADIUS_MULTIPLIER,
            )
            correctionActuallyApplied = correctionActuallyApplied ||
                (nearContactResponse == NearContactTapMath.Response.ACCEPTED ||
                    nearContactResponse == NearContactTapMath.Response.OVERSHOT)
            val immediateSafePocketCheck = immediateConfirmation.trainingSafePocketCheck
            val needsFinalCorroboration = immediateConfirmation.checked &&
                immediateConfirmation.targetPotPathConfirmed &&
                immediateConfirmation.targetPredictionStrongEnough &&
                immediateConfirmation.targetPredictionAssociatedWithTargetBall &&
                immediateSafePocketCheck?.targetLineEntersSafePocketZone == true
            var finalConfirmation = immediateConfirmation
            var finalLineCorroboratedAcrossFreshFrames = false
            if (needsFinalCorroboration) {
                Thread.sleep(GEOMETRY_AIM_CLICK_CONFIRM_RETRY_MS)
                val corroborationConfirmation = confirmGeometryLineClickAim(
                    service = service,
                    cueBall = cueBall,
                    ghostBall = ghostBall,
                    targetBall = targetBall,
                    safeTargetPocket = safeTargetPocket,
                    targetAngle = targetAngle,
                    targetExtensionAngle = targetExtensionAngle,
                    ballRadius = ballRadius,
                    screenW = screenW,
                    screenH = screenH,
                    saveFile = if (saveDebugOverlays) File(sessionDir, "step_${step}_tap_correction_${attempt}_corroborated.jpg") else null,
                )
                if (corroborationConfirmation.checked) {
                    finalLineCorroboratedAcrossFreshFrames = observedImpactIsTemporallyStable(
                        first = immediateConfirmation,
                        second = corroborationConfirmation,
                        ballRadius = ballRadius,
                    )
                    finalConfirmation = corroborationConfirmation.copy(
                        observedImpactTemporalStable = finalLineCorroboratedAcrossFreshFrames,
                    )
                }
            }
            val errorAfterDeg = targetErrorDeg(finalConfirmation)
            val improved = errorAfterDeg != null &&
                abs(errorAfterDeg) <= abs(errorBeforeDeg) - TRAINING_TAP_CORRECTION_MIN_IMPROVEMENT_DEG
            val observedGhostMovedTowardPlannedGhost = finalConfirmation.observedImpact?.plannedGhostDeltaPx?.let { afterDelta ->
                currentConfirmation.observedImpact?.plannedGhostDeltaPx?.let { beforeDelta ->
                    afterDelta <= beforeDelta + ballRadius * 0.1
                }
            } == true
            val targetPocketErrorImprovedOrAlreadySafe = improved ||
                abs(errorBeforeDeg) <= TRAINING_ARENA_SAFE_POCKET_UNCERTAINTY_DEG
            val safePocketCheck = finalConfirmation.trainingSafePocketCheck
            val confirmed = finalConfirmation.checked &&
                finalConfirmation.targetPotPathConfirmed &&
                finalConfirmation.targetPredictionStrongEnough &&
                finalConfirmation.targetPredictionAssociatedWithTargetBall &&
                finalConfirmation.observedImpact != null &&
                finalLineCorroboratedAcrossFreshFrames &&
                correctionActuallyApplied &&
                observedGhostMovedTowardPlannedGhost &&
                targetPocketErrorImprovedOrAlreadySafe &&
                safePocketCheck?.targetLineEntersSafePocketZone == true &&
                safePocketCheck?.let { pocketCheck ->
                    pocketCheck.projectedPocketMissPx != null &&
                        pocketCheck.allowedPocketMarginPx != null &&
                        pocketCheck.projectedPocketMissPx <= pocketCheck.allowedPocketMarginPx
                } == true
            iterations += mapOf(
                "attempt" to attempt,
                "decision" to if (confirmed) {
                    "tap_only_same_candidate_residual_correction_confirmed"
                } else {
                    "tap_only_same_candidate_residual_correction_recheck"
                },
                "sameCandidateRetained" to true,
                "same_candidate_retained" to true,
                "requiredTargetAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                "observedTargetAngleBeforeDeg" to roundMetric(Math.toDegrees(predictionDetection.angleRadians)),
                "targetErrorBeforeDeg" to roundMetric(errorBeforeDeg),
                "cueAngleBeforeDeg" to roundMetric(Math.toDegrees(cueDetection.angleRadians)),
                "cueResponsePerTargetRadian" to geometricCorrection?.cueResponsePerTargetRadian?.let { roundMetric(it, 4) },
                "rawCueDeltaDeg" to roundMetric(Math.toDegrees(rawCueDeltaRadians)),
                "appliedCueDeltaDeg" to roundMetric(Math.toDegrees(appliedCueDeltaRadians)),
                "correctedCueAngleDeg" to roundMetric(Math.toDegrees(correctedCueAngleRadians)),
                "commandedTapAngleDeg" to roundMetric(Math.toDegrees(tapCommand.tapAngleAfterRadians)),
                "commandedCueDeltaDeg" to roundMetric(Math.toDegrees(appliedCueDeltaRadians)),
                "trainingAimPolicyApplied" to usedPolicyPrediction,
                "trainingAimPolicyPrediction" to policyPrediction?.toMap(),
                "correctedClickPoint" to mapOf("x" to correctedClickPoint.x, "y" to correctedClickPoint.y),
                "correctedClickDistance" to roundMetric(distance(cueBall, correctedClickPoint)),
                "correctedClickOutsideCueBall" to (distance(cueBall, correctedClickPoint) > ballRadius),
                "tapAngleBeforeDeg" to roundMetric(Math.toDegrees(tapCommand.tapAngleBeforeRadians)),
                "tapAngleAfterDeg" to roundMetric(Math.toDegrees(tapCommand.tapAngleAfterRadians)),
                "tapAngleDeltaDeg" to roundMetric(Math.toDegrees(tapCommand.tapAngleDeltaRadians)),
                "tapRadiusBeforePx" to roundMetric(tapCommand.tapRadiusBeforePx),
                "tapRadiusAfterPx" to roundMetric(tapCommand.tapRadiusAfterPx),
                "tapRadialDeltaPx" to roundMetric(tapCommand.tapRadialDeltaPx),
                "tapTangentialDeltaPx" to roundMetric(tapCommand.tapTangentialDeltaPx),
                "tapPointBefore" to mapOf("x" to roundMetric(tapCommand.tapPointBefore.x), "y" to roundMetric(tapCommand.tapPointBefore.y)),
                "tapPointAfter" to mapOf("x" to roundMetric(tapCommand.tapPointAfter.x), "y" to roundMetric(tapCommand.tapPointAfter.y)),
                "aimCorrectionCommandValid" to tapCommand.commandValid,
                "nearContactBackoffRadiusMultiplierBefore" to roundMetric(backoffRadiusMultiplierBefore, 2),
                "nearContactBackoffRadiusMultiplierNext" to roundMetric(nearContactBackoffRadiusMultiplier, 2),
                "nearContactResponse" to nearContactResponse.name,
                "expectedCueDeltaDeg" to roundMetric(Math.toDegrees(appliedCueDeltaRadians)),
                "observedCueAngleBeforeDeg" to roundMetric(Math.toDegrees(cueDetection.angleRadians)),
                "observedCueAngleAfterDeg" to roundMetric(Math.toDegrees(immediateCueGuide.angleRadians)),
                "observedCueDeltaDeg" to roundMetric(Math.toDegrees(cueResponse.observedCueDeltaRadians)),
                "cueDirectionChanged" to cueResponse.cueDirectionChanged,
                "cueDirectionMovedExpected" to cueResponse.cueDirectionMovedExpected,
                "cueDirectionOvershot" to cueResponse.cueDirectionOvershot,
                "cueResponseRatio" to cueResponse.cueResponseRatio?.let { roundMetric(it, 4) },
                "observedGhostMovedTowardPlannedGhost" to observedGhostMovedTowardPlannedGhost,
                "targetPocketErrorImprovedOrAlreadySafe" to targetPocketErrorImprovedOrAlreadySafe,
                "finalLineCorroboratedAcrossFreshFrames" to finalLineCorroboratedAcrossFreshFrames,
                "targetErrorAfterDeg" to errorAfterDeg?.let { roundMetric(it) },
                "errorImproved" to improved,
                "targetPotPathConfirmed" to finalConfirmation.targetPotPathConfirmed,
                "targetToPocketDistancePx" to safePocketCheck?.targetToPocketDistancePx?.let { roundMetric(it) },
                "targetPredictionErrorDeg" to safePocketCheck?.targetPredictionErrorDeg?.let { roundMetric(it) },
                "projectedPocketMissPx" to safePocketCheck?.projectedPocketMissPx?.let { roundMetric(it) },
                "allowedPocketMarginPx" to safePocketCheck?.allowedPocketMarginPx?.let { roundMetric(it) },
                "targetLineEntersSafePocketZone" to safePocketCheck?.targetLineEntersSafePocketZone,
                "tap" to correctionTap.toMap(),
                "confirmationAfter" to finalConfirmation.toMap(),
            )
            currentConfirmation = finalConfirmation
            if (confirmed) {
                return TrainingTapCorrectionResult(
                    attempted = true,
                    performed = true,
                    confirmed = true,
                    taps = completedTaps,
                    initialTargetErrorDeg = initialTargetErrorDeg,
                    finalTargetErrorDeg = errorAfterDeg,
                    finalConfirmation = finalConfirmation,
                    iterations = iterations,
                    detail = "same training candidate entered the safe pocket zone after $completedTaps residual correction tap(s)",
                    correctionActuallyApplied = correctionActuallyApplied,
                    commandValid = true,
                )
            }
            when (nearContactResponse) {
                NearContactTapMath.Response.NO_RESPONSE -> {
                    terminalFailureKind = if (attempt == TRAINING_TAP_CORRECTION_MAX_ATTEMPTS) {
                        "NO_RESPONSE"
                    } else {
                        null
                    }
                    continue
                }
                NearContactTapMath.Response.REVERSED -> {
                    terminalFailureKind = "REVERSED"
                    break
                }
                NearContactTapMath.Response.OVERSHOT -> continue
                NearContactTapMath.Response.ACCEPTED -> {
                    if (!finalConfirmation.checked || (!improved && !usedPolicyPrediction)) {
                        terminalFailureKind = "CORRECTION_NOT_IMPROVED"
                        break
                    }
                }
            }
        }

        return TrainingTapCorrectionResult(
            attempted = completedTaps > 0,
            performed = completedTaps > 0,
            confirmed = false,
            taps = completedTaps,
            initialTargetErrorDeg = initialTargetErrorDeg,
            finalTargetErrorDeg = targetErrorDeg(currentConfirmation),
            finalConfirmation = currentConfirmation,
            iterations = iterations,
            detail = if (completedTaps > 0) {
                "same training candidate remained unconfirmed after $completedTaps residual correction tap(s)"
            } else {
                "same training candidate had no safe residual correction tap"
            },
            failureKind = terminalFailureKind ?: "CORRECTION_UNCONFIRMED",
            correctionActuallyApplied = correctionActuallyApplied,
            commandValid = lastCommandValid,
        )
    }

    private fun repairUnconfirmedLineClickAim(
        service: ClawAccessibilityService,
        cueBall: ScreenPoint,
        ghostBall: ScreenPoint,
        targetBall: ScreenPoint,
        safeTargetPocket: ScreenPoint,
        targetAngle: Double,
        targetExtensionAngle: Double,
        ballRadius: Double,
        screenW: Int,
        screenH: Int,
        sessionDir: File,
        step: Int,
        saveDebugOverlays: Boolean,
        aimClickPoint: ScreenPoint,
        initialConfirmation: LineClickAimConfirmation,
        requireTargetPotPath: Boolean,
    ): LineClickAimRepairResult {
        var currentConfirmation = initialConfirmation
        var completedDrags = 0
        var dragDirectionMultiplier = 1.0
        var previousErrorDegAbs: Double? = null
        var previousControlError: Double? = null
        var previousSignedDragPixels: Double? = null
        var calibratedDegreesPerPixel: Double? = null
        var tableAimStepScale = 1.0
        var leftControlIneffectiveCount = 0
        var tableForwardNoMoveCount = 0
        var tableTailNoMoveCount = 0
        var previousRepairControlMode: String? = null
        var targetPredictionProbeSign: Double? = null
        var consecutiveNoImprove = 0
        val iterations = mutableListOf<Map<String, Any?>>()

        fun readyForShot(confirmation: LineClickAimConfirmation?): Boolean =
            confirmation?.aligned == true && (!requireTargetPotPath || confirmation.targetPotPathConfirmed)

        fun cueGhostControlError(confirmation: LineClickAimConfirmation): Double? =
            confirmation.detection?.let { normalizeSignedAngle(targetAngle - it.angleRadians) }

        fun targetPredictionControlError(confirmation: LineClickAimConfirmation): Double? =
            confirmation.targetPrediction?.let { normalizeSignedAngle(targetExtensionAngle - it.angleRadians) }

        fun controlErrorFor(confirmation: LineClickAimConfirmation?, controlMode: String): Double? {
            if (confirmation == null) return null
            return when (controlMode) {
                "target_prediction" -> targetPredictionControlError(confirmation)
                else -> cueGhostControlError(confirmation)
            }
        }

        fun shouldUseTargetPredictionControl(confirmation: LineClickAimConfirmation): Boolean {
            val targetErrorDeg = targetPredictionControlError(confirmation)?.let { Math.toDegrees(abs(it)) }
            val cueGhostDistance = confirmation.cueGhostCheck?.takeIf { it.forward }?.distanceToRay
            val cueReady = confirmation.aligned == true ||
                confirmation.closeEnough ||
                (cueGhostDistance != null && cueGhostDistance <= (ballRadius * GEOMETRY_AIM_GHOST_CUE_CLOSE_DISTANCE_RADIUS_MULTIPLIER))
            return requireTargetPotPath &&
                cueReady &&
                confirmation.targetPrediction != null &&
                confirmation.targetPredictionStrongEnough &&
                !confirmation.targetPotPathConfirmed &&
                targetErrorDeg != null &&
                targetErrorDeg <= GEOMETRY_AIM_MAX_PREDICTION_CONTROL_ERROR_DEG
        }

        for (iteration in 0 until GEOMETRY_AIM_LINE_CLICK_REPAIR_MAX_DRAGS) {
            if (readyForShot(currentConfirmation)) {
                return LineClickAimRepairResult(
                    attempted = iterations.isNotEmpty(),
                    performed = completedDrags > 0,
                    confirmed = true,
                    drags = completedDrags,
                    finalConfirmation = currentConfirmation,
                    iterations = iterations,
                    detail = "line-click aim already confirmed before repair drag",
                )
            }
            val detection = currentConfirmation.detection
            if (detection == null) {
                val repairRetap = performGeometryAimLineTap(service, aimClickPoint, cueBall, ghostBall)
                val retapConfirmation = if (repairRetap.performed) {
                    Thread.sleep(GEOMETRY_AIM_CLICK_SETTLE_MS)
                    confirmGeometryLineClickAim(
                        service = service,
                        cueBall = cueBall,
                        ghostBall = ghostBall,
                        targetBall = targetBall,
                        safeTargetPocket = safeTargetPocket,
                        targetAngle = targetAngle,
                        targetExtensionAngle = targetExtensionAngle,
                        ballRadius = ballRadius,
                        screenW = screenW,
                        screenH = screenH,
                        saveFile = if (saveDebugOverlays) File(sessionDir, "step_${step}_line_click_repair_${iteration + 1}_missing_retap.jpg") else null,
                    )
                } else {
                    null
                }
                iterations += mapOf(
                    "iteration" to iteration + 1,
                    "decision" to when {
                        readyForShot(retapConfirmation) -> "line_click_repair_missing_line_reclick_confirmed"
                        retapConfirmation?.detection != null -> "line_click_repair_missing_line_reclick_detected"
                        else -> "line_click_repair_missing_line_reclick_no_detection"
                    },
                    "confirmationBefore" to currentConfirmation.toMap(),
                    "repairRetap" to repairRetap.toMap(),
                    "confirmationAfterRetap" to retapConfirmation?.toMap(),
                )
                if (readyForShot(retapConfirmation)) {
                    return LineClickAimRepairResult(
                        attempted = true,
                        performed = repairRetap.performed || completedDrags > 0,
                        confirmed = true,
                        drags = completedDrags,
                        finalConfirmation = retapConfirmation,
                        iterations = iterations,
                        detail = "line-click repair confirmed by re-click after missing cue guide",
                    )
                }
                if (retapConfirmation?.detection != null) {
                    currentConfirmation = retapConfirmation
                    continue
                }
                return LineClickAimRepairResult(
                    attempted = true,
                    performed = repairRetap.performed || completedDrags > 0,
                    confirmed = false,
                    drags = completedDrags,
                    finalConfirmation = retapConfirmation ?: currentConfirmation,
                    iterations = iterations,
                    detail = "line-click repair skipped: cue guide line not detected after re-click",
                )
            }
            val directionKnob = currentConfirmation.directionKnob
            val coarseAimError = cueGhostControlError(currentConfirmation)
            val targetPredictionError = targetPredictionControlError(currentConfirmation)
            val controlMode = if (shouldUseTargetPredictionControl(currentConfirmation)) {
                "target_prediction"
            } else {
                "coarse_ghost"
            }
            if (previousRepairControlMode != controlMode) {
                previousErrorDegAbs = null
                previousControlError = null
                previousSignedDragPixels = null
                calibratedDegreesPerPixel = null
                dragDirectionMultiplier = 1.0
                tableAimStepScale = 1.0
                consecutiveNoImprove = 0
                if (controlMode == "target_prediction") targetPredictionProbeSign = null
                previousRepairControlMode = controlMode
            }
            val controlError = when (controlMode) {
                "target_prediction" -> targetPredictionError
                else -> coarseAimError
            } ?: return LineClickAimRepairResult(
                attempted = iterations.isNotEmpty(),
                performed = completedDrags > 0,
                confirmed = false,
                drags = completedDrags,
                finalConfirmation = currentConfirmation,
                iterations = iterations + mapOf(
                    "iteration" to iteration + 1,
                    "decision" to "line_click_repair_control_error_unavailable",
                    "controlMode" to controlMode,
                    "coarseAimErrorDeg" to coarseAimError?.let { roundMetric(Math.toDegrees(abs(it))) },
                    "coarseSignedAimErrorDeg" to coarseAimError?.let { roundMetric(Math.toDegrees(it)) },
                    "targetErrorBeforeDeg" to targetPredictionError?.let { roundMetric(Math.toDegrees(it)) },
                    "targetErrorBeforeAbsDeg" to targetPredictionError?.let { roundMetric(Math.toDegrees(abs(it))) },
                    "repairAttempt" to true,
                    "candidateRejected" to true,
                    "shotConfirmed" to false,
                    "confirmationBefore" to currentConfirmation.toMap(),
                ),
                detail = "line-click repair cannot compute $controlMode error; candidate rejected",
            )
            val controlErrorDegSigned = Math.toDegrees(controlError)
            val controlErrorDegAbs = Math.toDegrees(abs(controlError))
            val previousError = previousErrorDegAbs
            val previousSignedError = previousControlError
            val previousDrag = previousSignedDragPixels
            val targetPredictionControl = controlMode == "target_prediction"
            if (targetPredictionControl && targetPredictionProbeSign == null) {
                targetPredictionProbeSign = 1.0
            }
            val controlSignChanged = !targetPredictionControl && previousSignedError != null && controlError * previousSignedError < 0.0
            if (controlSignChanged) {
                dragDirectionMultiplier = 1.0
            } else if (!targetPredictionControl && previousError != null && previousDrag != null && controlErrorDegAbs > previousError + DIRECTION_CONTROL_MIN_CALIBRATION_DELTA_DEG) {
                dragDirectionMultiplier *= -1.0
            }
            val cueGhostDistance = currentConfirmation.cueGhostCheck?.takeIf { it.forward }?.distanceToRay
            val linearDragMagnitude = controlErrorDegAbs * if (targetPredictionControl) {
                GEOMETRY_AIM_TARGET_PREDICTION_REPAIR_ERROR_TO_PX
            } else {
                GEOMETRY_AIM_LINE_CLICK_REPAIR_ERROR_TO_PX
            }
            val calibratedDragPixels = if (targetPredictionControl) null else calibratedDegreesPerPixel
                ?.takeIf { abs(it) >= 0.05 }
                ?.let { controlErrorDegSigned / it }
            val uncalibratedDragMagnitude = when {
                targetPredictionControl && controlErrorDegAbs <= 2.0 -> linearDragMagnitude.coerceIn(14.0, 32.0)
                targetPredictionControl && controlErrorDegAbs <= 6.0 -> linearDragMagnitude.coerceIn(32.0, 72.0)
                targetPredictionControl -> linearDragMagnitude.coerceIn(72.0, 110.0)
                calibratedDragPixels == null && controlErrorDegAbs > 40.0 -> 110.0
                calibratedDragPixels == null && controlErrorDegAbs > 20.0 -> 90.0
                cueGhostDistance != null && cueGhostDistance <= ballRadius * 0.70 -> linearDragMagnitude.coerceIn(5.0, 12.0)
                cueGhostDistance != null && cueGhostDistance <= ballRadius * 1.40 -> linearDragMagnitude.coerceIn(12.0, 26.0)
                cueGhostDistance != null && cueGhostDistance <= ballRadius * 3.00 && controlErrorDegAbs <= 15.0 -> linearDragMagnitude.coerceIn(10.0, 22.0)
                cueGhostDistance != null && cueGhostDistance <= ballRadius * 3.00 -> linearDragMagnitude.coerceIn(22.0, 42.0)
                controlErrorDegAbs <= 3.0 -> linearDragMagnitude.coerceIn(5.0, 10.0)
                controlErrorDegAbs <= 7.0 -> linearDragMagnitude.coerceIn(8.0, 18.0)
                controlErrorDegAbs <= 15.0 -> linearDragMagnitude.coerceIn(14.0, 30.0)
                else -> linearDragMagnitude.coerceIn(42.0, 110.0)
            }.coerceIn(DIRECTION_CONTROL_GHOST_MIN_DRAG_PX, DIRECTION_CONTROL_MAX_DRAG_PX)
            val baseDragSign = if (targetPredictionControl) {
                targetPredictionProbeSign ?: 1.0
            } else if (controlError >= 0.0) {
                1.0
            } else {
                -1.0
            }
            val signedDragPixels = if (calibratedDragPixels != null) {
                val calibratedLimit = when {
                    controlErrorDegAbs <= 15.0 -> 30.0
                    controlErrorDegAbs <= 45.0 -> 52.0
                    else -> 72.0
                }
                val bounded = calibratedDragPixels.coerceIn(-calibratedLimit, calibratedLimit)
                val minEffectiveDrag = when {
                    controlErrorDegAbs <= 4.0 -> 8.0
                    controlErrorDegAbs <= 8.0 -> 12.0
                    controlErrorDegAbs <= 15.0 -> 18.0
                    controlErrorDegAbs <= 45.0 -> 30.0
                    else -> 42.0
                }
                if (abs(bounded) >= minEffectiveDrag) {
                    bounded
                } else {
                    minEffectiveDrag * if (bounded >= 0.0) 1.0 else -1.0
                }
            } else {
                uncalibratedDragMagnitude * baseDragSign * dragDirectionMultiplier
            }
            val leftControlAllowed = leftControlIneffectiveCount < GEOMETRY_AIM_TABLE_DRAG_NO_MOVE_MAX
            val preferLeftControlForLargeTurn = !targetPredictionControl && controlErrorDegAbs >= 45.0 && leftControlAllowed
            val preferLeftControlForFineResidual = !targetPredictionControl &&
                leftControlAllowed &&
                cueGhostDistance != null &&
                cueGhostDistance > ballRadius * 1.40 &&
                controlErrorDegAbs <= 6.0
            val tableArcLooksIneffective = tableForwardNoMoveCount >= GEOMETRY_AIM_TABLE_DRAG_NO_MOVE_MAX &&
                tableTailNoMoveCount >= GEOMETRY_AIM_TABLE_DRAG_NO_MOVE_MAX
            val leftControlKnob = if (leftControlAllowed && (preferLeftControlForLargeTurn || preferLeftControlForFineResidual || tableArcLooksIneffective)) {
                directionKnob
            } else {
                null
            }
            val useLeftDirectionControl = leftControlKnob != null
            val useCueTailDrag = !useLeftDirectionControl && tableForwardNoMoveCount >= GEOMETRY_AIM_TABLE_DRAG_NO_MOVE_MAX
            val dragControl = when {
                useLeftDirectionControl -> "left_direction_yellow_knob"
                useCueTailDrag -> "table_cue_tail_arc"
                else -> "table_cue_forward_arc"
            }
            val activeTableAimStepScale = if (!useLeftDirectionControl && (targetPredictionControl || controlErrorDegAbs >= 24.0)) {
                tableAimStepScale
            } else {
                1.0
            }
            val burstCount = if (useLeftDirectionControl) 1 else 1
            val tableTargetAngle = if (targetPredictionControl) {
                normalizeSignedAngle(detection.angleRadians + abs(controlError) * baseDragSign * dragDirectionMultiplier)
            } else {
                targetAngle
            }
            val drag = if (leftControlKnob != null) {
                performGeometryAngleDrag(service, leftControlKnob, signedDragPixels, screenW, screenH, burstCount)
            } else {
                performGeometryTableAimDrag(
                    service = service,
                    cueBall = cueBall,
                    ghostBall = ghostBall,
                    currentAngle = detection.angleRadians,
                    targetAngle = tableTargetAngle,
                    ballRadius = ballRadius,
                    screenW = screenW,
                    screenH = screenH,
                    useCueTail = useCueTailDrag,
                    stepScale = activeTableAimStepScale,
                )
            }
            previousErrorDegAbs = controlErrorDegAbs
            previousControlError = controlError
            previousSignedDragPixels = signedDragPixels
            if (drag.performed) {
                completedDrags += 1
            }
            if (!drag.performed) {
                iterations += mapOf(
                    "iteration" to iteration + 1,
                    "decision" to "line_click_repair_drag_failed",
                    "repairAttempt" to true,
                    "controlMode" to controlMode,
                    "coarseAimErrorDeg" to coarseAimError?.let { roundMetric(Math.toDegrees(abs(it))) },
                    "coarseSignedAimErrorDeg" to coarseAimError?.let { roundMetric(Math.toDegrees(it)) },
                    "targetErrorBeforeDeg" to targetPredictionError?.let { roundMetric(Math.toDegrees(it)) },
                    "targetErrorBeforeAbsDeg" to targetPredictionError?.let { roundMetric(Math.toDegrees(abs(it))) },
                    "candidateRejected" to true,
                    "shotConfirmed" to false,
                    "controlErrorDeg" to roundMetric(controlErrorDegAbs),
                    "controlSignedErrorDeg" to roundMetric(Math.toDegrees(controlError)),
                    "cueGhostDistance" to cueGhostDistance?.let { roundMetric(it) },
                    "linearDragMagnitude" to roundMetric(linearDragMagnitude),
                    "calibratedDegreesPerPixel" to calibratedDegreesPerPixel?.let { roundMetric(it, 4) },
                    "calibratedDragPixels" to calibratedDragPixels?.let { roundMetric(it) },
                    "dragDy" to roundMetric(signedDragPixels),
                    "dragDirectionMultiplier" to roundMetric(dragDirectionMultiplier),
                    "targetPredictionProbeSign" to targetPredictionProbeSign?.let { roundMetric(it) },
                    "controlSignChanged" to controlSignChanged,
                    "preferLeftControlForLargeTurn" to preferLeftControlForLargeTurn,
                    "leftControlAllowed" to leftControlAllowed,
                    "leftControlIneffectiveCount" to leftControlIneffectiveCount,
                    "tableArcLooksIneffective" to tableArcLooksIneffective,
                    "dragControl" to dragControl,
                    "tableForwardNoMoveCount" to tableForwardNoMoveCount,
                    "tableTailNoMoveCount" to tableTailNoMoveCount,
                    "burstCount" to burstCount,
                    "confirmationBefore" to currentConfirmation.toMap(),
                    "dragStatus" to drag.status,
                    "dragResult" to drag.coordinates,
                )
                return LineClickAimRepairResult(
                    attempted = true,
                    performed = false,
                    confirmed = false,
                    drags = completedDrags,
                    finalConfirmation = currentConfirmation,
                    iterations = iterations,
                    detail = "line-click repair drag failed at iteration=${iteration + 1}: ${drag.detail}",
                )
            }

            Thread.sleep(GEOMETRY_AIM_SETTLE_MS)
            val nextConfirmation = confirmGeometryLineClickAim(
                service = service,
                cueBall = cueBall,
                ghostBall = ghostBall,
                targetBall = targetBall,
                safeTargetPocket = safeTargetPocket,
                targetAngle = targetAngle,
                targetExtensionAngle = targetExtensionAngle,
                ballRadius = ballRadius,
                screenW = screenW,
                screenH = screenH,
                saveFile = if (saveDebugOverlays) File(sessionDir, "step_${step}_line_click_repair_${iteration + 1}.jpg") else null,
            )
            val rawObservedAimAngleDeltaDeg = nextConfirmation.detection?.let { nextDetection ->
                Math.toDegrees(normalizeSignedAngle(nextDetection.angleRadians - detection.angleRadians))
            }
            val rawObservedTargetPredictionAngleDeltaDeg = if (targetPredictionControl) {
                val beforePrediction = currentConfirmation.targetPrediction
                val afterPrediction = nextConfirmation.targetPrediction
                if (beforePrediction != null && afterPrediction != null) {
                    Math.toDegrees(normalizeSignedLineAngle(afterPrediction.angleRadians - beforePrediction.angleRadians))
                } else {
                    null
                }
            } else {
                null
            }
            val rawObservedControlAngleDeltaDeg = if (targetPredictionControl) {
                rawObservedTargetPredictionAngleDeltaDeg
            } else {
                rawObservedAimAngleDeltaDeg
            }
            val observedLooksLikeLineFlip = rawObservedAimAngleDeltaDeg?.let { abs(it) >= 120.0 } == true &&
                nextConfirmation.aligned != true
            val observedAngleDeltaDeg = rawObservedControlAngleDeltaDeg?.takeUnless { observedLooksLikeLineFlip }
            val observedDegreesPerPixel = if (useLeftDirectionControl && observedAngleDeltaDeg != null &&
                abs(observedAngleDeltaDeg) >= DIRECTION_CONTROL_MIN_CALIBRATION_DELTA_DEG &&
                abs(signedDragPixels) >= DIRECTION_CONTROL_GHOST_MIN_DRAG_PX
            ) {
                observedAngleDeltaDeg / signedDragPixels
            } else {
                null
            }
            val nextControlError = controlErrorFor(nextConfirmation, controlMode)
            val nextControlErrorDegSigned = nextControlError?.let { Math.toDegrees(it) }
            val nextControlErrorDegAbs = nextControlError?.let { Math.toDegrees(abs(it)) }
            val targetErrorAfter = targetPredictionControlError(nextConfirmation)
            val targetErrorReductionDeg = if (targetPredictionError != null && targetErrorAfter != null) {
                Math.toDegrees(abs(targetPredictionError)) - Math.toDegrees(abs(targetErrorAfter))
            } else {
                null
            }
            val errorImproved = nextControlErrorDegAbs?.let {
                it < controlErrorDegAbs - DIRECTION_CONTROL_MIN_CALIBRATION_DELTA_DEG
            } == true
            val movedEnough = observedAngleDeltaDeg?.let { abs(it) >= DIRECTION_CONTROL_MIN_CALIBRATION_DELTA_DEG } == true
            if (observedDegreesPerPixel != null && abs(observedDegreesPerPixel) in 0.05..4.0 && errorImproved) {
                calibratedDegreesPerPixel = observedDegreesPerPixel
            }
            val requestedTableStepDeg = when (val value = drag.coordinates["effectiveStepDeg"]) {
                is Number -> value.toDouble()
                is String -> value.toDoubleOrNull()
                else -> null
            }
            val observedTowardTargetDeg = if (!useLeftDirectionControl && observedAngleDeltaDeg != null) {
                if (targetPredictionControl) {
                    targetErrorReductionDeg
                } else {
                    observedAngleDeltaDeg * if (controlError >= 0.0) 1.0 else -1.0
                }
            } else {
                null
            }
            if (controlSignChanged) {
                tableAimStepScale = 0.70
            } else if (!useLeftDirectionControl && requestedTableStepDeg != null && observedTowardTargetDeg != null) {
                val progressRatio = observedTowardTargetDeg / requestedTableStepDeg.coerceAtLeast(0.1)
                tableAimStepScale = when {
                    observedTowardTargetDeg < -DIRECTION_CONTROL_MIN_CALIBRATION_DELTA_DEG -> (tableAimStepScale * 0.55).coerceIn(0.55, 3.8)
                    controlErrorDegAbs >= 60.0 && progressRatio in 0.05..0.34 -> (tableAimStepScale * 1.65).coerceAtMost(3.8)
                    controlErrorDegAbs >= 24.0 && progressRatio in 0.05..0.54 -> (tableAimStepScale * 1.35).coerceAtMost(3.2)
                    progressRatio > 1.45 -> (tableAimStepScale * 0.65).coerceAtLeast(0.55)
                    else -> tableAimStepScale
                }
            }
            when (dragControl) {
                "left_direction_yellow_knob" -> {
                    if (movedEnough && errorImproved) leftControlIneffectiveCount = 0 else leftControlIneffectiveCount += 1
                }
                "table_cue_forward_arc" -> {
                    if (movedEnough) tableForwardNoMoveCount = 0 else tableForwardNoMoveCount += 1
                }
                "table_cue_tail_arc" -> {
                    if (movedEnough) tableTailNoMoveCount = 0 else tableTailNoMoveCount += 1
                }
            }
            if (errorImproved) {
                consecutiveNoImprove = 0
            } else {
                consecutiveNoImprove += 1
                if (targetPredictionControl) {
                    targetPredictionProbeSign = -(targetPredictionProbeSign ?: baseDragSign)
                    dragDirectionMultiplier = 1.0
                    tableAimStepScale = (tableAimStepScale * 0.55).coerceIn(0.55, 3.8)
                }
            }
            val candidateRejectedByNoImprove = consecutiveNoImprove >= GEOMETRY_AIM_LINE_CLICK_REPAIR_NO_IMPROVE_MAX
            val shouldRetryLineClick = !readyForShot(nextConfirmation) &&
                !targetPredictionControl &&
                !candidateRejectedByNoImprove &&
                nextControlErrorDegAbs != null &&
                nextControlErrorDegAbs <= GEOMETRY_AIM_RECLICK_MAX_ERROR_DEG &&
                (nextControlErrorDegAbs <= GEOMETRY_AIM_RECLICK_ALWAYS_ERROR_DEG || errorImproved || (iteration + 1) % 3 == 0)
            val repairRetap = if (shouldRetryLineClick) {
                performGeometryAimLineTap(service, aimClickPoint, cueBall, ghostBall)
            } else {
                null
            }
            val retapConfirmation = if (repairRetap?.performed == true) {
                Thread.sleep(GEOMETRY_AIM_CLICK_SETTLE_MS)
                confirmGeometryLineClickAim(
                    service = service,
                    cueBall = cueBall,
                    ghostBall = ghostBall,
                    targetBall = targetBall,
                    safeTargetPocket = safeTargetPocket,
                    targetAngle = targetAngle,
                    targetExtensionAngle = targetExtensionAngle,
                    ballRadius = ballRadius,
                    screenW = screenW,
                    screenH = screenH,
                    saveFile = if (saveDebugOverlays) File(sessionDir, "step_${step}_line_click_repair_${iteration + 1}_retap.jpg") else null,
                )
            } else {
                null
            }
            val retapControlError = controlErrorFor(retapConfirmation, controlMode)
            val retapControlErrorDegAbs = retapControlError?.let { Math.toDegrees(abs(it)) }
            val retapImproved = readyForShot(retapConfirmation) ||
                (nextControlErrorDegAbs != null && retapControlErrorDegAbs != null &&
                    retapControlErrorDegAbs < nextControlErrorDegAbs - DIRECTION_CONTROL_MIN_CALIBRATION_DELTA_DEG)
            val finalConfirmationAfterRepair = if (retapImproved) retapConfirmation ?: nextConfirmation else nextConfirmation
            iterations += mapOf(
                "iteration" to iteration + 1,
                "decision" to when {
                    readyForShot(finalConfirmationAfterRepair) && retapConfirmation != null -> "line_click_repair_reclick_confirmed"
                    readyForShot(finalConfirmationAfterRepair) -> "line_click_repair_confirmed"
                    candidateRejectedByNoImprove -> "line_click_repair_candidate_rejected_no_improvement"
                    shouldRetryLineClick -> "line_click_repair_reclick_continue"
                    else -> "line_click_repair_continue"
                },
                "repairAttempt" to true,
                "repairImproved" to (errorImproved || retapImproved),
                "candidateRejected" to candidateRejectedByNoImprove,
                "shotConfirmed" to readyForShot(finalConfirmationAfterRepair),
                "controlMode" to controlMode,
                "coarseAimErrorDeg" to coarseAimError?.let { roundMetric(Math.toDegrees(abs(it))) },
                "coarseSignedAimErrorDeg" to coarseAimError?.let { roundMetric(Math.toDegrees(it)) },
                "targetErrorBeforeDeg" to targetPredictionError?.let { roundMetric(Math.toDegrees(it)) },
                "targetErrorBeforeAbsDeg" to targetPredictionError?.let { roundMetric(Math.toDegrees(abs(it))) },
                "targetErrorAfterDeg" to targetErrorAfter?.let { roundMetric(Math.toDegrees(it)) },
                "targetErrorAfterAbsDeg" to targetErrorAfter?.let { roundMetric(Math.toDegrees(abs(it))) },
                "targetErrorReductionDeg" to targetErrorReductionDeg?.let { roundMetric(it) },
                "controlErrorDeg" to roundMetric(controlErrorDegAbs),
                "controlSignedErrorDeg" to roundMetric(controlErrorDegSigned),
                "nextControlSignedErrorDeg" to nextControlErrorDegSigned?.let { roundMetric(it) },
                "cueGhostDistance" to cueGhostDistance?.let { roundMetric(it) },
                "linearDragMagnitude" to roundMetric(linearDragMagnitude),
                "calibratedDegreesPerPixel" to calibratedDegreesPerPixel?.let { roundMetric(it, 4) },
                "calibratedDragPixels" to calibratedDragPixels?.let { roundMetric(it) },
                "rawObservedAimAngleDeltaDeg" to rawObservedAimAngleDeltaDeg?.let { roundMetric(it) },
                "rawObservedTargetPredictionAngleDeltaDeg" to rawObservedTargetPredictionAngleDeltaDeg?.let { roundMetric(it) },
                "observedLooksLikeLineFlip" to observedLooksLikeLineFlip,
                "observedAngleDeltaDeg" to observedAngleDeltaDeg?.let { roundMetric(it) },
                "observedDegreesPerPixel" to observedDegreesPerPixel?.let { roundMetric(it, 4) },
                "nextControlErrorDeg" to nextControlErrorDegAbs?.let { roundMetric(it) },
                "errorImproved" to errorImproved,
                "observedTowardTargetDeg" to observedTowardTargetDeg?.let { roundMetric(it) },
                "requestedTableStepDeg" to requestedTableStepDeg?.let { roundMetric(it) },
                "tableAimStepScale" to roundMetric(tableAimStepScale, 2),
                "activeTableAimStepScale" to roundMetric(activeTableAimStepScale, 2),
                "dragDy" to roundMetric(signedDragPixels),
                "dragDirectionMultiplier" to roundMetric(dragDirectionMultiplier),
                "targetPredictionProbeSign" to targetPredictionProbeSign?.let { roundMetric(it) },
                "controlSignChanged" to controlSignChanged,
                "consecutiveNoImprove" to consecutiveNoImprove,
                "maxConsecutiveNoImprove" to GEOMETRY_AIM_LINE_CLICK_REPAIR_NO_IMPROVE_MAX,
                "preferLeftControlForLargeTurn" to preferLeftControlForLargeTurn,
                "leftControlAllowed" to leftControlAllowed,
                "leftControlIneffectiveCount" to leftControlIneffectiveCount,
                "tableArcLooksIneffective" to tableArcLooksIneffective,
                "shouldRetryLineClick" to shouldRetryLineClick,
                "retapControlErrorDeg" to retapControlErrorDegAbs?.let { roundMetric(it) },
                "retapImproved" to retapImproved,
                "dragControl" to dragControl,
                "tableForwardNoMoveCount" to tableForwardNoMoveCount,
                "tableTailNoMoveCount" to tableTailNoMoveCount,
                "burstCount" to burstCount,
                "confirmationBefore" to currentConfirmation.toMap(),
                "dragStatus" to drag.status,
                "dragResult" to drag.coordinates,
                "confirmationAfter" to nextConfirmation.toMap(),
                "repairRetap" to repairRetap?.toMap(),
                "confirmationAfterRetap" to retapConfirmation?.toMap(),
            )
            currentConfirmation = finalConfirmationAfterRepair
            if (readyForShot(finalConfirmationAfterRepair)) {
                return LineClickAimRepairResult(
                    attempted = true,
                    performed = true,
                    confirmed = true,
                    drags = completedDrags,
                    finalConfirmation = finalConfirmationAfterRepair,
                    iterations = iterations,
                    detail = if (retapConfirmation != null) {
                        "line-click repair confirmed after $completedDrags drag(s) and re-click"
                    } else {
                        "line-click repair confirmed after $completedDrags drag(s)"
                    },
                )
            }
            if (candidateRejectedByNoImprove) {
                return LineClickAimRepairResult(
                    attempted = true,
                    performed = true,
                    confirmed = false,
                    drags = completedDrags,
                    finalConfirmation = finalConfirmationAfterRepair,
                    iterations = iterations,
                    detail = "REJECT_CURRENT_CANDIDATE_AND_REPLAN: $controlMode did not improve for $consecutiveNoImprove consecutive repair drag(s)",
                )
            }
            if (!finalConfirmationAfterRepair.checked) break
        }
        return LineClickAimRepairResult(
            attempted = iterations.isNotEmpty(),
            performed = completedDrags > 0,
            confirmed = false,
            drags = completedDrags,
            finalConfirmation = currentConfirmation,
            iterations = iterations,
            detail = "line-click repair not confirmed after $completedDrags drag(s)",
        )
    }

    private fun executeGeometryFallbackShot(
        service: ClawAccessibilityService,
        decision: JsonObject,
        screenW: Int,
        screenH: Int,
        referenceMap: Map<String, Any?>,
        statusPrefix: String,
        reason: String,
        targetAngle: Double,
        targetExtensionAngle: Double,
        cutAngleDeg: Double,
        challengeMode: Boolean = false,
    ): ActionResult {
        if (isSingleBallTrainingMode(decision)) {
            return ActionResult(
                performed = false,
                status = "${statusPrefix}_single_ball_training_fallback_blocked",
                detail = "single-ball training requires a valid ghost-ball center tap; blocked fallback power shot reason=$reason",
                coordinates = mapOf(
                    "geometry" to referenceMap,
                    "reason" to reason,
                    "singleBallTrainingMode" to true,
                    "shotFired" to false,
                ),
            )
        }
        if (isRankedGameMode(decision)) {
            val candidateId = selectedCandidateIdForReplan(decision)
            decision.addProperty("candidateRejected", true)
            decision.addProperty("candidate_rejected", true)
            decision.addProperty("replanAction", "REJECT_CURRENT_CANDIDATE_AND_REPLAN")
            decision.addProperty("replan_action", "REJECT_CURRENT_CANDIDATE_AND_REPLAN")
            candidateId?.let {
                decision.addProperty("localGeometryRejectedCandidateId", it)
                decision.addProperty("local_geometry_rejected_candidate_id", it)
            }
            decision.addProperty("rankedUnclearTargetShot", true)
            decision.addProperty("rankedUnclearTargetReason", "geometry_reject_replan_no_shot reason=$reason")
            val iterationLog = mapOf(
                "iteration" to 1,
                "decision" to "rule_reject_candidate_replan_no_shot",
                "ruleRejectReason" to reason,
                "shotAlignmentMode" to "rule_reject_candidate_replan_no_shot",
                "aimControlMode" to "none",
                "candidateId" to candidateId,
                "candidate_id" to candidateId,
                "replanAction" to "REJECT_CURRENT_CANDIDATE_AND_REPLAN",
                "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                "cutAngleDeg" to roundMetric(cutAngleDeg),
                "targetLineEntersPocket" to false,
                "target_line_enters_pocket" to false,
                "candidateRejected" to true,
                "candidate_rejected" to true,
                "shotConfirmed" to false,
                "shot_confirmed" to false,
                "shotAttempt" to false,
                "shotFired" to false,
            )
            return ActionResult(
                performed = false,
                status = "${statusPrefix}_candidate_rejected_no_shot",
                detail = "REJECT_CURRENT_CANDIDATE_AND_REPLAN: geometryAim rejected unsafe ranked target; no shot fired reason=$reason cutAngleDeg=${roundMetric(cutAngleDeg)}",
                coordinates = mapOf(
                    "geometry" to referenceMap,
                    "aimControlMode" to "none",
                    "shotAlignmentMode" to "rule_reject_candidate_replan_no_shot",
                    "ruleRejectReason" to reason,
                    "candidateId" to candidateId,
                    "candidate_id" to candidateId,
                    "replanAction" to "REJECT_CURRENT_CANDIDATE_AND_REPLAN",
                    "replan_action" to "REJECT_CURRENT_CANDIDATE_AND_REPLAN",
                    "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                    "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                    "cutAngleDeg" to roundMetric(cutAngleDeg),
                    "targetLineEntersPocket" to false,
                    "target_line_enters_pocket" to false,
                    "candidateRejected" to true,
                    "candidate_rejected" to true,
                    "shotConfirmed" to false,
                    "shot_confirmed" to false,
                    "shotAttempt" to false,
                    "shotFired" to false,
                    "screenshots" to 0,
                    "drags" to 0,
                    "iterations" to listOf(iterationLog),
                )
            )
        }
        val fallbackPower = rankedGeometryFallbackPower(decision)
        if (isRankedGameMode(decision)) {
            decision.addProperty("power", fallbackPower)
            decision.addProperty("rankedUnclearTargetShot", true)
            decision.addProperty("rankedUnclearTargetReason", "geometry_reject_keep_current_full_power reason=$reason")
        }
        val shot = executePowerShot(service, decision, screenW, screenH, fallbackPower)
        val status = if (shot.performed) "${statusPrefix}_fallback_shot_success" else "geometry_aim_shot_failed"
        val iterationLog = mapOf(
            "iteration" to 1,
            "decision" to "rule_reject_fallback_shot",
            "ruleRejectReason" to reason,
            "shotAlignmentMode" to "rule_reject_fallback",
            "aimControlMode" to "none",
            "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
            "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
            "cutAngleDeg" to roundMetric(cutAngleDeg),
            "shotPower" to fallbackPower,
            "shotStatus" to shot.status,
        )
        return ActionResult(
            performed = shot.performed,
            status = status,
            detail = "geometryAim rejected unsafe target and used fallback shot reason=$reason power=$fallbackPower cutAngleDeg=${roundMetric(cutAngleDeg)} | ${shot.detail}",
            coordinates = mapOf(
                "geometry" to referenceMap,
                "aimControlMode" to "none",
                "shotAlignmentMode" to "rule_reject_fallback",
                "ruleRejectReason" to reason,
                "targetCueAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                "targetPocketAngleDeg" to roundMetric(Math.toDegrees(targetExtensionAngle)),
                "cutAngleDeg" to roundMetric(cutAngleDeg),
                "shotPower" to GEOMETRY_AIM_FALLBACK_POWER,
                "screenshots" to 0,
                "drags" to 0,
                "shot" to shot.coordinates,
                "iterations" to listOf(iterationLog),
            )
        )
    }

    private fun rankedGeometryFallbackPower(decision: JsonObject): Double =
        if (isSharedPottingGameMode(decision)) RANKED_UNCLEAR_TARGET_POWER else GEOMETRY_AIM_FALLBACK_POWER

    private fun isRankedGameMode(gameMode: String): Boolean =
        gameMode.equals("8_ball_ranked", ignoreCase = true) ||
            gameMode.equals("8ball_ranked", ignoreCase = true) ||
            gameMode.equals("ranked_8_ball", ignoreCase = true)

    private fun isTrainingArenaGameMode(gameMode: String): Boolean =
        gameMode.equals("8_ball_training_arena", ignoreCase = true) ||
            gameMode.equals("training_arena", ignoreCase = true)

    private fun isSharedPottingGameMode(gameMode: String): Boolean =
        isRankedGameMode(gameMode) || isTrainingArenaGameMode(gameMode)

    private fun isRankedGameMode(decision: JsonObject): Boolean {
        val gameMode = decision.get("gameMode")?.asStringSafe()
            ?: decision.get("game_mode")?.asStringSafe()
            ?: ""
        return isRankedGameMode(gameMode)
    }

    private fun isTrainingArenaGameMode(decision: JsonObject): Boolean {
        val gameMode = decision.get("gameMode")?.asStringSafe()
            ?: decision.get("game_mode")?.asStringSafe()
            ?: ""
        return isTrainingArenaGameMode(gameMode)
    }

    private fun isSingleBallTrainingMode(decision: JsonObject): Boolean =
        isTrainingArenaGameMode(decision) &&
            readBooleanField(decision, "singleBallTrainingMode", "single_ball_training_mode") == true

    private fun isTrainingGhostBallCenterTapMode(decision: JsonObject): Boolean =
        isTrainingArenaGameMode(decision) &&
            readBooleanField(decision, "trainingGhostBallCenterTapOnly", "training_ghost_ball_center_tap_only") == true

    private fun isSharedPottingGameMode(decision: JsonObject): Boolean =
        isRankedGameMode(decision) || isTrainingArenaGameMode(decision)

    private fun executeInvalidGeometryFallbackShot(
        service: ClawAccessibilityService,
        decision: JsonObject,
        screenW: Int,
        screenH: Int,
        reason: String,
        referenceMap: Map<String, Any?>,
    ): ActionResult {
        if (isSingleBallTrainingMode(decision)) {
            return ActionResult(
                performed = false,
                status = "geometry_aim_invalid_reference_single_ball_training_blocked",
                detail = "single-ball training needs a complete ghost-ball geometry before shooting; blocked invalid-reference fallback reason=$reason",
                coordinates = mapOf(
                    "geometry" to referenceMap,
                    "reason" to reason,
                    "singleBallTrainingMode" to true,
                    "shotFired" to false,
                ),
            )
        }
        val fallbackPower = if (isSharedPottingGameMode(decision)) RANKED_UNCLEAR_TARGET_POWER else GEOMETRY_AIM_FALLBACK_POWER
        val shot = executePowerShot(service, decision, screenW, screenH, fallbackPower)
        val status = if (shot.performed) "geometry_aim_invalid_reference_fallback_shot_success" else "geometry_aim_shot_failed"
        val iterationLog = mapOf(
            "iteration" to 1,
            "decision" to "invalid_reference_fallback_shot",
            "invalidReferenceReason" to reason,
            "shotAlignmentMode" to "invalid_reference_fallback",
            "aimControlMode" to "none",
            "shotPower" to fallbackPower,
            "shotStatus" to shot.status,
        )
        return ActionResult(
            performed = shot.performed,
            status = status,
            detail = "geometryAim invalid reference and used fallback shot reason=$reason power=$fallbackPower | ${shot.detail}",
            coordinates = mapOf(
                "geometry" to referenceMap,
                "aimControlMode" to "none",
                "shotAlignmentMode" to "invalid_reference_fallback",
                "invalidReferenceReason" to reason,
                "shotPower" to fallbackPower,
                "screenshots" to 0,
                "drags" to 0,
                "shot" to shot.coordinates,
                "iterations" to listOf(iterationLog),
            )
        )
    }

    private fun geometryAimRuleRejectReason(
        decision: JsonObject,
        pathBlocked: Boolean,
        cutAngleDeg: Double,
    ): String? {
        val targetBallName = decision.get("targetBall")?.asStringSafe()
            ?: decision.get("target_ball")?.asStringSafe()
            ?: ""
        val targetPocketName = decision.get("targetPocket")?.asStringSafe()
            ?: decision.get("target_pocket")?.asStringSafe()
            ?: ""
        val gameMode = decision.get("gameMode")?.asStringSafe()
            ?: decision.get("game_mode")?.asStringSafe()
            ?: ""
        if (gameMode.equals("8_ball_ranked", ignoreCase = true)) {
            val targetLegal = readBooleanField(decision, "targetLegal", "target_legal", "legalTarget", "legal_target")
            val legalGroup = decision.get("legalGroup")?.asStringSafe()
                ?: decision.get("legal_group")?.asStringSafe()
                ?: "unknown"
            if (targetLegal != true) {
                return "target_legality_not_confirmed gameMode=$gameMode legalGroup=$legalGroup targetLegal=$targetLegal targetBall=$targetBallName"
            }
        }
        invalidPocketNameReason(targetPocketName)?.let { return it }
        if (isBlackEightTarget(targetBallName)) {
            return "black_8_target_forbidden_before_endgame targetBall=$targetBallName"
        }
        if (TrainingCandidateGeometryMath.appliesTo(gameMode)) {
            if (pathBlocked) return "training_candidate_path_blocked_before_prediction_validation"
            if (!TrainingCandidateGeometryMath.isPhysicallyForwardCut(cutAngleDeg)) {
                return "pocket_approach_invalid cutAngleDeg=${roundMetric(cutAngleDeg)} physicalMaxExclusive=90.0"
            }
            return null
        }
        if (pathBlocked) {
            return "path_blocked_by_vlm"
        }
        if (cutAngleDeg > GEOMETRY_AIM_MAX_LINE_CLICK_CUT_DEG) {
            return "cut_angle_too_large cutAngleDeg=${roundMetric(cutAngleDeg)} max=$GEOMETRY_AIM_MAX_LINE_CLICK_CUT_DEG"
        }
        return null
    }

    private fun invalidPocketNameReason(targetPocketName: String): String? {
        val normalized = targetPocketName.trim().lowercase(Locale.ROOT)
            .replace("_", " ")
            .replace("-", " ")
        if (normalized.isBlank()) return null
        if (normalized.contains(" or ") || normalized.contains("/")) {
            return "ambiguous_pocket targetPocket=$targetPocketName"
        }
        val side = normalized.contains("left") || normalized.contains("right")
        val middle = normalized.contains("middle") || normalized.contains("center") || normalized.contains("centre")
        val vertical = normalized.contains("top") || normalized.contains("bottom") || normalized.contains("upper") || normalized.contains("lower")
        if (side && middle && !vertical) {
            return "illegal_side_middle_pocket targetPocket=$targetPocketName"
        }
        return null
    }

    private fun isBlackEightTarget(targetBallName: String): Boolean {
        val normalized = targetBallName.trim().lowercase(Locale.ROOT)
            .replace("_", " ")
            .replace("-", " ")
        if (normalized.isBlank()) return false
        return normalized == "8" ||
            normalized == "8 ball" ||
            normalized.contains("black 8") ||
            normalized.contains("black ball") ||
            normalized.contains("solid black") ||
            normalized.contains("黑8") ||
            normalized.contains("黑八") ||
            normalized.contains("黑球")
    }

    private fun geometryAimShotPower(
        cutAngleDeg: Double,
        cueToGhostDistance: Double,
        pocketDistance: Double,
        screenW: Int,
    ): Double {
        var power = 0.78
        if (cutAngleDeg <= 25.0) power -= 0.08
        if (cutAngleDeg >= 45.0) power -= 0.04
        if (cutAngleDeg >= 58.0) power -= 0.08
        if (cueToGhostDistance > screenW * 0.25) power += 0.04
        if (pocketDistance > screenW * 0.18) power += 0.04
        return roundMetric(power.coerceIn(0.58, 0.84))
    }

    private fun performGeometryAngleDrag(
        service: ClawAccessibilityService,
        knob: ScreenPoint,
        signedDragPixels: Double,
        screenW: Int,
        screenH: Int,
        burstCount: Int = 1,
    ): ActionResult {
        val detectedX = knob.x.coerceIn(0, screenW - 1)
        val fallbackX = (screenW * DIRECTION_CONTROL_X_RATIO).roundToInt().coerceIn(0, screenW - 1)
        val x = fallbackX
        val minY = (screenH * DIRECTION_CONTROL_TOP_Y_RATIO).roundToInt().coerceIn(0, screenH - 1)
        val maxY = (screenH * DIRECTION_CONTROL_BOTTOM_Y_RATIO).roundToInt().coerceIn(minY + 1, screenH - 1)
        val boundedDrag = signedDragPixels.coerceIn(-DIRECTION_CONTROL_MAX_DRAG_PX, DIRECTION_CONTROL_MAX_DRAG_PX)
        val detectedY = knob.y.coerceIn(minY, maxY)
        val trackCenterY = (screenH * DIRECTION_CONTROL_CENTER_Y_RATIO).roundToInt().coerceIn(minY, maxY)
        val effectiveStartOffset = (screenH * 0.05).roundToInt().coerceAtLeast(48)
        var fromY = detectedY
        var toY = (fromY + boundedDrag).roundToInt().coerceIn(minY, maxY)
        var startAdjustedToDetected = true
        if (toY == fromY) {
            val fallbackFromY = (detectedY - boundedDrag).roundToInt().coerceIn(minY, maxY)
            if (fallbackFromY != detectedY) {
                fromY = fallbackFromY
                toY = detectedY
                startAdjustedToDetected = false
            }
        }
        if (toY == fromY) {
            return ActionResult(
                performed = false,
                status = "geometry_aim_drag_out_of_bounds",
                detail = "left direction control drag would not move from knob=($x,$fromY), requestedDy=${roundMetric(signedDragPixels)}",
                coordinates = mapOf(
                    "fromX" to x,
                    "fromY" to fromY,
                    "toX" to x,
                    "toY" to toY,
                    "requestedDy" to roundMetric(signedDragPixels),
                    "control" to "left_direction_yellow_knob",
                )
            )
        }
        val actualDy = toY - fromY
        val durationMs = when {
            abs(actualDy) <= 10 -> 180L
            abs(actualDy) <= 24 -> 170L
            abs(actualDy) <= 64 -> GEOMETRY_AIM_DRAG_DURATION_MS
            else -> 120L
        }
        val repeats = burstCount.coerceIn(1, 4)
        var ok = true
        var completed = 0
        for (index in 0 until repeats) {
            val swipeOk = service.performSwipe(x, fromY, x, toY, durationMs)
            ok = ok && swipeOk
            if (swipeOk) completed += 1
            if (!swipeOk) break
            if (index < repeats - 1) Thread.sleep(DIRECTION_CONTROL_BURST_GAP_MS)
        }
        val totalDurationMs = completed * durationMs + max(0, completed - 1) * DIRECTION_CONTROL_BURST_GAP_MS
        return ActionResult(
            performed = ok,
            status = if (ok) "geometry_aim_drag_success" else "geometry_aim_drag_failed",
            detail = "left direction track linear micro-drag burst detectedX=$detectedX detectedY=$detectedY trackX=$fallbackX trackCenterY=$trackCenterY from=($x,$fromY) to=($x,$toY), dy=${roundMetric(actualDy.toDouble())}, repeats=$completed/$repeats; down=clockwise, up=counterclockwise, durationMs=$durationMs totalDurationMs=$totalDurationMs",
            coordinates = mapOf(
                "detectedX" to detectedX,
                "fallbackX" to fallbackX,
                "detectedY" to detectedY,
                "trackCenterY" to trackCenterY,
                "effectiveStartOffset" to effectiveStartOffset,
                "startAdjustedToDetected" to startAdjustedToDetected,
                "fromX" to x,
                "fromY" to fromY,
                "toX" to x,
                "toY" to toY,
                "requestedDy" to roundMetric(signedDragPixels),
                "actualDy" to actualDy,
                "durationMs" to durationMs,
                "burstCount" to repeats,
                "completedBursts" to completed,
                "burstGapMs" to DIRECTION_CONTROL_BURST_GAP_MS,
                "totalDurationMs" to totalDurationMs,
                "control" to "left_direction_yellow_knob",
                "downMeans" to "clockwise",
            )
        )
    }

    private fun performGeometryTableAimDrag(
        service: ClawAccessibilityService,
        cueBall: ScreenPoint,
        ghostBall: ScreenPoint,
        currentAngle: Double,
        targetAngle: Double,
        ballRadius: Double,
        screenW: Int,
        screenH: Int,
        useCueTail: Boolean,
        stepScale: Double = 1.0,
    ): ActionResult {
        val angleOffset = if (useCueTail) Math.PI else 0.0
        val controlError = normalizeSignedAngle(targetAngle - currentAngle)
        val controlErrorDeg = abs(Math.toDegrees(controlError))
        val stepFraction = when {
            controlErrorDeg <= 4.0 -> 0.08
            controlErrorDeg <= 8.0 -> 0.10
            controlErrorDeg <= 14.0 -> 0.12
            controlErrorDeg <= 24.0 -> 0.14
            else -> GEOMETRY_AIM_TABLE_DRAG_STEP_FRACTION
        }
        val maxStepDeg = when {
            controlErrorDeg >= 60.0 -> GEOMETRY_AIM_TABLE_DRAG_LARGE_MAX_STEP_DEG
            controlErrorDeg >= 24.0 -> GEOMETRY_AIM_TABLE_DRAG_MEDIUM_MAX_STEP_DEG
            else -> GEOMETRY_AIM_TABLE_DRAG_MAX_STEP_DEG
        }
        val scaledMaxStepDeg = when {
            controlErrorDeg >= 60.0 -> min(maxStepDeg * stepScale, GEOMETRY_AIM_TABLE_DRAG_ACCELERATED_MAX_STEP_DEG)
            controlErrorDeg >= 24.0 -> min(maxStepDeg * stepScale, GEOMETRY_AIM_TABLE_DRAG_ACCELERATED_MAX_STEP_DEG * 0.70)
            else -> maxStepDeg
        }.coerceAtLeast(maxStepDeg)
        val baseMinEffectiveDistancePx = when {
            controlErrorDeg <= 4.0 -> GEOMETRY_AIM_TABLE_DRAG_FINE_MIN_EFFECTIVE_PX
            controlErrorDeg <= 8.0 -> GEOMETRY_AIM_TABLE_DRAG_NEAR_MIN_EFFECTIVE_PX
            controlErrorDeg <= 14.0 -> GEOMETRY_AIM_TABLE_DRAG_MEDIUM_MIN_EFFECTIVE_PX
            controlErrorDeg <= 24.0 -> GEOMETRY_AIM_TABLE_DRAG_MEDIUM_MIN_EFFECTIVE_PX
            else -> GEOMETRY_AIM_TABLE_DRAG_MIN_EFFECTIVE_PX
        }
        val minEffectiveDistancePx = if (stepScale < 1.0) {
            (baseMinEffectiveDistancePx * stepScale).coerceAtLeast(8.0)
        } else {
            baseMinEffectiveDistancePx
        }
        val baseStepMagnitude = min(
            abs(controlError) * stepFraction * stepScale,
            Math.toRadians(scaledMaxStepDeg),
        ).coerceAtMost(abs(controlError))
        val stepDirection = if (controlError >= 0.0) 1.0 else -1.0
        var dragEndForwardAngle = normalizeSignedAngle(currentAngle + baseStepMagnitude * stepDirection)
        val startAngle = normalizeSignedAngle(currentAngle + angleOffset)
        val cueToGhostDistance = distance(cueBall, ghostBall)
        val minRadius = (ballRadius * GEOMETRY_AIM_TABLE_DRAG_MIN_RADIUS_MULTIPLIER).coerceAtLeast(52.0)
        val maxScreenRadius = min(screenW, screenH) * GEOMETRY_AIM_TABLE_DRAG_MAX_SCREEN_FRACTION
        val preferredRadius = min(max(cueToGhostDistance * 0.82, minRadius), maxScreenRadius)
        val startMaxRadius = maxTableAimDragRadius(cueBall, startAngle, screenW, screenH)
        var endAngle = normalizeSignedAngle(dragEndForwardAngle + angleOffset)
        val endMaxRadius = maxTableAimDragRadius(cueBall, endAngle, screenW, screenH)
        val boundedMaxRadius = min(startMaxRadius, endMaxRadius).coerceAtLeast(16.0)
        val radius = preferredRadius.coerceAtMost(boundedMaxRadius * 0.88).coerceAtLeast(min(minRadius, boundedMaxRadius * 0.72))
        val start = pointOnCircle(cueBall, startAngle, radius, screenW, screenH)
        var end = pointOnCircle(cueBall, endAngle, radius, screenW, screenH)
        var dragDistance = distance(start, end)
        var effectiveStepMagnitude = baseStepMagnitude
        if (dragDistance < minEffectiveDistancePx) {
            val minEffectiveStep = (minEffectiveDistancePx / radius.coerceAtLeast(1.0))
            effectiveStepMagnitude = max(baseStepMagnitude, minEffectiveStep)
                .coerceAtMost(Math.toRadians(scaledMaxStepDeg))
            dragEndForwardAngle = normalizeSignedAngle(currentAngle + effectiveStepMagnitude * stepDirection)
            endAngle = normalizeSignedAngle(dragEndForwardAngle + angleOffset)
            end = pointOnCircle(cueBall, endAngle, radius, screenW, screenH)
            dragDistance = distance(start, end)
        }
        if (dragDistance < 8.0) {
            return ActionResult(
                performed = false,
                status = "geometry_aim_table_drag_too_short",
                detail = "table cue arc drag too short start=$start end=$end radius=${roundMetric(radius)}",
                coordinates = mapOf(
                    "control" to if (useCueTail) "table_cue_tail_arc" else "table_cue_forward_arc",
                    "fromX" to start.x,
                    "fromY" to start.y,
                    "toX" to end.x,
                    "toY" to end.y,
                    "radius" to roundMetric(radius),
                    "dragDistance" to roundMetric(dragDistance),
                    "currentAngleDeg" to roundMetric(Math.toDegrees(currentAngle)),
                    "dragEndAngleDeg" to roundMetric(Math.toDegrees(dragEndForwardAngle)),
                    "targetAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                    "stepFraction" to stepFraction,
                    "baseStepDeg" to roundMetric(Math.toDegrees(baseStepMagnitude)),
                    "effectiveStepDeg" to roundMetric(Math.toDegrees(effectiveStepMagnitude)),
                    "maxStepDeg" to maxStepDeg,
                    "scaledMaxStepDeg" to roundMetric(scaledMaxStepDeg),
                    "stepScale" to roundMetric(stepScale, 2),
                    "minEffectiveDistancePx" to minEffectiveDistancePx,
                )
            )
        }
        val durationMs = when {
            dragDistance <= 32.0 -> 130L
            dragDistance <= 96.0 -> 170L
            controlErrorDeg >= 60.0 -> 260L
            else -> 210L
        }
        val control = if (useCueTail) "table_cue_tail_arc" else "table_cue_forward_arc"
        val ok = service.performSwipe(start.x, start.y, end.x, end.y, durationMs)
        return ActionResult(
            performed = ok,
            status = if (ok) "geometry_aim_table_drag_success" else "geometry_aim_table_drag_failed",
            detail = "table cue arc micro-drag control=$control from=(${start.x},${start.y}) to=(${end.x},${end.y}) radius=${roundMetric(radius)} distance=${roundMetric(dragDistance)} currentAngleDeg=${roundMetric(Math.toDegrees(currentAngle))} dragEndAngleDeg=${roundMetric(Math.toDegrees(dragEndForwardAngle))} targetAngleDeg=${roundMetric(Math.toDegrees(targetAngle))} errorDeg=${roundMetric(controlErrorDeg)} durationMs=$durationMs",
            coordinates = mapOf(
                "control" to control,
                "fromX" to start.x,
                "fromY" to start.y,
                "toX" to end.x,
                "toY" to end.y,
                "radius" to roundMetric(radius),
                "minRadius" to roundMetric(minRadius),
                "preferredRadius" to roundMetric(preferredRadius),
                "boundedMaxRadius" to roundMetric(boundedMaxRadius),
                "dragDistance" to roundMetric(dragDistance),
                "currentAngleDeg" to roundMetric(Math.toDegrees(currentAngle)),
                "dragEndAngleDeg" to roundMetric(Math.toDegrees(dragEndForwardAngle)),
                "targetAngleDeg" to roundMetric(Math.toDegrees(targetAngle)),
                "angleErrorDeg" to roundMetric(controlErrorDeg),
                "stepFraction" to stepFraction,
                "baseStepDeg" to roundMetric(Math.toDegrees(baseStepMagnitude)),
                "effectiveStepDeg" to roundMetric(Math.toDegrees(effectiveStepMagnitude)),
                "maxStepDeg" to maxStepDeg,
                "scaledMaxStepDeg" to roundMetric(scaledMaxStepDeg),
                "stepScale" to roundMetric(stepScale, 2),
                "minEffectiveDistancePx" to minEffectiveDistancePx,
                "durationMs" to durationMs,
            )
        )
    }

    private fun maxTableAimDragRadius(
        cueBall: ScreenPoint,
        angle: Double,
        screenW: Int,
        screenH: Int,
    ): Double {
        val minX = screenW * GEOMETRY_AIM_TABLE_DRAG_LEFT_BOUND_RATIO
        val maxX = screenW * GEOMETRY_AIM_TABLE_DRAG_RIGHT_BOUND_RATIO
        val minY = screenH * GEOMETRY_AIM_TABLE_DRAG_TOP_BOUND_RATIO
        val maxY = screenH * GEOMETRY_AIM_TABLE_DRAG_BOTTOM_BOUND_RATIO
        val unitX = cos(angle)
        val unitY = sin(angle)
        val limits = mutableListOf<Double>()
        if (unitX > 0.0001 && cueBall.x < maxX) limits += (maxX - cueBall.x) / unitX
        if (unitX < -0.0001 && cueBall.x > minX) limits += (cueBall.x - minX) / -unitX
        if (unitY > 0.0001 && cueBall.y < maxY) limits += (maxY - cueBall.y) / unitY
        if (unitY < -0.0001 && cueBall.y > minY) limits += (cueBall.y - minY) / -unitY
        return limits.filter { it.isFinite() && it > 0.0 }.minOrNull()
            ?: (min(screenW, screenH) * GEOMETRY_AIM_TABLE_DRAG_MAX_SCREEN_FRACTION)
    }

    private fun limitedGeometryStep(angleError: Double): Double {
        val maxStep = Math.toRadians(GEOMETRY_AIM_MAX_STEP_DEG)
        val minStep = Math.toRadians(GEOMETRY_AIM_MIN_STEP_DEG)
        val direction = if (angleError < 0.0) -1.0 else 1.0
        val magnitude = max(min(abs(angleError), maxStep), minStep)
        return direction * magnitude
    }

    private fun pointOnCircle(center: ScreenPoint, angle: Double, radius: Double, screenW: Int, screenH: Int): ScreenPoint = ScreenPoint(
        x = (center.x + cos(angle) * radius).roundToInt().coerceIn(0, screenW - 1),
        y = (center.y + sin(angle) * radius).roundToInt().coerceIn(0, screenH - 1),
    )

    private fun distance(a: ScreenPoint, b: ScreenPoint): Double {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt((dx * dx + dy * dy).toDouble())
    }

    private fun normalizeSignedAngle(angle: Double): Double {
        var normalized = angle
        val full = Math.PI * 2.0
        while (normalized <= -Math.PI) normalized += full
        while (normalized > Math.PI) normalized -= full
        return normalized
    }

    private fun normalizeSignedLineAngle(angle: Double): Double {
        var normalized = normalizeSignedAngle(angle)
        if (normalized > Math.PI / 2.0) normalized -= Math.PI
        if (normalized < -Math.PI / 2.0) normalized += Math.PI
        return normalized
    }

    private fun shouldPreserveCurrentAim(decision: JsonObject): Boolean {
        val aimLineStatus = decision.get("aimLineStatus")?.asStringSafe()
            ?: decision.get("aim_line_status")?.asStringSafe()
            ?: ""
        val normalizedStatus = aimLineStatus.lowercase(Locale.ROOT)
        val cueLineHitsTargetBall = decision.get("cueLineHitsTargetBall")?.asBooleanSafe()
            ?: decision.get("cue_line_hits_target_ball")?.asBooleanSafe()
        val targetBallExtensionLineVisible = decision.get("targetBallExtensionLineVisible")?.asBooleanSafe()
            ?: decision.get("target_ball_extension_line_visible")?.asBooleanSafe()
        val targetLineEntersPocket = decision.get("targetLineEntersPocket")?.asBooleanSafe()
            ?: decision.get("target_line_enters_pocket")?.asBooleanSafe()
        val negativeStatus = normalizedStatus.contains("not_aligned") ||
            normalizedStatus.contains("not aligned") ||
            normalizedStatus.contains("needs_adjust") ||
            normalizedStatus.contains("need_adjust") ||
            normalizedStatus.contains("misaligned") ||
            normalizedStatus.contains("misses") ||
            normalizedStatus.contains("does not enter") ||
            normalizedStatus.contains("not enter") ||
            normalizedStatus.contains("no_clear") ||
            normalizedStatus.contains("blocked")
        val explicitAligned = normalizedStatus == "aligned" ||
            normalizedStatus == "aligned_to_pocket" ||
            normalizedStatus.contains("already_aligned") ||
            normalizedStatus.contains("already aligned") ||
            normalizedStatus.contains("current_line_already") ||
            normalizedStatus.contains("current line already")
        val modelReportsCurrentPotLine = cueLineHitsTargetBall == true &&
            targetBallExtensionLineVisible == true &&
            targetLineEntersPocket == true
        val noExplicitFalse = cueLineHitsTargetBall != false &&
            targetBallExtensionLineVisible != false &&
            targetLineEntersPocket != false
        return modelReportsCurrentPotLine || (!negativeStatus && explicitAligned && noExplicitFalse)
    }

    private fun readBooleanField(decision: JsonObject, vararg keys: String): Boolean? {
        for (key in keys) {
            val value = decision.get(key) ?: continue
            value.asBooleanSafe()?.let { return it }
        }
        return null
    }

    private fun readBallRadius(decision: JsonObject, screenW: Int, screenH: Int): Double {
        val raw = decision.get("ballRadius")?.asDoubleSafe()
            ?: decision.get("ball_radius")?.asDoubleSafe()
            ?: decision.get("ballDiameter")?.asDoubleSafe()?.let { it / 2.0 }
            ?: decision.get("ball_diameter")?.asDoubleSafe()?.let { it / 2.0 }
        val defaultRadius = min(screenW, screenH) * GEOMETRY_AIM_BALL_RADIUS_RATIO
        if (raw == null || raw <= 0.0 || raw.isNaN() || raw.isInfinite()) return defaultRadius
        return when {
            raw <= 1.0 -> min(screenW, screenH) * raw
            raw <= 80.0 -> raw
            else -> raw * min(screenW, screenH) / COORDINATE_SCALE
        }.coerceIn(defaultRadius * 0.55, defaultRadius * 1.8)
    }

    private fun geometryReferenceMap(
        cueBall: ScreenPoint,
        targetBall: ScreenPoint,
        targetPocket: ScreenPoint,
        ghostBall: ScreenPoint?,
        ballRadius: Double,
        aimHandle: ScreenPoint?,
        pathBlocked: Boolean,
        safeTargetPocket: ScreenPoint? = null,
    ): Map<String, Any?> = mapOf(
        "cueBall" to mapOf("x" to cueBall.x, "y" to cueBall.y),
        "targetBall" to mapOf("x" to targetBall.x, "y" to targetBall.y),
        "targetPocket" to mapOf("x" to targetPocket.x, "y" to targetPocket.y),
        "safeTargetPocket" to safeTargetPocket?.let { mapOf("x" to it.x, "y" to it.y) },
        "ghostBall" to ghostBall?.let { mapOf("x" to it.x, "y" to it.y) },
        "ballRadius" to roundMetric(ballRadius),
        "aimHandle" to aimHandle?.let { mapOf("x" to it.x, "y" to it.y) },
        "pathBlocked" to pathBlocked,
    )

    private fun saveGeometryDebugOverlay(
        bitmap: Bitmap,
        file: File,
        cueBall: ScreenPoint,
        targetBall: ScreenPoint,
        targetPocket: ScreenPoint,
        ghostBall: ScreenPoint,
        ballRadius: Double,
        detection: GuideLineDetection?,
        targetAngle: Double,
        targetExtensionAngle: Double,
        extensionDetection: GuideLineDetection?,
        cueGhostCheck: RayPointCheck?,
        angleErrorDeg: Double?,
        extensionAngleErrorDeg: Double?,
        extensionVisible: Boolean?,
        screenW: Int,
        screenH: Int,
    ): String? = try {
        val overlay = bitmap.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        val canvas = Canvas(overlay)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 4f
            textSize = GEOMETRY_AIM_OVERLAY_TEXT_SIZE
        }
        val cue = scalePointToBitmap(cueBall, overlay, screenW, screenH)
        val target = scalePointToBitmap(targetBall, overlay, screenW, screenH)
        val pocket = scalePointToBitmap(targetPocket, overlay, screenW, screenH)
        val ghost = scalePointToBitmap(ghostBall, overlay, screenW, screenH)
        val overlayScale = ((overlay.width.toDouble() / screenW) + (overlay.height.toDouble() / screenH)) / 2.0
        val overlayBallRadius = (ballRadius * overlayScale).toFloat().coerceAtLeast(8f)
        paint.style = Paint.Style.STROKE
        paint.color = Color.WHITE
        canvas.drawCircle(cue.x.toFloat(), cue.y.toFloat(), overlayBallRadius, paint)
        paint.color = Color.YELLOW
        canvas.drawCircle(target.x.toFloat(), target.y.toFloat(), overlayBallRadius, paint)
        paint.color = Color.GREEN
        canvas.drawCircle(pocket.x.toFloat(), pocket.y.toFloat(), overlayBallRadius, paint)
        paint.color = Color.MAGENTA
        canvas.drawCircle(ghost.x.toFloat(), ghost.y.toFloat(), overlayBallRadius, paint)
        paint.color = Color.MAGENTA
        canvas.drawLine(cue.x.toFloat(), cue.y.toFloat(), ghost.x.toFloat(), ghost.y.toFloat(), paint)
        paint.color = Color.GREEN
        canvas.drawLine(target.x.toFloat(), target.y.toFloat(), pocket.x.toFloat(), pocket.y.toFloat(), paint)
        extensionDetection?.let {
            val currentExtensionEndScreen = pointOnCircle(targetBall, it.angleRadians, min(screenW, screenH) * 0.24, screenW, screenH)
            val currentExtensionEnd = scalePointToBitmap(currentExtensionEndScreen, overlay, screenW, screenH)
            paint.color = Color.rgb(255, 150, 0)
            canvas.drawLine(target.x.toFloat(), target.y.toFloat(), currentExtensionEnd.x.toFloat(), currentExtensionEnd.y.toFloat(), paint)
        }
        val targetExtensionEndScreen = pointOnCircle(targetBall, targetExtensionAngle, min(screenW, screenH) * 0.24, screenW, screenH)
        val targetExtensionEnd = scalePointToBitmap(targetExtensionEndScreen, overlay, screenW, screenH)
        paint.color = Color.GREEN
        canvas.drawLine(target.x.toFloat(), target.y.toFloat(), targetExtensionEnd.x.toFloat(), targetExtensionEnd.y.toFloat(), paint)
        detection?.let {
            val currentEndScreen = pointOnCircle(cueBall, it.angleRadians, min(screenW, screenH) * 0.42, screenW, screenH)
            val currentEnd = scalePointToBitmap(currentEndScreen, overlay, screenW, screenH)
            paint.color = Color.CYAN
            canvas.drawLine(cue.x.toFloat(), cue.y.toFloat(), currentEnd.x.toFloat(), currentEnd.y.toFloat(), paint)
        }
        val targetEndScreen = pointOnCircle(cueBall, targetAngle, min(screenW, screenH) * 0.42, screenW, screenH)
        val targetEnd = scalePointToBitmap(targetEndScreen, overlay, screenW, screenH)
        paint.color = Color.MAGENTA
        canvas.drawLine(cue.x.toFloat(), cue.y.toFloat(), targetEnd.x.toFloat(), targetEnd.y.toFloat(), paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        canvas.drawRect(8f, 8f, min(overlay.width - 8, 1040).toFloat(), 92f, paint)
        paint.color = Color.WHITE
        val ghostDistanceText = cueGhostCheck?.let { " ghostDist=${roundMetric(it.distanceToRay)}/${roundMetric(it.tolerance)}" } ?: " ghostDist=NA"
        canvas.drawText("geometryAim cueErr=${angleErrorDeg?.let { roundMetric(it) } ?: "NA"}deg$ghostDistanceText extErr=${extensionAngleErrorDeg?.let { roundMetric(it) } ?: "NA"}deg", 18f, 42f, paint)
        canvas.drawText("cyan=current white line, magenta=desired cue/ghost, green=predicted pot path, orange=game ray debug", 18f, 76f, paint)
        saveScreenshot(overlay, file)
        if (!overlay.isRecycled) overlay.recycle()
        file.absolutePath
    } catch (e: Exception) {
        Log.w(TAG, "save geometry overlay failed: ${e.message}")
        null
    }

    private fun roundMetric(value: Double, decimals: Int = 2): Double {
        val factor = when (decimals) {
            0 -> 1.0
            1 -> 10.0
            2 -> 100.0
            3 -> 1000.0
            else -> 10000.0
        }
        return kotlin.math.round(value * factor) / factor
    }

    private fun targetExtensionLineHitsPocketCenter(
        bitmap: Bitmap,
        cueBallScreen: ScreenPoint,
        targetBallScreen: ScreenPoint,
        pocketScreen: ScreenPoint,
        screenW: Int,
        screenH: Int,
    ): Boolean {
        val cueBall = scalePointToBitmap(cueBallScreen, bitmap, screenW, screenH)
        val targetBall = scalePointToBitmap(targetBallScreen, bitmap, screenW, screenH)
        val pocket = scalePointToBitmap(pocketScreen, bitmap, screenW, screenH)
        val cueHitsTarget = lineHasGuidePixels(
            bitmap = bitmap,
            from = cueBall,
            to = targetBall,
            startRatio = 0.12,
            endRatio = 0.88,
            samples = LOCAL_AIM_CUE_LINE_SAMPLE_COUNT,
            requiredHitRatio = LOCAL_AIM_CUE_LINE_HIT_RATIO,
        )
        if (!cueHitsTarget) return false

        val pocketDx = pocket.x - targetBall.x
        val pocketDy = pocket.y - targetBall.y
        val pocketDistance = sqrt((pocketDx * pocketDx + pocketDy * pocketDy).toDouble())
        if (pocketDistance < 1.0) return false
        val unitX = pocketDx / pocketDistance
        val unitY = pocketDy / pocketDistance
        val shortStart = ScreenPoint(
            x = (targetBall.x + unitX * pocketDistance * 0.08).roundToInt(),
            y = (targetBall.y + unitY * pocketDistance * 0.08).roundToInt(),
        )
        val shortEnd = ScreenPoint(
            x = (targetBall.x + unitX * pocketDistance * 0.30).roundToInt(),
            y = (targetBall.y + unitY * pocketDistance * 0.30).roundToInt(),
        )
        return lineHasGuidePixels(
            bitmap = bitmap,
            from = shortStart,
            to = shortEnd,
            startRatio = 0.0,
            endRatio = 1.0,
            samples = LOCAL_AIM_EXTENSION_SAMPLE_COUNT,
            requiredHitRatio = LOCAL_AIM_EXTENSION_HIT_RATIO,
        )
    }

    private fun lineHasGuidePixels(
        bitmap: Bitmap,
        from: ScreenPoint,
        to: ScreenPoint,
        startRatio: Double,
        endRatio: Double,
        samples: Int,
        requiredHitRatio: Double,
    ): Boolean {
        var hits = 0
        var checked = 0
        for (index in 0 until samples) {
            val t = startRatio + (endRatio - startRatio) * index / (samples - 1).coerceAtLeast(1).toDouble()
            val x = (from.x + (to.x - from.x) * t).roundToInt()
            val y = (from.y + (to.y - from.y) * t).roundToInt()
            if (x !in 0 until bitmap.width || y !in 0 until bitmap.height) continue
            checked += 1
            if (hasBrightGuidePixelNear(bitmap, x, y, LOCAL_AIM_LINE_TUBE_RADIUS)) hits += 1
        }
        return checked > 0 && hits.toDouble() / checked >= requiredHitRatio
    }

    private fun hasBrightGuidePixelNear(bitmap: Bitmap, centerX: Int, centerY: Int, radius: Int): Boolean =
        hasCueGuidePixelNear(bitmap, centerX, centerY, radius)

    private fun hasCueGuidePixelNear(bitmap: Bitmap, centerX: Int, centerY: Int, radius: Int): Boolean =
        hasPixelNear(bitmap, centerX, centerY, radius) { isCueGuideLinePixel(it) }

    private fun hasShortCueAimPixelNear(bitmap: Bitmap, centerX: Int, centerY: Int, radius: Int): Boolean =
        hasPixelNear(bitmap, centerX, centerY, radius) { isCueGuideLinePixel(it) || isDimTargetPredictionLinePixel(it) }

    private fun hasTargetPredictionPixelNear(bitmap: Bitmap, centerX: Int, centerY: Int, radius: Int): Boolean =
        hasPixelNear(bitmap, centerX, centerY, radius) { isTargetPredictionLinePixel(it) }

    private fun hasShortTargetPredictionPixelNear(bitmap: Bitmap, centerX: Int, centerY: Int, radius: Int): Boolean =
        hasPixelNear(bitmap, centerX, centerY, radius) { isTargetPredictionLinePixel(it) || isDimTargetPredictionLinePixel(it) }

    private fun hasPixelNear(bitmap: Bitmap, centerX: Int, centerY: Int, radius: Int, predicate: (Int) -> Boolean): Boolean {
        val minX = (centerX - radius).coerceAtLeast(0)
        val maxX = (centerX + radius).coerceAtMost(bitmap.width - 1)
        val minY = (centerY - radius).coerceAtLeast(0)
        val maxY = (centerY + radius).coerceAtMost(bitmap.height - 1)
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                if (predicate(bitmap.getPixel(x, y))) return true
            }
        }
        return false
    }

    private fun isCueGuideLinePixel(color: Int): Boolean = isWhiteOrLightGrayGuidePixel(color)

    private fun isTargetPredictionLinePixel(color: Int): Boolean = isWhiteOrLightGrayGuidePixel(color)

    private fun isDimTargetPredictionLinePixel(color: Int): Boolean {
        val red = Color.red(color)
        val green = Color.green(color)
        val blue = Color.blue(color)
        val max = kotlin.math.max(red, kotlin.math.max(green, blue))
        val min = kotlin.math.min(red, kotlin.math.min(green, blue))
        return red >= 105 && green >= 135 && blue >= 145 && max - min <= 115 && blue - red <= 120
    }

    private fun isWhiteOrLightGrayGuidePixel(color: Int): Boolean {
        val red = Color.red(color)
        val green = Color.green(color)
        val blue = Color.blue(color)
        val max = kotlin.math.max(red, kotlin.math.max(green, blue))
        val min = kotlin.math.min(red, kotlin.math.min(green, blue))
        return red >= 165 && green >= 165 && blue >= 165 && max - min <= 55
    }

    private fun isDirectionKnobPixel(color: Int): Boolean {
        val red = Color.red(color)
        val green = Color.green(color)
        val blue = Color.blue(color)
        return red >= 170 && green >= 120 && blue <= 110 && red + green >= 310 && red > blue * 2
    }

    private fun scalePointToBitmap(point: ScreenPoint, bitmap: Bitmap, screenW: Int, screenH: Int): ScreenPoint = ScreenPoint(
        x = (point.x.toDouble() * bitmap.width / screenW).roundToInt().coerceIn(0, bitmap.width - 1),
        y = (point.y.toDouble() * bitmap.height / screenH).roundToInt().coerceIn(0, bitmap.height - 1),
    )

    private fun scalePointFromBitmap(point: ScreenPoint, bitmap: Bitmap, screenW: Int, screenH: Int): ScreenPoint = ScreenPoint(
        x = (point.x.toDouble() * screenW / bitmap.width).roundToInt().coerceIn(0, screenW - 1),
        y = (point.y.toDouble() * screenH / bitmap.height).roundToInt().coerceIn(0, screenH - 1),
    )

    private fun readScreenPoint(
        decision: JsonObject,
        screenW: Int,
        screenH: Int,
        imageWidth: Int,
        imageHeight: Int,
        vararg keys: String,
    ): ScreenPoint? {
        for (key in keys) {
            val point = decision.getAsJsonObjectSafe(key) ?: continue
            val x = toScreenCoordinate(point.get("x")?.asDoubleSafe(), screenW, imageWidth)
            val y = toScreenCoordinate(point.get("y")?.asDoubleSafe(), screenH, imageHeight)
            if (x != null && y != null) return ScreenPoint(x, y)
        }
        return null
    }

    private fun readScreenPixelPoint(
        decision: JsonObject,
        screenW: Int,
        screenH: Int,
        vararg keys: String,
    ): ScreenPoint? {
        for (key in keys) {
            val point = decision.getAsJsonObjectSafe(key) ?: continue
            val x = point.get("x")?.asDoubleSafe()?.roundToInt()?.coerceIn(0, screenW - 1)
            val y = point.get("y")?.asDoubleSafe()?.roundToInt()?.coerceIn(0, screenH - 1)
            if (x != null && y != null) return ScreenPoint(x, y)
        }
        return null
    }

    private fun readAimDragStartPoint(
        decision: JsonObject,
        screenW: Int,
        screenH: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): ScreenPoint? {
        val target = decision.getAsJsonObjectSafe("target") ?: decision
        val x = toScreenCoordinate(target.get("fromX")?.asDoubleSafe() ?: target.get("startX")?.asDoubleSafe(), screenW, imageWidth)
        val y = toScreenCoordinate(target.get("fromY")?.asDoubleSafe() ?: target.get("startY")?.asDoubleSafe(), screenH, imageHeight)
        return if (x != null && y != null) ScreenPoint(x, y) else null
    }

    private fun executeAimDrag(
        service: ClawAccessibilityService,
        decision: JsonObject,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
    ): ActionResult {
        val target = decision.getAsJsonObjectSafe("target") ?: decision
        val from = decision.getAsJsonObjectSafe("from")
        val to = decision.getAsJsonObjectSafe("to")
        val rawFromX = target.get("fromX")?.asDoubleSafe()
            ?: target.get("startX")?.asDoubleSafe()
            ?: from?.get("x")?.asDoubleSafe()
        val rawFromY = target.get("fromY")?.asDoubleSafe()
            ?: target.get("startY")?.asDoubleSafe()
            ?: from?.get("y")?.asDoubleSafe()
        val rawToX = target.get("toX")?.asDoubleSafe()
            ?: target.get("endX")?.asDoubleSafe()
            ?: to?.get("x")?.asDoubleSafe()
        val rawToY = target.get("toY")?.asDoubleSafe()
            ?: target.get("endY")?.asDoubleSafe()
            ?: to?.get("y")?.asDoubleSafe()
        val fromX = toScreenCoordinate(rawFromX, screenW, imageWidth)
        val fromY = toScreenCoordinate(rawFromY, screenH, imageHeight)
        val toX = toScreenCoordinate(rawToX, screenW, imageWidth)
        val toY = toScreenCoordinate(rawToY, screenH, imageHeight)
        if (fromX == null || fromY == null || toX == null || toY == null) {
            return ActionResult(false, "missing_aim_coordinate", "aimDrag ?? target.fromX/fromY/toX/toY ? from{x,y}/to{x,y}")
        }
        val durationMs = decision.get("durationMs")?.asDoubleSafe()
            ?.roundToInt()
            ?.coerceIn(120, 1500)
            ?.toLong()
            ?: AIM_DRAG_DEFAULT_DURATION_MS
        var dragDx = (toX - fromX) * AIM_DRAG_AMPLIFICATION
        var dragDy = (toY - fromY) * AIM_DRAG_AMPLIFICATION
        val dragDistance = kotlin.math.sqrt(dragDx * dragDx + dragDy * dragDy)
        if (dragDistance >= 1.0 && dragDistance < MIN_AIM_DRAG_SCREEN_DISTANCE) {
            val scale = MIN_AIM_DRAG_SCREEN_DISTANCE / dragDistance
            dragDx *= scale
            dragDy *= scale
        }
        val amplifiedToX = (fromX + dragDx)
            .roundToInt()
            .coerceIn(0, screenW - 1)
        val amplifiedToY = (fromY + dragDy)
            .roundToInt()
            .coerceIn(0, screenH - 1)
        val ok = service.performSwipe(fromX, fromY, amplifiedToX, amplifiedToY, durationMs)
        return ActionResult(
            performed = ok,
            status = if (ok) "aim_drag_success" else "aim_drag_failed",
            detail = "调整杆方向 rawScreen=($fromX,$fromY)->($toX,$toY), amplified=($fromX,$fromY)->($amplifiedToX,$amplifiedToY), factor=$AIM_DRAG_AMPLIFICATION, durationMs=$durationMs",
            coordinates = mapOf(
                "fromX" to fromX,
                "fromY" to fromY,
                "toX" to amplifiedToX,
                "toY" to amplifiedToY,
                "rawToX" to toX,
                "rawToY" to toY,
                "amplification" to AIM_DRAG_AMPLIFICATION,
            )
        )
    }

    private fun hasAimCoordinates(decision: JsonObject): Boolean {
        val target = decision.getAsJsonObjectSafe("target") ?: decision
        return (target.get("fromX") ?: target.get("startX")) != null &&
            (target.get("fromY") ?: target.get("startY")) != null &&
            (target.get("toX") ?: target.get("endX")) != null &&
            (target.get("toY") ?: target.get("endY")) != null
    }

    private fun aimDragDistance1000(target: JsonObject): Double {
        val fromX = target.get("fromX")?.asDoubleSafe() ?: target.get("startX")?.asDoubleSafe() ?: return 0.0
        val fromY = target.get("fromY")?.asDoubleSafe() ?: target.get("startY")?.asDoubleSafe() ?: return 0.0
        val toX = target.get("toX")?.asDoubleSafe() ?: target.get("endX")?.asDoubleSafe() ?: return 0.0
        val toY = target.get("toY")?.asDoubleSafe() ?: target.get("endY")?.asDoubleSafe() ?: return 0.0
        val dx = toX - fromX
        val dy = toY - fromY
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun executeDrag(
        service: ClawAccessibilityService,
        decision: JsonObject,
        imageWidth: Int,
        imageHeight: Int,
        screenW: Int,
        screenH: Int,
    ): ActionResult {
        val target = decision.getAsJsonObjectSafe("target") ?: decision
        val fromX = toScreenCoordinate(target.get("fromX")?.asDoubleSafe() ?: target.get("startX")?.asDoubleSafe(), screenW, imageWidth)
        val fromY = toScreenCoordinate(target.get("fromY")?.asDoubleSafe() ?: target.get("startY")?.asDoubleSafe(), screenH, imageHeight)
        val toX = toScreenCoordinate(target.get("toX")?.asDoubleSafe() ?: target.get("endX")?.asDoubleSafe(), screenW, imageWidth)
        val toY = toScreenCoordinate(target.get("toY")?.asDoubleSafe() ?: target.get("endY")?.asDoubleSafe(), screenH, imageHeight)
        if (fromX == null || fromY == null || toX == null || toY == null) {
            return ActionResult(false, "missing_coordinate", "拖拽动作缺少 fromX/fromY/toX/toY")
        }
        val durationMs = decision.get("durationMs")?.asDoubleSafe()
            ?.roundToInt()
            ?.coerceIn(100, 2000)
            ?.toLong()
            ?: 450L
        val ok = service.performSwipe(fromX, fromY, toX, toY, durationMs)
        return ActionResult(
            performed = ok,
            status = if (ok) "drag_success" else "drag_failed",
            detail = "拖拽 screen=($fromX,$fromY)->($toX,$toY), durationMs=$durationMs",
            coordinates = mapOf("fromX" to fromX, "fromY" to fromY, "toX" to toX, "toY" to toY)
        )
    }


    private fun buildUserPrompt(
        step: Int,
        maxStepsLabel: String,
        goal: String,
        imageWidth: Int,
        imageHeight: Int,
        executeActions: Boolean,
        recentSteps: List<Map<String, Any?>>,
        highlightPlaybook: String?,
        enableAimControl: Boolean,
        enableSpinControl: Boolean,
        strictAimConfirmation: Boolean,
        localAimScan: Boolean,
        pureLlmFullControl: Boolean,
        challengeMode: Boolean,
        stopOnChallengeMiss: Boolean,
        challengeTargetBalls: Int,
        challengeShotAttemptCount: Int,
        challengeContinuedAfterShotCount: Int,
        missCount: Int,
        maxMisses: Int,
        fastVlmMode: Boolean,
        llmSelectShotCandidate: Boolean,
    ): String = buildString {
        if (pureLlmFullControl) {
            appendLine("Current Super Billiards Master screenshot. Return the next action only.")
            appendLine("Image=${imageWidth}x${imageHeight}. JSON must use exactly one allowed action schema:")
            appendLine("wait/finish: screenState,action")
            appendLine("tap: screenState,action,target:{x,y}")
            appendLine("powerShot: screenState,action,power")
            appendLine("aimAndShot: screenState,action,target:{fromX,fromY,toX,toY},power")
            appendLine("No extra fields. Never use localAimScan, aimDrag, setSpin, drag, shotCandidates, ball counts, target/pocket names, geometry points, confidence, reason, or training data.")
            return@buildString
        }
        if (fastVlmMode) {
            appendLine("You control Douyin mini game Super Billiards Master. Return JSON only.")
            appendLine("step=$step/$maxStepsLabel image=${imageWidth}x${imageHeight} misses=$missCount/$maxMisses targetBalls=$challengeTargetBalls shots=$challengeShotAttemptCount continuedAfterShot=$challengeContinuedAfterShotCount")
            appendLine("Actions: tap, localAimScan, powerShot, wait, finish. Coordinates are 0-1000 relative.")
            appendLine("When the table is visible, include tableObjectBallCount, tableTotalBallCount and cueBallVisible. tableObjectBallCount counts only object/colored balls, not the white cue ball; it starts near 8 in this 8-ball challenge. tableTotalBallCount adds the white cue ball, so it should start near 9 total balls. If you see 9 balls including the cue ball, report tableObjectBallCount=8 and tableTotalBallCount=9. This lets the tool label whether the previous shot potted a ball while still continuing after misses.")
            if (stopOnChallengeMiss) {
                appendLine("Challenge flow: target is $challengeTargetBalls balls in one attempt. Tap Create/target ball/OK if needed. Top buttons 重置球位/去编辑 may stay visible and are not failure. A dialog saying 闯关成功才能完成关卡创建 with 重新闯关/继续编辑 means miss/foul: screenState=MISS_RETRY,outcome=miss,action=wait. Do not tap retry/重新闯关, 再试一次, or Continue Editing/继续编辑; the tool must stop this run for teacher review and retraining before the next attempt. If a shot pots an intermediate ball and the table becomes ready again, continue choosing the next pot; do not finish or wait forever. Only the actual Fill Game Info form after all balls are cleared is CHALLENGE_SUCCESS,outcome=success,action=finish.")
            } else {
                appendLine("Challenge flow: target is $challengeTargetBalls balls in one attempt. Tap Create/target ball/OK if needed. Top buttons 重置球位/去编辑 may stay visible and are not failure. A dialog saying 闯关成功才能完成关卡创建 with 重新闯关/继续编辑 means miss/foul: screenState=MISS_RETRY,outcome=miss,action=tap,target=retry only. Never tap Continue Editing / 继续编辑. If a shot pots an intermediate ball and the table becomes ready again, continue choosing the next pot; do not finish or wait forever. Only the actual Fill Game Info form after all balls are cleared is CHALLENGE_SUCCESS,outcome=success,action=finish.")
            }
            appendLine(
                if (challengeMode && stopOnChallengeMiss) {
                    "Fast rules: start/confirm/close=tap; break/power-only=powerShot; clear pot=localAimScan or already-aligned powerShot; if one target cannot be potted, choose another target/pocket; if no one-shot pot is clear, action=wait for review, never fallback powerShot; moving/opponent=wait; settlement=finish."
                } else {
                    "Fast rules: start/confirm/close=tap; break/power-only=powerShot; clear pot=localAimScan or powerShot with power; no good pot=powerShot; moving/opponent=wait; settlement=finish."
                }
            )
            if (llmSelectShotCandidate) {
                appendLine("Temporary candidate selection mode: YOU choose the target ball and target pocket from the screenshot. Do not trust the local candidate ranker or the current short green prediction line as final proof. Judge the target-ball path first, then infer the ghost/contact side: pocket up-left of the target means cue/ghost contact on the target lower-right side; pocket down-left means upper-right; mirror this for right pockets.")
                appendLine("Candidate physics gate: the cue ball must be able to travel from cueBallCenter to the ghost/contact point. Reject a pocket if its ghost point is behind the target from the cue ball, requires a reverse hit, or is an extreme cut around/over 85 degrees, even if that pocket matches a desired contact side.")
                appendLine("When any pot is plausible and cue/target/pocket centers are visible, output action=localAimScan with cueBallCenter,targetBallCenter,targetPocketCenter,targetPocket,targetBall,pathBlocked=false,targetLegal=true. Do not output powerShot merely because a center prediction line appears to enter a pocket; powerShot is allowed only when the cue line first hits the target ball and the target ball path clears the pocket by full ball-radius margin.")
            }
            appendLine("Full-game settlement guard: any failure/victory/rank result page with 确定/分享/再来一局 is GAME_OVER + finish. Never tap 确定 after a match result.")
            if (!llmSelectShotCandidate) {
                appendLine("If current cue line hits target ball and the target ball can enter the pocket with ball-radius clearance: action=powerShot. Do not localAimScan.")
            }
            appendLine("8-ball ranked: every hittable shot must include legalGroup and targetLegal. Valid pockets only: top_left,top_middle,top_right,bottom_left,bottom_middle,bottom_right; no left_middle/right_middle/side_middle.")
            appendLine("8-ball ranked is offense-first. Do not play snooker-style defense/safety; score legal pots, improve position, and only avoid obvious fouls.")
            appendLine(
                if (challengeMode && stopOnChallengeMiss) {
                    "8-ball challenge review mode: do not use unclear fallback powerShot after the break. If the first target/pocket is not a clear one-shot pot, switch to another visible target/pocket. If none is clear, action=wait so the tool stops for review instead of wasting one of $challengeTargetBalls shots."
                } else {
                    "8-ball ranked/challenge: if no clear legal pot is visible, keep the current direction and use powerShot; do not spend time turning for defense. For clear pots include power: close/straight 0.45-0.60, normal 0.60-0.76, long or obstructed 0.76-0.88, full power only for break or truly unclear fallback."
                }
            )
            appendLine("When balls are visible, include shotCandidates array with up to 3 offensive candidates. Each candidate must include targetBall,targetPocket,targetLegal,cueBallCenter,targetBallCenter,targetPocketCenter,pathBlocked. The tool will locally rank ghost-ball candidates and may choose one without another VLM call.")
            if (llmSelectShotCandidate && localAimScan) {
                appendLine("Use localAimScan whenever a plausible target ball and pocket are visible with three centers. No drag coords. This temporary teacher mode is for learning the selection rule, not preserving the current aim.")
            } else if (localAimScan) {
                appendLine("Use localAimScan only when current line is NOT aligned but cueBallCenter,targetBallCenter,targetPocketCenter are clear. No drag coords.")
            } else {
                appendLine("If not aligned, use aimDrag or wait.")
            }
            appendLine("Aim fields: tableObjectBallCount,tableTotalBallCount,cueBallVisible,targetBall,targetPocket,aimLineStatus,cueLineHitsTargetBall,targetBallExtensionLineVisible,targetLineEntersPocket,cueBallCenter,targetBallCenter,targetPocketCenter,pathBlocked,confidence.")
            if (recentSteps.isNotEmpty()) {
                appendLine("recent=" + recentSteps.takeLast(3).joinToString("; ") { "${it["step"]}:${it["action"]}/${it["actionStatus"]}/${it["aimLineStatus"]}" })
            }
            return@buildString
        }
        appendLine("当前是《超级台球大师》自动化第 $step/$maxStepsLabel 步。")
        appendLine("截图尺寸：${imageWidth}x${imageHeight}。")
        appendLine("只判断当前截图：右侧球杆/竖向蓄力条可用代表可以击球；不可用就 wait；结束页就 finish。")
        appendLine("能看到球桌时必须输出 tableObjectBallCount、tableTotalBallCount 和 cueBallVisible；tableObjectBallCount 只数桌面目标球/彩球，不包括白球，当前 8 球训练场初始应约为 8，用于比较上一杆前后是否进球；tableTotalBallCount 加上白球，初始应约为 9；如果加上白球一共 9 颗，不要把 9 填到 tableObjectBallCount。")
        appendLine("整局模式看到失败/胜利/结算/段位加减分/确定/对局分享/再来一局页面，必须 action=finish，绝对不要点击“确定”或“开始比赛”。")
        appendLine("如果需要点击开始/匹配/确认/关闭弹窗，返回 tap 和 0~1000 相对坐标。")
        if (challengeMode) {
            appendLine("当前是 $challengeTargetBalls 球连续闯关调试模式，不是普通整局比赛。目标是在一次闯关里连续把 $challengeTargetBalls 颗球打进袋，直到出现填写球局信息页面。")
            appendLine("流程：看到完成创建就点击完成创建；看到目标球选择页就点击小球/目标球；看到确定/开始就点击确定开始。")
            if (stopOnChallengeMiss) {
                appendLine("如果击球后没有打中球、白球进洞或没进目标球，看到弹窗“闯关成功才能完成关卡创建/重新闯关/继续编辑”或明确失败/重试页，这属于复盘/失败态；输出 screenState=MISS_RETRY, outcome=miss, action=wait；不要点击重新闯关/再试一次/继续编辑；工具会立即停止，保留现场给 teacher 复盘和重训。顶部“重置球位/去编辑”可能常驻，不能单独作为失败依据。")
            } else {
                appendLine("如果击球后没有打中球、白球进洞或没进目标球，看到弹窗“闯关成功才能完成关卡创建/重新闯关/继续编辑”或明确失败/重试页，这属于复盘/失败态；输出 screenState=MISS_RETRY, outcome=miss, action=tap，并只点击重新闯关/再试一次按钮；绝对不要点继续编辑；不要 finish。顶部“重置球位/去编辑”可能常驻，不能单独作为失败依据。")
            }
            appendLine("如果中间某一杆后画面回到可击球态，无论刚才是否进球，都继续选择下一颗球和袋口；不要把可击球态当作最终成功，也不要因为中间没进球就停止。上一杆正负由后续 teacher 复盘标注。只有进入填写球局信息/球局信息表单/创建信息页面，才输出 screenState=CHALLENGE_SUCCESS, outcome=success, action=finish。")
            appendLine("当前进度：目标 $challengeTargetBalls 球，已击球 $challengeShotAttemptCount 杆，已从击球后回到可击球态 $challengeContinuedAfterShotCount 次，不中/重试页次数 $missCount/$maxMisses。${if (stopOnChallengeMiss) "失败页或达到击球上限都由工具停止，先复盘重训再下一次闯关。" else "达到上限由工具停止。"}")
        }
        if (enableAimControl) {
            appendLine("开球/抢开/只比力度：不要瞄准，直接输出 powerShot，可附加 power=0.2~1.0。")
            appendLine("已允许方向控制：优先让本地几何瞄准接管；你负责识别白球、目标球、目标袋口，不要猜拖杆坐标。")
            appendLine(
                if (challengeMode && stopOnChallengeMiss) {
                    "瞄准规则：不要把白球直接瞄洞口；当前瞄准哪个目标球，就只针对这个目标球和目标袋口看预测线。若当前目标预测不到任何能进方向，不再继续转向，输出 powerShot 且 power=1.0。"
                } else {
                    "瞄准规则：不要把白球直接瞄洞口；先选择一个目标球和目标袋口，让白球撞击目标球。若确认没有好球，保持当前方向直接 powerShot，不要浪费时间转向。"
                }
            )
            appendLine("合法袋口只有 6 个：top_left/top_middle/top_right/bottom_left/bottom_middle/bottom_right；不存在 left_middle/right_middle/side_middle，袋口不确定就直接 powerShot。")
            appendLine("8 球规则：未确定已经只剩黑 8 前，禁止主动选择 black/8/黑球作为目标；否则直接 powerShot 或选择其他合法目标。")
            appendLine("8 球排位合法球组：根据顶部双方剩余球/球号判断我方 legalGroup=solids/stripes/open_table/black_only/unknown；每次可击球都必须附加 legalGroup 和 targetLegal=true/false，不只 localAimScan。")
            appendLine(
                if (challengeMode && stopOnChallengeMiss) {
                    "8 球闯关复盘模式只做进攻清台，不按斯诺克考虑防守；只有 targetLegal=true 且目标袋口是 6 个合法袋口之一时才主动 localAimScan 或已对齐 powerShot。若当前目标没有清晰进袋预测，不再转向寻找复杂解，保持当前方向 powerShot，power=1.0。"
                } else {
                    "8 球排位/闯关只做进攻/走位，不按斯诺克考虑防守；只有 targetLegal=true 且目标袋口是 6 个合法袋口之一时才主动 localAimScan 或 powerShot。若看不清合法性/可能犯规/袋口非法，则保持当前方向 powerShot，不为防守浪费转向时间。"
                }
            )
            appendLine("关键视觉依据：本地工具会计算目标球进袋线和 ghost ball；预测线只做复盘参考，不作为阻止击球的硬条件。")
            appendLine("重要区分：白球路径本身不是目标球延长线。如果白球路径没有碰到目标球，即使白球方向线指向袋口，也必须认为 cueLineHitsTargetBall=false、targetBallExtensionLineVisible=false、aimLineStatus=needs_adjustment。")
            appendLine("只有看到白球线穿过/撞到目标球，并且从目标球延伸出的碰撞后预测线进入目标袋口，才允许 cueLineHitsTargetBall=true、targetBallExtensionLineVisible=true、targetLineEntersPocket=true。")
            appendLine("方向控制方法：本地工具会先点目标线，必要时在球桌上做弧形微拖闭环确认；左侧灰色方向条/黄色指示块只作为兜底。因此不要输出 aimDrag 坐标。")
            appendLine("判定错误示例：如果白线远端小白圈在袋口附近，但白线没有穿过目标球，这不是 aligned_to_pocket，而是 needs_adjustment。必须先让白线穿过目标球，再看目标球延长线是否进袋。")
            appendLine("如果延长线还没指向袋口但三点清楚，仍输出 localAimScan；工具只点击一次目标线路点并击球。")
            if (llmSelectShotCandidate) {
                appendLine("临时候选选择模式：由你判断目标球和目标袋口，本地候选/ranker 只记录不拍板。不要只看当前短绿色预测线；先判断目标球实际应该走向哪个袋口，再反推出白球/ghost 应该撞目标球哪一侧。物理关系：目标袋在目标球左上，则 ghost 在目标球右下侧；目标袋在左下，则 ghost 在右上侧；右侧袋口按镜像判断。")
                appendLine("候选物理门槛：白球必须能从 cueBallCenter 直线打到该 ghost/contact 点。若某袋口虽然对应想要的接触侧，但 ghost 在目标球背面、需要反向撞击、或切角接近/超过 85 度，必须拒绝；不要只因为接触点方向看起来对就选它。")
            } else {
                appendLine("如果能看清多个进攻选择，必须输出 shotCandidates 数组，最多 3 个；每个候选包含 targetBall、targetPocket、targetLegal、cueBallCenter、targetBallCenter、targetPocketCenter、pathBlocked。工具会本地计算 ghost ball、切角、遮挡和小模型分数，优先使用本地候选，不再二次询问大模型。")
            }
            if (localAimScan) {
                if (llmSelectShotCandidate) {
                    appendLine("Local geometry aim is ON + 临时 teacher 选择：只要看清可进攻目标、目标袋口和三点坐标，优先 action=localAimScan，让本地执行你选的三点；不要因为中心线看起来进袋就直接 powerShot。")
                } else {
                    appendLine("Local geometry aim is ON：当前线按球半径余量已经能进时必须 powerShot，不要改方向；只有没对准但三点清楚时才 localAimScan。")
                }
                appendLine("控制说明：右侧竖条只用于 powerShot 蓄力；方向优先通过目标线点击/桌面弧形微拖闭环调整，左侧灰色方向条/黄色指示块只作为兜底。")
                appendLine("localAimScan 必须给 cueBallCenter{x,y}, targetBallCenter{x,y}, targetPocketCenter{x,y}, pathBlocked=false/true；8_ball_ranked 还必须给 legalGroup 和 targetLegal；所有坐标 0~1000。")
                appendLine(
                    if (challengeMode && stopOnChallengeMiss) {
                        "如果白球到 ghost ball 或目标球到袋口路线中间经过球群/遮挡，必须 pathBlocked=true；当前目标无清晰进袋预测时保持当前方向 powerShot，power=1.0，不要反复转向。"
                    } else {
                        "如果白球到 ghost ball 或目标球到袋口路线中间经过球群/遮挡，必须 pathBlocked=true 并直接 powerShot，不要 localAimScan。"
                    }
                )
                appendLine(
                    if (challengeMode && stopOnChallengeMiss) {
                        "三点不确定或当前目标没有一杆进预测时直接 powerShot，power=1.0；只有非我方回合、球在动、结算页才 wait/finish。"
                    } else {
                        "三点不确定或没有好球时直接 powerShot，只有非我方回合才 wait。"
                    }
                )
            } else {
                appendLine("未启用本地几何瞄准时，才允许输出 aimDrag/aimAndShot。")
            }
            if (strictAimConfirmation && !localAimScan) {
                appendLine("严格确认已开启：调方向和击球必须分两步。需要调整时只输出 aimDrag；只有当前截图同时满足 cueLineHitsTargetBall=true、targetBallExtensionLineVisible=true、targetLineEntersPocket=true，且 aimLineStatus=aligned_to_pocket，才输出 powerShot。不要输出 aimAndShot。")
                appendLine("aligned_to_pocket 不要求像素级完美：只要目标球延长线经过目标袋口开口区域或明显会进袋，就应认为已对齐并 powerShot。")
            } else if (strictAimConfirmation && localAimScan) {
                appendLine("严格确认开启但本地几何瞄准优先：VLM 不做慢速确认；工具点击目标线点后立即击球。")
            }
            appendLine("输出方向动作时必须附加 targetBall、targetPocket、cueBallCenter、targetBallCenter、targetPocketCenter、pathBlocked。")
            if (!localAimScan) {
                appendLine("不要连续重复相同 aimDrag 坐标；如果上一次拖动后延长线变化不明显，要换方向或加大拖动幅度。")
                appendLine("aimDrag 坐标格式：target.fromX/fromY 是拖动起点，target.toX/toY 是拖动终点，均为 0~1000。")
            }
        } else {
            appendLine("未允许方向控制：不要输出 aimDrag/aimAndShot，只在可击球时输出 powerShot。")
        }
        if (enableSpinControl) {
            appendLine("已允许杆法控制：可在确有必要时用 setSpin 或在 aimAndShot 中给 spin=high/low/left/right/center。")
        } else {
            appendLine("未允许杆法控制：不要点击左侧旋转面板，不要输出 setSpin，spin 只能省略或 center。")
        }
        appendLine("powerShot 不要输出坐标；可输出 power=0.2~1.0。清晰近距离/直线球用 0.45~0.60，普通球 0.60~0.76，长距离或需要更多动能 0.76~0.88；只有开球或完全不确定 fallback 才用 1.0，避免白球跟进或反弹进洞。")
        if (!highlightPlaybook.isNullOrBlank()) {
            appendLine()
            appendLine("已启用离线高光短手册。它用于识别高光机会；只有对应开关已启用时才允许执行方向/杆法：")
            appendLine(highlightPlaybook)
            appendLine("如果当前截图像某个高光技能，请在 JSON 里附加 highlightSkill 和 shouldUseSkill；不确定则 shouldUseSkill=false。")
        }
        if (recentSteps.isNotEmpty()) {
            appendLine("最近动作摘要：")
            recentSteps.takeLast(4).forEach { item ->
                appendLine("- step=${item["step"]}, action=${item["action"]}, status=${item["actionStatus"]}, targetBall=${item["targetBall"]}, targetPocket=${item["targetPocket"]}, aimLineStatus=${item["aimLineStatus"]}")
            }
        }
        appendLine("只输出 JSON，不要解释。")
    }

    private fun loadHighlightPlaybook(): String? = try {
        ClawApplication.instance.assets.open(HIGHLIGHT_PLAYBOOK_ASSET).bufferedReader().use { reader ->
            reader.readText().trim().take(1800)
        }
    } catch (e: Exception) {
        Log.w(TAG, "load highlight playbook failed: ${e.message}")
        null
    }

    private fun loadFastShotPolicy(): JsonObject? = try {
        ClawApplication.instance.assets.open(FAST_POLICY_ASSET).bufferedReader().use { reader ->
            JsonParser.parseString(reader.readText()).asJsonObject
        }
    } catch (e: Exception) {
        Log.w(TAG, "load fast shot policy failed: ${e.message}")
        null
    }

    private fun callLlmWithTimeout(
        llmClient: com.apk.claw.android.agent.llm.LlmClient,
        messages: List<ChatMessage>,
        timeoutMs: Long,
    ): com.apk.claw.android.agent.llm.LlmResponse {
        val future = FAST_VLM_TIMEOUT_EXECUTOR.submit(Callable {
            llmClient.chat(messages, emptyList())
        })
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            future.cancel(true)
            throw SocketTimeoutException("LLM call timeout after ${timeoutMs}ms")
        }
    }

    private fun fallbackDecisionAfterLlmTimeout(
        screenshotFile: File?,
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int,
        step: Int,
        hasPreviousShotAttempt: Boolean,
        gameMode: String,
        consecutiveRankedSafetyShots: Int,
        consecutiveLocalSafetyFastShots: Int,
        timeoutMs: Long,
        fastShotPolicy: JsonObject?,
        llmSelectShotCandidate: Boolean,
        challengeMode: Boolean,
        rejectedCandidateIds: Set<String>,
        trainingArenaMode: Boolean,
        singleBallTrainingMode: Boolean,
        trainingLockedTargetBallCenter: ScreenPoint?,
        trainingPendingTargetBallCenter: ScreenPoint?,
        trainingFallbackDirectionRestored: Boolean,
        trainingReplanDirectionRestored: Boolean,
        trainingCueBallTracker: TrainingCueBallStateMath.Tracker,
        trainingFrameContext: TrainingArenaFrameContext?,
    ): JsonObject {
        val file = screenshotFile?.takeIf { it.exists() }
        val bitmap = file?.let { BitmapFactory.decodeFile(it.absolutePath) }
        return try {
            val fastDecision = if (bitmap != null) {
                detectFastTextDecision(service, screenW, screenH, challengeMode)
                    ?: detectLocalGeometryShotDecision(
                        bitmap = bitmap,
                        screenW = screenW,
                        screenH = screenH,
                        step = step,
                        gameMode = gameMode,
                        challengeMode = challengeMode,
                        policy = fastShotPolicy,
                        source = if (llmSelectShotCandidate) {
                            "timeout_llm_candidate_local_geometry"
                        } else {
                            "timeout_local_geometry_candidate"
                        },
                        timeoutMs = timeoutMs,
                        rejectedCandidateIds = rejectedCandidateIds,
                        trainingArenaMode = trainingArenaMode,
                        singleBallTrainingMode = singleBallTrainingMode,
                        trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                        trainingPendingTargetBallCenter = trainingPendingTargetBallCenter,
                        trainingFallbackDirectionRestored = trainingFallbackDirectionRestored,
                        trainingReplanDirectionRestored = trainingReplanDirectionRestored,
                        trainingCueBallTracker = trainingCueBallTracker,
                        trainingFrameContext = trainingFrameContext,
                    )
                    ?: detectFastDecision(
                        service = service,
                        bitmap = bitmap,
                        screenW = screenW,
                        screenH = screenH,
                        step = step,
                        hasPreviousShotAttempt = hasPreviousShotAttempt,
                        gameMode = gameMode,
                        consecutiveRankedSafetyShots = consecutiveRankedSafetyShots,
                        consecutiveLocalSafetyFastShots = consecutiveLocalSafetyFastShots,
                        fastShotPolicy = fastShotPolicy,
                        challengeMode = challengeMode,
                        rejectedCandidateIds = rejectedCandidateIds,
                        trainingArenaMode = trainingArenaMode,
                        singleBallTrainingMode = singleBallTrainingMode,
                        trainingLockedTargetBallCenter = trainingLockedTargetBallCenter,
                        trainingPendingTargetBallCenter = trainingPendingTargetBallCenter,
                        trainingFallbackDirectionRestored = trainingFallbackDirectionRestored,
                        trainingReplanDirectionRestored = trainingReplanDirectionRestored,
                        trainingCueBallTracker = trainingCueBallTracker,
                        trainingFrameContext = trainingFrameContext,
                    )
            } else {
                null
            }
            fastDecision ?: if (bitmap != null && greenTableRatio(bitmap) < 0.18) {
                nonTableTimeoutFallbackDecision(timeoutMs)
            } else {
                conservativeTimeoutFallbackDecision(gameMode, timeoutMs)
            }
        } finally {
            if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun nonTableTimeoutFallbackDecision(timeoutMs: Long): JsonObject = fastDecision(
        screenState = "FAST_VLM_TIMEOUT_NON_TABLE_WAIT",
        action = "wait",
        confidence = 0.20,
        reason = "llm timeout fallback but table is not visible; wait instead of shooting",
    ).apply {
        addProperty("fastDecisionSource", "timeout_non_table_wait")
        addProperty("llmTimeout", true)
        addProperty("llmTimeoutMs", timeoutMs)
    }

    private fun conservativeTimeoutFallbackDecision(gameMode: String, timeoutMs: Long = FAST_VLM_REQUEST_TIMEOUT_MS): JsonObject {
        if (isTrainingArenaGameMode(gameMode)) {
            return fastDecision(
                screenState = "TRAINING_ARENA_TRANSIENT_WAIT",
                action = "wait",
                confidence = 0.90,
                reason = "training local geometry did not confirm a stable target guide; wait instead of firing a blind timeout shot",
            ).apply {
                addProperty("fastDecisionSource", "training_timeout_transient_wait")
                addProperty("llmTimeout", true)
                addProperty("llmTimeoutMs", timeoutMs)
                addProperty("trainingArenaMode", true)
                addProperty("trainingArenaTransientWait", true)
            }
        }
        return fastDecision(
            screenState = if (isSharedPottingGameMode(gameMode)) "FAST_VLM_TIMEOUT_POWER_SHOT" else "FAST_VLM_TIMEOUT_WAIT",
            action = if (isSharedPottingGameMode(gameMode)) "powerShot" else "wait",
            confidence = 0.14,
            reason = if (isSharedPottingGameMode(gameMode)) "local decision fallback; keep current aim and shoot" else "llm timeout fallback; wait and recheck",
        ).apply {
        addProperty("fastDecisionSource", "timeout_fallback")
        addProperty("llmTimeout", true)
        addProperty("llmTimeoutMs", timeoutMs)
        if (isSharedPottingGameMode(gameMode)) {
            addProperty("power", RANKED_UNCLEAR_TARGET_POWER)
            addProperty("rankedUnclearTargetShot", isRankedGameMode(gameMode))
            addProperty("rankedUnclearTargetReason", if (isTrainingArenaGameMode(gameMode)) "training_local_fallback_keep_current_aim_full_power" else "llm_timeout_keep_current_aim_full_power")
            if (isTrainingArenaGameMode(gameMode)) {
                addProperty("trainingKeepCurrentDirectionFullPower", true)
                addProperty("trainingInitialDirectionPreserved", true)
                addProperty("challengeNoClearPotFullPower", true)
            }
            addProperty("legalGroup", "unknown")
            addProperty("targetLegal", isTrainingArenaGameMode(gameMode))
            addProperty("targetBall", "unknown")
            addProperty("targetPocket", "unknown")
            addProperty("aimLineStatus", "timeout_full_power")
            addProperty("cueLineHitsTargetBall", false)
            addProperty("targetBallExtensionLineVisible", false)
            addProperty("targetLineEntersPocket", false)
        }
    }
    }

    private fun fastStartTapFallbackDecision(): JsonObject = JsonObject().apply {
        addProperty("screenState", "START_MATCH_FAST_FALLBACK")
        addProperty("action", "tap")
        addProperty("x", 500)
        addProperty("y", 930)
        addProperty("confidence", 0.35)
        addProperty("reason", "empty first VLM answer; safe bottom start/direct-enter fallback")
    }

    private fun parseDecision(answer: String): JsonObject? {
        val jsonText = extractJsonObject(answer) ?: return null
        return try {
            JsonParser.parseString(jsonText).asJsonObject
        } catch (_: Exception) {
            null
        }
    }

    private fun extractJsonObject(text: String): String? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return text.substring(start, end + 1)
    }

    private fun createSessionDir(): File {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val baseDir = File(ClawApplication.instance.getExternalFilesDir(null), "game_play/super_billiards_master")
        val sessionDir = File(baseDir, timestamp)
        sessionDir.mkdirs()
        return sessionDir
    }

    private fun takeScreenshotWithRetry(
        service: ClawAccessibilityService,
        timeoutMs: Long,
        targetWidth: Int,
    ): Bitmap? {
        val delays = longArrayOf(0L, 250L, 600L, 1000L)
        for ((index, delayMs) in delays.withIndex()) {
            if (delayMs > 0L) Thread.sleep(delayMs)
            val bitmap = service.takeScreenshot(timeoutMs, targetWidth)
            if (bitmap != null) return bitmap
            Log.w(TAG, "takeScreenshot failed attempt=${index + 1}/${delays.size}")
        }
        return null
    }

    private fun saveScreenshot(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
        }
    }

    private fun encodeScreenshot(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun appendRecord(file: File, record: Map<String, Any?>) {
        file.parentFile?.mkdirs()
        FileWriter(file, true).use { writer ->
            writer.append(GSON.toJson(record)).append('\n')
        }
    }

    private fun imageSignature(bitmap: Bitmap): ImageSignature {
        val samples = IntArray(SIGNATURE_GRID_COLUMNS * SIGNATURE_GRID_ROWS)
        var index = 0
        for (row in 0 until SIGNATURE_GRID_ROWS) {
            val y = ((row + 0.5) * bitmap.height / SIGNATURE_GRID_ROWS).roundToInt()
                .coerceIn(0, bitmap.height - 1)
            for (column in 0 until SIGNATURE_GRID_COLUMNS) {
                val x = ((column + 0.5) * bitmap.width / SIGNATURE_GRID_COLUMNS).roundToInt()
                    .coerceIn(0, bitmap.width - 1)
                val pixel = bitmap.getPixel(x, y)
                val gray = (Color.red(pixel) * 0.299 + Color.green(pixel) * 0.587 + Color.blue(pixel) * 0.114).roundToInt()
                samples[index++] = gray
            }
        }
        return ImageSignature(bitmap.width, bitmap.height, samples)
    }

    private fun signatureDifference(before: ImageSignature, after: ImageSignature): Double {
        val count = minOf(before.samples.size, after.samples.size)
        if (count == 0) return 0.0
        var total = 0.0
        for (i in 0 until count) {
            total += kotlin.math.abs(before.samples[i] - after.samples[i]) / 255.0
        }
        return total / count
    }

    private data class CoordinateDebug(
        val value: Int?,
        val mode: String,
    )

    private fun toScreenCoordinateDebug(value: Double?, screenSize: Int, imageSize: Int): CoordinateDebug {
        if (value == null || value.isNaN() || value.isInfinite()) return CoordinateDebug(null, "missing")
        val normalized1000 = value.coerceIn(0.0, 1000.0)
        val raw = normalized1000 * screenSize / COORDINATE_SCALE
        return CoordinateDebug(raw.roundToInt().coerceIn(0, screenSize - 1), "relative_0_1000")
    }

    private fun toScreenCoordinate(value: Double?, screenSize: Int, imageSize: Int): Int? =
        toScreenCoordinateDebug(value, screenSize, imageSize).value

    private fun optionalNumber(params: Map<String, Any>, key: String, defaultValue: Double): Double {
        val value = params[key] ?: return defaultValue
        return when (value) {
            is Number -> value.toDouble()
            else -> value.toString().toDoubleOrNull() ?: defaultValue
        }
    }

    private fun optionalBoolean(params: Map<String, Any>, key: String, defaultValue: Boolean): Boolean {
        val value = params[key] ?: return defaultValue
        return when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            else -> value.toString().equals("true", ignoreCase = true)
        }
    }

    private fun JsonObject.getAsJsonObjectSafe(key: String): JsonObject? = try {
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject
    } catch (_: Exception) {
        null
    }

    private fun JsonObject.readIntField(vararg keys: String): Int? {
        for (key in keys) {
            val value = get(key) ?: continue
            value.asDoubleSafe()?.let { return it.roundToInt() }
            value.asStringSafe()?.trim()?.toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun JsonElement.asDoubleSafe(): Double? = try {
        when {
            isJsonPrimitive && asJsonPrimitive.isNumber -> asDouble
            isJsonPrimitive -> asString.toDoubleOrNull()
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    private fun JsonElement.asStringSafe(): String? = try {
        if (isJsonPrimitive) asString else GSON.toJson(this)
    } catch (_: Exception) {
        null
    }

    private fun JsonElement.asBooleanSafe(): Boolean? = try {
        when {
            isJsonPrimitive && asJsonPrimitive.isBoolean -> asBoolean
            isJsonPrimitive && asJsonPrimitive.isNumber -> asInt != 0
            isJsonPrimitive -> asString.equals("true", ignoreCase = true)
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}
