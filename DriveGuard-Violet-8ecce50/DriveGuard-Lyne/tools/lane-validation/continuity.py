"""Measure short-term screen movement, including genuine motion. No ground truth implied."""
import csv
import json
from statistics import mean, median
import sys

from score import image_x


def measure(rows):
    residuals = []
    for triple in zip(rows, rows[1:], rows[2:]):
        if len({r['clip'] for r in triple}) != 1:
            continue
        a,b,c = [int(r['selected_pts_us']) for r in triple]
        if not (0 < b-a <= 500000 and 0 < c-b <= 500000):
            continue
        for side in ('candidate_left','candidate_right'):
            for y in (168,190,213,236):
                start, middle, end = [image_x(r[side],y) for r in triple]
                if None not in (start,middle,end):
                    residuals.append(abs(middle - start - (end-start)*(b-a)/(c-a)))
    return dict(triples=len(residuals), mean_px=round(mean(residuals),3),
                median_px=round(median(residuals),3))


if __name__ == '__main__':
    with open(sys.argv[1], newline='') as f:
        print(json.dumps(measure(list(csv.DictReader(f)))))
