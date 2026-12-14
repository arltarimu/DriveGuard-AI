"""Check two dashboard-reflection episodes and surrounding clear frames in the public bend clip."""
import csv
import json
import sys
from collections import Counter
from pathlib import Path


def check(rows):
    counts = Counter()
    samples = {}
    for row in rows:
        reason = row['limit_reason']
        if (row['visibility_limited'] == 'true') != bool(reason):
            raise ValueError('Inconsistent limit reason')
        if reason and (row['candidate_left'] or row['candidate_right'] or row['band'] != 'false'):
            raise ValueError('Visible geometry on a suppressed sample')
        if row.get('boosted') == 'true':
            if reason or not row['candidate_left'] or not row['candidate_right'] or row['band'] != 'false':
                raise ValueError('Invalid low-light geometry')
            counts['BOOSTED_EDGES_ONLY'] += 1
            continue
        counts[reason or 'NO_LIMIT'] += 1
        if row['clip'] == 'bendfinal.rgb':
            samples[int(row['selected_pts_us'])] = reason
    for timestamp in (3800000, 4000000, 8800000, 9000000):
        if samples.get(timestamp) != 'REFLECTION':
            raise ValueError(f'Missing reflection suppression at {timestamp}')
    for timestamp in (1000000, 7000000, 10000000):
        if samples.get(timestamp) != '':
            raise ValueError(f'Unexpected suppression or missing observation at {timestamp}')
    return dict(requested_frames=sum(counts.values()), reasons=dict(counts),
                checked_reflections=4, checked_controls=3)


if __name__ == '__main__':
    with Path(sys.argv[1]).open(newline='') as f:
        print(json.dumps(check(csv.DictReader(f)), indent=2))
