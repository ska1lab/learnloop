import copy
import json
import tempfile
import unittest
from pathlib import Path

from rag_eval.dataset import Dataset, DatasetError
from rag_eval.review import (
    freeze_parameters,
    ingest_reviews,
    make_review_packet,
    verify_freeze,
)
from rag_eval.scoring import ScoringError, compare_reports
from tests.support import base_runs, mini_dataset


def deepcopy_runs():
    return copy.deepcopy(base_runs())


class ReviewPacketTest(unittest.TestCase):
    def test_packet_is_blinded_deterministic_and_mappable(self):
        dataset = mini_dataset()
        runs = base_runs()
        packet1, mapping1 = make_review_packet(dataset, runs, seed=7)
        packet2, mapping2 = make_review_packet(dataset, runs, seed=7)
        self.assertEqual(packet1, packet2)
        self.assertEqual(mapping1, mapping2)
        self.assertEqual(len(packet1), 4)
        self.assertEqual(packet1[0]["label"], "P-001")
        for row in packet1:
            self.assertNotIn("run_id", row)
            self.assertIsNone(row["reviewer"])
            self.assertIsNone(row["correctness"])
        labels = {entry["label"] for entry in mapping1}
        self.assertEqual(labels, {row["label"] for row in packet1})
        self.assertTrue(all("question_id" in entry for entry in mapping1))
        # Map labels back to original run ids, but never inside the packet itself.
        self.assertEqual(len({entry["run_id"] for entry in mapping1}), 4)
        for entry in mapping1:
            self.assertEqual(entry["group"], "course_rag")
            self.assertEqual(entry["split"], "tuning")
            self.assertIsNotNone(entry["run_id"])

    def test_ingest_resolves_labels_and_requires_reviewer(self):
        dataset = mini_dataset()
        packet, mapping = make_review_packet(dataset, base_runs(), seed=3)
        for row in packet:
            row["reviewer"] = " R1 "
            row["role"] = "primary"
            row["notes"] = "checked"
            if row["label"] == packet[0]["label"]:
                row["correctness"] = 2
                row["relevance"] = 2
                row["completeness"] = 2
        resolved = ingest_reviews(packet, mapping)
        self.assertEqual(len(resolved), 4)
        self.assertEqual({item["question_id"] for item in resolved}, {"T-Q1", "T-Q2", "T-Q3", "T-Q4"})
        self.assertTrue(all(item["reviewer"] == "R1" for item in resolved))
        by_question = {item["question_id"]: item for item in resolved}
        for entry in mapping:
            item = by_question[entry["question_id"]]
            self.assertEqual(item["run_id"], entry["run_id"])
            self.assertEqual(item["group"], entry["group"])
            self.assertEqual(item["split"], entry["split"])
        packet[0]["reviewer"] = None
        with self.assertRaises(ScoringError):
            ingest_reviews(packet, mapping)

    def test_packet_and_ingest_require_nonempty_run_id(self):
        dataset = mini_dataset()
        for missing in (None, "", "   ", "MISSING"):
            with self.subTest(stage="packet", run_id=missing):
                runs = deepcopy_runs()
                if missing == "MISSING":
                    del runs[0]["run_id"]
                else:
                    runs[0]["run_id"] = missing
                with self.assertRaises(ScoringError) as ctx:
                    make_review_packet(dataset, runs, seed=1)
                self.assertIn("run_id", str(ctx.exception))

        packet, mapping = make_review_packet(dataset, base_runs(), seed=1)
        for missing in (None, "", "   ", "MISSING"):
            with self.subTest(stage="ingest", run_id=missing):
                bad_mapping = json.loads(json.dumps(mapping))
                if missing == "MISSING":
                    del bad_mapping[0]["run_id"]
                else:
                    bad_mapping[0]["run_id"] = missing
                with self.assertRaises(ScoringError) as ctx:
                    ingest_reviews(packet, bad_mapping)
                self.assertIn("run_id", str(ctx.exception))

    def test_compare_reports_summarizes_metric_values(self):
        summary = compare_reports(
            [
                {
                    "label": "course",
                    "split": "tuning",
                    "run_counts": {"expected": 4},
                    "retrieval": {"hit_at_5": {"value": 0.75}},
                    "answer": {"wrong_refusal_rate": {"value": 0.1}},
                }
            ]
        )
        self.assertEqual(summary["compared_reports"], 1)
        row = summary["rows"][0]
        self.assertEqual(row["label"], "course")
        self.assertEqual(row["split"], "tuning")
        self.assertEqual(row["metrics"]["hit_at_5"], 0.75)
        self.assertEqual(row["metrics"]["wrong_refusal_rate"], 0.1)


class FreezeTest(unittest.TestCase):
    def _dataset(self, data_dir: Path) -> Dataset:
        return Dataset(
            data_dir=data_dir,
            manifest={"dataset_id": "E10", "materials": []},
            splits={"series": {}},
            questions=[],
        )

    def test_freeze_is_idempotent_and_rejects_changed_parameters(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = Path(tmp) / "data"
            data_dir.mkdir()
            (data_dir / "questions.jsonl").write_text("{}\n", encoding="utf-8")
            dataset = self._dataset(data_dir)
            out = Path(tmp) / "frozen.json"
            params = {"chunk_size": 500, "top_k": 8}
            first = freeze_parameters(dataset, params, out)
            second = freeze_parameters(dataset, {"chunk_size": 500, "top_k": 8}, out)
            self.assertEqual(first, second)
            with self.assertRaises(DatasetError):
                freeze_parameters(dataset, {"chunk_size": 700, "top_k": 8}, out)
            verified = verify_freeze(dataset, out)
            self.assertEqual(verified["parameters"]["top_k"], 8)

    def test_freeze_detects_dataset_fingerprint_change(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = Path(tmp) / "data"
            data_dir.mkdir()
            (data_dir / "questions.jsonl").write_text("{}\n", encoding="utf-8")
            dataset = self._dataset(data_dir)
            out = Path(tmp) / "frozen.json"
            freeze_parameters(dataset, {"top_k": 8}, out)
            (data_dir / "questions.jsonl").write_text('{"changed":true}\n', encoding="utf-8")
            with self.assertRaises(DatasetError) as ctx:
                verify_freeze(dataset, out)
            self.assertIn("dataset_fingerprint", str(ctx.exception))

    def test_freeze_rejects_empty_parameters(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = Path(tmp) / "data"
            data_dir.mkdir()
            (data_dir / "questions.jsonl").write_text("{}\n", encoding="utf-8")
            dataset = self._dataset(data_dir)
            out = Path(tmp) / "empty-frozen.json"
            with self.assertRaises(DatasetError) as ctx:
                freeze_parameters(dataset, {}, out)
            self.assertIn("non-empty", str(ctx.exception))
            self.assertFalse(out.exists())


if __name__ == "__main__":
    unittest.main()
