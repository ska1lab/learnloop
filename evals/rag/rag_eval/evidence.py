"""Standard-evidence matching based on canonical text ranges.

Chunk identifiers are intentionally ignored. A retrieved observation is mapped
only when its material, version and normalized text can be located in the
canonical source text; a positive range overlap with a standard-evidence quote
(or an allowed alternative) marks the evidence item as covered.
"""

from __future__ import annotations

import unicodedata
from typing import Any, Callable, Iterable


def normalize_text(text: str) -> str:
    if not isinstance(text, str):
        raise ValueError("text must be a string")
    folded = unicodedata.normalize("NFKC", text)
    folded = folded.replace("\u200b", "").replace("\ufeff", "")
    folded = folded.casefold()
    return " ".join(folded.split())


def find_ranges(haystack: str, needle: str) -> list[tuple[int, int]]:
    if not needle:
        return []
    ranges: list[tuple[int, int]] = []
    start = 0
    while True:
        found = haystack.find(needle, start)
        if found < 0:
            break
        ranges.append((found, found + len(needle)))
        start = found + 1
    return ranges


def _alternative_candidates(evidence: dict[str, Any]) -> list[dict[str, Any]]:
    primary = {
        "material_id": evidence.get("material_id"),
        "version": evidence.get("version"),
        "location": evidence.get("location"),
        "quote": evidence.get("quote"),
    }
    alternatives = evidence.get("alternatives", [])
    if not isinstance(alternatives, list):
        return [primary]
    return [primary] + [
        {
            "material_id": alt.get("material_id"),
            "version": alt.get("version"),
            "location": alt.get("location"),
            "quote": alt.get("quote"),
        }
        for alt in alternatives
        if isinstance(alt, dict)
    ]


def _observation_text(observation: Any) -> str:
    if not isinstance(observation, dict):
        raise ValueError("observation must be an object")
    material_id = observation.get("material_id")
    version = observation.get("version")
    text = observation.get("text")
    if not isinstance(material_id, str) or not isinstance(version, str):
        raise ValueError("observation requires material_id and version")
    if not isinstance(text, str):
        raise ValueError("observation requires text")
    return text


def observation_hits(
    evidence: dict[str, Any],
    observations: Iterable[dict[str, Any]],
    source_lookup: Callable[[str, str], str],
) -> bool:
    """Return True if any observation overlaps any allowed evidence range."""
    observations_by_version: dict[tuple[str, str], list[str]] = {}
    for observation in observations:
        text = normalize_text(_observation_text(observation))
        if not text:
            continue
        key = (observation["material_id"], observation["version"])
        observations_by_version.setdefault(key, []).append(text)

    for candidate in _alternative_candidates(evidence):
        material_id = candidate.get("material_id")
        version = candidate.get("version")
        quote = candidate.get("quote")
        if not isinstance(material_id, str) or not isinstance(version, str):
            continue
        if not isinstance(quote, str):
            continue
        normalized_quote = normalize_text(quote)
        observed = observations_by_version.get((material_id, version), [])
        if not normalized_quote or not observed:
            continue
        source = normalize_text(source_lookup(material_id, version))
        quote_ranges = find_ranges(source, normalized_quote)
        if not quote_ranges:
            continue
        for text in observed:
            for o_start, o_end in find_ranges(source, text):
                for q_start, q_end in quote_ranges:
                    if max(o_start, q_start) < min(o_end, q_end):
                        return True
    return False


def matched_evidence_ids(
    question: dict[str, Any],
    observations: Iterable[dict[str, Any]],
    source_lookup: Callable[[str, str], str],
) -> list[str]:
    observations = list(observations)
    hits: list[str] = []
    for evidence in question.get("standard_evidence", []):
        if observation_hits(evidence, observations, source_lookup):
            hits.append(evidence["evidence_id"])
    return hits


def observation_diagnostics(
    observations: Iterable[dict[str, Any]],
    source_lookup: Callable[[str, str], str],
) -> tuple[int, list[dict[str, Any]]]:
    """Count observations whose text cannot be located in the declared source.

    A context prefix or heading merged into observation.text makes the whole
    observation unmatched. The caller can surface this count instead of
    silently treating the candidate as an ordinary miss.
    """
    checked = 0
    unmatched: list[dict[str, Any]] = []
    for observation in observations:
        checked += 1
        material_id = observation.get("material_id") if isinstance(observation, dict) else None
        version = observation.get("version") if isinstance(observation, dict) else None
        text = observation.get("text") if isinstance(observation, dict) else None
        located = False
        if isinstance(material_id, str) and isinstance(version, str) and isinstance(text, str):
            normalized = normalize_text(text)
            if normalized:
                try:
                    source = normalize_text(source_lookup(material_id, version))
                except (KeyError, ValueError, OSError):
                    source = ""
                if source and find_ranges(source, normalized):
                    located = True
        if not located:
            unmatched.append(
                {
                    "material_id": material_id,
                    "version": version,
                }
            )
    return checked, unmatched
