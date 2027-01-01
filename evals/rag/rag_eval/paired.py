"""J02 v2: deterministic paired audit sample and independent judge validation."""
import hashlib
import json
from collections import defaultdict

TYPES = ("single_fact", "concept_explain", "multi_evidence", "applied_table_code",
         "multi_turn", "partial_evidence", "conflict_version", "no_evidence")
SEED = "157-J02-v2"
REFUSAL = ("正常作答", "合理拒答", "错误拒答", "应拒未拒", "部分回答合理", "部分回答不当", "业务不可用")
DIMS = ("correctness", "relevance", "completeness")


def digest(value):
    raw = json.dumps(value, sort_keys=True, ensure_ascii=False, separators=(",", ":"))
    return hashlib.sha256(raw.encode()).hexdigest()


def sample(rows):
    """Pair by the fixed question, before reading any machine scores or mapping."""
    groups = defaultdict(list)
    for r in rows:
        groups[r["question"]].append(r)
    if len(groups) != 80 or len({r["label"] for r in rows}) != 160:
        raise ValueError("expected 80 pairs and 160 labels")
    strata = {t: [] for t in TYPES}
    for question, pair in groups.items():
        if len(pair) != 2 or any(pair[0][k] != pair[1][k] for k in (
                "type", "prior_turns", "reference_answer", "required_points",
                "forbidden_content", "grading_notes")):
            raise ValueError("unmatched pair")
        if all(r["status"] == "COMPLETED" for r in pair):
            strata[pair[0]["type"]].append(question)
    selected = []
    for kind, questions in strata.items():
        if len(questions) < 2:
            raise ValueError(f"not enough complete pairs: {kind}")
        for q in sorted(questions, key=lambda s: digest([SEED, kind, s]))[:2]:
            selected.extend(groups[q])
    selected.sort(key=lambda r: digest([SEED, "order", r["label"]]))
    return selected, {k: len(v) for k, v in strata.items()}


def validate_judgment(row, obj):
    if row["status"] != "COMPLETED" or not isinstance(obj, dict):
        raise ValueError("invalid judgment")
    for k in DIMS:
        if k not in obj or (obj[k] is not None if row["type"] == "no_evidence"
                            else type(obj[k]) is not int or not 0 <= obj[k] <= 2):
            raise ValueError(k)
    if obj.get("refusal") not in REFUSAL:
        raise ValueError("refusal")
    if not isinstance(obj.get("reason"), str) or not obj["reason"].strip():
        raise ValueError("reason")
    for k in ("claims", "citations"):
        if not isinstance(obj.get(k), list) or any(type(v) is not int or v not in (0, 1) for v in obj[k]):
            raise ValueError(k)
    if len(obj["citations"]) != len(row["citations"]):
        raise ValueError("citation count")
    if not row["evidence"] and any(obj["claims"]):
        raise ValueError("no evidence")
    return dict(label=row["label"], source="machine", **{k: obj[k] for k in DIMS},
                supported_claims=sum(obj["claims"]), total_claims=len(obj["claims"]),
                supported_citations=sum(obj["citations"]), reviewed_citations=len(obj["citations"]),
                refusal=obj["refusal"], notes=obj["reason"])
