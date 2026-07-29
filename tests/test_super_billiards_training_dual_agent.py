from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch


REPO_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(REPO_ROOT / "scripts"))

from run_super_billiards_self_evolution_loop import SelfEvolutionLoop
from super_billiards_training_dual_agent import (
    InitialTableEvidence,
    TrainingArenaDirectiveName,
    TrainingArenaExecutorAgent,
    TrainingArenaNextState,
    TrainingArenaOutcome,
    TrainingArenaSupervisorAgent,
)


class TrainingArenaSupervisorAgentTest(unittest.TestCase):
    def setUp(self) -> None:
        self.supervisor = TrainingArenaSupervisorAgent()

    def test_strict_clear_requires_fill_form_and_eight_intended_pots(self) -> None:
        directive = self.supervisor.review(
            {
                "fill_game_info_detected": True,
                "unique_actual_shot_count": 8,
                "intended_target_potted_results": [True] * 8,
                "initial_object_ball_count": 8,
                "final_object_ball_count": 0,
            }
        )

        self.assertEqual(TrainingArenaOutcome.CLEARED, directive.outcome)
        self.assertEqual(TrainingArenaDirectiveName.STOP_SUCCESS, directive.directive)
        self.assertEqual(TrainingArenaNextState.STOP_ON_CLEAR, directive.next_state)

    def test_success_state_string_alone_never_passes_gate(self) -> None:
        directive = self.supervisor.review(
            {
                "final_state": "CHALLENGE_SUCCESS",
                "unique_actual_shot_count": 3,
                "initial_object_ball_count": 8,
                "final_object_ball_count": 0,
            }
        )

        self.assertEqual(TrainingArenaOutcome.INTERRUPTED, directive.outcome)
        self.assertEqual(TrainingArenaDirectiveName.RESET, directive.directive)

    def test_fill_form_and_eight_shots_can_close_missing_result_labels(self) -> None:
        directive = self.supervisor.review(
            {
                "fill_game_info_detected": True,
                "unique_actual_shot_count": 8,
                "initial_object_ball_count": 8,
                "final_object_ball_count": 1,
            }
        )

        self.assertEqual(TrainingArenaOutcome.CLEARED, directive.outcome)
        self.assertEqual(TrainingArenaDirectiveName.STOP_SUCCESS, directive.directive)
        self.assertTrue(directive.evidence.intended_target_inferred_from_terminal_form)
        self.assertEqual(8, directive.evidence.intended_target_potted_true_count)

    def test_fill_form_does_not_override_explicit_failed_target_result(self) -> None:
        directive = self.supervisor.review(
            {
                "fill_game_info_detected": True,
                "unique_actual_shot_count": 8,
                "intended_target_potted_results": [True] * 7 + [False],
                "initial_object_ball_count": 8,
                "final_object_ball_count": 0,
            }
        )

        self.assertEqual(TrainingArenaOutcome.FAILED, directive.outcome)
        self.assertEqual(TrainingArenaDirectiveName.RETRY, directive.directive)
        self.assertFalse(directive.evidence.intended_target_inferred_from_terminal_form)

    def test_complete_eight_shot_gate_failure_retries(self) -> None:
        directive = self.supervisor.review(
            {
                "unique_actual_shot_count": 8,
                "intended_target_potted_results": [True] * 7 + [False],
                "initial_object_ball_count": 8,
                "final_object_ball_count": 1,
            }
        )

        self.assertEqual(TrainingArenaOutcome.FAILED, directive.outcome)
        self.assertEqual(TrainingArenaDirectiveName.RETRY, directive.directive)

    def test_formal_retry_dialog_retries(self) -> None:
        directive = self.supervisor.review({"final_state": "MISS_RETRY"})

        self.assertEqual(TrainingArenaOutcome.FAILED, directive.outcome)
        self.assertEqual(TrainingArenaDirectiveName.RETRY, directive.directive)

    def test_perception_limit_is_interrupted_and_resets(self) -> None:
        directive = self.supervisor.review({"stopped_by": "training_perception_recovery_limit"})

        self.assertEqual(TrainingArenaOutcome.INTERRUPTED, directive.outcome)
        self.assertEqual(TrainingArenaDirectiveName.RESET, directive.directive)


class TrainingArenaExecutorAgentTest(unittest.TestCase):
    def test_reset_has_no_coordinate_fallback(self) -> None:
        supervisor = TrainingArenaSupervisorAgent()
        directive = supervisor.review({"stopped_by": "training_perception_recovery_limit"})
        executor = TrainingArenaExecutorAgent(lambda _: None)

        receipt = executor.execute(directive)

        self.assertFalse(receipt.ok)
        self.assertFalse(receipt.performed)
        self.assertEqual(TrainingArenaNextState.INITIAL_TABLE_UNVERIFIED, receipt.next_state)

    def test_visible_reset_text_enters_verification(self) -> None:
        supervisor = TrainingArenaSupervisorAgent()
        directive = supervisor.review({"stopped_by": "training_perception_recovery_limit"})
        requested_texts: list[tuple[str, ...]] = []

        def tap_visible_text(texts: tuple[str, ...]) -> str:
            requested_texts.append(tuple(texts))
            return "重置球位置"

        executor = TrainingArenaExecutorAgent(tap_visible_text)

        receipt = executor.execute(directive)

        self.assertTrue(receipt.ok)
        self.assertTrue(receipt.performed)
        self.assertEqual(TrainingArenaNextState.VERIFYING_INITIAL, receipt.next_state)
        self.assertEqual([TrainingArenaExecutorAgent.RESET_TEXTS], requested_texts)
        self.assertNotIn("重新闯关", requested_texts[0])

    def test_formal_failure_requests_retry_not_reset(self) -> None:
        supervisor = TrainingArenaSupervisorAgent()
        directive = supervisor.review({"final_state": "MISS_RETRY"})
        requested_texts: list[tuple[str, ...]] = []

        def tap_visible_text(texts: tuple[str, ...]) -> str:
            requested_texts.append(tuple(texts))
            return "重新闯关"

        receipt = TrainingArenaExecutorAgent(tap_visible_text).execute(directive)

        self.assertTrue(receipt.ok)
        self.assertTrue(receipt.performed)
        self.assertEqual(TrainingArenaNextState.VERIFYING_INITIAL, receipt.next_state)
        self.assertEqual([TrainingArenaExecutorAgent.RETRY_TEXTS], requested_texts)
        self.assertNotIn("重置球位置", requested_texts[0])

    def test_success_never_requests_any_control_tap(self) -> None:
        supervisor = TrainingArenaSupervisorAgent()
        directive = supervisor.review(
            {
                "fill_game_info_detected": True,
                "unique_actual_shot_count": 8,
                "intended_target_potted_results": [True] * 8,
                "initial_object_ball_count": 8,
                "final_object_ball_count": 0,
            }
        )
        requested_texts: list[tuple[str, ...]] = []

        receipt = TrainingArenaExecutorAgent(
            lambda texts: requested_texts.append(tuple(texts)) or None
        ).execute(directive)

        self.assertTrue(receipt.ok)
        self.assertFalse(receipt.performed)
        self.assertEqual(TrainingArenaNextState.STOP_ON_CLEAR, receipt.next_state)
        self.assertEqual([], requested_texts)

    def test_two_stable_eight_plus_one_frames_unlock_play(self) -> None:
        rows = [
            {
                "step": 1,
                "screen_state": "TRAINING_ARENA_TARGET_LOCK_CONFIRMATION_WAIT",
                "action_name": "wait",
                "stable_cue_ball_visible": True,
                "cue_ball_visible": True,
                "table_object_ball_count": 8,
                "table_total_ball_count": 9,
                "layout_signature": "clean-layout",
            },
            {
                "step": 2,
                "screen_state": "LOCAL_GEOMETRY_CANDIDATE_SHOT",
                "action_name": "localAimScan",
                "stable_cue_ball_visible": True,
                "cue_ball_visible": True,
                "table_object_ball_count": 8,
                "table_total_ball_count": 9,
                "layout_signature": "clean-layout",
            },
        ]
        evidence = InitialTableEvidence.from_rows(rows)
        receipt = TrainingArenaExecutorAgent(lambda _: None).verify_initial_table(evidence)

        self.assertTrue(evidence.verified)
        self.assertEqual([], evidence.rejection_reasons())
        self.assertEqual(TrainingArenaNextState.READY_TO_PLAY, receipt.next_state)

    def test_partial_or_moving_table_never_unlocks_play(self) -> None:
        rows = [
            {
                "step": 1,
                "screen_state": "BALLS_MOVING",
                "action_name": "wait",
                "stable_cue_ball_visible": False,
                "cue_ball_visible": True,
                "table_object_ball_count": 8,
                "table_total_ball_count": 9,
                "layout_signature": "partial-layout",
            },
            {
                "step": 2,
                "screen_state": "LOCAL_GEOMETRY_CANDIDATE_SHOT",
                "action_name": "localAimScan",
                "stable_cue_ball_visible": True,
                "cue_ball_visible": True,
                "table_object_ball_count": 7,
                "table_total_ball_count": 8,
                "layout_signature": "partial-layout",
            },
        ]
        evidence = InitialTableEvidence.from_rows(rows)
        receipt = TrainingArenaExecutorAgent(lambda _: None).verify_initial_table(evidence)

        self.assertFalse(evidence.verified)
        self.assertEqual(TrainingArenaNextState.INITIAL_TABLE_UNVERIFIED, receipt.next_state)


class RankedCompatibilityTest(unittest.TestCase):
    def test_ranked_classification_keeps_existing_behavior(self) -> None:
        args = SimpleNamespace(
            challenge_mode=False,
            mode="ranked",
            wait_timeout=30,
            max_review_items=0,
            device_wait_seconds=1,
            review_timeout=30,
            apply_timeout=30,
            dataset_timeout=30,
            train_timeout=30,
            compile_timeout=30,
            install_timeout=30,
            douyin_package="com.ss.android.ugc.aweme",
            dry_run=True,
            no_install=True,
            min_improvement=0.002,
            loop_sleep=0,
            max_cycles=1,
        )
        loop = SelfEvolutionLoop(args)

        self.assertEqual("cleared", loop.classify_session_outcome({"final_state": "CHALLENGE_SUCCESS"}))
        self.assertEqual("failed", loop.classify_session_outcome({"final_state": "MISS_RETRY"}))


class TrainingInitialRecoveryDirectiveTest(unittest.TestCase):
    def make_loop(self) -> SelfEvolutionLoop:
        args = SimpleNamespace(
            challenge_mode=True,
            mode="training_arena",
            wait_timeout=30,
            max_review_items=0,
            device_wait_seconds=1,
            review_timeout=30,
            apply_timeout=30,
            dataset_timeout=30,
            train_timeout=30,
            compile_timeout=30,
            install_timeout=30,
            douyin_package="com.ss.android.ugc.aweme",
            dry_run=True,
            no_install=True,
            min_improvement=0.002,
            loop_sleep=0,
            max_cycles=1,
        )
        loop = SelfEvolutionLoop(args)
        loop.event = lambda *args, **kwargs: None
        return loop

    @patch("run_super_billiards_self_evolution_loop.summarize_session")
    @patch("run_super_billiards_self_evolution_loop.pull_session")
    @patch("run_super_billiards_self_evolution_loop.latest_remote_session")
    def test_preflight_failure_uses_latest_formal_failure_session(
        self,
        latest_remote_session_mock,
        pull_session_mock,
        summarize_session_mock,
    ) -> None:
        latest_remote_session_mock.return_value = "latest-session"
        pull_session_mock.return_value = Path("latest-session-dir")
        summarize_session_mock.return_value = {"final_state": "MISS_RETRY"}
        loop = self.make_loop()

        directive = loop.training_initial_recovery_directive(
            "cycle",
            {},
            None,
            InitialTableEvidence(collection_error="preflight failed"),
        )

        self.assertEqual(TrainingArenaDirectiveName.RETRY, directive.directive)

    @patch("run_super_billiards_self_evolution_loop.summarize_session")
    @patch("run_super_billiards_self_evolution_loop.pull_session")
    @patch("run_super_billiards_self_evolution_loop.latest_remote_session")
    def test_preflight_failure_keeps_reset_for_interrupted_latest_session(
        self,
        latest_remote_session_mock,
        pull_session_mock,
        summarize_session_mock,
    ) -> None:
        latest_remote_session_mock.return_value = "latest-session"
        pull_session_mock.return_value = Path("latest-session-dir")
        summarize_session_mock.return_value = {"stopped_by": "training_perception_recovery_limit"}
        loop = self.make_loop()

        directive = loop.training_initial_recovery_directive(
            "cycle",
            {},
            None,
            InitialTableEvidence(collection_error="preflight failed"),
        )

        self.assertEqual(TrainingArenaDirectiveName.RESET, directive.directive)


class TrainingLoopRecoveryContinuationTest(unittest.TestCase):
    def make_loop(self) -> SelfEvolutionLoop:
        args = SimpleNamespace(
            challenge_mode=True,
            mode="training_arena",
            wait_timeout=30,
            max_review_items=0,
            device_wait_seconds=1,
            review_timeout=30,
            apply_timeout=30,
            dataset_timeout=30,
            train_timeout=30,
            compile_timeout=30,
            install_timeout=30,
            douyin_package="com.ss.android.ugc.aweme",
            dry_run=False,
            no_install=True,
            min_improvement=0.002,
            loop_sleep=0,
            max_cycles=0,
        )
        loop = SelfEvolutionLoop(args)
        loop.lock.acquire = lambda: None
        loop.lock.release = lambda: None
        loop.init_champion = lambda: {"status": "test"}
        loop.event = lambda *args, **kwargs: None
        return loop

    @patch("run_super_billiards_self_evolution_loop.time.sleep")
    def test_initial_table_unverified_retries_next_cycle(self, sleep_mock) -> None:
        loop = self.make_loop()
        records = iter(
            [
                {"next_state": "initial_table_unverified"},
                {"next_state": "stop_on_clear"},
            ]
        )
        cycle_numbers: list[int] = []

        def run_cycle(cycle_number: int) -> dict[str, str]:
            cycle_numbers.append(cycle_number)
            return next(records)

        loop.run_cycle = run_cycle

        loop.run()

        self.assertEqual([1, 2], cycle_numbers)
        sleep_mock.assert_called_once_with(3.0)

    @patch("run_super_billiards_self_evolution_loop.time.sleep")
    def test_review_deferred_retries_pending_review_next_cycle(self, sleep_mock) -> None:
        loop = self.make_loop()
        records = iter(
            [
                {"next_state": "await_review_before_reset"},
                {"next_state": "stop_on_clear"},
            ]
        )
        cycle_numbers: list[int] = []

        def run_cycle(cycle_number: int) -> dict[str, str]:
            cycle_numbers.append(cycle_number)
            return next(records)

        loop.run_cycle = run_cycle

        loop.run()

        self.assertEqual([1, 2], cycle_numbers)
        sleep_mock.assert_called_once_with(3.0)


class AimOnlyChallengerPromotionTest(unittest.TestCase):
    def make_loop(self) -> SelfEvolutionLoop:
        args = SimpleNamespace(
            challenge_mode=True,
            mode="training_arena",
            wait_timeout=30,
            max_review_items=0,
            device_wait_seconds=1,
            review_timeout=30,
            apply_timeout=30,
            dataset_timeout=30,
            train_timeout=30,
            compile_timeout=30,
            install_timeout=30,
            douyin_package="com.ss.android.ugc.aweme",
            dry_run=False,
            no_install=False,
            min_improvement=0.002,
            loop_sleep=0,
            max_cycles=1,
        )
        loop = SelfEvolutionLoop(args)
        loop.event = lambda *args, **kwargs: None
        loop.save_queue = lambda *args, **kwargs: None
        return loop

    @staticmethod
    def model(
        *,
        rows: int,
        accuracy: float,
        precision: float,
        aim_rows: int,
        nonzero: int,
        ranker: str,
        power_rows: int = 0,
        power_corrections: int = 0,
    ) -> dict:
        model = {
            "rows": rows,
            "leave_one_out": {"accuracy": accuracy},
            "runtime_geometry_gate": {
                "enabled": True,
                "selected_threshold": {"precision": precision, "selected": 80},
            },
            "shot_ranker": {"id": ranker},
            "direction_gate": {"id": f"direction-{ranker}"},
            "recommended_power": {"targeted_shot": {"median_power": 0.74}},
            "aim_control_knn": {
                "status": "ready",
                "rows": aim_rows,
                "nonzero_delta_angle_records": nonzero,
                "records": [{"delta_angle_deg": 1.0}] * aim_rows,
            },
        }
        if power_rows > 0:
            model["training_targeted_power_knn"] = {
                "status": "ready",
                "rows": power_rows,
                "correction_records": power_corrections,
                "foul_risk_records": 1,
                "records": [{"correct_power": 0.55}] * power_rows,
            }
        return model

    def test_aim_only_challenger_preserves_candidate_policy(self) -> None:
        champion = self.model(rows=100, accuracy=0.80, precision=0.92, aim_rows=5, nonzero=2, ranker="champion")
        challenger = self.model(rows=120, accuracy=0.83, precision=0.88, aim_rows=15, nonzero=10, ranker="challenger")
        loop = self.make_loop()

        with tempfile.TemporaryDirectory() as temporary_directory:
            root = Path(temporary_directory)
            champion_path = root / "champion.json"
            challenger_path = root / "fast_policy.json"
            champion_path.write_text(json.dumps(champion), encoding="utf-8")
            challenger_path.write_text(json.dumps(challenger), encoding="utf-8")

            with patch("run_super_billiards_self_evolution_loop.ASSET_POLICY", champion_path):
                composite_path, composite = loop.build_aim_only_challenger(
                    "cycle",
                    challenger_path,
                    challenger,
                )
                self.assertIsNotNone(composite_path)
                self.assertIsNotNone(composite)
                assert composite_path is not None and composite is not None
                evaluation = loop.evaluate_challenger(composite_path, composite, {}, None)

        self.assertEqual(champion["shot_ranker"], composite["shot_ranker"])
        self.assertEqual(champion["runtime_geometry_gate"], composite["runtime_geometry_gate"])
        self.assertEqual(challenger["aim_control_knn"], composite["aim_control_knn"])
        self.assertEqual("aim_control_knn", composite["component_promotion"]["component"])
        self.assertTrue(evaluation["passed"])
        self.assertEqual([], evaluation["errors"])
        self.assertTrue(evaluation["better_reasons"]["nonzero_delta_angle_records"])

    def test_training_power_component_promotes_without_replacing_candidate_policy(self) -> None:
        champion = self.model(
            rows=100,
            accuracy=0.80,
            precision=0.92,
            aim_rows=15,
            nonzero=10,
            ranker="champion",
        )
        challenger = self.model(
            rows=120,
            accuracy=0.83,
            precision=0.88,
            aim_rows=15,
            nonzero=10,
            ranker="challenger",
            power_rows=12,
            power_corrections=4,
        )
        loop = self.make_loop()

        with tempfile.TemporaryDirectory() as temporary_directory:
            root = Path(temporary_directory)
            champion_path = root / "champion.json"
            challenger_path = root / "fast_policy.json"
            champion_path.write_text(json.dumps(champion), encoding="utf-8")
            challenger_path.write_text(json.dumps(challenger), encoding="utf-8")

            with patch("run_super_billiards_self_evolution_loop.ASSET_POLICY", champion_path):
                composite_path, composite = loop.build_training_control_challenger(
                    "cycle",
                    challenger_path,
                    challenger,
                )
                self.assertIsNotNone(composite_path)
                self.assertIsNotNone(composite)
                assert composite_path is not None and composite is not None
                evaluation = loop.evaluate_challenger(composite_path, composite, {}, None)

        self.assertEqual(champion["shot_ranker"], composite["shot_ranker"])
        self.assertEqual(champion["runtime_geometry_gate"], composite["runtime_geometry_gate"])
        self.assertEqual(challenger["training_targeted_power_knn"], composite["training_targeted_power_knn"])
        self.assertEqual("training_targeted_power_knn", composite["component_promotion"]["component"])
        self.assertTrue(evaluation["passed"])
        self.assertTrue(evaluation["better_reasons"]["training_targeted_power_knn"])

    def test_training_pipeline_prefers_power_component_when_full_aim_regresses(self) -> None:
        champion = self.model(
            rows=100,
            accuracy=0.80,
            precision=0.92,
            aim_rows=15,
            nonzero=10,
            ranker="champion",
        )
        challenger = self.model(
            rows=120,
            accuracy=0.83,
            precision=0.94,
            aim_rows=14,
            nonzero=7,
            ranker="challenger",
            power_rows=12,
            power_corrections=4,
        )
        loop = self.make_loop()

        with tempfile.TemporaryDirectory() as temporary_directory:
            root = Path(temporary_directory)
            champion_path = root / "champion.json"
            challenger_path = root / "fast_policy.json"
            champion_path.write_text(json.dumps(champion), encoding="utf-8")
            challenger_path.write_text(json.dumps(challenger), encoding="utf-8")
            promoted_paths: list[Path] = []

            loop.build_dataset_and_train_challenger = lambda _: (challenger_path, challenger, {})
            loop.promote_challenger = lambda _, path, __: promoted_paths.append(path) or True

            with patch("run_super_billiards_self_evolution_loop.ASSET_POLICY", champion_path):
                evaluation, promoted = loop.train_evaluate_maybe_promote("cycle", None)

        self.assertTrue(promoted)
        self.assertIsNotNone(evaluation)
        assert evaluation is not None
        self.assertEqual([challenger_path.parent / "fast_policy_training_control.json"], promoted_paths)
        self.assertEqual("training_targeted_power_knn", evaluation["promotion_scope"])
        self.assertIn("aim_control_knn_rows_regressed", evaluation["full_model_evaluation"]["errors"])
        self.assertIn("aim_control_nonzero_records_regressed", evaluation["full_model_evaluation"]["errors"])

if __name__ == "__main__":
    unittest.main()
