"""Paired benchmark for tracked depth outputs; run from encounter-validation."""
from pathlib import Path
import json
import sys
import zipfile
from time import perf_counter
import cv2
import numpy as np
from stereo_road import summary, lines, match
from stereo_roi import infer


def compare(root,seq,end,edge=False,view='letterbox'):
    with zipfile.ZipFile(root/'calib.zip') as z:
        p = {r[0]:list(map(float,r[1:])) for r in lines(z,'calib',seq) if r[0] in ('P2:','P3:')}
    with zipfile.ZipFile(root/'label_2.zip') as z:
        labels = {}
        for row in lines(z,'label_02',seq):
            if row[2] in ('Car','Van','Truck','Pedestrian','Cyclist') and int(row[1])>=0:
                labels.setdefault(int(row[0]),{})[row[1]]=(row[2],list(map(float,row[6:10])),float(row[15]))
    path = root/f'seq{seq}-full--{view}-track.ndjson'
    tracks = {int(r['pts_ms']/100):r['tracks'] for r in map(json.loads,path.read_text().splitlines())}
    frames = [i for i in range(end+1) if i%5 in (0,3)]
    assert list(tracks)==frames
    baseline = "crop" if edge else "full"
    modes = ["crop","retry"] if edge else ["full","crop","sparse"]
    elapsed = {m:[] for m in modes}
    errors = {m:{} for m in modes}
    eligible = matched = 0
    cap = cv2.VideoCapture(str(root/f'seq{seq}.mkv'))
    try:
        for i in range(end+1):
            ok,l = cap.read()
            if not ok or abs(cap.get(cv2.CAP_PROP_POS_MSEC)-100*i)>.1:
                raise ValueError('Invalid left frame')
            if i not in tracks:
                continue
            r = cv2.imread(str(root/f'right-{seq}-{i}.png'))
            if r is None:
                raise ValueError('Missing right image')
            h,w = r.shape[:2]
            assert l.shape[:2]==(h+h%2,w+w%2)
            boxes = [[a*b for a,b in zip(t['box'],[l.shape[1],l.shape[0]]*2)] for t in tracks[i]]
            outputs = {}
            if edge:
                from edge_depth import recover
                start = perf_counter()
                base,retried = recover(l[:h,:w],r,boxes,p["P2:"],p["P3:"])
                elapsed["retry"].append((perf_counter()-start)*1000)
                for m,values in zip(modes,(base,retried)):
                    outputs[m]={t["id"]:d for t,d in zip(tracks[i],values,strict=True)}
            shift = len(elapsed[baseline])%3
            for m in ([] if edge else modes[shift:]+modes[:shift]):
                start = perf_counter()
                values = infer(l[:h,:w],r,boxes,p['P2:'],p['P3:'],m)
                elapsed[m].append((perf_counter()-start)*1000)
                outputs[m]={t['id']:d for t,d in zip(tracks[i],values,strict=True)}
            hits = match(labels.get(i,{}),tracks[i],l.shape[1],l.shape[0])
            for obj,(_,_,ref) in labels.get(i,{}).items():
                if not 2<=ref<=40:
                    continue
                eligible+=1
                if obj not in hits:
                    continue
                matched+=1
                identity=hits[obj]['id']
                for m in modes:
                    value = outputs[m][identity]
                    if value is not None:
                        errors[m][i,obj,identity]=value-ref
    finally:
        cap.release()
    result = {}
    for m,obs in errors.items():
        common = obs.keys() & errors[baseline].keys()
        rates = [obs[i-10,obj,key]-e for (i,obj,key),e in obs.items()
                 if i>=10 and all((j,obj,key) in obs for j in frames if i-10<=j<=i)]
        if edge and m==baseline:
            continue
        result[m]=dict(ms_p50=round(float(np.median(elapsed[m])),2),
                       ms_p95=round(float(np.percentile(elapsed[m],95)),2),
                       rejected=matched-len(obs),center_m=summary(list(obs.values())),
                       paired_m=summary([obs[k] for k in common]),
                       full_paired_m=summary([errors[baseline][k] for k in common]),
                       lost=len(errors[baseline])-len(common),added=len(obs)-len(common),
                       closing_mps=summary(rates))
        if edge:
            added = obs.keys()-errors[baseline].keys()
            assert all(obs[j]==errors[baseline][j] for j in common)
            result[m]['crop_paired_m']=result[m].pop('full_paired_m')
            result[m]['added_errors']=summary([obs[j] for j in sorted(added)])
            result[m]['added_closing_mps']=summary([
                obs[i-10,obj,key]-e for (i,obj,key),e in obs.items()
                if i>=10 and all((j,obj,key) in obs for j in frames if i-10<=j<=i)
                and any((j,obj,key) in added for j in frames if i-10<=j<=i)])
    return dict(pairs=len(frames),eligible=eligible,matched=matched,results=result)


if __name__=='__main__':
    print(json.dumps({s:compare(Path(sys.argv[1]),s,n,"--edge" in sys.argv) for s,n in [(0,100),(20,60)]},indent=2))
