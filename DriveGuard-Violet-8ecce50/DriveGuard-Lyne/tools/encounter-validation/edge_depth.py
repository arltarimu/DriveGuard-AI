"""Retry SGBM boundary rejections without accepting off-image correspondence."""
import cv2
import numpy as np
from stereo_roi import bounds, disparity, infer, triangulate
from stereo_road import robust_patch


def recover(left,right,boxes,p,q):
    primary = infer(left,right,boxes,p,q,'crop')
    h,w = left.shape[:2]
    groups = [[],[]]
    for i,(box,value) in enumerate(zip(boxes,primary)):
        rect = bounds(box,w,h)
        if value is not None or rect is None:
            continue
        x,y,r,b = rect
        if x<128 or r>w-128:
            groups[int(x>=128)].append((i,rect))
    out = primary.copy()
    for group in groups:
        if not group:
            continue
        x,y,r,b = zip(*(rect for _,rect in group))
        x0,x1 = max(0,min(x)-136),min(w,max(r)+136)
        y0,y1 = max(0,min(y)-12),min(h,max(b)+12)
        # Extend the search domain but never use synthetic pixels as observations.
        before,after = max(0,136-min(x)),max(0,max(r)+136-w)
        a,c = [cv2.copyMakeBorder(cv2.cvtColor(img[y0:y1,x0:x1],cv2.COLOR_BGR2GRAY),
                                  0,0,before,after,cv2.BORDER_CONSTANT,value=0)
               for img in (left,right)]
        d = disparity(a,c)[:,before:before+x1-x0].copy()
        u = np.arange(x0,x1)
        # Keep both 5x5 support windows fully inside the captured image.
        d[(u-d<3)|(u>=w-3)] = np.nan
        d[:3,:]=np.nan
        d[-3:,:]=np.nan
        z = triangulate(d,p,q,x0)
        for i,_ in group:
            l,t,r,b = boxes[i]
            if not (0<=l<r<=w and 0<=t<b<=h):
                continue
            # Map center patch without allocating another full-frame depth image.
            x,y,end,bottom = bounds(boxes[i],w,h)
            patch = z[y-y0:bottom-y0,x-x0:end-x0]
            out[i] = robust_patch(patch)
    return primary,out
