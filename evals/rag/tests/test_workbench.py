import hashlib
import json
import tempfile
import unittest
from pathlib import Path

import workbench as desk


class WorkbenchTest(unittest.TestCase):
    def test_trial_covers_all_types_without_changing_data(self):
        folder = desk.ROOT / "data"
        before = desk.dataset_fingerprint(folder)
        trial = desk.audit_data(folder, True)
        formal = desk.audit_data(folder, False)
        self.assertEqual(len({q["id"] for q in trial["rows"]}), 10)
        self.assertEqual(len({q["type"] for q in trial["rows"]}), 8)
        self.assertNotEqual(trial["key"], formal["key"])
        self.assertEqual(len(formal["rows"]), 120)
        self.assertEqual(desk.dataset_fingerprint(folder), before)
        self.assertNotIn("token", trial)

    def test_packet_identity_and_anonymity(self):
        rows = [dict(label=f"BLIND-{i:03}", question="test", reference_answer="text",
                     prior_turns=[], required_points=[], forbidden_content=[], grading_notes="test",
                     type="single_fact", candidate_answer="</script><script>test",
                     evidence=[], citations=[], status="COMPLETED") for i in range(1, 161)]
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "packet.jsonl"

            def load():
                raw = "\n".join(map(json.dumps, rows)).encode()
                path.write_bytes(raw)
                return desk.blind_data(path, hashlib.sha256(raw).hexdigest(), "TEST", "primary")

            self.assertNotIn("</script><script>test", desk.render(load()))
            with self.assertRaises(ValueError):
                desk.blind_data(path, "wrong", "TEST", "primary")
            rows[0]["group"] = "test"
            with self.assertRaises(ValueError):
                load()
            rows[0] = rows[1]
            with self.assertRaises(ValueError):
                load()
            rows.pop()
            with self.assertRaises(ValueError):
                load()
