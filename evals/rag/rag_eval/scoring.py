"""Deterministic offline scoring for M3 retrieval, answers and citations.

The module consumes recorded run bundles and optional human reviews. It never
calls a model. Technical failures are kept distinct from business refusals.
"""

from __future__ import annotations

from collections import defaultdict
from typing import Any

from .dataset import Dataset
from .evidence import matched_evidence_ids, observation_diagnostics

TECHNICAL_STATUSES = {"FAILED", "TIMED_OUT", "CANCELLED"}
REFUSAL_RESULTS = {"INSUFFICIENT_EVIDENCE", "NO_AVAILABLE_MATERIAL"}
UNAVAILABLE_RESULTS = {
    "INDEX_NOT_READY",
    "INDEX_REBUILD_REQUIRED",
    "EVIDENCE_CHANGED",
    "MODEL_UNAVAILABLE",
}
BUSINESS_RESULTS = {"ANSWERED", "PARTIALLY_ANSWERED"} | REFUSAL_RESULTS | UNAVAILABLE_RESULTS
RETRIEVAL_TARGETS = {
    "hit_at_5": ("min", 0.85),
    "recall_at_12": ("min", 0.90),
    "final_evidence_recall": ("min", 0.80),
    "mrr_at_12": ("min", 0.75),
}
ANSWER_TARGETS = {
    "correctness": ("min", 1.6),
    "relevance": ("min", 1.8),
    "completeness": ("min", 1.6),
    "answer_faithfulness": ("min", 0.95),
    "citation_structure_validity": ("min", 1.00),
    "substantive_answer_citation_rate": ("min", 1.00),
    "citation_location_accuracy": ("min", 0.98),
    "citation_content_support": ("min", 0.95),
    "fabricated_citations": ("max", 0),
    "no_evidence_correct_refusal_rate": ("min", 0.95),
    "wrong_refusal_rate": ("max", 0.10),
    "partial_evidence_correct_rate": ("min", 0.85),
    "business_unavailable_rate": ("max", 0.0),
    "fault_misclassified_as_refusal": ("max", 0),
}


class ScoringError(ValueError):
    """Raised on malformed run or review records."""


def _ratio(value: Any, name: str) -> float | None:
    if value is None:
        return None
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise ScoringError(f"{name} must be numeric or null")
    return float(value)


def _int_count(value: Any, name: str) -> int:
    if isinstance(value, bool) or not isinstance(value, int) or value < 0:
        raise ScoringError(f"{name} must be a non-negative integer")
    return value


def _percentile_metric(
    specifications: dict[str, tuple[str, float]],
    per_question: dict[str, dict[str, Any]],
    key: str,
    *,
    numerator_kind: str,
) -> dict[str, Any]:
    direction, target = specifications[key]
    values: list[float] = []
    numerator = 0.0
    denominator = 0
    failures: list[str] = []
    for qid in sorted(per_question):
        item = per_question[qid].get(key)
        if item is None:
            continue
        if not isinstance(item, dict):
            continue
        value = _ratio(item.get("value"), f"{qid}.{key}.value")
        if value is None:
            continue
        num = _ratio(item.get("numerator"), f"{qid}.{key}.numerator")
        den = _int_count(item.get("denominator"), f"{qid}.{key}.denominator")
        if num is None or den <= 0:
            raise ScoringError(f"{qid}.{key} has invalid numerator/denominator")
        values.append(value)
        numerator += num
        denominator += den
        if value < 1.0:
            failures.append(qid)
    if not values:
        return {
            "metric": key,
            "applicable": 0,
            "numerator": 0,
            "denominator": 0,
            "value": None,
            "target": target,
            "direction": direction,
            "meets_target": None,
            "failures": [],
        }
    aggregate = sum(values) / len(values)
    meets = aggregate >= target if direction == "min" else aggregate <= target
    result = {
        "metric": key,
        "applicable": len(values),
        "numerator": round(numerator, 6) if numerator_kind == "fraction_sum" else numerator,
        "denominator": denominator,
        "value": round(aggregate, 6),
        "target": target,
        "direction": direction,
        "meets_target": meets,
        "failures": failures,
    }
    return result


def _count_metric(
    specifications: dict[str, tuple[str, float]],
    key: str,
    numerator: int,
    denominator: int,
    failures: list[str],
) -> dict[str, Any]:
    direction, target = specifications[key]
    if denominator == 0:
        return {
            "metric": key,
            "applicable": 0,
            "numerator": 0,
            "denominator": 0,
            "value": None,
            "target": target,
            "direction": direction,
            "meets_target": None,
            "failures": [],
        }
    value = numerator / denominator
    meets = value >= target if direction == "min" else value <= target
    return {
        "metric": key,
        "applicable": denominator,
        "numerator": numerator,
        "denominator": denominator,
        "value": round(value, 6),
        "target": target,
        "direction": direction,
        "meets_target": meets,
        "failures": failures,
    }


def _count_only_metric(
    specifications: dict[str, tuple[str, float]],
    key: str,
    count: int,
    applicable: int,
    failures: list[str],
) -> dict[str, Any]:
    direction, target = specifications[key]
    if applicable == 0:
        return {
            "metric": key,
            "applicable": 0,
            "numerator": 0,
            "denominator": 0,
            "value": None,
            "target": target,
            "direction": direction,
            "meets_target": None,
            "failures": [],
        }
    meets = count <= target if direction == "max" else count >= target
    return {
        "metric": key,
        "applicable": applicable,
        "numerator": count,
        "denominator": applicable,
        "value": count,
        "target": target,
        "direction": direction,
        "meets_target": meets,
        "failures": failures,
    }


def _zero_candidate_metrics(total_evidence: int) -> dict[str, Any]:
    return {
        "hit_at_5": {"value": 0.0, "numerator": 0.0, "denominator": 1},
        "recall_at_12": {"value": 0.0, "numerator": 0, "denominator": total_evidence},
        "mrr_at_12": {"value": 0.0, "numerator": 0.0, "denominator": 1},
    }


def _zero_final_metric(total_evidence: int) -> dict[str, Any]:
    return {"value": 0.0, "numerator": 0, "denominator": total_evidence}


def _score_retrieval_question(
    question: dict[str, Any],
    record: dict[str, Any],
    source_lookup,
    *,
    group: str,
) -> dict[str, Any]:
    result: dict[str, Any] = {}
    evidence_items = question.get("standard_evidence", [])
    if not evidence_items:
        return result
    total_evidence = len(evidence_items)
    required = group == "course_rag" and record.get("status") == "COMPLETED"
    retrieval = record.get("retrieval")
    if retrieval is None:
        if not required:
            return result
        result.update(_zero_candidate_metrics(total_evidence))
        result["final_evidence_recall"] = _zero_final_metric(total_evidence)
        return result
    if not isinstance(retrieval, dict):
        raise ScoringError(f"{question['id']}: retrieval must be an object")

    if "candidates" in retrieval:
        candidates = retrieval.get("candidates")
        if not isinstance(candidates, list):
            raise ScoringError(f"{question['id']}: retrieval.candidates must be a list")
        ranked: list[tuple[int, dict[str, Any]]] = []
        seen_ranks: set[int] = set()
        for index, candidate in enumerate(candidates):
            if not isinstance(candidate, dict):
                raise ScoringError(f"{question['id']}: candidate[{index}] must be an object")
            rank = candidate.get("rank")
            if isinstance(rank, bool) or not isinstance(rank, int) or rank <= 0:
                raise ScoringError(f"{question['id']}: candidate rank must be a positive integer")
            if rank in seen_ranks:
                raise ScoringError(f"{question['id']}: duplicate candidate rank {rank}")
            seen_ranks.add(rank)
            ranked.append((rank, candidate))
        ranked.sort(key=lambda item: item[0])

        hit_ranks: list[int] = []
        covered_12: set[str] = set()
        for rank, candidate in ranked:
            hits = set(matched_evidence_ids(question, [candidate], source_lookup))
            if hits:
                hit_ranks.append(rank)
                if rank <= 12:
                    covered_12.update(hits)
        hit5 = 1.0 if any(rank <= 5 for rank in hit_ranks) else 0.0
        result["hit_at_5"] = {"value": hit5, "numerator": hit5, "denominator": 1}
        result["recall_at_12"] = {
            "value": len(covered_12) / total_evidence,
            "numerator": len(covered_12),
            "denominator": total_evidence,
        }
        first_12 = [rank for rank in hit_ranks if rank <= 12]
        mrr = 1.0 / min(first_12) if first_12 else 0.0
        result["mrr_at_12"] = {"value": mrr, "numerator": mrr, "denominator": 1}
    elif required:
        result.update(_zero_candidate_metrics(total_evidence))

    if "final_evidence" in retrieval:
        final_evidence = retrieval.get("final_evidence")
        if not isinstance(final_evidence, list):
            raise ScoringError(f"{question['id']}: retrieval.final_evidence must be a list")
        covered_final = set(matched_evidence_ids(question, final_evidence, source_lookup))
        result["final_evidence_recall"] = {
            "value": len(covered_final) / total_evidence,
            "numerator": len(covered_final),
            "denominator": total_evidence,
        }
    elif required:
        result["final_evidence_recall"] = _zero_final_metric(total_evidence)
    return result


def _validate_citations(record: dict[str, Any], qid: str) -> list[dict[str, Any]]:
    citations = record.get("citations", [])
    if not isinstance(citations, list):
        raise ScoringError(f"{qid}: citations must be a list")
    for index, citation in enumerate(citations):
        if not isinstance(citation, dict):
            raise ScoringError(f"{qid}: citations[{index}] must be an object")
        for flag in ("structural_valid", "location_verified", "fabricated"):
            if not isinstance(citation.get(flag), bool):
                raise ScoringError(f"{qid}: citations[{index}].{flag} must be boolean")
    return citations


def _validate_reviews(
    dataset: Dataset,
    reviews: list[dict[str, Any]],
    *,
    run_records: dict[str, dict[str, Any]],
    split: str,
    group: str,
) -> tuple[dict[str, dict[str, Any]], list[dict[str, Any]]]:
    by_q: dict[str, dict[str, Any]] = {}
    by_question: dict[str, list[dict[str, Any]]] = defaultdict(list)
    seen_pairs: set[tuple[str, str]] = set()
    questions = {q["id"]: q for q in dataset.questions}
    for index, review in enumerate(reviews):
        where = f"reviews[{index}]"
        if not isinstance(review, dict):
            raise ScoringError(f"{where}: must be an object")
        qid = review.get("question_id")
        if qid not in questions:
            raise ScoringError(f"{where}: unknown question_id {qid!r}")
        if qid not in run_records:
            raise ScoringError(f"{where}: review question {qid} is not in current run bundle")
        review_group = review.get("group")
        if review_group != group:
            raise ScoringError(
                f"{where}: review group {review_group!r} does not match scoring group {group!r}"
            )
        review_split = review.get("split")
        if review_split != split:
            raise ScoringError(
                f"{where}: review split {review_split!r} does not match run split {split!r}"
            )
        expected_run_id = run_records[qid].get("run_id")
        if not isinstance(expected_run_id, str) or not expected_run_id.strip():
            raise ScoringError(f"{where}: run {qid} requires a non-empty run_id for review binding")
        review_run_id = review.get("run_id")
        if not isinstance(review_run_id, str) or not review_run_id.strip():
            raise ScoringError(f"{where}: review run_id is required")
        if review_run_id != expected_run_id:
            raise ScoringError(
                f"{where}: review run_id {review_run_id!r} does not match "
                f"run {expected_run_id!r}"
            )
        reviewer = review.get("reviewer")
        if not isinstance(reviewer, str) or not reviewer.strip():
            raise ScoringError(f"{where}: reviewer is required")
        reviewer = reviewer.strip()
        role = review.get("role")
        if role not in {"primary", "secondary"}:
            raise ScoringError(f"{where}: role must be primary or secondary")
        pair = (qid, reviewer)
        if pair in seen_pairs:
            raise ScoringError(f"{where}: duplicate review by reviewer {reviewer} for {qid}")
        seen_pairs.add(pair)
        qtype = questions[qid]["type"]
        for field in ("correctness", "relevance", "completeness"):
            value = review.get(field)
            if qtype == "no_evidence":
                if value is not None:
                    raise ScoringError(f"{where}: {field} must be null for no_evidence questions")
            elif isinstance(value, bool) or not isinstance(value, int) or value not in (0, 1, 2):
                raise ScoringError(f"{where}: {field} must be 0, 1 or 2")
        supported = _int_count(review.get("supported_claims"), f"{where}.supported_claims")
        total = _int_count(review.get("total_claims"), f"{where}.total_claims")
        supported_citations = _int_count(
            review.get("supported_citations"), f"{where}.supported_citations"
        )
        reviewed_citations = _int_count(
            review.get("reviewed_citations"), f"{where}.reviewed_citations"
        )
        if supported > total:
            raise ScoringError(f"{where}: supported_claims cannot exceed total_claims")
        if supported_citations > reviewed_citations:
            raise ScoringError(f"{where}: supported_citations cannot exceed reviewed_citations")
        notes = review.get("notes", "")
        if not isinstance(notes, str):
            raise ScoringError(f"{where}: notes must be a string")
        normalized = dict(review)
        normalized["reviewer"] = reviewer
        normalized["notes"] = notes
        by_question[qid].append(normalized)
    for qid, items in by_question.items():
        primaries = [item for item in items if item["role"] == "primary"]
        if len(primaries) > 1:
            raise ScoringError(f"{qid}: multiple primary reviews")
        if not primaries:
            raise ScoringError(f"{qid}: secondary review requires a primary review")
        by_q[qid] = primaries[0]
    return by_q, [item for items in by_question.values() for item in items]


def _review_summary(
    primaries: dict[str, dict[str, Any]],
    all_reviews: list[dict[str, Any]],
) -> dict[str, Any]:
    score_sums = {"correctness": 0, "relevance": 0, "completeness": 0}
    score_counts = {"correctness": 0, "relevance": 0, "completeness": 0}
    supported_claims = 0
    total_claims = 0
    supported_citations = 0
    reviewed_citations = 0
    for qid, review in primaries.items():
        for field in ("correctness", "relevance", "completeness"):
            value = review.get(field)
            if value is not None:
                score_sums[field] += value
                score_counts[field] += 1
        supported_claims += review["supported_claims"]
        total_claims += review["total_claims"]
        supported_citations += review["supported_citations"]
        reviewed_citations += review["reviewed_citations"]

    def average_metric(key: str) -> dict[str, Any]:
        direction, target = ANSWER_TARGETS[key]
        count = score_counts[key]
        if count == 0:
            return {
                "metric": key,
                "applicable": 0,
                "numerator": 0,
                "denominator": 0,
                "value": None,
                "target": target,
                "direction": direction,
                "meets_target": None,
                "failures": [],
            }
        value = score_sums[key] / count
        return {
            "metric": key,
            "applicable": count,
            "numerator": score_sums[key],
            "denominator": count,
            "value": round(value, 6),
            "target": target,
            "direction": direction,
            "meets_target": value >= target,
            "failures": [],
        }

    def ratio_metric(key: str, numerator: int, denominator: int) -> dict[str, Any]:
        direction, target = ANSWER_TARGETS[key]
        if denominator == 0:
            return {
                "metric": key,
                "applicable": 0,
                "numerator": 0,
                "denominator": 0,
                "value": None,
                "target": target,
                "direction": direction,
                "meets_target": None,
                "failures": [],
            }
        value = numerator / denominator
        meets = value >= target if direction == "min" else value <= target
        return {
            "metric": key,
            "applicable": denominator,
            "numerator": numerator,
            "denominator": denominator,
            "value": round(value, 6),
            "target": target,
            "direction": direction,
            "meets_target": meets,
            "failures": [],
        }

    secondaries_by_q: dict[str, list[dict[str, Any]]] = defaultdict(list)
    for review in all_reviews:
        if review["role"] == "secondary":
            secondaries_by_q[review["question_id"]].append(review)
    double_reviewed = 0
    disagreements: list[dict[str, Any]] = []
    for qid, secondaries in sorted(secondaries_by_q.items()):
        primary = primaries.get(qid)
        if primary is None:
            continue
        double_reviewed += 1
        for secondary in secondaries:
            differing = [
                field
                for field in (
                    "correctness",
                    "relevance",
                    "completeness",
                    "supported_claims",
                    "total_claims",
                    "supported_citations",
                    "reviewed_citations",
                )
                if primary.get(field) != secondary.get(field)
            ]
            if differing:
                disagreements.append(
                    {
                        "question_id": qid,
                        "primary_reviewer": primary["reviewer"],
                        "secondary_reviewer": secondary["reviewer"],
                        "fields": differing,
                    }
                )
    primary_count = len(primaries)
    return {
        "reviewed_answers": primary_count,
        "double_reviewed": double_reviewed,
        "double_review_ratio": round(double_reviewed / primary_count, 6) if primary_count else None,
        "disagreements": disagreements,
        "metrics": {
            "correctness": average_metric("correctness"),
            "relevance": average_metric("relevance"),
            "completeness": average_metric("completeness"),
            "answer_faithfulness": ratio_metric(
                "answer_faithfulness", supported_claims, total_claims
            ),
            "citation_content_support": ratio_metric(
                "citation_content_support", supported_citations, reviewed_citations
            ),
        },
    }


def score_runs(
    dataset: Dataset,
    runs: list[dict[str, Any]],
    reviews: list[dict[str, Any]] | None = None,
    *,
    split: str | None = None,
    group: str = "course_rag",
) -> dict[str, Any]:
    if group not in {"course_rag", "plain_model"}:
        raise ScoringError(f"unsupported group {group!r}")
    if not isinstance(runs, list):
        raise ScoringError("runs must be a list")
    questions = {q["id"]: q for q in dataset.questions}
    by_qid: dict[str, dict[str, Any]] = {}
    splits_seen: set[str] = set()
    for index, record in enumerate(runs):
        where = f"runs[{index}]"
        if not isinstance(record, dict):
            raise ScoringError(f"{where}: must be an object")
        qid = record.get("question_id")
        if qid not in questions:
            raise ScoringError(f"{where}: unknown question_id {qid!r}")
        if qid in by_qid:
            raise ScoringError(f"{where}: duplicate run for {qid}")
        status = record.get("status")
        if status != "COMPLETED" and status not in TECHNICAL_STATUSES:
            raise ScoringError(f"{where}: status must be COMPLETED or a technical terminal status")
        result = record.get("business_result")
        if status == "COMPLETED":
            if result not in BUSINESS_RESULTS:
                raise ScoringError(f"{where}: COMPLETED run requires a valid business_result")
        elif result is not None and result not in BUSINESS_RESULTS:
            raise ScoringError(f"{where}: invalid business_result for technical run")
        by_qid[qid] = record
        splits_seen.add(dataset.split_for(questions[qid]))
    if not by_qid:
        raise ScoringError("at least one run record is required")
    if len(splits_seen) != 1:
        raise ScoringError(f"run bundle mixes splits: {sorted(splits_seen)}")
    inferred_split = next(iter(splits_seen))
    if split is not None and split != inferred_split:
        raise ScoringError(f"run bundle belongs to {inferred_split}, not {split}")
    split = inferred_split
    expected_ids = [q["id"] for q in dataset.questions if dataset.split_for(q) == split]
    unrun = sorted(set(expected_ids) - set(by_qid))

    source_lookup = dataset.source_text
    completed = [r for r in by_qid.values() if r["status"] == "COMPLETED"]
    technical = [r for r in by_qid.values() if r["status"] in TECHNICAL_STATUSES]
    per_question: dict[str, dict[str, Any]] = {}
    for qid, record in sorted(by_qid.items()):
        question = questions[qid]
        pq: dict[str, Any] = {
            "status": record["status"],
            "business_result": record.get("business_result"),
        }
        pq.update(_score_retrieval_question(question, record, source_lookup, group=group))
        if record["status"] == "COMPLETED":
            citations = _validate_citations(record, qid)
            answer = record.get("answer", {})
            if not isinstance(answer, dict):
                raise ScoringError(f"{qid}: answer must be an object")
            is_substantive = answer.get("is_substantive")
            if not isinstance(is_substantive, bool):
                raise ScoringError(f"{qid}: answer.is_substantive must be boolean")
            pq["_citations"] = citations
            pq["_answer"] = answer
        per_question[qid] = pq

    retrieval_metrics = {
        key: _percentile_metric(
            RETRIEVAL_TARGETS,
            per_question,
            key,
            numerator_kind="fraction_sum" if key == "mrr_at_12" else "count",
        )
        for key in RETRIEVAL_TARGETS
    }

    citation_total = 0
    citation_struct_ok = 0
    citation_location_ok = 0
    fabricated = 0
    citation_failures: list[str] = []
    citation_location_failures: list[str] = []
    fabricated_failures: list[str] = []
    substantive_total = 0
    substantive_with_citation = 0
    citation_substantive_failures: list[str] = []
    for qid, pq in sorted(per_question.items()):
        citations = pq.pop("_citations", None)
        answer = pq.pop("_answer", None)
        if citations is None or answer is None:
            continue
        citation_total += len(citations)
        for citation in citations:
            if citation["structural_valid"]:
                citation_struct_ok += 1
            elif qid not in citation_failures:
                citation_failures.append(qid)
            if citation["location_verified"]:
                citation_location_ok += 1
            elif qid not in citation_location_failures:
                citation_location_failures.append(qid)
            if citation["fabricated"]:
                fabricated += 1
                if qid not in fabricated_failures:
                    fabricated_failures.append(qid)
        if answer["is_substantive"]:
            substantive_total += 1
            if any(c["structural_valid"] and not c["fabricated"] for c in citations):
                substantive_with_citation += 1
            else:
                citation_substantive_failures.append(qid)

    answer_metrics: dict[str, dict[str, Any]] = {
        "citation_structure_validity": _count_metric(
            ANSWER_TARGETS, "citation_structure_validity", citation_struct_ok, citation_total, citation_failures
        ),
        "citation_location_accuracy": _count_metric(
            ANSWER_TARGETS,
            "citation_location_accuracy",
            citation_location_ok,
            citation_total,
            citation_location_failures,
        ),
        "substantive_answer_citation_rate": _count_metric(
            ANSWER_TARGETS,
            "substantive_answer_citation_rate",
            substantive_with_citation,
            substantive_total,
            citation_substantive_failures,
        ),
        "fabricated_citations": _count_only_metric(
            ANSWER_TARGETS, "fabricated_citations", fabricated, citation_total, fabricated_failures
        ),
    }

    no_ev_correct = 0
    no_ev_total = 0
    no_ev_failures: list[str] = []
    wrong_refusals = 0
    answerable_total = 0
    wrong_refusal_failures: list[str] = []
    partial_correct = 0
    partial_total = 0
    partial_failures: list[str] = []
    unavailable = 0
    unavailable_failures: list[str] = []
    fault_misclassified: list[str] = []
    for qid, record in sorted(by_qid.items()):
        question = questions[qid]
        qtype = question["type"]
        if record["status"] == "COMPLETED":
            result = record["business_result"]
            is_unavailable = result in UNAVAILABLE_RESULTS
            if is_unavailable:
                unavailable += 1
                unavailable_failures.append(qid)
            if qtype == "no_evidence":
                no_ev_total += 1
                if result == "INSUFFICIENT_EVIDENCE":
                    no_ev_correct += 1
                else:
                    no_ev_failures.append(qid)
            elif qtype == "partial_evidence":
                partial_total += 1
                answer = record.get("answer", {})
                if (
                    result == "PARTIALLY_ANSWERED"
                    and any(
                        c["structural_valid"] and not c["fabricated"]
                        for c in record.get("citations", [])
                    )
                    and answer.get("discloses_evidence_gap") is True
                ):
                    partial_correct += 1
                else:
                    partial_failures.append(qid)
                if not is_unavailable:
                    answerable_total += 1
                    if result in REFUSAL_RESULTS:
                        wrong_refusals += 1
                        wrong_refusal_failures.append(qid)
            else:
                if not is_unavailable:
                    answerable_total += 1
                    if result in REFUSAL_RESULTS:
                        wrong_refusals += 1
                        wrong_refusal_failures.append(qid)
        else:
            if record.get("business_result") == "INSUFFICIENT_EVIDENCE" or record.get(
                "reported_as_insufficient_evidence"
            ) is True:
                fault_misclassified.append(qid)
    answer_metrics["no_evidence_correct_refusal_rate"] = _count_metric(
        ANSWER_TARGETS,
        "no_evidence_correct_refusal_rate",
        no_ev_correct,
        no_ev_total,
        no_ev_failures,
    )
    answer_metrics["wrong_refusal_rate"] = _count_metric(
        ANSWER_TARGETS, "wrong_refusal_rate", wrong_refusals, answerable_total, wrong_refusal_failures
    )
    answer_metrics["partial_evidence_correct_rate"] = _count_metric(
        ANSWER_TARGETS,
        "partial_evidence_correct_rate",
        partial_correct,
        partial_total,
        partial_failures,
    )
    answer_metrics["business_unavailable_rate"] = _count_metric(
        ANSWER_TARGETS,
        "business_unavailable_rate",
        unavailable,
        len(completed),
        unavailable_failures,
    )
    answer_metrics["fault_misclassified_as_refusal"] = _count_only_metric(
        ANSWER_TARGETS,
        "fault_misclassified_as_refusal",
        len(fault_misclassified),
        len(technical),
        fault_misclassified,
    )

    if reviews is not None:
        primaries, all_reviews = _validate_reviews(
            dataset, reviews, run_records=by_qid, split=split, group=group
        )
    else:
        primaries, all_reviews = {}, []
    review_result = _review_summary(primaries, all_reviews)
    for key, metric in review_result["metrics"].items():
        answer_metrics[key] = metric

    observations_checked = 0
    unmatched_observations = 0
    unmatched_question_ids: set[str] = set()
    for qid, record in sorted(by_qid.items()):
        retrieval = record.get("retrieval")
        if not isinstance(retrieval, dict):
            continue
        observations: list[dict[str, Any]] = []
        for key in ("candidates", "final_evidence"):
            values = retrieval.get(key)
            if isinstance(values, list):
                observations.extend(item for item in values if isinstance(item, dict))
        if not observations:
            continue
        checked, unmatched = observation_diagnostics(observations, source_lookup)
        observations_checked += checked
        unmatched_observations += len(unmatched)
        if unmatched:
            unmatched_question_ids.add(qid)

    return {
        "dataset_id": dataset.manifest.get("dataset_id"),
        "split": split,
        "group": group,
        "run_counts": {
            "expected": len(expected_ids),
            "attempted": len(by_qid),
            "completed": len(completed),
            "technical": len(technical),
            "unrun": unrun,
        },
        "retrieval": retrieval_metrics,
        "retrieval_diagnostics": {
            "observations_checked": observations_checked,
            "unmatched_observations": unmatched_observations,
            "unmatched_question_ids": sorted(unmatched_question_ids),
        },
        "answer": answer_metrics,
        "review": review_result,
        "per_question": {
            qid: {k: v for k, v in pq.items() if not k.startswith("_")}
            for qid, pq in sorted(per_question.items())
        },
    }


def compare_reports(reports: list[dict[str, Any]]) -> dict[str, Any]:
    """Build a compact side-by-side view without dropping the original report data."""
    rows: list[dict[str, Any]] = []
    for report in reports:
        label = report.get("label") or report.get("group") or "run"
        metrics: dict[str, Any] = {}
        for section in ("retrieval", "answer"):
            for key, value in report.get(section, {}).items():
                metrics[key] = value.get("value") if isinstance(value, dict) else None
        rows.append(
            {
                "label": label,
                "split": report.get("split"),
                "run_counts": report.get("run_counts"),
                "metrics": metrics,
            }
        )
    return {"compared_reports": len(rows), "rows": rows}
