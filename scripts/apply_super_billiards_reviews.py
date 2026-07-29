"""合并超级台球大师大模型复盘结果到训练样本。

读取 `training_samples.jsonl` 和大模型复盘结果 JSONL，输出
`labeled_training_samples.jsonl`。如果复盘样本是 `post_shot_review`，脚本会把
同一份标签也写回它关联的上一杆实际击球样本（`shot_attempt` 或已执行的
`aim_alignment`），方便后续直接训练小模型。

Usage:
    python scripts/apply_super_billiards_reviews.py <session_dir_or_training_jsonl> <review_results.jsonl>
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from copy import deepcopy
from pathlib import Path
from typing import Any

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8")

FAILURE_REASONS = {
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
}

ANGLE_LABELS = {
    "overcut",
    "undercut",
    "aligned",
    "not_enough_adjustment",
    "too_much_adjustment",
    "unknown",
}

POWER_LABELS = {"too_light", "too_heavy", "good", "unknown"}
STRATEGY_LABELS = {"pot", "position", "safety", "avoid_foul", "wrong_target", "unknown"}
OUTCOMES = {"success", "miss", "foul", "safety_ok", "unknown"}
ISSUE_LABELS = {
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
}
CORRECT_ACTIONS = {"powerShot", "localAimScan", "wait", "tap", "finish", "unknown"}
TRAINABLE_ROLES = {"positive", "negative", "correction", "flow_only", "not_trainable"}
DIRECTION_LABELS = {"keep_current_direction", "aim_required", "aim_unnecessary", "aim_failed", "no_shot", "unknown"}
TARGET_LOCK_LABELS = {"same_target", "switched_target", "no_target", "unknown"}
HARD_NEGATIVE_ISSUES = {"target_lock_broken", "aim_adjustment_skipped", "target_prediction_unconfirmed", "non_target_ball_potted"}

REVIEW_KEYS = {
    "label_status",
    "trainable",
    "outcome",
    "failure_reason",
    "angle_label",
    "power_label",
    "strategy_label",
    "detected_issues",
    "correct_action",
    "correct_power",
    "should_aim",
    "should_keep_current_direction",
    "direction_label",
    "target_lock_label",
    "should_lock_target",
    "aim_adjustment_required_but_skipped",
    "target_prediction_confirmed",
    "best_candidate_id",
    "candidate_rankings",
    "correct_delta_angle_deg",
    "final_angle_error_deg",
    "aim_control_trainable",
    "aim_control_feedback",
    "trainable_role",
    "target_quality",
    "confidence",
    "teacher_notes",
}
SHOT_PRESCRIPTIVE_KEYS = {
    "correct_action",
    "correct_power",
    "should_aim",
    "should_keep_current_direction",
    "direction_label",
    "target_lock_label",
    "should_lock_target",
    "aim_adjustment_required_but_skipped",
    "target_prediction_confirmed",
    "best_candidate_id",
    "candidate_rankings",
    "correct_delta_angle_deg",
    "final_angle_error_deg",
    "aim_control_trainable",
    "aim_control_feedback",
    "target_quality",
}


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="合并超级台球大师大模型复盘标签")
    parser.add_argument("samples", type=Path, help="training_samples.jsonl、单个 session 目录，或包含多个 session 的根目录")
    parser.add_argument("reviews", type=Path, help="大模型复盘结果 JSONL，可为队列项追加 review/llm_output/response 后的文件")
    parser.add_argument("--output", type=Path, default=None, help="输出 JSONL 路径；默认写到样本输入目录 labeled_training_samples.jsonl")
    parser.add_argument("--report", type=Path, default=None, help="合并报告 JSON 路径；默认写到输出旁 review_merge_report.json")
    parser.add_argument("--reviewed-only", action="store_true", help="只输出被复盘标签命中的样本")
    parser.add_argument("--min-confidence", type=float, default=0.0, help="低于该 teacher confidence 的复盘不合并，默认 0")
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


def sample_key(row: dict[str, Any]) -> tuple[str, int, str] | None:
    session_id = row.get("session_id")
    step = row.get("step")
    sample_type = str(row.get("sample_type") or "").strip()
    if session_id is None or step is None:
        return None
    try:
        return str(session_id), int(step), sample_type
    except (TypeError, ValueError):
        return None


def infer_review_key(row: dict[str, Any]) -> tuple[str, int, str] | None:
    direct = sample_key(row)
    if direct:
        return direct
    prompt = row.get("prompt")
    if isinstance(prompt, dict):
        current = prompt.get("current_sample")
        if isinstance(current, dict):
            return sample_key(current)
    current_sample = row.get("current_sample")
    if isinstance(current_sample, dict):
        return sample_key(current_sample)
    return None


def sample_step_key(row: dict[str, Any]) -> tuple[str, int] | None:
    session_id = row.get("session_id")
    step = row.get("step")
    if session_id is None or step is None:
        return None
    try:
        return str(session_id), int(step)
    except (TypeError, ValueError):
        return None


def is_executed_shot_sample(row: dict[str, Any]) -> bool:
    """Return whether a row represents a real cue strike, not an observation."""
    if row.get("sample_type") == "shot_attempt":
        return True
    if row.get("sample_type") != "aim_alignment":
        return False
    execution = row.get("execution") if isinstance(row.get("execution"), dict) else {}
    coordinates = execution.get("coordinates") if isinstance(execution.get("coordinates"), dict) else {}
    return execution.get("performed") is True and isinstance(coordinates.get("shot"), dict)


def find_executed_shot_key(
    samples: list[dict[str, Any]],
    by_key: dict[tuple[str, int, str] | None, int],
    session_id: str,
    step: int,
) -> tuple[str, int, str] | None:
    """Resolve the previous actual strike at a step across legacy and current schemas."""
    for sample_type in ("shot_attempt", "aim_alignment"):
        candidate_key = (session_id, step, sample_type)
        candidate_index = by_key.get(candidate_key)
        if candidate_index is not None and is_executed_shot_sample(samples[candidate_index]):
            return candidate_key
    return None


def linked_previous_step(row: dict[str, Any], sample: dict[str, Any] | None) -> int | None:
    candidates = [
        row.get("previous_shot_step"),
        row.get("linked_previous_shot_step"),
        sample.get("linked_previous_shot_step") if sample else None,
    ]
    prompt = row.get("prompt")
    if isinstance(prompt, dict):
        previous = prompt.get("previous_shot_sample")
        if isinstance(previous, dict):
            candidates.append(previous.get("step"))
    for value in candidates:
        try:
            if value is not None:
                return int(value)
        except (TypeError, ValueError):
            continue
    return None


def parse_json_from_text(text: str) -> dict[str, Any] | None:
    cleaned = text.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned, flags=re.IGNORECASE)
        cleaned = re.sub(r"\s*```$", "", cleaned)
    try:
        parsed = json.loads(cleaned)
        return parsed if isinstance(parsed, dict) else None
    except json.JSONDecodeError:
        pass
    match = re.search(r"\{.*\}", cleaned, flags=re.DOTALL)
    if not match:
        return None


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
        "session_id": row.get("session_id") or fallback_session_id,
        "step": row.get("step"),
        "action_status": action.get("status") if isinstance(action, dict) else None,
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
    try:
        parsed = json.loads(match.group(0))
        return parsed if isinstance(parsed, dict) else None
    except json.JSONDecodeError:
        return None


def contains_review_keys(value: dict[str, Any]) -> bool:
    return bool(REVIEW_KEYS.intersection(value.keys()))


def extract_review_payload(row: dict[str, Any]) -> dict[str, Any] | None:
    for key in ["review", "llm_output", "model_output", "response", "output", "parsed", "result"]:
        value = row.get(key)
        payload = coerce_review_payload(value)
        if payload:
            return payload
    if contains_review_keys(row):
        return row
    return None


def coerce_review_payload(value: Any) -> dict[str, Any] | None:
    if value is None:
        return None
    if isinstance(value, str):
        parsed = parse_json_from_text(value)
        return coerce_review_payload(parsed)
    if not isinstance(value, dict):
        return None
    if contains_review_keys(value):
        return value
    for key in ["review", "labels", "parsed", "result", "content", "text", "output_text"]:
        payload = coerce_review_payload(value.get(key))
        if payload:
            return payload
    choices = value.get("choices")
    if isinstance(choices, list) and choices:
        first = choices[0]
        if isinstance(first, dict):
            message = first.get("message")
            if isinstance(message, dict):
                payload = coerce_review_payload(message.get("content"))
                if payload:
                    return payload
    return None


def normalize_choice(value: Any, allowed: set[str], default: str = "unknown") -> str:
    if value is None:
        return default
    if isinstance(value, list):
        for item in value:
            normalized = normalize_choice(item, allowed, "")
            if normalized:
                return normalized
        return default
    normalized = str(value).strip().lower().replace("-", "_").replace(" ", "_")
    return normalized if normalized in allowed else default


def normalize_bool(value: Any, default: bool = True) -> bool:
    if isinstance(value, bool):
        return value
    if isinstance(value, (int, float)):
        return value != 0
    if isinstance(value, str):
        normalized = value.strip().lower()
        if normalized in {"true", "yes", "y", "1"}:
            return True
        if normalized in {"false", "no", "n", "0"}:
            return False
    return default


def normalize_optional_bool(value: Any) -> bool | None:
    if value is None:
        return None
    if isinstance(value, bool):
        return value
    if isinstance(value, (int, float)):
        return value != 0
    if isinstance(value, str):
        normalized = value.strip().lower()
        if normalized in {"true", "yes", "y", "1"}:
            return True
        if normalized in {"false", "no", "n", "0"}:
            return False
    return None


def normalize_float(value: Any, default: float = 0.0) -> float:
    try:
        return max(0.0, min(1.0, float(value)))
    except (TypeError, ValueError):
        return default


def normalize_optional_float(value: Any) -> float | None:
    if value is None:
        return None
    try:
        return max(0.0, min(1.0, float(value)))
    except (TypeError, ValueError):
        return None


def normalize_optional_number(value: Any) -> float | None:
    if value is None:
        return None
    try:
        number = float(value)
    except (TypeError, ValueError):
        return None
    if number != number or number in {float("inf"), float("-inf")}:
        return None
    return number


def normalize_optional_angle_deg(value: Any) -> float | None:
    number = normalize_optional_number(value)
    if number is None:
        return None
    normalized = ((number + 180.0) % 360.0) - 180.0
    return round(normalized, 4)


def normalize_optional_error_deg(value: Any) -> float | None:
    number = normalize_optional_number(value)
    if number is None:
        return None
    return round(max(0.0, min(180.0, abs(number))), 4)


def normalize_issue_labels(value: Any) -> list[str]:
    if value is None:
        return []
    candidates = value if isinstance(value, list) else [value]
    labels: list[str] = []
    for item in candidates:
        normalized = normalize_choice(item, ISSUE_LABELS, "")
        if normalized and normalized not in labels:
            labels.append(normalized)
    return labels or ["unknown"]


def normalize_action(value: Any) -> str:
    if value is None:
        return "unknown"
    text = str(value).strip()
    aliases = {
        "powershot": "powerShot",
        "power_shot": "powerShot",
        "localaimscan": "localAimScan",
        "local_aim_scan": "localAimScan",
    }
    normalized = aliases.get(text.lower().replace("-", "_").replace(" ", "_"), text)
    return normalized if normalized in CORRECT_ACTIONS else "unknown"


def normalize_candidate_rankings(value: Any) -> list[dict[str, Any]]:
    if not isinstance(value, list):
        return []
    rankings: list[dict[str, Any]] = []
    seen: set[str] = set()
    for index, item in enumerate(value, start=1):
        if not isinstance(item, dict):
            continue
        candidate_id = str(item.get("candidate_id") or item.get("id") or "").strip()
        if not candidate_id or candidate_id in seen:
            continue
        seen.add(candidate_id)
        try:
            rank = max(1, int(item.get("rank") or index))
        except (TypeError, ValueError):
            rank = index
        rankings.append({
            "candidate_id": candidate_id,
            "rank": rank,
            "score": normalize_float(item.get("score"), 0.0),
            "reason": str(item.get("reason") or "").strip()[:200],
        })
    return sorted(rankings, key=lambda row: row["rank"])


def normalize_review(payload: dict[str, Any]) -> dict[str, Any]:
    confidence = normalize_float(payload.get("confidence"), 0.0)
    return {
        "label_status": str(payload.get("label_status") or "reviewed"),
        "trainable": normalize_bool(payload.get("trainable"), True),
        "outcome": normalize_choice(payload.get("outcome"), OUTCOMES),
        "failure_reason": normalize_choice(payload.get("failure_reason"), FAILURE_REASONS),
        "angle_label": normalize_choice(payload.get("angle_label"), ANGLE_LABELS),
        "power_label": normalize_choice(payload.get("power_label"), POWER_LABELS),
        "strategy_label": normalize_choice(payload.get("strategy_label"), STRATEGY_LABELS),
        "detected_issues": normalize_issue_labels(payload.get("detected_issues")),
        "correct_action": normalize_action(payload.get("correct_action")),
        "correct_power": normalize_optional_float(payload.get("correct_power")),
        "should_aim": normalize_bool(payload.get("should_aim"), None),
        "should_keep_current_direction": normalize_bool(payload.get("should_keep_current_direction"), None),
        "direction_label": normalize_choice(payload.get("direction_label"), DIRECTION_LABELS),
        "target_lock_label": normalize_choice(payload.get("target_lock_label"), TARGET_LOCK_LABELS),
        "should_lock_target": normalize_optional_bool(payload.get("should_lock_target")),
        "aim_adjustment_required_but_skipped": normalize_optional_bool(payload.get("aim_adjustment_required_but_skipped")),
        "target_prediction_confirmed": normalize_optional_bool(payload.get("target_prediction_confirmed")),
        "best_candidate_id": str(payload.get("best_candidate_id") or "").strip() or None,
        "candidate_rankings": normalize_candidate_rankings(payload.get("candidate_rankings")),
        "correct_delta_angle_deg": normalize_optional_angle_deg(payload.get("correct_delta_angle_deg")),
        "final_angle_error_deg": normalize_optional_error_deg(payload.get("final_angle_error_deg")),
        "aim_control_trainable": normalize_optional_bool(payload.get("aim_control_trainable")),
        "aim_control_feedback": str(payload.get("aim_control_feedback") or "").strip()[:240],
        "trainable_role": normalize_choice(payload.get("trainable_role"), TRAINABLE_ROLES, "negative"),
        "target_quality": normalize_float(payload.get("target_quality"), 0.0),
        "teacher_confidence": confidence,
        "teacher_notes": str(payload.get("teacher_notes") or "").strip(),
    }


def reconcile_previous_shot_review(
    authoritative_result_review: dict[str, Any],
    direct_shot_review: dict[str, Any] | None,
) -> tuple[dict[str, Any], bool]:
    if not direct_shot_review:
        return authoritative_result_review, False
    reconciled = deepcopy(authoritative_result_review)
    changed = False
    for key in SHOT_PRESCRIPTIVE_KEYS:
        value = direct_shot_review.get(key)
        if value is None or value == "" or value == [] or value == "unknown":
            continue
        if reconciled.get(key) != value:
            reconciled[key] = deepcopy(value)
            changed = True

    result_outcome = str(authoritative_result_review.get("outcome") or "unknown")
    result_failure = str(authoritative_result_review.get("failure_reason") or "unknown")
    if result_outcome == "foul" or result_failure == "foul_risk":
        authoritative_power = normalize_optional_float(authoritative_result_review.get("correct_power"))
        direct_power = normalize_optional_float(direct_shot_review.get("correct_power"))
        safe_power = min(value for value in [authoritative_power, direct_power] if value is not None) if any(
            value is not None for value in [authoritative_power, direct_power]
        ) else None
        if safe_power is not None and reconciled.get("correct_power") != safe_power:
            reconciled["correct_power"] = safe_power
            changed = True

    combined_issues: list[str] = []
    for source in [authoritative_result_review.get("detected_issues"), direct_shot_review.get("detected_issues")]:
        values = source if isinstance(source, list) else [source] if source is not None else []
        for issue in values:
            normalized = normalize_choice(issue, ISSUE_LABELS, "")
            if normalized and normalized not in {"none", "unknown"} and normalized not in combined_issues:
                combined_issues.append(normalized)
    if combined_issues and reconciled.get("detected_issues") != combined_issues:
        reconciled["detected_issues"] = combined_issues
        changed = True

    reconciled["outcome"] = authoritative_result_review.get("outcome")
    reconciled["failure_reason"] = authoritative_result_review.get("failure_reason")
    reconciled["trainable"] = authoritative_result_review.get("trainable")
    reconciled["trainable_role"] = authoritative_result_review.get("trainable_role")
    reconciled["teacher_confidence"] = max(
        float(authoritative_result_review.get("teacher_confidence") or 0.0),
        float(direct_shot_review.get("teacher_confidence") or 0.0),
    )
    return reconciled, changed


def append_issue(review: dict[str, Any], issue: str) -> None:
    issues = review.get("detected_issues")
    if not isinstance(issues, list):
        issues = []
    issues = [item for item in issues if item not in {"none", "unknown"}]
    if issue not in issues:
        issues.append(issue)
    review["detected_issues"] = issues or ["none"]


def remove_issue(review: dict[str, Any], issue: str) -> None:
    issues = review.get("detected_issues")
    if not isinstance(issues, list):
        return
    filtered = [item for item in issues if item != issue]
    review["detected_issues"] = filtered or ["none"]


def action_status(sample: dict[str, Any]) -> str:
    return str(((sample.get("execution") or {}).get("status")) or "").strip().lower()


def action_detail(sample: dict[str, Any]) -> str:
    return str(((sample.get("execution") or {}).get("detail")) or "").strip().lower()


def coordinates(sample: dict[str, Any]) -> dict[str, Any]:
    value = (sample.get("execution") or {}).get("coordinates")
    return value if isinstance(value, dict) else {}


def confirmation_value(sample: dict[str, Any], key: str) -> Any:
    confirmation = coordinates(sample).get("confirmation")
    if isinstance(confirmation, dict):
        return confirmation.get(key)
    return None


def feature_value(sample: dict[str, Any], key: str) -> Any:
    features = sample.get("features")
    return features.get(key) if isinstance(features, dict) else None


def source_trajectory_context(source: dict[str, Any] | None, sample: dict[str, Any]) -> dict[str, Any]:
    if not isinstance(source, dict):
        return {}
    prompt = source.get("prompt")
    if not isinstance(prompt, dict):
        return {}
    sample_session = str(sample.get("session_id") or "")
    try:
        sample_step = int(sample.get("step"))
    except (TypeError, ValueError):
        sample_step = None
    for key in ["current_sample", "previous_shot_sample"]:
        candidate = prompt.get(key)
        if not isinstance(candidate, dict):
            continue
        context = candidate.get("trajectory_context")
        if not isinstance(context, dict):
            continue
        context_session = str(candidate.get("session_id") or context.get("session_id") or "")
        try:
            context_step = int(candidate.get("step") if candidate.get("step") is not None else context.get("step"))
        except (TypeError, ValueError):
            context_step = None
        if context_session == sample_session and context_step == sample_step:
            return context
    return {}


def local_geometry_candidate_switched(sample: dict[str, Any], context: dict[str, Any] | None = None) -> bool:
    features = sample.get("features") if isinstance(sample.get("features"), dict) else {}
    decision = sample.get("vlm_decision") if isinstance(sample.get("vlm_decision"), dict) else {}
    context = context if isinstance(context, dict) else {}
    for source in [features, decision, context]:
        value = source.get("local_geometry_candidate_switched")
        if value is None:
            value = source.get("candidate_switched")
        if value is True:
            return True
        if isinstance(value, str) and value.strip().lower() == "true":
            return True
    observed = str(features.get("local_geometry_observed_best_candidate_id") or context.get("observed_best_candidate_id") or "").strip()
    executable = str(features.get("local_geometry_executable_candidate_id") or context.get("executable_candidate_id") or "").strip()
    selected = str(features.get("selected_shot_candidate_id") or context.get("selected_shot_candidate_id") or "").strip()
    if observed and selected and observed != selected:
        return True
    if observed and executable and observed != executable:
        return True
    return False


def selected_candidate_requires_aim(sample: dict[str, Any]) -> bool:
    selected = feature_value(sample, "selected_shot_candidate")
    if isinstance(selected, dict):
        value = selected.get("currentLinePottable") if "currentLinePottable" in selected else selected.get("current_line_pottable")
        if value is False:
            return True
        if isinstance(value, str) and value.strip().lower() == "false":
            return True
    return feature_value(sample, "should_aim_candidate") is True


def is_power_shot_without_aim(sample: dict[str, Any]) -> bool:
    action = str(((sample.get("vlm_decision") or {}).get("action")) or "").strip().lower().replace("_", "")
    status = action_status(sample)
    return action == "powershot" or status == "power_shot_success"


def geometry_aim_was_attempted(sample: dict[str, Any]) -> bool:
    action = str(((sample.get("vlm_decision") or {}).get("action")) or "").strip().lower().replace("_", "")
    status = action_status(sample)
    return action == "localaimscan" or status.startswith("geometry_aim")


def challenge_no_clear_full_power(sample: dict[str, Any]) -> bool:
    return feature_value(sample, "challenge_no_clear_pot_full_power") is True


def promote_to_correction(review: dict[str, Any]) -> None:
    if review.get("trainable_role") in {None, "positive", "flow_only", "not_trainable"}:
        review["trainable_role"] = "correction"
    review["trainable"] = True


def augment_review_with_sample_context(
    sample: dict[str, Any],
    review: dict[str, Any],
    source: dict[str, Any] | None = None,
    context: dict[str, Any] | None = None,
) -> dict[str, Any]:
    corrected = dict(review)
    issues = set(corrected.get("detected_issues") or [])
    status = action_status(sample)
    detail = action_detail(sample)
    target_pot_path_confirmed = confirmation_value(sample, "targetPotPathConfirmed")
    context = context if isinstance(context, dict) and context else source_trajectory_context(source, sample)

    selected_candidate_id = str(feature_value(sample, "selected_shot_candidate_id") or context.get("selected_shot_candidate_id") or "").strip()
    observed_candidate_id = str(feature_value(sample, "local_geometry_observed_best_candidate_id") or context.get("observed_best_candidate_id") or "").strip()
    executable_candidate_id = str(feature_value(sample, "local_geometry_executable_candidate_id") or context.get("executable_candidate_id") or "").strip()
    sample_has_selected_candidate = bool(selected_candidate_id)
    sample_switched = local_geometry_candidate_switched(sample, context)
    sample_confirmed_same_candidate = bool(
        selected_candidate_id and
        (not observed_candidate_id or observed_candidate_id == selected_candidate_id) and
        (not executable_candidate_id or executable_candidate_id == selected_candidate_id)
    )
    if sample_switched:
        append_issue(corrected, "target_lock_broken")
        corrected["target_lock_label"] = "switched_target"
        corrected["should_lock_target"] = True
        promote_to_correction(corrected)
    elif sample_confirmed_same_candidate:
        remove_issue(corrected, "target_lock_broken")
        if corrected.get("target_lock_label") == "switched_target":
            corrected["target_lock_label"] = "same_target"

    if "unconfirmed" in status or "target_path_unconfirmed" in detail or target_pot_path_confirmed is False:
        append_issue(corrected, "target_prediction_unconfirmed")
        corrected["target_prediction_confirmed"] = False
        if corrected.get("direction_label") == "keep_current_direction":
            corrected["direction_label"] = "aim_failed"
        promote_to_correction(corrected)
    elif target_pot_path_confirmed is True:
        remove_issue(corrected, "target_prediction_unconfirmed")
        corrected["target_prediction_confirmed"] = True

    aim_required_but_skipped = corrected.get("aim_adjustment_required_but_skipped") is True
    if geometry_aim_was_attempted(sample):
        remove_issue(corrected, "aim_adjustment_skipped")
        aim_required_but_skipped = False
        corrected["aim_adjustment_required_but_skipped"] = False
    issues = set(corrected.get("detected_issues") or [])
    if (
        selected_candidate_requires_aim(sample)
        and is_power_shot_without_aim(sample)
        and not challenge_no_clear_full_power(sample)
    ):
        aim_required_but_skipped = True
    if aim_required_but_skipped or "aim_adjustment_skipped" in issues:
        append_issue(corrected, "aim_adjustment_skipped")
        corrected["aim_adjustment_required_but_skipped"] = True
        corrected["should_aim"] = True
        corrected["should_keep_current_direction"] = False
        corrected["direction_label"] = "aim_required"
        promote_to_correction(corrected)

    if corrected.get("target_lock_label") in {None, "unknown"}:
        selected_id = str(feature_value(sample, "selected_shot_candidate_id") or "").strip()
        corrected["target_lock_label"] = "same_target" if selected_id else "no_target"
    if corrected.get("should_lock_target") is None and corrected.get("target_lock_label") in {"same_target", "switched_target"}:
        corrected["should_lock_target"] = True
    if HARD_NEGATIVE_ISSUES.intersection(set(corrected.get("detected_issues") or [])):
        promote_to_correction(corrected)
    return corrected


def merge_review_into_sample(
    sample: dict[str, Any],
    review: dict[str, Any],
    source: dict[str, Any],
    applied_role: str,
) -> dict[str, Any]:
    merged = deepcopy(sample)
    labels = dict(merged.get("labels") or {})
    previous_labels = dict(labels)
    labels.update({key: value for key, value in review.items() if value is not None})
    previous_issues = previous_labels.get("detected_issues")
    current_issues = labels.get("detected_issues")
    combined_issues: list[str] = []
    for issue in (
        (previous_issues if isinstance(previous_issues, list) else [previous_issues] if previous_issues is not None else []) +
        (current_issues if isinstance(current_issues, list) else [current_issues] if current_issues is not None else [])
    ):
        normalized_issue = normalize_choice(issue, ISSUE_LABELS, "")
        if normalized_issue and normalized_issue not in {"none", "unknown"} and normalized_issue not in combined_issues:
            combined_issues.append(normalized_issue)
    if combined_issues:
        labels["detected_issues"] = combined_issues
    if previous_labels.get("target_lock_label") == "switched_target" and labels.get("target_lock_label") in {None, "no_target", "unknown", "same_target"}:
        labels["target_lock_label"] = "switched_target"
        labels["should_lock_target"] = True
    if previous_labels.get("target_prediction_confirmed") is False:
        labels["target_prediction_confirmed"] = False
    if previous_labels.get("aim_adjustment_required_but_skipped") is True:
        labels["aim_adjustment_required_but_skipped"] = True
    previous_direction = previous_labels.get("direction_label")
    if previous_direction in {"aim_required", "aim_failed"} and labels.get("direction_label") in {None, "unknown", "no_shot", "keep_current_direction"}:
        labels["direction_label"] = previous_direction
    if HARD_NEGATIVE_ISSUES.intersection(set(labels.get("detected_issues") or [])) and is_executed_shot_sample(sample):
        if labels.get("trainable_role") in {None, "positive", "flow_only", "not_trainable"}:
            labels["trainable_role"] = "correction"
        labels["trainable"] = True
    labels["review_source_file"] = source.get("_source_file")
    labels["review_source_line"] = source.get("_source_line")
    labels["review_source_step"] = source.get("step")
    labels["review_applied_role"] = applied_role
    merged["labels"] = labels
    merged["label_status"] = review.get("label_status") or "reviewed"
    merged["needs_llm_review"] = False
    merged["llm_review"] = {
        "source_file": source.get("_source_file"),
        "source_line": source.get("_source_line"),
        "source_step": source.get("step"),
        "applied_role": applied_role,
        "teacher_confidence": review.get("teacher_confidence"),
    }
    return merged


def merge_hard_labels_into_sample(
    sample: dict[str, Any],
    review: dict[str, Any],
    source: dict[str, Any],
) -> dict[str, Any]:
    hard_issues = HARD_NEGATIVE_ISSUES.intersection(set(review.get("detected_issues") or []))
    if not hard_issues or not is_executed_shot_sample(sample):
        return sample
    merged = deepcopy(sample)
    labels = dict(merged.get("labels") or {})
    combined_issues: list[str] = []
    existing_issues = labels.get("detected_issues")
    review_issues = review.get("detected_issues")
    for issue in (
        (existing_issues if isinstance(existing_issues, list) else [existing_issues] if existing_issues is not None else []) +
        (review_issues if isinstance(review_issues, list) else [review_issues] if review_issues is not None else [])
    ):
        normalized_issue = normalize_choice(issue, ISSUE_LABELS, "")
        if normalized_issue and normalized_issue not in {"none", "unknown"} and normalized_issue not in combined_issues:
            combined_issues.append(normalized_issue)
    labels["detected_issues"] = combined_issues
    for key in [
        "target_lock_label",
        "should_lock_target",
        "aim_adjustment_required_but_skipped",
        "target_prediction_confirmed",
        "should_aim",
        "should_keep_current_direction",
        "direction_label",
        "correct_action",
        "correct_power",
        "correct_delta_angle_deg",
        "final_angle_error_deg",
        "aim_control_trainable",
        "aim_control_feedback",
        "target_quality",
    ]:
        value = review.get(key)
        if value is not None:
            labels[key] = value
    if labels.get("target_lock_label") == "switched_target":
        labels["should_lock_target"] = True
    if "target_prediction_unconfirmed" in combined_issues:
        labels["target_prediction_confirmed"] = False
    if "aim_adjustment_skipped" in combined_issues:
        labels["aim_adjustment_required_but_skipped"] = True
        labels["should_aim"] = True
        labels["should_keep_current_direction"] = False
    if labels.get("trainable_role") in {None, "positive", "flow_only", "not_trainable"}:
        labels["trainable_role"] = "correction"
    labels["trainable"] = True
    labels["hard_review_source_step"] = source.get("step")
    labels["hard_review_applied_role"] = "current_shot_hard_label_final"
    merged["labels"] = labels
    merged["label_status"] = "reviewed"
    merged["needs_llm_review"] = False
    return merged


def authoritative_challenge_review(sample: dict[str, Any], review: dict[str, Any]) -> dict[str, Any]:
    if str(sample.get("sample_type") or "") != "post_shot_review":
        return review
    features = sample.get("features") if isinstance(sample.get("features"), dict) else {}
    feature_outcome = str(features.get("challenge_prior_shot_training_outcome") or "").strip()
    potted = normalize_optional_float(features.get("challenge_prior_shot_object_balls_potted"))
    issues = set(review.get("detected_issues") or [])
    outcome = ""
    if "non_target_ball_potted" in issues:
        outcome = "miss"
    elif feature_outcome in {"miss", "foul"}:
        outcome = feature_outcome
    elif potted is not None and potted <= 0:
        outcome = "miss"
    if outcome not in {"miss", "foul"}:
        return review
    corrected = dict(review)
    corrected["outcome"] = outcome
    if outcome != "success" and corrected.get("trainable_role") == "positive":
        corrected["trainable_role"] = "correction"
    note = "negative-only override: zero pots or confirmed non-target pot cannot be labeled as target success"
    corrected["teacher_notes"] = ((corrected.get("teacher_notes") or "") + " " + note).strip()
    return corrected


def default_output_path(samples_input: Path, explicit: Path | None) -> Path:
    if explicit:
        return explicit.resolve()
    path = samples_input.resolve()
    if path.is_file():
        return path.with_name("labeled_training_samples.jsonl")
    return path / "labeled_training_samples.jsonl"


def write_jsonl(path: Path, rows: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="\n") as handle:
        for row in rows:
            clean = {key: value for key, value in row.items() if not key.startswith("_source_")}
            handle.write(json.dumps(clean, ensure_ascii=False, separators=(",", ":")))
            handle.write("\n")


def write_report(path: Path, report: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def main() -> int:
    args = parse_args()
    sample_files = find_training_files(args.samples)
    if not sample_files:
        print(f"未找到 training_samples.jsonl: {args.samples}", file=sys.stderr)
        return 1
    if not args.reviews.exists():
        print(f"复盘结果文件不存在: {args.reviews}", file=sys.stderr)
        return 1

    samples: list[dict[str, Any]] = []
    for file in sample_files:
        samples.extend(read_jsonl(file))
    reviews = read_jsonl(args.reviews)
    trajectory_contexts = load_trajectory_contexts(sample_files)

    by_key = {sample_key(sample): index for index, sample in enumerate(samples) if sample_key(sample)}
    merged_samples = [deepcopy(sample) for sample in samples]

    applied = 0
    skipped_low_confidence = 0
    skipped_unmatched = 0
    skipped_no_payload = 0
    applied_previous = 0
    reconciled_previous = 0
    authoritative_previous_reviews: dict[tuple[str, int, str], tuple[dict[str, Any], dict[str, Any]]] = {}
    direct_shot_reviews: dict[tuple[str, int, str], tuple[dict[str, Any], dict[str, Any]]] = {}
    current_shot_hard_reviews: dict[tuple[str, int, str], tuple[dict[str, Any], dict[str, Any]]] = {}

    for row in reviews:
        payload = extract_review_payload(row)
        if not payload:
            skipped_no_payload += 1
            continue
        review = normalize_review(payload)
        if float(review.get("teacher_confidence") or 0.0) < args.min_confidence:
            skipped_low_confidence += 1
            continue
        key = infer_review_key(row)
        if key is None or key not in by_key:
            skipped_unmatched += 1
            continue

        sample_index = by_key[key]
        source_sample = samples[sample_index]
        review = authoritative_challenge_review(source_sample, review)
        review = augment_review_with_sample_context(source_sample, review, row, trajectory_contexts.get(sample_step_key(source_sample)))
        if is_executed_shot_sample(source_sample):
            direct_shot_reviews[key] = (deepcopy(review), row)
        if is_executed_shot_sample(source_sample) and HARD_NEGATIVE_ISSUES.intersection(set(review.get("detected_issues") or [])):
            current_shot_hard_reviews[key] = (review, row)
        merged_samples[sample_index] = merge_review_into_sample(merged_samples[sample_index], review, row, "current_sample")
        applied += 1

        sample_type = str(source_sample.get("sample_type") or "")
        previous_step = linked_previous_step(row, source_sample)
        if sample_type == "post_shot_review" and previous_step is not None:
            previous_key = find_executed_shot_key(samples, by_key, key[0], previous_step)
            previous_index = by_key.get(previous_key) if previous_key is not None else None
            if previous_index is not None:
                previous_sample = samples[previous_index]
                previous_review = augment_review_with_sample_context(
                    previous_sample,
                    review,
                    row,
                    trajectory_contexts.get(sample_step_key(previous_sample)),
                )
                authoritative_previous_reviews[previous_key] = (previous_review, row)
                merged_samples[previous_index] = merge_review_into_sample(
                    merged_samples[previous_index],
                    previous_review,
                    row,
                    "previous_shot_from_post_review",
                )
                applied_previous += 1

    for previous_key, (review, row) in authoritative_previous_reviews.items():
        previous_index = by_key.get(previous_key)
        if previous_index is not None:
            direct_review = direct_shot_reviews.get(previous_key)
            review, reconciled = reconcile_previous_shot_review(
                review,
                direct_review[0] if direct_review else None,
            )
            reconciled_previous += int(reconciled)
            merged_samples[previous_index] = merge_review_into_sample(
                merged_samples[previous_index],
                review,
                row,
                "previous_shot_from_authoritative_ball_count",
            )

    for hard_key, (review, row) in current_shot_hard_reviews.items():
        sample_index = by_key.get(hard_key)
        if sample_index is not None:
            merged_samples[sample_index] = merge_hard_labels_into_sample(
                merged_samples[sample_index],
                review,
                row,
            )

    output_rows = [sample for sample in merged_samples if not args.reviewed_only or sample.get("label_status") == "reviewed"]
    output = default_output_path(args.samples, args.output)
    report_path = args.report.resolve() if args.report else output.with_name("review_merge_report.json")
    write_jsonl(output, output_rows)
    report = {
        "sample_files": [str(path) for path in sample_files],
        "review_file": str(args.reviews.resolve()),
        "output_file": str(output),
        "samples_read": len(samples),
        "reviews_read": len(reviews),
        "reviews_applied_to_current": applied,
        "reviews_applied_to_previous_shot": applied_previous,
        "previous_shot_reviews_reconciled": reconciled_previous,
        "skipped_no_payload": skipped_no_payload,
        "skipped_unmatched": skipped_unmatched,
        "skipped_low_confidence": skipped_low_confidence,
        "rows_written": len(output_rows),
    }
    write_report(report_path, report)
    print(f"读取训练样本: {len(samples)} 条")
    print(f"读取复盘结果: {len(reviews)} 条")
    print(f"合并当前样本: {applied} 条")
    print(f"回写上一杆: {applied_previous} 条")
    print(f"输出文件: {output}")
    print(f"合并报告: {report_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
