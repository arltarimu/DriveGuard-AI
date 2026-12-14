"""Alternate real inference order; compare both resulting Kotlin tracks."""
from pathlib import Path
from tempfile import TemporaryDirectory
import json
import sys
import hashlib
from time import perf_counter
import cv2
import numpy as np
from vru_check import verify
from vru_probe import Interpreter, probe, plan, SHA
from vru_score import evaluate

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'object-validation'))
from track import convert


def run(row,model,frame,limit):
    start=perf_counter()
    hits=[dict(hit) for hit in row['detections']]
    jobs=plan(row,limit)
    for area,indices in jobs:
        evidence=probe(model,frame,area)
        for i in indices:
            hits[i]['check']=evidence
    revised=[verify(t) for t in hits]
    return dict(row,detections=revised,crops=len(jobs),ms=(perf_counter()-start)*1000)


def compare(root,seq,model,cp):
    source=root/f'seq{seq}-full--triple.ndjson'
    rows=list(map(json.loads,source.read_text().splitlines()))
    if not rows:
        raise ValueError('No detections file rows')
    cap=cv2.VideoCapture(str(root/f'seq{seq}.mkv'))
    results={'all':[],'one':[]}
    last=-1
    try:
        for n,row in enumerate(rows):
            i=int(row['pts_ms']/100)
            for _ in range(last+1,i+1):
                ok,frame=cap.read()
                if not ok:
                    raise ValueError('Truncated frame stream')
            if i<=last or abs(cap.get(cv2.CAP_PROP_POS_MSEC)-row['pts_ms'])>.1:
                raise ValueError('Timestamp mismatch')
            if frame.shape[:2]!=(row['height'],row['width']):
                raise ValueError('Resolution mismatch')
            last=i
            for name in (['all','one'] if n%2==0 else ['one','all']):
                results[name].append(run(row,model,frame,None if name=='all' else 1))
    finally:
        cap.release()
    output={'different_frames':sum(a['detections']!=b['detections']
                                   for a,b in zip(results['all'],results['one'],strict=True))}
    for name,items in results.items():
        with TemporaryDirectory() as tmp:
            folder=Path(tmp)
            for filename in ['label_2.zip',f'seq{seq}-full--triple-track.ndjson']:
                (folder/filename).symlink_to((root/filename).resolve())
            data=folder/f'checks-{seq}.ndjson'
            data.write_text(''.join(json.dumps(r)+'\n' for r in items))
            convert(['java','-cp',cp,'com.lyne.adas.l1.replay.ReplayTracksKt'],
                    data,folder/f'seq{seq}-full--verified-track.ndjson')
            report=evaluate(folder,seq,'triple')
            report['total_ms']=round(sum(r['ms'] for r in items),2)
            report['peak_calls']=max(r['crops'] for r in items)
            output[name]=report
    return output


if __name__=='__main__':
    root,path=Path(sys.argv[1]),Path(sys.argv[2])
    buf=path.read_bytes()
    if hashlib.sha256(buf).hexdigest()!=SHA:
        raise ValueError('Unexpected EfficientDet model')
    model=Interpreter(model_content=buf,num_threads=2)
    model.allocate_tensors()
    probe(model,np.zeros((320,320,3),np.uint8),(0,0,320))
    print(json.dumps({s:compare(root,s,model,sys.argv[3]) for s in map(int,sys.argv[4:])},indent=2))
