import unittest

from scripts.apply_super_billiards_reviews import reconcile_previous_shot_review


class PreviousShotReviewReconciliationTest(unittest.TestCase):
    def test_foul_keeps_authoritative_result_and_safer_direct_power(self) -> None:
        reconciled, changed = reconcile_previous_shot_review(
            {
                "outcome": "foul",
                "failure_reason": "foul_risk",
                "correct_power": 0.74,
                "correct_action": "localAimScan",
                "detected_issues": ["turn_failed_no_pot"],
                "trainable": True,
                "trainable_role": "negative",
                "teacher_confidence": 0.86,
            },
            {
                "outcome": "foul",
                "failure_reason": "foul_risk",
                "correct_power": 0.45,
                "correct_action": "localAimScan",
                "correct_delta_angle_deg": 0.17,
                "best_candidate_id": "candidate_4",
                "detected_issues": ["cue_control_failed"],
                "teacher_confidence": 0.82,
            },
        )

        self.assertTrue(changed)
        self.assertEqual("foul", reconciled["outcome"])
        self.assertEqual("foul_risk", reconciled["failure_reason"])
        self.assertEqual(0.45, reconciled["correct_power"])
        self.assertEqual(0.17, reconciled["correct_delta_angle_deg"])
        self.assertEqual("candidate_4", reconciled["best_candidate_id"])
        self.assertEqual({"turn_failed_no_pot", "cue_control_failed"}, set(reconciled["detected_issues"]))

    def test_result_outcome_wins_while_direct_prescription_is_retained(self) -> None:
        reconciled, _ = reconcile_previous_shot_review(
            {
                "outcome": "miss",
                "failure_reason": "unknown",
                "correct_power": 0.78,
                "trainable": True,
                "trainable_role": "correction",
                "teacher_confidence": 0.78,
            },
            {
                "outcome": "success",
                "failure_reason": "unknown",
                "correct_power": 0.7,
                "best_candidate_id": "candidate_2",
                "teacher_confidence": 0.9,
            },
        )

        self.assertEqual("miss", reconciled["outcome"])
        self.assertEqual(0.7, reconciled["correct_power"])
        self.assertEqual("candidate_2", reconciled["best_candidate_id"])
        self.assertEqual(0.9, reconciled["teacher_confidence"])

    def test_missing_direct_review_leaves_authoritative_review_unchanged(self) -> None:
        authoritative = {
            "outcome": "success",
            "failure_reason": "unknown",
            "correct_power": 0.7,
        }

        reconciled, changed = reconcile_previous_shot_review(authoritative, None)

        self.assertFalse(changed)
        self.assertIs(authoritative, reconciled)


if __name__ == "__main__":
    unittest.main()
