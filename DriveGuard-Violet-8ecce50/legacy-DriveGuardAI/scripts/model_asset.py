"""Verify the bundled detector, or provision it from the pinned upstream URL."""
import argparse
import hashlib
import json
from pathlib import Path
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
SPEC = json.loads((ROOT / "models/efficientdet-lite0.json").read_text(encoding="utf-8"))


def check(data):
    if len(data) != SPEC["bytes"] or hashlib.sha256(data).hexdigest() != SPEC["sha256"]:
        raise ValueError("Model size or SHA-256 mismatch.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fetch-if-missing", action="store_true")
    args = parser.parse_args()
    target = ROOT / SPEC["asset"]
    if target.exists():
        check(target.read_bytes())
    elif args.fetch_if_missing:
        with urlopen(SPEC["source"], timeout=30) as source:
            data = source.read(SPEC["bytes"] + 1)
        check(data)
        with target.open("xb") as output:
            output.write(data)
    else:
        parser.error("Model asset not found. Run with --fetch-if-missing to restore it.")
    print(SPEC["sha256"], target)


if __name__ == "__main__":
    main()
