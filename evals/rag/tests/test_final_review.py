import unittest

from rag_eval.final_review import agreement, check_score, human_scores


class FinalReviewTest(unittest.TestCase):
    def test_kappa_and_not_applicable(self):
        result = agreement([(0, 0), (1, 2), (2, 2), (None, None)], True)
        self.assertEqual((result["n"], result["exact"]), (3, 2))
        self.assertAlmostEqual(result["kappa"], 2/3)
        self.assertIsNone(agreement([(2, 2)], True)["kappa"])
        self.assertIsNone(agreement([], True)["rate"])
        self.assertEqual(agreement([(0, 2), (2, 0)], True)["kappa"], -1)

    def test_invalid_counts_and_scores(self):
        row = dict(label="1", evidence=[], citations=[], type="single_fact")
        s = dict(label="1", correctness=2, relevance=0, completeness=1, refusal="正常作答",
                 total_claims=1, supported_claims=0, reviewed_citations=0, supported_citations=0)
        check_score(row, s)
        for change in (dict(total_claims=-1), dict(supported_claims=1), dict(correctness=None),
                       dict(relevance=True), dict(reviewed_citations=1), dict(completeness=3)):
            with self.assertRaises(ValueError):
                check_score(row, dict(s, **change))

    def test_duplicate_human_export(self):
        data = dict(reviewer="R", fingerprint="p", sample="s", rows=[dict(label=str(i)) for i in range(32)])
        export = dict(reviewer="R", role="primary", mode="blind", source="human", complete=True,
                      fingerprint="p", sample_sha256="s", records=[dict(id="0")]*32)
        with self.assertRaisesRegex(ValueError, "coverage"):
            human_scores(data, export)
