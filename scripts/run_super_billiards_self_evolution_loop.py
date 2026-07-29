"""Run the Super Billiards self-evolution controller loop.

The loop intentionally keeps the game runner, teacher review, dataset builder,
trainer, exporter, compiler, and installer as separate existing tools. This
file is only the recoverable orchestration layer: single-instance lock,
checkpointing, pending queues, Champion/Challenger gating, and endless retry.
"""

from __future__ import annotations

import argparse
import copy
import contextlib
import hashlib
import io
import json
import os
import re
import shutil
import subprocess
import sys
import time
import traceback
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from PIL import Image

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8")

REPO_ROOT = Path(__file__).resolve().parents[1]
TRAINING_WORK_ROOT = REPO_ROOT / "work" / "training_self_evolution"
RANKED_WORK_ROOT = REPO_ROOT / "work" / "ranked_self_evolution"
TRAINING_COLLECTION_ROOT = REPO_ROOT / "work" / "training_collection"
RANKED_COLLECTION_ROOT = REPO_ROOT / "work" / "ranked_collection"
TRAINING_DATASET_DIR = REPO_ROOT / "work" / "super_billiards_training_dataset"
RANKED_DATASET_DIR = REPO_ROOT / "work" / "super_billiards_dataset"
SHARED_DATASET_DIR = REPO_ROOT / "work" / "super_billiards_shared_dataset"
ASSET_POLICY = REPO_ROOT / "app" / "src" / "main" / "assets" / "game" / "super_billiards_fast_policy.json"
REMOTE_SESSION_ROOT = "/sdcard/Android/data/com.apk.claw.android/files/game_play/super_billiards_master"
SWARMCLAW_PACKAGE = "com.apk.claw.android"
DEFAULT_DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"

sys.path.insert(0, str(REPO_ROOT / "scripts"))
from collect_super_billiards_ranked import (  # noqa: E402
    clear_settlement_dialog,
    latest_remote_session,
    pull_session,
    run_game_session,
    summarize_session,
)
from super_billiards_training_dual_agent import (  # noqa: E402
    ExecutorReceipt,
    InitialTableEvidence,
    SupervisorDirective,
    TrainingArenaDirectiveName,
    TrainingArenaExecutorAgent,
    TrainingArenaNextState,
    TrainingArenaOutcome,
    TrainingArenaSupervisorAgent,
)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="持续运行超级台球训练场/排位自进化闭环")
    parser.add_argument("--mode", choices=["training_arena", "ranked"], default="training_arena", help="默认训练场；ranked 保留既有排位流程")
    parser.add_argument("--wait-timeout", type=int, default=900, help="单局运行等待秒数")
    parser.add_argument("--loop-sleep", type=float, default=5.0, help="每轮结束后的短暂休眠秒数")
    parser.add_argument("--max-cycles", type=int, default=0, help="0 表示无限循环；测试时可设置有限轮数")
    parser.add_argument("--max-review-items", type=int, default=0, help="每局 teacher review 最大条数，0 表示全部")
    parser.add_argument("--device-wait-seconds", type=float, default=10.0, help="ADB 断开后的重试间隔")
    parser.add_argument("--review-timeout", type=int, default=1800)
    parser.add_argument("--apply-timeout", type=int, default=180)
    parser.add_argument("--dataset-timeout", type=int, default=240)
    parser.add_argument("--train-timeout", type=int, default=240)
    parser.add_argument("--compile-timeout", type=int, default=240)
    parser.add_argument("--install-timeout", type=int, default=240)
    parser.add_argument("--douyin-package", default=DEFAULT_DOUYIN_PACKAGE)
    parser.add_argument("--challenge-mode", action="store_true", help="兼容旧命令；等价于 --mode training_arena")
    parser.add_argument("--dry-run", action="store_true", help="只检查目录、锁和 Champion 基线，不启动游戏")
    parser.add_argument("--no-install", action="store_true", help="评测通过也不安装 APK，仅用于调试")
    parser.add_argument("--min-improvement", type=float, default=0.002, help="Challenger 需要超过 Champion 的最低指标差")
    return parser.parse_args()


def utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


def cycle_id_now() -> str:
    return datetime.now().strftime("%Y%m%d_%H%M%S")


def read_json(path: Path, default: Any) -> Any:
    if not path.exists():
        return default
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return default


def write_json(path: Path, payload: Any) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def append_jsonl(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("a", encoding="utf-8", newline="\n") as handle:
        handle.write(json.dumps(payload, ensure_ascii=False, separators=(",", ":")) + "\n")


def sha256_file(path: Path) -> str | None:
    if not path.exists():
        return None
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def count_jsonl(path: Path) -> int:
    if not path.exists():
        return 0
    return sum(1 for line in path.read_text(encoding="utf-8", errors="replace").splitlines() if line.strip())


def metric_number(value: Any) -> float | None:
    try:
        number = float(value)
    except (TypeError, ValueError):
        return None
    if number != number or number in {float("inf"), float("-inf")}:
        return None
    return number


def nested(mapping: dict[str, Any], *keys: str) -> Any:
    current: Any = mapping
    for key in keys:
        if not isinstance(current, dict):
            return None
        current = current.get(key)
    return current


def model_metrics(model: dict[str, Any]) -> dict[str, Any]:
    selected = nested(model, "runtime_geometry_gate", "selected_threshold") or {}
    aim_knn = model.get("aim_control_knn") if isinstance(model.get("aim_control_knn"), dict) else {}
    power_knn = model.get("training_targeted_power_knn") if isinstance(model.get("training_targeted_power_knn"), dict) else {}
    return {
        "rows": metric_number(model.get("rows")) or 0,
        "accuracy": metric_number(nested(model, "leave_one_out", "accuracy")),
        "candidate_precision": metric_number(selected.get("precision")) if isinstance(selected, dict) else None,
        "candidate_selected": metric_number(selected.get("selected")) if isinstance(selected, dict) else None,
        "aim_control_knn_rows": metric_number(aim_knn.get("rows")) or 0,
        "aim_control_knn_status": aim_knn.get("status"),
        "nonzero_delta_angle_records": metric_number(
            aim_knn.get("nonzero_delta_angle_records")
            or nested(aim_knn, "delta_angle_deg_summary", "nonzero_count")
        ) or 0,
        "training_targeted_power_knn_rows": metric_number(power_knn.get("rows")) or 0,
        "training_targeted_power_knn_status": power_knn.get("status"),
        "training_targeted_power_correction_records": metric_number(power_knn.get("correction_records")) or 0,
        "training_targeted_power_foul_risk_records": metric_number(power_knn.get("foul_risk_records")) or 0,
        "runtime_geometry_gate_enabled": bool(nested(model, "runtime_geometry_gate", "enabled")),
    }


def pid_exists(pid: int) -> bool:
    if pid <= 0:
        return False
    if os.name != "nt":
        try:
            os.kill(pid, 0)
            return True
        except OSError:
            return False
    try:
        result = subprocess.run(
            ["tasklist", "/FI", f"PID eq {pid}"],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=10,
            check=False,
        )
    except Exception:
        return False
    return str(pid) in (result.stdout or "")


class SingleInstanceLock:
    def __init__(self, path: Path) -> None:
        self.path = path
        self.fd: int | None = None

    def acquire(self) -> None:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        if self.path.exists():
            existing = read_json(self.path, {})
            pid = int(existing.get("pid") or 0) if isinstance(existing, dict) else 0
            if pid_exists(pid):
                raise SystemExit(f"self-evolution loop already running: pid={pid}")
            self.path.unlink(missing_ok=True)
        flags = os.O_CREAT | os.O_EXCL | os.O_WRONLY
        self.fd = os.open(str(self.path), flags)
        os.write(self.fd, json.dumps({"pid": os.getpid(), "started_at": utc_now()}, ensure_ascii=False).encode("utf-8"))
        os.fsync(self.fd)

    def release(self) -> None:
        if self.fd is not None:
            os.close(self.fd)
            self.fd = None
        self.path.unlink(missing_ok=True)


class SelfEvolutionLoop:
    def __init__(self, args: argparse.Namespace) -> None:
        self.args = args
        self.mode = "training_arena" if args.challenge_mode else args.mode
        self.training_arena_mode = self.mode == "training_arena"
        self.work_root = TRAINING_WORK_ROOT if self.training_arena_mode else RANKED_WORK_ROOT
        self.collection_root = TRAINING_COLLECTION_ROOT if self.training_arena_mode else RANKED_COLLECTION_ROOT
        self.dataset_dir = TRAINING_DATASET_DIR if self.training_arena_mode else RANKED_DATASET_DIR
        self.model_dataset_dir = SHARED_DATASET_DIR if self.training_arena_mode else RANKED_DATASET_DIR
        self.checkpoint_path = self.work_root / "checkpoint.json"
        self.run_log_path = self.work_root / "run_log.jsonl"
        self.event_log_path = self.work_root / "events.jsonl"
        self.failed_cycles_path = self.work_root / "failed_cycles.jsonl"
        self.pending_review_path = self.work_root / "pending_review_sessions.json"
        self.pending_training_path = self.work_root / "pending_training_samples.json"
        self.champion_dir = self.work_root / "champion"
        self.challenger_dir = self.work_root / "challengers"
        self.recovery_dir = self.work_root / "recovery"
        self.lock = SingleInstanceLock(self.work_root / "controller.lock")
        self.adb_recoveries = 0
        self.douyin_recoveries = 0
        self.minigame_recoveries = 0
        self.ranked_recoveries = 0
        self.training_resets = 0
        self.training_supervisor = TrainingArenaSupervisorAgent()
        self.training_executor = TrainingArenaExecutorAgent(self.tap_training_control)
        self.training_initial_table_ready = False
        self.last_training_control_tap_evidence: dict[str, Any] = {}

    def event(self, event: str, **payload: Any) -> None:
        record = {"ts": utc_now(), "event": event, **payload}
        print(json.dumps(record, ensure_ascii=False, separators=(",", ":")), flush=True)
        append_jsonl(self.event_log_path, record)

    def checkpoint(self, stage: str, **payload: Any) -> None:
        write_json(self.checkpoint_path, {"updated_at": utc_now(), "stage": stage, **payload})

    def run_cmd(
        self,
        cmd: list[str],
        *,
        timeout: int | None,
        stage: str,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        merged_env = os.environ.copy()
        if env:
            merged_env.update(env)
        self.event("command_start", stage=stage, cmd=cmd, timeout=timeout)
        result = subprocess.run(
            cmd,
            cwd=str(REPO_ROOT),
            env=merged_env,
            text=True,
            encoding="utf-8",
            errors="replace",
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            timeout=timeout,
            check=False,
        )
        stdout = result.stdout or ""
        self.event(
            "command_end",
            stage=stage,
            returncode=result.returncode,
            stdout_tail=stdout[-4000:],
        )
        if result.returncode != 0:
            raise RuntimeError(f"{stage} failed rc={result.returncode}")
        return result

    @contextlib.contextmanager
    def game_environment(self) -> Any:
        previous = os.environ.copy()
        os.environ.update(
            {
                "TOOL_CHALLENGE_MODE": "true" if self.training_arena_mode else "false",
                "TOOL_REQUIRE_CHALLENGE_TABLE": "true" if self.training_arena_mode else "false",
                "TOOL_STOP_ON_CHALLENGE_MISS": "true" if self.training_arena_mode else "false",
                "TOOL_CHALLENGE_TARGET_BALLS": "8",
                "TOOL_LLM_SELECT_SHOT_CANDIDATE": "false" if self.training_arena_mode else "true",
                "SCREEN_JUDGE_ENABLED": "false",
                "WAIT_TIMEOUT_SEC": str(self.args.wait_timeout),
            }
        )
        try:
            yield
        finally:
            os.environ.clear()
            os.environ.update(previous)

    def adb(self, args: list[str], timeout: int = 20, check: bool = False) -> subprocess.CompletedProcess[str]:
        result = subprocess.run(
            ["adb", *args],
            cwd=str(REPO_ROOT),
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=timeout,
            check=False,
        )
        if check and result.returncode != 0:
            raise RuntimeError(f"adb {' '.join(args)} failed rc={result.returncode}: {(result.stdout + result.stderr)[-1000:]}")
        return result

    def ensure_device_connected(self) -> None:
        while True:
            try:
                result = self.adb(["devices"], timeout=15)
                if "\tdevice" in (result.stdout or ""):
                    return
            except Exception as error:
                self.event("adb_check_error", error=str(error))
            self.adb_recoveries += 1
            self.checkpoint("waiting_for_adb", adb_recoveries=self.adb_recoveries)
            self.event("adb_wait", retry_in_seconds=self.args.device_wait_seconds)
            time.sleep(self.args.device_wait_seconds)

    def foreground_package(self) -> str:
        try:
            result = self.adb(["shell", "dumpsys", "window"], timeout=20)
        except Exception:
            return ""
        text = (result.stdout or "") + (result.stderr or "")
        for line in text.splitlines():
            if "mCurrentFocus" in line or "mFocusedApp" in line:
                return line
        return ""

    def recover_to_ranked_mode(self, cycle_id: str | None = None, reason: str = "cycle_boundary") -> dict[str, Any]:
        self.checkpoint("recover_to_ranked_mode", cycle_id=cycle_id, reason=reason)
        self.ensure_device_connected()
        actions: list[str] = []
        focus = self.foreground_package()
        if self.args.douyin_package not in focus:
            self.adb(["shell", "monkey", "-p", self.args.douyin_package, "-c", "android.intent.category.LAUNCHER", "1"], timeout=20)
            self.douyin_recoveries += 1
            actions.append("launch_douyin")
            time.sleep(3)
        for x, y in [(1390, 730), (1385, 983)]:
            self.adb(["shell", "input", "tap", str(x), str(y)], timeout=10)
            actions.append(f"tap_{x}_{y}")
            time.sleep(0.8)
        self.ranked_recoveries += 1
        screenshot_path = self.capture_screenshot(cycle_id or "unknown", "recover")
        result = {
            "reason": reason,
            "focus_before": focus,
            "focus_after": self.foreground_package(),
            "actions": actions,
            "screenshot": str(screenshot_path) if screenshot_path else None,
        }
        self.event("recover_to_ranked_mode", **result)
        return result

    def display_size(self) -> tuple[int, int]:
        result = self.adb(["shell", "wm", "size"], timeout=10)
        matches = re.findall(r"(\d+)x(\d+)", result.stdout or "")
        if not matches:
            return 1920, 1080
        width, height = (int(value) for value in matches[-1])
        return max(width, height), min(width, height)

    def tap_ratio(self, x_ratio: float, y_ratio: float) -> tuple[int, int]:
        width, height = self.display_size()
        x = round(width * x_ratio)
        y = round(height * y_ratio)
        self.adb(["shell", "input", "tap", str(x), str(y)], timeout=10, check=True)
        return x, y

    def tap_visible_text(self, texts: list[str]) -> str | None:
        self.adb(["shell", "uiautomator", "dump", "/sdcard/window.xml"], timeout=20)
        result = self.adb(["shell", "cat", "/sdcard/window.xml"], timeout=10)
        xml_text = result.stdout or ""
        xml_start = xml_text.find("<?xml")
        if xml_start < 0:
            return None
        try:
            root = ET.fromstring(xml_text[xml_start:])
        except ET.ParseError:
            return None
        for expected in texts:
            for node in root.iter("node"):
                visible_text = " ".join(
                    value for value in [node.attrib.get("text", ""), node.attrib.get("content-desc", "")] if value
                )
                if expected not in visible_text:
                    continue
                match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.attrib.get("bounds", ""))
                if not match:
                    continue
                left, top, right, bottom = (int(value) for value in match.groups())
                self.adb(
                    ["shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2)],
                    timeout=10,
                    check=True,
                )
                return expected
        return None

    @staticmethod
    def matching_runs(values: list[int], threshold: int) -> list[tuple[int, int, int]]:
        runs: list[tuple[int, int, int]] = []
        start: int | None = None
        for index, value in enumerate([*values, 0]):
            if value >= threshold and start is None:
                start = index
            elif value < threshold and start is not None:
                runs.append((start, index - 1, sum(values[start:index])))
                start = None
        return sorted(runs, key=lambda item: item[2], reverse=True)

    def tap_training_control(self, texts: list[str] | tuple[str, ...]) -> str | None:
        requested = list(texts)
        self.last_training_control_tap_evidence = {"requested_texts": requested}
        clicked_text = self.tap_visible_text(requested)
        if clicked_text:
            self.last_training_control_tap_evidence.update(
                source="uiautomator_text",
                clicked_text=clicked_text,
            )
            return clicked_text

        reset_requested = any(text in {"重置球位置", "重置球位"} for text in requested)
        retry_requested = any(text in {"重新闯关", "再试一次", "重新挑战", "重试"} for text in requested)
        if not reset_requested and not retry_requested:
            return None
        result: subprocess.CompletedProcess[bytes] | None = None
        for attempt in range(1, 4):
            result = subprocess.run(
                ["adb", "exec-out", "screencap", "-p"],
                cwd=str(REPO_ROOT),
                capture_output=True,
                timeout=20,
                check=False,
            )
            if result.returncode == 0 and result.stdout:
                break
            self.last_training_control_tap_evidence.update(
                screenshot_attempt=attempt,
                screenshot_returncode=result.returncode,
                screenshot_stderr=result.stderr.decode("utf-8", "replace")[-500:],
            )
            time.sleep(0.5)
        if result is None or result.returncode != 0 or not result.stdout:
            self.last_training_control_tap_evidence["error"] = "screenshot_failed_after_retries"
            return None
        image_bytes = result.stdout[result.stdout.find(b"\x89PNG") :]
        try:
            image = Image.open(io.BytesIO(image_bytes)).convert("RGB")
        except Exception as error:
            self.last_training_control_tap_evidence["error"] = f"decode_failed:{error}"
            return None
        width, height = image.size
        y_start = 0 if reset_requested else round(height * 0.18)
        y_end = round(height * 0.18) if reset_requested else round(height * 0.85)
        pixels = image.load()
        column_counts = [0] * width
        row_counts = [0] * max(1, y_end - y_start)
        for y in range(y_start, y_end):
            for x in range(width):
                red, green, blue = pixels[x, y]
                if blue >= 150 and green >= 100 and red <= 100 and blue - red >= 70:
                    column_counts[x] += 1
                    row_counts[y - y_start] += 1
        column_runs = self.matching_runs(column_counts, max(6, round((y_end - y_start) * 0.10)))
        row_runs = self.matching_runs(row_counts, max(12, round(width * 0.02)))
        if not column_runs or not row_runs:
            self.last_training_control_tap_evidence["error"] = "visual_cyan_button_not_found"
            return None
        left, right, _ = column_runs[0]
        relative_top, relative_bottom, _ = row_runs[0]
        top = y_start + relative_top
        bottom = y_start + relative_bottom
        if right - left < width * 0.02 or bottom - top < height * 0.015:
            self.last_training_control_tap_evidence["error"] = "visual_cyan_region_too_small"
            return None
        tap_x = (left + right) // 2
        tap_y = (top + bottom) // 2
        tap_result = self.adb(
            ["shell", "input", "tap", str(tap_x), str(tap_y)],
            timeout=10,
            check=True,
        )
        screenshot_dir = self.recovery_dir / "control_taps"
        screenshot_dir.mkdir(parents=True, exist_ok=True)
        screenshot_path = screenshot_dir / f"{datetime.now().strftime('%Y%m%d_%H%M%S_%f')}.png"
        screenshot_path.write_bytes(image_bytes)
        canonical_text = "重置球位置" if reset_requested else "重新闯关"
        self.last_training_control_tap_evidence.update(
            source="visual_cyan_button",
            clicked_text=canonical_text,
            bounds=[left, top, right, bottom],
            tap=[tap_x, tap_y],
            screenshot=str(screenshot_path),
            adb_returncode=tap_result.returncode,
        )
        return canonical_text

    def classify_session_outcome(self, summary: dict[str, Any], session_dir: Path | None = None) -> str:
        if self.training_arena_mode:
            return self.training_supervisor.review(summary, session_dir).outcome.value
        final_state = str(summary.get("final_state") or "").upper()
        stopped_by = str(summary.get("stopped_by") or "").upper()
        terminal_reason = str(summary.get("terminal_reason") or "").upper()
        combined = f"{final_state} {stopped_by} {terminal_reason}"
        if "TRAINING_ARENA_CLEARED" in combined or "CHALLENGE_SUCCESS" in combined:
            return "cleared"
        failure_markers = (
            "REVIEW_REQUIRED",
            "MISS",
            "RETRY",
            "SHOT_LIMIT",
            "MAX_MISSES",
            "CANDIDATES_EXHAUSTED",
            "FAILED",
        )
        if any(marker in combined for marker in failure_markers):
            return "failed"
        return "unknown"

    def reset_training_arena_after_review(
        self,
        cycle_id: str,
        summary: dict[str, Any],
        *,
        reason: str,
        session_dir: Path | None = None,
    ) -> dict[str, Any]:
        self.checkpoint("reset_training_arena_after_review", cycle_id=cycle_id, reason=reason)
        directive = self.training_supervisor.review(summary, session_dir)
        receipt = self.training_executor.execute(directive)
        if receipt.performed:
            self.training_resets += 1
            time.sleep(2.0)
        final_receipt = receipt
        verification_session_dir: Path | None = None
        if receipt.next_state == TrainingArenaNextState.VERIFYING_INITIAL:
            evidence, verification_session_dir, _ = self.collect_training_initial_table_evidence(
                cycle_id,
                reason=reason,
            )
            final_receipt = self.training_executor.verify_initial_table(evidence)
        self.training_initial_table_ready = final_receipt.next_state == TrainingArenaNextState.READY_TO_PLAY
        screenshot_path = self.capture_screenshot(cycle_id, "training_reset")
        result = {
            "reason": reason,
            "directive": directive.to_dict(),
            "receipt": receipt.to_dict(),
            "verification_receipt": final_receipt.to_dict(),
            "next_state": final_receipt.next_state.value,
            "tap_evidence": dict(self.last_training_control_tap_evidence),
            "verification_session_dir": str(verification_session_dir) if verification_session_dir else None,
            "screenshot": str(screenshot_path) if screenshot_path else None,
        }
        self.event("training_arena_reset_after_review", cycle_id=cycle_id, **result)
        return result

    def capture_screenshot(self, cycle_id: str, name: str) -> Path | None:
        try:
            result = subprocess.run(
                ["adb", "exec-out", "screencap", "-p"],
                cwd=str(REPO_ROOT),
                capture_output=True,
                timeout=20,
                check=False,
            )
        except Exception as error:
            self.event("capture_screenshot_failed", cycle_id=cycle_id, name=name, error=str(error))
            return None
        if result.returncode != 0 or not result.stdout:
            return None
        image_bytes = result.stdout
        png_start = image_bytes.find(b"\x89PNG")
        if png_start > 0:
            image_bytes = image_bytes[png_start:]
        path = self.recovery_dir / cycle_id / f"{name}_{datetime.now().strftime('%H%M%S')}.png"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(image_bytes)
        return path

    def collect_training_initial_table_evidence(
        self,
        cycle_id: str,
        *,
        reason: str,
    ) -> tuple[InitialTableEvidence, Path | None, dict[str, Any]]:
        verification_root = self.recovery_dir / cycle_id / f"initial_table_{reason}"
        before = latest_remote_session()
        try:
            with self.game_environment():
                run_game_session(
                    min(self.args.wait_timeout, 150),
                    extra_env={
                        "TOOL_EXECUTE_ACTIONS": "false",
                        "TOOL_MAX_STEPS": "4",
                        "TOOL_CHALLENGE_MODE": "true",
                        "TOOL_REQUIRE_CHALLENGE_TABLE": "true",
                        "TOOL_STOP_ON_CHALLENGE_MISS": "true",
                        "TOOL_CHALLENGE_TARGET_BALLS": "8",
                        "TOOL_LLM_SELECT_SHOT_CANDIDATE": "false",
                        "SCREEN_JUDGE_ENABLED": "false",
                        "DEVICE_CLEANUP_ON_EXIT": "false",
                    },
                    label="training initial table verification",
                )
            after = latest_remote_session()
            if not after or after == before:
                raise RuntimeError(f"initial table verification session did not advance: before={before} after={after}")
            session_dir = pull_session(after, verification_root)
            summary = summarize_session(session_dir)
            evidence = InitialTableEvidence.from_session_dir(session_dir)
        except Exception as error:
            session_dir = None
            summary = {}
            evidence = InitialTableEvidence(collection_error=str(error), source=str(verification_root))
        write_json(
            verification_root / "initial_table_evidence.json",
            {
                "reason": reason,
                "session_dir": str(session_dir) if session_dir else None,
                "summary": summary,
                "evidence": evidence.to_dict(),
            },
        )
        self.event(
            "training_initial_table_evidence",
            cycle_id=cycle_id,
            reason=reason,
            verified=evidence.verified,
            session_dir=str(session_dir) if session_dir else None,
            rejection_reasons=evidence.rejection_reasons(),
        )
        return evidence, session_dir, summary

    def ensure_training_initial_table(self, cycle_id: str) -> dict[str, Any]:
        if self.training_initial_table_ready:
            return {"verified": True, "source": "cached_verified_reset"}
        evidence, session_dir, summary = self.collect_training_initial_table_evidence(
            cycle_id,
            reason="before_attempt",
        )
        verification = self.training_executor.verify_initial_table(evidence)
        recovery: dict[str, Any] = {
            "initial_verification": verification.to_dict(),
            "verification_session_dir": str(session_dir) if session_dir else None,
        }
        if verification.next_state == TrainingArenaNextState.READY_TO_PLAY:
            self.training_initial_table_ready = True
            return recovery
        directive = self.training_initial_recovery_directive(
            cycle_id,
            summary,
            session_dir,
            evidence,
        )
        receipt = self.training_executor.execute(directive)
        recovery.update(
            directive=directive.to_dict(),
            receipt=receipt.to_dict(),
            tap_evidence=dict(self.last_training_control_tap_evidence),
        )
        if receipt.next_state != TrainingArenaNextState.VERIFYING_INITIAL:
            raise RuntimeError(f"initial table recovery action failed: {receipt.reason}")
        self.training_resets += 1
        time.sleep(2.0)
        post_evidence, post_session_dir, _ = self.collect_training_initial_table_evidence(
            cycle_id,
            reason="after_initial_recovery",
        )
        post_verification = self.training_executor.verify_initial_table(post_evidence)
        recovery.update(
            post_verification=post_verification.to_dict(),
            post_verification_session_dir=str(post_session_dir) if post_session_dir else None,
        )
        if post_verification.next_state != TrainingArenaNextState.READY_TO_PLAY:
            raise RuntimeError(f"initial table remains unverified: {post_verification.reason}")
        self.training_initial_table_ready = True
        return recovery

    def training_initial_recovery_directive(
        self,
        cycle_id: str,
        summary: dict[str, Any],
        session_dir: Path | None,
        evidence: InitialTableEvidence,
    ) -> SupervisorDirective:
        directive = self.training_supervisor.review(
            summary,
            session_dir,
            interruption_reason="initial_table_unverified",
        )
        if not evidence.collection_error or directive.directive != TrainingArenaDirectiveName.RESET:
            return directive
        latest_session_id = latest_remote_session()
        if not latest_session_id:
            return directive
        probe_root = self.recovery_dir / cycle_id / "latest_remote_session_probe"
        try:
            latest_session_dir = pull_session(latest_session_id, probe_root)
            latest_summary = summarize_session(latest_session_dir)
            latest_directive = self.training_supervisor.review(latest_summary, latest_session_dir)
        except Exception as error:
            self.event(
                "training_initial_latest_session_probe_failed",
                cycle_id=cycle_id,
                session_id=latest_session_id,
                error=str(error),
            )
            return directive
        if latest_directive.directive != TrainingArenaDirectiveName.RETRY:
            return directive
        self.event(
            "training_initial_formal_failure_recovered",
            cycle_id=cycle_id,
            session_id=latest_session_id,
            session_dir=str(latest_session_dir),
            directive=latest_directive.to_dict(),
        )
        return latest_directive

    def wait_for_other_game_processes(self) -> None:
        if os.name != "nt":
            return
        pattern = "mqtt_billiards_auto_simple.py|collect_super_billiards_ranked.py"
        while True:
            ps = (
                f"$own={os.getpid()}; "
                "Get-CimInstance Win32_Process | "
                f"Where-Object {{ $_.ProcessId -ne $own -and $_.Name -match 'python' -and $_.CommandLine -match '{pattern}' }} | "
                "Select-Object ProcessId,CommandLine | ConvertTo-Json -Compress"
            )
            try:
                result = subprocess.run(
                    ["powershell", "-NoProfile", "-Command", ps],
                    cwd=str(REPO_ROOT),
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=20,
                    check=False,
                )
            except Exception as error:
                self.event("process_scan_failed", error=str(error))
                return
            output = (result.stdout or "").strip()
            if not output:
                return
            self.event("waiting_for_existing_game_process", process=output[:2000])
            time.sleep(10)

    def init_champion(self) -> dict[str, Any]:
        self.champion_dir.mkdir(parents=True, exist_ok=True)
        meta_path = self.champion_dir / "champion_meta.json"
        asset_hash = sha256_file(ASSET_POLICY)
        meta = read_json(meta_path, {})
        if not asset_hash:
            meta = {"status": "missing_asset", "updated_at": utc_now()}
            write_json(meta_path, meta)
            return meta
        if meta.get("asset_sha256") != asset_hash:
            stamp = datetime.now().strftime("%Y%m%d_%H%M%S")
            backup = self.champion_dir / f"champion_{stamp}_{asset_hash[:12]}.json"
            shutil.copy2(ASSET_POLICY, backup)
            shutil.copy2(ASSET_POLICY, self.champion_dir / "current_fast_policy.json")
            meta = {
                "status": "initialized_from_asset",
                "asset_sha256": asset_hash,
                "asset_path": str(ASSET_POLICY),
                "champion_copy": str(backup),
                "updated_at": utc_now(),
                "metrics": model_metrics(read_json(ASSET_POLICY, {})),
            }
            write_json(meta_path, meta)
        return meta

    def session_safety_issues(self, summary: dict[str, Any]) -> list[str]:
        issues: list[str] = []
        effective = summary.get("effective_shot_steps")
        unique_power_ids = summary.get("power_result_unique_shot_ids")
        if effective != unique_power_ids:
            issues.append(f"effective_shot_steps({effective}) != power_result_unique_shot_ids({unique_power_ids})")
        if int(summary.get("power_result_duplicate_rows") or 0) != 0:
            issues.append("power_result_duplicate_rows != 0")
        if int(summary.get("power_result_missing_shot_id_rows") or 0) != 0:
            issues.append("power_result_missing_shot_id_rows != 0")
        return issues

    def play_one_game(self, cycle_id: str) -> tuple[Path, dict[str, Any]]:
        self.wait_for_other_game_processes()
        self.ensure_device_connected()
        if self.training_arena_mode:
            preparation = self.ensure_training_initial_table(cycle_id)
            self.event("training_initial_table_ready", cycle_id=cycle_id, preparation=preparation)
            self.capture_screenshot(cycle_id, "training_before_game")
            self.event("training_arena_ready_expected", cycle_id=cycle_id)
            self.training_initial_table_ready = False
        else:
            self.recover_to_ranked_mode(cycle_id, reason="before_game")
            clear_settlement_dialog()
        self.checkpoint("play_one_game", cycle_id=cycle_id, mode=self.mode)
        before = latest_remote_session()
        self.event("remote_session_before", cycle_id=cycle_id, session_id=before)
        with self.game_environment():
            run_game_session(self.args.wait_timeout, label=self.mode)
        after = latest_remote_session()
        self.event("remote_session_after", cycle_id=cycle_id, session_id=after)
        if not after:
            raise RuntimeError(f"no remote session after {self.mode} game")
        if before == after:
            raise RuntimeError(f"remote session did not change after game: {after}")
        self.checkpoint("pull_session", cycle_id=cycle_id, session_id=after)
        session_dir = pull_session(after, self.collection_root)
        summary = summarize_session(session_dir)
        summary["controller_mode"] = self.mode
        summary["session_outcome"] = self.classify_session_outcome(summary, session_dir)
        summary_path = session_dir / "self_evolution_session_summary.json"
        write_json(summary_path, summary)
        issues = self.session_safety_issues(summary)
        if issues:
            self.event("session_safety_issues", cycle_id=cycle_id, session_dir=str(session_dir), issues=issues)
        self.event("session_collected", cycle_id=cycle_id, session_dir=str(session_dir), summary=summary)
        return session_dir, summary

    def review_session(self, session_dir: Path, cycle_id: str) -> dict[str, str | None]:
        self.checkpoint("review_queue", cycle_id=cycle_id, session_dir=str(session_dir))
        queue = session_dir / "llm_review_queue.jsonl"
        self.run_cmd(
            [sys.executable, "scripts/review_super_billiards_samples.py", str(session_dir), "--output", str(queue), "--include-all"],
            timeout=180,
            stage="review_queue",
        )
        self.checkpoint("teacher_review", cycle_id=cycle_id, session_dir=str(session_dir), queue=str(queue))
        reviews = session_dir / f"llm_reviews_{cycle_id}.jsonl"
        review_cmd = [
            sys.executable,
            "scripts/run_super_billiards_llm_review.py",
            str(queue),
            "--output",
            str(reviews),
            "--retries",
            "2",
            "--timeout",
            "120",
        ]
        if self.args.max_review_items > 0:
            review_cmd.extend(["--max-items", str(self.args.max_review_items)])
        self.run_cmd(review_cmd, timeout=self.args.review_timeout, stage="teacher_review")
        self.checkpoint("apply_reviews", cycle_id=cycle_id, session_dir=str(session_dir), reviews=str(reviews))
        labeled = session_dir / "labeled_training_samples.jsonl"
        report = session_dir / "review_merge_report.json"
        self.run_cmd(
            [
                sys.executable,
                "scripts/apply_super_billiards_reviews.py",
                str(session_dir),
                str(reviews),
                "--output",
                str(labeled),
                "--report",
                str(report),
            ],
            timeout=self.args.apply_timeout,
            stage="apply_reviews",
        )
        artifacts = {
            "queue": str(queue),
            "reviews": str(reviews),
            "labeled": str(labeled),
            "report": str(report),
            "review_queue_rows": str(count_jsonl(queue)),
            "review_rows": str(count_jsonl(reviews)),
            "labeled_rows": str(count_jsonl(labeled)),
        }
        self.event("session_reviewed", cycle_id=cycle_id, session_dir=str(session_dir), artifacts=artifacts)
        return artifacts

    def load_queue(self, path: Path) -> list[str]:
        value = read_json(path, [])
        return [str(item) for item in value] if isinstance(value, list) else []

    def save_queue(self, path: Path, items: list[str]) -> None:
        deduped = list(dict.fromkeys(items))
        write_json(path, deduped)

    def add_pending_review(self, session_dir: Path) -> None:
        items = self.load_queue(self.pending_review_path)
        items.append(str(session_dir))
        self.save_queue(self.pending_review_path, items)

    def add_pending_training(self, session_dir: Path) -> None:
        items = self.load_queue(self.pending_training_path)
        items.append(str(session_dir))
        self.save_queue(self.pending_training_path, items)

    def process_pending_reviews(self, cycle_id: str, limit: int = 3) -> int:
        pending = self.load_queue(self.pending_review_path)
        if not pending:
            return 0
        remaining: list[str] = []
        processed = 0
        for raw_session in pending:
            if processed >= limit:
                remaining.append(raw_session)
                continue
            session_dir = Path(raw_session)
            try:
                if not session_dir.exists():
                    self.event("pending_review_missing", cycle_id=cycle_id, session_dir=raw_session)
                    processed += 1
                    continue
                self.review_session(session_dir, cycle_id)
                self.add_pending_training(session_dir)
                if self.training_arena_mode:
                    summary = read_json(session_dir / "self_evolution_session_summary.json", {})
                    if not summary:
                        summary = summarize_session(session_dir)
                    if self.classify_session_outcome(summary, session_dir) == "failed":
                        self.reset_training_arena_after_review(
                            cycle_id,
                            summary,
                            reason="pending_failure_review_completed",
                            session_dir=session_dir,
                        )
                processed += 1
            except Exception as error:
                self.event("pending_review_failed", cycle_id=cycle_id, session_dir=raw_session, error=str(error))
                remaining.append(raw_session)
        self.save_queue(self.pending_review_path, remaining)
        return processed

    def build_dataset_and_train_challenger(self, cycle_id: str) -> tuple[Path | None, dict[str, Any], dict[str, Any]]:
        challenger_root = self.challenger_dir / cycle_id
        challenger_root.mkdir(parents=True, exist_ok=True)
        dataset_input = self.collection_root if self.training_arena_mode else REPO_ROOT / "work"
        dataset_stage = "build_training_dataset" if self.training_arena_mode else "build_dataset"
        self.checkpoint(
            dataset_stage,
            cycle_id=cycle_id,
            input_root=str(dataset_input),
            output_dir=str(self.dataset_dir),
        )
        self.run_cmd(
            [
                sys.executable,
                "scripts/build_super_billiards_dataset.py",
                str(dataset_input),
                "--output-dir",
                str(self.dataset_dir),
            ],
            timeout=self.args.dataset_timeout,
            stage=dataset_stage,
        )
        mode_dataset_summary = read_json(self.dataset_dir / "dataset_summary.json", {})
        model_dataset_summary = mode_dataset_summary
        if self.training_arena_mode:
            self.checkpoint(
                "build_shared_model_dataset",
                cycle_id=cycle_id,
                input_root=str(REPO_ROOT / "work"),
                output_dir=str(self.model_dataset_dir),
            )
            self.run_cmd(
                [
                    sys.executable,
                    "scripts/build_super_billiards_dataset.py",
                    str(REPO_ROOT / "work"),
                    "--output-dir",
                    str(self.model_dataset_dir),
                ],
                timeout=self.args.dataset_timeout,
                stage="build_shared_model_dataset",
            )
            model_dataset_summary = read_json(self.model_dataset_dir / "dataset_summary.json", {})
        trainable = self.model_dataset_dir / "trainable_shots.jsonl"
        if not trainable.exists() or count_jsonl(trainable) == 0:
            raise RuntimeError("no trainable_shots.jsonl rows after dataset build")
        challenger_path = challenger_root / "fast_policy.json"
        self.checkpoint("train_challenger", cycle_id=cycle_id, trainable=str(trainable), challenger=str(challenger_path))
        self.run_cmd(
            [sys.executable, "scripts/train_super_billiards_fast_policy.py", str(trainable), "--output", str(challenger_path)],
            timeout=self.args.train_timeout,
            stage="train_challenger",
        )
        challenger = read_json(challenger_path, {})
        challenger["policy_scope"] = "shared_potting"
        challenger["training_dataset_scope"] = "reviewed_work_union"
        challenger["training_trigger_mode"] = self.mode
        write_json(challenger_path, challenger)
        write_json(challenger_root / "mode_dataset_summary.json", mode_dataset_summary)
        write_json(challenger_root / "model_dataset_summary.json", model_dataset_summary)
        write_json(challenger_root / "dataset_summary.json", model_dataset_summary)
        return challenger_path, challenger, model_dataset_summary

    def evaluate_challenger(
        self,
        challenger_path: Path,
        challenger: dict[str, Any],
        dataset_summary: dict[str, Any],
        latest_session_summary: dict[str, Any] | None,
    ) -> dict[str, Any]:
        champion = read_json(ASSET_POLICY, {})
        champion_metrics = model_metrics(champion)
        challenger_metrics = model_metrics(challenger)
        errors: list[str] = []
        warnings: list[str] = []
        if not challenger_metrics["runtime_geometry_gate_enabled"]:
            errors.append("runtime_geometry_gate_disabled")
        if challenger_metrics["rows"] < max(20, champion_metrics["rows"]):
            errors.append("challenger_rows_below_champion_or_minimum")
        power_summary = dataset_summary.get("power_result_summary") if isinstance(dataset_summary, dict) else {}
        if isinstance(power_summary, dict) and int(power_summary.get("duplicate_rows") or 0) != 0:
            errors.append("dataset_power_result_duplicate_rows")
        if latest_session_summary:
            errors.extend(self.session_safety_issues(latest_session_summary))
        champion_accuracy = champion_metrics.get("accuracy")
        challenger_accuracy = challenger_metrics.get("accuracy")
        champion_precision = champion_metrics.get("candidate_precision")
        challenger_precision = challenger_metrics.get("candidate_precision")
        if champion_accuracy is not None and challenger_accuracy is not None:
            if challenger_accuracy < champion_accuracy - self.args.min_improvement:
                errors.append("leave_one_out_accuracy_regressed")
        else:
            warnings.append("accuracy_not_comparable")
        if champion_precision is not None and challenger_precision is not None:
            if challenger_precision < champion_precision - self.args.min_improvement:
                errors.append("candidate_precision_regressed")
        else:
            warnings.append("candidate_precision_not_comparable")
        if self.training_arena_mode:
            if challenger_metrics["aim_control_knn_rows"] < champion_metrics["aim_control_knn_rows"]:
                errors.append("aim_control_knn_rows_regressed")
            if (
                challenger_metrics["nonzero_delta_angle_records"]
                < champion_metrics["nonzero_delta_angle_records"]
            ):
                errors.append("aim_control_nonzero_records_regressed")
            if (
                challenger_metrics["training_targeted_power_knn_rows"]
                < champion_metrics["training_targeted_power_knn_rows"]
            ):
                errors.append("training_targeted_power_knn_rows_regressed")
            if (
                challenger_metrics["training_targeted_power_correction_records"]
                < champion_metrics["training_targeted_power_correction_records"]
            ):
                errors.append("training_targeted_power_corrections_regressed")
        better_accuracy = (
            champion_accuracy is not None
            and challenger_accuracy is not None
            and challenger_accuracy > champion_accuracy + self.args.min_improvement
        )
        better_precision = (
            champion_precision is not None
            and challenger_precision is not None
            and challenger_precision > champion_precision + self.args.min_improvement
        )
        better_nonzero = (
            challenger_metrics["nonzero_delta_angle_records"] > champion_metrics["nonzero_delta_angle_records"]
            and (challenger_accuracy is None or champion_accuracy is None or challenger_accuracy >= champion_accuracy)
            and (challenger_precision is None or champion_precision is None or challenger_precision >= champion_precision)
        )
        better_training_power = (
            challenger_metrics["training_targeted_power_knn_status"] == "ready"
            and (
                challenger_metrics["training_targeted_power_knn_rows"] > champion_metrics["training_targeted_power_knn_rows"]
                or challenger_metrics["training_targeted_power_correction_records"] > champion_metrics["training_targeted_power_correction_records"]
            )
            and (challenger_accuracy is None or champion_accuracy is None or challenger_accuracy >= champion_accuracy)
            and (challenger_precision is None or champion_precision is None or challenger_precision >= champion_precision)
        )
        challenger_is_better = bool(better_accuracy or better_precision or better_nonzero or better_training_power)
        passed = not errors and challenger_is_better
        evaluation = {
            "passed": passed,
            "challenger_is_better": challenger_is_better,
            "errors": errors,
            "warnings": warnings,
            "better_reasons": {
                "accuracy": better_accuracy,
                "candidate_precision": better_precision,
                "nonzero_delta_angle_records": better_nonzero,
                "training_targeted_power_knn": better_training_power,
            },
            "champion_metrics": champion_metrics,
            "challenger_metrics": challenger_metrics,
            "challenger_path": str(challenger_path),
            "policy_scope": "shared_potting",
            "training_dataset_scope": self.mode,
        }
        write_json(challenger_path.parent / "evaluation.json", evaluation)
        self.event("challenger_evaluated", evaluation=evaluation)
        return evaluation

    def build_aim_only_challenger(
        self,
        cycle_id: str,
        challenger_path: Path,
        challenger: dict[str, Any],
    ) -> tuple[Path | None, dict[str, Any] | None]:
        champion = read_json(ASSET_POLICY, {})
        champion_aim = champion.get("aim_control_knn") if isinstance(champion.get("aim_control_knn"), dict) else {}
        challenger_aim = challenger.get("aim_control_knn") if isinstance(challenger.get("aim_control_knn"), dict) else {}
        champion_metrics = model_metrics(champion)
        challenger_metrics = model_metrics(challenger)
        if challenger_aim.get("status") != "ready":
            return None, None
        if challenger_metrics["aim_control_knn_rows"] <= champion_metrics["aim_control_knn_rows"]:
            return None, None
        if challenger_metrics["nonzero_delta_angle_records"] <= champion_metrics["nonzero_delta_angle_records"]:
            return None, None

        composite = copy.deepcopy(champion)
        composite["aim_control_knn"] = copy.deepcopy(challenger_aim)
        composite["policy_scope"] = "shared_potting"
        composite["training_dataset_scope"] = "reviewed_work_union"
        composite["training_trigger_mode"] = self.mode
        composite["component_promotion"] = {
            "component": "aim_control_knn",
            "cycle_id": cycle_id,
            "source_challenger": str(challenger_path),
            "preserved_components": [
                "shot_ranker",
                "runtime_geometry_gate",
                "direction_gate",
                "recommended_power",
            ],
            "champion_aim_control_knn_rows": champion_metrics["aim_control_knn_rows"],
            "challenger_aim_control_knn_rows": challenger_metrics["aim_control_knn_rows"],
            "champion_nonzero_delta_angle_records": champion_metrics["nonzero_delta_angle_records"],
            "challenger_nonzero_delta_angle_records": challenger_metrics["nonzero_delta_angle_records"],
        }
        composite_path = challenger_path.parent / "fast_policy_aim_only.json"
        write_json(composite_path, composite)
        self.event(
            "aim_only_challenger_built",
            cycle_id=cycle_id,
            challenger=str(challenger_path),
            composite=str(composite_path),
            component_promotion=composite["component_promotion"],
        )
        return composite_path, composite

    def build_training_control_challenger(
        self,
        cycle_id: str,
        challenger_path: Path,
        challenger: dict[str, Any],
    ) -> tuple[Path | None, dict[str, Any] | None]:
        champion = read_json(ASSET_POLICY, {})
        champion_metrics = model_metrics(champion)
        challenger_metrics = model_metrics(challenger)
        promoted_components: list[str] = []
        composite = copy.deepcopy(champion)

        challenger_aim = challenger.get("aim_control_knn") if isinstance(challenger.get("aim_control_knn"), dict) else {}
        if (
            challenger_aim.get("status") == "ready"
            and challenger_metrics["aim_control_knn_rows"] > champion_metrics["aim_control_knn_rows"]
            and challenger_metrics["nonzero_delta_angle_records"] > champion_metrics["nonzero_delta_angle_records"]
        ):
            composite["aim_control_knn"] = copy.deepcopy(challenger_aim)
            promoted_components.append("aim_control_knn")

        challenger_power = challenger.get("training_targeted_power_knn") if isinstance(challenger.get("training_targeted_power_knn"), dict) else {}
        if (
            challenger_power.get("status") == "ready"
            and (
                challenger_metrics["training_targeted_power_knn_rows"] > champion_metrics["training_targeted_power_knn_rows"]
                or challenger_metrics["training_targeted_power_correction_records"] > champion_metrics["training_targeted_power_correction_records"]
            )
        ):
            composite["training_targeted_power_knn"] = copy.deepcopy(challenger_power)
            promoted_components.append("training_targeted_power_knn")

        if not promoted_components:
            return None, None
        composite["policy_scope"] = "shared_potting"
        composite["training_dataset_scope"] = "reviewed_work_union"
        composite["training_trigger_mode"] = self.mode
        component_name = promoted_components[0] if len(promoted_components) == 1 else "training_control_components"
        composite["component_promotion"] = {
            "component": component_name,
            "components": promoted_components,
            "cycle_id": cycle_id,
            "source_challenger": str(challenger_path),
            "preserved_components": [
                "shot_ranker",
                "runtime_geometry_gate",
                "direction_gate",
                "recommended_power",
            ],
            "champion_aim_control_knn_rows": champion_metrics["aim_control_knn_rows"],
            "challenger_aim_control_knn_rows": challenger_metrics["aim_control_knn_rows"],
            "champion_nonzero_delta_angle_records": champion_metrics["nonzero_delta_angle_records"],
            "challenger_nonzero_delta_angle_records": challenger_metrics["nonzero_delta_angle_records"],
            "champion_training_targeted_power_knn_rows": champion_metrics["training_targeted_power_knn_rows"],
            "challenger_training_targeted_power_knn_rows": challenger_metrics["training_targeted_power_knn_rows"],
            "champion_training_targeted_power_correction_records": champion_metrics["training_targeted_power_correction_records"],
            "challenger_training_targeted_power_correction_records": challenger_metrics["training_targeted_power_correction_records"],
        }
        composite_path = challenger_path.parent / "fast_policy_training_control.json"
        write_json(composite_path, composite)
        self.event(
            "training_control_challenger_built",
            cycle_id=cycle_id,
            challenger=str(challenger_path),
            composite=str(composite_path),
            component_promotion=composite["component_promotion"],
        )
        return composite_path, composite

    def promote_challenger(self, cycle_id: str, challenger_path: Path, evaluation: dict[str, Any]) -> bool:
        if self.args.no_install:
            self.event("promotion_skipped_no_install", cycle_id=cycle_id, challenger=str(challenger_path))
            return False
        if not ASSET_POLICY.exists():
            self.event("promotion_blocked_missing_asset", cycle_id=cycle_id)
            return False
        previous_hash = sha256_file(ASSET_POLICY)
        backup = self.champion_dir / f"pre_promote_{cycle_id}_{(previous_hash or 'missing')[:12]}.json"
        shutil.copy2(ASSET_POLICY, backup)
        try:
            self.checkpoint("export_champion_asset", cycle_id=cycle_id, challenger=str(challenger_path), backup=str(backup))
            self.run_cmd(
                [sys.executable, "scripts/export_super_billiards_fast_policy_asset.py", "--input", str(challenger_path)],
                timeout=120,
                stage="export_champion_asset",
            )
            self.checkpoint("compile_champion_apk", cycle_id=cycle_id)
            self.run_cmd([".\\gradlew.bat", ":app:compileDebugKotlin"], timeout=self.args.compile_timeout, stage="compile_champion_apk")
            self.checkpoint("install_champion_apk", cycle_id=cycle_id)
            self.run_cmd([".\\gradlew.bat", ":app:installDebug"], timeout=self.args.install_timeout, stage="install_champion_apk")
        except Exception as error:
            shutil.copy2(backup, ASSET_POLICY)
            self.event("promotion_failed_asset_restored", cycle_id=cycle_id, error=str(error), backup=str(backup))
            return False
        promoted_hash = sha256_file(ASSET_POLICY)
        shutil.copy2(ASSET_POLICY, self.champion_dir / "current_fast_policy.json")
        write_json(
            self.champion_dir / "champion_meta.json",
            {
                "status": "promoted",
                "cycle_id": cycle_id,
                "updated_at": utc_now(),
                "asset_sha256": promoted_hash,
                "previous_asset_sha256": previous_hash,
                "challenger_path": str(challenger_path),
                "evaluation": evaluation,
                "metrics": model_metrics(read_json(ASSET_POLICY, {})),
            },
        )
        self.event("champion_promoted", cycle_id=cycle_id, asset_sha256=promoted_hash)
        return True

    def train_evaluate_maybe_promote(
        self,
        cycle_id: str,
        latest_session_summary: dict[str, Any] | None,
    ) -> tuple[dict[str, Any] | None, bool]:
        try:
            challenger_path, challenger, dataset_summary = self.build_dataset_and_train_challenger(cycle_id)
            if challenger_path is None:
                return None, False
            evaluation = self.evaluate_challenger(challenger_path, challenger, dataset_summary, latest_session_summary)
            promotion_path = challenger_path
            if self.training_arena_mode and not evaluation.get("passed"):
                write_json(challenger_path.parent / "evaluation_full_model.json", evaluation)
                component_path, component_challenger = self.build_training_control_challenger(
                    cycle_id,
                    challenger_path,
                    challenger,
                )
                if component_path is not None and component_challenger is not None:
                    component_evaluation = self.evaluate_challenger(
                        component_path,
                        component_challenger,
                        dataset_summary,
                        latest_session_summary,
                    )
                    promoted_components = nested(component_challenger, "component_promotion", "components") or []
                    component_evaluation["promotion_scope"] = "+".join(promoted_components) or "training_control_components"
                    component_evaluation["full_model_evaluation"] = evaluation
                    write_json(component_path.parent / "evaluation_training_control.json", component_evaluation)
                    if component_evaluation.get("passed"):
                        evaluation = component_evaluation
                        promotion_path = component_path
            promoted = self.promote_challenger(cycle_id, promotion_path, evaluation) if evaluation.get("passed") else False
            self.save_queue(self.pending_training_path, [])
            return evaluation, promoted
        except Exception as error:
            self.event("training_pipeline_failed", cycle_id=cycle_id, error=str(error), traceback=traceback.format_exc()[-5000:])
            return None, False

    def run_cycle(self, cycle_number: int) -> dict[str, Any]:
        cycle_id = cycle_id_now()
        cycle_started = utc_now()
        self.checkpoint("cycle_start", cycle_id=cycle_id, cycle_number=cycle_number)
        self.event("cycle_start", cycle_id=cycle_id, cycle_number=cycle_number)
        pending_review_processed = self.process_pending_reviews(cycle_id)
        session_dir: Path | None = None
        summary: dict[str, Any] | None = None
        review_artifacts: dict[str, str | None] = {}
        errors: list[str] = []
        recovery_actions: list[dict[str, Any]] = []
        evaluation: dict[str, Any] | None = None
        promoted = False
        session_outcome = "unknown"
        next_state = "continue"
        try:
            session_dir, summary = self.play_one_game(cycle_id)
            session_outcome = self.classify_session_outcome(summary, session_dir)
            if self.training_arena_mode:
                if session_outcome == "cleared":
                    next_state = "stop_on_clear"
                    self.event("training_arena_cleared_stop", cycle_id=cycle_id, session_dir=str(session_dir))
                elif session_outcome == "interrupted":
                    recovery = self.reset_training_arena_after_review(
                        cycle_id,
                        summary,
                        reason="interrupted_attempt",
                        session_dir=session_dir,
                    )
                    recovery_actions.append(recovery)
                    next_state = str(recovery.get("next_state") or "initial_table_unverified")
                else:
                    review_completed = False
                    try:
                        review_artifacts = self.review_session(session_dir, cycle_id)
                        self.add_pending_training(session_dir)
                        review_completed = True
                    except Exception as error:
                        errors.append(f"review_failed:{error}")
                        self.add_pending_review(session_dir)
                        self.event("review_failed_queued", cycle_id=cycle_id, session_dir=str(session_dir), error=str(error))
                    if review_completed:
                        evaluation, promoted = self.train_evaluate_maybe_promote(cycle_id, summary)
                        recovery = self.reset_training_arena_after_review(
                            cycle_id,
                            summary,
                            reason="failed_attempt_review_completed",
                            session_dir=session_dir,
                        )
                        recovery_actions.append(recovery)
                        next_state = str(recovery.get("next_state") or "initial_table_unverified")
                    else:
                        next_state = "await_review_before_reset"
                        self.event("training_reset_deferred_until_review", cycle_id=cycle_id, session_dir=str(session_dir))
            else:
                try:
                    review_artifacts = self.review_session(session_dir, cycle_id)
                    self.add_pending_training(session_dir)
                except Exception as error:
                    errors.append(f"review_failed:{error}")
                    self.add_pending_review(session_dir)
                    self.event("review_failed_queued", cycle_id=cycle_id, session_dir=str(session_dir), error=str(error))
                evaluation, promoted = self.train_evaluate_maybe_promote(cycle_id, summary)
                recovery_actions.append(self.recover_to_ranked_mode(cycle_id, reason="after_cycle"))
        except Exception as error:
            errors.append(str(error))
            append_jsonl(
                self.failed_cycles_path,
                {
                    "cycle_id": cycle_id,
                    "ts": utc_now(),
                    "error": str(error),
                    "traceback": traceback.format_exc(),
                    "session_dir": str(session_dir) if session_dir else None,
                },
            )
            screenshot = self.capture_screenshot(cycle_id, "failed_cycle")
            if self.training_arena_mode:
                session_outcome = TrainingArenaOutcome.INTERRUPTED.value
                directive = self.training_supervisor.review(
                    summary or {},
                    session_dir,
                    interruption_reason=str(error),
                )
                receipt = self.training_executor.execute(directive)
                verification = receipt
                verification_session_dir: Path | None = None
                if receipt.next_state == TrainingArenaNextState.VERIFYING_INITIAL:
                    self.training_resets += 1
                    time.sleep(2.0)
                    evidence, verification_session_dir, _ = self.collect_training_initial_table_evidence(
                        cycle_id,
                        reason="exception_interrupted_attempt",
                    )
                    verification = self.training_executor.verify_initial_table(evidence)
                self.training_initial_table_ready = verification.next_state == TrainingArenaNextState.READY_TO_PLAY
                next_state = verification.next_state.value
                recovery_actions.append({
                    "directive": directive.to_dict(),
                    "receipt": receipt.to_dict(),
                    "verification_receipt": verification.to_dict(),
                    "tap_evidence": dict(self.last_training_control_tap_evidence),
                    "verification_session_dir": str(verification_session_dir) if verification_session_dir else None,
                    "failure_screenshot": str(screenshot) if screenshot else None,
                })
            else:
                recovery = self.recover_to_ranked_mode(cycle_id, reason="after_error")
                if screenshot:
                    recovery["failure_screenshot"] = str(screenshot)
                recovery_actions.append(recovery)
        record = self.build_cycle_record(
            cycle_id=cycle_id,
            cycle_number=cycle_number,
            started_at=cycle_started,
            session_dir=session_dir,
            summary=summary,
            review_artifacts=review_artifacts,
            pending_review_processed=pending_review_processed,
            evaluation=evaluation,
            promoted=promoted,
            errors=errors,
            recovery_actions=recovery_actions,
            session_outcome=session_outcome,
            next_state=next_state,
        )
        append_jsonl(self.run_log_path, record)
        self.checkpoint("cycle_complete", cycle_id=cycle_id, next_state=next_state)
        self.event("cycle_complete", cycle_id=cycle_id, promoted=promoted, errors=errors, next_state=next_state)
        return record

    def build_cycle_record(
        self,
        *,
        cycle_id: str,
        cycle_number: int,
        started_at: str,
        session_dir: Path | None,
        summary: dict[str, Any] | None,
        review_artifacts: dict[str, str | None],
        pending_review_processed: int,
        evaluation: dict[str, Any] | None,
        promoted: bool,
        errors: list[str],
        recovery_actions: list[dict[str, Any]],
        session_outcome: str,
        next_state: str,
    ) -> dict[str, Any]:
        summary = summary or {}
        target_potted_counts = summary.get("power_result_target_potted_counts") if isinstance(summary, dict) else {}
        latency = summary.get("latency_avg_ms") if isinstance(summary, dict) else {}
        mode_trainable_path = self.dataset_dir / "trainable_shots.jsonl"
        mode_dataset_summary = read_json(self.dataset_dir / "dataset_summary.json", {})
        model_trainable_path = self.model_dataset_dir / "trainable_shots.jsonl"
        model_dataset_summary = read_json(self.model_dataset_dir / "dataset_summary.json", {})
        mode_trainable_rows = count_jsonl(mode_trainable_path)
        model_trainable_rows = count_jsonl(model_trainable_path)
        active_model = read_json(ASSET_POLICY, {})
        aim_knn = active_model.get("aim_control_knn") if isinstance(active_model.get("aim_control_knn"), dict) else {}
        return {
            "cycle_id": cycle_id,
            "cycle_number": cycle_number,
            "started_at": started_at,
            "ended_at": utc_now(),
            "controller_mode": self.mode,
            "policy_scope": "shared_potting",
            "collection_root": str(self.collection_root),
            "dataset_dir": str(self.dataset_dir),
            "model_dataset_dir": str(self.model_dataset_dir),
            "session_id": session_dir.name if session_dir else None,
            "session_dir": str(session_dir) if session_dir else None,
            "session_outcome": session_outcome,
            "champion_asset_sha256": sha256_file(ASSET_POLICY),
            "steps": summary.get("steps"),
            "effective_shot_steps": summary.get("effective_shot_steps"),
            "power_result_unique_shot_ids": summary.get("power_result_unique_shot_ids"),
            "power_result_duplicate_rows": summary.get("power_result_duplicate_rows"),
            "target_potted_true": (target_potted_counts or {}).get("True"),
            "target_potted_false": (target_potted_counts or {}).get("False"),
            "target_potted_none": (target_potted_counts or {}).get("None"),
            "candidate_rejected_entries": summary.get("candidate_rejected_entries"),
            "candidate_rejected_ids": summary.get("candidate_rejected_ids"),
            "replan_requested_steps": summary.get("replan_requested_steps"),
            "vlm_timeout_steps": summary.get("timeout_like_steps"),
            "avg_vlm_latency_ms": (latency or {}).get("vlm_ms"),
            "new_raw_samples": summary.get("training_samples"),
            "new_teacher_labels": int(review_artifacts.get("labeled_rows") or 0) if review_artifacts else 0,
            "new_trainable_samples": mode_trainable_rows,
            "new_nonzero_target_prediction_labels": nested(active_model, "aim_control_knn", "nonzero_delta_angle_records"),
            "dataset_total_rows": mode_dataset_summary.get("rows") if isinstance(mode_dataset_summary, dict) else None,
            "mode_dataset_trainable_rows": mode_trainable_rows,
            "mode_dataset_total_rows": mode_dataset_summary.get("rows") if isinstance(mode_dataset_summary, dict) else None,
            "model_dataset_trainable_rows": model_trainable_rows,
            "model_dataset_total_rows": model_dataset_summary.get("rows") if isinstance(model_dataset_summary, dict) else None,
            "aim_control_knn_rows": aim_knn.get("rows"),
            "aim_control_knn_status": aim_knn.get("status"),
            "challenger_evaluation": evaluation,
            "promoted_champion": promoted,
            "apk_reinstalled": promoted,
            "adb_recoveries": self.adb_recoveries,
            "douyin_recoveries": self.douyin_recoveries,
            "minigame_recoveries": self.minigame_recoveries,
            "ranked_recoveries": self.ranked_recoveries,
            "training_resets": self.training_resets,
            "pending_review_processed": pending_review_processed,
            "pending_review_sessions": self.load_queue(self.pending_review_path),
            "pending_training_samples": self.load_queue(self.pending_training_path),
            "errors": errors,
            "recovery_actions": recovery_actions,
            "next_state": next_state,
        }

    def run(self) -> None:
        self.work_root.mkdir(parents=True, exist_ok=True)
        self.lock.acquire()
        try:
            champion_meta = self.init_champion()
            self.event("controller_start", dry_run=self.args.dry_run, champion=champion_meta)
            if self.args.dry_run:
                self.checkpoint("dry_run_complete", champion=champion_meta)
                return
            cycle_number = 0
            while True:
                cycle_number += 1
                record = self.run_cycle(cycle_number)
                if record.get("next_state") == "stop_on_clear":
                    self.event("controller_stop_on_clear", cycle_number=cycle_number)
                    break
                if record.get("next_state") in {"initial_table_unverified", "await_review_before_reset"}:
                    self.event(
                        "controller_retry_recovery_not_ready",
                        cycle_number=cycle_number,
                        next_state=record.get("next_state"),
                    )
                    if self.args.max_cycles and cycle_number >= self.args.max_cycles:
                        self.event("max_cycles_reached", max_cycles=self.args.max_cycles)
                        break
                    time.sleep(max(3.0, self.args.loop_sleep))
                    continue
                if self.args.max_cycles and cycle_number >= self.args.max_cycles:
                    self.event("max_cycles_reached", max_cycles=self.args.max_cycles)
                    break
                time.sleep(self.args.loop_sleep)
        except KeyboardInterrupt:
            self.event("manual_keyboard_interrupt")
            raise
        finally:
            self.lock.release()


def main() -> int:
    args = parse_args()
    loop = SelfEvolutionLoop(args)
    try:
        loop.run()
    except KeyboardInterrupt:
        return 130
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
