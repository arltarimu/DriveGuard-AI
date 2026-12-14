"""Paired revision audit on identical timestamps, labels and detector modes."""
import csv
import json
import sys
from collections import Counter
from pathlib import Path


def index(files, keys, candidate=False):
    result = {}
    for file in files:
        with file.open(newline='') as stream:
            for row in csv.DictReader(stream):
                if candidate and row['version'] != 'candidate':
                    continue
                key = tuple(row[k] for k in keys)
                if key in result:
                    raise ValueError(f'duplicate {key}')
                result[key] = row
    if not result:
        raise ValueError('empty input')
    return result


def audit(before, after):
    key = ['clip', 'request_us', 'selected_pts_us']
    a, b = [index([p/'comparison.csv'], key) for p in (before, after)]
    c, d = [index(sorted(p.glob('*point-results.csv')),
                  key + ['y_px', 'side', 'expected_x_px'], True) for p in (before, after)]
    if a.keys() != b.keys() or c.keys() != d.keys():
        raise ValueError('different timestamps or labels')
    changes = Counter()
    for k in a:
        for field in ('visibility_limited', 'limit_reason', 'boosted', 'candidate_left',
                      'candidate_right', 'center_path', 'band'):
            if a[k][field] != b[k][field]:
                changes[field] += 1
    transitions = Counter((c[k]['outcome'], d[k]['outcome']) for k in c)
    shifts = [abs(float(c[k]['actual_x_px']) - float(d[k]['actual_x_px']))
              for k in c if c[k]['actual_x_px'] and d[k]['actual_x_px']]
    return dict(frames=len(a), points=len(c), changed_frames_by_field=changes,
                max_common_shift_px=round(max(shifts), 4) if shifts else None,
                transitions={f'{old} -> {new}': n for (old,new), n in transitions.items()},
                changed_labels=[dict(zip(key + ['y_px','side','expected_x_px'], k),
                                     before=c[k]['outcome'], after=d[k]['outcome'],
                                     error_px=d[k]['absolute_error_px'])
                                for k in c if c[k]['outcome'] != d[k]['outcome']])


if __name__ == '__main__':
    print(json.dumps(audit(Path(sys.argv[1]), Path(sys.argv[2])), indent=2))
