"""PC-only secondary COCO check around Lyne person/ride candidates."""
import hashlib
import json
from pathlib import Path
import sys
from time import perf_counter
from vru_budget import crop, schedule
import cv2
import numpy as np
from ai_edge_litert.interpreter import Interpreter

SHA='2e04c53bfeac0ac2a30c057c7e2a777594ce39baaac35a92f74fb1e8c4fc4e0b'
VRU={0:'PEDESTRIAN',1:'BICYCLE',3:'MOTORCYCLE'}


def probe(model,frame,area):
    h,w=frame.shape[:2]
    x,y,s=area
    _,height,width,_=model.get_input_details()[0]["shape"]
    rgb=cv2.cvtColor(cv2.resize(frame[y:y+s,x:x+s],(int(width),int(height))),cv2.COLOR_BGR2RGB)
    model.set_tensor(model.get_input_details()[0]['index'],rgb[None])
    model.invoke()
    boxes,classes,scores,n=[model.get_tensor(d['index'])[0] for d in model.get_output_details()]
    out=[]
    for i in range(int(n)):
        if int(classes[i]) not in VRU or scores[i]<.20:
            continue
        t,l,b,r=map(float,np.clip(boxes[i],0,1))
        if l<r and t<b:
            out.append(dict(box=[(x+s*l)/w,(y+s*t)/h,(x+s*r)/w,(y+s*b)/h],
                            score=float(scores[i]),idx=int(classes[i])))
    return out


def plan(row,limit):
    hits=row["detections"]
    if limit is None:
        groups={}
        for i,hit in enumerate(hits):
            if hit['class'] in VRU.values():
                area=crop(hit['box'],row['width'],row['height'])
                groups.setdefault(area,[]).append(i)
        jobs=list(groups.items())
    else:
        jobs=schedule(row,limit)
    return jobs


def generate(root,model,seq,view="letterbox",limit=None):
    cap=cv2.VideoCapture(str(root/f'seq{seq}.mkv'))
    frames=(root/f'seq{seq}-full--{view}.ndjson').read_text().splitlines()
    last=-1
    try:
        for row in map(json.loads,frames):
            i=int(row['pts_ms']/100)
            for _ in range(last+1,i+1):
                ok,frame=cap.read()
                if not ok:
                    raise ValueError('Missing frame')
            if i<=last or abs(cap.get(cv2.CAP_PROP_POS_MSEC)-row['pts_ms'])>.1:
                raise ValueError('Timestamp mismatch')
            last=i
            start=perf_counter()
            jobs=plan(row,limit)
            for area,indices in jobs:
                evidence=probe(model,frame,area)
                for idx in indices:
                    row['detections'][idx]['check']=evidence
            row.update(crops=len(jobs),ms=(perf_counter()-start)*1000)
            yield row
    finally:
        cap.release()


if __name__=='__main__':
    limit=1 if "--one" in sys.argv else None
    if limit is not None:
        sys.argv.remove("--one")
    view="triple" if "--triple" in sys.argv else "letterbox"
    if view=="triple":
        sys.argv.remove("--triple")
    root,path=Path(sys.argv[1]),Path(sys.argv[2])
    buf=path.read_bytes()
    if hashlib.sha256(buf).hexdigest()!=SHA:
        raise ValueError('Unexpected EfficientDet model')
    model=Interpreter(model_content=buf,num_threads=2)
    model.allocate_tensors()
    for seq in (list(map(int,sys.argv[3:])) or [0,20]):
        with (root/f'checks-{seq}.ndjson').open('x') as out:
            for row in generate(root,model,seq,view,limit):
                print(json.dumps(row),file=out)
