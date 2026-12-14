"""Verify a DriveGuard recordings backup without extracting any of its entries."""

import argparse
import hashlib
import json
from pathlib import Path
import re
from zipfile import BadZipFile, ZipFile

ALLOWED_PATH = re.compile(r"(?:videos/dg-[0-9]{1,19}-[0-9a-f-]{36}(?:\.protected)?\.mp4|events/impacts\.json)")
MAX_TOTAL = 600 * 1024 * 1024


def verify(path: Path) -> dict:
    with ZipFile(path) as archive:
        by_name = {entry.filename: entry for entry in archive.infolist()}
        if len(by_name) != len(archive.infolist()) or "manifest.json" not in by_name:
            raise ValueError("Backup manifest is missing or the archive has duplicate entries.")
        if by_name["manifest.json"].file_size > 1024 * 1024:
            raise ValueError("Backup manifest is too large.")
        manifest = json.loads(archive.read("manifest.json"))
        if type(manifest) is not dict or manifest.get("schema") != 1 or type(manifest.get("files")) is not list:
            raise ValueError("Unsupported backup manifest.")
        expected = {"manifest.json"}
        total = 0
        for row in manifest["files"]:
            if type(row) is not dict:
                raise ValueError("Invalid backup entry.")
            name = row.get("path")
            size = row.get("size")
            checksum = row.get("sha256")
            if (type(name) is not str or not ALLOWED_PATH.fullmatch(name) or name in expected
                    or type(size) is not int or size <= 0
                    or type(checksum) is not str or not re.fullmatch(r"[0-9a-f]{64}", checksum)):
                raise ValueError("Invalid or duplicate backup entry.")
            expected.add(name)
            total += size
            if total > MAX_TOTAL or name not in by_name or by_name[name].file_size != size:
                raise ValueError(f"Backup entry has an unexpected size or is missing: {name}")
            digest = hashlib.sha256()
            with archive.open(by_name[name]) as source:
                while chunk := source.read(64 * 1024):
                    digest.update(chunk)
            if digest.hexdigest() != checksum:
                raise ValueError(f"SHA-256 mismatch: {name}")
        if set(by_name) != expected or not any(name.startswith("videos/") for name in expected):
            raise ValueError("Backup has unexpected files or contains no video clips.")

    return {"archive": str(path), "video_clips": sum(n.startswith("videos/") for n in expected),
            "impact_journal": "events/impacts.json" in expected, "verified_payload_bytes": total, "sha256_verified": True}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("zip_path", type=Path)
    args = parser.parse_args()
    try:
        print(json.dumps(verify(args.zip_path), ensure_ascii=False, indent=2))
    except (BadZipFile, OSError, ValueError, TypeError, RuntimeError) as error:
        parser.exit(1, f"Backup could not be verified: {error}\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
