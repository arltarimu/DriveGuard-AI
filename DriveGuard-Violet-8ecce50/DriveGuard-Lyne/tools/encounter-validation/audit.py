"""Frame-level errors and ID continuity for two KITTI replay experiments."""
from collections import Counter, defaultdict
import json
from pathlib import Path
import sys
import zipfile

from tracked import match
from score import lines


def ignored(box,regions):
    a,b,c,d = box
    area = (c-a)*(d-b)
    return any(max(0,min(c,r)-max(a,l))*max(0,min(d,s)-max(b,t))>.5*area
               for l,t,r,s in regions)


def audit(root,seq,model,mode):
    prefix = root/f'seq{seq}-{model}--{mode}'
    labels,regions = defaultdict(dict),defaultdict(list)
    with zipfile.ZipFile(root/'label_2.zip') as z:
        for row in lines(z,'label_02',seq):
            i = int(row[0])
            box = list(map(float,row[6:10]))
            if row[2] in ('Car','Van','Truck','Pedestrian','Cyclist') and int(row[1])>=0:
                labels[i][row[1]] = (row[2],box,float(row[15]))
            else:
                regions[i].append(box)
    def read(suffix):
        return Path(str(prefix)+suffix).read_text()
    raw,tracked = Counter(),Counter()
    previous = {}
    for a,b in zip(read('.ndjson').splitlines(),read('-track.ndjson').splitlines(),strict=True):
        det,tr = json.loads(a),json.loads(b)
        assert det['pts_ms']==tr['pts_ms']
        i,w,h = int(det['pts_ms']/100),det['width'],det['height']
        for items,counts in [(det['detections'],raw),(tr['tracks'],tracked)]:
            candidates = [dict(t,idx=j) for j,t in enumerate(items) if
                          t['class'] in ('CAR','BUS','TRUCK','BICYCLE','MOTORCYCLE','PEDESTRIAN')
                          and t.get('score',1)>=.40]
            matches = match(labels[i],candidates,w,h)
            used = {t['idx'] for t in matches.values()}
            counts['matched'] += len(used)
            counts['missed'] += len(labels[i])-len(used)
            for t in candidates:
                if t['idx'] not in used:
                    box = [x*y for x,y in zip(t['box'],[w,h,w,h])]
                    counts['ignored' if ignored(box,regions[i]) else 'unmatched']+=1
            if counts is tracked:
                now = {key:t['id'] for key,t in matches.items()}
                common = previous.keys() & now.keys()
                counts['adjacent']+=len(common)
                counts['switches']+=sum(now[key]!=previous[key] for key in common)
                previous=now
    run = json.loads(read('-run.json'))
    return dict(raw=raw,tracked=tracked,rate=json.loads(read('-score.json')),
                pipeline_ms=run['pc_pipeline_without_decode_ms'])


if __name__=='__main__':
    print(json.dumps({f'{seq}-{model}-{mode}':audit(Path(sys.argv[1]),seq,model,mode)
                      for seq in [0,20] for model in ['full','nano']
                      for mode in ['letterbox','tiles']},indent=2))
