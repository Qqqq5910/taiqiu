"""汇总超级台球大师多局复盘样本，生成训练集和指标报告。

Usage:
    python scripts/build_super_billiards_dataset.py work
    python scripts/build_super_billiards_dataset.py work --output-dir work/super_billiards_dataset
"""

from __future__ import annotations

import argparse
import json
import sys
from collections import Counter, defaultdict
from pathlib import Path
from typing import Any

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8")

HARD_NEGATIVE_ISSUES = {"target_lock_broken", "aim_adjustment_skipped", "target_prediction_unconfirmed"}


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="汇总超级台球大师 labeled_training_samples.jsonl")
    parser.add_argument("input", type=Path, help="单个 session、样本根目录或 work 目录")
    parser.add_argument("--output-dir", type=Path, default=Path("work/super_billiards_dataset"), help="输出目录")
    parser.add_argument("--min-confidence", type=float, default=0.0, help="可训练集最低 teacher_confidence，默认不过滤")
    parser.add_argument("--include-unknown", action="store_true", help="可训练集保留 outcome=unknown 的样本")
    parser.add_argument("--include-safety-power-cap", action="store_true", help="可训练集保留 safety_power_cap 样本")
    return parser.parse_args()


def find_labeled_files(path: Path) -> list[Path]:
    path = path.resolve()
    if path.is_file():
        return [path]
    direct = path / "labeled_training_samples.jsonl"
    if direct.exists():
        return [direct]
    return sorted(path.rglob("labeled_training_samples.jsonl"))


def read_jsonl(path: Path) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    with path.open("r", encoding="utf-8") as handle:
        for line_number, line in enumerate(handle, 1):
            text = line.strip()
            if not text:
                continue
            try:
                row = json.loads(text)
            except json.JSONDecodeError as error:
                raise SystemExit(f"{path}:{line_number} JSON 解析失败: {error}") from error
            row["_source_file"] = str(path)
            row["_source_line"] = line_number
            rows.append(row)
    return rows


def row_key(row: dict[str, Any]) -> tuple[str, int, str]:
    session_id = str(row.get("session_id") or "unknown")
    step = int(row.get("step") or -1)
    status = str((row.get("execution") or {}).get("status") or "")
    return session_id, step, status


def dedupe_rows(rows: list[dict[str, Any]]) -> list[dict[str, Any]]:
    by_key: dict[tuple[str, int, str], dict[str, Any]] = {}
    for row in rows:
        key = row_key(row)
        previous = by_key.get(key)
        if previous is None:
            by_key[key] = row
            continue
        previous_conf = float((previous.get("labels") or {}).get("teacher_confidence") or 0.0)
        current_conf = float((row.get("labels") or {}).get("teacher_confidence") or 0.0)
        if current_conf >= previous_conf:
            by_key[key] = row
    return sorted(by_key.values(), key=lambda item: (str(item.get("session_id")), int(item.get("step") or 0), str((item.get("execution") or {}).get("status") or "")))


def label_value(row: dict[str, Any], key: str) -> Any:
    return (row.get("labels") or {}).get(key)


def label_list(row: dict[str, Any], key: str) -> list[Any]:
    value = label_value(row, key)
    if isinstance(value, list):
        return value
    if value is None:
        return []
    return [value]


def has_hard_negative_issue(row: dict[str, Any]) -> bool:
    return bool(HARD_NEGATIVE_ISSUES.intersection(str(issue) for issue in label_list(row, "detected_issues")))


def aim_control_chain(row: dict[str, Any]) -> dict[str, Any]:
    features = row.get("features") if isinstance(row.get("features"), dict) else {}
    chain = features.get("aim_control_data_chain") if isinstance(features, dict) else None
    if not isinstance(chain, dict):
        chain = row.get("aim_control_data_chain")
    return chain if isinstance(chain, dict) else {}


def aim_control_summary(row: dict[str, Any]) -> dict[str, Any]:
    chain = aim_control_chain(row)
    summary = chain.get("summary")
    return summary if isinstance(summary, dict) else {}


def power_result_log(row: dict[str, Any]) -> dict[str, Any]:
    features = row.get("features") if isinstance(row.get("features"), dict) else {}
    log = features.get("power_result_log") if isinstance(features, dict) else None
    if not isinstance(log, dict):
        log = row.get("power_result_log")
    return log if isinstance(log, dict) else {}


def power_result_update(row: dict[str, Any]) -> dict[str, Any]:
    features = row.get("features") if isinstance(row.get("features"), dict) else {}
    update = features.get("power_result_update") if isinstance(features, dict) else None
    if not isinstance(update, dict):
        update = row.get("power_result_update")
    return update if isinstance(update, dict) else {}


def first_present(mapping: dict[str, Any], *keys: str) -> Any:
    for key in keys:
        if key in mapping and mapping[key] is not None:
            return mapping[key]
    return None


def is_shot_attempt_status(status: Any) -> bool:
    normalized = str(status or "").strip().lower()
    exact_statuses = {
        "power_shot_success",
        "power_shot_failed",
        "aim_and_shot_success",
        "aim_and_shot_failed",
        "geometry_aim_shot_success",
        "geometry_aim_preserve_current_shot_success",
        "geometry_aim_line_click_shot_success",
        "geometry_aim_tap_only_residual_corrected_shot_success",
        "geometry_aim_line_click_drag_confirmed_shot_success",
        "geometry_aim_line_click_drag_close_enough_shot_success",
        "geometry_aim_line_click_close_enough_shot_success",
        "geometry_aim_line_click_drag_unconfirmed_fallback_shot_success",
        "geometry_aim_line_click_unconfirmed_fallback_shot_success",
        "geometry_aim_unconfirmed_full_power_shot_success",
        "geometry_aim_rule_reject_fallback_shot_success",
        "geometry_aim_invalid_reference_fallback_shot_success",
        "geometry_aim_nearest_shot_success",
        "geometry_aim_shot_failed",
    }
    return normalized in exact_statuses or (
        normalized.startswith("geometry_aim_") and normalized.endswith("_fallback_shot_success")
    )


def is_executed_shot_sample(row: dict[str, Any]) -> bool:
    """Keep actual strikes from both the legacy and current sample schemas."""
    if row.get("sample_type") == "shot_attempt":
        return True
    if row.get("sample_type") != "aim_alignment":
        return False
    execution = row.get("execution") if isinstance(row.get("execution"), dict) else {}
    coordinates = execution.get("coordinates") if isinstance(execution.get("coordinates"), dict) else {}
    return execution.get("performed") is True and isinstance(coordinates.get("shot"), dict)


def is_true_power_result_log(row: dict[str, Any], log: dict[str, Any]) -> bool:
    if str(log.get("result_source") or "").strip().lower() == "post_shot_result_update":
        return False
    if log.get("shot_fired") is False:
        return False
    if log.get("shot_fired") is True:
        return True
    execution = row.get("execution") if isinstance(row.get("execution"), dict) else {}
    return is_executed_shot_sample(row) and is_shot_attempt_status(
        log.get("action_status") or execution.get("status")
    )


def power_shot_id(row: dict[str, Any], log: dict[str, Any]) -> str:
    shot_id = first_present(log, "shot_id", "shotId")
    if shot_id:
        return str(shot_id)
    source_step = first_present(log, "source_step", "sourceStep")
    if source_step is None:
        source_step = row.get("linked_previous_shot_step") or row.get("step") or "unknown"
    session_id = first_present(log, "session_id", "sessionId") or row.get("session_id") or "unknown_session"
    return f"{session_id}:shot_{source_step}"


def merge_power_result(base: dict[str, Any] | None, update: dict[str, Any]) -> dict[str, Any]:
    merged = dict(base or {})
    for key, value in update.items():
        if value is not None or key not in merged:
            merged[key] = value
    return merged


def aim_control_calibration_samples(row: dict[str, Any]) -> list[dict[str, Any]]:
    calibration = aim_control_chain(row).get("control_calibration")
    if not isinstance(calibration, dict):
        return []
    samples = calibration.get("samples")
    if not isinstance(samples, list):
        return []
    return [sample for sample in samples if isinstance(sample, dict)]


def first_target_prediction_calibration(row: dict[str, Any]) -> dict[str, Any]:
    for sample in aim_control_calibration_samples(row):
        if str(sample.get("control_mode") or "").strip().lower() == "target_prediction":
            return sample
    return {}


def aim_target_prediction_requested_delta(row: dict[str, Any]) -> float | None:
    summary = aim_control_summary(row)
    value = optional_float(summary.get("target_prediction_requested_delta_deg"))
    if value is not None:
        return value
    sample = first_target_prediction_calibration(row)
    for key in (
        "requested_delta_angle_deg",
        "target_prediction_requested_delta_deg",
        "target_error_before_deg",
        "target_prediction_error_deg",
    ):
        value = optional_float(sample.get(key))
        if value is not None:
            return value
    return None


def aim_final_target_prediction_error(row: dict[str, Any]) -> float | None:
    summary = aim_control_summary(row)
    for key in ("final_target_prediction_error_deg", "final_target_prediction_error_abs_deg"):
        value = optional_float(summary.get(key))
        if value is not None:
            return value
    for sample in reversed(aim_control_calibration_samples(row)):
        value = optional_float(sample.get("target_error_after_deg"))
        if value is not None:
            return value
    return None


def optional_float(value: Any) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def numeric_summary(values: list[float]) -> dict[str, Any]:
    if not values:
        return {"count": 0, "min": None, "median": None, "max": None, "avg": None}
    ordered = sorted(values)
    midpoint = len(ordered) // 2
    median = ordered[midpoint] if len(ordered) % 2 else (ordered[midpoint - 1] + ordered[midpoint]) / 2.0
    return {
        "count": len(values),
        "min": round(ordered[0], 4),
        "median": round(median, 4),
        "max": round(ordered[-1], 4),
        "avg": round(sum(values) / len(values), 4),
    }


def nested_get(mapping: dict[str, Any], *keys: str) -> Any:
    current: Any = mapping
    for key in keys:
        if not isinstance(current, dict):
            return None
        current = current.get(key)
    return current


def fast_decision_source(row: dict[str, Any]) -> str:
    source = nested_get(row, "vlm_decision", "fastDecisionSource")
    if source is None:
        source = nested_get(row, "vlm_decision", "fast_decision_source")
    return str(source or "").strip().lower().replace("-", "_").replace(" ", "_")


def is_trainable_shot(
    row: dict[str, Any],
    min_confidence: float,
    include_unknown: bool,
    include_safety_power_cap: bool,
) -> bool:
    labels = row.get("labels") or {}
    if not is_executed_shot_sample(row):
        return False
    if labels.get("trainable") is not True:
        return False
    if labels.get("trainable_role") in {"flow_only", "not_trainable"}:
        return False
    if not include_safety_power_cap and (row.get("features") or {}).get("shot_category") == "safety_power_cap":
        return False
    if fast_decision_source(row) in {"local_safety_policy", "local_ranked_repeat_policy"}:
        return False
    if not include_unknown and labels.get("outcome") == "unknown" and not has_hard_negative_issue(row):
        return False
    confidence = float(labels.get("teacher_confidence") or 0.0)
    return confidence >= min_confidence


def counter_dict(counter: Counter[Any]) -> dict[str, int]:
    return {str(key): value for key, value in counter.most_common()}


def build_summary(rows: list[dict[str, Any]], trainable_rows: list[dict[str, Any]], input_files: list[Path]) -> dict[str, Any]:
    aim_control_rows = [row for row in rows if aim_control_chain(row)]
    aim_delta_values = [
        value
        for row in aim_control_rows
        if (value := optional_float(aim_control_summary(row).get("delta_angle_deg"))) is not None
    ]
    aim_coarse_delta_values = [
        value
        for row in aim_control_rows
        if (value := optional_float(
            aim_control_summary(row).get("coarse_delta_angle_deg")
            if aim_control_summary(row).get("coarse_delta_angle_deg") is not None
            else aim_control_summary(row).get("delta_angle_deg")
        )) is not None
    ]
    aim_target_prediction_requested_delta_values = [
        value
        for row in aim_control_rows
        if (value := aim_target_prediction_requested_delta(row)) is not None
    ]
    aim_prediction_error_values = [
        value
        for row in aim_control_rows
        if (value := optional_float(aim_control_summary(row).get("target_prediction_error_deg"))) is not None
    ]
    aim_final_error_values = [
        value
        for row in aim_control_rows
        if (value := optional_float(aim_control_summary(row).get("final_angle_error_deg"))) is not None
    ]
    aim_final_coarse_error_values = [
        value
        for row in aim_control_rows
        if (value := optional_float(
            aim_control_summary(row).get("final_coarse_aim_error_deg")
            if aim_control_summary(row).get("final_coarse_aim_error_deg") is not None
            else aim_control_summary(row).get("final_angle_error_deg")
        )) is not None
    ]
    aim_final_target_prediction_error_values = [
        value
        for row in aim_control_rows
        if (value := aim_final_target_prediction_error(row)) is not None
    ]
    power_result_log_rows = 0
    power_result_update_rows = 0
    power_result_duplicate_rows = 0
    power_result_missing_shot_id_rows = 0
    power_result_log_ids: set[str] = set()
    power_result_update_ids: set[str] = set()
    final_power_results: dict[str, dict[str, Any]] = {}
    for row in rows:
        log = power_result_log(row)
        update = power_result_update(row)
        legacy_update = log if log and not is_true_power_result_log(row, log) else {}
        if log and is_true_power_result_log(row, log):
            power_result_log_rows += 1
            if not first_present(log, "shot_id", "shotId"):
                power_result_missing_shot_id_rows += 1
            shot_id = power_shot_id(row, log)
            if shot_id in power_result_log_ids:
                power_result_duplicate_rows += 1
            power_result_log_ids.add(shot_id)
            final_power_results[shot_id] = merge_power_result(final_power_results.get(shot_id), log)
        for result_update in (update, legacy_update):
            if not result_update:
                continue
            power_result_update_rows += 1
            shot_id = power_shot_id(row, result_update)
            power_result_update_ids.add(shot_id)
            final_power_results[shot_id] = merge_power_result(final_power_results.get(shot_id), result_update)
    final_power_result_rows = list(final_power_results.values())
    requested_power_values = [
        value
        for result in final_power_result_rows
        if (value := optional_float(result.get("requested_power"))) is not None
    ]
    executed_power_values = [
        value
        for result in final_power_result_rows
        if (value := optional_float(result.get("executed_power"))) is not None
    ]
    counters = {
        "sample_type": Counter(row.get("sample_type") for row in rows),
        "outcome": Counter(label_value(row, "outcome") for row in rows),
        "failure_reason": Counter(str(label_value(row, "failure_reason")) for row in rows),
        "strategy_label": Counter(label_value(row, "strategy_label") for row in rows),
        "detected_issues": Counter(issue for row in rows for issue in label_list(row, "detected_issues")),
        "correct_action": Counter(label_value(row, "correct_action") for row in rows),
        "direction_label": Counter(label_value(row, "direction_label") for row in rows),
        "target_lock_label": Counter(label_value(row, "target_lock_label") for row in rows),
        "should_lock_target": Counter(label_value(row, "should_lock_target") for row in rows),
        "aim_adjustment_required_but_skipped": Counter(label_value(row, "aim_adjustment_required_but_skipped") for row in rows),
        "target_prediction_confirmed": Counter(label_value(row, "target_prediction_confirmed") for row in rows),
        "best_candidate_id": Counter(label_value(row, "best_candidate_id") for row in rows),
        "trainable_role": Counter(label_value(row, "trainable_role") for row in rows),
        "power_label": Counter(label_value(row, "power_label") for row in rows),
        "action_status": Counter((row.get("execution") or {}).get("status") for row in rows),
        "shot_category": Counter((row.get("features") or {}).get("shot_category") for row in rows),
        "challenge_no_clear_pot_full_power": Counter((row.get("features") or {}).get("challenge_no_clear_pot_full_power") for row in rows),
        "local_geometry_candidate_switched": Counter((row.get("features") or {}).get("local_geometry_candidate_switched") for row in rows),
        "target_pot_path_confirmed": Counter((row.get("features") or {}).get("target_pot_path_confirmed") for row in rows),
        "aim_decision": Counter((row.get("features") or {}).get("aim_decision") for row in rows),
        "current_line_pottable": Counter((row.get("features") or {}).get("current_line_pottable") for row in rows),
        "should_aim_candidate": Counter((row.get("features") or {}).get("should_aim_candidate") for row in rows),
        "cut_angle_bucket": Counter((row.get("features") or {}).get("cut_angle_bucket") for row in rows),
        "shot_candidate_count": Counter((row.get("features") or {}).get("shot_candidate_count") for row in rows),
        "aim_control_chain_present": Counter(bool(aim_control_chain(row)) for row in rows),
        "aim_control_trainable": Counter(label_value(row, "aim_control_trainable") for row in rows),
    }
    by_status: dict[str, Counter[Any]] = defaultdict(Counter)
    by_session: dict[str, Counter[Any]] = defaultdict(Counter)
    safety_cap_outcomes: Counter[Any] = Counter()
    ranked_unclear_outcomes: Counter[Any] = Counter()
    for row in rows:
        status = str((row.get("execution") or {}).get("status") or "unknown")
        session_id = str(row.get("session_id") or "unknown")
        outcome = label_value(row, "outcome")
        by_status[status][outcome] += 1
        by_session[session_id][outcome] += 1
        if (row.get("vlm_decision") or {}).get("safety_power_cap"):
            safety_cap_outcomes[outcome] += 1
        if (row.get("vlm_decision") or {}).get("ranked_unclear_target_shot"):
            ranked_unclear_outcomes[outcome] += 1
    confidences = [float(label_value(row, "teacher_confidence")) for row in rows if isinstance(label_value(row, "teacher_confidence"), (int, float))]
    return {
        "input_files": [str(path) for path in input_files],
        "rows": len(rows),
        "trainable_rows": len(trainable_rows),
        "shot_attempt_rows": sum(1 for row in rows if row.get("sample_type") == "shot_attempt"),
        "executed_shot_rows": sum(1 for row in rows if is_executed_shot_sample(row)),
        "session_count": len({row.get("session_id") for row in rows}),
        "avg_teacher_confidence": round(sum(confidences) / len(confidences), 4) if confidences else None,
        "counters": {name: counter_dict(counter) for name, counter in counters.items()},
        "outcome_by_action_status": {status: counter_dict(counter) for status, counter in sorted(by_status.items())},
        "outcome_by_session": {session: counter_dict(counter) for session, counter in sorted(by_session.items())},
        "safety_power_cap_outcomes": counter_dict(safety_cap_outcomes),
        "ranked_unclear_target_outcomes": counter_dict(ranked_unclear_outcomes),
        "aim_control_summary": {
            "rows": len(aim_control_rows),
            "delta_angle_deg": numeric_summary(aim_delta_values),
            "coarse_delta_angle_deg": numeric_summary(aim_coarse_delta_values),
            "target_prediction_requested_delta_deg": numeric_summary(aim_target_prediction_requested_delta_values),
            "target_prediction_error_deg": numeric_summary(aim_prediction_error_values),
            "final_angle_error_deg": numeric_summary(aim_final_error_values),
            "final_coarse_aim_error_deg": numeric_summary(aim_final_coarse_error_values),
            "final_target_prediction_error_deg": numeric_summary(aim_final_target_prediction_error_values),
            "trainable_label_counts": counter_dict(Counter(label_value(row, "aim_control_trainable") for row in aim_control_rows)),
        },
        "power_result_summary": {
            "rows": power_result_log_rows,
            "log_rows": power_result_log_rows,
            "unique_shot_ids": len(power_result_log_ids),
            "duplicate_rows": power_result_duplicate_rows,
            "missing_shot_id_rows": power_result_missing_shot_id_rows,
            "update_rows": power_result_update_rows,
            "update_unique_shot_ids": len(power_result_update_ids),
            "final_rows": len(final_power_results),
            "requested_power": numeric_summary(requested_power_values),
            "executed_power": numeric_summary(executed_power_values),
            "target_potted_counts": counter_dict(Counter(result.get("target_potted") for result in final_power_result_rows)),
            "power_trainable_counts": counter_dict(Counter(result.get("power_trainable") for result in final_power_result_rows)),
        },
    }


def write_jsonl(path: Path, rows: list[dict[str, Any]]) -> None:
    with path.open("w", encoding="utf-8", newline="\n") as handle:
        for row in rows:
            handle.write(json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n")


def main() -> int:
    args = parse_args()
    input_files = find_labeled_files(args.input)
    if not input_files:
        raise SystemExit(f"没有找到 labeled_training_samples.jsonl: {args.input}")
    rows = dedupe_rows([row for path in input_files for row in read_jsonl(path)])
    trainable_rows = [
        row
        for row in rows
        if is_trainable_shot(row, args.min_confidence, args.include_unknown, args.include_safety_power_cap)
    ]

    output_dir = args.output_dir.resolve()
    output_dir.mkdir(parents=True, exist_ok=True)
    all_path = output_dir / "labeled_training_samples_all.jsonl"
    trainable_path = output_dir / "trainable_shots.jsonl"
    summary_path = output_dir / "dataset_summary.json"

    write_jsonl(all_path, rows)
    write_jsonl(trainable_path, trainable_rows)
    summary = build_summary(rows, trainable_rows, input_files)
    summary_path.write_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    print(f"读取复盘文件: {len(input_files)} 个")
    print(f"去重样本: {len(rows)} 条")
    print(f"可训练击球样本: {len(trainable_rows)} 条")
    print(f"全量输出: {all_path}")
    print(f"训练输出: {trainable_path}")
    print(f"指标输出: {summary_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
