import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import sync


class LabelTest(unittest.TestCase):
    def setUp(self):
        self.items = sync.catalogue()

    def test_empty_repository(self):
        self.assertEqual(list(sync.plan(self.items, [])), [("missing", item) for item in self.items])

    def test_existing_and_unrelated_untouched(self):
        current = [dict(self.items[0], name=self.items[0]["name"].upper(), color="FFFFFF"),
                   dict(self.items[1], name="legacy")]
        result = list(sync.plan(self.items[:2], current))
        self.assertEqual([status for status, _ in result], ["preserve-drift", "missing"])

    def test_invalid_or_duplicate_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "labels.json"
            for extra in [self.items[0], dict(self.items[1], color="xyz"), dict(self.items[1], name="bad")]:
                path.write_text(json.dumps([self.items[0], extra]), encoding="utf-8")
                with self.assertRaises(ValueError):
                    sync.catalogue(path)

    @patch("sync.subprocess.run")
    @patch("sync.subprocess.check_output")
    def test_preview_and_idempotent_creation(self, read, write):
        read.return_value = "\n".join(json.dumps(item) for item in self.items[1:])
        sync.sync()
        write.assert_not_called()
        self.assertIn("--paginate", read.call_args.args[0])
        sync.sync(apply=True)
        args = write.call_args.args[0]
        self.assertEqual(args[:4], ["gh", "label", "create", self.items[0]["name"]])
        self.assertNotIn("--force", args)
        read.return_value += "\n" + json.dumps(self.items[0])
        sync.sync(apply=True)
        self.assertEqual(write.call_count, 1)

    @patch("sync.subprocess.run")
    @patch("sync.subprocess.check_output", side_effect=subprocess.CalledProcessError(1, ["gh"]))
    def test_no_write_when_read_fails(self, read, write):
        with self.assertRaises(subprocess.CalledProcessError):
            sync.sync(apply=True)
        write.assert_not_called()
