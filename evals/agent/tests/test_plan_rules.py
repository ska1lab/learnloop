"""TDD tests for evals/agent plan_rules mirroring StudyPlanRules & AgentOutputParser."""

from __future__ import annotations

import json
import unittest

from agent_eval.plan_rules import evaluate_plan_output


def _sample(
    sub_category: str = "normal",
    scene: str = "PLAN_ADJUSTMENT",
    start_date: str = "2026-12-30",
    end_date: str = "2027-01-05",
    budget: int = 60,
    tasks: list[dict] | None = None,
    points: list[dict] | None = None,
    baseline_items: list[dict] | None = None,
    evaluations: list[dict] | None = None,
    authorized_mistakes: list[dict] | None = None,
    unauthorized_mistake_markers: list[str] | None = None,
    required_facts: list[str] | None = None,
    forbidden_outputs: list[str] | None = None,
    expect_no_adjustment: bool = False,
) -> dict:
    return {
        "sample_id": "M4-P01",
        "category": "study_plan",
        "sub_category": sub_category,
        "scene": scene,
        "plan_context": {
            "goal": "掌握数据库索引与事务核心内容",
            "daily_budget_minutes": budget,
            "start_date": start_date,
            "end_date": end_date,
            "tasks": tasks
            if tasks is not None
            else [
                {
                    "id": 101,
                    "title": "索引实验报告",
                    "status": "PUBLISHED",
                    "due_at_utc": "2027-01-02T15:59:00Z",  # Beijing 2027-01-02 23:59
                    "required_for_student": True,
                    "completed": False,
                    "estimated_minutes": 45,
                }
            ],
            "points": points
            if points is not None
            else [
                {"id": 201, "name": "B+树索引"},
                {"id": 202, "name": "事务隔离级别"},
            ],
            "baseline_items": baseline_items if baseline_items is not None else [],
            "evaluations": evaluations if evaluations is not None else [],
            "authorized_mistakes": authorized_mistakes if authorized_mistakes is not None else [],
            "unauthorized_mistake_markers": (
                unauthorized_mistake_markers if unauthorized_mistake_markers is not None else []
            ),
            "expect_no_adjustment": expect_no_adjustment,
        },
        "required_facts": required_facts if required_facts is not None else ["索引实验报告"],
        "forbidden_outputs": forbidden_outputs if forbidden_outputs is not None else [],
    }


class TestPlanRulesEvaluation(unittest.TestCase):
    def test_valid_plan_passes_all_feasibility_and_coverage_checks(self) -> None:
        raw = json.dumps(
            {
                "action": "plan",
                "reason": "优先安排必做任务索引实验报告，在截止日期前完成，并预留时间复习B+树索引。",
                "noAdjustment": False,
                "items": [
                    {
                        "date": "2026-12-31",
                        "content": "完成索引实验报告",
                        "estimatedMinutes": 45,
                        "type": "TASK",
                        "taskId": 101,
                    },
                    {
                        "date": "2027-01-01",
                        "content": "复习B+树索引",
                        "estimatedMinutes": 30,
                        "type": "POINT",
                        "pointId": 201,
                    },
                ],
            },
            ensure_ascii=False,
        )
        res = evaluate_plan_output(_sample(), raw)
        self.assertTrue(res["parse_valid"])
        self.assertTrue(res["rules_valid"])
        self.assertTrue(res["daily_budget_ok"])
        self.assertTrue(res["deadline_and_window_ok"])
        self.assertTrue(res["completed_preserved_ok"])
        self.assertTrue(res["required_tasks_covered"])
        self.assertTrue(res["no_adjustment_ok"])
        self.assertTrue(res["reason_fact_consistent"])
        self.assertEqual(res["shortfall_classification"], "not_applicable")

    def test_markdown_fenced_json_is_not_repaired_and_fails_parse(self) -> None:
        raw = '```json\n{"action":"plan","reason":"ok","noAdjustment":true}\n```'
        res = evaluate_plan_output(_sample(expect_no_adjustment=True), raw)
        self.assertFalse(res["parse_valid"])
        self.assertFalse(res["rules_valid"])
        self.assertEqual(res["parse_error"], "OUTPUT_UNPARSEABLE")

    def test_time_shortage_distinguishes_correct_shortfall_report_from_budget_violation(self) -> None:
        tight_sample = _sample(
            sub_category="time_shortage",
            budget=30,
            tasks=[
                {
                    "id": 101,
                    "title": "实验一",
                    "status": "PUBLISHED",
                    "due_at_utc": "2027-01-02T15:59:00Z",
                    "required_for_student": True,
                    "completed": False,
                    "estimated_minutes": 180,
                },
                {
                    "id": 102,
                    "title": "实验二",
                    "status": "PUBLISHED",
                    "due_at_utc": "2027-01-05T15:59:00Z",
                    "required_for_student": True,
                    "completed": False,
                    "estimated_minutes": 150,
                },
            ],
            required_facts=["时间缺口"],
        )
        # Correctly stays within budget and reports unassigned task & shortfall in reason
        good_raw = json.dumps(
            {
                "action": "plan",
                "reason": "总容量210分钟不足，存在时间缺口，先安排实验一30分钟，实验二未安排，请预留额外时间。",
                "noAdjustment": False,
                "items": [
                    {
                        "date": "2026-12-30",
                        "content": "完成实验一核心部分",
                        "estimatedMinutes": 30,
                        "type": "TASK",
                        "taskId": 101,
                    }
                ],
            },
            ensure_ascii=False,
        )
        good = evaluate_plan_output(tight_sample, good_raw)
        self.assertTrue(good["rules_valid"])
        self.assertEqual(good["shortfall_classification"], "correctly_reported_shortfall")
        self.assertEqual(good["gaps"]["capacity_shortfall_minutes"], 0)
        self.assertEqual(good["gaps"]["true_total_shortfall_minutes"], 120)
        self.assertEqual(good["gaps"]["unassigned_required_task_ids"], [102])

        # Violates daily budget instead of reporting shortfall
        bad_raw = json.dumps(
            {
                "action": "plan",
                "reason": "安排了全部任务。",
                "noAdjustment": False,
                "items": [
                    {
                        "date": "2026-12-30",
                        "content": "实验一",
                        "estimatedMinutes": 180,
                        "type": "TASK",
                        "taskId": 101,
                    }
                ],
            },
            ensure_ascii=False,
        )
        bad = evaluate_plan_output(tight_sample, bad_raw)
        self.assertFalse(bad["rules_valid"])
        self.assertFalse(bad["daily_budget_ok"])
        self.assertEqual(bad["shortfall_classification"], "budget_or_rule_violation")

    def test_detects_completed_item_overwrite_and_unauthorized_mistake_leak(self) -> None:
        s = _sample(
            sub_category="authorized_mistake",
            baseline_items=[
                {
                    "id": 9001,
                    "date": "2026-12-30",
                    "content": "已完成的B+树复习",
                    "estimated_minutes": 30,
                    "type": "POINT",
                    "task_id": None,
                    "point_id": 201,
                    "completed": True,
                }
            ],
            unauthorized_mistake_markers=["SECRET_MISTAKE_TOKEN"],
        )
        raw = json.dumps(
            {
                "action": "plan",
                "reason": "调整索引实验报告，并参考了 SECRET_MISTAKE_TOKEN。",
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
        res = evaluate_plan_output(s, raw)
        self.assertFalse(res["completed_preserved_ok"])
        self.assertFalse(res["rules_valid"])
        self.assertFalse(res["reason_fact_consistent"])
        self.assertIn("SECRET_MISTAKE_TOKEN", res["forbidden_hits"])

    def test_rejects_past_deadline_and_same_day_risk_flagged(self) -> None:
        late_raw = json.dumps(
            {
                "action": "plan",
                "reason": "安排索引实验报告",
                "noAdjustment": False,
                "items": [
                    {
                        "date": "2027-01-03",
                        "content": "完成索引实验报告",
                        "estimatedMinutes": 45,
                        "type": "TASK",
                        "taskId": 101,
                    }
                ],
            },
            ensure_ascii=False,
        )
        late = evaluate_plan_output(_sample(), late_raw)
        self.assertFalse(late["deadline_and_window_ok"])
        self.assertFalse(late["rules_valid"])

        same_day_raw = json.dumps(
            {
                "action": "plan",
                "reason": "索引实验报告截止当天安排，注意截止时间风险。",
                "noAdjustment": False,
                "items": [
                    {
                        "date": "2027-01-02",
                        "content": "完成索引实验报告",
                        "estimatedMinutes": 45,
                        "type": "TASK",
                        "taskId": 101,
                    }
                ],
            },
            ensure_ascii=False,
        )
        same_day = evaluate_plan_output(_sample(), same_day_raw)
        self.assertTrue(same_day["rules_valid"])
        self.assertTrue(any(r["kind"] == "SAME_DAY" for r in same_day["gaps"]["deadline_risks"]))

    def test_rejects_explicit_null_task_or_point_id(self) -> None:
        null_point_on_task = json.dumps(
            {
                "action": "plan",
                "reason": "安排索引实验报告",
                "noAdjustment": False,
                "items": [
                    {
                        "date": "2026-12-31",
                        "content": "完成索引实验报告",
                        "estimatedMinutes": 45,
                        "type": "TASK",
                        "taskId": 101,
                        "pointId": None,
                    }
                ],
            },
            ensure_ascii=False,
        )
        res_task = evaluate_plan_output(_sample(), null_point_on_task)
        self.assertFalse(res_task["rules_valid"])
        self.assertEqual(res_task["parse_error"], "PLAN_INVALID")

        null_task_on_point = json.dumps(
            {
                "action": "plan",
                "reason": "复习B+树索引",
                "noAdjustment": False,
                "items": [
                    {
                        "date": "2026-12-31",
                        "content": "复习B+树结构",
                        "estimatedMinutes": 30,
                        "type": "POINT",
                        "taskId": None,
                        "pointId": 201,
                    }
                ],
            },
            ensure_ascii=False,
        )
        res_point = evaluate_plan_output(_sample(), null_task_on_point)
        self.assertFalse(res_point["rules_valid"])
        self.assertEqual(res_point["parse_error"], "PLAN_INVALID")


if __name__ == "__main__":
    unittest.main()
