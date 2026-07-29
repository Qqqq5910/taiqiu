"""Distill teacher-reviewed billiards samples into a tiny fast policy.

The output is a JSON model that can be inspected, versioned, and later embedded
into the Android tool as a cheap pre-filter before asking the VLM.

Usage:
    python scripts/train_super_billiards_fast_policy.py \
        work/super_billiards_dataset/trainable_shots.jsonl \
        --output work/super_billiards_dataset/fast_policy.json
"""

from __future__ import annotations

import argparse
import json
import math
import statistics
import sys
from collections import Counter, defaultdict
from pathlib import Path
from typing import Any

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")

GOOD_OUTCOMES = {"success"}
CONTEXTUAL_GOOD_OUTCOMES = {"safety_ok"}
BAD_OUTCOMES = {"miss", "foul"}
HARD_NEGATIVE_ISSUES = {"target_lock_broken", "aim_adjustment_skipped", "target_prediction_unconfirmed"}
VALID_POCKETS = {
    "top_left",
    "top_middle",
    "top_right",
    "bottom_left",
    "bottom_middle",
    "bottom_right",
}
DIRECTION_CLASSES = ["keep_current_direction", "aim_required"]
CANDIDATE_LOCAL_SCORE_WEIGHT = 0.85
CANDIDATE_MODEL_SCORE_WEIGHT = 0.15
RUNTIME_GEOMETRY_MIN_LOCAL_SCORE = 0.62
RUNTIME_GEOMETRY_MAX_CUT_ANGLE_DEG = 26.0
AIM_CONTROL_FEATURE_SPACE = [
    "aim_to_ghost_error_deg",
    "target_prediction_error_deg",
    "target_prediction_available",
    "cue_to_target_angle_deg",
    "target_to_pocket_angle_deg",
    "signed_cut_angle_deg",
    "cut_angle_deg",
    "cue_target_distance_norm",
    "cue_ghost_distance_norm",
    "target_pocket_distance_norm",
    "cue_target_to_target_pocket_ratio",
    "cue_ghost_to_target_pocket_ratio",
]
AIM_CONTROL_FEATURE_WEIGHTS = {
    "aim_to_ghost_error_deg": 2.0,
    "target_prediction_error_deg": 1.4,
    "target_prediction_available": 0.25,
    "cue_to_target_angle_deg": 1.0,
    "target_to_pocket_angle_deg": 1.0,
    "signed_cut_angle_deg": 1.2,
    "cut_angle_deg": 0.8,
    "cue_target_distance_norm": 0.7,
    "cue_ghost_distance_norm": 0.8,
    "target_pocket_distance_norm": 0.7,
    "cue_target_to_target_pocket_ratio": 0.5,
    "cue_ghost_to_target_pocket_ratio": 0.5,
}
TRAINING_TARGETED_POWER_FEATURE_SPACE = [
    "cut_angle_deg",
    "cue_ghost_distance_norm",
    "target_pocket_distance_norm",
    "cue_ghost_to_target_pocket_ratio",
]
TRAINING_TARGETED_POWER_FEATURE_WEIGHTS = {
    "cut_angle_deg": 1.2,
    "cue_ghost_distance_norm": 1.0,
    "target_pocket_distance_norm": 1.0,
    "cue_ghost_to_target_pocket_ratio": 0.6,
}


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Train a tiny fast policy from reviewed Super Billiards samples")
    parser.add_argument("input", type=Path, help="trainable_shots.jsonl")
    parser.add_argument("--output", type=Path, default=Path("work/super_billiards_dataset/fast_policy.json"))
    parser.add_argument("--min-confidence", type=float, default=0.55, help="teacher confidence floor")
    return parser.parse_args()


def load_rows(path: Path, min_confidence: float) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        row = json.loads(line)
        labels = row.get("labels") or {}
        outcome = labels.get("outcome")
        confidence = labels.get("teacher_confidence")
        if outcome not in GOOD_OUTCOMES | CONTEXTUAL_GOOD_OUTCOMES | BAD_OUTCOMES:
            continue
        if isinstance(confidence, (int, float)) and confidence < min_confidence:
            continue
        rows.append(row)
    return rows


def bucket_power(value: Any) -> str:
    try:
        power = float(value)
    except (TypeError, ValueError):
        return "unknown"
    if power < 0.34:
        return "very_light"
    if power < 0.50:
        return "light"
    if power < 0.70:
        return "medium"
    if power < 0.88:
        return "strong"
    return "full"


def normalize_text(value: Any) -> str:
    text = str(value or "unknown").strip().lower().replace("-", "_").replace(" ", "_")
    return text or "unknown"


def nested_get(mapping: dict[str, Any], *keys: str) -> Any:
    current: Any = mapping
    for key in keys:
        if not isinstance(current, dict):
            return None
        current = current.get(key)
    return current


def normalized_game_mode(row: dict[str, Any]) -> str:
    return str(row.get("game_mode") or "").strip().lower().replace("-", "_").replace(" ", "_")


def is_ranked_8_ball(row: dict[str, Any]) -> bool:
    return normalized_game_mode(row) in {"8_ball_ranked", "8ball_ranked", "ranked_8_ball"}


def is_training_arena(row: dict[str, Any]) -> bool:
    return normalized_game_mode(row) in {
        "8_ball_training_arena",
        "8ball_training_arena",
        "training_arena",
        "challenge",
        "challenge_mode",
    }


def shot_power(row: dict[str, Any]) -> Any:
    coordinates = nested_get(row, "execution", "coordinates") or {}
    direct = coordinates.get("power")
    if direct is not None:
        return direct
    shot = coordinates.get("shot") if isinstance(coordinates, dict) else None
    if isinstance(shot, dict):
        return shot.get("power")
    return None


def is_valid_pocket(value: Any) -> str:
    pocket = normalize_text(value)
    if pocket in VALID_POCKETS:
        return "true"
    if pocket in {"unknown", "none", "null", "uncertain"}:
        return "unknown"
    return "false"


def bool_feature(value: Any) -> str:
    if isinstance(value, bool):
        return str(value).lower()
    text = normalize_text(value)
    if text in {"true", "false"}:
        return text
    if text in {"none", "null", "unknown", "missing"}:
        return "none"
    return text


def geometry_text(features: dict[str, Any], key: str) -> str:
    value = features.get(key)
    if value is None:
        return "unknown"
    return normalize_text(value)


def first_present(mapping: dict[str, Any], *keys: str) -> Any:
    for key in keys:
        if key in mapping and mapping[key] is not None:
            return mapping[key]
    return None


def as_float(value: Any) -> float | None:
    try:
        number = float(value)
    except (TypeError, ValueError):
        return None
    if math.isnan(number) or math.isinf(number):
        return None
    return number


def normalize_angle_deg(value: float) -> float:
    return round(((value + 180.0) % 360.0) - 180.0, 4)


def normalize_line_angle_deg(value: float) -> float:
    normalized = normalize_angle_deg(value)
    if normalized > 90.0:
        normalized -= 180.0
    elif normalized < -90.0:
        normalized += 180.0
    return round(normalized, 4)


def optional_angle_from_chain(row: dict[str, Any], *path: str) -> float | None:
    value = as_float(aim_control_value(row, *path))
    return normalize_angle_deg(value) if value is not None else None


def optional_float_from_chain(row: dict[str, Any], *path: str) -> float | None:
    return as_float(aim_control_value(row, *path))


def safe_ratio(numerator: float | None, denominator: float | None) -> float | None:
    if numerator is None or denominator is None or abs(denominator) < 1e-9:
        return None
    return numerator / denominator


def angle_bucket_from_value(value: Any) -> str:
    number = as_float(value)
    if number is None:
        return "missing"
    abs_value = abs(number)
    if abs_value <= 1.0:
        return "aligned"
    if abs_value <= 3.0:
        return "fine"
    if abs_value <= 7.0:
        return "small"
    if abs_value <= 15.0:
        return "medium"
    if abs_value <= 30.0:
        return "large"
    return "extreme"


def aim_control_chain(row: dict[str, Any]) -> dict[str, Any]:
    features = row.get("features") if isinstance(row.get("features"), dict) else {}
    chain = features.get("aim_control_data_chain") if isinstance(features, dict) else None
    if not isinstance(chain, dict):
        chain = row.get("aim_control_data_chain")
    return chain if isinstance(chain, dict) else {}


def aim_control_value(row: dict[str, Any], *path: str) -> Any:
    current: Any = aim_control_chain(row)
    for key in path:
        if not isinstance(current, dict):
            return None
        current = current.get(key)
    return current


def aim_control_calibration_samples(row: dict[str, Any]) -> list[dict[str, Any]]:
    samples = aim_control_value(row, "control_calibration", "samples")
    if not isinstance(samples, list):
        return []
    return [sample for sample in samples if isinstance(sample, dict)]


def first_target_prediction_calibration(row: dict[str, Any]) -> dict[str, Any] | None:
    for sample in aim_control_calibration_samples(row):
        if normalize_text(sample.get("control_mode")) == "target_prediction":
            return sample
    return None


def target_prediction_requested_delta(row: dict[str, Any]) -> tuple[float | None, str | None]:
    sample = first_target_prediction_calibration(row)
    if sample:
        for key in (
            "requested_delta_angle_deg",
            "target_prediction_requested_delta_deg",
            "target_error_before_deg",
            "target_prediction_error_deg",
        ):
            value = as_float(sample.get(key))
            if value is not None:
                return normalize_line_angle_deg(value), f"target_prediction_calibration.{key}"
        value = as_float(sample.get("observed_angle_delta_deg"))
        if value is not None:
            return normalize_line_angle_deg(value), "target_prediction_calibration.observed_angle_delta_deg"
    for path in [
        ("summary", "target_prediction_requested_delta_deg"),
        ("angles_deg", "target_prediction_requested_delta_angle"),
        ("summary", "target_prediction_error_deg"),
        ("angles_deg", "target_prediction_delta_angle"),
    ]:
        value = as_float(aim_control_value(row, *path))
        if value is not None:
            return normalize_line_angle_deg(value), ".".join(path)
    return None, None


def coarse_requested_delta(row: dict[str, Any]) -> tuple[float | None, str | None]:
    for path in [
        ("summary", "coarse_delta_angle_deg"),
        ("summary", "delta_angle_deg"),
        ("angles_deg", "aim_to_ghost_error"),
        ("angles_deg", "delta_angle"),
        ("angles_deg", "final_delta_angle"),
    ]:
        value = as_float(aim_control_value(row, *path))
        if value is not None:
            return normalize_angle_deg(value), ".".join(path)
    return None, None


def aim_control_label(row: dict[str, Any]) -> tuple[float | None, str, str]:
    labels = row.get("labels") if isinstance(row.get("labels"), dict) else {}
    explicit = as_float(labels.get("correct_delta_angle_deg"))
    if explicit is not None:
        control_mode = normalize_text(labels.get("control_mode") or labels.get("aim_control_mode"))
        if control_mode == "target_prediction":
            return normalize_line_angle_deg(explicit), "target_prediction", "labels.correct_delta_angle_deg"
        return normalize_angle_deg(explicit), control_mode or "ghost", "labels.correct_delta_angle_deg"
    if first_target_prediction_calibration(row):
        value, source = target_prediction_requested_delta(row)
        if value is not None:
            return value, "target_prediction", source or "target_prediction_calibration"
    value, source = coarse_requested_delta(row)
    if value is not None:
        return value, "ghost", source or "summary.coarse_delta_angle_deg"
    return None, "unknown", "missing"


def aim_control_delta_angle(row: dict[str, Any]) -> float | None:
    value, _, _ = aim_control_label(row)
    return value


def target_prediction_final_error(row: dict[str, Any]) -> float | None:
    for path in [
        ("summary", "final_target_prediction_error_abs_deg"),
        ("closed_loop", "final_target_prediction_error_abs_deg"),
        ("summary", "final_target_prediction_error_deg"),
        ("closed_loop", "final_target_prediction_error_deg"),
        ("angles_deg", "final_target_prediction_delta_angle"),
    ]:
        value = as_float(aim_control_value(row, *path))
        if value is not None:
            return abs(normalize_line_angle_deg(value))
    for sample in reversed(aim_control_calibration_samples(row)):
        value = as_float(sample.get("target_error_after_deg"))
        if value is not None:
            return abs(normalize_line_angle_deg(value))
    return None


def aim_control_final_error(row: dict[str, Any], control_mode: str = "ghost") -> float | None:
    labels = row.get("labels") if isinstance(row.get("labels"), dict) else {}
    explicit = as_float(labels.get("final_angle_error_deg"))
    if explicit is not None:
        return abs(explicit)
    if control_mode == "target_prediction":
        final_target_error = target_prediction_final_error(row)
        if final_target_error is not None:
            return final_target_error
    for path in [
        ("summary", "final_coarse_aim_error_abs_deg"),
        ("summary", "final_angle_error_deg"),
        ("summary", "final_coarse_aim_error_deg"),
        ("closed_loop", "final_angle_error_deg"),
        ("closed_loop", "final_coarse_aim_error_deg"),
    ]:
        value = as_float(aim_control_value(row, *path))
        if value is not None:
            return abs(value)
    return None


def aim_control_feature_vector(row: dict[str, Any]) -> dict[str, float] | None:
    cue_to_target_angle = optional_angle_from_chain(row, "angles_deg", "cue_to_target_angle")
    cue_to_ghost_angle = optional_angle_from_chain(row, "angles_deg", "cue_to_ghost_angle")
    target_to_pocket_angle = optional_angle_from_chain(row, "angles_deg", "target_to_pocket_angle")
    aim_error = optional_angle_from_chain(row, "angles_deg", "aim_to_ghost_error")
    if aim_error is None:
        aim_error = optional_angle_from_chain(row, "angles_deg", "delta_angle")
    if aim_error is None:
        aim_error = optional_angle_from_chain(row, "summary", "aim_to_ghost_error_deg")
    target_prediction_error = optional_angle_from_chain(row, "angles_deg", "target_prediction_delta_angle")
    if target_prediction_error is None:
        target_prediction_error = optional_angle_from_chain(row, "summary", "target_prediction_error_deg")
    target_prediction_available = 1.0 if target_prediction_error is not None else 0.0
    if target_prediction_error is None:
        target_prediction_error = aim_error
    signed_cut_angle = optional_angle_from_chain(row, "angles_deg", "signed_cut_angle")
    if signed_cut_angle is None and cue_to_ghost_angle is not None and target_to_pocket_angle is not None:
        signed_cut_angle = normalize_angle_deg(cue_to_ghost_angle - target_to_pocket_angle)
    cut_angle = optional_float_from_chain(row, "angles_deg", "cut_angle")
    if cut_angle is None and signed_cut_angle is not None:
        cut_angle = abs(signed_cut_angle)
    cue_target_distance = optional_float_from_chain(row, "distances_norm", "cue_target_distance")
    cue_ghost_distance = optional_float_from_chain(row, "distances_norm", "cue_ghost_distance")
    target_pocket_distance = optional_float_from_chain(row, "distances_norm", "target_pocket_distance")
    cue_target_ratio = optional_float_from_chain(row, "distance_ratios", "cue_target_to_target_pocket")
    if cue_target_ratio is None:
        cue_target_ratio = safe_ratio(cue_target_distance, target_pocket_distance)
    cue_ghost_ratio = optional_float_from_chain(row, "distance_ratios", "cue_ghost_to_target_pocket")
    if cue_ghost_ratio is None:
        cue_ghost_ratio = safe_ratio(cue_ghost_distance, target_pocket_distance)
    fields = {
        "aim_to_ghost_error_deg": aim_error,
        "target_prediction_error_deg": target_prediction_error,
        "target_prediction_available": target_prediction_available,
        "cue_to_target_angle_deg": cue_to_target_angle,
        "target_to_pocket_angle_deg": target_to_pocket_angle,
        "signed_cut_angle_deg": signed_cut_angle,
        "cut_angle_deg": cut_angle,
        "cue_target_distance_norm": cue_target_distance,
        "cue_ghost_distance_norm": cue_ghost_distance,
        "target_pocket_distance_norm": target_pocket_distance,
        "cue_target_to_target_pocket_ratio": cue_target_ratio,
        "cue_ghost_to_target_pocket_ratio": cue_ghost_ratio,
    }
    vector: dict[str, float] = {}
    for key, value in fields.items():
        number = as_float(value)
        if number is None:
            return None
        vector[key] = round(number, 4)
    return vector


def aim_control_experience_rows(rows: list[dict[str, Any]]) -> list[dict[str, Any]]:
    experiences: list[dict[str, Any]] = []
    for row in rows:
        if not aim_control_chain(row):
            continue
        labels = row.get("labels") if isinstance(row.get("labels"), dict) else {}
        if labels.get("aim_control_trainable") is False:
            continue
        delta_angle, control_mode, label_source = aim_control_label(row)
        feature_vector = aim_control_feature_vector(row)
        if delta_angle is None or feature_vector is None:
            continue
        final_error = aim_control_final_error(row, control_mode)
        outcome = labels.get("outcome")
        success_like = outcome == "success" or (labels.get("aim_control_trainable") is True and final_error is not None and final_error <= 3.0)
        if not success_like:
            continue
        calibration = aim_control_calibration_samples(row)
        target_prediction_delta, _ = target_prediction_requested_delta(row)
        coarse_delta, _ = coarse_requested_delta(row)
        observed_delta_values = [
            value
            for sample in calibration
            if normalize_text(sample.get("control_mode")) == control_mode
            if (value := as_float(sample.get("observed_angle_delta_deg"))) is not None
        ]
        experiences.append({
            "source_session": row.get("session_id"),
            "source_step": row.get("step"),
            "outcome": outcome,
            "control_mode": control_mode,
            "label_source": label_source,
            "delta_angle_deg": delta_angle,
            "coarse_delta_angle_deg": coarse_delta,
            "target_prediction_requested_delta_deg": target_prediction_delta,
            "observed_angle_delta_deg": round(sum(observed_delta_values), 4) if observed_delta_values else None,
            "final_angle_error_deg": round(final_error, 4) if final_error is not None else None,
            "features": feature_vector,
            "calibration_sample_count": len(calibration),
            "points_norm": aim_control_value(row, "points_norm"),
        })
    return experiences


def build_aim_control_knn(rows: list[dict[str, Any]]) -> dict[str, Any]:
    experiences = aim_control_experience_rows(rows)
    delta_values = [row["delta_angle_deg"] for row in experiences if isinstance(row.get("delta_angle_deg"), (int, float))]
    final_errors = [row["final_angle_error_deg"] for row in experiences if isinstance(row.get("final_angle_error_deg"), (int, float))]
    control_mode_counts = Counter(str(row.get("control_mode") or "unknown") for row in experiences)
    label_source_counts = Counter(str(row.get("label_source") or "unknown") for row in experiences)
    nonzero_delta_records = sum(1 for value in delta_values if abs(value) >= 0.05)
    status = "ready" if len(experiences) >= 3 else "insufficient_successful_angle_samples"
    return {
        "type": "knn_delta_angle_regressor",
        "status": status,
        "k": 5,
        "rows": len(experiences),
        "feature_space": AIM_CONTROL_FEATURE_SPACE,
        "feature_weights": AIM_CONTROL_FEATURE_WEIGHTS,
        "distance_metric": "weighted_geometry_with_circular_angle_difference",
        "output": "delta_angle_deg",
        "input": "relative geometry plus current signed aim/prediction error",
        "angle_convention": "screen_atan2_deg_positive_clockwise_range_-180_to_180",
        "calibration_boundary": "convert predicted delta_angle_deg to touch drag outside this model",
        "delta_angle_deg_summary": {
            "count": len(delta_values),
            "nonzero_count": nonzero_delta_records,
            "median": round(statistics.median(delta_values), 4) if delta_values else None,
            "min": round(min(delta_values), 4) if delta_values else None,
            "max": round(max(delta_values), 4) if delta_values else None,
        },
        "nonzero_delta_angle_records": nonzero_delta_records,
        "control_mode_counts": dict(control_mode_counts),
        "label_source_counts": dict(label_source_counts),
        "final_angle_error_deg_summary": {
            "count": len(final_errors),
            "median": round(statistics.median(final_errors), 4) if final_errors else None,
            "max": round(max(final_errors), 4) if final_errors else None,
        },
        "augmentation_plan": {
            "mirror_lr": "flip point x, flip angle signs, swap left/right pockets",
            "mirror_ud": "flip point y, flip angle signs when screen convention changes accordingly",
            "translation": "already normalized by relative geometry; do not store absolute drag endpoints as features",
        },
        "records": experiences[-500:],
    }


def training_targeted_power_feature_vector(row: dict[str, Any]) -> dict[str, float] | None:
    cut_angle = optional_float_from_chain(row, "angles_deg", "cut_angle")
    if cut_angle is None:
        cut_angle = as_float((row.get("features") or {}).get("cut_angle_deg"))
    cue_ghost_distance = optional_float_from_chain(row, "distances_norm", "cue_ghost_distance")
    target_pocket_distance = optional_float_from_chain(row, "distances_norm", "target_pocket_distance")
    cue_ghost_ratio = optional_float_from_chain(row, "distance_ratios", "cue_ghost_to_target_pocket")
    if cue_ghost_ratio is None:
        cue_ghost_ratio = safe_ratio(cue_ghost_distance, target_pocket_distance)
    fields = {
        "cut_angle_deg": abs(cut_angle) if cut_angle is not None else None,
        "cue_ghost_distance_norm": cue_ghost_distance,
        "target_pocket_distance_norm": target_pocket_distance,
        "cue_ghost_to_target_pocket_ratio": cue_ghost_ratio,
    }
    vector: dict[str, float] = {}
    for key, value in fields.items():
        number = as_float(value)
        if number is None:
            return None
        vector[key] = round(number, 4)
    return vector


def training_targeted_power_experience_rows(rows: list[dict[str, Any]]) -> list[dict[str, Any]]:
    experiences: list[dict[str, Any]] = []
    for row in rows:
        if not is_training_arena(row):
            continue
        features = row.get("features") if isinstance(row.get("features"), dict) else {}
        if normalize_text(features.get("shot_category")) != "targeted_shot":
            continue
        labels = row.get("labels") if isinstance(row.get("labels"), dict) else {}
        source = normalize_text(nested_get(row, "vlm_decision", "fastDecisionSource"))
        if source == "unknown":
            source = normalize_text(nested_get(row, "vlm_decision", "fast_decision_source"))
        if source in {
            "training_current_target_full_power_fallback",
            "training_shot_deadline_full_power_fallback",
        }:
            continue
        correct_power = as_float(labels.get("correct_power"))
        feature_vector = training_targeted_power_feature_vector(row)
        if correct_power is None or feature_vector is None:
            continue
        outcome = normalize_text(labels.get("outcome"))
        failure_reason = normalize_text(labels.get("failure_reason"))
        power_label = normalize_text(labels.get("power_label"))
        if outcome != "success" and failure_reason not in {"too_heavy", "too_light", "foul_risk"} and power_label not in {"too_heavy", "too_light"}:
            continue
        executed_power = as_float(shot_power(row))
        correction_delta = correct_power - executed_power if executed_power is not None else None
        confidence = as_float(labels.get("teacher_confidence")) or 0.0
        clamped_power = min(1.0, max(0.35, correct_power))
        experiences.append({
            "source_session": row.get("session_id"),
            "source_step": row.get("step"),
            "outcome": outcome,
            "failure_reason": failure_reason,
            "label_source": "labels.correct_power",
            "correct_power": round(clamped_power, 4),
            "executed_power": round(executed_power, 4) if executed_power is not None else None,
            "correction_delta": round(correction_delta, 4) if correction_delta is not None else None,
            "teacher_confidence": round(confidence, 4),
            "sample_weight": round(max(0.55, confidence), 4),
            "features": feature_vector,
        })
    return experiences


def build_training_targeted_power_knn(rows: list[dict[str, Any]]) -> dict[str, Any]:
    experiences = training_targeted_power_experience_rows(rows)
    power_values = [row["correct_power"] for row in experiences]
    correction_records = sum(
        1
        for row in experiences
        if isinstance(row.get("correction_delta"), (int, float)) and abs(float(row["correction_delta"])) >= 0.05
    )
    foul_risk_records = sum(1 for row in experiences if row.get("failure_reason") == "foul_risk")
    status = "ready" if len(experiences) >= 3 else "insufficient_teacher_power_samples"
    return {
        "type": "knn_training_targeted_power_regressor",
        "status": status,
        "k": 5,
        "rows": len(experiences),
        "feature_space": TRAINING_TARGETED_POWER_FEATURE_SPACE,
        "feature_weights": TRAINING_TARGETED_POWER_FEATURE_WEIGHTS,
        "angular_features": ["cut_angle_deg"],
        "distance_metric": "weighted_geometry_with_circular_angle_difference",
        "output": "correct_power",
        "scope": "8_ball_training_arena_only",
        "power_range": {"min": 0.35, "max": 0.9},
        "correct_power_summary": {
            "count": len(power_values),
            "median": round(statistics.median(power_values), 4) if power_values else None,
            "min": round(min(power_values), 4) if power_values else None,
            "max": round(max(power_values), 4) if power_values else None,
        },
        "correction_records": correction_records,
        "foul_risk_records": foul_risk_records,
        "records": experiences[-500:],
    }


def compact_aim_control_knn(model: dict[str, Any]) -> dict[str, Any]:
    compact = {key: value for key, value in model.items() if key != "records"}
    compact["record_count"] = len(model.get("records") or [])
    return compact


def screen_min_dimension(row: dict[str, Any], candidate: dict[str, Any]) -> float:
    candidate_min_screen = as_float(first_present(candidate, "minScreen", "min_screen"))
    if candidate_min_screen is not None and candidate_min_screen > 0:
        return candidate_min_screen
    screen_size = nested_get(row, "screen", "screen_size") or {}
    width = as_float(screen_size.get("width")) if isinstance(screen_size, dict) else None
    height = as_float(screen_size.get("height")) if isinstance(screen_size, dict) else None
    if width is not None and height is not None and min(width, height) > 0:
        return min(width, height)
    image_size = nested_get(row, "screen", "image_size") or {}
    width = as_float(image_size.get("width")) if isinstance(image_size, dict) else None
    height = as_float(image_size.get("height")) if isinstance(image_size, dict) else None
    if width is not None and height is not None and min(width, height) > 0:
        return min(width, height)
    return 1.0


def distance_bucket_from_value(distance: Any, min_screen: float) -> str:
    value = as_float(distance)
    if value is None or min_screen <= 0:
        return "missing"
    ratio = value / min_screen
    if ratio < 0.18:
        return "close"
    if ratio < 0.35:
        return "medium"
    if ratio < 0.55:
        return "long"
    return "very_long"


def cut_angle_bucket_from_value(angle_deg: Any) -> str:
    value = as_float(angle_deg)
    if value is None:
        return "missing"
    if value <= 12.0:
        return "straight"
    if value <= 25.0:
        return "small"
    if value <= 45.0:
        return "medium"
    if value <= 65.0:
        return "large"
    return "extreme"


def extract_features(row: dict[str, Any]) -> dict[str, str]:
    vlm = row.get("vlm_decision") or {}
    features = row.get("features") or {}
    execution = row.get("execution") or {}
    return {
        "action": normalize_text(vlm.get("action")),
        "action_status": normalize_text(execution.get("status")),
        "shot_category": normalize_text(features.get("shot_category")),
        "legal_group": normalize_text(vlm.get("legal_group")),
        "target_legal": str(vlm.get("target_legal")).lower(),
        "safety_power_cap": str(vlm.get("safety_power_cap") is True).lower(),
        "ranked_unclear_target_shot": str(vlm.get("ranked_unclear_target_shot") is True).lower(),
        "target_pocket_valid": is_valid_pocket(vlm.get("target_pocket")),
        "cue_hits_target": str(vlm.get("cue_line_hits_target_ball")).lower(),
        "target_line_enters_pocket": str(vlm.get("target_line_enters_pocket")).lower(),
        "path_blocked": str(features.get("path_blocked")).lower(),
        "power_bucket": bucket_power(shot_power(row)),
        "has_reference_points": bool_feature(features.get("has_reference_points")),
        "current_line_pottable": bool_feature(features.get("current_line_pottable")),
        "should_aim_candidate": bool_feature(features.get("should_aim_candidate")),
        "should_keep_current_direction_hint": bool_feature(features.get("should_keep_current_direction_hint")),
        "aim_decision": geometry_text(features, "aim_decision"),
        "shot_alignment_mode": normalize_text(features.get("shot_alignment_mode_normalized") or features.get("shot_alignment_mode")),
        "challenge_no_clear_pot_full_power": bool_feature(features.get("challenge_no_clear_pot_full_power")),
        "local_geometry_candidate_switched": bool_feature(features.get("local_geometry_candidate_switched")),
        "local_geometry_candidate_switch_suppressed": bool_feature(features.get("local_geometry_candidate_switch_suppressed")),
        "cue_ghost_aligned": bool_feature((features.get("cue_ghost_check") or {}).get("aligned") if isinstance(features.get("cue_ghost_check"), dict) else None),
        "pocket_ray_aligned": bool_feature((features.get("pocket_ray_check") or {}).get("aligned") if isinstance(features.get("pocket_ray_check"), dict) else None),
        "target_extension_visible": bool_feature(features.get("target_extension_visible")),
        "cue_to_target_distance_bucket": geometry_text(features, "cue_to_target_distance_bucket"),
        "target_to_pocket_distance_bucket": geometry_text(features, "target_to_pocket_distance_bucket"),
        "cut_angle_bucket": geometry_text(features, "cut_angle_bucket"),
    }


def detected_issues(row: dict[str, Any]) -> set[str]:
    labels = row.get("labels") or {}
    value = labels.get("detected_issues")
    items = value if isinstance(value, list) else [value] if value is not None else []
    return {normalize_text(item) for item in items if normalize_text(item) not in {"none", "unknown"}}


def has_hard_negative_issue(row: dict[str, Any]) -> bool:
    labels = row.get("labels") or {}
    return bool(
        HARD_NEGATIVE_ISSUES.intersection(detected_issues(row)) or
        labels.get("target_lock_label") == "switched_target" or
        labels.get("aim_adjustment_required_but_skipped") is True or
        labels.get("target_prediction_confirmed") is False
    )


def label_for(row: dict[str, Any]) -> str:
    if has_hard_negative_issue(row):
        return "bad"
    outcome = (row.get("labels") or {}).get("outcome")
    if outcome in GOOD_OUTCOMES:
        return "good"
    if outcome in CONTEXTUAL_GOOD_OUTCOMES and not is_ranked_8_ball(row):
        return "good"
    return "bad"


def train_categorical_naive_bayes(
    rows: list[dict[str, Any]],
    *,
    classes: list[str],
    class_fn,
    feature_fn=extract_features,
) -> dict[str, Any]:
    class_counts = Counter(class_fn(row) for row in rows)
    feature_counts: dict[str, dict[str, Counter[str]]] = defaultdict(lambda: defaultdict(Counter))
    vocab: dict[str, set[str]] = defaultdict(set)
    for row in rows:
        label = class_fn(row)
        for key, value in feature_fn(row).items():
            feature_counts[label][key][value] += 1
            vocab[key].add(value)

    total = sum(class_counts.values())
    priors = {label: (class_counts[label] + 1) / (total + len(classes)) for label in classes}
    likelihoods: dict[str, dict[str, dict[str, float]]] = {}
    for label in classes:
        likelihoods[label] = {}
        for key, values in sorted(vocab.items()):
            denominator = class_counts[label] + len(values)
            likelihoods[label][key] = {
                value: (feature_counts[label][key][value] + 1) / denominator
                for value in sorted(values)
            }
    return {
        "type": "categorical_naive_bayes",
        "classes": classes,
        "class_counts": dict(class_counts),
        "priors": priors,
        "likelihoods": likelihoods,
        "features": sorted(vocab),
    }


def train_naive_bayes(rows: list[dict[str, Any]]) -> dict[str, Any]:
    return train_categorical_naive_bayes(rows, classes=["good", "bad"], class_fn=label_for)


def predict_features(model: dict[str, Any], features: dict[str, str]) -> tuple[str, float]:
    scores: dict[str, float] = {}
    for label in model["classes"]:
        score = math.log(model["priors"].get(label, 1e-9))
        for key, value in features.items():
            values = model["likelihoods"].get(label, {}).get(key, {})
            probability = values.get(value)
            if probability is None:
                probability = 1.0 / (model["class_counts"].get(label, 0) + len(values) + 1)
            score += math.log(probability)
        scores[label] = score
    best = max(scores, key=scores.get)
    other_score = max((score for label, score in scores.items() if label != best), default=scores[best])
    confidence = 1.0 / (1.0 + math.exp(other_score - scores[best]))
    return best, round(confidence, 4)


def predict(model: dict[str, Any], row: dict[str, Any]) -> tuple[str, float]:
    return predict_features(model, extract_features(row))


def direction_label_for(row: dict[str, Any]) -> str | None:
    labels = row.get("labels") or {}
    explicit = normalize_text(labels.get("direction_label"))
    if explicit in DIRECTION_CLASSES:
        return explicit
    if explicit == "aim_failed" and labels.get("should_aim") is True:
        return "aim_required"
    if labels.get("aim_adjustment_required_but_skipped") is True or "aim_adjustment_skipped" in detected_issues(row):
        return "aim_required"
    if labels.get("should_aim") is True:
        return "aim_required"
    if labels.get("should_keep_current_direction") is True:
        return "keep_current_direction"
    features = row.get("features") or {}
    if features.get("current_line_pottable") is True:
        return "keep_current_direction"
    if features.get("should_aim_candidate") is True and label_for(row) == "good":
        return "aim_required"
    return None


def direction_gate_rows(rows: list[dict[str, Any]]) -> list[dict[str, Any]]:
    return [row for row in rows if direction_label_for(row) in DIRECTION_CLASSES]


def train_direction_gate(rows: list[dict[str, Any]]) -> dict[str, Any]:
    labeled = direction_gate_rows(rows)
    if len(labeled) < 2 or len({direction_label_for(row) for row in labeled}) < 2:
        return {
            "type": "categorical_naive_bayes",
            "classes": DIRECTION_CLASSES,
            "class_counts": dict(Counter(direction_label_for(row) for row in labeled)),
            "priors": {label: 1.0 / len(DIRECTION_CLASSES) for label in DIRECTION_CLASSES},
            "likelihoods": {label: {} for label in DIRECTION_CLASSES},
            "features": [],
            "status": "insufficient_multiclass_data",
        }
    model = train_categorical_naive_bayes(labeled, classes=DIRECTION_CLASSES, class_fn=lambda row: direction_label_for(row) or "keep_current_direction")
    model["status"] = "trained"
    return model


def direction_gate_summary(rows: list[dict[str, Any]]) -> dict[str, Any]:
    labeled = direction_gate_rows(rows)
    return {
        "rows": len(labeled),
        "label_counts": dict(Counter(direction_label_for(row) for row in labeled)),
    }


def candidate_bucket(
    candidate: dict[str, Any],
    row: dict[str, Any],
    bucket_keys: tuple[str, ...],
    numeric_keys: tuple[str, ...],
) -> str:
    explicit_bucket = first_present(candidate, *bucket_keys)
    if explicit_bucket is not None:
        return normalize_text(explicit_bucket)
    min_screen = screen_min_dimension(row, candidate)
    numeric_value = first_present(candidate, *numeric_keys)
    return distance_bucket_from_value(numeric_value, min_screen)


def candidate_cut_angle_bucket(candidate: dict[str, Any]) -> str:
    explicit_bucket = first_present(candidate, "cutAngleBucket", "cut_angle_bucket")
    if explicit_bucket is not None:
        return normalize_text(explicit_bucket)
    return cut_angle_bucket_from_value(first_present(candidate, "cutAngleDeg", "cut_angle_deg"))


def candidate_features(candidate: dict[str, Any], row: dict[str, Any]) -> dict[str, str]:
    current_line = first_present(candidate, "currentLinePottable", "current_line_pottable") is True
    return {
        "action": "powershot" if current_line else "localaimscan",
        "action_status": "candidate",
        "shot_category": "targeted_shot",
        "legal_group": normalize_text(first_present(candidate, "legalGroup", "legal_group")),
        "target_legal": bool_feature(first_present(candidate, "targetLegal", "target_legal")),
        "safety_power_cap": "false",
        "ranked_unclear_target_shot": "false",
        "target_pocket_valid": is_valid_pocket(first_present(candidate, "targetPocket", "target_pocket")),
        "cue_hits_target": str(current_line).lower(),
        "target_line_enters_pocket": str(current_line).lower(),
        "path_blocked": bool_feature(first_present(candidate, "pathBlocked", "path_blocked")),
        "power_bucket": bucket_power(first_present(candidate, "recommendedPower", "recommended_power")),
        "has_reference_points": "true",
        "current_line_pottable": str(current_line).lower(),
        "should_aim_candidate": str(not current_line).lower(),
        "should_keep_current_direction_hint": str(current_line).lower(),
        "aim_decision": "keep_current_direction" if current_line else "aim_candidate",
        "shot_alignment_mode": "candidate",
        "challenge_no_clear_pot_full_power": "false",
        "local_geometry_candidate_switched": "false",
        "local_geometry_candidate_switch_suppressed": "false",
        "cue_to_target_distance_bucket": candidate_bucket(
            candidate,
            row,
            ("cueToGhostDistanceBucket", "cue_to_target_distance_bucket", "cue_to_ghost_distance_bucket"),
            ("cueToGhostDistance", "cue_to_ghost_distance", "cueToTargetDistance", "cue_to_target_distance"),
        ),
        "target_to_pocket_distance_bucket": candidate_bucket(
            candidate,
            row,
            ("targetToPocketDistanceBucket", "target_to_pocket_distance_bucket"),
            ("targetToPocketDistance", "target_to_pocket_distance"),
        ),
        "cut_angle_bucket": candidate_cut_angle_bucket(candidate),
    }


def candidate_training_rows(rows: list[dict[str, Any]]) -> list[dict[str, Any]]:
    candidate_rows: list[dict[str, Any]] = []
    for row in rows:
        labels = row.get("labels") or {}
        candidate_selection_trainable = labels.get("candidate_selection_trainable")
        if candidate_selection_trainable is None:
            candidate_selection_trainable = row.get("candidate_selection_trainable")
        if candidate_selection_trainable is False:
            continue
        rankings = labels.get("candidate_rankings") or []
        if not isinstance(rankings, list) or not rankings:
            continue
        features = row.get("features") or {}
        candidates = features.get("shot_candidates") or []
        if not isinstance(candidates, list):
            continue
        candidate_by_id = {str(candidate.get("id") or ""): candidate for candidate in candidates if isinstance(candidate, dict)}
        best_candidate_id = str(labels.get("best_candidate_id") or "").strip()
        selected_candidate_id = str(features.get("selected_shot_candidate_id") or "").strip()
        outcome = labels.get("outcome")
        hard_negative = has_hard_negative_issue(row)
        for ranking in rankings:
            if not isinstance(ranking, dict):
                continue
            candidate_id = str(ranking.get("candidate_id") or "").strip()
            candidate = candidate_by_id.get(candidate_id)
            if not candidate:
                continue
            score = ranking.get("score")
            try:
                teacher_score = float(score)
            except (TypeError, ValueError):
                teacher_score = 0.0
            try:
                rank = int(ranking.get("rank") or 99)
            except (TypeError, ValueError):
                rank = 99
            label = None
            if hard_negative and selected_candidate_id == candidate_id:
                label = "bad"
            elif not hard_negative and outcome == "success" and selected_candidate_id == candidate_id:
                label = "good"
            elif not hard_negative and candidate_id == best_candidate_id and teacher_score >= 0.55:
                label = "good"
            elif teacher_score <= 0.40 or rank > 1 or candidate.get("rejectReason"):
                label = "bad"
            if label is None:
                continue
            candidate_rows.append({
                "label": label,
                "features": candidate_features(candidate, row),
                "local_score": as_float(first_present(candidate, "localScore", "local_score")),
                "cut_angle_deg": as_float(first_present(candidate, "cutAngleDeg", "cut_angle_deg")),
                "path_blocked": first_present(candidate, "pathBlocked", "path_blocked") is True,
                "has_reject_reason": bool(str(first_present(candidate, "rejectReason", "reject_reason") or "").strip()),
                "source_session": row.get("session_id"),
                "source_step": row.get("step"),
                "candidate_id": candidate_id,
                "teacher_score": teacher_score,
                "rank": rank,
            })
    return candidate_rows


def train_candidate_ranker(rows: list[dict[str, Any]], fallback_model: dict[str, Any]) -> tuple[dict[str, Any], dict[str, Any]]:
    candidate_rows = candidate_training_rows(rows)
    label_counts = Counter(row["label"] for row in candidate_rows)
    summary = {"rows": len(candidate_rows), "label_counts": dict(label_counts)}
    if len(candidate_rows) < 4 or len(label_counts) < 2:
        fallback = dict(fallback_model)
        fallback["status"] = "fallback_to_shot_attempt_model"
        summary["status"] = "insufficient_candidate_rankings"
        return fallback, summary
    model = train_categorical_naive_bayes(
        candidate_rows,
        classes=["good", "bad"],
        class_fn=lambda row: row["label"],
        feature_fn=lambda row: row["features"],
    )
    model["status"] = "trained_from_candidate_rankings"
    summary["status"] = "trained"
    return model, summary


def candidate_model_good_probability(predicted: str, confidence: float) -> float:
    return confidence if predicted == "good" else 1.0 - confidence


def runtime_candidate_rank_score(row: dict[str, Any], predicted: str, confidence: float) -> float:
    model_good_probability = candidate_model_good_probability(predicted, confidence)
    local_score = as_float(row.get("local_score"))
    if local_score is None:
        local_score = model_good_probability
    score = (local_score * CANDIDATE_LOCAL_SCORE_WEIGHT) + (model_good_probability * CANDIDATE_MODEL_SCORE_WEIGHT)
    return round(score, 4)


def runtime_geometry_candidate_filter(row: dict[str, Any]) -> bool:
    local_score = as_float(row.get("local_score"))
    cut_angle_deg = as_float(row.get("cut_angle_deg"))
    return bool(
        local_score is not None
        and local_score >= RUNTIME_GEOMETRY_MIN_LOCAL_SCORE
        and cut_angle_deg is not None
        and cut_angle_deg <= RUNTIME_GEOMETRY_MAX_CUT_ANGLE_DEG
        and row.get("path_blocked") is not True
        and row.get("has_reject_reason") is not True
    )


def candidate_ranker_leave_one_out(candidate_rows: list[dict[str, Any]]) -> dict[str, Any]:
    if len(candidate_rows) < 8 or len({row["label"] for row in candidate_rows}) < 2:
        return {"evaluated": 0, "status": "insufficient_candidate_rows"}
    thresholds = [0.55, 0.60, 0.66, 0.70, 0.72, 0.74, 0.76, 0.78, 0.80, 0.82, 0.84, 0.86, 0.88, 0.90]
    stats = {threshold: Counter() for threshold in thresholds}
    model_confidence_stats = {threshold: Counter() for threshold in thresholds}
    matrix = Counter()
    runtime_filter_counts = Counter()
    for index, row in enumerate(candidate_rows):
        train_rows = candidate_rows[:index] + candidate_rows[index + 1 :]
        if len({item["label"] for item in train_rows}) < 2:
            continue
        model = train_categorical_naive_bayes(
            train_rows,
            classes=["good", "bad"],
            class_fn=lambda item: item["label"],
            feature_fn=lambda item: item["features"],
        )
        predicted, confidence = predict_features(model, row["features"])
        actual = row["label"]
        matrix[f"{actual}->{predicted}"] += 1
        runtime_filter_pass = runtime_geometry_candidate_filter(row)
        runtime_filter_counts["pass" if runtime_filter_pass else "fail"] += 1
        runtime_score = runtime_candidate_rank_score(row, predicted, confidence)
        for threshold in thresholds:
            if runtime_filter_pass and runtime_score >= threshold:
                stats[threshold]["selected"] += 1
                stats[threshold]["true_good"] += int(actual == "good")
                stats[threshold]["false_good"] += int(actual != "good")
            if predicted == "good" and confidence >= threshold:
                model_confidence_stats[threshold]["selected"] += 1
                model_confidence_stats[threshold]["true_good"] += int(actual == "good")
                model_confidence_stats[threshold]["false_good"] += int(actual != "good")
    threshold_rows = []
    model_confidence_threshold_rows = []
    for threshold in thresholds:
        selected = stats[threshold]["selected"]
        true_good = stats[threshold]["true_good"]
        false_good = stats[threshold]["false_good"]
        precision = round(true_good / selected, 4) if selected else None
        threshold_rows.append({
            "threshold": threshold,
            "selected": selected,
            "true_good": true_good,
            "false_good": false_good,
            "precision": precision,
        })
        model_selected = model_confidence_stats[threshold]["selected"]
        model_true_good = model_confidence_stats[threshold]["true_good"]
        model_false_good = model_confidence_stats[threshold]["false_good"]
        model_precision = round(model_true_good / model_selected, 4) if model_selected else None
        model_confidence_threshold_rows.append({
            "threshold": threshold,
            "selected": model_selected,
            "true_good": model_true_good,
            "false_good": model_false_good,
            "precision": model_precision,
        })
    return {
        "evaluated": sum(matrix.values()),
        "confusion": dict(sorted(matrix.items())),
        "score_mode": "runtime_mixed_candidate_rank_score",
        "score_weights": {
            "local_score": CANDIDATE_LOCAL_SCORE_WEIGHT,
            "model_good_probability": CANDIDATE_MODEL_SCORE_WEIGHT,
        },
        "execution_filter": {
            "min_local_score": RUNTIME_GEOMETRY_MIN_LOCAL_SCORE,
            "max_cut_angle_deg": RUNTIME_GEOMETRY_MAX_CUT_ANGLE_DEG,
            "exclude_path_blocked": True,
            "exclude_reject_reason": True,
        },
        "execution_filter_counts": dict(runtime_filter_counts),
        "thresholds": threshold_rows,
        "model_confidence_thresholds": model_confidence_threshold_rows,
    }


def runtime_geometry_gate(rows: list[dict[str, Any]], shot_ranker_summary: dict[str, Any]) -> dict[str, Any]:
    candidate_rows = candidate_training_rows(rows)
    label_counts = Counter(row["label"] for row in candidate_rows)
    backtest = candidate_ranker_leave_one_out(candidate_rows)
    min_rows = 240
    min_good_rows = 40
    min_precision = 0.72
    min_selected = 20
    selected_threshold = None
    threshold_candidates = []
    for threshold_row in backtest.get("thresholds") or []:
        precision = threshold_row.get("precision")
        if precision is None:
            continue
        if precision >= min_precision and threshold_row.get("selected", 0) >= min_selected:
            threshold_candidates.append(threshold_row)
    if threshold_candidates:
        selected_threshold = max(
            threshold_candidates,
            key=lambda row: (
                row.get("precision") or 0.0,
                row.get("true_good", 0),
                row.get("threshold", 0.0),
            ),
        )
    enabled = bool(
        shot_ranker_summary.get("status") == "trained" and
        len(candidate_rows) >= min_rows and
        label_counts.get("good", 0) >= min_good_rows and
        selected_threshold is not None
    )
    reason = "enabled" if enabled else "candidate_ranker_not_safe_enough"
    if len(candidate_rows) < min_rows:
        reason = "not_enough_candidate_rows"
    elif label_counts.get("good", 0) < min_good_rows:
        reason = "not_enough_good_candidate_rows"
    elif selected_threshold is None:
        reason = "candidate_backtest_precision_too_low"
    return {
        "enabled": enabled,
        "reason": reason,
        "candidate_rows": len(candidate_rows),
        "label_counts": dict(label_counts),
        "requirements": {
            "min_rows": min_rows,
            "min_good_rows": min_good_rows,
            "min_precision": min_precision,
            "min_selected": min_selected,
        },
        "selected_threshold": selected_threshold,
        "min_rank_confidence": (selected_threshold or {}).get("threshold", 0.9),
        "min_local_score": RUNTIME_GEOMETRY_MIN_LOCAL_SCORE,
        "max_cut_angle_deg": RUNTIME_GEOMETRY_MAX_CUT_ANGLE_DEG,
        "backtest": backtest,
    }


def leave_one_out_accuracy(rows: list[dict[str, Any]]) -> dict[str, Any]:
    if len(rows) < 4:
        return {"evaluated": 0, "accuracy": None}
    correct = 0
    matrix = Counter()
    for index, row in enumerate(rows):
        train_rows = rows[:index] + rows[index + 1 :]
        model = train_naive_bayes(train_rows)
        predicted, _ = predict(model, row)
        actual = label_for(row)
        correct += int(predicted == actual)
        matrix[f"{actual}->{predicted}"] += 1
    return {
        "evaluated": len(rows),
        "accuracy": round(correct / len(rows), 4),
        "confusion": dict(sorted(matrix.items())),
    }


def summarize_power(rows: list[dict[str, Any]]) -> dict[str, Any]:
    grouped: dict[str, list[float]] = defaultdict(list)
    for row in rows:
        if label_for(row) != "good":
            continue
        power = shot_power(row)
        try:
            grouped[normalize_text((row.get("features") or {}).get("shot_category"))].append(float(power))
        except (TypeError, ValueError):
            continue
    return {
        key: {
            "count": len(values),
            "median_power": round(statistics.median(values), 3),
            "mean_power": round(statistics.mean(values), 3),
        }
        for key, values in sorted(grouped.items())
        if values
    }


def main() -> int:
    args = parse_args()
    rows = load_rows(args.input, args.min_confidence)
    if not rows:
        raise SystemExit("no trainable reviewed rows after filters")
    model = train_naive_bayes(rows)
    direction_gate = train_direction_gate(rows)
    shot_ranker, shot_ranker_summary = train_candidate_ranker(rows, model)
    geometry_gate = runtime_geometry_gate(rows, shot_ranker_summary)
    aim_control_knn = build_aim_control_knn(rows)
    training_targeted_power_knn = build_training_targeted_power_knn(rows)
    report = {
        "schema_version": 1,
        "source": str(args.input),
        "rows": len(rows),
        "min_confidence": args.min_confidence,
        "label_counts": dict(Counter(label_for(row) for row in rows)),
        "outcome_counts": dict(Counter((row.get("labels") or {}).get("outcome") for row in rows)),
        "direction_gate_summary": direction_gate_summary(rows),
        "shot_ranker_summary": shot_ranker_summary,
        "runtime_geometry_gate": geometry_gate,
        "aim_control_knn": aim_control_knn,
        "training_targeted_power_knn": training_targeted_power_knn,
        "leave_one_out": leave_one_out_accuracy(rows),
        "recommended_power": summarize_power(rows),
        "model": model,
        "shot_ranker": shot_ranker,
        "direction_gate": direction_gate,
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print_report = {k: report[k] for k in ["rows", "label_counts", "outcome_counts", "direction_gate_summary", "shot_ranker_summary", "runtime_geometry_gate", "leave_one_out", "recommended_power"]}
    print_report["aim_control_knn"] = compact_aim_control_knn(aim_control_knn)
    print_report["training_targeted_power_knn"] = {
        key: value
        for key, value in training_targeted_power_knn.items()
        if key != "records"
    }
    print_report["training_targeted_power_knn"]["record_count"] = len(training_targeted_power_knn.get("records") or [])
    print(json.dumps(print_report, ensure_ascii=False, indent=2))
    print(f"output={args.output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
