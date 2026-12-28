import contextlib
import io
import json
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from rag_eval.cli import main
from rag_eval.dataset import (
    DatasetError,
    annotation_hash,
    load_dataset,
    seal_annotation,
    validate_dataset,
)

EVAL_ROOT = Path(__file__).resolve().parents[1]
DATA = EVAL_ROOT / "data"


def copy_data(tmp: str) -> Path:
    target = Path(tmp) / "data"
    shutil.copytree(DATA, target)
    return target


def read_questions(data_dir: Path) -> list[dict]:
    return [
        json.loads(line)
        for line in (data_dir / "questions.jsonl").read_text(encoding="utf-8").splitlines()
        if line.strip()
    ]


def write_questions(data_dir: Path, questions: list[dict]) -> None:
    (data_dir / "questions.jsonl").write_text(
        "\n".join(json.dumps(q, ensure_ascii=False, separators=(",", ":")) for q in questions) + "\n",
        encoding="utf-8",
    )


def refresh_draft_hash(question: dict) -> None:
    question["annotation"] = {
        "status": "draft",
        "content_sha256": annotation_hash(question),
        "verified_by": None,
        "verified_at": None,
        "verified_content_sha256": None,
    }


def find_question(data_dir: Path, question_id: str) -> dict:
    return next(q for q in read_questions(data_dir) if q["id"] == question_id)


def replace_question(data_dir: Path, replacement: dict) -> None:
    questions = read_questions(data_dir)
    for index, question in enumerate(questions):
        if question["id"] == replacement["id"]:
            questions[index] = replacement
            break
    write_questions(data_dir, questions)


class DatasetValidationTest(unittest.TestCase):
    def test_candidate_dataset_has_expected_counts_and_zero_verified(self):
        dataset = load_dataset(DATA)
        summary = validate_dataset(dataset)
        self.assertEqual(summary["materials"], 24)
        self.assertEqual(summary["material_versions"], 26)
        self.assertEqual(summary["questions"], 120)
        self.assertEqual(summary["verified"], 0)
        self.assertEqual(summary["draft"], 120)
        self.assertEqual(summary["split"], {"tuning": 40, "test": 80})

    def test_draft_dataset_is_rejected_for_formal_use(self):
        dataset = load_dataset(DATA)
        with self.assertRaises(DatasetError) as ctx:
            validate_dataset(dataset, require_verified=True)
        self.assertIn("verified=0", str(ctx.exception))

    def test_seal_binds_content_hash_and_editing_invalidates_it(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            sealed = seal_annotation(
                data_dir, "E10-Q001", "HUMAN-REVIEWER", "2026-12-28T10:00:00+08:00"
            )
            self.assertEqual(sealed["annotation"]["status"], "verified")
            self.assertEqual(sealed["annotation"]["verified_content_sha256"], annotation_hash(sealed))
            loaded = load_dataset(data_dir)
            self.assertEqual(validate_dataset(loaded)["verified"], 1)
            questions = read_questions(data_dir)
            questions[0]["question"] += "（内容已修改）"
            write_questions(data_dir, questions)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("content_sha256", str(ctx.exception))

    def test_all_verified_items_pass_formal_validation(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            questions = read_questions(data_dir)
            for question in questions:
                content_hash = annotation_hash(question)
                question["annotation"] = {
                    "status": "verified",
                    "content_sha256": content_hash,
                    "verified_by": "TEST-HUMAN",
                    "verified_at": "2026-12-28T10:00:00+08:00",
                    "verified_content_sha256": content_hash,
                }
            write_questions(data_dir, questions)
            summary = validate_dataset(load_dataset(data_dir), require_verified=True)
            self.assertEqual(summary["verified"], 120)

    def test_fact_key_across_frozen_splits_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            dataset = load_dataset(data_dir)
            tuning = next(q for q in dataset.questions if dataset.split_for(q) == "tuning")
            test = next(q for q in dataset.questions if dataset.split_for(q) == "test")
            test["fact_keys"].append(tuning["fact_keys"][0])
            questions = read_questions(data_dir)
            for index, question in enumerate(questions):
                if question["id"] == test["id"]:
                    questions[index] = test
            write_questions(data_dir, questions)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("crosses splits", str(ctx.exception))

    def test_duplicate_normalized_question_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            dataset = load_dataset(data_dir)
            tuning = next(q for q in dataset.questions if dataset.split_for(q) == "tuning")
            test = next(q for q in dataset.questions if dataset.split_for(q) == "test")
            questions = read_questions(data_dir)
            for question in questions:
                if question["id"] == test["id"]:
                    question["question"] = "  " + tuning["question"].upper() + "！"
            write_questions(data_dir, questions)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("duplicate normalized question", str(ctx.exception))

    def test_standard_evidence_quote_must_exist_in_declared_version(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            questions = read_questions(data_dir)
            questions[0]["standard_evidence"][0]["quote"] = "这句话不在权威文本中"
            write_questions(data_dir, questions)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("quote not found", str(ctx.exception))

    def test_formal_test_scoring_cli_requires_verified_data(self):
        result = subprocess.run(
            [sys.executable, "-m", "rag_eval", "validate", str(DATA), "--require-verified"],
            cwd=EVAL_ROOT,
            capture_output=True,
            text=True,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("verified=0", result.stderr)

    def test_formal_cli_paths_reject_unverified_dataset_before_reading_inputs(self):
        commands = [
            ["score", str(DATA), "unused-runs.json"],
            ["freeze", str(DATA), "--params", "unused-params.json", "--out", "unused-out.json"],
            [
                "review-packet",
                str(DATA),
                "unused-runs.json",
                "--seed",
                "1",
                "--out",
                "unused-packet.jsonl",
                "--mapping-out",
                "unused-mapping.json",
            ],
        ]
        for argv in commands:
            with self.subTest(command=argv[0]):
                stderr = io.StringIO()
                with contextlib.redirect_stderr(stderr):
                    code = main(argv)
                self.assertEqual(code, 2)
                self.assertIn("verified=0", stderr.getvalue())

    def test_parallel_shared_evidence_quote_across_splits_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            splits_path = data_dir / "splits.json"
            splits = json.loads(splits_path.read_text(encoding="utf-8"))
            q1 = find_question(data_dir, "E10-Q001")
            q14 = find_question(data_dir, "E10-Q014")
            self.assertNotEqual(q1["series_id"], q14["series_id"])
            self.assertEqual(splits["series"][q1["series_id"]], splits["series"][q14["series_id"]])
            splits["series"][q14["series_id"]] = (
                "test" if splits["series"][q14["series_id"]] == "tuning" else "tuning"
            )
            splits_path.write_text(json.dumps(splits, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("shared standard evidence quote crosses splits", str(ctx.exception))

    def test_duplicate_normalized_reference_answer_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            q1 = find_question(data_dir, "E10-Q001")
            q2 = find_question(data_dir, "E10-Q002")
            q2["reference_answer"] = "  " + q1["reference_answer"].replace("。", "！")
            refresh_draft_hash(q2)
            replace_question(data_dir, q2)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("duplicate normalized reference_answer", str(ctx.exception))

    def test_cross_split_near_duplicate_answer_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            q2 = find_question(data_dir, "E10-Q002")
            q12 = find_question(data_dir, "E10-Q012")
            self.assertNotEqual(q2["reference_answer"], q12["reference_answer"])
            q12["question"] = "《关系模型与键约束讲义》里，候选键的定义与数量限制是什么？"
            q12["reference_answer"] = (
                "候选键指能唯一标识元组且不含多余属性的属性集合，同一关系允许存在多个候选键。"
            )
            refresh_draft_hash(q12)
            replace_question(data_dir, q12)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("near-duplicate reference_answer", str(ctx.exception))

    def test_cross_split_near_duplicate_question_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            q2 = find_question(data_dir, "E10-Q002")
            q12 = find_question(data_dir, "E10-Q012")
            q12["question"] = q2["question"].replace("根据", "依据")
            q12["reference_answer"] = "这段文字与候选键无关，仅用于验证近重复题面检查。"
            refresh_draft_hash(q12)
            replace_question(data_dir, q12)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("near-duplicate question", str(ctx.exception))

    def test_distinct_wording_for_different_facts_is_not_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            q12 = find_question(data_dir, "E10-Q012")
            q12["reference_answer"] = "日志必须先持久化，事务才能向调用方返回提交成功。"
            refresh_draft_hash(q12)
            replace_question(data_dir, q12)
            self.assertEqual(validate_dataset(load_dataset(data_dir))["verified"], 0)

    def test_evidence_must_belong_to_question_course(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            q2 = find_question(data_dir, "E10-Q002")
            q2["standard_evidence"][0]["material_id"] = "E10-M11"
            q2["standard_evidence"][0]["version"] = "v1"
            q2["standard_evidence"][0]["quote"] = (
                "候选键是能唯一标识元组且不含多余属性的属性集，一个关系可以有多个候选键。"
            )
            refresh_draft_hash(q2)
            replace_question(data_dir, q2)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            message = str(ctx.exception)
            self.assertIn("belongs to course C2, not C1", message)

    def test_material_scope_must_be_in_course_and_cover_evidence(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            q2 = find_question(data_dir, "E10-Q002")
            q2["scope"] = {"mode": "material", "material_ids": ["E10-M11"]}
            refresh_draft_hash(q2)
            replace_question(data_dir, q2)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("scope material E10-M11 belongs to course C2, not C1", str(ctx.exception))

        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            q93 = find_question(data_dir, "E10-Q093")
            q93["scope"] = {"mode": "material", "material_ids": ["E10-M02"]}
            refresh_draft_hash(q93)
            replace_question(data_dir, q93)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("outside question scope", str(ctx.exception))

    def test_evidence_must_use_current_material_version(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            q12 = find_question(data_dir, "E10-Q012")
            self.assertEqual(q12["standard_evidence"][0]["version"], "v2")
            q12["standard_evidence"][0]["version"] = "v1"
            refresh_draft_hash(q12)
            replace_question(data_dir, q12)
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("is not current version v2", str(ctx.exception))

    def test_manifest_source_hash_and_format_are_checked(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            source = data_dir / "materials" / "E10-M01" / "v1" / "source.md"
            source.write_text(source.read_text(encoding="utf-8") + "\n篡改\n", encoding="utf-8")
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("source_sha256 does not match", str(ctx.exception))

        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            manifest_path = data_dir / "materials" / "manifest.json"
            manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
            manifest["materials"][0]["versions"][0]["format"] = "txt"
            manifest_path.write_text(
                json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
            )
            with self.assertRaises(DatasetError) as ctx:
                validate_dataset(load_dataset(data_dir))
            self.assertIn("does not match file extension", str(ctx.exception))

    def test_reseal_after_edit_binds_new_hash(self):
        with tempfile.TemporaryDirectory() as tmp:
            data_dir = copy_data(tmp)
            seal_annotation(data_dir, "E10-Q001", "HUMAN-1", "2026-12-28T10:00:00+08:00")
            q1 = find_question(data_dir, "E10-Q001")
            q1["question"] += "（人工复核后修订）"
            replace_question(data_dir, q1)
            with self.assertRaises(DatasetError):
                validate_dataset(load_dataset(data_dir))
            resealed = seal_annotation(
                data_dir, "E10-Q001", "HUMAN-2", "2026-12-28T11:00:00+08:00"
            )
            self.assertEqual(resealed["annotation"]["verified_by"], "HUMAN-2")
            self.assertEqual(validate_dataset(load_dataset(data_dir))["verified"], 1)

    def test_candidate_dataset_covers_teacher_identity_and_material_scope(self):
        dataset = load_dataset(DATA)
        validate_dataset(dataset)
        teacher = [q for q in dataset.questions if q.get("identity") == "teacher"]
        material = [
            q for q in dataset.questions if q.get("scope", {}).get("mode") == "material"
        ]
        self.assertEqual(len(teacher), 8)
        self.assertEqual(len(material), 12)
        self.assertEqual(
            {
                split: sum(1 for q in teacher if dataset.split_for(q) == split)
                for split in ("tuning", "test")
            },
            {"tuning": 6, "test": 2},
        )
        self.assertEqual(
            {
                split: sum(1 for q in material if dataset.split_for(q) == split)
                for split in ("tuning", "test")
            },
            {"tuning": 10, "test": 2},
        )


if __name__ == "__main__":
    unittest.main()
