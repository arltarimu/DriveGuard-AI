"""Retrospective identity association for manually marked endpoints. No training or future input to predictor."""
import csv
import json
import sys
from pathlib import Path
from collections import Counter, defaultdict
from forecast import pixel_error
from score import iou


def evaluate(marks, directory, model):
    totals = defaultdict(Counter)
    for clip in sorted({m['clip'] for m in marks}):
        path = directory / f'{model}-{clip}-tracks.ndjson'
        rows = list(map(json.loads,path.read_text().splitlines()))
        used = set()
        for m in (r for r in marks if r['clip']==clip):
            t = int(m['pts_ms'])
            gt = [float(m[k])/s for k,s in zip(('left_px','top_px','right_px','bottom_px'),(480,270,480,270))]
            endpoint = [(gt[0]+gt[2])/2,gt[3]]
            row = next(f for f in rows if f['pts_ms']==t)
            stats = totals[m['class']]
            stats['marked'] += 1
            options = [(iou(gt,h['box']),h['id']) for h in row['tracks']
                       if h['confirmed'] and h['class']==m['class'] and (t,h['id']) not in used]
            overlap, identity = max(options,default=(0,None))
            if overlap < .5:
                continue
            used.add((t,identity))
            stats['linked'] += 1
            for frame in reversed([r for r in rows if 0<t-r['pts_ms']<=570]):
                source = next((h for h in frame['tracks'] if h['id']==identity and h['class']==m['class']),None)
                if not source:
                    break
                if t-frame['pts_ms']>=430:
                    pred=source['future_half_second']
                    if pred:
                        stats['predicted'] += 1
                        error=pixel_error(endpoint,pred)
                        stats['within10'] += int(error<=10)
                        stats['improved'] += int(error<pixel_error(endpoint,source['trail'][-1]))
                    break
    return totals


if __name__ == '__main__':
    with Path(__file__).with_name('public-boxes.csv').open() as source:
        labels=list(csv.DictReader(source))
    print(json.dumps({name:evaluate(labels,Path(sys.argv[1]),name) for name in ('nano','full')},indent=2))
