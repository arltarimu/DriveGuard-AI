"""Synchronized KITTI road pairs. No labels are consumed by depth estimation."""
from collections import Counter, defaultdict
import json
import math
from pathlib import Path
import sys
from time import perf_counter
import zipfile
import cv2
import numpy as np

from score import lines
from tracked import match
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'object-validation'))
from stereo import match as disparity


def triangulate(d, left, right, x_offset=0):
    # Solve P2(u,Z) - P3(u',Z) retaining the small third-row translations.
    a,b = np.asarray(left), np.asarray(right)
    if any(p.shape!=(12,) or not np.isfinite(p).all() or p[0]<=0 or p[5]<=0
           or not np.allclose(p[[1,4,8,9,10]], [0,0,0,0,1]) for p in (a,b)):
        raise ValueError('Invalid rectified projection')
    if not np.allclose(a.reshape(3,4)[:,:3],b.reshape(3,4)[:,:3]) or a[3]<=b[3]:
        raise ValueError('Expected matching rectified intrinsics, left before right')
    u = np.arange(d.shape[1])+x_offset
    valid = np.isfinite(d)&(d>1)&(d<=u)
    z = np.full(d.shape,np.nan,dtype=np.float32)
    np.divide(a[3]-b[3]-u*a[11]+(u-d)*b[11],d,out=z,where=valid)
    z[z<=0] = np.nan
    return z


def surface(z,box):
    l,t,r,b = box
    if not (0<=l<r<=z.shape[1] and 0<=t<b<=z.shape[0]):
        return None
    dx,dy = .3*(r-l),.3*(b-t)
    patch = z[round(t+dy):round(b-dy),round(l+dx):round(r-dx)]
    return robust_patch(patch)


def robust_patch(patch):
    values = patch[np.isfinite(patch)&(patch>0)]
    if values.size<max(24,patch.size*.4):
        return None
    q1,m,q3 = np.percentile(values,[25,50,75])
    if q3-q1>.15*m:
        return None
    return float(m)


def summary(errors):
    if not errors:
        return dict(n=0)
    absolute = np.abs(errors)
    return dict(n=len(errors),mae=round(float(absolute.mean()),3),
                bias=round(float(np.mean(errors)),3),p95=round(float(np.percentile(absolute,95)),3))


def overlaps_center(box, others):
    l,t,r,b = box
    x,y = (l+r)/2,(t+b)/2
    return any(a<=x<=c and u<=y<=v for a,u,c,v in others)


def evaluate(root,seq,end):
    with zipfile.ZipFile(root/'calib.zip') as archive:
        p = {r[0]:list(map(float,r[1:])) for r in lines(archive,'calib',seq) if r[0] in ('P2:','P3:')}
    labels = defaultdict(dict)
    near = {}
    with zipfile.ZipFile(root/'label_2.zip') as archive:
        for r in lines(archive,'label_02',seq):
            if r[2] not in ('Car','Van','Truck','Cyclist','Pedestrian') or int(r[1])<0:
                continue
            i,key = int(r[0]),r[1]
            z,angle = float(r[15]),float(r[16])
            labels[i][key] = (r[2],list(map(float,r[6:10])),z)
            near[i,key] = z-.5*(abs(math.sin(angle))*float(r[12])+abs(math.cos(angle))*float(r[11]))
    tracks = {}
    for mode in ['letterbox','tiles']:
        rows = (root/f'seq{seq}-full--{mode}-track.ndjson').read_text().splitlines()
        tracks[mode] = {int(r['pts_ms']/100):r['tracks'] for r in map(json.loads,rows)}
    frames = [i for i in range(end+1) if i%5 in (0,3)]
    assert all(list(v)==frames for v in tracks.values())
    modes = ['reference_box',*tracks]
    counts = {m:Counter() for m in modes}
    estimates = {m:{} for m in modes}
    clear = {m:{} for m in modes}
    elapsed = []
    cap = cv2.VideoCapture(str(root/f'seq{seq}.mkv'))
    try:
        for i in range(end+1):
            ok,l = cap.read()
            if not ok or abs(cap.get(cv2.CAP_PROP_POS_MSEC)-100*i)>.1:
                raise ValueError(f'Invalid left timestamp at {i}')
            if i not in frames:
                continue
            r = cv2.imread(str(root/f'right-{seq}-{i}.png'))
            if r is None:
                raise ValueError(f'Missing right frame {i}')
            h,w = r.shape[:2]
            if l.shape[:2]!=(h+h%2,w+w%2):
                raise ValueError('Frame geometry mismatch')
            start = perf_counter()
            field = disparity(cv2.cvtColor(l[:h,:w],cv2.COLOR_BGR2GRAY),cv2.cvtColor(r,cv2.COLOR_BGR2GRAY))
            z = triangulate(field,p['P2:'],p['P3:'])
            elapsed.append((perf_counter()-start)*1000)
            for mode in modes:
                hits = match(labels[i],tracks[mode][i],l.shape[1],l.shape[0]) if mode in tracks else None
                for key,(_,box,center) in labels[i].items():
                    if not 2<=center<=40:
                        continue
                    c = counts[mode]
                    c['eligible']+=1
                    identity = key
                    if hits is not None:
                        if key not in hits:
                            c['missing_track']+=1
                            continue
                        identity = hits[key]['id']
                        box = [a*b for a,b in zip(hits[key]['box'],[l.shape[1],l.shape[0]]*2)]
                    value = surface(z,box)
                    if value is None:
                        c['rejected']+=1
                        continue
                    estimates[mode][i,key] = (identity,value,center)
                    if hits is None:
                        blocked = overlaps_center(box,[v[1] for other,v in labels[i].items() if other!=key])
                    else:
                        blocked = overlaps_center(hits[key]['box'],[t['box'] for t in tracks[mode][i]
                                                                  if t['id']!=identity])
                    if not blocked:
                        clear[mode][i,key] = (identity,value,center)
    finally:
        cap.release()
    results = {}
    for mode,obs in estimates.items():
        rates = []
        for (i,key),(identity,value,center) in obs.items():
            if i>=10 and all((j,key) in obs and obs[j,key][0]==identity
                             for j in frames if i-10<=j<=i):
                _,old,ref = obs[i-10,key]
                rates.append((old-value)-(ref-center))
        results[mode] = dict(counts=counts[mode],objects=len({key for _,key in obs}),
            center_relative=summary([(v-c)/c for _,v,c in obs.values()]),
            center_m=summary([v-c for _,v,c in obs.values()]),
            front_bound_m=summary([v-near[k] for k,(_,v,_) in obs.items()]),
            closing_mps=summary(rates),
            no_center_overlap_m=summary([v-c for _,v,c in clear[mode].values()]),
            near_center_m=summary([v-c for _,v,c in obs.values() if c<15]),
            far_center_m=summary([v-c for _,v,c in obs.values() if c>=15]))
    return dict(pairs=len(frames),stereo_ms_p50=round(float(np.median(elapsed)),2),results=results)


if __name__=='__main__':
    print(json.dumps({s:evaluate(Path(sys.argv[1]),s,n) for s,n in [(0,100),(20,60)]},indent=2))
