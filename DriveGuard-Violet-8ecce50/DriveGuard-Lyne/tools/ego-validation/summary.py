"""KITTI sequences 00-10. One second using recorded timestamps."""
import csv
import json
import math
import statistics
import sys
from pathlib import Path


def metrics(rows):
    def score(turning):
        lateral, distance = [], []
        for r in rows:
            dx = r['right_m'] - (r['predicted_right_m'] if turning else 0)
            dz = r['forward_m'] - r['predicted_forward_m' if turning else 'straight_forward_m']
            if turning == 'trend':
                dx = r['right_m'] - r['adjusted_right_m']
                dz = r['forward_m'] - r['adjusted_forward_m']
            if turning == 'yaw':
                dx = r['right_m'] - r['turn_right_m']
                dz = r['forward_m'] - r['turn_forward_m']
            lateral.append(abs(dx))
            distance.append(math.hypot(dx,dz))
        return dict(lateral_p95_m=round(sorted(lateral)[math.ceil(.95*len(rows))-1],3),
                    lateral_mean_m=round(statistics.mean(lateral),3),
                    position_mean_m=round(statistics.mean(distance),3),
                    position_p95_m=round(sorted(distance)[math.ceil(.95*len(rows))-1],3))
    return dict(n=len(rows), straight=score(False), constant_turn=score(True),
                yaw_adjusted=score('yaw'), yaw_applied=sum(r['yaw_trend'] != 0 for r in rows),
                adjusted=score('trend'), applied=sum(r['acceleration'] != 0 for r in rows))



def report(data, eligible):
    return dict(eligible=eligible, skipped=eligible-len(data), all=metrics(data),
                turn=metrics([r for r in data if abs(r['yaw_left_rad_s'])>=.1]),
                low_turn=metrics([r for r in data if abs(r['yaw_left_rad_s'])<.1]))

root = Path(sys.argv[1])
results = {}
pool = []
count = 0
for i in range(11):
    path = root / f'{i:02}'
    with (path/'positions.csv').open() as source:
        data = [{k:float(v) for k,v in r.items()} for r in csv.DictReader(source)]
    eligible = len((path/'poses.txt').read_text().splitlines())-13
    results[path.name] = dict(eligible=eligible, skipped=eligible-len(data), **metrics(data))
    if i:
        pool.extend(data)
        count+=eligible
print(json.dumps(dict(sequences=results, additional_01_10=report(pool,count)),indent=2))
