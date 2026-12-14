"""Describe unmatched KITTI targets without guessing the cause of a missed detection."""
from collections import Counter,defaultdict
from pathlib import Path
import json
import sys
import zipfile

from audit import ignored
from tracked import lines,groups,iou,match


def reason(label,candidates,w,h):
    cls,box,_ = label
    scores = [(iou(box,[v*s for v,s in zip(t['box'],[w,h,w,h])]),
               groups.get(t['class'])==groups[cls],t['score']) for t in candidates]
    if any(v>=.5 and same and score>=.4 for v,same,score in scores):
        return 'strong_candidate'
    if any(v>=.5 and same for v,same,_ in scores):
        return 'weak_candidate'
    if any(v>=.5 for v,_,_ in scores):
        return 'different_group'
    if any(v>=.1 and same for v,same,_ in scores):
        return 'partial_overlap'
    return 'no_close_candidate'


def audit(root,seq,mode):
    labels,regions = defaultdict(dict),defaultdict(list)
    with zipfile.ZipFile(root/'label_2.zip') as z:
        for row in lines(z,'label_02',seq):
            i = int(row[0])
            box = list(map(float,row[6:10]))
            if row[2] in ('Car','Van','Truck','Pedestrian','Cyclist') and int(row[1])>=0:
                labels[i][row[1]]=(row[2],box,float(row[15]))
            else:
                regions[i].append(box)
    def read(name,suffix):
        return map(json.loads,(root/f'seq{seq}-full--{name}{suffix}.ndjson').read_text().splitlines())
    counts,why,classes = Counter(),Counter(),Counter()
    prev={}
    for det,tr,base in zip(read(mode,''),read(mode,'-track'),read('letterbox','-track'),strict=True):
        assert det['pts_ms']==tr['pts_ms']==base['pts_ms']
        i,w,h=int(det['pts_ms']/100),det['width'],det['height']
        gt = labels[i]
        current = match(gt,tr['tracks'],w,h)
        baseline = match(gt,base['tracks'],w,h)
        used = {v['id'] for v in current.values()}
        for t in tr['tracks']:
            if t['class'] in groups and t['id'] not in used:
                if not ignored([a*b for a,b in zip(t['box'],[w,h,w,h])],regions[i]):
                    counts['unmatched_all_ranges']+=1
        now={}
        for obj,label in gt.items():
            if not 2<=label[2]<=40:
                continue
            counts['eligible']+=1
            if obj in current:
                counts['matched']+=1
                now[obj]=current[obj]['id']
                counts['retained' if obj in baseline else 'added']+=1
                if obj in prev:
                    counts['adjacent']+=1
                    counts['id_change']+=int(prev[obj]!=now[obj])
            else:
                counts['lost' if obj in baseline else 'still_missing']+=1
                why[reason(label,det['detections'],w,h)]+=1
                classes[label[0]]+=1
        prev=now
    assert counts['eligible']==counts['matched']+sum(why.values())
    return dict(counts=counts,reasons=why,missed_classes=classes)


if __name__=='__main__':
    print(json.dumps({mode:{seq:audit(Path(sys.argv[1]),seq,mode) for seq in (0,20)}
                      for mode in sys.argv[2:]},indent=2))
