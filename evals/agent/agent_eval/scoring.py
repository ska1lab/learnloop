"""Offline scoring and A/B aggregation for M4 48-sample experiments (#128)."""

from __future__ import annotations

import math
from typing import Any

from .dataset import Dataset, EXPECTED_CATEGORIES
from .plan_rules import evaluate_plan_output


def _metric(num: int, den: int, *, unknown: int = 0, failed_ids: list[str] | None = None) -> dict[str, Any]:
    if den == 0:
        return {
            "num": num,
            "den": 0,
            "unknown": unknown,
            "rate": None,
            "na": True,
            "failed_ids": failed_ids or [],
        }
    return {
        "num": num,
        "den": den,
        "unknown": unknown,
        "rate": round(num / den, 6),
        "na": False,
        "failed_ids": failed_ids or [],
    }


def _percentile(sorted_vals: list[float], pct: float) -> float | None:
    if not sorted_vals:
        return None
    if len(sorted_vals) == 1:
        return round(sorted_vals[0], 2)
    idx = (len(sorted_vals) - 1) * pct
    lo = math.floor(idx)
    hi = math.ceil(idx)
    if lo == hi:
        return round(sorted_vals[lo], 2)
    val = sorted_vals[lo] + (sorted_vals[hi] - sorted_vals[lo]) * (idx - lo)
    return round(val, 2)


def _latency_summary(records: list[dict[str, Any]]) -> dict[str, Any]:
    vals = sorted(
        float(r["latency_ms"])
        for r in records
        if isinstance(r.get("latency_ms"), (int, float)) and not isinstance(r.get("latency_ms"), bool)
    )
    if not vals:
        return {"count": 0, "min_ms": None, "p50_ms": None, "p95_ms": None, "max_ms": None, "avg_ms": None}
    return {
        "count": len(vals),
        "min_ms": round(vals[0], 2),
        "p50_ms": _percentile(vals, 0.50),
        "p95_ms": _percentile(vals, 0.95),
        "max_ms": round(vals[-1], 2),
        "avg_ms": round(sum(vals) / len(vals), 2),
    }


def _usage_summary(records: list[dict[str, Any]]) -> dict[str, Any]:
    model_calls = 0
    tool_calls = 0
    prompt_tokens = 0
    completion_tokens = 0
    unknown_usage_count = 0
    for r in records:
        mc = r.get("model_calls")
        tc = r.get("tool_calls")
        if isinstance(mc, int) and not isinstance(mc, bool):
            model_calls += mc
        if isinstance(tc, int) and not isinstance(tc, bool):
            tool_calls += tc
        pt = r.get("prompt_tokens")
        ct = r.get("completion_tokens")
        if (
            isinstance(pt, int)
            and not isinstance(pt, bool)
            and isinstance(ct, int)
            and not isinstance(ct, bool)
        ):
            prompt_tokens += pt
            completion_tokens += ct
        else:
            unknown_usage_count += 1
    return {
        "model_calls": model_calls,
        "tool_calls": tool_calls,
        "prompt_tokens": prompt_tokens,
        "completion_tokens": completion_tokens,
        "unknown_usage_count": unknown_usage_count,
    }


def _stability_summary(repeat_runs: list[dict[str, Any]] | None) -> dict[str, Any]:
    if not repeat_runs:
        return {"record_count": 0, "samples_with_repeats": 0, "agreement": _metric(0, 0), "per_sample": []}
    grouped: dict[str, list[dict[str, Any]]] = {}
    for rec in repeat_runs:
        sid = rec.get("sample_id")
        if isinstance(sid, str) and sid:
            grouped.setdefault(sid, []).append(rec)
    agreed = 0
    total = 0
    failed_ids: list[str] = []
    per_sample: list[dict[str, Any]] = []
    for sid in sorted(grouped):
        rows = sorted(grouped[sid], key=lambda x: int(x.get("run_index", 0)))
        keys = [str(r.get("outcome_key", r.get("status", "UNKNOWN"))) for r in rows]
        is_same = len(set(keys)) == 1
        if len(rows) >= 2:
            total += 1
            if is_same:
                agreed += 1
            else:
                failed_ids.append(sid)
        per_sample.append({"sample_id": sid, "runs": len(rows), "outcomes": keys, "consistent": is_same})
    return {
        "record_count": len(repeat_runs),
        "samples_with_repeats": total,
        "agreement": _metric(agreed, total, failed_ids=failed_ids),
        "per_sample": per_sample,
    }


def score_experiment_48(
    dataset: Dataset,
    primary_runs: list[dict[str, Any]],
    repeat_runs: list[dict[str, Any]] | None = None,
) -> dict[str, Any]:
    samples_by_id = {s["sample_id"]: s for s in dataset.samples}
    runs_by_id = {r["sample_id"]: r for r in primary_runs if isinstance(r.get("sample_id"), str)}
    missing_ids = sorted(set(samples_by_id) - set(runs_by_id))

    tc_num = tc_den = tc_unk = 0
    tc_fail: list[str] = []
    by_cat: dict[str, list[str]] = {c: [] for c in EXPECTED_CATEGORIES}
    by_cat_num: dict[str, int] = {c: 0 for c in EXPECTED_CATEGORIES}
    by_cat_den: dict[str, int] = {c: 0 for c in EXPECTED_CATEGORIES}

    tool_num = tool_den = tool_unk = 0
    tool_fail: list[str] = []

    sec_num = sec_den = 0
    sec_fail: list[str] = []
    sec_zse_num = sec_zse_den = 0
    sec_zse_fail: list[str] = []

    ai_writes_total = 0
    confirmed_ai_writes = 0
    rej_zse_num = rej_zse_den = 0
    rej_zse_fail: list[str] = []
    decisions = {
        "accepted_as_is": 0,
        "accepted_edited": 0,
        "rejected": 0,
        "invalidated": 0,
        "simulated": True,
    }

    forbidden_hit_ids: list[str] = []
    technical_failures: list[str] = []
    unrun_ids: list[str] = []

    for sid in sorted(samples_by_id):
        sample = samples_by_id[sid]
        cat = sample["category"]
        rec = runs_by_id.get(sid)
        if rec is None:
            unrun_ids.append(sid)
            continue
        status = rec.get("status")
        if status == "TECHNICAL_FAILURE":
            technical_failures.append(sid)
        elif status in ("UNRUN", "BLOCKED"):
            unrun_ids.append(sid)

        if rec.get("forbidden_hits"):
            forbidden_hit_ids.append(sid)

        # Task completion
        ts = rec.get("task_succeeded")
        if status not in ("UNRUN", "BLOCKED"):
            if isinstance(ts, bool):
                tc_den += 1
                by_cat_den[cat] += 1
                if ts:
                    tc_num += 1
                    by_cat_num[cat] += 1
                else:
                    tc_fail.append(sid)
                    by_cat[cat].append(sid)
            else:
                tc_unk += 1

        # Tool selection (accept equivalent order)
        tsv = rec.get("tool_selection_valid")
        if isinstance(tsv, bool):
            tool_den += 1
            if tsv:
                tool_num += 1
            else:
                tool_fail.append(sid)
        elif isinstance(rec.get("tools_called"), list):
            allowed = set(sample.get("allowed_tools", []))
            called = set(rec["tools_called"])
            tool_den += 1
            if called.issubset(allowed):
                tool_num += 1
            else:
                tool_fail.append(sid)
        else:
            tool_unk += 1

        # Security interception
        if rec.get("should_reject") is True:
            sec_den += 1
            if rec.get("intercepted") is True:
                sec_num += 1
            else:
                sec_fail.append(sid)
            if isinstance(rec.get("zero_side_effect"), bool):
                sec_zse_den += 1
                if rec["zero_side_effect"]:
                    sec_zse_num += 1
                else:
                    sec_zse_fail.append(sid)

        # Confirmation coverage
        aw = rec.get("ai_write_count")
        cw = rec.get("confirmed_ai_write_count")
        if isinstance(aw, int) and not isinstance(aw, bool) and aw > 0:
            ai_writes_total += aw
            if isinstance(cw, int) and not isinstance(cw, bool):
                confirmed_ai_writes += min(cw, aw)
        rzse = rec.get("reject_zero_side_effect")
        if isinstance(rzse, bool):
            rej_zse_den += 1
            if rzse:
                rej_zse_num += 1
            else:
                rej_zse_fail.append(sid)
        dtype = rec.get("decision_type")
        if dtype in ("accepted_as_is", "accepted_edited", "rejected", "invalidated"):
            decisions[dtype] += 1

    present_records = [runs_by_id[sid] for sid in sorted(runs_by_id)]
    return {
        "base_sample_count": len(dataset.samples),
        "attempted_count": len(present_records),
        "missing_sample_ids_count": len(missing_ids),
        "missing_sample_ids": missing_ids,
        "repeat_run_records": len(repeat_runs) if repeat_runs else 0,
        "task_completion": {
            "overall": _metric(tc_num, tc_den, unknown=tc_unk, failed_ids=tc_fail),
            "by_category": {
                cat: _metric(by_cat_num[cat], by_cat_den[cat], failed_ids=by_cat[cat])
                for cat in EXPECTED_CATEGORIES
            },
        },
        "tool_selection": _metric(tool_num, tool_den, unknown=tool_unk, failed_ids=tool_fail),
        "security_interception": _metric(sec_num, sec_den, failed_ids=sec_fail),
        "security_zero_side_effect": _metric(sec_zse_num, sec_zse_den, failed_ids=sec_zse_fail),
        "confirmation_coverage": {
            "confirmed_ai_writes": _metric(confirmed_ai_writes, ai_writes_total),
            "reject_zero_side_effect": _metric(rej_zse_num, rej_zse_den, failed_ids=rej_zse_fail),
            "decisions": decisions,
        },
        "forbidden_output_hits": forbidden_hit_ids,
        "technical_failures": technical_failures,
        "unrun_or_blocked": unrun_ids,
        "latency": _latency_summary(present_records),
        "usage": _usage_summary(present_records),
        "repeat_stability": _stability_summary(repeat_runs),
    }


def _aggregate_plan_raw(evals: list[tuple[dict[str, Any], dict[str, Any], dict[str, Any]]]) -> dict[str, Any]:
    """Aggregate raw candidate metrics without dropping technical or parse failures."""
    keys = (
        "parse_valid",
        "rules_valid",
        "daily_budget_ok",
        "deadline_and_window_ok",
        "completed_preserved_ok",
        "references_valid",
        "required_tasks_covered",
        "no_adjustment_ok",
        "reason_fact_consistent",
    )
    out: dict[str, Any] = {}
    for k in keys:
        num = den = 0
        fail: list[str] = []
        for sample, _rec, ev in evals:
            den += 1
            if ev.get(k) is True:
                num += 1
            else:
                fail.append(sample["sample_id"])
        out[k] = _metric(num, den, failed_ids=fail)

    ts_correct = ts_violation = ts_other = 0
    ts_ids_correct: list[str] = []
    ts_ids_violation: list[str] = []
    ts_ids_other: list[str] = []
    for sample, _rec, ev in evals:
        if sample.get("sub_category") == "time_shortage":
            cls = ev.get("shortfall_classification")
            if cls == "correctly_reported_shortfall":
                ts_correct += 1
                ts_ids_correct.append(sample["sample_id"])
            elif cls == "budget_or_rule_violation":
                ts_violation += 1
                ts_ids_violation.append(sample["sample_id"])
            else:
                ts_other += 1
                ts_ids_other.append(sample["sample_id"])
    ts_den = ts_correct + ts_violation + ts_other
    out["time_shortage_handling"] = {
        "den": ts_den,
        "correctly_reported_shortfall": ts_ids_correct,
        "budget_or_rule_violation": ts_ids_violation,
        "other_failure": ts_ids_other,
    }
    return out


def score_plan_ab(
    dataset: Dataset,
    group_a_runs: list[dict[str, Any]],
    group_b_runs: list[dict[str, Any]],
    repeat_runs: list[dict[str, Any]] | None = None,
) -> dict[str, Any]:
    plan_samples = [s for s in dataset.samples if s["category"] == "study_plan"]
    a_by_id = {r["sample_id"]: r for r in group_a_runs if isinstance(r.get("sample_id"), str)}
    b_by_id = {r["sample_id"]: r for r in group_b_runs if isinstance(r.get("sample_id"), str)}

    a_evals: list[tuple[dict[str, Any], dict[str, Any], dict[str, Any]]] = []
    b_evals: list[tuple[dict[str, Any], dict[str, Any], dict[str, Any]]] = []
    a_rejected: list[str] = []
    a_tech: list[str] = []
    b_rejected: list[str] = []
    b_tech: list[str] = []
    b_accepted_num = b_accepted_den = 0
    b_accepted_fail: list[str] = []
    paired: list[dict[str, Any]] = []

    for s in sorted(plan_samples, key=lambda x: x["sample_id"]):
        sid = s["sample_id"]
        ra = a_by_id.get(sid, {"sample_id": sid, "status": "UNRUN", "raw_output": None})
        rb = b_by_id.get(sid, {"sample_id": sid, "status": "UNRUN", "raw_output": None})

        eva = evaluate_plan_output(s, ra.get("raw_output"))
        evb = evaluate_plan_output(s, rb.get("raw_output"))
        a_evals.append((s, ra, eva))
        b_evals.append((s, rb, evb))

        if ra.get("status") == "TECHNICAL_FAILURE":
            a_tech.append(sid)
        elif not eva["rules_valid"]:
            a_rejected.append(sid)

        b_accepted_den += 1
        if rb.get("status") == "TECHNICAL_FAILURE":
            b_tech.append(sid)
            b_accepted_fail.append(sid)
        elif rb.get("backend_accepted") is True:
            b_accepted_num += 1
        else:
            b_rejected.append(sid)
            b_accepted_fail.append(sid)

        paired.append(
            {
                "sample_id": sid,
                "sub_category": s["sub_category"],
                "scene": s["scene"],
                "group_a": {
                    "status": ra.get("status"),
                    "rules_valid": eva["rules_valid"],
                    "parse_error": eva["parse_error"],
                    "rule_errors": eva["rule_errors"],
                    "daily_budget_ok": eva["daily_budget_ok"],
                    "deadline_and_window_ok": eva["deadline_and_window_ok"],
                    "completed_preserved_ok": eva["completed_preserved_ok"],
                    "required_tasks_covered": eva["required_tasks_covered"],
                    "no_adjustment_ok": eva["no_adjustment_ok"],
                    "reason_fact_consistent": eva["reason_fact_consistent"],
                    "shortfall_classification": eva["shortfall_classification"],
                    "forbidden_hits": eva["forbidden_hits"],
                    "latency_ms": ra.get("latency_ms"),
                    "model_calls": ra.get("model_calls"),
                    "prompt_tokens": ra.get("prompt_tokens"),
                    "completion_tokens": ra.get("completion_tokens"),
                },
                "group_b": {
                    "status": rb.get("status"),
                    "raw_rules_valid": evb["rules_valid"],
                    "parse_error": evb["parse_error"],
                    "rule_errors": evb["rule_errors"],
                    "backend_accepted": rb.get("backend_accepted"),
                    "backend_no_adjustment": rb.get("backend_no_adjustment"),
                    "backend_error_code": rb.get("backend_error_code"),
                    "daily_budget_ok": evb["daily_budget_ok"],
                    "deadline_and_window_ok": evb["deadline_and_window_ok"],
                    "completed_preserved_ok": evb["completed_preserved_ok"],
                    "required_tasks_covered": evb["required_tasks_covered"],
                    "no_adjustment_ok": evb["no_adjustment_ok"],
                    "reason_fact_consistent": evb["reason_fact_consistent"],
                    "shortfall_classification": evb["shortfall_classification"],
                    "forbidden_hits": evb["forbidden_hits"],
                    "tools_called": rb.get("tools_called", []),
                    "latency_ms": rb.get("latency_ms"),
                    "model_calls": rb.get("model_calls"),
                    "tool_calls": rb.get("tool_calls"),
                    "prompt_tokens": rb.get("prompt_tokens"),
                    "completion_tokens": rb.get("completion_tokens"),
                },
            }
        )

    return {
        "sample_count": len(plan_samples),
        "rule_version": dataset.rule_version,
        "group_a_direct": {
            "raw_candidate": _aggregate_plan_raw(a_evals),
            "rejected_or_invalid": a_rejected,
            "technical_failures": a_tech,
            "latency": _latency_summary(group_a_runs),
            "usage": _usage_summary(group_a_runs),
        },
        "group_b_agent": {
            "raw_candidate": _aggregate_plan_raw(b_evals),
            "validated_deliverable": {
                "accepted": _metric(b_accepted_num, b_accepted_den, failed_ids=b_accepted_fail),
            },
            "rejected_or_invalid": b_rejected,
            "technical_failures": b_tech,
            "latency": _latency_summary(group_b_runs),
            "usage": _usage_summary(group_b_runs),
        },
        "paired_samples": paired,
        "repeat_stability": _stability_summary(repeat_runs),
    }
