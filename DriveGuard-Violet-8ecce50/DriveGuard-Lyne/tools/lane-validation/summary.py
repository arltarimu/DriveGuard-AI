"""Compare point coverage and tail errors without silently dropping missing rows."""
import csv
import json
import sys
from collections import Counter
from pathlib import Path


def summarize(directory):
    results = {}
    for path in sorted(Path(directory).glob('*point-results.csv')):
        with path.open(newline='') as f:
            rows = [r for r in csv.DictReader(f) if r['version']=='candidate']
        if not rows:
            raise ValueError(f"No candidate labels in {path}")
        errors = [float(r['absolute_error_px']) for r in rows if r['absolute_error_px']]
        results[path.name] = dict(n=len(rows), **Counter(r['outcome'] for r in rows),
                                  max_px=round(max(errors),2) if errors else None)
    if not results:
        raise ValueError(f"No scored files in {directory}")
    return results


if __name__ == '__main__':
    print(json.dumps({Path(p).name:summarize(p) for p in sys.argv[1:]}, indent=2))
