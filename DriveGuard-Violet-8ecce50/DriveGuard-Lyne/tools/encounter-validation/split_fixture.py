"""Local only. Export detector evidence and Python decisions for JVM parity tests."""
import json
import sys
from pathlib import Path
from split_budget import schedule
from split_people import split, supported

def encode(hits):
    return ';'.join(','.join(map(str,[h['score'],*h['box']])) for h in hits)

def generate(root,seq):
    previous,stamp=[],-1000
    for row in map(json.loads,(root/f'checks-{seq}.ndjson').read_text().splitlines()):
        hits=[d for d in row['detections'] if d['class']=='PEDESTRIAN']
        row['detections']=hits
        dt=row['pts_ms']-stamp
        jobs=schedule(row,previous,dt)
        check=[]
        crop='-'
        if jobs:
            area,indices=jobs[0]
            crop=','.join(map(str,area))
            check=[d for d in hits[indices[0]]['check'] if d['idx']==0]
        for i,d in enumerate(hits):
            if not jobs or i not in indices:
                d.pop('check',None)
        parent,kids=split(row)
        accepted=supported(kids,previous,dt)
        after=([d for d in hits if d is not parent]+kids) if accepted else hits
        print(row['width'],row['height'],round(dt*1000),encode(hits),crop,encode(check),encode(after),sep='\t')
        previous,stamp=after,row['pts_ms']

if __name__=='__main__':
    for seq in (0,15,16,17,20):
        generate(Path(sys.argv[1]),seq)
