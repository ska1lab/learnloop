"""Validate a human J02 paired export without consulting machine scores or group keys."""
from collections import Counter
from datetime import datetime
from .paired import DIMS, REFUSAL


def check(condition, message):
    if not condition:
        raise ValueError(message)


def check_score(row, score):
    label = row["label"]
    check(score["label"] == label and score["refusal"] in REFUSAL, label)
    for dim in DIMS:
        value = score[dim]
        valid = value is None if row["type"] == "no_evidence" else type(value) is int and 0 <= value <= 2
        check(valid, f"{label} {dim}")
    for num, den in (("supported_claims", "total_claims"), ("supported_citations", "reviewed_citations")):
        a, b = score[num], score[den]
        check(type(a) is int and type(b) is int and 0 <= a <= b, f"{label} {num}/{den}")
    check(score["reviewed_citations"] == len(row["citations"]), f"{label} citation count")
    check(row["evidence"] or score["supported_claims"] == 0, f"{label} missing evidence")


def human_scores(data, export):
    check(export["fingerprint"] == data["fingerprint"] and export["sample_sha256"] == data["sample"],
          "packet or sample mismatch")
    check(export["source"] == "human" and export["mode"] == "blind" and export["complete"] is True,
          "not a complete blind human review")
    check(export["reviewer"] == data["reviewer"] and export["role"] == "primary", "reviewer mismatch")
    rows = {row["label"]: row for row in data["rows"]}
    records = export["records"]
    check(len(records) == len(rows) == 32 and {r["id"] for r in records} == set(rows), "coverage")
    scores = {}
    for rec in records:
        label, score = rec["id"], rec["score"]
        check(datetime.fromisoformat(rec["at"]).utcoffset() is not None, label)
        check(rec["status"] == "done" and score["status"] == rows[label]["status"] == "COMPLETED", label)
        check(score["reviewer"] == data["reviewer"] and score["role"] == "primary", label)
        check_score(rows[label], score)
        scores[label] = score
    return scores


def agreement(pairs, ordinal=False):
    valid = [(a, b) for a, b in pairs if a is not None and b is not None]
    n = len(valid)
    same = sum(a == b for a, b in valid)
    result = dict(n=n, exact=same, rate=same/n if n else None)
    if ordinal:
        # The common scale factor 1/2 cancels in the ratio of weighted disagreements.
        observed = sum(abs(a-b) for a, b in valid)
        expected = sum(abs(a-b) for a, _ in valid for _, b in valid)
        table = Counter(valid)
        result.update(kappa=1-n*observed/expected if expected else None,
                      human_by_machine=[[table[i,j] for j in range(3)] for i in range(3)])
    return result
