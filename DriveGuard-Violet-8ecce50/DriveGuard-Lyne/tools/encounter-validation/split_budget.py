"""Paired CPU measurement. Same decoded pixels and model for both policies."""
import hashlib
import json
import sys
from pathlib import Path
from time import perf_counter
from copy import deepcopy
import cv2
import numpy as np
from vru_probe import Interpreter, SHA, crop, plan, probe
from split_people import split, supported
from tracked import iou


def schedule(row, previous, elapsed):
    if not 0 < elapsed <= 350:
        return []
    w,h = row['width'],row['height']
    prior = [d['box'] for d in previous if d['class']=='PEDESTRIAN' and d['score']>=.4]
    if len(prior)<2:
        return []
    ranked=[]
    for i,d in enumerate(row['detections']):
        l,t,r,b=d['box']
        if (d['class']!='PEDESTRIAN' or d['score']<.4 or not (0<=l<r<=1 and 0<=t<b<=1)
                or b-t<.18 or (r-l)*w<.5*(b-t)*h):
            continue
        overlap=sorted((iou(d['box'],box) for box in prior),reverse=True)
        if overlap[1]>=.1:
            ranked.append((overlap[1],i))
    if not ranked:
        return []
    _,i=max(ranked)
    return [(crop(row['detections'][i]['box'],w,h),[i])]


def process(row,frame,model,history,limited):
    previous,stamp=history
    elapsed=row['pts_ms']-stamp
    start=perf_counter()
    jobs=schedule(row,previous,elapsed) if limited else plan(row,None)
    for area,indices in jobs:
        evidence=probe(model,frame,area)
        for i in indices:
            row['detections'][i]['check']=evidence
    parent,kids=split(row)
    changed=supported(kids,previous,elapsed)
    if changed:
        row['detections'].remove(parent)
        row['detections'].extend(kids)
    for d in row['detections']:
        d.pop('check',None)
    return len(jobs),(perf_counter()-start)*1000,changed


def run(root,model,seq,output=None):
    cap=cv2.VideoCapture(str(root/f'seq{seq}.mkv'))
    history=[([], -1000),([], -1000)]
    results=[[],[]]
    different=[]
    last=-1
    try:
        for j,line in enumerate((root/f'seq{seq}-full--triple.ndjson').read_text().splitlines()):
            row=json.loads(line)
            i=int(row['pts_ms']/100)
            if i<=last:
                raise ValueError('out of order')
            for _ in range(last+1,i+1):
                ok,frame=cap.read()
                if not ok:
                    raise ValueError('missing frame')
            last=i
            if abs(cap.get(cv2.CAP_PROP_POS_MSEC)-row['pts_ms'])>.1 or frame.shape[:2]!=(row['height'],row['width']):
                raise ValueError('misaligned frame')
            for k in ((j%2,1-j%2) if output is None else (1,)):
                trial=deepcopy(row)
                n,ms,changed=process(trial,frame,model,history[k],k)
                results[k].append((n,ms,changed,i))
                history[k]=(trial['detections'],row['pts_ms'])
            if output is not None:
                print(json.dumps(trial),file=output)
            elif history[0]!=history[1]:
                different.append(i)
    finally:
        cap.release()
    return results,different


def summary(rows):
    times=[v[1] for v in rows]
    return dict(frames=len(rows),crops=sum(v[0] for v in rows),peak=max(v[0] for v in rows),
                mean_ms=round(float(np.mean(times)),3),p95_ms=round(float(np.percentile(times,95)),3),
                active_ms=[round(v[1],2) for v in rows if v[0]] if len(rows)<40 else None)


if __name__=='__main__':
    output=None
    if sys.argv[1]=='--gated':
        output=Path(sys.argv[2])
        output.mkdir(parents=True,exist_ok=True)
        del sys.argv[1:3]
    root=Path(sys.argv[1])
    buf=Path(sys.argv[2]).read_bytes()
    if hashlib.sha256(buf).hexdigest()!=SHA:
        raise ValueError('Unexpected model')
    model=Interpreter(model_content=buf,num_threads=2)
    model.allocate_tensors()
    probe(model,np.zeros((320,320,3),dtype=np.uint8),(0,0,320))
    total=[[],[]]
    report={}
    for seq in map(int,sys.argv[3:]):
        if output is not None:
            with (output/f'seq{seq}-full--verified.ndjson').open('x') as out:
                rows,_=run(root,model,seq,out)
            report[seq]=summary(rows[1])
            total[1].extend(rows[1])
            continue
        rows,diff=run(root,model,seq)
        report[seq]=dict(different_frames=diff)
        for k,name in enumerate(('all','gated')):
            total[k].extend(rows[k])
            report[seq][name]=dict(**summary(rows[k]),split_frames=[i for _,_,yes,i in rows[k] if yes])
    report['total']=dict(gated=summary(total[1]))
    if output is None:
        report['total']['all']=summary(total[0])
    print(json.dumps(report,indent=2))
