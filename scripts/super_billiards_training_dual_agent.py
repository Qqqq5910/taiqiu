from __future__ import annotations

import json
from dataclasses import asdict, dataclass, field
from enum import Enum
from pathlib import Path
from typing import Any, Callable, Iterable, Mapping, Sequence


class TrainingArenaOutcome(str, Enum):
    CLEARED = "cleared"
    FAILED = "failed"
    INTERRUPTED = "interrupted"


class TrainingArenaDirectiveName(str, Enum):
    STOP_SUCCESS = "stop_success"
    RETRY = "retry"
    RESET = "reset"
    VERIFY_INITIAL = "verify_initial"


class TrainingArenaNextState(str, Enum):
    STOP_ON_CLEAR = "stop_on_clear"
    RETRY_REQUIRED = "retry_required"
    RESET_REQUIRED = "reset_required"
    VERIFYING_INITIAL = "verifying_initial"
    READY_TO_PLAY = "ready_to_play"
    INITIAL_TABLE_UNVERIFIED = "initial_table_unverified"


def first(mapping: Mapping[str, Any] | None, *keys: str) -> Any:
    if not isinstance(mapping, Mapping):
        return None
    return next((mapping[key] for key in keys if mapping.get(key) is not None), None)


def as_bool(value: Any) -> bool | None:
    if isinstance(value, bool):
        return value
    if isinstance(value, (int, float)):
        return value != 0
    if isinstance(value, str):
        value = value.strip().lower()
        if value in {"true", "1", "yes", "on"}:
            return True
        if value in {"false", "0", "no", "off"}:
            return False
    return None


def as_int(value: Any) -> int | None:
    try:
        return None if value is None or isinstance(value, bool) else int(float(value))
    except (TypeError, ValueError):
        return None


def read_jsonl(path: Path) -> list[dict[str, Any]]:
    if not path.exists():
        return []
    rows: list[dict[str, Any]] = []
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        try:
            value = json.loads(line)
        except json.JSONDecodeError:
            continue
        if isinstance(value, dict):
            rows.append(value)
    return rows


def jsonable(value: Any) -> Any:
    if isinstance(value, Enum):
        return value.value
    if isinstance(value, dict):
        return {key: jsonable(item) for key, item in value.items()}
    if isinstance(value, (list, tuple)):
        return [jsonable(item) for item in value]
    return value


def layout_signature(row: Mapping[str, Any]) -> str | None:
    explicit = first(row, "layout_signature", "layoutSignature", "table_layout_signature")
    if explicit:
        return str(explicit)
    observation = first(row, "local_ball_count_observation", "localBallCountObservation")
    centers = first(observation, "mergedTargetCenters", "merged_target_centers")
    points: list[tuple[int, int]] = []
    if isinstance(centers, list):
        for center in centers:
            x = as_int(first(center, "x", "centerX")) if isinstance(center, Mapping) else None
            y = as_int(first(center, "y", "centerY")) if isinstance(center, Mapping) else None
            if x is not None and y is not None:
                points.append((round(x / 16), round(y / 16)))
    selected_id = str(first(row, "selected_cue_candidate_id", "selectedCueCandidateId") or "")
    cue: tuple[int, int] | None = None
    candidates = first(row, "training_cue_ball_candidates", "trainingCueBallCandidates")
    if isinstance(candidates, list):
        for candidate in candidates:
            if not isinstance(candidate, Mapping):
                continue
            candidate_id = str(first(candidate, "candidateId", "candidate_id") or "")
            selected = candidate_id == selected_id or as_bool(first(candidate, "selectedAsStableCueBall")) is True
            if not selected:
                continue
            x, y = as_int(first(candidate, "centerX")), as_int(first(candidate, "centerY"))
            if x is not None and y is not None:
                cue = (round(x / 16), round(y / 16))
                break
    if not points or cue is None:
        return None
    targets = ";".join(f"{x}:{y}" for x, y in sorted(points))
    return f"cue={cue[0]}:{cue[1]}|targets={targets}"


@dataclass(frozen=True)
class InitialTableFrame:
    stable: bool
    object_ball_count: int | None
    total_ball_count: int | None
    cue_ball_visible: bool
    overlay_present: bool
    actionable: bool
    layout_signature: str | None
    source_step: int | None = None
    screen_state: str = ""

    @classmethod
    def from_row(cls, row: Mapping[str, Any]) -> "InitialTableFrame":
        screen_state = str(first(row, "screen_state", "screenState", "final_state") or "").upper()
        cue_visible = as_bool(first(row, "cue_ball_visible", "cueBallVisible")) is True
        stable_value = as_bool(
            first(row, "stable", "table_stable", "tableStable", "balls_stable", "stable_cue_ball_visible")
        )
        unstable = ("MOVING", "LOADING", "RECOVERY_LIMIT", "SCREENSHOT_FAILURE", "GAME_OVER")
        stable = stable_value is True and not any(marker in screen_state for marker in unstable)
        overlay_value = as_bool(first(row, "overlay_present", "overlayPresent", "has_overlay"))
        overlays = ("MISS", "RETRY", "SUCCESS", "FORM", "POPUP", "SETTLEMENT", "GAME_OVER")
        overlay_present = overlay_value is True or any(marker in screen_state for marker in overlays)
        actionable_value = as_bool(first(row, "actionable", "table_actionable", "tableActionable"))
        action_name = str(first(row, "action_name", "actionName") or "").lower()
        actionable = (
            actionable_value is True
            if actionable_value is not None
            else stable
            and cue_visible
            and not overlay_present
            and action_name in {"wait", "powershot", "localaimscan", "scanandshot", "aimandshot"}
        )
        return cls(
            stable=stable,
            object_ball_count=as_int(first(row, "table_object_ball_count", "tableObjectBallCount")),
            total_ball_count=as_int(first(row, "table_total_ball_count", "tableTotalBallCount")),
            cue_ball_visible=cue_visible,
            overlay_present=overlay_present,
            actionable=actionable,
            layout_signature=layout_signature(row),
            source_step=as_int(first(row, "step", "source_step")),
            screen_state=screen_state,
        )

    def rejection_reasons(self) -> list[str]:
        reasons: list[str] = []
        if not self.stable:
            reasons.append("frame_not_stable")
        if self.object_ball_count != 8:
            reasons.append(f"object_ball_count={self.object_ball_count}")
        if self.total_ball_count != 9:
            reasons.append(f"total_ball_count={self.total_ball_count}")
        if not self.cue_ball_visible:
            reasons.append("cue_ball_not_visible")
        if self.overlay_present:
            reasons.append("overlay_present")
        if not self.actionable:
            reasons.append("frame_not_actionable")
        if not self.layout_signature:
            reasons.append("layout_signature_missing")
        return reasons


@dataclass(frozen=True)
class InitialTableEvidence:
    frames: tuple[InitialTableFrame, ...] = ()
    source: str = ""
    collection_error: str | None = None

    @classmethod
    def from_rows(
        cls,
        rows: Iterable[Mapping[str, Any]],
        *,
        source: str = "trajectory",
        collection_error: str | None = None,
    ) -> "InitialTableEvidence":
        return cls(
            frames=tuple(InitialTableFrame.from_row(row) for row in rows if isinstance(row, Mapping)),
            source=source,
            collection_error=collection_error,
        )

    @classmethod
    def from_session_dir(cls, session_dir: Path, collection_error: str | None = None) -> "InitialTableEvidence":
        return cls.from_rows(
            read_jsonl(session_dir / "trajectory.jsonl"),
            source=str(session_dir),
            collection_error=collection_error,
        )

    def verified_pair(self) -> tuple[int, int] | None:
        for index in range(1, len(self.frames)):
            previous, current = self.frames[index - 1], self.frames[index]
            if previous.rejection_reasons() or current.rejection_reasons():
                continue
            if previous.layout_signature == current.layout_signature:
                return index - 1, index
        return None

    @property
    def verified(self) -> bool:
        return self.collection_error is None and self.verified_pair() is not None

    def rejection_reasons(self) -> list[str]:
        if self.collection_error:
            return [f"collection_error:{self.collection_error}"]
        if self.verified:
            return []
        if len(self.frames) < 2:
            return [f"insufficient_frames:{len(self.frames)}"]
        reasons = self.frames[-2].rejection_reasons() + self.frames[-1].rejection_reasons()
        if not reasons and self.frames[-2].layout_signature != self.frames[-1].layout_signature:
            reasons.append("layout_signature_mismatch")
        return list(dict.fromkeys(reasons or ["no_consecutive_verified_pair"]))

    def to_dict(self) -> dict[str, Any]:
        payload = asdict(self)
        payload.update(
            verified=self.verified,
            verified_pair=self.verified_pair(),
            rejection_reasons=self.rejection_reasons(),
        )
        return jsonable(payload)


def power_records(rows: Sequence[Mapping[str, Any]]) -> Iterable[Mapping[str, Any]]:
    for row in rows:
        for key in ("power_result_log", "powerResultLog", "power_result_update", "powerResultUpdate"):
            value = row.get(key)
            if isinstance(value, Mapping):
                yield value
        for container_key in ("features", "execution", "result"):
            container = row.get(container_key)
            if not isinstance(container, Mapping):
                continue
            for key in ("power_result_log", "powerResultLog", "power_result_update", "powerResultUpdate"):
                value = container.get(key)
                if isinstance(value, Mapping):
                    yield value


def merge_shots(records: Iterable[Mapping[str, Any]]) -> dict[str, dict[str, Any]]:
    merged: dict[str, dict[str, Any]] = {}
    priorities: dict[str, tuple[int, int]] = {}
    for order, record in enumerate(records):
        shot_id = str(first(record, "shot_id", "shotId") or "").strip()
        if not shot_id or as_bool(first(record, "shot_fired", "shotFired")) is False:
            continue
        updates = as_int(first(record, "result_update_count", "resultUpdateCount")) or 0
        source = str(first(record, "result_source", "resultSource") or "").lower()
        priority = (updates + (1 if "update" in source else 0), order)
        if shot_id not in merged:
            merged[shot_id], priorities[shot_id] = dict(record), priority
            continue
        target = merged[shot_id]
        if priority >= priorities[shot_id]:
            target.update({key: value for key, value in record.items() if value is not None})
            priorities[shot_id] = priority
        else:
            for key, value in record.items():
                if value is not None and target.get(key) is None:
                    target[key] = value
    return merged


def direct_intended_results(summary: Mapping[str, Any]) -> list[bool | None] | None:
    value = first(
        summary,
        "intended_target_potted_by_shot",
        "intendedTargetPottedByShot",
        "intended_target_potted_results",
    )
    values = list(value.values()) if isinstance(value, Mapping) else value
    return [as_bool(item) for item in values] if isinstance(values, list) else None


@dataclass(frozen=True)
class TrainingArenaSessionEvidence:
    form_success_evidence: bool
    form_success_source: str | None
    unique_actual_shot_count: int
    intended_target_potted_true_count: int
    all_eight_intended_target_potted: bool
    intended_target_inferred_from_terminal_form: bool
    initial_object_ball_count: int | None
    final_object_ball_count: int | None
    ninth_shot_detected: bool
    formal_failure_evidence: bool
    formal_failure_source: str | None
    interruption_markers: tuple[str, ...]
    strict_clear_gate_passed: bool
    clear_gate_failures: tuple[str, ...]

    @classmethod
    def from_session(
        cls,
        summary: Mapping[str, Any] | None,
        session_dir: Path | None = None,
        interruption_reason: str | None = None,
    ) -> "TrainingArenaSessionEvidence":
        summary = summary if isinstance(summary, Mapping) else {}
        trajectory = read_jsonl(session_dir / "trajectory.jsonl") if session_dir else []
        samples = read_jsonl(session_dir / "training_samples.jsonl") if session_dir else []
        direct_rows = first(summary, "shot_results", "shotResults", "power_results")
        direct_rows = [row for row in direct_rows if isinstance(row, Mapping)] if isinstance(direct_rows, list) else []
        shots = merge_shots(list(power_records(trajectory)) + list(power_records(samples)) + direct_rows)
        fallback_count = as_int(
            first(summary, "unique_actual_shot_count", "uniqueActualShotCount", "power_result_unique_shot_ids")
        )
        shot_count = len(shots) if shots else (fallback_count or 0)
        intended = direct_intended_results(summary)
        if intended is None:
            intended = [
                as_bool(first(result, "intended_target_potted", "intendedTargetPotted", "target_potted"))
                for result in shots.values()
            ]
        explicit_intended_failure = any(result is False for result in intended)
        intended_true = sum(result is True for result in intended)
        all_eight = shot_count == 8 and len(intended) == 8 and intended_true == 8
        table_rows = [row for row in trajectory if as_int(first(row, "table_object_ball_count", "tableObjectBallCount")) is not None]
        initial_count = as_int(first(summary, "initial_object_ball_count", "initialObjectBallCount"))
        final_count = as_int(first(summary, "final_object_ball_count", "finalObjectBallCount"))
        if initial_count is None and table_rows:
            initial_count = as_int(first(table_rows[0], "table_object_ball_count", "tableObjectBallCount"))
        if final_count is None and table_rows:
            final_count = as_int(first(table_rows[-1], "table_object_ball_count", "tableObjectBallCount"))
        form_evidence = as_bool(
            first(
                summary,
                "fill_game_info_detected",
                "fillGameInfoDetected",
                "challenge_success_form_detected",
                "form_success_evidence",
            )
        ) is True
        form_source: str | None = "summary" if form_evidence else None
        if not form_evidence:
            for row in trajectory:
                state = str(first(row, "screen_state", "screenState") or "").upper()
                action = str(first(row, "action_name", "actionName") or "").lower()
                outcome = str(row.get("outcome") or "").lower()
                reason = str(row.get("reason") or "").lower()
                form_text = "填写球局信息" in reason or "fill-game-info" in reason or "fill game info" in reason
                if state == "CHALLENGE_SUCCESS" and action == "finish" and (outcome == "success" or form_text):
                    form_evidence, form_source = True, f"trajectory_step_{as_int(row.get('step'))}"
                    break
        formal_failure = as_bool(
            first(summary, "formal_failure_popup_detected", "retry_popup_detected", "missRetryDialogDetected")
        ) is True
        failure_source: str | None = "summary" if formal_failure else None
        failure_states = {"MISS_RETRY", "CHALLENGE_MISS_REVIEW_REQUIRED", "CHALLENGE_RETRY", "RETRY_REQUIRED"}
        final_state = str(first(summary, "final_state", "finalState") or "").upper()
        if not formal_failure and final_state in failure_states:
            formal_failure, failure_source = True, f"summary_final_state:{final_state}"
        if not formal_failure:
            for row in trajectory:
                state = str(first(row, "screen_state", "screenState") or "").upper()
                status = str(row.get("status") or "").lower()
                detail = f"{row.get('reason') or ''} {row.get('detail') or ''}"
                if state in failure_states or status in {
                    "challenge_miss_review_required",
                    "prior_shot_miss_retry_screen",
                } or "闯关成功才能完成关卡创建" in detail:
                    formal_failure, failure_source = True, f"trajectory_step_{as_int(row.get('step'))}"
                    break
        ninth_shot = as_bool(first(summary, "ninth_shot_detected", "ninthShotDetected")) is True or shot_count > 8
        terminal_form_proves_strict_clear = (
            form_evidence
            and shot_count == 8
            and initial_count == 8
            and not ninth_shot
            and not explicit_intended_failure
        )
        inferred_from_form = terminal_form_proves_strict_clear and not all_eight
        if terminal_form_proves_strict_clear:
            all_eight = True
            intended_true = 8
        summary_text = " ".join(
            str(first(summary, key) or "")
            for key in ("final_state", "terminal_reason", "stopped_by", "status", "error", "exception")
        )
        interruption_text = f"{summary_text} {interruption_reason or ''}".upper()
        markers = tuple(
            marker
            for marker in (
                "TRAINING_PERCEPTION_RECOVERY_LIMIT",
                "TRAINING_ARENA_PERCEPTION_RECOVERY_LIMIT",
                "SCREENSHOT_FAILURE",
                "SCREENSHOT_FAILED",
                "TIMEOUT",
                "TIMED OUT",
                "EXCEPTION",
                "UNKNOWN",
                "INTERRUPT",
            )
            if marker in interruption_text
        )
        failures: list[str] = []
        if not form_evidence:
            failures.append("fill_game_info_form_not_proven")
        if shot_count != 8:
            failures.append(f"unique_actual_shot_count={shot_count}")
        if not all_eight:
            failures.append(f"intended_target_potted_true_count={intended_true}/8")
        if initial_count != 8:
            failures.append(f"initial_object_ball_count={initial_count}")
        if final_count != 0 and not terminal_form_proves_strict_clear:
            failures.append(f"final_object_ball_count={final_count}")
        if ninth_shot:
            failures.append("ninth_shot_detected")
        return cls(
            form_success_evidence=form_evidence,
            form_success_source=form_source,
            unique_actual_shot_count=shot_count,
            intended_target_potted_true_count=intended_true,
            all_eight_intended_target_potted=all_eight,
            intended_target_inferred_from_terminal_form=inferred_from_form,
            initial_object_ball_count=initial_count,
            final_object_ball_count=final_count,
            ninth_shot_detected=ninth_shot,
            formal_failure_evidence=formal_failure,
            formal_failure_source=failure_source,
            interruption_markers=markers,
            strict_clear_gate_passed=not failures,
            clear_gate_failures=tuple(failures),
        )

    def to_dict(self) -> dict[str, Any]:
        return jsonable(asdict(self))


@dataclass(frozen=True)
class SupervisorDirective:
    outcome: TrainingArenaOutcome
    directive: TrainingArenaDirectiveName
    reason: str
    next_state: TrainingArenaNextState
    evidence: TrainingArenaSessionEvidence

    def to_dict(self) -> dict[str, Any]:
        return jsonable(asdict(self))


@dataclass(frozen=True)
class ExecutorReceipt:
    directive: TrainingArenaDirectiveName
    ok: bool
    performed: bool
    next_state: TrainingArenaNextState
    reason: str
    clicked_text: str | None = None
    evidence: dict[str, Any] = field(default_factory=dict)

    def to_dict(self) -> dict[str, Any]:
        return jsonable(asdict(self))


class TrainingArenaSupervisorAgent:
    def review(
        self,
        summary: Mapping[str, Any] | None,
        session_dir: Path | None = None,
        interruption_reason: str | None = None,
    ) -> SupervisorDirective:
        evidence = TrainingArenaSessionEvidence.from_session(summary, session_dir, interruption_reason)
        if evidence.strict_clear_gate_passed:
            return SupervisorDirective(
                outcome=TrainingArenaOutcome.CLEARED,
                directive=TrainingArenaDirectiveName.STOP_SUCCESS,
                reason="strict eight-shot Fill Game Info gate passed",
                next_state=TrainingArenaNextState.STOP_ON_CLEAR,
                evidence=evidence,
            )
        if evidence.formal_failure_evidence:
            return SupervisorDirective(
                outcome=TrainingArenaOutcome.FAILED,
                directive=TrainingArenaDirectiveName.RETRY,
                reason=f"formal retry/failure dialog detected via {evidence.formal_failure_source}",
                next_state=TrainingArenaNextState.RETRY_REQUIRED,
                evidence=evidence,
            )
        if evidence.unique_actual_shot_count >= 8:
            return SupervisorDirective(
                outcome=TrainingArenaOutcome.FAILED,
                directive=TrainingArenaDirectiveName.RETRY,
                reason="complete eight-shot gate failed: " + ", ".join(evidence.clear_gate_failures),
                next_state=TrainingArenaNextState.RETRY_REQUIRED,
                evidence=evidence,
            )
        detail = ",".join(evidence.interruption_markers) or interruption_reason or "unknown_or_mid_table"
        return SupervisorDirective(
            outcome=TrainingArenaOutcome.INTERRUPTED,
            directive=TrainingArenaDirectiveName.RESET,
            reason=f"training attempt interrupted: {detail}",
            next_state=TrainingArenaNextState.RESET_REQUIRED,
            evidence=evidence,
        )


class TrainingArenaExecutorAgent:
    RETRY_TEXTS = ("重新闯关", "再试一次", "重新挑战", "重试")
    RESET_TEXTS = ("重置球位置", "重置球位")

    def __init__(self, tap_visible_text: Callable[[Sequence[str]], str | None]) -> None:
        self._tap_visible_text = tap_visible_text

    def execute(self, directive: SupervisorDirective) -> ExecutorReceipt:
        if directive.directive == TrainingArenaDirectiveName.STOP_SUCCESS:
            return ExecutorReceipt(
                directive=directive.directive,
                ok=True,
                performed=False,
                next_state=TrainingArenaNextState.STOP_ON_CLEAR,
                reason="success form preserved; no UI tap performed",
                evidence=directive.evidence.to_dict(),
            )
        if directive.directive == TrainingArenaDirectiveName.RETRY:
            return self._click_whitelisted(directive, self.RETRY_TEXTS, "retry")
        if directive.directive == TrainingArenaDirectiveName.RESET:
            return self._click_whitelisted(directive, self.RESET_TEXTS, "reset-ball")
        return ExecutorReceipt(
            directive=directive.directive,
            ok=False,
            performed=False,
            next_state=TrainingArenaNextState.INITIAL_TABLE_UNVERIFIED,
            reason=f"unsupported directive: {directive.directive.value}",
            evidence=directive.evidence.to_dict(),
        )

    def _click_whitelisted(
        self,
        directive: SupervisorDirective,
        texts: Sequence[str],
        label: str,
    ) -> ExecutorReceipt:
        clicked_text = self._tap_visible_text(texts)
        if clicked_text not in texts:
            return ExecutorReceipt(
                directive=directive.directive,
                ok=False,
                performed=False,
                next_state=TrainingArenaNextState.INITIAL_TABLE_UNVERIFIED,
                reason=f"no visible whitelisted {label} text; coordinate fallback forbidden",
                evidence=directive.evidence.to_dict(),
            )
        return ExecutorReceipt(
            directive=directive.directive,
            ok=True,
            performed=True,
            next_state=TrainingArenaNextState.VERIFYING_INITIAL,
            reason=f"visible {label} text clicked; unrelated controls were never eligible",
            clicked_text=clicked_text,
            evidence=directive.evidence.to_dict(),
        )

    def verify_initial_table(self, evidence: InitialTableEvidence) -> ExecutorReceipt:
        if evidence.verified:
            return ExecutorReceipt(
                directive=TrainingArenaDirectiveName.VERIFY_INITIAL,
                ok=True,
                performed=False,
                next_state=TrainingArenaNextState.READY_TO_PLAY,
                reason="two consecutive stable 8+1 actionable frames share the same layout signature",
                evidence=evidence.to_dict(),
            )
        return ExecutorReceipt(
            directive=TrainingArenaDirectiveName.VERIFY_INITIAL,
            ok=False,
            performed=False,
            next_state=TrainingArenaNextState.INITIAL_TABLE_UNVERIFIED,
            reason="initial table verification failed: " + ", ".join(evidence.rejection_reasons()),
            evidence=evidence.to_dict(),
        )
