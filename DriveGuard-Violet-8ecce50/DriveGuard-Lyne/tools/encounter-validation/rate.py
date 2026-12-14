"""KITTI tracking: camera-axis average closing speed from box expansion."""
import collections
import json
import math
from pathlib import Path
from statistics import mean
import subprocess
import sys
import zipfile
from score import lines


def windows(root, sequences, offsets):
    with zipfile.ZipFile(root/'calib.zip') as cz, zipfile.ZipFile(root/'label_2.zip') as lz:
        for seq in sequences:
            p = list(map(float,next(r for r in lines(cz,'calib',seq) if r[0]=='P2:')[1:]))
            tracks = collections.defaultdict(dict)
            for r in lines(lz,'label_02',seq):
                if r[2] not in ('Car','Van','Truck','Cyclist','Pedestrian') or int(r[1])<0:
                    continue
                l,t,bx,b = map(float,r[6:10])
                x = .5+((l+bx)/2-p[2])/(2*p[0])
                y = .5+(b-p[6])/(2*p[5])
                tracks[r[1]][int(r[0])] = (x,y,(b-t)/(2*p[5]),float(r[15]),float(r[3])>0 or int(r[4])>0)
            for track in tracks.values():
                for i in track:
                    if any(j not in track for j in range(i-offsets[-1],i+1)):
                        continue
                    samples = [track[i-offsets[-1]+j] for j in offsets]
                    if not all(2<=s[3]<=40 for s in samples):
                        continue
                    features = [v for s in samples for v in s[:2]]+[s[2] for s in samples]+[1]
                    yield features,(samples[0][3]-samples[-1][3])/(offsets[-1]*.1),any(s[4] for s in samples)


def metrics(pairs):
    errors = sorted(abs(v-ref) for v,ref in pairs)
    moving = [(v,ref) for v,ref in pairs if abs(ref)>=1]
    return dict(n=len(errors),mae_mps=round(mean(errors),3),
                p95_mps=round(errors[math.ceil(.95*len(errors))-1],3),
                moving=len(moving),wrong_or_zero=sum(v*ref<=0 for v,ref in moving))


def evaluate(root,cp,sequences,mode):
    offsets = [0,2,5,7,10] if mode=="rate5" else [0,2,4,6]
    rows = list(windows(root,sequences,offsets))
    raw = ''.join(','.join(map(str,f))+'\n' for f,*_ in rows)
    result = subprocess.run(['java','-cp',cp,'com.lyne.adas.l1.replay.CompareKt','1.65','0',mode],
                            input=raw,text=True,capture_output=True,check=True).stdout.splitlines()
    assert len(result)==len(rows)
    groups = {}
    for key,flag in [('all',None),('clear',False),('occluded_or_cut',True)]:
        baseline,paired,scale = [],[],[]
        total = 0
        for line,(_,ref,cut) in zip(result,rows):
            if flag is not None and flag!=cut:
                continue
            total += 1
            if line=='skip':
                continue
            v,s = line.split(',')
            baseline.append((float(v),ref))
            if s!='null':
                paired.append((float(v),ref))
                scale.append((float(s),ref))
        groups[key] = dict(total=total,ground=metrics(baseline),ground_paired=metrics(paired),
                           expansion=metrics(scale),withheld=total-len(scale))
    return groups


if __name__=='__main__':
    print(json.dumps({mode+"_"+k:evaluate(Path(sys.argv[1]),sys.argv[2],seq,mode) for mode in ("rate","rate5")
                      for k,seq in [('00-10',range(11)),('11-20',range(11,21))]},indent=2))
