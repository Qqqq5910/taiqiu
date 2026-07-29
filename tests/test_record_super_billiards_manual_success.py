from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(REPO_ROOT / "scripts"))

from record_super_billiards_manual_success import record_manual_success


def write_jsonl(path: Path, rows: list[dict[str, object]]) -> None:
    path.write_text("\n".join(json.dumps(row) for row in rows) + "\n", encoding="utf-8")


class RecordManualSuccessTest(unittest.TestCase):
    def create_session(self, root: Path) -> Path:
        session = root / "20260728_124914"
        session.mkdir()
        shot = {
            "schema_version": 1,
            "sample_type": "shot_attempt",
            "session_id": session.name,
            "step": 1,
            "game": "超级台球大师",
            "game_mode": "challenge",
            "environment_mode": "challenge",
            "policy_scope": "shared_potting",
            "model": "gpt-5.5",
            "vlm_decision": {"action": "localAimScan", "target_ball": "red", "target_pocket": "bottom_left"},
            "execution": {
                "status": "geometry_aim_line_click_shot_success",
                "performed": True,
                "detail": "confirmation aligned=true targetPotPathConfirmed=true targetLineEntersSafePocketZone=true power=0.78",
                "coordinates": {
                    "shotPower": 0.78,
                    "confirmation": {"aligned": True, "directTargetPrediction": {"aligned": True}},
                },
            },
        }
        write_jsonl(session / "training_samples.jsonl", [shot])
        write_jsonl(session / "trajectory.jsonl", [{"step": 1, "screen_state": "MY_TURN_READY"}])
        (session / "success.png").write_bytes(b"success evidence")
        return session

    def test_records_and_merges_manual_success_idempotently(self) -> None:
        with tempfile.TemporaryDirectory() as temporary_directory:
            session = self.create_session(Path(temporary_directory))

            first = record_manual_success(session, Path("success.png"), observed_at="2026-07-28T12:50:33+08:00")
            second = record_manual_success(session, Path("success.png"), observed_at="2026-07-28T12:50:33+08:00")

            self.assertTrue(first["bridge_created"])
            self.assertFalse(second["bridge_created"])
            self.assertEqual(0.78, first["power"])

            training_rows = [json.loads(line) for line in (session / "training_samples.jsonl").read_text(encoding="utf-8").splitlines()]
            bridges = [row for row in training_rows if row.get("sample_type") == "post_shot_review"]
            self.assertEqual(1, len(bridges))
            self.assertTrue(bridges[0]["features"]["manual_success_verified"])
            self.assertTrue(bridges[0]["features"]["power_result_update"]["target_potted"])

            labeled_rows = [json.loads(line) for line in (session / "labeled_training_samples.jsonl").read_text(encoding="utf-8").splitlines()]
            labeled_shot = next(row for row in labeled_rows if row.get("sample_type") == "shot_attempt")
            self.assertEqual("reviewed", labeled_shot["label_status"])
            self.assertEqual("success", labeled_shot["labels"]["outcome"])
            self.assertEqual("positive", labeled_shot["labels"]["trainable_role"])

    def test_rejects_missing_success_evidence(self) -> None:
        with tempfile.TemporaryDirectory() as temporary_directory:
            session = self.create_session(Path(temporary_directory))
            with self.assertRaisesRegex(ValueError, "找不到成功页截图"):
                record_manual_success(session, Path("missing.png"))

    def test_records_current_aim_alignment_shot_format(self) -> None:
        with tempfile.TemporaryDirectory() as temporary_directory:
            session = self.create_session(Path(temporary_directory))
            rows = [json.loads(line) for line in (session / "training_samples.jsonl").read_text(encoding="utf-8").splitlines()]
            shot = rows[0]
            shot["sample_type"] = "aim_alignment"
            shot["execution"]["coordinates"] = {
                "shot": {
                    "requestedPower": 0.84,
                    "executedPower": 0.84,
                    "power": 0.84,
                },
            }
            write_jsonl(session / "training_samples.jsonl", rows)

            result = record_manual_success(session, Path("success.png"), observed_at="2026-07-28T21:23:54+08:00")

            self.assertEqual(0.84, result["power"])
            labeled_rows = [json.loads(line) for line in (session / "labeled_training_samples.jsonl").read_text(encoding="utf-8").splitlines()]
            labeled_shot = next(row for row in labeled_rows if row.get("sample_type") == "aim_alignment")
            self.assertEqual("reviewed", labeled_shot["label_status"])
            self.assertEqual("success", labeled_shot["labels"]["outcome"])
