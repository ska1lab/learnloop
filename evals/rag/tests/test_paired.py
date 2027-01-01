import unittest
from collections import Counter

from rag_eval.paired import TYPES, sample, validate_judgment


def packet():
    return [dict(label=f"BLIND-{i:03}", question=str((i-1)//2), type=TYPES[((i-1)//2)%8],
                 prior_turns=[], reference_answer="ref", required_points=[], forbidden_content=[],
                 grading_notes="test", status="COMPLETED") for i in range(1, 161)]


class PairedTest(unittest.TestCase):
    def test_stratified_and_stable(self):
        rows = packet()
        rows[0]["status"] = "FAILED"
        picked, strata = sample(rows)
        self.assertEqual(sum(strata.values()), 79)
        self.assertEqual(Counter(r["type"] for r in picked), {t: 4 for t in TYPES})
        self.assertEqual(set(Counter(r["question"] for r in picked).values()), {2})
        self.assertFalse(any(r["question"] == "0" for r in picked))
        self.assertEqual(sample(rows[::-1])[0], picked)

    def test_reject_unpaired_or_insufficient(self):
        rows = packet()
        rows[0]["type"] = TYPES[1]
        with self.assertRaises(ValueError):
            sample(rows)
        rows = packet()
        for r in rows:
            if r["type"] == TYPES[3]:
                r["status"] = "FAILED"
        with self.assertRaises(ValueError):
            sample(rows)

    def test_judge_fields(self):
        r = dict(packet()[0], citations=[], evidence=[])
        obj = dict(correctness=2, relevance=1, completeness=0, claims=[0], citations=[],
                   refusal="正常作答", reason="test")
        self.assertEqual(validate_judgment(r, obj)["total_claims"], 1)
        for change in (dict(claims=[1]), dict(correctness=True), dict(relevance=-1),
                       dict(citations=[0]), dict(reason=""), dict(refusal="x")):
            with self.assertRaises(ValueError):
                validate_judgment(r, dict(obj, **change))
        r["type"] = "no_evidence"
        with self.assertRaises(ValueError):
            validate_judgment(r, obj)
        obj.update(correctness=None, relevance=None, completeness=None)
        self.assertIsNone(validate_judgment(r, obj)["correctness"])
