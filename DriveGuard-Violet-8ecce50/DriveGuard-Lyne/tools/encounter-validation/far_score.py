"""Evaluate additional small VRU proposals through the normal replay tracker."""
from collections import Counter,defaultdict
from pathlib import Path
import json
import sys
import zipfile
from tempfile import TemporaryDirectory
import numpy as np
from tracked import match,lines,iou
from audit import ignored
from persistence import Persistence
from vru_probe import VRU
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'object-validation'))
from track import convert


def combine(row,continuation=False,tiny=False,gate=None):
    hits=list(row['detections'])
    w,h=row['width'],row['height']
    candidates=[]
    for region in row['regions']:
        x,y,size=region['area']
        for hit in region['hits']:
            a,b,c,d=hit['box']
            if hit['score']<(.26 if continuation else .5) or hit['idx'] not in (0,1):
                continue
            if min(a*w-x,b*h-y,x+size-c*w,y+size-d*h)<2 or (d-b)*h>h*(.10 if tiny else .35):
                continue
            candidates.append({'class':VRU[hit['idx']],'box':hit['box'],'score':hit['score']})
    for hit in sorted(candidates,key=lambda t:-t['score']):
        if any(t['class'] in VRU.values() and iou(hit['box'],t['box'])>=.35 for t in hits):
            continue
        hits.append(hit)
    if gate is not None:
        n=len(row['detections'])
        hits=hits[:n]+gate.update(row['pts_ms'],(w,h),hits[n:])
    return dict(pts_ms=row['pts_ms'],detections=hits)


def ranges(depth,occlusion):
    return ('far' if depth>=40 else 'near')+('_occluded' if occlusion else '_clear')


def agree(row,other):
    if any(row[k]!=other[k] for k in ('pts_ms','width','height','detections')):
        raise ValueError('Frames must match')
    regions=[]
    for a,b in zip(row['regions'],other['regions'],strict=True):
        if a['area']!=b['area']:
            raise ValueError('Crops must match')
        support=[t for t in b['hits'] if t['score']>=.4]
        kept=[]
        for t in sorted(a['hits'],key=lambda v:-v['score']):
            choices=[(iou(t['box'],u['box']),i) for i,u in enumerate(support) if u['idx']==t['idx']]
            if choices and max(choices)[0]>=.5:
                support.pop(max(choices)[1])
                kept.append(t)
        regions.append(dict(a,hits=kept,ms=a['ms']+b['ms']))
    return dict(row,regions=regions)


def compare(root,seq,mode,cp,required=1):
    gate=Persistence(required) if required!=1 else None
    source='lite2' if mode=='agreement' else ('narrow' if mode in ('center','tiny') else mode)
    rows=list(map(json.loads,(root/f'{source}-{seq}.ndjson').read_text().splitlines()))
    if mode in ('center','tiny'):
        for row in rows:
            row['regions']=row['regions'][:3]
    if mode=='agreement':
        other=map(json.loads,(root/f'narrow-{seq}.ndjson').read_text().splitlines())
        rows=[agree(a,dict(b,regions=b['regions'][:3])) for a,b in zip(rows,other,strict=True)]
    with TemporaryDirectory() as folder:
        data,out=Path(folder)/'data',Path(folder)/'tracks'
        data.write_text(''.join(json.dumps(combine(r,mode in ('center','tiny','lite2','agreement'),mode=='tiny',gate))+'\n' for r in rows))
        convert(['java','-cp',cp,'com.lyne.adas.l1.replay.ReplayTracksKt'],data,out)
        revised=list(map(json.loads,out.read_text().splitlines()))
    original=list(map(json.loads,(root/f'seq{seq}-full--triple-track.ndjson').read_text().splitlines()))
    gt,skip=defaultdict(dict),defaultdict(list)
    occluded={}
    with zipfile.ZipFile(root/'label_2.zip') as z:
        for r in lines(z,'label_02',seq):
            i,key=int(r[0]),r[1]
            box=list(map(float,r[6:10]))
            if r[2] in ('Pedestrian','Cyclist') and int(key)>=0:
                gt[i][key]=(r[2],box,float(r[15]))
                occluded[i,key]=int(r[4])>0
            elif r[2] in ('DontCare','Person_sitting','Misc'):
                skip[i].append(box)
    stats=defaultdict(Counter)
    for row,before,after in zip(rows,original,revised,strict=True):
        assert row['pts_ms']==before['pts_ms']==after['pts_ms']
        i,w,h=int(row['pts_ms']/100),row['width'],row['height']
        hits=[]
        for name,tr in [('before',before),('after',after)]:
            tracks=[t for t in tr['tracks'] if t['class'] in ('PEDESTRIAN','BICYCLE')]
            linked=match(gt[i],tracks,w,h)
            hits.append(linked)
            used={t['id'] for t in linked.values()}
            for t in tracks:
                if t['id'] not in used and not ignored([v*s for v,s in zip(t['box'],[w,h,w,h])],skip[i]):
                    stats['unmatched'][name]+=1
        for key,(cls,box,z) in gt[i].items():
            for group in [cls,ranges(z,occluded[i,key]),'total']:
                c=stats[group]
                c['eligible']+=1
                for name,linked in zip(('before','after'),hits):
                    if key in linked:
                        c[name]+=1
                        c[name+'_confirmed']+=int(linked[key]['confirmed'])
                c['added']+=int(key in hits[1] and key not in hits[0])
                c['lost']+=int(key in hits[0] and key not in hits[1])
    timing=[sum(a['ms'] for a in r['regions']) for r in rows]
    return dict(frames=len(rows),counts=stats,extra_ms_p50=round(float(np.median(timing)),2),
                extra_ms_p95=round(float(np.percentile(timing,95)),2))


if __name__=='__main__':
    print(json.dumps({m:{s:compare(Path(sys.argv[1]),s,m,sys.argv[2]) for s in (0,15,16,17,20)}
                      for m in ('far','narrow','center','tiny')},indent=2))
