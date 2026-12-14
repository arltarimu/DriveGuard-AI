"""Compare the displayed lane midpoint with manual paint centers, not ego trajectory."""
import csv
import json
from pathlib import Path
from statistics import mean
import sys

from score import image_x


def measure(folder):
    with (folder/'comparison.csv').open() as f:
        frames = {(Path(r['clip']).stem, r['request_us']):r for r in csv.DictReader(f)}
    labels = {}
    for path in sorted(folder.glob('*point-results.csv')):
        with path.open() as f:
            for r in csv.DictReader(f):
                if r['version']=='candidate':
                    key = r['clip'],r['request_us'],int(r['y_px'])
                    labels.setdefault(key,{})[r['side']] = float(r['expected_x_px'])
    errors = []
    paired = 0
    for (clip,time,y), sides in labels.items():
        if len(sides)!=2:
            continue
        paired += 1
        row = frames[clip,time]
        line = row['center_path']
        if bool(line) != (row['band']=='true'):
            raise ValueError('Center and band disagree')
        actual = image_x(line,y)
        if actual is None:
            continue
        boundaries = [image_x(row[k],y) for k in ('candidate_left','candidate_right')]
        if None in boundaries or abs(mean(boundaries)-actual)>1e-5:
            raise ValueError('Center outside observed geometry')
        errors.append(abs(actual-mean(sides.values())))
    if not paired:
        raise ValueError('No paired reference marks')
    return dict(paired=paired, displayed=len(errors), missing=paired-len(errors),
                within10=sum(x<=10 for x in errors),
                mean_error_px=round(mean(errors),3) if errors else None)


if __name__=='__main__':
    print(json.dumps({Path(p).name:measure(Path(p)) for p in sys.argv[1:]},indent=2))
