"""Compare consecutive and interrupted associations on KITTI tracking samples."""
import json
import sys
import zipfile
from collections import Counter, defaultdict
from pathlib import Path

from score import lines
from tracked import match, groups


def continuity(samples):
    history, owners, events = {}, {}, []
    totals = Counter()
    previous = -1
    for i, (frame, pairs) in enumerate(samples):
        if frame <= previous or len(set(pairs.values())) != len(pairs):
            raise ValueError('Non-monotonic frame or duplicate track')
        previous = frame
        totals['matched'] += len(pairs)
        for obj, track in pairs.items():
            if obj in history:
                j, last, old = history[obj]
                key = 'adjacent' if j == i-1 else 'returned'
                totals[key] += 1
                if old != track:
                    totals[key+'_changed'] += 1
                    events.append(dict(frame=frame, prior_frame=last, object=obj,
                                       old=old, new=track, missed_samples=i-j-1))
            if track in owners and owners[track] != obj:
                totals['reassigned'] += 1
            owners[track] = obj
            history[obj] = i, frame, track
    return dict(counts=dict(totals), changes=events)


def evaluate(root, seq, mode):
    labels = defaultdict(dict)
    with zipfile.ZipFile(root/'label_2.zip') as z:
        for row in lines(z,'label_02',seq):
            if row[2] in groups and int(row[1]) >= 0:
                labels[int(row[0])][int(row[1])] = row[2], list(map(float,row[6:10])), float(row[15])
    base = root/f'seq{seq}-full--{mode}'
    samples = []
    with base.with_suffix('.ndjson').open() as raw, Path(str(base)+'-track.ndjson').open() as tracks:
        for a,b in zip(raw,tracks,strict=True):
            det,tr = json.loads(a),json.loads(b)
            if det['pts_ms'] != tr['pts_ms'] or tr['pts_ms'] % 100:
                raise ValueError('Timestamp mismatch')
            frame = int(tr['pts_ms']/100)
            hits = match(labels[frame],tr['tracks'],det['width'],det['height'])
            samples.append((frame,{obj:t['id'] for obj,t in hits.items()}))
    return [frame for frame,_ in samples],continuity(samples)


if __name__ == '__main__':
    result = {}
    for seq in (0,16,17,20):
        frames, single = evaluate(Path(sys.argv[1]),seq,'letterbox')
        other, verified = evaluate(Path(sys.argv[1]),seq,'verified')
        if not frames or frames != other:
            raise ValueError('Unpaired replay')
        result[seq] = dict(frames=len(frames),single=single,verified=verified)
    print(json.dumps(result,indent=2))
