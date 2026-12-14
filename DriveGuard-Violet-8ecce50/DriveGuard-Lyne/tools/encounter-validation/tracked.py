"""Associate Kotlin replay output with KITTI objects for interval speed scoring."""
from collections import Counter, defaultdict
import json
from pathlib import Path
import subprocess
import sys
import zipfile
from rate import metrics
from score import lines


def iou(a,b):
    def area(c):
        return max(0,c[2]-c[0])*max(0,c[3]-c[1])
    overlap = area([max(a[0],b[0]),max(a[1],b[1]),min(a[2],b[2]),min(a[3],b[3])])
    return overlap/(area(a)+area(b)-overlap)


groups = {'Car':'motor','Truck':'motor','Van':'motor','Cyclist':'cycle','Pedestrian':'person',
              'CAR':'motor','TRUCK':'motor','BUS':'motor','BICYCLE':'cycle','MOTORCYCLE':'cycle',
              'PEDESTRIAN':'person'}


def match(labels,tracks,w,h):
    candidates = []
    for obj,(cls,box,_) in labels.items():
        for i,t in enumerate(tracks):
            if groups[cls]!=groups.get(t['class']):
                continue
            score = iou(box,[a*b for a,b in zip(t['box'],[w,h,w,h])])
            if score>=.5:
                candidates.append((score,obj,i))
    result,used = {},set()
    for _,obj,i in sorted(candidates,reverse=True):
        if i not in used and obj not in result:
            result[obj] = tracks[i]
            used.add(i)
    return result


def evaluate(root,cp,seq,trackfile,w,h):
    labels = defaultdict(dict)
    with zipfile.ZipFile(root/'label_2.zip') as z:
        for r in lines(z,'label_02',seq):
            if r[2] in ('Car','Van','Truck','Pedestrian','Cyclist') and int(r[1])>=0:
                labels[int(r[0])][r[1]] = (r[2],list(map(float,r[6:10])),float(r[15]))
    with zipfile.ZipFile(root/'calib.zip') as z:
        p = list(map(float,next(r for r in lines(z,'calib',seq) if r[0]=='P2:')[1:]))
    frames,matched,tracks = [],{},{}
    for line in Path(trackfile).read_text().splitlines():
        row = json.loads(line)
        frame = int(row['pts_ms']/100)
        assert frame*100==row['pts_ms'] and (not frames or frame-frames[-1] in (2,3))
        frames.append(frame)
        tracks[frame] = {t['id']:t for t in row['tracks'] if t['class'] in
                         ('CAR','BUS','TRUCK','MOTORCYCLE','BICYCLE','PEDESTRIAN','AUTORICKSHAW')}
        matched[frame] = match(labels[frame],row['tracks'],w,h)
    if len(frames)<5 or frames[0]!=0:
        raise ValueError("Expected a sequence from frame zero covering at least one second")
    counts = Counter()
    rows = []
    for i in range(4,len(frames)):
        ts = frames[i-4:i+1]
        assert ts[-1]-ts[0]==10
        references = {}
        for obj in labels[ts[0]]:
            if not all(obj in labels[t] and 2<=labels[t][obj][2]<=40 for t in ts):
                continue
            counts['eligible']+=1
            if not all(obj in matched[t] for t in ts):
                counts['no_match']+=1
                continue
            hits = [matched[t][obj] for t in ts]
            if len({t['id'] for t in hits})!=1 or not hits[-1]['confirmed']:
                counts['unstable']+=1
                continue
            references[hits[-1]['id']] = obj
        for identity,last in tracks[ts[-1]].items():
            if not last['confirmed'] or not all(identity in tracks[t] for t in ts):
                continue
            obj = references.get(identity)
            boxes = [tracks[t][identity]['box'] for t in ts]
            if any(min(a,b)<=.01 or max(c,d)>=.99 for a,b,c,d in boxes):
                if obj is not None:
                    counts['edge']+=1
                continue
            coords = []
            for a,b,c,d in boxes:
                coords.extend([.5+((a+c)*w/2-p[2])/(2*p[0]),.5+(d*h-p[6])/(2*p[5])])
            features = coords+[d-b for a,b,c,d in boxes]+[t-ts[0] for t in ts]+[1]
            rows.append((features,None if obj is None else labels[ts[0]][obj][2]-labels[ts[-1]][obj][2],obj))
    payload = ''.join(','.join(map(str,f))+'\n' for f,_,_ in rows)
    out = subprocess.run(['java','-cp',cp,'com.lyne.adas.l1.replay.CompareKt','1.65','0','tracked'],
                         input=payload,text=True,capture_output=True,check=True).stdout.splitlines()
    assert len(out)==len(rows)
    ground,expansion,objects = [],[],set()
    unmatched = 0
    for line,(_,ref,obj) in zip(out,rows):
        if line=='skip' or line.endswith(',null'):
            if obj is not None:
                counts['geometry_or_fit']+=1
            continue
        if obj is None:
            unmatched+=1
            continue
        a,b = map(float,line.split(','))
        ground.append((a,ref))
        expansion.append((b,ref))
        objects.add(obj)
        counts['estimated']+=1
    assert counts['eligible']*2==sum(counts.values())
    return dict(sequence=seq, frames=len(frames),last_frame=frames[-1],counts=counts,
                unscored_outputs=unmatched,unique_scored_objects=len(objects),ground=metrics(ground) if ground else None,
                expansion=metrics(expansion) if expansion else None)


if __name__=='__main__':
    print(json.dumps(evaluate(Path(sys.argv[1]),sys.argv[2],int(sys.argv[3]),sys.argv[4],
                              int(sys.argv[5]),int(sys.argv[6])),indent=2))
