import unittest
from copy import deepcopy

from rag_eval.scoring import ScoringError, score_runs
from tests.support import base_reviews, base_runs, mini_dataset


class RetrievalScoringTest(unittest.TestCase):
    def setUp(self):
        self.dataset = mini_dataset()

    def test_equivalent_evidence_dedup_and_rank_boundaries(self):
        runs = base_runs()[:2]
        report = score_runs(self.dataset, runs, split="tuning")
        hit = report["retrieval"]["hit_at_5"]
        self.assertEqual(hit["applicable"], 2)
        self.assertEqual(hit["numerator"], 1)
        self.assertEqual(hit["value"], 0.5)
        self.assertEqual(hit["failures"], ["T-Q2"])

        recall = report["retrieval"]["recall_at_12"]
        # Q1: 2/2 evidence via an alternative and a duplicate hit; Q2: 1/1 at rank 6.
        self.assertEqual(recall["numerator"], 3)
        self.assertEqual(recall["denominator"], 3)
        self.assertEqual(recall["value"], 1.0)

        mrr = report["retrieval"]["mrr_at_12"]
        self.assertEqual(mrr["applicable"], 2)
        self.assertAlmostEqual(mrr["value"], (1 + 1 / 6) / 2, places=6)
        self.assertFalse(mrr["meets_target"])
        self.assertEqual(mrr["failures"], ["T-Q2"])

        final = report["retrieval"]["final_evidence_recall"]
        self.assertEqual(final["applicable"], 2)
        self.assertEqual(final["numerator"], 2)
        self.assertEqual(final["denominator"], 3)
        self.assertAlmostEqual(final["value"], (0.5 + 1.0) / 2, places=6)

    def test_wrong_version_does_not_match(self):
        dataset = mini_dataset()
        runs = [
            {
                "question_id": "T-Q2",
                "status": "COMPLETED",
                "business_result": "ANSWERED",
                "retrieval": {
                    "candidates": [
                        {"rank": 1, "material_id": "TEST-M1", "version": "v2", "text": "Lambda mu nu xi"},
                    ]
                },
                "answer": {"text": "Lambda mu nu xi", "is_substantive": True},
                "citations": [],
            }
        ]
        report = score_runs(dataset, runs, split="tuning")
        self.assertEqual(report["retrieval"]["hit_at_5"]["value"], 0.0)
        self.assertEqual(report["retrieval"]["recall_at_12"]["value"], 0.0)

    def test_duplicate_run_or_mixed_split_rejected(self):
        runs = base_runs()
        with self.assertRaises(ScoringError):
            score_runs(self.dataset, [runs[0], runs[0]], split="tuning")
        with self.assertRaises(ScoringError):
            score_runs(self.dataset, runs, split="test")


class AnswerScoringTest(unittest.TestCase):
    def test_answer_citation_refusal_and_review_metrics(self):
        dataset = mini_dataset()
        report = score_runs(dataset, base_runs(), base_reviews(), split="tuning")

        counts = report["run_counts"]
        self.assertEqual(counts["expected"], 4)
        self.assertEqual(counts["completed"], 4)
        self.assertEqual(counts["technical"], 0)
        self.assertEqual(counts["unrun"], [])

        answer = report["answer"]
        self.assertEqual(answer["no_evidence_correct_refusal_rate"]["value"], 1.0)
        self.assertEqual(answer["wrong_refusal_rate"]["value"], 0.0)
        self.assertEqual(answer["partial_evidence_correct_rate"]["value"], 1.0)

        # Q1 two valid + Q2 one valid and one fabricated + Q4 one valid.
        self.assertEqual(answer["citation_structure_validity"]["numerator"], 4)
        self.assertEqual(answer["citation_structure_validity"]["denominator"], 5)
        self.assertEqual(answer["citation_location_accuracy"]["value"], 0.8)
        self.assertEqual(answer["citation_location_accuracy"]["failures"], ["T-Q2"])
        self.assertEqual(answer["fabricated_citations"]["value"], 1)
        self.assertEqual(answer["fabricated_citations"]["failures"], ["T-Q2"])
        self.assertEqual(answer["substantive_answer_citation_rate"]["value"], 1.0)

        self.assertEqual(answer["correctness"]["value"], 1.5)
        self.assertEqual(answer["relevance"]["value"], 2.0)
        self.assertEqual(answer["completeness"]["value"], 1.5)
        self.assertEqual(answer["answer_faithfulness"]["numerator"], 5)
        self.assertEqual(answer["answer_faithfulness"]["denominator"], 6)
        self.assertAlmostEqual(answer["answer_faithfulness"]["value"], 5 / 6, places=6)
        self.assertEqual(answer["citation_content_support"]["value"], 1.0)
        review = report["review"]
        self.assertEqual(review["reviewed_answers"], 3)
        self.assertEqual(review["double_reviewed"], 1)
        self.assertAlmostEqual(review["double_review_ratio"], 1 / 3, places=6)
        self.assertEqual(review["disagreements"][0]["question_id"], "T-Q4")
        self.assertEqual(review["disagreements"][0]["fields"], ["correctness"])

    def test_technical_failure_is_not_a_business_refusal(self):
        dataset = mini_dataset()
        runs = [
            {
                "question_id": "T-Q3",
                "status": "FAILED",
                "business_result": None,
                "reported_as_insufficient_evidence": True,
                "answer": {"text": "", "is_substantive": False},
                "citations": [],
            }
        ]
        report = score_runs(dataset, runs, split="tuning")
        self.assertEqual(report["answer"]["no_evidence_correct_refusal_rate"]["applicable"], 0)
        self.assertIsNone(report["answer"]["no_evidence_correct_refusal_rate"]["value"])
        self.assertEqual(report["answer"]["fault_misclassified_as_refusal"]["value"], 1)
        self.assertEqual(report["answer"]["fault_misclassified_as_refusal"]["failures"], ["T-Q3"])
        self.assertEqual(report["run_counts"]["technical"], 1)
        self.assertEqual(report["run_counts"]["unrun"], ["T-Q1", "T-Q2", "T-Q4"])

    def test_no_data_is_reported_as_null(self):
        dataset = mini_dataset()
        runs = [base_runs()[0]]
        report = score_runs(dataset, runs, split="tuning")
        self.assertEqual(report["answer"]["partial_evidence_correct_rate"]["applicable"], 0)
        self.assertIsNone(report["answer"]["partial_evidence_correct_rate"]["value"])
        self.assertIsNone(report["answer"]["correctness"]["value"])
        self.assertEqual(report["answer"]["correctness"]["applicable"], 0)

    def test_bad_review_or_unverified_fields_rejected(self):
        dataset = mini_dataset()
        reviews = base_reviews()
        reviews[0]["correctness"] = 3
        with self.assertRaises(ScoringError):
            score_runs(dataset, base_runs(), reviews, split="tuning")
        reviews = base_reviews()
        reviews[1]["correctness"] = 2
        with self.assertRaises(ScoringError):
            score_runs(dataset, base_runs(), reviews, split="tuning")

    def test_refusal_results_count_as_wrong_refusal(self):
        dataset = mini_dataset()
        for result in ("INSUFFICIENT_EVIDENCE", "NO_AVAILABLE_MATERIAL"):
            with self.subTest(result=result):
                runs = deepcopy(base_runs())
                runs[0]["business_result"] = result
                report = score_runs(dataset, runs, split="tuning")
                metric = report["answer"]["wrong_refusal_rate"]
                self.assertEqual(metric["numerator"], 1)
                self.assertEqual(metric["denominator"], 3)
                self.assertEqual(metric["failures"], ["T-Q1"])
                self.assertFalse(metric["meets_target"])
        for result in ("INSUFFICIENT_EVIDENCE", "NO_AVAILABLE_MATERIAL"):
            with self.subTest(partial_result=result):
                runs = deepcopy(base_runs())
                runs[3]["business_result"] = result
                report = score_runs(dataset, runs, split="tuning")
                self.assertEqual(report["answer"]["partial_evidence_correct_rate"]["value"], 0.0)
                self.assertIn("T-Q4", report["answer"]["partial_evidence_correct_rate"]["failures"])
                self.assertEqual(report["answer"]["wrong_refusal_rate"]["numerator"], 1)
                self.assertEqual(report["answer"]["wrong_refusal_rate"]["failures"], ["T-Q4"])

    def test_unavailable_business_results_are_reported_separately(self):
        dataset = mini_dataset()
        for result in (
            "INDEX_NOT_READY",
            "INDEX_REBUILD_REQUIRED",
            "EVIDENCE_CHANGED",
            "MODEL_UNAVAILABLE",
        ):
            with self.subTest(result=result):
                runs = deepcopy(base_runs())
                runs[0]["business_result"] = result
                report = score_runs(dataset, runs, split="tuning")
                wrong = report["answer"]["wrong_refusal_rate"]
                self.assertEqual(wrong["applicable"], 2)
                self.assertEqual(wrong["numerator"], 0)
                self.assertEqual(wrong["failures"], [])
                unavailable = report["answer"]["business_unavailable_rate"]
                self.assertEqual(unavailable["numerator"], 1)
                self.assertEqual(unavailable["denominator"], 4)
                self.assertEqual(unavailable["failures"], ["T-Q1"])
                self.assertFalse(unavailable["meets_target"])

    def test_missing_retrieval_or_final_evidence_is_failure_not_dropped(self):
        dataset = mini_dataset()
        runs = deepcopy(base_runs())
        del runs[0]["retrieval"]
        report = score_runs(dataset, runs, split="tuning")
        hit = report["retrieval"]["hit_at_5"]
        self.assertEqual(hit["applicable"], 3)
        self.assertIn("T-Q1", hit["failures"])
        self.assertEqual(report["per_question"]["T-Q1"]["hit_at_5"]["value"], 0.0)
        self.assertIn("T-Q1", report["retrieval"]["final_evidence_recall"]["failures"])

        runs = deepcopy(base_runs())
        del runs[0]["retrieval"]["final_evidence"]
        report = score_runs(dataset, runs, split="tuning")
        final = report["retrieval"]["final_evidence_recall"]
        self.assertEqual(final["applicable"], 3)
        self.assertIn("T-Q1", final["failures"])
        self.assertEqual(report["per_question"]["T-Q1"]["final_evidence_recall"]["value"], 0.0)

    def test_plain_model_without_retrieval_reports_no_retrieval_data(self):
        dataset = mini_dataset()
        runs = deepcopy(base_runs()[:1])
        del runs[0]["retrieval"]
        report = score_runs(dataset, runs, split="tuning", group="plain_model")
        self.assertEqual(report["retrieval"]["hit_at_5"]["applicable"], 0)
        self.assertIsNone(report["retrieval"]["hit_at_5"]["value"])
        with self.assertRaises(ScoringError):
            score_runs(dataset, base_runs(), split="tuning", group="unknown")

    def test_reviews_are_bound_to_current_run_bundle(self):
        dataset = mini_dataset()
        reviews = base_reviews()
        with self.assertRaises(ScoringError) as ctx:
            score_runs(dataset, base_runs()[:3], reviews, split="tuning")
        self.assertIn("not in current run bundle", str(ctx.exception))

        reviews = deepcopy(base_reviews())
        reviews[0]["group"] = "plain_model"
        with self.assertRaises(ScoringError) as ctx:
            score_runs(dataset, base_runs(), reviews, split="tuning")
        self.assertIn("review group", str(ctx.exception))

        reviews = deepcopy(base_reviews())
        reviews[1]["split"] = "test"
        with self.assertRaises(ScoringError) as ctx:
            score_runs(dataset, base_runs(), reviews, split="tuning")
        self.assertIn("review split", str(ctx.exception))

        reviews = deepcopy(base_reviews())
        reviews[2]["run_id"] = "WRONG-RUN"
        with self.assertRaises(ScoringError) as ctx:
            score_runs(dataset, base_runs(), reviews, split="tuning")
        self.assertIn("review run_id", str(ctx.exception))

        for missing in (None, "", "   ", "MISSING"):
            with self.subTest(missing_run_id=missing):
                runs = deepcopy(base_runs())
                reviews = deepcopy(base_reviews())
                qid = reviews[0]["question_id"]
                for record in runs:
                    if record["question_id"] == qid:
                        if missing == "MISSING":
                            del record["run_id"]
                        else:
                            record["run_id"] = missing
                for review in reviews:
                    if review["question_id"] == qid:
                        if missing == "MISSING":
                            del review["run_id"]
                        else:
                            review["run_id"] = missing
                with self.assertRaises(ScoringError) as ctx:
                    score_runs(dataset, runs, reviews, split="tuning")
                self.assertIn("run_id", str(ctx.exception))

        reviews = deepcopy(base_reviews())
        duplicate = deepcopy(reviews[0])
        duplicate["reviewer"] = " " + duplicate["reviewer"] + " "
        reviews.append(duplicate)
        with self.assertRaises(ScoringError) as ctx:
            score_runs(dataset, base_runs(), reviews, split="tuning")
        self.assertIn("duplicate review", str(ctx.exception))

    def test_citation_failure_lists_are_deduplicated_per_question(self):
        dataset = mini_dataset()
        runs = deepcopy(base_runs())
        target = next(record for record in runs if record["question_id"] == "T-Q2")
        for citation in target["citations"]:
            citation["structural_valid"] = False
            citation["location_verified"] = False
            citation["fabricated"] = True
        report = score_runs(dataset, runs, split="tuning")
        answer = report["answer"]
        self.assertEqual(answer["citation_structure_validity"]["numerator"], 3)
        self.assertEqual(answer["citation_structure_validity"]["denominator"], 5)
        self.assertEqual(answer["citation_structure_validity"]["failures"], ["T-Q2"])
        self.assertEqual(answer["citation_location_accuracy"]["failures"], ["T-Q2"])
        self.assertEqual(answer["fabricated_citations"]["numerator"], 2)
        self.assertEqual(answer["fabricated_citations"]["failures"], ["T-Q2"])

    def test_unmatched_observations_are_counted(self):
        dataset = mini_dataset()
        runs = deepcopy(base_runs()[:1])
        runs[0]["retrieval"]["candidates"].append(
            {
                "rank": 4,
                "material_id": "TEST-M1",
                "version": "v1",
                "text": "章节标题：Alpha beta gamma delta epsilon.",
            }
        )
        report = score_runs(dataset, runs, split="tuning")
        diagnostics = report["retrieval_diagnostics"]
        self.assertGreaterEqual(diagnostics["unmatched_observations"], 1)
        self.assertIn("T-Q1", diagnostics["unmatched_question_ids"])

    def test_fabricated_or_invalid_only_citations_do_not_count_as_cited(self):
        dataset = mini_dataset()
        runs = deepcopy(base_runs())
        runs[0]["citations"] = [
            {
                "material_id": "TEST-M1",
                "version": "v1",
                "structural_valid": False,
                "location_verified": False,
                "fabricated": True,
            }
        ]
        runs[3]["business_result"] = "PARTIALLY_ANSWERED"
        runs[3]["answer"]["discloses_evidence_gap"] = True
        runs[3]["citations"] = [
            {
                "material_id": "TEST-M2",
                "version": "v1",
                "structural_valid": True,
                "location_verified": False,
                "fabricated": True,
            }
        ]
        report = score_runs(dataset, runs, split="tuning")
        answer = report["answer"]
        self.assertIn("T-Q1", answer["substantive_answer_citation_rate"]["failures"])
        self.assertIn("T-Q4", answer["partial_evidence_correct_rate"]["failures"])
        self.assertEqual(answer["partial_evidence_correct_rate"]["numerator"], 0)


if __name__ == "__main__":
    unittest.main()
