"""Test fixed full-resolution midline crops, without consulting labels or previous detections."""
from pathlib import Path
from time import perf_counter
import hashlib
import json
import sys
import cv2
from vru_probe import Interpreter, SHA, probe


LITE2="6fd32c84ab1eb0f7e7f3a7a20a20d7df1530daa8378728f7c79571096286bd52"


def windows(w,h,narrow=False):
    if narrow:
        side=min(w,h,round(w*.14))
        if side<32:
            raise ValueError("Frame too small")
        return [(round(w*x-side/2),(h-side)//2,side) for x in (.5,.4,.6,.3,.7,.2,.8,.1,.9)]
    side=min(w,h,round(w*.28))
    if side<32:
        raise ValueError('Frame too small')
    return [(max(0,min(w-side,round(w*x-side/2))),(h-side)//2,side)
            for x in (.5,.25,.75)]


def scan(root,seq,model,narrow=False,center=False):
    rows=(root/f'seq{seq}-full--triple.ndjson').read_text().splitlines()
    cap=cv2.VideoCapture(str(root/f'seq{seq}.mkv'))
    last=-1
    try:
        for row in map(json.loads,rows):
            i=int(row['pts_ms']/100)
            for _ in range(last+1,i+1):
                ok,frame=cap.read()
                if not ok:
                    raise ValueError('Incomplete clip')
            if i<=last or abs(cap.get(cv2.CAP_PROP_POS_MSEC)-row['pts_ms'])>.1:
                raise ValueError('Timestamp mismatch')
            if frame.shape[:2]!=(row['height'],row['width']):
                raise ValueError('Dimension mismatch')
            last=i
            results=[]
            for area in windows(row["width"],row["height"],narrow)[:3 if center else None]:
                start=perf_counter()
                evidence=probe(model,frame,area)
                results.append(dict(area=area,hits=evidence,ms=(perf_counter()-start)*1000))
            yield dict(row,regions=results)
    finally:
        cap.release()


if __name__=='__main__':
    root=Path(sys.argv[1])
    buf=Path(sys.argv[2]).read_bytes()
    digest=hashlib.sha256(buf).hexdigest()
    if digest not in (SHA,LITE2):
        raise ValueError('Unexpected EfficientDet model')
    model=Interpreter(model_content=buf,num_threads=2)
    model.allocate_tensors()
    narrow="--narrow" in sys.argv
    if narrow:
        sys.argv.remove("--narrow")
    center=digest==LITE2
    if center and not narrow:
        raise ValueError("Use --narrow for Lite2 center comparison")
    prefix="lite2" if center else ("narrow" if narrow else "far")
    for seq in map(int,sys.argv[3:]):
        with (root/f'{prefix}-{seq}.ndjson').open('x') as stream:
            for row in scan(root,seq,model,narrow,center):
                print(json.dumps(row),file=stream)
