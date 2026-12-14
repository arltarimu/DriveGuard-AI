"""Render real YOLOP lane pixels. No fitted center lines or temporal carry."""
import argparse
import struct
import zlib
import hashlib
from pathlib import Path
import cv2
import numpy as np
import onnxruntime as ort

SHA='cd66a3e0087a7258ae07768cc02cb742eed93865727ae4c9baf969b8fa190696'

def load(model):
    if hashlib.sha256(model.read_bytes()).hexdigest()!=SHA:
        raise ValueError('Expected the pinned 640px YOLOP ONNX')
    opts=ort.SessionOptions()
    opts.intra_op_num_threads=3
    opts.inter_op_num_threads=1
    return ort.InferenceSession(str(model),sess_options=opts,providers=['CPUExecutionProvider'])

def mask(net,frame):
    h,w=frame.shape[:2]
    scale=640/max(h,w)
    a,b=round(w*scale),round(h*scale)
    x,y=(640-a)//2,(640-b)//2
    square=np.full((640,640,3),114,np.uint8)
    square[y:y+b,x:x+a]=cv2.resize(frame,(a,b))
    rgb=square[:,:,::-1].astype(np.float32)/255
    tensor=((rgb-[.485,.456,.406])/[.229,.224,.225]).astype(np.float32)
    lane,=net.run(['lane_line_seg'],{'images':tensor.transpose(2,0,1)[None]})
    if lane.shape!=(1,2,640,640) or not np.isfinite(lane).all():
        raise ValueError('Invalid output')
    raw=(lane[0,1]>lane[0,0])[y:y+b,x:x+a].astype(np.uint8)
    # Keep supported elongated components, without joining across empty pavement.
    _,ids,stats,_=cv2.connectedComponentsWithStats(raw)
    keep=(stats[:,4]>=16)&(stats[:,3]>=5)
    keep[0]=False
    return keep[ids].astype(np.uint8)

def opacity(mask):
    soft=cv2.GaussianBlur(mask.astype(np.float32),(5,5),.95)*mask
    depth=np.clip((np.arange(len(mask))/len(mask)-.38)/.53,0,1)[:,None]
    return np.rint(255*soft*(.49+.38*depth)).astype(np.uint8)


def export(net,video,output):
    with open(video,'rb') as f:
        digest=hashlib.file_digest(f,'sha256').digest()
    cap=cv2.VideoCapture(video)
    records=bytearray(b'DGV1'+digest)
    last=-1
    try:
        for i in range(3601):
            ok,frame=cap.read()
            if not ok: break
            t=round(cap.get(cv2.CAP_PROP_POS_MSEC)*1000)
            if t<=last or i==3600: raise ValueError('Invalid PTS or clip too long')
            last=t
            layer=opacity(mask(net,frame))
            if i==0:
                shape=layer.shape
                records.extend(struct.pack('>HH',shape[1],shape[0]))
            if layer.shape!=shape: raise ValueError('Frame size changed')
            block=zlib.compress(layer.tobytes(),3)
            records.extend(struct.pack('>qI',t,len(block))+block)
            if len(records)>16*1024*1024: raise ValueError('Split this clip')
    finally:
        cap.release()
    if last<0: raise ValueError('No frames')
    with output.open('xb') as f:
        f.write(records+hashlib.sha256(records).digest())
    print(i,'frames',last,'us')


def paint(frame,mask):
    h,w=frame.shape[:2]
    # Soften boundary pixels inside the segmentation only.
    soft=cv2.GaussianBlur(mask.astype(np.float32),(5,5),.95)*mask
    alpha=cv2.resize(soft,(w,h))
    depth=np.clip((np.arange(h)/h-.38)/.53,0,1).astype(np.float32)[:,None]
    alpha=(alpha*(.49+.38*depth))[:,:,None]
    ink=np.array([[(255,137,207)]],np.float32)+depth[:,:,None]*[0,-67,-39]
    return np.clip(frame*(1-alpha)+ink*alpha,0,255).astype(np.uint8)

def run():
    p=argparse.ArgumentParser()
    p.add_argument('model',type=Path)
    p.add_argument('video')
    p.add_argument('output',type=Path)
    p.add_argument('--times',type=float,nargs='+')
    args=p.parse_args()
    net=load(args.model)
    if args.output.suffix=='.dgv':
        if args.times: p.error('Export requires all frames')
        return export(net,args.video,args.output)
    cap=cv2.VideoCapture(args.video)
    if not cap.isOpened(): raise ValueError('Cannot open video')
    args.output.mkdir(parents=True,exist_ok=True)
    times=list(args.times or [])
    i=0
    try:
        while True:
            ok,frame=cap.read()
            if not ok: break
            t=round(cap.get(cv2.CAP_PROP_POS_MSEC)*1000)
            if times and t<times[0]*1e6: continue
            result=paint(frame,mask(net,frame))
            if not cv2.imwrite(str(args.output/f'{t:012}.jpg'),result,[cv2.IMWRITE_JPEG_QUALITY,96]):
                raise IOError('Image write failed')
            i+=1
            if times:
                times.pop(0)
                if not times: break
    finally:
        cap.release()
    if not i or times: raise ValueError('Missing frames')
    print(args.video,i)
if __name__=='__main__': run()
