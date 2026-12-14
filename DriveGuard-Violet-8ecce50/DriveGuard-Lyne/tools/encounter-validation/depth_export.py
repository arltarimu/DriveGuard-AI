"""Local KITTI replay export. Input: rectified image pairs and track records, no labels."""
import argparse
import csv
import json
from pathlib import Path
import zipfile
import cv2

from score import lines
from stereo_roi import infer
from edge_depth import recover


def export(root,seq,mode,stream,edge=False):
    with zipfile.ZipFile(root/'calib.zip') as z:
        p = {r[0]:list(map(float,r[1:])) for r in lines(z,'calib',seq) if r[0] in ('P2:','P3:')}
    path = root/f'seq{seq}-full--{mode}-track.ndjson'
    writer = csv.writer(stream)
    writer.writerow(['frame','pts_ms','track_id','class','confirmed','surface_z_m','status'])
    cap = cv2.VideoCapture(str(root/f'seq{seq}.mkv'))
    previous = -1
    try:
        for line in path.read_text().splitlines():
            sample = json.loads(line)
            target = sample['pts_ms']
            i = int(target/100)
            if target!=i*100 or i<=previous:
                raise ValueError('Invalid or non-increasing track timestamp')
            for _ in range(previous+1,i+1):
                ok,left = cap.read()
                if not ok:
                    raise ValueError('Missing left frame')
            previous = i
            if abs(cap.get(cv2.CAP_PROP_POS_MSEC)-target)>.1:
                raise ValueError('Left timestamp mismatch')
            right = cv2.imread(str(root/f'right-{seq}-{i}.png'))
            if right is None:
                raise ValueError('Missing right frame')
            h,w = right.shape[:2]
            if left.shape[:2]!=(h+h%2,w+w%2):
                raise ValueError('Unexpected left padding')
            tracks = sample['tracks']
            boxes = [[x*y for x,y in zip(t['box'],[left.shape[1],left.shape[0]]*2,strict=True)]
                     for t in tracks]
            inputs = left[:h,:w],right,boxes,p['P2:'],p['P3:']
            if edge:
                primary,values = recover(*inputs)
            else:
                primary = values = infer(*inputs,'crop')
            for t,z,original in zip(tracks,values,primary,strict=True):
                writer.writerow([i,target,t['id'],t['class'],t['confirmed'],
                                 '' if z is None else round(z,3),
                                 'withheld' if z is None else ('edge_retry' if original is None else 'experimental')])
    finally:
        cap.release()


if __name__=='__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('root',type=Path)
    parser.add_argument('sequence',type=int,choices=(0,20))
    parser.add_argument('output',type=Path)
    parser.add_argument('--mode',choices=['letterbox','tiles'],default='letterbox')
    parser.add_argument('--edge',action='store_true',help='Mark additional boundary estimates as edge_retry')
    args = parser.parse_args()
    import io
    buffer = io.StringIO()
    export(args.root,args.sequence,args.mode,buffer,args.edge)
    with args.output.open('x',newline='',encoding='utf-8') as stream:
        stream.write(buffer.getvalue())
