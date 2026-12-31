"""Select PR checks and require matching evidence from reusable workflows."""

import json
import os
import subprocess
import sys

CHECKS = {"backend", "web", "mobile", "agent"}


def route(paths):
    selected = set()
    for path in paths:
        if path.startswith(".github/scripts/") or path == ".github/workflows/pr-gate.yml":
            return CHECKS.copy()
        if path == ".editorconfig":
            selected.update(("web", "mobile"))
        elif path.startswith(("backend/", "sql/")) or path == ".github/workflows/backend-ci.yml":
            selected.add("backend")
        elif path.startswith("web/") or path == ".github/workflows/web-ci.yml":
            selected.add("web")
        elif path.startswith("mobile/") or path == ".github/workflows/mobile-ci.yml":
            selected.add("mobile")
        else:
            selected.add("agent")
    if not selected:
        raise ValueError("Empty PR diff")
    return selected


def verify(needs):
    selection = needs.get("route", {})
    if selection.get("result") != "success":
        raise ValueError("PR routing did not succeed")
    selected = json.loads(selection.get("outputs", {}).get("selected", ""))
    if not isinstance(selected, list) or not selected or not set(selected) <= CHECKS:
        raise ValueError("Invalid check selection")
    for name in sorted(CHECKS):
        job = needs.get(name, {})
        expected = "success" if name in selected else "skipped"
        result = job.get("result")
        verified = job.get("outputs", {}).get("verified")
        if result != expected or (expected == "success" and verified != "success"):
            raise ValueError(f"{name}: expected={expected}, result={result}, verified={verified}")


if __name__ == "__main__":
    if sys.argv[1:] == ["route"]:
        # Disable rename detection so both paths participate, even across modules.
        diff = subprocess.check_output([
            "git", "diff", "--name-only", "--no-renames", "-z",
            f"{os.environ['BASE_SHA']}...{os.environ['HEAD_SHA']}", "--",
        ])
        selected = route(os.fsdecode(path) for path in diff.split(b"\0") if path)
        print("Selected checks:", ", ".join(sorted(selected)))
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
            print("selected=" + json.dumps(sorted(selected)), file=output)
    elif sys.argv[1:] == ["verify"]:
        verify(json.loads(os.environ["NEEDS"]))
    else:
        sys.exit("Expected route or verify")
