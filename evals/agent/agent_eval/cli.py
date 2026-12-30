"""CLI entry point for LearnLoop M4 offline agent evaluation toolkit."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

from . import dataset as dataset_mod
from .scoring import score_experiment_48, score_plan_ab


def _read_json(path: str) -> Any:
    return json.loads(Path(path).read_text(encoding="utf-8"))


def _write_json(path: str | None, value: Any) -> None:
    text = json.dumps(value, ensure_ascii=False, indent=2, sort_keys=True) + "\n"
    if path:
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding="utf-8")
    else:
        sys.stdout.write(text)


def command_validate(args: argparse.Namespace) -> int:
    ds = dataset_mod.load_dataset(args.data)
    summary = dataset_mod.validate_dataset(ds)
    _write_json(args.out, summary)
    return 0


def command_score(args: argparse.Namespace) -> int:
    ds = dataset_mod.load_dataset(args.data)
    summary = dataset_mod.validate_dataset(ds)
    primary = _read_json(args.primary)
    repeats = _read_json(args.repeat) if args.repeat else None
    report: dict[str, Any] = {
        "dataset_fingerprint": summary["fingerprint"],
        "rule_version": summary["rule_version"],
        "experiment_48": score_experiment_48(ds, primary, repeat_runs=repeats),
    }
    if args.plan_a and args.plan_b:
        plan_a = _read_json(args.plan_a)
        plan_b = _read_json(args.plan_b)
        plan_repeats = _read_json(args.plan_repeat) if args.plan_repeat else None
        report["plan_ab_12"] = score_plan_ab(ds, plan_a, plan_b, repeat_runs=plan_repeats)
    _write_json(args.out, report)
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="agent_eval", description="LearnLoop M4 offline evaluator")
    sub = parser.add_subparsers(dest="command", required=True)

    p_val = sub.add_parser("validate", help="Validate frozen 48-sample dataset")
    p_val.add_argument("data", help="Path to data directory containing snapshots.json and samples.jsonl")
    p_val.add_argument("--out", help="Optional JSON output path")
    p_val.set_defaults(func=command_validate)

    p_score = sub.add_parser("score", help="Score 48-sample primary run and optional 12-sample A/B plans")
    p_score.add_argument("data", help="Path to data directory")
    p_score.add_argument("primary", help="Path to primary run records JSON list")
    p_score.add_argument("--repeat", help="Optional repeat run records JSON list (kept separate)")
    p_score.add_argument("--plan-a", help="Optional Group A direct-LLM 12-plan JSON list")
    p_score.add_argument("--plan-b", help="Optional Group B StudentAgent 12-plan JSON list")
    p_score.add_argument("--plan-repeat", help="Optional repeat runs for 12-plan stability JSON list")
    p_score.add_argument("--out", help="Optional JSON output path")
    p_score.set_defaults(func=command_score)

    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        return args.func(args)
    except (dataset_mod.DatasetValidationError, ValueError, FileNotFoundError) as exc:
        sys.stderr.write(f"error: {exc}\n")
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
