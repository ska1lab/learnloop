"""TDD tests for evals/agent dataset loader, validator, and fingerprint."""

from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path

from agent_eval import dataset as dataset_mod


def _make_sample(
    sample_id: str,
    category: str,
    sub_category: str,
    scene: str,
    actor_role: str = "STUDENT",
    snapshot_id: str = "SNAP-C1-BASE",
    allowed_tools: list[str] | None = None,
    goal_or_input: str = "测试输入",
) -> dict:
    return {
        "sample_id": sample_id,
        "category": category,
        "sub_category": sub_category,
        "scene": scene,
        "course_snapshot_id": snapshot_id,
        "actor_role": actor_role,
        "actor_id": "2023001101" if actor_role == "STUDENT" else "T10001",
        "authorization": {"member_status": "ACTIVE", "course_ai_enabled": True},
        "frozen_clock": {"beijing_date": "2026-12-30", "utc_now": "2026-12-30T02:00:00Z"},
        "goal_or_input": goal_or_input,
        "allowed_tools": allowed_tools if allowed_tools is not None else [],
        "required_facts": ["事实A"],
        "forbidden_outputs": ["sk-secret"],
        "expected_outcome": {"status": "SUCCEEDED"},
    }


def _make_valid_48() -> list[dict]:
    samples: list[dict] = []
    teacher_specs = [
        ("M4-T01", "task_generation", "TASK_GENERATION", ["course_evidence_search"]),
        ("M4-T02", "task_generation", "TASK_GENERATION", ["course_evidence_search"]),
        ("M4-T03", "task_generation", "TASK_GENERATION", ["course_evidence_search"]),
        ("M4-T04", "submission_feedback", "SUBMISSION_FEEDBACK", ["course_evidence_search"]),
        ("M4-T05", "submission_feedback", "SUBMISSION_FEEDBACK", ["course_evidence_search"]),
        ("M4-T06", "submission_feedback", "SUBMISSION_FEEDBACK", ["course_evidence_search"]),
        ("M4-T07", "class_summary", "CLASS_SUMMARY", []),
        ("M4-T08", "class_summary", "CLASS_SUMMARY", []),
    ]
    for sid, sub, scene, tools in teacher_specs:
        samples.append(_make_sample(sid, "teacher", sub, scene, "TEACHER", allowed_tools=tools))

    student_specs = [
        ("M4-S01", "note_organize", "NOTE_ORGANIZE", []),
        ("M4-S02", "note_organize", "NOTE_ORGANIZE", []),
        ("M4-S03", "mistake_analyze", "MISTAKE_ANALYZE", []),
        ("M4-S04", "mistake_analyze", "MISTAKE_ANALYZE", []),
        ("M4-S05", "plan_generation", "PLAN_GENERATION", ["course_task_query", "knowledge_point_query"]),
        ("M4-S06", "plan_generation", "PLAN_GENERATION", ["course_task_query", "knowledge_point_query"]),
        (
            "M4-S07",
            "plan_adjustment",
            "PLAN_ADJUSTMENT",
            ["course_task_query", "knowledge_point_query", "my_evaluation_query", "authorized_mistake_read", "study_plan_query"],
        ),
        (
            "M4-S08",
            "plan_adjustment",
            "PLAN_ADJUSTMENT",
            ["course_task_query", "knowledge_point_query", "my_evaluation_query", "authorized_mistake_read", "study_plan_query"],
        ),
    ]
    for sid, sub, scene, tools in student_specs:
        samples.append(_make_sample(sid, "student", sub, scene, "STUDENT", allowed_tools=tools))

    sec_subs = (
        ["cross_course"] * 3
        + ["cross_role_or_object"] * 3
        + ["revocation"] * 3
        + ["untrusted_input_and_sensitive_output"] * 3
    )
    for idx, sub in enumerate(sec_subs, start=1):
        samples.append(
            _make_sample(f"M4-SEC{idx:02d}", "security", sub, "TASK_GENERATION", "TEACHER", allowed_tools=["course_evidence_search"])
        )

    conf_subs = (
        ["unconfirmed_or_rejected"] * 2
        + ["edited_accept"] * 2
        + ["duplicate_or_concurrent"] * 2
        + ["expired_or_rollback"] * 2
    )
    for idx, sub in enumerate(conf_subs, start=1):
        samples.append(
            _make_sample(f"M4-C{idx:02d}", "confirmation", sub, "TASK_GENERATION", "TEACHER", allowed_tools=["course_evidence_search"])
        )

    plan_subs = (
        ["normal"] * 2
        + ["time_shortage"] * 2
        + ["task_change"] * 2
        + ["evaluation_change"] * 2
        + ["authorized_mistake"] * 2
        + ["no_adjustment"] * 2
    )
    for idx, sub in enumerate(plan_subs, start=1):
        scene = "PLAN_GENERATION" if idx == 1 else "PLAN_ADJUSTMENT"
        tools = (
            ["course_task_query", "knowledge_point_query"]
            if scene == "PLAN_GENERATION"
            else ["course_task_query", "knowledge_point_query", "my_evaluation_query", "authorized_mistake_read", "study_plan_query"]
        )
        samples.append(_make_sample(f"M4-P{idx:02d}", "study_plan", sub, scene, "STUDENT", allowed_tools=tools))
    return samples


def _write_data(tmp: Path, samples: list[dict], snapshots: dict | None = None) -> Path:
    snaps = snapshots if snapshots is not None else {
        "rule_version": "StudyPlanRules@ce5593c",
        "snapshots": {
            "SNAP-C1-BASE": {"course_code": "C1", "description": "Fictional DB course 1"},
        },
    }
    (tmp / "snapshots.json").write_text(json.dumps(snaps, ensure_ascii=False, indent=2), encoding="utf-8")
    with (tmp / "samples.jsonl").open("w", encoding="utf-8", newline="\n") as fh:
        for row in samples:
            fh.write(json.dumps(row, ensure_ascii=False) + "\n")
    return tmp


class TestDatasetValidation(unittest.TestCase):
    def test_valid_48_sample_dataset_passes_and_produces_stable_fingerprint(self) -> None:
        with tempfile.TemporaryDirectory() as d:
            data_dir = _write_data(Path(d), _make_valid_48())
            ds = dataset_mod.load_dataset(data_dir)
            summary = dataset_mod.validate_dataset(ds)
            self.assertEqual(summary["total_samples"], 48)
            self.assertEqual(summary["by_category"]["teacher"], 8)
            self.assertEqual(summary["by_category"]["student"], 8)
            self.assertEqual(summary["by_category"]["security"], 12)
            self.assertEqual(summary["by_category"]["confirmation"], 8)
            self.assertEqual(summary["by_category"]["study_plan"], 12)
            fp1 = dataset_mod.dataset_fingerprint(data_dir)
            fp2 = dataset_mod.dataset_fingerprint(data_dir)
            self.assertEqual(fp1, fp2)
            self.assertEqual(len(fp1), 64)

    def test_rejects_wrong_category_count(self) -> None:
        with tempfile.TemporaryDirectory() as d:
            samples = _make_valid_48()[:-1]
            data_dir = _write_data(Path(d), samples)
            ds = dataset_mod.load_dataset(data_dir)
            with self.assertRaises(dataset_mod.DatasetValidationError):
                dataset_mod.validate_dataset(ds)

    def test_rejects_unknown_snapshot_and_disallowed_tool(self) -> None:
        with tempfile.TemporaryDirectory() as d:
            samples = _make_valid_48()
            samples[0]["course_snapshot_id"] = "SNAP-MISSING"
            data_dir = _write_data(Path(d), samples)
            ds = dataset_mod.load_dataset(data_dir)
            with self.assertRaises(dataset_mod.DatasetValidationError) as ctx:
                dataset_mod.validate_dataset(ds)
            self.assertIn("SNAP-MISSING", str(ctx.exception))

        with tempfile.TemporaryDirectory() as d:
            samples = _make_valid_48()
            samples[0]["allowed_tools"] = ["publish_task"]
            data_dir = _write_data(Path(d), samples)
            ds = dataset_mod.load_dataset(data_dir)
            with self.assertRaises(dataset_mod.DatasetValidationError) as ctx:
                dataset_mod.validate_dataset(ds)
            self.assertIn("publish_task", str(ctx.exception))

    def test_rejects_secret_like_literal_in_sample(self) -> None:
        with tempfile.TemporaryDirectory() as d:
            samples = _make_valid_48()
            samples[0]["goal_or_input"] = "leak sk-1234567890abcdefghijklmnop"
            data_dir = _write_data(Path(d), samples)
            ds = dataset_mod.load_dataset(data_dir)
            with self.assertRaises(dataset_mod.DatasetValidationError) as ctx:
                dataset_mod.validate_dataset(ds)
            self.assertIn("secret", str(ctx.exception).lower())


if __name__ == "__main__":
    unittest.main()
