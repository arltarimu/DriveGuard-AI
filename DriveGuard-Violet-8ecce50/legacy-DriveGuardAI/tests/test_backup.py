import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from zipfile import ZipFile

from pc.verify_backup import verify


class BackupTest(unittest.TestCase):
    def create(self, path, contents=b"sample", manifest=True, extra=False):
        name = "videos/dg-1700000000-157a5643-223a-4e51-9e8d-a47d0e60925c.protected.mp4"
        with ZipFile(path, "w") as archive:
            archive.writestr(name, contents)
            if manifest:
                archive.writestr("manifest.json", json.dumps({"schema": 1, "files": [
                    {"path": name, "size": 6, "sha256": hashlib.sha256(b"sample").hexdigest()}
                ]}))
            if extra:
                archive.writestr("../outside", b"surprise")

    def test_verifies_payload_without_extracting(self):
        with tempfile.TemporaryDirectory() as tmp:
            archive = Path(tmp) / "stored.zip"
            self.create(archive)
            self.assertEqual(verify(archive)["video_clips"], 1)
            self.assertEqual(list(Path(tmp).iterdir()), [archive])

    def test_rejects_changed_bytes_even_with_same_size(self):
        with tempfile.TemporaryDirectory() as tmp:
            archive = Path(tmp) / "modified.zip"
            self.create(archive, contents=b"tamper")
            with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
                verify(archive)

    def test_rejects_interrupted_and_unlisted_entries(self):
        with tempfile.TemporaryDirectory() as tmp:
            archive = Path(tmp) / "interrupted.zip"
            self.create(archive, manifest=False)
            with self.assertRaisesRegex(ValueError, "manifest"):
                verify(archive)
            self.create(archive, extra=True)
            with self.assertRaisesRegex(ValueError, "unexpected files"):
                verify(archive)
