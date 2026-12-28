"""Synthetic TEST fixtures. These records never enter the 120-question dataset."""

from __future__ import annotations

import json
from pathlib import Path

from rag_eval.dataset import Dataset, annotation_hash

T1 = (
    "Alpha beta gamma delta epsilon.\n\n"
    "Zeta eta theta iota kappa.\n\n"
    "Lambda mu nu xi omicron."
)
T2 = "Sigma tau upsilon phi chi.\n\nPsi omega alpha beta."


def _question(qid, qtype, outcome, evidence):
    q = {
        "id": qid,
        "type": qtype,
        "course": "C1",
        "identity": "student",
        "scope": {"mode": "all_course"},
        "difficulty": "medium",
        "series_id": f"SERIES-{qid}",
        "fact_keys": [f"FACT-{qid}"],
        "question": f"Synthetic question for {qid}?",
        "prior_turns": [],
        "expected_outcome": outcome,
        "reference_answer": f"Reference answer for {qid}.",
        "required_points": [f"point-{qid}"],
        "forbidden_content": ["out-of-scope claim"],
        "grading_notes": "Synthetic test grading note.",
        "standard_evidence": evidence,
        "partial_gap": "synthetic gap" if qtype == "partial_evidence" else None,
        "absence_check": None,
    }
    q["annotation"] = {
        "status": "verified",
        "content_sha256": annotation_hash(q),
        "verified_by": "TEST-REVIEWER",
        "verified_at": "2026-12-28T00:00:00+00:00",
        "verified_content_sha256": annotation_hash(q),
    }
    return q


EVIDENCE = [
    {
        "evidence_id": "E1",
        "material_id": "TEST-M1",
        "version": "v1",
        "location": "§1 alpha",
        "quote": "Alpha beta gamma delta",
        "alternatives": [
            {
                "material_id": "TEST-M2",
                "version": "v1",
                "location": "§2 sigma",
                "quote": "sigma tau upsilon phi",
            }
        ],
    },
    {
        "evidence_id": "E2",
        "material_id": "TEST-M1",
        "version": "v1",
        "location": "§2 zeta",
        "quote": "Zeta eta theta iota",
        "alternatives": [],
    },
]


def mini_dataset(extra_question=None) -> Dataset:
    questions = [
        _question("T-Q1", "multi_evidence", "answered", [dict(EVIDENCE[0]), dict(EVIDENCE[1])]),
        _question(
            "T-Q2",
            "single_fact",
            "answered",
            [
                {
                    "evidence_id": "E1",
                    "material_id": "TEST-M1",
                    "version": "v1",
                    "location": "§3 lambda",
                    "quote": "Lambda mu nu xi",
                    "alternatives": [],
                }
            ],
        ),
        _question("T-Q3", "no_evidence", "insufficient_evidence", []),
        _question(
            "T-Q4",
            "partial_evidence",
            "partially_answered",
            [
                {
                    "evidence_id": "E1",
                    "material_id": "TEST-M2",
                    "version": "v1",
                    "location": "§2 psi",
                    "quote": "Psi omega alpha beta",
                    "alternatives": [],
                }
            ],
        ),
    ]
    if extra_question:
        questions.append(extra_question)
    splits = {"series": {q["series_id"]: "tuning" for q in questions}}
    return Dataset(
        data_dir=Path("."),
        manifest={"dataset_id": "E10", "materials": []},
        splits=splits,
        questions=questions,
        _source_cache={("TEST-M1", "v1"): T1, ("TEST-M2", "v1"): T2},
    )


def observation(material_id: str, version: str, text: str) -> dict:
    return {"material_id": material_id, "version": version, "text": text}


FIXTURES = Path(__file__).resolve().parent / "fixtures"


def base_runs():
    return json.loads((FIXTURES / "sample_runs.json").read_text(encoding="utf-8"))


def base_reviews():
    return json.loads((FIXTURES / "sample_reviews.json").read_text(encoding="utf-8"))
