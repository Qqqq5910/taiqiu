"""Fast, auditable closure for a manually verified challenge success."""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from datetime import datetime
from pathlib import Path
from typing import Any


if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8")


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="补录人工确认的超级台球大师闯关成功结果")
    parser.add_argument("session", type=Path, help="包含 training_samples.jsonl 的单局目录")
    parser.add_argument("--evidence", type=Path, required=True, help="填写球局信息成功页截图")
    parser.add_argument("--confirm-success", action="store_true", help="确认截图确为填写球局信息成功页")
    parser.add_argument("--previous-shot-step", type=int, help="要回写的上一杆；默认最后一杆")
    parser.add_argument("--correct-power", type=float, help="覆盖记录中的力度，范围 0~1")
    parser.add_argument("--observed-at", help="成功页观察到的 ISO 8601 时间；默认当前本地时间")
    return parser.parse_args()


def read_jsonl(path: Path) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    for line_number, line in enumerate(path.read_text(encoding="utf-8-sig").splitlines(), start=1):
        if not line.strip():
            continue
        try:
            row = json.loads(line)
        except json.JSONDecodeError as error:
            raise ValueError(f"无法解析 {path} 第 {line_number} 行 JSON") from error
        if not isinstance(row, dict):
            raise ValueError(f"{path} 第 {line_number} 行必须是 JSON 对象")
        rows.append(row)
    return rows


def write_jsonl(path: Path, rows: list[dict[str, Any]]) -> None:
    body = "\n".join(json.dumps(row, ensure_ascii=False, separators=(",", ":")) for row in rows)
    path.write_text(f"{body}\n", encoding="utf-8")


def nested(row: dict[str, Any], *keys: str) -> Any:
    value: Any = row
    for key in keys:
        if not isinstance(value, dict):
            return None
        value = value.get(key)
    return value


def number_in_range(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    try:
        numeric = float(value)
    except (TypeError, ValueError):
        return None
    return numeric if 0.0 <= numeric <= 1.0 else None


def infer_power(shot: dict[str, Any], override: float | None) -> float | None:
    if override is not None:
        value = number_in_range(override)
        if value is None:
            raise ValueError("--correct-power 必须在 0 到 1 之间")
        return value
    for path in [
        ("execution", "coordinates", "shotPower"),
        ("execution", "coordinates", "shot", "executedPower"),
        ("execution", "coordinates", "shot", "requestedPower"),
        ("execution", "coordinates", "shot", "power"),
        ("execution", "executed_power"),
        ("execution", "requested_power"),
        ("execution", "shot_power"),
        ("vlm_decision", "power"),
    ]:
        value = number_in_range(nested(shot, *path))
        if value is not None:
            return value
    detail = str(nested(shot, "execution", "detail") or "")
    match = re.search(r"\bpower=([01](?:\.\d+)?)\b", detail)
    return number_in_range(match.group(1)) if match else None


def is_executed_shot_sample(row: dict[str, Any]) -> bool:
    if row.get("sample_type") == "shot_attempt":
        return True
    if row.get("sample_type") != "aim_alignment":
        return False
    execution = row.get("execution") if isinstance(row.get("execution"), dict) else {}
    coordinates = execution.get("coordinates") if isinstance(execution.get("coordinates"), dict) else {}
    return execution.get("performed") is True and isinstance(coordinates.get("shot"), dict)


def find_shot(rows: list[dict[str, Any]], requested_step: int | None) -> dict[str, Any]:
    shots = [row for row in rows if is_executed_shot_sample(row)]
    if requested_step is not None:
        shots = [row for row in shots if int(row.get("step") or -1) == requested_step]
    if not shots:
        raise ValueError("未找到要回写的实际击球样本")
    return max(shots, key=lambda row: int(row.get("step") or -1))


def resolve_evidence(session: Path, evidence: Path) -> Path:
    candidates = [session / evidence, evidence] if not evidence.is_absolute() else [evidence]
    for candidate in candidates:
        if candidate.is_file():
            return candidate.resolve()
    raise ValueError(f"找不到成功页截图：{evidence}")


def has_terminal_review(rows: list[dict[str, Any]], shot_step: int) -> bool:
    for row in rows:
        if row.get("sample_type") != "post_shot_review":
            continue
        if int(row.get("linked_previous_shot_step") or -1) != shot_step:
            continue
        if nested(row, "features", "manual_success_verified"):
            continue
        outcome = str(nested(row, "labels", "outcome") or row.get("outcome") or "")
        if outcome in {"success", "miss", "foul"}:
            return True
    return False


def find_manual_bridge(rows: list[dict[str, Any]], shot_step: int) -> dict[str, Any] | None:
    for row in reversed(rows):
        if row.get("sample_type") != "post_shot_review":
            continue
        if int(row.get("linked_previous_shot_step") or -1) != shot_step:
            continue
        if nested(row, "features", "manual_success_verified"):
            return row
    return None


def max_step(*collections: list[dict[str, Any]]) -> int:
    values: list[int] = []
    for rows in collections:
        for row in rows:
            try:
                values.append(int(row.get("step") or 0))
            except (TypeError, ValueError):
                continue
    return max(values, default=0)


def is_aligned(shot: dict[str, Any]) -> bool:
    alignment = nested(shot, "execution", "coordinates", "confirmation", "aligned")
    if isinstance(alignment, bool):
        return alignment
    return "confirmation aligned=true" in str(nested(shot, "execution", "detail") or "")


def target_prediction_confirmed(shot: dict[str, Any]) -> bool:
    prediction = nested(shot, "execution", "coordinates", "confirmation", "directTargetPrediction", "aligned")
    if isinstance(prediction, bool):
        return prediction
    detail = str(nested(shot, "execution", "detail") or "")
    return "targetPotPathConfirmed=true" in detail and "targetLineEntersSafePocketZone=true" in detail


def make_bridge(
    shot: dict[str, Any],
    completion_step: int,
    evidence: Path,
    observed_at: str,
    power: float | None,
) -> dict[str, Any]:
    session_id = str(shot.get("session_id") or "")
    shot_step = int(shot.get("step") or 0)
    decision = shot.get("vlm_decision") if isinstance(shot.get("vlm_decision"), dict) else {}
    execution = shot.get("execution") if isinstance(shot.get("execution"), dict) else {}
    action_name = str(decision.get("action") or shot.get("action_name") or "unknown")
    action_status = str(execution.get("status") or "unknown")
    aligned = is_aligned(shot)
    evidence_data = {
        "source": "operator_observed_phone",
        "criterion": "填写球局信息弹窗",
        "screenshot": str(evidence),
        "observed_at": observed_at,
        "host_timeout_prevented_original_terminal_log": True,
    }
    return {
        "schema_version": 1,
        "sample_type": "post_shot_review",
        "label_status": "unlabeled",
        "needs_llm_review": False,
        "session_id": session_id,
        "step": completion_step,
        "game": shot.get("game"),
        "game_mode": shot.get("game_mode"),
        "environment_mode": shot.get("environment_mode"),
        "policy_scope": shot.get("policy_scope"),
        "goal": shot.get("goal"),
        "model": shot.get("model"),
        "screen": {"state": "CHALLENGE_SUCCESS", "screenshot": str(evidence)},
        "features": {
            "power_result_update": {
                "schema_version": "power_result_log_v1",
                "shot_id": f"{session_id}:shot_{shot_step}",
                "shot_fired": True,
                "result_source": "manual_phone_success_screen_verification",
                "result_update_count": 1,
                "source_step": shot_step,
                "action_name": action_name,
                "action_status": action_status,
                "requested_power": power,
                "executed_power": power,
                "alignment_confirmed": aligned,
                "final_angle_error_deg": 0.0 if aligned else None,
                "target_potted": True,
                "power_trainable": power is not None,
                "training_boundary": "record_only_not_used_by_fast_policy",
                "manual_success_verified": True,
                "evidence_screenshot": str(evidence),
            },
            "manual_success_verified": True,
            "manual_success_evidence": evidence_data,
        },
        "execution": {
            "status": "manual_challenge_prior_shot_success_verified",
            "performed": False,
            "detail": (
                f"Operator verified the Fill Game Info success form after shot {shot_step}; "
                "this record preserves the terminal result without executing a UI action."
            ),
            "coordinates": {},
            "verification": {
                "checked": True,
                "changed": True,
                "detail": "Manual visual verification of the Fill Game Info success form.",
            },
            "llm_latency_ms": None,
        },
        "labels": {"outcome": "success", "miss_count": 0, "manual_success_verified": True},
        "timestamp": int(datetime.fromisoformat(observed_at).timestamp() * 1000),
        "linked_previous_shot_step": shot_step,
    }


def make_review(shot: dict[str, Any], bridge: dict[str, Any], evidence: Path, power: float | None) -> dict[str, Any]:
    decision = shot.get("vlm_decision") if isinstance(shot.get("vlm_decision"), dict) else {}
    action_name = str(decision.get("action") or shot.get("action_name") or "unknown")
    should_aim = action_name == "localAimScan"
    review = {
        "label_status": "reviewed",
        "trainable": True,
        "outcome": "success",
        "failure_reason": "unknown",
        "angle_label": "aligned" if should_aim else "unknown",
        "power_label": "good" if power is not None else "unknown",
        "strategy_label": "pot",
        "detected_issues": [],
        "correct_action": action_name,
        "correct_power": power,
        "should_aim": should_aim,
        "should_keep_current_direction": False,
        "direction_label": "aim_required" if should_aim else "keep_current_direction",
        "target_lock_label": "same_target",
        "should_lock_target": True,
        "aim_adjustment_required_but_skipped": False,
        "target_prediction_confirmed": target_prediction_confirmed(shot),
        "best_candidate_id": None,
        "candidate_rankings": [],
        "correct_delta_angle_deg": None,
        "final_angle_error_deg": 0.0 if is_aligned(shot) else None,
        "aim_control_trainable": should_aim and target_prediction_confirmed(shot),
        "aim_control_feedback": "Manual Fill Game Info success verification closed the prior local shot outcome.",
        "trainable_role": "positive",
        "target_quality": 0.99,
        "confidence": 1.0,
        "teacher_notes": (
            f"Manual phone evidence confirmed the Fill Game Info success form after shot {shot.get('step')}. "
            f"Success screenshot: {evidence}. The original terminal record was missing because the host timed out."
        ),
    }
    return {
        "schema_version": 1,
        "review_type": "manual_phone_success_verification",
        "reviewer": "operator_observed_phone",
        "session_id": bridge["session_id"],
        "step": bridge["step"],
        "sample_type": "post_shot_review",
        "previous_shot_step": bridge["linked_previous_shot_step"],
        "evidence_screenshot": str(evidence),
        "review": review,
    }


def record_manual_success(
    session: Path,
    evidence: Path,
    *,
    previous_shot_step: int | None = None,
    correct_power: float | None = None,
    observed_at: str | None = None,
) -> dict[str, Any]:
    session_dir = session.resolve()
    training_path = session_dir / "training_samples.jsonl"
    trajectory_path = session_dir / "trajectory.jsonl"
    if not training_path.is_file() or not trajectory_path.is_file():
        raise ValueError("session 目录必须同时包含 training_samples.jsonl 和 trajectory.jsonl")

    evidence_path = resolve_evidence(session_dir, evidence)
    training_rows = read_jsonl(training_path)
    trajectory_rows = read_jsonl(trajectory_path)
    shot = find_shot(training_rows, previous_shot_step)
    shot_step = int(shot.get("step") or 0)
    if has_terminal_review(training_rows, shot_step):
        raise ValueError(f"step {shot_step} 已有终局复盘，无需补录人工成功")

    bridge = find_manual_bridge(training_rows, shot_step)
    power = infer_power(shot, correct_power)
    bridge_created = bridge is None
    if bridge is None:
        observed = observed_at or datetime.now().astimezone().isoformat()
        bridge = make_bridge(shot, max_step(training_rows, trajectory_rows) + 1, evidence_path, observed, power)
        trajectory_completion = {
            "step": bridge["step"],
            "event": "manual_challenge_success_verified",
            "status": "prior_shot_success_screen",
            "screen_state": "CHALLENGE_SUCCESS",
            "action_name": "finish",
            "outcome": "success",
            "challenge_prior_shot_step": shot_step,
            "success_evidence": bridge["features"]["manual_success_evidence"],
            "power_result_update": bridge["features"]["power_result_update"],
            "timestamp": bridge["timestamp"],
        }
        write_jsonl(training_path, [*training_rows, bridge])
        write_jsonl(trajectory_path, [*trajectory_rows, trajectory_completion])

    review_path = session_dir / "manual_success_review.jsonl"
    output_path = session_dir / "labeled_training_samples.jsonl"
    report_path = session_dir / "review_merge_report.json"
    write_jsonl(review_path, [make_review(shot, bridge, evidence_path, power)])
    command = [
        sys.executable,
        str(Path(__file__).with_name("apply_super_billiards_reviews.py")),
        str(training_path),
        str(review_path),
        "--output",
        str(output_path),
        "--report",
        str(report_path),
    ]
    subprocess.run(command, check=True)
    return {
        "session_id": bridge["session_id"],
        "previous_shot_step": shot_step,
        "completion_step": bridge["step"],
        "power": power,
        "bridge_created": bridge_created,
        "review_file": str(review_path),
        "output_file": str(output_path),
        "report_file": str(report_path),
    }


def main() -> int:
    args = parse_args()
    if not args.confirm_success:
        print("错误: 为避免误标，请在已看到填写球局信息成功页后加 --confirm-success", file=sys.stderr)
        return 2
    try:
        result = record_manual_success(
            args.session,
            args.evidence,
            previous_shot_step=args.previous_shot_step,
            correct_power=args.correct_power,
            observed_at=args.observed_at,
        )
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        print(f"错误: {error}", file=sys.stderr)
        return 2
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
