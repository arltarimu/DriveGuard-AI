"""Offline crop-confirmed pedestrian split. Never infer a box from geometry alone."""
import json
from pathlib import Path
import sys
from tracked import iou


def split(row):
    people = [d for d in row['detections'] if d['class']=='PEDESTRIAN']
    for parent in people:
        l,t,r,b = parent['box']
        w,h = r-l,b-t
        if h < .18 or w*row['width'] < .5*h*row['height'] or parent['score'] < .4:
            continue
        children = []
        for hit in parent.get('check',[]):
            x,y,u,v = hit['box']
            if (hit['idx']==0 and hit['score'] >= .6 and
                    .28*w <= u-x <= .85*w and .78*h <= v-y <= 1.2*h and
                    abs(b-v)<.15*h and abs(t-y)<.15*h and l<(x+u)/2<r):
                children.append(hit)
        if len(children)!=2:
            continue
        a,c=sorted(children,key=lambda d:d['box'][0])
        left,right=a['box'],c['box']
        if (iou(left,right)>.32 or abs(l-left[0])>.2*w or abs(r-right[2])>.2*w or
                any(max(iou(other['box'],left),iou(other['box'],right))>.35
                    for other in people if other is not parent)):
            continue
        return parent,[{'class':'PEDESTRIAN','score':d['score'],'box':d['box']} for d in (a,c)]
    return None,[]


def supported(kids, previous, elapsed_ms):
    if len(kids)!=2 or not 0 < elapsed_ms <= 350:
        return False
    witnesses = [{i for i,h in enumerate(previous) if h['class']=='PEDESTRIAN'
                  and h['score']>=.4 and iou(h['box'],child['box'])>=.2} for child in kids]
    return any(a!=b for a in witnesses[0] for b in witnesses[1])


def convert(root,seq):
    changed=[]
    previous,stamp=[],-1000
    with (root/f'seq{seq}-full--verified.ndjson').open('x') as out:
        for row in map(json.loads,(root/f'checks-{seq}.ndjson').read_text().splitlines()):
            parent,kids=split(row)
            if supported(kids,previous,row['pts_ms']-stamp):
                changed.append(row['pts_ms'])
                row['detections'].remove(parent)
                row['detections'].extend(kids)
            for d in row['detections']:
                d.pop('check',None)
            previous,stamp=row['detections'],row['pts_ms']
            print(json.dumps(row),file=out)
    return changed


if __name__=='__main__':
    for seq in map(int,sys.argv[2:]):
        print(seq,convert(Path(sys.argv[1]),seq))
