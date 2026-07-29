"""生成超级台球大师训练样本的大模型复盘队列。

读取 `training_samples.jsonl`，筛出需要大模型复盘的调杆/击球/赛后样本，
把上一杆和当前复盘页关联起来，输出可批量喂给 VLM/LLM 的 JSONL 队列。

Usage:
    python scripts/review_super_billiards_samples.py <session_dir_or_training_jsonl>
    python scripts/review_super_billiards_samples.py D:\\...\\super_billiards_master --max-items 50
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8")

FAILURE_REASONS = [
    "overcut",
    "undercut",
    "too_light",
    "too_heavy",
    "wrong_target",
    "wrong_pocket",
    "blocked_path",
    "foul_risk",
    "cue_control_failed",
    "vision_error",
    "strategy_error",
    "unknown",
]

ANGLE_LABELS = ["overcut", "undercut", "aligned", "not_enough_adjustment", "too_much_adjustment", "unknown"]
POWER_LABELS = ["too_light", "too_heavy", "good", "unknown"]
STRATEGY_LABELS = ["pot", "position", "safety", "avoid_foul", "wrong_target", "unknown"]
RANKED_STRATEGY_LABELS = ["pot", "position", "avoid_foul", "wrong_target", "unknown"]
OUTCOME_SCHEMA = "success|miss|foul|safety_ok|unknown"
RANKED_OUTCOME_SCHEMA = "success|miss|foul|unknown"
ISSUE_LABELS = [
    "ranked_should_not_safety",
    "power_too_light",
    "unnecessary_turn",
    "turn_failed_no_pot",
    "missed_start_button",
    "llm_timeout_hurt_timing",
    "fallback_spam",
    "wrong_pocket",
    "wrong_target_or_illegal",
    "cue_control_failed",
    "not_trainable_fallback",
    "target_lock_broken",
    "aim_adjustment_skipped",
    "target_prediction_unconfirmed",
    "non_target_ball_potted",
    "none",
    "unknown",
]
CORRECT_ACTIONS = ["powerShot", "localAimScan", "wait", "tap", "finish", "unknown"]
TRAINABLE_ROLES = ["positive", "negative", "correction", "flow_only", "not_trainable"]
DIRECTION_LABELS = ["keep_current_direction", "aim_required", "aim_unnecessary", "aim_failed", "no_shot", "unknown"]
TARGET_LOCK_LABELS = ["same_target", "switched_target", "no_target", "unknown"]


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="生成超级台球大师训练样本的大模型复盘队列")
    parser.add_argument("input", type=Path, help="training_samples.jsonl、单个 session 目录，或包含多个 session 的根目录")
    parser.add_argument("--output", type=Path, default=None, help="输出 JSONL 路径；默认写到输入目录下 llm_review_queue.jsonl")
    parser.add_argument("--max-items", type=int, default=0, help="最多输出多少条；0 表示不限制")
    parser.add_argument("--include-all", action="store_true", help="不过滤 needs_llm_review，输出所有可复盘样本")
    parser.add_argument("--no-images", action="store_true", help="队列中不附带截图路径")
    parser.add_argument("--prompt-format", choices=["json", "markdown"], default="json", help="prompt 字段格式")
    return parser.parse_args()


def find_training_files(path: Path) -> list[Path]:
    path = path.resolve()
    if path.is_file():
        return [path]
    direct = path / "training_samples.jsonl"
    if direct.exists():
        return [direct]
    return sorted(path.rglob("training_samples.jsonl"))


def read_jsonl(path: Path) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    with path.open("r", encoding="utf-8") as handle:
        for line_number, line in enumerate(handle, 1):
            text = line.strip()
            if not text:
                continue
            try:
                value = json.loads(text)
            except json.JSONDecodeError as exc:
                print(f"跳过无法解析的行: {path}:{line_number}: {exc}", file=sys.stderr)
                continue
            if isinstance(value, dict):
                value["_source_file"] = str(path)
                value["_source_line"] = line_number
                rows.append(value)
    return rows


def should_review(sample: dict[str, Any], include_all: bool) -> bool:
    if include_all:
        return True
    if sample.get("needs_llm_review") is True:
        return True
    sample_type = str(sample.get("sample_type") or "")
    if sample_type == "post_shot_review":
        return True
    if sample_type == "shot_attempt" and is_suspicious_shot(sample):
        return True
    status = str(((sample.get("execution") or {}).get("status")) or "").lower()
    return any(token in status for token in ["failed", "nearest", "blocked", "missing", "not_aligned", "required"])


def nested_get(mapping: dict[str, Any], *keys: str) -> Any:
    current: Any = mapping
    for key in keys:
        if not isinstance(current, dict):
            return None
        current = current.get(key)
    return current


def sample_power(sample: dict[str, Any]) -> float | None:
    candidates = [
        nested_get(sample, "vlm_decision", "power"),
        nested_get(sample, "vlm_decision", "shot_power"),
        nested_get(sample, "vlm_decision", "shotPower"),
        nested_get(sample, "execution", "coordinates", "power"),
        nested_get(sample, "execution", "coordinates", "shot", "power"),
    ]
    for value in candidates:
        try:
            if value is not None:
                return float(value)
        except (TypeError, ValueError):
            continue
    return None


def is_suspicious_shot(sample: dict[str, Any]) -> bool:
    decision = sample.get("vlm_decision") or {}
    features = sample.get("features") or {}
    execution = sample.get("execution") or {}
    action = str(decision.get("action") or "").strip().lower()
    status = str(execution.get("status") or "").strip().lower()
    source = str(decision.get("fast_decision_source") or decision.get("fastDecisionSource") or "").strip().lower()
    latency = execution.get("llm_latency_ms")
    try:
        timeout_like = float(latency) >= 24900
    except (TypeError, ValueError):
        timeout_like = False
    power = sample_power(sample)
    target_legal = decision.get("target_legal")
    unclear_or_fallback = bool(decision.get("ranked_unclear_target_shot")) or bool(decision.get("safety_power_cap"))
    if is_ranked_8_ball(sample) and action in {"powershot", "power_shot"} and power is not None and power < 0.6:
        if target_legal is not True or unclear_or_fallback:
            return True
    if action == "localaimscan" or "geometry_aim" in status:
        return True
    if source in {"timeout_fallback", "local_ranked_repeat_policy", "local_safety_policy"}:
        return True
    if timeout_like:
        return True
    if unclear_or_fallback:
        return True
    if (features.get("shot_category") or "") in {"safety_power_cap", "ranked_unclear_target_shot"}:
        return True
    return False


def review_priority(sample: dict[str, Any]) -> int:
    sample_type = str(sample.get("sample_type") or "")
    status = str(((sample.get("execution") or {}).get("status")) or "").lower()
    confidence = float(((sample.get("vlm_decision") or {}).get("confidence")) or 0.0)
    if sample_type == "post_shot_review":
        return 100
    if sample_type == "shot_attempt" and is_suspicious_shot(sample):
        return 95
    if "failed" in status or "blocked" in status:
        return 90
    if "nearest" in status or "not_aligned" in status:
        return 80
    if confidence < 0.65:
        return 70
    if sample_type == "shot_attempt":
        return 60
    return 40


def sample_key(sample: dict[str, Any]) -> tuple[str, int]:
    return str(sample.get("session_id") or ""), int(sample.get("step") or -1)


def compact_sample(sample: dict[str, Any] | None, trajectory_context: dict[str, Any] | None = None) -> dict[str, Any] | None:
    if not sample:
        return None
    compact = {
        "source_file": sample.get("_source_file"),
        "source_line": sample.get("_source_line"),
        "session_id": sample.get("session_id"),
        "step": sample.get("step"),
        "sample_type": sample.get("sample_type"),
        "game_mode": sample.get("game_mode"),
        "screen": sample.get("screen"),
        "vlm_decision": sample.get("vlm_decision"),
        "features": sample.get("features"),
        "execution": sample.get("execution"),
        "labels": sample.get("labels"),
    }
    if trajectory_context:
        compact["trajectory_context"] = trajectory_context
    return compact


def parse_json_object(value: Any) -> dict[str, Any]:
    if isinstance(value, dict):
        return value
    if not isinstance(value, str) or not value.strip():
        return {}
    try:
        parsed = json.loads(value)
    except json.JSONDecodeError:
        return {}
    return parsed if isinstance(parsed, dict) else {}


def read_confirmation_value(coordinates: Any, key: str) -> Any:
    if not isinstance(coordinates, dict):
        return None
    confirmation = coordinates.get("confirmation")
    if isinstance(confirmation, dict):
        return confirmation.get(key)
    return None


def trajectory_context_from_row(row: dict[str, Any], fallback_session_id: str) -> dict[str, Any]:
    action = row.get("action") if isinstance(row.get("action"), dict) else {}
    coordinates = action.get("coordinates") if isinstance(action, dict) else {}
    raw = parse_json_object(row.get("raw_answer"))
    return {
        "screen_state": row.get("screen_state"),
        "action_name": row.get("action_name"),
        "action_status": action.get("status") if isinstance(action, dict) else None,
        "action_detail": str(action.get("detail") or "")[:500] if isinstance(action, dict) else "",
        "trajectory_target_ball": row.get("target_ball"),
        "trajectory_target_pocket": row.get("target_pocket"),
        "fast_decision_source": (
            row.get("fast_decision_source")
            or (row.get("fast_decision") or {}).get("source")
            or raw.get("fastDecisionSource")
            or raw.get("fast_decision_source")
        ),
        "selected_shot_candidate_id": raw.get("selectedShotCandidateId") or raw.get("selected_shot_candidate_id"),
        "observed_best_candidate_id": raw.get("localGeometryObservedBestCandidateId") or raw.get("local_geometry_observed_best_candidate_id"),
        "executable_candidate_id": raw.get("localGeometryExecutableCandidateId") or raw.get("local_geometry_executable_candidate_id"),
        "candidate_switched": raw.get("localGeometryCandidateSwitched") or raw.get("local_geometry_candidate_switched"),
        "candidate_switch_suppressed": raw.get("localGeometryCandidateSwitchSuppressed") or raw.get("local_geometry_candidate_switch_suppressed"),
        "local_geometry_best_candidate_id": raw.get("localGeometryBestCandidateId") or raw.get("local_geometry_best_candidate_id"),
        "local_geometry_observe_only": raw.get("localGeometryObserveOnly") or raw.get("local_geometry_observe_only"),
        "target_pot_path_confirmed": read_confirmation_value(coordinates, "targetPotPathConfirmed"),
        "aim_confirmation_aligned": read_confirmation_value(coordinates, "aligned"),
        "session_id": row.get("session_id") or fallback_session_id,
        "step": row.get("step"),
    }


def load_trajectory_contexts(files: list[Path]) -> dict[tuple[str, int], dict[str, Any]]:
    contexts: dict[tuple[str, int], dict[str, Any]] = {}
    seen: set[Path] = set()
    for file in files:
        trajectory = file.resolve().parent / "trajectory.jsonl"
        if trajectory in seen or not trajectory.exists():
            continue
        seen.add(trajectory)
        fallback_session_id = trajectory.parent.name
        for line in trajectory.read_text(encoding="utf-8", errors="ignore").splitlines():
            if not line.strip():
                continue
            try:
                row = json.loads(line)
            except json.JSONDecodeError:
                continue
            try:
                step = int(row.get("step"))
            except (TypeError, ValueError):
                continue
            context = trajectory_context_from_row(row, fallback_session_id)
            key = (str(context.get("session_id") or fallback_session_id), step)
            previous = contexts.get(key)
            previous_has_status = bool(previous and previous.get("action_status"))
            current_has_status = bool(context.get("action_status"))
            if previous is None or (current_has_status and not previous_has_status):
                contexts[key] = context
    return contexts


def normalized_game_mode(sample: dict[str, Any] | None) -> str:
    return str((sample or {}).get("game_mode") or "").strip().lower().replace("-", "_").replace(" ", "_")


def is_ranked_8_ball(sample: dict[str, Any] | None) -> bool:
    mode = normalized_game_mode(sample)
    return mode in {"8_ball_ranked", "8ball_ranked", "ranked_8_ball"}


def strategy_labels_for(sample: dict[str, Any] | None) -> list[str]:
    return RANKED_STRATEGY_LABELS if is_ranked_8_ball(sample) else STRATEGY_LABELS


def outcome_schema_for(sample: dict[str, Any] | None) -> str:
    return RANKED_OUTCOME_SCHEMA if is_ranked_8_ball(sample) else OUTCOME_SCHEMA


def mode_guidance_for(sample: dict[str, Any] | None) -> str:
    mode = normalized_game_mode(sample)
    if is_ranked_8_ball(sample):
        return "8 球排位不是斯诺克，不考虑防守/safety；优先进球和走位，只把明显犯规标 avoid_foul/foul_risk。"
    if "snooker" in mode:
        return "斯诺克要额外考虑防守、不犯规和下一杆位置，不要只看是否进球。"
    return "8 球/9 球优先进球和走位；只有斯诺克额外考虑防守。"


def image_paths(*samples: dict[str, Any] | None) -> list[str]:
    paths: list[str] = []
    for sample in samples:
        if not sample:
            continue
        screen = sample.get("screen") or {}
        path = screen.get("screenshot")
        if path and path not in paths:
            paths.append(str(path))
        execution = sample.get("execution") or {}
        coordinates = execution.get("coordinates") or {}
        for key in ["debugOverlay", "bestDebugOverlay"]:
            overlay = coordinates.get(key)
            if overlay and overlay not in paths:
                paths.append(str(overlay))
    return paths


def local_session_dir(sample: dict[str, Any]) -> Path | None:
    source_file = sample.get("_source_file")
    if not source_file:
        return None
    path = Path(str(source_file)).resolve()
    if path.is_file():
        return path.parent
    return path


def local_step_screenshot(sample: dict[str, Any], step: int) -> str | None:
    session_dir = local_session_dir(sample)
    if not session_dir:
        return None
    candidate = session_dir / f"step_{step}.jpg"
    if candidate.exists():
        return str(candidate)
    return None


def review_image_paths(current: dict[str, Any], previous_shot: dict[str, Any] | None) -> list[str]:
    paths = image_paths(previous_shot, current)
    try:
        step = int(current.get("step") or -1)
    except (TypeError, ValueError):
        step = -1
    if step > 0:
        for candidate_step in [step, step + 1, step + 2]:
            path = local_step_screenshot(current, candidate_step)
            if path and path not in paths:
                paths.append(path)
    return paths


def prompt_payload(
    current: dict[str, Any],
    previous_shot: dict[str, Any] | None,
    trajectory_contexts: dict[tuple[str, int], dict[str, Any]] | None = None,
) -> dict[str, Any]:
    strategy_labels = strategy_labels_for(current)
    outcome_schema = outcome_schema_for(current)
    mode_guidance = mode_guidance_for(current)
    trajectory_contexts = trajectory_contexts or {}
    return {
        "role": "你是台球游戏智能体的复盘老师。根据截图路径、VLM 点位、ghost-ball 几何、执行轨迹和赛后状态，给训练标签。",
        "task": f"判断这一杆是否适合训练小模型，并标注失败原因、角度问题、力度问题、策略问题、目标锁定纪律、连续瞄准修正角，以及这杆应该保持当前方向还是必须转向。{mode_guidance}",
        "mode_guidance": mode_guidance,
        "allowed_labels": {
            "failure_reason": FAILURE_REASONS,
            "angle_label": ANGLE_LABELS,
            "power_label": POWER_LABELS,
            "strategy_label": strategy_labels,
            "detected_issues": ISSUE_LABELS,
            "correct_action": CORRECT_ACTIONS,
            "trainable_role": TRAINABLE_ROLES,
            "direction_label": DIRECTION_LABELS,
            "target_lock_label": TARGET_LOCK_LABELS,
        },
        "output_schema": {
            "label_status": "reviewed",
            "trainable": True,
            "outcome": outcome_schema,
            "failure_reason": "one_of_allowed_failure_reasons",
            "angle_label": "one_of_allowed_angle_labels",
            "power_label": "one_of_allowed_power_labels",
            "strategy_label": "one_of_allowed_strategy_labels",
            "target_quality": "0.0_to_1.0",
            "confidence": "0.0_to_1.0",
            "detected_issues": "array_of_allowed_issue_labels",
            "correct_action": "one_of_allowed_correct_actions",
            "correct_power": "0.0_to_1.0_or_null",
            "should_aim": "boolean_or_null",
            "should_keep_current_direction": "boolean_or_null",
            "direction_label": "keep_current_direction|aim_required|aim_unnecessary|aim_failed|no_shot|unknown",
            "target_lock_label": "same_target|switched_target|no_target|unknown",
            "should_lock_target": "boolean_or_null",
            "aim_adjustment_required_but_skipped": "boolean_or_null",
            "target_prediction_confirmed": "boolean_or_null",
            "best_candidate_id": "candidate_id_or_null",
            "candidate_rankings": [{"candidate_id": "string", "rank": 1, "score": "0.0_to_1.0", "reason": "short"}],
            "correct_delta_angle_deg": "-180_to_180_or_null",
            "final_angle_error_deg": "non_negative_degrees_or_null",
            "aim_control_trainable": "boolean_or_null",
            "aim_control_feedback": "short_or_empty",
            "trainable_role": "positive|negative|correction|flow_only|not_trainable",
            "teacher_notes": "简短中文解释，说明为什么这样标",
        },
        "current_sample": compact_sample(current, trajectory_contexts.get(sample_key(current))),
        "previous_shot_sample": compact_sample(previous_shot, trajectory_contexts.get(sample_key(previous_shot)) if previous_shot else None),
    }


def prompt_markdown(
    current: dict[str, Any],
    previous_shot: dict[str, Any] | None,
    trajectory_contexts: dict[tuple[str, int], dict[str, Any]] | None = None,
) -> str:
    payload = prompt_payload(current, previous_shot, trajectory_contexts)
    return "\n".join([
        "你是台球游戏智能体的复盘老师。请只输出 JSON。",
        "",
        "复盘要求：",
        "- 根据截图路径、VLM 点位、ghost-ball 几何、执行轨迹和赛后状态打标签。",
        f"- {payload['mode_guidance']}",
        "- 连续闯关样本如果带 challenge_prior_shot_object_ball_count_before/after 或 challenge_prior_shot_object_balls_potted，球数减少只能证明有球进袋，不能证明选定目标球进袋。必须对照上一杆选定目标球及前后截图：选定目标球消失并进入指定袋口才是 outcome=success/positive；选定目标球仍在而别的球消失，标 non_target_ball_potted，outcome=miss/negative；球数没减少同样是 miss/negative；白球进洞或明显犯规是 foul。",
        "- 必须检查：力度过轻、不必要转向、转向后没进、漏点开始/弹窗、VLM 超时、fallback 连发、排位误用防守。",
        "- 必须明确判断方向决策：当前线能进/够好就 direction_label=keep_current_direction 且 should_keep_current_direction=true；当前线不行但三点清楚才 aim_required；转向后没进或没变线用 aim_failed；明明能直接打却转向用 aim_unnecessary。",
        "- 必须检查目标锁定：如果 trajectory_context 或 features 显示 observed/selected/executable 候选不是同一个目标球/袋口，标 target_lock_broken，target_lock_label=switched_target，should_lock_target=true。",
        "- 选定目标后只评价这个目标的 cue->ghost/contact point 和 target->pocket 预测线；不要因为另一个球看起来更容易就奖励中途换目标。",
        "- 如果 current_sample.features.aim_control_data_chain 存在，优先用其中的归一化三点、cue_to_ghost/target_to_pocket 角、delta_angle_deg、calibration_samples 和 final_angle_error_deg 判断瞄准控制。不要从绝对屏幕点或拖动终点学习方向；只把几何关系映射到 correct_delta_angle_deg，把拖动像素当作校准层证据。",
        "- 如果 current_sample.features.power_result_log 存在，只把它当作力度结果证据：requested_power/executed_power、alignment_confirmed、final_angle_error_deg、target_potted、cue_ball_potted 等先记录不训练、不接管；不要要求模型输出新的力度训练字段。",
        "- 如果本杆应对选定目标调方向但实际没有 localAimScan/geometry_aim，标 aim_adjustment_skipped 和 aim_adjustment_required_but_skipped=true；如果选定目标无任何可确认一杆进洞轨迹，保持当前方向满力打是允许的。",
        "- 如果 line-click/aim 的 confirmation.targetPotPathConfirmed=false 或状态含 unconfirmed，标 target_prediction_unconfirmed，target_prediction_confirmed=false，不要把随机进球当成正样本。",
        "- 如果本杆选定目标球没有进袋、只是碰巧让另一颗球进袋，必须标 non_target_ball_potted；这不是成功样本，也不能训练成正确方向。",
        "- 如果 current_sample.features.shot_candidates 存在，必须按进攻价值排序输出 candidate_rankings，并给 best_candidate_id；候选被本地 reject 或明显犯规时分数低。",
        "- 给出 correct_action/correct_power/should_aim/should_keep_current_direction/direction_label，训练小模型时优先学习纠正后的动作。",
        "- 不确定时使用 unknown，不要编造截图中看不到的信息。",
        "",
        "允许标签：",
        json.dumps(payload["allowed_labels"], ensure_ascii=False, indent=2),
        "",
        "输出 JSON schema：",
        json.dumps(payload["output_schema"], ensure_ascii=False, indent=2),
        "",
        "当前样本：",
        json.dumps(payload["current_sample"], ensure_ascii=False, indent=2),
        "",
        "关联上一杆：",
        json.dumps(payload["previous_shot_sample"], ensure_ascii=False, indent=2),
    ])


def output_path_for(input_path: Path, explicit: Path | None) -> Path:
    if explicit:
        return explicit.resolve()
    path = input_path.resolve()
    if path.is_file():
        return path.with_name("llm_review_queue.jsonl")
    return path / "llm_review_queue.jsonl"


def build_queue(files: list[Path], include_all: bool, include_images: bool, prompt_format: str) -> list[dict[str, Any]]:
    all_samples: list[dict[str, Any]] = []
    for file in files:
        all_samples.extend(read_jsonl(file))

    by_key = {sample_key(sample): sample for sample in all_samples}
    trajectory_contexts = load_trajectory_contexts(files)
    queue: list[dict[str, Any]] = []

    for sample in all_samples:
        if not should_review(sample, include_all):
            continue
        session_id = str(sample.get("session_id") or "")
        linked_step = sample.get("linked_previous_shot_step")
        previous_shot = None
        if isinstance(linked_step, int):
            previous_shot = by_key.get((session_id, linked_step))
        elif isinstance(linked_step, float):
            previous_shot = by_key.get((session_id, int(linked_step)))

        prompt: Any
        if prompt_format == "markdown":
            prompt = prompt_markdown(sample, previous_shot, trajectory_contexts)
        else:
            prompt = prompt_payload(sample, previous_shot, trajectory_contexts)
        strategy_labels = strategy_labels_for(sample)
        outcome_schema = outcome_schema_for(sample)

        item = {
            "schema_version": 1,
            "queue_type": "super_billiards_llm_review",
            "priority": review_priority(sample),
            "source_file": sample.get("_source_file"),
            "source_line": sample.get("_source_line"),
            "session_id": sample.get("session_id"),
            "step": sample.get("step"),
            "sample_type": sample.get("sample_type"),
            "game_mode": sample.get("game_mode"),
            "previous_shot_step": previous_shot.get("step") if previous_shot else None,
            "image_paths": [] if not include_images else review_image_paths(sample, previous_shot),
            "prompt" if prompt_format == "json" else "prompt_markdown": prompt,
            "expected_output" : {
                "label_status": "reviewed",
                "trainable": "boolean",
                "outcome": outcome_schema,
                "failure_reason": FAILURE_REASONS,
                "angle_label": ANGLE_LABELS,
                "power_label": POWER_LABELS,
                "strategy_label": strategy_labels,
                "detected_issues": ISSUE_LABELS,
                "correct_action": CORRECT_ACTIONS,
                "correct_power": "0.0_to_1.0_or_null",
                "should_aim": "boolean_or_null",
                "should_keep_current_direction": "boolean_or_null",
                "direction_label": DIRECTION_LABELS,
                "target_lock_label": TARGET_LOCK_LABELS,
                "should_lock_target": "boolean_or_null",
                "aim_adjustment_required_but_skipped": "boolean_or_null",
                "target_prediction_confirmed": "boolean_or_null",
                "best_candidate_id": "candidate_id_or_null",
                "candidate_rankings": "array_of_{candidate_id,rank,score,reason}",
                "correct_delta_angle_deg": "-180_to_180_or_null",
                "final_angle_error_deg": "non_negative_degrees_or_null",
                "aim_control_trainable": "boolean_or_null",
                "aim_control_feedback": "string",
                "trainable_role": TRAINABLE_ROLES,
                "target_quality": "0.0_to_1.0",
                "confidence": "0.0_to_1.0",
                "teacher_notes": "string",
            },
        }
        queue.append(item)

    queue.sort(key=lambda item: (-int(item["priority"]), str(item.get("session_id") or ""), int(item.get("step") or 0)))
    return queue


def write_jsonl(path: Path, rows: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="\n") as handle:
        for row in rows:
            handle.write(json.dumps(row, ensure_ascii=False, separators=(",", ":")))
            handle.write("\n")


def main() -> int:
    args = parse_args()
    files = find_training_files(args.input)
    if not files:
        print(f"未找到 training_samples.jsonl: {args.input}", file=sys.stderr)
        return 1

    queue = build_queue(
        files=files,
        include_all=args.include_all,
        include_images=not args.no_images,
        prompt_format=args.prompt_format,
    )
    if args.max_items > 0:
        queue = queue[: args.max_items]

    output = output_path_for(args.input, args.output)
    write_jsonl(output, queue)
    print(f"读取训练文件: {len(files)} 个")
    print(f"生成复盘队列: {len(queue)} 条")
    print(f"输出文件: {output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
