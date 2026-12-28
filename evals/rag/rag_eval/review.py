"""Blind review packets and parameter-freeze snapshots."""

from __future__ import annotations

import copy
import json
import random
from pathlib import Path
from typing import Any

from .dataset import Dataset, DatasetError, dataset_fingerprint
from .scoring import ScoringError

PACKET_FIELDS = (
    "label",
    "question",
    "course",
    "identity",
    "scope",
    "prior_turns",
    "reference_answer",
    "required_points",
    "forbidden_content",
    "grading_notes",
    "candidate_answer",
    "citations",
    "reviewer",
    "role",
    "correctness",
    "relevance",
    "completeness",
    "supported_claims",
    "total_claims",
    "supported_citations",
    "reviewed_citations",
    "notes",
)


def make_review_packet(
    dataset: Dataset,
    runs: list[dict[str, Any]],
    *,
    seed: int,
    group: str = "course_rag",
) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    """Create blinded scoring rows and a separate label-to-run mapping."""
    if group not in {"course_rag", "plain_model"}:
        raise ScoringError(f"unsupported group {group!r}")
    questions = {q["id"]: q for q in dataset.questions}
    candidates: list[dict[str, Any]] = []
    seen_qids: set[str] = set()
    splits_seen: set[str] = set()
    for record in runs:
        if not isinstance(record, dict):
            raise ScoringError("run record must be an object")
        qid = record.get("question_id")
        if qid not in questions:
            raise ScoringError(f"unknown question_id {qid!r}")
        if qid in seen_qids:
            raise ScoringError(f"duplicate run for {qid}")
        seen_qids.add(qid)
        run_id = record.get("run_id")
        if not isinstance(run_id, str) or not run_id.strip():
            raise ScoringError(f"{qid}: run_id is required for review packet")
        splits_seen.add(dataset.split_for(questions[qid]))
        if record.get("status") != "COMPLETED":
            continue
        answer = record.get("answer")
        if not isinstance(answer, dict) or not isinstance(answer.get("text"), str):
            raise ScoringError(f"{qid}: review packet requires completed answer.text")
        candidates.append(record)
    if len(splits_seen) != 1:
        raise ScoringError(f"review packet requires a single split, got {sorted(splits_seen)}")
    rng = random.Random(seed)
    rng.shuffle(candidates)
    packet: list[dict[str, Any]] = []
    mapping: list[dict[str, Any]] = []
    for index, record in enumerate(candidates, start=1):
        label = f"P-{index:03d}"
        qid = record["question_id"]
        question = questions[qid]
        citations = record.get("citations", [])
        if not isinstance(citations, list):
            raise ScoringError(f"{qid}: citations must be a list")
        packet.append(
            {
                "label": label,
                "question": question["question"],
                "course": question["course"],
                "identity": question["identity"],
                "scope": question["scope"],
                "prior_turns": copy.deepcopy(question.get("prior_turns", [])),
                "reference_answer": question["reference_answer"],
                "required_points": question["required_points"],
                "forbidden_content": question["forbidden_content"],
                "grading_notes": question["grading_notes"],
                "candidate_answer": record["answer"]["text"],
                "citations": [
                    {
                        "citation_id": citation.get("citation_id"),
                        "structural_valid": citation.get("structural_valid"),
                        "location_verified": citation.get("location_verified"),
                    }
                    for citation in citations
                    if isinstance(citation, dict)
                ],
                "reviewer": None,
                "role": None,
                "correctness": None,
                "relevance": None,
                "completeness": None,
                "supported_claims": None,
                "total_claims": None,
                "supported_citations": None,
                "reviewed_citations": None,
                "notes": "",
            }
        )
        mapping.append(
            {
                "label": label,
                "question_id": qid,
                "group": group,
                "split": dataset.split_for(question),
                "run_id": record.get("run_id"),
            }
        )
    return packet, mapping


def ingest_reviews(
    packet: list[dict[str, Any]],
    mapping: list[dict[str, Any]],
) -> list[dict[str, Any]]:
    """Resolve packet labels to question ids after a reviewer fills the sheet."""
    by_label: dict[str, dict[str, Any]] = {}
    for row in packet:
        label = row.get("label")
        if not isinstance(label, str) or label in by_label:
            raise ScoringError("packet labels must be unique strings")
        by_label[label] = row
    resolved: list[dict[str, Any]] = []
    seen_labels: set[str] = set()
    for entry in mapping:
        if not isinstance(entry, dict):
            raise ScoringError("mapping entries must be objects")
        label = entry.get("label")
        qid = entry.get("question_id")
        if label in seen_labels:
            raise ScoringError(f"duplicate mapping label {label!r}")
        seen_labels.add(label)
        if label not in by_label:
            raise ScoringError(f"mapping label {label!r} missing from packet")
        if not isinstance(qid, str) or not qid:
            raise ScoringError(f"mapping label {label!r} requires question_id")
        group = entry.get("group")
        if group not in {"course_rag", "plain_model"}:
            raise ScoringError(f"mapping label {label!r} has invalid group {group!r}")
        split = entry.get("split")
        if split not in {"tuning", "test"}:
            raise ScoringError(f"mapping label {label!r} has invalid split {split!r}")
        run_id = entry.get("run_id")
        if not isinstance(run_id, str) or not run_id.strip():
            raise ScoringError(f"mapping label {label!r} requires a non-empty run_id")
        row = by_label[label]
        reviewer = row.get("reviewer")
        if not isinstance(reviewer, str) or not reviewer.strip():
            raise ScoringError(f"{label}: reviewer is required")
        role = row.get("role")
        if role not in {"primary", "secondary"}:
            raise ScoringError(f"{label}: role must be primary or secondary")
        review = {
            "question_id": qid,
            "run_id": run_id,
            "group": group,
            "split": split,
            "reviewer": reviewer.strip(),
            "role": role,
            "correctness": row.get("correctness"),
            "relevance": row.get("relevance"),
            "completeness": row.get("completeness"),
            "supported_claims": row.get("supported_claims"),
            "total_claims": row.get("total_claims"),
            "supported_citations": row.get("supported_citations"),
            "reviewed_citations": row.get("reviewed_citations"),
            "notes": row.get("notes", ""),
        }
        resolved.append(review)
    missing = set(by_label) - seen_labels
    if missing:
        raise ScoringError(f"packet labels missing from mapping: {sorted(missing)}")
    return resolved


def _core_snapshot(dataset: Dataset, parameters: dict[str, Any]) -> dict[str, Any]:
    return {
        "schema_version": 1,
        "dataset_id": dataset.manifest.get("dataset_id"),
        "dataset_fingerprint": dataset_fingerprint(dataset.data_dir),
        "split": "tuning",
        "parameters": parameters,
    }


def freeze_parameters(
    dataset: Dataset,
    parameters: dict[str, Any],
    output_path: str | Path,
) -> dict[str, Any]:
    """Write an idempotent freeze record; different parameters are rejected."""
    if not isinstance(parameters, dict) or not parameters:
        raise DatasetError("parameters must be a non-empty object")
    snapshot = _core_snapshot(dataset, parameters)
    path = Path(output_path)
    if path.exists():
        existing = json.loads(path.read_text(encoding="utf-8"))
        if not isinstance(existing, dict) or {
            key: existing.get(key) for key in snapshot
        } != snapshot:
            raise DatasetError("refusing to overwrite a frozen snapshot with different content")
        return existing
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(snapshot, ensure_ascii=False, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    return snapshot


def verify_freeze(dataset: Dataset, freeze_path: str | Path) -> dict[str, Any]:
    path = Path(freeze_path)
    if not path.is_file():
        raise DatasetError(f"freeze snapshot not found: {path}")
    snapshot = json.loads(path.read_text(encoding="utf-8"))
    expected = {
        "schema_version": 1,
        "dataset_id": dataset.manifest.get("dataset_id"),
        "dataset_fingerprint": dataset_fingerprint(dataset.data_dir),
        "split": "tuning",
    }
    for key, value in expected.items():
        if snapshot.get(key) != value:
            raise DatasetError(f"freeze snapshot mismatch for {key}")
    if not isinstance(snapshot.get("parameters"), dict) or not snapshot["parameters"]:
        raise DatasetError("freeze snapshot parameters are missing")
    return snapshot
