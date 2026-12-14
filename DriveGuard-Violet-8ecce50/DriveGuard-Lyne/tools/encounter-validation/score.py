"""KITTI tracking 00-20. Label geometry input isolates motion logic from detection."""
import collections
import json
import math
from pathlib import Path
import statistics
import subprocess
import sys
import zipfile


def lines(z, folder, seq):
    with z.open(f'training/{folder}/{seq:04}.txt') as f:
        for line in f:
            yield line.decode().split()


def examples(root, image, sequences=range(21)):
    with zipfile.ZipFile(root/'oxts.zip') as oz, zipfile.ZipFile(root/'label_2.zip') as lz:
        with zipfile.ZipFile(root/'calib.zip') as cz:
            cameras = [list(map(float,next(r for r in lines(cz,'calib',i) if r[0]=='P2:')[1:])) for i in range(21)]
        for seq in sequences:
            p = cameras[seq]
            pixels = {}
            sensors = [(float(r[8]),float(r[22])) for r in lines(oz,'oxts',seq)]
            tracks = collections.defaultdict(dict)
            for r in lines(lz,'label_02',seq):
                if r[2] in ('Car','Van','Truck','Cyclist','Pedestrian') and int(r[1]) >= 0:
                    u = ((float(r[6])+float(r[8]))/2-p[2])/p[0]
                    v = (float(r[9])-p[6])/p[5]
                    pixels[r[1],int(r[0])] = (.5+u/2,.5+v/2)
                    tracks[r[1]][int(r[0])] = (float(r[13]),float(r[15]))
            for identity,track in tracks.items():
                for i in sorted(track):
                    if i<6 or i>=len(sensors) or any(t not in track for t in range(i-6,i+1)):
                        continue
                    x,z = track[i]
                    if not (1.8 < abs(x) <= 12 and 2 <= z <= 40):
                        continue
                    history = [pixels[identity,t] if image else track[t] for t in range(i-6,i+1,2)]
                    features = [v for pair in history+sensors[i-6:i+1] for v in pair]
                    actual = False
                    complete = True
                    for t in range(i+1,i+11):
                        if t not in track:
                            complete = False
                            break
                        if abs(track[t][0])<=1.8 and 0<=track[t][1]<=5:
                            actual = True
                    yield features+[int(image)], actual if complete or actual else None, track[i+10] if complete else None,(x,z),(seq,identity)


def evaluate(root, cp, image, sequences=range(21), height=1.65, pitch=0.):
    data = list(examples(root, image, sequences))
    raw = ''.join(','.join(map(str,features))+'\n' for features,*_ in data)
    predictions = subprocess.run(['java','-cp',cp,'com.lyne.adas.l1.replay.CompareKt',str(height),str(pitch)],
                                 input=raw, text=True, capture_output=True, check=True).stdout.splitlines()
    assert data and len(data)==len(predictions)
    counts = collections.Counter(dict(tp=0,tn=0,fp=0,fn=0,skipped_positive=0,skipped_negative=0))
    errors,hold = [],[]
    positives, proposed, wrong = set(), set(), set()
    for (_,actual,end,initial,track),line in zip(data,predictions):
        if actual:
            positives.add(track)
        if actual is None:
            counts['unknown_future'] += 1
            continue
        if line=='skip':
            counts['skipped_positive' if actual else 'skipped_negative'] += 1
            continue
        t,x,z = map(float,line.split(','))
        if t >= 0:
            proposed.add(track)
            if not actual:
                wrong.add(track)
        counts[('t' if (t>=0)==actual else 'f')+('p' if t>=0 else 'n')] += 1
        if end is None:
            continue
        errors.append(math.dist(end,(x,z)))
        hold.append(math.dist(end,initial))
    return dict(windows=len(data), endpoints=len(errors), counts=counts,
                unique_tracks=dict(positive=len(positives), proposed=len(proposed), with_false_positive=len(wrong)),
                mean_endpoint_error_m=round(statistics.mean(errors),3),
                hold_mean_endpoint_error_m=round(statistics.mean(hold),3))


if __name__=='__main__':
    print(json.dumps({name:evaluate(Path(sys.argv[1]),sys.argv[2],image) for name,image in [("reference3d",False),("box2d",True)]}, indent=2))
