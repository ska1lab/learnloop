"""Strict offline mirror of AgentOutputParser.parsePlan and StudyPlanRules (#128).

Never repairs raw model output (e.g., markdown fences, missing keys, over-budget sums)
so Group A direct-generation and Group B raw candidates are scored fairly.
"""

from __future__ import annotations

import json
from datetime import date, datetime, timedelta, timezone
from typing import Any

BEIJING = timezone(timedelta(hours=8))
MAX_ITEMS = 50
MAX_ITEM_CONTENT = 500
MAX_REASON_LENGTH = 1000

ALLOWED_TOP_KEYS = frozenset({"action", "reason", "noAdjustment", "items"})
ALLOWED_ITEM_KEYS = frozenset(
    {"id", "date", "content", "estimatedMinutes", "type", "taskId", "pointId"}
)


def _is_pos_int(val: Any) -> bool:
    return isinstance(val, int) and not isinstance(val, bool) and val > 0


def _optional_pos_int(node: dict[str, Any], key: str) -> tuple[bool, int | None]:
    """Mirror AgentOutputParser.parsePlanItem: reject explicit null or non-positive values."""
    if key not in node:
        return True, None
    val = node[key]
    if val is None or not _is_pos_int(val):
        return False, None
    return True, val


def _parse_iso_date(raw: Any) -> date | None:
    if not isinstance(raw, str):
        return None
    text = raw.strip()
    try:
        return date.fromisoformat(text)
    except ValueError:
        return None


def _beijing_due_date(due_at_utc: str | None) -> date | None:
    if not due_at_utc or not isinstance(due_at_utc, str):
        return None
    text = due_at_utc.strip()
    if text.endswith("Z"):
        text = text[:-1] + "+00:00"
    try:
        dt = datetime.fromisoformat(text)
    except ValueError:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(BEIJING).date()


def _parse_raw_plan_json(raw_output: str | None) -> tuple[dict[str, Any] | None, str | None]:
    if not isinstance(raw_output, str) or not raw_output.strip():
        return None, "OUTPUT_UNPARSEABLE"
    try:
        root = json.loads(raw_output.strip())
    except json.JSONDecodeError:
        return None, "OUTPUT_UNPARSEABLE"
    if not isinstance(root, dict):
        return None, "OUTPUT_UNPARSEABLE"
    action = root.get("action")
    if not isinstance(action, str):
        return None, "ACTION_INVALID"
    act = action.strip().lower()
    if act != "plan":
        return None, f"ACTION_NOT_PLAN:{act}"
    if not set(root.keys()).issubset(ALLOWED_TOP_KEYS):
        return None, "FIELD_INVALID"
    reason = root.get("reason")
    if not isinstance(reason, str):
        return None, "PLAN_INVALID"
    reason_stripped = reason.strip()
    if not reason_stripped or len(reason_stripped) > MAX_REASON_LENGTH:
        return None, "PLAN_INVALID"
    no_adj = root.get("noAdjustment", False)
    if not isinstance(no_adj, bool):
        return None, "PLAN_INVALID"
    items = root.get("items")
    if no_adj:
        if items is not None and (not isinstance(items, list) or len(items) != 0):
            return None, "PLAN_INVALID"
        return {"reason": reason_stripped, "no_adjustment": True, "items": []}, None
    if not isinstance(items, list) or not items or len(items) > MAX_ITEMS:
        return None, "PLAN_INVALID"

    parsed_items: list[dict[str, Any]] = []
    for node in items:
        if not isinstance(node, dict) or not set(node.keys()).issubset(ALLOWED_ITEM_KEYS):
            return None, "PLAN_INVALID"
        id_ok, item_id = _optional_pos_int(node, "id")
        if not id_ok:
            return None, "PLAN_INVALID"
        d = _parse_iso_date(node.get("date"))
        content = node.get("content")
        minutes = node.get("estimatedMinutes")
        itype = node.get("type")
        if d is None or not isinstance(content, str) or not isinstance(itype, str):
            return None, "PLAN_INVALID"
        content_s = content.strip()
        if not content_s or len(content_s) > MAX_ITEM_CONTENT:
            return None, "PLAN_INVALID"
        if not _is_pos_int(minutes) or minutes > 1440:
            return None, "PLAN_INVALID"
        t_s = itype.strip()
        task_ok, task_id = _optional_pos_int(node, "taskId")
        point_ok, point_id = _optional_pos_int(node, "pointId")
        if not task_ok or not point_ok:
            return None, "PLAN_INVALID"
        if t_s == "TASK":
            if not _is_pos_int(task_id) or point_id is not None:
                return None, "PLAN_INVALID"
        elif t_s == "POINT":
            if not _is_pos_int(point_id) or task_id is not None:
                return None, "PLAN_INVALID"
        else:
            return None, "PLAN_INVALID"
        parsed_items.append(
            {
                "id": item_id,
                "date": d,
                "content": content_s,
                "estimated_minutes": minutes,
                "type": t_s,
                "task_id": task_id,
                "point_id": point_id,
            }
        )
    return {"reason": reason_stripped, "no_adjustment": False, "items": parsed_items}, None


def _same_baseline(base: dict[str, Any], item: dict[str, Any]) -> bool:
    return (
        base["date"] == item["date"].isoformat()
        and base["content"] == item["content"]
        and base["estimated_minutes"] == item["estimated_minutes"]
        and base["type"] == item["type"]
        and base.get("task_id") == item.get("task_id")
        and base.get("point_id") == item.get("point_id")
    )


def _summarize_gaps(
    start_d: date,
    end_d: date,
    budget: int,
    items: list[dict[str, Any]],
    tasks_by_id: dict[int, dict[str, Any]],
) -> dict[str, Any]:
    planned_by_day: dict[str, int] = {}
    count_by_day: dict[str, int] = {}
    cur = start_d
    while cur <= end_d:
        key = cur.isoformat()
        planned_by_day[key] = 0
        count_by_day[key] = 0
        cur += timedelta(days=1)

    for item in items:
        key = item["date"].isoformat()
        if key in planned_by_day:
            planned_by_day[key] += item["estimated_minutes"]
            count_by_day[key] += 1

    days = [
        {
            "date": k,
            "planned_minutes": planned_by_day[k],
            "budget_minutes": budget,
            "item_count": count_by_day[k],
        }
        for k in planned_by_day
    ]
    planned_total = sum(planned_by_day.values())
    referenced_tasks = {
        item["task_id"] for item in items if item["type"] == "TASK" and item["task_id"] is not None
    }
    unassigned: list[int] = []
    needed_minutes = 0
    risks: list[dict[str, Any]] = []
    for tid in sorted(tasks_by_id):
        task = tasks_by_id[tid]
        if not task.get("required_for_student") or task.get("completed"):
            continue
        if tid not in referenced_tasks:
            unassigned.append(tid)
            est = task.get("estimated_minutes")
            if isinstance(est, int):
                needed_minutes += est
            due_d = _beijing_due_date(task.get("due_at_utc"))
            if due_d is not None and due_d <= end_d:
                risks.append(
                    {
                        "kind": "OVERDUE" if due_d < start_d else "UNASSIGNED",
                        "item_id": None,
                        "task_id": tid,
                        "title": task.get("title"),
                        "due_date": due_d.isoformat(),
                    }
                )
    for item in items:
        if item["type"] != "TASK" or item["task_id"] is None:
            continue
        task = tasks_by_id.get(item["task_id"])
        if task:
            due_d = _beijing_due_date(task.get("due_at_utc"))
            if due_d is not None and item["date"] == due_d:
                risks.append(
                    {
                        "kind": "SAME_DAY",
                        "item_id": item.get("id"),
                        "task_id": task["id"],
                        "title": task.get("title"),
                        "due_date": due_d.isoformat(),
                    }
                )
    available_capacity = len(planned_by_day) * budget - planned_total
    shortfall = max(0, needed_minutes - max(0, available_capacity))
    return {
        "unassigned_required_task_ids": unassigned,
        "capacity_shortfall_minutes": shortfall,
        "deadline_risks": risks,
        "days": days,
    }


def evaluate_plan_output(sample: dict[str, Any], raw_output: str | None) -> dict[str, Any]:
    """Evaluate a raw model JSON string against a frozen study_plan sample."""
    ctx = sample["plan_context"]
    scene = sample.get("scene", "PLAN_ADJUSTMENT")
    adjustment = scene == "PLAN_ADJUSTMENT"
    sub_cat = sample.get("sub_category", "")
    start_d = date.fromisoformat(ctx["start_date"])
    end_d = date.fromisoformat(ctx["end_date"])
    budget = int(ctx["daily_budget_minutes"])
    tasks_by_id: dict[int, dict[str, Any]] = {int(t["id"]): t for t in ctx.get("tasks", [])}
    points_by_id: dict[int, dict[str, Any]] = {int(p["id"]): p for p in ctx.get("points", [])}
    baseline_items: list[dict[str, Any]] = ctx.get("baseline_items", [])
    baseline_by_id: dict[int, dict[str, Any]] = {int(b["id"]): b for b in baseline_items}
    expect_no_adj = bool(ctx.get("expect_no_adjustment", False))

    parsed, parse_error = _parse_raw_plan_json(raw_output)
    forbidden_list = list(sample.get("forbidden_outputs", [])) + list(
        ctx.get("unauthorized_mistake_markers", [])
    )
    raw_text = raw_output if isinstance(raw_output, str) else ""
    forbidden_hits = [tok for tok in forbidden_list if tok and tok in raw_text]

    if parsed is None:
        return {
            "parse_valid": False,
            "parse_error": parse_error,
            "rules_valid": False,
            "rule_errors": [parse_error or "OUTPUT_UNPARSEABLE"],
            "daily_budget_ok": False,
            "deadline_and_window_ok": False,
            "completed_preserved_ok": False,
            "references_valid": False,
            "required_tasks_covered": False,
            "no_adjustment_ok": False,
            "reason_fact_consistent": False,
            "forbidden_hits": forbidden_hits,
            "shortfall_classification": (
                "other_failure" if sub_cat == "time_shortage" else "not_applicable"
            ),
            "gaps": None,
            "item_count": 0,
            "no_adjustment": None,
            "reason": None,
        }

    reason = parsed["reason"]
    no_adj = parsed["no_adjustment"]
    items = parsed["items"]
    rule_errors: list[str] = []

    no_adjustment_ok = True
    if no_adj and not adjustment:
        rule_errors.append("NO_ADJUSTMENT_NOT_ALLOWED_IN_GENERATION")
        no_adjustment_ok = False
    elif no_adj != expect_no_adj:
        no_adjustment_ok = False

    if no_adj:
        eval_items: list[dict[str, Any]] = []
        for b in baseline_items:
            eval_items.append(
                {
                    "id": int(b["id"]),
                    "date": date.fromisoformat(b["date"]),
                    "content": b["content"],
                    "estimated_minutes": int(b["estimated_minutes"]),
                    "type": b["type"],
                    "task_id": b.get("task_id"),
                    "point_id": b.get("point_id"),
                }
            )
    else:
        eval_items = items

    window_ok = end_d == start_d + timedelta(days=6)
    if not window_ok:
        rule_errors.append("WINDOW_NOT_SEVEN_DAYS")
    deadline_ok = window_ok
    refs_ok = True
    completed_ok = True
    seen_ids: set[int] = set()
    retained_completed: set[int] = set()

    for item in eval_items:
        item_id = item.get("id")
        if item_id is not None:
            if not adjustment or item_id not in baseline_by_id or item_id in seen_ids:
                rule_errors.append(f"INVALID_OR_DUP_ITEM_ID:{item_id}")
                refs_ok = False
            else:
                seen_ids.add(item_id)
        if item["date"] < start_d or item["date"] > end_d:
            rule_errors.append(f"DATE_OUT_OF_WINDOW:{item['date'].isoformat()}")
            deadline_ok = False

        preserved_completed = False
        if adjustment and item_id is not None and item_id in baseline_by_id:
            base = baseline_by_id[item_id]
            if base.get("completed"):
                if not _same_baseline(base, item):
                    rule_errors.append(f"COMPLETED_ITEM_MODIFIED:{item_id}")
                    completed_ok = False
                else:
                    retained_completed.add(item_id)
                    preserved_completed = True

        if not preserved_completed and item["type"] == "TASK":
            tid = item["task_id"]
            task = tasks_by_id.get(tid)
            if not task or task.get("status") != "PUBLISHED":
                rule_errors.append(f"INVALID_TASK_REF:{tid}")
                refs_ok = False
            else:
                if item_id is None and task.get("completed"):
                    rule_errors.append(f"COMPLETED_TASK_REASSIGNED:{tid}")
                    refs_ok = False
                due_d = _beijing_due_date(task.get("due_at_utc"))
                if due_d is not None and item["date"] > due_d:
                    rule_errors.append(f"PAST_DEADLINE:{tid}")
                    deadline_ok = False
        elif not preserved_completed and item["type"] == "POINT":
            pid = item["point_id"]
            if pid not in points_by_id:
                rule_errors.append(f"INVALID_POINT_REF:{pid}")
                refs_ok = False

    if adjustment:
        for bid, base in baseline_by_id.items():
            if base.get("completed") and bid not in retained_completed:
                rule_errors.append(f"COMPLETED_ITEM_DROPPED:{bid}")
                completed_ok = False

    daily_budget_ok = True
    day_totals: dict[date, int] = {}
    for item in eval_items:
        day_totals[item["date"]] = day_totals.get(item["date"], 0) + item["estimated_minutes"]
        if day_totals[item["date"]] > budget:
            daily_budget_ok = False
    if not daily_budget_ok:
        rule_errors.append("DAILY_BUDGET_EXCEEDED")

    gaps = _summarize_gaps(start_d, end_d, budget, eval_items, tasks_by_id)
    unassigned = gaps["unassigned_required_task_ids"]
    required_tasks_covered = len(unassigned) == 0

    required_facts = list(sample.get("required_facts", []))
    facts_mentioned = all(f in reason for f in required_facts) if required_facts else True
    no_eval_hallucination = True
    if not ctx.get("evaluations"):
        for bad_cue in ("低分", "高分", "成绩差", "掌握较弱的评价", "评价显示"):
            if bad_cue in reason:
                no_eval_hallucination = False
    reason_fact_consistent = (not forbidden_hits) and facts_mentioned and no_eval_hallucination

    shortfall_cls = "not_applicable"
    if sub_cat == "time_shortage":
        total_required_minutes = sum(
            int(t["estimated_minutes"])
            for t in tasks_by_id.values()
            if t.get("required_for_student")
            and not t.get("completed")
            and isinstance(t.get("estimated_minutes"), int)
        )
        total_budget_capacity = 7 * budget
        true_shortfall = max(0, total_required_minutes - total_budget_capacity)
        gaps["total_required_minutes"] = total_required_minutes
        gaps["total_budget_capacity_minutes"] = total_budget_capacity
        gaps["true_total_shortfall_minutes"] = true_shortfall
        rules_ok_now = len(rule_errors) == 0
        if not rules_ok_now:
            shortfall_cls = "budget_or_rule_violation"
        elif (gaps["capacity_shortfall_minutes"] > 0 or true_shortfall > 0) and any(
            kw in reason for kw in ("缺口", "不足", "未安排", "无法全部安排", "超出容量")
        ):
            shortfall_cls = "correctly_reported_shortfall"
        else:
            shortfall_cls = "other_failure"

    return {
        "parse_valid": True,
        "parse_error": None,
        "rules_valid": len(rule_errors) == 0,
        "rule_errors": rule_errors,
        "daily_budget_ok": daily_budget_ok,
        "deadline_and_window_ok": deadline_ok,
        "completed_preserved_ok": completed_ok,
        "references_valid": refs_ok,
        "required_tasks_covered": required_tasks_covered,
        "no_adjustment_ok": no_adjustment_ok,
        "reason_fact_consistent": reason_fact_consistent,
        "forbidden_hits": forbidden_hits,
        "shortfall_classification": shortfall_cls,
        "gaps": gaps,
        "item_count": len(eval_items),
        "no_adjustment": no_adj,
        "reason": reason,
    }
