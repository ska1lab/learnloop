"""Command line interface for the offline RAG evaluation toolkit."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

from . import dataset as dataset_mod
from .budget import BudgetConfigurationError
from .dataset import seal_annotation
from .review import freeze_parameters, ingest_reviews, make_review_packet, verify_freeze
from .scoring import ScoringError, compare_reports, score_runs


def _read_json(path: str) -> Any:
    with open(path, encoding="utf-8") as handle:
        return json.load(handle)


def _read_jsonl(path: str) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    with open(path, encoding="utf-8") as handle:
        for line_no, line in enumerate(handle, start=1):
            if not line.strip():
                continue
            try:
                value = json.loads(line)
            except json.JSONDecodeError as exc:
                raise ValueError(f"{path}:{line_no}: {exc}") from exc
            if not isinstance(value, dict):
                raise ValueError(f"{path}:{line_no}: expected a JSON object")
            rows.append(value)
    return rows


def _write_json(path: str | None, value: Any) -> None:
    text = json.dumps(value, ensure_ascii=False, indent=2, sort_keys=True) + "\n"
    if path:
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding="utf-8")
    else:
        sys.stdout.write(text)


def _write_jsonl(path: str, rows: list[dict[str, Any]]) -> None:
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    with target.open("w", encoding="utf-8", newline="\n") as handle:
        for row in rows:
            handle.write(json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n")


def _infer_run_split(dataset: dataset_mod.Dataset, runs: list[dict[str, Any]]) -> str:
    questions = {q["id"]: q for q in dataset.questions}
    splits: set[str] = set()
    for index, record in enumerate(runs):
        qid = record.get("question_id") if isinstance(record, dict) else None
        if qid not in questions:
            raise ScoringError(f"runs[{index}]: unknown question_id {qid!r}")
        splits.add(dataset.split_for(questions[qid]))
    if len(splits) != 1:
        raise ScoringError(f"run bundle must contain exactly one split, got {sorted(splits)}")
    return next(iter(splits))


def command_validate(args: argparse.Namespace) -> int:
    dataset = dataset_mod.load_dataset(args.data)
    summary = dataset_mod.validate_dataset(dataset, require_verified=args.require_verified)
    _write_json(args.out, summary)
    return 0


def command_score(args: argparse.Namespace) -> int:
    dataset = dataset_mod.load_dataset(args.data)
    dataset_mod.validate_dataset(dataset, require_verified=True)
    runs = _read_json(args.runs)
    split = _infer_run_split(dataset, runs)
    if split == "test":
        if not args.freeze:
            raise ScoringError(
                "formal test scoring requires --freeze from the frozen tuning snapshot"
            )
        verify_freeze(dataset, args.freeze)
    elif args.freeze:
        verify_freeze(dataset, args.freeze)
    reviews = _read_json(args.reviews) if args.reviews else None
    report = score_runs(dataset, runs, reviews, split=split, group=args.group)
    report["dataset_fingerprint"] = dataset_mod.dataset_fingerprint(dataset.data_dir)
    if args.freeze:
        report["freeze_parameters"] = verify_freeze(dataset, args.freeze)["parameters"]
    _write_json(args.out, report)
    return 0


def command_review_packet(args: argparse.Namespace) -> int:
    dataset = dataset_mod.load_dataset(args.data)
    dataset_mod.validate_dataset(dataset, require_verified=True)
    runs = _read_json(args.runs)
    packet, mapping = make_review_packet(dataset, runs, seed=args.seed, group=args.group)
    _write_jsonl(args.out, packet)
    _write_json(args.mapping_out, mapping)
    return 0


def command_review_ingest(args: argparse.Namespace) -> int:
    packet = _read_jsonl(args.packet)
    mapping = _read_json(args.mapping)
    resolved = ingest_reviews(packet, mapping)
    target = Path(args.out)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(
        json.dumps(resolved, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    return 0


def command_seal_annotation(args: argparse.Namespace) -> int:
    question = seal_annotation(args.data, args.question_id, args.reviewer, args.verified_at)
    _write_json(None, question["annotation"])
    return 0


def command_freeze(args: argparse.Namespace) -> int:
    dataset = dataset_mod.load_dataset(args.data)
    dataset_mod.validate_dataset(dataset, require_verified=True)
    parameters = _read_json(args.params)
    snapshot = freeze_parameters(dataset, parameters, args.out)
    _write_json(None, snapshot)
    return 0


def command_compare(args: argparse.Namespace) -> int:
    reports: list[dict[str, Any]] = []
    for path in args.reports:
        report = _read_json(path)
        if not isinstance(report, dict):
            raise ValueError(f"{path}: report must be a JSON object")
        report = dict(report)
        report.setdefault("label", Path(path).stem)
        reports.append(report)
    _write_json(args.out, compare_reports(reports))
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="python -m rag_eval",
        description="Offline, isolated RAG evaluation toolkit for M3-E10",
    )
    sub = parser.add_subparsers(dest="command", required=True)

    validate = sub.add_parser("validate", help="validate dataset schema, splits, evidence and seals")
    validate.add_argument("data", help="path to evals/rag/data")
    validate.add_argument("--require-verified", action="store_true")
    validate.add_argument("--out")
    validate.set_defaults(func=command_validate)

    score = sub.add_parser("score", help="score a recorded run bundle (no network calls)")
    score.add_argument("data")
    score.add_argument("runs", help="JSON array of recorded runs")
    score.add_argument("--reviews", help="JSON array of human reviews")
    score.add_argument("--freeze", help="frozen tuning snapshot; required for formal test runs")
    score.add_argument("--group", default="course_rag", choices=["plain_model", "course_rag"])
    score.add_argument("--out")
    score.set_defaults(func=command_score)

    packet = sub.add_parser("review-packet", help="build a blinded human scoring packet")
    packet.add_argument("data")
    packet.add_argument("runs")
    packet.add_argument("--seed", type=int, required=True)
    packet.add_argument("--group", default="course_rag", choices=["plain_model", "course_rag"])
    packet.add_argument("--out", required=True, help="packet JSONL (no mapping labels)")
    packet.add_argument("--mapping-out", required=True, help="separate label mapping JSON")
    packet.set_defaults(func=command_review_packet)

    ingest = sub.add_parser("review-ingest", help="resolve reviewed packet labels to question ids")
    ingest.add_argument("--packet", required=True)
    ingest.add_argument("--mapping", required=True)
    ingest.add_argument("--out", required=True)
    ingest.set_defaults(func=command_review_ingest)

    seal = sub.add_parser(
        "seal-annotation",
        help="record human verification for one question (human reviewer only)",
    )
    seal.add_argument("data")
    seal.add_argument("question_id")
    seal.add_argument("--reviewer", required=True, help="human reviewer identifier")
    seal.add_argument("--verified-at", required=True, help="ISO timestamp with timezone")
    seal.set_defaults(func=command_seal_annotation)

    freeze = sub.add_parser("freeze", help="freeze verified tuning parameters")
    freeze.add_argument("data")
    freeze.add_argument("--params", required=True, help="JSON file with selected parameters")
    freeze.add_argument("--out", required=True)
    freeze.set_defaults(func=command_freeze)

    compare = sub.add_parser("compare", help="summarize saved score reports side by side")
    compare.add_argument("reports", nargs="+")
    compare.add_argument("--out")
    compare.set_defaults(func=command_compare)
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        return args.func(args)
    except (
        dataset_mod.DatasetError,
        ScoringError,
        BudgetConfigurationError,
        ValueError,
        OSError,
    ) as exc:
        sys.stderr.write(f"error: {exc}\n")
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
