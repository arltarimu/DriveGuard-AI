"""Require two independent object classes in the same secondary image crop."""
from pathlib import Path
import json
import sys
from tracked import iou


def seated(person,cycle):
    x,t,r,b=person
    u,y,v,z=cycle
    if min(r-x,b-t,v-u,z-y)<=0:
        return False
    return (u<=(x+r)/2<=v and x<=(u+v)/2<=r and t<y and
            t+.25*(b-t)<=y<=b and b<=z+.08*(b-t) and
            z>=t+.85*(b-t) and z-y>=.25*(b-t) and
            .35<=(v-u)/(r-x)<=3.5)


def verify(hit):
    original={k:v for k,v in hit.items() if k!='check'}
    if hit['class']!='PEDESTRIAN':
        return original
    choices=[]
    for p in hit.get('check',[]):
        if p['idx']!=0 or p['score']<.5 or iou(hit['box'],p['box'])<.5:
            continue
        for c in hit['check']:
            if c['idx'] not in (1,3) or c['score']<.5 or not seated(p['box'],c['box']):
                continue
            box=[f(a,b) for a,b,f in zip(p['box'],c['box'],(min,min,max,max))]
            choices.append((min(p['score'],c['score']),c['idx'],box))
    if not choices or len({idx for _,idx,_ in choices})!=1:
        return original
    score,idx,box=max(choices)
    return {'class':'BICYCLE' if idx==1 else 'MOTORCYCLE','score':score,'box':box}


if __name__=='__main__':
    root=Path(sys.argv[1])
    for seq in map(int,sys.argv[2:]):
        with (root/f'seq{seq}-full--verified.ndjson').open('x') as out:
            for row in map(json.loads,(root/f'checks-{seq}.ndjson').read_text().splitlines()):
                row['detections']=[verify(h) for h in row['detections']]
                print(json.dumps(row),file=out)
