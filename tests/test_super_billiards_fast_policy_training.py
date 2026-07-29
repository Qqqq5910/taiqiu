import unittest

from scripts.train_super_billiards_fast_policy import (
    build_training_targeted_power_knn,
    candidate_training_rows,
)


def candidate_sample(*, candidate_selection_trainable: bool | None) -> dict:
    labels = {
        "outcome": "success",
        "best_candidate_id": "candidate_1",
        "candidate_rankings": [
            {
                "candidate_id": "candidate_1",
                "rank": 1,
                "score": 0.9,
            }
        ],
    }
    if candidate_selection_trainable is not None:
        labels["candidate_selection_trainable"] = candidate_selection_trainable
    return {
        "session_id": "test-session",
        "step": 1,
        "labels": labels,
        "features": {
            "selected_shot_candidate_id": "candidate_1",
            "shot_candidates": [
                {
                    "id": "candidate_1",
                    "localScore": 0.8,
                    "cutAngleDeg": 20.0,
                    "pathBlocked": False,
                }
            ],
        },
    }


class CandidateSelectionTrainingGateTest(unittest.TestCase):
    def test_fallback_candidate_selection_is_not_trainable(self) -> None:
        sample = candidate_sample(candidate_selection_trainable=False)

        self.assertEqual([], candidate_training_rows([sample]))

    def test_explicitly_trainable_candidate_selection_is_kept(self) -> None:
        sample = candidate_sample(candidate_selection_trainable=True)

        rows = candidate_training_rows([sample])

        self.assertEqual(1, len(rows))
        self.assertEqual("candidate_1", rows[0]["candidate_id"])

    def test_legacy_sample_without_gate_remains_compatible(self) -> None:
        sample = candidate_sample(candidate_selection_trainable=None)

        self.assertEqual(1, len(candidate_training_rows([sample])))


def training_power_sample(
    *,
    session_id: str,
    correct_power: float,
    executed_power: float,
    outcome: str,
    failure_reason: str,
    source: str = "local_geometry_candidate",
) -> dict:
    return {
        "session_id": session_id,
        "step": 1,
        "game_mode": "8_ball_training_arena",
        "labels": {
            "outcome": outcome,
            "failure_reason": failure_reason,
            "power_label": "too_heavy" if correct_power < executed_power else "good",
            "correct_power": correct_power,
            "teacher_confidence": 0.86,
        },
        "features": {
            "shot_category": "targeted_shot",
            "aim_control_data_chain": {
                "angles_deg": {"cut_angle": 5.4},
                "distances_norm": {
                    "cue_ghost_distance": 0.328,
                    "target_pocket_distance": 0.184,
                },
                "distance_ratios": {
                    "cue_ghost_to_target_pocket": 1.782,
                },
            },
        },
        "vlm_decision": {"fastDecisionSource": source},
        "execution": {"coordinates": {"power": executed_power}},
    }


class TrainingTargetedPowerKnnTest(unittest.TestCase):
    def test_teacher_corrected_training_power_is_exported(self) -> None:
        model = build_training_targeted_power_knn(
            [
                training_power_sample(
                    session_id="scratch",
                    correct_power=0.45,
                    executed_power=0.74,
                    outcome="foul",
                    failure_reason="foul_risk",
                ),
                training_power_sample(
                    session_id="success-1",
                    correct_power=0.7,
                    executed_power=0.7,
                    outcome="success",
                    failure_reason="unknown",
                ),
                training_power_sample(
                    session_id="success-2",
                    correct_power=0.78,
                    executed_power=0.78,
                    outcome="success",
                    failure_reason="unknown",
                ),
            ]
        )

        self.assertEqual("ready", model["status"])
        self.assertEqual(3, model["rows"])
        self.assertEqual(1, model["correction_records"])
        self.assertEqual(1, model["foul_risk_records"])
        self.assertEqual(0.45, model["records"][0]["correct_power"])

    def test_full_power_fallback_is_excluded(self) -> None:
        model = build_training_targeted_power_knn(
            [
                training_power_sample(
                    session_id="fallback",
                    correct_power=0.45,
                    executed_power=1.0,
                    outcome="foul",
                    failure_reason="foul_risk",
                    source="training_current_target_full_power_fallback",
                )
            ]
        )

        self.assertEqual(0, model["rows"])
        self.assertEqual("insufficient_teacher_power_samples", model["status"])


if __name__ == "__main__":
    unittest.main()
