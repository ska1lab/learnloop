import unittest

from pr_gate import CHECKS, route, verify


class GateTests(unittest.TestCase):
    def test_paths(self):
        for paths, expected in [
            (["backend/pom.xml"], {"backend"}),
            (["sql/migrations/V100.sql"], {"backend"}),
            (["web/a.ts"], {"web"}),
            (["mobile/a.vue"], {"mobile"}),
            ([".editorconfig"], {"web", "mobile"}),
            (["docs/example.md", ".claude/agents/a.md"], {"agent"}),
            (["README.md"], {"agent"}),
            (["scripts/learnloop-worktree.ps1"], {"agent"}),
            ([".github/workflows/web-ci.yml"], {"web"}),
            ([".github/workflows/pr-gate.yml"], CHECKS),
            ([".github/scripts/pr_gate.py"], CHECKS),
            (["unknown"], {"agent"}),
            (["web/old name.ts", "mobile/new\nname.ts", "docs/file"], {"web", "mobile", "agent"}),
        ]:
            with self.subTest(paths=paths):
                self.assertEqual(route(paths), expected)

    def setUp(self):
        self.needs = {key: {"result": "skipped"} for key in CHECKS}
        self.needs["route"] = {"result": "success", "outputs": {"selected": '["web"]'}}
        self.needs["web"] = {"result": "success", "outputs": {"verified": "success"}}

    def test_only_unselected_checks_may_skip(self):
        verify(self.needs)
        for key in ("web", "route"):
            for status in ("failure", "cancelled", "skipped", "unknown", ""):
                with self.subTest(key=key, status=status), self.assertRaises(ValueError):
                    verify({**self.needs, key: {"result": status}})

    def test_require_complete_evidence(self):
        for output in ("", "[]", '["unknown"]', '["backend","web"]', "null", "invalid"):
            with self.subTest(output=output), self.assertRaises(ValueError):
                verify({**self.needs, "route": {"result": "success", "outputs": {"selected": output}}})
        for status in ("", "failure", "skipped", "cancelled"):
            with self.subTest(status=status), self.assertRaises(ValueError):
                verify({**self.needs, "web": {"result": "success", "outputs": {"verified": status}}})
        with self.assertRaises(ValueError):
            verify({**self.needs, "mobile": {"result": "failure"}})
        del self.needs["web"]
        with self.assertRaises(ValueError):
            verify(self.needs)

    def test_empty_diff(self):
        with self.assertRaises(ValueError):
            route([])
