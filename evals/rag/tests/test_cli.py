import contextlib
import io
import json
import shutil
import tempfile
import unittest
from pathlib import Path

from rag_eval.cli import main
from rag_eval.dataset import annotation_hash, load_dataset

EVAL_ROOT = Path(__file__).resolve().parents[1]
DATA = EVAL_ROOT / "data"


def run_cli(argv: list[str]) -> tuple[int, str, str]:
    stdout = io.StringIO()
    stderr = io.StringIO()
    with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
        code = main(argv)
    return code, stdout.getvalue(), stderr.getvalue()


def copy_verified_data(tmp: str) -> Path:
    target = Path(tmp) / "data"
    shutil.copytree(DATA, target)
    questions_path = target / "questions.jsonl"
    questions = [
        json.loads(line)
        for line in questions_path.read_text(encoding="utf-8").splitlines()
        if line.strip()
    ]
    for question in questions:
        content_hash = annotation_hash(question)
        question["annotation"] = {
            "status": "verified",
            "content_sha256": content_hash,
            "verified_by": "TEST-HUMAN",
            "verified_at": "2026-12-28T10:00:00+08:00",
            "verified_content_sha256": content_hash,
        }
    questions_path.write_text(
        "\n".join(
            json.dumps(question, ensure_ascii=False, separators=(",", ":"))
            for question in questions
        )
        + "\n",
        encoding="utf-8",
    )
    return target


class CliWorkflowTest(unittest.TestCase):
    def test_score_freeze_review_packet_ingest_and_compare_normal_paths(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            data_dir = copy_verified_data(tmp)
            dataset = load_dataset(data_dir)
            question = next(
                q
                for q in dataset.questions
                if dataset.split_for(q) == "tuning" and q["type"] == "no_evidence"
            )
            qid = question["id"]
            runs_path = root / "runs.json"
            runs = [
                {
                    "question_id": qid,
                    "run_id": "RUN-CLI-1",
                    "status": "COMPLETED",
                    "business_result": "INSUFFICIENT_EVIDENCE",
                    "retrieval": {"candidates": [], "final_evidence": []},
                    "answer": {
                        "text": "课程资料未提供该信息。",
                        "is_substantive": False,
                        "discloses_evidence_gap": False,
                    },
                    "citations": [],
                }
            ]
            runs_path.write_text(json.dumps(runs, ensure_ascii=False), encoding="utf-8")

            packet_path = root / "packet.jsonl"
            mapping_path = root / "mapping.json"
            code, _, stderr = run_cli(
                [
                    "review-packet",
                    str(data_dir),
                    str(runs_path),
                    "--seed",
                    "7",
                    "--out",
                    str(packet_path),
                    "--mapping-out",
                    str(mapping_path),
                ]
            )
            self.assertEqual(code, 0, stderr)
            packet = [
                json.loads(line)
                for line in packet_path.read_text(encoding="utf-8").splitlines()
                if line.strip()
            ]
            mapping = json.loads(mapping_path.read_text(encoding="utf-8"))
            self.assertEqual(len(packet), 1)
            self.assertEqual(mapping[0]["question_id"], qid)
            self.assertEqual(mapping[0]["run_id"], "RUN-CLI-1")
            self.assertEqual(mapping[0]["group"], "course_rag")
            self.assertEqual(mapping[0]["split"], "tuning")

            packet[0].update(
                {
                    "reviewer": "REVIEWER-1",
                    "role": "primary",
                    "correctness": None,
                    "relevance": None,
                    "completeness": None,
                    "supported_claims": 0,
                    "total_claims": 0,
                    "supported_citations": 0,
                    "reviewed_citations": 0,
                    "notes": "CLI normal path",
                }
            )
            packet_path.write_text(
                json.dumps(packet[0], ensure_ascii=False) + "\n", encoding="utf-8"
            )
            reviews_path = root / "reviews.json"
            code, _, stderr = run_cli(
                [
                    "review-ingest",
                    "--packet",
                    str(packet_path),
                    "--mapping",
                    str(mapping_path),
                    "--out",
                    str(reviews_path),
                ]
            )
            self.assertEqual(code, 0, stderr)
            reviews = json.loads(reviews_path.read_text(encoding="utf-8"))
            self.assertEqual(reviews[0]["run_id"], "RUN-CLI-1")
            self.assertEqual(reviews[0]["question_id"], qid)

            report_path = root / "report.json"
            code, _, stderr = run_cli(
                [
                    "score",
                    str(data_dir),
                    str(runs_path),
                    "--reviews",
                    str(reviews_path),
                    "--out",
                    str(report_path),
                ]
            )
            self.assertEqual(code, 0, stderr)
            report = json.loads(report_path.read_text(encoding="utf-8"))
            self.assertEqual(report["answer"]["no_evidence_correct_refusal_rate"]["value"], 1.0)
            self.assertEqual(report["review"]["reviewed_answers"], 1)

            second_report = root / "report-second.json"
            code, _, stderr = run_cli(
                ["score", str(data_dir), str(runs_path), "--out", str(second_report)]
            )
            self.assertEqual(code, 0, stderr)

            params_path = root / "params.json"
            params_path.write_text(
                json.dumps({"chunk_size": 500, "top_k": 8}), encoding="utf-8"
            )
            frozen_path = root / "frozen.json"
            code, _, stderr = run_cli(
                [
                    "freeze",
                    str(data_dir),
                    "--params",
                    str(params_path),
                    "--out",
                    str(frozen_path),
                ]
            )
            self.assertEqual(code, 0, stderr)
            frozen = json.loads(frozen_path.read_text(encoding="utf-8"))
            self.assertEqual(frozen["parameters"]["top_k"], 8)

            summary_path = root / "summary.json"
            code, _, stderr = run_cli(
                [
                    "compare",
                    str(report_path),
                    str(second_report),
                    "--out",
                    str(summary_path),
                ]
            )
            self.assertEqual(code, 0, stderr)
            summary = json.loads(summary_path.read_text(encoding="utf-8"))
            self.assertEqual(summary["compared_reports"], 2)
            self.assertEqual(
                {row["label"] for row in summary["rows"]},
                {"report", "report-second"},
            )

    def test_score_test_split_requires_matching_freeze_snapshot(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            data_dir = copy_verified_data(tmp)
            dataset = load_dataset(data_dir)
            question = next(
                q
                for q in dataset.questions
                if dataset.split_for(q) == "test" and q["type"] == "no_evidence"
            )
            runs_path = root / "test-runs.json"
            runs = [
                {
                    "question_id": question["id"],
                    "run_id": "RUN-TEST-1",
                    "status": "COMPLETED",
                    "business_result": "INSUFFICIENT_EVIDENCE",
                    "retrieval": {"candidates": [], "final_evidence": []},
                    "answer": {
                        "text": "课程资料未提供该信息。",
                        "is_substantive": False,
                        "discloses_evidence_gap": False,
                    },
                    "citations": [],
                }
            ]
            runs_path.write_text(json.dumps(runs, ensure_ascii=False), encoding="utf-8")

            report_path = root / "test-report.json"
            code, _, stderr = run_cli(
                ["score", str(data_dir), str(runs_path), "--out", str(report_path)]
            )
            self.assertEqual(code, 2)
            self.assertIn("--freeze", stderr)
            self.assertFalse(report_path.exists())

            params_path = root / "params.json"
            params_path.write_text(
                json.dumps({"chunk_size": 500, "top_k": 8}), encoding="utf-8"
            )
            frozen_path = root / "frozen.json"
            code, _, stderr = run_cli(
                [
                    "freeze",
                    str(data_dir),
                    "--params",
                    str(params_path),
                    "--out",
                    str(frozen_path),
                ]
            )
            self.assertEqual(code, 0, stderr)

            wrong_frozen_path = root / "wrong-frozen.json"
            wrong_frozen = json.loads(frozen_path.read_text(encoding="utf-8"))
            wrong_frozen["dataset_fingerprint"] = "0" * 64
            wrong_frozen_path.write_text(
                json.dumps(wrong_frozen), encoding="utf-8"
            )
            code, _, stderr = run_cli(
                [
                    "score",
                    str(data_dir),
                    str(runs_path),
                    "--freeze",
                    str(wrong_frozen_path),
                    "--out",
                    str(report_path),
                ]
            )
            self.assertEqual(code, 2)
            self.assertIn("freeze snapshot mismatch", stderr)
            self.assertFalse(report_path.exists())

            code, _, stderr = run_cli(
                [
                    "score",
                    str(data_dir),
                    str(runs_path),
                    "--freeze",
                    str(frozen_path),
                    "--out",
                    str(report_path),
                ]
            )
            self.assertEqual(code, 0, stderr)
            report = json.loads(report_path.read_text(encoding="utf-8"))
            self.assertEqual(report["split"], "test")
            self.assertEqual(
                report["freeze_parameters"], {"chunk_size": 500, "top_k": 8}
            )


if __name__ == "__main__":
    unittest.main()
