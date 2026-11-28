"""Tests for update_manifest.py (run: python3 tools/test_update_manifest.py)."""
import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import update_manifest  # noqa: E402


class ManifestTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.apk = self.dir / "caduceus-v0.2.1.apk"
        self.apk.write_bytes(b"apk bytes")

    def test_writes_the_shape_the_app_reads(self):
        out = self.dir / "update.json"
        self.assertEqual(0, update_manifest.main(["5", "0.2.1", str(self.apk), str(out)]))
        data = json.loads(out.read_text(encoding="utf-8"))
        self.assertEqual(
            {"versionCode": 5, "versionName": "0.2.1", "apk": "caduceus-v0.2.1.apk",
             "sha256": hashlib.sha256(b"apk bytes").hexdigest(), "size": 9},
            data,
        )

    def test_rejects_what_the_app_would_reject(self):
        with self.assertRaises(ValueError):
            update_manifest.manifest(0, "0.2.1", self.apk)
        with self.assertRaises(ValueError):
            update_manifest.manifest(5, "v0.2.1", self.apk)
        bad = self.dir / "bad name.apk"
        bad.write_bytes(b"x")
        with self.assertRaises(ValueError):
            update_manifest.manifest(5, "0.2.1", bad)
        empty = self.dir / "empty.apk"
        empty.write_bytes(b"")
        with self.assertRaises(ValueError):
            update_manifest.manifest(5, "0.2.1", empty)


if __name__ == "__main__":
    unittest.main()
