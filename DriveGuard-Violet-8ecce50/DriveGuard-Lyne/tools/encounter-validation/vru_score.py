"""Strict cyclist/pedestrian frame evaluation, including candidates without stable IDs."""
from collections import Counter,defaultdict
from pathlib import Path
import json
import sys
import zipfile
import numpy as np
from tracked import lines,match
from audit import ignored


def evaluate(root,seq,baseline_view="letterbox"):
    gt,regions=defaultdict(dict),defaultdict(list)
    with zipfile.ZipFile(root/'label_2.zip') as z:
        for row in lines(z,'label_02',seq):
            i=int(row[0])
            box=list(map(float,row[6:10]))
            if row[2] in ('Pedestrian','Cyclist') and int(row[1])>=0:
                gt[i][row[1]]=(row[2],box,float(row[15]))
            elif row[2] in ('DontCare','Person_sitting','Misc'):
                regions[i].append(box)
    def read(name):
        return list(map(json.loads,(root/name).read_text().splitlines()))
    checks=read(f'checks-{seq}.ndjson')
    results={}
    baseline=set()
    for view in (baseline_view,'verified'):
        counts=defaultdict(Counter)
        ids=defaultdict(set)
        previous={}
        for data,tr in zip(checks,read(f'seq{seq}-full--{view}-track.ndjson'),strict=True):
            assert tr['pts_ms']==data['pts_ms']
            i,w,h=int(tr['pts_ms']/100),data['width'],data['height']
            candidates=[t for t in tr['tracks'] if t['class'] in ('PEDESTRIAN','BICYCLE')]
            hits=match(gt[i],candidates,w,h)
            used={t['id'] for t in hits.values()}
            now={}
            for key,(cls,_,_) in gt[i].items():
                ids[cls].add(key)
                counts[cls]['total']+=1
                if view==baseline_view:
                    if key in hits:
                        baseline.add((i,key))
                else:
                    if key in hits and (i,key) not in baseline:
                        counts[cls]['gained']+=1
                    if key not in hits and (i,key) in baseline:
                        counts[cls]['lost']+=1
                if key in hits:
                    now[key]=hits[key]['id']
                    counts[cls]['matched']+=1
                    counts[cls]['confirmed']+=int(hits[key]['confirmed'])
                    if key in previous:
                        counts[cls]['adjacent']+=1
                        counts[cls]['switch']+=int(previous[key]!=now[key])
            previous=now
            for t in candidates:
                if t['id'] not in used:
                    box=[a*b for a,b in zip(t['box'],[w,h,w,h])]
                    cls='Cyclist' if t['class']=='BICYCLE' else 'Pedestrian'
                    counts[cls]['ignored' if ignored(box,regions[i]) else 'unmatched']+=1
        for cls in ids:
            counts[cls]['unique']=len(ids[cls])
        results[view]=counts
    return dict(frames=len(checks),crops=sum(r['crops'] for r in checks),
                p50_ms=round(float(np.median([r['ms'] for r in checks])),2),
                p95_ms=round(float(np.percentile([r['ms'] for r in checks],95)),2),results=results)


if __name__=='__main__':
    mode="triple" if "--triple" in sys.argv else "letterbox"
    if mode=="triple":
        sys.argv.remove("--triple")
    print(json.dumps({s:evaluate(Path(sys.argv[1]),s,mode) for s in map(int,sys.argv[2:])},indent=2))
