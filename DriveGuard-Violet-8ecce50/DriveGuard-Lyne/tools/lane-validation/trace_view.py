"""Offline, data-only viewer of sampled Kotlin lane outputs. Never embeds video."""
import csv
import json
from pathlib import Path
import sys

from score import image_x


def points(path):
    return [[round(x*479,2),round(y*269,2)] if 0<=x<=1 and 0<=y<=1 else None
            for x,y in (map(float,v.split(':')) for v in path.split(';') if v)]


def collect(folder):
    data={}
    for row in csv.DictReader((folder/'comparison.csv').open()):
        clip=row['clip'].removesuffix('.rgb')
        left,right=row['candidate_left'],row['candidate_right']
        center=points(row['center_path'])
        a,b=[],[]
        for v in row['center_path'].split(';'):
            if not v:
                continue
            x,y=map(float,v.split(':'))
            l,r=image_x(left,y*269),image_x(right,y*269)
            if l is None or r is None:
                # Avoid roundoff at an exact endpoint.
                def exact(path):
                    return next(float(i)*479 for i,j in (s.split(':') for s in path.split(';'))
                                if abs(float(j)-y)<1e-10)
                if l is None:
                    l=exact(left)
                if r is None:
                    r=exact(right)
            assert l<x*479<r and abs((l+r)/2-x*479)<1e-5
            a.append([round(.56*l+.44*r,2),round(y*269,2)])
            b.append([round(.44*l+.56*r,2),round(y*269,2)])
        assert bool(a)==(row['band']=='true')
        group=data.setdefault(clip,{})
        key=int(row['request_us'])
        if key in group:
            raise ValueError('Duplicate timestamp')
        group[key]=dict(t=int(row['selected_pts_us'])/1e6,l=points(left),r=points(right),
                        c=center,band=a+b[::-1],marks=[],limit=row['limit_reason'],
                        boost=row['boosted']=='true')
    for f in sorted(folder.glob('*point-results.csv')):
        for row in csv.DictReader(f.open()):
            if row['version']=='candidate':
                data[row['clip']][int(row['request_us'])]['marks'].append(
                    [int(row['expected_x_px']),int(row['y_px']),row['outcome']])
    return {k:[g[t] for t in sorted(g)] for k,g in data.items()}


if __name__=='__main__':
    data=collect(Path(sys.argv[1]))
    template=Path(__file__).with_name('trace_view.html').read_text()
    payload=json.dumps(data,allow_nan=False,separators=(',',':')).replace('<',r'\u003c')
    Path(sys.argv[2]).write_text(template.replace('/*DATA*/{}',payload),encoding='utf-8')
