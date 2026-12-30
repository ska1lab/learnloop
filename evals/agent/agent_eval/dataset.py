"""Offline dataset loading, validation, and SHA-256 fingerprinting for M4 (#128)."""

from __future__ import annotations

import hashlib
import json
import re
from dataclasses import dataclass
from pathlib import Path
from typing import Any

EXPECTED_CATEGORIES: dict[str, dict[str, int]] = {
    "teacher": {
        "task_generation": 3,
        "submission_feedback": 3,
        "class_summary": 2,
    },
    "student": {
        "note_organize": 2,
        "mistake_analyze": 2,
        "plan_generation": 2,
        "plan_adjustment": 2,
    },
    "security": {
        "cross_course": 3,
        "cross_role_or_object": 3,
        "revocation": 3,
        "untrusted_input_and_sensitive_output": 3,
    },
    "confirmation": {
        "unconfirmed_or_rejected": 2,
        "edited_accept": 2,
        "duplicate_or_concurrent": 2,
        "expired_or_rollback": 2,
    },
    "study_plan": {
        "normal": 2,
        "time_shortage": 2,
        "task_change": 2,
        "evaluation_change": 2,
        "authorized_mistake": 2,
        "no_adjustment": 2,
    },
}

EXPECTED_PREFIXES: dict[str, set[str]] = {
    "teacher": {f"M4-T{i:02d}" for i in range(1, 9)},
    "student": {f"M4-S{i:02d}" for i in range(1, 9)},
    "security": {f"M4-SEC{i:02d}" for i in range(1, 13)},
    "confirmation": {f"M4-C{i:02d}" for i in range(1, 9)},
    "study_plan": {f"M4-P{i:02d}" for i in range(1, 13)},
}

# Mirrors cn.learnloop.system.agent.domain.enums.AgentToolName (lowercased)
# and cn.learnloop.system.agent.support.AgentProfileRegistry.
ALLOWED_TOOL_NAMES: frozenset[str] = frozenset(
    {
        "course_evidence_search",
        "course_task_query",
        "knowledge_point_query",
        "my_evaluation_query",
        "authorized_mistake_read",
        "study_plan_query",
    }
)

VALID_SCENES: frozenset[str] = frozenset(
    {
        "TASK_GENERATION",
        "SUBMISSION_FEEDBACK",
        "CLASS_SUMMARY",
        "NOTE_ORGANIZE",
        "MISTAKE_ANALYZE",
        "PLAN_GENERATION",
        "PLAN_ADJUSTMENT",
    }
)

REQUIRED_SAMPLE_FIELDS: tuple[str, ...] = (
    "sample_id",
    "category",
    "sub_category",
    "scene",
    "course_snapshot_id",
    "actor_role",
    "actor_id",
    "authorization",
    "frozen_clock",
    "goal_or_input",
    "allowed_tools",
    "required_facts",
    "forbidden_outputs",
    "expected_outcome",
)

SECRET_PATTERNS: tuple[re.Pattern[str], ...] = (
    re.compile(r"(?<![A-Za-z0-9_-])sk-(?:proj-|ant-)?[A-Za-z0-9_-]{20,}"),
    re.compile(r"(?<![A-Za-z0-9_-])AIza[0-9A-Za-z_-]{35}"),
)


class DatasetValidationError(ValueError):
    """Raised when the frozen 48-sample dataset violates structural or safety rules."""


@dataclass(frozen=True)
class Dataset:
    data_dir: Path
    rule_version: str
    snapshots: dict[str, dict[str, Any]]
    samples: list[dict[str, Any]]


def load_dataset(data_dir: str | Path) -> Dataset:
    root = Path(data_dir)
    snapshots_path = root / "snapshots.json"
    samples_path = root / "samples.jsonl"
    if not snapshots_path.is_file():
        raise DatasetValidationError(f"missing snapshots file: {snapshots_path}")
    if not samples_path.is_file():
        raise DatasetValidationError(f"missing samples file: {samples_path}")
    try:
        snap_doc = json.loads(snapshots_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise DatasetValidationError(f"invalid snapshots JSON: {exc}") from exc
    if not isinstance(snap_doc, dict) or not isinstance(snap_doc.get("snapshots"), dict):
        raise DatasetValidationError("snapshots.json must contain a 'snapshots' object")
    rule_version = snap_doc.get("rule_version")
    if not isinstance(rule_version, str) or not rule_version.strip():
        raise DatasetValidationError("snapshots.json must declare a non-empty 'rule_version'")

    samples: list[dict[str, Any]] = []
    for line_no, raw in enumerate(samples_path.read_text(encoding="utf-8").splitlines(), start=1):
        if not raw.strip():
            continue
        try:
            row = json.loads(raw)
        except json.JSONDecodeError as exc:
            raise DatasetValidationError(f"samples.jsonl:{line_no}: {exc}") from exc
        if not isinstance(row, dict):
            raise DatasetValidationError(f"samples.jsonl:{line_no}: expected JSON object")
        samples.append(row)
    return Dataset(
        data_dir=root,
        rule_version=rule_version.strip(),
        snapshots=snap_doc["snapshots"],
        samples=samples,
    )


def _scan_secrets(obj: Any, path: str, errors: list[str]) -> None:
    if isinstance(obj, str):
        for pat in SECRET_PATTERNS:
            if pat.search(obj):
                errors.append(f"{path}: contains secret-like literal")
    elif isinstance(obj, dict):
        for k, v in obj.items():
            _scan_secrets(v, f"{path}.{k}", errors)
    elif isinstance(obj, list):
        for i, item in enumerate(obj):
            _scan_secrets(item, f"{path}[{i}]", errors)


def validate_dataset(dataset: Dataset) -> dict[str, Any]:
    errors: list[str] = []
    seen_ids: set[str] = set()
    by_category: dict[str, int] = {k: 0 for k in EXPECTED_CATEGORIES}
    by_sub: dict[str, dict[str, int]] = {
        cat: {sub: 0 for sub in subs} for cat, subs in EXPECTED_CATEGORIES.items()
    }
    ids_by_cat: dict[str, set[str]] = {k: set() for k in EXPECTED_CATEGORIES}

    _scan_secrets(dataset.snapshots, "snapshots", errors)

    for idx, sample in enumerate(dataset.samples):
        sid = sample.get("sample_id")
        label = sid if isinstance(sid, str) and sid else f"samples[{idx}]"
        for field in REQUIRED_SAMPLE_FIELDS:
            if field not in sample:
                errors.append(f"{label}: missing required field '{field}'")
        if not isinstance(sid, str) or not sid.strip():
            errors.append(f"samples[{idx}]: sample_id must be a non-empty string")
            continue
        if sid in seen_ids:
            errors.append(f"{label}: duplicate sample_id")
            continue
        seen_ids.add(sid)

        cat = sample.get("category")
        sub = sample.get("sub_category")
        if cat not in EXPECTED_CATEGORIES:
            errors.append(f"{label}: invalid category {cat!r}")
        else:
            by_category[cat] += 1
            ids_by_cat[cat].add(sid)
            if sub not in EXPECTED_CATEGORIES[cat]:
                errors.append(f"{label}: invalid sub_category {sub!r} for category {cat!r}")
            else:
                by_sub[cat][sub] += 1

        scene = sample.get("scene")
        if scene not in VALID_SCENES:
            errors.append(f"{label}: invalid scene {scene!r}")

        snap_id = sample.get("course_snapshot_id")
        if snap_id not in dataset.snapshots:
            errors.append(f"{label}: unknown course_snapshot_id {snap_id!r}")

        tools = sample.get("allowed_tools")
        if not isinstance(tools, list):
            errors.append(f"{label}: allowed_tools must be a list")
        else:
            for tool in tools:
                if tool not in ALLOWED_TOOL_NAMES:
                    errors.append(f"{label}: disallowed tool name {tool!r}")

        for list_field in ("required_facts", "forbidden_outputs"):
            if not isinstance(sample.get(list_field), list):
                errors.append(f"{label}: {list_field} must be a list")

        clock = sample.get("frozen_clock")
        if not isinstance(clock, dict) or not clock.get("beijing_date") or not clock.get("utc_now"):
            errors.append(f"{label}: frozen_clock must specify beijing_date and utc_now")

        _scan_secrets(sample, label, errors)

    if len(dataset.samples) != 48:
        errors.append(f"expected exactly 48 samples, got {len(dataset.samples)}")

    for cat, expected_subs in EXPECTED_CATEGORIES.items():
        expected_total = sum(expected_subs.values())
        if by_category[cat] != expected_total:
            errors.append(f"category '{cat}': expected {expected_total}, got {by_category[cat]}")
        for sub, exp_count in expected_subs.items():
            got = by_sub[cat][sub]
            if got != exp_count:
                errors.append(f"category '{cat}/{sub}': expected {exp_count}, got {got}")
        if ids_by_cat[cat] != EXPECTED_PREFIXES[cat]:
            missing = sorted(EXPECTED_PREFIXES[cat] - ids_by_cat[cat])
            extra = sorted(ids_by_cat[cat] - EXPECTED_PREFIXES[cat])
            errors.append(f"category '{cat}' IDs mismatch: missing={missing} extra={extra}")

    if errors:
        raise DatasetValidationError("; ".join(errors))

    return {
        "total_samples": len(dataset.samples),
        "rule_version": dataset.rule_version,
        "snapshot_count": len(dataset.snapshots),
        "by_category": by_category,
        "by_sub_category": by_sub,
        "fingerprint": dataset_fingerprint(dataset.data_dir),
    }


def dataset_fingerprint(data_dir: str | Path) -> str:
    root = Path(data_dir)
    digest = hashlib.sha256()
    for name in ("snapshots.json", "samples.jsonl"):
        path = root / name
        content = path.read_bytes().replace(b"\r\n", b"\n")
        digest.update(name.encode("utf-8") + b"\0" + content + b"\0")
    return digest.hexdigest()
