import csv
from pathlib import Path
import tempfile
import unittest

from training.train_surface import CLASSES, SPLITS, load_manifest


class ManifestTest(unittest.TestCase):
    def write_manifest(self, root, duplicate_session=False):
        manifest = root / "manifest.csv"
        with manifest.open("w", newline="") as stream:
            csv_writer = csv.writer(stream)
            csv_writer.writerow(["image", "session", "label", "split"])
            for split in SPLITS:
                for label in CLASSES:
                    filename = f"{split}-{label}.jpg"
                    (root / filename).write_bytes(filename.encode())
                    csv_writer.writerow([filename, "shared" if duplicate_session else split, label, split])
        return manifest

    def test_sessions_remain_in_one_split(self):
        with tempfile.TemporaryDirectory() as root:
            rows = load_manifest(self.write_manifest(Path(root)))
            self.assertEqual([len(rows[s]) for s in SPLITS], [len(CLASSES)] * len(SPLITS))
            with self.assertRaisesRegex(ValueError, "Session crosses data splits"):
                load_manifest(self.write_manifest(Path(root), duplicate_session=True))

    def test_duplicate_images_are_rejected_across_splits(self):
        with tempfile.TemporaryDirectory() as root:
            parent = Path(root)
            manifest = self.write_manifest(parent)
            (parent / "test-dry.jpg").write_bytes((parent / "train-dry.jpg").read_bytes())
            with self.assertRaisesRegex(ValueError, "Duplicate image"):
                load_manifest(manifest)
