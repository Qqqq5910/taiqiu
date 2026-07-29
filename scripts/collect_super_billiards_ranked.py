"""一键采集超级台球大师 8 球排位样本并完成 teacher review。

该脚本只用于排位闭环采集：
1. 主动清理上一局结算页的确认弹窗。
2. 调用 `work/mqtt_billiards_auto_simple.py` 只跑一次 8_ball_ranked。
3. 拉取最新 session。
4. 生成复盘队列、调用 teacher、合并标签。
5. 重建聚合训练集。

Usage:
    python scripts/collect_super_billiards_ranked.py --games 1
    python scripts/collect_super_billiards_ranked.py --games 3 --skip-review
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import time
from collections import Counter
from datetime import datetime
from pathlib import Path

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8")

REPO_ROOT = Path(__file__).resolve().parents[1]
REMOTE_SESSION_ROOT = "/sdcard/Android/data/com.apk.claw.android/files/game_play/super_billiards_master"
LOCAL_GEOMETRY_OBSERVE_SOURCES = {"local_geometry_observe_only", "timeout_local_geometry_observe_only"}
LOCAL_GEOMETRY_REASON_RE = re.compile(
    r"selected=(?P<candidate_id>\S+)\s+"
    r"localScore=(?P<local_score>-?\d+(?:\.\d+)?)\s+"
    r"rankScore=(?P<rank_score>-?\d+(?:\.\d+)?)\s+"
    r"cutAngleDeg=(?P<cut_angle_deg>-?\d+(?:\.\d+)?)"
)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="采集超级台球大师 8 球排位闭环样本")
    parser.add_argument("--games", type=int, default=1, help="采集几局，默认 1")
    parser.add_argument("--wait-timeout", type=int, default=900, help="单局等待秒数")
    parser.add_argument("--pull-root", type=Path, default=Path("work/ranked_collection"), help="本地拉取根目录")
    parser.add_argument("--dataset-dir", type=Path, default=Path("work/super_billiards_dataset"), help="聚合数据集目录")
    parser.add_argument("--skip-review", action="store_true", help="只拉日志和生成队列，不调用 teacher")
    parser.add_argument("--max-review-items", type=int, default=0, help="每局 teacher review 最大条数，0 表示全部")
    parser.add_argument("--confirm-settlement", action="store_true", default=True, help="采集前主动点击结算确认")
    parser.add_argument("--no-confirm-settlement", dest="confirm_settlement", action="store_false", help="不点击结算确认")
    parser.add_argument("--allow-stale-session", action="store_true", help="允许拉取与开局前相同的 session，仅用于调试")
    return parser.parse_args()


def run(cmd: list[str], *, cwd: Path = REPO_ROOT, env: dict[str, str] | None = None, timeout: int | None = None) -> subprocess.CompletedProcess[str]:
    merged_env = os.environ.copy()
    if env:
        merged_env.update(env)
    print("RUN", " ".join(cmd))
    result = subprocess.run(
        cmd,
        cwd=str(cwd),
        env=merged_env,
        text=True,
        encoding="utf-8",
        errors="replace",
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        timeout=timeout,
        check=False,
    )
    if result.stdout:
        print(result.stdout.rstrip())
    return result


def adb(args: list[str], timeout: int = 30) -> str:
    result = run(["adb", *args], timeout=timeout)
    if result.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {result.returncode}")
    return result.stdout.strip()


def shell_quote(text: str) -> str:
    return "'" + text.replace("'", "'\\''") + "'"


def latest_remote_session() -> str | None:
    output = adb(["shell", f"ls -1t {shell_quote(REMOTE_SESSION_ROOT)} 2>/dev/null | head -1"], timeout=30)
    latest = output.splitlines()[0].strip().replace("\r", "") if output.strip() else ""
    return latest or None


def clear_settlement_dialog() -> None:
    # 两个坐标分别覆盖“对方掉线/提示”弹窗确认，以及普通结算页底部确认。
    for x, y in [(1390, 730), (1385, 983)]:
        run(["adb", "shell", "input", "tap", str(x), str(y)], timeout=10)
        time.sleep(1.2)


def pull_session(session_id: str, pull_root: Path) -> Path:
    pull_root = (REPO_ROOT / pull_root).resolve() if not pull_root.is_absolute() else pull_root.resolve()
    pull_root.mkdir(parents=True, exist_ok=True)
    local_session = pull_root / session_id
    remote = f"{REMOTE_SESSION_ROOT}/{session_id}"
    if local_session.exists():
        suffix = datetime.now().strftime("%H%M%S")
        local_session = pull_root / f"{session_id}_{suffix}"
    result = run(["adb", "pull", remote, str(local_session)], timeout=120)
    if result.returncode != 0:
        raise RuntimeError(f"adb pull failed for {remote}")
    return local_session


def run_game_session(
    wait_timeout: int,
    *,
    extra_env: dict[str, str] | None = None,
    label: str = "game",
) -> str:
    env = {
        "WAIT_TIMEOUT_SEC": str(wait_timeout),
        "SCREEN_JUDGE_ENABLED": "false",
    }
    if extra_env:
        env.update(extra_env)
    result = run([sys.executable, "work/mqtt_billiards_auto_simple.py"], env=env, timeout=wait_timeout + 180)
    if result.returncode != 0:
        raise RuntimeError(f"{label} script failed: {result.returncode}")
    return result.stdout


def run_ranked_match(wait_timeout: int) -> str:
    return run_game_session(wait_timeout, label="ranked match")


def review_session(session_dir: Path, skip_review: bool, max_review_items: int) -> dict[str, Path | None]:
    queue = session_dir / "llm_review_queue.jsonl"
    run([sys.executable, "scripts/review_super_billiards_samples.py", str(session_dir), "--output", str(queue), "--include-all"], timeout=120)
    if skip_review:
        return {"queue": queue, "reviews": None, "labeled": None, "report": None}
    reviews = session_dir / "llm_reviews_run1.jsonl"
    review_cmd = [sys.executable, "scripts/run_super_billiards_llm_review.py", str(queue), "--output", str(reviews), "--retries", "2", "--timeout", "120"]
    if max_review_items > 0:
        review_cmd.extend(["--max-items", str(max_review_items)])
    run(review_cmd, timeout=1800)
    labeled = session_dir / "labeled_training_samples.jsonl"
    report = session_dir / "review_merge_report.json"
    run([sys.executable, "scripts/apply_super_billiards_reviews.py", str(session_dir), str(reviews), "--output", str(labeled), "--report", str(report)], timeout=120)
    return {"queue": queue, "reviews": reviews, "labeled": labeled, "report": report}


def rebuild_dataset(dataset_dir: Path) -> None:
    run([sys.executable, "scripts/build_super_billiards_dataset.py", "work", "--output-dir", str(dataset_dir)], timeout=120)


def as_float(value: object) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def as_bool(value: object) -> bool | None:
    if isinstance(value, bool):
        return value
    if isinstance(value, str):
        lowered = value.strip().lower()
        if lowered == "true":
            return True
        if lowered == "false":
            return False
    return None


def numeric_summary(values: list[float]) -> dict[str, object]:
    if not values:
        return {}
    ordered_values = sorted(values)
    p90_index = min(len(ordered_values) - 1, round((len(ordered_values) - 1) * 0.9))
    return {
        "n": len(ordered_values),
        "avg": round(sum(ordered_values) / len(ordered_values), 3),
        "min": round(ordered_values[0], 3),
        "p50": round(ordered_values[len(ordered_values) // 2], 3),
        "p90": round(ordered_values[p90_index], 3),
        "max": round(ordered_values[-1], 3),
    }


def aim_control_chain(sample: dict[str, object]) -> dict[str, object]:
    features = sample.get("features") if isinstance(sample.get("features"), dict) else {}
    chain = features.get("aim_control_data_chain") if isinstance(features, dict) else None
    if not isinstance(chain, dict):
        chain = sample.get("aim_control_data_chain")
    return chain if isinstance(chain, dict) else {}


def aim_control_summary(sample: dict[str, object]) -> dict[str, object]:
    chain = aim_control_chain(sample)
    summary = chain.get("summary")
    return summary if isinstance(summary, dict) else {}


def power_result_log(sample: dict[str, object]) -> dict[str, object]:
    features = sample.get("features") if isinstance(sample.get("features"), dict) else {}
    log = features.get("power_result_log") if isinstance(features, dict) else None
    if not isinstance(log, dict):
        log = sample.get("power_result_log")
    return log if isinstance(log, dict) else {}


def power_result_update(sample: dict[str, object]) -> dict[str, object]:
    features = sample.get("features") if isinstance(sample.get("features"), dict) else {}
    update = features.get("power_result_update") if isinstance(features, dict) else None
    if not isinstance(update, dict):
        update = sample.get("power_result_update")
    return update if isinstance(update, dict) else {}


def is_shot_attempt_status(status: object) -> bool:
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
        "training_restore_locked_target_full_power_shot_success",
        "training_restore_locked_target_full_power_shot_failed",
        "geometry_aim_shot_failed",
    }
    return normalized in exact_statuses or (
        normalized.startswith("geometry_aim_") and normalized.endswith("_fallback_shot_success")
    )


def is_executed_direction_status(status: object) -> bool:
    normalized = str(status or "").strip().lower()
    return normalized in {
        "aim_drag_success",
        "aim_and_shot_success",
        "geometry_aim_shot_success",
        "geometry_aim_line_click_shot_success",
        "geometry_aim_tap_only_residual_corrected_shot_success",
        "geometry_aim_line_click_drag_confirmed_shot_success",
        "geometry_aim_line_click_drag_close_enough_shot_success",
        "geometry_aim_line_click_close_enough_shot_success",
    }


def is_true_power_result_log(sample: dict[str, object], log: dict[str, object]) -> bool:
    if str(log.get("result_source") or "").strip().lower() == "post_shot_result_update":
        return False
    if log.get("shot_fired") is False:
        return False
    if log.get("shot_fired") is True:
        return True
    execution = sample.get("execution") if isinstance(sample.get("execution"), dict) else {}
    return sample.get("sample_type") == "shot_attempt" and is_shot_attempt_status(
        log.get("action_status") or execution.get("status")
    )


def power_shot_id(sample: dict[str, object], log: dict[str, object]) -> str:
    shot_id = first_present(log, "shot_id", "shotId")
    if shot_id:
        return str(shot_id)
    source_step = first_present(log, "source_step", "sourceStep")
    if source_step is None:
        source_step = sample.get("linked_previous_shot_step") or sample.get("step") or "unknown"
    session_id = first_present(log, "session_id", "sessionId") or sample.get("session_id") or "unknown_session"
    return f"{session_id}:shot_{source_step}"


def merge_power_result(base: dict[str, object] | None, update: dict[str, object]) -> dict[str, object]:
    merged = dict(base or {})
    for key, value in update.items():
        if value is not None or key not in merged:
            merged[key] = value
    return merged


def aim_control_calibration_samples(sample: dict[str, object]) -> list[dict[str, object]]:
    chain = aim_control_chain(sample)
    calibration = chain.get("control_calibration")
    if not isinstance(calibration, dict):
        return []
    samples = calibration.get("samples")
    if not isinstance(samples, list):
        return []
    return [item for item in samples if isinstance(item, dict)]


def aim_control_calibration_count(sample: dict[str, object]) -> int:
    return len(aim_control_calibration_samples(sample))


def first_target_prediction_calibration(sample: dict[str, object]) -> dict[str, object]:
    for calibration in aim_control_calibration_samples(sample):
        if str(calibration.get("control_mode") or "").strip().lower() == "target_prediction":
            return calibration
    return {}


def aim_target_prediction_requested_delta(sample: dict[str, object]) -> float | None:
    summary = aim_control_summary(sample)
    value = as_float(summary.get("target_prediction_requested_delta_deg"))
    if value is not None:
        return value
    calibration = first_target_prediction_calibration(sample)
    for key in (
        "requested_delta_angle_deg",
        "target_prediction_requested_delta_deg",
        "target_error_before_deg",
        "target_prediction_error_deg",
    ):
        value = as_float(calibration.get(key))
        if value is not None:
            return value
    return None


def aim_final_target_prediction_error(sample: dict[str, object]) -> float | None:
    summary = aim_control_summary(sample)
    for key in ("final_target_prediction_error_deg", "final_target_prediction_error_abs_deg"):
        value = as_float(summary.get(key))
        if value is not None:
            return value
    for calibration in reversed(aim_control_calibration_samples(sample)):
        value = as_float(calibration.get("target_error_after_deg"))
        if value is not None:
            return value
    return None


def list_candidate_ids(value: object) -> list[str]:
    if isinstance(value, list):
        return [str(item).strip() for item in value if str(item).strip()]
    if isinstance(value, str):
        stripped = value.strip()
        if not stripped:
            return []
        try:
            parsed = json.loads(stripped)
        except json.JSONDecodeError:
            return [part.strip() for part in stripped.split(",") if part.strip()]
        return list_candidate_ids(parsed)
    if value is None:
        return []
    return [str(value).strip()]


def nested_candidate_id(mapping: dict[str, object], *keys: str) -> str | None:
    for key in keys:
        candidate = mapping.get(key)
        if isinstance(candidate, dict):
            candidate_id = first_present(candidate, "id", "candidate_id", "candidateId")
            if candidate_id and str(candidate_id).strip():
                return str(candidate_id).strip()
    return None


def read_runtime_candidate_rejection(mapping: dict[str, object], step_id: str, source: str) -> dict[str, object] | None:
    candidate_rejected = as_bool(first_present(mapping, "candidate_rejected", "candidateRejected")) is True
    replan_action = str(first_present(mapping, "replan_action", "replanAction") or "").strip()
    if not candidate_rejected and replan_action != "REJECT_CURRENT_CANDIDATE_AND_REPLAN":
        return None
    rejected_ids = list_candidate_ids(first_present(mapping, "local_geometry_rejected_candidate_ids", "localGeometryRejectedCandidateIds"))
    rejected_id = first_present(mapping, "local_geometry_rejected_candidate_id", "localGeometryRejectedCandidateId")
    if rejected_id and str(rejected_id).strip() not in rejected_ids:
        rejected_ids.insert(0, str(rejected_id).strip())
    selected_id = first_present(mapping, "selected_shot_candidate_id", "selectedShotCandidateId")
    if not selected_id:
        selected_id = nested_candidate_id(
            mapping,
            "selected_shot_candidate",
            "selectedShotCandidate",
            "best_shot_candidate",
            "bestShotCandidate",
        )
    if not rejected_ids and selected_id:
        rejected_ids.append(str(selected_id).strip())
    return {
        "step": int(step_id) if step_id.isdigit() else step_id,
        "source": source,
        "candidate_rejected": candidate_rejected,
        "replan_action": replan_action or None,
        "candidate_ids": rejected_ids,
        "candidate_id": rejected_ids[-1] if rejected_ids else None,
    }


def read_action_runtime_candidate_rejection(row: dict[str, object], step_id: str) -> dict[str, object] | None:
    action = row.get("action") if isinstance(row.get("action"), dict) else {}
    coordinates = action.get("coordinates") if isinstance(action.get("coordinates"), dict) else {}
    direct = read_runtime_candidate_rejection(coordinates, step_id, "trajectory_action_coordinates")
    if direct:
        return direct
    repair = coordinates.get("repair") if isinstance(coordinates.get("repair"), dict) else {}
    repair_record = read_runtime_candidate_rejection(repair, step_id, "trajectory_action_repair")
    if repair_record:
        return repair_record
    iterations = repair.get("iterations") if isinstance(repair, dict) else None
    if not isinstance(iterations, list):
        iterations = coordinates.get("iterations") if isinstance(coordinates.get("iterations"), list) else None
    if not isinstance(iterations, list) or not iterations:
        return None
    last_iteration = iterations[-1]
    if not isinstance(last_iteration, dict):
        return None
    return read_runtime_candidate_rejection(last_iteration, step_id, "trajectory_last_repair_iteration")


def add_runtime_candidate_rejection(
    records: dict[str, dict[str, object]],
    record: dict[str, object] | None,
) -> None:
    if not record:
        return
    ids = record.get("candidate_ids")
    candidate_ids = ids if isinstance(ids, list) else []
    candidate_key = ",".join(str(item) for item in candidate_ids) or str(record.get("candidate_id") or "unknown")
    key = f"{record.get('step')}:{candidate_key}"
    step_prefix = f"{record.get('step')}:"
    if candidate_key == "unknown":
        for existing_key, existing in records.items():
            if existing_key.startswith(step_prefix):
                sources = existing.setdefault("sources", [])
                if isinstance(sources, list) and record.get("source") not in sources:
                    sources.append(record.get("source"))
                return
    else:
        unknown_key = f"{record.get('step')}:unknown"
        unknown_record = records.pop(unknown_key, None)
        if unknown_record:
            merged_sources = [
                source
                for source in (unknown_record.get("sources") or [unknown_record.get("source")])
                if source is not None
            ]
            record["sources"] = merged_sources
    existing = records.get(key)
    if not existing:
        sources = record.get("sources")
        if not isinstance(sources, list):
            record["sources"] = [record.get("source")]
        records[key] = record
        return
    sources = existing.setdefault("sources", [])
    if isinstance(sources, list) and record.get("source") not in sources:
        sources.append(record.get("source"))


def parse_json_object(value: object) -> dict[str, object]:
    if isinstance(value, dict):
        return value
    if not isinstance(value, str) or not value.strip():
        return {}
    try:
        parsed = json.loads(value)
    except json.JSONDecodeError:
        return {}
    return parsed if isinstance(parsed, dict) else {}


def first_present(mapping: dict[str, object], *keys: str) -> object:
    for key in keys:
        if key in mapping:
            return mapping[key]
    return None


def parse_local_geometry_reason(reason: object) -> dict[str, object]:
    if not isinstance(reason, str):
        return {}
    match = LOCAL_GEOMETRY_REASON_RE.search(reason)
    if not match:
        return {}
    return {
        "candidate_id": match.group("candidate_id"),
        "local_score": as_float(match.group("local_score")),
        "rank_score": as_float(match.group("rank_score")),
        "cut_angle_deg": as_float(match.group("cut_angle_deg")),
    }


def normalize_candidate_reject_reason(candidate: dict[str, object]) -> str | None:
    reject_reason = str(candidate.get("rejectReason") or candidate.get("reject_reason") or "").strip()
    if reject_reason:
        return reject_reason.split()[0]
    if candidate.get("pathBlocked") is True or candidate.get("path_blocked") is True:
        return "path_blocked_without_reason"
    return None


def update_observe_record(
    records: dict[str, dict[str, object]],
    step_id: str,
    source: str,
    reason: object,
    raw_decision: dict[str, object] | None = None,
    best_candidate: dict[str, object] | None = None,
) -> None:
    raw_decision = raw_decision or {}
    best_candidate = best_candidate or {}
    parsed_reason = parse_local_geometry_reason(reason)
    record = records.setdefault(step_id, {"step": int(step_id) if step_id.isdigit() else step_id})
    record["source"] = source
    record["candidate_id"] = (
        parsed_reason.get("candidate_id")
        or first_present(raw_decision, "localGeometryBestCandidateId", "local_geometry_best_candidate_id")
        or best_candidate.get("id")
    )
    field_sources = {
        "local_score": [
            parsed_reason.get("local_score"),
            best_candidate.get("localScore"),
            best_candidate.get("local_score"),
        ],
        "rank_score": [
            parsed_reason.get("rank_score"),
            first_present(raw_decision, "localGeometryBestScore", "local_geometry_best_score"),
        ],
        "cut_angle_deg": [
            parsed_reason.get("cut_angle_deg"),
            best_candidate.get("cutAngleDeg"),
            best_candidate.get("cut_angle_deg"),
        ],
        "recommended_power": [best_candidate.get("recommendedPower"), best_candidate.get("recommended_power")],
        "min_local_score": [first_present(raw_decision, "localGeometryGateMinLocalScore", "local_geometry_gate_min_local_score")],
        "min_rank_score": [first_present(raw_decision, "localGeometryGateMinRankScore", "local_geometry_gate_min_rank_score")],
        "max_cut_angle_deg": [first_present(raw_decision, "localGeometryGateMaxCutAngleDeg", "local_geometry_gate_max_cut_angle_deg")],
    }
    for field, values in field_sources.items():
        for value in values:
            parsed_value = as_float(value)
            if parsed_value is not None:
                record[field] = parsed_value
                break
    gate_enabled = as_bool(first_present(raw_decision, "localGeometryGateEnabled", "local_geometry_gate_enabled"))
    if gate_enabled is not None:
        record["gate_enabled"] = gate_enabled
    if best_candidate.get("targetBall") or best_candidate.get("target_ball"):
        record["target_ball"] = best_candidate.get("targetBall") or best_candidate.get("target_ball")
    if best_candidate.get("targetPocket") or best_candidate.get("target_pocket"):
        record["target_pocket"] = best_candidate.get("targetPocket") or best_candidate.get("target_pocket")


def observe_reject_reasons(record: dict[str, object]) -> list[str]:
    reasons: list[str] = []
    if record.get("gate_enabled") is False:
        reasons.append("runtime_geometry_gate_disabled")
    local_score = as_float(record.get("local_score"))
    rank_score = as_float(record.get("rank_score"))
    cut_angle_deg = as_float(record.get("cut_angle_deg"))
    min_local_score = as_float(record.get("min_local_score"))
    min_rank_score = as_float(record.get("min_rank_score"))
    max_cut_angle_deg = as_float(record.get("max_cut_angle_deg"))
    if local_score is not None and min_local_score is not None and local_score < min_local_score:
        reasons.append("local_score_below_min")
    if rank_score is not None and min_rank_score is not None and rank_score < min_rank_score:
        reasons.append("rank_score_below_min")
    if cut_angle_deg is not None and max_cut_angle_deg is not None and cut_angle_deg > max_cut_angle_deg:
        reasons.append("cut_angle_above_max")
    return reasons or ["observe_only_reason_unknown"]


def passes_geometry_thresholds_without_gate(record: dict[str, object]) -> bool:
    local_score = as_float(record.get("local_score"))
    rank_score = as_float(record.get("rank_score"))
    cut_angle_deg = as_float(record.get("cut_angle_deg"))
    min_local_score = as_float(record.get("min_local_score"))
    min_rank_score = as_float(record.get("min_rank_score"))
    max_cut_angle_deg = as_float(record.get("max_cut_angle_deg"))
    required_values = [local_score, rank_score, cut_angle_deg, min_local_score, min_rank_score, max_cut_angle_deg]
    if any(value is None for value in required_values):
        return False
    return local_score >= min_local_score and rank_score >= min_rank_score and cut_angle_deg <= max_cut_angle_deg


def build_observe_analysis(records: dict[str, dict[str, object]]) -> dict[str, object]:
    observe_records = list(records.values())
    gate_counts: Counter[str] = Counter()
    reject_counts: Counter[str] = Counter()
    local_scores: list[float] = []
    rank_scores: list[float] = []
    cut_angles: list[float] = []
    pass_threshold_steps = 0
    for record in observe_records:
        gate_enabled = as_bool(record.get("gate_enabled"))
        gate_counts["enabled" if gate_enabled is True else "disabled" if gate_enabled is False else "unknown"] += 1
        for reason in observe_reject_reasons(record):
            reject_counts[reason] += 1
        local_score = as_float(record.get("local_score"))
        rank_score = as_float(record.get("rank_score"))
        cut_angle_deg = as_float(record.get("cut_angle_deg"))
        if local_score is not None:
            local_scores.append(local_score)
        if rank_score is not None:
            rank_scores.append(rank_score)
        if cut_angle_deg is not None:
            cut_angles.append(cut_angle_deg)
        if passes_geometry_thresholds_without_gate(record):
            pass_threshold_steps += 1
    top_candidates = sorted(
        observe_records,
        key=lambda record: (
            as_float(record.get("rank_score")) if as_float(record.get("rank_score")) is not None else -1.0,
            as_float(record.get("local_score")) if as_float(record.get("local_score")) is not None else -1.0,
        ),
        reverse=True,
    )[:10]
    return {
        "steps": len(observe_records),
        "gate_counts": dict(gate_counts),
        "reject_reason_counts": dict(reject_counts),
        "pass_threshold_steps_if_gate_enabled": pass_threshold_steps,
        "best_local_score": numeric_summary(local_scores),
        "best_rank_score": numeric_summary(rank_scores),
        "best_cut_angle_deg": numeric_summary(cut_angles),
        "top_candidates": top_candidates,
    }


def summarize_session(session_dir: Path) -> dict[str, object]:
    trajectory = session_dir / "trajectory.jsonl"
    samples = session_dir / "training_samples.jsonl"
    labeled_samples = session_dir / "labeled_training_samples.jsonl"
    steps = 0
    shot_steps = 0
    effective_shot_steps = 0
    local_aim_steps = 0
    executed_direction_steps = 0
    blocked_direction_steps = 0
    active_turn_shot_steps = 0
    safety_cap_steps = 0
    ranked_unclear_target_steps = 0
    fallback_shot_steps = 0
    ineffective_fallback_steps = 0
    timeout_step_ids: set[str] = set()
    candidate_sample_steps = 0
    selected_candidate_steps = 0
    candidate_override_steps = 0
    local_geometry_candidate_step_ids: set[str] = set()
    timeout_local_geometry_step_ids: set[str] = set()
    local_geometry_observe_step_ids: set[str] = set()
    local_geometry_observe_records: dict[str, dict[str, object]] = {}
    shot_candidate_entries = 0
    shot_candidate_rejected_entries = 0
    shot_candidate_reject_counts: Counter[str] = Counter()
    runtime_candidate_rejected_records: dict[str, dict[str, object]] = {}
    aim_control_chain_steps = 0
    aim_control_calibration_samples = 0
    aim_control_delta_angles: list[float] = []
    aim_control_coarse_delta_angles: list[float] = []
    aim_control_target_prediction_requested_delta_angles: list[float] = []
    aim_control_prediction_errors: list[float] = []
    aim_control_final_errors: list[float] = []
    aim_control_final_coarse_errors: list[float] = []
    aim_control_final_target_prediction_errors: list[float] = []
    power_result_rows = 0
    power_result_duplicate_rows = 0
    power_result_missing_shot_id_rows = 0
    power_result_update_rows = 0
    power_result_log_ids: set[str] = set()
    power_result_update_ids: set[str] = set()
    final_power_results: dict[str, dict[str, object]] = {}
    power_result_trainable_rows = 0
    power_requested_values: list[float] = []
    power_executed_values: list[float] = []
    power_target_potted_counts: Counter[str] = Counter()
    start_flow_taps = 0
    cue_trial_taps = 0
    llm_latencies: list[float] = []
    latency_fields = [
        "capture_ms",
        "local_detect_ms",
        "encode_ms",
        "vlm_ms",
        "fallback_ms",
        "execute_ms",
        "verify_ms",
        "post_wait_ms",
        "total_step_ms",
    ]
    latency_values: dict[str, list[float]] = {field: [] for field in latency_fields}
    latency_action_rows = 0
    estimated_legacy_post_wait_ms = 0.0
    powers: list[float] = []
    action_counts: Counter[str] = Counter()
    status_counts: Counter[str] = Counter()
    fast_source_counts: Counter[str] = Counter()
    training_target_lock_source_counts: Counter[str] = Counter()
    training_target_lock_steps = 0
    training_keep_current_direction_full_power_steps = 0
    training_shot_deadline_fallback_steps = 0
    training_active_turn_wait_forbidden_steps = 0
    training_final_aim_attempt_steps = 0
    training_turn_shot_elapsed_ms: list[float] = []
    training_target_switch_step_ids: list[str] = []
    last_training_target_lock_center: tuple[float, float] | None = None
    final_state = None
    terminal_reason = None
    if trajectory.exists():
        for line in trajectory.read_text(encoding="utf-8").splitlines():
            if not line.strip():
                continue
            row = json.loads(line)
            steps += 1
            if row.get("screen_state"):
                final_state = row.get("screen_state")
            terminal_text = " ".join(str(row.get(key) or "") for key in ["event", "status", "stopped_by"])
            if any(
                marker in terminal_text.lower()
                for marker in [
                    "review_required",
                    "shot_limit",
                    "challenge_miss",
                    "training_arena_cleared",
                    "challenge_success",
                    "max_misses",
                ]
            ):
                terminal_reason = terminal_text.strip()
            action = row.get("action") or {}
            action_name = str(row.get("action_name") or "unknown")
            action_counts[action_name] += 1
            latency_record = row.get("latency") or {}
            if isinstance(latency_record, dict) and "action_name" in row:
                latency_action_rows += 1
                if action_name.lower() not in {"finish", "askhuman", "ask_human"}:
                    estimated_legacy_post_wait_ms += 1200.0
                for field in latency_fields:
                    try:
                        latency_values[field].append(float(latency_record.get(field)))
                    except (TypeError, ValueError):
                        pass
            status = str(action.get("status") or "")
            status_counts[status or "unknown"] += 1
            decision_source = str(
                row.get("fast_decision_source")
                or (row.get("fast_decision") or {}).get("source")
                or row.get("fastDecisionSource")
                or ""
            )
            if decision_source:
                fast_source_counts[decision_source] += 1
            if decision_source in {
                "local_geometry_candidate",
                "timeout_local_geometry_candidate",
                "timeout_llm_candidate_local_geometry",
            }:
                local_geometry_candidate_step_ids.add(str(row.get("step") or steps))
            if decision_source in {
                "timeout_local_geometry_candidate",
                "timeout_llm_candidate_local_geometry",
            }:
                timeout_local_geometry_step_ids.add(str(row.get("step") or steps))
            if decision_source in LOCAL_GEOMETRY_OBSERVE_SOURCES:
                step_id = str(row.get("step") or steps)
                local_geometry_observe_step_ids.add(step_id)
                raw_decision = parse_json_object(row.get("raw_answer"))
                update_observe_record(
                    local_geometry_observe_records,
                    step_id,
                    decision_source,
                    row.get("reason") or raw_decision.get("reason"),
                    raw_decision,
                )
            step_id = str(row.get("step") or steps)
            add_runtime_candidate_rejection(
                runtime_candidate_rejected_records,
                read_runtime_candidate_rejection(row, step_id, "trajectory_top_level"),
            )
            raw_decision = parse_json_object(row.get("raw_answer"))
            training_lock_source = str(
                first_present(raw_decision, "trainingTargetLockSource", "training_target_lock_source") or ""
            ).strip()
            if training_lock_source:
                training_target_lock_source_counts[training_lock_source] += 1
            if as_bool(first_present(raw_decision, "trainingKeepCurrentDirectionFullPower", "training_keep_current_direction_full_power")) is True:
                training_keep_current_direction_full_power_steps += 1
            if as_bool(first_present(raw_decision, "trainingShotDeadlineFallback", "training_shot_deadline_fallback")) is True:
                training_shot_deadline_fallback_steps += 1
            if as_bool(first_present(raw_decision, "trainingActiveTurnWaitForbidden", "training_active_turn_wait_forbidden")) is True:
                training_active_turn_wait_forbidden_steps += 1
            if as_bool(first_present(raw_decision, "trainingFinalAimAttempt", "training_final_aim_attempt")) is True:
                training_final_aim_attempt_steps += 1
            training_turn_elapsed = as_float(first_present(raw_decision, "trainingTurnElapsedMsBeforeAction", "training_turn_elapsed_ms_before_action"))
            if training_turn_elapsed is not None and is_shot_attempt_status(status):
                execute_elapsed = as_float(latency_record.get("execute_ms")) or 0.0
                training_turn_shot_elapsed_ms.append(training_turn_elapsed + execute_elapsed)
            training_lock_center = first_present(raw_decision, "trainingTargetBallLockCenter", "training_target_ball_lock_center")
            if isinstance(training_lock_center, dict):
                lock_x = as_float(training_lock_center.get("x"))
                lock_y = as_float(training_lock_center.get("y"))
                if lock_x is not None and lock_y is not None:
                    training_target_lock_steps += 1
                    if last_training_target_lock_center is not None:
                        delta_x = lock_x - last_training_target_lock_center[0]
                        delta_y = lock_y - last_training_target_lock_center[1]
                        if delta_x * delta_x + delta_y * delta_y > 45.0 * 45.0:
                            training_target_switch_step_ids.append(step_id)
                    last_training_target_lock_center = (lock_x, lock_y)
            add_runtime_candidate_rejection(
                runtime_candidate_rejected_records,
                read_runtime_candidate_rejection(raw_decision, step_id, "trajectory_raw_decision"),
            )
            add_runtime_candidate_rejection(
                runtime_candidate_rejected_records,
                read_action_runtime_candidate_rejection(row, step_id),
            )
            try:
                latency = float(row.get("llm_latency_ms"))
                llm_latencies.append(latency)
                if latency >= 24900:
                    timeout_step_ids.add(str(row.get("step") or steps))
            except (TypeError, ValueError):
                pass
            row_status = str(row.get("status") or "")
            if row_status == "fast_timeout_fallback" or str(row.get("screen_state") or "") == "FAST_VLM_TIMEOUT_POWER_SHOT":
                timeout_step_ids.add(str(row.get("step") or steps))
            coordinates = action.get("coordinates") or {}
            try:
                if coordinates.get("power") is not None:
                    powers.append(float(coordinates.get("power")))
            except (TypeError, ValueError):
                pass
            verification = row.get("action_verification") or {}
            if is_shot_attempt_status(status):
                shot_steps += 1
                last_training_target_lock_center = None
                if verification.get("changed") is True or "success" in status:
                    effective_shot_steps += 1
            if action_name == "localAimScan":
                local_aim_steps += 1
            blocked_direction = row.get("local_geometry_execution_blocked") is True or "gate_disabled" in status
            if blocked_direction:
                blocked_direction_steps += 1
            executed_direction = is_executed_direction_status(status) and not blocked_direction
            if executed_direction:
                executed_direction_steps += 1
            if (action_name == "localAimScan" and not blocked_direction) or executed_direction:
                active_turn_shot_steps += 1
            if row.get("screen_state") == "RANKED_LOBBY" and action_name == "tap":
                start_flow_taps += 1
            if row.get("screen_state") == "CUE_TRIAL_POPUP" and action_name == "tap":
                cue_trial_taps += 1
    sample_rows = 0
    active_turn_success_outcomes = 0
    active_turn_failure_outcomes = 0
    labeled_source = labeled_samples if labeled_samples.exists() else samples
    if labeled_source.exists():
        for line in labeled_source.read_text(encoding="utf-8").splitlines():
            if not line.strip():
                continue
            sample_rows += 1
            sample = json.loads(line)
            decision = sample.get("vlm_decision") or {}
            features = sample.get("features") or {}
            execution = sample.get("execution") or {}
            labels = sample.get("labels") or {}
            chain = aim_control_chain(sample)
            power_log = power_result_log(sample)
            update_log = power_result_update(sample)
            legacy_update_log = power_log if power_log and not is_true_power_result_log(sample, power_log) else {}
            if power_log and is_true_power_result_log(sample, power_log):
                power_result_rows += 1
                if not first_present(power_log, "shot_id", "shotId"):
                    power_result_missing_shot_id_rows += 1
                shot_id = power_shot_id(sample, power_log)
                if shot_id in power_result_log_ids:
                    power_result_duplicate_rows += 1
                power_result_log_ids.add(shot_id)
                final_power_results[shot_id] = merge_power_result(final_power_results.get(shot_id), power_log)
            for result_update in (update_log, legacy_update_log):
                if not result_update:
                    continue
                power_result_update_rows += 1
                shot_id = power_shot_id(sample, result_update)
                power_result_update_ids.add(shot_id)
                final_power_results[shot_id] = merge_power_result(final_power_results.get(shot_id), result_update)
            if chain:
                aim_control_chain_steps += 1
                aim_control_calibration_samples += aim_control_calibration_count(sample)
                summary = aim_control_summary(sample)
                delta_angle = as_float(summary.get("delta_angle_deg"))
                coarse_delta_angle = as_float(summary.get("coarse_delta_angle_deg"))
                if coarse_delta_angle is None:
                    coarse_delta_angle = delta_angle
                target_prediction_requested_delta = aim_target_prediction_requested_delta(sample)
                final_error = as_float(summary.get("final_angle_error_deg"))
                prediction_error = as_float(summary.get("target_prediction_error_deg"))
                final_coarse_error = as_float(summary.get("final_coarse_aim_error_deg"))
                if final_coarse_error is None:
                    final_coarse_error = final_error
                final_target_prediction_error = aim_final_target_prediction_error(sample)
                if delta_angle is not None:
                    aim_control_delta_angles.append(delta_angle)
                if coarse_delta_angle is not None:
                    aim_control_coarse_delta_angles.append(coarse_delta_angle)
                if target_prediction_requested_delta is not None:
                    aim_control_target_prediction_requested_delta_angles.append(target_prediction_requested_delta)
                if prediction_error is not None:
                    aim_control_prediction_errors.append(prediction_error)
                if final_error is not None:
                    aim_control_final_errors.append(final_error)
                if final_coarse_error is not None:
                    aim_control_final_coarse_errors.append(final_coarse_error)
                if final_target_prediction_error is not None:
                    aim_control_final_target_prediction_errors.append(final_target_prediction_error)
            if (features.get("shot_candidate_count") or 0):
                candidate_sample_steps += 1
            shot_candidates = features.get("shot_candidates") or []
            if isinstance(shot_candidates, list):
                for candidate in shot_candidates:
                    if not isinstance(candidate, dict):
                        continue
                    if str(candidate.get("source") or "") != "local_geometry":
                        continue
                    shot_candidate_entries += 1
                    reject_reason = normalize_candidate_reject_reason(candidate)
                    if reject_reason:
                        shot_candidate_rejected_entries += 1
                        shot_candidate_reject_counts[reject_reason] += 1
            if features.get("selected_shot_candidate"):
                selected_candidate_steps += 1
            if str(decision.get("fast_policy_action_override") or "") in {"candidate_ranker_selected_shot", "local_geometry_candidate_selected_shot"}:
                candidate_override_steps += 1
            if decision.get("safety_power_cap") is True:
                safety_cap_steps += 1
            if decision.get("ranked_unclear_target_shot") is True:
                ranked_unclear_target_steps += 1
            source = str(decision.get("fast_decision_source") or "")
            if source in {
                "local_geometry_candidate",
                "timeout_local_geometry_candidate",
                "timeout_llm_candidate_local_geometry",
            }:
                local_geometry_candidate_step_ids.add(str(sample.get("step") or sample_rows))
            if source in {
                "timeout_local_geometry_candidate",
                "timeout_llm_candidate_local_geometry",
            }:
                timeout_local_geometry_step_ids.add(str(sample.get("step") or sample_rows))
            if source in LOCAL_GEOMETRY_OBSERVE_SOURCES:
                step_id = str(sample.get("step") or sample_rows)
                local_geometry_observe_step_ids.add(step_id)
                best_candidate = features.get("best_shot_candidate")
                update_observe_record(
                    local_geometry_observe_records,
                    step_id,
                    source,
                    decision.get("reason"),
                    best_candidate=best_candidate if isinstance(best_candidate, dict) else None,
                )
            step_id = str(sample.get("step") or sample_rows)
            add_runtime_candidate_rejection(
                runtime_candidate_rejected_records,
                read_runtime_candidate_rejection(features, step_id, "sample_features"),
            )
            add_runtime_candidate_rejection(
                runtime_candidate_rejected_records,
                read_runtime_candidate_rejection(decision, step_id, "sample_vlm_decision"),
            )
            is_fallback = decision.get("ranked_unclear_target_shot") is True or source in {"timeout_fallback", "local_ranked_repeat_policy", "local_safety_policy"}
            if is_fallback and sample.get("sample_type") == "shot_attempt":
                fallback_shot_steps += 1
                verification = execution.get("verification") or {}
                if verification.get("changed") is False or labels.get("trainable_role") == "not_trainable" or "not_trainable_fallback" in (labels.get("detected_issues") or []):
                    ineffective_fallback_steps += 1
            active_aim = features.get("active_aim_executed") is True or str((decision.get("action") or "")).lower() == "localaimscan"
            if active_aim and labels.get("outcome") == "success":
                active_turn_success_outcomes += 1
            if active_aim and labels.get("outcome") in {"miss", "foul"}:
                active_turn_failure_outcomes += 1
    avg_latency = round(sum(llm_latencies) / len(llm_latencies), 1) if llm_latencies else None
    latency_avg_ms = {
        field: round(sum(values) / len(values), 1)
        for field, values in latency_values.items()
        if values
    }
    actual_post_wait_ms = sum(latency_values.get("post_wait_ms") or [])
    estimated_post_wait_saved_ms = max(0.0, estimated_legacy_post_wait_ms - actual_post_wait_ms)
    for result in final_power_results.values():
        requested_power = as_float(result.get("requested_power"))
        executed_power = as_float(result.get("executed_power"))
        if requested_power is not None:
            power_requested_values.append(requested_power)
        if executed_power is not None:
            power_executed_values.append(executed_power)
        if result.get("power_trainable") is True:
            power_result_trainable_rows += 1
        power_target_potted_counts[str(result.get("target_potted"))] += 1
    candidate_rejected_records = list(runtime_candidate_rejected_records.values())
    candidate_rejected_id_counter: Counter[str] = Counter()
    candidate_rejected_cumulative_id_counter: Counter[str] = Counter()
    candidate_rejected_unknown_id_entries = 0
    for record in candidate_rejected_records:
        ids = record.get("candidate_ids")
        candidate_ids = ids if isinstance(ids, list) else []
        current_candidate_id = str(record.get("candidate_id") or "").strip()
        if current_candidate_id:
            candidate_rejected_id_counter[current_candidate_id] += 1
        else:
            candidate_rejected_unknown_id_entries += 1
        for candidate_id in candidate_ids:
            candidate_rejected_cumulative_id_counter[str(candidate_id)] += 1
    replan_requested_steps = {
        str(record.get("step"))
        for record in candidate_rejected_records
        if str(record.get("replan_action") or "") == "REJECT_CURRENT_CANDIDATE_AND_REPLAN"
    }
    median_power = None
    if powers:
        sorted_powers = sorted(powers)
        median_power = round(sorted_powers[len(sorted_powers) // 2], 3)
    return {
        "session_dir": str(session_dir),
        "steps": steps,
        "shot_steps": shot_steps,
        "effective_shot_steps": effective_shot_steps,
        "local_aim_steps": local_aim_steps,
        "executed_direction_steps": executed_direction_steps,
        "blocked_direction_steps": blocked_direction_steps,
        "active_turn_shot_steps": active_turn_shot_steps,
        "active_turn_success_outcomes": active_turn_success_outcomes,
        "active_turn_failure_outcomes": active_turn_failure_outcomes,
        "safety_cap_steps": safety_cap_steps,
        "ranked_unclear_target_steps": ranked_unclear_target_steps,
        "fallback_shot_steps": fallback_shot_steps,
        "ineffective_fallback_steps": ineffective_fallback_steps,
        "timeout_like_steps": len(timeout_step_ids),
        "candidate_sample_steps": candidate_sample_steps,
        "selected_candidate_steps": selected_candidate_steps,
        "candidate_override_steps": candidate_override_steps,
        "local_geometry_candidate_steps": len(local_geometry_candidate_step_ids),
        "timeout_local_geometry_steps": len(timeout_local_geometry_step_ids),
        "local_geometry_observe_steps": len(local_geometry_observe_step_ids),
        "local_geometry_observe_analysis": build_observe_analysis(local_geometry_observe_records),
        "shot_candidate_entries": shot_candidate_entries,
        "shot_candidate_rejected_entries": shot_candidate_rejected_entries,
        "shot_candidate_reject_reason_counts": dict(shot_candidate_reject_counts),
        "candidate_rejected_entries": len(candidate_rejected_records),
        "candidate_rejected_entries_with_id": sum(candidate_rejected_id_counter.values()),
        "candidate_rejected_unknown_id_entries": candidate_rejected_unknown_id_entries,
        "candidate_rejected_ids": sorted(candidate_rejected_id_counter),
        "candidate_rejected_id_counts": dict(candidate_rejected_id_counter),
        "candidate_rejected_cumulative_ids": sorted(candidate_rejected_cumulative_id_counter),
        "candidate_rejected_cumulative_id_counts": dict(candidate_rejected_cumulative_id_counter),
        "replan_requested_steps": len(replan_requested_steps),
        "aim_control_chain_steps": aim_control_chain_steps,
        "aim_control_calibration_samples": aim_control_calibration_samples,
        "aim_control_delta_angle_deg": numeric_summary(aim_control_delta_angles),
        "aim_control_coarse_delta_angle_deg": numeric_summary(aim_control_coarse_delta_angles),
        "aim_control_target_prediction_requested_delta_deg": numeric_summary(aim_control_target_prediction_requested_delta_angles),
        "aim_control_target_prediction_error_deg": numeric_summary(aim_control_prediction_errors),
        "aim_control_final_angle_error_deg": numeric_summary(aim_control_final_errors),
        "aim_control_final_coarse_aim_error_deg": numeric_summary(aim_control_final_coarse_errors),
        "aim_control_final_target_prediction_error_deg": numeric_summary(aim_control_final_target_prediction_errors),
        "power_result_rows": power_result_rows,
        "power_result_log_rows": power_result_rows,
        "power_result_unique_shot_ids": len(power_result_log_ids),
        "power_result_duplicate_rows": power_result_duplicate_rows,
        "power_result_missing_shot_id_rows": power_result_missing_shot_id_rows,
        "power_result_update_rows": power_result_update_rows,
        "power_result_update_unique_shot_ids": len(power_result_update_ids),
        "power_result_final_rows": len(final_power_results),
        "power_result_trainable_rows": power_result_trainable_rows,
        "power_result_requested_power": numeric_summary(power_requested_values),
        "power_result_executed_power": numeric_summary(power_executed_values),
        "power_result_target_potted_counts": dict(power_target_potted_counts),
        "avg_llm_latency_ms": avg_latency,
        "max_llm_latency_ms": max(llm_latencies) if llm_latencies else None,
        "latency_action_rows": latency_action_rows,
        "latency_avg_ms": latency_avg_ms,
        "actual_post_wait_ms": round(actual_post_wait_ms, 1),
        "estimated_legacy_post_wait_ms": round(estimated_legacy_post_wait_ms, 1),
        "estimated_post_wait_saved_ms": round(estimated_post_wait_saved_ms, 1),
        "median_power": median_power,
        "start_flow_taps": start_flow_taps,
        "cue_trial_taps": cue_trial_taps,
        "action_counts": dict(action_counts),
        "status_counts": dict(status_counts),
        "fast_source_counts": dict(fast_source_counts),
        "training_target_lock_steps": training_target_lock_steps,
        "training_target_lock_source_counts": dict(training_target_lock_source_counts),
        "training_keep_current_direction_full_power_steps": training_keep_current_direction_full_power_steps,
        "training_shot_deadline_fallback_steps": training_shot_deadline_fallback_steps,
        "training_active_turn_wait_forbidden_steps": training_active_turn_wait_forbidden_steps,
        "training_final_aim_attempt_steps": training_final_aim_attempt_steps,
        "training_turn_shot_elapsed_ms": numeric_summary(training_turn_shot_elapsed_ms),
        "training_target_switch_steps": len(training_target_switch_step_ids),
        "training_target_switch_step_ids": training_target_switch_step_ids,
        "training_samples": sample_rows,
        "final_state": final_state,
        "terminal_reason": terminal_reason,
    }


def main() -> int:
    args = parse_args()
    if args.games < 1:
        raise SystemExit("--games 必须 >= 1")
    summaries: list[dict[str, object]] = []
    before = latest_remote_session()
    print("REMOTE_LATEST_BEFORE", before)
    for index in range(1, args.games + 1):
        print(f"\n=== ranked collection game {index}/{args.games} ===")
        if args.confirm_settlement:
            clear_settlement_dialog()
            time.sleep(2)
        before_game = latest_remote_session()
        run_ranked_match(args.wait_timeout)
        after_game = latest_remote_session()
        if not after_game:
            raise RuntimeError("没有找到远端 session")
        if before_game == after_game:
            message = f"latest session did not change: {after_game}; game may not have started or logs are stale"
            if not args.allow_stale_session:
                raise RuntimeError(message)
            print(f"WARN {message}")
        local_session = pull_session(after_game, args.pull_root)
        artifacts = review_session(local_session, args.skip_review, args.max_review_items)
        summary = summarize_session(local_session)
        summary.update({key: str(value) if value else None for key, value in artifacts.items()})
        summaries.append(summary)
        print("SESSION_SUMMARY", json.dumps(summary, ensure_ascii=False))
    if not args.skip_review:
        rebuild_dataset(args.dataset_dir)
    summary_path = (REPO_ROOT / args.pull_root / f"collection_summary_{datetime.now().strftime('%Y%m%d_%H%M%S')}.json").resolve()
    summary_path.parent.mkdir(parents=True, exist_ok=True)
    summary_path.write_text(json.dumps(summaries, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("COLLECTION_SUMMARY", summary_path)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
