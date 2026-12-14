"""Compare public pedestrian IDs on exactly the same replay boxes."""
from collections import Counter, defaultdict
import json
from pathlib import Path
import sys
import zipfile
from identity import continuity
from score import lines
from tracked import match


def compare(root, old, new, mode):
    summary = Counter()
    for seq in (0,16,17,20):
        labels = defaultdict(dict)
        with zipfile.ZipFile(root/'label_2.zip') as z:
            for row in lines(z,'label_02',seq):
                if row[2]=='Pedestrian' and int(row[1])>=0:
                    labels[int(row[0])][row[1]] = row[2],list(map(float,row[6:10])),float(row[15])
        name = f'seq{seq}-full--{mode}'
        samples = {'before':[], 'after':[]}
        def read(path):
            return map(json.loads,path.read_text().splitlines())
        for det,a,b in zip(read(root/(name+'.ndjson')), read(old/(name+'-track.ndjson')),
                           read(new/(name+'-track.ndjson')), strict=True):
            if not det['pts_ms']==a['pts_ms']==b['pts_ms']:
                raise ValueError('timestamp mismatch')
            frame = int(det['pts_ms']/100)
            for x,y in zip(a['tracks'],b['tracks'],strict=True):
                if (x['box'],x['class']) != (y['box'],y['class']):
                    raise ValueError('box changed')
                if x['class']=='PEDESTRIAN':
                    summary['boxes']+=1
            for key,record in zip(samples,(a,b)):
                hits = match(labels[frame],record['tracks'],det['width'],det['height'])
                pairs = {obj:t['id'] for obj,t in hits.items() if t['confirmed']}
                samples[key].append((frame,pairs))
        for key,rows in samples.items():
            summary.update({key+'_'+k:v for k,v in continuity(rows)['counts'].items()})
    return summary


if __name__=='__main__':
    root,old,new = map(Path,sys.argv[1:])
    print(json.dumps({k:compare(root,old,new,k) for k in ('letterbox','verified')},indent=2))
