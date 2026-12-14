"""Retrospective sensitivity study. Never export fitted parameters to the phone."""
from collections import defaultdict
import json
import math
from pathlib import Path
from statistics import mean, median
import sys
import zipfile

from score import evaluate, lines


def points(root, sequences):
    with zipfile.ZipFile(root/'calib.zip') as cz, zipfile.ZipFile(root/'label_2.zip') as lz:
        for seq in sequences:
            p = list(map(float,next(r for r in lines(cz,'calib',seq) if r[0]=='P2:')[1:]))
            for r in lines(lz,'label_02',seq):
                if r[2] not in ('Car','Truck','Van','Cyclist','Pedestrian') or int(r[1])<0:
                    continue
                z = float(r[15])
                if 5 <= z <= 35 and float(r[3])==0 and int(r[4])==0:
                    yield (seq,r[1]), (float(r[9])-p[6])/p[5], z


def fit(rows):
    tracks = defaultdict(list)
    for key,v,z in rows:
        tracks[key].append(math.degrees(math.atan2(1.65,z)-math.atan(v)))
    return median(median(values) for values in tracks.values()),len(tracks)


def estimate(v,h,deg):
    a = math.radians(deg)
    down = math.sin(a)+v*math.cos(a)
    if down > .01:
        z = h*(math.cos(a)-v*math.sin(a))/down
        if 2 <= z <= 40:
            return z


def stats(errors):
    return dict(n=len(errors), mae_m=round(mean(errors),3),
                p95_m=round(sorted(errors)[math.ceil(.95*len(errors))-1],3))


def run(root,cp):
    pitch,n = fit(points(root,range(11)))
    test = range(11,21)
    rows = list(points(root,test))
    cases = dict(base=(1.65,0.), fitted=(1.65,pitch), low=(1.55,0.), high=(1.75,0.),
                 up=(1.65,-.5), down=(1.65,.5))
    pred = {k:[estimate(v,*params) for _,v,z in rows] for k,params in cases.items()}
    common = [i for i in range(len(rows)) if all(p[i] is not None for p in pred.values())]
    result = {}
    for k,p in pred.items():
        pairs = [(abs(p[i]-rows[i][2]),rows[i][2]) for i in common]
        result[k] = dict(height_m=cases[k][0], pitch_deg=cases[k][1],
                         available=sum(x is not None for x in p),
                         paired=stats([e for e,z in pairs]),
                         abs_rel=round(mean(e/z for e,z in pairs),4),
                         near_lt15=stats([e for e,z in pairs if z<15]),
                         far_ge15=stats([e for e,z in pairs if z>=15]))
    # Descriptive diagnostics only. Never use evaluation labels to tune a case.
    by_sequence = {}
    for seq in test:
        subset = [i for i in common if rows[i][0][0]==seq]
        by_sequence[seq] = {k:stats([abs(pred[k][i]-rows[i][2]) for i in subset])
                            for k in ('base','fitted')}
    return dict(paired_by_sequence=by_sequence, fit_00_10_tracks=n, test_11_20_points=len(rows), distance=result,
                encounter={k:evaluate(root,cp,True,test,*cases[k]) for k in ('base','fitted')})


if __name__=='__main__':
    print(json.dumps(run(Path(sys.argv[1]),sys.argv[2]),indent=2))
