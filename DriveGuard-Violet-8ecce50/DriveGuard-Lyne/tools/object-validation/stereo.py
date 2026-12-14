"""Rectified, synchronous stereo pairs with equal principal points only."""
import argparse
import cv2
import numpy as np

def match(left, right):
    if left.shape != right.shape or left.ndim != 2:
        raise ValueError("Expected equally sized rectified monochrome frames")
    def field(a, b):
        stereo = cv2.StereoSGBM_create(0,128,5,P1=200,P2=800,uniquenessRatio=10,
            speckleWindowSize=80,speckleRange=2,disp12MaxDiff=1)
        return stereo.compute(a,b).astype(np.float32)/16
    d = field(left,right)
    reverse = field(cv2.flip(right,1),cv2.flip(left,1))[:,::-1]
    y,x = np.indices(d.shape)
    u = np.rint(x-d).astype(int)
    good = (d>1)&(u>=0)&(np.abs(d-reverse[y,u.clip(0,d.shape[1]-1)])<=1)
    return np.where(good,d,np.nan)

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    for name in ("left","right","output"):
        p.add_argument(name)
    p.add_argument("--fx-px",type=float)
    p.add_argument("--baseline-m",type=float)
    p.add_argument("--gt")
    a=p.parse_args()
    d=match(cv2.imread(a.left,0),cv2.imread(a.right,0))
    out=dict(disparity_px=d)
    if a.fx_px is not None or a.baseline_m is not None:
        if not all(v and np.isfinite(v) and v>0 for v in (a.fx_px,a.baseline_m)):
            p.error("Both calibrated parameters must be finite and positive")
        out["depth_m"]=a.fx_px*a.baseline_m/d
    np.savez_compressed(a.output,**out)
    if a.gt:
        gt=cv2.imread(a.gt,0)
        valid=(gt>0)&np.isfinite(d)
        print("GT positive",int((gt>0).sum()),"matched",int(valid.sum()),"median absolute disparity error (px)",np.median(np.abs(d[valid]-gt[valid])))
