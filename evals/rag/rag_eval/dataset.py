"""Dataset loading, annotation hashing and validation.

The evaluator deliberately lives outside the application build. It reads only
local files below the supplied data directory and never contacts a database,
HTTP endpoint or model provider.
"""

from __future__ import annotations

import hashlib
import json
import re
import unicodedata
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path
from typing import Any

TYPE_COUNTS: dict[str, int] = {
    "single_fact": 25,
    "concept_explain": 20,
    "multi_evidence": 15,
    "applied_table_code": 10,
    "multi_turn": 10,
    "partial_evidence": 10,
    "no_evidence": 20,
    "conflict_version": 10,
}

EXPECTED_OUTCOMES = {
    "single_fact": "answered",
    "concept_explain": "answered",
    "multi_evidence": "answered",
    "applied_table_code": "answered",
    "multi_turn": "answered",
    "partial_evidence": "partially_answered",
    "no_evidence": "insufficient_evidence",
    "conflict_version": "answered",
}

REQUIRED_MATERIAL_FORMATS = {"pdf", "pptx", "docx", "txt", "md"}
REQUIRED_COURSES = {"C1", "C2", "C3", "C4"}
IDENTITIES = {"student", "teacher"}
DIFFICULTIES = {"easy", "medium", "hard"}
SPLITS = {"tuning", "test"}
ANNOTATION_STATUSES = {"draft", "verified"}
NEAR_DUPLICATE_QUESTION_JACCARD = 0.90
NEAR_DUPLICATE_ANSWER_JACCARD = 0.40

CONTENT_HASH_FIELDS = (
    "id",
    "type",
    "course",
    "identity",
    "scope",
    "difficulty",
    "series_id",
    "fact_keys",
    "question",
    "prior_turns",
    "expected_outcome",
    "reference_answer",
    "required_points",
    "forbidden_content",
    "grading_notes",
    "standard_evidence",
    "partial_gap",
    "absence_check",
)


class DatasetError(ValueError):
    """Raised when the evaluation dataset violates its frozen contract."""


@dataclass
class Dataset:
    data_dir: Path
    manifest: dict[str, Any]
    splits: dict[str, Any]
    questions: list[dict[str, Any]]
    _source_cache: dict[tuple[str, str], str] = field(default_factory=dict, repr=False)

    @property
    def materials(self) -> list[dict[str, Any]]:
        return self.manifest["materials"]

    def material(self, material_id: str, version: str) -> dict[str, Any]:
        for material in self.materials:
            if material["material_id"] != material_id:
                continue
            for item in material["versions"]:
                if item["version"] == version:
                    return item
        raise DatasetError(f"unknown material version: {material_id}@{version}")

    def source_text(self, material_id: str, version: str) -> str:
        key = (material_id, version)
        if key not in self._source_cache:
            item = self.material(material_id, version)
            path = _safe_join(self.data_dir, item["source"])
            self._source_cache[key] = path.read_text(encoding="utf-8")
        return self._source_cache[key]

    def split_for(self, question: dict[str, Any]) -> str:
        try:
            return self.splits["series"][question["series_id"]]
        except KeyError as exc:
            raise DatasetError(
                f"question {question.get('id')} uses unmapped series {question.get('series_id')}"
            ) from exc


def _safe_join(root: Path, relative: str) -> Path:
    if not isinstance(relative, str) or not relative:
        raise DatasetError("empty relative path")
    if Path(relative).is_absolute():
        raise DatasetError(f"absolute path not allowed: {relative}")
    base = root.resolve()
    target = (root / relative).resolve()
    try:
        target.relative_to(base)
    except ValueError as exc:
        raise DatasetError(f"path escapes data directory: {relative}") from exc
    return target


def _sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for block in iter(lambda: handle.read(65536), b""):
            digest.update(block)
    return digest.hexdigest()


def _canonical_json(value: Any) -> str:
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def annotation_content(question: dict[str, Any]) -> dict[str, Any]:
    return {key: question.get(key) for key in CONTENT_HASH_FIELDS}


def annotation_hash(question: dict[str, Any]) -> str:
    return hashlib.sha256(_canonical_json(annotation_content(question)).encode("utf-8")).hexdigest()


def normalize_for_duplicate(text: str) -> str:
    normalized = unicodedata.normalize("NFKC", text).casefold()
    return re.sub(r"[\W_]+", "", normalized, flags=re.UNICODE)


def _char_bigrams(text: str) -> set[str]:
    normalized = normalize_for_duplicate(text)
    if len(normalized) < 2:
        return {normalized} if normalized else set()
    return {normalized[index : index + 2] for index in range(len(normalized) - 1)}


def _jaccard(left: set[str], right: set[str]) -> float:
    if not left or not right:
        return 0.0
    return len(left & right) / len(left | right)


def load_dataset(data_dir: str | Path) -> Dataset:
    root = Path(data_dir)
    try:
        manifest = json.loads((root / "materials" / "manifest.json").read_text(encoding="utf-8"))
        splits = json.loads((root / "splits.json").read_text(encoding="utf-8"))
        questions: list[dict[str, Any]] = []
        with (root / "questions.jsonl").open(encoding="utf-8") as handle:
            for line_no, line in enumerate(handle, start=1):
                if not line.strip():
                    continue
                try:
                    questions.append(json.loads(line))
                except json.JSONDecodeError as exc:
                    raise DatasetError(f"questions.jsonl:{line_no}: {exc}") from exc
    except FileNotFoundError as exc:
        raise DatasetError(f"missing dataset file: {exc.filename}") from exc
    except json.JSONDecodeError as exc:
        raise DatasetError(f"invalid dataset JSON: {exc}") from exc
    return Dataset(root, manifest, splits, questions)


def _parse_iso_with_timezone(value: Any) -> bool:
    if not isinstance(value, str) or not value.strip():
        return False
    try:
        parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return False
    return parsed.tzinfo is not None


def _validate_manifest(root: Path, manifest: dict[str, Any], errors: list[str]) -> None:
    if manifest.get("schema_version") != 1:
        errors.append("manifest: schema_version must be 1")
    if manifest.get("dataset_id") != "E10":
        errors.append("manifest: dataset_id must be E10")
    materials = manifest.get("materials")
    if not isinstance(materials, list):
        errors.append("manifest: materials must be a list")
        return
    if not 20 <= len(materials) <= 30:
        errors.append(f"manifest: expected 20-30 materials, got {len(materials)}")
    ids: set[str] = set()
    formats: set[str] = set()
    courses: set[str] = set()
    for index, material in enumerate(materials):
        where = f"manifest.materials[{index}]"
        if not isinstance(material, dict):
            errors.append(f"{where}: must be an object")
            continue
        material_id = material.get("material_id")
        if not isinstance(material_id, str) or not material_id.startswith("E10-M"):
            errors.append(f"{where}: material_id must start with E10-M")
            continue
        if "smoke" in material_id.casefold():
            errors.append(f"{where}: smoke assets must stay outside the formal dataset")
        if material_id in ids:
            errors.append(f"{where}: duplicate material_id {material_id}")
        ids.add(material_id)
        title = material.get("title")
        if not isinstance(title, str) or not title.strip():
            errors.append(f"{where}: title is required")
        course = material.get("course")
        if course not in REQUIRED_COURSES:
            errors.append(f"{where}: course must be one of {sorted(REQUIRED_COURSES)}")
        else:
            courses.add(course)
        versions = material.get("versions")
        if not isinstance(versions, list) or not versions:
            errors.append(f"{where}: versions must be a non-empty list")
            continue
        seen_versions: set[str] = set()
        for v_index, version in enumerate(versions):
            v_where = f"{where}.versions[{v_index}]"
            if not isinstance(version, dict):
                errors.append(f"{v_where}: must be an object")
                continue
            label = version.get("version")
            if not isinstance(label, str) or not label.strip():
                errors.append(f"{v_where}: version is required")
            elif label in seen_versions:
                errors.append(f"{v_where}: duplicate version {label}")
            else:
                seen_versions.add(label)
            fmt = version.get("format")
            if fmt not in REQUIRED_MATERIAL_FORMATS:
                errors.append(f"{v_where}: unsupported format {fmt!r}")
            else:
                formats.add(fmt)
            source = version.get("source")
            file_name = version.get("file")
            sha = version.get("sha256")
            source_sha = version.get("source_sha256")
            source_path: Path | None = None
            file_path: Path | None = None
            for field_name, rel in (("source", source), ("file", file_name)):
                if not isinstance(rel, str) or not rel.strip():
                    errors.append(f"{v_where}: {field_name} path is required")
                    continue
                try:
                    path = _safe_join(root, rel)
                except DatasetError as exc:
                    errors.append(f"{v_where}: {exc}")
                    continue
                if field_name == "source":
                    source_path = path
                else:
                    file_path = path
                if not path.is_file():
                    errors.append(f"{v_where}: missing {field_name} file {rel}")
                elif path.suffix.lower().lstrip(".") not in REQUIRED_MATERIAL_FORMATS:
                    errors.append(f"{v_where}: unexpected {field_name} extension {path.suffix}")
            if file_path is not None and file_path.is_file():
                if not isinstance(sha, str) or not re.fullmatch(r"[0-9a-f]{64}", sha):
                    errors.append(f"{v_where}: sha256 must be 64 lowercase hex chars")
                elif sha != _sha256_file(file_path):
                    errors.append(f"{v_where}: sha256 does not match {file_name}")
                if fmt in REQUIRED_MATERIAL_FORMATS:
                    actual_format = file_path.suffix.lower().lstrip(".")
                    if actual_format != fmt:
                        errors.append(
                            f"{v_where}: format {fmt!r} does not match file extension "
                            f"{file_path.suffix!r}"
                        )
            if source_path is not None and source_path.is_file():
                if not isinstance(source_sha, str) or not re.fullmatch(r"[0-9a-f]{64}", source_sha):
                    errors.append(f"{v_where}: source_sha256 must be 64 lowercase hex chars")
                elif source_sha != _sha256_file(source_path):
                    errors.append(f"{v_where}: source_sha256 does not match {source}")
                if not source_path.read_text(encoding="utf-8").strip():
                    errors.append(f"{v_where}: source file is empty")
    if formats != REQUIRED_MATERIAL_FORMATS:
        errors.append(f"manifest: must cover formats {sorted(REQUIRED_MATERIAL_FORMATS)}, got {sorted(formats)}")
    if courses != REQUIRED_COURSES:
        errors.append(f"manifest: must cover courses {sorted(REQUIRED_COURSES)}, got {sorted(courses)}")


def _validate_scope(
    dataset: Dataset,
    scope: Any,
    course: Any,
    where: str,
    errors: list[str],
) -> str | None:
    if not isinstance(scope, dict):
        errors.append(f"{where}: scope must be an object")
        return None
    mode = scope.get("mode")
    if mode not in {"all_course", "material"}:
        errors.append(f"{where}: unsupported scope mode {mode!r}")
        return None
    if mode == "material":
        ids = scope.get("material_ids")
        if not isinstance(ids, list) or not ids or not all(isinstance(i, str) and i for i in ids):
            errors.append(f"{where}: material scope requires non-empty material_ids")
        else:
            if len(set(ids)) != len(ids):
                errors.append(f"{where}: scope.material_ids contains duplicates")
            materials = {m.get("material_id"): m for m in dataset.materials}
            for material_id in ids:
                material = materials.get(material_id)
                if material is None:
                    errors.append(f"{where}: scope material {material_id} does not exist")
                elif material.get("course") != course:
                    errors.append(
                        f"{where}: scope material {material_id} belongs to course "
                        f"{material.get('course')}, not {course}"
                    )
    return mode


def _validate_absence(
    dataset: Dataset,
    terms: Any,
    course: str,
    scope: dict[str, Any] | None,
    where: str,
    errors: list[str],
) -> None:
    if not isinstance(terms, list) or not terms or not all(isinstance(t, str) and t.strip() for t in terms):
        errors.append(f"{where}: absent_terms must be a non-empty list of strings")
        return
    if scope and scope.get("mode") == "material":
        selected = set(scope.get("material_ids", []))
    else:
        selected = {m["material_id"] for m in dataset.materials if m.get("course") == course}
    sources: list[str] = []
    for material in dataset.materials:
        if material.get("material_id") not in selected:
            continue
        for version in material.get("versions", []):
            try:
                sources.append(dataset.source_text(material["material_id"], version["version"]))
            except (DatasetError, KeyError, OSError):
                continue
    for term in terms:
        folded = unicodedata.normalize("NFKC", term).casefold()
        for source in sources:
            if folded in unicodedata.normalize("NFKC", source).casefold():
                errors.append(f"{where}: absent term {term!r} unexpectedly appears in course material")
                break


def _validate_evidence(
    dataset: Dataset,
    evidence: Any,
    course: Any,
    scope: Any,
    where: str,
    errors: list[str],
) -> None:
    if not isinstance(evidence, list):
        errors.append(f"{where}: standard_evidence must be a list")
        return
    seen_ids: set[str] = set()
    for index, item in enumerate(evidence):
        e_where = f"{where}.standard_evidence[{index}]"
        if not isinstance(item, dict):
            errors.append(f"{e_where}: must be an object")
            continue
        if any("chunk" in str(key).casefold() for key in item):
            errors.append(f"{e_where}: standard evidence must not depend on chunk identifiers")
        evidence_id = item.get("evidence_id")
        if not isinstance(evidence_id, str) or not evidence_id.strip():
            errors.append(f"{e_where}: evidence_id is required")
        elif evidence_id in seen_ids:
            errors.append(f"{e_where}: duplicate evidence_id {evidence_id}")
        else:
            seen_ids.add(evidence_id)
        candidates = [
            {
                "material_id": item.get("material_id"),
                "version": item.get("version"),
                "location": item.get("location"),
                "quote": item.get("quote"),
            }
        ]
        alternatives = item.get("alternatives", [])
        if not isinstance(alternatives, list):
            errors.append(f"{e_where}: alternatives must be a list")
        else:
            for alt_index, alt in enumerate(alternatives):
                a_where = f"{e_where}.alternatives[{alt_index}]"
                if not isinstance(alt, dict):
                    errors.append(f"{a_where}: must be an object")
                    continue
                if any("chunk" in str(key).casefold() for key in alt):
                    errors.append(f"{a_where}: alternatives must not depend on chunk identifiers")
                candidates.append(
                    {
                        "material_id": alt.get("material_id"),
                        "version": alt.get("version"),
                        "location": alt.get("location"),
                        "quote": alt.get("quote"),
                    }
                )
        for c_index, candidate in enumerate(candidates):
            c_where = f"{e_where}" if c_index == 0 else f"{e_where}.alternatives[{c_index - 1}]"
            material_id = candidate["material_id"]
            version = candidate["version"]
            if not isinstance(material_id, str) or not isinstance(version, str):
                errors.append(f"{c_where}: material_id and version are required")
                continue
            material = next(
                (m for m in dataset.materials if m.get("material_id") == material_id), None
            )
            if material is None:
                errors.append(f"{c_where}: unknown material {material_id}")
                continue
            if material.get("course") != course:
                errors.append(
                    f"{c_where}: evidence material {material_id} belongs to course "
                    f"{material.get('course')}, not {course}"
                )
            versions = material.get("versions")
            current_version = (
                versions[-1].get("version")
                if isinstance(versions, list) and versions and isinstance(versions[-1], dict)
                else None
            )
            if isinstance(version, str) and current_version is not None and version != current_version:
                errors.append(
                    f"{c_where}: evidence version {version} is not current version "
                    f"{current_version} of {material_id}"
                )
            if isinstance(scope, dict) and scope.get("mode") == "material":
                scoped_ids = scope.get("material_ids")
                if isinstance(scoped_ids, list) and material_id not in scoped_ids:
                    errors.append(f"{c_where}: evidence material {material_id} is outside question scope")
            try:
                source = dataset.source_text(material_id, version)
            except (DatasetError, KeyError, OSError) as exc:
                errors.append(f"{c_where}: {exc}")
                continue
            location = candidate["location"]
            if not isinstance(location, str) or not location.strip():
                errors.append(f"{c_where}: location is required")
            quote = candidate["quote"]
            if not isinstance(quote, str) or not quote.strip():
                errors.append(f"{c_where}: quote is required")
                continue
            from .evidence import normalize_text

            if normalize_text(quote) not in normalize_text(source):
                errors.append(f"{c_where}: quote not found in {material_id}@{version} canonical source")


def _validate_questions(dataset: Dataset, errors: list[str]) -> None:
    questions = dataset.questions
    if len(questions) != 120:
        errors.append(f"questions: expected 120, got {len(questions)}")
    series_split = dataset.splits.get("series")
    if not isinstance(series_split, dict):
        errors.append("splits: series must be an object")
        series_split = {}
    for series, split in series_split.items():
        if split not in SPLITS:
            errors.append(f"splits.series[{series!r}]: invalid split {split!r}")

    seen_ids: set[str] = set()
    seen_questions: dict[str, str] = {}
    seen_answers: dict[str, str] = {}
    near_questions: dict[str, list[tuple[str, set[str]]]] = {split: [] for split in SPLITS}
    near_answers: dict[str, list[tuple[str, set[str]]]] = {split: [] for split in SPLITS}
    fact_splits: dict[str, tuple[str, str]] = {}
    quote_splits: dict[str, tuple[str, str]] = {}
    actual_type: dict[str, int] = {}
    actual_tuning_type: dict[str, int] = {}
    actual_tuning_course: dict[str, int] = {}
    actual_tuning_difficulty: dict[str, int] = {}
    used_series: set[str] = set()
    verified_count = 0

    for index, q in enumerate(questions):
        where = f"questions[{index}]"
        if not isinstance(q, dict):
            errors.append(f"{where}: must be an object")
            continue
        qid = q.get("id")
        if not isinstance(qid, str) or not qid.startswith("E10-Q"):
            errors.append(f"{where}: id must start with E10-Q")
            continue
        if qid in seen_ids:
            errors.append(f"{where}: duplicate id {qid}")
            continue
        seen_ids.add(qid)
        where = f"{qid}"
        qtype = q.get("type")
        if qtype not in TYPE_COUNTS:
            errors.append(f"{where}: unknown type {qtype!r}")
            continue
        actual_type[qtype] = actual_type.get(qtype, 0) + 1
        course = q.get("course")
        if course not in REQUIRED_COURSES:
            errors.append(f"{where}: invalid course {course!r}")
        if q.get("identity") not in IDENTITIES:
            errors.append(f"{where}: invalid identity {q.get('identity')!r}")
        scope = q.get("scope")
        _validate_scope(dataset, scope, course, where, errors)
        difficulty = q.get("difficulty")
        if difficulty not in DIFFICULTIES:
            errors.append(f"{where}: invalid difficulty {difficulty!r}")
        series_id = q.get("series_id")
        if not isinstance(series_id, str) or not series_id:
            errors.append(f"{where}: series_id is required")
        elif series_id not in series_split:
            errors.append(f"{where}: series_id {series_id!r} is missing from splits.series")
        else:
            used_series.add(series_id)
        split = series_split.get(series_id)
        if split in SPLITS:
            if split == "tuning" and isinstance(qtype, str):
                actual_tuning_type[qtype] = actual_tuning_type.get(qtype, 0) + 1
                actual_tuning_course[course] = actual_tuning_course.get(course, 0) + 1
                actual_tuning_difficulty[difficulty] = actual_tuning_difficulty.get(difficulty, 0) + 1
            for fact_key in q.get("fact_keys", []) if isinstance(q.get("fact_keys"), list) else []:
                if not isinstance(fact_key, str) or not fact_key:
                    continue
                previous = fact_splits.get(fact_key)
                if previous and previous[1] != split:
                    errors.append(
                        f"{where}: fact_key {fact_key!r} crosses splits ({previous[0]}={previous[1]}, {qid}={split})"
                    )
                else:
                    fact_splits[fact_key] = (qid, split)

        question_text = q.get("question")
        if not isinstance(question_text, str) or not question_text.strip():
            errors.append(f"{where}: question text is required")
        else:
            normalized = normalize_for_duplicate(question_text)
            if normalized in seen_questions:
                errors.append(f"{where}: duplicate normalized question text (also {seen_questions[normalized]})")
            else:
                if split in SPLITS:
                    other_split = "test" if split == "tuning" else "tuning"
                    grams = _char_bigrams(question_text)
                    matches = [
                        (_jaccard(grams, other_grams), other_qid)
                        for other_qid, other_grams in near_questions[other_split]
                    ]
                    matches = [item for item in matches if item[0] >= NEAR_DUPLICATE_QUESTION_JACCARD]
                    if matches:
                        similarity, other_qid = max(matches)
                        errors.append(
                            f"{where}: near-duplicate question (similarity {similarity:.3f} with {other_qid})"
                        )
                seen_questions[normalized] = qid
            if normalized and split in SPLITS:
                near_questions[split].append((qid, _char_bigrams(question_text)))

        fact_keys = q.get("fact_keys")
        if not isinstance(fact_keys, list) or not fact_keys or not all(
            isinstance(k, str) and k.strip() for k in fact_keys
        ):
            errors.append(f"{where}: fact_keys must be a non-empty list of strings")
        elif len(set(fact_keys)) != len(fact_keys):
            errors.append(f"{where}: fact_keys contains duplicates")

        if q.get("expected_outcome") != EXPECTED_OUTCOMES[qtype]:
            errors.append(
                f"{where}: expected_outcome must be {EXPECTED_OUTCOMES[qtype]} for {qtype}"
            )
        for field_name in ("reference_answer", "grading_notes"):
            if not isinstance(q.get(field_name), str) or not q[field_name].strip():
                errors.append(f"{where}: {field_name} is required")
        if qtype != "no_evidence" and isinstance(q.get("reference_answer"), str) and q[
            "reference_answer"
        ].strip():
            normalized_answer = normalize_for_duplicate(q["reference_answer"])
            if normalized_answer in seen_answers:
                errors.append(
                    f"{where}: duplicate normalized reference_answer "
                    f"(also {seen_answers[normalized_answer]})"
                )
            else:
                if normalized_answer:
                    if split in SPLITS:
                        other_split = "test" if split == "tuning" else "tuning"
                        grams = _char_bigrams(q["reference_answer"])
                        matches = [
                            (_jaccard(grams, other_grams), other_qid)
                            for other_qid, other_grams in near_answers[other_split]
                        ]
                        matches = [
                            item for item in matches if item[0] >= NEAR_DUPLICATE_ANSWER_JACCARD
                        ]
                        if matches:
                            similarity, other_qid = max(matches)
                            errors.append(
                                f"{where}: near-duplicate reference_answer "
                                f"(similarity {similarity:.3f} with {other_qid})"
                            )
                    seen_answers[normalized_answer] = qid
            if normalized_answer and split in SPLITS:
                near_answers[split].append((qid, _char_bigrams(q["reference_answer"])))
        for field_name in ("required_points", "forbidden_content"):
            value = q.get(field_name)
            if not isinstance(value, list) or not all(isinstance(v, str) and v.strip() for v in value):
                errors.append(f"{where}: {field_name} must be a list of non-empty strings")

        prior_turns = q.get("prior_turns")
        if not isinstance(prior_turns, list):
            errors.append(f"{where}: prior_turns must be a list")
        else:
            if qtype == "multi_turn" and not prior_turns:
                errors.append(f"{where}: multi_turn questions require prior_turns")
            for turn_index, turn in enumerate(prior_turns):
                if (
                    not isinstance(turn, dict)
                    or turn.get("role") not in {"user", "assistant"}
                    or not isinstance(turn.get("content"), str)
                    or not turn["content"].strip()
                ):
                    errors.append(f"{where}: prior_turns[{turn_index}] is invalid")

        evidence = q.get("standard_evidence")
        _validate_evidence(dataset, evidence, course, scope, where, errors)
        if isinstance(evidence, list) and split in SPLITS:
            for item in evidence:
                if not isinstance(item, dict):
                    continue
                alternatives = item.get("alternatives", [])
                candidates = [item] + (alternatives if isinstance(alternatives, list) else [])
                for candidate in candidates:
                    if not isinstance(candidate, dict):
                        continue
                    quote = candidate.get("quote")
                    if not isinstance(quote, str):
                        continue
                    normalized_quote = normalize_for_duplicate(quote)
                    if not normalized_quote:
                        continue
                    previous = quote_splits.get(normalized_quote)
                    if previous and previous[0] != qid and previous[1] != split:
                        errors.append(
                            f"{where}: shared standard evidence quote crosses splits "
                            f"({previous[0]}={previous[1]}, {qid}={split})"
                        )
                    elif previous is None:
                        quote_splits[normalized_quote] = (qid, split)
        if isinstance(evidence, list):
            if qtype == "no_evidence":
                if evidence:
                    errors.append(f"{where}: no_evidence questions must not carry standard_evidence")
            elif not evidence:
                errors.append(f"{where}: answerable questions require standard_evidence")
        absence = q.get("absence_check")
        if qtype in {"no_evidence", "partial_evidence"}:
            if not isinstance(absence, dict):
                errors.append(f"{where}: absence_check is required")
            else:
                for key in ("basis", "scope"):
                    if not isinstance(absence.get(key), str) or not absence[key].strip():
                        errors.append(f"{where}: absence_check.{key} is required")
                _validate_absence(dataset, absence.get("absent_terms"), course, scope, where, errors)
            if qtype == "partial_evidence":
                gap = q.get("partial_gap")
                if not isinstance(gap, str) or not gap.strip():
                    errors.append(f"{where}: partial_gap is required")
        else:
            if absence is not None:
                errors.append(f"{where}: absence_check is only allowed for no_evidence/partial_evidence")
            if q.get("partial_gap") is not None:
                errors.append(f"{where}: partial_gap is only allowed for partial_evidence")

        annotation = q.get("annotation")
        if not isinstance(annotation, dict):
            errors.append(f"{where}: annotation object is required")
            continue
        status = annotation.get("status")
        if status not in ANNOTATION_STATUSES:
            errors.append(f"{where}: annotation.status must be draft or verified")
            continue
        expected_hash = annotation_hash(q)
        if annotation.get("content_sha256") != expected_hash:
            errors.append(f"{where}: annotation.content_sha256 does not match question content")
        if status == "verified":
            verified_count += 1
            if not isinstance(annotation.get("verified_by"), str) or not annotation["verified_by"].strip():
                errors.append(f"{where}: verified annotation requires verified_by")
            if not _parse_iso_with_timezone(annotation.get("verified_at")):
                errors.append(f"{where}: verified annotation requires ISO timestamp with timezone")
            if annotation.get("verified_content_sha256") != expected_hash:
                errors.append(f"{where}: verified_content_sha256 must match current content hash")
        else:
            if annotation.get("verified_by") is not None or annotation.get("verified_at") is not None:
                errors.append(f"{where}: draft annotation must not claim human verification")
            if annotation.get("verified_content_sha256") is not None:
                errors.append(f"{where}: draft annotation must not carry verified_content_sha256")

    unused_series = set(series_split) - used_series
    if unused_series:
        errors.append(f"splits: unused series entries: {sorted(unused_series)[:5]}")
    actual_type_counts = {key: actual_type.get(key, 0) for key in TYPE_COUNTS}
    if actual_type_counts != TYPE_COUNTS:
        errors.append(f"questions: type counts must be {TYPE_COUNTS}, got {actual_type_counts}")


def _validate_splits(dataset: Dataset, errors: list[str]) -> None:
    splits = dataset.splits
    if splits.get("schema_version") != 1:
        errors.append("splits: schema_version must be 1")
    if splits.get("frozen") is not True:
        errors.append("splits: frozen must be true")
    targets = splits.get("targets")
    if not isinstance(targets, dict):
        errors.append("splits: targets must be an object")
        return
    series = splits.get("series")
    if not isinstance(series, dict):
        return
    counts = {name: 0 for name in SPLITS}
    by_type = {key: {name: 0 for name in SPLITS} for key in TYPE_COUNTS}
    by_course = {key: {name: 0 for name in SPLITS} for key in REQUIRED_COURSES}
    by_difficulty = {key: {name: 0 for name in SPLITS} for key in DIFFICULTIES}
    for q in dataset.questions:
        if not isinstance(q, dict):
            continue
        split = series.get(q.get("series_id"))
        if split not in SPLITS:
            continue
        counts[split] += 1
        if q.get("type") in by_type:
            by_type[q["type"]][split] += 1
        if q.get("course") in by_course:
            by_course[q["course"]][split] += 1
        if q.get("difficulty") in by_difficulty:
            by_difficulty[q["difficulty"]][split] += 1

    if targets.get("total") != 120 or targets.get("tuning") != 40 or targets.get("test") != 80:
        errors.append("splits.targets: total/tuning/test must be 120/40/80")
    if counts["test"] != 80 or counts["tuning"] != 40:
        errors.append(f"splits: actual tuning/test counts must be 40/80, got {counts['tuning']}/{counts['test']}")
    if targets.get("type_counts") != TYPE_COUNTS:
        errors.append("splits.targets.type_counts must match the frozen type distribution")

    def compare_map(name: str, actual: dict[str, Any]) -> None:
        target = targets.get(name)
        if not isinstance(target, dict):
            errors.append(f"splits.targets.{name} must be an object")
            return
        if sum(v for v in target.values() if isinstance(v, int)) != 40:
            errors.append(f"splits.targets.{name} must sum to 40")
        if any(not isinstance(v, int) or v < 0 for v in target.values()):
            errors.append(f"splits.targets.{name} values must be non-negative integers")
            return
        if set(target) != set(actual):
            errors.append(f"splits.targets.{name} keys must be {sorted(actual)}")
            return
        if actual != target:
            errors.append(f"splits.targets.{name} does not match actual tuning counts")

    if set(by_type) == set(TYPE_COUNTS):
        compare_map(
            "tuning_by_type",
            {key: by_type[key]["tuning"] for key in TYPE_COUNTS},
        )
    compare_map("tuning_by_course", {key: by_course[key]["tuning"] for key in REQUIRED_COURSES})
    compare_map("tuning_by_difficulty", {key: by_difficulty[key]["tuning"] for key in DIFFICULTIES})
    for key in TYPE_COUNTS:
        if by_type[key]["test"] <= 0 or by_type[key]["tuning"] <= 0:
            errors.append(f"splits: type {key} must have both tuning and test items")
    for key in REQUIRED_COURSES:
        if by_course[key]["tuning"] <= 0 or by_course[key]["test"] <= 0:
            errors.append(f"splits: course {key} must have both tuning and test items")


def validate_dataset(dataset: Dataset, *, require_verified: bool = False) -> dict[str, Any]:
    errors: list[str] = []
    _validate_manifest(dataset.data_dir, dataset.manifest, errors)
    _validate_questions(dataset, errors)
    _validate_splits(dataset, errors)
    verified = sum(
        1
        for q in dataset.questions
        if isinstance(q, dict)
        and isinstance(q.get("annotation"), dict)
        and q["annotation"].get("status") == "verified"
    )
    if require_verified and verified != len(dataset.questions):
        errors.append(
            f"formal dataset requires all {len(dataset.questions)} questions to be human-verified; "
            f"verified={verified}"
        )
    if errors:
        raise DatasetError("\n".join(errors))
    return {
        "dataset_id": dataset.manifest.get("dataset_id"),
        "materials": len(dataset.materials),
        "material_versions": sum(len(m["versions"]) for m in dataset.materials),
        "questions": len(dataset.questions),
        "verified": verified,
        "draft": len(dataset.questions) - verified,
        "split": {
            "tuning": dataset.splits["targets"]["tuning"],
            "test": dataset.splits["targets"]["test"],
        },
    }


def seal_annotation(
    data_dir: str | Path,
    question_id: str,
    reviewer: str,
    verified_at: str,
) -> dict[str, Any]:
    """Record a human verification seal. Must only be run by the human reviewer."""
    if not isinstance(reviewer, str) or not reviewer.strip():
        raise DatasetError("reviewer is required")
    if not _parse_iso_with_timezone(verified_at):
        raise DatasetError("verified_at must be an ISO timestamp with timezone")
    dataset = load_dataset(data_dir)
    question = next((q for q in dataset.questions if q.get("id") == question_id), None)
    if question is None:
        raise DatasetError(f"unknown question id: {question_id}")
    current_hash = annotation_hash(question)
    annotation = question.get("annotation")
    if not isinstance(annotation, dict):
        annotation = {}
    annotation.update(
        {
            "status": "verified",
            "content_sha256": current_hash,
            "verified_by": reviewer.strip(),
            "verified_at": verified_at,
            "verified_content_sha256": current_hash,
        }
    )
    question["annotation"] = annotation
    lines = [json.dumps(item, ensure_ascii=False, separators=(",", ":")) for item in dataset.questions]
    (Path(data_dir) / "questions.jsonl").write_text("\n".join(lines) + "\n", encoding="utf-8")
    return question


def dataset_fingerprint(data_dir: str | Path) -> str:
    root = Path(data_dir).resolve()
    digest = hashlib.sha256()
    for path in sorted(p for p in root.rglob("*") if p.is_file()):
        relative = path.relative_to(root).as_posix()
        digest.update(relative.encode("utf-8"))
        digest.update(b"\0")
        digest.update(path.read_bytes())
        digest.update(b"\0")
    return digest.hexdigest()
