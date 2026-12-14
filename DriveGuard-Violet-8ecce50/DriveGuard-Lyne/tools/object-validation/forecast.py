"""Compare 0.5 s projections with subsequent observations, never ground truth."""
from pathlib import Path
import json
import math
import statistics
import sys


def pixel_error(p, q):
    return math.hypot(480*(p[0]-q[0]), 270*(p[1]-q[1]))


def evaluate(path):
    rows = list(map(json.loads, Path(path).read_text().splitlines()))
    if not rows or any(b['pts_ms'] <= a['pts_ms'] for a,b in zip(rows, rows[1:])):
        raise ValueError('missing or unordered timestamps')
    eligible = emitted = 0
    errors, stationary = [], []
    for i, row in enumerate(rows):
        for hit in row['tracks']:
            if not hit['confirmed']:
                continue
            eligible += 1
            pred = hit['future_half_second']
            if pred is None:
                continue
            emitted += 1
            for future in rows[i+1:]:
                target = next((t for t in future['tracks'] if t['id']==hit['id']
                               and t['class']==hit['class']), None)
                dt = future['pts_ms']-row['pts_ms']
                if not target or dt > 570:
                    break
                if dt >= 430:
                    observed = target['trail'][-1]
                    errors.append(pixel_error(pred, observed))
                    stationary.append(pixel_error(hit['trail'][-1], observed))
                    break
    return dict(clip=Path(path).stem, confirmed=eligible, predictions=emitted,
                comparable=len(errors), within10=sum(x<=10 for x in errors),
                median_px=round(statistics.median(errors),2) if errors else None,
                hold_px=round(statistics.median(stationary),2) if errors else None,
                improved=sum(a<b for a,b in zip(errors,stationary)))


if __name__ == '__main__':
    print(json.dumps([evaluate(p) for p in sys.argv[1:]],indent=2))
