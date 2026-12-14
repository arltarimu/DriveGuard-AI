"""Rectified-only stereo diagnostics. No ground truth or detector scores used."""
import math
import cv2
import numpy as np
from stereo_road import disparity, surface, triangulate


def bounds(box,w,h):
    a,b,c,d = box
    if not (0<=a<c<=w and 0<=b<d<=h):
        return None
    dx,dy = (c-a)*.3,(d-b)*.3
    return round(a+dx),round(b+dy),round(c-dx),round(d-dy)


def region(boxes,w,h):
    active = [b for box in boxes if (b:=bounds(box,w,h)) is not None]
    if not active:
        return None
    # Both matching directions need 128 px search context; keep common origin.
    x,y,r,s = zip(*active)
    return (max(0,min(x)-136),max(0,min(y)-12),min(w,max(r)+136),min(h,max(s)+12))


def peak(strip,template):
    if cv2.meanStdDev(template)[1][0,0]<5:
        return None
    scores = cv2.matchTemplate(strip,template,cv2.TM_CCOEFF_NORMED)[0]
    i = int(scores.argmax())
    if i==0 or i==len(scores)-1 or scores[i]<.85:
        return None
    a,b,c = map(float,scores[i-1:i+2])
    scores[max(0,i-2):i+3] = -1
    if scores.max()>b-.07 or 2*b-a-c<1e-5:
        return None
    return i+.5*(c-a)/(2*b-a-c)


def sparse(left,right,box,p,q):
    h,w = left.shape
    rect = bounds(box,w,h)
    if rect is None:
        return None
    a,b,c,d = rect
    if min(c-a,d-b)<9:
        return None
    samples = []
    for y in np.linspace(b+4,d-5,4,dtype=int):
        for x in np.linspace(a+4,c-5,5,dtype=int):
            lo = max(0,x-127-4)
            window = slice(y-4,y+5)
            pos = peak(right[window,lo:x+5],left[window,x-4:x+5])
            if pos is None:
                continue
            rx = pos+lo+4
            j = round(rx)
            back = peak(left[window,j-4:min(w,j+132)],right[window,j-4:j+5])
            if back is None or abs(j+back-x)>1 or x-rx<=1:
                continue
            z = (p[3]-q[3]-x*p[11]+rx*q[11])/(x-rx)
            if math.isfinite(z) and z>0:
                samples.append(z)
    if len(samples)<6:
        return None
    low,m,high = np.percentile(samples,[25,50,75])
    return float(m) if high-low<=.15*m else None


def infer(left,right,boxes,p,q,mode):
    if left.shape!=right.shape:
        raise ValueError('Stereo shape mismatch')
    h,w = left.shape[:2]
    if mode=='sparse':
        triangulate(np.zeros((1,1)),p,q)
        l,r = [cv2.cvtColor(im,cv2.COLOR_BGR2GRAY) for im in (left,right)]
        return [sparse(l,r,b,p,q) for b in boxes]
    if mode not in ('full','crop'):
        raise ValueError(mode)
    rect = region(boxes,w,h) if mode=='crop' else (0,0,w,h)
    if rect is None:
        return [None]*len(boxes)
    x,y,u,v = rect
    if u-x<=132 or v-y<5:
        return [None]*len(boxes)
    a,b = [cv2.cvtColor(im[y:v,x:u],cv2.COLOR_BGR2GRAY) for im in (left,right)]
    z = triangulate(disparity(a,b),p,q,x)
    # surface uses original coordinates. Preserve clipped image boundaries as unknown.
    if mode=='crop':
        full = np.full((h,w),np.nan,dtype=np.float32)
        full[y:v,x:u] = z
        z = full
    return [surface(z,box) for box in boxes]
