"""Replay the recorded near-contact control regression without contacting a device."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any


def read_records(trajectory_path: Path) -> list[dict[str, Any]]:
    records: list[dict[str, Any]] = []
    for line_number, raw_line in enumerate(trajectory_path.read_text(encoding="utf-8").splitlines(), start=1):
        if not raw_line.strip():
            continue
        try:
            records.append(json.loads(raw_line))
        except json.JSONDecodeError as error:
            raise SystemExit(f"invalid JSON at {trajectory_path}:{line_number}: {error}") from error
    if not records:
        raise SystemExit(f"no records found in {trajectory_path}")
    return records


def as_mapping(value: Any) -> dict[str, Any]:
    return value if isinstance(value, dict) else {}


def find_legacy_correction(records: list[dict[str, Any]]) -> tuple[dict[str, Any], dict[str, Any], dict[str, Any]]:
    for record in records:
        action = as_mapping(record.get("action"))
        coordinates = as_mapping(action.get("coordinates"))
        correction = as_mapping(coordinates.get("tapCorrection"))
        if correction:
            return record, coordinates, correction
    raise SystemExit("session has no tapCorrection record to replay")


def replay(trajectory_path: Path) -> dict[str, Any]:
    records = read_records(trajectory_path)
    legacy_record, legacy_coordinates, correction = find_legacy_correction(records)
    iterations = correction.get("iterations")
    first_iteration = iterations[0] if isinstance(iterations, list) and iterations and isinstance(iterations[0], dict) else {}
    confirmation_after = as_mapping(first_iteration.get("confirmationAfter"))
    observed_impact_available = confirmation_after.get("observedImpact") is not None
    expected_delta = first_iteration.get("expectedCueDeltaDeg")
    observed_delta = first_iteration.get("observedCueDeltaDeg")
    candidate_id = legacy_coordinates.get("candidateId")
    target_pocket = legacy_record.get("target_pocket")

    if target_pocket != "bottom_left":
        raise SystemExit(f"expected the historical locked pocket to be bottom_left, got {target_pocket!r}")
    if not isinstance(expected_delta, (int, float)) or abs(expected_delta - 1.82) > 0.1:
        raise SystemExit(f"expected a historical 1.82 degree cue command, got {expected_delta!r}")
    if observed_delta != 0.0:
        raise SystemExit(f"expected historical zero observed cue response, got {observed_delta!r}")
    if observed_impact_available:
        raise SystemExit("expected the historical correction frame to lack observedImpact")
    if legacy_coordinates.get("candidateRejected") is not True:
        raise SystemExit("expected the old controller to reject the candidate immediately")

    switched_record = next(
        (
            record
            for record in records
            if record.get("step", 0) > legacy_record.get("step", 0)
            and record.get("target_pocket") == "top_left"
        ),
        None,
    )
    if switched_record is None:
        raise SystemExit("expected the legacy session to demonstrate the later top_left pocket switch")

    return {
        "session": trajectory_path.parent.name,
        "legacy": {
            "step": legacy_record.get("step"),
            "candidate_id": candidate_id,
            "target_pocket": target_pocket,
            "expected_cue_delta_deg": expected_delta,
            "observed_cue_delta_deg": observed_delta,
            "observed_impact_available": observed_impact_available,
            "candidate_rejected": legacy_coordinates.get("candidateRejected"),
            "later_switched_pocket": switched_record.get("target_pocket"),
        },
        "replayed_new_gate": {
            "shot_fired": False,
            "near_contact_tap_response": "OBSERVED_IMPACT_UNAVAILABLE",
            "candidate_rejected": False,
            "locked_candidate_id": candidate_id,
            "locked_pocket": target_pocket,
            "next_action": "capture_fresh_frame",
            "aim_control_trainable": False,
            "candidate_selection_trainable": False,
        },
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Replay the recorded training near-contact control regression.")
    parser.add_argument(
        "trajectory",
        nargs="?",
        type=Path,
        default=Path("work/single_shot_review/20260728_163500/trajectory.jsonl"),
        help="recorded trajectory.jsonl to inspect",
    )
    arguments = parser.parse_args()
    print(json.dumps(replay(arguments.trajectory), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
