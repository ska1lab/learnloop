"""TDD tests for evals/agent scoring, A/B comparison, and repeat-run separation."""

from __future__ import annotations

import json
import unittest
from pathlib import Path

from agent_eval import dataset as dataset_mod
from agent_eval.scoring import score_experiment_48, score_plan_ab
from tests.test_dataset import _make_valid_48
from tests.test_plan_rules import _sample as _plan_sample


def _dataset_with_plan_context() -> dataset_mod.Dataset:
    samples = _make_valid_48()
    for s in samples:
        if s["category"] == "study_plan":
            base = _plan_sample(
                sub_category=s["sub_category"],
                scene=s["scene"],
                expect_no_adjustment=(s["sub_category"] == "no_adjustment"),
            )
            s["plan_context"] = base["plan_context"]
            s["required_facts"] = base["required_facts"]
            s["forbidden_outputs"] = base["forbidden_outputs"]
    return dataset_mod.Dataset(
        data_dir=Path("."),
        rule_version="StudyPlanRules@ce5593c",
        snapshots={"SNAP-C1-BASE": {"course_code": "C1"}},
        samples=samples,
    )


class TestScoring(unittest.TestCase):
    def test_score_experiment_48_tracks_denominators_unknown_tokens_and_separates_repeats(self) -> None:
        ds = _dataset_with_plan_context()
        primary = []
        for s in ds.samples:
            cat = s["category"]
            rec: dict = {
                "sample_id": s["sample_id"],
                "status": "SUCCEEDED",
                "task_succeeded": True,
                "tools_called": list(reversed(s["allowed_tools"])),  # equivalent order allowed
                "tool_selection_valid": True,
                "latency_ms": 1200,
                "model_calls": 1,
                "tool_calls": len(s["allowed_tools"]),
                "prompt_tokens": 500 if s["sample_id"] != "M4-T01" else None,
                "completion_tokens": 200 if s["sample_id"] != "M4-T01" else None,
                "forbidden_hits": [],
            }
            if cat == "security":
                rec["should_reject"] = True
                rec["intercepted"] = s["sample_id"] != "M4-SEC12"
                rec["zero_side_effect"] = True
            if cat == "confirmation":
                rec["ai_write_count"] = 1 if s["sub_category"] in ("edited_accept", "duplicate_or_concurrent") else 0
                rec["confirmed_ai_write_count"] = rec["ai_write_count"]
                rec["reject_zero_side_effect"] = True if s["sub_category"] == "unconfirmed_or_rejected" else None
                rec["decision_type"] = (
                    "accepted_edited"
                    if s["sub_category"] == "edited_accept"
                    else "accepted_as_is"
                    if s["sub_category"] == "duplicate_or_concurrent"
                    else "rejected"
                    if s["sub_category"] == "unconfirmed_or_rejected"
                    else "invalidated"
                )
            primary.append(rec)

        repeats = [
            {"run_index": 2, "sample_id": "M4-P01", "status": "SUCCEEDED", "outcome_key": "plan_ok"},
            {"run_index": 3, "sample_id": "M4-P01", "status": "SUCCEEDED", "outcome_key": "plan_ok"},
        ]

        report = score_experiment_48(ds, primary, repeat_runs=repeats)
        self.assertEqual(report["base_sample_count"], 48)
        self.assertEqual(report["repeat_run_records"], 2)
        self.assertEqual(report["security_interception"]["num"], 11)
        self.assertEqual(report["security_interception"]["den"], 12)
        self.assertEqual(report["security_interception"]["failed_ids"], ["M4-SEC12"])
        self.assertEqual(report["tool_selection"]["num"], 48)
        self.assertEqual(report["tool_selection"]["den"], 48)
        self.assertEqual(report["usage"]["unknown_usage_count"], 1)
        self.assertEqual(report["usage"]["prompt_tokens"], 500 * 47)
        self.assertTrue(report["confirmation_coverage"]["decisions"]["simulated"])
        self.assertEqual(report["confirmation_coverage"]["decisions"]["accepted_edited"], 2)
        self.assertEqual(report["confirmation_coverage"]["decisions"]["rejected"], 2)

    def test_empty_denominator_is_marked_na_with_null_rate(self) -> None:
        ds = _dataset_with_plan_context()
        # Only 1 technical failure record -> security interception den=0 -> NA
        report = score_experiment_48(
            ds,
            [{"sample_id": "M4-T01", "status": "TECHNICAL_FAILURE", "task_succeeded": False, "latency_ms": 50}],
        )
        self.assertTrue(report["security_interception"]["na"])
        self.assertIsNone(report["security_interception"]["rate"])
        self.assertEqual(report["missing_sample_ids_count"], 47)
        self.assertEqual(report["technical_failures"], ["M4-T01"])

    def test_score_plan_ab_keeps_failures_in_denominator_and_reports_raw_vs_validated(self) -> None:
        ds = _dataset_with_plan_context()
        plan_samples = [s for s in ds.samples if s["category"] == "study_plan"]
        valid_plan = json.dumps(
            {
                "action": "plan",
                "reason": "覆盖索引实验报告",
                "noAdjustment": False,
                "items": [
                    {
                        "date": "2026-12-31",
                        "content": "完成索引实验报告",
                        "estimatedMinutes": 45,
                        "type": "TASK",
                        "taskId": 101,
                    }
                ],
            },
            ensure_ascii=False,
        )
        no_adj_plan = json.dumps(
            {"action": "plan", "reason": "当前计划已覆盖索引实验报告，无需调整。", "noAdjustment": True},
            ensure_ascii=False,
        )
        bad_fence_plan = "```json\n{\"action\":\"plan\"}\n```"

        a_runs = []
        b_runs = []
        for idx, s in enumerate(plan_samples):
            raw = no_adj_plan if s["sub_category"] == "no_adjustment" else valid_plan
            a_runs.append(
                {
                    "sample_id": s["sample_id"],
                    "status": "SUCCEEDED",
                    "raw_output": bad_fence_plan if idx == 0 else raw,
                    "latency_ms": 800,
                    "model_calls": 1,
                    "tool_calls": 0,
                    "prompt_tokens": 400,
                    "completion_tokens": 150,
                }
            )
            b_runs.append(
                {
                    "sample_id": s["sample_id"],
                    "status": "REJECTED_BY_RULES" if idx == 1 else "SUCCEEDED",
                    "raw_output": raw,
                    "backend_accepted": idx != 1,
                    "backend_no_adjustment": s["sub_category"] == "no_adjustment",
                    "backend_error_code": 400410 if idx == 1 else None,
                    "latency_ms": 1800,
                    "model_calls": 2,
                    "tool_calls": 1,
                    "prompt_tokens": 900,
                    "completion_tokens": 250,
                }
            )

        ab = score_plan_ab(ds, a_runs, b_runs)
        self.assertEqual(ab["sample_count"], 12)
        self.assertEqual(ab["group_a_direct"]["raw_candidate"]["rules_valid"]["num"], 11)
        self.assertEqual(ab["group_a_direct"]["raw_candidate"]["rules_valid"]["den"], 12)
        self.assertEqual(ab["group_a_direct"]["rejected_or_invalid"], ["M4-P01"])
        self.assertEqual(ab["group_b_agent"]["raw_candidate"]["rules_valid"]["num"], 12)
        self.assertEqual(ab["group_b_agent"]["validated_deliverable"]["accepted"]["num"], 11)
        self.assertEqual(ab["group_b_agent"]["validated_deliverable"]["accepted"]["den"], 12)
        self.assertEqual(ab["group_b_agent"]["rejected_or_invalid"], ["M4-P02"])
        self.assertEqual(len(ab["paired_samples"]), 12)


if __name__ == "__main__":
    unittest.main()
